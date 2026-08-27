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

import static android.platform.test.ravenwood.RavenwoodExperimentalApiChecker.onExperimentalApiCalledAutoDetectMethod;
import static android.platform.test.ravenwood.RavenwoodExperimentalApiChecker.onExperimentalApiCalledRawMethod;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.platform.test.ravenwood.RavenwoodDeviceState;

import com.android.ravenwood.common.RavenwoodInternalUtils;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * "Redirect" target class for {@link android.view.Surface}, used only when
 * experimental APIs are enabled, enough to pass some UI tests.
 */
public class Surface_ravenwood {
    private static AtomicLong sIdGenerator = RavenwoodInternalUtils.getNextIdGenerator();
    private static final ConcurrentHashMap<Long, Bitmap> sBitmapCache = new ConcurrentHashMap<>();

    /** Used to modify a package private field from other packages. */
    public static void setNativeObject(Surface s, long v) {
        onExperimentalApiCalledRawMethod();
        s.mNativeObject = v;
    }

    static long nativeCreateFromSurfaceControl(long surfaceControlNativeObject) {
        onExperimentalApiCalledAutoDetectMethod();
        return sIdGenerator.getAndIncrement();
    }

    static long nativeGetFromBlastBufferQueue(long surfaceObject, long blastBufferQueuePtr) {
        onExperimentalApiCalledAutoDetectMethod();
        return blastBufferQueuePtr;
    }

    static boolean nativeIsValid(long nativeObject) {
        onExperimentalApiCalledAutoDetectMethod();
        return nativeObject != 0;
    }

    static long nativeLockCanvas(long nativeObject, Canvas canvas, Rect dirty) {
        onExperimentalApiCalledAutoDetectMethod();
        var device = RavenwoodDeviceState.getInstance();
        int w = device.getDisplayLogicalWidth();
        int h = device.getDisplayLogicalHeight();
        Bitmap bitmap = sBitmapCache.computeIfAbsent(nativeObject, id ->
                Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        );
        if (bitmap.getWidth() != w || bitmap.getHeight() != h) {
            bitmap = Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888);
            sBitmapCache.put(nativeObject, bitmap);
        }
        canvas.setBitmap(bitmap);
        return nativeObject;
    }

    static int nativeGetWidth(long nativeObject) {
        onExperimentalApiCalledAutoDetectMethod();
        return RavenwoodDeviceState.getInstance().getDisplayLogicalWidth();
    }

    static int nativeGetHeight(long nativeObject) {
        onExperimentalApiCalledAutoDetectMethod();
        return RavenwoodDeviceState.getInstance().getDisplayLogicalHeight();
    }

    static void nativeUnlockCanvasAndPost(long nativeObject, Canvas canvas) {
        onExperimentalApiCalledAutoDetectMethod();
    }

    static void nativeRelease(long nativeObject) {
        onExperimentalApiCalledAutoDetectMethod();
        sBitmapCache.remove(nativeObject);
    }

    static void nativeDestroy(long nativeObject) {
        onExperimentalApiCalledAutoDetectMethod();
        sBitmapCache.remove(nativeObject);
    }
}
