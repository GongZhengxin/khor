package cloud.khor.pages

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebViewDatabase
import android.webkit.WebStorage
import android.widget.FrameLayout
import androidx.core.content.ContextCompat
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import app.tauri.annotation.Command
import app.tauri.annotation.InvokeArg
import app.tauri.annotation.TauriPlugin
import app.tauri.plugin.Invoke
import app.tauri.plugin.JSObject
import app.tauri.plugin.Plugin
import org.json.JSONObject
import java.io.ByteArrayInputStream
import kotlin.math.max
import kotlin.math.roundToInt

private const val TAG = "KhorPages"

@InvokeArg
class OpenPageArgs {
    lateinit var tab: String
    lateinit var url: String
    var proxy: String? = null
    var agent: String? = null
    var shim: String? = null
    var x: Double = 0.0
    var y: Double = 0.0
    var w: Double = 0.0
    var h: Double = 0.0
}

@InvokeArg
class PageTabArgs {
    lateinit var tab: String
}

@InvokeArg
class MovePageArgs {
    lateinit var tab: String
    var x: Double = 0.0
    var y: Double = 0.0
    var w: Double = 0.0
    var h: Double = 0.0
}

@InvokeArg
class PageStepArgs {
    lateinit var tab: String
    lateinit var way: String
}

private class PageRecord(
    val view: WebView,
    var proxy: String?,
    var url: String,
) {
    var visible: Boolean = false
    var failed: Boolean = false
    var reportedUrl: String = ""
    var reportedTitle: String = ""
    var reportedSteps: String = ""
}

/**
 * C2 MVP native page owner for Android.
 *
 * Android's ProxyController is process-wide, so this plugin enforces the same
 * single-exit rule as Rust/frontend: while any page is borrowed, a page with a
 * different (or direct) exit is refused; a proxy is cleared only after the
 * last borrowed page has been destroyed and the clear callback has completed.
 *
 * External pages are fresh WebViews with no Tauri JS interface. Only http(s)
 * top-level navigation is allowed; file/content subresources are blocked.
 */
@TauriPlugin
class KhorPagesPlugin(private val activity: Activity) : Plugin(activity) {
    companion object {
        @Volatile
        private var active: KhorPagesPlugin? = null

        /** MainActivity asks this before its DOM back handler. Returns true
         * only when a visible native page consumed the back as history. */
        @JvmStatic
        fun handleSystemBack(): Boolean = active?.backFromVisiblePage() ?: false
    }

    private var host: ViewGroup? = null
    private var mainWeb: WebView? = null
    private val records = HashMap<String, PageRecord>()
    private var activeProxy: String? = null
    private var proxyBusy = false
    private var pendingProxy: String? = null
    private val pendingOpens = ArrayList<Pair<Invoke, () -> Unit>>()
    private val visitedOrigins = HashSet<String>()
    private var storageBusy = false
    private val waitingForStorage = ArrayList<() -> Unit>()
    private var clearCacheOnNextOpen = false
    private val originsPrefs get() = activity.getSharedPreferences("khor.page.origins", 0)

    /** Main-thread WebView callbacks cross JNI here; Rust emits to "main". */
    private external fun nativePageEvent(tab: String, kind: String, text: String)

    private val mainExecutor get() = ContextCompat.getMainExecutor(activity)
    private val density get() = activity.resources.displayMetrics.density

    init {
        active = this
    }

    private fun backFromVisiblePage(): Boolean {
        val record = records.values.firstOrNull { it.visible && it.view.visibility == View.VISIBLE } ?: return false
        if (!record.view.canGoBack()) return false
        record.view.goBack()
        return true
    }

    override fun load(webView: WebView) {
        super.load(webView)
        mainWeb = webView
        host = webView.parent as? ViewGroup
    }

    private fun px(css: Double): Int = max(0, (css * density).roundToInt())

