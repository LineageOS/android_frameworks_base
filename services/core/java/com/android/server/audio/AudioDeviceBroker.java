/*
 * Copyright 2019 The Android Open Source Project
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
package com.android.server.audio;

import static android.media.AudioSystem.DEVICE_IN_ALL_SCO_SET;
import static android.media.AudioSystem.DEVICE_IN_BLE_HEADSET;
import static android.media.AudioSystem.DEVICE_IN_BLE_HEARING_AID;
import static android.media.AudioSystem.DEVICE_IN_BLUETOOTH_SCO_HEADSET;
import static android.media.AudioSystem.DEVICE_IN_USB_HEADSET;
import static android.media.AudioSystem.DEVICE_IN_WIRED_HEADSET;
import static android.media.AudioSystem.DEVICE_OUT_ALL_SCO_SET;
import static android.media.AudioSystem.DEVICE_OUT_BLE_HEADSET;
import static android.media.AudioSystem.DEVICE_OUT_BLE_HEARING_AID;
import static android.media.AudioSystem.DEVICE_OUT_BLUETOOTH_SCO;
import static android.media.AudioSystem.DEVICE_OUT_BLUETOOTH_SCO_CARKIT;
import static android.media.AudioSystem.DEVICE_OUT_BLUETOOTH_SCO_HEADSET;
import static android.media.AudioSystem.DEVICE_OUT_BUS;
import static android.media.AudioSystem.DEVICE_OUT_EARPIECE;
import static android.media.AudioSystem.DEVICE_OUT_SPEAKER;
import static android.media.AudioSystem.DEVICE_OUT_USB_HEADSET;
import static android.media.AudioSystem.DEVICE_OUT_WIRED_HEADSET;
import static android.media.AudioSystem.isBluetoothScoOutDevice;
import static android.media.audio.Flags.scoManagedByAudio;
import static android.media.audio.Flags.unifyAbsoluteVolumeManagement;

import static com.android.internal.annotations.VisibleForTesting.Visibility.PACKAGE;
import static com.android.media.audio.Flags.equalScoHaVcIndexRange;
import static com.android.media.audio.Flags.optimizeBtDeviceSwitch;
import static com.android.media.audio.metrics.AudioAtomsLog.HFP_AUDIO_DISCONNECT_REPORTED__REASON__HFP_AUDIO_DISCONNECT_REASON_CODEC_NEGOTIATION_FAILED;
import static com.android.media.audio.metrics.AudioAtomsLog.HFP_AUDIO_DISCONNECT_REPORTED__REASON__HFP_AUDIO_DISCONNECT_REASON_INTERNAL_ERROR;
import static com.android.media.audio.metrics.AudioAtomsLog.HFP_AUDIO_DISCONNECT_REPORTED__REASON__HFP_AUDIO_DISCONNECT_REASON_PRECONDITION_FAILED;
import static com.android.media.audio.metrics.AudioAtomsLog.HFP_AUDIO_DISCONNECT_REPORTED__REASON__HFP_AUDIO_DISCONNECT_REASON_REMOTE_INITIATED;
import static com.android.media.audio.metrics.AudioAtomsLog.HFP_AUDIO_DISCONNECT_REPORTED__REASON__HFP_AUDIO_DISCONNECT_REASON_UNKNOWN;
import static com.android.server.audio.AudioService.BT_COMM_DEVICE_ACTIVE_BLE_HEADSET;
import static com.android.server.audio.AudioService.BT_COMM_DEVICE_ACTIVE_BLE_HEARING_AID;
import static com.android.server.audio.AudioService.BT_COMM_DEVICE_ACTIVE_BLE_SPEAKER;
import static com.android.server.audio.AudioService.BT_COMM_DEVICE_ACTIVE_HA;
import static com.android.server.audio.AudioService.BT_COMM_DEVICE_ACTIVE_SCO;
import static com.android.server.audio.RouteSelectionStack.CommunicationRouteClient;
import static com.android.server.audio.RouteSelectionStack.RouteClient;
import static com.android.server.audio.RouteSelectionStack.SessionRouteClient;
import static com.android.server.audio.AudioModeSession.SessionDeviceRequest;
import static com.android.server.utils.EventLogger.Event.ALOGI;
import static com.android.server.utils.EventLogger.Event.ALOGW;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.compat.CompatChanges;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothHeadset;
import android.bluetooth.BluetoothProfile;
import android.compat.annotation.ChangeId;
import android.compat.annotation.EnabledSince;
import android.content.AttributionSource;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.AudioDeviceAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.AudioManager.AudioDeviceCategory;
import android.media.AudioRoutesInfo;
import android.media.AudioSystem;
import android.media.BluetoothProfileConnectionInfo;
import android.media.IAudioRoutesObserver;
import android.media.ICapturePresetDevicesRoleDispatcher;
import android.media.ICommunicationDeviceDispatcher;
import android.media.IStrategyNonDefaultDevicesDispatcher;
import android.media.IStrategyPreferredDevicesDispatcher;
import android.media.MediaMetrics;
import android.media.audio.AudioModeSessionRequest;
import android.media.audio.DeviceIdentity;
import android.media.audio.IAudioModeSession;
import android.media.audio.IAudioModeSessionCallback;
import android.media.audiopolicy.AudioProductStrategy;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.PowerManager;
import android.os.Process;
import android.os.RemoteCallbackList;
import android.os.RemoteException;
import android.os.SystemClock;
import android.os.UserHandle;
import android.provider.Settings;
import android.sysprop.BluetoothProperties;
import android.text.TextUtils;
import android.util.Pair;
import android.util.PrintWriterPrinter;
import android.util.Slog;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.media.audio.metrics.AudioAtomsLog;
import com.android.server.audio.AudioService.BtCommDeviceActiveType;
import com.android.server.utils.EventLogger;

import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

/**
 * (non final for mocking/spying)
 */
public class AudioDeviceBroker {

    private static final String TAG = "AudioSvc.DevBroker";

    private static final long BROKER_WAKELOCK_TIMEOUT_MS = 5000; //5s

    /*package*/ static final  int BTA2DP_DOCK_TIMEOUT_MS = 8000;
    // Timeout for connection to bluetooth headset service
    /*package*/ static final int BT_HEADSET_CNCT_TIMEOUT_MS = 3000;

    // Delay before checking it music should be unmuted after processing an A2DP message
    private static final int BTA2DP_MUTE_CHECK_DELAY_MS = 200;

    // Delay before unmuting call after HFP or LE Audio device switch
    private static final int HS_SWITCH_CALL_UNMUTE_DELAY_MS = 2000;

    // Delay before attempting to restore devices again after audioserver died and a previous
    // restore attempt failed
    private static final int DEVICE_RESTORE_TRY_AGAIN_DELAY_MS = 500;

    private final @NonNull AudioService mAudioService;
    private final @NonNull Context mContext;
    private final @NonNull AudioSystemAdapter mAudioSystem;
    // Manages all connected devices, only ever accessed on the message loop
    private final AudioDeviceInventory mDeviceInventory;
    // Manages notifications to BT service
    private final BtHelper mBtHelper;
    // Adapter for system_server-reserved operations
    private final SystemServerAdapter mSystemServer;


    /** ID for Communication strategy retrieved form audio policy manager */
    /*package*/  int mCommunicationStrategyId = -1;

    /** ID for Accessibility strategy retrieved form audio policy manager */
    private int mAccessibilityStrategyId = -1;


    /** Active communication device reported by audio policy manager */
    /*package*/ AudioDeviceInfo mActiveCommunicationDevice;
    /** Last preferred device set for communication strategy */
    private AudioDeviceAttributes mPreferredCommunicationDevice;

    //-------------------------------------------------------------------
    // we use a different lock than mDeviceStateLock so as not to create
    // lock contention between enqueueing a message and handling them
    private static final Object sLastDeviceConnectionMsgTimeLock = new Object();
    @GuardedBy("sLastDeviceConnectionMsgTimeLock")
    private static long sLastDeviceConnectMsgTime = 0;

    // General lock to be taken whenever the state of the audio devices is to be checked or changed
    private final Object mDeviceStateLock = new Object();

    private final AtomicBoolean mWaitingForDeviceRestore = new AtomicBoolean(false);

    // Request to override default use of A2DP for media.
    private AtomicBoolean mBluetoothA2dpEnabled = new AtomicBoolean(false);

    // lock always taken when accessing AudioService.mSetModeDeathHandlers
    // TODO do not "share" the lock between AudioService and BtHelpr, see b/123769055
    /*package*/ final Object mSetModeLock = new Object();

    /** AudioModeInfo contains information on current audio mode owner
     * communicated by AudioService */
    static final record AudioModeInfo(int mMode, int mPid, int mUid, IBinder mToken) {}

    private AudioModeInfo mAudioModeOwner = new AudioModeInfo(AudioSystem.MODE_NORMAL, 0, 0, null);

    private RouteSelectionStack mCommunicationStack;
    /**
     * Indicates that default communication device is chosen by routing rules in audio policy
     * manager and not forced by AudioDeviceBroker.
     */
    @ChangeId
    @EnabledSince(targetSdkVersion = android.os.Build.VERSION_CODES.S_V2)
    public static final long USE_SET_COMMUNICATION_DEVICE = 243827847L;

    /** Indicates if headset profile connection and SCO audio control use the new implementation
     * aligned with other BT profiles. True if both the feature flag Flags.scoManagedByAudio() and
     * the system property bluetooth.sco.managed_by_audio are true.
     */
    private final boolean mScoManagedByAudio;
    @VisibleForTesting
    public boolean isScoManagedByAudio() {
        return mScoManagedByAudio;
    }

    //-------------------------------------------------------------------
    /*package*/ AudioDeviceBroker(Context context, AudioService service,
            AudioDeviceInventory deviceInventory, SystemServerAdapter systemServer,
            AudioSystemAdapter audioSystem, PowerManager.WakeLock wakelock) {
        mContext = context;
        mAudioService = service;
        mDeviceInventory = deviceInventory;
        mSystemServer = systemServer;
        mAudioSystem = audioSystem;
        mBrokerEventWakeLock = wakelock;

        mScoManagedByAudio = scoManagedByAudio()
                && BluetoothProperties.isScoManagedByAudioEnabled().orElse(false);
        mCommunicationStack = new RouteSelectionStack(
                client -> postCommunicationRouteClientDied(client), AudioService.sDeviceLogger);
        mBtHelper = new BtHelper(this);
        deviceInventory.setDeviceBroker(this);

        setupMessaging();

        mCommunicationActivityDebouncer =
                new ActivityDebouncer(mBrokerHandler, MSG_L_COMMUNICATION_ROUTE_INACTIVE,
                        uid -> updateCommunicationClientActivity(uid, true),
                        CLIENT_INACTIVITY_DEBOUNCE_MS
                        );


        initAudioHalBluetoothState();
        initRoutingStrategyIds();
        mPreferredCommunicationDevice = null;
        AudioDeviceInfo device = getCommunicationDeviceInt();
        mCurCommunicationPortId = device != null ? device.getId() : 0;

        mSystemServer.registerUserStartedReceiver(mContext);
    }

    /**
     * Signals that device restoration is done or not after an audioserver restart.
     * Important: if modifying or adding a codepath using this API, be careful about the call
     * site as this is currently called from {@link AudioDeviceInventory#onRestoreDevices()} with
     * {@link AudioDeviceInventory#mDevicesLock} held, which can present a cross deadlock if
     * {@link #mDeviceStateLock} was not already held when calling onRestoreDevices.
     * @param waiting
     */
    /*package*/ void setWaitingForDeviceRestore(boolean waiting) {
        Slog.i(TAG, "setWaitingForDeviceRestore " + waiting);
        synchronized (mDeviceStateLock) {
            if (!waiting) {
                // only allow to end the wait
                //  - if there are no more server died messages in flight
                if (mAudioService.isHandlingAudioServerDeath()) {
                    Slog.i(TAG, "not ready to stop waiting for device restore");
                    return;
                }
                //  - if there are no more attempts to restore devices
                if (mBrokerHandler.hasMessages(MSG_RESTORE_DEVICES)) {
                    return;
                }
            }
            mWaitingForDeviceRestore.set(waiting);
        }
        sendIMsgNoDelay(MSG_I_BROADCAST_MODE_SESSIONS_DEVICE_RESTORE, SENDMSG_QUEUE,
                waiting ? 1 : 0);
    }

    /**
     * Returns whether audioserver has died and devices haven't been restored yet.
     * When true, new device connections (to APM) will not be attempted, and the connection will
     * be delayed until the device restore operation is started.
     * It is used inside
     * {@link AudioDeviceInventory#setApmDeviceConnectionAvailable(AudioDeviceAttributes, int, boolean)}
     * to check if a device can be made available to APM.
     * @return true if audioserver has died and the devices haven't been restored yet. False when
     *     audioserver is up and running
     */
    /*package*/ boolean isWaitingForDeviceRestore() {
        // lock-free reader relies on atomicity of update
        return mWaitingForDeviceRestore.get();
    }

    private void initRoutingStrategyIds() {
        List<AudioProductStrategy> strategies =
                mAudioSystem.getAudioProductStrategies(/* filterInternal= */ true);
        mCommunicationStrategyId = -1;
        mAccessibilityStrategyId = -1;
        for (AudioProductStrategy strategy : strategies) {
            if (mCommunicationStrategyId == -1
                    && strategy.getAudioAttributesForLegacyStreamType(
                            AudioSystem.STREAM_VOICE_CALL) != null) {
                mCommunicationStrategyId = strategy.getId();
            }
            if (mAccessibilityStrategyId == -1
                    && strategy.getAudioAttributesForLegacyStreamType(
                            AudioSystem.STREAM_ACCESSIBILITY) != null) {
                mAccessibilityStrategyId = strategy.getId();
            }
        }
    }

    @VisibleForTesting
    public Context getContext() {
        return mContext;
    }

    //---------------------------------------------------------------------
    // Communication from AudioService
    // All methods are asynchronous and never block
    // All permission checks are done in AudioService, all incoming calls are considered "safe"
    // All post* methods are asynchronous

    /*package*/ void onSystemReady() {
        synchronized (mSetModeLock) {
            synchronized (mDeviceStateLock) {
                mAudioModeOwner = mAudioService.getAudioModeOwner();
                mCommunicationStack.setModeOwnerToken(mAudioModeOwner.mToken());
                mBtHelper.onSystemReady();
            }
        }
    }

    /*package*/ void onAudioServerDied() {
        // restore devices
        sendMsgNoDelay(MSG_RESTORE_DEVICES, SENDMSG_REPLACE);
    }

    /*package*/ void setForceUse_Async(int useCase, int config, String eventSource) {
        sendIILMsgNoDelay(MSG_IIL_SET_FORCE_USE, SENDMSG_QUEUE,
                useCase, config, eventSource);
    }

    /*package*/ void toggleHdmiIfConnected_Async() {
        sendMsgNoDelay(MSG_TOGGLE_HDMI, SENDMSG_QUEUE);
    }

    /**
     * Handle BluetoothHeadset intents where the action is one of
     *   {@link BluetoothHeadset#ACTION_ACTIVE_DEVICE_CHANGED} or
     *   {@link BluetoothHeadset#ACTION_AUDIO_STATE_CHANGED}.
     * @param intent the Intent received from BT service
     */
    private void onReceiveBtEvent(@NonNull Intent intent) {
        mBtHelper.onReceiveBtEvent(intent);
    }

    @GuardedBy("mDeviceStateLock")
    /*package*/ void onSetBtScoActiveDevice(BluetoothDevice btDevice, boolean deviceSwitch) {
        if (deviceSwitch && isBluetoothScoActive()) {
            mAudioService.setCallMute(true);
            sendIMsg(MSG_I_MUTE_CALL, SENDMSG_REPLACE,
                    0 /*unmute*/, HS_SWITCH_CALL_UNMUTE_DELAY_MS);
        } else if (btDevice == null) {
            sendIMsg(MSG_I_MUTE_CALL, SENDMSG_REPLACE,
                    0 /*unmute*/, 0 /*delay */);
        }
        mBtHelper.onSetBtScoActiveDevice(btDevice, deviceSwitch);
    }

    /*package*/ void setBluetoothA2dpOn_Async(boolean on, String source) {
        boolean wasOn = mBluetoothA2dpEnabled.getAndSet(on);
        // do not mute music if we do not anticipate a change in A2DP ON state
        sendLMsgNoDelay(wasOn == on
                ? MSG_L_SET_FORCE_BT_A2DP_USE_NO_MUTE : MSG_L_SET_FORCE_BT_A2DP_USE,
                SENDMSG_REPLACE, source);
    }

    /**
     * Turns speakerphone on/off
     * @param on true to enable speakerphone
     * @param eventSource for logging purposes
     */
    /*package*/ void setSpeakerphoneOn(IBinder cb, @NonNull AttributionSource attributionSource,
            boolean on, boolean isPrivileged, String eventSource) {
        if (AudioService.DEBUG_COMM_RTE) {
            Slog.v(TAG, "setSpeakerphoneOn, on: " + on + " uid: " + attributionSource.getUid());
        }
        postSetCommunicationDeviceForClient(
                new CommunicationDeviceInfo(
                        cb,
                        attributionSource,
                        new AudioDeviceAttributes(AudioSystem.DEVICE_OUT_SPEAKER, ""),
                        on,
                        isPrivileged,
                        eventSource));
    }

    private static final long SET_COMMUNICATION_DEVICE_TIMEOUT_MS = 3000;

    /** synchronization for setCommunicationDevice() and getCommunicationDevice */
    private final Object mCommunicationDeviceLock = new Object();
    @GuardedBy("mCommunicationDeviceLock")
    private int mCommunicationDeviceUpdateCount = 0;

    /**
     * Select device for use for communication use cases.
     * @param cb Client binder for death detection
     * @param uid Client uid
     * @param device Device selected or null to unselect.
     * @param eventSource for logging purposes
     * @return false if there is no device and no communication client
     */
    /*package*/ public boolean setCommunicationDevice(IBinder cb,
            @NonNull AttributionSource attributionSource, AudioDeviceInfo device,
            boolean isPrivileged, String eventSource) {
        synchronized (mCommunicationDeviceLock) {
            mCommunicationDeviceUpdateCount++;
            AudioDeviceAttributes deviceAttr =
                    (device != null) ? new AudioDeviceAttributes(device) : null;
            CommunicationDeviceInfo deviceInfo =
                    new CommunicationDeviceInfo(
                            cb,
                            attributionSource,
                            deviceAttr,
                            device != null,
                            isPrivileged,
                            eventSource);
            postSetCommunicationDeviceForClient(deviceInfo);
        }
        return true;
    }

    public void setCommunicationDeviceForSession(@NonNull SessionDeviceRequest deviceRequest) {
        sendLMsgNoDelay(
                MSG_L_SET_COMMUNICATION_DEVICE_FOR_SESSION, SENDMSG_QUEUE, deviceRequest);
    }

