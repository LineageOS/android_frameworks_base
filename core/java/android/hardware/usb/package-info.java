/*
 * Copyright (C) 2011 The Android Open Source Project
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

/**
 * <p>Provides support to communicate with USB hardware peripherals that are connected to 
 * Android-powered devices.</p>
 *
 * <p>For more information, see the
 * <a href="{@docRoot}guide/topics/connectivity/usb/index.html">USB</a> guide.</p>
 * {@more}
 *
 * <p>Use {@link android.hardware.usb.UsbManager} to access the state of the USB and to
 * communicate with connected hardware peripherals. Use {@link android.hardware.usb.UsbDevice} to
 * communicate with the hardware peripheral if the Android-powered device is acting as the USB host.
 * Use {@link android.hardware.usb.UsbAccessory} if the peripheral is acting as the USB host.</p>
 */
package android.hardware.usb;
