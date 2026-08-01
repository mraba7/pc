import { addPluginListener, invoke } from "@tauri-apps/api/core";
import { subtitleDownloadArgs } from "./subtitle-load";
import { makeSafeTauriUnlisten } from "@/lib/tauri-unlisten";
import type { MpvRect } from "./mpv";
import {
  emptySnapshot,
  type PlayerBridge,
  type PlayerCapabilities,
  type PlayerSnapshot,
  type PlayerSource,
  type TrackInfo,
} from "./bridge";

/**
 * ExoPlayer (Media3) playback backend for Android/Android TV — the native,
 * hardware-decoded counterpart to the desktop mpv backends (mpv.ts,
 * src-tauri/src/mpv.rs) and the fifth PlayerBridge implementation overall
 * alongside html5. Where mpv on desktop composites a native OpenGL surface
 * under a transparent webview (mpv_render_mac.rs / mpv_render_linux.rs), this
 * does the analogous thing with an Android SurfaceView positioned under the
 * (transparent) WebView by the Kotlin side (see
 * gen/android/app/src/main/java/app/harbor/player/ExoPlayerController.kt),
 * geometry-synced the same way via exo_set_geometry.
 *
 * Written and reviewed without a real Android device/emulator available —
 * see src-tauri/gen/android/ANDROID_SETUP.md for the sandbox limitation this
 * project was built under. Treat first real playback on a Shield Pro as the
 * actual validation.
 */

export type ExoProbe = {
  available: boolean;
  error: string | null;
};

export async function probeExoplayer(): Promise<ExoProbe> {
  try {
    return await invoke<ExoProbe>("exo_probe");
  } catch (e) {
    return { available: false, error: e instanceof Error ? e.message : String(e) };
  }
}

export type ExoOptions = {
  getEmbedRect?: () => Promise<MpvRect | null> | MpvRect | null;
};

type ExoStateEvent = {
  event: "state";
  // Matches PlayerStatus (bridge.ts) exactly — buffering is reported
  // separately below, not as its own status, same split mpv.ts uses
  // (paused-for-cache -> snap.buffering, independent of snap.status).
  status: "idle" | "loading" | "ready" | "playing" | "paused" | "ended" | "error";
  buffering?: boolean;
  positionSec?: number;
  durationSec?: number;
  bufferedSec?: number;
  videoWidth?: number;
  videoHeight?: number;
  hdrGamma?: string;
  errorCode?: "decode" | "codec" | "network" | "source" | "unknown";
  errorMessage?: string;
};

type ExoTracksEvent = {
  event: "tracks";
  audio: Array<{
    id: string;
    label?: string;
    lang?: string;
    codec?: string;
    channelCount?: number;
    selected: boolean;
  }>;
  subtitle: Array<{
    id: string;
    label?: string;
    lang?: string;
    selected: boolean;
    forced?: boolean;
    external?: boolean;
  }>;
};

type ExoSubtitleCueEvent = {
  event: "subtitle-cue";
  text: string;
  startSec: number;
};

type ExoEvent = ExoStateEvent | ExoTracksEvent | ExoSubtitleCueEvent | { event: string };

function trackInfo(
  t: {
    id: string;
    label?: string;
    lang?: string;
    codec?: string;
    channelCount?: number;
    selected: boolean;
    forced?: boolean;
    external?: boolean;
  },
  kind: "audio" | "subtitle",
): TrackInfo {
  return {
    id: t.id,
    label: t.label || t.lang || `${kind} ${t.id}`,
    lang: t.lang,
    kind,
    selected: t.selected,
    codec: t.codec,
    channelCount: t.channelCount,
    forced: t.forced,
    external: t.external,
  };
}

