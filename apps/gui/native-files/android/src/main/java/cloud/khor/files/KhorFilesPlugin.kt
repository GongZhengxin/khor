package cloud.khor.files

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.webkit.MimeTypeMap
import androidx.activity.result.ActivityResult
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.documentfile.provider.DocumentFile
import app.tauri.annotation.ActivityCallback
import app.tauri.annotation.Command
import app.tauri.annotation.InvokeArg
import app.tauri.annotation.TauriPlugin
import app.tauri.plugin.Invoke
import app.tauri.plugin.JSArray
import app.tauri.plugin.JSObject
import app.tauri.plugin.Plugin
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlin.concurrent.thread

@InvokeArg
class OpenArgs { lateinit var path: String }

@InvokeArg
class OpenUrlArgs { lateinit var url: String }

@InvokeArg
class VibrateArgs { lateinit var kind: String }

@InvokeArg
class SystemBarsArgs { var dark: Boolean? = null }

@TauriPlugin
class KhorFilesPlugin(private val activity: Activity) : Plugin(activity) {
    @Volatile
    private var picking = false

    @Command
    fun open(invoke: Invoke) {
        val args = invoke.parseArgs(OpenArgs::class.java)
        activity.runOnUiThread {
            try {
                val file = File(args.path).canonicalFile
                val roots = listOf(activity.cacheDir.canonicalFile, activity.filesDir.canonicalFile)
                if (!file.isFile || roots.none { file.path.startsWith(it.path + File.separator) }) {
                    invoke.reject("File is outside the app cache")
                    return@runOnUiThread
                }
                val uri = FileProvider.getUriForFile(activity, activity.packageName + ".khor.files", file)
                val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase()) ?: "application/octet-stream"
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, mime)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    clipData = ClipData.newRawUri(file.name, uri)
                }
                activity.startActivity(intent)
                invoke.resolve(JSObject())
            } catch (e: ActivityNotFoundException) {
                invoke.reject("No app can open this file")
            } catch (e: Exception) {
                invoke.reject(e.message ?: "File opening failed")
            }
        }
    }

    /** Opens a URL with the system browser; used by khor's web page links. */
    @Command
    fun openUrl(invoke: Invoke) {
        val args = invoke.parseArgs(OpenUrlArgs::class.java)
        activity.runOnUiThread {
            try {
                activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(args.url)))
                invoke.resolve(JSObject())
            } catch (e: ActivityNotFoundException) {
                invoke.reject("No app can open this link")
            } catch (e: Exception) {
                invoke.reject(e.message ?: "Cannot open this link")
            }
        }
    }

    /**
     * Directory selection through the Storage Access Framework. The selected
     * tree is copied into a private cache batch so Rust can stage it under the
     * same rules as the iOS document picker; Kotlin never chooses the final
     * khor store path.
     */
    @Command
    fun pickFolders(invoke: Invoke) {
        if (picking) {
            invoke.reject("Folder picker is already open")
            return
        }
        picking = true
        try {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
            }
            startActivityForResult(invoke, intent, "pickFoldersResult")
        } catch (e: Exception) {
            picking = false
            invoke.reject(e.message ?: "Cannot open the folder picker")
        }
    }

    @ActivityCallback
    fun pickFoldersResult(invoke: Invoke, result: ActivityResult) {
        when (result.resultCode) {
            Activity.RESULT_CANCELED -> {
                picking = false
                resolveEmpty(invoke)
                return
            }
            Activity.RESULT_OK -> {}
            else -> {
                picking = false
                invoke.reject("Folder picker failed")
                return
            }
        }
        val uri = result.data?.data
        if (uri == null) {
            picking = false
            invoke.reject("Folder picker returned no folder")
            return
        }
        var persisted = false
        try {
            activity.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            persisted = true
        } catch (_: Exception) {
            // Some providers grant only a temporary permission; the copy below
            // still runs while the activity result grant is alive.
        }
        thread(name = "khor-pick-folders") {
            var readyPath: String? = null
            var readyBatch: String? = null
            var failure: String? = null
            val batchDir = File(activity.cacheDir, "khor-picked/${UUID.randomUUID()}")
            try {
                val tree = DocumentFile.fromTreeUri(activity, uri)
                    ?: throw IOException("Selected folder is unavailable")
                val root = File(batchDir, safeName(tree.name, "folder"))
                if (!root.mkdirs()) {
                    throw IOException("Cannot stage the selected folder")
                }
                copyTree(tree, root, 0)
                readyPath = root.absolutePath
                readyBatch = batchDir.absolutePath
            } catch (e: Exception) {
                failure = e.message ?: "Cannot read the selected folder"
                batchDir.deleteRecursively()
            } finally {
                if (persisted) {
                    try {
                        activity.contentResolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    } catch (_: Exception) {
                    }
                }
            }
            val path = readyPath
            val batch = readyBatch
            val error = failure
            activity.runOnUiThread {
                picking = false
                if (path != null && batch != null && error == null) {
                    val paths = JSArray()
                    paths.put(path)
                    val batches = JSArray()
                    batches.put(batch)
                    val response = JSObject()
                    response.put("paths", paths)
                    response.put("batches", batches)
                    invoke.resolve(response)
                } else {
                    invoke.reject(error ?: "Cannot read the selected folder")
                }
            }
        }
    }

    /** A lightweight system haptic for selection, success, warning and bell. */
    @Command
    fun vibrate(invoke: Invoke) {
        val args = invoke.parseArgs(VibrateArgs::class.java)
        if (args.kind == "prepare" || args.kind == "end") {
            invoke.resolve(JSObject())
            return
        }
        val (duration, amplitude) = when (args.kind) {
            "selection" -> 8L to 80
            "warning" -> 24L to 180
            "success" -> 16L to 140
            "turn" -> 16L to 150
            "tick", "bell", "threshold" -> 8L to 110
            else -> 10L to 120
        }
        val vibrator: Vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            activity.getSystemService(VibratorManager::class.java).defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            activity.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }
        activity.runOnUiThread {
            try {
                if (vibrator.hasVibrator()) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        vibrator.vibrate(VibrationEffect.createOneShot(duration, amplitude))
                    } else {
                        @Suppress("DEPRECATION")
                        vibrator.vibrate(duration)
                    }
                }
                invoke.resolve(JSObject())
            } catch (e: Exception) {
                invoke.reject(e.message ?: "Vibration failed")
            }
        }
    }

    /** Keeps the transparent status/navigation bar glyphs readable in the app theme. */
    @Command
    fun setSystemBars(invoke: Invoke) {
        val args = invoke.parseArgs(SystemBarsArgs::class.java)
        activity.runOnUiThread {
            try {
                val night = (activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK)
                    == Configuration.UI_MODE_NIGHT_YES
                val dark = args.dark ?: night
                val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
                controller.isAppearanceLightStatusBars = !dark
                controller.isAppearanceLightNavigationBars = !dark
                invoke.resolve(JSObject())
            } catch (e: Exception) {
                invoke.reject(e.message ?: "Cannot update system bars")
            }
        }
    }

    private fun resolveEmpty(invoke: Invoke) {
        val response = JSObject()
        response.put("paths", JSArray())
        response.put("batches", JSArray())
        invoke.resolve(response)
    }

    private fun copyTree(source: DocumentFile, target: File, depth: Int) {
        if (depth > 128) {
            throw IOException("Folder is nested too deeply")
        }
        when {
            source.isDirectory -> {
                if (!target.mkdirs() && !target.isDirectory) {
                    throw IOException("Cannot create ${target.name}")
                }
                for (child in source.listFiles()) {
                    val name = safeName(child.name, "item")
                    copyTree(child, uniqueChild(target, name), depth + 1)
                }
            }
            source.isFile -> {
                val input = activity.contentResolver.openInputStream(source.uri)
                    ?: throw IOException("Cannot read ${source.name ?: "a file"}")
                input.use { stream ->
                    target.outputStream().use { output -> stream.copyTo(output) }
                }
            }
            else -> {
                // Virtual or deleted provider entries have no readable bytes.
            }
        }
    }

    private fun uniqueChild(parent: File, name: String): File {
        var candidate = File(parent, name)
        var index = 2
        while (candidate.exists()) {
            candidate = File(parent, "$name ($index)")
            index += 1
        }
        return candidate
    }

    private fun safeName(raw: String?, fallback: String): String {
        val cleaned = raw.orEmpty()
            .replace('/', '_')
            .replace('\\', '_')
            .replace('\u0000', '_')
            .trim()
        return if (cleaned.isEmpty() || cleaned == "." || cleaned == "..") {
            fallback
        } else {
            cleaned.take(200)
        }
    }
}
