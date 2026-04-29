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

import com.android.ravenwood.common.RavenwoodInternalUtils;

import java.util.concurrent.atomic.AtomicLong;

/**
 * "Redirect" target class for {@link android.view.Surface}, used only when
 * experimental APIs are enabled, enough to pass some UI tests.
 */
public class Surface_ravenwood {
    private static AtomicLong sIdGenerator = RavenwoodInternalUtils.getNextIdGenerator();

    /** Used to modify a package private field from other packages. */
    public static void setNativeObject(Surface s, long v) {
        onExperimentalApiCalled(2);
        s.mNativeObject = v;
    }

    static long nativeCreateFromSurfaceControl(long surfaceControlNativeObject) {
        onExperimentalApiCalled(2);
        return sIdGenerator.getAndIncrement();
    }

    static long nativeGetFromBlastBufferQueue(long surfaceObject, long blastBufferQueuePtr) {
        onExperimentalApiCalled(2);
        return blastBufferQueuePtr;
    }

    static boolean nativeIsValid(long nativeObject) {
        onExperimentalApiCalled(2);
        return nativeObject != 0;
    }
}
