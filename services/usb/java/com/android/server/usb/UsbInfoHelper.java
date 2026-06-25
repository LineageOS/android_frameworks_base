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

package com.android.server.usb;

import android.hardware.usb.UsbConfiguration;
import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbInterface;

// Todo: b/505717488 - Move these constants to UsbConstants.java.
/** Utility functions for USB devices. */
public class UsbInfoHelper {


    /** Subclass for Communications Device Class (CDC) -> Abstract Control Model (ACM). */
    public static final int USB_SUBCLASS_COMM_ACM = 2;

    /** Subclass for Miscellaneous Class -> ActiveSync. */
    public static final int USB_SUBCLASS_MISC_ACTIVESYNC = 1;

    /** Subclass for Wireless Controller Class -> Radio Frequency (RF). */
    public static final int USB_SUBCLASS_WIRELESS_RF = 1;

    /** Subclass for Miscellaneous Class -> RNDIS. */
    public static final int USB_SUBCLASS_MISC_RNDIS = 4;

    /** Protocol for MISC Class -> RNDIS Subclass -> Ethernet Networking. */
    public static final int USB_PROTOCOL_MISC_RNDIS_ETHERNET = 1;

    /** Subclass for Communications Device Class (CDC) -> Network Control Model (NCM). */
    public static final int USB_SUBCLASS_COMM_NCM = 0x0d;

    /**
     * Protocol for COMM Class -> ACM Subclass -> Vendor Specific. (Note: 0xFF is globally
     * vendor-specific, but isolated here for strict matching).
     */
    public static final int USB_PROTOCOL_COMM_ACM_VENDOR_SPEC = 0xff;

    /** Protocol for MISC Class -> ActiveSync Subclass -> Sync. */
    public static final int USB_PROTOCOL_MISC_ACTIVESYNC_SYNC = 1;

    /** Protocol for WIRELESS Class -> RF Subclass -> Remote NDIS. */
    public static final int USB_PROTOCOL_WIRELESS_RF_RNDIS = 3;

    /** Subclass for Vendor Specific Class -> ADB. */
    public static final int USB_SUBCLASS_VENDOR_SPEC_ADB = 0x42;

    /** Protocol for Vendor Specific Class -> ADB. */
    public static final int USB_PROTOCOL_VENDOR_SPEC_ADB = 0x01;

    /** A holder class to store the protocol state of a USB device. */
    public static class DeviceProtocolState {
        public boolean hasRndis;
        public boolean hasNcm;
        public boolean hasAdb;
        public boolean hasOther;
    }

    /**
     * Checks the protocols supported by the given USB device.
     *
     * @param device The USB device to check.
     * @return A {@link DeviceProtocolState} representing the protocols supported by the device.
     */
    public static DeviceProtocolState checkProtocols(UsbDevice device) {
        DeviceProtocolState state = new DeviceProtocolState();
        for (int i = 0; i < device.getConfigurationCount(); i++) {
            UsbConfiguration config = device.getConfiguration(i);
            for (int j = 0; j < config.getInterfaceCount(); j++) {
                UsbInterface intf = config.getInterface(j);
                if (isRndis(intf)) {
                    state.hasRndis = true;
                } else if (isNcm(intf)) {
                    state.hasNcm = true;
                } else if (isAdb(intf)) {
                    state.hasAdb = true;
                } else if (intf.getInterfaceClass() == UsbConstants.USB_CLASS_CDC_DATA) {
                    // CDC_DATA is the data interface for RNDIS/NCM, so it's not an "other"
                    // protocol.
                } else {
                    state.hasOther = true;
                }
            }
        }
        return state;
    }

    /** Checks if the given USB interface is RNDIS. */
    public static boolean isRndis(UsbInterface intf) {
        int clazz = intf.getInterfaceClass();
        int subclass = intf.getInterfaceSubclass();
        int protocol = intf.getInterfaceProtocol();

        if (clazz == UsbConstants.USB_CLASS_COMM
                && subclass == USB_SUBCLASS_COMM_ACM
                && protocol == USB_PROTOCOL_COMM_ACM_VENDOR_SPEC) {
            return true;
        }
        if (clazz == UsbConstants.USB_CLASS_MISC
                && subclass == USB_SUBCLASS_MISC_ACTIVESYNC
                && protocol == USB_PROTOCOL_MISC_ACTIVESYNC_SYNC) {
            return true;
        }
        if (clazz == UsbConstants.USB_CLASS_WIRELESS_CONTROLLER
                && subclass == USB_SUBCLASS_WIRELESS_RF
                && protocol == USB_PROTOCOL_WIRELESS_RF_RNDIS) {
            return true;
        }
        if (clazz == UsbConstants.USB_CLASS_MISC
                && subclass == USB_SUBCLASS_MISC_RNDIS
                && protocol == USB_PROTOCOL_MISC_RNDIS_ETHERNET) {
            return true;
        }
        return false;
    }

    /** Checks if the given USB interface is NCM. */
    public static boolean isNcm(UsbInterface intf) {
        int clazz = intf.getInterfaceClass();
        int subclass = intf.getInterfaceSubclass();

        return clazz == UsbConstants.USB_CLASS_COMM && subclass == USB_SUBCLASS_COMM_NCM;
    }

    /** Checks if the given USB interface is ADB. */
    public static boolean isAdb(UsbInterface intf) {
        int clazz = intf.getInterfaceClass();
        int subclass = intf.getInterfaceSubclass();
        int protocol = intf.getInterfaceProtocol();

        return clazz == UsbConstants.USB_CLASS_VENDOR_SPEC
                && subclass == USB_SUBCLASS_VENDOR_SPEC_ADB
                && protocol == USB_PROTOCOL_VENDOR_SPEC_ADB;
    }
}
