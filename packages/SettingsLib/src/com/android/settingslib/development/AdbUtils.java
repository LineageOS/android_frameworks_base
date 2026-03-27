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

package com.android.settingslib.development;

import android.debug.IAdbManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.os.Build;
import android.os.RemoteException;
import android.os.SystemProperties;
import android.text.TextUtils;
import android.util.Log;

import com.android.settingslib.R;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;

/**
 * Utility class for retrieving information for ADB debugging across different form-factors.
 */
public class AdbUtils {
    private static final String TAG = AdbUtils.class.getSimpleName();

    /**
     * Information about a device address for ADB wireless debugging.
     */
    public static class AdbWirelessAddressInfo {
        /**
         * The type of the address.
         */
        public enum Type {
            /** mDNS hostname */
            MDNS,
            /** IPv4 address */
            IPV4,
            /** IPv6 address */
            IPV6
        }

        public Type type;
        public String address;

        public AdbWirelessAddressInfo(Type type, String address) {
            this.type = type;
            this.address = address;
        }
    }

    /**
     * Returns a list of {@link AdbWirelessAddressInfo} for the device.
     *
     * @param adbManager The ADB manager.
     * @param prop The link properties of the active network.
     * @return A list of {@link AdbWirelessAddressInfo}.
     */
    public static List<AdbWirelessAddressInfo> getDeviceAddressesInfo(IAdbManager adbManager,
            LinkProperties prop) {
        List<AdbWirelessAddressInfo> addressesInfo = new ArrayList<>();

        // ARC specific - from here
        // Get the host's Wi-Fi IP address instead of guest's IP.
        if (Build.IS_ARC) {
            final String[] addrs =
                    SystemProperties.get("vendor.arc.net.ipv4.host_wifi_address").split(",");
            if (addrs.length > 0 && !TextUtils.isEmpty(addrs[0])) {
                addressesInfo.add(
                        new AdbWirelessAddressInfo(AdbWirelessAddressInfo.Type.IPV4, addrs[0]));
                return addressesInfo;
            }
            return addressesInfo;
        }
        // ARC specific - till here.

        if (prop == null) {
            // no network connected, return empty list of addresses.
            return addressesInfo;
        }

        try {
            String hostName = adbManager.getAdbWirelessHostName();
            if (hostName != null) {
                addressesInfo.add(
                        new AdbWirelessAddressInfo(AdbWirelessAddressInfo.Type.MDNS, hostName));
            }
        } catch (RemoteException e) {
            Log.e(TAG, "Unable to get the adbwifi hostname", e);
        }

        List<AdbWirelessAddressInfo> ipv4Addresses = new ArrayList<>();
        List<AdbWirelessAddressInfo> ipv6Addresses = new ArrayList<>();

        for (LinkAddress linkAddr : prop.getAllLinkAddresses()) {
            InetAddress addr = linkAddr.getAddress();
            if (addr instanceof Inet4Address) {
                ipv4Addresses.add(
                        new AdbWirelessAddressInfo(AdbWirelessAddressInfo.Type.IPV4,
                                addr.getHostAddress()));
            } else if (addr instanceof Inet6Address) {
                if (addr.isLoopbackAddress() || addr.isMulticastAddress()) {
                    // user can't use loopback and multicast addresses to connect to the device.
                    continue;
                }
                ipv6Addresses.add(new AdbWirelessAddressInfo(AdbWirelessAddressInfo.Type.IPV6,
                        addr.getHostAddress()));
            }
        }

        addressesInfo.addAll(ipv4Addresses);
        addressesInfo.addAll(ipv6Addresses);
        return addressesInfo;
    }

    /**
     * Returns the network port that adb wireless server is running on.
     *
     * @param adbManager The ADB manager.
     * @return The port number, or 0 if unable to get the port.
     */
    public static int getAdbWirelessPort(IAdbManager adbManager) {
        try {
            return adbManager.getAdbWirelessPort();
        } catch (RemoteException e) {
            Log.e(TAG, "Unable to get the adbwifi port", e);
        }
        return 0;
    }

    /**
     * Returns the resource ID of the title for the given address type.
     *
     * @param type The address type.
     * @return The resource ID of the title.
     */
    public static int getAddressTypeTitle(AdbWirelessAddressInfo.Type type) {
        return switch (type) {
            case MDNS -> R.string.adb_address_type_mdns;
            case IPV4 -> R.string.adb_address_type_ipv4;
            case IPV6 -> R.string.adb_address_type_ipv6;
        };
    }

    /**
     * Formats the given address and port.
     *
     * @param address The address.
     * @param port The port.
     * @return The formatted address and port.
     */
    public static String formatAddressAndPort(String address, int port) {
        return TextUtils.formatSimple("%s:%d", address, port);
    }
}
