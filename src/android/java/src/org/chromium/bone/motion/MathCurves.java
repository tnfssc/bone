// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone.motion;

import org.chromium.build.annotations.NullMarked;

/** Pure mathematical curves and color-blending helpers shared across Bone's motion surfaces. */
@NullMarked
public final class MathCurves {
    private MathCurves() {}

    public static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }

    public static float clamp01(float v) {
        return Math.max(0f, Math.min(1f, v));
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

    public static float rubberBand(float v, float min, float max, float factor) {
        if (v < min) return min + (v - min) * factor;
        if (v > max) return max + (v - max) * factor;
        return v;
    }

    public static int argbLerp(int from, int to, float t) {
        float u = clamp01(t);
        int out = 0;
        for (int shift = 0; shift <= 24; shift += 8) {
            int c0 = (from >>> shift) & 0xFF;
            int c1 = (to >>> shift) & 0xFF;
            out |= Math.round(c0 + (c1 - c0) * u) << shift;
        }
        return out;
    }

    public static int multiplyAlpha(int argb, float factor) {
        int a = Math.round(((argb >>> 24) & 0xFF) * clamp01(factor));
        return (a << 24) | (argb & 0x00FFFFFF);
    }
}