    /**
     * Sets or resets the communication device for matching client. If no client matches and the
     * request is to reset for a given device (deviceInfo.mOn == false), the method is a noop.
     * @param deviceInfo information on the device and requester {@link #CommunicationDeviceInfo}
     */
    @GuardedBy("mDeviceStateLock")
    /*package*/ void onSetCommunicationDeviceForClient(CommunicationDeviceInfo deviceInfo) {
        if (AudioService.DEBUG_COMM_RTE) {
            Slog.v(TAG, "onSetCommunicationDeviceForClient: " + deviceInfo);
        }
        if (!deviceInfo.mOn) {
            RouteClient client =
                    mCommunicationStack.getClientForUid(deviceInfo.mAttributionSource.getUid());
            if (client == null || (deviceInfo.mDevice != null
                    && !deviceInfo.mDevice.equals(client.getDevice().orElse(null)))) {
                return;
            }
        }

        AudioDeviceAttributes device = deviceInfo.mOn ? deviceInfo.mDevice : null;
        setCommunicationRouteForClient(
                deviceInfo.mCb,
                deviceInfo.mAttributionSource,
                device,
                deviceInfo.mIsPrivileged,
                deviceInfo.mEventSource);
    }


    @GuardedBy("mDeviceStateLock")
    /*package*/ void setCommunicationRouteForClient(
            IBinder cb, @NonNull AttributionSource attributionSource, AudioDeviceAttributes device,
            boolean isPrivileged, String eventSource) {
        RouteClient existing = mCommunicationStack.getClientForToken(cb).orElse(null);
        if (existing != null && existing.isForModeSession()) {
            Slog.wtf(TAG, "setCommunicationRouteForClient called for mode session client token: "
                    + cb + " eventSource: " + eventSource);
            return;
        }

        if (AudioService.DEBUG_COMM_RTE) {
            Slog.v(TAG, "setCommunicationRouteForClient: device: " + device
                    + ", eventSource: " + eventSource);
        }
        AudioService.sDeviceLogger.enqueue((new EventLogger.StringEvent(
                                        "setCommunicationRouteForClient for uid: "
                                        + attributionSource.getUid()
                                        + " device: " + device + " isPrivileged: " + isPrivileged
                                        + " from API: " + eventSource)).printSlog(ALOGI, TAG));

        final boolean wasBtScoRequested = isBluetoothScoRequested();

        RouteClient client;

        // Save previous client route in case of failure to start BT SCO audio
        AudioDeviceAttributes prevClientDevice = null;
        boolean prevPrivileged = false;
        client = mCommunicationStack.getClientForUid(attributionSource.getUid());
        if (client != null) {
            prevClientDevice = client.getDevice().orElse(null);
            prevPrivileged = client.isPrivileged();
        }

        if (device != null) {
            client = addCommunicationRouteClient(cb, attributionSource, device, isPrivileged);
            if (client == null) {
                Slog.w(TAG, "setCommunicationRouteForClient: could not add client for uid: "
                        + attributionSource.getUid() + " and device: " + device);
            }
        } else {
            client = removeCommunicationRouteClient(cb, true);
        }
        if (client == null) {
            return;
        }

        evaluateScoTransition(wasBtScoRequested, mCommunicationStack.topClient(), eventSource);

        updateCommunicationRoute(eventSource);
    }


    private static final int[] VALID_COMMUNICATION_DEVICE_TYPES = {
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_BUILTIN_EARPIECE,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_HEARING_AID,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_USB_DEVICE,
            AudioDeviceInfo.TYPE_BLE_SPEAKER,
            AudioDeviceInfo.TYPE_LINE_ANALOG,
            AudioDeviceInfo.TYPE_HDMI,
            AudioDeviceInfo.TYPE_AUX_LINE,
            AudioDeviceInfo.TYPE_BUS,
            AudioDeviceInfo.TYPE_BLE_HEARING_AID
    };

    /*package */ static boolean isValidCommunicationDevice(@NonNull AudioDeviceInfo device) {
        Objects.requireNonNull(device, "device must not be null");
        return device.isSink() && isValidCommunicationDeviceType(device.getType());
    }

    private static boolean isValidCommunicationDeviceType(
            @AudioDeviceInfo.AudioDeviceType int deviceType) {
        for (int type : VALID_COMMUNICATION_DEVICE_TYPES) {
            if (deviceType == type) {
                return true;
            }
        }
        return false;
    }


    // check playback or record activity after 6 seconds for UIDs
    private static final int CLIENT_INACTIVITY_DEBOUNCE_MS = 6000;
    private ActivityDebouncer mCommunicationActivityDebouncer;

    /* package */ static List<AudioDeviceInfo> getAvailableCommunicationDevices() {
        ArrayList<AudioDeviceInfo> commDevices = new ArrayList<>();
        AudioDeviceInfo[] allDevices =
                AudioManager.getDevicesStatic(AudioManager.GET_DEVICES_OUTPUTS);
        for (AudioDeviceInfo device : allDevices) {
            if (isValidCommunicationDevice(device)) {
                commDevices.add(device);
            }
        }
        //TODO b/381334864: remove log when fixed
        if (commDevices.stream().filter(d -> d.getType() == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE)
                .findFirst().orElse(null) == null) {
            AudioService.sDeviceLogger.enqueue((new EventLogger.StringEvent(
                    "getAvailableCommunicationDevices: no EARPIECE!")).printSlog(ALOGI, TAG));
        }
        return commDevices;
    }

    /* package */ static List<IAudioModeSession.Route> getAvailableCommunicationRoutes() {
        List<AudioDeviceInfo> devices = getAvailableCommunicationDevices();
        List<IAudioModeSession.Route> routes = new ArrayList<>(devices.size());
        for (AudioDeviceInfo device : devices) {
            if (device.isSink()) {
                toRoute(device).ifPresent(routes::add);
            }
        }
        return routes;
    }

    private @Nullable AudioDeviceInfo getCommunicationDeviceOfType(int type) {
        return getAvailableCommunicationDevices().stream().filter(d -> d.getType() == type)
                .findFirst().orElse(null);
    }

    /**
     * Returns the device currently requested for communication use case.
     * @return AudioDeviceInfo the requested device for communication.
     */
    /* package */ public AudioDeviceInfo getCommunicationDevice() {
        synchronized (mCommunicationDeviceLock) {
            final long start = System.currentTimeMillis();
            long elapsed = 0;
            while (mCommunicationDeviceUpdateCount > 0) {
                try {
                    mCommunicationDeviceLock.wait(
                            SET_COMMUNICATION_DEVICE_TIMEOUT_MS - elapsed);
                } catch (InterruptedException e) {
                    Slog.w(TAG, "Interrupted while waiting for communication device update.");
                }
                elapsed = System.currentTimeMillis() - start;
                if (elapsed >= SET_COMMUNICATION_DEVICE_TIMEOUT_MS) {
                    Slog.e(TAG, "Timeout waiting for communication device update.");
                    // reset counter to avoid sticky out of sync condition
                    mCommunicationDeviceUpdateCount = 0;
                    break;
                }
            }
        }
        synchronized (mDeviceStateLock) {
            return getCommunicationDeviceInt();
        }
    }

    @GuardedBy("mDeviceStateLock")
    private AudioDeviceInfo  getCommunicationDeviceInt() {
        updateActiveCommunicationDevice();
        AudioDeviceInfo device = mActiveCommunicationDevice;
        // make sure we return a valid communication device (i.e. a device that is allowed by
        // setCommunicationDevice()) for consistency.
        if (device != null) {
            // a digital dock is used instead of the speaker in speakerphone mode and should
            // be reflected as such
            if (device.getType() == AudioDeviceInfo.TYPE_DOCK) {
                device = getCommunicationDeviceOfType(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER);
            }
        }
        // Try to default to earpiece when current communication device is not valid. This can
        // happen for instance if no call is active. If no earpiece device is available take the
        // first valid communication device
        if (device == null || !AudioDeviceBroker.isValidCommunicationDevice(device)) {
            device = getCommunicationDeviceOfType(AudioDeviceInfo.TYPE_BUILTIN_EARPIECE);
            if (device == null) {
                List<AudioDeviceInfo> commDevices = getAvailableCommunicationDevices();
                if (!commDevices.isEmpty()) {
                    device = commDevices.get(0);
                }
            }
        }
        return device;
    }

    @GuardedBy("mDeviceStateLock")
    private Optional<IAudioModeSession.Route> getCommunicationRouteInt() {
        return toRoute(getCommunicationDeviceInt());
    }

    /**
     * Updates currently active communication device (mActiveCommunicationDevice).
     */
    @GuardedBy("mDeviceStateLock")
    void updateActiveCommunicationDevice() {
        AudioDeviceAttributes device = preferredCommunicationDevice();
        if (device == null) {
            AudioAttributes attr =
                    AudioProductStrategy.getAudioAttributesForStrategyWithLegacyStreamType(
                            mAudioSystem.getAudioProductStrategies(/* filterInternal*/ true),
                            AudioSystem.STREAM_VOICE_CALL);
            List<AudioDeviceAttributes> devices = mAudioSystem.getDevicesForAttributes(
                    attr, mAudioService.getRootUidForCurrentUser(), false /* forVolume */);
            if (devices.isEmpty()) {
                if (mAudioService.isPlatformVoice()) {
                    Slog.w(TAG,
                            "updateActiveCommunicationDevice(): no device for phone strategy");
                }
                mActiveCommunicationDevice = null;
                return;
            }
            device = devices.get(0);
        }
        mActiveCommunicationDevice = AudioManager.getDeviceInfoFromTypeAndAddress(
                device.getType(), device.getAddress());
    }

    /**
     * Indicates if the device which type is passed as argument is currently resquested to be used
     * for communication.
     * @param deviceType the device type the query applies to.
     * @return true if this device type is requested for communication.
     */
    private boolean isDeviceRequestedForCommunication(
            @AudioDeviceInfo.AudioDeviceType int deviceType) {
        synchronized (mDeviceStateLock) {
            return mCommunicationStack.topClient()
                    .flatMap(x -> x.getDevice())
                    .map(x -> x.getType() == deviceType)
                    .orElse(false);
        }
    }

    /**
     * Indicates if the device which type is passed as argument is currently either resquested
     * to be used for communication or selected for an other reason (e.g bluetooth SCO audio
     * is active for SCO device).
     * @param deviceType the device type the query applies to.
     * @return true if this device type is requested for communication.
     */
    private boolean isDeviceOnForCommunication(
            @AudioDeviceInfo.AudioDeviceType int deviceType) {
        synchronized (mDeviceStateLock) {
            AudioDeviceAttributes device = preferredCommunicationDevice();
            return device != null && device.getType() == deviceType;
        }
    }

    /**
     * Indicates if the device which type is passed as argument is active for communication.
     * Active means not only currently used by audio policy manager for communication strategy
     * but also explicitly requested for use by communication strategy.
     * @param deviceType the device type the query applies to.
     * @return true if this device type is requested for communication.
     */
    private boolean isDeviceActiveForCommunication(
            @AudioDeviceInfo.AudioDeviceType int deviceType) {
        return mActiveCommunicationDevice != null
                && mActiveCommunicationDevice.getType() == deviceType
                && mPreferredCommunicationDevice != null
                && mPreferredCommunicationDevice.getType() == deviceType;
    }

    /**
     * Indicates if preferred route selection for communication is speakerphone.
     * @return true if speakerphone is active, false otherwise.
     */
    /*package*/ boolean isSpeakerphoneOn() {
        return isDeviceOnForCommunication(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER);
    }

    private boolean isSpeakerphoneActive() {
        return isDeviceActiveForCommunication(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER);
    }

    /**
     * Helper method on top of isDeviceRequestedForCommunication() indicating if
     * Bluetooth SCO ON is currently requested or not.
     * @return true if Bluetooth SCO ON is requested, false otherwise.
     */
    /*package*/ boolean isBluetoothScoRequested() {
        return isDeviceRequestedForCommunication(AudioDeviceInfo.TYPE_BLUETOOTH_SCO);
    }

    /**
     * Helper method on top of isBluetoothScoRequested() returning the Attribution Source of the
     * BT SCO route request owner or null if SCO is not requested.
     * @return the AttributionSource of the BT SCO route request owner of null.
     */
    @GuardedBy("mDeviceStateLock")
    /*package*/ @Nullable AttributionSource bluetoothScoRequestOwnerAttributionSource() {
        if (!isBluetoothScoRequested()) {
            return null;
        }
        return mCommunicationStack.topClient().map(x -> x.getAttributionSource()).orElse(null);
    }

    private static int safeUidFromAttributionSource(AttributionSource attributionSource) {
        return (attributionSource != null) ? attributionSource.getUid() : -1;
    }

    /**
     * Helper method on top of isDeviceRequestedForCommunication() indicating if
     * Bluetooth LE Audio communication device is currently requested or not.
     * @return true if Bluetooth LE Audio device is requested, false otherwise.
     */
    /*package*/ boolean isBluetoothLeAudioRequested() {
        return isDeviceRequestedForCommunication(AudioDeviceInfo.TYPE_BLE_HEADSET)
                || isDeviceRequestedForCommunication(AudioDeviceInfo.TYPE_BLE_SPEAKER)
                || isDeviceRequestedForCommunication(AudioDeviceInfo.TYPE_BLE_HEARING_AID);
    }

    /**
     * Indicates if preferred route selection for communication is Bluetooth SCO.
     * @return true if Bluetooth SCO is preferred , false otherwise.
     */
    /*package*/ boolean isBluetoothScoOn() {
        return isDeviceOnForCommunication(AudioDeviceInfo.TYPE_BLUETOOTH_SCO);
    }

    private boolean isBluetoothScoActive() {
        return isDeviceActiveForCommunication(AudioDeviceInfo.TYPE_BLUETOOTH_SCO);
    }

    /*package*/ boolean isBluetoothBleHeadsetActive() {
        return isDeviceActiveForCommunication(AudioDeviceInfo.TYPE_BLE_HEADSET);
    }

    /*package*/ boolean isBluetoothLeAudioActive() {
        return isBluetoothBleHeadsetActive()
                || isBluetoothBleSpeakerActive()
                || isBluetoothBleHearingAidActive();
    }

    private boolean isBluetoothBleSpeakerActive() {
        return isDeviceActiveForCommunication(AudioDeviceInfo.TYPE_BLE_SPEAKER);
    }

    private boolean isBluetoothBleHearingAidActive() {
        return isDeviceActiveForCommunication(AudioDeviceInfo.TYPE_BLE_HEARING_AID);
    }

    private boolean isBluetoothHaActive() {
        return isDeviceActiveForCommunication(AudioDeviceInfo.TYPE_HEARING_AID);
    }

    /*package*/ boolean isDeviceConnected(@NonNull AudioDeviceAttributes device) {
        synchronized (mDeviceStateLock) {
            return mDeviceInventory.isDeviceConnected(device);
        }
    }

    /*package*/ void setWiredDeviceConnectionState(AudioDeviceAttributes attributes,
            @AudioService.ConnectionState int state, String caller) {
        //TODO move logging here just like in setBluetooth* methods
        synchronized (mDeviceStateLock) {
            mDeviceInventory.setWiredDeviceConnectionState(attributes, state, caller);
        }
    }

    /*package*/ void setTestDeviceConnectionState(@NonNull AudioDeviceAttributes device,
            @AudioService.ConnectionState int state) {
        synchronized (mDeviceStateLock) {
            mDeviceInventory.setTestDeviceConnectionState(device, state);
        }
    }

    /*package*/ static final class BleVolumeInfo {
        final int mIndex;
        final int mMaxIndex;
        final int mStreamType;

        BleVolumeInfo(int index, int maxIndex, int streamType) {
            mIndex = index;
            mMaxIndex = maxIndex;
            mStreamType = streamType;
        }
    };

    /*package*/ static final class BtDeviceChangedData {
        final @Nullable BluetoothDevice mNewDevice;
        final @Nullable BluetoothDevice mPreviousDevice;
        final @NonNull BluetoothProfileConnectionInfo mInfo;
        final @NonNull String mEventSource;

        BtDeviceChangedData(@Nullable BluetoothDevice newDevice,
                @Nullable BluetoothDevice previousDevice,
                @NonNull BluetoothProfileConnectionInfo info, @NonNull String eventSource) {
            mNewDevice = newDevice;
            mPreviousDevice = previousDevice;
            mInfo = info;
            mEventSource = eventSource;
        }

        @Override
        public String toString() {
            return "BtDeviceChangedData profile=" + BluetoothProfile.getProfileName(
                    mInfo.getProfile())
                + ", switch device: [" + mPreviousDevice + "] -> [" + mNewDevice + "]";
        }
    }

    /*package*/ static final class BtDeviceInfo {
        final @NonNull BluetoothDevice mDevice;
        final @AudioService.BtProfileConnectionState int mState;
        final @AudioService.BtProfile int mProfile;
        final boolean mSupprNoisy;
        final int mVolume;
        final boolean mIsLeOutput;
        final @NonNull String mEventSource;
        final int mAudioSystemDevice;
        final int mMusicDevice;
        final boolean mIsDeviceSwitch;

        BtDeviceInfo(@NonNull BtDeviceChangedData d, @NonNull BluetoothDevice device, int state,
                    int audioDevice, @AudioSystem.AudioFormatNativeEnumForBtCodec int codec) {
            mDevice = device;
            mState = state;
            mProfile = d.mInfo.getProfile();
            mSupprNoisy = d.mInfo.isSuppressNoisyIntent();
            mVolume = d.mInfo.getVolume();
            mIsLeOutput = d.mInfo.isLeOutput();
            mEventSource = d.mEventSource;
            mAudioSystemDevice = audioDevice;
            mMusicDevice = AudioSystem.DEVICE_NONE;
            mIsDeviceSwitch = optimizeBtDeviceSwitch()
                    && d.mNewDevice != null && d.mPreviousDevice != null;
        }

        // constructor used by AudioDeviceBroker to search similar message
        BtDeviceInfo(@NonNull BluetoothDevice device, int profile) {
            mDevice = device;
            mProfile = profile;
            mEventSource = "";
            mMusicDevice = AudioSystem.DEVICE_NONE;
            mAudioSystemDevice = 0;
            mState = 0;
            mSupprNoisy = false;
            mVolume = -1;
            mIsLeOutput = false;
            mIsDeviceSwitch = false;
        }

        // constructor used by AudioDeviceInventory when config change failed
        BtDeviceInfo(@NonNull BluetoothDevice device, int profile, int state, int musicDevice,
                    int audioSystemDevice) {
            mDevice = device;
            mProfile = profile;
            mEventSource = "";
            mMusicDevice = musicDevice;
            mAudioSystemDevice = audioSystemDevice;
            mState = state;
            mSupprNoisy = false;
            mVolume = -1;
            mIsLeOutput = false;
            mIsDeviceSwitch = false;
        }

        BtDeviceInfo(@NonNull BtDeviceInfo src, int state) {
            mDevice = src.mDevice;
            mState = state;
            mProfile = src.mProfile;
            mSupprNoisy = src.mSupprNoisy;
            mVolume = src.mVolume;
            mIsLeOutput = src.mIsLeOutput;
            mEventSource = src.mEventSource;
            mAudioSystemDevice = src.mAudioSystemDevice;
            mMusicDevice = src.mMusicDevice;
            mIsDeviceSwitch = false;
        }

        // redefine equality op so we can match messages intended for this device
        @Override
        public boolean equals(Object o) {
            if (o == null) {
                return false;
            }
            if (this == o) {
                return true;
            }
            if (o instanceof BtDeviceInfo) {
                return mProfile == ((BtDeviceInfo) o).mProfile
                    && mDevice.equals(((BtDeviceInfo) o).mDevice);
            }
            return false;
        }

        @Override
        public int hashCode() {
            // only hashing on the fields used in equals()
            return Objects.hash(mProfile, mDevice);
        }

        @Override
        public String toString() {
            return "BtDeviceInfo: device=" + mDevice.toString()
                            + " state=" + mState
                            + " prof=" + mProfile
                            + " supprNoisy=" + mSupprNoisy
                            + " volume=" + mVolume
                            + " isLeOutput=" + mIsLeOutput
                            + " eventSource=" + mEventSource
                            + " audioSystemDevice=" + AudioSystem.getDeviceName(mAudioSystemDevice)
                            + " musicDevice=" + mMusicDevice
                            + " isDeviceSwitch=" + mIsDeviceSwitch;
        }
    }

