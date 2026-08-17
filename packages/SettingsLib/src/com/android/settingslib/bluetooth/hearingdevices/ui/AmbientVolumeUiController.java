/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.settingslib.bluetooth.hearingdevices.ui;

import static android.bluetooth.AudioInputControl.MUTE_DISABLED;
import static android.bluetooth.AudioInputControl.MUTE_MUTED;
import static android.bluetooth.AudioInputControl.MUTE_NOT_MUTED;
import static android.bluetooth.BluetoothDevice.BOND_BONDED;

import static com.android.settingslib.bluetooth.HearingAidInfo.DeviceSide.SIDE_INVALID;
import static com.android.settingslib.bluetooth.hearingdevices.metrics.HearingDeviceLocalDataManager.Data.INVALID_VOLUME;
import static com.android.settingslib.bluetooth.hearingdevices.ui.ExpandableControlUi.SIDE_UNIFIED;
import static com.android.settingslib.bluetooth.hearingdevices.ui.ExpandableControlUi.VALID_SIDES;

import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.os.SystemClock;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.util.Log;
import android.util.SparseBooleanArray;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.android.settingslib.R;
import com.android.settingslib.bluetooth.BluetoothCallback;
import com.android.settingslib.bluetooth.BluetoothEventManager;
import com.android.settingslib.bluetooth.CachedBluetoothDevice;
import com.android.settingslib.bluetooth.LocalBluetoothManager;
import com.android.settingslib.bluetooth.VolumeControlProfile;
import com.android.settingslib.bluetooth.hearingdevices.AmbientVolumeController;
import com.android.settingslib.bluetooth.hearingdevices.metrics.HearingDeviceLocalDataManager;
import com.android.settingslib.utils.ThreadUtils;

