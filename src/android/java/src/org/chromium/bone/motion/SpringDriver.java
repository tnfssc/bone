// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone.motion;

import android.view.View;

import org.chromium.build.annotations.NullMarked;

/** Single {@link View#postOnAnimation} VSYNC loop with clamped {@code nanoTime()} delta seconds. */
@NullMarked
public final class SpringDriver {
    public interface Callback {
        boolean onFrame(float dtSec);
    }

    private final View mHost;
    private final Callback mCallback;
    private final Runnable mTick = this::step;
    private boolean mQueued;
    private long mLastNanos;

    public SpringDriver(View host, Callback callback) {
        mHost = host;
        mCallback = callback;
    }

    public void start() {
        if (mQueued) return;
        mQueued = true;
        mLastNanos = 0L;
        mHost.postOnAnimation(mTick);
    }

    public void stop() {
        mQueued = false;
        mLastNanos = 0L;
        mHost.removeCallbacks(mTick);
    }

    private void step() {
        mQueued = false;
        long now = System.nanoTime();
        float dt =
                mLastNanos == 0L ? 1f / 60f : Spring1D.clampDt((now - mLastNanos) / 1_000_000_000f);
        mLastNanos = now;
        if (mCallback.onFrame(dt)) {
            if (!mQueued) {
                mQueued = true;
                mHost.postOnAnimation(mTick);
            }
        } else {
            mLastNanos = 0L;
        }
    }
}