    /*package*/ BtDeviceInfo createBtDeviceInfo(@NonNull BtDeviceChangedData d,
            @NonNull BluetoothDevice device, int state) {
        int audioDevice = mBtHelper.getTypeFromProfile(
                d.mInfo.getProfile(), d.mInfo.isLeOutput(), device);
        return new BtDeviceInfo(d, device, state, audioDevice, AudioSystem.AUDIO_FORMAT_DEFAULT);
    }

    private void btMediaMetricRecord(@NonNull BluetoothDevice device, String state,
            @NonNull BtDeviceChangedData data) {
        final String name = TextUtils.emptyIfNull(device.getName());
        new MediaMetrics.Item(MediaMetrics.Name.AUDIO_DEVICE + MediaMetrics.SEPARATOR
                + "queueOnBluetoothActiveDeviceChanged")
            .set(MediaMetrics.Property.STATE, state)
            .set(MediaMetrics.Property.STATUS, data.mInfo.getProfile())
            .set(MediaMetrics.Property.NAME, name)
            .record();
    }

    /**
     * will block on mDeviceStateLock, which is held during an A2DP (dis) connection
     * not just a simple message post
     * @param data struct with the (dis)connection information
     */
    /*package*/ void queueOnBluetoothActiveDeviceChanged(@NonNull BtDeviceChangedData data) {
        if (data.mPreviousDevice != null
                && data.mPreviousDevice.equals(data.mNewDevice)) {
            final String name = TextUtils.emptyIfNull(data.mNewDevice.getName());
            new MediaMetrics.Item(MediaMetrics.Name.AUDIO_DEVICE + MediaMetrics.SEPARATOR
                    + "queueOnBluetoothActiveDeviceChanged_update")
                    .set(MediaMetrics.Property.NAME, name)
                    .set(MediaMetrics.Property.STATUS, data.mInfo.getProfile())
                    .record();
            postBluetoothDeviceConfigChange(data);
        } else {
            if (data.mPreviousDevice != null) {
                btMediaMetricRecord(data.mPreviousDevice, MediaMetrics.Value.DISCONNECTED, data);
            }
            if (data.mNewDevice != null) {
                btMediaMetricRecord(data.mNewDevice, MediaMetrics.Value.CONNECTED, data);
            }
            postBluetoothDeviceConnectionChange(data);
        }
    }

    // Lock protecting state variable related to Bluetooth audio state
    private final Object mBluetoothAudioStateLock = new Object();

    // The following two variables are always false under AMSCO, so they should not be relied on at
    // all for that code path
    // Current Bluetooth SCO audio active state indicated by BtHelper via setBluetoothScoOn().
    @GuardedBy("mBluetoothAudioStateLock")
    private boolean mBluetoothScoOn;
    // value of BT_SCO parameter currently applied to audio HAL.
    @GuardedBy("mBluetoothAudioStateLock")
    private boolean mBluetoothScoOnApplied;

    // A2DP suspend state requested by AudioManager.setA2dpSuspended() API.
    @GuardedBy("mBluetoothAudioStateLock")
    private boolean mBluetoothA2dpSuspendedExt;
    // A2DP suspend state requested by AudioDeviceInventory.
    @GuardedBy("mBluetoothAudioStateLock")
    private boolean mBluetoothA2dpSuspendedInt;
    // value of BT_A2dpSuspendedSCO parameter currently applied to audio HAL.

    @GuardedBy("mBluetoothAudioStateLock")
    private boolean mBluetoothA2dpSuspendedApplied;

    // LE Audio suspend state requested by AudioManager.setLeAudioSuspended() API.
    @GuardedBy("mBluetoothAudioStateLock")
    private boolean mBluetoothLeSuspendedExt;
    // LE Audio suspend state requested by AudioDeviceInventory.
    @GuardedBy("mBluetoothAudioStateLock")
    private boolean mBluetoothLeSuspendedInt;
    // value of LeAudioSuspended parameter currently applied to audio HAL.
    @GuardedBy("mBluetoothAudioStateLock")
    private boolean mBluetoothLeSuspendedApplied;

    private void initAudioHalBluetoothState() {
        synchronized (mBluetoothAudioStateLock) {
            mBluetoothScoOnApplied = false;
            mBluetoothA2dpSuspendedApplied = false;
            mBluetoothLeSuspendedApplied = false;
            reapplyAudioHalBluetoothState();
        }
    }

    @GuardedBy("mBluetoothAudioStateLock")
    private void updateAudioHalBluetoothState() {
        if (mBluetoothScoOn != mBluetoothScoOnApplied) {
            if (AudioService.DEBUG_COMM_RTE) {
                Slog.v(TAG, "updateAudioHalBluetoothState() mBluetoothScoOn: "
                        + mBluetoothScoOn + ", mBluetoothScoOnApplied: " + mBluetoothScoOnApplied);
            }
            if (mBluetoothScoOn) {
                if (!mBluetoothA2dpSuspendedApplied) {
                    AudioSystem.setParameters("A2dpSuspended=true");
                    mBluetoothA2dpSuspendedApplied = true;
                }
                if (!mBluetoothLeSuspendedApplied) {
                    AudioSystem.setParameters("LeAudioSuspended=true");
                    mBluetoothLeSuspendedApplied = true;
                }
                AudioSystem.setParameters("BT_SCO=on");
            } else {
                AudioSystem.setParameters("BT_SCO=off");
            }
            mBluetoothScoOnApplied = mBluetoothScoOn;
        }
        if (!mBluetoothScoOnApplied) {
            if ((mBluetoothA2dpSuspendedExt || mBluetoothA2dpSuspendedInt)
                    != mBluetoothA2dpSuspendedApplied) {
                if (AudioService.DEBUG_COMM_RTE) {
                    Slog.v(TAG, "updateAudioHalBluetoothState() mBluetoothA2dpSuspendedExt: "
                            + mBluetoothA2dpSuspendedExt
                            + ", mBluetoothA2dpSuspendedInt: " + mBluetoothA2dpSuspendedInt
                            + ", mBluetoothA2dpSuspendedApplied: "
                            + mBluetoothA2dpSuspendedApplied);
                }
                mBluetoothA2dpSuspendedApplied =
                        mBluetoothA2dpSuspendedExt || mBluetoothA2dpSuspendedInt;
                if (mBluetoothA2dpSuspendedApplied) {
                    AudioSystem.setParameters("A2dpSuspended=true");
                } else {
                    AudioSystem.setParameters("A2dpSuspended=false");
                }
            }
            if ((mBluetoothLeSuspendedExt || mBluetoothLeSuspendedInt)
                    != mBluetoothLeSuspendedApplied) {
                if (AudioService.DEBUG_COMM_RTE) {
                    Slog.v(TAG, "updateAudioHalBluetoothState() mBluetoothLeSuspendedExt: "
                            + mBluetoothLeSuspendedExt
                            + ", mBluetoothLeSuspendedInt: " + mBluetoothLeSuspendedInt
                            + ", mBluetoothLeSuspendedApplied: " + mBluetoothLeSuspendedApplied);
                }
                mBluetoothLeSuspendedApplied =
                        mBluetoothLeSuspendedExt || mBluetoothLeSuspendedInt;
                if (mBluetoothLeSuspendedApplied) {
                    AudioSystem.setParameters("LeAudioSuspended=true");
                } else {
                    AudioSystem.setParameters("LeAudioSuspended=false");
                }
            }
        }
    }

    @GuardedBy("mBluetoothAudioStateLock")
    private void reapplyAudioHalBluetoothState() {
        if (AudioService.DEBUG_COMM_RTE) {
            Slog.v(TAG, "reapplyAudioHalBluetoothState() mBluetoothScoOnApplied: "
                    + mBluetoothScoOnApplied + ", mBluetoothA2dpSuspendedApplied: "
                    + mBluetoothA2dpSuspendedApplied + ", mBluetoothLeSuspendedApplied: "
                    + mBluetoothLeSuspendedApplied);
        }
        // Note: the order of parameters is important.
        if (mBluetoothScoOnApplied) {
            AudioSystem.setParameters("A2dpSuspended=true");
            AudioSystem.setParameters("LeAudioSuspended=true");
            AudioSystem.setParameters("BT_SCO=on");
            mBluetoothA2dpSuspendedApplied = true;
            mBluetoothLeSuspendedApplied = true;
        } else {
            AudioSystem.setParameters("BT_SCO=off");
            if (mBluetoothA2dpSuspendedApplied) {
                AudioSystem.setParameters("A2dpSuspended=true");
            } else {
                AudioSystem.setParameters("A2dpSuspended=false");
            }
            if (mBluetoothLeSuspendedApplied) {
                AudioSystem.setParameters("LeAudioSuspended=true");
            } else {
                AudioSystem.setParameters("LeAudioSuspended=false");
            }
        }
    }

    @GuardedBy("mDeviceStateLock")
    /*package*/ void setBluetoothScoOn(boolean on, String eventSource) {
        synchronized (mBluetoothAudioStateLock) {
            Slog.i(TAG, "setBluetoothScoOn: " + on + ", mBluetoothScoOn: "
                    + mBluetoothScoOn + ", from: " + eventSource);
            if (!mScoManagedByAudio) {
                mBluetoothScoOn = on;
                updateAudioHalBluetoothState();
                postUpdateCommunicationRouteClient(eventSource);
            }
            if (on) {
                sendIMsg(MSG_I_MUTE_CALL, SENDMSG_REPLACE,
                        0 /*unmute*/, 0);
            }
        }
    }

    /*package*/ void setA2dpSuspended(boolean enable, boolean internal, String eventSource) {
        synchronized (mBluetoothAudioStateLock) {
            if (AudioService.DEBUG_COMM_RTE) {
                Slog.v(TAG, "setA2dpSuspended source: " + eventSource + ", enable: "
                        + enable + ", internal: " + internal
                        + ", mBluetoothA2dpSuspendedInt: " + mBluetoothA2dpSuspendedInt
                        + ", mBluetoothA2dpSuspendedExt: " + mBluetoothA2dpSuspendedExt);
            }
            if (internal) {
                mBluetoothA2dpSuspendedInt = enable;
            } else {
                mBluetoothA2dpSuspendedExt = enable;
            }
            updateAudioHalBluetoothState();
        }
    }

    /*package*/ void clearA2dpSuspended(boolean internalOnly) {
        if (AudioService.DEBUG_COMM_RTE) {
            Slog.v(TAG, "clearA2dpSuspended, internalOnly: " + internalOnly);
        }
        synchronized (mBluetoothAudioStateLock) {
            mBluetoothA2dpSuspendedInt = false;
            if (!internalOnly) {
                mBluetoothA2dpSuspendedExt = false;
            }
            updateAudioHalBluetoothState();
        }
    }

    /*package*/ void setLeAudioSuspended(boolean enable, boolean internal, String eventSource) {
        synchronized (mBluetoothAudioStateLock) {
            if (AudioService.DEBUG_COMM_RTE) {
                Slog.v(TAG, "setLeAudioSuspended source: " + eventSource + ", enable: "
                        + enable + ", internal: " + internal
                        + ", mBluetoothLeSuspendedInt: " + mBluetoothA2dpSuspendedInt
                        + ", mBluetoothLeSuspendedExt: " + mBluetoothA2dpSuspendedExt);
            }
            if (internal) {
                mBluetoothLeSuspendedInt = enable;
            } else {
                mBluetoothLeSuspendedExt = enable;
            }
            updateAudioHalBluetoothState();
        }
    }

    /*package*/ void clearLeAudioSuspended(boolean internalOnly) {
        if (AudioService.DEBUG_COMM_RTE) {
            Slog.v(TAG, "clearLeAudioSuspended, internalOnly: " + internalOnly);
        }
        synchronized (mBluetoothAudioStateLock) {
            mBluetoothLeSuspendedInt = false;
            if (!internalOnly) {
                mBluetoothLeSuspendedExt = false;
            }
            updateAudioHalBluetoothState();
        }
    }

    /*package*/ AudioRoutesInfo startWatchingRoutes(IAudioRoutesObserver observer) {
        synchronized (mDeviceStateLock) {
            return mDeviceInventory.startWatchingRoutes(observer);
        }
    }

    /*package*/ AudioRoutesInfo getCurAudioRoutes() {
        synchronized (mDeviceStateLock) {
            return mDeviceInventory.getCurAudioRoutes();
        }
    }

    /*package*/ boolean isBluetoothA2dpOn() {
        return mBluetoothA2dpEnabled.get();
    }

    /*package*/ void postSetAvrcpAbsoluteVolumeIndex(int index) {
        sendIMsgNoDelay(MSG_I_SET_AVRCP_ABSOLUTE_VOLUME, SENDMSG_REPLACE, index);
    }

    /*package*/ void postSetHearingAidVolumeIndex(int index, int streamType) {
        sendIIMsgNoDelay(MSG_II_SET_HEARING_AID_VOLUME, SENDMSG_REPLACE, index, streamType);
    }

     /*package*/ void postSetLeAudioVolumeIndex(int index, int maxIndex, int streamType) {
        BleVolumeInfo info = new BleVolumeInfo(index, maxIndex, streamType);
        sendLMsgNoDelay(MSG_II_SET_LE_AUDIO_OUT_VOLUME, SENDMSG_REPLACE, info);
    }

    /*package*/ void postSetModeOwner(int mode, int pid, int uid, IBinder token, boolean signal) {
        sendLMsgNoDelay(signal ? MSG_L_SET_MODE_OWNER_SIGNAL : MSG_L_SET_MODE_OWNER,
                SENDMSG_REPLACE, new AudioModeInfo(mode, pid, uid, token));
    }

    /*package*/ void postBluetoothDeviceConfigChange(@NonNull BtDeviceChangedData data) {
        sendLMsgNoDelay(MSG_L_BLUETOOTH_DEVICE_CONFIG_CHANGE, SENDMSG_QUEUE, data);
    }

    /*package*/ void postBluetoothDeviceConnectionChange(@NonNull BtDeviceChangedData data) {
        sendLMsgNoDelay(MSG_L_BT_ACTIVE_DEVICE_CHANGE_EXT, SENDMSG_QUEUE, data);
    }

    /*package*/ void postCsisConnectionState(@NonNull CsisConnectionState state) {
        sendLMsgNoDelay(MSG_IL_CSIS_CONNECTION_STATE, SENDMSG_QUEUE, state);
    }

    /*package*/ void postBluetoothHfpAudioDisconnected(BluetoothDevice device, int reason) {
        sendILMsgNoDelay(MSG_IL_BT_HFP_AUDIO_DISCONNECTED, SENDMSG_QUEUE, reason, device);
    }

    /*package*/ void startBluetoothScoForClient(IBinder cb,
            @NonNull AttributionSource attributionSource, boolean isPrivileged,
            @NonNull String eventSource) {
        if (AudioService.DEBUG_COMM_RTE) {
            Slog.v(TAG, "startBluetoothScoForClient, uid: " + attributionSource.getUid());
        }
        postSetCommunicationDeviceForClient(
                new CommunicationDeviceInfo(
                        cb,
                        attributionSource,
                        new AudioDeviceAttributes(AudioSystem.DEVICE_OUT_BLUETOOTH_SCO, ""),
                        true,
                        isPrivileged,
                        eventSource));
    }

    /*package*/ void stopBluetoothScoForClient(IBinder cb,
            @NonNull AttributionSource attributionSource, boolean isPrivileged,
            @NonNull String eventSource) {
        if (AudioService.DEBUG_COMM_RTE) {
            Slog.v(TAG, "stopBluetoothScoForClient, uid: " + attributionSource.getUid());
        }
        postSetCommunicationDeviceForClient(
                new CommunicationDeviceInfo(
                        cb,
                        attributionSource,
                        new AudioDeviceAttributes(AudioSystem.DEVICE_OUT_BLUETOOTH_SCO, ""),
                        false,
                        isPrivileged,
                        eventSource));
    }


    /*package*/ int setPreferredDevicesForStrategySync(int strategy,
            @NonNull List<AudioDeviceAttributes> devices) {
        return mDeviceInventory.setPreferredDevicesForStrategyAndSave(strategy, devices);
    }

    /*package*/ List<AudioDeviceAttributes> getPreferredDevicesForStrategy(int strategy) {
        return mDeviceInventory.getPreferredDevicesForStrategy(strategy);
    }

    public @Nullable AudioDeviceAttributes getPreferredCommunicationDeviceAttributes() {
        if (mCommunicationStrategyId == -1) {
            initRoutingStrategyIds();
        }
        List<AudioDeviceAttributes> devices =
                mDeviceInventory.getExternalPreferredDevicesForStrategy(mCommunicationStrategyId);
        if (devices != null && !devices.isEmpty()) {
            return devices.get(0);
        }
        return null;
    }

    public Optional<IAudioModeSession.Route> getPreferredCommunicationRoute() {
        AudioDeviceAttributes attr = getPreferredCommunicationDeviceAttributes();
        return toRoute(attr);
    }

    /*package*/ int removePreferredDevicesForStrategySync(int strategy) {
        return mDeviceInventory.removePreferredDevicesForStrategyAndSave(strategy);
    }

    /*package*/ int setDeviceAsNonDefaultForStrategySync(int strategy,
            @NonNull AudioDeviceAttributes device) {
        return mDeviceInventory.setDeviceAsNonDefaultForStrategyAndSave(strategy, device);
    }

    /*package*/ int removeDeviceAsNonDefaultForStrategySync(int strategy,
            @NonNull AudioDeviceAttributes device) {
        return mDeviceInventory.removeDeviceAsNonDefaultForStrategyAndSave(strategy, device);
    }

    /*package*/ void registerStrategyPreferredDevicesDispatcher(
            @NonNull IStrategyPreferredDevicesDispatcher dispatcher, boolean isPrivileged) {
        mDeviceInventory.registerStrategyPreferredDevicesDispatcher(dispatcher, isPrivileged);
    }

    /*package*/ void unregisterStrategyPreferredDevicesDispatcher(
            @NonNull IStrategyPreferredDevicesDispatcher dispatcher) {
        mDeviceInventory.unregisterStrategyPreferredDevicesDispatcher(dispatcher);
    }

    /*package*/ void registerStrategyNonDefaultDevicesDispatcher(
            @NonNull IStrategyNonDefaultDevicesDispatcher dispatcher, boolean isPrivileged) {
        mDeviceInventory.registerStrategyNonDefaultDevicesDispatcher(dispatcher, isPrivileged);
    }

    /*package*/ void unregisterStrategyNonDefaultDevicesDispatcher(
            @NonNull IStrategyNonDefaultDevicesDispatcher dispatcher) {
        mDeviceInventory.unregisterStrategyNonDefaultDevicesDispatcher(dispatcher);
    }

