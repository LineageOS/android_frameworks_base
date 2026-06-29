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
package android.graphics;

import static android.platform.test.ravenwood.RavenwoodExperimentalApiChecker.onExperimentalApiCalledAutoDetectMethod;

import android.view.Surface;
import android.view.Surface_ravenwood;

import com.android.ravenwood.common.RavenwoodInternalUtils;

import java.util.concurrent.atomic.AtomicLong;

/**
 * "Redirect" target class for {@link android.graphics.BLASTBufferQueue}, used only when
 * experimental APIs are enabled, enough to pass some UI tests.
 */
public class BLASTBufferQueue_ravenwood {
    private static AtomicLong sIdGenerator = RavenwoodInternalUtils.getNextIdGenerator();

    static long nativeCreate(String name, boolean updateDestinationFrame) {
        onExperimentalApiCalledAutoDetectMethod();
        return sIdGenerator.getAndIncrement();
    }

    static Surface nativeGetSurface(long ptr, boolean includeSurfaceControlHandle) {
        onExperimentalApiCalledAutoDetectMethod();
        Surface s = new Surface();
        Surface_ravenwood.setNativeObject(s, sIdGenerator.getAndIncrement());
        return s;
    }
}
