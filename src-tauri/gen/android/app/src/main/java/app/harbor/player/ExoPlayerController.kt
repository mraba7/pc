package app.harbor.player

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.PixelCopy
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Format
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.text.CueGroup
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import app.tauri.plugin.JSArray
import app.tauri.plugin.JSObject
import java.io.File
import java.io.FileOutputStream

/**
 * Owns the actual ExoPlayer/Media3 instance and the SurfaceView it renders
 * into. Mirrors the shape of the desktop mpv backends
 * (src-tauri/src/mpv.rs + mpv_render_mac.rs/mpv_render_linux.rs): a native
 * video surface positioned under a transparent WebView, geometry-synced from
 * the CSS video box (setGeometry), with playback state pushed to JS as
 * events rather than polled.
 *
 * Confidence note (written without a real device/emulator to verify
 * against): the ExoPlayer/Media3 API calls themselves (Player.Listener,
 * TrackSelectionOverride, MediaSession, PixelCopy) are stable, well-
 * documented APIs I'm confident in. The two things most worth checking on
 * real Shield Pro hardware first: (1) that passthrough for E-AC3/DTS/TrueHD
 * actually engages (Media3's DefaultAudioSink attempts this automatically
 * given AudioAttributes usage=USAGE_MEDIA + a device that reports HDMI
 * passthrough support, but "attempts automatically" is exactly the kind of
 * claim that wants a receiver hooked up to confirm), and (2) the exact
 * `trigger()` event-channel naming Tauri's mobile plugin runtime expects,
 * flagged again below.
 */
