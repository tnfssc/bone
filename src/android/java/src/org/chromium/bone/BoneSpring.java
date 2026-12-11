// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone;

import org.chromium.build.annotations.NullMarked;

/**
 * The damped spring every Bone motion settles with, ported from design/prototype/gestures.html
 * (class Spring there) so the device moves like the prototype: stiffness 230, damping ratio 0.9,
 * time in seconds. A spring can be grabbed mid-flight ({@link #set}) and released with the
 * finger's velocity ({@link #to(float, float)}), so every animation built on it is interruptible.
 */
@NullMarked
final class BoneSpring {
    private static final float K = 230f;
    private static final float Z = 0.9f;

    /** Current value, velocity (units per second) and target. */
    float x;
    float v;
    float t;

    private final float mEps;

    BoneSpring(float x, float eps) {
        this.x = x;
        this.t = x;
        mEps = eps;
    }

    /** Jumps to {@code x} and stops there (the finger holds it). */
    void set(float x) {
        this.x = x;
        this.t = x;
        this.v = 0;
    }

    /** Heads for {@code target} from where it is, keeping its velocity. */
    void to(float target) {
        this.t = target;
    }

    /** Heads for {@code target}, starting with velocity {@code velocity} (from the release). */
    void to(float target, float velocity) {
        this.t = target;
        this.v = velocity;
    }

    boolean atRest() {
        return x == t && v == 0;
    }

    void step(float dt) {
        if (atRest()) return;
        float a = -K * (x - t) - 2 * (float) Math.sqrt(K) * Z * v;
        v += a * dt;
        x += v * dt;
        if (Math.abs(v) < mEps * 8 && Math.abs(x - t) < mEps) {
            x = t;
            v = 0;
        }
    }
}
