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

package android.hardware.usb;

import android.os.ParcelFileDescriptor;

/**
 * @hide
 */
parcelable AoaConnectionOutputHandle {
    /**
     * File descriptor for the AOA connection.
     * Used for writing data to the connected USB accessory.
     */
    ParcelFileDescriptor fd;

    /**
     * The maximum packet size supported by the accessory.
     * Retrieved from the AOA daemon and used to configure buffer sizes.
     */
    int maxPacketSize;

    /**
     * Whether the accessory connection uses userspace FunctionFS.
     * True when using aoa daemon, false when using the legacy kernel driver.
     */
    boolean isAccessoryFfsEnabled;
}
