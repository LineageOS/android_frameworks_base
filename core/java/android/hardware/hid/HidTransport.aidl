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

/**
 * HID transport type. Values are from the Linux kernel headers include/uapi/linux/input.h
 * @hide
 */
@Backing(type="int")
enum HidTransport {
    UNKNOWN = 0x00,
    USB = 0x03,
    BLUETOOTH = 0x05,
    SPI = 0x1C,
    I2C = 0x18,
    VIRTUAL = 0x06,
}
