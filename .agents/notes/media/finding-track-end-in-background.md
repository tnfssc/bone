---
name: YouTube does not advance to the next video while Bone is in the background
description: With all background-play flags, a YouTube video that ends while Bone is locked or behind HOME does not start the next one; the notification and foreground service go at the end, then Android freezes Bone. Foreground autoplay works. Cause not pinned down; Brave carries a Java patch for the locked case (seen on the emulator 2026-12-10)
---

Tags: **[device]** `bone_bg` emulator, dev-x64 2026-12-10, flags `--disable-background-media-suspend
--enable-features=AllowMultipleMediaNotifications --disable-features=stop-in-background`, m.youtube.com
`aqz-KE-bpKQ` seeked to 12 s before the end, autoplay toggle on. **[read]**, **[inferred]**.

| Mode | 10 s | 20 s | after |
|---|---|---|---|
| Foreground, screen on | playing, FGS on | ended, paused, FGS off | +30 s next video (`SkVqJ1SGeL0`) playing, FGS back |
| HOME | playing | ended, FGS off | +30 s page moved to next video but stays paused at 0 for 60 s+; at +86 s Android logs `freezing <pid> org.bone.browser.dev` for all three processes and DevTools stops answering |
| Screen locked | playing | ended, FGS off | stays on the ended video for 90 s |

- [device] At the end Chromium abandons audio focus and the media session goes away (`dumpsys media_session` has
  no Bone entry), so the foreground service stops and the app becomes cached; logcat shows no attempt to request
  focus or start the service again for the next video.
- [read] Upstream `MediaSessionHelper` hides the notification at once when the session turns uncontrollable while
  the keyguard is locked (`hideNotificationImmediately()`), otherwise after 500 ms. Brave's
  `BraveMediaSessionHelper` (MPL-2.0, `brave-core` `components/browser_ui/media/android/`) keeps the session
  controllable and "playing" for YouTube/Spotify hosts for this reason (brave-browser#53077). It is applied by
  bytecode rewriting, so it cannot be picked unchanged; Bone would need its own patch to
  `MediaSessionHelper.java` doing the same.
- [inferred] Keeping the service alive alone may not be enough: in the HOME run the process stayed uncached for
  ~70 s after the end and the next video still did not start, so something in the page (YouTube's player in a
  hidden page, or Chromium's `play()` for the new source) also blocks. Not traced; next step is console and
  `--vmodule=html_media_element=3,autoplay_policy=3` logs at the track change, then trying the Brave behaviour as a
  patch.
- Same question applies to playlists and to music.youtube.com (not tried).
