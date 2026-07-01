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

package com.android.server.dataleakprevention;

import android.annotation.IntDef;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/**
 * Session state indicating the screen recording session state.
 */
@IntDef(prefix = { "SCREEN_RECORDING_SESSION_" }, value = {
        ScreenRecordingSessionState.SCREEN_RECORDING_SESSION_START,
        ScreenRecordingSessionState.SCREEN_RECORDING_SESSION_UPDATE,
        ScreenRecordingSessionState.SCREEN_RECORDING_SESSION_STOP
})
@Retention(RetentionPolicy.SOURCE)
public @interface ScreenRecordingSessionState {
    /**
     * Session state indicating the screen recording session has started.
     */
    int SCREEN_RECORDING_SESSION_START = 1;

    /**
     * Session state indicating the visible windows in the screen recording session have changed.
     */
    int SCREEN_RECORDING_SESSION_UPDATE = 2;

    /**
     * Session state indicating the screen recording session has stopped.
     */
    int SCREEN_RECORDING_SESSION_STOP = 3;
}
