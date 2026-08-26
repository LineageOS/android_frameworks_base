/*
 * Copyright (C) 2025 The Android Open Source Project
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
package android.app;

import static android.platform.test.ravenwood.RavenwoodExperimentalApiChecker.onExperimentalApiCalledAutoDetectMethod;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.UiThread;
import android.content.Intent;
import android.os.Bundle;
import android.os.Looper;
import android.platform.test.ravenwood.RavenwoodDeviceState;
import android.platform.test.ravenwood.RavenwoodUtils;
import android.util.Log;

public class Instrumentation_ravenwood {
    private static final String TAG = "Instrumentation_ravenwood";

    private Instrumentation_ravenwood() {
    }

    static void setInTouchMode(Instrumentation inst, boolean inTouch) {
        RavenwoodDeviceState.getInstance().setInTouchMode(inTouch);
    }

    static void checkPendingExceptionOnRavenwood() {
        RavenwoodUtils.getMainHandler().post(() -> {});
    }

    /**
     * Replaces {@link Instrumentation#startActivitySync}, which can't be called
     * on the main thread.
     */
    static Activity startActivitySync(@NonNull Instrumentation inst,
            @NonNull Intent intent,
            @Nullable Bundle options) {
        onExperimentalApiCalledAutoDetectMethod();

        Instrumentation.validateNotAppThread();

        return startActivitySyncInner(intent, options);
    }

    /**
     * This is also used by ContextImpl_ravenwood, so it must be callable from any threads.
     */
    static Activity startActivitySyncInner(
            @NonNull Intent intent,
            @Nullable Bundle options) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            return startActivitySyncOnMain(intent, options);
        } else {
            return RavenwoodUtils.runOnMainThreadAsAsyncAndWait(
                    () -> startActivitySyncOnMain(intent, options));
        }
    }

    @UiThread
    private static Activity startActivitySyncOnMain(
            @NonNull Intent intent,
            @Nullable Bundle options) {
        Log.logStackTrace(Log.LOG_ID_MAIN, Log.INFO, TAG,
                "startActivity: intent=" + intent + " options=" + options, 2);

        try {
            return RavenwoodActivityDriver.getInstance().createResumedActivity(intent, options);
        } catch (Exception e) {
            throw new RuntimeException("Failed to start activity. Intent=" + intent, e);
        }
    }
}
