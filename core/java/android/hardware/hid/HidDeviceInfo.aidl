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

import android.hardware.hid.HidTransport;

/**
 * Represents metadata for a connected HID device.
 * @hide
 */
@JavaDerive(equals=true, toString=true)
@RustDerive(Clone=true)
parcelable HidDeviceInfo {
    /** Vendor ID */
    int vendorId;
    /** Product ID */
    int productId;
    /** Transport (e.g., USB, Bluetooth) */
    HidTransport transport;
    /** Physical address (e.g., USB port path or BT MAC) */
    String physicalAddress;
    /** Unique ID */
    String uniqueId;
    /** HID report descriptor */
    byte[] reportDescriptor;
    /** The device name reported by the kernel*/
    String name;
    /** The path to the device node */
    String hidrawPath;
}
