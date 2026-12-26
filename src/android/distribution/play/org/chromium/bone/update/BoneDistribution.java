// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone.update;

import org.chromium.build.annotations.NullMarked;

/** Google Play build: Play policy only lets Play update the app. */
@NullMarked
public final class BoneDistribution {
    /** Compile-time constant, so R8 drops the updater where it is false. */
    public static final boolean SELF_UPDATE = false;

    private BoneDistribution() {}
}
