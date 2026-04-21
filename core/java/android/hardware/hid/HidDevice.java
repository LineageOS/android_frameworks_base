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
import android.os.Parcelable;

import com.android.internal.util.DataClass;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.Objects;

/**
 * Represents a Human Interface Device (HID) connected to the system.
 *
 * <p>HIDs are devices like keyboards, mice, game controllers, and other peripherals that follow
 * the HID specification for communication over various transports (USB, Bluetooth, etc.).
 */
@DataClass(
        genToString = true,
        genEqualsHashCode = true,
        genGetters = true,
        genParcelable = true,
        genAidl = false,
        genHiddenConstructor = false,
        genHiddenConstDefs = true)
@FlaggedApi(FLAG_HID_API)
public final class HidDevice implements Parcelable {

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

    /**
     * The vendor ID for this device.
     *
     * <p>A vendor ID uniquely identifies the company who manufactured the device. A value of 0 will
     * be assigned where a vendor ID is not available.
     */
    private final int mVendorId;
    /**
     * The product ID for this device.
     *
     * <p>A product ID uniquely identifies which product within the address space of a given
     * vendor, identified by the device's vendor ID. A value of 0 will be assigned where a product
     * ID is not available.
     */
    private final int mProductId;
    /** The transport type used by this device. */
    @Transport
    private final int mTransport;
    /**
     * The physical address of the device, representing its connection path through the system's
     * device tree (e.g., the USB hub and port path).
     *
     * <p>This value is unique to the device's physical connection point on the current system.
     */
    private final @NonNull String mPhysicalAddress;
    /**
     * A unique identifier for this device instance.
     *
     * <p>This value is typically the device's serial number if available, or a system-generated
     * unique ID. This ID is unique among all currently connected HID devices.
     */
    private final @NonNull String mUniqueId;
    /**
     * The raw HID report descriptor for the device.
     *
     * <p>This descriptor defines the format and meaning of the reports sent and received by the
     * device, following the HID specification.
     */
    private final @NonNull byte[] mReportDescriptor;
    /** The human-readable name of the HID device. */
    private final @NonNull String mName;

    /** @hide */
    public HidDevice(HidDeviceInfo info) {
        mVendorId = info.vendorId;
        mProductId = info.productId;
        mTransport = info.transport;

        if (!(mTransport == TRANSPORT_UNKNOWN)
                && !(mTransport == TRANSPORT_USB)
                && !(mTransport == TRANSPORT_BLUETOOTH)
                && !(mTransport == TRANSPORT_SPI)
                && !(mTransport == TRANSPORT_I2C)
                && !(mTransport == TRANSPORT_VIRTUAL)) {
            throw new java.lang.IllegalArgumentException(
                    "transport was " + mTransport + " but must be one of: "
                            + "TRANSPORT_UNKNOWN(" + TRANSPORT_UNKNOWN + "), "
                            + "TRANSPORT_USB(" + TRANSPORT_USB + "), "
                            + "TRANSPORT_BLUETOOTH(" + TRANSPORT_BLUETOOTH + "), "
                            + "TRANSPORT_SPI(" + TRANSPORT_SPI + "), "
                            + "TRANSPORT_I2C(" + TRANSPORT_I2C + "), "
                            + "TRANSPORT_VIRTUAL(" + TRANSPORT_VIRTUAL + ")");
        }

        mPhysicalAddress = Objects.requireNonNull(info.physicalAddress);
        mUniqueId = Objects.requireNonNull(info.uniqueId);
        mReportDescriptor = Objects.requireNonNull(info.reportDescriptor);
        mName = Objects.requireNonNull(info.name);
    }



    // Code below generated by codegen v1.0.23.
    //
    // DO NOT MODIFY!
    // CHECKSTYLE:OFF Generated code
    //
    // To regenerate run:
    // $ codegen $ANDROID_BUILD_TOP/frameworks/base/core/java/android/hardware/hid/HidDevice.java
    //
    // To exclude the generated code from IntelliJ auto-formatting enable (one-time):
    //   Settings > Editor > Code Style > Formatter Control
    //@formatter:off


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
    @DataClass.Generated.Member
    public @interface Transport {}

