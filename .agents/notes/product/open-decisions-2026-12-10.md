---
name: Open product decisions from the default-browser QA pass (2026-12-10)
description: Things seen while using the dev build as a daily browser on the emulator that need the owner's call, each with what was seen and a recommendation
---

All seen on emulator-5554 (Pixel image, gesture nav, 420dpi), dev-x64 build of 2026-12-10, unless marked.

## 1. The bar's touch band hides the bottom ~52dp of every page

- Seen: with the bar shown, a touch anywhere across the width between the bubble's top and the pill belongs to the
  bar (`decision-bar-clears-system-gestures.md`). A test page with a fixed bottom nav: "Last" item tapped at
  y=2075 did nothing, at y=2020 it worked. A chat page's input sitting at the bottom: tapping it opened Bone search,
  not the page's field. The page is not shortened for the band; it draws under it.
- Sites with bottom tab bars (mobile web apps, chat, shops' "Add to cart" bars) are the common case, so this is
  felt daily.
- Recommendation: count the bubble band in the bottom-controls height, so the page ends above it (pages then lay
  out their fixed bottom UI clear of it; costs ~52dp of page while the bar shows, given back when it collapses on
  scroll). Second choice: pass taps beside the bubble through to the page and keep only swipes for the bar.
- **Interim, 2026-12-10 (orchestrating agent, owner away):** the second choice is done: taps beside the bubble
  reach the page, sideways/upward swipes there stay the bar's (`gestures/decision-band-taps-reach-page.md`). Still
  the owner's: whether the page should end above the bubble instead. What the bubble still covers on real-shaped
  pages: `.tmp/qa2/owner/`.

## 2. The collapsed bubble overlaps the page's bottom nav

- Seen: after scrolling, the bar collapses to the bubble, which rests over the top edge of a page's fixed bottom
  nav (centre item). Taps on the bubble open search, not the nav item.
- Recommendation: decide together with 1. If the page stays clear of the band (1), the collapsed bubble still sits
  over pages; accept it as Arc does, or shrink it to a pill handle at the screen edge when collapsed.

## 3. PiP window may cover the bar

- Seen: upstream moves the toolbar to the top while a video is in PiP; Bone's bar has no top form and lost its
  bubble there, so it is now kept at the bottom (`media/decision-pip-keeps-bar-at-bottom.md`). The PiP window
  starts near the bottom corner and can cover part of the bar; it can be dragged away.
- Recommendation: keep the bar at the bottom. If it bothers in daily use, start PiP at the top corner
  (`setSourceRectHint` area) rather than moving the bar.

## 4. Launcher shortcut "New tab"

- Seen: the launcher long-press shortcut is upstream's "New tab"; Bone now opens search there (no blank tab), so the
  label promises something Bone does not have. "New Incognito tab" opens an incognito NTP with search over it.
- Recommendation: rename to "Search" (string override in branding), keep "New Incognito tab".
- **Settled 2026-12-10 (orchestrating agent):** renamed to "Search" by `scripts/branding.py`
  (`docs/BRANDING.md`); seen on the emulator's launcher, and it opens the search box.

## 5. No "close incognito tabs" notification

- Seen: upstream's notification for closing incognito tabs did not appear; read: it is held back for 7 days after
  install on new profiles. Incognito tabs then stay until closed in the switcher.
- Recommendation: leave upstream's behaviour (it shows after the delay); revisit only if testers lose incognito
  tabs.

## 6. Status bar and nav strip stay light over the dark switcher

- Seen: the switcher is dark, the status bar and bottom strip keep the page's light colour. Read: upstream's
  status-bar colour follows the activity tab or a scrim; the only public entry is `onScrimColorChanged`, reachable
  from `//bone` only through `getRootUiCoordinatorForTesting` or a one-line accessor patch.
- Recommendation: one accessor patch line in RootUiCoordinator (or ChromeTabbedActivity) plus a scrim colour from
  `BoneSwitcherLayout` while it shows. Cheap but it is a new upstream line, so the owner's call.
- **Settled 2026-12-10 (orchestrating agent approved the line):** no accessor; the existing ChromeActivity hook
  passes `mRootUiCoordinator` to `BoneBrowser.attach` (+1 line). While the switcher shows: status bar dark (scrim
  input), navigation bar strip dark (bottom controls' colour, fed from the top theme provider), and the bar itself dark (toolbar row in the
  switcher's colour, incognito scheme for pill and icons, `BoneThemeSync` on both providers). Given back when it hides. See
  `gestures/card-switcher-compositor-layout.md`.

## 7. Brave Search URL says `source=csChrome`

- Seen: searches from the omnibox go to `search.brave.com/search?q=…&source=csChrome`. That is the template Brave
  gave Chrome's search-engine list; Brave may count it as Chrome traffic.
- Recommendation: ask Brave for a Bone source value or drop the parameter in Bone's prepopulated engine
  (`search/brave-default-patch.md`).
