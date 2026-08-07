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

package com.android.server.audio;

import static android.media.AudioManager.ADJUST_UNMUTE;
import static android.media.AudioManager.STREAM_ACCESSIBILITY;
import static android.media.AudioManager.STREAM_ALARM;
import static android.media.AudioManager.STREAM_ASSISTANT;
import static android.media.AudioManager.STREAM_MUSIC;
import static android.media.AudioManager.STREAM_NOTIFICATION;
import static android.media.AudioManager.STREAM_RING;
import static android.media.AudioManager.STREAM_SYSTEM;
import static android.media.AudioManager.STREAM_VOICE_CALL;

import static com.android.media.audio.Flags.FLAG_ABSOLUTE_VOLUME_RAMP_ON_STREAM_SWITCH;
import static com.android.server.audio.AbsoluteVolumeRampHelper.VSS_INDEX_SPACE_MULTIPLIER;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.AppOpsManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioDeviceAttributes;
import android.media.AudioManager;
import android.media.AudioSystem;
import android.media.audiopolicy.AudioVolumeGroup;
import android.os.IpcDataCache;
import android.os.Looper;
import android.os.PermissionEnforcer;
import android.os.test.TestLooper;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.CheckFlagsRule;
import android.platform.test.flag.junit.DeviceFlagsValueProvider;
import android.platform.test.flag.junit.SetFlagsRule;
import android.util.SparseIntArray;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;

import java.util.List;

@RunWith(AndroidJUnit4.class)
@Presubmit
public class AbsoluteVolumeRampHelperTest {

    private static final int DEFAULT_STREAM_VOLUME = 2;

    @Rule
    public final MockitoRule mockito = MockitoJUnit.rule();

    @Rule
    public final CheckFlagsRule mCheckFlagsRule =
            DeviceFlagsValueProvider.createCheckFlagsRule();

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private MyAudioService mAudioService;
    private AudioManager mAm;
    private Context mContext;
    private AudioSystemAdapter mSpyAudioSystem;
    private SettingsAdapter mSettingsAdapter;
    @Spy
    private NoOpSystemServerAdapter mSpySystemServer;
    @Mock
    private AudioStatsLogAdapter mSpyAudioStats;
    @Mock
    private AppOpsManager mMockAppOpsManager;
    @Mock
    private PermissionEnforcer mMockPermissionEnforcer;
    @Mock
    private AudioServerPermissionProvider mMockPermissionProvider;
    @Mock
    private AudioVolumeGroupHelperBase mAudioVolumeGroupHelper;
    @Mock
    private AudioPolicyFacade mMockAudioPolicy;

    private AudioVolumeGroup mAudioMusicVolumeGroup;
    private TestLooper mTestLooper;
    private boolean mIsAutomotive;

    @Before
    public void setUp() throws Exception {
        IpcDataCache.disableForTestMode();

        mContext = InstrumentationRegistry.getInstrumentation().getTargetContext();
        mTestLooper = new TestLooper();

        var audioManager = mContext.getSystemService(AudioManager.class);
        var productStrategies = audioManager.getAudioProductStrategies();
        var noOpAudioSystem = new NoOpAudioSystemAdapter();
        noOpAudioSystem.configureAudioProductStrategies(productStrategies);
        noOpAudioSystem.configureMinMaxVolumeGroupValues(
                AudioTestUtils.getMinGroupValues(productStrategies, audioManager),
                AudioTestUtils.getMaxGroupValues(productStrategies, audioManager));
        noOpAudioSystem.configureDevicesForAttributes(List.of(
                new AudioDeviceAttributes(AudioSystem.DEVICE_OUT_BLUETOOTH_A2DP, "custom"),
                new AudioDeviceAttributes(AudioSystem.DEVICE_OUT_BLE_HEADSET, "custom_ble")));
        mSpyAudioSystem = spy(noOpAudioSystem);
        mSettingsAdapter = new NoOpSettingsAdapter();

        mAudioMusicVolumeGroup = getStreamTypeVolumeGroup(STREAM_MUSIC);
        if (mAudioMusicVolumeGroup != null) {
            when(mAudioVolumeGroupHelper.getAudioVolumeGroups()).thenReturn(
                    List.of(mAudioMusicVolumeGroup));
        }

        mAm = mContext.getSystemService(AudioManager.class);

        ((NoOpAudioSystemAdapter) mSpyAudioSystem)
                .configureAudioProductStrategies(mAm.getAudioProductStrategies());

        MyAudioService.sSlewRate = 2 * VSS_INDEX_SPACE_MULTIPLIER; // 2 steps
        MyAudioService.sRampFrequencyMs = 100;
        mAudioService = new MyAudioService(mContext, mSpyAudioSystem, mSpySystemServer,
                mSettingsAdapter, mSpyAudioStats, mAudioVolumeGroupHelper, mMockAudioPolicy,
                mTestLooper.getLooper(), mMockAppOpsManager, mMockPermissionEnforcer,
                mMockPermissionProvider);
        ((NoOpAudioSystemAdapter) mSpyAudioSystem).setAudioService(mAudioService);
        mAudioService.setMuteAffectedStreams(AudioSystem.DEFAULT_MUTE_STREAMS_AFFECTED);

        mTestLooper.dispatchAll();
        prepareAudioServiceState();
        mTestLooper.dispatchAll();

        reset(mSpyAudioSystem);

        mIsAutomotive = mContext.getPackageManager().hasSystemFeature(
                PackageManager.FEATURE_AUTOMOTIVE);
    }

