---
name: Five-button floating bar built inside upstream's toolbar
description: How Bone's bar (reload/forward, tabs, +, QR, menu) is made from upstream ToolbarPhone with the address field hidden, why not AndroidBottomBar or a separate view, and what each button does
---

Decided 2026-12-10 (bar rebuild to `design/prototype/gestures.html` `.bar`). Code: `src/android/java/src/org/chromium/bone/BoneBar.java` (ui_java), wired by `BoneBrowser.java` (chrome_java).

- **Inside ToolbarPhone, not a new view.** `BoneBar.install()` (from `ToolbarPhone.onFinishInflate()`) turns upstream's
  `toolbar_buttons` row into the rounded floating pill (8 dp side margins, 56 dp pill 4 dp below the toolbar top, 60 dp
  buttons, radius 100 dp; toolbar lifted clear of the system gesture strip, `decision-bar-clears-system-gestures.md`)
  and adds three
  ImageButtons around upstream's own tab-switcher and menu buttons: reload, tabs, "+", QR, menu, evenly spaced. Keeping
  upstream's toolbar keeps its swipe handling, scroll-away (compositor texture), focus/omnibox, theme and incognito
  colours. `drawTabSwitcher()` paints the pill and Bone's buttons into the texture the compositor shows while the bar
  scrolls or a sideways swipe runs.
- **AndroidBottomBar rejected:** its actions are fixed in upstream code (home, glic, new tab, switcher, menu).
- **Address field hidden except while searching** (`hidesLocationBar()` from `drawLocationBar`, plus
  `setLocationBarRevealed()`): the address bubble (`address-bubble.md`) stands in for it.
- **Reload button is one button with three states** (`setNavState`): forward while the tab has forward history, stop
  while loading, reload otherwise; disabled on the empty state, native pages and in the card switcher (prototype
  dims it there). Reads the selected tab, not the activity tab, which is null during a sideways bar drag.
- **"+"** opens search in new-tab mode (`decision-plus-search-new-tab-on-submit.md`). **QR** see
  `finding-qr-scan-needs-play-services.md`. **Menu** keeps upstream's button, but opens on tap/hold, not on touch down
  (`finding-menu-button-opens-on-down.md`). Share stays in the menu. No back button: back is the system edge swipe.
- Labels for the three new buttons are English literals (content descriptions), like the switcher header.
