---
name: How Brave and Cromite do background video playback on Android
description: Brave appends --disable-background-media-suspend behind a pref and patches the Java media session for YouTube/Spotify; Cromite hard-codes the same renderer default in a GPL patch. Neither patch needs picking for Bone (read 2026-12-10)
---

Read on GitHub 2026-12-10 (brave-core `master` at `e6911475`, uazo/cromite `master`).

- **Brave** (MPL-2.0):
  - `browser/brave_browser_main_parts.cc`, `PostProfileInit`: if `kBraveBackgroundVideoPlayback` and the pref
    `kBackgroundVideoPlaybackEnabled` are on, `AppendSwitch(switches::kDisableBackgroundMediaSuspend)`. That is the
    whole browser-side change for plain video.
  - The site side is the `brave-video-bg-play` scriptlet (see `finding-youtube-visibility-scriptlet.md`).
  - `components/browser_ui/media/android/.../BraveMediaSessionHelper.java` wraps upstream's
    `MediaSessionObserver` for `youtube.com`, `m.youtube.com`, `music.youtube.com`, `open.spotify.com`: when the
    session goes uncontrollable it is kept controllable and reported as playing, because upstream
    `MediaSessionHelper` hides the notification immediately while the keyguard is locked, and at a track end on a
    locked screen that stopped YouTube advancing to the next track (brave-browser#53077). Done by bytecode
    rewriting (`BraveReflectionUtil`), which Bone does not have.
  - `BraveFullscreenVideoPictureInPictureController` keeps PiP open across a screen lock (upstream treats the
    stop as "PiP closed" and suspends media).
- **Cromite** (GPL-3.0, patch originally by Brave, 2017): `build/patches/Allow-playing-audio-in-background.patch`
  makes `content::IsBackgroundMediaSuspendEnabled()` return false (same effect as the switch, but for every
  renderer unconditionally) and treats a zero-size video track as audio-only (`HasVideoNonEmptySize`) for
  `MediaPlayerRenderer`. With the switch the audio-only branch is never reached, so the second hunk adds nothing.
  Also `Add-flag-to-control-video-playback-resume-feature.patch` (not read).
- **Vanadium**: no background-media patch in its patch list.
- Kiwi: not checked (archived).

Bone needs neither patch for the base behaviour: the switch is a command-line default.
