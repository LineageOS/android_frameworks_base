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

package com.android.server.audio;

import android.os.IBinder;

/**
 * A wrapper interface for {@link AudioStatsLog} to facilitate unit testing and
 * follow a lifecycle-managed telemetry pattern.
 */
public interface AudioStatsLogAdapter {
    /**
     * Notifies that an audio mode change is starting.
     * @param tag a tag to identify the requester or context.
     * @param uid the UID of the mode owner.
     * @param mode the new audio mode.
     */
    IBinder onModeChangeStart(String tag, int uid, int mode);

    /**
     * Notifies that an audio mode change has successfully ended.
     * @param token token generated from {@link #onModeChangeStart(String, int, int)}
     */
    void onModeChangeEnd(IBinder token);

    /**
     * Notifies that an audio mode change was canceled or failed.
     * @param token token generated from {@link #onModeChangeStart(String, int, int)}
     */
    void onModeChangeCancel(IBinder token);
}
