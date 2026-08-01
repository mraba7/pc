// Android ExoPlayer (Media3) playback backend — the native, hardware-decoded
// counterpart to the desktop mpv backends (mpv.rs + mpv_render_mac.rs /
// mpv_render_linux.rs) and a sibling to the html5 bridge. Real video decode,
// HDR10/HDR10+/Dolby Vision, and Atmos/DTS-HD/TrueHD passthrough all happen
// on the Kotlin side (gen/android/app/src/main/java/app/harbor/player/
// ExoPlayerController.kt + HarborPlayerPlugin.kt); this module is the Rust
// <-> Kotlin bridge, mirroring the frontend's exo_* invoke calls
// (src/lib/player/exoplayer.ts) the same way mpv.rs mirrors mpv.ts.
//
// Written and reviewed without a real Android device/emulator or Android
// SDK/NDK available in the sandbox this was built in (see
// src-tauri/gen/android/ANDROID_SETUP.md). The mobile-plugin registration
// mechanics below (`register_android_plugin`, `run_mobile_plugin`) follow
// Tauri 2's documented mobile plugin pattern as closely as I could without a
// way to compile-check it — confirm these two calls against whatever
// `tauri` crate version is actually resolved before relying on this file;
// the command bodies themselves (argument shapes, error handling) are the
// part I'm confident in independent of that.

use serde::{Deserialize, Serialize};
use std::collections::HashMap;
use tauri::{
    plugin::{Builder as PluginBuilder, PluginApi, PluginHandle, TauriPlugin},
    AppHandle, Manager, Runtime, Wry,
};

#[derive(Debug, Serialize, Deserialize)]
pub struct ExoProbe {
    pub available: bool,
    pub error: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ExoSub {
    pub url: String,
    pub lang: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ExoLoadArgs {
    pub url: String,
    pub start_at_sec: Option<f64>,
    pub is_live: bool,
    pub headers: Option<HashMap<String, String>>,
    pub subtitles: Option<Vec<ExoSub>>,
}

#[derive(Debug, Clone, Copy, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ExoGeometry {
    pub css_left: f64,
    pub css_top: f64,
    pub css_width: f64,
    pub css_height: f64,
    pub css_view_w: f64,
    pub css_view_h: f64,
}

const PLUGIN_IDENTIFIER: &str = "app.harbor.player";
// Fully-qualified Kotlin class implementing app.tauri.plugin.Plugin, placed
// directly in the app module (gen/android/app/src/main/java/app/harbor/
// player/HarborPlayerPlugin.kt) rather than a separately published Tauri
// plugin crate+Gradle-module — the simpler of the two supported patterns,
// chosen because this plugin is Harbor-specific and not meant for reuse.
const PLUGIN_CLASS: &str = "app.harbor.player.HarborPlayerPlugin";

struct ExoPlayerHandle(PluginHandle<Wry>);

pub fn init() -> TauriPlugin<Wry> {
    PluginBuilder::new("harbor-player")
        .setup(|app, api: PluginApi<Wry, ()>| {
            let handle = api.register_android_plugin(PLUGIN_IDENTIFIER, PLUGIN_CLASS)?;
            app.manage(ExoPlayerHandle(handle));
            Ok(())
        })
        .build()
}

fn handle(app: &AppHandle) -> Result<tauri::State<'_, ExoPlayerHandle>, String> {
    app.try_state::<ExoPlayerHandle>()
        .ok_or_else(|| "harbor-player plugin not registered".to_string())
}

#[derive(Serialize)]
struct Empty {}

#[tauri::command]
pub async fn exo_probe(app: AppHandle) -> ExoProbe {
    let h = match handle(&app) {
        Ok(h) => h,
        Err(e) => return ExoProbe { available: false, error: Some(e) },
    };
    h.0.run_mobile_plugin::<ExoProbe>("probe", Empty {})
        .unwrap_or_else(|e| ExoProbe {
            available: false,
            error: Some(e.to_string()),
        })
}

#[tauri::command]
pub async fn exo_load(app: AppHandle, args: ExoLoadArgs) -> Result<(), String> {
    handle(&app)?
        .0
        .run_mobile_plugin::<()>("load", args)
        .map_err(|e| e.to_string())
}

#[tauri::command]
pub async fn exo_play(app: AppHandle) -> Result<(), String> {
    handle(&app)?
        .0
        .run_mobile_plugin::<()>("play", Empty {})
        .map_err(|e| e.to_string())
}

