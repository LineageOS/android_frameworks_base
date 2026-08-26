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

package android.telephony;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.SystemApi;
import android.os.BadParcelableException;
import android.os.Parcel;
import android.os.Parcelable;

import com.android.internal.telephony.flags.Flags;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

/**
 * Describes a single Carrier Privilege Access Rule.
 *
 * <p>This class combines the authentication criteria with the scope of access granted. It wraps a
 * {@link UiccAccessRule}, which determines <i>who</i> is granted privileges by matching the app's
 * signing certificate hash and optional package name. It pairs this with a set of privileges
 * (represented by segments), which determine <i>what</i> specific privileges are granted, scoping
 * the app's access to specific subsets of telephony APIs rather than providing monolithic carrier
 * privileges.
 *
 * <p>Traditionally, carrier privileges granted broad, all-or-nothing access to Telephony APIs. The
 * SCP framework mitigates security and privacy risks by grouping related APIs into distinct logical
 * functional areas, known as segments. Carrier applications are granted access only to the specific
 * segments required for their role. This enforces the principle of least privilege and reduces the
 * attack surface posed by over-privileged applications.
 */
@SystemApi
@FlaggedApi(Flags.FLAG_CARRIER_PRIVILEGE_SEGMENTATION)
public final class CarrierPrivilegeAccessRule implements Parcelable {

    /** Unknown segment. */
    // TODO(b/515169623): Finalize the segments in a follow-up CL and un-hide the segment
    // definitions.
    @FlaggedApi(Flags.FLAG_CARRIER_PRIVILEGE_SEGMENTATION)
    public static final int SEGMENT_UNKNOWN = 0;

    /**
     * Grants access to read device identifiers.
     *
     * <p>This segment guards and replaces access to device identifier APIs (such as those in {@link
     * android.telephony.TelephonyManager}) that traditionally require {@link
     * android.Manifest.permission#READ_PRIVILEGED_PHONE_STATE}.
     */
    @Hide
    @FlaggedApi(Flags.FLAG_CARRIER_PRIVILEGE_SEGMENTATION)
    public static final int SEGMENT_READ_DEVICE_IDENTIFIERS = 1;

    /**
     * Grants access to read IMS state.
     *
     * <p>This segment guards and replaces access to IMS-specific APIs (such as those in {@link
     * android.telephony.ims.ImsMmTelManager} or {@link android.telephony.ims.ProvisioningManager})
     * that traditionally require {@link android.Manifest.permission#READ_PRECISE_PHONE_STATE} or
     * {@link android.Manifest.permission#READ_PRIVILEGED_PHONE_STATE}.
     */
    @Hide
    @FlaggedApi(Flags.FLAG_CARRIER_PRIVILEGE_SEGMENTATION)
    public static final int SEGMENT_READ_IMS_STATE = 2;

    /**
     * Grants access to read telephony state.
     *
     * <p>This segment guards and replaces access to Telephony state APIs (such as those in {@link
     * android.telephony.TelephonyManager}) that traditionally require {@link
     * android.Manifest.permission#READ_PHONE_STATE}, {@link
     * android.Manifest.permission#READ_PRECISE_PHONE_STATE}, or {@link
     * android.Manifest.permission#READ_PRIVILEGED_PHONE_STATE}.
     */
    @Hide
    @FlaggedApi(Flags.FLAG_CARRIER_PRIVILEGE_SEGMENTATION)
    public static final int SEGMENT_READ_TELEPHONY_STATE = 3;

    /**
     * Grants access to read telecom state.
     *
     * <p>This segment guards and replaces access to Telecom state APIs (such as those in {@link
     * android.telecom.TelecomManager}) that traditionally require {@link
     * android.Manifest.permission#READ_PRIVILEGED_PHONE_STATE}.
     */
    @Hide
    @FlaggedApi(Flags.FLAG_CARRIER_PRIVILEGE_SEGMENTATION)
    public static final int SEGMENT_READ_TELECOM_STATE = 4;

    /**
     * Grants access to read privileged subscription state.
     *
     * <p>This segment guards and replaces access to subscription state APIs (such as those in
     * {@link android.telephony.SubscriptionManager}) that traditionally require {@link
     * android.Manifest.permission#READ_PRIVILEGED_PHONE_STATE}.
     */
    @Hide
    @FlaggedApi(Flags.FLAG_CARRIER_PRIVILEGE_SEGMENTATION)
    public static final int SEGMENT_READ_PRIVILEGED_SUBSCRIPTION_STATE = 5;

