package io.github.colehank.khor

import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.system.Os
import android.webkit.WebView
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge

class MainActivity : TauriActivity() {
  private var content: WebView? = null

  private val systemBack = object : OnBackPressedCallback(true) {
    override fun handleOnBackPressed() {
      val view = content
      if (view == null) {
        moveTaskToBack(true)
        return
      }
      // The page owns the navigation model; ask it first. `true` means it
      // moved (closed a sheet, left a detail page, opened a previous tab),
      // so the task stays in front. At the root, back backgrounds the task
      // instead of destroying the WebView and its in-memory sessions.
      view.evaluateJavascript(
        "(function(){try{return !!(window.__khorAndroidBack && window.__khorAndroidBack());}catch(e){return false;}})()",
      ) { handled ->
        if (handled != "true") {
          moveTaskToBack(true)
        }
      }
    }
  }

  override fun onCreate(savedInstanceState: Bundle?) {
    installAndroidEnvironment()
    enableEdgeToEdge()
    super.onCreate(savedInstanceState)
    onBackPressedDispatcher.addCallback(this, systemBack)
  }

  override fun onWebViewCreate(webView: WebView) {
    content = webView
    super.onWebViewCreate(webView)
  }

  /**
   * Rust starts inside [super.onCreate]. These variables are the Android
   * equivalent of the iOS sandbox: HOME points at this app's private files
   * directory, and the platform identity is handed over rather than read
   * through a JNI bridge that khor-node does not otherwise need.
   */
  private fun installAndroidEnvironment() {
    val home = filesDir.absolutePath
    Os.setenv("HOME", home, true)
    Os.setenv("KHOR_HOME", home, true)
    val language = resources.configuration.locales[0].toLanguageTag().replace('-', '_')
    if (language.isNotEmpty()) {
      Os.setenv("LANG", language, true)
    }
    val device = Build.MODEL.trim().take(64)
    if (device.isNotEmpty()) {
      Os.setenv("KHOR_NAME", device, true)
    }
    val androidId = try {
      Settings.Secure.getString(contentResolver, Settings.Secure.ANDROID_ID)
    } catch (_: Throwable) {
      null
    }
    if (!androidId.isNullOrBlank()) {
      Os.setenv("KHOR_ANDROID_ID", androidId, true)
    }
  }
}
