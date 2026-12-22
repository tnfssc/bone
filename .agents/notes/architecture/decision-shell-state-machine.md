# Decision: Formal Shell State Machine (`BoneShellState`)

## Root Cause (Stuck URL Bar / Stale Overlay Class)
Before `BoneShellState`, Bone's shell tracked modal overlays via independent booleans (`mSearchActive`, `mFindActive`, `mControlCenterOpen`) and sticky pose fields (`mCcDockOffsetY`) mutated directly by asynchronous controllers. During a handoff (e.g. Control Center → Find in Page):
1. `BoneSheetHost.dismissForHandoff()` notified `onDismissed()` (setting `mControlCenterOpen = false`) while keeping `mRoot` attached for 130ms to fade out.
2. Opening Find in Page raised the soft keyboard (`IME`), delivering `onApplyWindowInsets` to the still-attached dying Control Center root.
3. `BoneSheetHost.applyWindowInsets()` called `applyPose()` → `BoneControlCenter.onPoseChanged()`, which re-set `mControlCenterOpen = true` and `mCcDockOffsetY = -800px` after `onDismissed()` had already fired. Closing Find in Page left the URL bar permanently stranded mid-screen.

## Formal Fix
- **`BoneShellState`** (`src/android/java/src/org/chromium/bone/shell/BoneShellState.java`) is the single authoritative state machine for shell overlays (`BROWSING`, `SWITCHER`, `CONTROL_CENTER`, `SWITCHER_CONTROL_CENTER`, `SEARCH`, `FIND`):
  1. **Mutually-exclusive mode**: `enter(Mode)` atomically switches ownership and clears transient Control Center pose whenever leaving `CONTROL_CENTER`.
  2. **Monotonic session tokens**: every `enter(Mode)` increments `mToken`; `setControlCenterPose(token, ...)` and `exit(token)` reject any stale token.
  3. **Pure dock-pose derivation**: `computeDockPose(...)` only reads `mCcDockOffsetY` while `mode == CONTROL_CENTER`; outside `CONTROL_CENTER`, `ty` / `floatingMix` / `elevationDp` cannot carry stale offsets.
- **`BoneSheetHost`** detaches `OnApplyWindowInsetsListener` immediately on `dismissForHandoff()` / `dismissImmediate()` and suppresses `applyWindowInsets` / `applyPose` when `mDismissing && !mDismissPending`.
- **`BoneShellStateTest`** exhaustively verifies the 6×6 mode transition matrix, the exact Find-in-Page late-inset repro, switcher-to-Find base layout sync, and 10,000 randomized adversarial transitions in `scripts/test_core.sh`.
