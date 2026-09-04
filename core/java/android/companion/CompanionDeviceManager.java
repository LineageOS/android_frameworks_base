/*
 * Copyright (C) 2017 The Android Open Source Project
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

package android.companion;

import static android.Manifest.permission.ACCESS_COMPANION_MESSAGE_PCC;
import static android.Manifest.permission.REQUEST_COMPANION_PROFILE_APP_STREAMING;
import static android.Manifest.permission.REQUEST_COMPANION_PROFILE_AUTOMOTIVE_PROJECTION;
import static android.Manifest.permission.REQUEST_COMPANION_PROFILE_COMPUTER;
import static android.Manifest.permission.REQUEST_COMPANION_PROFILE_MEDICAL;
import static android.Manifest.permission.REQUEST_COMPANION_PROFILE_WATCH;
import static android.Manifest.permission.USE_COMPANION_TRANSPORTS;
import static android.companion.AssociationInfo.METADATA_TIMESTAMP;
import static android.graphics.drawable.Icon.TYPE_URI;
import static android.graphics.drawable.Icon.TYPE_URI_ADAPTIVE_BITMAP;

import android.Manifest;
import android.annotation.CallbackExecutor;
import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.PermissionManuallyEnforced;
import android.annotation.RequiresFeature;
import android.annotation.RequiresNoPermission;
import android.annotation.RequiresPermission;
import android.annotation.StringDef;
import android.annotation.SuppressLint;
import android.annotation.SystemApi;
import android.annotation.SystemService;
import android.annotation.TestApi;
import android.annotation.UserHandleAware;
import android.annotation.UserIdInt;
import android.annotation.WorkerThread;
import android.app.Activity;
import android.app.ActivityManager;
import android.app.ActivityManagerInternal;
import android.app.ActivityOptions;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.companion.datatransfer.PermissionSyncRequest;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentSender;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.net.MacAddress;
import android.os.Binder;
import android.os.Handler;
import android.os.OutcomeReceiver;
import android.os.ParcelFileDescriptor;
import android.os.ParcelUuid;
import android.os.PersistableBundle;
import android.os.RemoteException;
import android.os.UserHandle;
import android.service.notification.NotificationListenerService;
import android.util.ExceptionUtils;
import android.util.Log;
import android.util.SparseArray;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.util.CollectionUtils;
import com.android.server.LocalServices;

import libcore.io.IoUtils;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Public interfaces for managing companion devices.
 *
 * <p>The interfaces in this class allow companion apps to
 * {@link #associate(AssociationRequest, Executor, Callback)} discover and request device profiles}
 * for companion devices, {@link #startObservingDevicePresence(String) listen to device presence
 * events}, {@link #startSystemDataTransfer(int, Executor, OutcomeReceiver) transfer system level
 * data} via {@link #attachSystemDataTransport(int, InputStream, OutputStream) the reported
 * channel} and more.</p>
 *
 * <div class="special reference">
 * <h3>Developer Guides</h3>
 * <p>For more information about managing companion devices, read the <a href=
 * "{@docRoot}guide/topics/connectivity/companion-device-pairing">Companion Device Pairing</a>
 * developer guide.
 * </div>
 */
@SuppressLint("LongLogTag")
@SystemService(Context.COMPANION_DEVICE_SERVICE)
@RequiresFeature(PackageManager.FEATURE_COMPANION_DEVICE_SETUP)
public final class CompanionDeviceManager {
    private static final String TAG = "CDM_CompanionDeviceManager";
    private static final int ICON_TARGET_SIZE = 24;

    @Hide
    @IntDef(prefix = {"RESULT_"}, value = {
            RESULT_OK,
            RESULT_CANCELED,
            RESULT_USER_REJECTED,
            RESULT_DISCOVERY_TIMEOUT,
            RESULT_INTERNAL_ERROR
    })
    @Retention(RetentionPolicy.SOURCE)
    public @interface ResultCode {}

    /**
     * The result code to propagate back to the user activity, indicates the association
     * is created successfully.
     */
    public static final int RESULT_OK = -1;
    //TODO(b/331459560) Need to update the java doc after API cut for W.
    /**
     * The result code to propagate back to the user activity, indicates if the association dialog
     * is implicitly cancelled.
     * E.g. phone is locked, switch to another app or press outside the dialog.
     */
    public static final int RESULT_CANCELED = 0;
    //TODO(b/331459560) Need to update the java doc after API cut for W.
    /**
     * The result code to propagate back to the user activity, indicates the association dialog
     * is explicitly declined by the users.
     */
    public static final int RESULT_USER_REJECTED = 1;
    //TODO(b/331459560) Need to update the java doc after API cut for W.
    /**
     * The result code to propagate back to the user activity, indicates the association
     * dialog is dismissed if there's no device found after 20 seconds.
     */
    public static final int RESULT_DISCOVERY_TIMEOUT = 2;
    //TODO(b/331459560) Need to update the java doc after API cut for W.
    /**
     * The result code to propagate back to the user activity, indicates the internal error
     * in CompanionDeviceManager.
     */
    public static final int RESULT_INTERNAL_ERROR = 3;

    /**
     * The result code to propagate back to the user activity and
     * {@link Callback#onFailure(int, CharSequence)}, indicates app is not allow to create the
     * association due to the security issue.
     * E.g. There are missing necessary permissions when creating association.
     */
    public static final int RESULT_SECURITY_ERROR = 4;

    /**
     * Requesting applications will receive the String in {@link Callback#onFailure} if the
     * association dialog is explicitly declined by the users. E.g. press the Don't allow
     * button.
     */
    @Hide
    public static final String REASON_USER_REJECTED = "user_rejected";

    /**
     * Requesting applications will receive the String in {@link Callback#onFailure} if there's
     * no devices found after 20 seconds.
     */
    @Hide
    public static final String REASON_DISCOVERY_TIMEOUT = "discovery_timeout";

    /**
     * Requesting applications will receive the String in {@link Callback#onFailure} if there's
     * an internal error.
     */
    @Hide
    public static final String REASON_INTERNAL_ERROR = "internal_error";

    /**
     * Requesting applications will receive the String in {@link Callback#onFailure} if the
     * association dialog is implicitly cancelled. E.g. phone is locked, switch to
     * another app or press outside the dialog.
     */
    @Hide
    public static final String REASON_CANCELED = "canceled";

    @Hide
    @IntDef(prefix = {"ERROR_TRUST_"}, value = {
            ERROR_TRUST_UNKNOWN,
            ERROR_TRUST_PAIRING_TRANSPORT_NOT_ATTACHED,
            ERROR_TRUST_PAIRING_CANCELED,
            ERROR_TRUST_PAIRING_FAILED_TO_CREATE_PAIRING_DIALOG,
            ERROR_TRUST_PAIRING_PIN_CODE_NOT_MATCHING,
            ERROR_TRUST_PAIRING_ASSOCIATION_DOES_NOT_EXIST,
            ERROR_TRUST_RESUMPTION_FAILED,
            ERROR_TRUST_OUT_OF_BAND_PAIRING_FAILED
    })
    @Retention(RetentionPolicy.SOURCE)
    public @interface TrustErrorCode {}

    /** Unknown error for trust pairing. */
    @FlaggedApi(Flags.FLAG_TRUST_PAIRING)
    public static final int ERROR_TRUST_UNKNOWN = 0;

    /** The transport was not attached for trust pairing. */
    @FlaggedApi(Flags.FLAG_TRUST_PAIRING)
    public static final int ERROR_TRUST_PAIRING_TRANSPORT_NOT_ATTACHED = 1;

    /** The trust pairing dialog was cancelled by the user or implicitly. */
    @FlaggedApi(Flags.FLAG_TRUST_PAIRING)
    public static final int ERROR_TRUST_PAIRING_CANCELED = 2;

    /** Failed to create or send pairing dialog for trust pairing. */
    @FlaggedApi(Flags.FLAG_TRUST_PAIRING)
    public static final int ERROR_TRUST_PAIRING_FAILED_TO_CREATE_PAIRING_DIALOG = 3;

    /** The PIN code confirmed by the user did not match. */
    @FlaggedApi(Flags.FLAG_TRUST_PAIRING)
    public static final int ERROR_TRUST_PAIRING_PIN_CODE_NOT_MATCHING = 4;

    /** The association does not exist. */
    @FlaggedApi(Flags.FLAG_TRUST_PAIRING)
    public static final int ERROR_TRUST_PAIRING_ASSOCIATION_DOES_NOT_EXIST = 5;

    /**
     * The trust resumption failed.
     * <p>This error is returned when the system fails to resume a previous trust relationship.
     * You can try to re-attach the transport to resume the trust relationship.
     * <p>If re-attaching fails, you can try to re-pair the devices.
     */
    @FlaggedApi(Flags.FLAG_TRUST_PAIRING)
    public static final int ERROR_TRUST_RESUMPTION_FAILED = 6;

    /** The out of band pairing failed. */
    @FlaggedApi(Flags.FLAG_TRUST_PAIRING)
    public static final int ERROR_TRUST_OUT_OF_BAND_PAIRING_FAILED = 7;

    @Hide
    @IntDef(prefix = {"TRUST_TYPE_"}, value = {
            TRUST_TYPE_SCREEN_AUTOMATION,
            TRUST_TYPE_PROACTIVE_ASSISTANCE,
            TRUST_TYPE_CROSS_DEVICE_AUTHENTICATION
    })
    @Retention(RetentionPolicy.SOURCE)
    public @interface TrustType {}

    /**
     * Trust type for screen automation. E.g. allowing agents to see and interact with the screen
     * to help you complete tasks even if the screen is off.
     *
     * @see #requestDeviceTrustPairing
     */
    @FlaggedApi(Flags.FLAG_TRUST_PAIRING)
    public static final int TRUST_TYPE_SCREEN_AUTOMATION = 0;

    /**
     * Trust type for proactive assistance. E.g. agents can use your app's screen content to provide
     * proactive assistance.
     *
     * @see #requestDeviceTrustPairing
     */
    @FlaggedApi(Flags.FLAG_TRUST_PAIRING)
    public static final int TRUST_TYPE_PROACTIVE_ASSISTANCE = 1;

    /**
     * Trust type for platform-level cross-device authentication.
     *
     * <p>This trust type is used for features where one device can authenticate another, typically
     * based on proximity. For example, allowing a trusted watch to unlock a companion phone.
     *
     * <p>When this trust type is requested and granted during Companion Device Manager (CDM) trust
     * pairing, the platform utilizes the established secure channel to facilitate these
     * authentication flows.
     *
     * @see #requestDeviceTrustPairing
     */
    @FlaggedApi(Flags.FLAG_TRUST_PAIRING)
    public static final int TRUST_TYPE_CROSS_DEVICE_AUTHENTICATION = 2;

    @Hide
    @IntDef(flag = true, prefix = { "FLAG_" }, value = {
            FLAG_CALL_METADATA,
            FLAG_TASK_CONTINUITY,
            FLAG_UNIVERSAL_MODES,
            FLAG_UNIVERSAL_CLIPBOARD,
            FLAG_AIRPLANE_MODE,
    })
    @Retention(RetentionPolicy.SOURCE)
    public @interface DataSyncTypes {}

    /**
     * Used by {@link #enableSystemDataSyncForTypes(int, int)}}.
     * Sync call metadata like muting, ending and silencing a call.
     * Enabled by default.
     */
    public static final int FLAG_CALL_METADATA = 1 << 0;

    /**
     * Used by {@link #enableSystemDataSyncForTypes(int, int)}}.
     * Synchronize task continuity data like open tasks, and enable this transport for Handoff.
     * Disabled by default.
     */
    @FlaggedApi(Flags.FLAG_TASK_CONTINUITY)
    public static final int FLAG_TASK_CONTINUITY = 1 << 1;

    /**
     * Used by {@link #enableSystemDataSyncForTypes(int, int)}}.
     * Synchronize user settings like contextual modes across devices.
     * Disabled by default.
     */
    @FlaggedApi(Flags.FLAG_ENABLE_DATA_SYNC)
    public static final int FLAG_UNIVERSAL_MODES = 1 << 2;

    /**
     * Used by {@link #enableSystemDataSyncForTypes(int, int)}}.
     * Synchronize copied content across devices for Universal Clipboard.
     * Disabled by default.
     */
    @SystemApi
    @FlaggedApi(Flags.FLAG_ENABLE_DATA_SYNC)
    @RequiresPermission(Manifest.permission.REQUEST_COMPANION_SELF_MANAGED)
    public static final int FLAG_UNIVERSAL_CLIPBOARD = 1 << 3;

    /**
     * Used by {@link #enableSystemDataSyncForTypes(int, int)}}.
     * Synchronize airplane mode state across devices.
     * Disabled by default.
     */
    @FlaggedApi(Flags.FLAG_ENABLE_DATA_SYNC)
    public static final int FLAG_AIRPLANE_MODE = 1 << 4;

    /**
     * The feature name for task continuity manager.
     */
    @Hide
    @FlaggedApi(Flags.FLAG_ENABLE_DATA_SYNC)
    public static final String FEATURE_TASK_CONTINUITY = "task_continuity_manager";

    /**
     * The feature name for the CrossDeviceSync.
     */
    @Hide
    @FlaggedApi(Flags.FLAG_ENABLE_DATA_SYNC)
    public static final String FEATURE_CROSS_DEVICE_SYNC = "cross_device_sync";

    @Hide
    @StringDef(prefix = { "FEATURE_" }, value = {
            FEATURE_TASK_CONTINUITY,
            FEATURE_CROSS_DEVICE_SYNC,
    })
    @Retention(RetentionPolicy.SOURCE)
    public @interface FeatureName {}

    /**
     * A device, returned in the activity result of the {@link IntentSender} received in
     * {@link Callback#onDeviceFound}
     *
     * Type is:
     * <ul>
     *     <li>for classic Bluetooth - {@link android.bluetooth.BluetoothDevice}</li>
     *     <li>for Bluetooth LE - {@link android.bluetooth.le.ScanResult}</li>
     *     <li>for WiFi - {@link android.net.wifi.ScanResult}</li>
     * </ul>
     *
     * @deprecated use {@link AssociationInfo#getAssociatedDevice()} instead.
     */
    @Deprecated
    public static final String EXTRA_DEVICE = "android.companion.extra.DEVICE";

