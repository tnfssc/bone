---
name: Background play in Bone is one switch and two feature defaults, no upstream patch
description: Background audio from video (switch + AllowMultipleMediaNotifications on + stop-in-background off, set in BoneDefaults/BoneInitHook, plus the YouTube scriptlet in Bone's own list); built and checked 2026-12-10; 2026-12-10, not yet built, every piece checked on the emulator through the command-line file
---

**Built 2026-12-10**, checked on emulator-5554 with the dev-x64 build and no `chrome-command-line` file (real
defaults) [device]; the YouTube rule lives in `src/adblock/data/lists/bone.txt`. Seen: a local audio file and a
local video kept playing behind HOME (30 s, `currentTime` advanced, page `hidden`) and with the screen off (30-40 s);
the media notification shows Bone's mark; pause from the media session, 2 min wait (notification still there),
play resumed. m.youtube.com: the page reports `visible` while Bone is behind HOME (scriptlet active), but playback
could not be tested: YouTube shows "Sign in to confirm you're not a bot" to the emulator's IP. Not done: track end
in the background, PiP plus lock. Evidence `.tmp/cleanup2/` and the CDP helper `.tmp/cleanup2/bin/cdp.mjs`.

Originally proposed, not built (another agent held the tree). Each piece was checked on the emulator with the dev build's
`chrome-command-line` file, which goes through the same `CommandLine` Bone's init hook writes to.

## Change, config first

1. `src/android/java/src/org/chromium/bone/BoneDefaults.java`: add a `SWITCHES` array with
   `"disable-background-media-suspend"` (media `switches::kDisableBackgroundMediaSuspend`), commented with why;
   `BoneInitHook.onAttachBaseContext` appends each with `commandLine.appendSwitch()` unless already present.
   Effect: `finding-background-suspend-switch.md`.
2. `BoneDefaults.ENABLED_FEATURES`: `new Feature(ChromeFeatureList.ALLOW_MULTIPLE_MEDIA_NOTIFICATIONS)` [off]. Keeps
   a paused notification after Android stops the idle service. `finding-paused-notification-dies.md`.
3. `BoneDefaults.DISABLED_FEATURES`: `"stop-in-background"` (blink `kStopInBackground`; the feature's string name
   has dashes) [on for Android]. Without it a Play after ~1 min of pause shows "playing" but is silent.
   Cost unmeasured; see the same note.
4. No change needed for YouTube today: Brave's bundled `brave-unbreak.txt` has
   `youtube.com##+js(brave-video-bg-play)` (`finding-youtube-visibility-scriptlet.md`). To stop depending on an
   "interim" upstream line, add a Bone-owned list (none exists yet; `src/adblock/data/lists.json` + `lists/`) with
   `youtube.com##+js(brave-video-bg-play)` and `music.youtube.com##+js(brave-video-bg-play)`; the resource is
   already in the bundled Brave resources (MIT-derived, MPL-2.0 file).

No upstream patch, and nothing picked from another project: Cromite's GPL patch and Brave's switch append do what
item 1 does (`prior-art-background-play.md`).

## Open

- Next video after a track ends in the background does not start (`finding-track-end-in-background.md`); fixing
  it likely needs a patch to `MediaSessionHelper.java` like Brave's and more tracing.
- PiP then lock likely pauses (`finding-pip-close-suspends.md`), untested.
- Background play on YouTube is off whenever the user allows ads there (scriptlets go with ad block).
- Battery effect of 3, and behaviour under OEM battery managers (Samsung, Xiaomi kill foreground services more
  eagerly), only measurable on real phones. Audio was `-no-audio` on the emulator: evidence is clock, AAudio
  player state and media session state, not sound.
- Whether to give users a toggle (Brave has one). Bone's stance is defaults over settings; on by default here.