    /** @hide */
    @DataClass.Generated.Member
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
    @DataClass.Generated.Member
    public int getVendorId() {
        return mVendorId;
    }

    /**
     * The product ID for this device.
     *
     * <p>A product ID uniquely identifies which product within the address space of a given
     * vendor, identified by the device's vendor ID. A value of 0 will be assigned where a product
     * ID is not available.
     */
    @DataClass.Generated.Member
    public int getProductId() {
        return mProductId;
    }

    /**
     * The transport type used by this device.
     */
    @DataClass.Generated.Member
    public @Transport int getTransport() {
        return mTransport;
    }

    /**
     * The physical address of the device, representing its connection path through the system's
     * device tree (e.g., the USB hub and port path).
     *
     * <p>This value is unique to the device's physical connection point on the current system.
     */
    @DataClass.Generated.Member
    public @NonNull String getPhysicalAddress() {
        return mPhysicalAddress;
    }

    /**
     * A unique identifier for this device instance.
     *
     * <p>This value is typically the device's serial number if available, or a system-generated
     * unique ID. This ID is unique among all currently connected HID devices.
     */
    @DataClass.Generated.Member
    public @NonNull String getUniqueId() {
        return mUniqueId;
    }

    /**
     * The raw HID report descriptor for the device.
     *
     * <p>This descriptor defines the format and meaning of the reports sent and received by the
     * device, following the HID specification.
     */
    @DataClass.Generated.Member
    public @NonNull byte[] getReportDescriptor() {
        return mReportDescriptor;
    }

    /**
     * The human-readable name of the HID device.
     */
    @DataClass.Generated.Member
    public @NonNull String getName() {
        return mName;
    }

    @Override
    @DataClass.Generated.Member
    public String toString() {
        // You can override field toString logic by defining methods like:
        // String fieldNameToString() { ... }

        return "HidDevice { " +
                "vendorId = " + mVendorId + ", " +
                "productId = " + mProductId + ", " +
                "transport = " + transportToString(mTransport) + ", " +
                "physicalAddress = " + mPhysicalAddress + ", " +
                "uniqueId = " + mUniqueId + ", " +
                "reportDescriptor = " + java.util.Arrays.toString(mReportDescriptor) + ", " +
                "name = " + mName +
        " }";
    }

    @Override
    @DataClass.Generated.Member
    public boolean equals(@android.annotation.Nullable Object o) {
        // You can override field equality logic by defining either of the methods like:
        // boolean fieldNameEquals(HidDevice other) { ... }
        // boolean fieldNameEquals(FieldType otherValue) { ... }

        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        @SuppressWarnings("unchecked")
        HidDevice that = (HidDevice) o;
        //noinspection PointlessBooleanExpression
        return true
                && mVendorId == that.mVendorId
                && mProductId == that.mProductId
                && mTransport == that.mTransport
                && Objects.equals(mPhysicalAddress, that.mPhysicalAddress)
                && Objects.equals(mUniqueId, that.mUniqueId)
                && java.util.Arrays.equals(mReportDescriptor, that.mReportDescriptor)
                && Objects.equals(mName, that.mName);
    }

    @Override
    @DataClass.Generated.Member
    public int hashCode() {
        // You can override field hashCode logic by defining methods like:
        // int fieldNameHashCode() { ... }

        int _hash = 1;
        _hash = 31 * _hash + mVendorId;
        _hash = 31 * _hash + mProductId;
        _hash = 31 * _hash + mTransport;
        _hash = 31 * _hash + Objects.hashCode(mPhysicalAddress);
        _hash = 31 * _hash + Objects.hashCode(mUniqueId);
        _hash = 31 * _hash + java.util.Arrays.hashCode(mReportDescriptor);
        _hash = 31 * _hash + Objects.hashCode(mName);
        return _hash;
    }

    @Override
    @DataClass.Generated.Member
    public void writeToParcel(@NonNull android.os.Parcel dest, int flags) {
        // You can override field parcelling by defining methods like:
        // void parcelFieldName(Parcel dest, int flags) { ... }

        dest.writeInt(mVendorId);
        dest.writeInt(mProductId);
        dest.writeInt(mTransport);
        dest.writeString(mPhysicalAddress);
        dest.writeString(mUniqueId);
        dest.writeByteArray(mReportDescriptor);
        dest.writeString(mName);
    }