    /** Remember every external http(s) origin this process visited, and keep
     * the list across restarts so a new exit cannot inherit old WebStorage. */
    private fun rememberOrigin(url: String?) {
        if (url.isNullOrBlank()) return
        val uri = Uri.parse(url)
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return
        val host = uri.host?.lowercase() ?: return
        if (host == "tauri.localhost" || host == "ipc.localhost") return
        val origin = "$scheme://$host" + if (uri.port > 0) ":${uri.port}" else ""
        if (visitedOrigins.add(origin)) {
            val stored = originsPrefs.getStringSet("origins", emptySet())?.toMutableSet() ?: mutableSetOf()
            if (stored.add(origin)) originsPrefs.edit().putStringSet("origins", stored).apply()
        }
    }

    /**
     * Android WebView keeps one CookieManager/WebStorage/cache for the whole
     * process, so single-exit isolation means clearing the previous exit's
     * web data before the first page of the next exit loads. Cookies, form
     * data and HTTP auth are global; WebStorage is deleted only for remembered
     * external origins (API 29+), leaving Khor's own tauri.localhost prefs
     * alone. API < 29 falls back to WebStorage.deleteAllData (documented).
     */
    private fun purgeExitStorage(after: () -> Unit) {
        val cookies = CookieManager.getInstance()
        try {
            cookies.removeAllCookies { removed ->
                if (removed != true) Log.w(TAG, "cookie purge returned $removed")
                try {
                    cookies.flush()
                    val db = WebViewDatabase.getInstance(activity)
                    db.clearFormData()
                    db.clearHttpAuthUsernamePassword()
                } catch (e: Exception) {
                    Log.w(TAG, "cookie/db cleanup issue", e)
                }
                try {
                    val known = HashSet<String>()
                    known.addAll(visitedOrigins)
                    known.addAll(originsPrefs.getStringSet("origins", emptySet()).orEmpty())
                    val storage = WebStorage.getInstance()
                    if (Build.VERSION.SDK_INT >= 29) {
                        for (origin in known) {
                            try { storage.deleteOrigin(origin) } catch (e: Exception) { Log.w(TAG, "deleteOrigin $origin failed", e) }
                        }
                    } else {
                        storage.deleteAllData()
                    }
                    visitedOrigins.clear()
                    originsPrefs.edit().remove("origins").apply()
                } catch (e: Exception) {
                    Log.w(TAG, "web storage cleanup issue", e)
                }
                clearCacheOnNextOpen = true
                activity.runOnUiThread { after() }
            }
        } catch (e: Exception) {
            Log.w(TAG, "cookie purge failed", e)
            clearCacheOnNextOpen = true
            activity.runOnUiThread { after() }
        }
    }

    private fun isHostUrl(raw: String): Boolean {
        val uri = Uri.parse(raw)
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return false
        val host = uri.host?.lowercase() ?: return false
        return host != "tauri.localhost" && host != "ipc.localhost" && !host.endsWith(".tauri.localhost")
    }

    private fun isAllowedNavigation(raw: String?): Boolean {
        if (raw.isNullOrBlank() || raw == "about:blank") return true
        return isHostUrl(raw)
    }

    private fun pageHost(): ViewGroup? {
        val parent = host ?: (mainWeb?.parent as? ViewGroup)
        if (parent != null) host = parent
        return parent
    }

    private fun newLayout(parent: ViewGroup, x: Int, y: Int, w: Int, h: Int): ViewGroup.MarginLayoutParams {
        val lp: ViewGroup.MarginLayoutParams = if (parent is FrameLayout) FrameLayout.LayoutParams(w, h) else ViewGroup.MarginLayoutParams(w, h)
        lp.width = w
        lp.height = h
        lp.leftMargin = x
        lp.topMargin = y
        return lp
    }

    private fun place(record: PageRecord, x: Double, y: Double, w: Double, h: Double) {
        val parent = record.view.parent as? ViewGroup ?: return
        val lp = newLayout(parent, px(x), px(y), px(w), px(h))
        record.view.layoutParams = lp
        record.view.requestLayout()
    }

    private fun reportUrl(tab: String, record: PageRecord, url: String) {
        if (url.isEmpty() || url == "about:blank" || url == record.reportedUrl) return
        record.reportedUrl = url
        nativePageEvent(tab, "went", url)
    }