    private void prepareAudioServiceState() throws Exception {
        int[] usedStreamTypes =
                {STREAM_MUSIC, STREAM_NOTIFICATION, STREAM_RING, STREAM_ALARM, STREAM_SYSTEM,
                        STREAM_VOICE_CALL, STREAM_ACCESSIBILITY};
        for (int streamType : usedStreamTypes) {
            mAudioService.setStreamVolume(streamType, DEFAULT_STREAM_VOLUME, /*flags=*/0,
                    mContext.getOpPackageName());
            mAudioService.adjustStreamVolume(streamType, ADJUST_UNMUTE, /*flags=*/0,
                    mContext.getOpPackageName());
        }

        if (!mIsAutomotive) {
            mAudioService.setRingerModeInternal(AudioManager.RINGER_MODE_NORMAL,
                    mContext.getOpPackageName());
            mAudioService.setRingerModeExternal(AudioManager.RINGER_MODE_NORMAL,
                    mContext.getOpPackageName());
        }
    }

    private AudioVolumeGroup getStreamTypeVolumeGroup(int streamType) {
        final List<AudioVolumeGroup> audioVolumeGroups = AudioManager.getAudioVolumeGroups();
        for (AudioVolumeGroup vg : audioVolumeGroups) {
            for (int stream : vg.getLegacyStreamTypes()) {
                if (stream == streamType) {
                    return vg;
                }
            }
        }
        return null;
    }

    @After
    public void tearDown() {
        MyAudioService.sSlewRate = -1;
        MyAudioService.sRampFrequencyMs = -1;
    }

    private void triggerOnUpdateContextualVolumes() throws Exception {
        java.lang.reflect.Method method = AudioService.class
                .getDeclaredMethod("onUpdateContextualVolumes");
        method.setAccessible(true);
        method.invoke(mAudioService);
    }

    private int getLastSentAbsVolIndex() {
        return mAudioService.getAbsoluteVolumeRampHelper().getLastSentAbsVolIndex();
    }

    private boolean isRampingAbsVolume() {
        return mAudioService.getAbsoluteVolumeRampHelper().isRampingAbsVolume();
    }

    @Test
    @android.platform.test.annotations.EnableFlags(FLAG_ABSOLUTE_VOLUME_RAMP_ON_STREAM_SWITCH)
    public void testAbsoluteVolumeRampOnStreamSwitch() throws Exception {
        mAudioService.setAvrcpAbsoluteVolumeSupported(true);
        mTestLooper.dispatchAll();

        mAudioService.setDeviceForStream(STREAM_MUSIC, AudioSystem.DEVICE_OUT_BLUETOOTH_A2DP);
        mAudioService.setDeviceForStream(STREAM_ASSISTANT, AudioSystem.DEVICE_OUT_BLUETOOTH_A2DP);

        mAudioService.setStreamVolume(STREAM_MUSIC, 5, 0, mContext.getOpPackageName());
        mAudioService.setStreamVolume(STREAM_ASSISTANT, 10, 0, mContext.getOpPackageName());
        mTestLooper.dispatchAll();

        mAudioService.setMockBluetoothContextualVolumeStream(STREAM_MUSIC);
        triggerOnUpdateContextualVolumes();
        mTestLooper.dispatchAll();

        assertEquals(50, getLastSentAbsVolIndex());
        assertEquals(false, isRampingAbsVolume());

        mAudioService.setMockBluetoothContextualVolumeStream(STREAM_ASSISTANT);
        triggerOnUpdateContextualVolumes();

        assertEquals(true, isRampingAbsVolume());

        int oldVal = mAudioService.rescaleIndex(50, STREAM_MUSIC, STREAM_ASSISTANT);
        int targetVal = 100;
        int currentVal = oldVal;

        // Step 1 (immediate)
        currentVal = Math.min(currentVal + 20, targetVal);
        assertEquals(currentVal, getLastSentAbsVolIndex());

        while (currentVal < targetVal) {
            assertEquals(true, isRampingAbsVolume());
            mTestLooper.moveTimeForward(100);
            mTestLooper.dispatchAll();
            currentVal = Math.min(currentVal + 20, targetVal);
            assertEquals(currentVal, getLastSentAbsVolIndex());
        }
        assertEquals(false, isRampingAbsVolume());
    }

