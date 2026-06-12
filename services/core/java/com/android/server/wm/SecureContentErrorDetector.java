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

import android.annotation.Nullable;
import android.content.Context;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.util.Log;
import android.view.Display;
import android.widget.Toast;

import com.android.internal.R;
import com.android.internal.annotations.VisibleForTesting;
import com.android.server.wm.time.DefaultSystemClock;
import com.android.server.wm.time.SystemClock;
import com.android.window.flags.Flags;

import java.util.Arrays;
import java.util.function.BiConsumer;


/**
 * Detects if there's secure content on an insecure display. When that happens, shows UI to the user
 * informing them there's a problem.
 */
class SecureContentErrorDetector {
    private static final String TAG = "SecureContentDetector";
    private static final long TOAST_THROTTLE_MS = 5000;

    private final WindowManagerGlobalLock mLock;
    private final RootWindowContainer mRootWindowContainer;
    private final Handler mHandler;
    private final Context mContext;
    private final BiConsumer<Context, Integer> mShowToast;
    private final DisplayManager mDisplayManager;
    private final SystemClock mSystemClock;

    private long mLastToastTimeMs = -1;

    @VisibleForTesting
    SecureContentErrorDetector(WindowManagerGlobalLock lock,
            RootWindowContainer rootWindowContainer,
            DisplayManager displayManager,
            Handler handler,
            Context context,
            BiConsumer<Context, Integer> showToast,
            SystemClock systemClock) {
        mLock = lock;
        mRootWindowContainer = rootWindowContainer;
        mDisplayManager = displayManager;
        mHandler = handler;
        mContext = context;
        mShowToast = showToast;
        mSystemClock = systemClock;
    }

    SecureContentErrorDetector(WindowManagerGlobalLock lock,
            RootWindowContainer rootWindowContainer,
            DisplayManager displayManager,
            Handler handler,
            Context context) {
        this(lock, rootWindowContainer, displayManager,
                handler, context,
                (ctx, stringId) -> Toast.makeText(ctx, stringId,
                        Toast.LENGTH_LONG).show(),
                new DefaultSystemClock());
    }

    void onSystemReady() {
        if (!Flags.secureContentFailureUi()) {
            return;
        }
        registerSecureLayersListener();
    }

    private void registerSecureLayersListener() {
        AdbSecureLayerListener secureLayerListener = new AdbSecureLayerListener(mHandler::post) {
            @Override
            public void onSecureLayersChanged(AdbSecureLayer[] layers) {
                SecureContentErrorDetector.this.onSecureLayersChanged(layers);
            }
        };
        secureLayerListener.register();
    }

    @VisibleForTesting
    void onSecureLayersChanged(AdbSecureLayer[] layers) {
        Log.d(TAG, "onSecureLayersChanged: " + Arrays.toString(layers));
        for (AdbSecureLayer layer : layers) {
            if (layer.mIsSecure || layer.mIsProtected) {
                Display display = displayForTask(layer.mTaskId);
                if (display != null) {
                    showSecureContentError(display);
                }
            }
        }
    }

    @Nullable
    private Display displayForTask(int taskId) {
        final Task task;
        synchronized (mLock) {
            task = mRootWindowContainer.anyTaskForId(taskId);
        }
        if (task == null) {
            return null;
        } else {
            int displayId = task.getDisplayId();
            return mDisplayManager.getDisplay(displayId);
        }
    }

    private void showSecureContentError(Display display) {
        long now = mSystemClock.uptimeMillis();
        if (mLastToastTimeMs != -1 && now - mLastToastTimeMs < TOAST_THROTTLE_MS) {
            Log.d(TAG, "Toast was not shown because last toast was shown "
                    + (now - mLastToastTimeMs) + "ms ago");
            return;
        }
        mLastToastTimeMs = now;
        Log.d(TAG, "unableToDisplaySecureContent on display " + display + " with display id "
                + display.getDisplayId());
        Context displayContext = mContext.createDisplayContext(display);
        mShowToast.accept(displayContext, R.string.secure_content_cannot_be_displayed);
    }
}
