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
package com.android.server.audio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

import android.Manifest;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.media.AudioDeviceAttributes;
import android.media.AudioManager;
import android.media.AudioSystem;
import android.os.PowerManager;
import android.platform.test.annotations.Presubmit;
import android.util.Log;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.MediumTest;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.Spy;

import java.util.ArrayList;

@MediumTest
@Presubmit
@RunWith(AndroidJUnit4.class)
public class AudioDeviceInventoryTest {

    private static final String TAG = "AudioDeviceInventoryTest";

    @Mock private AudioService mMockAudioService;
    private AudioDeviceInventory mDevInventory;
    @Spy private AudioDeviceBroker mSpyAudioDeviceBroker;
    @Spy private AudioSystemAdapter mSpyAudioSystem;
    @Mock private PowerManager.WakeLock mMockWakelock;

    private SystemServerAdapter mSystemServer;

    private BluetoothDevice mFakeBtDevice;

    @Before
    public void setUp() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();

        mMockAudioService = mock(AudioService.class);
        mSpyAudioSystem = spy(new NoOpAudioSystemAdapter());
        mDevInventory = new AudioDeviceInventory(mSpyAudioSystem, new ArrayList<>());
        mSystemServer = new NoOpSystemServerAdapter();
        mSpyAudioDeviceBroker = spy(new AudioDeviceBroker(context, mMockAudioService, mDevInventory,
                mSystemServer, mSpyAudioSystem, mMockWakelock));
        mDevInventory.setDeviceBroker(mSpyAudioDeviceBroker);

        BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
        mFakeBtDevice = adapter.getRemoteDevice("00:01:02:03:04:05");
    }

    @After
    public void tearDown() throws Exception { }

    /**
     * test that for DEVICE_OUT_BLUETOOTH_A2DP devices, when the device connects, it's only
     * added to the connected devices when the connection through AudioSystem is successful
     * @throws Exception on error
     */
    @Test
    public void testSetDeviceConnectionStateA2dp() throws Exception {
        Log.i(TAG, "starting testSetDeviceConnectionStateA2dp");
        assertTrue("collection of connected devices not empty at start",
                mDevInventory.getConnectedDevices().isEmpty());

        final AudioDeviceAttributes ada = new AudioDeviceAttributes(
                AudioSystem.DEVICE_OUT_BLUETOOTH_A2DP, mFakeBtDevice.getAddress());
        AudioDeviceBroker.BtDeviceInfo btInfo =
                new AudioDeviceBroker.BtDeviceInfo(mFakeBtDevice, BluetoothProfile.A2DP,
                        BluetoothProfile.STATE_CONNECTED, AudioSystem.DEVICE_OUT_BLUETOOTH_A2DP,
                        AudioSystem.AUDIO_FORMAT_SBC);

        // test that no device is added when AudioSystem returns AUDIO_STATUS_ERROR
        // when setDeviceConnectionState is called for the connection
        when(mSpyAudioSystem.setDeviceConnectionState(ada, AudioSystem.DEVICE_STATE_AVAILABLE,
                AudioSystem.AUDIO_FORMAT_DEFAULT, false /*deviceSwitch*/))
                .thenReturn(AudioSystem.AUDIO_STATUS_ERROR);
        runWithBluetoothPrivilegedPermission(
                () ->  mDevInventory.onSetBtActiveDevice(/*btInfo*/ btInfo,
                    /*codec*/ AudioSystem.AUDIO_FORMAT_DEFAULT, AudioManager.STREAM_MUSIC));

        assertEquals(0, mDevInventory.getConnectedDevices().size());

        // test that the device is added when AudioSystem returns AUDIO_STATUS_OK
        // when setDeviceConnectionState is called for the connection
        when(mSpyAudioSystem.setDeviceConnectionState(ada, AudioSystem.DEVICE_STATE_AVAILABLE,
                AudioSystem.AUDIO_FORMAT_DEFAULT, false /*deviceSwitch*/))
                .thenReturn(AudioSystem.AUDIO_STATUS_OK);
        runWithBluetoothPrivilegedPermission(
                () ->  mDevInventory.onSetBtActiveDevice(/*btInfo*/ btInfo,
                    /*codec*/ AudioSystem.AUDIO_FORMAT_DEFAULT, AudioManager.STREAM_MUSIC));
        assertEquals(1, mDevInventory.getConnectedDevices().size());
    }

    @Test
    public void testAddAudioDeviceWithCategoryInInventory_addsAllProfiles() {
        Log.i(TAG, "starting testAddAudioDeviceWithCategoryInInventory_addsAllProfiles");
        String address = mFakeBtDevice.getAddress();

        mDevInventory.addAudioDeviceWithCategoryInInventoryIfNeeded(
                address, AudioManager.AUDIO_DEVICE_CATEGORY_HEADPHONES, false /*isFixed*/);

        AdiDeviceState a2dpState = mDevInventory.findBtDeviceStateForAddress(
                address, AudioSystem.DEVICE_OUT_BLUETOOTH_A2DP);
        assertNotNull("A2DP state should exist", a2dpState);
        assertEquals(AudioManager.AUDIO_DEVICE_CATEGORY_HEADPHONES,
                a2dpState.getAudioDeviceCategory());

        AdiDeviceState bleState = mDevInventory.findBtDeviceStateForAddress(
                address, AudioSystem.DEVICE_OUT_BLE_HEADSET);
        assertNotNull("BLE state should exist", bleState);
        assertEquals(AudioManager.AUDIO_DEVICE_CATEGORY_HEADPHONES,
                bleState.getAudioDeviceCategory());

        AdiDeviceState scoState = mDevInventory.findBtDeviceStateForAddress(
                address, AudioSystem.DEVICE_OUT_BLUETOOTH_SCO);
        assertNotNull("SCO state should exist", scoState);
        assertEquals(AudioManager.AUDIO_DEVICE_CATEGORY_HEADPHONES,
                scoState.getAudioDeviceCategory());
    }

    @Test
    public void testSynchronizeDeviceProfilesInInventory_preservesKnownCategory() {
        Log.i(TAG, "starting testSynchronizeDeviceProfilesInInventory_preservesKnownCategory");
        String address = mFakeBtDevice.getAddress();

        // 1. Existing A2DP profile with user-configured category
        mDevInventory.addAudioDeviceInInventoryIfNeeded(
                AudioSystem.DEVICE_OUT_BLUETOOTH_A2DP, address, "",
                AudioManager.AUDIO_DEVICE_CATEGORY_HEADPHONES,
                /*userDefined=*/true, /*isFixed=*/false);

        // 2. SCO profile connects and creates state with UNKNOWN category
        mDevInventory.addAudioDeviceInInventoryIfNeeded(
                AudioSystem.DEVICE_OUT_BLUETOOTH_SCO, address, "",
                AudioManager.AUDIO_DEVICE_CATEGORY_UNKNOWN,
                /*userDefined=*/false, /*isFixed=*/false);
        AdiDeviceState scoState = mDevInventory.findBtDeviceStateForAddress(
                address, AudioSystem.DEVICE_OUT_BLUETOOTH_SCO);
        assertNotNull("SCO state should exist", scoState);
        assertEquals(AudioManager.AUDIO_DEVICE_CATEGORY_UNKNOWN,
                scoState.getAudioDeviceCategory());

        // 3. Synchronize device profiles triggered by SCO state update
        mDevInventory.onSynchronizeAdiDevicesInInventory(scoState);

        // 4. Verify A2DP category was not wiped to UNKNOWN
        AdiDeviceState a2dpState = mDevInventory.findBtDeviceStateForAddress(
                address, AudioSystem.DEVICE_OUT_BLUETOOTH_A2DP);
        assertNotNull("A2DP state should exist", a2dpState);
        assertEquals(AudioManager.AUDIO_DEVICE_CATEGORY_HEADPHONES,
                a2dpState.getAudioDeviceCategory());

        // 5. Verify SCO state inherited the known category from A2DP
        assertEquals(AudioManager.AUDIO_DEVICE_CATEGORY_HEADPHONES,
                scoState.getAudioDeviceCategory());
    }

    @Test
    public void testSynchronizeDeviceProfilesInInventory_syncsAllProfilesForAddress() {
        Log.i(TAG, "starting testSynchronizeDeviceProfilesInInventory_syncsAllProfilesForAddress");
        String address = mFakeBtDevice.getAddress();

        // Add A2DP, BLE, and SCO profiles with UNKNOWN category
        mDevInventory.addAudioDeviceInInventoryIfNeeded(
                AudioSystem.DEVICE_OUT_BLUETOOTH_A2DP, address, "",
                AudioManager.AUDIO_DEVICE_CATEGORY_UNKNOWN,
                /*userDefined=*/false, /*isFixed=*/false);
        mDevInventory.addAudioDeviceInInventoryIfNeeded(
                AudioSystem.DEVICE_OUT_BLE_HEADSET, address, "",
                AudioManager.AUDIO_DEVICE_CATEGORY_UNKNOWN,
                /*userDefined=*/false, /*isFixed=*/false);
        mDevInventory.addAudioDeviceInInventoryIfNeeded(
                AudioSystem.DEVICE_OUT_BLUETOOTH_SCO, address, "",
                AudioManager.AUDIO_DEVICE_CATEGORY_UNKNOWN,
                /*userDefined=*/false, /*isFixed=*/false);

        AdiDeviceState a2dpState = mDevInventory.findBtDeviceStateForAddress(
                address, AudioSystem.DEVICE_OUT_BLUETOOTH_A2DP);
        AdiDeviceState bleState = mDevInventory.findBtDeviceStateForAddress(
                address, AudioSystem.DEVICE_OUT_BLE_HEADSET);
        AdiDeviceState scoState = mDevInventory.findBtDeviceStateForAddress(
                address, AudioSystem.DEVICE_OUT_BLUETOOTH_SCO);

        // User updates A2DP category to SPEAKER
        a2dpState.setAudioDeviceCategory(AudioManager.AUDIO_DEVICE_CATEGORY_SPEAKER);
        mDevInventory.onSynchronizeAdiDevicesInInventory(a2dpState);

        // Verify both BLE and SCO profiles were synchronized in one pass
        assertEquals(AudioManager.AUDIO_DEVICE_CATEGORY_SPEAKER,
                bleState.getAudioDeviceCategory());
        assertEquals(AudioManager.AUDIO_DEVICE_CATEGORY_SPEAKER,
                scoState.getAudioDeviceCategory());
    }

    @Test
    public void testIsBluetoothAudioDeviceCategoryFixed_sco() {
        Log.i(TAG, "starting testIsBluetoothAudioDeviceCategoryFixed_sco");
        String address = mFakeBtDevice.getAddress();

        assertFalse(mDevInventory.isBluetoothAudioDeviceCategoryFixed(address));

        // Add SCO profile marked as fixed
        mDevInventory.addAudioDeviceInInventoryIfNeeded(
                AudioSystem.DEVICE_OUT_BLUETOOTH_SCO, address, "",
                AudioManager.AUDIO_DEVICE_CATEGORY_HEADPHONES,
                /*userDefined=*/false, /*isFixed=*/true);

        assertTrue(mDevInventory.isBluetoothAudioDeviceCategoryFixed(address));
    }

    // TODO add test for hearing aid

    // TODO add test for BLE

    /**
     * Executes a Runnable while holding the BLUETOOTH_PRIVILEGED permission
     * @param toRunWithPermission the runnable to run with BT privileges
     */
    private void runWithBluetoothPrivilegedPermission(Runnable toRunWithPermission) {
        try {
            InstrumentationRegistry.getInstrumentation().getUiAutomation()
                    .adoptShellPermissionIdentity(Manifest.permission.BLUETOOTH_PRIVILEGED);
            toRunWithPermission.run();
        } finally {
            InstrumentationRegistry.getInstrumentation().getUiAutomation()
                    .dropShellPermissionIdentity();
        }
    }
}
