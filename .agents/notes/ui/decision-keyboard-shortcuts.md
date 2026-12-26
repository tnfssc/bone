---
name: Hardware keyboard shortcuts in Bone's floating shell
description: Routes Chromium keyboard shortcuts and hardware key navigation cleanly to Bone's own Search, Find, Control Center, 3D Switcher, and sheets
---

## Problem (2026-12-26)

With Bone's custom shell running on both phones and tablets (`v0.3.7`–`v0.3.8`), Chromium's upstream keyboard shortcut pipeline failed or targeted hidden stock Chrome UI:

1. **`Ctrl+L` / `Alt+D` / `Ctrl+K` / `Ctrl+E` did nothing:** `ChromeTabbedActivity.onMenuOrKeyboardAction` focused Chromium's stock `UrlBar`, which `BoneSearchController.attach()` marks `setFocusable(false)` to prevent stray focus.
2. **`Ctrl+F` / `Ctrl+G` / `F3` opened hidden stock `FindToolbarPhone`** via `RootUiCoordinator` instead of `BoneFindBar`, and lost forward/reverse direction for `Ctrl+G` / `Ctrl+Shift+G` / `F3` / `Shift+F3`.
3. **`Alt+E` / `Alt+F` / `Menu` targeted stock `AppMenuCoordinator`** instead of `BoneControlCenter`.
4. **`Escape` did nothing** in `BoneSearchController`, `BoneFindBar`, `BoneControlCenter`, `BoneSwitcherLayout`, or `BoneUiKit.createDialog` sheets (History, Downloads, QR, `BoneMenu`), because Bone registers Android Back callbacks rather than Chromium's `BackPressManager` escape hook.
5. **`Ctrl+W` bypassed Bone's pin protection and empty-state invariant** (closing the last real tab left 0 tabs instead of `BoneBrowser.openEmptyState`).
6. **`Ctrl+Shift+A` / `Alt+Shift+A` launched stock `SearchActivity`** instead of toggling `BoneSwitcherLayout`.
7. **No keyboard navigation inside `BoneSearchController` or `BoneSwitcherLayout`**, and no Mac `Meta` (`Cmd`) primary-modifier support.

## Architecture

- **Minimal upstream hooks (2 files, 15 lines total):**
  - `patches/chrome/android/java/src/org/chromium/chrome/browser/app/ChromeActivity.java.patch`: calls `BoneBrowser.dispatchKeyEvent(this, event)` before `KeyboardShortcuts.dispatchKeyEvent(...)` in `preHandleKeyboardEvent` and `handleKeyboardEvent` (covers IME-bypassed hardware keys on webpages).
  - `patches/chrome/android/java/src/org/chromium/chrome/browser/ChromeTabbedActivity.java.patch`: 1-line hooks at the top of `onMenuOrKeyboardAction`, `dispatchKeyEvent`, and before `KeyboardShortcuts.onKeyDown` in `onKeyDown`.
- **Pure-Java classifier + Android dispatcher:**
  - `src/android/java/src/org/chromium/bone/shell/BoneShortcutMapper.java`: zero-Android-import key/modifier/surface classifier (`mapPreDispatch`, `mapKeyDown`, `allowsRepeat`), covered by host-JVM tests in `src/android/javatests/src/org/chromium/bone/shell/BoneShortcutMapperTest.java`.
  - `src/android/java/src/org/chromium/bone/shell/BoneKeyboardShortcuts.java`: `KeyEvent` bridge delegating Bone-owned UI actions to `BoneBrowser` and engine/page commands (reload, back/forward, zoom, print, save, view source, history, downloads, reopen closed tab) cleanly back through `ChromeActivity.onMenuOrKeyboardAction`.
- **Overlay & switcher ergonomics:**
  - `BoneSearchController`: `Ctrl+L`/`Alt+D` opens with current URL selected (or selects all when open); `Ctrl+K`/`Ctrl+E` opens cleared search; `Up`/`Down`/`Tab`/`Shift+Tab` navigate reversed suggestions with accent highlight; `Right`/`Tab` accepts inline autocomplete; `Enter`/`Numpad Enter` activates selection or submits; `Escape` dismisses and restores focus to the active tab's `ContentView`.
  - `BoneFindBar`: `Ctrl+F` opens/refocuses; `Enter`/`Ctrl+G`/`F3` step next; `Shift+Enter`/`Ctrl+Shift+G`/`Shift+F3` step previous; `Escape` dismisses and restores tab focus.
  - `BoneControlCenter`: `Alt+E`/`Alt+F`/`Menu` toggles; `Ctrl+,` opens directly at Settings (`StartPage.SETTINGS`); `Escape` closes nested menus, pops sub-pages, or dismisses.
  - `BoneSwitcherLayout`: `Ctrl+Shift+A`/`Alt+Shift+A` toggles; `Left`/`Right` and `Ctrl+Tab`/`Ctrl+Shift+Tab` step cards; `Enter`/`Space` opens centered card; `Ctrl+1..9` opens specific/last card; `Ctrl+W`/`Backspace`/`Delete` closes centered unpinned card; `Escape` returns to page.
  - `BoneUiKit.createDialog`: handles `KEYCODE_ESCAPE` on all API levels (31+) so standalone History, Downloads, QR, and `BoneMenu` dialogs close on Escape.
  - Supports both `Ctrl` and Mac `Meta` (`Cmd`) primary modifiers (plus `Cmd+[`/`Cmd+]` back/forward and `Cmd+Shift+[`/`Cmd+Shift+]` prev/next tab) without intercepting standard text-editing combos (`Ctrl+A/C/V/X/Z`).
