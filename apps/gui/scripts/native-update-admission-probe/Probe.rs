use khor_gui_core::updates::UpdateBlocker;
use std::{
    collections::{BTreeMap, BTreeSet},
    sync::{Arc, Mutex},
    time::Duration,
};
use tauri::{Listener, Manager, WebviewUrl, WebviewWindowBuilder};
#[path = "@MAIN_WINDOW@"]
mod main_window;
#[path = "@ADMISSION@"]
mod update_admission;
use update_admission::UpdateAdmission;

#[derive(Default)]
struct Probe {
    admission: Arc<UpdateAdmission>,
    silent: Mutex<BTreeSet<String>>,
    received: Mutex<BTreeMap<String, usize>>,
    errors: Mutex<Vec<String>>,
}

fn checkpoint(view: tauri::Webview, probe: Arc<Probe>) {
    let label = view.label().to_owned();
    let evaluate = view.clone();
    view.listen("app-update:prepare", move |event| {
        *probe
            .received
            .lock()
            .unwrap()
            .entry(label.clone())
            .or_default() += 1;
        if probe.silent.lock().unwrap().contains(&label) {
            return;
        }
        let nonce = serde_json::from_str::<serde_json::Value>(event.payload()).unwrap()["nonce"]
            .as_str()
            .unwrap()
            .to_owned();
        let state = probe.clone();
        let owner = label.clone();
        let error_state = probe.clone();
        if let Err(error) =
            evaluate.eval_with_callback("window.__probeBlockers || []", move |json| {
                match serde_json::from_str::<Vec<UpdateBlocker>>(&json) {
                    Ok(blockers) => {
                        if let Err(error) = state.admission.reply(&owner, &nonce, blockers) {
                            state.errors.lock().unwrap().push(error);
                        }
                    }
                    Err(error) => state
                        .errors
                        .lock()
                        .unwrap()
                        .push(format!("WK checkpoint {owner}: {error}: {json}")),
                }
            })
        {
            error_state.errors.lock().unwrap().push(error.to_string());
        }
    });
}