import com.google.common.collect.BiMap;
import com.google.common.collect.HashBiMap;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/** This class controls ambient volume UI with local and remote ambient data. */
public class AmbientVolumeUiController
        implements HearingDeviceLocalDataManager.OnDeviceLocalDataChangeListener,
                AmbientVolumeController.AmbientVolumeControlCallback,
                AmbientVolumeUi.AmbientVolumeUiListener,
                BluetoothCallback,
                CachedBluetoothDevice.Callback {

    private static final String TAG = "AmbientVolumeUiController";
    private static final long SYNC_DELAY_MS = 1200L;
    private static final long COMMAND_DELAY_MS = 1000L;

    private final Context mContext;
    private final BluetoothEventManager mEventManager;
    private final AmbientVolumeUi mAmbientLayout;
    private final AmbientVolumeController mVolumeController;
    private final HearingDeviceLocalDataManager mLocalDataManager;

    private final Set<CachedBluetoothDevice> mCachedDevices = new ArraySet<>();
    private final BiMap<Integer, BluetoothDevice> mSideToDeviceMap = HashBiMap.create();
    private CachedBluetoothDevice mCachedDevice;
    private boolean mShowUiWhenLocalDataExist = true;
    private boolean mStarted = false;

    private static final long TOAST_INTERVAL_MS = 2000L;
    private static final long NEVER_SHOWN = -1L;
    private long mLastToastTime = NEVER_SHOWN;

    public AmbientVolumeUiController(
            @NonNull Context context,
            @NonNull LocalBluetoothManager bluetoothManager,
            @NonNull AmbientVolumeUi ambientLayout) {
        mContext = context;
        mEventManager = bluetoothManager.getEventManager();
        mAmbientLayout = ambientLayout;
        mAmbientLayout.setListener(this);
        mVolumeController = new AmbientVolumeController(bluetoothManager.getProfileManager(), this);
        mLocalDataManager = new HearingDeviceLocalDataManager(context);
        mLocalDataManager.setOnDeviceLocalDataChangeListener(
                this, ThreadUtils.getBackgroundExecutor());
    }

    @VisibleForTesting
    public AmbientVolumeUiController(
            @NonNull Context context,
            @NonNull LocalBluetoothManager bluetoothManager,
            @NonNull AmbientVolumeUi ambientLayout,
            @NonNull AmbientVolumeController volumeController,
            @NonNull HearingDeviceLocalDataManager localDataManager) {
        mContext = context;
        mEventManager = bluetoothManager.getEventManager();
        mAmbientLayout = ambientLayout;
        mVolumeController = volumeController;
        mLocalDataManager = localDataManager;
    }

    @Override
    public void onDeviceLocalDataChange(
            @NonNull String address, @Nullable HearingDeviceLocalDataManager.Data data) {
        if (data == null) {
            // The local data is removed because the device is unpaired, do nothing
            return;
        }
        Log.d(TAG, "onDeviceLocalDataChange, address:" + address + ", data:" + data);
        for (BluetoothDevice device : mSideToDeviceMap.values()) {
            if (device.getAnonymizedAddress().equals(address)) {
                postOnMainThread(() -> loadLocalDataToUi(device));
                return;
            }
        }
    }

    @Override
    public void onVolumeControlServiceConnected() {
        mCachedDevices.forEach(
                device ->
                        mVolumeController.registerCallback(
                                ThreadUtils.getBackgroundExecutor(), device.getDevice()));
    }

    @Override
    public void onAmbientChanged(@NonNull BluetoothDevice device, int gainSettings) {
        Log.i(TAG, "onAmbientChanged, value:" + gainSettings + ", device:" + device);
        final HearingDeviceLocalDataManager.Data data = mLocalDataManager.get(device);
        final boolean expanded = mAmbientLayout.isControlExpanded();
        final boolean isInitiatedFromUi =
                (expanded && data.ambient() == gainSettings)
                        || (!expanded && data.groupAmbient() == gainSettings);
        if (isInitiatedFromUi) {
            // The change is initiated from UI, no need to update UI
            return;
        }

        postOnMainThread(
                () -> {
                    if (mAmbientLayout.isControlExpanded()) {
                        final int side =
                                mSideToDeviceMap.inverse().getOrDefault(device, SIDE_INVALID);
                        setVolumeIfValid(side, gainSettings);
                    } else {
                        // The control is collapsed and have to check if we need to expand the
                        // controls by
                        // waiting all remote device's ambient value up-to-date, delay for a while
                        // to avoid
                        // unnecessary expand action.
                        postDelayedOnMainThread(this::refresh, SYNC_DELAY_MS);
                    }
                });
    }

    @Override
    public void onMuteChanged(@NonNull BluetoothDevice device, int mute) {
        Log.i(TAG, "onMuteChanged, mute:" + mute + ", device:" + device);
        final int side = mSideToDeviceMap.inverse().getOrDefault(device, SIDE_INVALID);
        final int muteState = mAmbientLayout.getSliderMuteState(side);
        if (muteState == mute) {
            // The change is initiated from UI, no need to update UI
            return;
        }
        postOnMainThread(
                () -> {
                    mAmbientLayout.setSliderMuteState(side, mute);
                    mAmbientLayout.setSliderMuteState(SIDE_UNIFIED, calculateUnifiedMute());
                    if (mute == MUTE_NOT_MUTED) {
                        loadLocalDataToUi(device);
                    }
                    if (!mAmbientLayout.isControlExpanded()) {
                        // The control is collapsed and have to check if we need to expand the
                        // controls by
                        // waiting all remote device's mute state up-to-date, delay for a while to
                        // avoid
                        // unnecessary expand action.
                        postDelayedOnMainThread(
                                () -> {
                                    int unifiedMuteState =
                                            mAmbientLayout.getSliderMuteState(SIDE_UNIFIED);
                                    if (mute != unifiedMuteState) {
                                        setAmbientControlExpanded(true);
                                    }
                                },
                                SYNC_DELAY_MS);
                    }
                });
    }

    @Override
    public void onCommandFailed(@NonNull BluetoothDevice device) {
        Log.w(TAG, "onCommandFailed, device:" + device);
        postOnMainThread(
                () -> {
                    showErrorToast(R.string.bluetooth_hearing_device_ambient_error);
                    refresh();
                });
    }

    @Override
    public void onExpandIconClick() {
        final AtomicBoolean performUnmuteAction = new AtomicBoolean(false);
        if (!mAmbientLayout.isControlExpanded()
                && mAmbientLayout.getSliderMuteState(SIDE_UNIFIED) == MUTE_NOT_MUTED) {
            // When collapsing the control, the unified slider will be unmuted if at least one of
            // the device is unmuted. We need to unmute all muted device in this case.
            mSideToDeviceMap.forEach(
                    (s, d) -> {
                        if (mAmbientLayout.getSliderMuteState(s) == MUTE_MUTED) {
                            mAmbientLayout.setSliderMuteState(s, MUTE_NOT_MUTED);
                            mVolumeController.setMuted(d, false);
                            performUnmuteAction.set(true);
                        }
                    });
        }

        mSideToDeviceMap.forEach(
                (s, d) -> {
                    int sideMuteState = mAmbientLayout.getSliderMuteState(s);
                    if (sideMuteState == MUTE_NOT_MUTED) {
                        // Apply previous collapsed/expanded volume to remote device
                        HearingDeviceLocalDataManager.Data data = mLocalDataManager.get(d);
                        int volume =
                                mAmbientLayout.isControlExpanded()
                                        ? data.ambient()
                                        : data.groupAmbient();
                        final Runnable setAmbientRunnable =
                                () -> {
                                    mVolumeController.setAmbient(d, volume);
                                };
                        if (performUnmuteAction.get()) {
                            // Delay set ambient on remote device since the immediately sequential
                            // command
                            // might get failed sometimes
                            postDelayedOnMainThread(setAmbientRunnable, COMMAND_DELAY_MS);
                        } else {
                            setAmbientRunnable.run();
                        }
                    }
                    // Update new value to local data
                    mLocalDataManager.updateAmbientControlExpanded(
                            d, mAmbientLayout.isControlExpanded());
                });
        mLocalDataManager.flush();
    }

    @Override
    public void onSliderMuteIconClick(int side, boolean muted) {
        final Set<BluetoothDevice> targetDevices = new ArraySet<>();
        if (side == SIDE_UNIFIED) {
            targetDevices.addAll(mSideToDeviceMap.values());
            mSideToDeviceMap
                    .keySet()
                    .forEach(
                            s -> {
                                mAmbientLayout.setSliderMuteState(
                                        s, muted ? MUTE_MUTED : MUTE_NOT_MUTED);
                            });
        } else {
            targetDevices.add(mSideToDeviceMap.get(side));
            mAmbientLayout.setSliderMuteState(SIDE_UNIFIED, calculateUnifiedMute());
        }
        targetDevices.forEach(
                device -> {
                    mVolumeController.setMuted(device, muted);
                    if (!muted) {
                        loadLocalDataToUi(device);
                    }
                });
    }

    @Override
    public void onSliderValueChange(int side, int value) {
        Log.d(TAG, "onSliderValueChange: side=" + side + ", value=" + value);
        setVolumeIfValid(side, value);

        Set<BluetoothDevice> targetDevices = new ArraySet<>();
        if (side == SIDE_UNIFIED) {
            targetDevices.addAll(mSideToDeviceMap.values());
        } else {
            targetDevices.add(mSideToDeviceMap.get(side));
        }
        Runnable setAmbientRunnable =
                () -> targetDevices.forEach(device -> mVolumeController.setAmbient(device, value));
        boolean performUnmuteAction = false;
        if (mAmbientLayout.getSliderMuteState(side) == MUTE_MUTED) {
            // User drag on the slider when muted. Unmute corresponding device first.
            mAmbientLayout.setSliderMuteState(side, MUTE_NOT_MUTED);
            targetDevices.forEach(device -> mVolumeController.setMuted(device, false));
            performUnmuteAction = true;
        }
        if (performUnmuteAction) {
            // Delay set ambient on remote device since the immediately sequential command
            // might get failed sometimes
            postDelayedOnMainThread(setAmbientRunnable, COMMAND_DELAY_MS);
        } else {
            setAmbientRunnable.run();
        }
    }

    @Override
    public void onProfileConnectionStateChanged(
            @NonNull CachedBluetoothDevice cachedDevice, int state, int bluetoothProfile) {
        if (bluetoothProfile == BluetoothProfile.VOLUME_CONTROL
                && state == BluetoothProfile.STATE_CONNECTED
                && mCachedDevices.contains(cachedDevice)) {
            // After VCP connected, AICS may not ready yet and still return invalid value, delay
            // a while to wait AICS ready as a workaround
            postDelayedOnMainThread(this::refresh, SYNC_DELAY_MS);
        }
    }

    @Override
    public void onDeviceAttributesChanged() {
        mCachedDevices.forEach(
                device -> {
                    device.unregisterCallback(this);
                    mVolumeController.unregisterCallback(device.getDevice());
                });
        postOnMainThread(
                () -> {
                    loadDevice(mCachedDevice);
                    ThreadUtils.postOnBackgroundThread(
                            () -> {
                                mCachedDevices.forEach(
                                        device -> {
                                            device.registerCallback(
                                                    ThreadUtils.getBackgroundExecutor(), this);
                                            mVolumeController.registerCallback(
                                                    ThreadUtils.getBackgroundExecutor(),
                                                    device.getDevice());
                                        });
                            });
                });
    }

    /**
     * Registers callbacks and listeners, this should be called when needs to start listening to
     * events.
     */
    public void start() {
        if (mStarted) {
            return;
        }
        mStarted = true;
        mEventManager.registerCallback(this);
        mLocalDataManager.start();
        mCachedDevices.forEach(
                device -> {
                    device.registerCallback(ThreadUtils.getBackgroundExecutor(), this);
                    mVolumeController.registerCallback(
                            ThreadUtils.getBackgroundExecutor(), device.getDevice());
                });
        postOnMainThread(this::refresh);
    }

    /**
     * Unregisters callbacks and listeners, this should be called when no longer needs to listen to
     * events.
     */
    public void stop() {
        if (!mStarted) {
            return;
        }
        mStarted = false;
        mEventManager.unregisterCallback(this);
        mLocalDataManager.stop();
        mCachedDevices.forEach(
                device -> {
                    device.unregisterCallback(this);
                    mVolumeController.unregisterCallback(device.getDevice());
                });
    }

    /**
     * Loads all devices in the same set with {@code cachedDevice} and create corresponding sliders.
     *
     * <p>If the device has valid ambient control points, the ambient volume UI will be visible.
     *
     * @param cachedDevice the remote device
     */
    public void loadDevice(CachedBluetoothDevice cachedDevice) {
        Log.i(TAG, "loadDevice, device=" + cachedDevice);
        mCachedDevice = cachedDevice;
        mSideToDeviceMap.clear();
        mCachedDevices.clear();
        boolean deviceSupportVcp =
                cachedDevice != null
                        && cachedDevice.getProfiles().stream()
                                .anyMatch(p -> p instanceof VolumeControlProfile);
        if (!deviceSupportVcp) {
            mAmbientLayout.setVisible(false);
            return;
        }

        // load devices in the same set
        if (VALID_SIDES.contains(cachedDevice.getDeviceSide())
                && cachedDevice.getBondState() == BOND_BONDED) {
            mSideToDeviceMap.put(cachedDevice.getDeviceSide(), cachedDevice.getDevice());
            mCachedDevices.add(cachedDevice);
        }
        for (CachedBluetoothDevice memberDevice : cachedDevice.getMemberDevice()) {
            if (VALID_SIDES.contains(memberDevice.getDeviceSide())
                    && memberDevice.getBondState() == BOND_BONDED) {
                mSideToDeviceMap.put(memberDevice.getDeviceSide(), memberDevice.getDevice());
                mCachedDevices.add(memberDevice);
            }
        }

        mAmbientLayout.setControlExpandable(mSideToDeviceMap.size() > 1);
        mAmbientLayout.setupSliders(mSideToDeviceMap.keySet());
        if (mStarted) {
            // We have to check if we need to expand the controls by getting all remote
            // device's ambient value, delay for a while to wait all remote devices connected and
            // updated to the latest value to avoid unnecessary expand action.
            postDelayedOnMainThread(this::refresh, SYNC_DELAY_MS);
        }
    }

    /** Refreshes the ambient volume UI. */
    public void refresh() {
        if (isAmbientControlAvailable()) {
            mAmbientLayout.setVisible(true);
            loadRemoteDataToUi();
        } else {
            mAmbientLayout.setVisible(false);
        }
    }

    /** Sets if the ambient volume UI should be visible when local ambient data exist. */
    public void setShowUiWhenLocalDataExist(boolean shouldShow) {
        mShowUiWhenLocalDataExist = shouldShow;
    }

    /** Sets the ambient to the corresponding control slider. */
    private void setVolumeIfValid(int side, int volume) {
        if (volume == INVALID_VOLUME) {
            return;
        }
        mAmbientLayout.setSliderValue(side, volume);
        // Update new value to local data
        if (side == SIDE_UNIFIED) {
            mSideToDeviceMap.forEach((s, d) -> mLocalDataManager.updateGroupAmbient(d, volume));
        } else {
            mLocalDataManager.updateAmbient(mSideToDeviceMap.get(side), volume);
        }
        mLocalDataManager.flush();
    }

    private void loadLocalDataToUi(BluetoothDevice device) {
        final HearingDeviceLocalDataManager.Data data = mLocalDataManager.get(device);
        Log.d(TAG, "loadLocalDataToUi, data=" + data + ", device=" + device);
        final int side = mSideToDeviceMap.inverse().getOrDefault(device, SIDE_INVALID);
        if (isDeviceAmbientControlAvailable(device)
                && mAmbientLayout.getSliderMuteState(side) == MUTE_NOT_MUTED) {
            setVolumeIfValid(side, data.ambient());
            setVolumeIfValid(SIDE_UNIFIED, data.groupAmbient());
        }
        setAmbientControlExpanded(data.ambientControlExpanded());
    }

    private void loadRemoteDataToUi() {
        final Map<Integer, AmbientVolumeController.RemoteAmbientState> deviceStates =
                new ArrayMap<>();
        mSideToDeviceMap.forEach(
                (side, device) -> {
                    deviceStates.put(side, mVolumeController.refreshAmbientState(device));
                });
        Log.i(TAG, "loadRemoteDataToUi, states=" + deviceStates);
        // Expand the controls if devices have different remote state
        if (shouldExpandControls(deviceStates)) {
            setAmbientControlExpanded(true);
        }

        // Update ambient range. This should be done first since the muted state and enabled state
        // will set the value to minimum value.
        final AtomicInteger unifiedMin = new AtomicInteger(Integer.MIN_VALUE);
        final AtomicInteger unifiedMax = new AtomicInteger(Integer.MAX_VALUE);
        final SparseBooleanArray validRangeMap = new SparseBooleanArray();
        mSideToDeviceMap.forEach(
                (side, device) -> {
                    final int ambientMax = mVolumeController.getAmbientMax(device);
                    final int ambientMin = mVolumeController.getAmbientMin(device);
                    final boolean isRangeValid = isSliderRangeValid(ambientMin, ambientMax);
                    validRangeMap.put(side, isRangeValid);
                    if (isRangeValid) {
                        mAmbientLayout.setSliderRange(side, ambientMin, ambientMax);
                        unifiedMin.set(Math.max(unifiedMin.get(), ambientMin));
                        unifiedMax.set(Math.min(unifiedMax.get(), ambientMax));
                    }
                });
        final boolean isUnifiedRangeValid = isSliderRangeValid(unifiedMin.get(), unifiedMax.get());
        if (isUnifiedRangeValid) {
            mAmbientLayout.setSliderRange(SIDE_UNIFIED, unifiedMin.get(), unifiedMax.get());
        }

        // Update ambient volume
        if (mAmbientLayout.isControlExpanded()) {
            mSideToDeviceMap.forEach(
                    (side, device) -> {
                        AmbientVolumeController.RemoteAmbientState state = deviceStates.get(side);
                        int ambient = state != null ? state.gainSetting() : INVALID_VOLUME;
                        setVolumeIfValid(side, ambient);
                    });
        } else {
            setVolumeIfValid(SIDE_UNIFIED, calculateUnifiedAmbient(deviceStates));
        }
        // Initialize local data between side and group value.
        initLocalAmbientDataIfNeeded();

        // Update slider mute state. This should be done after loading remote ambient into local
        // database since we'll show minimum value of the slider instead of the remote value if the
        // device is muted.
        mSideToDeviceMap.forEach(
                (side, device) -> {
                    AmbientVolumeController.RemoteAmbientState state = deviceStates.get(side);
                    int muteState = state != null ? state.mute() : MUTE_DISABLED;
                    mAmbientLayout.setSliderMuteState(side, muteState);
                });
        mAmbientLayout.setSliderMuteState(SIDE_UNIFIED, calculateUnifiedMute());

        // Update slider enabled state. This should be done after loading remote ambient into local
        // database since we'll overwrite minimum value of the slider instead of the remote value if
        // the slider is disabled.
        final AtomicBoolean isAnySliderEnabled = new AtomicBoolean(false);
        mSideToDeviceMap.forEach(
                (side, device) -> {
                    final boolean isValidRange = validRangeMap.get(side, false);
                    final boolean enabled = isValidRange && isDeviceAmbientControlAvailable(device);
                    mAmbientLayout.setSliderEnabled(side, enabled);
                    if (enabled) {
                        isAnySliderEnabled.set(true);
                    }
                });
        final boolean unifiedEnabled = isUnifiedRangeValid && isAnySliderEnabled.get();
        mAmbientLayout.setSliderEnabled(SIDE_UNIFIED, unifiedEnabled);
    }

    private boolean shouldExpandControls(
            Map<Integer, AmbientVolumeController.RemoteAmbientState> deviceStates) {
        if (deviceStates.size() <= 1) {
            return false;
        }
        Integer firstAmbient = null;
        Integer firstMute = null;
        for (AmbientVolumeController.RemoteAmbientState state : deviceStates.values()) {
            if (state == null) {
                continue;
            }
            int ambient = state.gainSetting();
            if (ambient != INVALID_VOLUME) {
                if (firstAmbient == null) {
                    firstAmbient = ambient;
                } else if (ambient != firstAmbient) {
                    return true;
                }
            }
            int mute = state.mute();
            if (mute != MUTE_DISABLED) {
                if (firstMute == null) {
                    firstMute = mute;
                } else if (mute != firstMute) {
                    return true;
                }
            }
        }
        return false;
    }

    private void setAmbientControlExpanded(boolean expanded) {
        mAmbientLayout.setControlExpanded(expanded);
        mSideToDeviceMap.forEach(
                (s, d) -> {
                    // Update new value to local data
                    mLocalDataManager.updateAmbientControlExpanded(d, expanded);
                });
        mLocalDataManager.flush();
    }

    /** Checks if any device in the same set has valid ambient control points */
    public boolean isAmbientControlAvailable() {
        for (BluetoothDevice device : mSideToDeviceMap.values()) {
            if (mShowUiWhenLocalDataExist) {
                // Found local ambient data
                if (mLocalDataManager.get(device).hasAmbientData()) {
                    return true;
                }
            }
            // Found remote ambient control points
            if (isDeviceAmbientControlAvailable(device)) {
                return true;
            }
        }
        return false;
    }

    private void initLocalAmbientDataIfNeeded() {
        int smallerVolumeAmongGroup = Integer.MAX_VALUE;
        for (BluetoothDevice device : mSideToDeviceMap.values()) {
            HearingDeviceLocalDataManager.Data data = mLocalDataManager.get(device);
            if (data.ambient() != INVALID_VOLUME) {
                smallerVolumeAmongGroup = Math.min(data.ambient(), smallerVolumeAmongGroup);
            } else if (data.groupAmbient() != INVALID_VOLUME) {
                // Initialize side ambient from group ambient value
                mLocalDataManager.updateAmbient(device, data.groupAmbient());
            }
        }
        if (smallerVolumeAmongGroup != Integer.MAX_VALUE) {
            for (BluetoothDevice device : mSideToDeviceMap.values()) {
                HearingDeviceLocalDataManager.Data data = mLocalDataManager.get(device);
                if (data.groupAmbient() == INVALID_VOLUME) {
                    // Initialize group ambient from smaller side ambient value
                    mLocalDataManager.updateGroupAmbient(device, smallerVolumeAmongGroup);
                }
            }
        }
        mLocalDataManager.flush();
    }

    private boolean isSliderRangeValid(int min, int max) {
        return min < max
                && min != INVALID_VOLUME
                && max != INVALID_VOLUME
                && min != Integer.MIN_VALUE
                && max != Integer.MAX_VALUE;
    }

    private int calculateUnifiedAmbient(
            Map<Integer, AmbientVolumeController.RemoteAmbientState> deviceStates) {
        for (int side : VALID_SIDES) {
            if (side == SIDE_UNIFIED) {
                continue;
            }
            if (deviceStates.containsKey(side)) {
                AmbientVolumeController.RemoteAmbientState state = deviceStates.get(side);
                int ambient = state != null ? state.gainSetting() : INVALID_VOLUME;
                if (ambient != INVALID_VOLUME) {
                    return ambient;
                }
            }
        }
        return INVALID_VOLUME;
    }

    private int calculateUnifiedMute() {
        boolean anyUnmuted = false;
        boolean anyEnabled = false;

        for (int side : mSideToDeviceMap.keySet()) {
            int mute = mAmbientLayout.getSliderMuteState(side);
            if (mute != MUTE_DISABLED) {
                anyEnabled = true;
            }
            if (mute == MUTE_NOT_MUTED) {
                anyUnmuted = true;
            }
        }

        if (!anyEnabled) {
            return MUTE_DISABLED;
        } else if (anyUnmuted) {
            return MUTE_NOT_MUTED;
        } else {
            return MUTE_MUTED;
        }
    }

    private boolean isDeviceAmbientControlAvailable(BluetoothDevice device) {
        return device.isConnected() && mVolumeController.isAmbientControlAvailable(device);
    }

    private void postOnMainThread(Runnable runnable) {
        mContext.getMainThreadHandler().post(runnable);
    }

    private void postDelayedOnMainThread(Runnable runnable, long delay) {
        mContext.getMainThreadHandler().postDelayed(runnable, delay);
    }

    private void showErrorToast(int stringResId) {
        long currentTime = SystemClock.elapsedRealtime();
        if (mLastToastTime == NEVER_SHOWN || currentTime - mLastToastTime > TOAST_INTERVAL_MS) {
            Toast.makeText(mContext, stringResId, Toast.LENGTH_SHORT).show();
            mLastToastTime = currentTime;
        }
    }
}
