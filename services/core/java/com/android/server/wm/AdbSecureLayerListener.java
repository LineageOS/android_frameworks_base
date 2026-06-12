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

package com.android.server.wm;

import android.annotation.Hide;
import android.annotation.RequiresPermission;
import android.util.Log;

import java.util.concurrent.Executor;

/**
 * Temporary solution: mock SecureLayerListener that's driven by ADB commands, see
 * {@link com.android.server.am.ActivityManagerShellCommand#secureLayerNotification}.
 *
 * Sample usage from ADB:
 * 1. Find task id: e.g. for settings app `adb shell dumpsys activity activities | grep settings`
 * and read its TASK_ID
 * 2. notify secure layer:
 * `adb shell am secure-layer-notification --task TASK_ID --uid 0 --secure true --protected false`
 */
@Hide
public abstract class AdbSecureLayerListener {
    private static final String TAG = "SecureLayerListener";

    private static AdbSecureLayerListener sRegisteredListener;

    private final Executor mExecutor;

    /**
     * Triggers new layer callback, should be used only by testing helpers like ADB commands
     */
    public static void newLayerNotification(int taskId, int ownerUid, boolean isSecure,
            boolean isProtected) {
        Log.d(TAG,
                "newLayerNotification task=" + taskId + " uid=" + ownerUid + " secure=" + isSecure
                        + " protected=" + isProtected);
        if (sRegisteredListener != null) {
            AdbSecureLayer layer = new AdbSecureLayer(taskId, ownerUid, isSecure, isProtected);
            dispatchSecureLayerChanged(sRegisteredListener, new AdbSecureLayer[]{layer});
        }
    }

    public AdbSecureLayerListener(Executor executor) {
        mExecutor = executor;
    }

    /**
     * Destroy the listener
     */
    public void destroy() {
        unregister();
    }

    /**
     * Reports when layers have changed their content security
     */
    public abstract void onSecureLayersChanged(AdbSecureLayer[] layers);

    /**
     * Registers a single listener that receives layer content security
     * changes
     */
    @RequiresPermission(android.Manifest.permission.ACCESS_SURFACE_FLINGER)
    public void register() {
        Log.d(TAG, "Registering SecureLayerListener");
        sRegisteredListener = this;
    }

    /**
     * Unregisters the single listener
     */
    @RequiresPermission(android.Manifest.permission.ACCESS_SURFACE_FLINGER)
    public void unregister() {
        Log.d(TAG, "Unregistering SecureLayerListener");
        if (sRegisteredListener == this) {
            sRegisteredListener = null;
        }
    }

    /**
     * Dispatch the secure layer changes.
     *
     * Called from native code on a binder thread.
     */
    private static void dispatchSecureLayerChanged(AdbSecureLayerListener listener,
            AdbSecureLayer[] layers) {
        listener.mExecutor.execute(() -> listener.onSecureLayersChanged(layers));
    }
}
