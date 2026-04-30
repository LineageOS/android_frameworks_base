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

import static com.android.hardware.input.Flags.FLAG_HID_API;

import android.annotation.FlaggedApi;
import android.annotation.IntDef;
import android.annotation.NonNull;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.Objects;

/**
 * Represents a Human Interface Device (HID) connected to the system.
 *
 * <p>HIDs are devices like keyboards, mice, game controllers, and other peripherals that follow
 * the HID specification for communication over various transports (USB, Bluetooth, etc.).
 */
@FlaggedApi(FLAG_HID_API)
public final class HidDevice {

    /** Transport type is unknown. */
    public static final int TRANSPORT_UNKNOWN = HidTransport.UNKNOWN;
    /** Transport type is USB. */
    public static final int TRANSPORT_USB = HidTransport.USB;
    /** Transport type is Bluetooth. */
    public static final int TRANSPORT_BLUETOOTH = HidTransport.BLUETOOTH;
    /** Transport type is SPI. */
    public static final int TRANSPORT_SPI = HidTransport.SPI;
    /** Transport type is I2C. */
    public static final int TRANSPORT_I2C = HidTransport.I2C;
    /** Transport type is Virtual. */
    public static final int TRANSPORT_VIRTUAL = HidTransport.VIRTUAL;

    /** @hide */
    @IntDef(prefix = "TRANSPORT_", value = {
        TRANSPORT_UNKNOWN,
        TRANSPORT_USB,
        TRANSPORT_BLUETOOTH,
        TRANSPORT_SPI,
        TRANSPORT_I2C,
        TRANSPORT_VIRTUAL
    })
    @Retention(RetentionPolicy.SOURCE)
    public @interface Transport {}

    private final @NonNull HidDeviceInfo mInfo;

    /** @hide */
    public HidDevice(HidDeviceInfo info) {
        mInfo = Objects.requireNonNull(info);

        // Validate transport
        int transport = mInfo.transport;
        if (!(transport == TRANSPORT_UNKNOWN)
                && !(transport == TRANSPORT_USB)
                && !(transport == TRANSPORT_BLUETOOTH)
                && !(transport == TRANSPORT_SPI)
                && !(transport == TRANSPORT_I2C)
                && !(transport == TRANSPORT_VIRTUAL)) {
            throw new java.lang.IllegalArgumentException(
                    "transport was " + transport + " but must be one of: "
                            + "TRANSPORT_UNKNOWN(" + TRANSPORT_UNKNOWN + "), "
                            + "TRANSPORT_USB(" + TRANSPORT_USB + "), "
                            + "TRANSPORT_BLUETOOTH(" + TRANSPORT_BLUETOOTH + "), "
                            + "TRANSPORT_SPI(" + TRANSPORT_SPI + "), "
                            + "TRANSPORT_I2C(" + TRANSPORT_I2C + "), "
                            + "TRANSPORT_VIRTUAL(" + TRANSPORT_VIRTUAL + ")");
        }
    }

    /** @hide */
    public static String transportToString(@Transport int value) {
        switch (value) {
            case TRANSPORT_UNKNOWN:
                    return "TRANSPORT_UNKNOWN";
            case TRANSPORT_USB:
                    return "TRANSPORT_USB";
            case TRANSPORT_BLUETOOTH:
                    return "TRANSPORT_BLUETOOTH";
            case TRANSPORT_SPI:
                    return "TRANSPORT_SPI";
            case TRANSPORT_I2C:
                    return "TRANSPORT_I2C";
            case TRANSPORT_VIRTUAL:
                    return "TRANSPORT_VIRTUAL";
            default: return Integer.toHexString(value);
        }
    }

    /**
     * The vendor ID for this device.
     *
     * <p>A vendor ID uniquely identifies the company who manufactured the device. A value of 0 will
     * be assigned where a vendor ID is not available.
     */
    public int getVendorId() {
        return mInfo.vendorId;
    }

    /**
     * The product ID for this device.
     *
     * <p>A product ID uniquely identifies which product within the address space of a given
     * vendor, identified by the device's vendor ID. A value of 0 will be assigned where a product
     * ID is not available.
     */
    public int getProductId() {
        return mInfo.productId;
    }

    /**
     * The transport type used by this device.
     */
    public @Transport int getTransport() {
        return mInfo.transport;
    }

    /**
     * The physical address of the device, representing its connection path through the system's
     * device tree (e.g., the USB hub and port path).
     *
     * <p>This value is unique to the device's physical connection point on the current system.
     */
    public @NonNull String getPhysicalAddress() {
        return mInfo.physicalAddress;
    }

    /**
     * A unique identifier for this device instance.
     *
     * <p>This value is typically the device's serial number if available, or a system-generated
     * unique ID. This ID is unique among all currently connected HID devices.
     */
    public @NonNull String getUniqueId() {
        return mInfo.uniqueId;
    }

    /**
     * The raw HID report descriptor for the device.
     *
     * <p>This descriptor defines the format and meaning of the reports sent and received by the
     * device, following the HID specification.
     */
    public @NonNull byte[] getReportDescriptor() {
        return mInfo.reportDescriptor;
    }

    /**
     * The human-readable name of the HID device.
     */
    public @NonNull String getName() {
        return mInfo.name;
    }

    @Override
    public boolean equals(@android.annotation.Nullable Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        @SuppressWarnings("unchecked")
        HidDevice that = (HidDevice) o;
        return Objects.equals(mInfo, that.mInfo);
    }

    @Override
    public int hashCode() {
        return Objects.hash(mInfo);
    }

    @Override
    public String toString() {
        return "HidDevice { "
                + "vendorId = " + mInfo.vendorId
                + ", productId = " + mInfo.productId
                + ", transport = " + transportToString(mInfo.transport)
                + ", physicalAddress = " + mInfo.physicalAddress
                + ", uniqueId = " + mInfo.uniqueId
                + ", reportDescriptor = " + java.util.Arrays.toString(mInfo.reportDescriptor)
                + ", name = " + mInfo.name
                + " }";
    }
}
