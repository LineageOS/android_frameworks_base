/*
 * Copyright 2024 The Android Open Source Project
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
package com.android.settingslib.media;

import static com.android.settingslib.media.LocalMediaManager.MediaDeviceState.STATE_SELECTED;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioAttributes;
import android.media.AudioDeviceAttributes;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioDeviceInfo.AudioDeviceType;
import android.media.AudioManager;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.HandlerExecutor;
import android.text.TextUtils;
import android.util.Slog;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.internal.annotations.VisibleForTesting;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Provides functionalities to get/observe input routes, control input routing and volume gain. */
public final class InputRouteManager {

    private static final String TAG = "InputRouteManager";

    @VisibleForTesting
    static final AudioAttributes INPUT_ATTRIBUTES =
            new AudioAttributes.Builder().setCapturePreset(MediaRecorder.AudioSource.MIC).build();

    @VisibleForTesting
    static final int[] PRESETS = {
        MediaRecorder.AudioSource.MIC,
        MediaRecorder.AudioSource.CAMCORDER,
        MediaRecorder.AudioSource.VOICE_RECOGNITION,
        MediaRecorder.AudioSource.VOICE_COMMUNICATION,
        MediaRecorder.AudioSource.UNPROCESSED,
        MediaRecorder.AudioSource.VOICE_PERFORMANCE
    };

    private final Context mContext;

    private final AudioManager mAudioManager;

    private final InfoMediaManager mInfoMediaManager;

    @VisibleForTesting final List<MediaDevice> mInputMediaDevices = new CopyOnWriteArrayList<>();

    @NonNull
    private AudioDeviceAttributes mSelectedDeviceAttributes;

    private final Collection<InputDeviceCallback> mCallbacks = new CopyOnWriteArrayList<>();
    private final Object mCallbackLock = new Object();