export function createExoplayerBridge(opts?: ExoOptions): PlayerBridge {
  let host: HTMLElement | null = null;
  let snap: PlayerSnapshot = { ...emptySnapshot };
  const listeners = new Set<(s: PlayerSnapshot) => void>();
  let unlistenEvent: (() => void) | null = null;

  let geomKickHandler: ((e?: Event) => void) | null = null;
  let geomForceHandler: (() => void) | null = null;
  let geomResizeObserver: ResizeObserver | null = null;
  let geomTauriUnlisten: Array<() => void> = [];

  const emit = () => {
    const next: PlayerSnapshot = { ...snap };
    listeners.forEach((l) => l(next));
  };

  const handleEvent = (raw: ExoEvent) => {
    if (raw.event === "state") {
      const e = raw as ExoStateEvent;
      snap.status = e.status;
      if (typeof e.positionSec === "number") snap.positionSec = e.positionSec;
      if (typeof e.durationSec === "number") snap.durationSec = e.durationSec;
      if (typeof e.bufferedSec === "number") snap.bufferedSec = e.bufferedSec;
      snap.buffering = e.buffering === true;
      if (typeof e.videoWidth === "number") snap.videoWidth = e.videoWidth;
      if (typeof e.videoHeight === "number") snap.videoHeight = e.videoHeight;
      if (typeof e.hdrGamma === "string") snap.hdrGamma = e.hdrGamma;
      if (e.status === "error") {
        snap.errorCode = e.errorCode ?? "unknown";
        snap.errorMessage = e.errorMessage ?? "ExoPlayer playback error";
      } else {
        snap.errorCode = null;
        snap.errorMessage = null;
      }
      emit();
    } else if (raw.event === "tracks") {
      const e = raw as ExoTracksEvent;
      snap.audioTracks = e.audio.map((t) => trackInfo(t, "audio"));
      snap.subtitleTracks = e.subtitle.map((t) => trackInfo(t, "subtitle"));
      emit();
    } else if (raw.event === "subtitle-cue") {
      const e = raw as ExoSubtitleCueEvent;
      snap.subText = e.text;
      snap.subStartSec = e.startSec;
      emit();
    }
  };

  return {
    attach(h) {
      host = h;
      // The real video surface is a native SurfaceView positioned by the
      // Kotlin side, geometry-synced below — this placeholder just reserves
      // the DOM box (kept transparent) and gives users on an unsupported
      // path (probe failed) something other than a blank rect.
      const placeholder = document.createElement("div");
      placeholder.style.width = "100%";
      placeholder.style.height = "100%";
      placeholder.style.background = "transparent";
      h.appendChild(placeholder);
    },
    detach() {
      if (host) {
        while (host.firstChild) host.removeChild(host.firstChild);
      }
      host = null;
    },
    async load(src: PlayerSource) {
      snap.status = "loading";
      snap.errorCode = null;
      snap.errorMessage = null;
      snap.audioTracks = [];
      snap.subtitleTracks = [];
      snap.subText = "";
      snap.subStartSec = 0;
      snap.positionSec = 0;
      snap.durationSec = 0;
      snap.bufferedSec = 0;
      snap.buffering = false;
      snap.hdrGamma = "";
      emit();
      if (!unlistenEvent) {
        // Mobile plugins emit through Kotlin's Plugin.trigger(event, data),
        // not the app-level `app.emit()` mpv.rs/mpv.ts use — addPluginListener
        // is the documented JS-side counterpart for that channel. Event name
        // ("exo-event") must match the string HarborPlayerPlugin.kt passes
        // to trigger(); see the note there if this ever silently stops firing.
        const listener = await addPluginListener<ExoEvent>(
          "harbor-player",
          "exo-event",
          (payload) => handleEvent(payload),
        );
        unlistenEvent = makeSafeTauriUnlisten(() => listener.unregister());
      }
      try {
        await invoke("exo_load", {
          args: {
            url: src.url,
            startAtSec: src.startAtSec ?? null,
            isLive: src.isLive === true,
            headers: src.headers ?? null,
            subtitles: (src.subtitles ?? []).map((s) => ({ url: s.url, lang: s.lang ?? null })),
          },
        });

        if (opts?.getEmbedRect && geomKickHandler == null) {
          let lastRect: MpvRect | null = null;
          let geomDebounce: number | null = null;
          const tick = async () => {
            try {
              const r = await opts.getEmbedRect!();
              if (!r) return;
              if (
                lastRect &&
                lastRect.cssLeft === r.cssLeft &&
                lastRect.cssTop === r.cssTop &&
                lastRect.cssWidth === r.cssWidth &&
                lastRect.cssHeight === r.cssHeight &&
                lastRect.cssViewW === r.cssViewW &&
                lastRect.cssViewH === r.cssViewH
              ) {
                return;
              }
              lastRect = r;
              await invoke("exo_set_geometry", { geom: r });
            } catch {
              /* noop */
            }
          };
          void tick();
          geomKickHandler = () => {
            if (geomDebounce != null) window.clearTimeout(geomDebounce);
            geomDebounce = window.setTimeout(() => void tick(), 40);
          };
          geomForceHandler = () => {
            lastRect = null;
            geomKickHandler?.();
          };
          window.addEventListener("resize", geomKickHandler);
          window.addEventListener("harbor:mpv-refresh-geom", geomKickHandler);
          window.addEventListener("harbor:mpv-force-geom", geomForceHandler);
          if (host && typeof ResizeObserver !== "undefined") {
            try {
              geomResizeObserver = new ResizeObserver(() => void tick());
              geomResizeObserver.observe(host);
            } catch {
              /* noop */
            }
          }
          try {
            const { getCurrentWindow } = await import("@tauri-apps/api/window");
            const win = getCurrentWindow();
            const unResized = await win.onResized(() => geomKickHandler?.());
            const unMoved = await win.onMoved(() => geomKickHandler?.());
            geomTauriUnlisten.push(
              makeSafeTauriUnlisten(unResized),
              makeSafeTauriUnlisten(unMoved),
            );
          } catch {
            /* noop */
          }
        }

        for (const s of src.subtitles ?? []) {
          try {
            let url = s.url;
            if (/^https?:/i.test(url)) {
              try {
                url = await invoke<string>(
                  "sub_download",
                  subtitleDownloadArgs(s.url, { lang: s.lang }),
                );
              } catch {
                /* fall back to remote URL */
              }
            }
            await invoke("exo_add_subtitle", {
              url,
              lang: s.lang ?? null,
              title: null,
              select: false,
            });
          } catch {
            /* noop */
          }
        }
      } catch (e) {
        snap.status = "error";
        snap.errorCode = "source";
        snap.errorMessage = e instanceof Error ? e.message : String(e);
        emit();
      }
    },
    async play() {
      await invoke("exo_play").catch(() => {});
    },
    pause() {
      invoke("exo_pause").catch(() => {});
    },
    seek(sec) {
      snap.subText = "";
      snap.subStartSec = 0;
      emit();
      invoke("exo_seek", { sec }).catch(() => {});
    },
    setVolume(v) {
      snap.volume = v;
      emit();
      invoke("exo_set_volume", { v }).catch(() => {});
    },
    setMuted(m) {
      snap.muted = m;
      emit();
      invoke("exo_set_muted", { m }).catch(() => {});
    },
    setRate(r) {
      snap.rate = r;
      emit();
      invoke("exo_set_rate", { r }).catch(() => {});
    },
    setAudioTrack(id) {
      invoke("exo_set_audio_track", { id }).catch(() => {});
    },
    setSubtitleTrack(id) {
      snap.subText = "";
      snap.subStartSec = 0;
      emit();
      invoke("exo_set_subtitle_track", { id: id ?? null }).catch(() => {});
    },
    setSubVisible() {
      // ExoPlayer's own cue rendering is disabled in favor of forwarding cue
      // text/timing as events (see handleEvent "subtitle-cue"), matching how
      // the html5 bridge renders subtitles in JS. Visibility is a JS-side
      // concern there; no native toggle needed here.
    },
    setSubDelay() {
      // Not yet supported on this backend — subtitle timing comes straight
      // from the container. Follow-up work, not attempted here.
    },
    setAudioDelay() {},
    setPanscan() {},
    setVideoZoom() {},
    setAspectOverride() {},
    setStretch() {},
    setVideoEq() {},
    setAnime4kShaders() {},
    async addSubtitle(url, lang, title, select): Promise<boolean> {
      let exoUrl = url;
      if (/^https?:/i.test(url)) {
        try {
          exoUrl = await invoke<string>("sub_download", subtitleDownloadArgs(url, { lang }));
        } catch {
          /* fall back to remote URL */
        }
      }
      try {
        await invoke("exo_add_subtitle", {
          url: exoUrl,
          lang: lang ?? null,
          title: title ?? null,
          select: select ?? true,
        });
        return true;
      } catch {
        return false;
      }
    },
    getSelectedTrackCues() {
      return null;
    },
    getSelectedTrackUrl() {
      return null;
    },
    setAudioNormalize() {},
    setMediaInfo(info) {
      invoke("exo_set_media_info", {
        title: info.title,
        artist: info.artist ?? null,
        artwork: info.artwork ?? null,
      }).catch(() => {});
    },
    async screenshot(path) {
      try {
        const out = await invoke<string>("exo_screenshot", { path });
        return { ok: true, path: out };
      } catch (e) {
        return { ok: false, error: e instanceof Error ? e.message : String(e) };
      }
    },
    setAbLoop() {},
    async requestPiP() {},
    async exitPiP() {},
    async requestFullscreen() {},
    async exitFullscreen() {},
    capabilities(): PlayerCapabilities {
      return {
        engine: "exoplayer",
        pictureInPicture: false,
        airplay: false,
        chromecast: true,
        hdrPassthrough: true,
        hardwareDecode: true,
      };
    },
    subscribe(l) {
      listeners.add(l);
      l(snap);
      return () => {
        listeners.delete(l);
      };
    },
    destroy() {
      if (geomKickHandler) {
        window.removeEventListener("resize", geomKickHandler);
        window.removeEventListener("harbor:mpv-refresh-geom", geomKickHandler);
        geomKickHandler = null;
      }
      if (geomForceHandler) {
        window.removeEventListener("harbor:mpv-force-geom", geomForceHandler);
        geomForceHandler = null;
      }
      if (geomResizeObserver) {
        try {
          geomResizeObserver.disconnect();
        } catch {
          /* noop */
        }
        geomResizeObserver = null;
      }
      for (const u of geomTauriUnlisten) {
        try {
          u();
        } catch {
          /* noop */
        }
      }
      geomTauriUnlisten = [];
      invoke("exo_stop").catch(() => {});
      if (unlistenEvent) {
        unlistenEvent();
        unlistenEvent = null;
      }
      if (host) {
        while (host.firstChild) host.removeChild(host.firstChild);
      }
      host = null;
      listeners.clear();
    },
  };
}
