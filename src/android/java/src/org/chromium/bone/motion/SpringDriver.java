// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone.motion;

import android.view.View;

import org.chromium.build.annotations.NullMarked;

/**
 * Single {@link View#postOnAnimation(Runnable)} frame driver with clamped {@code System.nanoTime()}
 * delta seconds. Replaces the duplicated choreographer/nanoTime loops previously copy-pasted across
 * {@code BoneChromeView}, {@code BoneControlCenter}, and sheet controllers.
 */
@NullMarked
public final class SpringDriver {
    /** Frame tick callback; return {@code true} to keep running on the next VSYNC. */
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

    /** Schedules the next VSYNC tick if not already queued. */
    public void start() {
        if (mQueued) return;
        mQueued = true;
        mLastNanos = 0L;
        mHost.postOnAnimation(mTick);
    }

    /** Stops any pending VSYNC tick immediately. */
    public void stop() {
        mQueued = false;
        mLastNanos = 0L;
        mHost.removeCallbacks(mTick);
    }

    public boolean isRunning() {
        return mQueued;
    }

    private void step() {
        mQueued = false;
        long now = System.nanoTime();
        float dt =
                mLastNanos == 0L
                        ? 1f / 60f
                        : Spring1D.clampDt((now - mLastNanos) / 1_000_000_000f);
        mLastNanos = now;
        boolean keepGoing = mCallback.onFrame(dt);
        if (keepGoing && !mQueued) {
            mQueued = true;
            mHost.postOnAnimation(mTick);
        } else if (!keepGoing) {
            mLastNanos = 0L;
        }
    }
}
