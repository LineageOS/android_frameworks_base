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

package android.view;

import static android.platform.test.ravenwood.RavenwoodExperimentalApiChecker.onExperimentalApiCalled;

import android.os.Parcel;

import com.android.ravenwood.common.RavenwoodInternalUtils;

import java.util.concurrent.atomic.AtomicLong;

/**
 * "Redirect" target class for {@link android.view.SurfaceControl}, used only when
 * experimental APIs are enabled, enough to pass some UI tests.
 */
public class SurfaceControl_ravenwood {
    private static AtomicLong sIdGenerator = RavenwoodInternalUtils.getNextIdGenerator();

    /** Used to modify a package private field from other packages. */
    public static void setNativeObject(SurfaceControl sc, long v) {
        onExperimentalApiCalled(2);
        sc.mNativeObject = v;
    }

    static long nativeCreate(SurfaceSession session, String name,
            int w, int h, int format, int flags, long parentObject, Parcel metadata) {
        onExperimentalApiCalled(2);
        return sIdGenerator.getAndIncrement();
    }

    static long nativeGetHandle(long nativeObject) {
        onExperimentalApiCalled(2);
        return nativeObject;
    }

    static String nativeGetName(long nativeObject) {
        onExperimentalApiCalled(2);
        return "dummy-created-by-SurfaceControl_ravenwood";
    }

    static int nativeGetLayerId(long nativeObject) {
        onExperimentalApiCalled(2);
        return (int) nativeObject;
    }

    static long nativeCopyFromSurfaceControl(long nativeObject) {
        onExperimentalApiCalled(2);
        return nativeObject;
    }
}
