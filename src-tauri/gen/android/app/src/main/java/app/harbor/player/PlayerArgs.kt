package app.harbor.player

/**
 * Command argument/result shapes for HarborPlayerPlugin. Field names here
 * must match the JSON keys Tauri's Rust side sends — i.e. the `camelCase`
 * serde field names in src-tauri/src/exoplayer_android.rs's `Exo*Args`
 * structs (ExoLoadArgs -> LoadArgs, ExoGeometry -> GeometryArgs, etc.), not
 * the frontend's own naming — keep these two files in sync by hand.
 */

data class SubtitleArg(val url: String, val lang: String?)

data class LoadArgs(
    val url: String,
    val startAtSec: Double?,
    val isLive: Boolean,
    val headers: Map<String, String>?,
    val subtitles: List<SubtitleArg>?,
)

data class SeekArgs(val sec: Double)
data class VolumeArgs(val v: Double)
data class MutedArgs(val m: Boolean)
data class RateArgs(val r: Double)
data class TrackIdArgs(val id: String)
data class SubtitleTrackArgs(val id: String?)
data class AddSubtitleArgs(val url: String, val lang: String?, val title: String?, val select: Boolean?)

data class GeometryArgs(
    val cssLeft: Double,
    val cssTop: Double,
    val cssWidth: Double,
    val cssHeight: Double,
    val cssViewW: Double,
    val cssViewH: Double,
)

data class ScreenshotArgs(val path: String)
data class MediaInfoArgs(val title: String, val artist: String?, val artwork: String?)
