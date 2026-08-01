package app.harbor

import android.view.KeyEvent
import android.webkit.WebView
import app.tauri.plugin.TauriActivity

/**
 * TV input notes (verify on a real Shield Pro / Android TV emulator — this
 * was written without one available):
 *
 * Harbor's spatial-navigation engine (src/lib/keyboard-navigation.ts) already
 * listens for D-pad arrow keys and a set of observed Android "back" keyCodes
 * (4, 27, 461, 10009, 166) as plain DOM `keydown` events. Android's WebView
 * forwards hardware KeyEvents to the focused page as DOM KeyboardEvents by
 * default — that back-keycode list was seemingly reverse-engineered from
 * exactly that default forwarding on real devices, which is why this class
 * intentionally does *not* override dispatchKeyEvent for D-pad/back: doing so
 * would risk short-circuiting behavior the frontend was already tuned
 * against. The one thing Android TV needs that a phone/tablet build doesn't
 * is the WebView actually holding input focus (there's no touchscreen to
 * tap-to-focus with), which is what onWebViewCreate below sets up.
 *
 * Hardware media keys (play/pause/rewind/fast-forward) are handled through
 * the W3C Media Session API, which the html5 player bridge already wires up
 * (src/lib/player/html5/bridge.ts: play/pause/seekbackward/seekforward/
 * seekto action handlers) — Chromium-based WebViews route
 * KEYCODE_MEDIA_PLAY_PAUSE/FAST_FORWARD/REWIND hardware key events into the
 * active page's Media Session automatically, so no native bridge is added
 * for those either.
 */
class MainActivity : TauriActivity() {
    private var tvWebView: WebView? = null

    override fun onWebViewCreate(webView: WebView) {
        super.onWebViewCreate(webView)
        tvWebView = webView
        webView.isFocusable = true
        webView.isFocusableInTouchMode = true
        webView.requestFocus()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            tvWebView?.requestFocus()
        }
    }

    // Safety net: some Android TV boxes / launcher overlays swallow
    // DPAD_CENTER before it becomes a DOM keydown. If the nav engine's
    // "select" handling (Enter/Space) ever appears unreliable on a specific
    // device, confirm here first rather than reaching for a JS bridge.
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        return super.dispatchKeyEvent(event)
    }
}