    @Test
    @android.platform.test.annotations.EnableFlags(FLAG_ABSOLUTE_VOLUME_RAMP_ON_STREAM_SWITCH)
    public void testAbsoluteVolumeRampUpdateTarget() throws Exception {
        mAudioService.setAvrcpAbsoluteVolumeSupported(true);
        mTestLooper.dispatchAll();

        mAudioService.setDeviceForStream(STREAM_MUSIC, AudioSystem.DEVICE_OUT_BLUETOOTH_A2DP);
        mAudioService.setDeviceForStream(STREAM_ASSISTANT, AudioSystem.DEVICE_OUT_BLUETOOTH_A2DP);

        mAudioService.setStreamVolume(STREAM_MUSIC, 5, 0, mContext.getOpPackageName());
        mAudioService.setStreamVolume(STREAM_ASSISTANT, 10, 0, mContext.getOpPackageName());
        mTestLooper.dispatchAll();

        mAudioService.setMockBluetoothContextualVolumeStream(STREAM_MUSIC);
        triggerOnUpdateContextualVolumes();
        mTestLooper.dispatchAll();

        mAudioService.setMockBluetoothContextualVolumeStream(STREAM_ASSISTANT);
        triggerOnUpdateContextualVolumes();

        assertEquals(true, isRampingAbsVolume());

        int oldVal = mAudioService.rescaleIndex(50, STREAM_MUSIC, STREAM_ASSISTANT);
        int targetVal = 100;
        int currentVal = oldVal;

        // Step 1 (immediate)
        currentVal = Math.min(currentVal + 20, targetVal);
        assertEquals(currentVal, getLastSentAbsVolIndex());

        // During ramp, setStreamVolume to 12 (120) should update target.
        mAudioService.setStreamVolume(STREAM_ASSISTANT, 12, 0, mContext.getOpPackageName());
        mTestLooper.dispatchAll();
        assertEquals(12, mAudioService.getStreamVolume(STREAM_ASSISTANT));
        targetVal = 120;

        while (currentVal < targetVal) {
            assertEquals(true, isRampingAbsVolume());
            mTestLooper.moveTimeForward(100);
            mTestLooper.dispatchAll();
            currentVal = Math.min(currentVal + 20, targetVal);
            assertEquals(currentVal, getLastSentAbsVolIndex());
        }
        assertEquals(false, isRampingAbsVolume());
    }

    @Test
    @android.platform.test.annotations.EnableFlags(FLAG_ABSOLUTE_VOLUME_RAMP_ON_STREAM_SWITCH)
    public void testAbsoluteVolumeRampStreamMismatch() throws Exception {
        mAudioService.setAvrcpAbsoluteVolumeSupported(true);
        mTestLooper.dispatchAll();

        mAudioService.setDeviceForStream(STREAM_MUSIC, AudioSystem.DEVICE_OUT_BLUETOOTH_A2DP);
        mAudioService.setDeviceForStream(STREAM_ASSISTANT, AudioSystem.DEVICE_OUT_BLUETOOTH_A2DP);

        final int musicStartVolume = 5;
        final int assistantTargetVolume = 10;
        mAudioService.setStreamVolume(STREAM_MUSIC, musicStartVolume, 0,
                mContext.getOpPackageName());
        mAudioService.setStreamVolume(STREAM_ASSISTANT, assistantTargetVolume, 0,
                mContext.getOpPackageName());
        mTestLooper.dispatchAll();

        // Start with Music
        mAudioService.setMockBluetoothContextualVolumeStream(STREAM_MUSIC);
        triggerOnUpdateContextualVolumes();
        mTestLooper.dispatchAll();

        // Switch to Assistant -> starts ramp on Assistant
        mAudioService.setMockBluetoothContextualVolumeStream(STREAM_ASSISTANT);
        triggerOnUpdateContextualVolumes();

        assertEquals(true, isRampingAbsVolume());

        int oldVal = mAudioService.rescaleIndex(musicStartVolume * VSS_INDEX_SPACE_MULTIPLIER,
                STREAM_MUSIC, STREAM_ASSISTANT);
        int currentVal = oldVal;

        // Step 1 (immediate)
        int assistantTargetVal = assistantTargetVolume * VSS_INDEX_SPACE_MULTIPLIER;
        int slewRate = 2 * VSS_INDEX_SPACE_MULTIPLIER;
        currentVal = Math.min(currentVal + slewRate, assistantTargetVal);
        assertEquals(currentVal, getLastSentAbsVolIndex());

        // During ramp, receive volume command for STREAM_MUSIC to 15 (150 scaled).
        // First simulate that the contextual stream has changed to MUSIC (e.g. focus change)
        // but onUpdateContextualVolumes hasn't processed yet.
        mAudioService.setMockBluetoothContextualVolumeStream(STREAM_MUSIC);
        final int musicNewVolume = 15;
        mAudioService.setStreamVolume(STREAM_MUSIC, musicNewVolume, 0, mContext.getOpPackageName());
        mTestLooper.dispatchAll();

        int musicStart = mAudioService.rescaleIndex(currentVal, STREAM_ASSISTANT, STREAM_MUSIC);
        int musicTargetVal = musicNewVolume * VSS_INDEX_SPACE_MULTIPLIER;
        int musicStep1 = Math.min(musicStart + slewRate, musicTargetVal);

        assertEquals(musicStep1, getLastSentAbsVolIndex());
        assertEquals(true, isRampingAbsVolume());

        currentVal = musicStep1;
        while (currentVal < musicTargetVal) {
            assertEquals(true, isRampingAbsVolume());
            mTestLooper.moveTimeForward(100);
            mTestLooper.dispatchAll();
            currentVal = Math.min(currentVal + slewRate, musicTargetVal);
            assertEquals(currentVal, getLastSentAbsVolIndex());
        }
        assertEquals(false, isRampingAbsVolume());
    }

