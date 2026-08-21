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

package android.hardware.input;

import android.hardware.input.AidlViewBehaviorConfig;

/** @hide */
@JavaDerive(equals=true, toString=true)
@JavaPassthrough(annotation="@android.ravenwood.annotation.RavenwoodKeepWholeClass")
parcelable BaseVirtualInputDeviceConfig {
    // The id of the company that manufactured the device
    int vendorId;

    // The id of the product within the address space of a given vendor
    int productId;

    // The name of the created input device
    String inputDeviceName;

    // The display id that should be associated with the created input device
    // Set to -1 (Display.INVALID_DISPLAY) if no display is associated
    int associatedDisplayId = -1;

    // Configuration for the behavior of the created input device within the View system
    @nullable AidlViewBehaviorConfig viewBehaviorConfig;
}
