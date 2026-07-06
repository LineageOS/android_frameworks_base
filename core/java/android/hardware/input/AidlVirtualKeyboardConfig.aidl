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

import android.hardware.input.BaseVirtualInputDeviceConfig;

/** @hide */
@JavaDerive(equals=true, toString=true)
@JavaPassthrough(annotation="@android.ravenwood.annotation.RavenwoodKeepWholeClass")
parcelable AidlVirtualKeyboardConfig {
    // The base configuration common to all virtual input devices
    BaseVirtualInputDeviceConfig baseConfig;
    // The preferred input language of the virtual keyboard
    String languageTag;
    // The preferred layout type of the virtual keyboard
    String layoutType;
}