    @Test
    @android.platform.test.annotations.EnableFlags(FLAG_ABSOLUTE_VOLUME_RAMP_ON_STREAM_SWITCH)
    public void testAbsoluteVolumeRampUpdateTargetLowerThanCurrent() throws Exception {
        mAudioService.setAvrcpAbsoluteVolumeSupported(true);
        mTestLooper.dispatchAll();

        mAudioService.setDeviceForStream(STREAM_MUSIC, AudioSystem.DEVICE_OUT_BLUETOOTH_A2DP);
        mAudioService.setDeviceForStream(STREAM_ASSISTANT, AudioSystem.DEVICE_OUT_BLUETOOTH_A2DP);

        mAudioService.setStreamVolume(STREAM_MUSIC, 5, 0, mContext.getOpPackageName());
        mAudioService.setStreamVolume(STREAM_ASSISTANT, 10, 0, mContext.getOpPackageName());
        mTestLooper.dispatchAll();

        mAudioService.setMockBluetoothContextualVolumeStream(STREAM_MUSIC);
        triggerOnUpdateContextualVolumes();
        mTestLooper.dispatchAll();

        mAudioService.setMockBluetoothContextualVolumeStream(STREAM_ASSISTANT);
        triggerOnUpdateContextualVolumes();

        assertEquals(true, isRampingAbsVolume());

        int oldVal = mAudioService.rescaleIndex(50, STREAM_MUSIC, STREAM_ASSISTANT);
        int targetVal = 100;
        int currentVal = oldVal;

        // Step 1 (immediate)
        currentVal = Math.min(currentVal + 20, targetVal);
        assertEquals(currentVal, getLastSentAbsVolIndex());

        // Choose a target volume that is guaranteed to be lower than currentVal.
        // currentVal is at least 50 (if oldVal=30, slew=20).
        int lowerVolume = 4;
        int lowerTargetVal = lowerVolume * VSS_INDEX_SPACE_MULTIPLIER;

        mAudioService.setStreamVolume(STREAM_ASSISTANT, lowerVolume, 0,
                mContext.getOpPackageName());
        mTestLooper.dispatchAll();

        assertEquals(false, isRampingAbsVolume());
        assertEquals(lowerTargetVal, getLastSentAbsVolIndex());
        assertEquals(lowerVolume, mAudioService.getStreamVolume(STREAM_ASSISTANT));
    }