    /*package*/ int setPreferredDevicesForCapturePresetSync(int capturePreset,
            @NonNull List<AudioDeviceAttributes> devices) {
        return mDeviceInventory.setPreferredDevicesForCapturePresetAndSave(capturePreset, devices);
    }

    /*package*/ int clearPreferredDevicesForCapturePresetSync(int capturePreset) {
        return mDeviceInventory.clearPreferredDevicesForCapturePresetAndSave(capturePreset);
    }

    /*package*/ void registerCapturePresetDevicesRoleDispatcher(
            @NonNull ICapturePresetDevicesRoleDispatcher dispatcher, boolean isPrivileged) {
        mDeviceInventory.registerCapturePresetDevicesRoleDispatcher(dispatcher, isPrivileged);
    }

    /*package*/ void unregisterCapturePresetDevicesRoleDispatcher(
            @NonNull ICapturePresetDevicesRoleDispatcher dispatcher) {
        mDeviceInventory.unregisterCapturePresetDevicesRoleDispatcher(dispatcher);
    }

    /* package */ List<AudioDeviceAttributes> anonymizeAudioDeviceAttributesListUnchecked(
            List<AudioDeviceAttributes> devices) {
        return mAudioService.anonymizeAudioDeviceAttributesListUnchecked(devices);
    }

    /*package*/ void registerCommunicationDeviceDispatcher(
            @NonNull ICommunicationDeviceDispatcher dispatcher) {
        mCommDevDispatchers.register(dispatcher);
    }

    /*package*/ void unregisterCommunicationDeviceDispatcher(
            @NonNull ICommunicationDeviceDispatcher dispatcher) {
        mCommDevDispatchers.unregister(dispatcher);
    }

    // Monitoring of communication device
    final RemoteCallbackList<ICommunicationDeviceDispatcher> mCommDevDispatchers =
            new RemoteCallbackList<ICommunicationDeviceDispatcher>();

    // portId of the device currently selected for communication: avoids broadcasting changes
    // when same communication route is applied
    @GuardedBy("mDeviceStateLock")
    int mCurCommunicationPortId = -1;

    @GuardedBy("mDeviceStateLock")
    private void dispatchCommunicationDevice() {
        AudioDeviceInfo device = getCommunicationDeviceInt();
        int portId = device != null ? device.getId() : 0;
        if (portId == mCurCommunicationPortId) {
            return;
        }
        mCurCommunicationPortId = portId;

        @BtCommDeviceActiveType int btCommDeviceActiveType = 0;
        if (isBluetoothScoActive()) {
            btCommDeviceActiveType = BT_COMM_DEVICE_ACTIVE_SCO;
        } else if (isBluetoothBleHeadsetActive()) {
            btCommDeviceActiveType = BT_COMM_DEVICE_ACTIVE_BLE_HEADSET;
        } else if (isBluetoothBleSpeakerActive()) {
            btCommDeviceActiveType = BT_COMM_DEVICE_ACTIVE_BLE_SPEAKER;
        } else if (isBluetoothBleHearingAidActive()) {
            btCommDeviceActiveType = BT_COMM_DEVICE_ACTIVE_BLE_HEARING_AID;
        } else if (equalScoHaVcIndexRange() && isBluetoothHaActive()) {
            btCommDeviceActiveType = BT_COMM_DEVICE_ACTIVE_HA;
        }
        mAudioService.updateBtCommDeviceActive(btCommDeviceActiveType);


        AudioService.sDeviceLogger.enqueue((new EventLogger.StringEvent(
                "Dispatch onCommunicationDeviceChanged: "
                + device)).printSlog(ALOGI, TAG));

        final int nbDispatchers = mCommDevDispatchers.beginBroadcast();
        for (int i = 0; i < nbDispatchers; i++) {
            try {
                mCommDevDispatchers.getBroadcastItem(i)
                        .dispatchCommunicationDeviceChanged(portId);
            } catch (RemoteException e) {
                Slog.e(TAG, "dispatchCommunicationDevice error", e);
            }
        }
        mCommDevDispatchers.finishBroadcast();
    }


    //---------------------------------------------------------------------
    // Communication with (to) AudioService
    //TODO check whether the AudioService methods are candidates to move here
    /*package*/ void postAccessoryPlugMediaUnmute(int device) {
        mAudioService.postAccessoryPlugMediaUnmute(device);
    }

    /*package*/ int getVolumeForDeviceIgnoreMute(int streamType, int device) {
        return mAudioService.getVolumeForDevice(streamType, device).first;
    }

    /*package*/ int getMaxVssVolumeForStream(int streamType) {
        return mAudioService.getMaxVssVolumeForStream(streamType);
    }

    /*package*/ int getDeviceForStream(int streamType) {
        return mAudioService.getDeviceForStream(streamType);
    }

    /*package*/ void postApplyVolumeOnDevice(int streamType, int device, String caller) {
        mAudioService.postApplyVolumeOnDevice(streamType, device, caller);
    }

    /*package*/ void postSetVolumeIndexOnDevice(int streamType, int vssVolIndex, int device,
                                                String caller) {
        mAudioService.postSetVolumeIndexOnDevice(streamType, vssVolIndex, device, caller);
    }

    /*packages*/ void postObserveDevicesForAllStreams() {
        mAudioService.postObserveDevicesForAllStreams();
    }

    /*package*/ boolean isInCommunication() {
        return mAudioService.isInCommunication();
    }

    /*package*/ boolean hasMediaDynamicPolicy() {
        return mAudioService.hasMediaDynamicPolicy();
    }

    /*package*/ ContentResolver getContentResolver() {
        return mAudioService.getContentResolver();
    }

    /*package*/ void checkMusicActive(int deviceType, String caller) {
        mAudioService.checkMusicActive(deviceType, caller);
    }

    /*package*/ void checkVolumeCecOnHdmiConnection(
            @AudioService.ConnectionState  int state, String caller) {
        mAudioService.postCheckVolumeCecOnHdmiConnection(state, caller);
    }

    /*package*/ boolean hasAudioFocusUsers() {
        return mAudioService.hasAudioFocusUsers();
    }

    /*package*/ void postInitSpatializerHeadTrackingSensors() {
        mAudioService.postInitSpatializerHeadTrackingSensors();
    }

    //---------------------------------------------------------------------
    // Message handling on behalf of helper classes.
    // Each of these methods posts a message to mBrokerHandler message queue.
    /*package*/ void postBroadcastScoConnectionState(int state) {
        sendIMsgNoDelay(MSG_I_BROADCAST_BT_CONNECTION_STATE, SENDMSG_QUEUE, state);
    }

    /*package*/ void postBroadcastBecomingNoisy() {
        sendMsgNoDelay(MSG_BROADCAST_AUDIO_BECOMING_NOISY, SENDMSG_REPLACE);
    }

    /*package*/ void postBluetoothActiveDevice(BtDeviceInfo info, int delay) {
        if (info.mProfile == BluetoothProfile.LE_AUDIO
                && info.mState == BluetoothProfile.STATE_DISCONNECTED
                && info.mIsDeviceSwitch
                && isBluetoothLeAudioRequested()) {
            sendIMsg(MSG_I_MUTE_CALL, SENDMSG_REPLACE,
                    1 /*mute*/, delay);
            sendIMsg(MSG_I_MUTE_CALL, SENDMSG_QUEUE,
                    0 /*unmute*/, delay + HS_SWITCH_CALL_UNMUTE_DELAY_MS);
        }
        sendLMsg(MSG_L_SET_BT_ACTIVE_DEVICE, SENDMSG_QUEUE, info, delay);
    }

    /*package*/ void postSetWiredDeviceConnectionState(
            AudioDeviceInventory.WiredDeviceConnectionState connectionState, int delay) {
        sendLMsg(MSG_L_SET_WIRED_DEVICE_CONNECTION_STATE, SENDMSG_QUEUE, connectionState, delay);
    }

    /*package*/ void postBtProfileDisconnected(int profile) {
        sendIMsgNoDelay(MSG_I_BT_SERVICE_DISCONNECTED_PROFILE, SENDMSG_QUEUE, profile);
    }

    /*package*/ void postBtProfileConnected(int profile, BluetoothProfile proxy) {
        sendILMsgNoDelay(MSG_IL_BT_SERVICE_CONNECTED_PROFILE, SENDMSG_QUEUE, profile, proxy);
    }

    /*package*/ void postCommunicationRouteClientDied(RouteClient client) {
        sendLMsgNoDelay(MSG_L_COMMUNICATION_ROUTE_CLIENT_DIED, SENDMSG_QUEUE, client);
    }

    /*package*/ void postUpdateCommunicationRouteClient(String eventSource) {
        sendLMsgNoDelay(MSG_L_UPDATE_COMMUNICATION_ROUTE_CLIENT, SENDMSG_QUEUE, eventSource);
    }

    /*package*/ void postUpdateActiveUids(int[] activeUids) {
        sendLMsgNoDelay(MSG_L_ACTIVE_UIDS_UPDATE, SENDMSG_QUEUE, activeUids);
    }

    /*package*/ void postSetCommunicationDeviceForClient(CommunicationDeviceInfo info) {
        sendLMsgNoDelay(MSG_L_SET_COMMUNICATION_DEVICE_FOR_CLIENT, SENDMSG_QUEUE, info);
    }

    /*package*/ void postNotifyPreferredAudioProfileApplied(BluetoothDevice btDevice) {
        sendLMsgNoDelay(MSG_L_NOTIFY_PREFERRED_AUDIOPROFILE_APPLIED, SENDMSG_QUEUE, btDevice);
    }

    /*package*/ void postReceiveBtEvent(Intent intent) {
        sendLMsgNoDelay(MSG_L_RECEIVED_BT_EVENT, SENDMSG_QUEUE, intent);
    }

    /*package*/ void postUpdateLeAudioGroupAddresses(int groupId) {
        sendIMsgNoDelay(
                MSG_I_UPDATE_LE_AUDIO_GROUP_ADDRESSES, SENDMSG_QUEUE, groupId);
    }

    /*package*/ void postSynchronizeAdiDevicesInInventory(AdiDeviceState deviceState) {
        sendLMsgNoDelay(MSG_L_SYNCHRONIZE_ADI_DEVICES_IN_INVENTORY, SENDMSG_QUEUE, deviceState);
    }

    /*package*/ void postUpdatedAdiDeviceState(AdiDeviceState deviceState, boolean initSA) {
        sendILMsgNoDelay(
                MSG_IL_UPDATED_ADI_DEVICE_STATE, SENDMSG_QUEUE, initSA ? 1 : 0, deviceState);
    }

    /*package*/ static final record CommunicationDeviceInfo(
            IBinder mCb, // Identifies the requesting client for death handler
            AttributionSource mAttributionSource, // Requester attribution source
            @Nullable AudioDeviceAttributes mDevice, // Device being set or reset.
            boolean mOn, // true if setting, false if resetting
            boolean mIsPrivileged, // true if the client app has MODIFY_PHONE_STATE permission
            String mEventSource) {

        // redefine equality op so we can match messages intended for this client
        @Override
        public boolean equals(Object o) {
            if (o == null) {
                return false;
            }
            if (this == o) {
                return true;
            }
            if (!(o instanceof CommunicationDeviceInfo)) {
                return false;
            }

            return mCb.equals(((CommunicationDeviceInfo) o).mCb)
                    && mAttributionSource.equals(((CommunicationDeviceInfo) o).mAttributionSource);
        }

        @Override
        public int hashCode() {
            // only hashing on the fields used in equals()
            return Objects.hash(mCb.hashCode(), mAttributionSource);
        }
    }

    //---------------------------------------------------------------------
    // Method forwarding between the helper classes (BtHelper, AudioDeviceInventory)
    // only call from a "handle"* method or "on"* method

    // Handles request to override default use of A2DP for media.
    //@GuardedBy("mConnectedDevices")
    /*package*/ void setBluetoothA2dpOnInt(boolean on, boolean fromA2dp, String source) {
        // for logging only
        final String eventSource = "setBluetoothA2dpOn(" + on
                + ") from u/pid:" + Binder.getCallingUid() + "/"
                + Binder.getCallingPid() + " src:" + source;

        mBluetoothA2dpEnabled.set(on);
        onSetForceUse(
                AudioSystem.FOR_MEDIA,
                on ? AudioSystem.FORCE_NONE : AudioSystem.FORCE_NO_BT_A2DP,
                fromA2dp,
                eventSource);
    }

    /*package*/ boolean handleDeviceConnection(@NonNull AudioDeviceAttributes attributes,
                                boolean connect, @Nullable BluetoothDevice btDevice,
                                boolean deviceSwitch) {
        synchronized (mDeviceStateLock) {
            boolean status =  mDeviceInventory.handleDeviceConnection(
                    attributes, connect, false /*for test*/, btDevice, deviceSwitch);
            if (isValidCommunicationDeviceType(attributes.getType())
                    || mDuplexCommunicationDevices.containsValue(attributes.getInternalType())) {
                mCommunicationStack.applyDeviceRestrictions(
                        AudioDeviceBroker.this::checkRouteClientDevice);
                // Skip disconnection force-updates for sessions, we handle them upstream
                // See AudioModeSession#onAvailableDevicesChanged
                boolean isSession = mCommunicationStack.topClient()
                    .map(x -> x.isForModeSession()).orElse(false);
                if (connect || (!deviceSwitch && !isSession)) {
                    onUpdateLegacyRouteClient("handleDeviceConnection");
                }
            }
            return status;
        }
    }

    /*package*/ void handleFailureToConnectToBtHeadsetService(int delay) {
        sendMsg(MSG_BT_HEADSET_CNCT_FAILED, SENDMSG_REPLACE, delay);
    }

    /*package*/ void handleCancelFailureToConnectToBtHeadsetService() {
        mBrokerHandler.removeMessages(MSG_BT_HEADSET_CNCT_FAILED);
    }

    /*package*/ void postReportNewRoutes(boolean fromA2dp) {
        sendMsgNoDelay(fromA2dp ? MSG_REPORT_NEW_ROUTES_A2DP : MSG_REPORT_NEW_ROUTES, SENDMSG_NOOP);
    }

    // must be called synchronized on mConnectedDevices
    /*package*/ boolean hasScheduledA2dpConnection(BluetoothDevice btDevice, int profile) {
        final BtDeviceInfo devInfoToCheck = new BtDeviceInfo(btDevice, profile);
        return mBrokerHandler.hasEqualMessages(MSG_L_SET_BT_ACTIVE_DEVICE, devInfoToCheck);
    }

    /*package*/ void setA2dpTimeout(String address, int a2dpCodec, int delayMs) {
        sendILMsg(MSG_IL_BTA2DP_TIMEOUT, SENDMSG_QUEUE, a2dpCodec, address, delayMs);
    }

    /*package*/ void setLeAudioTimeout(String address, int device, int codec, int delayMs) {
        sendIILMsg(MSG_IIL_BTLEAUDIO_TIMEOUT, SENDMSG_QUEUE, device, codec, address, delayMs);
    }

    /*package*/ void setHearingAidTimeout(String address, int delayMs) {
        sendLMsg(MSG_IL_BT_HEARING_AID_TIMEOUT, SENDMSG_QUEUE, address, delayMs);
    }

    /*package*/ void setAvrcpAbsoluteVolumeSupported(boolean supported) {
        synchronized (mDeviceStateLock) {
            mBtHelper.setAvrcpAbsoluteVolumeSupported(supported);
        }
    }

    /*package*/ void clearAvrcpAbsoluteVolumeSupported(AudioDeviceAttributes ada) {
        setAvrcpAbsoluteVolumeSupported(false);
        mAudioService.setAvrcpAbsoluteVolumeSupported(false);

        if (unifyAbsoluteVolumeManagement()) {
            mAudioService.unregisterAbsoluteVolumeDevice(ada);
        }
    }

    /*package*/ boolean getBluetoothA2dpEnabled() {
        return mBluetoothA2dpEnabled.get();
    }

    /*package*/ int getLeAudioDeviceGroupId(BluetoothDevice device, int profile) {
        return mBtHelper.getLeAudioDeviceGroupId(device, profile);
    }

    /*package*/ int getLeAudioDeviceGroupId(AudioDeviceAttributes ada) {
        return mDeviceInventory.getLeAudioDeviceGroupId(ada.getInternalType(), ada.getAddress());
    }


    /*package*/ int getLeAudioConnectedDevicesCount(int groupId) {
        return mBtHelper.getLeAudioConnectedDevicesCount(groupId);
    }

    /*package*/ int getLeAudioBondedDevicesCount(int groupId) {
        return mBtHelper.getLeAudioBondedDevicesCount(groupId);
    }

    /*package*/ List<Pair<String, String>> getLeAudioGroupAddresses(int groupId, int profile) {
        return mBtHelper.getLeAudioGroupAddresses(groupId, profile);
    }

    /*package*/ void broadcastStickyIntentToCurrentProfileGroup(Intent intent) {
        mSystemServer.broadcastStickyIntentToCurrentProfileGroup(intent);
    }

    /*package*/ void dump(PrintWriter pw, String prefix) {
        if (mBrokerHandler != null) {
            pw.println(prefix + "Message handler (watch for unhandled messages):");
            mBrokerHandler.dump(new PrintWriterPrinter(pw), prefix + "  ");
        } else {
            pw.println("Message handler is null");
        }

        mDeviceInventory.dump(pw, prefix + "  ");

        mCommunicationStack.dump(pw, prefix);

        dumpAudioModeSessions(pw, prefix);

        pw.println("\n" + prefix + "Computed Preferred communication device: "
                +  preferredCommunicationDevice());
        pw.println("\n" + prefix + "Applied Preferred communication device: "
                +  mPreferredCommunicationDevice);
        pw.println(prefix + "Active communication device: "
                +  ((mActiveCommunicationDevice == null) ? "None"
                        : new AudioDeviceAttributes(mActiveCommunicationDevice)));

        pw.println(prefix + "mCommunicationStrategyId: "
                +  mCommunicationStrategyId);

        pw.println(prefix + "mAccessibilityStrategyId: "
                +  mAccessibilityStrategyId);

        pw.println("\n" + prefix + "mAudioModeOwner: " + mAudioModeOwner);

        pw.println("\n" + prefix + "mScoManagedByAudio: " + mScoManagedByAudio);

        pw.println("\n" + prefix + "Bluetooth SCO on"
                + ", requested: " + mBluetoothScoOn
                + ", applied: " + mBluetoothScoOnApplied);
        pw.println("\n" + prefix +  "Bluetooth A2DP suspended"
                + ", requested ext: " + mBluetoothA2dpSuspendedExt
                + ", requested int: " + mBluetoothA2dpSuspendedInt
                + ", applied " + mBluetoothA2dpSuspendedApplied);
        pw.println("\n" + prefix +  "Bluetooth LE Audio suspended"
                + ", requested ext: " + mBluetoothLeSuspendedExt
                + ", requested int: " + mBluetoothLeSuspendedInt
                + ", applied " + mBluetoothLeSuspendedApplied);

        mBtHelper.dump(pw, prefix);
        if (!mDisabledCallRoutingDevices.isEmpty()) {
            pw.println("\n" + prefix + "Disabled call routing devices:");
            for (DeviceIdentity dev : mDisabledCallRoutingDevices) {
                pw.println(prefix + "  " + dev);
            }
        }
        pw.println();
    }

