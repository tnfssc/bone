---
name: YouTube background play comes from a bundled Brave list rule, not from Bone code
description: m.youtube.com stops its own player on visibilitychange; Brave's brave-unbreak list (bundled) runs brave-video-bg-play on youtube.com, which fakes a visible page. Needed together with the media switch; at risk if Brave drops the "interim" rule or the user allows ads on YouTube (read and checked on the emulator 2026-12-10).
---

Tags: **[read]**, **[device]** (`bone_bg` emulator, dev-x64 build 2026-12-10), **[inferred]**.

- [read] `src/adblock/data/lists/brave-unbreak.txt` line 37: `youtube.com##+js(brave-video-bg-play)`, under the
  comment `! interium fix https://old.reddit.com/r/brave_browser/comments/1qko38v/having_some_issues/`.
  `brave-specific.txt` line 157 has the same for `music.youtube.com`. Both come with Brave's default lists
  (`decision-stage1-list-set.md`); nothing Bone-owned.
- [read] The resource is `brave-video-bg-play.js` in `src/adblock/data/resources/brave/dist/resources.json`
  (`brave/adblock-resources` `a86585bd`, MPL-2.0 as a file; its header says it is based on `mozilla/video-bg-play`,
  MIT). On Android it defines own `hidden: false` / `visibilityState: 'visible'` on `document`, swallows
  `visibilitychange` at window capture, and bumps YouTube's `_lact` every 5 min (idle "still watching?" timer).
  The same file has a newer `brave-video-bg-play-update.js` (prototype getters, re-play on unexpected pause,
  MediaSession handler wrap, fake mousemove every 10 min) that no list references yet.
- [device] On m.youtube.com in Bone, hidden page, `document.visibilityState` reads `visible` and
  `Object.getOwnPropertyNames(document)` includes `hidden`, `visibilityState`: the scriptlet is live.
- [device] With `--disable-background-media-suspend` but `--disable-features=BoneCosmeticFiltering` (no
  scriptlets), YouTube stopped itself when hidden: `visibilityState` `hidden`, video `currentTime` reset to 0,
  paused. With scriptlets and no switch, Chromium paused it. Both are needed.
- [inferred] Turning ads on for YouTube (per-site ADS toggle, or globally) also removes the scriptlet, so
  background play on YouTube goes with it. Brave runs the same script from its own feature
  (`kBraveBackgroundVideoPlayback`) regardless of shields; Bone ties it to ad block.
- [inferred] The rule is labelled an interim fix in a list that expires every 12 h; a list refresh that drops it
  silently breaks YouTube background play. A Bone-owned copy of the rule (`youtube.com##+js(brave-video-bg-play)`
  in a Bone list, or a hard-coded scriptlet for YouTube hosts) removes that dependency.
- Not seen yet: YouTube's "Video paused. Continue watching?" prompt; it needs a longer run than these tests
  (minutes, not hours).