    /**
     * Grants access to modify IMS state.
     *
     * <p>This segment guards and replaces access to IMS-specific APIs (such as those in {@link
     * android.telephony.ims.ImsMmTelManager} or {@link android.telephony.ims.ProvisioningManager})
     * that traditionally require {@link android.Manifest.permission#MODIFY_PHONE_STATE}.
     */
    @Hide
    @FlaggedApi(Flags.FLAG_CARRIER_PRIVILEGE_SEGMENTATION)
    public static final int SEGMENT_MODIFY_IMS_STATE = 6;

    /**
     * Grants access to modify telephony state.
     *
     * <p>This segment guards and replaces access to Telephony state APIs (such as those in {@link
     * android.telephony.TelephonyManager}) that traditionally require {@link
     * android.Manifest.permission#MODIFY_PHONE_STATE}.
     */
    @Hide
    @FlaggedApi(Flags.FLAG_CARRIER_PRIVILEGE_SEGMENTATION)
    public static final int SEGMENT_MODIFY_TELEPHONY_STATE = 7;

    /**
     * Grants access to modify subscription state.
     *
     * <p>This segment guards and replaces access to subscription state APIs (such as those in
     * {@link android.telephony.SubscriptionManager}) that traditionally require {@link
     * android.Manifest.permission#MODIFY_PHONE_STATE}.
     */
    @Hide
    @FlaggedApi(Flags.FLAG_CARRIER_PRIVILEGE_SEGMENTATION)
    public static final int SEGMENT_MODIFY_SUBSCRIPTION_STATE = 8;

    /**
     * Grants access to modify telecom state.
     *
     * <p>This segment guards and replaces access to Telecom state APIs (such as those in {@link
     * android.telecom.TelecomManager}) that traditionally require {@link
     * android.Manifest.permission#MODIFY_PHONE_STATE}.
     */
    @Hide
    @FlaggedApi(Flags.FLAG_CARRIER_PRIVILEGE_SEGMENTATION)
    public static final int SEGMENT_MODIFY_TELECOM_STATE = 9;

    /**
     * Grants access to read and receive SMS/MMS messages.
     *
     * <p>This segment guards and replaces access to message reading APIs (such as those in {@link
     * android.telephony.SmsManager}) that traditionally require {@link
     * android.Manifest.permission#READ_SMS}, {@link android.Manifest.permission#RECEIVE_SMS}, or
     * {@link android.Manifest.permission#RECEIVE_MMS}.
     */
    @Hide
    @FlaggedApi(Flags.FLAG_CARRIER_PRIVILEGE_SEGMENTATION)
    public static final int SEGMENT_READ_MESSAGE_GROUP = 10;

    /**
     * Grants access to send SMS messages.
     *
     * <p>This segment guards and replaces access to message sending APIs (such as those in {@link
     * android.telephony.SmsManager}) that traditionally require {@link
     * android.Manifest.permission#SEND_SMS}.
     */
    @Hide
    @FlaggedApi(Flags.FLAG_CARRIER_PRIVILEGE_SEGMENTATION)
    public static final int SEGMENT_SEND_MESSAGE_GROUP = 11;

    /**
     * Grants access to read the user's call log.
     *
     * <p>This segment guards and replaces access to call log reading APIs (such as those in {@link
     * android.provider.CallLog}) that traditionally require {@link
     * android.Manifest.permission#READ_CALL_LOG}.
     */
    @Hide
    @FlaggedApi(Flags.FLAG_CARRIER_PRIVILEGE_SEGMENTATION)
    public static final int SEGMENT_READ_CALL_LOG = 12;

    /**
     * Grants access to write to the user's call log.
     *
     * <p>This segment guards and replaces access to call log writing APIs (such as those in {@link
     * android.provider.CallLog}) that traditionally require {@link
     * android.Manifest.permission#WRITE_CALL_LOG}.
     */
    @Hide
    @FlaggedApi(Flags.FLAG_CARRIER_PRIVILEGE_SEGMENTATION)
    public static final int SEGMENT_WRITE_CALL_LOG = 13;

    /**
     * Grants access to write to the user's contacts.
     *
     * <p>This segment guards and replaces access to contacts writing APIs (such as those in {@link
     * android.provider.ContactsContract}) that traditionally require {@link
     * android.Manifest.permission#WRITE_CONTACTS}.
     */
    @Hide
    @FlaggedApi(Flags.FLAG_CARRIER_PRIVILEGE_SEGMENTATION)
    public static final int SEGMENT_WRITE_CONTACTS = 14;