    @Test
    @android.platform.test.annotations.EnableFlags(FLAG_ABSOLUTE_VOLUME_RAMP_ON_STREAM_SWITCH)
    public void testAbsoluteVolumeRampCancelledOnNewSwitch() throws Exception {
        mAudioService.setAvrcpAbsoluteVolumeSupported(true);
        mTestLooper.dispatchAll();

        mAudioService.setDeviceForStream(STREAM_MUSIC, AudioSystem.DEVICE_OUT_BLUETOOTH_A2DP);
        mAudioService.setDeviceForStream(STREAM_ASSISTANT, AudioSystem.DEVICE_OUT_BLUETOOTH_A2DP);
        mAudioService.setDeviceForStream(STREAM_ALARM, AudioSystem.DEVICE_OUT_BLUETOOTH_A2DP);

        // Use lower volume for MUSIC to ensure we have room for ALARM ramp
        mAudioService.setStreamVolume(STREAM_MUSIC, 2, 0, mContext.getOpPackageName());
        mAudioService.setStreamVolume(STREAM_ASSISTANT, 10, 0, mContext.getOpPackageName());

        int alarmMax = mAudioService.getStreamMaxVolume(STREAM_ALARM);
        int alarmVolume = Math.min(15, alarmMax);
        mAudioService.setStreamVolume(STREAM_ALARM, alarmVolume, 0, mContext.getOpPackageName());
        mTestLooper.dispatchAll();

        mAudioService.setMockBluetoothContextualVolumeStream(STREAM_MUSIC);
        triggerOnUpdateContextualVolumes();
        mTestLooper.dispatchAll();
        assertEquals(20, getLastSentAbsVolIndex());

        mAudioService.setMockBluetoothContextualVolumeStream(STREAM_ASSISTANT);
        triggerOnUpdateContextualVolumes();
        mTestLooper.dispatchAll();

        // Ramp 1 starts: rescaled(20) -> 100.
        int oldVal1 = mAudioService.rescaleIndex(20, STREAM_MUSIC, STREAM_ASSISTANT);
        int targetVal1 = 100;
        int currentVal = oldVal1;

        // Step 1:
        currentVal = Math.min(currentVal + 20, targetVal1);
        assertEquals(currentVal, getLastSentAbsVolIndex());
        assertEquals(true, isRampingAbsVolume());

        mTestLooper.moveTimeForward(100);
        mTestLooper.dispatchAll();
        // Step 2:
        currentVal = Math.min(currentVal + 20, targetVal1);
        assertEquals(currentVal, getLastSentAbsVolIndex());

        // Switch to ALARM
        mAudioService.setMockBluetoothContextualVolumeStream(STREAM_ALARM);
        triggerOnUpdateContextualVolumes();
        mTestLooper.dispatchAll();

        // Ramp 1 cancelled, Ramp 2 starts from rescaled(currentVal) to alarmVolume.
        int startVal2 = mAudioService.rescaleIndex(currentVal, STREAM_ASSISTANT, STREAM_ALARM);
        int targetVal2 = alarmVolume * VSS_INDEX_SPACE_MULTIPLIER;

        assertEquals(true, isRampingAbsVolume());

        int currentVal2 = startVal2;
        // Step 1 of Ramp 2:
        currentVal2 = Math.min(currentVal2 + 20, targetVal2);
        assertEquals(currentVal2, getLastSentAbsVolIndex());

        while (currentVal2 < targetVal2) {
            assertEquals(true, isRampingAbsVolume());
            mTestLooper.moveTimeForward(100);
            mTestLooper.dispatchAll();
            currentVal2 = Math.min(currentVal2 + 20, targetVal2);
            assertEquals(currentVal2, getLastSentAbsVolIndex());
        }
        assertEquals(false, isRampingAbsVolume());
    }

    @Test
    @android.platform.test.annotations.EnableFlags(FLAG_ABSOLUTE_VOLUME_RAMP_ON_STREAM_SWITCH)
    public void testNoAbsoluteVolumeRampWhenVolumeGoesDown() throws Exception {
        mAudioService.setAvrcpAbsoluteVolumeSupported(true);
        mTestLooper.dispatchAll();

        mAudioService.setDeviceForStream(STREAM_MUSIC, AudioSystem.DEVICE_OUT_BLUETOOTH_A2DP);
        mAudioService.setDeviceForStream(STREAM_ASSISTANT, AudioSystem.DEVICE_OUT_BLUETOOTH_A2DP);

        mAudioService.setStreamVolume(STREAM_MUSIC, 10, 0, mContext.getOpPackageName());
        mAudioService.setStreamVolume(STREAM_ASSISTANT, 5, 0, mContext.getOpPackageName());
        mTestLooper.dispatchAll();

        mAudioService.setMockBluetoothContextualVolumeStream(STREAM_MUSIC);
        triggerOnUpdateContextualVolumes();
        mTestLooper.dispatchAll();
        assertEquals(100, getLastSentAbsVolIndex());

        mAudioService.setMockBluetoothContextualVolumeStream(STREAM_ASSISTANT);
        triggerOnUpdateContextualVolumes();
        mTestLooper.dispatchAll();

        assertEquals(50, getLastSentAbsVolIndex());
        assertEquals(false, isRampingAbsVolume());
    }

