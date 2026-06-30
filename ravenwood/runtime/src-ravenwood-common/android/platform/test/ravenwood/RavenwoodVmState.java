/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package android.platform.test.ravenwood;

import java.util.Objects;

/**
 * Holds the VM state for Ravenwood, such as UID, PID, and target SDK version.
 */
public final class RavenwoodVmState {
    private static RavenwoodVmState sInstance;

    private final int mUid;
    private final int mTargetSdkVersion;

    private RavenwoodVmState(int uid, int targetSdkVersion) {
        mUid = uid;
        mTargetSdkVersion = targetSdkVersion;
    }

    /**
     * Initialize the VM state. Must be called only once.
     */
    static void init(int uid, int targetSdkVersion) {
        if (sInstance != null) {
            throw new IllegalStateException("RavenwoodVmState already initialized");
        }
        sInstance = new RavenwoodVmState(uid, targetSdkVersion);
    }

    /**
     * Returns the singleton instance.
     */
    public static RavenwoodVmState getInstance() {
        return Objects.requireNonNull(sInstance, "RavenwoodVmState not initialized");
    }

    public int getUid() {
        return mUid;
    }

    public int getTargetSdkVersion() {
        return mTargetSdkVersion;
    }
}
