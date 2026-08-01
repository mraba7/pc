package app.harbor.player

import android.app.Activity
import android.webkit.WebView
import app.tauri.annotation.Command
import app.tauri.annotation.TauriPlugin
import app.tauri.plugin.Invoke
import app.tauri.plugin.JSObject
import app.tauri.plugin.Plugin

/**
 * Tauri Android plugin exposing ExoPlayer/Media3 to the Rust side
 * (src-tauri/src/exoplayer_android.rs), which the frontend calls through
 * src/lib/player/exoplayer.ts — Harbor's native Android playback backend,
 * alongside the desktop mpv backends and the html5 fallback.
 *
 * Placed directly in the app module (not a separately published Tauri
 * plugin crate) since this is Harbor-specific, not meant for reuse — see
 * src-tauri/src/exoplayer_android.rs's module comment for why, and for the
 * caveat that the exact `@TauriPlugin`/`Plugin`/`Invoke` API surface below
 * should be checked against whatever Tauri version this ends up building
 * against (written without a way to compile-check it in this sandbox).
 */
@TauriPlugin
class HarborPlayerPlugin(private val activity: Activity) : Plugin(activity) {
    private lateinit var controller: ExoPlayerController

    override fun load(webView: WebView) {
        super.load(webView)
        controller = ExoPlayerController(activity, webView) { event, data -> trigger(event, data) }
    }

    override fun onDestroy() {
        if (::controller.isInitialized) controller.release()
        super.onDestroy()
    }

    @Command
    fun probe(invoke: Invoke) {
        val ret = JSObject()
        ret.put("available", true)
        ret.put("error", null)
        invoke.resolve(ret)
    }

    @Command
    fun load(invoke: Invoke) {
        try {
            val args = invoke.parseArgs(LoadArgs::class.java)
            controller.load(args)
            invoke.resolve()
        } catch (e: Exception) {
            invoke.reject(e.message ?: "load failed")
        }
    }

    @Command
    fun play(invoke: Invoke) {
        controller.play()
        invoke.resolve()
    }

    @Command
    fun pause(invoke: Invoke) {
        controller.pause()
        invoke.resolve()
    }

    @Command
    fun stop(invoke: Invoke) {
        controller.stop()
        invoke.resolve()
    }

    @Command
    fun seek(invoke: Invoke) {
        val args = invoke.parseArgs(SeekArgs::class.java)
        controller.seek(args.sec)
        invoke.resolve()
    }

    @Command
    fun setVolume(invoke: Invoke) {
        val args = invoke.parseArgs(VolumeArgs::class.java)
        controller.setVolume(args.v)
        invoke.resolve()
    }

    @Command
    fun setMuted(invoke: Invoke) {
        val args = invoke.parseArgs(MutedArgs::class.java)
        controller.setMuted(args.m)
        invoke.resolve()
    }

    @Command
    fun setRate(invoke: Invoke) {
        val args = invoke.parseArgs(RateArgs::class.java)
        controller.setRate(args.r)
        invoke.resolve()
    }

    @Command
    fun setAudioTrack(invoke: Invoke) {
        val args = invoke.parseArgs(TrackIdArgs::class.java)
        controller.setAudioTrack(args.id)
        invoke.resolve()
    }

    @Command
    fun setSubtitleTrack(invoke: Invoke) {
        val args = invoke.parseArgs(SubtitleTrackArgs::class.java)
        controller.setSubtitleTrack(args.id)
        invoke.resolve()
    }

    @Command
    fun addSubtitle(invoke: Invoke) {
        try {
            val args = invoke.parseArgs(AddSubtitleArgs::class.java)
            controller.addSubtitle(args)
            invoke.resolve()
        } catch (e: Exception) {
            invoke.reject(e.message ?: "addSubtitle failed")
        }
    }

    @Command
    fun setGeometry(invoke: Invoke) {
        val args = invoke.parseArgs(GeometryArgs::class.java)
        controller.setGeometry(args)
        invoke.resolve()
    }

    @Command
    fun screenshot(invoke: Invoke) {
        val args = invoke.parseArgs(ScreenshotArgs::class.java)
        controller.screenshot(args.path) { result ->
            if (result == null) {
                invoke.reject("screenshot failed")
            } else {
                val ret = JSObject()
                ret.put("path", result)
                invoke.resolve(ret)
            }
        }
    }

    @Command
    fun setMediaInfo(invoke: Invoke) {
        val args = invoke.parseArgs(MediaInfoArgs::class.java)
        controller.setMediaInfo(args)
        invoke.resolve()
    }
}
