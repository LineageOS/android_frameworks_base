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

import android.hardware.common.fmq.MQDescriptor;
import android.hardware.common.fmq.SynchronizedReadWrite;
import android.hardware.hid.AidlReport;
import android.hardware.hid.HidDeviceInfo;
import android.hardware.hid.HidDevicePermission;
import android.hardware.hid.HidReportPacket;
import android.hardware.hid.IHidDeviceListener;

/** @hide */
interface IHidManager {
    const int ERROR_DEVICE_NOT_FOUND = 1;
    const int ERROR_DEVICE_MISMATCH = 2;
    const int ERROR_INVALID_ARGUMENT = 3;
    const int ERROR_INVALID_STATE = 4;
    const int ERROR_IO_ERROR = 5;
    const int ERROR_INTERNAL_ERROR = 6;

    /** Returns a list of all connected hidraw devices */
    @PermissionManuallyEnforced
    List<HidDeviceInfo> getDevices();

    /**
     * Registers a listener for HID device hotplug events.
     *
     * @param listener The listener to be registered.
     * @return A list of {@link HidDeviceInfo} objects representing all HID devices
     *         currently connected to the system at the time of registration.
     */
    @PermissionManuallyEnforced
    List<HidDeviceInfo> registerListener(IHidDeviceListener listener);

    /** Unregisters a listener for HID device hotplug events. */
    @PermissionManuallyEnforced
    void unregisterListener(IHidDeviceListener listener);

    /** Opens the HID device represented by HidDeviceInfo allowing the
        caller to send and receive HID reports from the device. */
    @PermissionManuallyEnforced
    void open(in HidDeviceInfo info, String callingPackage, IBinder token);

    /** Closes the HID device represented by HidDeviceInfo such that no more
        HID reports can be sent nor received from it. */
    @PermissionManuallyEnforced
    void close(in HidDeviceInfo info);

    /** Sends a feature report to a HID device. */
    @PermissionManuallyEnforced
    void sendFeatureReport(in HidDeviceInfo info, in AidlReport report);

    /** Gets a feature report from a HID device. */
    @PermissionManuallyEnforced
    AidlReport getFeatureReport(in HidDeviceInfo info, int reportId);

    /** Sends an output report to a HID device. */
    @PermissionManuallyEnforced
    void sendOutputReport(in HidDeviceInfo info, in AidlReport report);

    /** Returns a list of all composite permission keys granted to the given packageName. */
    @PermissionManuallyEnforced
    List<HidDevicePermission> getGrantedPermissions(String packageName);

    /** Updates (grants or revokes) permission for a device represented by its permission profile. */
    @PermissionManuallyEnforced
    void updatePermission(in HidDevicePermission permission, boolean granted);

    /** Gets the memory input report queue descriptor for the active session. */
    @PermissionManuallyEnforced
    MQDescriptor<HidReportPacket, SynchronizedReadWrite> getInputReportQueue(in HidDeviceInfo info);

    /** Releases the memory input report queue descriptor for the active session. */
    @PermissionManuallyEnforced
    void releaseInputReportQueue(in HidDeviceInfo info);
}