    /**
     * Grants access to manage outgoing calls and phone calls.
     *
     * <p>This segment guards and replaces access to call management APIs (such as those in {@link
     * android.telecom.TelecomManager}) that traditionally require {@link
     * android.Manifest.permission#CALL_PHONE}.
     */
    @Hide
    @FlaggedApi(Flags.FLAG_CARRIER_PRIVILEGE_SEGMENTATION)
    public static final int SEGMENT_PLACE_CALL = 15;

    /**
     * Grants access to read and write voicemail.
     *
     * <p>This segment guards and replaces access to voicemail management APIs (such as those in
     * {@link android.provider.VoicemailContract}) that traditionally require {@code
     * com.android.voicemail.permission.READ_VOICEMAIL} or {@code
     * com.android.voicemail.permission.WRITE_VOICEMAIL}.
     */
    @Hide
    @FlaggedApi(Flags.FLAG_CARRIER_PRIVILEGE_SEGMENTATION)
    public static final int SEGMENT_MANAGE_VOICEMAIL = 16;

    /**
     * Grants access to manage Bluetooth devices (connect, scan, privileged).
     *
     * <p>This segment guards and replaces access to Bluetooth management APIs (such as those in
     * {@link android.bluetooth.BluetoothAdapter}) that traditionally require {@link
     * android.Manifest.permission#BLUETOOTH_CONNECT}, {@link
     * android.Manifest.permission#BLUETOOTH_SCAN}, or {@link
     * android.Manifest.permission#BLUETOOTH_PRIVILEGED}.
     */
    @Hide
    @FlaggedApi(Flags.FLAG_CARRIER_PRIVILEGE_SEGMENTATION)
    public static final int SEGMENT_MANAGE_BLUETOOTH = 17;

    /**
     * Grants access to manage the in-call experience.
     *
     * <p>This segment guards and replaces access to in-call experience management APIs that
     * traditionally require {@link android.Manifest.permission#CONTROL_INCALL_EXPERIENCE}.
     */
    @Hide
    @FlaggedApi(Flags.FLAG_CARRIER_PRIVILEGE_SEGMENTATION)
    public static final int SEGMENT_MANAGE_INCALL_EXPERIENCE = 18;

    /**
     * Grants access to emergency use cases.
     *
     * <p>This segment guards and replaces access to emergency APIs that traditionally require
     * {@link android.Manifest.permission#CALL_PRIVILEGED} or {@link
     * android.Manifest.permission#RECEIVE_EMERGENCY_BROADCAST}.
     */
    @Hide
    @FlaggedApi(Flags.FLAG_CARRIER_PRIVILEGE_SEGMENTATION)
    public static final int SEGMENT_EMERGENCY = 19;

    /**
     * Grants access to manage subscription plans.
     *
     * <p>This segment allows carrier apps to directly provide authoritative subscription and
     * billing details, replacing APIs that traditionally require {@link
     * android.Manifest.permission#MANAGE_SUBSCRIPTION_PLANS} or {@link
     * android.Manifest.permission#READ_SUBSCRIPTION_PLANS}.
     */
    @Hide
    @FlaggedApi(Flags.FLAG_CARRIER_PRIVILEGE_SEGMENTATION)
    public static final int SEGMENT_MANAGE_SUBSCRIPTION_PLANS = 20;

    /**
     * Grants access to register SIM subscriptions.
     *
     * <p>This segment replaces access to APIs that traditionally require {@link
     * android.Manifest.permission#REGISTER_SIM_SUBSCRIPTION}.
     */
    @Hide
    @FlaggedApi(Flags.FLAG_CARRIER_PRIVILEGE_SEGMENTATION)
    public static final int SEGMENT_REGISTER_SIM = 21;

    /**
     * Grants access to modify network configuration settings.
     *
     * <p>This segment allows carriers to provide private wifi networks, replacing access to APIs
     * that traditionally require {@link android.Manifest.permission#WRITE_APN_SETTINGS} or {@link
     * android.Manifest.permission#NETWORK_CARRIER_PROVISIONING}.
     */
    @Hide
    @FlaggedApi(Flags.FLAG_CARRIER_PRIVILEGE_SEGMENTATION)
    public static final int SEGMENT_NETWORK_CONFIG_SETTING = 22;

    /**
     * Grants access to handle private networks.
     *
     * <p>This segment allows carriers to define private carrier APNs and use it for specialized use
     * cases, replacing APIs that traditionally require {@link
     * android.Manifest.permission#CONNECTIVITY_USE_RESTRICTED_NETWORKS} or {@link
     * android.Manifest.permission#TETHER_PRIVILEGED}.
     */
    @Hide
    @FlaggedApi(Flags.FLAG_CARRIER_PRIVILEGE_SEGMENTATION)
    public static final int SEGMENT_PRIVATE_NETWORK_HANDLING = 23;