async fn js(app: &tauri::AppHandle, label: &str, script: &str) -> Result<String, String> {
    let (tx, rx) = tokio::sync::oneshot::channel();
    let tx = Mutex::new(Some(tx));
    app.get_webview(label)
        .ok_or(format!("missing real webview {label}"))?
        .eval_with_callback(script.to_owned(), move |value| {
            if let Some(tx) = tx.lock().unwrap().take() {
                let _ = tx.send(value);
            }
        })
        .map_err(|e| e.to_string())?;
    tokio::time::timeout(Duration::from_secs(10), rx)
        .await
        .map_err(|e| e.to_string())?
        .map_err(|e| e.to_string())
}
fn check(value: bool, reason: &str) -> Result<(), String> {
    if value { Ok(()) } else { Err(reason.into()) }
}
async fn probe(app: tauri::AppHandle, state: Arc<Probe>) -> Result<serde_json::Value, String> {
    // Real Wry/WK windows exist before the test starts; this invariant proves
    // the exact Tauri API distinction behind the production regression.
    check(app.windows().contains_key("main"), "native main absent")?;
    check(
        !app.webview_windows().contains_key("main"),
        "main did not become multi-webview",
    )?;
    for label in ["main", "settings", "page:browser", "code:editor"] {
        let mut ready = false;
        for _ in 0..100 {
            if js(&app, label, "document.readyState").await? == "\"complete\"" {
                ready = true;
                break;
            }
            tokio::time::sleep(Duration::from_millis(20)).await;
        }
        check(ready, "actual WK document did not become ready")?;
    }
    let settings_events = Arc::new(Mutex::new(0usize));
    let events = settings_events.clone();
    let main = app.get_webview("main").unwrap();
    let listener = main.listen("settings:open", move |_| *events.lock().unwrap() += 1);
    main_window::show_settings_for(&app, Some("about".into()), None).map_err(|e| e.to_string())?;
    check(
        *settings_events.lock().unwrap() == 1,
        "settings did not reach the multi-webview main",
    )?;
    main.unlisten(listener);
    let editor = match state.admission.prepare(&app, false).await {
        Err(failure) => failure,
        Ok(_) => return Err("unclosed editor admitted restart".into()),
    };
    check(
        editor.detail.contains("code:editor"),
        "editor diagnosis lost label",
    )?;
    check(
        app.get_window("code:editor").is_some(),
        "preparation closed the editor",
    )?;
    check(
        state.received.lock().unwrap().is_empty(),
        "editor rejection checkpointed prematurely",
    )?;
    let (tx, rx) = tokio::sync::oneshot::channel();
    let handle = app.clone();
    app.run_on_main_thread(move || {
        let result = handle
            .get_window("code:editor")
            .unwrap()
            .close()
            .map_err(|e| e.to_string());
        let _ = tx.send(result);
    })
    .map_err(|e| e.to_string())?;
    rx.await.map_err(|e| e.to_string())??;
    // Membership removal is asynchronous even though close was dispatched.
    for _ in 0..100 {
        if app.get_window("code:editor").is_none() {
            break;
        }
        tokio::time::sleep(Duration::from_millis(20)).await;
    }
    js(
        &app,
        "main",
        "window.__probeBlockers=['unsaved-files']; true",
    )
    .await?;
    let blocked = match state.admission.prepare(&app, false).await {
        Err(failure) => failure,
        Ok(_) => return Err("multi-webview main's unsaved content was omitted".into()),
    };
    check(
        blocked.blocked.contains(&UpdateBlocker::UnsavedFiles),
        "main blocker missing",
    )?;
    check(
        blocked
            .detail
            .contains(khor_catalog::gui::update_window_main()),
        "main blocker lost window name",
    )?;
    js(&app, "main", "window.__probeBlockers=[]; true").await?;
    state.silent.lock().unwrap().insert("settings".into());
    let started = std::time::Instant::now();
    let timed = match state.admission.prepare(&app, false).await {
        Err(failure) => failure,
        Ok(_) => return Err("silent legacy settings window admitted restart".into()),
    };
    check(
        started.elapsed() >= Duration::from_secs(5),
        "production timeout was shortened",
    )?;
    check(
        timed
            .detail
            .contains(khor_catalog::gui::update_window_settings()),
        "timeout lost settings window",
    )?;
    check(
        !timed
            .detail
            .contains(khor_catalog::gui::update_window_main()),
        "ready main falsely diagnosed as timeout",
    )?;
    state.silent.lock().unwrap().clear();
    // Unchanged production admission must release failed preparations and a
    // successful permit; two retries exercise both release paths.
    for _ in 0..2 {
        let permit = state
            .admission
            .prepare(&app, false)
            .await
            .map_err(|failure| failure.detail)?;
        drop(permit);
    }
    check(
        state.errors.lock().unwrap().is_empty(),
        "real WK/Tauri checkpoint bridge error",
    )?;
    let received = state.received.lock().unwrap().clone();
    check(
        received.get("main").copied().unwrap_or(0) >= 4,
        "main never checkpointed",
    )?;
    check(
        received.get("settings").copied().unwrap_or(0) >= 4,
        "legacy settings never checkpointed",
    )?;
    Ok(
        serde_json::json!({"passed":true,"real_runtime":"Tauri/Wry/WKWebView","received":received,"checks":["main owns browser child","settings opens on native main","editor explicit close","main unsaved blocker","legacy settings timeout","failed preparation retry","permit drop retry"]}),
    )
}
fn main() {
    let out = std::env::args().nth(1).expect("report path");
    let mut context = tauri::test::mock_context(tauri::test::noop_assets());
    context.config_mut().identifier = "io.khor.update-admission-probe".into();
    let app = tauri::Builder::default()
        .setup(move |app| {
            let state = Arc::new(Probe::default());
            let url = || WebviewUrl::External("about:blank".parse().unwrap());
            WebviewWindowBuilder::new(app, "main", url())
                .title("Isolated update admission")
                .inner_size(700., 500.)
                .build()?;
            app.get_window("main").unwrap().add_child(
                tauri::webview::WebviewBuilder::new("page:browser", url()),
                tauri::LogicalPosition::new(350., 0.),
                tauri::LogicalSize::new(300., 300.),
            )?;
            WebviewWindowBuilder::new(app, "settings", url())
                .title("Legacy isolated settings")
                .build()?;
            WebviewWindowBuilder::new(app, "code:editor", url())
                .title("Disposable unclosed editor")
                .build()?;
            for label in ["main", "settings"] {
                checkpoint(app.get_webview(label).unwrap(), state.clone());
            }
            let handle = app.handle().clone();
            tauri::async_runtime::spawn(async move {
                let result = probe(handle.clone(), state).await;
                let passed = result.is_ok();
                let report = result
                    .unwrap_or_else(|error| serde_json::json!({"passed":false,"error":error}));
                std::fs::write(&out, serde_json::to_vec_pretty(&report).unwrap()).unwrap();
                println!("{report}");
                handle.exit(if passed { 0 } else { 1 });
            });
            Ok(())
        })
        .build(context)
        .expect("build isolated real Wry app");
    let code = app.run_return(|_, _| {});
    std::process::exit(code);
}
