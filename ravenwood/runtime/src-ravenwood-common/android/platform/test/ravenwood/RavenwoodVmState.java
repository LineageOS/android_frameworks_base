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

import android.annotation.NonNull;

import java.util.Objects;

/**
 * Holds the VM state for Ravenwood, such as UID, PID, target SDK version, package names, etc.
 */
public final class RavenwoodVmState {
    public static final int DEFAULT_APPLICATION_UID = 12345;
    public static final int DEFAULT_TARGET_SDK_LEVEL = 10000;
    public static final String DEFAULT_PACKAGE_NAME = "com.android.ravenwoodtests.defaultname";
    public static final String DEFAULT_INSTRUMENTATION_CLASS =
            "androidx.test.runner.AndroidJUnitRunner";

    private static final RavenwoodVmState sDefault = new RavenwoodVmState(
            DEFAULT_APPLICATION_UID,
            DEFAULT_TARGET_SDK_LEVEL,
            DEFAULT_PACKAGE_NAME,
            DEFAULT_PACKAGE_NAME,
            DEFAULT_INSTRUMENTATION_CLASS
    );
    private static RavenwoodVmState sInstance;

    private final int mUid;
    private final int mTargetSdkVersion;
    @NonNull
    private final String mInstPackageName;
    @NonNull
    private final String mTargetPackageName;
    @NonNull
    private final String mInstrumentationClass;

    private RavenwoodVmState(
            int uid,
            int targetSdkVersion,
            @NonNull String instPackageName,
            @NonNull String targetPackageName,
            @NonNull String instrumentationClass) {
        mUid = uid;
        mTargetSdkVersion = targetSdkVersion;
        mInstPackageName = Objects.requireNonNull(instPackageName);
        mTargetPackageName = Objects.requireNonNull(targetPackageName);
        mInstrumentationClass = Objects.requireNonNull(instrumentationClass);
    }

    /**
     * Initialize the VM state. Must be called only once.
     */
    static void init(
            int uid,
            int targetSdkVersion,
            @NonNull String instPackageName,
            @NonNull String targetPackageName,
            @NonNull String instrumentationClass) {
        if (sInstance != null) {
            throw new IllegalStateException("RavenwoodVmState already initialized");
        }
        sInstance = new RavenwoodVmState(uid, targetSdkVersion, instPackageName,
                targetPackageName, instrumentationClass);
    }

    /**
     * Returns the singleton instance.
     */
    public static RavenwoodVmState getInstance() {
        return Objects.requireNonNullElse(sInstance, sDefault);
    }

    public int getUid() {
        return mUid;
    }

    public int getTargetSdkVersion() {
        return mTargetSdkVersion;
    }

    @NonNull
    public String getInstPackageName() {
        return mInstPackageName;
    }

    @NonNull
    public String getTargetPackageName() {
        return mTargetPackageName;
    }

    @NonNull
    public String getInstrumentationClass() {
        return mInstrumentationClass;
    }

    public boolean isSelfInstrumenting() {
        return mTargetPackageName.equals(mInstPackageName);
    }
}