    @Override
    @DataClass.Generated.Member
    public int describeContents() { return 0; }

    /** @hide */
    @SuppressWarnings({"unchecked", "RedundantCast"})
    @DataClass.Generated.Member
    /* package-private */ HidDevice(@NonNull android.os.Parcel in) {
        // You can override field unparcelling by defining methods like:
        // static FieldType unparcelFieldName(Parcel in) { ... }

        int vendorId = in.readInt();
        int productId = in.readInt();
        int transport = in.readInt();
        String physicalAddress = in.readString();
        String uniqueId = in.readString();
        byte[] reportDescriptor = in.createByteArray();
        String name = in.readString();

        this.mVendorId = vendorId;
        this.mProductId = productId;
        this.mTransport = transport;

        if (!(mTransport == TRANSPORT_UNKNOWN)
                && !(mTransport == TRANSPORT_USB)
                && !(mTransport == TRANSPORT_BLUETOOTH)
                && !(mTransport == TRANSPORT_SPI)
                && !(mTransport == TRANSPORT_I2C)
                && !(mTransport == TRANSPORT_VIRTUAL)) {
            throw new java.lang.IllegalArgumentException(
                    "transport was " + mTransport + " but must be one of: "
                            + "TRANSPORT_UNKNOWN(" + TRANSPORT_UNKNOWN + "), "
                            + "TRANSPORT_USB(" + TRANSPORT_USB + "), "
                            + "TRANSPORT_BLUETOOTH(" + TRANSPORT_BLUETOOTH + "), "
                            + "TRANSPORT_SPI(" + TRANSPORT_SPI + "), "
                            + "TRANSPORT_I2C(" + TRANSPORT_I2C + "), "
                            + "TRANSPORT_VIRTUAL(" + TRANSPORT_VIRTUAL + ")");
        }

        this.mPhysicalAddress = physicalAddress;
        com.android.internal.util.AnnotationValidations.validate(
                NonNull.class, null, mPhysicalAddress);
        this.mUniqueId = uniqueId;
        com.android.internal.util.AnnotationValidations.validate(
                NonNull.class, null, mUniqueId);
        this.mReportDescriptor = reportDescriptor;
        com.android.internal.util.AnnotationValidations.validate(
                NonNull.class, null, mReportDescriptor);
        this.mName = name;
        com.android.internal.util.AnnotationValidations.validate(
                NonNull.class, null, mName);

        // onConstructed(); // You can define this method to get a callback
    }

    @DataClass.Generated.Member
    public static final @NonNull Parcelable.Creator<HidDevice> CREATOR
            = new Parcelable.Creator<HidDevice>() {
        @Override
        public HidDevice[] newArray(int size) {
            return new HidDevice[size];
        }

        @Override
        public HidDevice createFromParcel(@NonNull android.os.Parcel in) {
            return new HidDevice(in);
        }
    };

    @DataClass.Generated(
            time = 1776273861892L,
            codegenVersion = "1.0.23",
            sourceFile = "frameworks/base/core/java/android/hardware/hid/HidDevice.java",
            inputSignatures = "public static final  int TRANSPORT_UNKNOWN\npublic static final  int TRANSPORT_USB\npublic static final  int TRANSPORT_BLUETOOTH\npublic static final  int TRANSPORT_SPI\npublic static final  int TRANSPORT_I2C\npublic static final  int TRANSPORT_VIRTUAL\nprivate final  int mVendorId\nprivate final  int mProductId\nprivate final @android.hardware.hid.HidDevice.Transport int mTransport\nprivate final @android.annotation.NonNull java.lang.String mPhysicalAddress\nprivate final @android.annotation.NonNull java.lang.String mUniqueId\nprivate final @android.annotation.NonNull byte[] mReportDescriptor\nprivate final @android.annotation.NonNull java.lang.String mName\nclass HidDevice extends java.lang.Object implements [android.os.Parcelable]\n@com.android.internal.util.DataClass(genToString=true, genEqualsHashCode=true, genGetters=true, genParcelable=true, genAidl=false, genHiddenConstructor=false, genHiddenConstDefs=true)")
    @Deprecated
    private void __metadata() {}


    //@formatter:on
    // End of generated code

}
