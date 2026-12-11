---
name: Address bubble is one view in three places
description: BoneBubble draws the domain pill above the bar, the collapsed pill at the bottom edge and the growing search box; how it hands over to upstream's focused omnibox without a jump, and what still differs from the prototype
---

Decided and seen on emulator-5554, 2026-12-10. Supersedes `collapsed-bar-overlay.md` (BoneMiniBar is deleted).
Code: `src/android/java/src/org/chromium/bone/BoneBubble.java`, attached by `BoneBrowser` from
`ChromeActivity.initializeCompositorContent()`. Evidence: `.tmp/shots/bar4/` (6-start.png, tap1/tap3/close1/scroll1
sheets and mp4s).

- **One view, the owner's question answered yes.** A full-screen View right above `control_container` in the
  coordinator draws one rounded rect and takes touches inside it, and, with the bar shown, swipes across the full width from
  the bubble down to the bar; taps beside the bubble go to the page (`decision-band-taps-reach-page.md`). Springs: collapse (bar scrolled away →
  slides to the bottom edge, 8 dp above the system gesture strip), search (grows to the field), show. Prototype's ink chip
  `rgba(24,24,27,.88)`, white label, colour lerps to upstream's focused-field colour while it grows.
- **Collapse follows `getBottomControlOffset()`** (seen: slides with the bar, scroll1). Under BCIV Java may get
  offsets only at scroll ends; the spring smooths what arrives (inferred, not measured this pass).
- **Hand-over to the real omnibox** (read in source: `ToolbarPositionController.updateViewOffset` moves the control
  container by the IME inset while focused; seen: it moves with the keyboard animation on the emulator). The bubble
  aims at upstream's field + `mShift`; any move of the field is absorbed into the spring so the drawn box never
  jumps. After the first search it knows the keyboard lift (`sLift`) and heads straight for the final spot. Until
  the keyboard has settled the toolbar strip
  and `OmniboxSuggestionsContainer` are alpha 0, so the page stays under the growing bubble; then both fade in and
  the real field is revealed exactly where the bubble sits. Closing: the bubble shrinks back from the field's last
  place while the bar fades in. No upstream patch beyond the bar's.
- **Differs from the prototype:** upstream dims the page with its own scrim at focus (prototype dims too, less);
  suggestions and backdrop fade in after the keyboard, not with it; the focused field is upstream's (light, with
  mic, "Search Brave or type URL"), so the ink bubble turns light as it grows; the label does not slide with a
  sideways swipe; tapping beside the collapsed bubble does not bring the bar back (it would steal page taps).
- On the emulator the keyboard takes ~1 s to arrive, so tap→field takes ~2 s there; most of it is waiting for the
  IME.
- **Keyboard settle (changed 2026-12-10, review fix).** "Settled" used to be the field holding still for 3 frames,
  which a slow first frame of the keyboard animation satisfied early (bubble parked low, then jumped). Now the field
  counts as risen once it has moved up by more than a third of the IME height (IME inset minus the nav-bar inset,
  re-read on `onApplyWindowInsets`), or there is no soft keyboard, or twice the keyboard wait has passed. Read in
  source; seen on emulator with one keyboard height only (Gboard portrait), no rotation, no second keyboard.
- **Resting place (changed 2026-12-10, second review T3).** Computed from layout: the anchor's top inside the control
  container (sum of `getTop()`s) plus `mControls.getTop()` plus the container's resting translation, sampled only
  while not focused and with no keyboard (`translationY - getBottomControlOffset()`, which keeps
  `ToolbarPositionController`'s resting component). While search is open or the keyboard moves, the sampled value is
  used, so the target no longer follows the keyboard-shifted container or jumps when focus flips. See
  `decision-bubble-rest-from-layout.md`. `sLift` is used only in a window of the height it was learned at.
- **Typing gap.** While the url bar is focused and the IME is up, `BoneBar.gestureLift` is 0, so no gap opens between
  the field and the keyboard (seen on emulator 2026-12-10, `.tmp/review2-java/shots/c2-after2`).
- **Security sign.** Bubble asks `SecurityStateModel` for the tab's level (refreshed on `onSSLStateUpdated`): WARNING
  (HTTP) draws an amber triangle before the domain; DANGEROUS turns the chip red with a white sign. Seen on emulator:
  HTTP test server, https example.com (plain), expired.badssl.com interstitial (red).
- **Hairline and long press.** 1 dp 8 % white stroke round the ink chip, fading as it grows. Long press: LONG_PRESS
  haptic, then a list menu anchored on the bubble with the full URL (tap edits it, as tapping the bubble does), Copy
  link and Share (upstream's share sheet). Seen on emulator.