    /**
     * Extra field name for the {@link AssociationInfo} object, included into
     * {@link android.content.Intent} which application receive in
     * {@link Activity#onActivityResult(int, int, Intent)} after the application's
     * {@link AssociationRequest} was successfully processed and an association was created.
     */
    public static final String EXTRA_ASSOCIATION = "android.companion.extra.ASSOCIATION";

    @Hide
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(prefix = "MESSAGE_", value = {MESSAGE_ONEWAY_PCC, MESSAGE_REQUEST_PING,
            MESSAGE_ONEWAY_PING, MESSAGE_REQUEST_REMOTE_AUTHENTICATION,
            MESSAGE_REQUEST_CONTEXT_SYNC, MESSAGE_ONEWAY_TASK_CONTINUITY,
            MESSAGE_REQUEST_PERMISSION_RESTORE, MESSAGE_REQUEST_METADATA_UPDATE,
            MESSAGE_REQUEST_TRUSTED_DEVICE, MESSAGE_ONEWAY_TO_WEARABLE,
            MESSAGE_ONEWAY_INITIATE_CROSS_DEVICE_AUTHENTICATION,
            MESSAGE_ONEWAY_COMPUTER_CONTROL_CROSS_DEVICE_PAYLOAD,
            MESSAGE_REQUEST_TRUST_PAIRING,
            MESSAGE_ONEWAY_CROSS_DEVICE_TRUST,
            MESSAGE_ONEWAY_CROSS_DEVICE_TRUST_OOB_RANGING})
    public @interface MessageType {}


    /**
     * Message header assigned to PCC (Private Compute Core) messages.
     */
    @FlaggedApi(Flags.FLAG_TRUSTED_DEVICES)
    @SystemApi
    @RequiresPermission(ACCESS_COMPANION_MESSAGE_PCC)
    public static final int MESSAGE_ONEWAY_PCC = 0x43806767; // +PCC

    /**
     * Test message type without a designated callback.
     */
    @Hide
    @RequiresPermission(USE_COMPANION_TRANSPORTS)
    public static final int MESSAGE_REQUEST_PING = 0x63807378; // ?PIN

    /**
     * Test message type without a response.
     */
    @Hide
    @RequiresPermission(USE_COMPANION_TRANSPORTS)
    public static final int MESSAGE_ONEWAY_PING = 0x43807378; // +PIN

    /**
     * Message header assigned to the remote authentication handshakes.
     */
    @Hide
    @RequiresPermission(USE_COMPANION_TRANSPORTS)
    public static final int MESSAGE_REQUEST_REMOTE_AUTHENTICATION = 0x63827765; // ?RMA

    /**
     * Message header assigned to the initiate cross-device authentication requests.
     */
    @Hide
    @RequiresPermission(USE_COMPANION_TRANSPORTS)
    public static final int
            MESSAGE_ONEWAY_INITIATE_CROSS_DEVICE_AUTHENTICATION = 0x43494441; // +IDA

    /**
     * Message header assigned to computer control cross-device payloads.
     */
    @Hide
    @RequiresPermission(USE_COMPANION_TRANSPORTS)
    public static final int
            MESSAGE_ONEWAY_COMPUTER_CONTROL_CROSS_DEVICE_PAYLOAD = 0x43434350; // +CCP

    /**
     * Message header assigned to the telecom context sync metadata.
     */
    @Hide
    @RequiresPermission(USE_COMPANION_TRANSPORTS)
    public static final int MESSAGE_REQUEST_CONTEXT_SYNC = 0x63678883; // ?CXS

    /**
     * Message header assigned to task continuity messages.
     */
    @Hide
    @RequiresPermission(USE_COMPANION_TRANSPORTS)
    public static final int MESSAGE_ONEWAY_TASK_CONTINUITY = 0x43678884; // +TSK

    /**
     * Message channel assigned to Cross-Device Trust OOB Ranging bytes.
     * This message handle expects to be used for high frequency OOB ranging negotiation messages.
     */
    @Hide
    @RequiresPermission(USE_COMPANION_TRANSPORTS)
    public static final int MESSAGE_ONEWAY_CROSS_DEVICE_TRUST_OOB_RANGING = 0x43544F52; // +TOR

    /**
     * Message channel assigned to Cross-Device Trust payloads.
     */
    @Hide
    @RequiresPermission(USE_COMPANION_TRANSPORTS)
    public static final int MESSAGE_ONEWAY_CROSS_DEVICE_TRUST = 0x43678886; // +CDT

    /**
     * Message header assigned to the permission restore request.
     */
    @Hide
    @RequiresPermission(USE_COMPANION_TRANSPORTS)
    public static final int MESSAGE_REQUEST_PERMISSION_RESTORE = 0x63826983; // ?RES

    /**
     * Message header assigned to local metadata update broadcast message.
     * CDM will automatically broadcast the metadata update to paired devices. This symbol serves
     * as a reference to prevent message type conflicts and should not be used by external services.
     */
    @Hide
    @RequiresPermission(USE_COMPANION_TRANSPORTS)
    public static final int MESSAGE_REQUEST_METADATA_UPDATE = 0x63776885; // ?MDU

    /**
     * Message header assigned to the trusted devices verification request.
     */
    @Hide
    public static final int MESSAGE_REQUEST_TRUSTED_DEVICE = 0x63846886; // ?TDV

    /**
     * Message header assigned to the one-way message sent from the wearable device.
     */
    @Hide
    @RequiresPermission(USE_COMPANION_TRANSPORTS)
    public static final int MESSAGE_ONEWAY_FROM_WEARABLE = 0x43708287; // +FRW

    /**
     * Message header assigned to the one-way message sent to the wearable device.
     */
    @Hide
    @RequiresPermission(USE_COMPANION_TRANSPORTS)
    public static final int MESSAGE_ONEWAY_TO_WEARABLE = 0x43847987; // +TOW

    /**
     * Message header assigned to the one-way message sent to the CrossDeviceSync system app.
     */
    @Hide
    @RequiresPermission(USE_COMPANION_TRANSPORTS)
    public static final int MESSAGE_ONEWAY_CROSS_DEVICE_SYNC = 0x43676883; // +CDS

    /**
     * Message header assigned to the trust pairing request.
     */
    @Hide
    @RequiresPermission(USE_COMPANION_TRANSPORTS)
    public static final int MESSAGE_REQUEST_TRUST_PAIRING = 0x63847282; // ?TRP

    /**
     * Message header assigned to the trust resumption request.
     */
    @Hide
    @RequiresPermission(USE_COMPANION_TRANSPORTS)
    public static final int MESSAGE_REQUEST_TRUST_RESUMPTION = 0x63848283; // ?TRS

    /** Attestation level not set. */
    @Hide
    @RequiresPermission(USE_COMPANION_TRANSPORTS)
    public static final int ATTESTATION_LEVEL_NOT_SET = 0;

    /**
     * Weak attestations are software-based and are not bound to a device nor an application. Due to
     * the high risk of extraction, It should always be used together with other forms of
     * authentication.
     */
    @Hide
    @RequiresPermission(USE_COMPANION_TRANSPORTS)
    public static final int ATTESTATION_LEVEL_WEAK = 10;

    /**
     * Strong attestations are hardware-backed and bound to the hardware. There is no known way to
     * spoof the attestation without compromising a device hardware-backed key.
     */
    @Hide
    @RequiresPermission(USE_COMPANION_TRANSPORTS)
    public static final int ATTESTATION_LEVEL_STRONG = 30;

    @Hide
    @IntDef(
            prefix = {"ATTESTATION_LEVEL_"},
            value = {ATTESTATION_LEVEL_NOT_SET, ATTESTATION_LEVEL_WEAK, ATTESTATION_LEVEL_STRONG})
    @Retention(RetentionPolicy.SOURCE)
    public @interface AttestationLevel {}

    @Hide
    @IntDef(prefix = {"PROTOCOL_"}, value = {
            PROTOCOL_ANY,
            PROTOCOL_BT,
            PROTOCOL_BLE,
            PROTOCOL_SELF_MANAGED_APPEARED,
            PROTOCOL_SELF_MANAGED_NEARBY,
    })
    @Retention(RetentionPolicy.SOURCE)
    public @interface PresenceProtocol {}

    /**
     * Checks presence across any supported protocol.
     *
     * <p>A device is considered present under this protocol if it is actively connected via
     * Classic Bluetooth ({@link #PROTOCOL_BT}), in range via Bluetooth Low Energy
     * ({@link #PROTOCOL_BLE}), reported as appeared or nearby by a self-managed companion app
     * ({@link #PROTOCOL_SELF_MANAGED_APPEARED} or {@link #PROTOCOL_SELF_MANAGED_NEARBY}),
     * or simulated as present for testing purposes.
     *
     * @see #startObservingDevicePresence(ObservingDevicePresenceRequest)
     * @see #notifyDevicePresence(int, DevicePresenceEvent)
     * @see #isDevicePresent(int, int)
     */
    @Hide
    public static final int PROTOCOL_ANY = 0;

    /**
     * Checks presence via Classic Bluetooth (BR/EDR) connection.
     *
     * <p>A device is considered present under this protocol if the companion device has an
     * active Bluetooth ACL connection with the local device and has established an association.
     *
     * @see DevicePresenceEvent#EVENT_BT_CONNECTED
     * @see #startObservingDevicePresence(ObservingDevicePresenceRequest)
     * @see #isDevicePresent(int, int)
     */
    @Hide
    public static final int PROTOCOL_BT = 1;

    /**
     * Checks presence via Bluetooth Low Energy (BLE) scanning.
     *
     * <p>A device is considered present under this protocol if the companion device has been
     * discovered via BLE advertisement scans and is currently within range.
     *
     * @see DevicePresenceEvent#EVENT_BLE_APPEARED
     * @see #startObservingDevicePresence(ObservingDevicePresenceRequest)
     * @see #isDevicePresent(int, int)
     */
    @Hide
    public static final int PROTOCOL_BLE = 2;

    /**
     * Checks presence for self-managed companion devices that have reported "appeared".
     *
     * <p>A self-managed companion application manages its own device connectivity and explicitly
     * reports presence events
     * via {@link #notifyDevicePresence(int, DevicePresenceEvent)}. A device is considered present
     * under this protocol when the application has reported
     * {@link DevicePresenceEvent#EVENT_SELF_MANAGED_APPEARED}.
     */
    @Hide
    public static final int PROTOCOL_SELF_MANAGED_APPEARED = 3;

    /**
     * Checks presence for self-managed companion devices that have reported "nearby".
     *
     * <p>A self-managed companion application can report proximity status independently from
     * active connection state via {@link #notifyDevicePresence(int, DevicePresenceEvent)}. A device
     * is considered present under this protocol when the application has reported
     * {@link DevicePresenceEvent#EVENT_SELF_MANAGED_NEARBY}.
     */
    @Hide
    public static final int PROTOCOL_SELF_MANAGED_NEARBY = 4;

    /**
     * Return the minimum attestation level required for the given message type.
     *
     * @param messageType the message type
     * @return the minimum {@link AttestationLevel} required
     */
    @Hide
    @AttestationLevel
    public static int getMinAttestationLevel(@MessageType int messageType) {
        return switch (messageType) {
            case MESSAGE_ONEWAY_TASK_CONTINUITY -> ATTESTATION_LEVEL_WEAK;
            default -> ATTESTATION_LEVEL_STRONG;
        };
    }

    /**
     * Callback for applications to receive updates about and the outcome of
     * {@link AssociationRequest} issued via {@code associate()} call.
     *
     * <p>
     * The {@link Callback#onAssociationPending(IntentSender)} is invoked after the
     * {@link AssociationRequest} has been checked by the Companion Device Manager Service and is
     * pending user's approval.
     *
     * The {@link IntentSender} received as an argument to
     * {@link Callback#onAssociationPending(IntentSender)} "encapsulates" an {@link Activity}
     * that has UI for the user to:
     * <ul>
     * <li>
     * choose the device to associate the application with (if multiple eligible devices are
     * available)
     * </li>
     * <li>confirm the association</li>
     * <li>
     * approve the privileges the application will be granted if the association is to be created
     * </li>
     * </ul>
     *
     * If the Companion Device Manager Service needs to scan for the devices, the {@link Activity}
     * will also display the status and the progress of the scan.
     *
     * Note that Companion Device Manager Service will only start the scanning after the
     * {@link Activity} was launched and became visible.
     *
     * Applications are expected to launch the UI using the received {@link IntentSender} via
     * {@link Activity#startIntentSenderForResult(IntentSender, int, Intent, int, int, int)}.
     * </p>
     *
     * <p>
     * Upon receiving user's confirmation Companion Device Manager Service will create an
     * association and will send an {@link AssociationInfo} object that represents the created
     * association back to the application both via
     * {@link Callback#onAssociationCreated(AssociationInfo)} and
     * via {@link Activity#setResult(int, Intent)}.
     * In the latter the {@code resultCode} will be set to {@link Activity#RESULT_OK} and the
     * {@code data} {@link Intent} will contain {@link AssociationInfo} extra named
     * {@link #EXTRA_ASSOCIATION}.
     * <pre>
     * <code>
     *   if (resultCode == Activity.RESULT_OK) {
     *     AssociationInfo associationInfo = data.getParcelableExtra(EXTRA_ASSOCIATION);
     *   }
     * </code>
     * </pre>
     * </p>
     *
     * <p>
     *  If the Companion Device Manager Service is not able to create an association, it will
     *  invoke {@link Callback#onFailure(CharSequence)}.
     *
     *  If this happened after the application has launched the UI (eg. the user chose to reject
     *  the association), the outcome will also be delivered to the applications via
     *  {@link Activity#setResult(int)} with the {@link Activity#RESULT_CANCELED}
     *  {@code resultCode}.
     * </p>
     *
     * <p>
     * Note that in some cases the Companion Device Manager Service may not need to collect
     * user's approval for creating an association. In such cases, this method will not be
     * invoked, and {@link #onAssociationCreated(AssociationInfo)} may be invoked right away.
     * </p>
     *
     * @see #associate(AssociationRequest, Executor, Callback)
     * @see #associate(AssociationRequest, Callback, Handler)
     * @see #EXTRA_ASSOCIATION
     */
    public abstract static class Callback {
        /**
         * @deprecated method was renamed to onAssociationPending() to provide better clarity; both
         * methods are functionally equivalent and only one needs to be overridden.
         *
         * @see #onAssociationPending(IntentSender)
         */
        @Deprecated
        public void onDeviceFound(@NonNull IntentSender intentSender) {}

