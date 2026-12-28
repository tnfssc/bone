// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone.shell;

import org.chromium.bone.motion.BoneMotion;
import org.chromium.build.annotations.NullMarked;
import org.chromium.build.annotations.Nullable;

/**
 * Formal single-source-of-truth state machine for Bone's shell overlays and bottom dock pose.
 *
 * <p>Guarantees three invariants by construction:
 * <ol>
 *   <li><b>Mutually-exclusive active mode:</b> at most one modal overlay ({@code CONTROL_CENTER},
 *       {@code SWITCHER_CONTROL_CENTER}, {@code SEARCH}, {@code FIND}) owns the shell at any time.
 *   <li><b>Monotonic session-token ownership:</b> every {@link #enter(Mode)} mints a fresh token,
 *       invalidating all prior overlays so late inset, layout, animation, or dismiss callbacks from
 *       a superseded/dying overlay are algebraically incapable of mutating dock pose or exiting the
 *       new mode.
 *   <li><b>Pure dock-pose derivation:</b> {@link #computeDockPose} only reads Control Center pose
 *       fields while {@code mode == CONTROL_CENTER}, making a URL bar stuck mid-screen in
 *       {@code BROWSING} unreachable from any transition sequence.
 * </ol>
 */
@NullMarked
public final class BoneShellState {
    public enum Mode {
        BROWSING,
        SWITCHER,
        CONTROL_CENTER,
        SWITCHER_CONTROL_CENTER,
        SEARCH,
        FIND,
    }

    /** Immutable render state for {@link BoneChromeView}'s dock, tray, and reveal edge. */
    public record DockPose(
            boolean visible,
            boolean showRevealEdge,
            float elevationDp,
            float tx,
            float ty,
            float scale,
            float alpha,
            float floatingMix,
            float trayAlpha) {}

    private Mode mMode = Mode.BROWSING;
    private boolean mBaseSwitcher;
    private long mToken;

    // Control Center floating-dock-cap pose (valid ONLY while mMode == Mode.CONTROL_CENTER).
    private float mCcDockOffsetY;
    private float mCcDockAlpha = 1f;
    private float mCcScrimAlpha;

    private @Nullable Runnable mListener;

    public void setListener(@Nullable Runnable listener) {
        mListener = listener;
    }

    public Mode mode() { return mMode; }
    public long token() { return mToken; }
    public boolean isBaseSwitcher() { return mBaseSwitcher; }

    public boolean isOverlayOpen() {
        return mMode != Mode.BROWSING && mMode != Mode.SWITCHER;
    }

    public boolean isActive(long token, Mode expected) {
        return token > 0L && token == mToken && mMode == expected;
    }

    /**
     * Atomically transitions into {@code next}, minting a new ownership token that invalidates all
     * prior overlay sessions and clears stale Control Center pose whenever leaving it.
     */
    public long enter(Mode next) {
        mToken++;
        if (next == Mode.SWITCHER || next == Mode.SWITCHER_CONTROL_CENTER) {
            mBaseSwitcher = true;
        } else if (next == Mode.BROWSING) {
            mBaseSwitcher = false;
        }
        if (next != Mode.CONTROL_CENTER) {
            clearControlCenterPose();
        }
        mMode = next;
        notifyListener();
        return mToken;
    }

    /**
     * Exits the active overlay ONLY if {@code token} still owns the shell. Stale tokens from a
     * dying/superseded overlay are silently ignored.
     */
    public boolean exit(long token) {
        if (token <= 0L || token != mToken) return false;
        Mode target = mBaseSwitcher ? Mode.SWITCHER : Mode.BROWSING;
        if (mMode == target) return false;
        clearControlCenterPose();
        mToken++;
        mMode = target;
        notifyListener();
        return true;
    }

    /**
     * Synchronizes Chromium's underlying layout ({@code BROWSING} vs {@code BONE_SWITCHER}) with
     * the shell state machine without clobbering an active {@code SEARCH} or {@code FIND} handoff.
     */
    public void syncBaseLayout(boolean switcherActive) {
        boolean changed = (mBaseSwitcher != switcherActive);
        mBaseSwitcher = switcherActive;
        if (switcherActive) {
            // Entering switcher invalidates BROWSING-only overlays (Control Center cap, Search, Find).
            if (mMode != Mode.SWITCHER && mMode != Mode.SWITCHER_CONTROL_CENTER) {
                clearControlCenterPose();
                mToken++;
                mMode = Mode.SWITCHER;
                changed = true;
            }
        } else {
            // Returning to BROWSING exits switcher modes, while preserving an active SEARCH / FIND handoff.
            if (mMode == Mode.SWITCHER || mMode == Mode.SWITCHER_CONTROL_CENTER) {
                clearControlCenterPose();
                mToken++;
                mMode = Mode.BROWSING;
                changed = true;
            }
        }
        if (changed) notifyListener();
    }

    /**
     * Updates the Floating Dock Cap pose ONLY when {@code token} is the live
     * {@link Mode#CONTROL_CENTER} session. Stale calls from dismissing sheets are ignored.
     */
    public boolean setControlCenterPose(long token, float dockOffsetY, float dockAlpha, float scrimAlpha) {
        if (!isActive(token, Mode.CONTROL_CENTER)) return false;
        mCcDockOffsetY = dockOffsetY;
        mCcDockAlpha = BoneMotion.clamp01(dockAlpha);
        mCcScrimAlpha = BoneMotion.clamp01(scrimAlpha);
        notifyListener();
        return true;
    }

