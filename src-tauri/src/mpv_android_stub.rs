// Android stand-in for `mpv.rs`.
//
// Harbor's native player embeds libmpv directly (see `mpv.rs`), which has no
// Android build in this project (Android's WebView/SurfaceView compositing
// model differs from the desktop OpenGL-render-API + transparent-webview
// trick used on macOS/Linux, and libmpv itself isn't cross-compiled for
// `aarch64-linux-android` here). Android playback goes through the existing
// html5 (hls.js/mpegts.js) `PlayerBridge` implementation instead, which has
// no native dependency — see `src/lib/player/html5/bridge.ts` and the engine
// selection in `src/views/player/player-utils.ts`.
//
// This module exists only so `lib.rs`'s `generate_handler!` list and
// `.manage(MpvState::new())` call compile unchanged across all platforms.
// Every command here is unreachable in normal operation on Android (the
// frontend never selects the mpv engine there) and returns an explicit
// error if invoked. Building real native HDR10+/Dolby Vision/Atmos-passthrough
// playback for Android (an ExoPlayer/Media3 Tauri plugin) is tracked as
// follow-up work, not attempted here.

use serde::{Deserialize, Serialize};
use serde_json::Value;
use tauri::{AppHandle, State};

const UNAVAILABLE: &str = "Native mpv playback is not available on Android; this build uses the html5 player engine instead.";

#[derive(Debug, Serialize, Deserialize)]
pub struct MpvProbe {
    pub available: bool,
    pub binary: Option<String>,
    pub version: Option<String>,
    pub error: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct MpvSub {
    pub url: String,
    pub lang: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct MpvStartArgs {
    pub url: String,
    pub start_at_sec: Option<f64>,
    pub subtitles: Option<Vec<MpvSub>>,
    pub anime4k: Option<bool>,
    pub hdr_to_sdr: Option<bool>,
    pub rtx_hdr: Option<bool>,
    pub embed: Option<bool>,
    pub anime4k_shaders: Option<Vec<String>>,
    pub d3d11_flip: Option<bool>,
    pub mac_edr: Option<bool>,
    pub is_live: Option<bool>,
    pub headers: Option<std::collections::HashMap<String, String>>,
    pub extra_options: Option<String>,
}

#[derive(Debug, Clone, Copy, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct MpvGeometry {
    pub css_left: f64,
    pub css_top: f64,
    pub css_width: f64,
    pub css_height: f64,
    pub css_view_w: f64,
    pub css_view_h: f64,
}

#[derive(Debug, Serialize, Deserialize)]
pub struct AudioDevice {
    pub name: String,
    pub description: String,
}

#[derive(Debug, Serialize, Deserialize)]
pub struct GifResult {
    pub path: String,
    pub frames: u32,
}

#[derive(Debug, Serialize, Deserialize)]
pub struct ClipResult {
    pub path: String,
    pub duration: f64,
}

pub struct MpvState;

impl MpvState {
    pub fn new() -> Self {
        Self
    }
}

impl Default for MpvState {
    fn default() -> Self {
        Self::new()
    }
}

#[tauri::command]
pub async fn mpv_probe(_app: AppHandle) -> MpvProbe {
    MpvProbe {
        available: false,
        binary: None,
        version: None,
        error: Some(UNAVAILABLE.to_string()),
    }
}

#[tauri::command]
pub async fn mpv_audio_devices(_state: State<'_, MpvState>) -> Result<Vec<AudioDevice>, String> {
    Ok(Vec::new())
}

#[tauri::command]
pub async fn mpv_start(
    _app: AppHandle,
    _state: State<'_, MpvState>,
    _args: MpvStartArgs,
) -> Result<(), String> {
    Err(UNAVAILABLE.to_string())
}

#[tauri::command]
pub async fn mpv_command(_state: State<'_, MpvState>, _cmd: Vec<Value>) -> Result<(), String> {
    Err(UNAVAILABLE.to_string())
}

#[tauri::command]
pub async fn mpv_set_property(
    _state: State<'_, MpvState>,
    _name: String,
    _value: Value,
) -> Result<(), String> {
    Err(UNAVAILABLE.to_string())
}

#[tauri::command]
pub async fn mpv_get_property(_state: State<'_, MpvState>, _name: String) -> Result<Value, String> {
    Err(UNAVAILABLE.to_string())
}

#[tauri::command]
pub async fn mpv_set_geometry(
    _app: AppHandle,
    _state: State<'_, MpvState>,
    _geom: MpvGeometry,
) -> Result<(), String> {
    Ok(())
}

#[tauri::command]
pub fn mpv_export_log(_app: AppHandle) -> Result<String, String> {
    Err(UNAVAILABLE.to_string())
}

#[tauri::command]
pub async fn mpv_force_below(_app: AppHandle) -> Result<(), String> {
    Ok(())
}

#[tauri::command]
pub async fn mpv_set_hdr_stage(_app: AppHandle, _active: bool) -> Result<(), String> {
    Ok(())
}

#[tauri::command]
pub async fn display_hdr_active(_app: AppHandle) -> Result<bool, String> {
    Ok(false)
}

#[tauri::command]
pub async fn mpv_save_screenshot(
    _state: State<'_, MpvState>,
    _path: String,
) -> Result<String, String> {
    Err(UNAVAILABLE.to_string())
}

#[tauri::command]
pub async fn mpv_gif_start(_state: State<'_, MpvState>) -> Result<(), String> {
    Err(UNAVAILABLE.to_string())
}

#[tauri::command]
pub async fn mpv_gif_abort() -> Result<(), String> {
    Ok(())
}

#[tauri::command]
pub async fn mpv_gif_stop(_out_path: String) -> Result<GifResult, String> {
    Err(UNAVAILABLE.to_string())
}

#[tauri::command]
pub async fn mpv_clip_save(
    _state: State<'_, MpvState>,
    _with_subs: bool,
    _before_sec: f64,
    _out_path: String,
) -> Result<ClipResult, String> {
    Err(UNAVAILABLE.to_string())
}

#[tauri::command]
pub async fn mpv_screenshot_data_url(_state: State<'_, MpvState>) -> Result<String, String> {
    Err(UNAVAILABLE.to_string())
}

#[tauri::command]
pub async fn mpv_on_pip_changed(
    _app: AppHandle,
    _state: State<'_, MpvState>,
    _entering: bool,
) -> Result<(), String> {
    Ok(())
}

#[tauri::command]
pub async fn mpv_sub_add(
    _state: State<'_, MpvState>,
    _url: String,
    _lang: Option<String>,
    _title: Option<String>,
    _select: Option<bool>,
) -> Result<(), String> {
    Err(UNAVAILABLE.to_string())
}

// Unlike the other commands here, subtitle download has no mpv/libmpv
// dependency in the real implementation (`mpv.rs`'s `sub_download`) — it's
// a plain HTTP fetch. It's stubbed for now only because it shares helper
// functions private to `mpv.rs`; hoisting those into a shared module so this
// works on Android too is good, low-risk follow-up work.
#[tauri::command]
pub async fn sub_download(
    _url: String,
    _format: Option<String>,
    _encoding: Option<String>,
    _lang: Option<String>,
) -> Result<String, String> {
    Err(UNAVAILABLE.to_string())
}

#[tauri::command]
pub async fn mpv_stop(_app: AppHandle, _state: State<'_, MpvState>) -> Result<(), String> {
    Ok(())
}