    @Test
    @android.platform.test.annotations.DisableFlags(FLAG_ABSOLUTE_VOLUME_RAMP_ON_STREAM_SWITCH)
    public void testNoAbsoluteVolumeRampWhenFlagDisabled() throws Exception {
        mAudioService.setAvrcpAbsoluteVolumeSupported(true);
        mTestLooper.dispatchAll();

        mAudioService.setDeviceForStream(STREAM_MUSIC, AudioSystem.DEVICE_OUT_BLUETOOTH_A2DP);
        mAudioService.setDeviceForStream(STREAM_ASSISTANT, AudioSystem.DEVICE_OUT_BLUETOOTH_A2DP);

        mAudioService.setStreamVolume(STREAM_MUSIC, 5, 0, mContext.getOpPackageName());
        mAudioService.setStreamVolume(STREAM_ASSISTANT, 10, 0, mContext.getOpPackageName());
        mTestLooper.dispatchAll();

        mAudioService.setMockBluetoothContextualVolumeStream(STREAM_MUSIC);
        triggerOnUpdateContextualVolumes();
        mTestLooper.dispatchAll();
        // Since flag is disabled, mLastSentAbsVolIndex should not be updated (remains -1)
        assertEquals(-1, getLastSentAbsVolIndex());

        mAudioService.setMockBluetoothContextualVolumeStream(STREAM_ASSISTANT);
        triggerOnUpdateContextualVolumes();
        mTestLooper.dispatchAll();

        assertEquals(-1, getLastSentAbsVolIndex());
        assertEquals(false, isRampingAbsVolume());
    }

    @Test
    @android.platform.test.annotations.EnableFlags(FLAG_ABSOLUTE_VOLUME_RAMP_ON_STREAM_SWITCH)
    public void testNoAbsoluteVolumeRampWhenNoAssistantInvolved() throws Exception {
        mAudioService.setAvrcpAbsoluteVolumeSupported(true);
        mTestLooper.dispatchAll();

        mAudioService.setDeviceForStream(STREAM_MUSIC, AudioSystem.DEVICE_OUT_BLUETOOTH_A2DP);
        mAudioService.setDeviceForStream(STREAM_ALARM, AudioSystem.DEVICE_OUT_BLUETOOTH_A2DP);

        mAudioService.setStreamVolume(STREAM_MUSIC, 5, 0, mContext.getOpPackageName());

        int alarmMax = mAudioService.getStreamMaxVolume(STREAM_ALARM);
        int alarmVolume = Math.min(15, alarmMax);
        mAudioService.setStreamVolume(STREAM_ALARM, alarmVolume, 0, mContext.getOpPackageName());
        mTestLooper.dispatchAll();

        mAudioService.setMockBluetoothContextualVolumeStream(STREAM_MUSIC);
        triggerOnUpdateContextualVolumes();
        mTestLooper.dispatchAll();
        assertEquals(50, getLastSentAbsVolIndex());

        mAudioService.setMockBluetoothContextualVolumeStream(STREAM_ALARM);
        triggerOnUpdateContextualVolumes();
        mTestLooper.dispatchAll();

        assertEquals(alarmVolume * VSS_INDEX_SPACE_MULTIPLIER, getLastSentAbsVolIndex());
        assertEquals(false, isRampingAbsVolume());
    }

    @Test
    @android.platform.test.annotations.EnableFlags(FLAG_ABSOLUTE_VOLUME_RAMP_ON_STREAM_SWITCH)
    public void testAbsoluteVolumeRampAdjustVolume() throws Exception {
        mAudioService.setAvrcpAbsoluteVolumeSupported(true);
        mTestLooper.dispatchAll();

        mAudioService.setDeviceForStream(STREAM_MUSIC, AudioSystem.DEVICE_OUT_BLUETOOTH_A2DP);
        mAudioService.setDeviceForStream(STREAM_ASSISTANT, AudioSystem.DEVICE_OUT_BLUETOOTH_A2DP);

        mAudioService.setStreamVolume(STREAM_MUSIC, 5, 0, mContext.getOpPackageName());
        mAudioService.setStreamVolume(STREAM_ASSISTANT, 10, 0, mContext.getOpPackageName());
        mTestLooper.dispatchAll();

        mAudioService.setMockBluetoothContextualVolumeStream(STREAM_MUSIC);
        triggerOnUpdateContextualVolumes();
        mTestLooper.dispatchAll();

        mAudioService.setMockBluetoothContextualVolumeStream(STREAM_ASSISTANT);
        triggerOnUpdateContextualVolumes();

        assertEquals(true, isRampingAbsVolume());

        int oldVal = mAudioService.rescaleIndex(50, STREAM_MUSIC, STREAM_ASSISTANT);
        int targetVal = 100;
        int currentVal = oldVal;

        // Step 1 (immediate)
        currentVal = Math.min(currentVal + 20, targetVal);
        assertEquals(currentVal, getLastSentAbsVolIndex());

        // During ramp, adjust volume (RAISE). Stream volume is 10.
        mAudioService.adjustStreamVolume(STREAM_ASSISTANT, AudioManager.ADJUST_RAISE, 0,
                mContext.getOpPackageName());
        mTestLooper.dispatchAll();
        assertEquals(11, mAudioService.getStreamVolume(STREAM_ASSISTANT));
        targetVal = 110;

        // Move time forward 100ms -> Step 2
        mTestLooper.moveTimeForward(100);
        mTestLooper.dispatchAll();
        currentVal = Math.min(currentVal + 20, targetVal);
        assertEquals(currentVal, getLastSentAbsVolIndex());
        assertEquals(true, isRampingAbsVolume());

        // During ramp, adjust volume (LOWER). Stream volume is 11.
        mAudioService.adjustStreamVolume(STREAM_ASSISTANT, AudioManager.ADJUST_LOWER, 0,
                mContext.getOpPackageName());
        mTestLooper.dispatchAll();
        assertEquals(10, mAudioService.getStreamVolume(STREAM_ASSISTANT));
        targetVal = 100;

        // Move time forward 100ms -> Step 3
        mTestLooper.moveTimeForward(100);
        mTestLooper.dispatchAll();
        currentVal = Math.min(currentVal + 20, targetVal);
        assertEquals(currentVal, getLastSentAbsVolIndex());

        while (currentVal < targetVal) {
            assertEquals(true, isRampingAbsVolume());
            mTestLooper.moveTimeForward(100);
            mTestLooper.dispatchAll();
            currentVal = Math.min(currentVal + 20, targetVal);
            assertEquals(currentVal, getLastSentAbsVolIndex());
        }
        assertEquals(false, isRampingAbsVolume());
    }

