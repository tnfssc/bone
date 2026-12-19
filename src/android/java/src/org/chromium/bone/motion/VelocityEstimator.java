// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone.motion;

import org.chromium.build.annotations.NullMarked;

/**
 * Pure-Java gesture velocity estimators unifying the ad-hoc EMA and windowed ring-buffer trackers
 * previously duplicated across {@code BoneChromeView} and {@code BoneSwitcherLayout}.
 */
@NullMarked
public final class VelocityEstimator {
    private VelocityEstimator() {}

    /**
     * Exponentially smoothed instantaneous velocity tracker (units per second). Used for
     * single-axis drags like manual dock hide and two-finger reveal.
     */
    public static final class Ema {
        private final float mPreviousWeight;
        private final float mSampleWeight;
        private float mLastPos;
        private long mLastTimeMs;
        private float mVelocity;
        private boolean mHasSample;

        public Ema() {
            this(0.45f, 0.55f);
        }

        public Ema(float previousWeight, float sampleWeight) {
            mPreviousWeight = previousWeight;
            mSampleWeight = sampleWeight;
        }

        public void reset(float initialPos, long nowMs) {
            mLastPos = initialPos;
            mLastTimeMs = nowMs;
            mVelocity = 0f;
            mHasSample = true;
        }

        public void addSample(float pos, long nowMs) {
            if (!mHasSample) {
                reset(pos, nowMs);
                return;
            }
            long dt = nowMs - mLastTimeMs;
            if (dt > 0L) {
                float instant = (pos - mLastPos) * 1000f / dt;
                mVelocity = mVelocity * mPreviousWeight + instant * mSampleWeight;
                mLastPos = pos;
                mLastTimeMs = nowMs;
            }
        }

        public float velocity() {
            return mVelocity;
        }

        public void clear() {
            mVelocity = 0f;
            mHasSample = false;
        }
    }

    /**
     * Fixed-size ring buffer computing recent average velocity over a trailing time window (units
     * per second). Used for 2D bottom-bar entry gestures in {@code BoneSwitcherLayout}.
     */
    public static final class Windowed {
        private static final int CAPACITY = 16;

        private final float[] mValues = new float[CAPACITY];
        private final long[] mTimesMs = new long[CAPACITY];
        private final long mWindowMs;
        private int mHead;
        private int mCount;

        public Windowed(long windowMs) {
            mWindowMs = windowMs;
        }

        public void reset() {
            mHead = 0;
            mCount = 0;
        }

        public void addSample(float value, long timeMs) {
            mValues[mHead] = value;
            mTimesMs[mHead] = timeMs;
            mHead = (mHead + 1) % CAPACITY;
            if (mCount < CAPACITY) mCount++;
        }

        /** Returns velocity in units/sec across the trailing window, or {@code 0} if sparse. */
        public float velocity() {
            if (mCount < 2) return 0f;
            int latest = (mHead - 1 + CAPACITY) % CAPACITY;
            long latestT = mTimesMs[latest];
            int oldest = latest;
            for (int i = 1; i < mCount; i++) {
                int idx = (latest - i + CAPACITY) % CAPACITY;
                oldest = idx;
                if (latestT - mTimesMs[idx] >= mWindowMs) break;
            }
            long dt = latestT - mTimesMs[oldest];
            if (dt <= 0L) return 0f;
            return (mValues[latest] - mValues[oldest]) * 1000f / dt;
        }
    }
}