    private void dumpAudioModeSessions(PrintWriter pw, String prefix) {
        pw.println("\n" + prefix + "AudioModeSessions:");
        List<AudioModeSession> sessions;
        synchronized (mAudioModeSessions) {
            sessions = new ArrayList<>(mAudioModeSessions);
        }
        if (sessions.isEmpty()) {
            pw.println(prefix + "  None");
        } else {
            for (int i = 0; i < sessions.size(); i++) {
                pw.println(prefix + "  Session #" + (i + 1) + ":");
                sessions.get(i).dump(pw, prefix + "    ");
            }
        }
        pw.println();
        AudioModeSession.dumpEvents(pw, prefix);
    }

    //---------------------------------------------------------------------
    // Internal handling of messages
    // These methods are ALL synchronous, in response to message handling in BrokerHandler
    // Blocking in any of those will block the message queue

    private void onSetForceUse(int useCase, int config, boolean fromA2dp, String eventSource) {
        if (useCase == AudioSystem.FOR_MEDIA) {
            postReportNewRoutes(fromA2dp);
        }
        AudioService.sForceUseLogger.enqueue(
                new AudioServiceEvents.ForceUseEvent(useCase, config, eventSource));
        new MediaMetrics.Item(MediaMetrics.Name.AUDIO_FORCE_USE + MediaMetrics.SEPARATOR
                + AudioSystem.forceUseUsageToString(useCase))
                .set(MediaMetrics.Property.EVENT, "onSetForceUse")
                .set(MediaMetrics.Property.FORCE_USE_DUE_TO, eventSource)
                .set(MediaMetrics.Property.FORCE_USE_MODE,
                        AudioSystem.forceUseConfigToString(config))
                .record();

        if (AudioService.DEBUG_COMM_RTE) {
            Slog.v(TAG, "onSetForceUse(useCase<" + useCase + ">, config<" + config + ">, fromA2dp<"
                    + fromA2dp + ">, eventSource<" + eventSource + ">)");
        }
        mAudioSystem.setForceUse(useCase, config);
    }

    private void onSendBecomingNoisyIntent() {
        AudioService.sDeviceLogger.enqueue((new EventLogger.StringEvent(
                "broadcast ACTION_AUDIO_BECOMING_NOISY")).printSlog(ALOGI, TAG));
        mSystemServer.sendDeviceBecomingNoisyIntent();
    }

    //---------------------------------------------------------------------
    // Message handling
    private BrokerHandler mBrokerHandler;
    private BrokerThread mBrokerThread;
    private PowerManager.WakeLock mBrokerEventWakeLock;

    private void setupMessaging() {
        mBrokerThread = new BrokerThread();
        mBrokerThread.start();
        waitForBrokerHandlerCreation();
    }

    private void waitForBrokerHandlerCreation() {
        synchronized (this) {
            while (mBrokerHandler == null) {
                try {
                    wait();
                } catch (InterruptedException e) {
                    Slog.e(TAG, "Interruption while waiting on BrokerHandler");
                }
            }
        }
    }

    /** Class that handles the device broker's message queue */
    private class BrokerThread extends Thread {
        BrokerThread() {
            super("AudioDeviceBroker");
        }

        @Override
        public void run() {
            // Set this thread up so the handler will work on it
            Looper.prepare();

            synchronized (AudioDeviceBroker.this) {
                mBrokerHandler = new BrokerHandler();

                // Notify that the handler has been created
                AudioDeviceBroker.this.notify();
            }

            Looper.loop();
        }
    }

    /** Class that handles the message queue */
    private class BrokerHandler extends Handler {

        @Override
        public void handleMessage(Message msg) {
            int muteCheckDelayMs = BTA2DP_MUTE_CHECK_DELAY_MS;
            switch (msg.what) {
                case MSG_RESTORE_DEVICES:
                    synchronized (mSetModeLock) {
                        synchronized (mDeviceStateLock) {
                            initRoutingStrategyIds();
                            updateActiveCommunicationDevice();
                            if (mDeviceInventory.onRestoreDevices()) {
                                synchronized (mBluetoothAudioStateLock) {
                                    reapplyAudioHalBluetoothState();
                                }
                                final int forceForMedia = getBluetoothA2dpEnabled()
                                        ? AudioSystem.FORCE_NONE : AudioSystem.FORCE_NO_BT_A2DP;
                                setForceUse_Async(
                                        AudioSystem.FOR_MEDIA, forceForMedia,
                                        "MSG_RESTORE_DEVICES");
                                updateCommunicationRoute("MSG_RESTORE_DEVICES");
                            } else {
                                // device restoration failed and needs to be attempted again later
                                sendMsg(MSG_RESTORE_DEVICES, SENDMSG_REPLACE,
                                        DEVICE_RESTORE_TRY_AGAIN_DELAY_MS);
                            }
                        }
                    }
                    break;
                case MSG_L_SET_WIRED_DEVICE_CONNECTION_STATE:
                    synchronized (mDeviceStateLock) {
                        mDeviceInventory.onSetWiredDeviceConnectionState(
                                (AudioDeviceInventory.WiredDeviceConnectionState) msg.obj);
                    }
                    break;
                case MSG_I_BROADCAST_BT_CONNECTION_STATE:
                    synchronized (mDeviceStateLock) {
                        if (!mScoManagedByAudio) {
                            mBtHelper.onBroadcastScoConnectionState(msg.arg1);
                        }
                    }
                    break;
                case MSG_IIL_SET_FORCE_USE: // intended fall-through
                    onSetForceUse(msg.arg1, msg.arg2, false, (String) msg.obj);
                    break;
                case MSG_L_SET_FORCE_BT_A2DP_USE:
                case MSG_L_SET_FORCE_BT_A2DP_USE_NO_MUTE:
                    int forcedUsage = mBluetoothA2dpEnabled.get()
                            ? AudioSystem.FORCE_NONE : AudioSystem.FORCE_NO_BT_A2DP;
                    onSetForceUse(AudioSystem.FOR_MEDIA, forcedUsage, true, (String) msg.obj);
                    break;
                case MSG_REPORT_NEW_ROUTES:
                case MSG_REPORT_NEW_ROUTES_A2DP:
                    synchronized (mDeviceStateLock) {
                        mDeviceInventory.onReportNewRoutes();
                    }
                    break;
                case MSG_L_SET_BT_ACTIVE_DEVICE: {
                    final BtDeviceInfo btInfo = (BtDeviceInfo) msg.obj;
                    if (btInfo.mState == BluetoothProfile.STATE_CONNECTED) {
                        checkBtInBandRingtonePolicyAsync(btInfo.mDevice, btInfo.mProfile);
                    } else if (btInfo.mState == BluetoothProfile.STATE_DISCONNECTED) {
                        removeBtInBandRingtonePolicy(btInfo.mDevice, btInfo.mProfile);
                    }
                    if (btInfo.mState == BluetoothProfile.STATE_CONNECTED
                            && !mBtHelper.isProfileProxyConnected(btInfo.mProfile)) {
                        AudioService.sDeviceLogger.enqueue((new EventLogger.StringEvent(
                                "msg: MSG_L_SET_BT_ACTIVE_DEVICE "
                                        + "received with null profile proxy: "
                                        + btInfo)).printSlog(ALOGI, TAG));
                    } else {
                        final Pair<Integer, Boolean> codecAndChanged =
                                mBtHelper.getCodecWithFallback(btInfo.mDevice,
                                        btInfo.mProfile, btInfo.mIsLeOutput,
                                        "MSG_L_SET_BT_ACTIVE_DEVICE");
                        synchronized (mSetModeLock) {
                            synchronized (mDeviceStateLock) {
                                mDeviceInventory.onSetBtActiveDevice(btInfo, codecAndChanged.first,
                                        (btInfo.mProfile != BluetoothProfile.LE_AUDIO
                                                || btInfo.mIsLeOutput)
                                            ? mAudioService.getBluetoothContextualVolumeStream()
                                            : AudioSystem.STREAM_DEFAULT);
                                if (btInfo.mProfile == BluetoothProfile.LE_AUDIO
                                        || btInfo.mProfile == BluetoothProfile.HEARING_AID
                                        || (mScoManagedByAudio
                                            && btInfo.mProfile == BluetoothProfile.HEADSET)) {
                                    mCommunicationStack.applyDeviceRestrictions(
                                            AudioDeviceBroker.this::checkRouteClientDevice);

                                    if (btInfo.mState == BluetoothProfile.STATE_CONNECTED
                                            || !btInfo.mIsDeviceSwitch) {
                                        onUpdateLegacyRouteClient(
                                                "setBluetoothActiveDevice");
                                    }
                                }
                            }
                        }
                    }
                } break;
                case MSG_BT_HEADSET_CNCT_FAILED:
                    synchronized (mSetModeLock) {
                        synchronized (mDeviceStateLock) {
                            mBtHelper.resetBluetoothSco();
                        }
                    }
                    break;
                case MSG_IL_BTA2DP_TIMEOUT:
                    // msg.obj  == address of BTA2DP device
                    synchronized (mDeviceStateLock) {
                        mDeviceInventory.onMakeA2dpDeviceUnavailableNow(
                                (String) msg.obj, msg.arg1);
                    }
                    break;
                case MSG_IIL_BTLEAUDIO_TIMEOUT:
                    // msg.obj  == address of LE Audio device
                    synchronized (mDeviceStateLock) {
                        mDeviceInventory.onMakeLeAudioDeviceUnavailableNow(
                                (String) msg.obj, msg.arg1, msg.arg2);
                    }
                    break;
                case MSG_IL_BT_HEARING_AID_TIMEOUT:
                    // msg.obj  == address of Hearing Aid device
                    synchronized (mDeviceStateLock) {
                        mDeviceInventory.onMakeHearingAidDeviceUnavailableNow(
                                (String) msg.obj);
                    }
                    break;
                case MSG_L_BLUETOOTH_DEVICE_CONFIG_CHANGE: {
                    final BtDeviceChangedData data = (BtDeviceChangedData) msg.obj;
                    if (data.mNewDevice == null) {
                        Slog.e(TAG, "Malformed MSG_L_BLUETOOTH_DEVICE_CONFIG_CHANGE message");
                        break;
                    }
                    final BtDeviceInfo btInfo = createBtDeviceInfo(
                            data, data.mNewDevice, BluetoothProfile.STATE_CONNECTED);

                    final Pair<Integer, Boolean> codecAndChanged = mBtHelper.getCodecWithFallback(
                            btInfo.mDevice, btInfo.mProfile, btInfo.mIsLeOutput,
                            "MSG_L_BLUETOOTH_DEVICE_CONFIG_CHANGE");
                    synchronized (mDeviceStateLock) {
                        muteCheckDelayMs += mDeviceInventory.onBluetoothDeviceConfigChange(btInfo,
                                codecAndChanged.first, codecAndChanged.second,
                                BtHelper.EVENT_DEVICE_CONFIG_CHANGE);
                    }
                } break;
                case MSG_BROADCAST_AUDIO_BECOMING_NOISY:
                    onSendBecomingNoisyIntent();
                    break;
                case MSG_II_SET_HEARING_AID_VOLUME:
                    synchronized (mDeviceStateLock) {
                        mBtHelper.setHearingAidVolume(msg.arg1, msg.arg2,
                                mDeviceInventory.isHearingAidConnected());
                    }
                    break;
                case MSG_II_SET_LE_AUDIO_OUT_VOLUME: {
                    final BleVolumeInfo info = (BleVolumeInfo) msg.obj;
                    synchronized (mDeviceStateLock) {
                        mBtHelper.setLeAudioVolume(info.mIndex, info.mMaxIndex, info.mStreamType);
                    }
                } break;
                case MSG_I_SET_AVRCP_ABSOLUTE_VOLUME:
                    synchronized (mDeviceStateLock) {
                        mBtHelper.setAvrcpAbsoluteVolumeIndex(msg.arg1);
                    }
                    break;
                case MSG_L_SET_MODE_OWNER:
                case MSG_L_SET_MODE_OWNER_SIGNAL:
                    synchronized (mSetModeLock) {
                        synchronized (mDeviceStateLock) {
                            mAudioModeOwner = (AudioModeInfo) msg.obj;
                            mCommunicationStack.setModeOwnerToken(mAudioModeOwner.mToken());
                            if (mAudioModeOwner.mMode != AudioSystem.MODE_RINGTONE) {
                                onUpdateLegacyRouteClient("setNewModeOwner");
                            }
                        }
                    }
                    if (msg.what == MSG_L_SET_MODE_OWNER_SIGNAL) {
                        mAudioService.decrementAudioModeResetCount();
                    }
                    break;

                case MSG_L_SET_COMMUNICATION_DEVICE_FOR_CLIENT:
                    {
                        CommunicationDeviceInfo deviceInfo = (CommunicationDeviceInfo) msg.obj;
                        try {
                            synchronized (mSetModeLock) {
                                synchronized (mDeviceStateLock) {
                                    onSetCommunicationDeviceForClient(deviceInfo);
                                }
                            }
                        } catch (Exception e) {
                            Slog.e(TAG, "Exception setting communication device for client", e);
                        }
                        synchronized (mCommunicationDeviceLock) {
                            if (mCommunicationDeviceUpdateCount > 0) {
                                mCommunicationDeviceUpdateCount--;
                            } else {
                                Slog.e(TAG, "mCommunicationDeviceUpdateCount already 0 in"
                                        + " MSG_L_SET_COMMUNICATION_DEVICE_FOR_CLIENT");
                            }
                            mCommunicationDeviceLock.notifyAll();
                        }
                    }
                    break;

                case MSG_L_SET_COMMUNICATION_DEVICE_FOR_SESSION:
                    {
                        SessionDeviceRequest deviceRequest = (SessionDeviceRequest) msg.obj;
                        boolean success = false;
                        Optional<IAudioModeSession.Route> appliedRoute = Optional.empty();
                        final String eventSource = "setCommunicationDeviceForSession";

                        try {
                            synchronized (mSetModeLock) {
                                synchronized (mDeviceStateLock) {
                                    RouteClient client = mCommunicationStack
                                            .getClientForToken(
                                                    deviceRequest.session().getCallbackBinder())
                                            .orElse(null);
                                    if (client == null) {
                                        Slog.e(TAG, eventSource + ": client not found");
                                        return;
                                    }
                                    boolean wasSco =
                                            isScoRequestedForClient(Optional.of(client));

                                    client.setRoute(Optional.of(deviceRequest.route()));

                                    Optional<RouteClient> topClient =
                                            mCommunicationStack.topClient();

                                    if (topClient.orElse(null) == client) {
                                        evaluateScoTransition(wasSco, topClient, eventSource);
                                        updateCommunicationRoute(eventSource);

                                        appliedRoute = getCommunicationRouteInt();
                                        success = appliedRoute
                                                .filter(deviceRequest.route()::equals)
                                                .isPresent();
                                    }
                                }
                            }
                        } catch (Exception e) {
                            Slog.e(TAG, "Exception setting communication device for session", e);
                        } finally {
                            deviceRequest.session().onRequestFulfilled(
                                    deviceRequest.requestId(), success, appliedRoute);
                        }
                    }
                    break;

                case MSG_L_UPDATE_COMMUNICATION_ROUTE_CLIENT:
                    synchronized (mSetModeLock) {
                        synchronized (mDeviceStateLock) {
                            onUpdateLegacyRouteClient((String) msg.obj);
                        }
                    }
                    break;

                case MSG_L_COMMUNICATION_ROUTE_INACTIVE:
                    synchronized (mSetModeLock) {
                        synchronized (mDeviceStateLock) {
                            updateCommunicationClientActivity(
                                    (Integer) msg.obj, /*active=*/false);
                        }
                    }
                    break;
                case MSG_L_ACTIVE_UIDS_UPDATE:
                    synchronized (mSetModeLock) {
                        synchronized (mDeviceStateLock) {
                            mCommunicationActivityDebouncer.update((int[]) msg.obj);
                        }
                    }
                    break;

                case MSG_L_COMMUNICATION_ROUTE_CLIENT_DIED:
                    synchronized (mSetModeLock) {
                        synchronized (mDeviceStateLock) {
                            onCommunicationRouteClientDied((RouteClient) msg.obj);
                        }
                    }
                    break;

                case MSG_L_RECEIVED_BT_EVENT:
                    synchronized (mSetModeLock) {
                        synchronized (mDeviceStateLock) {
                            onReceiveBtEvent((Intent) msg.obj);
                        }
                    }
                    break;

                case MSG_TOGGLE_HDMI:
                    synchronized (mDeviceStateLock) {
                        mDeviceInventory.onToggleHdmi();
                    }
                    break;
                case MSG_I_BT_SERVICE_DISCONNECTED_PROFILE:
                    synchronized (mSetModeLock) {
                        synchronized (mDeviceStateLock) {
                            mBtHelper.onBtProfileDisconnected(msg.arg1);
                            mDeviceInventory.onBtProfileDisconnected(msg.arg1);
                        }
                    }
                    break;
                case MSG_IL_BT_SERVICE_CONNECTED_PROFILE:
                    synchronized (mSetModeLock) {
                        synchronized (mDeviceStateLock) {
                            mBtHelper.onBtProfileConnected(msg.arg1, (BluetoothProfile) msg.obj);
                        }
                    }
                    break;
                case MSG_L_BT_ACTIVE_DEVICE_CHANGE_EXT: {
                    final BtDeviceChangedData data = (BtDeviceChangedData) msg.obj;
                    if (data.mPreviousDevice == null && data.mNewDevice == null) {
                        Slog.e(TAG, "Malformed MSG_L_BT_ACTIVE_DEVICE_CHANGE_EXT message");
                        break;
                    }
                    // Active device change switches on the same profile, so prev and next should be
                    // the same type.
                    if (data.mPreviousDevice != null) {
                        removeBtInBandRingtonePolicy(data.mPreviousDevice, data.mInfo.getProfile());
                        final BtDeviceInfo btInfo = createBtDeviceInfo(
                                data, data.mPreviousDevice, BluetoothProfile.STATE_DISCONNECTED);
                        synchronized (mDeviceStateLock) {
                            mDeviceInventory.setBluetoothActiveDevice(btInfo,
                                    "MSG_L_BT_ACTIVE_DEVICE_CHANGE_EXT" /*eventSource*/);
                        }
                    }
                    if (data.mNewDevice != null) {
                        checkBtInBandRingtonePolicyAsync(data.mNewDevice, data.mInfo.getProfile());
                        final BtDeviceInfo btInfo = createBtDeviceInfo(
                                data, data.mNewDevice, BluetoothProfile.STATE_CONNECTED);
                        synchronized (mDeviceStateLock) {
                            mDeviceInventory.setBluetoothActiveDevice(btInfo,
                                    "MSG_L_BT_ACTIVE_DEVICE_CHANGE_EXT" /*eventSource*/);
                        }
                    }
                } break;
                case MSG_IL_BT_HFP_AUDIO_DISCONNECTED: {
                        BluetoothDevice device = (BluetoothDevice) msg.obj;
                        int reason = msg.arg1;
                        onHfpAudioDisconnected(device, reason);
                } break;
                case MSG_CHECK_MUTE_MUSIC:
                    synchronized (mDeviceStateLock) {
                        checkMessagesMuteMusic(0);
                    }
                    break;
                case MSG_I_MUTE_CALL:
                    synchronized (mDeviceStateLock) {
                        mAudioService.setCallMute(msg.arg1 == 1);
                    }
                    break;
                case MSG_L_NOTIFY_PREFERRED_AUDIOPROFILE_APPLIED: {
                    final BluetoothDevice btDevice = (BluetoothDevice) msg.obj;
                    BtHelper.onNotifyPreferredAudioProfileApplied(btDevice);
                } break;
                case MSG_PERSIST_AUDIO_DEVICE_SETTINGS:
                    onPersistAudioDeviceSettings();
                    break;

                case MSG_I_UPDATE_LE_AUDIO_GROUP_ADDRESSES:
                    synchronized (mSetModeLock) {
                        synchronized (mDeviceStateLock) {
                            mDeviceInventory.onUpdateLeAudioGroupAddresses(msg.arg1);
                        }
                    } break;

                case MSG_L_SYNCHRONIZE_ADI_DEVICES_IN_INVENTORY:
                    synchronized (mSetModeLock) {
                        synchronized (mDeviceStateLock) {
                            mDeviceInventory.onSynchronizeAdiDevicesInInventory(
                                    (AdiDeviceState) msg.obj);
                        }
                    } break;

                case MSG_IL_UPDATED_ADI_DEVICE_STATE:
                    mAudioService.onUpdatedAdiDeviceState((AdiDeviceState) msg.obj, msg.arg1 == 1);
                    break;
                case MSG_L_CONNECTED_DEVICES_CHANGED:
                    onConnectedDevicesChanged();
                    break;
                case MSG_IL_CSIS_CONNECTION_STATE:
                    mAudioService.handleCsisConnectionState((CsisConnectionState) msg.obj);
                    break;

                case MSG_L_INIT_MODE_SESSION:
                    {
                        AudioModeSession session = (AudioModeSession) msg.obj;
                        int clientUid = session.getAttributionSource().getUid();
                        AttributionSource cAttr = session.getClientAttribution();
                        int onBehalfOfUid = cAttr != null ? cAttr.getUid() : -1;
                        AudioService.sDeviceLogger.enqueue(new EventLogger.StringEvent(
                                "initAudioModeSession token: " + session.getCallbackBinder()
                                + " clientUid: " + clientUid
                                + " onBehalfOfUid: " + onBehalfOfUid));
                        List<AudioDeviceInfo> availableDevices;
                        synchronized (mSetModeLock) {
                            synchronized (mDeviceStateLock) {
                                availableDevices = getAvailableCommunicationDevices();
                            }
                        }
                        List<IAudioModeSession.Route> availableRoutes = new ArrayList<>();
                        for (AudioDeviceInfo device : availableDevices) {
                            if (device.isSink()) {
                                toRoute(device).ifPresent(availableRoutes::add);
                            }
                        }
                        if (!session.initializeState(availableRoutes)) {
                            break;
                        }
                        synchronized (mAudioModeSessions) {
                            mAudioModeSessions.add(session);
                        }
                        Optional<RouteClient> oldTop;
                        Optional<RouteClient> newTop;
                        synchronized (mSetModeLock) {
                            synchronized (mDeviceStateLock) {
                                oldTop = mCommunicationStack.topClient();
                                RouteClient client = new SessionRouteClient(session);
                                mCommunicationStack.addClient(client);
                                newTop = mCommunicationStack.topClient();
                            }
                        }
                        applyModeSessionTransition(oldTop, newTop, "initAudioModeSession");
                        break;
                    }

                case MSG_IL_SET_CLIENT_PAUSED:
                    {
                        AudioModeSession session = (AudioModeSession) msg.obj;
                        boolean isPaused = msg.arg1 == 1;
                        int clientUid = session.getAttributionSource().getUid();
                        AttributionSource cAttr = session.getClientAttribution();
                        int onBehalfOfUid = cAttr != null ? cAttr.getUid() : -1;
                        AudioService.sDeviceLogger.enqueue(new EventLogger.StringEvent(
                                "pauseAudioModeSession token: " + session.getCallbackBinder()
                                + " clientUid: " + clientUid
                                + " onBehalfOfUid: " + onBehalfOfUid
                                + " isPaused: " + isPaused));
                        Optional<RouteClient> oldTop;
                        Optional<RouteClient> newTop;
                        synchronized (mSetModeLock) {
                            synchronized (mDeviceStateLock) {
                                oldTop = mCommunicationStack.topClient();
                                mCommunicationStack
                                        .getClientForToken(session.getCallbackBinder())
                                        .ifPresent(x -> x.setClientPaused(isPaused));
                                newTop = mCommunicationStack.topClient();
                            }
                        }
                        applyModeSessionTransition(oldTop, newTop, "setClientPaused");
                        break;
                    }

                case MSG_L_REMOVE_MODE_SESSION:
                    {
                        AudioModeSession session = (AudioModeSession) msg.obj;
                        int clientUid = session.getAttributionSource().getUid();
                        AttributionSource cAttr = session.getClientAttribution();
                        int onBehalfOfUid = cAttr != null ? cAttr.getUid() : -1;
                        AudioService.sDeviceLogger.enqueue(new EventLogger.StringEvent(
                                "removeAudioModeSession token: " + session.getCallbackBinder()
                                + " clientUid: " + clientUid
                                + " onBehalfOfUid: " + onBehalfOfUid));
                        Optional<RouteClient> oldTop;
                        Optional<RouteClient> newTop;
                        synchronized (mSetModeLock) {
                            synchronized (mDeviceStateLock) {
                                oldTop = mCommunicationStack.topClient();
                                mCommunicationStack.removeClient(session.getCallbackBinder());
                                newTop = mCommunicationStack.topClient();
                            }
                        }
                        applyModeSessionTransition(oldTop, newTop, "removeAudioModeSession");
                        synchronized (mAudioModeSessions) {
                            mAudioModeSessions.remove(session);
                        }
                        break;
                    }

                case MSG_I_BROADCAST_MODE_SESSIONS_DEVICE_RESTORE:
                    {
                        final boolean waiting = msg.arg1 == 1;
                        List<AudioModeSession> sessions;
                        synchronized (mAudioModeSessions) {
                            sessions = new ArrayList<>(mAudioModeSessions);
                        }
                        for (AudioModeSession session : sessions) {
                            if (waiting) {
                                session.onAudioServerDied();
                            } else {
                                session.onAudioServerConnected();
                            }
                        }
                        break;
                    }

                case MSG_L_FINALIZE_MODE_SESSION_CLOSE: {
                    AudioModeSession session = (AudioModeSession) msg.obj;
                    boolean wasWaiting;
                    synchronized (mSessionsWaitingForVolumeLock) {
                        wasWaiting = mSessionsWaitingForVolume.remove(session);
                    }
                    if (wasWaiting) {
                        Slog.w(TAG, "MSG_L_FINALIZE_MODE_SESSION_CLOSE: timed out waiting for"
                                + " volume callback for session " + session.getShortId()
                                + ", releasing audio focus now");
                    }
                    session.finalizeClose();
                    break;
                }

                case MSG_IL_BT_DEVICE_VOLUME_APPLIED: {
                    BluetoothDevice device = (BluetoothDevice) msg.obj;
                    int volume = msg.arg1;
                    onBluetoothDeviceVolumeApplied(device, volume);
                    break;
                }

                default:
                    Slog.wtf(TAG, "Invalid message " + msg.what);
            }

            // Give some time to Bluetooth service to post a connection message
            // in case of active device switch
            if (MESSAGES_MUTE_MUSIC.contains(msg.what)) {
                sendMsg(MSG_CHECK_MUTE_MUSIC, SENDMSG_REPLACE, muteCheckDelayMs);
            }

            if (isMessageHandledUnderWakelock(msg.what)) {
                try {
                    mBrokerEventWakeLock.release();
                } catch (Exception e) {
                    Slog.e(TAG, "Exception releasing wakelock", e);
                }
            }
        }
    }

