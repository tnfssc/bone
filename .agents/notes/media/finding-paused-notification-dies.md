---
name: A paused background session dies after ~1 min unless two more flags are set
description: Pausing from the notification or a headset while Bone is in the background loses the notification ~70 s later (Android stops the idle service, upstream then hides all media notifications), and the page freezes so a later Play is silent. AllowMultipleMediaNotifications plus disabling stop-in-background fixes both; a longer freeze delay does not (read and checked on the emulator 2026-12-10)
---

Tags: **[read]** 159.0.8154.58, **[device]** `bone_bg` emulator, dev-x64 2026-12-10, plain `<video>` page and
m.youtube.com, all runs with `--disable-background-media-suspend`. **[inferred]**.

## Two separate failures

1. **Notification and media session vanish 65-70 s after pause** [device]. Logcat:
   `ActivityManager: Stopping service due to app idle: ... ChromeMediaNotificationControllerServices$PlaybackListenerService`.
   On pause Chrome takes the service out of the foreground (notification stays, dismissible); Android stops an idle
   background-started service about a minute after the app leaves the foreground.
   [read] `ChromeMediaNotificationControllerDelegate.ListenerService.onDestroy()` then calls
   `MediaNotificationManager.hideForAllTabs()` unless `MediaNotificationManager.isMultipleMediaNotificationsEnabled()`,
   which is `ChromeFeatureList.AllowMultipleMediaNotifications` (off by default, chrome://flags "Allow multiple
   media notifications", code still changing upstream, last touched 2026-12-01). `MediaNotificationController.processIntent`
   documents the intended multi-notification behaviour: the paused notification outlives its service, and a
   notification action restarts it.
   Seen with no flag: session gone at +70 s, `cmd media_session dispatch play` did nothing, same on YouTube.
2. **Page freezes, so Play un-pauses nothing** [device]. With `AllowMultipleMediaNotifications` alone, after a 300 s
   pause the session and notification were still there, Play turned the session to PLAYING and `video.paused` to
   false, but `currentTime` stayed at 25.8 for 35 s: the page had logged a `freeze` event 90 s after the pause.
   [read] `PageSchedulerImpl::UpdateFrozenState` (`stop-in-background`, on for Android) freezes a hidden page
   once it is silent; `HTMLMediaElement::ContextLifecycleStateChanged(kFrozen)` → `WebMediaPlayerImpl::OnFrozen`
   sets `was_suspended_for_frame_closed_or_frozen_`. Nothing unfreezes a hidden page when the browser's media
   session resumes it.
   The `DelayForBackgroundTabFreezingMills` param does not help: with 30 min the page still froze 130 s after the
   pause. [read] When the process is about to be cached/frozen by Android, `PreFreezeBackgroundMemoryTrimmer`
   runs registered tasks early with `MemoryReductionTaskContext::kProactive`, and `UpdateFrozenState` freezes at
   once for that context, whatever the delay. [inferred] that is the trigger here (timing fits: the service stop
   makes the app cacheable).

## What works [device]

`--enable-features=AllowMultipleMediaNotifications --disable-features=stop-in-background` (with the media switch):
- media key pause, 150 s with screen off, media key play: t 25.9 → 61.1 in 35 s, session PLAYING, no `freeze`.
- Real notification buttons (tapped in the shade): Pause, 95 s screen off (service already stopped, paused
  notification still shown with a Play button), Play: t 109 → 141 in 30 s. Logcat
  `Background started FGS: Allowed ... uidState: LAST` — Android allows the restart from a notification action
  and (seen earlier) from media-button dispatch (`MediaSessionService: tempAllowlistTargetPkgIfPossible`).

## Cost of turning off stop-in-background [inferred]

Hidden pages are no longer frozen by Blink; they still get hidden-page timer throttling and intensive throttling
(1 wake-up/min after 5 min). It matters for background tabs while Bone is in front, and for the renderer while
Bone holds a media foreground service; a Bone process with no foreground service is cached and frozen by Android's
app freezer anyway. Battery and memory effect not measured. The alternative is an upstream patch that treats a page
with a controllable media session as not backgrounded in `PageSchedulerImpl::IsBackgrounded()`, which needs
plumbing from the browser; not worth it before measuring the flag.