        /**
         * Invoked when the association needs to approved by the user.
         *
         * Applications should launch the {@link Activity} "encapsulated" in {@code intentSender}
         * {@link IntentSender} object by calling
         * {@link Activity#startIntentSenderForResult(IntentSender, int, Intent, int, int, int)}.
         *
         * @param intentSender an {@link IntentSender} which applications should use to launch
         *                     the UI for the user to confirm the association.
         */
        public void onAssociationPending(@NonNull IntentSender intentSender) {
            onDeviceFound(intentSender);
        }

        /**
         * Invoked when the association is created.
         *
         * @param associationInfo contains details of the newly-established association.
         */
        public void onAssociationCreated(@NonNull AssociationInfo associationInfo) {}

        /**
         * Invoked if the association could not be created.
         *
         * @param error error message.
         */
        public abstract void onFailure(@Nullable CharSequence error);

        /**
         * Invoked if the association could not be created.
         *
         * Please note that both {@link #onFailure(CharSequence error)} and this
         * API will be called if the association could not be created.
         *
         * @param errorCode indicate the particular error code why the association
         *                  could not be created.
         * @param error error message.
         */
        public void onFailure(@ResultCode int errorCode, @Nullable CharSequence error) {}
    }

    /**
     * Callback for applications to receive updates about and the outcome of
     * {@link #requestDeviceTrustPairing}
     */
    @FlaggedApi(Flags.FLAG_TRUST_PAIRING)
    public abstract static class TrustPairingCallback {

        /**
         * Invoked when a trust pairing confirmation is required. This can happen when the
         * pairing was initiated by the local device.
         * The application is expected to launch the provided {@code intentSender} to
         * display the user confirmation dialog.
         *
         * @param intentSender an {@link IntentSender} which applications should use to launch
         *                     the UI for the user to confirm the trust pairing.
         */
        public abstract void onTrustPairingPending(@NonNull IntentSender intentSender);

        /**
         * Invoked when the trust pairing is canceled by the remote device. The application is
         * expected to launch the provided {@code cancelIntentSender} to cancel the trust
         * pairing.
         *
         * @param associationInfo contains details of the association.
         * @param cancelIntentSender an {@link IntentSender} which applications should launch
         *                           in order to cancel the trust pairing dialog.
         */
        public abstract void onTrustPairingCanceledFromRemote(
                @NonNull AssociationInfo associationInfo, @NonNull IntentSender cancelIntentSender);

        /**
         * Invoked when the device is trusted.
         *
         * @param associationInfo contains details of the newly-trusted association.
         */
        public abstract void onDeviceTrusted(@NonNull AssociationInfo associationInfo);

        /**
         * Invoked if the trust pairing could not be created or explicitly failed.
         *
         * @param errorCode One of:
         *                  <ul>
         *                  <li>{@link CompanionDeviceManager#ERROR_TRUST_UNKNOWN}
         *                  <li>{@link CompanionDeviceManager#ERROR_TRUST_PAIRING_TRANSPORT_NOT_ATTACHED}
         *                  <li>{@link CompanionDeviceManager#ERROR_TRUST_PAIRING_CANCELED}
         *                  <li>{@link CompanionDeviceManager#ERROR_TRUST_PAIRING_FAILED_TO_CREATE_PAIRING_DIALOG}
         *                  <li>{@link CompanionDeviceManager#ERROR_TRUST_PAIRING_PIN_CODE_NOT_MATCHING}
         *                  <li>{@link CompanionDeviceManager#ERROR_TRUST_PAIRING_ASSOCIATION_DOES_NOT_EXIST}
         *                  <li>{@link CompanionDeviceManager#ERROR_TRUST_OUT_OF_BAND_PAIRING_FAILED}
         *                  </ul>
         */
        public abstract void onFailure(@TrustErrorCode int errorCode);
    }


    private final ICompanionDeviceManager mService;
    private final Context mContext;

    @GuardedBy("mListeners")
    private final ArrayList<OnAssociationsChangedListenerProxy> mListeners = new ArrayList<>();

    @GuardedBy("mTransportsChangedListeners")
    private final ArrayList<OnTransportsChangedListenerProxy> mTransportsChangedListeners =
            new ArrayList<>();

    /** Association ID -> List of listeners */
    @GuardedBy("mTransportEventListeners")
    private final SparseArray<List<OnTransportEventListenerProxy>> mTransportEventListeners =
            new SparseArray<>();

    @GuardedBy("mMessageReceivedListeners")
    private final SparseArray<Set<OnMessageReceivedListenerProxy>> mMessageReceivedListeners =
            new SparseArray<>();

    @GuardedBy("mTransports")
    private final SparseArray<Transport> mTransports = new SparseArray<>();

    @Hide
    public CompanionDeviceManager(
            @Nullable ICompanionDeviceManager service, @NonNull Context context) {
        mService = service;
        mContext = context;
    }

    /**
     * Request to associate this app with a companion device.
     *
     * <p>Note that before creating establishing association the system may need to show UI to
     * collect user confirmation.</p>
     *
     * <p>If the app needs to be excluded from battery optimizations (run in the background)
     * or to have unrestricted data access (use data in the background) it should declare use of
     * {@link android.Manifest.permission#REQUEST_COMPANION_RUN_IN_BACKGROUND} and
     * {@link android.Manifest.permission#REQUEST_COMPANION_USE_DATA_IN_BACKGROUND} in its
     * AndroidManifest.xml respectively.
     * Note that these special capabilities have a negative effect on the device's battery and
     * user's data usage, therefore you should request them when absolutely necessary.</p>
     *
     * <p>Application can use {@link #getMyAssociations()} for retrieving the list of currently
     * {@link AssociationInfo} objects, that represent their existing associations.
     * Applications can also use {@link #disassociate(int)} to remove an association, and are
     * recommended to do when an association is no longer relevant to avoid unnecessary battery
     * and/or data drain resulting from special privileges that the association provides</p>
     *
     * <p>If this API is used to associate with a Bluetooth device, initiating Bluetooth bonding
     * (e.g. via {@link BluetoothDevice#createBond()}) within 10 minutes of the association being
     * approved allows the device to skip the Bluetooth pairing confirmation dialog (if its
     * pairing variant is {@link BluetoothDevice#PAIRING_VARIANT_CONSENT}).</p>
     *
     * <p>Calling this API requires a uses-feature
     * {@link PackageManager#FEATURE_COMPANION_DEVICE_SETUP} declaration in the manifest</p>
     **
     * @param request A request object that describes details of the request.
     * @param callback The callback used to notify application when the association is created.
     * @param handler The handler which will be used to invoke the callback.
     *
     * @see AssociationRequest.Builder
     * @see #getMyAssociations()
     * @see #disassociate(int)
     * @see #associate(AssociationRequest, Executor, Callback)
     * @see BluetoothDevice#createBond()
     */
    @UserHandleAware
    @RequiresPermission(anyOf = {
            REQUEST_COMPANION_PROFILE_WATCH,
            REQUEST_COMPANION_PROFILE_COMPUTER,
            REQUEST_COMPANION_PROFILE_APP_STREAMING,
            REQUEST_COMPANION_PROFILE_AUTOMOTIVE_PROJECTION,
            }, conditional = true)
    public void associate(
            @NonNull AssociationRequest request,
            @NonNull Callback callback,
            @Nullable Handler handler) {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return;
        }

        Objects.requireNonNull(request, "Request cannot be null");
        Objects.requireNonNull(callback, "Callback cannot be null");
        handler = Handler.mainIfNull(handler);

        if (Flags.associationDeviceIcon()) {
            final Icon deviceIcon = request.getDeviceIcon();
            if (deviceIcon != null) {
                request.setDeviceIcon(scaleIcon(deviceIcon, mContext));
            }
        }