    @Test
    @android.platform.test.annotations.EnableFlags(FLAG_ABSOLUTE_VOLUME_RAMP_ON_STREAM_SWITCH)
    public void testAbsoluteVolumeRampTransitionOnDeviceSwitch() throws Exception {
        mAudioService.setAvrcpAbsoluteVolumeSupported(true);
        mTestLooper.dispatchAll();

        // 1. Setup BLE_HEADSET volumes first (while it is active)
        mAudioService.setDeviceForStream(STREAM_ASSISTANT, AudioSystem.DEVICE_OUT_BLE_HEADSET);
        mAudioService.setDeviceForStream(STREAM_MUSIC, AudioSystem.DEVICE_OUT_BLE_HEADSET);
        mAudioService.setStreamVolume(STREAM_MUSIC, 8, 0, mContext.getOpPackageName());
        mAudioService.setStreamVolume(STREAM_ASSISTANT, 12, 0, mContext.getOpPackageName());
        mTestLooper.dispatchAll();

        // 2. Switch to A2DP and configure volumes
        mAudioService.setDeviceForStream(STREAM_ASSISTANT, AudioSystem.DEVICE_OUT_BLUETOOTH_A2DP);
        mAudioService.setDeviceForStream(STREAM_MUSIC, AudioSystem.DEVICE_OUT_BLUETOOTH_A2DP);
        mAudioService.setStreamVolume(STREAM_MUSIC, 5, 0, mContext.getOpPackageName());
        mAudioService.setStreamVolume(STREAM_ASSISTANT, 10, 0, mContext.getOpPackageName());
        mTestLooper.dispatchAll();

        // Trigger Music active on A2DP
        mAudioService.setMockBluetoothContextualVolumeStream(STREAM_MUSIC);
        triggerOnUpdateContextualVolumes();
        mTestLooper.dispatchAll();
        assertEquals(50, getLastSentAbsVolIndex());

        // Trigger Assistant active on A2DP -> Ramp 1 starts (rescaled(50) -> 100)
        mAudioService.setMockBluetoothContextualVolumeStream(STREAM_ASSISTANT);
        triggerOnUpdateContextualVolumes();
        mTestLooper.dispatchAll();

        assertEquals(true, isRampingAbsVolume());
        int oldVal1 = mAudioService.rescaleIndex(50, STREAM_MUSIC, STREAM_ASSISTANT);
        int currentVal1 = oldVal1;

        // Step 1 of Ramp 1 (immediate)
        currentVal1 = Math.min(currentVal1 + 20, 100);
        assertEquals(currentVal1, getLastSentAbsVolIndex());

        // 3. Switch device to BLE_HEADSET during ramp
        mAudioService.setDeviceForStream(STREAM_ASSISTANT, AudioSystem.DEVICE_OUT_BLE_HEADSET);
        mAudioService.setDeviceForStream(STREAM_MUSIC, AudioSystem.DEVICE_OUT_BLE_HEADSET);
        mTestLooper.dispatchAll();

        // Trigger contextual volume update for the new device (BLE_HEADSET)
        // with Assistant still active. This simulates the routing switch to BLE_HEADSET.
        triggerOnUpdateContextualVolumes();
        mTestLooper.dispatchAll();

        // The ramp should transition to BLE_HEADSET in-place.
        // It should continue from the accumulated index (currentVal1) to the new target (120).
        assertEquals(true, isRampingAbsVolume());

        int targetVal2 = 120;
        int currentVal2 = currentVal1; // Accumulated index from A2DP

        // Step 1 on BLE_HEADSET (immediate transition step)
        currentVal2 = Math.min(currentVal2 + 20, targetVal2);
        assertEquals(currentVal2, getLastSentAbsVolIndex());

        while (currentVal2 < targetVal2) {
            assertEquals(true, isRampingAbsVolume());
            mTestLooper.moveTimeForward(100);
            mTestLooper.dispatchAll();
            currentVal2 = Math.min(currentVal2 + 20, targetVal2);
            assertEquals(currentVal2, getLastSentAbsVolIndex());
        }
        assertEquals(false, isRampingAbsVolume());
    }

