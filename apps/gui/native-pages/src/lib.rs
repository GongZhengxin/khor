//! Rust side of the Android native page adapter (C2).
//!
//! A page is an ordinary Android `WebView` owned by `KhorPagesPlugin`, laid
//! over Tauri's main WebView. This crate only carries validated operations and
//! never gives the external page Tauri's JavaScript bridge: the plugin's
//! `load(webView)` stores the host container, and pages are fresh WebViews.
//!
//! The single-exit broker in the frontend closes pages and drops borrows
//! before calling here with a different proxy. Rust still refuses a mismatched
//! proxy so a race cannot silently move a page to another exit.

#[cfg(target_os = "android")]
struct Pages<R: tauri::Runtime>(tauri::plugin::PluginHandle<R>);

#[cfg(target_os = "android")]
use tauri::Manager;

#[cfg(target_os = "android")]
type EventSink = Box<dyn Fn(&str, &str, &str) + Send + Sync + 'static>;

/// The Tauri app handle captured at plugin setup; Kotlin's WebView callbacks
/// enter through `nativePageEvent` (JNI) and leave through `emit_to("main")`.
#[cfg(target_os = "android")]
static EVENT_SINK: std::sync::OnceLock<std::sync::Mutex<EventSink>> = std::sync::OnceLock::new();

pub fn init<R: tauri::Runtime>() -> tauri::plugin::TauriPlugin<R> {
    tauri::plugin::Builder::new("khor-pages")
        .setup(|_app, _api| {
            #[cfg(target_os = "android")]
            {
                let handle = _api.register_android_plugin("cloud.khor.pages", "KhorPagesPlugin")?;
                _app.manage(Pages(handle));
                let events = _app.clone();
                let _ = EVENT_SINK.set(std::sync::Mutex::new(Box::new(
                    move |tab: &str, kind: &str, text: &str| {
                        use tauri::Emitter;
                        let event = match kind {
                            "title" => "page:title",
                            "went" => "page:went",
                            "steps" => "page:steps",
                            _ => return,
                        };
                        let _ = events.emit_to(
                            "main",
                            event,
                            serde_json::json!({ "tab": tab, "text": text }),
                        );
                    },
                )));
            }
            Ok(())
        })
        .build()
}

/// Kotlin's `private external fun nativePageEvent(tab, kind, text)` lands
/// here. Only live page WebViews call it; the payload is addressed to the
/// main face, never broadcast to the external page.
#[cfg(target_os = "android")]
#[unsafe(no_mangle)]
pub extern "system" fn Java_cloud_khor_pages_KhorPagesPlugin_nativePageEvent(
    mut env: jni::JNIEnv,
    _this: jni::objects::JObject,
    tab: jni::objects::JString,
    kind: jni::objects::JString,
    text: jni::objects::JString,
) {
    let Ok(tab) = env.get_string(&tab).map(String::from) else {
        return;
    };
    let Ok(kind) = env.get_string(&kind).map(String::from) else {
        return;
    };
    let Ok(text) = env.get_string(&text).map(String::from) else {
        return;
    };
    if let Some(sink) = EVENT_SINK.get()
        && let Ok(sink) = sink.lock()
    {
        sink(&tab, &kind, &text);
    }
}

/// Opens (or re-opens) one tab's page over the main WebView. `proxy` is
/// `Some("host:port")` for a borrowed exit and `None` for direct.
/// Bounds are CSS pixels from the face; Kotlin converts with display density.
#[cfg(target_os = "android")]
#[allow(clippy::too_many_arguments)]
pub async fn open<R: tauri::Runtime>(
    app: &tauri::AppHandle<R>,
    tab: &str,
    url: &str,
    proxy: Option<&str>,
    agent: Option<&str>,
    shim: Option<&str>,
    x: f64,
    y: f64,
    w: f64,
    h: f64,
) -> Result<(), String> {
    app.state::<Pages<R>>()
        .0
        .run_mobile_plugin_async::<serde_json::Value>(
            "openPage",
            serde_json::json!({
                "tab": tab,
                "url": url,
                "proxy": proxy,
                "agent": agent,
                "shim": shim,
                "x": x,
                "y": y,
                "w": w,
                "h": h,
            }),
        )
        .await
        .map(|_| ())
        .map_err(|e| e.to_string())
}

#[cfg(target_os = "android")]
pub fn move_page<R: tauri::Runtime>(
    app: &tauri::AppHandle<R>,
    tab: &str,
    x: f64,
    y: f64,
    w: f64,
    h: f64,
) -> Result<(), String> {
    app.state::<Pages<R>>()
        .0
        .run_mobile_plugin::<serde_json::Value>(
            "movePage",
            serde_json::json!({"tab": tab, "x": x, "y": y, "w": w, "h": h}),
        )
        .map(|_| ())
        .map_err(|e| e.to_string())
}

#[cfg(target_os = "android")]
pub fn hide_page<R: tauri::Runtime>(app: &tauri::AppHandle<R>, tab: &str) -> Result<(), String> {
    app.state::<Pages<R>>()
        .0
        .run_mobile_plugin::<serde_json::Value>("hidePage", serde_json::json!({"tab": tab}))
        .map(|_| ())
        .map_err(|e| e.to_string())
}

#[cfg(target_os = "android")]
pub fn show_page<R: tauri::Runtime>(app: &tauri::AppHandle<R>, tab: &str) -> Result<(), String> {
    app.state::<Pages<R>>()
        .0
        .run_mobile_plugin::<serde_json::Value>("showPage", serde_json::json!({"tab": tab}))
        .map(|_| ())
        .map_err(|e| e.to_string())
}

#[cfg(target_os = "android")]
pub fn close_page<R: tauri::Runtime>(app: &tauri::AppHandle<R>, tab: &str) -> Result<(), String> {
    app.state::<Pages<R>>()
        .0
        .run_mobile_plugin::<serde_json::Value>("closePage", serde_json::json!({"tab": tab}))
        .map(|_| ())
        .map_err(|e| e.to_string())
}

/// Whether this tab has a live page and its own back/forward history flags.
/// `None` means no page exists for the tab (not "both false").
#[cfg(target_os = "android")]
pub struct Steps {
    pub back: bool,
    pub forward: bool,
}

#[cfg(target_os = "android")]
pub async fn steps<R: tauri::Runtime>(
    app: &tauri::AppHandle<R>,
    tab: &str,
) -> Result<Option<Steps>, String> {
    let value = app
        .state::<Pages<R>>()
        .0
        .run_mobile_plugin_async::<serde_json::Value>("pageSteps", serde_json::json!({"tab": tab}))
        .await
        .map_err(|e| e.to_string())?;
    if value.get("present").and_then(serde_json::Value::as_bool) != Some(true) {
        return Ok(None);
    }
    Ok(Some(Steps {
        back: value.get("back").and_then(serde_json::Value::as_bool).unwrap_or(false),
        forward: value.get("forward").and_then(serde_json::Value::as_bool).unwrap_or(false),
    }))
}

#[cfg(target_os = "android")]
pub fn step<R: tauri::Runtime>(
    app: &tauri::AppHandle<R>,
    tab: &str,
    way: &str,
) -> Result<(), String> {
    app.state::<Pages<R>>()
        .0
        .run_mobile_plugin::<serde_json::Value>(
            "pageStep",
            serde_json::json!({"tab": tab, "way": way}),
        )
        .map(|_| ())
        .map_err(|e| e.to_string())
}
