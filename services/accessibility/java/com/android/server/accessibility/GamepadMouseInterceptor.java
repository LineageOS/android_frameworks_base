/*
 * Copyright 2026 The Android Open Source Project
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

package com.android.server.accessibility;

import android.annotation.NonNull;
import android.annotation.RequiresPermission;
import android.content.Context;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.MotionEvent;

/**
 * Implements the "gamepad mouse" accessibility feature for physical gamepads.
 *
 * Non-gamepad {@link KeyEvent} or {@link MotionEvent} will be passed to the parent handler to be
 * handled as usual. A new {@link VirtualMouse} is created whenever the gamepad mouse feature is
 * turned on in Settings.
 */
class GamepadMouseInterceptor extends VirtualMouseInterceptor {
    private static final String LOG_TAG = GamepadMouseInterceptor.class.getSimpleName();
    private final AccessibilityManagerService mAms;

    /**
     * Construct a new GamepadMouseInterceptor.
     */
    @RequiresPermission(android.Manifest.permission.INJECT_EVENTS)
    GamepadMouseInterceptor(
            AccessibilityManagerService service,
            @NonNull Context context,
            Looper looper,
            int displayId,
            TimeSource timeSource,
            int userId
    ) {
        super(context, looper, displayId, timeSource, userId, "Gamepad Mouse Virtual Device");
        mAms = service;
    }

    @Override
    public void onMotionEvent(MotionEvent event, MotionEvent rawEvent, int policyFlags) {
        super.onMotionEvent(event, rawEvent, policyFlags);
    }

    @Override
    public void onKeyEvent(KeyEvent event, int policyFlags) {
        super.onKeyEvent(event, policyFlags);
    }
}
