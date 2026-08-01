// Non-Android stand-in for `exoplayer_android.rs`.
//
// ExoPlayer/Media3 is Android-only. On every other platform the frontend
// never selects this engine (pickBridge in player-utils.ts only tries it
// when isAndroid()), so these commands exist purely so `lib.rs`'s
// `generate_handler!` list compiles the same way across all platforms —
// exactly the same reasoning as mpv_android_stub.rs, just the mirror image
// (there, Android is the stub; here, everything *except* Android is).

use serde::{Deserialize, Serialize};
use std::collections::HashMap;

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

const UNAVAILABLE: &str = "ExoPlayer is only available on the Android build.";

#[tauri::command]
pub async fn exo_probe() -> ExoProbe {
    ExoProbe {
        available: false,
        error: Some(UNAVAILABLE.to_string()),
    }
}

#[tauri::command]
pub async fn exo_load(_args: ExoLoadArgs) -> Result<(), String> {
    Err(UNAVAILABLE.to_string())
}

#[tauri::command]
pub async fn exo_play() -> Result<(), String> {
    Err(UNAVAILABLE.to_string())
}

#[tauri::command]
pub async fn exo_pause() -> Result<(), String> {
    Ok(())
}

#[tauri::command]
pub async fn exo_stop() -> Result<(), String> {
    Ok(())
}

#[tauri::command]
pub async fn exo_seek(_sec: f64) -> Result<(), String> {
    Err(UNAVAILABLE.to_string())
}

#[tauri::command]
pub async fn exo_set_volume(_v: f64) -> Result<(), String> {
    Ok(())
}

#[tauri::command]
pub async fn exo_set_muted(_m: bool) -> Result<(), String> {
    Ok(())
}

#[tauri::command]
pub async fn exo_set_rate(_r: f64) -> Result<(), String> {
    Ok(())
}

#[tauri::command]
pub async fn exo_set_audio_track(_id: String) -> Result<(), String> {
    Err(UNAVAILABLE.to_string())
}

#[tauri::command]
pub async fn exo_set_subtitle_track(_id: Option<String>) -> Result<(), String> {
    Err(UNAVAILABLE.to_string())
}

#[tauri::command]
pub async fn exo_add_subtitle(
    _url: String,
    _lang: Option<String>,
    _title: Option<String>,
    _select: Option<bool>,
) -> Result<(), String> {
    Err(UNAVAILABLE.to_string())
}

#[tauri::command]
pub async fn exo_set_geometry(_geom: ExoGeometry) -> Result<(), String> {
    Ok(())
}

#[tauri::command]
pub async fn exo_screenshot(_path: String) -> Result<String, String> {
    Err(UNAVAILABLE.to_string())
}

#[tauri::command]
pub async fn exo_set_media_info(
    _title: String,
    _artist: Option<String>,
    _artwork: Option<String>,
) -> Result<(), String> {
    Ok(())
}
