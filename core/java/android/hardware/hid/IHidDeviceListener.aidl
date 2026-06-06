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

package android.hardware.hid;

import android.hardware.hid.HidDeviceInfo;

/** @hide */
oneway interface IHidDeviceListener {
    /** Called when a HID device is added. */
    void onHidDeviceAdded(in HidDeviceInfo device);
    /** Called when a HID device is removed. */
    void onHidDeviceRemoved(in HidDeviceInfo device);
}