        try {
            mService.associate(request, new AssociationRequestCallbackProxy(handler, callback),
                    mContext.getOpPackageName(), mContext.getUserId());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Request to associate this app with a companion device.
     *
     * <p>Note that before creating establishing association the system may need to show UI to
     * collect user confirmation.</p>
     *
     * <p>If the app needs to be excluded from battery optimizations (run in the background)
     * or to have unrestricted data access (use data in the background) it should declare use of
     * {@link android.Manifest.permission#REQUEST_COMPANION_RUN_IN_BACKGROUND} and
     * {@link android.Manifest.permission#REQUEST_COMPANION_USE_DATA_IN_BACKGROUND} in its
     * AndroidManifest.xml respectively.
     * Note that these special capabilities have a negative effect on the device's battery and
     * user's data usage, therefore you should request them when absolutely necessary.</p>
     *
     * <p>Application can use {@link #getMyAssociations()} for retrieving the list of currently
     * {@link AssociationInfo} objects, that represent their existing associations.
     * Applications can also use {@link #disassociate(int)} to remove an association, and are
     * recommended to do when an association is no longer relevant to avoid unnecessary battery
     * and/or data drain resulting from special privileges that the association provides</p>
     *
     * <p>Note that if you use this api to associate with a Bluetooth device, please make sure
     * to cancel your own Bluetooth discovery before calling this api, otherwise the callback
     * may fail to return the desired device.</p>
     *
     * <p>If this API is used to associate with a Bluetooth device, initiating Bluetooth bonding
     * (e.g. via {@link BluetoothDevice#createBond()}) within 10 minutes of the association being
     * approved allows the device to skip the Bluetooth pairing confirmation dialog (if its
     * pairing variant is {@link BluetoothDevice#PAIRING_VARIANT_CONSENT}).</p>
     *
     * <p>Calling this API requires a uses-feature
     * {@link PackageManager#FEATURE_COMPANION_DEVICE_SETUP} declaration in the manifest</p>
     **
     * @param request A request object that describes details of the request.
     * @param executor The executor which will be used to invoke the callback.
     * @param callback The callback used to notify application when the association is created.
     *
     * @see AssociationRequest.Builder
     * @see #getMyAssociations()
     * @see #disassociate(int)
     * @see BluetoothAdapter#cancelDiscovery()
     * @see BluetoothDevice#createBond()
     */
    @UserHandleAware
    @RequiresPermission(anyOf = {
            REQUEST_COMPANION_PROFILE_WATCH,
            REQUEST_COMPANION_PROFILE_COMPUTER,
            REQUEST_COMPANION_PROFILE_MEDICAL,
            REQUEST_COMPANION_PROFILE_APP_STREAMING,
            REQUEST_COMPANION_PROFILE_AUTOMOTIVE_PROJECTION
            }, conditional = true)
    public void associate(
            @NonNull AssociationRequest request,
            @NonNull Executor executor,
            @NonNull Callback callback) {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return;
        }

        Objects.requireNonNull(request, "Request cannot be null");
        Objects.requireNonNull(executor, "Executor cannot be null");
        Objects.requireNonNull(callback, "Callback cannot be null");

        if (Flags.associationDeviceIcon()) {
            final Icon deviceIcon = request.getDeviceIcon();
            if (deviceIcon != null) {
                request.setDeviceIcon(scaleIcon(deviceIcon, mContext));
            }
        }

        try {
            mService.associate(request, new AssociationRequestCallbackProxy(executor, callback),
                    mContext.getOpPackageName(), mContext.getUserId());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Cancel the current association activity.
     *
     * <p>The app should launch the returned {@code intentSender} by calling
     * {@link Activity#startIntentSenderForResult(IntentSender, int, Intent, int, int, int)} to
     * cancel the current association activity</p>
     *
     * <p>Calling this API requires a uses-feature
     * {@link PackageManager#FEATURE_COMPANION_DEVICE_SETUP} declaration in the manifest</p>
     *
     * @return An {@link IntentSender} that the app should use to launch in order to cancel the
     * current association activity
     */
    @UserHandleAware
    @Nullable
    public IntentSender buildAssociationCancellationIntent() {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return null;
        }

        try {
            PendingIntent pendingIntent = mService.buildAssociationCancellationIntent(
                    mContext.getOpPackageName(), mContext.getUserId());
            return pendingIntent.getIntentSender();
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * <p>Enable system data sync for an associated device.</p>
     * {@if (flag(Flags.FLAG_ENABLE_DATA_SYNC)) {
     * <p>For Android versions prior to {@link android.os.Build.VERSION_CODES#CINNAMON_BUN},
     * only the following flags are supported:
     * <ul>
     *   <li>{@link #FLAG_CALL_METADATA}</li>
     * </ul>
     * </p>
     *
     * <p>Android versions above {@link android.os.Build.VERSION_CODES#CINNAMON_BUN} supports
     * the following additional flags, each of which has its own default toggle state and
     * may require specific permissions:
     * <ul>
     *   <li>{@link #FLAG_TASK_CONTINUITY}</li>
     *   <li>{@link #FLAG_UNIVERSAL_MODES}</li>
     *   <li>{@link #FLAG_UNIVERSAL_CLIPBOARD}</li>
     *   <li>{@link #FLAG_AIRPLANE_MODE}</li>
     * </ul>
     * </p>}
     * }
     *
     * <p>Calling this API requires a uses-feature
     * {@link PackageManager#FEATURE_COMPANION_DEVICE_SETUP} declaration in the manifest</p>
     *
     * @param associationId id of the device association.
     * @param flags system data types to be enabled.
     */
    public void enableSystemDataSyncForTypes(int associationId,
            @RequiresPermission @DataSyncTypes int flags) {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return;
        }

        try {
            mService.enableSystemDataSync(associationId, flags);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * <p>Disable system data sync for an associated device.</p>
     * {@if (flag(Flags.FLAG_ENABLE_DATA_SYNC)) {
     * <p>For Android versions prior to {@link android.os.Build.VERSION_CODES#CINNAMON_BUN},
     * only the following flags are supported:
     * <ul>
     *   <li>{@link #FLAG_CALL_METADATA}</li>
     * </ul>
     * </p>
     *
     * <p>Android versions above {@link android.os.Build.VERSION_CODES#CINNAMON_BUN} supports
     * the following additional flags, each of which has its own default toggle state and
     * may require specific permissions:
     * <ul>
     *   <li>{@link #FLAG_TASK_CONTINUITY}</li>
     *   <li>{@link #FLAG_UNIVERSAL_MODES}</li>
     *   <li>{@link #FLAG_UNIVERSAL_CLIPBOARD}</li>
     *   <li>{@link #FLAG_AIRPLANE_MODE}</li>
     * </ul>
     * </p>}
     * }
     *
     * <p>Calling this API requires a uses-feature
     * {@link PackageManager#FEATURE_COMPANION_DEVICE_SETUP} declaration in the manifest</p>
     *
     * @param associationId id of the device association.
     * @param flags system data types to be disabled.
     */
    public void disableSystemDataSyncForTypes(int associationId,
            @RequiresPermission @DataSyncTypes int flags) {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return;
        }

        try {
            mService.disableSystemDataSync(associationId, flags);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    @Hide
    public void enablePermissionsSync(int associationId) {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return;
        }

        try {
            mService.enablePermissionsSync(associationId);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    @Hide
    public void disablePermissionsSync(int associationId) {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return;
        }

        try {
            mService.disablePermissionsSync(associationId);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    @Hide
    public PermissionSyncRequest getPermissionSyncRequest(int associationId) {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return null;
        }

        try {
            return mService.getPermissionSyncRequest(associationId);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * <p>Calling this API requires a uses-feature
     * {@link PackageManager#FEATURE_COMPANION_DEVICE_SETUP} declaration in the manifest</p>
     *
     * @return a list of MAC addresses of devices that have been previously associated with the
     * current app are managed by CompanionDeviceManager (ie. does not include devices managed by
     * application itself even if they have a MAC address).
     *
     * @deprecated use {@link #getMyAssociations()}
     */
    @Deprecated
    @UserHandleAware
    @NonNull
    public List<String> getAssociations() {
        return CollectionUtils.mapNotNull(getMyAssociations(),
                a -> a.isSelfManaged() ? null : a.getDeviceMacAddressAsString());
    }

    /**
     * <p>Calling this API requires a uses-feature
     * {@link PackageManager#FEATURE_COMPANION_DEVICE_SETUP} declaration in the manifest</p>
     *
     * @return a list of associations that have been previously associated with the current app.
     */
    @UserHandleAware
    @NonNull
    public List<AssociationInfo> getMyAssociations() {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return Collections.emptyList();
        }

        try {
            return mService.getAssociations(mContext.getOpPackageName(), mContext.getUserId());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Remove the association between this app and the device with the given mac address.
     *
     * <p>Any privileges provided via being associated with a given device will be revoked</p>
     *
     * <p>Consider doing so when the
     * association is no longer relevant to avoid unnecessary battery and/or data drain resulting
     * from special privileges that the association provides</p>
     *
     * <p>Calling this API requires a uses-feature
     * {@link PackageManager#FEATURE_COMPANION_DEVICE_SETUP} declaration in the manifest</p>
     *
     * @param deviceMacAddress the MAC address of device to disassociate from this app. Device
     * address is case-sensitive in API level &lt; 33.
     *
     * @deprecated use {@link #disassociate(int)}
     */
    @UserHandleAware
    @Deprecated
    public void disassociate(@NonNull String deviceMacAddress) {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return;
        }

        try {
            mService.legacyDisassociate(deviceMacAddress, mContext.getOpPackageName(),
                    mContext.getUserId());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Remove an association.
     *
     * <p>Any privileges provided via being associated with a given device will be revoked</p>
     *
     * <p>Calling this API requires a uses-feature
     * {@link PackageManager#FEATURE_COMPANION_DEVICE_SETUP} declaration in the manifest</p>
     *
     * @param associationId id of the association to be removed.
     *
     * @see #associate(AssociationRequest, Executor, Callback)
     * @see AssociationInfo#getId()
     */
    @UserHandleAware
    public void disassociate(int associationId) {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return;
        }

        try {
            mService.disassociate(associationId);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Request notification access for the given component.
     *
     * The given component must follow the protocol specified in {@link NotificationListenerService}
     *
     * Only components from the same {@link ComponentName#getPackageName package} as the calling app
     * are allowed.
     *
     * Your app must have an association with a device before calling this API.
     *
     * Side-loaded apps must allow restricted settings before requesting notification access.
     *
     * <p>Calling this API requires a uses-feature
     * {@link PackageManager#FEATURE_COMPANION_DEVICE_SETUP} declaration in the manifest</p>
     */
    @UserHandleAware
    public void requestNotificationAccess(ComponentName component) {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return;
        }

        try {
            PendingIntent pendingIntent = mService.requestNotificationAccess(
                    component, mContext.getUserId());

            if (pendingIntent == null) {
                return;
            }
            IntentSender intentSender = pendingIntent.getIntentSender();

            mContext.startIntentSender(intentSender, null, 0, 0, 0,
                    ActivityOptions.makeBasic().setPendingIntentBackgroundActivityStartMode(
                            ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED).toBundle());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        } catch (IntentSender.SendIntentException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * Check whether the given component can access the notifications via a
     * {@link NotificationListenerService}
     *
     * Your app must have an association with a device before calling this API
     *
     * <p>Calling this API requires a uses-feature
     * {@link PackageManager#FEATURE_COMPANION_DEVICE_SETUP} declaration in the manifest</p>
     *
     * @param component the name of the component
     * @return whether the given component has the notification listener permission
     *
     * @deprecated Use
     * {@link NotificationManager#isNotificationListenerAccessGranted(ComponentName)} instead.
     */
    @Deprecated
    public boolean hasNotificationAccess(ComponentName component) {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return false;
        }

        try {
            return mService.hasNotificationAccess(component);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Check if a given package was {@link #associate associated} with a device with given
     * Wi-Fi MAC address for a given user.
     *
     * <p>This is a system API protected by the
     * {@link android.Manifest.permission#MANAGE_COMPANION_DEVICES} permission, that’s currently
     * called by the Android Wi-Fi stack to determine whether user consent is required to connect
     * to a Wi-Fi network. Devices that have been pre-registered as companion devices will not
     * require user consent to connect.</p>
     *
     * <p>Note if the caller has the
     * {@link android.Manifest.permission#COMPANION_APPROVE_WIFI_CONNECTIONS} permission, this
     * method will return true by default.</p>
     *
     * @param packageName the name of the package that has the association with the companion device
     * @param macAddress the Wi-Fi MAC address or BSSID of the companion device to check for
     * @param user the user handle that currently hosts the package being queried for a companion
     *             device association
     * @return whether a corresponding association record exists
     */
    @SystemApi
    @RequiresPermission(android.Manifest.permission.MANAGE_COMPANION_DEVICES)
    public boolean isDeviceAssociatedForWifiConnection(
            @NonNull String packageName,
            @NonNull MacAddress macAddress,
            @NonNull UserHandle user) {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return false;
        }

        Objects.requireNonNull(packageName, "package name cannot be null");
        Objects.requireNonNull(macAddress, "mac address cannot be null");
        Objects.requireNonNull(user, "user cannot be null");
        try {
            return mService.isDeviceAssociatedForWifiConnection(
                    packageName, macAddress.toString(), user.getIdentifier());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Gets all package-device {@link AssociationInfo}s for the current user.
     *
     * @return the associations list
     * @see #addOnAssociationsChangedListener(Executor, OnAssociationsChangedListener)
     * @see #removeOnAssociationsChangedListener(OnAssociationsChangedListener)
     */
    @SystemApi
    @UserHandleAware
    @RequiresPermission(android.Manifest.permission.MANAGE_COMPANION_DEVICES)
    @NonNull
    public List<AssociationInfo> getAllAssociations() {
        return getAllAssociations(mContext.getUserId());
    }

    /**
     * Per-user version of {@link #getAllAssociations()}.
     */
    @Hide
    @RequiresPermission(android.Manifest.permission.MANAGE_COMPANION_DEVICES)
    @NonNull
    public List<AssociationInfo> getAllAssociations(@UserIdInt int userId) {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return Collections.emptyList();
        }

        try {
            return mService.getAllAssociationsForUser(userId);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Gets all trusted {@link AssociationInfo}s.
     *
     * Trusted associations are those that are allowed to use Private Compute Core (PCC) messaging.
     * Associations can be trusted as user-owned devices after they have connected via the system
     * data transport and verified the connection via the trusted-device handshake.
     *
     * @return the associations list
     * @see #addOnAssociationsChangedListener(Executor, OnAssociationsChangedListener)
     * @see #removeOnAssociationsChangedListener(OnAssociationsChangedListener)
     * @see #attachSystemDataTransport(int, InputStream, OutputStream)
     */
    @FlaggedApi(Flags.FLAG_TRUSTED_DEVICES)
    @SystemApi
    @UserHandleAware
    @WorkerThread
    @RequiresPermission(android.Manifest.permission.ACCESS_COMPANION_MESSAGE_PCC)
    @NonNull
    public List<AssociationInfo> getTrustedAssociations() {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return Collections.emptyList();
        }

        try {
            return mService.getTrustedAssociationsForUser(mContext.getUserId());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Listener for any changes to {@link AssociationInfo}.
     */
    @SystemApi
    public interface OnAssociationsChangedListener {
        /**
         * Invoked when a change occurs to any of the associations for the user (including adding
         * new associations and removing existing associations).
         *
         * @param associations all existing associations for the user (after the change).
         */
        void onAssociationsChanged(@NonNull List<AssociationInfo> associations);
    }

    /**
     * Register listener for any changes to {@link AssociationInfo}.
     *
     * @see #getAllAssociations()
     */
    @SystemApi
    @UserHandleAware
    @RequiresPermission(android.Manifest.permission.MANAGE_COMPANION_DEVICES)
    public void addOnAssociationsChangedListener(
            @NonNull Executor executor, @NonNull OnAssociationsChangedListener listener) {
        addOnAssociationsChangedListener(executor, listener, mContext.getUserId());
    }

    /**
     * Per-user version of
     * {@link #addOnAssociationsChangedListener(Executor, OnAssociationsChangedListener)}.
     */
    @Hide
    @RequiresPermission(android.Manifest.permission.MANAGE_COMPANION_DEVICES)
    public void addOnAssociationsChangedListener(
            @NonNull Executor executor, @NonNull OnAssociationsChangedListener listener,
            @UserIdInt int userId) {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return;
        }

        synchronized (mListeners) {
            final OnAssociationsChangedListenerProxy proxy = new OnAssociationsChangedListenerProxy(
                    executor, listener);
            try {
                mService.addOnAssociationsChangedListener(proxy, userId);
            } catch (RemoteException e) {
                throw e.rethrowFromSystemServer();
            }
            mListeners.add(proxy);
        }
    }

    /**
     * Unregister listener for any changes to {@link AssociationInfo}.
     *
     * @see #getAllAssociations()
     */
    @SystemApi
    @UserHandleAware
    @RequiresPermission(android.Manifest.permission.MANAGE_COMPANION_DEVICES)
    public void removeOnAssociationsChangedListener(
            @NonNull OnAssociationsChangedListener listener) {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return;
        }

        synchronized (mListeners) {
            final Iterator<OnAssociationsChangedListenerProxy> iterator = mListeners.iterator();
            while (iterator.hasNext()) {
                final OnAssociationsChangedListenerProxy proxy = iterator.next();
                if (proxy.mListener == listener) {
                    try {
                        mService.removeOnAssociationsChangedListener(proxy, mContext.getUserId());
                    } catch (RemoteException e) {
                        throw e.rethrowFromSystemServer();
                    }
                    iterator.remove();
                }
            }
        }
    }

    /**
     * Adds a listener for any changes to the list of attached transports.
     * Registered listener will be triggered with a list of existing transports when a transport
     * is detached or a new transport is attached.
     *
     * @param executor The executor which will be used to invoke the listener.
     * @param listener Called when a transport is attached or detached. Contains the updated list of
     *                 associations which have connected transports.
     * @see com.android.server.companion.transport.Transport
     */
    @Hide
    @RequiresPermission(USE_COMPANION_TRANSPORTS)
    public void addOnTransportsChangedListener(
            @NonNull @CallbackExecutor Executor executor,
            @NonNull Consumer<List<AssociationInfo>> listener) {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return;
        }

        synchronized (mTransportsChangedListeners) {
            final OnTransportsChangedListenerProxy proxy = new OnTransportsChangedListenerProxy(
                    executor, listener);
            try {
                mService.addOnTransportsChangedListener(proxy);
            } catch (RemoteException e) {
                throw e.rethrowFromSystemServer();
            }
            mTransportsChangedListeners.add(proxy);
        }
    }

    /**
     * Removes the registered listener for any changes to the list of attached transports.
     *
     * @see com.android.server.companion.transport.Transport
     */
    @Hide
    @RequiresPermission(USE_COMPANION_TRANSPORTS)
    public void removeOnTransportsChangedListener(
            @NonNull Consumer<List<AssociationInfo>> listener) {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return;
        }

        synchronized (mTransportsChangedListeners) {
            final Iterator<OnTransportsChangedListenerProxy> iterator =
                    mTransportsChangedListeners.iterator();
            while (iterator.hasNext()) {
                final OnTransportsChangedListenerProxy proxy = iterator.next();
                if (proxy.mListener == listener) {
                    try {
                        mService.removeOnTransportsChangedListener(proxy);
                    } catch (RemoteException e) {
                        throw e.rethrowFromSystemServer();
                    }
                    iterator.remove();
                }
            }
        }
    }

    /**
     * Returns the list of all associations with transports that are currently attached.
     *
     * @return the list of associations
     */
    @Hide
    @RequiresPermission(USE_COMPANION_TRANSPORTS)
    public List<AssociationInfo> getAllAssociationsWithTransports() {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return Collections.emptyList();
        }

        try {
            return mService.getAllAssociationsWithTransports();
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Sends a message to associated remote devices. The target associations must already have a
     * connected transport.
     *
     * @param messageType message type for the message.
     * @param data message data.
     * @param associationIds association ids (representing the remote devices) to send the
     *                       message to.
     *
     * @see #attachSystemDataTransport(int, InputStream, OutputStream)
     * @see #associate(AssociationRequest, Executor, Callback)
     */
    @FlaggedApi(Flags.FLAG_TRUSTED_DEVICES)
    @SystemApi
    public void sendMessage(@MessageType int messageType, @NonNull byte[] data,
            @NonNull int[] associationIds) {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return;
        }

        try {
            mService.sendMessage(messageType, data, associationIds);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Adds a listener that triggers when messages of given type are received.
     *
     * @param executor The executor which will be used to invoke the listener.
     * @param messageType Message type to be subscribed to.
     * @param listener Called when a message is received. Contains the association ID of the message
     *                 sender and the message payload as a byte array.
     */
    @FlaggedApi(Flags.FLAG_TRUSTED_DEVICES)
    @SystemApi
    public void addOnMessageReceivedListener(
            @NonNull @CallbackExecutor Executor executor, @MessageType int messageType,
            @NonNull BiConsumer<Integer, byte[]> listener) {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return;
        }

        synchronized (mMessageReceivedListeners) {
            final OnMessageReceivedListenerProxy proxy = new OnMessageReceivedListenerProxy(
                    executor, listener);
            try {
                mService.addOnMessageReceivedListener(messageType, proxy);
            } catch (RemoteException e) {
                throw e.rethrowFromSystemServer();
            }

            if (!mMessageReceivedListeners.contains(messageType)) {
                mMessageReceivedListeners.put(messageType, new HashSet<>());
            }
            mMessageReceivedListeners.get(messageType).add(proxy);
        }
    }

    /**
     * Removes the registered listener for received messages of given type.
     */
    @FlaggedApi(Flags.FLAG_TRUSTED_DEVICES)
    @SystemApi
    public void removeOnMessageReceivedListener(int messageType,
            @NonNull BiConsumer<Integer, byte[]> listener) {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return;
        }

        synchronized (mMessageReceivedListeners) {
            if (!mMessageReceivedListeners.contains(messageType)) {
                Log.w(TAG, "Can't remove OnMessageReceivedListener. messageType " + messageType
                        + " is not being listened.");
                return;
            }

            final Iterator<OnMessageReceivedListenerProxy> iterator =
                    mMessageReceivedListeners.get(messageType).iterator();
            while (iterator.hasNext()) {
                final OnMessageReceivedListenerProxy proxy = iterator.next();
                if (proxy.mListener == listener) {
                    try {
                        mService.removeOnMessageReceivedListener(messageType, proxy);
                    } catch (RemoteException e) {
                        throw e.rethrowFromSystemServer();
                    }
                    iterator.remove();
                }
            }
        }
    }

    /**
     * Adds a listener for an event reported by attached transport.
     *
     * @param executor The executor which will be used to invoke the listener.
     * @param listener Called when a transport reports an event.
     * @see com.android.server.companion.transport.Transport
     */
    @Hide
    @RequiresPermission(USE_COMPANION_TRANSPORTS)
    public void addOnTransportEventListener(
            @NonNull @CallbackExecutor Executor executor,
            int associationId,
            @NonNull Consumer<Integer> listener) {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return;
        }

        synchronized (mTransportsChangedListeners) {
            final OnTransportEventListenerProxy proxy = new OnTransportEventListenerProxy(
                    executor, listener);
            try {
                mService.addOnTransportEventListener(associationId, proxy);
            } catch (RemoteException e) {
                throw e.rethrowFromSystemServer();
            }
            if (!mTransportEventListeners.contains(associationId)) {
                mTransportEventListeners.put(associationId, new ArrayList<>());
            }
            mTransportEventListeners.get(associationId).add(proxy);
        }
    }

    /**
     * Removes the registered listener for transport events.
     * @see com.android.server.companion.transport.Transport
     */
    @Hide
    @RequiresPermission(USE_COMPANION_TRANSPORTS)
    public void removeOnTransportEventListener(int associationId,
            @NonNull Consumer<Integer> listener) {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return;
        }

        synchronized (mTransportEventListeners) {
            if (!mTransportEventListeners.contains(associationId)) {
                throw new IllegalArgumentException("Association id=[" + associationId
                        + "] doesn't have any registered event listener.");
            }
            final Iterator<OnTransportEventListenerProxy> iterator =
                    mTransportEventListeners.get(associationId).iterator();
            while (iterator.hasNext()) {
                final OnTransportEventListenerProxy proxy = iterator.next();
                if (proxy.mListener == listener) {
                    try {
                        mService.removeOnTransportEventListener(associationId, proxy);
                    } catch (RemoteException e) {
                        throw e.rethrowFromSystemServer();
                    }
                    iterator.remove();
                }
            }
        }
    }

    /**
     * Registers a listener to receive device presence events for specific associations.
     *
     * <p>This method establishes a single listener for a given {@code serviceName}.
     * If a listener is already registered for the same service, it will be replaced.
     *
     * @param associationIds The specific association IDs to listen for.
     * @param serviceName A unique, stable name for the calling service. This name is used to
     *                    identify and manage the listener.
     * @param executor The executor on which to deliver the callback.
     * @param listener The listener that will receive the events.
     */
    @Hide
    @FlaggedApi(Flags.FLAG_ENABLE_DATA_SYNC)
    @RequiresPermission(android.Manifest.permission.USE_COMPANION_TRANSPORTS)
    public void setOnDevicePresenceEventListener(
            @NonNull int[] associationIds,
            @NonNull String serviceName,
            @NonNull @CallbackExecutor Executor executor,
            @NonNull Consumer<DevicePresenceEvent> listener) {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return;
        }
        Objects.requireNonNull(associationIds, "associationIds cannot be null.");
        Objects.requireNonNull(serviceName, "serviceName cannot be null.");
        Objects.requireNonNull(executor, "Executor cannot be null");
        Objects.requireNonNull(listener, "Listener cannot be null");

        if (associationIds.length == 0) {
            throw new IllegalArgumentException("associationIds cannot be empty.");
        }

        final OnDevicePresenceEventListenerProxy proxy =
                new OnDevicePresenceEventListenerProxy(executor, listener);
        try {
            mService.setOnDevicePresenceEventListener(
                    associationIds, serviceName, proxy, mContext.getUserId());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }


    /**
     * Unregisters the listener associated with the given {@code serviceName}.
     *
     * @param serviceName The unique name that was used to {@link #setOnDevicePresenceEventListener(
     *                    int[], String, Executor, Consumer)
     *                    register the listener}.
     */
    @Hide
    @FlaggedApi(Flags.FLAG_ENABLE_DATA_SYNC)
    @RequiresPermission(android.Manifest.permission.USE_COMPANION_TRANSPORTS)
    public void removeOnDevicePresenceEventListener(@NonNull String serviceName) {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return;
        }
        Objects.requireNonNull(serviceName, "serviceName cannot be null");

        try {
            mService.removeOnDevicePresenceEventListener(serviceName, mContext.getUserId());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Registers a listener to receive results for actions requested via
     * {@link #requestAction(ActionRequest, String, int[])}.
     *
     * <p>This method establishes a single listener for a given {@code serviceName}.
     * If a listener is already registered for the same service, it will be replaced.
     *
     * If the caller relies on the {@link android.Manifest.permission#ACCESS_COMPANION_MESSAGE_PCC}
     * permission, the system requires that the targeted association has been verified as a
     * {@link AssociationInfo#isTrusted() trusted device}.
     *
     * @param associationIds The specific association IDs to listen for.
     * @param serviceName A unique, stable name for the calling service. This name is used to
     *                    identify and manage the listener.
     * @param executor The executor on which to deliver the callback.
     * @param listener The listener that will receive the action results.
     */
    @SystemApi
    @FlaggedApi(Flags.FLAG_ENABLE_DATA_SYNC)
    @RequiresPermission(anyOf = {
            android.Manifest.permission.USE_COMPANION_TRANSPORTS,
            android.Manifest.permission.ACCESS_COMPANION_MESSAGE_PCC
    })
    public void setOnActionResultListener(
            @NonNull int[] associationIds,
            @NonNull String serviceName,
            @NonNull @CallbackExecutor Executor executor,
            @NonNull BiConsumer<Integer, ActionResult> listener) {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return;
        }

        Objects.requireNonNull(associationIds, "associationIds cannot be null.");
        Objects.requireNonNull(serviceName, "serviceName cannot be null.");
        Objects.requireNonNull(executor, "Executor cannot be null.");
        Objects.requireNonNull(listener, "Listener cannot be null.");

        if (associationIds.length == 0) {
            throw new IllegalArgumentException("associationIds cannot be empty.");
        }

        final OnActionResultListenerProxy proxy =
                new OnActionResultListenerProxy(executor, listener);
        try {
            mService.setOnActionResultListener(
                    associationIds, serviceName, mContext.getOpPackageName(), proxy);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Unregisters the action result listener associated with the given {@code serviceName}.
     *
     * @param serviceName The unique name that was used to
     *                    {@link #setOnActionResultListener(int[], String, Executor,
     *                    BiConsumer)
     *                    register the listener}.
     * @see #setOnActionResultListener(int[], String, Executor, BiConsumer)
     */
    @SystemApi
    @FlaggedApi(Flags.FLAG_ENABLE_DATA_SYNC)
    @RequiresPermission(anyOf = {
            android.Manifest.permission.USE_COMPANION_TRANSPORTS,
            android.Manifest.permission.ACCESS_COMPANION_MESSAGE_PCC
    })
    public void clearOnActionResultListener(@NonNull String serviceName) {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return;
        }
        Objects.requireNonNull(serviceName, "serviceName cannot be null.");
        try {
            mService.clearOnActionResultListener(serviceName, mContext.getOpPackageName());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Checks whether the bluetooth device represented by the mac address was recently associated
     * with the companion app. This allows these devices to skip the Bluetooth pairing dialog if
     * their pairing variant is {@link BluetoothDevice#PAIRING_VARIANT_CONSENT}.
     *
     * @param packageName the package name of the calling app
     * @param deviceMacAddress the bluetooth device's mac address
     * @param user the user handle that currently hosts the package being queried for a companion
     *             device association
     * @return true if it was recently associated and we can bypass the dialog, false otherwise
     */
    @SystemApi
    @RequiresPermission(android.Manifest.permission.MANAGE_COMPANION_DEVICES)
    public boolean canPairWithoutPrompt(@NonNull String packageName,
            @NonNull String deviceMacAddress, @NonNull UserHandle user) {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return false;
        }

        Objects.requireNonNull(packageName, "package name cannot be null");
        Objects.requireNonNull(deviceMacAddress, "device mac address cannot be null");
        Objects.requireNonNull(user, "user handle cannot be null");
        try {
            return mService.canPairWithoutPrompt(packageName, deviceMacAddress,
                    user.getIdentifier());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Remove bonding between this device and an associated companion device.
     *
     * <p>This is an asynchronous call, it will return immediately. Register for {@link
     * BluetoothDevice#ACTION_BOND_STATE_CHANGED} intents to be notified when the bond removal
     * process completes, and its result.
     *
     * <p>This API should be used to remove a bluetooth bond that was created either
     * by using {@link BluetoothDevice#createBond()} or by a direct user action.
     * The association must already exist with this device before calling this method, but
     * this may be done retroactively to remove a bond that was created outside of the
     * CompanionDeviceManager.
     *
     * @param associationId an already-associated companion device to remove bond from
     * @return false on immediate error, true if bond removal process will begin
     */
    @FlaggedApi(Flags.FLAG_UNPAIR_ASSOCIATED_DEVICE)
    @RequiresPermission(android.Manifest.permission.BLUETOOTH_CONNECT)
    public boolean removeBond(int associationId) {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return false;
        }

        try {
            return mService.removeBond(associationId, mContext.getOpPackageName(),
                    mContext.getUserId());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Register to receive callbacks whenever the associated device comes in and out of range.
     *
     * <p>The provided device must be {@link #associate associated} with the calling app before
     * calling this method.</p>
     *
     * <p>Caller must implement a single {@link CompanionDeviceService} which will be bound to and
     * receive callbacks to {@link CompanionDeviceService#onDeviceAppeared} and
     * {@link CompanionDeviceService#onDeviceDisappeared}.
     * The app doesn't need to remain running in order to receive its callbacks.</p>
     *
     * <p>Calling app must declare uses-permission
     * {@link android.Manifest.permission#REQUEST_OBSERVE_COMPANION_DEVICE_PRESENCE}.</p>
     *
     * <p>Calling app must check for feature presence of
     * {@link PackageManager#FEATURE_COMPANION_DEVICE_SETUP} before calling this API.</p>
     *
     * <p>For Bluetooth LE devices, this is based on scanning for device with the given address.
     * The system will scan for the device when Bluetooth is ON or Bluetooth scanning is ON.</p>
     *
     * <p>For Bluetooth classic devices this is triggered when the device connects/disconnects.
     * WiFi devices are not supported.</p>
     *
     * <p>If a Bluetooth LE device wants to use a rotating mac address, it is recommended to use
     * Resolvable Private Address, and ensure the device is bonded to the phone so that android OS
     * is able to resolve the address.</p>
     *
     * @param deviceAddress a previously-associated companion device's address
     *
     * @throws DeviceNotAssociatedException if the given device was not previously associated
     * with this app.
     *
     * @deprecated use {@link #startObservingDevicePresence(ObservingDevicePresenceRequest)}
     * instead.
     */
    @Deprecated
    @RequiresPermission(android.Manifest.permission.REQUEST_OBSERVE_COMPANION_DEVICE_PRESENCE)
    public void startObservingDevicePresence(@NonNull String deviceAddress)
            throws DeviceNotAssociatedException {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return;
        }

        Objects.requireNonNull(deviceAddress, "address cannot be null");
        try {
            mService.legacyStartObservingDevicePresence(deviceAddress,
                    mContext.getOpPackageName(), mContext.getUserId());
        } catch (RemoteException e) {
            ExceptionUtils.propagateIfInstanceOf(e.getCause(), DeviceNotAssociatedException.class);
            throw e.rethrowFromSystemServer();
        }
        int callingUid = Binder.getCallingUid();
        int callingPid = Binder.getCallingPid();
        ActivityManagerInternal managerInternal =
                LocalServices.getService(ActivityManagerInternal.class);
        if (managerInternal != null) {
            managerInternal
                    .logFgsApiBegin(ActivityManager.FOREGROUND_SERVICE_API_TYPE_CDM,
                            callingUid, callingPid);
        }
    }

    /**
     * Unregister for receiving callbacks whenever the associated device comes in and out of range.
     *
     * The provided device must be {@link #associate associated} with the calling app before
     * calling this method.
     *
     * Calling app must declare uses-permission
     * {@link android.Manifest.permission#REQUEST_OBSERVE_COMPANION_DEVICE_PRESENCE}.
     *
     * Calling app must check for feature presence of
     * {@link PackageManager#FEATURE_COMPANION_DEVICE_SETUP} before calling this API.
     *
     * @param deviceAddress a previously-associated companion device's address
     *
     * @throws DeviceNotAssociatedException if the given device was not previously associated
     * with this app.
     *
     * @deprecated use {@link #stopObservingDevicePresence(ObservingDevicePresenceRequest)}
     * instead.
     */
    @Deprecated
    @RequiresPermission(android.Manifest.permission.REQUEST_OBSERVE_COMPANION_DEVICE_PRESENCE)
    public void stopObservingDevicePresence(@NonNull String deviceAddress)
            throws DeviceNotAssociatedException {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return;
        }

        Objects.requireNonNull(deviceAddress, "address cannot be null");
        try {
            mService.legacyStopObservingDevicePresence(deviceAddress,
                    mContext.getPackageName(), mContext.getUserId());
        } catch (RemoteException e) {
            ExceptionUtils.propagateIfInstanceOf(e.getCause(), DeviceNotAssociatedException.class);
        }
        int callingUid = Binder.getCallingUid();
        int callingPid = Binder.getCallingPid();
        ActivityManagerInternal managerInternal =
                LocalServices.getService(ActivityManagerInternal.class);
        if (managerInternal != null) {
            managerInternal
                    .logFgsApiEnd(ActivityManager.FOREGROUND_SERVICE_API_TYPE_CDM,
                            callingUid, callingPid);
        }
    }

    /**
     * Register to receive callbacks whenever the associated device's presence changes.
     * The presence could be:
     * <ul>
     *   <li>BLE range changes (in/out)</li>
     *   <li>Bluetooth connection status changes (connected/disconnected)</li>
     * </ul>
     *
     * <p>Caller app must implement the {@link CompanionDeviceService} to receive callbacks via
     * {@link CompanionDeviceService#onDevicePresenceEvent(DevicePresenceEvent)}.
     * The system will bind to the implemented {@link CompanionDeviceService} to deliver the
     * callbacks.</p>
     *
     * <p>Calling app must check for feature presence of
     * {@link PackageManager#FEATURE_COMPANION_DEVICE_SETUP} before calling this API.</p>
     *
     * <p>For Bluetooth LE devices, this is based on scanning for device with the given address.
     * The system will scan for the device when Bluetooth is ON or Bluetooth scanning is ON.</p>
     *
     * <p>For Bluetooth classic devices this is triggered when the device connects/disconnects.</p>
     *
     * <p>WiFi devices are not supported.</p>
     *
     * <p>If a Bluetooth LE device wants to use a rotating mac address, it is recommended to use
     * Resolvable Private Address, and ensure the device is bonded to the phone so that android OS
     * is able to resolve the address.</p>
     *
     * @param request A request for setting the types of device for observing device presence.
     *
     * @see ObservingDevicePresenceRequest.Builder
     * @see CompanionDeviceService#onDevicePresenceEvent(DevicePresenceEvent)
     */
    @RequiresPermission(android.Manifest.permission.REQUEST_OBSERVE_COMPANION_DEVICE_PRESENCE)
    public void startObservingDevicePresence(@NonNull ObservingDevicePresenceRequest request) {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return;
        }

        Objects.requireNonNull(request, "request cannot be null");

        try {
            mService.startObservingDevicePresence(
                    request, mContext.getOpPackageName(), mContext.getUserId());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Unregister for receiving callbacks whenever the associated device comes in and out of range.
     *
     * Calling app must check for feature presence of
     * {@link PackageManager#FEATURE_COMPANION_DEVICE_SETUP} before calling this API.
     *
     * @param request A request for setting the types of device for observing device presence.
     */
    @RequiresPermission(android.Manifest.permission.REQUEST_OBSERVE_COMPANION_DEVICE_PRESENCE)
    public void stopObservingDevicePresence(@NonNull ObservingDevicePresenceRequest request) {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return;
        }

        Objects.requireNonNull(request, "request cannot be null");

        try {
            mService.stopObservingDevicePresence(
                    request, mContext.getOpPackageName(), mContext.getUserId());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Dispatch a message to system for processing. It should only be called by
     * {@link CompanionDeviceService#dispatchMessageToSystem(int, int, byte[])}
     *
     * <p>Calling app must declare uses-permission
     * {@link android.Manifest.permission#DELIVER_COMPANION_MESSAGES}</p>
     *
     * @param messageId id of the message
     * @param associationId association id of the associated device where data is coming from
     * @param message message received from the associated device
     *
     * @throws DeviceNotAssociatedException if the given device was not previously associated with
     * this app
     */
    @Hide
    @Deprecated
    @RequiresPermission(android.Manifest.permission.DELIVER_COMPANION_MESSAGES)
    public void dispatchMessage(int messageId, int associationId, @NonNull byte[] message)
            throws DeviceNotAssociatedException {
        Log.w(TAG, "dispatchMessage replaced by attachSystemDataTransport");
    }

    /**
     * Attach a bidirectional communication stream to be used as a transport channel for
     * transporting system data between associated devices.
     *
     * @param associationId id of the associated device.
     * @param in Already connected stream of data incoming from remote
     *           associated device.
     * @param out Already connected stream of data outgoing to remote associated
     *            device.
     * @throws DeviceNotAssociatedException Thrown if the associationId was not previously
     * associated with this app.
     *
     * @see #buildPermissionTransferUserConsentIntent(int)
     * @see #startSystemDataTransfer(int, Executor, OutcomeReceiver)
     * @see #detachSystemDataTransport(int)
     */
    @RequiresPermission(android.Manifest.permission.DELIVER_COMPANION_MESSAGES)
    public void attachSystemDataTransport(int associationId, @NonNull InputStream in,
            @NonNull OutputStream out) throws DeviceNotAssociatedException {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return;
        }

        synchronized (mTransports) {
            if (mTransports.contains(associationId)) {
                detachSystemDataTransport(associationId);
            }

            try {
                final Transport transport = new Transport(associationId, in, out);
                mTransports.put(associationId, transport);
                transport.start();
            } catch (IOException e) {
                throw new RuntimeException("Failed to attach transport", e);
            }
        }
    }

    /**
     * Detach the transport channel that's previously attached for the associated device. The system
     * will stop transferring any system data when this method is called.
     *
     * @param associationId id of the associated device.
     * @throws DeviceNotAssociatedException Thrown if the associationId was not previously
     * associated with this app.
     *
     * @see #attachSystemDataTransport(int, InputStream, OutputStream)
     */
    @RequiresPermission(android.Manifest.permission.DELIVER_COMPANION_MESSAGES)
    public void detachSystemDataTransport(int associationId)
            throws DeviceNotAssociatedException {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return;
        }

        synchronized (mTransports) {
            final Transport transport = mTransports.get(associationId);
            if (transport != null) {
                mTransports.delete(associationId);
                transport.stop();
            }
        }
    }

    /**
     * Request the system to initiate a trusted pairing process for the given association. This
     * process is required to enable certain features that demand a higher level of trust between
     * the devices.
     *
     * <p>The outcome of the pairing process will be delivered via the provided
     * {@link TrustPairingCallback}. The callback will first receive
     * {@link TrustPairingCallback#onTrustPairingPending(IntentSender)} with an {@link IntentSender}
     * to launch a user confirmation dialog. Upon user confirmation and successful pairing,
     * {@link TrustPairingCallback#onDeviceTrusted(AssociationInfo)} will be invoked. If the
     * process fails or is canceled, {@link TrustPairingCallback#onFailure(int)} or
     * {@link TrustPairingCallback#onTrustPairingCanceledFromRemote(AssociationInfo, IntentSender)}
     * will be called.</p>
     *
     * @param associationId the unique {@link AssociationInfo#getId ID} assigned to the
     *                      Association recorded by CompanionDeviceManager
     * @param requestOobPairing request for out-of-band pairing
     * @param trustTypes list of trust types to be enabled that require trust pairing
     *                   (or an empty array if no trust types are requested)
     * @param executor the executor to use for the callback
     * @param callback the callback to be invoked for the pairing process
     */
    @FlaggedApi(Flags.FLAG_TRUST_PAIRING)
    public void requestDeviceTrustPairing(
            int associationId,
            @Nullable OutOfBandPairingRequest requestOobPairing,
            @NonNull @TrustType int[] trustTypes,
            @NonNull Executor executor,
            @NonNull TrustPairingCallback callback) {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return;
        }
        Objects.requireNonNull(trustTypes, "Trust types cannot be null");
        Objects.requireNonNull(executor, "Executor cannot be null");
        Objects.requireNonNull(callback, "Callback cannot be null");

        try {
            mService.requestDeviceTrustPairing(
                    associationId, requestOobPairing, trustTypes,
                    new TrustPairingCallbackProxy(executor, callback));
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Update the association info.
     *
     * @param association the association info to update
     */
    @Hide
    public void updateAssociation(@NonNull AssociationInfo association) {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return;
        }
        try {
            mService.updateAssociation(association);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Associates given device with given app for the given user directly, without UI prompt.
     *
     * @param packageName package name of the companion app
     * @param macAddress mac address of the device to associate
     * @param certificate The SHA256 digest of the companion app's signing certificate
     */
    @SystemApi
    @RequiresPermission(android.Manifest.permission.ASSOCIATE_COMPANION_DEVICES)
    public void associate(
            @NonNull String packageName,
            @NonNull MacAddress macAddress,
            @NonNull byte[] certificate) {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return;
        }

        Objects.requireNonNull(packageName, "package name cannot be null");
        Objects.requireNonNull(macAddress, "mac address cannot be null");

        UserHandle user = android.os.Process.myUserHandle();
        try {
            mService.createAssociation(
                    packageName, macAddress.toString(), user.getIdentifier(), certificate);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Notify the system that the given self-managed association has just appeared.
     * This causes the system to bind to the companion app to keep it running until the association
     * is reported as disappeared
     *
     * <p>This API is only available for the companion apps that manage the connectivity by
     * themselves.</p>
     *
     * @param associationId the unique {@link AssociationInfo#getId ID} assigned to the Association
     * recorded by CompanionDeviceManager
     *
     * @deprecated use {@link #notifyDevicePresence(int, DevicePresenceEvent)} instead.
     */
    @SystemApi
    @RequiresPermission(android.Manifest.permission.REQUEST_COMPANION_SELF_MANAGED)
    @FlaggedApi(Flags.FLAG_ENABLE_DATA_SYNC)
    public void notifyDeviceAppeared(int associationId) {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return;
        }

        try {
            mService.notifySelfManagedDeviceAppeared(associationId);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Notify the system that the given self-managed association has just disappeared.
     * This causes the system to unbind to the companion app.
     *
     * <p>This API is only available for the companion apps that manage the connectivity by
     * themselves.</p>
     *
     * @param associationId the unique {@link AssociationInfo#getId ID} assigned to the Association
     * recorded by CompanionDeviceManager
     *
     * @deprecated use {@link #notifyDevicePresence(int, DevicePresenceEvent)} instead.
     */
    @SystemApi
    @RequiresPermission(android.Manifest.permission.REQUEST_COMPANION_SELF_MANAGED)
    @FlaggedApi(Flags.FLAG_ENABLE_DATA_SYNC)
    public void notifyDeviceDisappeared(int associationId) {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return;
        }

        try {
            mService.notifySelfManagedDeviceDisappeared(associationId);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Allows a companion app to report a device presence event to the system.
     * This causes the system to bind/unbind to the companion app. For example, system will bind
     * the app when sending a
     * {@link DevicePresenceEvent#EVENT_SELF_MANAGED_APPEARED},
     * meanwhile a {@link DevicePresenceEvent#EVENT_SELF_MANAGED_DISAPPEARED} will unbind the app.
     *
     * <p>This API is only available for the companion apps that manage the connectivity by
     * themselves.</p>
     *
     * @param associationId the unique {@link AssociationInfo#getId ID} assigned to the Association
     * recorded by CompanionDeviceManager
     * @param event for device presence
     */
    @SystemApi
    @RequiresPermission(android.Manifest.permission.REQUEST_COMPANION_SELF_MANAGED)
    @FlaggedApi(Flags.FLAG_ENABLE_DATA_SYNC)
    public void notifyDevicePresence(int associationId, @NonNull DevicePresenceEvent event) {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return;
        }

        try {
            mService.notifyDevicePresence(associationId, event);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Allows a companion app to report the result of an action that was requested by the system.
     * <p>
     * This API should be called after the app has received a request via
     * {@link CompanionDeviceService#onActionRequested(AssociationInfo, ActionRequest)}.
     *
     * For example:
     * <ul>
     *   <li>After receiving {@link ActionRequest#OP_ACTIVATE}, the app should call this method
     *   with {@link ActionResult#RESULT_ACTIVATED} upon success or
     *   {@link ActionResult#RESULT_FAILED_TO_ACTIVATE} upon failure.</li>
     *
     *   <li>If a previously activated feature later fails or stops for any reason, the app should
     *   proactively call this method with {@link ActionResult#RESULT_DEACTIVATED}.</li>
     * </ul>
     * @param result The {@link ActionResult} to report to the system.
     */
    @FlaggedApi(Flags.FLAG_ENABLE_DATA_SYNC)
    public void notifyActionResult(int associationId, @NonNull ActionResult result) {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return;
        }
        Objects.requireNonNull(result, "ActionResult cannot be null.");

        try {
            mService.notifyActionResult(associationId, result);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Build a permission sync user consent dialog.
     *
     * <p>Only the companion app which owns the association can call this method. Otherwise a null
     * IntentSender will be returned from this method and an error will be logged.
     * The app should launch the {@link Activity} in the returned {@code intentSender}
     * {@link IntentSender} by calling
     * {@link Activity#startIntentSenderForResult(IntentSender, int, Intent, int, int, int)}.</p>
     *
     * <p>The permission transfer doesn't happen immediately after the call or when the user
     * consents. The app needs to call
     * {@link #attachSystemDataTransport(int, InputStream, OutputStream)} to attach a transport
     * channel and
     * {@link #startSystemDataTransfer(int, Executor, OutcomeReceiver)} to trigger the system data
     * transfer}.</p>
     *
     * @param associationId The unique {@link AssociationInfo#getId ID} assigned to the association
     *                      of the companion device recorded by CompanionDeviceManager
     * @return An {@link IntentSender} that the app should use to launch the UI for
     *         the user to confirm the system data transfer request.
     *
     * @see #attachSystemDataTransport(int, InputStream, OutputStream)
     * @see #startSystemDataTransfer(int, Executor, OutcomeReceiver)
     */
    @UserHandleAware
    @Nullable
    public IntentSender buildPermissionTransferUserConsentIntent(int associationId)
            throws DeviceNotAssociatedException {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return null;
        }

        try {
            PendingIntent pendingIntent = mService.buildPermissionTransferUserConsentIntent(
                    associationId);
            if (pendingIntent == null) {
                return null;
            }
            return pendingIntent.getIntentSender();
        } catch (RemoteException e) {
            ExceptionUtils.propagateIfInstanceOf(e.getCause(), DeviceNotAssociatedException.class);
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Return the current state of consent for permission transfer for the association.
     * True if the user has allowed permission transfer for the association, false otherwise.
     *
     * <p>
     * Note: The initial user consent is collected via
     * {@link #buildPermissionTransferUserConsentIntent(int) a permission transfer user consent
     * dialog}.
     * After the user has made their initial selection, they can toggle the permission transfer
     * feature in the settings.
     * This method always returns the state of the toggle setting.
     * </p>
     *
     * @param associationId The unique {@link AssociationInfo#getId ID} assigned to the association
     *                      of the companion device recorded by CompanionDeviceManager
     * @return True if the user has consented to the permission transfer, or false otherwise.
     * @throws DeviceNotAssociatedException Exception if the companion device is not associated with
     *                                      the user or the calling app.
     */
    @UserHandleAware
    @FlaggedApi(Flags.FLAG_PERM_SYNC_USER_CONSENT)
    public boolean isPermissionTransferUserConsented(int associationId) {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return false;
        }

        try {
            return mService.isPermissionTransferUserConsented(associationId);
        } catch (RemoteException e) {
            ExceptionUtils.propagateIfInstanceOf(e.getCause(), DeviceNotAssociatedException.class);
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Start system data transfer which has been previously approved by the user.
     *
     * <p>Before calling this method, the app needs to make sure there's a communication channel
     * between two devices, and has prompted user consent dialogs built by one of these methods:
     * {@link #buildPermissionTransferUserConsentIntent(int)}.
     * The transfer may fail if the communication channel is disconnected during the transfer.</p>
     *
     * @param associationId The unique {@link AssociationInfo#getId ID} assigned to the Association
     *                      of the companion device recorded by CompanionDeviceManager
     * @throws DeviceNotAssociatedException Exception if the companion device is not associated
     * @deprecated Use {@link #startSystemDataTransfer(int, Executor, OutcomeReceiver)} instead.
     */
    @Hide
    @Deprecated
    @UserHandleAware
    public void startSystemDataTransfer(int associationId) throws DeviceNotAssociatedException {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return;
        }

        try {
            mService.startSystemDataTransfer(associationId, null);
        } catch (RemoteException e) {
            ExceptionUtils.propagateIfInstanceOf(e.getCause(), DeviceNotAssociatedException.class);
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Start system data transfer which has been previously approved by the user.
     *
     * <p>Before calling this method, the app needs to make sure
     * {@link #attachSystemDataTransport(int, InputStream, OutputStream) the transport channel is
     * attached}, and
     * {@link #buildPermissionTransferUserConsentIntent(int) the user consent dialog has prompted to
     * the user}.
     * The transfer will fail if the transport channel is disconnected or
     * {@link #detachSystemDataTransport(int) detached} during the transfer.</p>
     *
     * @param associationId The unique {@link AssociationInfo#getId ID} assigned to the Association
     *                      of the companion device recorded by CompanionDeviceManager
     * @param executor The executor which will be used to invoke the result callback.
     * @param result The callback to notify the app of the result of the system data transfer.
     * @throws DeviceNotAssociatedException Exception if the companion device is not associated
     */
    @UserHandleAware
    public void startSystemDataTransfer(
            int associationId,
            @NonNull Executor executor,
            @NonNull OutcomeReceiver<Void, CompanionException> result)
            throws DeviceNotAssociatedException {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return;
        }

        try {
            mService.startSystemDataTransfer(
                    associationId, new SystemDataTransferCallbackProxy(executor, result));
        } catch (RemoteException e) {
            ExceptionUtils.propagateIfInstanceOf(e.getCause(), DeviceNotAssociatedException.class);
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Checks whether the calling companion application is currently bound.
     *
     * @return true if application is bound, false otherwise
     */
    @Hide
    @UserHandleAware
    public boolean isCompanionApplicationBound() {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return false;
        }

        try {
            return mService.isCompanionApplicationBound(
                    mContext.getOpPackageName(), mContext.getUserId());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Overrides the type of transport to be assigned.
     * Can be used to force a raw transport or a secure transport.
     * Defaults to letting CDM decide based on device state.
     * DO NOT USE outside of testing.
     *
     * @param override 0 for default, 1 for raw, 2 for secure.
     */
    @TestApi
    @SuppressLint("UnflaggedApi")
    @RequiresPermission(android.Manifest.permission.MANAGE_COMPANION_DEVICES)
    public void overrideTransportType(int typeOverride) {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return;
        }

        try {
            mService.overrideTransportType(typeOverride);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Sets the {@link DeviceId deviceId} for this association.
     *
     * <p>This device id helps the system uniquely identify your device for efficient device
     * management and prevents duplicate entries.
     *
     * @param associationId The unique {@link AssociationInfo#getId ID} assigned to the Association
     *                          of the companion device recorded by CompanionDeviceManager.
     * @param deviceId to be used as device identifier to represent the associated device.
     *
     * @deprecated use {@link #createAndSetDeviceId(int, DeviceId)} instead.
     */
    @FlaggedApi(Flags.FLAG_ASSOCIATION_VERIFICATION)
    @Deprecated
    public void setDeviceId(int associationId, @Nullable DeviceId deviceId) {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return;
        }

        try {
            mService.setDeviceId(associationId, deviceId);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Returns a new {@link DeviceId} which can be passed to device manufacturers' apps,
     * allowing them to fetch {@link AssociationInfo} or observe device presence for this
     * associated device. This method creates a new object and does not mutate any existing
     * {@link DeviceId}.
     *
     * <p>The system will generate and assign a new, random 128-bit key to this returned
     * {@link DeviceId}. Each call to this method generates a new key, any previously associated
     * key will be obsoleted. Therefore, the returned {@link DeviceId} is the one that contains
     * the newly assigned key and should be used for subsequent operations.
     *
     * <p>Calling this method also refreshes the association's
     * {@link AssociationInfo#getAssociationToken()}.
     *
     * <p>This device id also helps the system uniquely identify your device for efficient device
     * management and prevents duplicate entries.
     *
     * <p>WARNING: Do not pass the returned DeviceId to apps you do not trust.
     *
     * @param associationId The unique {@link AssociationInfo#getId} assigned to the Association
     *                          of the companion device recorded by CompanionDeviceManager.
     * @param deviceId to be used as device identifier to represent the associated device.
     *
     * @see AssociationInfo#getDeviceId()
     * @see AssociationInfo#getAssociationToken()
     */
    @FlaggedApi(Flags.FLAG_ASSOCIATION_VERIFICATION)
    @Nullable
    public DeviceId createAndSetDeviceId(int associationId, @Nullable DeviceId deviceId) {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return null;
        }

        try {
            return mService.setDeviceId(associationId, deviceId);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Returns an {@link AssociationInfo} matching the specified device id, or {@code null}
     * if not found or the key in the {@link DeviceId} is invalid.
     *
     * @param deviceId A device id represents a device identifier managed by the companion app.
     *
     * @see #createAndSetDeviceId(int, DeviceId)
     */
    @FlaggedApi(Flags.FLAG_ASSOCIATION_VERIFICATION)
    @UserHandleAware
    @SystemApi
    @RequiresPermission(Manifest.permission.ACCESS_COMPANION_INFO)
    @Nullable
    public AssociationInfo getAssociationByDeviceId(@NonNull DeviceId deviceId) {
        return getAssociationByDeviceId(mContext.getUserId(), deviceId);
    }

    /**
     * Per-user variant of {@link CompanionDeviceManager#getAssociationByDeviceId(DeviceId)}
     * for internal system use.
     */
    @Hide
    @RequiresPermission(Manifest.permission.ACCESS_COMPANION_INFO)
    @Nullable
    public AssociationInfo getAssociationByDeviceId(@UserIdInt int userId,
            @NonNull DeviceId deviceId) {
        Objects.requireNonNull(deviceId, "DeviceId can not be null.");

        try {
            return mService.getAssociationByDeviceId(userId, deviceId);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Returns the association with the given association token for internal system use.
     *
     * @param associationToken the association token of the association.
     */
    @Hide
    @RequiresPermission(Manifest.permission.ACCESS_COMPANION_INFO)
    @Nullable
    public AssociationInfo getAssociationByAssociationToken(@NonNull UUID associationToken) {
        return getAssociationByAssociationToken(mContext.getUserId(), associationToken);
    }

    /**
     * Per-user variant of {@link CompanionDeviceManager#getAssociationByAssociationToken(UUID)}
     * for internal system use.
     */
    @Hide
    @RequiresPermission(Manifest.permission.ACCESS_COMPANION_INFO)
    @Nullable
    public AssociationInfo getAssociationByAssociationToken(@UserIdInt int userId,
            @NonNull UUID associationToken) {
        Objects.requireNonNull(associationToken, "associationToken cannot be null.");

        try {
            return mService.getAssociationByAssociationToken(userId, new ParcelUuid(associationToken));
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Sets the metadata for this device. If the metadata for the feature is already set, then
     * it will be overwritten. The client feature service can use this metadata to store
     * feature-relevant data to be shared with associated devices.
     *
     * @param userId The user id of the user for which this metadata is set.
     * @param feature The feature name for this metadata.
     * @param value The bundle containing feature-relevant metadata.
     */
    @Hide
    @FlaggedApi(Flags.FLAG_ENABLE_DATA_SYNC)
    @RequiresPermission(android.Manifest.permission.MANAGE_COMPANION_DEVICES)
    public void setLocalMetadata(@UserIdInt int userId, @NonNull @FeatureName String feature,
            @Nullable PersistableBundle value) {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return;
        }

        if (METADATA_TIMESTAMP.equals(feature)) {
            throw new IllegalArgumentException("Cannot set metadata timestamp");
        }

        try {
            mService.setLocalMetadata(userId, feature, value);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Queries the locally stored device metadata.
     *
     * @param userId The user id of the user whose metadata is being queried.
     */
    @Hide
    @FlaggedApi(Flags.FLAG_ENABLE_DATA_SYNC)
    @RequiresPermission(android.Manifest.permission.MANAGE_COMPANION_DEVICES)
    @NonNull
    public PersistableBundle getLocalMetadata(@UserIdInt int userId) {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return PersistableBundle.EMPTY;
        }

        try {
            return mService.getLocalMetadata(userId);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Forwards an action request from a system service to the appropriate companion app.
     * This will bind the companion app's service if it is not already bound, and then
     * deliver the action request via a
     * {@link CompanionDeviceService#onActionRequested(AssociationInfo, ActionRequest)}.
     *
     * <p>This method allows multiple system services to safely request an action, such as
     * scanning, advertising and transport attachment.
     *
     * <ul>
     *   <li><b>Activation ({@link ActionRequest#OP_ACTIVATE}):</b>
     *     <ul>
     *       <li>If this is the <b>first</b> service to request the action, the request is
     *       forwarded to the companion app. The caller must wait for the result
     *       to be delivered to its {@link IOnActionResultListener}.</li>
     *
     *       <li>If other services request the action while the initial activation request is still
     *       in flight, they will not trigger a new activation request to the app. Instead, they
     *       will receive the same {@link ActionResult} via {@link IOnActionResultListener} as the
     *       first caller once it arrives.</li>
     *
     *       <li>If a service requests an action that has already been successfully activated, its
     *       {@link IOnActionResultListener} is immediately invoked with
     *       {@link ActionResult#RESULT_ACTIVATED}.</li>
     *     </ul>
     *   </li>
     *
     *   <li><b>Deactivation ({@link ActionRequest#OP_DEACTIVATE}):</b>
     *     <ul>
     *       <li>If this is the <b>last</b> active service to request deactivation, the request is
     *       forwarded to the companion app.</li>
     *
     *       <li>If a service requests deactivation while other services still require the action,
     *       it will receive {@link IOnActionResultListener} callback once the companion confirms
     *       the action is deactivated by calling
     *       {@link #notifyActionResult(int, ActionResult)}.</li>
     *     </ul>
     *   </li>
     * </ul>
     *
     * If the caller relies on the {@link android.Manifest.permission#ACCESS_COMPANION_MESSAGE_PCC}
     * permission, the system requires that the targeted association has been verified as a
     * {@link AssociationInfo#isTrusted() trusted device}.
     *
     * @param request The {@link ActionRequest} to perform. Use
     *                {@link ActionRequest.Builder} to construct this object.
     * @param serviceName A unique, stable name for the calling service (e.g.,
     *                     "task_continuity_manager"). This name is used by the system to
     *                     differentiate requests from different callers.
     * @param associationIds The array of association IDs to target with this action.
     *
     * @see #setOnActionResultListener(int[], String, Executor, BiConsumer)
     */
    @SystemApi
    @FlaggedApi(Flags.FLAG_ENABLE_DATA_SYNC)
    @RequiresPermission(anyOf = {
            android.Manifest.permission.USE_COMPANION_TRANSPORTS,
            android.Manifest.permission.ACCESS_COMPANION_MESSAGE_PCC
    })
    public void requestAction(@NonNull ActionRequest request, @NonNull String serviceName,
            @NonNull int[] associationIds) {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return;
        }

        Objects.requireNonNull(request, "ActionRequest can not be null");
        Objects.requireNonNull(serviceName, "serviceName can not be null");

        try {
            mService.requestAction(
                    request, serviceName, mContext.getOpPackageName(), associationIds);
        }  catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Checks if a transport is currently attached for a given association id.
     *
     * <p>A transport is considered attached if
     * {@link #attachSystemDataTransport(int, InputStream, OutputStream)} has been successfully
     * called for the given {@code associationId}, and
     * {@link #detachSystemDataTransport(int)} has not yet been called.
     *
     * <p>This is useful for determining if the system is ready to handle data transfers
     * before calling {@link #startSystemDataTransfer(int, Executor, OutcomeReceiver)}.
     *
     * <p>The caller must meet one of the following requirements:
     * <ul>
     *     <li>It is the package that originally created the association.
     *     <li>It holds the {@code android.permission.ACCESS_COMPANION_MESSAGE_PCC} permission
     *     and the association must be verified as a
     *     {@link AssociationInfo#isTrusted() trusted device}
     * </ul>
     *
     * @param associationId The unique {@link AssociationInfo#getId() id} of the device association
     *
     * @return {@code true} if a system data transport is attached for the given association id,
     *         {@code false} otherwise.
     *
     * @see #attachSystemDataTransport(int, InputStream, OutputStream)
     * @see #detachSystemDataTransport(int)
     * @see #startSystemDataTransfer(int, Executor, OutcomeReceiver)
     * @see AssociationInfo#isTrusted()
     */
    @FlaggedApi(Flags.FLAG_ENABLE_DATA_SYNC)
    @RequiresPermission(
            value = android.Manifest.permission.ACCESS_COMPANION_MESSAGE_PCC, conditional = true)
    @PermissionManuallyEnforced
    public boolean isSystemDataTransportAttached(int associationId) {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return false;
        }

        try {
            return mService.isSystemDataTransportAttached(associationId);
        }  catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Sets a test-only allow-list for the requestAction() API.
     * When the provided allow-list is non-empty, all action requests will be blocked
     * unless the requesting service's component name is present in the list.
     * Passing a {@code null} list will deactivate this test mode and an empty list will block all
     * the requests.
     *
     * @param allowList A list of service component names to allow, or {@code null} to disable.
     */
    @TestApi
    @FlaggedApi(Flags.FLAG_ENABLE_DATA_SYNC)
    @RequiresPermission("android.Manifest.permission.USE_COMPANION_TRANSPORTS")
    public void setRequestActionAllowList(@Nullable List<String> allowList) {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return;
        }

        try {
            mService.setRequestActionAllowList(allowList);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Checks if a device is present for a given association id.
     *
     * @param associationId id of the device association
     * @return {@code true} if the device is present, {@code false} otherwise.
     */
    @Hide
    @RequiresPermission("android.Manifest.permission.MANAGE_COMPANION_DEVICES")
    public boolean isDevicePresent(int associationId) {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return false;
        }

        try {
            return mService.isDevicePresent(associationId);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Checks if a device is present for a given association id matching the specified protocol.
     *
     * <p>Caller must be system UID.
     *
     * @param associationId id of the device association
     * @param protocol protocol to check (e.g. {@link #PROTOCOL_BT}, {@link #PROTOCOL_BLE})
     * @return {@code true} if the device is present via the specified protocol,
     *         {@code false} otherwise.
     * @see #startObservingDevicePresence(ObservingDevicePresenceRequest)
     * @see #notifyDevicePresence(int, DevicePresenceEvent)
     */
    @Hide
    public boolean isDevicePresent(int associationId, @PresenceProtocol int protocol) {
        if (mService == null) {
            Log.w(TAG, "CompanionDeviceManager service is not available.");
            return false;
        }

        try {
            return mService.isDevicePresentByProtocol(associationId, protocol);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    private static class AssociationRequestCallbackProxy extends IAssociationRequestCallback.Stub {
        private final Handler mHandler;
        private final Callback mCallback;
        private final Executor mExecutor;

        private AssociationRequestCallbackProxy(
                @NonNull Executor executor, @NonNull Callback callback) {
            mExecutor = executor;
            mHandler = null;
            mCallback = callback;
        }

        private AssociationRequestCallbackProxy(
                @NonNull Handler handler, @NonNull Callback callback) {
            mHandler = handler;
            mExecutor = null;
            mCallback = callback;
        }

        @Override
        public void onAssociationPending(@NonNull PendingIntent pi) {
            execute(mCallback::onAssociationPending, pi.getIntentSender());
        }

        @Override
        public void onAssociationCreated(@NonNull AssociationInfo association) {
            execute(mCallback::onAssociationCreated, association);
        }

        @Override
        public void onFailure(@ResultCode int errorCode, @Nullable CharSequence error) {
            execute(mCallback::onFailure, errorCode, error);
            execute(mCallback::onFailure, error);
        }

        private <T> void execute(Consumer<T> callback, T arg) {
            if (mExecutor != null) {
                mExecutor.execute(() -> callback.accept(arg));
            } else if (mHandler != null) {
                mHandler.post(() -> callback.accept(arg));
            }
        }

        private <T, U> void execute(BiConsumer<T, U> callback, T arg1, U arg2) {
            if (mExecutor != null) {
                mExecutor.execute(() -> callback.accept(arg1, arg2));
            }
        }
    }

    private static class TrustPairingCallbackProxy extends ITrustPairingCallback.Stub {
        private final Executor mExecutor;
        private final TrustPairingCallback mCallback;

        TrustPairingCallbackProxy(@NonNull Executor executor,
                @NonNull TrustPairingCallback callback) {
            mExecutor = executor;
            mCallback = callback;
        }

        @Override
        public void onTrustPairingPending(IntentSender intentSender) {
            mExecutor.execute(() -> mCallback.onTrustPairingPending(intentSender));
        }

        @Override
        public void onTrustPairingCanceledFromRemote(AssociationInfo association,
                IntentSender cancelIntentSender) {
            mExecutor.execute(() -> mCallback.onTrustPairingCanceledFromRemote(association,
                    cancelIntentSender));
        }

        @Override
        public void onDeviceTrusted(AssociationInfo association) {
            mExecutor.execute(() -> mCallback.onDeviceTrusted(association));
        }

        @Override
        public void onFailure(@TrustErrorCode int errorCode) {
            mExecutor.execute(() -> mCallback.onFailure(errorCode));
        }
    }

    private static class OnAssociationsChangedListenerProxy
            extends IOnAssociationsChangedListener.Stub {
        private final Executor mExecutor;
        private final OnAssociationsChangedListener mListener;

        private OnAssociationsChangedListenerProxy(Executor executor,
                OnAssociationsChangedListener listener) {
            mExecutor = executor;
            mListener = listener;
        }

        @Override
        public void onAssociationsChanged(@NonNull List<AssociationInfo> associations) {
            mExecutor.execute(() -> mListener.onAssociationsChanged(associations));
        }
    }

    private static class OnTransportsChangedListenerProxy
            extends IOnTransportsChangedListener.Stub {
        private final Executor mExecutor;
        private final Consumer<List<AssociationInfo>> mListener;

        private OnTransportsChangedListenerProxy(Executor executor,
                Consumer<List<AssociationInfo>> listener) {
            mExecutor = executor;
            mListener = listener;
        }

        @Override
        @RequiresNoPermission
        public void onTransportsChanged(@NonNull List<AssociationInfo> associations) {
            mExecutor.execute(() -> mListener.accept(associations));
        }
    }

    private static class OnMessageReceivedListenerProxy
            extends IOnMessageReceivedListener.Stub {
        private final Executor mExecutor;
        private final BiConsumer<Integer, byte[]> mListener;

        private OnMessageReceivedListenerProxy(Executor executor,
                BiConsumer<Integer, byte[]> listener) {
            mExecutor = executor;
            mListener = listener;
        }

        @Override
        public void onMessageReceived(int associationId, byte[] data) {
            mExecutor.execute(() -> mListener.accept(associationId, data));
        }
    }

    private static class OnTransportEventListenerProxy
            extends IOnTransportEventListener.Stub {
        private final Executor mExecutor;
        private final Consumer<Integer> mListener;

        private OnTransportEventListenerProxy(Executor executor,
                                              Consumer<Integer> listener) {
            mExecutor = executor;
            mListener = listener;
        }

        @Override
        @RequiresNoPermission
        public void onTransportEvent(int eventCode) {
            mExecutor.execute(() -> mListener.accept(eventCode));
        }
    }

    private static class OnDevicePresenceEventListenerProxy
            extends IOnDevicePresenceEventListener.Stub {
        private final Executor mExecutor;
        private final Consumer<DevicePresenceEvent> mListener;

        private OnDevicePresenceEventListenerProxy(Executor executor,
                Consumer<DevicePresenceEvent> listener) {
            mExecutor = executor;
            mListener = listener;
        }

        @Override
        public void onDevicePresence(DevicePresenceEvent event) {
            mExecutor.execute(() -> mListener.accept(event));
        }
    }


    private static class OnActionResultListenerProxy
            extends IOnActionResultListener.Stub {
        private final Executor mExecutor;
        private final BiConsumer<Integer, ActionResult> mListener;

        private OnActionResultListenerProxy(Executor executor,
                BiConsumer<Integer, ActionResult> listener) {
            mExecutor = executor;
            mListener = listener;
        }

        @Override
        public void onActionResult(int associationId, ActionResult result) {
            mExecutor.execute(() -> mListener.accept(associationId, result));
        }
    }

    private static class SystemDataTransferCallbackProxy extends ISystemDataTransferCallback.Stub {
        private final Executor mExecutor;
        private final OutcomeReceiver<Void, CompanionException> mCallback;

        private SystemDataTransferCallbackProxy(Executor executor,
                OutcomeReceiver<Void, CompanionException> callback) {
            mExecutor = executor;
            mCallback = callback;
        }

        @Override
        public void onResult() {
            mExecutor.execute(() -> mCallback.onResult(null));
        }

        @Override
        public void onError(String error) {
            mExecutor.execute(() -> mCallback.onError(new CompanionException(error)));
        }
    }

    /**
     * Representation of an active system data transport.
     * <p>
     * Internally uses two threads to shuttle bidirectional data between a
     * remote device and a {@code socketpair} that the system is listening to.
     * This design ensures that data payloads are transported efficiently
     * without adding Binder traffic contention.
     */
    private class Transport {
        private final int mAssociationId;
        private final InputStream mRemoteIn;
        private final OutputStream mRemoteOut;

        private InputStream mLocalIn;
        private OutputStream mLocalOut;

        private volatile boolean mStopped;

        Transport(int associationId, InputStream remoteIn, OutputStream remoteOut) {
            mAssociationId = associationId;
            mRemoteIn = remoteIn;
            mRemoteOut = remoteOut;
        }

        public void start() throws IOException {
            if (mService == null) {
                Log.w(TAG, "CompanionDeviceManager service is not available.");
                return;
            }

            final ParcelFileDescriptor[] pair = ParcelFileDescriptor.createSocketPair();
            final ParcelFileDescriptor localFd = pair[0];
            final ParcelFileDescriptor remoteFd = pair[1];
            mLocalIn = new ParcelFileDescriptor.AutoCloseInputStream(localFd);
            mLocalOut = new ParcelFileDescriptor.AutoCloseOutputStream(localFd);

            try {
                mService.attachSystemDataTransport(mContext.getOpPackageName(),
                        mContext.getUserId(), mAssociationId, remoteFd);
            } catch (RemoteException e) {
                throw new IOException("Failed to configure transport", e);
            }

            new Thread(() -> {
                try {
                    copyWithFlushing(mLocalIn, mRemoteOut);
                } catch (IOException e) {
                    if (!mStopped) {
                        Log.w(TAG, "Trouble during outgoing transport", e);
                    }
                } finally {
                    if (!mStopped) {
                        stop();
                    }
                }
            }).start();
            new Thread(() -> {
                try {
                    copyWithFlushing(mRemoteIn, mLocalOut);
                } catch (IOException e) {
                    if (!mStopped) {
                        Log.w(TAG, "Trouble during incoming transport", e);
                    }
                } finally {
                    if (!mStopped) {
                        stop();
                    }
                }
            }).start();
        }

        public void stop() {
            if (mService == null) {
                Log.w(TAG, "CompanionDeviceManager service is not available.");
                return;
            }

            mStopped = true;

            try {
                mService.detachSystemDataTransport(mContext.getOpPackageName(),
                        mContext.getUserId(), mAssociationId);
            } catch (RemoteException | IllegalArgumentException e) {
                Log.w(TAG, "Failed to detach transport", e);
            }

            IoUtils.closeQuietly(mRemoteIn);
            IoUtils.closeQuietly(mRemoteOut);
            IoUtils.closeQuietly(mLocalIn);
            IoUtils.closeQuietly(mLocalOut);
        }

        /**
         * Copy all data from the first stream to the second stream, flushing
         * after every write to ensure that we quickly deliver all pending data.
         */
        private void copyWithFlushing(@NonNull InputStream in, @NonNull OutputStream out)
                throws IOException {
            byte[] buffer = new byte[8192];
            int c;
            while ((c = in.read(buffer)) != -1) {
                out.write(buffer, 0, c);
                out.flush();
            }
        }
    }

    private Icon scaleIcon(Icon icon, Context context) {
        if (icon == null) return null;
        if (icon.getType() == TYPE_URI_ADAPTIVE_BITMAP || icon.getType() == TYPE_URI) {
            throw new IllegalArgumentException("The URI based Icon is not supported.");
        }

        Bitmap bitmap;
        Drawable drawable = icon.loadDrawable(context);
        if (drawable instanceof BitmapDrawable) {
            bitmap = Bitmap.createScaledBitmap(
                    ((BitmapDrawable) drawable).getBitmap(), ICON_TARGET_SIZE, ICON_TARGET_SIZE,
                    false);
        } else {
            bitmap = Bitmap.createBitmap(context.getResources().getDisplayMetrics(),
                    ICON_TARGET_SIZE, ICON_TARGET_SIZE, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bitmap);
            drawable.setBounds(0, 0, canvas.getWidth(), canvas.getHeight());
            drawable.draw(canvas);
        }

        return Icon.createWithBitmap(bitmap);
    }
}
