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

package com.android.test.input;

/**
 * Interface for communication between the main test process and the remote listener service.
 */
interface IRemoteInputDeviceListener {

    /**
     * Retrieves the payload (an array of device IDs and generation numbers) of the next
     * input device change event received by the listener service.
     *
     * Blocks until an event arrives or the specified timeout expires.
     * Returns null if no event arrived within the timeout.
     */
    int[] getEventPayload(long timeoutMillis);

    int getPid();
}
