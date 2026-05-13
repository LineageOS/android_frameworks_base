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

import android.content.Context;
import android.hardware.input.InputManager;
import android.hardware.input.KeyGestureEvent;
import android.os.IBinder;

import java.util.List;

/**
 * Handles global focus cycling gestures.
 */
public class FocusCycler {
    private static final String TAG = "FocusCycler";

    private final Context mContext;
    private final WindowManagerService mWmService;
    private InputManager mInputManager;

    public FocusCycler(Context context, WindowManagerService wmService) {
        mContext = context;
        mWmService = wmService;
    }

    /**
     * Called when the system is ready.
     */
    public void systemReady() {
        mInputManager = mContext.getSystemService(InputManager.class);
        if (mInputManager == null) {
            throw new IllegalStateException("Failed to get InputManager");
        }

        final var supportedGestures = List.of(
                KeyGestureEvent.KEY_GESTURE_TYPE_CYCLE_GLOBAL_FOCUS);

        mInputManager.registerKeyGestureEventHandler(supportedGestures,
                this::handleKeyGestureEvent);
    }

    private void handleKeyGestureEvent(KeyGestureEvent event, IBinder focusedToken) {
        if (event.getKeyGestureType() == KeyGestureEvent.KEY_GESTURE_TYPE_CYCLE_GLOBAL_FOCUS) {
            if (event.getAction() == KeyGestureEvent.ACTION_GESTURE_COMPLETE
                    && !event.isCancelled()) {
                cycleGlobalFocus();
            }
        }
    }

    private void cycleGlobalFocus() {
        // TODO(b/498702058): Implement global focus cycling.
    }
}
