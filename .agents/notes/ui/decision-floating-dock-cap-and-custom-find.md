# Decision: Floating Dock Cap (Option 2), In-Card Settings & Custom Find Bar

## Decisions
1. **Control Center Sheet Motion — Option 2 (Floating Dock Cap):**
   - `BoneControlCenter` mounts directly in the Activity's overlay parent right before `BoneChromeView` (no separate `Dialog` window, no duplicate `mHomeDock`).
   - The single real `BoneDockView` floats 10dp above the rising sheet top edge (`BoneChromeView.setControlCenterPose`) across Home and all in-card sub-pages (`Settings`, `History`, `Downloads`, etc.), glides back to its resting home Y on swipe-down while the sheet slides cleanly away beneath it, and fades softly out only as the sheet expands upward (~88% height) where headroom runs out.
   - Eliminates top/bottom clipping morph, dock swap snaps, and close-down-then-reopen bounces when tapping `+` / domain / `New Private` while open (`BoneSheetHost.dismissForHandoff()`).
2. **2-Detent Upward Expand & Multi-Level `PageStack`:**
   - All Control Center pages (`Home`, `Settings`, `Site Permissions`, `Clear Browsing Data`, `History`, `Downloads`) support dragging up to ~88% viewport height with fixed-height zero-reflow `PageStack`.
   - Every exposed setting is deliberately Bone-designed in-card (dropped Autofill & raw Chromium "All browser settings").
3. **Darken Websites:**
   - Removed the `isNightModeEnabled(webContents)` gate in `WebContentsThemeClient.java` so explicit Darken works in both Light and Dark themes.
   - Global default lives in Bone Settings > Appearance; Control Center `Darken` tile toggles per-site override on tap and opens a `BoneMenu` on long-press (per-site On / Off / Use global / Global toggle).
4. **Quiet Address Bar & Custom Find Bar:**
   - Removed the emerald dot on normal HTTPS sites (dot only appears on warning/dangerous pages); replaced `PIN` with a 45°-tilted minimal thumbtack.
   - Replaced Chromium's top `FindToolbar` and legacy right-edge `FindResultBar` strip with `BoneFindBar` (54dp bottom liquid-glass pill synced 1:1 to IME via `InsetObserver`, backed directly by `FindInPageBridge`).
5. **Borderless Docked Bottom Bar, Two-Finger Hide (`TouchEventObserver`) & Double Swipe-Up:**
   - At rest in `BROWSING`, the bottom bar is a single unified borderless docked bar (`BoneDockView.setFloatingMix(0f)` inside `mDockTray`, zero nested pill borders/shadows) reserving real viewport height (`64dp` above system nav chin via `BottomControlsStacker` with `LayerScrollBehavior.NEVER_SCROLL_OFF`).
   - On lift into Control Center or Recent Tabs, `mDockTray` dissolves (`1 - detachMix`) while `BoneDockView` cross-morphs 1:1 (`setFloatingMix(detachMix)`) into detached frosted floating pills with borders and elevation.
   - Two-finger swipe down/up is wired via `CompositorViewHolder.addTouchEventObserver` (`mayInterceptTouchSequenceInWebContents() = true`) so it receives touches under Android 15+ `InputOnViz` with zero upstream patches and cleanly cancels webpage scroll/zoom when hiding or restoring the bar.
   - Swipe up on the bottom bar -> Recent Tabs (`BoneSwitcherLayout`); swipe up again anywhere along the switcher's bottom bar (`Tabs | Private | Closed` pill, gap, or `+`) -> Control Center sheet mounted in `android.R.id.content` cleanly above the switcher.
