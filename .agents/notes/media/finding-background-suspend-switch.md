---
name: --disable-background-media-suspend is what lets video+audio play on in the background
description: Chromium pauses audible video on hidden pages on Android phones; one browser command-line switch (forwarded to renderers) turns that off, as on tablets and desktop. Audio-only already plays on. Read in 159.0.8154.58 and checked on the emulator 2026-12-10.
---

Tags: **[read]** = seen in source at 159.0.8154.58. **[device]** = `bone_bg` emulator (x86_64, Android 16, Google
Play image, `-no-audio`), dev-x64 build of 2026-12-10 00:49, switches via `/data/local/tmp/chrome-command-line`.
**[inferred]** = not checked.

## What pauses it [read]

- `WebMediaPlayerImpl::ShouldPausePlaybackWhenHidden()` (`third_party/blink/renderer/platform/media/web_media_player_impl.cc`):
  a player with no video and unmuted audio is never paused. A player with video is paused when the page is hidden
  if `IsBackgroundSuspendEnabled()` is true, because `OnPageHidden()` clears `allow_background_video_playback_`
  and `kResumeBackgroundVideo` (on) then asks for a pause.
- `IsBackgroundSuspendEnabled()` is false if the renderer has `--disable-background-media-suspend`
  (`media::switches::kDisableBackgroundMediaSuspend`), else `content::IsBackgroundMediaSuspendEnabled()`
  (`content/public/renderer/render_frame_media_playback_options.cc`): true on Android phones, false on tablets
  and desktop Android (`kAndroidEnableBackgroundMediaLargeFormFactors`, on) and on all non-Android platforms.
  So the switch makes a phone behave like a Chromium tablet.
- `RenderProcessHostImpl` copies the switch from the browser command line to every renderer
  (`content/browser/renderer_host/render_process_host_impl.cc`, list of propagated switches).
- With the switch, the hidden-page path falls to `return !preserve_audio`: audible video plays, muted video still
  pauses (`kPauseMutedBackgroundAudio` aside). After 10 s hidden, `DisableVideoTrackIfNeeded()` drops the video
  track for non-streaming files with short keyframe distance (saves decode); MSE/streaming keeps it.
- Nothing on the Java side pauses media when the activity stops, except the PiP controller (see
  `finding-pip-close-suspends.md`) and, on desktop-class devices only, `MediaSessionHelper.onScreenOn` after deep
  sleep.
- Page freezing does not hit playing media: `PageSchedulerImpl::IsBackgrounded()` is false while audio plays, so
  `stop-in-background` (on for Android, 1 min) only freezes a page a minute after its audio stops.
- An audible renderer gets `OnMediaStreamAdded` from `RenderFrameHostImpl` (audible stream type), which raises its
  process priority.

## What was seen [device]

Test pages served from the host through `adb reverse`: a 10 min VP9/Opus `<video>` file, a 10 min MP3 `<audio>`,
plus m.youtube.com (MSE). Play started with a trusted tap over CDP. Evidence: `video.currentTime`, page event log,
`dumpsys media_session`, `dumpsys audio` (AAudio player `state:started`), `dumpsys activity services/oom`.

| Case | No switch | With switch |
|---|---|---|
| Plain `<video>`, HOME | paused ~6 s after HOME (`pause` event, session PAUSED, FGS gone) | t 4.1 → 93 s over 90 s hidden; session PLAYING; media FGS on |
| Plain `<video>`, screen off from foreground | not run | t advanced at wall-clock rate for 70 s |
| Plain `<video>`, HOME then screen off | — | still playing 165 s after start, 73 s with screen off |
| `<audio>` MP3, HOME + screen off | plays (t 3.6 → 75 s over 70 s) | same code path, not needed |
| m.youtube.com, HOME | paused at once | t 27 → 103 s over 75 s; then 75 s screen off, still playing (t 205) |

- While playing in the background the browser process is `fg-service` (oom adj 200), the renderer `prcp+1` (201),
  bound through the media notification's foreground service
  (`ChromeMediaNotificationControllerServices$PlaybackListenerService`, type mediaPlayback).
- DevTools `Runtime.evaluate` kept answering on hidden and on frozen pages; it never hung.
- `cmd media_session dispatch pause|play` (the media-button path the notification and headsets use) paused and
  resumed playback with the screen off. Resuming after a long pause needs another flag:
  `finding-paused-notification-dies.md`.
- The media notification needs no notification permission (not granted on this emulator): Android exempts media
  session notifications [inferred from the platform rule; the notification was posted].

## Where to set it

`--disable-background-media-suspend` must be on the browser command line before native init. Bone's
`BoneInitHook.onAttachBaseContext` already writes to `CommandLine.getInstance()` at that point (that is how the
`chrome-command-line` file used in these tests reaches native too). Brave does the same from
`ChromeBrowserMainParts::PostProfileInit`, behind its pref (`brave-core` `browser/brave_browser_main_parts.cc`).