    // List of all messages. If a message has be handled under wakelock, add it to
    //    the isMessageHandledUnderWakelock(int) method
    // Naming of msg indicates arguments, using JNI argument grammar
    // (e.g. II indicates two int args, IL indicates int and Obj arg)
    private static final int MSG_RESTORE_DEVICES = 1;
    private static final int MSG_L_SET_WIRED_DEVICE_CONNECTION_STATE = 2;
    private static final int MSG_I_BROADCAST_BT_CONNECTION_STATE = 3;
    private static final int MSG_IIL_SET_FORCE_USE = 4;
    private static final int MSG_L_SET_FORCE_BT_A2DP_USE = 5;
    private static final int MSG_TOGGLE_HDMI = 6;
    private static final int MSG_L_SET_BT_ACTIVE_DEVICE = 7;
    private static final int MSG_BT_HEADSET_CNCT_FAILED = 9;
    private static final int MSG_IL_BTA2DP_TIMEOUT = 10;

    // process change of A2DP device configuration, obj is BluetoothDevice
    private static final int MSG_L_BLUETOOTH_DEVICE_CONFIG_CHANGE = 11;

    private static final int MSG_BROADCAST_AUDIO_BECOMING_NOISY = 12;
    private static final int MSG_REPORT_NEW_ROUTES = 13;
    private static final int MSG_II_SET_HEARING_AID_VOLUME = 14;
    private static final int MSG_I_SET_AVRCP_ABSOLUTE_VOLUME = 15;
    private static final int MSG_L_SET_MODE_OWNER = 16;
    private static final int MSG_L_SET_MODE_OWNER_SIGNAL = 17;

    private static final int MSG_I_BT_SERVICE_DISCONNECTED_PROFILE = 22;
    private static final int MSG_IL_BT_SERVICE_CONNECTED_PROFILE = 23;

    private static final int MSG_L_COMMUNICATION_ROUTE_CLIENT_DIED = 34;
    private static final int MSG_CHECK_MUTE_MUSIC = 35;
    private static final int MSG_REPORT_NEW_ROUTES_A2DP = 36;

    private static final int MSG_L_SET_COMMUNICATION_DEVICE_FOR_CLIENT = 42;
    private static final int MSG_L_UPDATE_COMMUNICATION_ROUTE_CLIENT = 43;
    private static final int MSG_L_COMMUNICATION_ROUTE_INACTIVE = 44;
    private static final int MSG_L_ACTIVE_UIDS_UPDATE = 45;

    private static final int MSG_L_BT_ACTIVE_DEVICE_CHANGE_EXT = 46;
    private static final int MSG_IL_BT_HFP_AUDIO_DISCONNECTED = 47;

    // process set volume for Le Audio, obj is BleVolumeInfo
    private static final int MSG_II_SET_LE_AUDIO_OUT_VOLUME = 48;

    private static final int MSG_IIL_BTLEAUDIO_TIMEOUT = 49;

    private static final int MSG_L_NOTIFY_PREFERRED_AUDIOPROFILE_APPLIED = 52;

    private static final int MSG_PERSIST_AUDIO_DEVICE_SETTINGS = 54;

    private static final int MSG_L_RECEIVED_BT_EVENT = 55;

    private static final int MSG_I_UPDATE_LE_AUDIO_GROUP_ADDRESSES = 57;
    private static final int MSG_L_SYNCHRONIZE_ADI_DEVICES_IN_INVENTORY = 58;
    private static final int MSG_IL_UPDATED_ADI_DEVICE_STATE = 59;
    private static final int MSG_L_SET_FORCE_BT_A2DP_USE_NO_MUTE = 60;
    private static final int MSG_IL_BT_HEARING_AID_TIMEOUT = 61;

    private static final int MSG_I_MUTE_CALL = 62;
    private static final int MSG_L_CONNECTED_DEVICES_CHANGED = 63;
    private static final int MSG_IL_CSIS_CONNECTION_STATE = 64;
    private static final int MSG_L_INIT_MODE_SESSION = 65;
    private static final int MSG_IL_SET_CLIENT_PAUSED = 66;
    private static final int MSG_L_SET_COMMUNICATION_DEVICE_FOR_SESSION = 67;
    private static final int MSG_L_REMOVE_MODE_SESSION = 68;
    private static final int MSG_I_BROADCAST_MODE_SESSIONS_DEVICE_RESTORE = 69;
    private static final int MSG_L_FINALIZE_MODE_SESSION_CLOSE = 70;
    private static final int MSG_IL_BT_DEVICE_VOLUME_APPLIED = 71;

    private static boolean isMessageHandledUnderWakelock(int msgId) {
        switch(msgId) {
            case MSG_L_SET_WIRED_DEVICE_CONNECTION_STATE:
            case MSG_L_SET_BT_ACTIVE_DEVICE:
            case MSG_IL_BTA2DP_TIMEOUT:
            case MSG_IIL_BTLEAUDIO_TIMEOUT:
            case MSG_L_BLUETOOTH_DEVICE_CONFIG_CHANGE:
            case MSG_TOGGLE_HDMI:
            case MSG_CHECK_MUTE_MUSIC:
            case MSG_IL_BT_HEARING_AID_TIMEOUT:
                return true;
            default:
                return false;
        }
    }

    // Message helper methods

    // sendMsg() flags
    /** If the msg is already queued, replace it with this one. */
    private static final int SENDMSG_REPLACE = 0;
    /** If the msg is already queued, ignore this one and leave the old. */
    private static final int SENDMSG_NOOP = 1;
    /** If the msg is already queued, queue this one and leave the old. */
    private static final int SENDMSG_QUEUE = 2;

    private void sendMsg(int msg, int existingMsgPolicy, int delay) {
        sendIILMsg(msg, existingMsgPolicy, 0, 0, null, delay);
    }

    private void sendIMsg(int msg, int existingMsgPolicy, int arg, int delay) {
        sendIILMsg(msg, existingMsgPolicy, arg, 0, 0, delay);
    }

    private void sendILMsg(int msg, int existingMsgPolicy, int arg, Object obj, int delay) {
        sendIILMsg(msg, existingMsgPolicy, arg, 0, obj, delay);
    }

    private void sendLMsg(int msg, int existingMsgPolicy, Object obj, int delay) {
        sendIILMsg(msg, existingMsgPolicy, 0, 0, obj, delay);
    }

    private void sendMsgNoDelay(int msg, int existingMsgPolicy) {
        sendIILMsg(msg, existingMsgPolicy, 0, 0, null, 0);
    }

    private void sendIMsgNoDelay(int msg, int existingMsgPolicy, int arg) {
        sendIILMsg(msg, existingMsgPolicy, arg, 0, null, 0);
    }

    private void sendIIMsgNoDelay(int msg, int existingMsgPolicy, int arg1, int arg2) {
        sendIILMsg(msg, existingMsgPolicy, arg1, arg2, null, 0);
    }

    private void sendILMsgNoDelay(int msg, int existingMsgPolicy, int arg, Object obj) {
        sendIILMsg(msg, existingMsgPolicy, arg, 0, obj, 0);
    }

    private void sendLMsgNoDelay(int msg, int existingMsgPolicy, Object obj) {
        sendIILMsg(msg, existingMsgPolicy, 0, 0, obj, 0);
    }

    private void sendIILMsgNoDelay(int msg, int existingMsgPolicy, int arg1, int arg2, Object obj) {
        sendIILMsg(msg, existingMsgPolicy, arg1, arg2, obj, 0);
    }

    private void sendIILMsg(int msg, int existingMsgPolicy, int arg1, int arg2, Object obj,
                            int delay) {
        if (existingMsgPolicy == SENDMSG_REPLACE) {
            mBrokerHandler.removeMessages(msg);
        } else if (existingMsgPolicy == SENDMSG_NOOP && mBrokerHandler.hasMessages(msg)) {
            return;
        }

        if (isMessageHandledUnderWakelock(msg)) {
            final long identity = Binder.clearCallingIdentity();
            try {
                mBrokerEventWakeLock.acquire(BROKER_WAKELOCK_TIMEOUT_MS);
            } catch (Exception e) {
                Slog.e(TAG, "Exception acquiring wakelock", e);
            } finally {
                Binder.restoreCallingIdentity(identity);
            }
        }

        if (MESSAGES_MUTE_MUSIC.contains(msg)) {
            checkMessagesMuteMusic(msg);
        }

        synchronized (sLastDeviceConnectionMsgTimeLock) {
            long time = SystemClock.uptimeMillis() + delay;

            switch (msg) {
                case MSG_L_SET_BT_ACTIVE_DEVICE:
                case MSG_L_SET_WIRED_DEVICE_CONNECTION_STATE:
                case MSG_IL_BTA2DP_TIMEOUT:
                case MSG_IIL_BTLEAUDIO_TIMEOUT:
                case MSG_L_BLUETOOTH_DEVICE_CONFIG_CHANGE:
                case MSG_IL_BT_HEARING_AID_TIMEOUT:
                    if (sLastDeviceConnectMsgTime >= time) {
                        // add a little delay to make sure messages are ordered as expected
                        time = sLastDeviceConnectMsgTime + 30;
                    }
                    sLastDeviceConnectMsgTime = time;
                    break;
                default:
                    break;
            }
            mBrokerHandler.sendMessageAtTime(mBrokerHandler.obtainMessage(msg, arg1, arg2, obj),
                    time);
        }
    }

    private void sendMsgForCheckClientState(int msg, int existingMsgPolicy,
                                            int arg1, int arg2, Object obj, int delay) {
        if ((existingMsgPolicy == SENDMSG_REPLACE) && (obj != null)) {
            mBrokerHandler.removeEqualMessages(msg, obj);
        }

        long time = SystemClock.uptimeMillis() + delay;
        mBrokerHandler.sendMessageAtTime(mBrokerHandler.obtainMessage(msg, arg1, arg2, obj), time);
    }

    /** List of messages for which music is muted while processing is pending */
    private static final Set<Integer> MESSAGES_MUTE_MUSIC;
    static {
        MESSAGES_MUTE_MUSIC = new HashSet<>();
        MESSAGES_MUTE_MUSIC.add(MSG_L_BT_ACTIVE_DEVICE_CHANGE_EXT);
        MESSAGES_MUTE_MUSIC.add(MSG_L_SET_BT_ACTIVE_DEVICE);
        MESSAGES_MUTE_MUSIC.add(MSG_L_BLUETOOTH_DEVICE_CONFIG_CHANGE);
        MESSAGES_MUTE_MUSIC.add(MSG_L_SET_FORCE_BT_A2DP_USE);
    }

    private AtomicBoolean mMusicMuted = new AtomicBoolean(false);

    private static <T> boolean hasIntersection(Set<T> a, Set<T> b) {
        for (T e : a) {
            if (b.contains(e)) return true;
        }
        return false;
    }

    boolean messageMutesMusic(int message) {
        if (message == 0) {
            return false;
        }
        // Do not mute on bluetooth event if music is playing on a wired headset.
        if (AudioSystem.isStreamActive(AudioSystem.STREAM_MUSIC, 0)
                && hasIntersection(mDeviceInventory.DEVICE_OVERRIDE_A2DP_ROUTE_ON_PLUG_SET,
                mAudioService.getDeviceSetForStream(AudioSystem.STREAM_MUSIC).stream().map(
                        AudioDeviceAttributes::getInternalType).collect(
                        Collectors.toSet()))) {
            return false;
        }
        return true;
    }