    /**
     * Grants access to network diagnostics.
     *
     * <p>This segment guards and replaces access to diagnostic APIs that traditionally require
     * {@link android.Manifest.permission#ACCESS_NETWORK_CONDITIONS} or {@link
     * android.Manifest.permission#RECEIVE_DATA_ACTIVITY_CHANGE}.
     */
    @Hide
    @FlaggedApi(Flags.FLAG_CARRIER_PRIVILEGE_SEGMENTATION)
    public static final int SEGMENT_NETWORK_DIAGNOSTICS = 24;

    /**
     * Grants access to carrier services.
     *
     * <p>This segment guards and replaces access to carrier service binding and setup APIs that
     * traditionally require {@link android.Manifest.permission#BIND_CARRIER_SERVICES}, {@link
     * android.Manifest.permission#INVOKE_CARRIER_SETUP}, or {@link
     * android.Manifest.permission#BIND_CARRIER_MESSAGING_CLIENT_SERVICE}.
     */
    @Hide
    @FlaggedApi(Flags.FLAG_CARRIER_PRIVILEGE_SEGMENTATION)
    public static final int SEGMENT_CARRIER_SERVICE = 25;

    // LINT.IfChange(SegmentIntDef)
    @Hide
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(
            prefix = "SEGMENT_",
            value = {
                SEGMENT_UNKNOWN,
                SEGMENT_READ_DEVICE_IDENTIFIERS,
                SEGMENT_READ_IMS_STATE,
                SEGMENT_READ_TELEPHONY_STATE,
                SEGMENT_READ_TELECOM_STATE,
                SEGMENT_READ_PRIVILEGED_SUBSCRIPTION_STATE,
                SEGMENT_MODIFY_IMS_STATE,
                SEGMENT_MODIFY_TELEPHONY_STATE,
                SEGMENT_MODIFY_SUBSCRIPTION_STATE,
                SEGMENT_MODIFY_TELECOM_STATE,
                SEGMENT_READ_MESSAGE_GROUP,
                SEGMENT_SEND_MESSAGE_GROUP,
                SEGMENT_READ_CALL_LOG,
                SEGMENT_WRITE_CALL_LOG,
                SEGMENT_WRITE_CONTACTS,
                SEGMENT_PLACE_CALL,
                SEGMENT_MANAGE_VOICEMAIL,
                SEGMENT_MANAGE_BLUETOOTH,
                SEGMENT_MANAGE_INCALL_EXPERIENCE,
                SEGMENT_EMERGENCY,
                SEGMENT_MANAGE_SUBSCRIPTION_PLANS,
                SEGMENT_REGISTER_SIM,
                SEGMENT_NETWORK_CONFIG_SETTING,
                SEGMENT_PRIVATE_NETWORK_HANDLING,
                SEGMENT_NETWORK_DIAGNOSTICS,
                SEGMENT_CARRIER_SERVICE
            })
    public @interface Segment {}

    // LINT.ThenChange(:SegmentSwitchBlock)

    // LINT.IfChange(SegmentSwitchBlock)
    private static boolean isValidSegment(int segment) {
        return switch (segment) {
            case SEGMENT_UNKNOWN,
                    SEGMENT_READ_DEVICE_IDENTIFIERS,
                    SEGMENT_READ_IMS_STATE,
                    SEGMENT_READ_TELEPHONY_STATE,
                    SEGMENT_READ_TELECOM_STATE,
                    SEGMENT_READ_PRIVILEGED_SUBSCRIPTION_STATE,
                    SEGMENT_MODIFY_IMS_STATE,
                    SEGMENT_MODIFY_TELEPHONY_STATE,
                    SEGMENT_MODIFY_SUBSCRIPTION_STATE,
                    SEGMENT_MODIFY_TELECOM_STATE,
                    SEGMENT_READ_MESSAGE_GROUP,
                    SEGMENT_SEND_MESSAGE_GROUP,
                    SEGMENT_READ_CALL_LOG,
                    SEGMENT_WRITE_CALL_LOG,
                    SEGMENT_WRITE_CONTACTS,
                    SEGMENT_PLACE_CALL,
                    SEGMENT_MANAGE_VOICEMAIL,
                    SEGMENT_MANAGE_BLUETOOTH,
                    SEGMENT_MANAGE_INCALL_EXPERIENCE,
                    SEGMENT_EMERGENCY,
                    SEGMENT_MANAGE_SUBSCRIPTION_PLANS,
                    SEGMENT_REGISTER_SIM,
                    SEGMENT_NETWORK_CONFIG_SETTING,
                    SEGMENT_PRIVATE_NETWORK_HANDLING,
                    SEGMENT_NETWORK_DIAGNOSTICS,
                    SEGMENT_CARRIER_SERVICE -> true;
            default -> false;
        };
    }
    // LINT.ThenChange(:SegmentIntDef)