    private final BroadcastReceiver mBluetoothReceiver =
            new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    String action = intent.getAction();
                    if (BluetoothDevice.ACTION_ALIAS_CHANGED.equals(action)) {
                        Slog.v(TAG, "Received ACTION_ALIAS_CHANGED");
                        dispatchInputDeviceListUpdate();
                    }
                }
            };

    @VisibleForTesting
    final AudioDeviceCallback mAudioDeviceCallback =
            new AudioDeviceCallback() {
                @Override
                public void onAudioDevicesAdded(@NonNull AudioDeviceInfo[] addedDevices) {
                    Slog.v(TAG, "onAudioDevicesAdded");
                    for (AudioDeviceInfo deviceInfo : addedDevices) {
                        Slog.v(TAG,
                                "onAudioDevicesAdded: enumerating"
                                + ": type=" + deviceInfo.getType()
                                + ", name=" + deviceInfo.getProductName()
                                + ", isSource=" + deviceInfo.isSource()
                                + ", isSink=" + deviceInfo.isSink());
                    }
                    // Process input device list updates on any device add/rm event.
                    // For wired duplex accessories (e.g., USB headsets), race conditions in
                    // ALSA/AudioService teardown mean onAudioDevicesRemoved probabilistically
                    // reports only isSink without delivering a separate isSource callback.
                    mSelectedDeviceAttributes = retrieveDefaultSelectedInputDeviceAttrs();
                    dispatchInputDeviceListUpdate();
                }

                @Override
                public void onAudioDevicesRemoved(@NonNull AudioDeviceInfo[] removedDevices) {
                    Slog.v(TAG, "onAudioDevicesRemoved");
                    for (AudioDeviceInfo deviceInfo : removedDevices) {
                        Slog.v(TAG,
                                "onAudioDevicesRemoved: enumerating"
                                + ": type=" + deviceInfo.getType()
                                + ", name=" + deviceInfo.getProductName()
                                + ", isSource=" + deviceInfo.isSource()
                                + ", isSink=" + deviceInfo.isSink());
                    }
                    // Process input device list updates on any device add/rm event.
                    // For wired duplex accessories (e.g., USB headsets), race conditions in
                    // ALSA/AudioService teardown mean onAudioDevicesRemoved probabilistically
                    // reports only isSink without delivering a separate isSource callback.
                    mSelectedDeviceAttributes = retrieveDefaultSelectedInputDeviceAttrs();
                    dispatchInputDeviceListUpdate();
                }
            };

    public InputRouteManager(
            @NonNull Context context,
            @NonNull AudioManager audioManager,
            @NonNull InfoMediaManager infoMediaManager) {
        mContext = context;
        mAudioManager = audioManager;
        mInfoMediaManager = infoMediaManager;
        Handler handler = new Handler(context.getMainLooper());

        mAudioManager.registerAudioDeviceCallback(mAudioDeviceCallback, handler);

        mAudioManager.addOnPreferredDevicesForCapturePresetChangedListener(
                new HandlerExecutor(handler),
                this::onPreferredDevicesForCapturePresetChangedListener);

        IntentFilter filter = new IntentFilter(BluetoothDevice.ACTION_ALIAS_CHANGED);
        mContext.registerReceiver(mBluetoothReceiver, filter, null, handler);

        mSelectedDeviceAttributes = retrieveDefaultSelectedInputDeviceAttrs();
    }

    /**
     * Unregisters all callbacks and listeners. Should be called when this manager is no longer
     * needed.
     */
    public void destroy() {
        mAudioManager.unregisterAudioDeviceCallback(mAudioDeviceCallback);
        mAudioManager.removeOnPreferredDevicesForCapturePresetChangedListener(
                this::onPreferredDevicesForCapturePresetChangedListener);
        mContext.unregisterReceiver(mBluetoothReceiver);
    }

    @VisibleForTesting
    void onPreferredDevicesForCapturePresetChangedListener(
            @MediaRecorder.SystemSource int capturePreset,
            @NonNull List<AudioDeviceAttributes> devices) {
        if (capturePreset == MediaRecorder.AudioSource.MIC) {
            if (!devices.isEmpty()) {
                mSelectedDeviceAttributes = devices.get(0);
            } else {
                mSelectedDeviceAttributes = retrieveDefaultSelectedInputDeviceAttrs();
            }
            dispatchInputDeviceListUpdate();
        }
    }

    public void registerCallback(@NonNull InputDeviceCallback callback) {
        synchronized (mCallbackLock) {
            if (!mCallbacks.contains(callback)) {
                mCallbacks.add(callback);
                dispatchInputDeviceListUpdate();
            }
        }
    }

    public void unregisterCallback(@NonNull InputDeviceCallback callback) {
        synchronized (mCallbackLock) {
            mCallbacks.remove(callback);
        }
    }

    @Nullable
    private MediaDevice findDeviceByTypeAndAddress(@AudioDeviceType int type, String addr) {
        for (MediaDevice device : mInputMediaDevices) {
            if (((InputMediaDevice) device).getAudioDeviceInfoType() == type
                    && (TextUtils.isEmpty(addr)
                            || ((InputMediaDevice) device).getAddress().equals(addr))) {
                return device;
            }
        }
        return null;
    }


    private AudioDeviceAttributes createInputDeviceAttributes(@AudioDeviceType int type,
            String address) {
        return new AudioDeviceAttributes(AudioDeviceAttributes.ROLE_INPUT, type, address);
    }

    private AudioDeviceAttributes retrieveDefaultSelectedInputDeviceAttrs() {
        List<AudioDeviceAttributes> attributesOfSelectedInputDevices =
                mAudioManager.getDevicesForAttributes(INPUT_ATTRIBUTES);
        @AudioDeviceType int selectedType;
        String selectedAddr;
        if (attributesOfSelectedInputDevices.isEmpty()) {
            Slog.e(TAG, "Unexpected empty list of input devices. Using built-in mic.");
            selectedType = AudioDeviceInfo.TYPE_BUILTIN_MIC;
            selectedAddr = "";
        } else {
            if (attributesOfSelectedInputDevices.size() > 1) {
                Slog.w(
                        TAG,
                        "AudioManager.getDevicesForAttributes returned more than one element."
                                + " Using the first one.");
            }
            selectedType = attributesOfSelectedInputDevices.get(0).getType();
            selectedAddr = attributesOfSelectedInputDevices.get(0).getAddress();
        }
        return createInputDeviceAttributes(selectedType, selectedAddr);
    }

    private void dispatchInputDeviceListUpdate() {
        // Get all input devices.
        AudioDeviceInfo[] audioDeviceInfos =
                mAudioManager.getDevices(AudioManager.GET_DEVICES_INPUTS);
        mInputMediaDevices.clear();
        for (AudioDeviceInfo info : audioDeviceInfos) {
            boolean isSelected = isSelectedDevice(info.getType(), info.getAddress());
            MediaDevice mediaDevice =
                    InputMediaDevice.create(
                            mContext,
                            String.valueOf(info.getId()),
                            info.getAddress(),
                            info.getType(),
                            getMaxInputGain(),
                            getCurrentInputGain(),
                            isInputGainFixed(),
                            isSelected,
                            getDeviceName(info));
            if (mediaDevice != null) {
                if (isSelected) {
                    mInfoMediaManager.setDeviceState(mediaDevice, STATE_SELECTED);
                }
                mInputMediaDevices.add(mediaDevice);
            }
        }

        final List<MediaDevice> inputMediaDevices = new ArrayList<>(mInputMediaDevices);
        synchronized (mCallbackLock) {
            for (InputDeviceCallback callback : mCallbacks) {
                callback.onInputDeviceListUpdated(inputMediaDevices);
            }
        }
    }

    private boolean isSelectedDevice(@AudioDeviceType int type, @NonNull String address) {
        // If the selected device's address is empty, there will be only one device of that type,
        // therefore matching by type is sufficient.
        return type == mSelectedDeviceAttributes.getType()
                && (TextUtils.isEmpty(mSelectedDeviceAttributes.getAddress())
                || address.equals(mSelectedDeviceAttributes.getAddress()));
    }

    /**
     * Gets the product name for the given {@link AudioDeviceInfo}.
     *
     * @return The product name for the given {@link AudioDeviceInfo}, or null if a suitable name
     *     cannot be found.
     */
    @Nullable
    private String getProductNameFromAudioDeviceInfo(AudioDeviceInfo deviceInfo) {
        CharSequence productName = deviceInfo.getProductName();
        if (productName == null) {
            return null;
        }
        String productNameString = productName.toString();
        if (productNameString.isBlank()) {
            return null;
        }
        return productNameString;
    }

    /**
     * Selects an input device by its unique ID.
     *
     * @param deviceId The unique ID of the device to select.
     */
    public void selectDeviceById(@NonNull String deviceId) {
        for (MediaDevice device : mInputMediaDevices) {
            if (TextUtils.equals(device.getId(), deviceId)) {
                selectDevice(device);
                return;
            }
        }
        Slog.w(TAG, "selectDeviceById: Device not found: " + deviceId);
    }

    public void selectDevice(@NonNull MediaDevice device) {
        if (!(device instanceof InputMediaDevice inputMediaDevice)) {
            Slog.w(TAG, "This device is not an InputMediaDevice: " + device.getName());
            return;
        }

        if (isSelectedDevice(inputMediaDevice.getAudioDeviceInfoType(),
                inputMediaDevice.getAddress())) {
            Slog.w(TAG, "This device is already selected: " + device.getName());
            return;
        }

        // Handle edge case where the targeting device is not available, e.g. disconnected.
        if (!mInputMediaDevices.contains(device)) {
            Slog.w(TAG, "This device is not available: " + device.getName());
            return;
        }

        // Update mSelectedInputDeviceType/Addr directly based on user action.

        mSelectedDeviceAttributes =
                createInputDeviceAttributes(inputMediaDevice.getAudioDeviceInfoType(),
                        inputMediaDevice.getAddress());
        Slog.v(TAG, "User selected device: type=" + mSelectedDeviceAttributes.getType()
                + ", addr=" + mSelectedDeviceAttributes.getAddress());
        dispatchInputDeviceListUpdate();
        try {
            // The input routing via system setting takes effect on all capture presets.
            for (int preset : PRESETS) {
                mAudioManager.setPreferredDeviceForCapturePreset(preset, mSelectedDeviceAttributes);
            }
            if (isBluetoothInputDevice(mSelectedDeviceAttributes.getType())) {
                // Route HOTWORD to built-in mic to avoid holding Bluetooth SCO connection open
                // continuously, which would degrade audio quality (forcing HFP) and drain battery.
                AudioDeviceAttributes builtinMic = createInputDeviceAttributes(
                        AudioDeviceInfo.TYPE_BUILTIN_MIC, /* address= */ "bottom");
                mAudioManager.setPreferredDeviceForCapturePreset(
                        MediaRecorder.AudioSource.HOTWORD, builtinMic);
            } else {
                mAudioManager.setPreferredDeviceForCapturePreset(
                        MediaRecorder.AudioSource.HOTWORD, mSelectedDeviceAttributes);
            }

        } catch (IllegalArgumentException e) {
            Slog.e(
                    TAG,
                    "Illegal argument exception while setPreferredDeviceForAllPreset: "
                            + device.getName(),
                    e);
        }
    }

    public int getMaxInputGain() {
        // TODO (b/357123335): use real input gain implementation.
        // Using 100 for now since it matches the maximum input gain index in classic ChromeOS.
        return 100;
    }

    public int getCurrentInputGain() {
        // TODO (b/357123335): use real input gain implementation.
        // Show a fixed full gain in UI before it really works per UX requirement.
        return 100;
    }

    public boolean isInputGainFixed() {
        // TODO (b/357123335): use real input gain implementation.
        return true;
    }

    private static boolean isBluetoothInputDevice(@AudioDeviceType int type) {
        return type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                || type == AudioDeviceInfo.TYPE_BLE_HEADSET
                || type == AudioDeviceInfo.TYPE_BLE_HEARING_AID;
    }

    @Nullable
    private String getDeviceName(AudioDeviceInfo info) {
        if (isBluetoothInputDevice(info.getType())) {
            String address = info.getAddress();
            if (!TextUtils.isEmpty(address)) {
                BluetoothAdapter btAdapter = BluetoothAdapter.getDefaultAdapter();
                if (btAdapter != null) {
                    try {
                        BluetoothDevice btDevice = btAdapter.getRemoteDevice(address);
                        String alias = btDevice.getAlias();
                        if (!TextUtils.isEmpty(alias)) {
                            return alias;
                        }
                    } catch (IllegalArgumentException e) {
                        Slog.w(TAG, "Failed to get BT device for " + address, e);
                    }
                }
            }
        }
        return getProductNameFromAudioDeviceInfo(info);
    }

    /** Callback for listening to input device changes. */
    public interface InputDeviceCallback {
        void onInputDeviceListUpdated(@NonNull List<MediaDevice> devices);
    }
}
