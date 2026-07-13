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

package android.os;

import android.os.BatteryState;

/**
 * Listener for battery state change.
 *
 * Use a {@link android.os.RemoteCallbackList} or manually call
 * {@link android.os.IBinder#linkToDeath} to clean up registered listeners for dead processes.
 *
 * @hide
 */
oneway interface IBatteryStateListener {
    /**
     * Called when {@link android.os.BatteryState} changes inside the
     * {@code com.android.server.BatteryService}.
     */
    void onStateChanged(int flagStateChanged, in BatteryState batteryState);
}
