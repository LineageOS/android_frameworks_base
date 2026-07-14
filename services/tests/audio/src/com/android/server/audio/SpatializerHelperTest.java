/*
 * Copyright 2022 The Android Open Source Project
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

import static android.media.audio.Flags.FLAG_LEAUDIO_MEMBER_SPATIAL_ENABLE;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioDeviceAttributes;
import android.media.AudioFormat;
import android.media.AudioSystem;
import android.media.ISpatializer;
import android.media.Spatializer;
import android.media.audio.common.Spatialization;
import android.os.PowerManager;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.util.Log;

import androidx.test.filters.MediumTest;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Assert;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.Spy;

import java.util.ArrayList;
import java.util.List;

@MediumTest
@RunWith(AndroidJUnit4.class)
public class SpatializerHelperTest {

    private static final String TAG = "SpatializerHelperTest";

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    // the actual class under test
    private SpatializerHelper mSpatHelper;

    @Mock private AudioService mMockAudioService;
    @Mock private PowerManager.WakeLock mMockWakelock;
    @Spy private AudioSystemAdapter mSpyAudioSystem;
    @Spy private AudioDeviceBroker mSpyDeviceBroker;
    private ISpatializer mMockSpatializer;

    @Before
    public void setUp() throws Exception {
        mMockAudioService = mock(AudioService.class);
        mMockSpatializer = mock(ISpatializer.class);

        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        mSpyAudioSystem = spy(new NoOpAudioSystemAdapter());
        mSpyDeviceBroker = spy(new AudioDeviceBroker(context, mMockAudioService,
                new AudioDeviceInventory(mSpyAudioSystem,
                        mSpyAudioSystem.getAudioProductStrategies(/* filterInternal= */ true)),
                SystemServerAdapter.getDefaultAdapter(context), mSpyAudioSystem, mMockWakelock));

        mSpatHelper = new SpatializerHelper(mMockAudioService, mSpyAudioSystem,
                mSpyDeviceBroker, /*binauralEnabledDefault=*/true, /*transauralEnabledDefault=*/
                true, /*headTrackingEnabledDefault*/false);
        mSpatHelper.setSpatializerForTest(mMockSpatializer);
    }

    @Test
    public void testAdiDeviceStateSettings() throws Exception {
        Log.i(TAG, "starting testSADeviceSettings");
        final AudioDeviceAttributes dev1 =
                new AudioDeviceAttributes(AudioSystem.DEVICE_OUT_SPEAKER, "");
        final AudioDeviceAttributes dev2 =
                new AudioDeviceAttributes(AudioSystem.DEVICE_OUT_BLUETOOTH_A2DP, "C3:PO:beep");
        final AudioDeviceAttributes dev3 =
                new AudioDeviceAttributes(AudioSystem.DEVICE_OUT_BLUETOOTH_A2DP, "R2:D2:bloop");

        doNothing().when(mSpyDeviceBroker).postPersistAudioDeviceSettings();
        mSpatHelper.initForTest(true /*binaural*/, true /*transaural*/);

        // test with single device
        mSpatHelper.addCompatibleAudioDevice(dev1);
        checkAddSettings();

        // test with 2+ devices so separator character is used in list
        mSpatHelper.addCompatibleAudioDevice(dev2);
        Assert.assertTrue(mSpatHelper.isAvailableForDevice(dev2));
        checkAddSettings();
        Assert.assertTrue(mSpatHelper.isAvailableForDevice(dev2));
        mSpatHelper.addCompatibleAudioDevice(dev3);
        checkAddSettings();

        // test adding a device twice in the list
        mSpatHelper.addCompatibleAudioDevice(dev1);
        checkAddSettings();

        // test removing a device
        mSpatHelper.removeCompatibleAudioDevice(dev2);
        // spatializer could still be run for dev2 (is available) but spatial audio
        // is disabled for dev2 by removeCompatibleAudioDevice
        Assert.assertTrue(mSpatHelper.isAvailableForDevice(dev2));
        List<AudioDeviceAttributes> compatDevices = mSpatHelper.getCompatibleAudioDevices();
        Assert.assertFalse(compatDevices.stream().anyMatch(dev -> dev.equalTypeAddress(dev2)));
        checkAddSettings();
    }

    /**
     * Gets the string representing the current configuration of the devices, then clears it
     * and restores the configuration. Verify the new string from the restored settings matches
     * the original one.
     */
    private void checkAddSettings() throws Exception {
        String settings = mSpyDeviceBroker.getDeviceSettings();
        Log.i(TAG, "device settings: " + settings);
        mSpyDeviceBroker.clearDeviceInventory();
        mSpyDeviceBroker.setDeviceSettings(settings, true /*binauralEnabledDefault*/,
                true /*transauralEnabledDefault*/);
        String settingsRestored = mSpyDeviceBroker.getDeviceSettings();
        Log.i(TAG, "device settingsRestored: " + settingsRestored);
        Assert.assertEquals(settings, settingsRestored);
    }

    /**
     * Test that null devices for routing do not break canBeSpatialized
     * @throws Exception
     */
    @Test
    public void testNoRoutingCanBeSpatialized() throws Exception {
        Log.i(TAG, "Starting testNoRoutingCanBeSpatialized");
        mSpatHelper.forceStateForTest(SpatializerHelper.STATE_ENABLED_AVAILABLE);

        final ArrayList<AudioDeviceAttributes> emptyList = new ArrayList<>(0);
        final ArrayList<AudioDeviceAttributes> listWithNull = new ArrayList<>(1);
        listWithNull.add(null);
        final AudioAttributes media = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA).build();
        final AudioFormat spatialFormat = new AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_5POINT1).build();

        when(mSpyAudioSystem.getDevicesForAttributes(any(AudioAttributes.class), anyBoolean()))
                .thenReturn(emptyList);
        Assert.assertFalse("can be spatialized on empty routing",
                mSpatHelper.canBeSpatialized(media, spatialFormat));

        when(mSpyAudioSystem.getDevicesForAttributes(any(AudioAttributes.class), anyBoolean()))
                .thenReturn(listWithNull);
        Assert.assertFalse("can be spatialized on null routing",
                mSpatHelper.canBeSpatialized(media, spatialFormat));
    }


    @Test
    @EnableFlags(FLAG_LEAUDIO_MEMBER_SPATIAL_ENABLE)
    public void testHandleCsisConnectionState_GroupSizeTwo_SingleBudConnected_DisablesSpatializer()
            throws Exception {
        Log.i(TAG, "Starting testSingleBudConnected_DisablesSpatializer");
        final String addr1 = "00:11:22:33:44:55";
        final AudioDeviceAttributes dev =
                new AudioDeviceAttributes(AudioSystem.DEVICE_OUT_BLE_HEADSET, addr1);

        doNothing().when(mSpyDeviceBroker).postPersistAudioDeviceSettings();
        ArrayList<AudioDeviceAttributes> routingList = new ArrayList<>();
        routingList.add(dev);
        when(mSpyAudioSystem.getDevicesForAttributes(any(AudioAttributes.class), anyBoolean()))
                .thenReturn(routingList);
        when(mMockAudioService.hasGroupMultipleMembers(1)).thenReturn(true);

        mSpatHelper.initForTest(true /*binaural*/, true /*transaural*/);
        mSpatHelper.addCompatibleAudioDevice(dev);

        clearInvocations(mMockSpatializer);

        // 1 bud connected out of 2 -> level becomes NONE (0)
        mSpatHelper.handleCsisConnectionState(
                new AudioDeviceBroker.CsisConnectionState(addr1, 1, true));
        verify(mMockSpatializer).setLevel((byte) Spatializer.SPATIALIZER_IMMERSIVE_LEVEL_NONE);
        mSpatHelper.triggerLevelCallbackForTest(Spatialization.Level.NONE);
        Assert.assertEquals(Spatializer.SPATIALIZER_IMMERSIVE_LEVEL_NONE,
                mSpatHelper.getSpatLevel());
        Assert.assertTrue(mSpatHelper.evaluateState(dev).first);
    }

    @Test
    @EnableFlags(FLAG_LEAUDIO_MEMBER_SPATIAL_ENABLE)
    public void testHandleCsisConnectionState_BothBudsConnected_EnablesSpatializer()
            throws Exception {
        Log.i(TAG, "Starting testHandleCsisConnectionState_BothBudsConnected_EnablesSpatializer");
        final String addr1 = "00:11:22:33:44:55";
        final String addr2 = "00:11:22:33:44:66";
        final AudioDeviceAttributes dev1 =
                new AudioDeviceAttributes(AudioSystem.DEVICE_OUT_BLE_HEADSET, addr1);
        final AudioDeviceAttributes dev2 =
                new AudioDeviceAttributes(AudioSystem.DEVICE_OUT_BLE_HEADSET, addr2);

        doNothing().when(mSpyDeviceBroker).postPersistAudioDeviceSettings();
        ArrayList<AudioDeviceAttributes> routingList = new ArrayList<>();
        routingList.add(dev1);
        when(mSpyAudioSystem.getDevicesForAttributes(any(AudioAttributes.class), anyBoolean()))
                .thenReturn(routingList);
        when(mMockAudioService.hasGroupMultipleMembers(1)).thenReturn(true);

        mSpatHelper.initForTest(true /*binaural*/, true /*transaural*/);
        mSpatHelper.addCompatibleAudioDevice(dev1);
        mSpatHelper.addCompatibleAudioDevice(dev2);

        clearInvocations(mMockSpatializer);

        // 1 bud connected out of 2 -> level becomes NONE (0)
        mSpatHelper.handleCsisConnectionState(
                new AudioDeviceBroker.CsisConnectionState(addr1, 1, true));
        verify(mMockSpatializer).setLevel((byte) Spatializer.SPATIALIZER_IMMERSIVE_LEVEL_NONE);
        mSpatHelper.triggerLevelCallbackForTest(Spatialization.Level.NONE);
        Assert.assertEquals(Spatializer.SPATIALIZER_IMMERSIVE_LEVEL_NONE,
                mSpatHelper.getSpatLevel());
        Assert.assertTrue(mSpatHelper.evaluateState(dev1).first);

        clearInvocations(mMockSpatializer);

        // 2nd bud connected -> level becomes MULTICHANNEL (1)
        mSpatHelper.handleCsisConnectionState(
                new AudioDeviceBroker.CsisConnectionState(addr2, 1, true));
        verify(mMockSpatializer).setLevel(
                (byte) Spatializer.SPATIALIZER_IMMERSIVE_LEVEL_MULTICHANNEL);
        mSpatHelper.triggerLevelCallbackForTest(Spatialization.Level.MULTICHANNEL);
        Assert.assertEquals(Spatializer.SPATIALIZER_IMMERSIVE_LEVEL_MULTICHANNEL,
                mSpatHelper.getSpatLevel());
        Assert.assertTrue(mSpatHelper.evaluateState(dev1).first);
    }

    @Test
    @EnableFlags(FLAG_LEAUDIO_MEMBER_SPATIAL_ENABLE)
    public void testHandleCsisConnectionState_GroupSizeOne_Connected_DoesNotDisableSpatializer()
            throws Exception {
        Log.i(TAG, "Starting testGroupSizeOne_DoesNotDisableSpatializer");
        final String addr1 = "00:11:22:33:44:55";
        final AudioDeviceAttributes dev =
                new AudioDeviceAttributes(AudioSystem.DEVICE_OUT_BLE_HEADSET, addr1);

        doNothing().when(mSpyDeviceBroker).postPersistAudioDeviceSettings();
        ArrayList<AudioDeviceAttributes> routingList = new ArrayList<>();
        routingList.add(dev);
        when(mSpyAudioSystem.getDevicesForAttributes(any(AudioAttributes.class), anyBoolean()))
                .thenReturn(routingList);
        when(mMockAudioService.hasGroupMultipleMembers(1)).thenReturn(false);

        mSpatHelper.initForTest(true /*binaural*/, true /*transaural*/);
        mSpatHelper.addCompatibleAudioDevice(dev);

        clearInvocations(mMockSpatializer);

        // 1 headset connected out of 1 -> level remains MULTICHANNEL (1)
        mSpatHelper.handleCsisConnectionState(
                new AudioDeviceBroker.CsisConnectionState(addr1, 1, true));
        verify(mMockSpatializer).setLevel(
                (byte) Spatializer.SPATIALIZER_IMMERSIVE_LEVEL_MULTICHANNEL);
        mSpatHelper.triggerLevelCallbackForTest(Spatialization.Level.MULTICHANNEL);
        Assert.assertEquals(Spatializer.SPATIALIZER_IMMERSIVE_LEVEL_MULTICHANNEL,
                mSpatHelper.getSpatLevel());
        Assert.assertTrue(mSpatHelper.evaluateState(dev).first);
    }

    @Test
    @EnableFlags(FLAG_LEAUDIO_MEMBER_SPATIAL_ENABLE)
    public void testHandleCsisConnectionState_StaticDisabled_RemainsDisabled()
            throws Exception {
        Log.i(TAG, "Starting testHandleCsisConnectionState_StaticDisabled_RemainsDisabled");
        final String addr1 = "00:11:22:33:44:55";
        final String addr2 = "00:11:22:33:44:66";
        final AudioDeviceAttributes dev1 =
                new AudioDeviceAttributes(AudioSystem.DEVICE_OUT_BLE_HEADSET, addr1);

        doNothing().when(mSpyDeviceBroker).postPersistAudioDeviceSettings();
        ArrayList<AudioDeviceAttributes> routingList = new ArrayList<>();
        routingList.add(dev1);
        when(mSpyAudioSystem.getDevicesForAttributes(any(AudioAttributes.class), anyBoolean()))
                .thenReturn(routingList);
        when(mMockAudioService.hasGroupMultipleMembers(1)).thenReturn(true);

        mSpatHelper.initForTest(true /*binaural*/, true /*transaural*/);
        mSpatHelper.addCompatibleAudioDevice(dev1);
        mSpatHelper.removeCompatibleAudioDevice(dev1); // explicitly disable SA

        clearInvocations(mMockSpatializer);

        // 1 bud connected
        mSpatHelper.handleCsisConnectionState(
                new AudioDeviceBroker.CsisConnectionState(addr1, 1, true));
        verify(mMockSpatializer).setLevel((byte) Spatializer.SPATIALIZER_IMMERSIVE_LEVEL_NONE);
        mSpatHelper.triggerLevelCallbackForTest(Spatialization.Level.NONE);
        Assert.assertEquals(Spatializer.SPATIALIZER_IMMERSIVE_LEVEL_NONE,
                mSpatHelper.getSpatLevel());
        Assert.assertFalse(mSpatHelper.evaluateState(dev1).first);

        clearInvocations(mMockSpatializer);

        // 2nd bud connected -> level is still NONE (0) because static setting is false
        mSpatHelper.handleCsisConnectionState(
                new AudioDeviceBroker.CsisConnectionState(addr2, 1, true));
        verify(mMockSpatializer).setLevel((byte) Spatializer.SPATIALIZER_IMMERSIVE_LEVEL_NONE);
        mSpatHelper.triggerLevelCallbackForTest(Spatialization.Level.NONE);
        Assert.assertEquals(Spatializer.SPATIALIZER_IMMERSIVE_LEVEL_NONE,
                mSpatHelper.getSpatLevel());
        Assert.assertFalse(mSpatHelper.evaluateState(dev1).first);
    }
}