    public float ccDockOffsetY() { return mMode == Mode.CONTROL_CENTER ? mCcDockOffsetY : 0f; }
    public float ccDockAlpha() { return mMode == Mode.CONTROL_CENTER ? mCcDockAlpha : 1f; }
    public float ccScrimAlpha() { return mMode == Mode.CONTROL_CENTER ? mCcScrimAlpha : 0f; }

    private void clearControlCenterPose() {
        mCcDockOffsetY = 0f;
        mCcDockAlpha = 1f;
        mCcScrimAlpha = 0f;
    }

    private void notifyListener() {
        if (mListener != null) mListener.run();
    }

    /**
     * Pure deterministic calculation of the bottom dock & tray visual pose.
     *
     * <p>Guarantees that outside {@link Mode#CONTROL_CENTER}, {@code ccDockOffsetY} and elevated
     * floating-cap state can never leak onto the dock.
     */
    public DockPose computeDockPose(
            boolean isBrowsingOrSwipeLayout,
            boolean isSwitcherLayout,
            boolean fullscreen,
            boolean topControls,
            boolean kbShowing,
            boolean manualHidden,
            float collapsePos,
            float hideDistPx,
            float sw,
            float swCardBottomDeltaY,
            float swCardScale,
            float swFollowX) {
        boolean ccCap = (mMode == Mode.CONTROL_CENTER);
        boolean hidden = (mMode == Mode.SEARCH)
                || (mMode == Mode.FIND)
                || (mMode == Mode.SWITCHER_CONTROL_CENTER)
                || fullscreen
                || topControls
                || (!isBrowsingOrSwipeLayout && !(isSwitcherLayout && sw < 0.99f))
                || (!ccCap && sw <= 0.01f && kbShowing);
        if (hidden) {
            return new DockPose(false, false, 0f, 0f, 0f, 1f, 0f, 0f, 0f);
        }

        float c = ccCap ? 0f : BoneMotion.clamp01(collapsePos);
        boolean showReveal = !ccCap && manualHidden && isBrowsingOrSwipeLayout && c > 0.8f;
        float liftY = ccCap ? mCcDockOffsetY : swCardBottomDeltaY;
        float swAlpha = ccCap ? mCcDockAlpha : (1f - BoneMotion.smoothstep(0.42f, 0.78f, sw));
        float alpha = (1f - c) * swAlpha;
        float tx = ccCap ? 0f : swFollowX * (1f - BoneMotion.smoothstep(0.45f, 0.85f, sw));
        float ty = c * hideDistPx + liftY;
        float scale = ccCap ? 1f : (1f - 0.04f * c) * swCardScale;
        float detachMix = ccCap
                ? BoneMotion.smoothstep(0.0f, 0.25f, mCcScrimAlpha)
                : BoneMotion.smoothstep(0.02f, 0.26f, sw);
        float trayAlpha = (1f - c) * (1f - detachMix);
        float elevDp = ccCap ? 12f : 0f;
        return new DockPose(alpha > 0.02f, showReveal, elevDp, tx, ty, scale, alpha, detachMix, trayAlpha);
    }

    /** Policy decision for Search / Find overlays when the Activity resumes after pause/background. */
    public enum InputResumeAction {
        /** Dismiss the overlay cleanly (e.g. empty search left open across backgrounding). */
        DISMISS,
        /** Re-request the soft keyboard cleanly (non-empty query where IME was up before pause). */
        RESTORE_KEYBOARD,
        /** Keep the overlay open with cursor visibility synced to keyboard availability. */
        KEEP_IDLE,
    }

    /**
     * Pure invariant: whether a Bone text-input overlay's cursor should be visible.
     *
     * <p>Prevents a stranded blinking cursor when the soft keyboard is closed (after background/resume,
     * scroll-to-hide, or Find match stepping), while preserving the cursor for hardware-keyboard typing.
     */
    public static boolean shouldShowInputCursor(
            boolean overlayOpen,
            boolean kbShowing,
            boolean kbHiddenByUser,
            boolean sawSoftKeyboard,
            boolean hasHardwareKeyboard) {
        if (!overlayOpen || kbHiddenByUser) return false;
        return kbShowing || (hasHardwareKeyboard && !sawSoftKeyboard);
    }

    /** Pure resume policy for {@link BoneSearchController} after Activity pause/background. */
    public static InputResumeAction searchResumeAction(
            boolean hasUserText,
            boolean wasKbUpBeforePause,
            boolean kbShowingNow,
            boolean kbHiddenByScroll,
            boolean hasHardwareKeyboard) {
        if (!hasUserText) {
            if (!kbShowingNow && (wasKbUpBeforePause || !hasHardwareKeyboard)) {
                return InputResumeAction.DISMISS;
            }
            return InputResumeAction.KEEP_IDLE;
        }
        if (wasKbUpBeforePause && !kbHiddenByScroll && !kbShowingNow) {
            return InputResumeAction.RESTORE_KEYBOARD;
        }
        return InputResumeAction.KEEP_IDLE;
    }
}
