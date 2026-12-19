// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone.motion;

import org.chromium.build.annotations.NullMarked;

/**
 * Critically / near-critically damped 1D spring used across Bone's interruptible motion surfaces
 * (dock collapse, search hide, QR bubble, switcher deck, and bottom sheets).
 *
 * <p>Default tuning ({@code K = 230}, {@code Z = 0.9}) gives a snappy, slightly lively settle
 * (~260ms) with built-in 3x substepping and {@code dt} clamping ({@code <= 34ms}) so frame hitches
 * never destabilize integration.
 */
@NullMarked
public final class Spring1D {
    public static final float DEFAULT_STIFFNESS = 230f;
    public static final float DEFAULT_DAMPING_RATIO = 0.9f;
    public static final float DEFAULT_REST_EPS = 0.001f;
    public static final float MAX_FRAME_DT = 0.034f;
    public static final int DEFAULT_SUBSTEPS = 3;

    private final float mStiffness;
    private final float mDamping;
    private final float mRestEps;

    private float mPos;
    private float mVel;
    private float mTarget;

    public Spring1D() {
        this(0f, DEFAULT_STIFFNESS, DEFAULT_DAMPING_RATIO, DEFAULT_REST_EPS);
    }

    public Spring1D(float initial) {
        this(initial, DEFAULT_STIFFNESS, DEFAULT_DAMPING_RATIO, DEFAULT_REST_EPS);
    }

    public Spring1D(float initial, float restEps) {
        this(initial, DEFAULT_STIFFNESS, DEFAULT_DAMPING_RATIO, restEps);
    }

    public Spring1D(float initial, float stiffness, float dampingRatio, float restEps) {
        mStiffness = stiffness;
        mDamping = (float) (2.0 * dampingRatio * Math.sqrt(stiffness));
        mRestEps = restEps;
        mPos = initial;
        mTarget = initial;
    }

    /** Clamps raw frame delta seconds to prevent numerical blow-up on frame drops. */
    public static float clampDt(float dtSec) {
        if (dtSec <= 0f) return 1f / 60f;
        return Math.min(MAX_FRAME_DT, dtSec);
    }

    public float position() {
        return mPos;
    }

    public float velocity() {
        return mVel;
    }

    public float target() {
        return mTarget;
    }

    /** Immediately snaps position and target to {@code value} with zero velocity. */
    public void set(float value) {
        mPos = value;
        mTarget = value;
        mVel = 0f;
    }

    /** Updates the spring target while preserving current position and velocity. */
    public void to(float target) {
        mTarget = target;
    }

    /** Updates the spring target and injects an initial velocity (e.g. from a fling). */
    public void to(float target, float velocity) {
        mTarget = target;
        mVel = velocity;
    }

    /** Shifts both current position and target by {@code delta} without altering velocity. */
    public void shift(float delta) {
        mPos += delta;
        mTarget += delta;
    }

    /** Injects velocity without changing position or target. */
    public void setVelocity(float velocity) {
        mVel = velocity;
    }

    /** Advances the spring by {@code dtSec} using 3 substeps and automatic {@code dt} clamping. */
    public void advance(float dtSec) {
        advance(dtSec, DEFAULT_SUBSTEPS);
    }

    /** Advances the spring by {@code dtSec} using {@code substeps} Euler substeps. */
    public void advance(float dtSec, int substeps) {
        float clamped = clampDt(dtSec);
        int n = Math.max(1, substeps);
        float h = clamped / n;
        for (int i = 0; i < n; i++) {
            stepRaw(h);
        }
    }

    /** Single un-substepped integration step for callers that step multiple springs in lockstep. */
    public void stepRaw(float dtSec) {
        if (atRest()) return;
        float acc = -mStiffness * (mPos - mTarget) - mDamping * mVel;
        mVel += acc * dtSec;
        mPos += mVel * dtSec;
        if (Math.abs(mTarget - mPos) < mRestEps && Math.abs(mVel) < mRestEps * 8f) {
            mPos = mTarget;
            mVel = 0f;
        }
    }

    /**
     * Snaps the spring to its target immediately if position and velocity are within the given
     * tolerances (prevents long invisible sub-pixel settle tails).
     */
    public boolean snapIfWithin(float posEps, float velEps) {
        if (Math.abs(mPos - mTarget) <= posEps && Math.abs(mVel) <= velEps) {
            mPos = mTarget;
            mVel = 0f;
            return true;
        }
        return false;
    }

    public boolean atRest() {
        return mPos == mTarget && mVel == 0f;
    }
}
