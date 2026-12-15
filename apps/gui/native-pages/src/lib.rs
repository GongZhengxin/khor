//! Rust side of the Android native page adapter (C2 MVP).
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

pub fn init<R: tauri::Runtime>() -> tauri::plugin::TauriPlugin<R> {
    tauri::plugin::Builder::new("khor-pages")
        .setup(|_app, _api| {
            #[cfg(target_os = "android")]
            {
                use tauri::Manager;
                let handle = _api.register_android_plugin("cloud.khor.pages", "KhorPagesPlugin")?;
                _app.manage(Pages(handle));
            }
            Ok(())
        })
        .build()
}

/// Opens (or re-opens) one tab's page over the main WebView. `proxy` is
/// `Some("http://host:port")` for a borrowed exit and `None` for direct.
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