    /** Mutes or unmutes music according to pending A2DP messages */
    private void checkMessagesMuteMusic(int message) {
        boolean mute = messageMutesMusic(message);
        if (!mute) {
            for (int msg : MESSAGES_MUTE_MUSIC) {
                if (mBrokerHandler.hasMessages(msg)) {
                    if (messageMutesMusic(msg)) {
                        mute = true;
                        break;
                    }
                }
            }
        }

        if (mute != mMusicMuted.getAndSet(mute)) {
            mAudioService.setMusicMute(mute);
        }
    }

    // @GuardedBy("mSetModeLock")
    @GuardedBy("mDeviceStateLock")
    private void onCommunicationRouteClientDied(RouteClient client) {
        if (client == null) {
            return;
        }
        Slog.w(TAG, "Communication client died");
        setCommunicationRouteForClient(client.getToken(), client.getAttributionSource(),
                null, client.isPrivileged(),
                "onCommunicationRouteClientDied");
    }

    /**
     * Determines which preferred device for phone strategy should be sent to audio policy manager
     * as a function of current SCO audio activation state and active communication route requests.
     * On the legacy path, SCO audio state has the highest priority as it can result from external
     * activation by telephony service.
     * Under AMSCO, we simply evaluate the top of the communication route preference stack
     * @return selected forced usage for communication.
     */
    @GuardedBy("mDeviceStateLock")
    @Nullable private AudioDeviceAttributes preferredCommunicationDevice() {
        AudioDeviceAttributes topDevice =
                mCommunicationStack.topClient().flatMap(x -> x.getDevice()).orElse(null);
        if (isScoManagedByAudio()) {
            if (topDevice != null && topDevice.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) {
                sendIMsg(MSG_I_MUTE_CALL, SENDMSG_REPLACE,
                        0 /*unmute*/, 0);
                // workaround before we consistently update the route stack for active device
                // switches
                topDevice = mBtHelper.getHeadsetAudioDevice();
            }
            return topDevice;
        } else {
            boolean btScoOn = false;
            synchronized (mBluetoothAudioStateLock) {
                btScoOn = mBluetoothScoOn;
            }
            btScoOn = btScoOn && mBtHelper.isBluetoothScoOn();

            if (btScoOn) {
                // Use the SCO device known to BtHelper so that it matches exactly what has been
                // communicated to audio policy manager. The device returned by
                // requestedCommunicationDevice() can be a placeholder SCO device if legacy APIs are
                // used to start SCO audio.
                AudioDeviceAttributes device = mBtHelper.getHeadsetAudioDevice();
                if (device != null) {
                    return device;
                }
            }
            if (topDevice == null || topDevice.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) {
                // Do not indicate BT SCO selection if SCO is requested but SCO is not ON
                return null;
            }
            return topDevice;
        }
    }

    /**
     * Configures audio policy manager and audio HAL according to active communication route.
     * Always called from message Handler.
     */
    // @GuardedBy("mSetModeLock")
    @GuardedBy("mDeviceStateLock")
    private void updateCommunicationRoute(String eventSource) {
        AudioDeviceAttributes preferredCommunicationDevice = preferredCommunicationDevice();
        if (AudioService.DEBUG_COMM_RTE) {
            Slog.v(TAG, "updateCommunicationRoute, preferredCommunicationDevice: "
                    + preferredCommunicationDevice + " eventSource: " + eventSource);
        }
        AudioService.sDeviceLogger.enqueue((new EventLogger.StringEvent(
                "updateCommunicationRoute, preferredCommunicationDevice: "
                + preferredCommunicationDevice + " eventSource: " + eventSource))
                .printSlog(ALOGI, TAG));

        if (mCommunicationStrategyId == -1) {
            initRoutingStrategyIds();
            AudioService.sDeviceLogger.enqueue((new EventLogger.StringEvent(
                    "updateCommunicationRoute: strategy IDs reinit "
                    + ((mCommunicationStrategyId == -1)
                            ? "failure" : "success"))).printSlog(ALOGW, TAG));
        }
        AudioDeviceAttributes appliedCommunicationDevice = null;
        if (preferredCommunicationDevice == null) {
            AudioDeviceAttributes defaultDevice = getDefaultCommunicationDevice();
            if (defaultDevice != null) {
                mDeviceInventory.setPreferredDevicesForStrategyInt(
                        mCommunicationStrategyId, Arrays.asList(defaultDevice));
                mDeviceInventory.setPreferredDevicesForStrategyInt(
                        mAccessibilityStrategyId, Arrays.asList(defaultDevice));
            } else {
                mDeviceInventory.removePreferredDevicesForStrategyInt(mCommunicationStrategyId);
                mDeviceInventory.removePreferredDevicesForStrategyInt(mAccessibilityStrategyId);
            }
            mDeviceInventory.applyConnectedDevicesRoles();
            mDeviceInventory.reapplyExternalDevicesRoles();
            appliedCommunicationDevice = defaultDevice;
        } else {
            mDeviceInventory.setPreferredDevicesForStrategyInt(
                    mCommunicationStrategyId, Arrays.asList(preferredCommunicationDevice));
            mDeviceInventory.setPreferredDevicesForStrategyInt(
                    mAccessibilityStrategyId, Arrays.asList(preferredCommunicationDevice));
            appliedCommunicationDevice = preferredCommunicationDevice;
        }

        onUpdatePhoneStrategyDevice(preferredCommunicationDevice);

        if (appliedCommunicationDevice != null && AudioSystem.isBluetoothLeOutDevice(
                appliedCommunicationDevice.getInternalType())) {
            sendIMsg(MSG_I_MUTE_CALL, SENDMSG_REPLACE,
                    0 /*unmute*/, 0 /*delay */);
        }
    }

    // Pairs of input and output devices for duplex communication devices (headsets)
    private final HashMap<Integer, Integer> mDuplexCommunicationDevices = new HashMap<>(
            Map.of(DEVICE_OUT_BLE_HEADSET, DEVICE_IN_BLE_HEADSET,
                DEVICE_OUT_WIRED_HEADSET, DEVICE_IN_WIRED_HEADSET,
                DEVICE_OUT_USB_HEADSET, DEVICE_IN_USB_HEADSET,
                DEVICE_OUT_BLUETOOTH_SCO, DEVICE_IN_BLUETOOTH_SCO_HEADSET,
                DEVICE_OUT_BLUETOOTH_SCO_HEADSET, DEVICE_IN_BLUETOOTH_SCO_HEADSET,
                DEVICE_OUT_BLUETOOTH_SCO_CARKIT, DEVICE_IN_BLUETOOTH_SCO_HEADSET,
                DEVICE_OUT_BLE_HEARING_AID, DEVICE_IN_BLE_HEARING_AID
            ));

    /**
     * Predicate function for fixing route device preferences:
     *
     * Validates the device type encoded in the ADA passed in:
     * If a *fully connected* device of the same type exists, return that, so the client can be
     * patched to handle active device transitions. Else, return null, leading to the
     * client preference being disabled.
     * TODO: fix more durably, including not special-casing the first device of a given
     * type
     */
    private AudioDeviceAttributes checkRouteClientDevice(AudioDeviceAttributes device) {
        int deviceType = device.getInternalType();
        if (deviceType == DEVICE_OUT_EARPIECE || deviceType == DEVICE_OUT_SPEAKER
                || deviceType == DEVICE_OUT_BUS) {
            return device;
        }

        // outDeviceSet is the expected connected output device types for the requested device
        Set<Integer> outDeviceSet = null;
        // inDeviceSet is the expected input device for outDeviceSet. Null for non
        // duplex devices
        Set<Integer> inDeviceSet = null;
        // Special case for SCO because several device types are equivalent
        if (isBluetoothScoOutDevice(deviceType)) {
            outDeviceSet = new HashSet<>(DEVICE_OUT_ALL_SCO_SET);
            inDeviceSet = new HashSet<>(DEVICE_IN_ALL_SCO_SET);
        } else {
            outDeviceSet = new HashSet<>();
            outDeviceSet.add(deviceType);
            if (mDuplexCommunicationDevices.containsKey(deviceType)) {
                inDeviceSet = new HashSet<>();
                inDeviceSet.add(mDuplexCommunicationDevices.get(deviceType));
            }
        }

        AudioDeviceAttributes outAda =
                mDeviceInventory.getFirstConnectedDeviceAttributesOfTypes(outDeviceSet);
        AudioDeviceAttributes inAda = (inDeviceSet == null) ? null
                : mDeviceInventory.getFirstConnectedDeviceAttributesOfTypes(inDeviceSet);

        // A device is fully connected if the output device is connect and if not duplex
        // or an input device with the same address is connected
        var connectedAda = outAda != null && (inDeviceSet == null || (inAda != null
                                        && inAda.getAddress().equals(outAda.getAddress())))
                ? outAda
                : null;
        return connectedAda;
    }

    /**
     * Select new communication device from communication route client at the top of the stack
     * and restore communication route including restarting SCO audio if needed.
     */
    // @GuardedBy("mSetModeLock")
    @GuardedBy("mDeviceStateLock")
    private void onUpdateLegacyRouteClient(String eventSource) {
        RouteClient crc = mCommunicationStack.topClient().orElse(null);
        if (crc != null) {
            if (crc.isForModeSession()) {
                return;
            }
            // Force reset the top client to the same state to trigger update logic
            setCommunicationRouteForClient(crc.getToken(), crc.getAttributionSource(),
                    crc.getDevice().orElse(null), crc.isPrivileged(), eventSource);
        } else {
            // No longer any communication route, stop SCO, if it is started.
            mBtHelper.stopBluetoothSco(eventSource);
            updateCommunicationRoute(eventSource);
        }
    }