class ExoPlayerController(
    private val context: Context,
    private val webView: WebView,
    private val emit: (String, JSObject) -> Unit,
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val activity: Activity? = context as? Activity

    private var player: ExoPlayer? = null
    private var mediaSession: MediaSession? = null
    private var surfaceView: SurfaceView? = null
    private var container: FrameLayout? = null
    private var tickRunnable: Runnable? = null
    private var currentSubtitles: MutableList<MediaItem.SubtitleConfiguration> = mutableListOf()
    private var currentUrl: String? = null
    private var currentHeaders: Map<String, String>? = null
    private var lastEmittedStatus: String = "idle"

    private fun ensurePlayer(): ExoPlayer {
        player?.let { return it }

        val renderersFactory = DefaultRenderersFactory(context)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            .setEnableAudioTrackPlaybackParams(true)

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

        val p = ExoPlayer.Builder(context, renderersFactory)
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true)
            .build()

        p.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                emitState()
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                emitState()
            }

            override fun onPlayerError(error: PlaybackException) {
                emitError(error)
            }

            override fun onTracksChanged(tracks: Tracks) {
                emitTracks(tracks)
            }

            override fun onCues(cueGroup: CueGroup) {
                val text = cueGroup.cues.joinToString("\n") { it.text ?: "" }
                val obj = JSObject()
                obj.put("event", "subtitle-cue")
                obj.put("text", text)
                obj.put("startSec", (p.currentPosition / 1000.0))
                emit("exo-event", obj)
            }

            override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                emitState()
                matchFrameRate(videoSize)
            }
        })

        player = p
        setupMediaSession(p)
        startTicking()
        return p
    }

    private fun setupMediaSession(p: ExoPlayer) {
        try {
            mediaSession?.release()
            mediaSession = MediaSession.Builder(context, p).build()
        } catch (e: Exception) {
            // Media session setup is best-effort — lock-screen/hardware
            // transport controls degrade gracefully without it, playback
            // itself doesn't depend on this.
        }
    }

    private fun ensureSurface() {
        if (surfaceView != null) return
        val act = activity ?: return
        val sv = SurfaceView(act)
        sv.holder.setFormat(PixelFormat.TRANSLUCENT)
        // Sits below the WebView in z-order; the WebView must be made
        // transparent (background color) for the video to show through,
        // same idea as the desktop mac/linux embed path.
        sv.setZOrderMediaOverlay(false)
        webView.setBackgroundColor(Color.TRANSPARENT)

        val frame = FrameLayout(act)
        frame.layoutParams = FrameLayout.LayoutParams(1, 1, Gravity.TOP or Gravity.START)
        frame.addView(sv, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT,
        ))

        act.runOnUiThread {
            // android.R.id.content is guaranteed by the framework to be a
            // FrameLayout, unlike the raw decor view (whose exact structure
            // varies by theme) — the reliable place to insert a sibling
            // behind Tauri's WebView without touching its own hierarchy.
            val root = act.findViewById<FrameLayout>(android.R.id.content)
            // Inserted at index 0 so it stays behind the WebView (added by
            // Tauri's own activity setup) without disturbing that view.
            root?.addView(frame, 0)
        }

        sv.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                player?.setVideoSurfaceHolder(holder)
            }
            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}
            override fun surfaceDestroyed(holder: SurfaceHolder) {
                player?.clearVideoSurfaceHolder(holder)
            }
        })

        surfaceView = sv
        container = frame
    }

    fun setGeometry(args: GeometryArgs) {
        ensureSurface()
        val frame = container ?: return
        val density = context.resources.displayMetrics.density
        val lp = frame.layoutParams as? FrameLayout.LayoutParams ?: return
        lp.width = (args.cssWidth * density).toInt().coerceAtLeast(1)
        lp.height = (args.cssHeight * density).toInt().coerceAtLeast(1)
        lp.leftMargin = (args.cssLeft * density).toInt()
        lp.topMargin = (args.cssTop * density).toInt()
        activity?.runOnUiThread { frame.layoutParams = lp }
    }

    private fun subtitleMimeType(url: String): String {
        val lower = url.lowercase()
        return when {
            lower.endsWith(".vtt") -> MimeTypes.TEXT_VTT
            lower.endsWith(".ttml") || lower.endsWith(".xml") || lower.endsWith(".dfxp") -> MimeTypes.APPLICATION_TTML
            else -> MimeTypes.APPLICATION_SUBRIP
        }
    }

    fun load(args: LoadArgs) {
        ensureSurface()
        val p = ensurePlayer()

        currentUrl = args.url
        currentHeaders = args.headers
        currentSubtitles = (args.subtitles ?: emptyList()).map { sub ->
            MediaItem.SubtitleConfiguration.Builder(android.net.Uri.parse(sub.url))
                .setMimeType(subtitleMimeType(sub.url))
                .setLanguage(sub.lang)
                .setSelectionFlags(0)
                .build()
        }.toMutableList()

        buildAndSet(args.startAtSec)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            activity?.window?.colorMode = android.view.WindowManager.LayoutParams.COLOR_MODE_HDR
        }

        p.playWhenReady = true
    }

    private fun buildAndSet(startAtSec: Double?) {
        val p = player ?: return
        val url = currentUrl ?: return

        val itemBuilder = MediaItem.Builder()
            .setUri(url)
            .setSubtitleConfigurations(currentSubtitles)
        if (url.contains(".m3u8")) {
            itemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
        }

        // Custom per-stream headers (Referer/Cookie/Authorization — common
        // for scraped sources, same idea as mpv.rs's applyHeaderProps) need
        // a data source factory built for *this* load, not the player's
        // fixed default — hence building the MediaSource by hand instead of
        // the simpler setMediaItem(item) path, which ignores this.
        val httpFactory = DefaultHttpDataSource.Factory()
        currentHeaders?.takeIf { it.isNotEmpty() }?.let { httpFactory.setDefaultRequestProperties(it) }
        val mediaSourceFactory = DefaultMediaSourceFactory(context)
            .setDataSourceFactory(httpFactory)
        val mediaSource = mediaSourceFactory.createMediaSource(itemBuilder.build())

        p.setMediaSource(mediaSource)
        p.prepare()
        if (startAtSec != null && startAtSec > 0) {
            p.seekTo((startAtSec * 1000).toLong())
        }
    }

    fun addSubtitle(args: AddSubtitleArgs) {
        val position = player?.currentPosition ?: 0L
        currentSubtitles.add(
            MediaItem.SubtitleConfiguration.Builder(android.net.Uri.parse(args.url))
                .setMimeType(subtitleMimeType(args.url))
                .setLanguage(args.lang)
                .setSelectionFlags(if (args.select == true) C.SELECTION_FLAG_DEFAULT else 0)
                .build(),
        )
        buildAndSet(position / 1000.0)
    }

    fun play() {
        player?.play()
    }

    fun pause() {
        player?.pause()
    }

    fun stop() {
        player?.stop()
        emitState()
    }

    fun seek(sec: Double) {
        player?.seekTo((sec * 1000).toLong())
    }

    fun setVolume(v: Double) {
        player?.volume = v.toFloat().coerceIn(0f, 1f)
    }

    fun setMuted(m: Boolean) {
        player?.volume = if (m) 0f else 1f
    }

    fun setRate(r: Double) {
        player?.setPlaybackSpeed(r.toFloat())
    }

    // Track ids are encoded as "groupIndex.trackIndexInGroup" — see
    // emitTracks below for the matching encode side.
    private fun parseTrackId(id: String): Pair<Int, Int>? {
        val parts = id.split(".")
        if (parts.size != 2) return null
        val g = parts[0].toIntOrNull() ?: return null
        val t = parts[1].toIntOrNull() ?: return null
        return g to t
    }

    private fun selectTrack(id: String, type: Int) {
        val p = player ?: return
        val parsed = parseTrackId(id) ?: return
        val (groupIndex, trackIndex) = parsed
        val groups = p.currentTracks.groups.filter { it.type == type }
        val group = groups.getOrNull(groupIndex) ?: return
        val override = TrackSelectionOverride(group.mediaTrackGroup, trackIndex)
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .setOverrideForType(override)
            .build()
    }

    fun setAudioTrack(id: String) {
        selectTrack(id, C.TRACK_TYPE_AUDIO)
    }

    fun setSubtitleTrack(id: String?) {
        val p = player ?: return
        if (id == null) {
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .build()
            return
        }
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .build()
        selectTrack(id, C.TRACK_TYPE_TEXT)
    }

    fun setMediaInfo(args: MediaInfoArgs) {
        // MediaSession derives its notification metadata from the current
        // MediaItem; a fuller implementation would rebuild the MediaItem
        // with a MediaMetadata block here. Left as a follow-up — playback
        // itself doesn't depend on it.
    }

    fun screenshot(path: String, callback: (String?) -> Unit) {
        val sv = surfaceView
        if (sv == null || sv.width <= 0 || sv.height <= 0) {
            callback(null)
            return
        }
        val bitmap = Bitmap.createBitmap(sv.width, sv.height, Bitmap.Config.ARGB_8888)
        try {
            PixelCopy.request(sv, bitmap, { result ->
                if (result != PixelCopy.SUCCESS) {
                    callback(null)
                    return@request
                }
                try {
                    File(path).parentFile?.mkdirs()
                    FileOutputStream(path).use { out ->
                        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                    }
                    callback(path)
                } catch (e: Exception) {
                    callback(null)
                }
            }, mainHandler)
        } catch (e: Exception) {
            callback(null)
        }
    }

    private fun matchFrameRate(@Suppress("UNUSED_PARAMETER") videoSize: androidx.media3.common.VideoSize) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        val act = activity ?: return
        // VideoSize (the onVideoSizeChanged callback param) doesn't itself
        // carry frame rate — read it from the current video Format instead.
        // Best-effort: no-op rather than guess if it's not populated yet.
        val fps = player?.videoFormat?.frameRate ?: Format.NO_VALUE.toFloat()
        if (fps <= 0f) return
        act.runOnUiThread {
            try {
                val display = act.windowManager.defaultDisplay
                val modes = display.supportedModes
                val best = modes.minByOrNull { kotlin.math.abs(it.refreshRate - fps) }
                if (best != null) {
                    val params: WindowManager.LayoutParams = act.window.attributes
                    params.preferredDisplayModeId = best.modeId
                    act.window.attributes = params
                }
            } catch (e: Exception) {
                // Best-effort — a mismatched refresh rate is a quality issue,
                // not a playback-breaking one.
            }
        }
    }

    private fun startTicking() {
        if (tickRunnable != null) return
        val runnable = object : Runnable {
            override fun run() {
                emitState()
                mainHandler.postDelayed(this, 500)
            }
        }
        tickRunnable = runnable
        mainHandler.post(runnable)
    }

    // PlayerStatus (src/lib/player/bridge.ts) has no "buffering" state of its
    // own — buffering is a separate boolean layered on top of playing/paused,
    // same as mpv's paused-for-cache/snap.buffering split — so
    // Player.STATE_BUFFERING maps to whichever of those it actually is
    // rather than its own status string.
    private fun statusFor(p: ExoPlayer): String {
        if (p.playerError != null) return "error"
        return when (p.playbackState) {
            Player.STATE_IDLE -> "idle"
            Player.STATE_BUFFERING, Player.STATE_READY -> if (p.playWhenReady) "playing" else "paused"
            Player.STATE_ENDED -> "ended"
            else -> "idle"
        }
    }

    private fun emitState() {
        val p = player ?: return
        val status = statusFor(p)
        lastEmittedStatus = status
        val obj = JSObject()
        obj.put("event", "state")
        obj.put("status", status)
        obj.put("buffering", p.playbackState == Player.STATE_BUFFERING)
        obj.put("positionSec", p.currentPosition / 1000.0)
        obj.put("durationSec", if (p.duration == C.TIME_UNSET) 0.0 else p.duration / 1000.0)
        obj.put("bufferedSec", p.bufferedPosition / 1000.0)
        obj.put("videoWidth", p.videoFormat?.width ?: 0)
        obj.put("videoHeight", p.videoFormat?.height ?: 0)
        obj.put("hdrGamma", hdrGammaFor(p.videoFormat))
        emit("exo-event", obj)
    }

    private fun hdrGammaFor(format: Format?): String {
        val colorInfo = format?.colorInfo ?: return ""
        return when (colorInfo.colorTransfer) {
            androidx.media3.common.C.COLOR_TRANSFER_ST2084 -> "pq"
            androidx.media3.common.C.COLOR_TRANSFER_HLG -> "hlg"
            else -> ""
        }
    }

    private fun emitError(error: PlaybackException) {
        val obj = JSObject()
        obj.put("event", "state")
        obj.put("status", "error")
        val code = when (error.errorCode) {
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED -> "decode"
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "network"
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED -> "source"
            else -> "unknown"
        }
        obj.put("errorCode", code)
        obj.put("errorMessage", error.message ?: "ExoPlayer error")
        emit("exo-event", obj)
    }

    private fun emitTracks(tracks: Tracks) {
        val audio = JSArray()
        val subtitle = JSArray()
        val byType = tracks.groups.groupBy { it.type }

        byType[C.TRACK_TYPE_AUDIO]?.forEachIndexed { groupIndex, group ->
            for (i in 0 until group.length) {
                val format = group.getTrackFormat(i)
                val obj = JSObject()
                obj.put("id", "$groupIndex.$i")
                obj.put("label", format.label ?: format.language ?: "Audio ${groupIndex}.$i")
                obj.put("lang", format.language)
                obj.put("codec", format.sampleMimeType)
                obj.put("channelCount", format.channelCount)
                obj.put("selected", group.isTrackSelected(i))
                audio.put(obj)
            }
        }
        byType[C.TRACK_TYPE_TEXT]?.forEachIndexed { groupIndex, group ->
            for (i in 0 until group.length) {
                val format = group.getTrackFormat(i)
                val obj = JSObject()
                obj.put("id", "$groupIndex.$i")
                obj.put("label", format.label ?: format.language ?: "Subtitle ${groupIndex}.$i")
                obj.put("lang", format.language)
                obj.put("selected", group.isTrackSelected(i))
                obj.put("forced", (format.selectionFlags and C.SELECTION_FLAG_FORCED) != 0)
                obj.put("external", false)
                subtitle.put(obj)
            }
        }

        val obj = JSObject()
        obj.put("event", "tracks")
        obj.put("audio", audio)
        obj.put("subtitle", subtitle)
        emit("exo-event", obj)
    }

    fun release() {
        tickRunnable?.let { mainHandler.removeCallbacks(it) }
        tickRunnable = null
        mediaSession?.release()
        mediaSession = null
        player?.release()
        player = null
        activity?.runOnUiThread {
            container?.let { (it.parent as? android.view.ViewGroup)?.removeView(it) }
        }
        container = null
        surfaceView = null
    }
}