    private fun reportSteps(tab: String, record: PageRecord) {
        val text = (if (record.view.canGoBack()) "1" else "0") + (if (record.view.canGoForward()) "1" else "0")
        if (text == record.reportedSteps) return
        record.reportedSteps = text
        nativePageEvent(tab, "steps", text)
    }

    private fun createView(tab: String, agent: String?, shim: String?): WebView {
        val view = WebView(activity)
        val settings = view.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.javaScriptCanOpenWindowsAutomatically = false
        settings.setSupportMultipleWindows(false)
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        settings.mediaPlaybackRequiresUserGesture = true
        if (!agent.isNullOrBlank()) settings.userAgentString = agent
        view.setBackgroundColor(Color.WHITE)
        view.webChromeClient = object : WebChromeClient() {
            override fun onReceivedTitle(view: WebView, title: String) {
                val record = records[tab]
                if (record?.view !== view || title.isBlank() || title == record.reportedTitle) return
                record.reportedTitle = title
                nativePageEvent(tab, "title", title)
            }
        }
        view.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val allowed = isAllowedNavigation(request.url.toString())
                if (!allowed) Log.w(TAG, "blocked navigation ${request.url}")
                return !allowed
            }

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val scheme = request.url.scheme?.lowercase()
                if (scheme == "file" || scheme == "content" || scheme == "android.resource") {
                    Log.w(TAG, "blocked resource ${request.url}")
                    return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                }
                return null
            }

            override fun onPageFinished(view: WebView, url: String) {
                val record = records[tab]
                if (record?.view !== view) return
                rememberOrigin(url)
                nativePageEvent(tab, "finish", url)
                reportUrl(tab, record, url)
                reportSteps(tab, record)
            }

            override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                val record = records[tab]
                if (record?.view !== view) return
                rememberOrigin(url)
                if (!url.isNullOrBlank()) reportUrl(tab, record, url)
                reportSteps(tab, record)
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                val record = records[tab]
                if (record?.view !== view) return
                record.failed = false
                if (record.visible) view.visibility = View.VISIBLE
                rememberOrigin(url)
                nativePageEvent(tab, "begin", url ?: "")
            }

            override fun onPageCommitVisible(view: WebView, url: String?) {
                if (records[tab]?.view !== view) return
                nativePageEvent(tab, "commit", url ?: "")
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                val record = records[tab]
                if (!request.isForMainFrame || record?.view !== view) return
                // Chromium's built-in error document is not khor's failure UI.
                // Hide only the native overlay; the DOM failure deck/retry stays.
                record.failed = true
                if (record.visible) view.visibility = View.INVISIBLE
                val payload = JSONObject()
                    .put("url", request.url.toString())
                    .put("code", error.errorCode)
                    .put("description", error.description?.toString() ?: "page load failed")
                    .toString()
                nativePageEvent(tab, "fail", payload)
            }
        }
        // The shim is only ever supplied by Rust for a borrowed page, after
        // the borrow and its loopback lease exist. It is injected without any
        // native JS interface so the page cannot reach Tauri commands.
        if (!shim.isNullOrBlank() && WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            try {
                WebViewCompat.addDocumentStartJavaScript(view, shim, setOf("*"))
            } catch (e: Exception) {
                Log.w(TAG, "document-start shim was not installed", e)
            }
        }
        return view
    }

    private fun installProxy(proxy: String?, after: () -> Unit) {
        proxyBusy = true
        pendingProxy = proxy
        val controller = ProxyController.getInstance()
        val callback = Runnable {
            proxyBusy = false
            activeProxy = proxy
            val ready = ArrayList(pendingOpens)
            pendingOpens.clear()
            pendingProxy = null
            after()
            for ((invoke, op) in ready) {
                try {
                    op()
                } catch (e: Exception) {
                    invoke.reject(e.message ?: "page open failed")
                }
            }
        }
        try {
            if (proxy == null) {
                controller.clearProxyOverride(mainExecutor, callback)
            } else {
                val config = ProxyConfig.Builder()
                    .addProxyRule("http://$proxy")
                    .build()
                controller.setProxyOverride(config, mainExecutor, callback)
            }
        } catch (e: Exception) {
            proxyBusy = false
            pendingProxy = null
            pendingOpens.clear()
            throw e
        }
    }

    private fun openRecord(invoke: Invoke, args: OpenPageArgs, proxy: String?, url: String) {
        if (records.isEmpty()) {
            waitingForStorage.add { openRecordNow(invoke, args, proxy, url) }
            if (storageBusy) return
            storageBusy = true
            purgeExitStorage {
                storageBusy = false
                val ready = ArrayList(waitingForStorage)
                waitingForStorage.clear()
                for (op in ready) {
                    try {
                        op()
                    } catch (e: Exception) {
                        Log.e(TAG, "queued page open failed", e)
                    }
                }
            }
            return
        }
        openRecordNow(invoke, args, proxy, url)
    }

    private fun openRecordNow(invoke: Invoke, args: OpenPageArgs, proxy: String?, url: String) {
        try {
            val parent = pageHost()
            if (parent == null) {
                invoke.reject("main webview is not attached")
                return
            }
            val existing = records[args.tab]
            if (existing != null) {
                if (existing.proxy != proxy) {
                    invoke.reject("page exit mismatched; close pages before switching proxy")
                    return
                }
                place(existing, args.x, args.y, args.w, args.h)
                if (existing.url != url || existing.failed) {
                    existing.url = url
                    existing.failed = false
                    existing.reportedUrl = ""
                    existing.reportedTitle = ""
                    existing.view.loadUrl(url)
                }
                invoke.resolve(JSObject())
                return
            }
            val view = createView(args.tab, args.agent, args.shim)
            if (clearCacheOnNextOpen) {
                clearCacheOnNextOpen = false
                try { view.clearCache(true) } catch (e: Exception) { Log.w(TAG, "cache clear issue", e) }
            }
            val record = PageRecord(view, proxy, url)
            records[args.tab] = record
            view.visibility = View.INVISIBLE
            parent.addView(view, newLayout(parent, px(args.x), px(args.y), px(args.w), px(args.h)))
            view.loadUrl(url)
            invoke.resolve(JSObject())
        } catch (e: Exception) {
            Log.e(TAG, "page record open failed", e)
            records.remove(args.tab)?.let { record ->
                (record.view.parent as? ViewGroup)?.removeView(record.view)
                record.view.destroy()
            }
            invoke.reject(e.message ?: "page open failed")
        }
    }

    @Command
    fun openPage(invoke: Invoke) {
        val args = invoke.parseArgs(OpenPageArgs::class.java)
        activity.runOnUiThread {
            try {
                if (!isHostUrl(args.url)) {
                    invoke.reject("only http(s) pages are allowed")
                    return@runOnUiThread
                }
                // Rust passes borrow.addr as host:port; older callers may
                // include the scheme. Normalize to host:port and accept only
                // a loopback address before handing it to ProxyController.
                val rawProxy = args.proxy?.trim()?.takeIf { it.isNotEmpty() }
                val wanted = rawProxy?.removePrefix("http://")
                if (wanted != null && !Regex("^(127\\.0\\.0\\.1|localhost|\\[::1\\]):\\d+$").matches(wanted)) {
                    invoke.reject("page proxy must be an http loopback address")
                    return@runOnUiThread
                }
                val existing = records[args.tab]
                if (existing != null && existing.proxy != wanted) {
                    invoke.reject("page exit mismatched; close pages before switching proxy")
                    return@runOnUiThread
                }
                if (proxyBusy) {
                    if (pendingProxy != wanted) {
                        invoke.reject("page exit mismatched while a proxy is being installed")
                        return@runOnUiThread
                    }
                    pendingOpens.add(invoke to { openRecord(invoke, args, wanted, args.url) })
                    return@runOnUiThread
                }
                if (wanted != activeProxy) {
                    if (records.isNotEmpty()) {
                        invoke.reject("page exit mismatched; close pages before switching proxy")
                        return@runOnUiThread
                    }
                    installProxy(wanted) { openRecord(invoke, args, wanted, args.url) }
                    return@runOnUiThread
                }
                openRecord(invoke, args, wanted, args.url)
            } catch (e: Exception) {
                Log.e(TAG, "openPage failed", e)
                invoke.reject(e.message ?: "page open failed")
            }
        }
    }

    @Command
    fun movePage(invoke: Invoke) {
        val args = invoke.parseArgs(MovePageArgs::class.java)
        activity.runOnUiThread {
            try {
                records[args.tab]?.let { place(it, args.x, args.y, args.w, args.h) }
                invoke.resolve(JSObject())
            } catch (e: Exception) {
                invoke.reject(e.message ?: "page move failed")
            }
        }
    }

    @Command
    fun hidePage(invoke: Invoke) {
        val args = invoke.parseArgs(PageTabArgs::class.java)
        activity.runOnUiThread {
            try {
                records[args.tab]?.let {
                    it.visible = false
                    it.view.visibility = View.GONE
                }
                mainWeb?.requestFocus()
                invoke.resolve(JSObject())
            } catch (e: Exception) {
                invoke.reject(e.message ?: "page hide failed")
            }
        }
    }

    @Command
    fun showPage(invoke: Invoke) {
        val args = invoke.parseArgs(PageTabArgs::class.java)
        activity.runOnUiThread {
            try {
                records[args.tab]?.let {
                    it.visible = true
                    if (!it.failed) {
                        it.view.visibility = View.VISIBLE
                        it.view.bringToFront()
                        it.view.requestFocus()
                    }
                }
                invoke.resolve(JSObject())
            } catch (e: Exception) {
                invoke.reject(e.message ?: "page show failed")
            }
        }
    }

    @Command
    fun closePage(invoke: Invoke) {
        val args = invoke.parseArgs(PageTabArgs::class.java)
        activity.runOnUiThread {
            try {
                val record = records.remove(args.tab)
                if (record != null) {
                    record.visible = false
                    (record.view.parent as? ViewGroup)?.removeView(record.view)
                    record.view.stopLoading()
                    record.view.loadUrl("about:blank")
                    record.view.destroy()
                }
                val borrowedLeft = records.values.any { it.proxy != null }
                if (!borrowedLeft && activeProxy != null) {
                    if (proxyBusy) {
                        invoke.reject("page proxy is busy")
                        return@runOnUiThread
                    }
                    proxyBusy = true
                    ProxyController.getInstance().clearProxyOverride(mainExecutor, Runnable {
                        proxyBusy = false
                        activeProxy = null
                        invoke.resolve(JSObject())
                    })
                } else {
                    invoke.resolve(JSObject())
                }
            } catch (e: Exception) {
                invoke.reject(e.message ?: "page close failed")
            }
        }
    }

    @Command
    fun pageSteps(invoke: Invoke) {
        val args = invoke.parseArgs(PageTabArgs::class.java)
        activity.runOnUiThread {
            try {
                val out = JSObject()
                val record = records[args.tab]
                out.put("present", record != null)
                if (record != null) {
                    out.put("back", record.view.canGoBack())
                    out.put("forward", record.view.canGoForward())
                } else {
                    out.put("back", false)
                    out.put("forward", false)
                }
                invoke.resolve(out)
            } catch (e: Exception) {
                invoke.reject(e.message ?: "page steps failed")
            }
        }
    }

    @Command
    fun pageStep(invoke: Invoke) {
        val args = invoke.parseArgs(PageStepArgs::class.java)
        activity.runOnUiThread {
            try {
                val record = records[args.tab]
                if (record == null) {
                    invoke.reject("no page for tab")
                    return@runOnUiThread
                }
                val view = record.view
                when (args.way) {
                    "back" -> if (view.canGoBack()) view.goBack()
                    "forward" -> if (view.canGoForward()) view.goForward()
                    "reload", "retry", "pass" -> view.reload()
                    "stop" -> {
                        view.stopLoading()
                        nativePageEvent(args.tab, "cancel", "")
                    }
                    else -> {
                        invoke.reject("no such native navigation control: ${args.way}")
                        return@runOnUiThread
                    }
                }
                invoke.resolve(JSObject())
            } catch (e: Exception) {
                invoke.reject(e.message ?: "page step failed")
            }
        }
    }
}