    /*package*/ static class MyAudioService extends AudioService {
        /*package*/ static int sSlewRate = -1;
        /*package*/ static int sRampFrequencyMs = -1;

        private final SparseIntArray mStreamDevice = new SparseIntArray();
        private final SparseIntArray mGroupDevice = new SparseIntArray();

        MyAudioService(Context context, AudioSystemAdapter audioSystem,
                SystemServerAdapter systemServer, SettingsAdapter settings,
                @NonNull AudioStatsLogAdapter audioStatsLogAdapter,
                AudioVolumeGroupHelperBase audioVolumeGroupHelper, AudioPolicyFacade audioPolicy,
                @Nullable Looper looper, AppOpsManager appOps,
                @NonNull PermissionEnforcer enforcer,
                AudioServerPermissionProvider permissionProvider) {
            super(context, audioSystem, systemServer, settings, audioStatsLogAdapter,
                    audioVolumeGroupHelper, audioPolicy, looper, appOps, enforcer,
                    permissionProvider, r -> r.run());
        }

        public void setDeviceForStream(int stream, int device) {
            mStreamDevice.put(stream, device);
        }

        private void setDeviceForVolumeGroup(int group, int device) {
            mGroupDevice.put(group, device);
        }

        @Override
        public int getDeviceForStream(int stream, boolean selectAbsoluteDevices) {
            if (mStreamDevice.indexOfKey(stream) < 0) {
                return AudioSystem.DEVICE_OUT_SPEAKER;
            }
            return mStreamDevice.get(stream);
        }

        @Override
        public int getDeviceForVolumeGroupId(int group) {
            if (mGroupDevice.indexOfKey(group) < 0) {
                return AudioSystem.DEVICE_OUT_SPEAKER;
            }
            return mGroupDevice.get(group);
        }

        @Override
        public AudioDeviceAttributes getDeviceAttributesForStream(int stream,
                boolean selectAbsoluteDevices) {
            if (mStreamDevice.indexOfKey(stream) < 0) {
                return new AudioDeviceAttributes(AudioSystem.DEVICE_OUT_SPEAKER, "speaker");
            }
            return new AudioDeviceAttributes(mStreamDevice.get(stream), "custom");
        }

        public void setMuteAffectedStreams(int muteAffectedStreams) {
            mMuteAffectedStreams = muteAffectedStreams;
        }

        public void setRingerModeAffectedStreams(int ringerModeAffectedStreams) {
            mRingerModeAffectedStreams = ringerModeAffectedStreams;
        }

        private int mMockBluetoothContextualVolumeStream = -1;

        public void setMockBluetoothContextualVolumeStream(int stream) {
            mMockBluetoothContextualVolumeStream = stream;
        }

        @Override
        public int getBluetoothContextualVolumeStream() {
            if (mMockBluetoothContextualVolumeStream != -1) {
                return mMockBluetoothContextualVolumeStream;
            }
            return super.getBluetoothContextualVolumeStream();
        }

        @Override
        /*package*/ int getBluetoothContextualVolumeStream(int mode) {
            if (mMockBluetoothContextualVolumeStream != -1) {
                return mMockBluetoothContextualVolumeStream;
            }
            return super.getBluetoothContextualVolumeStream(mode);
        }

        @Override
        protected AbsoluteVolumeRampHelper createAbsoluteVolumeRampHelper() {
            if (sSlewRate != -1 && sRampFrequencyMs != -1) {
                int rate = sSlewRate;
                int freq = sRampFrequencyMs;
                sSlewRate = -1;
                sRampFrequencyMs = -1;
                return new AbsoluteVolumeRampHelper(this, rate, /* negativeSlewRate= */ 1000, freq);
            }
            return super.createAbsoluteVolumeRampHelper();
        }
    }
}
