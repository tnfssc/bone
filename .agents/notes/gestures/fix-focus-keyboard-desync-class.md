# Focus, keyboard, and hidden-bar desync class (2026-12-10)

## User report & reproduction

User report on phone (API 35+): fresh install -> open `google.com` -> tap `+` -> open `github.com` -> swipe across bottom bar -> keyboard popped open unexpectedly, and closing the keyboard left the UI broken (no bottom bar, no bubble, only a tiny stub at bottom-left).

Reproduced live on Android 36.1 x86_64 emulator (`dev-x64`) and traced across five related root causes in the same hidden-`location_bar` / focus / IME state-machine class:

1. **Stale per-tab `FuseboxSessionState` resurrecting with `mUrlFocusedWithoutAnimations = true` (the exact repro).**
   - Source read: `LocationBarMediator.java:3013-3029`, `LocationBarMediator.java:1151-1166`, `LocationBarNavigator.java:78-107`, `LocationBarModel.java:373-383`.
   - When `+` opens search on Tab 0, a `FuseboxSessionState` is activated on Tab 0. Submitting a URL with `openInNewTab = true` (`BoneOmnibox.route`) creates & selects Tab 1 synchronously, triggering `LocationBarMediator.onTabChanged(previousTab = Tab 0)`. Upstream calls `suspendInput()` (not `deactivate()`), leaving `Tab0.FuseboxSessionState.isSessionActive() == true`. The delayed `endInputAndFocusCurrentTab` runs later on Tab 1 (where `mCurrentInput == null`) and returns early.
   - Same leak happened on *any* tab switch during an active search (external intent, `window.open`, switcher, incognito switch).
   - Swiping back to Tab 0 caused `onTabChanged` to restore Tab 0's session with `mUrlFocusedWithoutAnimations = true` and `AutocompleteState.STANDBY` -> `mUrlCoordinator.requestFocus()` skipped `handleUrlFocusAnimation(true)` -> `ToolbarPhone` never expanded `location_bar` (stayed 42px wide), IME popped up, and `BoneBubble` hid `BoneBar` and revealed the 42px stub.
   - Hardware-keyboard NTP standby focus (`LocationBarMediator.showUrlBarCursorWithoutFocusAnimations`) had the same `mUrlFocusedWithoutAnimations = true` path.
   - **Fix:** 2 lines in `LocationBarMediator.java` calling `BoneOmnibox.disallowsUnanimatedFocus(mIsTablet)` and `BoneOmnibox.sessionToRestore(previousTab, mLocationBarDataProvider, mIsTablet)` (which deactivates both `previousTab` and destination tab sessions on phones and returns `null`).

2. **Exposed `url_bar` pixels in `BoneBar`'s 8dp side margins.**
   - `ui1.xml` showed `url_bar` clickable at `[0,2106][42,2253]` while `toolbar_buttons` started at `x=21`. Tapping `(10, 2195)` focused `url_bar` directly and popped the keyboard.
   - **Fix:** `BoneBar.install()` inserts a full-width transparent clickable `shield` view right behind `toolbar_buttons` (and above `location_bar`), toggled `GONE` only when `BoneBar.setLocationBarRevealed(toolbar, true)` runs. Preserves `toolbar_buttons` width so `ToolbarPhone`'s positive location-bar width math stays intact.

3. **Closing the soft keyboard (single Back or keyboard down-chevron) left search stuck open on a blank grey screen.**
   - Source read: `KeyboardHideHelper.java` is dead code in Chromium 159; IME consumes Back #1 and the keyboard hide chevron never notifies `LocationBarMediator`.
   - **Fix:** `BoneSuggestions.scrolledToStart()` tracks `sKeyboardHiddenByScroll` (zero extra upstream lines). `BoneBubble` listens to `KeyboardVisibilityDelegate` + `onApplyWindowInsets` and tracks `mSawKeyboard`; if IME hides while `mFocused && mSawKeyboard && hasWindowFocus() && !BoneSuggestions.isKeyboardHiddenByScroll()`, a 180ms debounced callback calls `mHost.onDismissSearch()` (`ToolbarManager.endFuseboxInput()` + stray-focus clear). Preserves suggestion-list scroll-to-hide-keyboard, hardware-keyboard search, and IME switching.

4. **`BoneBubble` / `BoneBar` state-machine hardening.**
   - `BoneBubble` now drives search state from `OmniboxStub.UrlFocusChangeListener` (`BoneBrowser.mSearchFocused`) AND `mUrlBar.hasFocus()`, with a next-frame self-heal that clears any unexpanded stray focus.
   - `BoneBubble.restingBarTop()` only samples `mRestTranslation` when `!mFocused && !keyboardShowing() && imeHeight() == 0 && mSearch.x < 0.01f`.
   - `BoneBubble.onDetachedFromWindow()` removes all observers (`BrowserControls`, `LayoutState`, `Fullscreen`, `OnGlobalFocusChangeListener`, `KeyboardVisibilityListener`) and cancels pending runnables.
   - `BoneBar.isTyping()` suppresses `gestureLift` whenever `urlBar.hasFocus()`; `fitToGestures()` defers compositor bitmap recapture (`onResized`) while `bar.group.getAlpha() < 0.99f` or `bar.revealed`, flushing in `setSearchProgress(0f)`.

5. **Cold-start clipped bottom bar (bottom half of pill chopped off on NTP cold start).**
   - Source read: `ToolbarPositionController.java:894-928`, `ToolbarPhone.java:3154-3181`.
   - Upstream assumed NTP toolbar sits at top under status bar, passing `systemTopInset` (63px) into `ToolbarPhone.onToEdgeChange()`, adding 63px `paddingTop` alongside Bone's 63px `paddingBottom` gesture lift.
   - **Fix:** 1 line in `ToolbarPositionController.onToEdgeChange()` (`if (BoneBar.keepsBarAtBottom()) consumeTopInset = false;`) plus defensive `paddingTop = 0` in `BoneBar.fitToGestures()` and `toolbarHeight()` when `bar.atBottom`.

## Verification (emulator `dev-x64`, 2026-12-10)

All verified with screenshots, `dumpsys input_method`, and `BoneBubble` logcat:
- Cold start (`No open tabs`): full unclipped pill + bubble.
- Left-edge `(10, 2195)`, right-edge `(1070, 2195)`, lift-band `(540, 2310)` taps: none open keyboard.
- Exact user repro (`github.com` -> `+` -> `google.com` -> scroll -> swipe right back to `github.com`): clean tab switch, `mInputShown=false`, bar + bubble intact.
- Single Back while searching: exits search cleanly back to page + bar + bubble.
- Keyboard down-chevron (`v`) while searching: exits search cleanly back to page + bar + bubble.
- Scroll into suggestions list (`"a"`): keyboard hides, suggestions stay open; Back closes cleanly.