#[tauri::command]
pub async fn exo_pause(app: AppHandle) -> Result<(), String> {
    handle(&app)?
        .0
        .run_mobile_plugin::<()>("pause", Empty {})
        .map_err(|e| e.to_string())
}

#[tauri::command]
pub async fn exo_stop(app: AppHandle) -> Result<(), String> {
    handle(&app)?
        .0
        .run_mobile_plugin::<()>("stop", Empty {})
        .map_err(|e| e.to_string())
}

#[derive(Serialize)]
struct SeekArgs {
    sec: f64,
}

#[tauri::command]
pub async fn exo_seek(app: AppHandle, sec: f64) -> Result<(), String> {
    handle(&app)?
        .0
        .run_mobile_plugin::<()>("seek", SeekArgs { sec })
        .map_err(|e| e.to_string())
}

#[derive(Serialize)]
struct VolumeArgs {
    v: f64,
}

#[tauri::command]
pub async fn exo_set_volume(app: AppHandle, v: f64) -> Result<(), String> {
    handle(&app)?
        .0
        .run_mobile_plugin::<()>("setVolume", VolumeArgs { v })
        .map_err(|e| e.to_string())
}

#[derive(Serialize)]
struct MutedArgs {
    m: bool,
}

#[tauri::command]
pub async fn exo_set_muted(app: AppHandle, m: bool) -> Result<(), String> {
    handle(&app)?
        .0
        .run_mobile_plugin::<()>("setMuted", MutedArgs { m })
        .map_err(|e| e.to_string())
}

#[derive(Serialize)]
struct RateArgs {
    r: f64,
}

#[tauri::command]
pub async fn exo_set_rate(app: AppHandle, r: f64) -> Result<(), String> {
    handle(&app)?
        .0
        .run_mobile_plugin::<()>("setRate", RateArgs { r })
        .map_err(|e| e.to_string())
}

#[derive(Serialize)]
struct TrackIdArgs {
    id: String,
}

#[tauri::command]
pub async fn exo_set_audio_track(app: AppHandle, id: String) -> Result<(), String> {
    handle(&app)?
        .0
        .run_mobile_plugin::<()>("setAudioTrack", TrackIdArgs { id })
        .map_err(|e| e.to_string())
}

#[derive(Serialize)]
struct SubtitleTrackArgs {
    id: Option<String>,
}

#[tauri::command]
pub async fn exo_set_subtitle_track(app: AppHandle, id: Option<String>) -> Result<(), String> {
    handle(&app)?
        .0
        .run_mobile_plugin::<()>("setSubtitleTrack", SubtitleTrackArgs { id })
        .map_err(|e| e.to_string())
}

#[derive(Serialize)]
struct AddSubtitleArgs {
    url: String,
    lang: Option<String>,
    title: Option<String>,
    select: Option<bool>,
}

#[tauri::command]
pub async fn exo_add_subtitle(
    app: AppHandle,
    url: String,
    lang: Option<String>,
    title: Option<String>,
    select: Option<bool>,
) -> Result<(), String> {
    handle(&app)?
        .0
        .run_mobile_plugin::<()>(
            "addSubtitle",
            AddSubtitleArgs {
                url,
                lang,
                title,
                select,
            },
        )
        .map_err(|e| e.to_string())
}

#[tauri::command]
pub async fn exo_set_geometry(app: AppHandle, geom: ExoGeometry) -> Result<(), String> {
    handle(&app)?
        .0
        .run_mobile_plugin::<()>("setGeometry", geom)
        .map_err(|e| e.to_string())
}

#[derive(Serialize)]
struct ScreenshotArgs {
    path: String,
}

#[derive(Deserialize)]
struct ScreenshotResult {
    path: String,
}

#[tauri::command]
pub async fn exo_screenshot(app: AppHandle, path: String) -> Result<String, String> {
    handle(&app)?
        .0
        .run_mobile_plugin::<ScreenshotResult>("screenshot", ScreenshotArgs { path })
        .map(|r| r.path)
        .map_err(|e| e.to_string())
}

#[derive(Serialize)]
struct MediaInfoArgs {
    title: String,
    artist: Option<String>,
    artwork: Option<String>,
}

#[tauri::command]
pub async fn exo_set_media_info(
    app: AppHandle,
    title: String,
    artist: Option<String>,
    artwork: Option<String>,
) -> Result<(), String> {
    handle(&app)?
        .0
        .run_mobile_plugin::<()>(
            "setMediaInfo",
            MediaInfoArgs {
                title,
                artist,
                artwork,
            },
        )
        .map_err(|e| e.to_string())
}