    // @GuardedBy("mSetModeLock")
    @GuardedBy("mDeviceStateLock")
    private void onUpdatePhoneStrategyDevice(AudioDeviceAttributes device) {
        boolean wasSpeakerphoneActive = isSpeakerphoneActive();
        mPreferredCommunicationDevice = device;
        updateActiveCommunicationDevice();
        if (wasSpeakerphoneActive != isSpeakerphoneActive()) {
            try {
                mContext.sendBroadcastAsUser(
                        new Intent(AudioManager.ACTION_SPEAKERPHONE_STATE_CHANGED)
                                .setFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY),
                                          UserHandle.ALL);
            } catch (Exception e) {
                Slog.w(TAG, "failed to broadcast ACTION_SPEAKERPHONE_STATE_CHANGED: " + e);
            }
        }
        dispatchCommunicationDevice();
        mAudioService.updateRingerModeMutedStreams();
        // In BT classic for communication, the device changes from a2dp to sco device,
        // but for LE Audio or Hearing Aid it stays the same and we must trigger the proper
        // stream volume alignment.
        mAudioService.postUpdateContextualVolumes();
    }

    @GuardedBy("mDeviceStateLock")
    private RouteClient removeCommunicationRouteClient(
                    IBinder cb, boolean unregister) {
        return mCommunicationStack.removeClient(cb);
    }

    @GuardedBy("mDeviceStateLock")
    private RouteClient addCommunicationRouteClient(
            IBinder cb, @NonNull AttributionSource attributionSource, AudioDeviceAttributes device,
            boolean isPrivileged) {
        RouteClient client =
                new CommunicationRouteClient(cb, attributionSource, device, isPrivileged);
        mCommunicationStack.addClient(client);
        // now that a new client is in the stack, if unprivileged, consider the uid as starting
        // active (from the debouncer perspective)
        if (!isPrivileged) {
            mCommunicationActivityDebouncer.simulateActive(attributionSource.getUid());
        }
        return client;
    }

    @GuardedBy("mDeviceStateLock")
    // LE Audio: For system server (Telecom) and APKs targeting S and above, we let the audio
    // policy routing rules select the default communication device.
    // For older APKs, we force LE Audio headset when connected as those APKs cannot select a LE
    // Audiodevice explicitly.
    private boolean communnicationDeviceLeAudioCompatOn() {
        return mAudioModeOwner.mMode == AudioSystem.MODE_IN_COMMUNICATION
                && !(CompatChanges.isChangeEnabled(
                        USE_SET_COMMUNICATION_DEVICE, mAudioModeOwner.mUid)
                     || mAudioModeOwner.mUid == Process.SYSTEM_UID);
    }

    @GuardedBy("mDeviceStateLock")
    // Hearing Aid: For system server (Telecom) and IN_CALL mode we let the audio
    // policy routing rules select the default communication device.
    // For 3p apps and IN_COMMUNICATION mode we force Hearing aid when connected to maintain
    // backwards compatibility
    private boolean communnicationDeviceHaCompatOn() {
        return mAudioModeOwner.mMode == AudioSystem.MODE_IN_COMMUNICATION
                && !(mAudioModeOwner.mUid == Process.SYSTEM_UID);
    }

    @GuardedBy("mDeviceStateLock")
    AudioDeviceAttributes getDefaultCommunicationDevice() {
        AudioDeviceAttributes device = null;
        // If both LE and Hearing Aid are active (thie should not happen),
        // priority to Hearing Aid.
        if (communnicationDeviceHaCompatOn()) {
            device = mDeviceInventory.getDeviceOfType(AudioSystem.DEVICE_OUT_HEARING_AID);
            if (device == null) {
                device = mDeviceInventory.getDeviceOfType(AudioSystem.DEVICE_OUT_BLE_HEARING_AID);
            }
        }
        if (device == null && communnicationDeviceLeAudioCompatOn()) {
            device = mDeviceInventory.getDeviceOfType(AudioSystem.DEVICE_OUT_BLE_HEADSET);
            if (device == null) {
                device = mDeviceInventory.getDeviceOfType(AudioSystem.DEVICE_OUT_BLE_HEARING_AID);
            }
        }
        return device;
    }

    @GuardedBy("mDeviceStateLock")
    private void updateCommunicationClientActivity(int uid, boolean active) {
        boolean changed = mCommunicationStack.updateActiveForUid(uid, active);
        if (changed) {
            onUpdateLegacyRouteClient("updateCommunicationClientActivity");
        }
    }

    private void onHfpAudioDisconnected(BluetoothDevice device, int reason) {
        AudioService.sDeviceLogger.enqueue(new EventLogger.StringEvent(
                "onHfpAudioDisconnected device: " + device + " reason: " + reason));
        int protoReason = switch (reason) {
            case AudioManager.HFP_AUDIO_DISCONNECT_REMOTE_INITIATED ->
                HFP_AUDIO_DISCONNECT_REPORTED__REASON__HFP_AUDIO_DISCONNECT_REASON_REMOTE_INITIATED;
            case AudioManager.HFP_AUDIO_DISCONNECT_CODEC_NEGOTIATION_FAILED ->
                HFP_AUDIO_DISCONNECT_REPORTED__REASON__HFP_AUDIO_DISCONNECT_REASON_CODEC_NEGOTIATION_FAILED;
            case AudioManager.HFP_AUDIO_DISCONNECT_PRECONDITION_FAILED ->
                HFP_AUDIO_DISCONNECT_REPORTED__REASON__HFP_AUDIO_DISCONNECT_REASON_PRECONDITION_FAILED;
            case AudioManager.HFP_AUDIO_DISCONNECT_INTERNAL_ERROR ->
                HFP_AUDIO_DISCONNECT_REPORTED__REASON__HFP_AUDIO_DISCONNECT_REASON_INTERNAL_ERROR;
            default -> HFP_AUDIO_DISCONNECT_REPORTED__REASON__HFP_AUDIO_DISCONNECT_REASON_UNKNOWN;
        };

        AttributionSource attr;
        synchronized (mSetModeLock) {
            synchronized (mDeviceStateLock) {
                // Since we currently operate on device types within the stack for BT,
                // unconditionally remove any preference for a SCO device

                // Only applies for legacy (non-mode session) clients
                mCommunicationStack.removeClientPreference(
                        x -> x.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_SCO);

                onUpdateLegacyRouteClient("onBluetoothHfpAudioDisconnected(" + reason + ")");
                attr = bluetoothScoRequestOwnerAttributionSource();
            }
        }
        evictRouteFromSessions(new IAudioModeSession.Route(
                new DeviceIdentity(
                        AudioDeviceAttributes.ROLE_OUTPUT,
                        AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                        device != null && device.getAddress() != null ? device.getAddress() : ""),
                null));

        AudioAtomsLog.write(
                AudioAtomsLog.HFP_AUDIO_DISCONNECT_REPORTED,
                safeUidFromAttributionSource(attr),
                protoReason,
                isBluetoothScoRequested());
    }

    List<String> getDeviceIdentityAddresses(AudioDeviceAttributes device) {
        synchronized (mDeviceStateLock) {
            return mDeviceInventory.getDeviceIdentityAddresses(device);
        }
    }

    void dispatchPreferredMixerAttributesChangedCausedByDeviceRemoved(AudioDeviceInfo info) {
        // Currently, only media usage will be allowed to set preferred mixer attributes
        mAudioService.dispatchPreferredMixerAttributesChanged(
                new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA).build(),
                info.getId(),
                null /*mixerAttributes*/);
    }

    /**
     * post a message to persist the audio device settings.
     * Message is delayed by 1s on purpose in case of successive changes in quick succession (at
     * init time for instance)
     * Note this method is made public to work around a Mockito bug where it needs to be public
     * in order to be mocked by a test a the same package
     * (see https://code.google.com/archive/p/mockito/issues/127)
     */
    public void postPersistAudioDeviceSettings() {
        sendMsg(MSG_PERSIST_AUDIO_DEVICE_SETTINGS, SENDMSG_REPLACE, /*delay*/ 1000);
    }

    void onPersistAudioDeviceSettings() {
        final String deviceSettings = mDeviceInventory.getDeviceSettings();
        Slog.v(TAG, "onPersistAudioDeviceSettings AdiDeviceState: " + deviceSettings);
        String currentSettings = readDeviceSettings();
        if (deviceSettings.equals(currentSettings)) {
            return;
        }
        final SettingsAdapter settingsAdapter = mAudioService.getSettings();
        if (settingsAdapter == null) {
            Slog.e(TAG, "No settings adapter when saving AdiDeviceState: " + deviceSettings);
            return;
        }
        try {
            boolean res = settingsAdapter.putSecureStringForUser(mAudioService.getContentResolver(),
                    Settings.Secure.AUDIO_DEVICE_INVENTORY,
                    deviceSettings, UserHandle.USER_CURRENT);
            if (!res) {
                Slog.e(TAG, "error saving AdiDeviceState: " + deviceSettings);
            }
        } catch (IllegalArgumentException e) {
            Slog.e(TAG, "error saving AdiDeviceState: " + deviceSettings, e);
        }
    }

    private String readDeviceSettings() {
        final SettingsAdapter settingsAdapter = mAudioService.getSettings();
        final ContentResolver contentResolver = mAudioService.getContentResolver();
        if (settingsAdapter == null || contentResolver == null) {
            // should not happen, throw Exception for stack trace
            Slog.e(TAG, "No settings adapter or content resolver to read device settings",
                    new Exception("readDeviceSettings_NPE"));
            return "";
        }
        return settingsAdapter.getSecureStringForUser(contentResolver,
                Settings.Secure.AUDIO_DEVICE_INVENTORY, UserHandle.USER_CURRENT);
    }

    void onReadAudioDeviceSettings(
            boolean binauralEnabledDefault, boolean transauralEnabledDefault) {
        final SettingsAdapter settingsAdapter = mAudioService.getSettings();
        final ContentResolver contentResolver = mAudioService.getContentResolver();
        String settings = readDeviceSettings();
        if (settings == null) {
            Slog.i(TAG, "reading AdiDeviceState from legacy key"
                    + Settings.Secure.SPATIAL_AUDIO_ENABLED);
            // legacy string format for key SPATIAL_AUDIO_ENABLED has the same order of fields like
            // the strings for key AUDIO_DEVICE_INVENTORY. This will ensure to construct valid
            // device settings when calling {@link #setDeviceSettings()}
            settings = settingsAdapter.getSecureStringForUser(contentResolver,
                    Settings.Secure.SPATIAL_AUDIO_ENABLED, UserHandle.USER_CURRENT);
            if (settings == null) {
                Slog.i(TAG, "no AdiDeviceState stored with legacy key");
            } else if (!settings.equals("")) {
                // Delete old key value and update the new key
                if (!settingsAdapter.putSecureStringForUser(contentResolver,
                        Settings.Secure.SPATIAL_AUDIO_ENABLED,
                        /*value=*/"",
                        UserHandle.USER_CURRENT)) {
                    Slog.w(TAG, "cannot erase the legacy AdiDeviceState with key "
                            + Settings.Secure.SPATIAL_AUDIO_ENABLED);
                }
                if (!settingsAdapter.putSecureStringForUser(contentResolver,
                        Settings.Secure.AUDIO_DEVICE_INVENTORY,
                        settings,
                        UserHandle.USER_CURRENT)) {
                    Slog.e(TAG, "error updating the new AdiDeviceState with key "
                            + Settings.Secure.AUDIO_DEVICE_INVENTORY);
                }
            }
        }

        if (settings != null && !settings.equals("")) {
            if (setDeviceSettings(settings, binauralEnabledDefault, transauralEnabledDefault)) {
                onPersistAudioDeviceSettings();
            }
        }
    }

    boolean setDeviceSettings(String settings,
            boolean binauralEnabledDefault, boolean transauralEnabledDefault) {
        return mDeviceInventory.setDeviceSettings(
                settings, binauralEnabledDefault, transauralEnabledDefault);
    }

    /** Test only method. */
    String getDeviceSettings() {
        return mDeviceInventory.getDeviceSettings();
    }

    Collection<AdiDeviceState> getImmutableDeviceInventory() {
        return mDeviceInventory.getImmutableDeviceInventory();
    }

    void addOrUpdateDeviceSAStateInInventory(AdiDeviceState deviceState, boolean syncInventory) {
        mDeviceInventory.addOrUpdateDeviceSAStateInInventory(deviceState, syncInventory);
    }

    void addOrUpdateBtAudioDeviceCategoryInInventory(
            AdiDeviceState deviceState, boolean syncInventory) {
        mDeviceInventory.addOrUpdateAudioDeviceCategoryInInventory(deviceState, syncInventory);
    }

    @Nullable
    AdiDeviceState findDeviceStateForAudioDeviceAttributes(AudioDeviceAttributes ada,
            int canonicalType) {
        return mDeviceInventory.findDeviceStateForAudioDeviceAttributes(ada, canonicalType);
    }

    @Nullable
    AdiDeviceState findBtDeviceStateForAddress(String address, int deviceType) {
        return mDeviceInventory.findBtDeviceStateForAddress(address, deviceType);
    }

    @Nullable
    AudioDeviceAttributes getConnectedDeviceForAddress(
            @NonNull String address, boolean isInput) {
        return mDeviceInventory.getConnectedDeviceForAddress(address, isInput);
    }

    @Nullable
    AudioDeviceAttributes getFirstConnectedDeviceAttributesOfTypes(Set<Integer> internalTypes) {
        return mDeviceInventory.getFirstConnectedDeviceAttributesOfTypes(internalTypes);
    }

    boolean hasAlwaysRingDevice() {
        return mDeviceInventory.hasAlwaysRingDevice();
    }

    void addAudioDeviceWithCategoryInInventoryIfNeeded(@NonNull String address,
            @AudioDeviceCategory int btAudioDeviceCategory, boolean isFixed) {
        mDeviceInventory.addAudioDeviceWithCategoryInInventoryIfNeeded(address,
                btAudioDeviceCategory, isFixed);
    }

    @AudioDeviceCategory
    int getAndUpdateBtAdiDeviceStateCategoryForAddress(@NonNull String address) {
        return mDeviceInventory.getAndUpdateBtAdiDeviceStateCategoryForAddress(address);
    }

    boolean isBluetoothAudioDeviceCategoryFixed(@NonNull String address) {
        return mDeviceInventory.isBluetoothAudioDeviceCategoryFixed(address);
    }

    /*package*/ boolean isSADevice(AdiDeviceState deviceState) {
        return mAudioService.isSADevice(deviceState);
    }

    //------------------------------------------------
    // for testing purposes only
    void clearDeviceInventory() {
        mDeviceInventory.clearDeviceInventory();
    }

    // ----------------------------------------------------------
    // For AudioModeSession

    @GuardedBy("mAudioModeSessions")
    private final ArrayList<AudioModeSession> mAudioModeSessions = new ArrayList<>();

    private final Executor mSessionExecutor = Executors.newSingleThreadExecutor();

    private static boolean isScoRequestedForClient(Optional<RouteClient> client) {
        return client.flatMap(RouteClient::getDevice)
                .map(d -> d.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_SCO)
                .orElse(false);
    }

    @GuardedBy("mDeviceStateLock")
    private void evaluateScoTransition(
            boolean wasSco, Optional<RouteClient> newTop, String eventSource) {
        boolean isSco = isScoRequestedForClient(newTop);
        if (mScoManagedByAudio) {
            if (isSco) {
                AttributionSource attr = newTop.map(RouteClient::getAttributionSource).orElse(null);
                mBtHelper.startBluetoothSco(eventSource, attr);
                sendIMsg(MSG_I_MUTE_CALL, SENDMSG_REPLACE, 0 /*unmute*/, 0);
            } else if (wasSco) {
                mBtHelper.stopBluetoothSco(eventSource);
            }
        } else {
            if (isSco && (!wasSco || !isBluetoothScoActive()
                    || !mBtHelper.isBluetoothScoRequestedInternally())) {
                AttributionSource attr = newTop.map(RouteClient::getAttributionSource).orElse(null);
                if (!mBtHelper.startBluetoothSco(eventSource, attr)) {
                    Slog.w(TAG, "evaluateScoTransition: failure to start BT SCO");
                    postBroadcastScoConnectionState(AudioManager.SCO_AUDIO_STATE_DISCONNECTED);
                }
            } else if (!isSco && wasSco) {
                mBtHelper.stopBluetoothSco(eventSource);
            }
        }
    }

    // unlocked
    private void applyModeSessionTransition(
            Optional<RouteClient> oldTop,
            Optional<RouteClient> newTop,
            String eventSource) {
        Optional<AudioModeSession> oldSession = oldTop.flatMap(RouteClient::getAudioModeSession);
        Optional<AudioModeSession> newSession = newTop.flatMap(RouteClient::getAudioModeSession);

        if (oldSession.equals(newSession)) {
            return;
        }

        // handle session life-cycle if clients are sessions
        oldSession.ifPresent(AudioModeSession::serverPause);
        Optional<SessionDeviceRequest> resumeRequest =
                newSession.flatMap(AudioModeSession::serverResume);

        boolean success = false;
        Optional<IAudioModeSession.Route> appliedRoute = Optional.empty();
        try {
            synchronized (mSetModeLock) {
                synchronized (mDeviceStateLock) {
                    // update the resuming sessions preference
                    resumeRequest.ifPresent(
                            req -> newTop.get().setRoute(Optional.of(req.route())));
                    evaluateScoTransition(isScoRequestedForClient(oldTop), newTop, eventSource);
                    updateCommunicationRoute(eventSource);
                    appliedRoute = getCommunicationRouteInt();
                    // evaluate success for sessions
                    success = resumeRequest.map(SessionDeviceRequest::route).equals(appliedRoute);
                }
            }
        } catch (Exception e) {
            Slog.e(TAG, "Exception setting communication device for session", e);
        } finally {
            boolean finalSuccess = success;
            Optional<IAudioModeSession.Route> finalApplied = appliedRoute;
            resumeRequest.ifPresent(
                    req -> req.session().onRequestFulfilled(
                            req.requestId(), finalSuccess, finalApplied));
        }
    }



    public IAudioModeSession createAudioModeSession(
            @NonNull AudioModeSessionRequest request,
            @NonNull IAudioModeSessionCallback callback) {
        AudioModeSession session =
                new AudioModeSession(mAudioService, this, request, callback, mSessionExecutor);
        sendLMsgNoDelay(MSG_L_INIT_MODE_SESSION, SENDMSG_QUEUE, session);
        return session;
    }

    public void removeAudioModeSession(AudioModeSession session) {
        sendLMsgNoDelay(MSG_L_REMOVE_MODE_SESSION, SENDMSG_QUEUE, session);
    }

    private final Object mSessionsWaitingForVolumeLock = new Object();
    @GuardedBy("mSessionsWaitingForVolumeLock")
    private final Set<AudioModeSession> mSessionsWaitingForVolume = new HashSet<>();

    /** Post timeout action to finalize mode session close if volume callback does not arrive. */
    public void postModeSessionCloseTimeout(AudioModeSession session, int timeoutMs) {
        synchronized (mSessionsWaitingForVolumeLock) {
            mSessionsWaitingForVolume.add(session);
        }
        sendLMsg(MSG_L_FINALIZE_MODE_SESSION_CLOSE, SENDMSG_QUEUE, session, timeoutMs);
    }

    /** Called from BtHelper when volume was confirmed applied on a BT device. */
    /*package*/ void postBluetoothDeviceVolumeApplied(BluetoothDevice device, int volume) {
        sendILMsgNoDelay(MSG_IL_BT_DEVICE_VOLUME_APPLIED, SENDMSG_QUEUE, volume, device);
    }

    private void onBluetoothDeviceVolumeApplied(BluetoothDevice device, int volume) {
        List<AudioModeSession> matchingSessions = new ArrayList<>();
        synchronized (mSessionsWaitingForVolumeLock) {
            if (mSessionsWaitingForVolume.isEmpty()) {
                Slog.d(TAG, "onBluetoothDeviceVolumeApplied: no sessions waiting, device="
                        + device + " volume=" + volume);
                return;
            }
            for (AudioModeSession session : mSessionsWaitingForVolume) {
                if (session.matchesLeAudioDevice(device)) {
                    matchingSessions.add(session);
                }
            }
            mSessionsWaitingForVolume.removeAll(matchingSessions);
        }
        if (matchingSessions.isEmpty()) {
            Slog.d(TAG, "onBluetoothDeviceVolumeApplied: volume=" + volume + " applied on device="
                    + device + ", but no matching waiting sessions found");
            return;
        }
        Slog.i(TAG, "onBluetoothDeviceVolumeApplied: volume=" + volume + " applied on device="
                + device + ", releasing audio focus for " + matchingSessions.size()
                + " session(s)");
        for (AudioModeSession session : matchingSessions) {
            mBrokerHandler.removeEqualMessages(MSG_L_FINALIZE_MODE_SESSION_CLOSE, session);
            session.finalizeClose();
        }
    }

    public void pauseAudioModeSession(AudioModeSession session, boolean isPaused) {
        sendILMsgNoDelay(MSG_IL_SET_CLIENT_PAUSED, SENDMSG_QUEUE, isPaused ? 1 : 0, session);
    }

    public void evictRouteFromSessions(IAudioModeSession.Route route) {
        AudioService.sDeviceLogger.enqueue(new EventLogger.StringEvent(
                "evictRouteFromSessions route: " + route));
        List<AudioModeSession> snap;
        synchronized (mAudioModeSessions) {
            snap = new ArrayList<>(mAudioModeSessions);
        }
        for (AudioModeSession session : snap) {
            session.evictRouteIfActive(route);
        }
    }

    public static Optional<AudioDeviceAttributes> toAudioDeviceAttributes(
            @Nullable IAudioModeSession.Route route) {
        if (route == null) {
            return Optional.empty();
        }
        return Optional.of(new AudioDeviceAttributes(
                route.output.role,
                route.output.type,
                route.output.address));
    }

    public static Optional<IAudioModeSession.Route> toRoute(
            @Nullable AudioDeviceAttributes attr) {
        if (attr == null) {
            return Optional.empty();
        }
        DeviceIdentity output = new DeviceIdentity(
                attr.getRole(),
                attr.getType(),
                attr.getAddress() != null ? attr.getAddress() : "");
        return Optional.of(new IAudioModeSession.Route(output, null));
    }

    public static Optional<IAudioModeSession.Route> toRoute(@Nullable AudioDeviceInfo info) {
        if (info == null) {
            return Optional.empty();
        }
        DeviceIdentity output = new DeviceIdentity(
                AudioDeviceAttributes.ROLE_OUTPUT,
                info.getType(),
                info.getAddress() != null ? info.getAddress() : "");
        return Optional.of(new IAudioModeSession.Route(output, null));
    }

    void postOnConnectedDevicesChanged() {
        // Post the message to the handler to ensure the callback is called on the same thread
        // as other audio service updates, preventing potential race conditions.
        // Using SENDMSG_REPLACE to avoid flooding if multiple changes happen quickly.
        sendMsg(MSG_L_CONNECTED_DEVICES_CHANGED, SENDMSG_REPLACE, 0);
    }

    // In-band ringtone (IBR) state per device output identity (DeviceIdentity)
    @VisibleForTesting
    /*package*/ final Map<DeviceIdentity, Boolean> mBtInBandRingtonePolicyMap =
            new ConcurrentHashMap<>();

    // Devices disabled for call/communication routing
    @VisibleForTesting
    /*package*/ final Set<DeviceIdentity> mDisabledCallRoutingDevices =
            ConcurrentHashMap.newKeySet();

    public boolean addDisabledCallRoutingDevice(@NonNull DeviceIdentity device) {
        boolean added = mDisabledCallRoutingDevices.add(device);
        if (added) {
            AudioService.sDeviceLogger.enqueue(
                    new EventLogger.StringEvent("addDisabledCallRoutingDevice: " + device));
            postOnConnectedDevicesChanged();
        }
        return added;
    }

    public boolean removeDisabledCallRoutingDevice(@NonNull DeviceIdentity device) {
        boolean removed = mDisabledCallRoutingDevices.remove(device);
        if (removed) {
            AudioService.sDeviceLogger.enqueue(
                    new EventLogger.StringEvent("removeDisabledCallRoutingDevice: " + device));
            postOnConnectedDevicesChanged();
        }
        return removed;
    }

    public @NonNull List<DeviceIdentity> getDisabledCallRoutingDevices() {
        return List.copyOf(mDisabledCallRoutingDevices);
    }

    public void clearDisabledCallRoutingDevices() {
        if (!mDisabledCallRoutingDevices.isEmpty()) {
            mDisabledCallRoutingDevices.clear();
            AudioService.sDeviceLogger.enqueue(
                    new EventLogger.StringEvent("clearDisabledCallRoutingDevices"));
            postOnConnectedDevicesChanged();
        }
    }

    private static boolean isMatchingDisabledDevice(
            @NonNull DeviceIdentity dev, @NonNull Set<DeviceIdentity> disabledDevices) {
        if (disabledDevices.contains(dev)) {
            return true;
        }
        if (!dev.address.isEmpty()) {
            DeviceIdentity wildcard = new DeviceIdentity(dev.role, dev.type, "");
            return disabledDevices.contains(wildcard);
        }
        return false;
    }

    @VisibleForTesting
    /*package*/ @NonNull DeviceIdentity createBtOutputIdentity(
            @NonNull BluetoothDevice device, int profile) {
        int internalDeviceType = mBtHelper.getTypeFromProfile(
                profile, true /* isLeOutput */, device);
        int type = AudioDeviceInfo.convertInternalDeviceToDeviceType(internalDeviceType);
        return new DeviceIdentity(
                AudioDeviceAttributes.ROLE_OUTPUT,
                type,
                device.getAddress() != null ? device.getAddress() : "");
    }

    private void checkBtInBandRingtonePolicyAsync(
            @NonNull BluetoothDevice device, int profile) {
        if (profile != BluetoothProfile.HEADSET && profile != BluetoothProfile.LE_AUDIO) {
            return;
        }
        DeviceIdentity identity = createBtOutputIdentity(device, profile);
        mBtHelper.getInBandRingtonePolicyAsync(device, profile, enabled -> {
            Boolean prev = mBtInBandRingtonePolicyMap.put(identity, enabled);
            if (!Objects.equals(prev, enabled)) {
                postOnConnectedDevicesChanged();
            }
        });
    }

    private void removeBtInBandRingtonePolicy(@NonNull BluetoothDevice device, int profile) {
        if (profile != BluetoothProfile.HEADSET && profile != BluetoothProfile.LE_AUDIO) {
            return;
        }
        DeviceIdentity identity = createBtOutputIdentity(device, profile);
        mBtHelper.removeInBandRingtonePolicyAsync(device, profile, () -> {
            if (mBtInBandRingtonePolicyMap.remove(identity) != null) {
                postOnConnectedDevicesChanged();
            }
        });
    }

    public boolean isRouteEligibleForMode(
            @Nullable IAudioModeSession.Route route, @AudioManager.AudioMode int mode) {
        if (route == null) {
            return false;
        }
        return switch (mode) {
            case AudioManager.MODE_NORMAL ->
                    route.output.type != AudioDeviceInfo.TYPE_BLUETOOTH_SCO;
            case AudioManager.MODE_RINGTONE ->
                    !isMatchingDisabledDevice(route.output, mDisabledCallRoutingDevices)
                            && mBtInBandRingtonePolicyMap.getOrDefault(route.output, true);
            default ->
                    !isMatchingDisabledDevice(route.output, mDisabledCallRoutingDevices);
        };
    }

    private void onConnectedDevicesChanged() {
        List<IAudioModeSession.Route> routes = getAvailableCommunicationRoutes();
        List<AudioModeSession> sessions;
        synchronized (mAudioModeSessions) {
            sessions = new ArrayList<>(mAudioModeSessions);
        }
        for (AudioModeSession session : sessions) {
            session.onAvailableRoutesChanged(routes);
        }
    }

    /**
     * Returns whether the LE Audio group has multiple members.
     * @param groupId the LE Audio group ID
     * @return true if the group has been observed to have multiple members, false otherwise
     */
    @VisibleForTesting(visibility = PACKAGE)
    public boolean hasGroupMultipleMembers(int groupId) {
        return mDeviceInventory.hasGroupMultipleMembers(groupId);
    }

    /*package*/ void setGroupMultipleMembers(int groupId) {
        mDeviceInventory.setGroupMultipleMembers(groupId);
    }

    /**
     * Represents the connection state of a Bluetooth CSIS (Coordinated Set Identification Profile)
     * member device. Used to track if all members of a coordinated set (e.g. left and right buds)
     * are connected.
     */
    static final class CsisConnectionState {
        final @NonNull String mAddress;
        /** The CSIS group ID, which identifies the coordinated set the device belongs to. */
        final int mGroupId;
        final boolean mConnected;

        CsisConnectionState(@NonNull String address, int groupId, boolean connected) {
            mAddress = address;
            mGroupId = groupId;
            mConnected = connected;
        }

        @Override
        public String toString() {
            return "CsisConnectionState{" + "address=" + mAddress + ", groupId=" + mGroupId
                    + ", connected=" + mConnected + '}';
        }
    }

}