    private static int[] sanitizeSegments(@NonNull int[] segments) {
        int[] sorted = segments.clone();
        Arrays.sort(sorted);
        int uniqueCount = 0;
        for (int i = 0; i < sorted.length; i++) {
            if (i == 0 || sorted[i] != sorted[i - 1]) {
                sorted[uniqueCount++] = sorted[i];
            }
        }
        return Arrays.copyOf(sorted, uniqueCount);
    }

    @NonNull private final UiccAccessRule mUiccAccessRule;
    @NonNull private final int[] mSegments;

    /**
     * Creates a new CarrierPrivilegeAccessRule.
     *
     * @param uiccAccessRule The underlying UICC access rule.
     * @param segments The set of segments this rule grants access to.
     */
    @FlaggedApi(Flags.FLAG_CARRIER_PRIVILEGE_SEGMENTATION)
    public CarrierPrivilegeAccessRule(
            @NonNull UiccAccessRule uiccAccessRule, @NonNull int[] segments) {
        mUiccAccessRule = Objects.requireNonNull(uiccAccessRule);
        Objects.requireNonNull(segments);
        for (int segment : segments) {
            if (!isValidSegment(segment)) {
                throw new IllegalArgumentException("Invalid segment: " + segment);
            }
        }
        mSegments = sanitizeSegments(segments);
    }

    /** Returns the underlying {@link UiccAccessRule}. */
    @NonNull
    @FlaggedApi(Flags.FLAG_CARRIER_PRIVILEGE_SEGMENTATION)
    public UiccAccessRule getUiccAccessRule() {
        return mUiccAccessRule;
    }

    /** Returns the set of privileged segments granted by this rule. */
    @NonNull
    @FlaggedApi(Flags.FLAG_CARRIER_PRIVILEGE_SEGMENTATION)
    public @Segment int[] getSegments() {
        return Arrays.copyOf(mSegments, mSegments.length);
    }

    @Override
    @FlaggedApi(Flags.FLAG_CARRIER_PRIVILEGE_SEGMENTATION)
    public int describeContents() {
        return 0;
    }

    @Override
    @FlaggedApi(Flags.FLAG_CARRIER_PRIVILEGE_SEGMENTATION)
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeTypedObject(mUiccAccessRule, flags);
        dest.writeIntArray(mSegments);
    }

    @FlaggedApi(Flags.FLAG_CARRIER_PRIVILEGE_SEGMENTATION)
    public static final @NonNull Parcelable.Creator<CarrierPrivilegeAccessRule> CREATOR =
            new Parcelable.Creator<CarrierPrivilegeAccessRule>() {
                @Override
                public CarrierPrivilegeAccessRule createFromParcel(Parcel in) {
                    return new CarrierPrivilegeAccessRule(in);
                }

                @Override
                public CarrierPrivilegeAccessRule[] newArray(int size) {
                    return new CarrierPrivilegeAccessRule[size];
                }
            };

    private CarrierPrivilegeAccessRule(Parcel in) {
        mUiccAccessRule = in.readTypedObject(UiccAccessRule.CREATOR);
        if (mUiccAccessRule == null) {
            throw new BadParcelableException("mUiccAccessRule cannot be null");
        }

        int[] segmentsArray = in.createIntArray();
        if (segmentsArray == null) {
            mSegments = new int[0];
        } else {
            for (int segment : segmentsArray) {
                if (!isValidSegment(segment)) {
                    throw new BadParcelableException("Invalid segment: " + segment);
                }
            }
            mSegments = sanitizeSegments(segmentsArray);
        }
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        CarrierPrivilegeAccessRule that = (CarrierPrivilegeAccessRule) o;
        return mUiccAccessRule.equals(that.mUiccAccessRule)
                && Arrays.equals(mSegments, that.mSegments);
    }

    @Override
    public int hashCode() {
        return Objects.hash(mUiccAccessRule, Arrays.hashCode(mSegments));
    }

    @Override
    public String toString() {
        return "CarrierPrivilegeAccessRule{"
                + "uiccAccessRule="
                + mUiccAccessRule
                + ", segments="
                + Arrays.toString(mSegments)
                + '}';
    }
}
