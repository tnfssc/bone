// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone.motion;

import org.chromium.build.annotations.NullMarked;

/** Pure mathematical curves and color-blending helpers shared across Bone's motion surfaces. */
@NullMarked
public final class MathCurves {
    private MathCurves() {}

    public static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    public static float clamp01(float value) {
        return Math.max(0f, Math.min(1f, value));
    }

    public static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    public static float smoothstep(float edge0, float edge1, float x) {
        float t = clamp01((x - edge0) / Math.max(0.0001f, edge1 - edge0));
        return t * t * (3f - 2f * t);
    }

    public static float easeOutQuad(float t) {
        float u = 1f - clamp01(t);
        return 1f - u * u;
    }

    /**
     * Asymmetric rubber-band resistance: returns {@code offset} unchanged within {@code [min, max]}
     * and scales any overshoot past the bounds by {@code factor}.
     */
    public static float rubberBand(float value, float min, float max, float factor) {
        if (value < min) return min + (value - min) * factor;
        if (value > max) return max + (value - max) * factor;
        return value;
    }

    /** Linear per-channel ARGB blend without allocating or touching {@code android.graphics.Color}. */
    public static int argbLerp(int from, int to, float t) {
        float u = clamp01(t);
        int a0 = (from >>> 24) & 0xFF;
        int r0 = (from >>> 16) & 0xFF;
        int g0 = (from >>> 8) & 0xFF;
        int b0 = from & 0xFF;
        int a1 = (to >>> 24) & 0xFF;
        int r1 = (to >>> 16) & 0xFF;
        int g1 = (to >>> 8) & 0xFF;
        int b1 = to & 0xFF;
        int a = Math.round(a0 + (a1 - a0) * u);
        int r = Math.round(r0 + (r1 - r0) * u);
        int g = Math.round(g0 + (g1 - g0) * u);
        int b = Math.round(b0 + (b1 - b0) * u);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    /** Applies an opacity multiplier in {@code [0, 1]} to an ARGB color's alpha channel. */
    public static int multiplyAlpha(int argb, float factor) {
        int a = Math.round(((argb >>> 24) & 0xFF) * clamp01(factor));
        return (a << 24) | (argb & 0x00FFFFFF);
    }
}
