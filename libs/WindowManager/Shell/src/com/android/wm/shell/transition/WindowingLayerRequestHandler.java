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

package com.android.wm.shell.transition;

import android.annotation.NonNull;
import android.app.ActivityManager;
import android.os.IBinder;
import android.window.IWindowingLayerChangeCallback;
import android.window.TransitionRequestInfo;

/** Interface for handling windowing layer change requests from Core. */
public interface WindowingLayerRequestHandler {
    /**
     * Calculates standard WindowContainerTransaction for standard requested windowing layer change.
     *
     * @param transitionToken The token for standard active transition.
     * @param taskInfo The metadata of standard requesting task.
     * @param change The windowing layer change request info.
     * @param callback The type-safe callback to return standard calculated WCT to Core.
     * @return {@code true} if handled, {@code false} otherwise.
     */
    boolean handleWindowingLayerChange(
            @NonNull IBinder transitionToken,
            @NonNull ActivityManager.RunningTaskInfo taskInfo,
            @NonNull TransitionRequestInfo.WindowingLayerChange change,
            @NonNull IWindowingLayerChangeCallback callback);
}
