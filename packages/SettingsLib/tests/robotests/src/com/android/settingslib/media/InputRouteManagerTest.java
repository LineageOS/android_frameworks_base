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

import static com.android.settingslib.media.InputRouteManager.INPUT_ATTRIBUTES;
import static com.android.settingslib.media.InputRouteManager.PRESETS;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.Context;
import android.content.Intent;
import android.media.AudioDeviceAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.MediaRecorder;

import androidx.annotation.Nullable;

import com.android.settingslib.testutils.shadow.ShadowRouter2Manager;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowBluetoothDevice;
import org.robolectric.shadows.ShadowLooper;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(shadows = {ShadowRouter2Manager.class})
public class InputRouteManagerTest {

    private static final int BUILTIN_MIC_ID = 1;
    private static final int INPUT_WIRED_HEADSET_ID = 2;
    private static final int INPUT_USB_DEVICE_ID = 3;
    private static final int INPUT_USB_HEADSET_ID = 4;
    private static final int INPUT_USB_ACCESSORY_ID = 5;
    private static final int HDMI_ID = 6;
    private static final int INPUT_USB_DEVICE_2_ID = 7;
    private static final int MAX_VOLUME = 1;
    private static final int CURRENT_VOLUME = 0;
    private static final boolean VOLUME_FIXED_TRUE = true;
    private static final String PRODUCT_NAME_BUILTIN_MIC = "Built-in Mic";
    private static final String PRODUCT_NAME_WIRED_HEADSET = "My Wired Headset";
    private static final String PRODUCT_NAME_USB_HEADSET = "My USB Headset";
    private static final String PRODUCT_NAME_USB_DEVICE = "My USB Device";
    private static final String PRODUCT_NAME_USB_DEVICE_1 = "USB Device 1";
    private static final String PRODUCT_NAME_USB_DEVICE_2 = "USB Device 2";
    private static final String PRODUCT_NAME_USB_ACCESSORY = "My USB Accessory";
    private static final String PRODUCT_NAME_HDMI_DEVICE = "HDMI device";
    private static final int INPUT_BLUETOOTH_SCO_ID = 8;
    private static final String BT_DEVICE_ADDRESS = "11:22:33:44:55:66";
    private static final String PRODUCT_NAME_BT_SCO = "BT SCO Headset";

    @Mock InfoMediaManager mInfoMediaManager;
    @Mock AudioManager mAudioManager;
    private final Context mContext = spy(RuntimeEnvironment.application);
    private InputRouteManager mInputRouteManager;

    private AudioDeviceInfo mockBuiltinMicInfo() {
        final AudioDeviceInfo info = mock(AudioDeviceInfo.class);
        when(info.getType()).thenReturn(AudioDeviceInfo.TYPE_BUILTIN_MIC);
        when(info.getId()).thenReturn(BUILTIN_MIC_ID);
        when(info.getAddress()).thenReturn("");
        when(info.getProductName()).thenReturn(PRODUCT_NAME_BUILTIN_MIC);
        when(info.isSource()).thenReturn(true);
        when(info.isSink()).thenReturn(false);
        return info;
    }

    private AudioDeviceInfo mockWiredHeadsetInfo() {
        final AudioDeviceInfo info = mock(AudioDeviceInfo.class);
        when(info.getType()).thenReturn(AudioDeviceInfo.TYPE_WIRED_HEADSET);
        when(info.getId()).thenReturn(INPUT_WIRED_HEADSET_ID);
        when(info.getAddress()).thenReturn("");
        when(info.getProductName()).thenReturn(PRODUCT_NAME_WIRED_HEADSET);
        when(info.isSource()).thenReturn(true);
        when(info.isSink()).thenReturn(false);
        return info;
    }

    private AudioDeviceInfo mockUsbDeviceInfo() {
        final AudioDeviceInfo info = mock(AudioDeviceInfo.class);
        when(info.getType()).thenReturn(AudioDeviceInfo.TYPE_USB_DEVICE);
        when(info.getId()).thenReturn(INPUT_USB_DEVICE_ID);
        when(info.getAddress()).thenReturn("");
        when(info.getProductName()).thenReturn(PRODUCT_NAME_USB_DEVICE);
        when(info.isSource()).thenReturn(true);
        when(info.isSink()).thenReturn(false);
        return info;
    }

    private AudioDeviceInfo mockUsbDeviceInfoWithAddress(
            int id, String address, String productName) {
        final AudioDeviceInfo info = mock(AudioDeviceInfo.class);
        when(info.getType()).thenReturn(AudioDeviceInfo.TYPE_USB_DEVICE);
        when(info.getId()).thenReturn(id);
        when(info.getAddress()).thenReturn(address);
        when(info.getProductName()).thenReturn(productName);
        when(info.isSource()).thenReturn(true);
        when(info.isSink()).thenReturn(false);
        return info;
    }

    private AudioDeviceInfo mockUsbHeadsetInfo() {
        final AudioDeviceInfo info = mock(AudioDeviceInfo.class);
        when(info.getType()).thenReturn(AudioDeviceInfo.TYPE_USB_HEADSET);
        when(info.getId()).thenReturn(INPUT_USB_HEADSET_ID);
        when(info.getAddress()).thenReturn("");
        when(info.getProductName()).thenReturn(PRODUCT_NAME_USB_HEADSET);
        when(info.isSource()).thenReturn(true);
        when(info.isSink()).thenReturn(false);
        return info;
    }

    private AudioDeviceInfo mockUsbAccessoryInfo() {
        final AudioDeviceInfo info = mock(AudioDeviceInfo.class);
        when(info.getType()).thenReturn(AudioDeviceInfo.TYPE_USB_ACCESSORY);
        when(info.getId()).thenReturn(INPUT_USB_ACCESSORY_ID);
        when(info.getAddress()).thenReturn("");
        when(info.getProductName()).thenReturn(PRODUCT_NAME_USB_ACCESSORY);
        when(info.isSource()).thenReturn(true);
        when(info.isSink()).thenReturn(false);
        return info;
    }

    private AudioDeviceInfo mockHdmiInfo() {
        final AudioDeviceInfo info = mock(AudioDeviceInfo.class);
        when(info.getType()).thenReturn(AudioDeviceInfo.TYPE_HDMI);
        when(info.getId()).thenReturn(HDMI_ID);
        when(info.getAddress()).thenReturn("");
        when(info.getProductName()).thenReturn(PRODUCT_NAME_HDMI_DEVICE);
        when(info.isSource()).thenReturn(true);
        when(info.isSink()).thenReturn(false);
        return info;
    }

    private AudioDeviceInfo mockBluetoothScoInfo() {
        final AudioDeviceInfo info = mock(AudioDeviceInfo.class);
        when(info.getType()).thenReturn(AudioDeviceInfo.TYPE_BLUETOOTH_SCO);
        when(info.getId()).thenReturn(INPUT_BLUETOOTH_SCO_ID);
        when(info.getAddress()).thenReturn(BT_DEVICE_ADDRESS);
        when(info.getProductName()).thenReturn(PRODUCT_NAME_BT_SCO);
        when(info.isSource()).thenReturn(true);
        when(info.isSink()).thenReturn(false);
        return info;
    }

    private AudioDeviceInfo mockUsbHeadsetOutputInfo() {
        final AudioDeviceInfo info = mock(AudioDeviceInfo.class);
        when(info.getType()).thenReturn(AudioDeviceInfo.TYPE_USB_HEADSET);
        when(info.getId()).thenReturn(INPUT_USB_HEADSET_ID);
        when(info.getAddress()).thenReturn("");
        when(info.getProductName()).thenReturn(PRODUCT_NAME_USB_HEADSET);
        when(info.isSource()).thenReturn(false);
        when(info.isSink()).thenReturn(true);
        return info;
    }

    private AudioDeviceAttributes getBuiltinMicDeviceAttributes() {
        return new AudioDeviceAttributes(
                AudioDeviceAttributes.ROLE_INPUT,
                AudioDeviceInfo.TYPE_BUILTIN_MIC,
                /* address= */ "");
    }

    private AudioDeviceAttributes getWiredHeadsetDeviceAttributes() {
        return new AudioDeviceAttributes(
                AudioDeviceAttributes.ROLE_INPUT,
                AudioDeviceInfo.TYPE_WIRED_HEADSET,
                /* address= */ "");
    }

    private AudioDeviceAttributes getUsbHeadsetDeviceAttributes() {
        return new AudioDeviceAttributes(
                AudioDeviceAttributes.ROLE_INPUT,
                AudioDeviceInfo.TYPE_USB_HEADSET,
                /* address= */ "");
    }

    private AudioDeviceAttributes getUsbDeviceAttributesWithAddress(String address) {
        return new AudioDeviceAttributes(
                AudioDeviceAttributes.ROLE_INPUT, AudioDeviceInfo.TYPE_USB_DEVICE, address);
    }

    private AudioDeviceAttributes getHdmiDeviceAttributes() {
        return new AudioDeviceAttributes(
                AudioDeviceAttributes.ROLE_INPUT, AudioDeviceInfo.TYPE_HDMI, /* address= */ "");
    }

    private void onPreferredDevicesForCapturePresetChanged() {
        final List<AudioDeviceAttributes> audioDeviceAttributesList =
                new ArrayList<AudioDeviceAttributes>();
        mInputRouteManager.onPreferredDevicesForCapturePresetChangedListener(
                MediaRecorder.AudioSource.MIC, audioDeviceAttributesList);
    }

    private void addListOfAudioDevices() {
        AudioDeviceInfo[] devices = {
            mockBuiltinMicInfo(),
            mockWiredHeadsetInfo(),
            mockUsbDeviceInfo(),
            mockUsbHeadsetInfo(),
            mockUsbAccessoryInfo(),
            mockHdmiInfo()
        };
        when(mAudioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)).thenReturn(devices);

        assertThat(mInputRouteManager.mInputMediaDevices).isEmpty();

        mInputRouteManager.mAudioDeviceCallback.onAudioDevicesAdded(devices);
        onPreferredDevicesForCapturePresetChanged();
    }

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        when(mAudioManager.getDevices(AudioManager.GET_DEVICES_INPUTS))
                .thenReturn(new AudioDeviceInfo[0]);

        mInputRouteManager = new InputRouteManager(mContext, mAudioManager, mInfoMediaManager);
    }

    @Test
    public void onAudioDevicesAdded_shouldUpdateInputMediaDevice() {
        addListOfAudioDevices();

        // The unsupported (hdmi) info should be filtered out.
        // devices.length - 1 = 5
        assertThat(mInputRouteManager.mInputMediaDevices).hasSize(5);
        assertThat(mInputRouteManager.mInputMediaDevices.get(0).getId())
                .isEqualTo(String.valueOf(BUILTIN_MIC_ID));
        assertThat(mInputRouteManager.mInputMediaDevices.get(1).getId())
                .isEqualTo(String.valueOf(INPUT_WIRED_HEADSET_ID));
        assertThat(mInputRouteManager.mInputMediaDevices.get(2).getId())
                .isEqualTo(String.valueOf(INPUT_USB_DEVICE_ID));
        assertThat(mInputRouteManager.mInputMediaDevices.get(3).getId())
                .isEqualTo(String.valueOf(INPUT_USB_HEADSET_ID));
        assertThat(mInputRouteManager.mInputMediaDevices.get(4).getId())
                .isEqualTo(String.valueOf(INPUT_USB_ACCESSORY_ID));
    }

    @Test
    public void onAudioDevicesRemoved_shouldUpdateInputMediaDevice() {
        when(mAudioManager.getDevices(AudioManager.GET_DEVICES_INPUTS))
                .thenReturn(new AudioDeviceInfo[] {});

        final MediaDevice device = mock(MediaDevice.class);
        mInputRouteManager.mInputMediaDevices.add(device);

        mInputRouteManager.mAudioDeviceCallback.onAudioDevicesRemoved(
                new AudioDeviceInfo[] {mockWiredHeadsetInfo()});
        onPreferredDevicesForCapturePresetChanged();

        assertThat(mInputRouteManager.mInputMediaDevices).isEmpty();
    }

    @Test
    public void getSelectedInputDevice_returnOneFromAudioManager() {
        AudioDeviceInfo[] devices = {mockWiredHeadsetInfo(), mockBuiltinMicInfo()};
        when(mAudioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)).thenReturn(devices);

        // Mock audioManager.getDevicesForAttributes returns exactly one audioDeviceAttributes.
        when(mAudioManager.getDevicesForAttributes(INPUT_ATTRIBUTES))
                .thenReturn(Collections.singletonList(getWiredHeadsetDeviceAttributes()));

        mInputRouteManager = new InputRouteManager(mContext, mAudioManager, mInfoMediaManager);
        onPreferredDevicesForCapturePresetChanged();

        // The selected input device has the same type as the one returned from AudioManager.
        assertThat(getSelectedInputDevice().getAudioDeviceInfoType())
                .isEqualTo(AudioDeviceInfo.TYPE_WIRED_HEADSET);
    }

    @Test
    public void getSelectedInputDevice_returnMoreThanOneFromAudioManager() {
        AudioDeviceInfo[] devices = {mockWiredHeadsetInfo(), mockBuiltinMicInfo()};
        when(mAudioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)).thenReturn(devices);

        // Mock audioManager.getDevicesForAttributes returns more than one audioDeviceAttributes.
        List<AudioDeviceAttributes> attributesOfSelectedInputDevices = new ArrayList<>();
        attributesOfSelectedInputDevices.add(getWiredHeadsetDeviceAttributes());
        attributesOfSelectedInputDevices.add(getBuiltinMicDeviceAttributes());
        when(mAudioManager.getDevicesForAttributes(INPUT_ATTRIBUTES))
                .thenReturn(attributesOfSelectedInputDevices);

        mInputRouteManager = new InputRouteManager(mContext, mAudioManager, mInfoMediaManager);
        onPreferredDevicesForCapturePresetChanged();

        // The selected input device has the same type as the first one returned from AudioManager.
        assertThat(getSelectedInputDevice().getAudioDeviceInfoType())
                .isEqualTo(AudioDeviceInfo.TYPE_WIRED_HEADSET);
    }

    @Test
    public void getSelectedInputDevice_returnEmptyFromAudioManager() {
        AudioDeviceInfo[] devices = {mockWiredHeadsetInfo(), mockBuiltinMicInfo()};
        when(mAudioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)).thenReturn(devices);

        // Mock audioManager.getDevicesForAttributes returns empty list of audioDeviceAttributes.
        List<AudioDeviceAttributes> emptyAttributesOfSelectedInputDevices = new ArrayList<>();
        when(mAudioManager.getDevicesForAttributes(INPUT_ATTRIBUTES))
                .thenReturn(emptyAttributesOfSelectedInputDevices);

        onPreferredDevicesForCapturePresetChanged();

        // The selected input device has default type AudioDeviceInfo.TYPE_BUILTIN_MIC.
        assertThat(getSelectedInputDevice().getAudioDeviceInfoType())
                .isEqualTo(AudioDeviceInfo.TYPE_BUILTIN_MIC);
    }

    @Test
    public void selectDeviceById_selectsDevice() {
        final AudioDeviceInfo usbHeadsetInfo = mockUsbHeadsetInfo();
        AudioDeviceInfo[] devices = {usbHeadsetInfo};
        when(mAudioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)).thenReturn(devices);

        final MediaDevice usbHeadsetDevice =
                InputMediaDevice.create(
                        mContext,
                        String.valueOf(INPUT_USB_HEADSET_ID),
                        "",
                        AudioDeviceInfo.TYPE_USB_HEADSET,
                        MAX_VOLUME,
                        CURRENT_VOLUME,
                        VOLUME_FIXED_TRUE,
                        /* isSelected= */ false,
                        PRODUCT_NAME_USB_HEADSET);
        mInputRouteManager.mInputMediaDevices.add(usbHeadsetDevice);
        clearInvocations(mAudioManager);

        mInputRouteManager.selectDeviceById(String.valueOf(INPUT_USB_HEADSET_ID));

        for (@MediaRecorder.Source int preset : PRESETS) {
            verify(mAudioManager, atLeastOnce())
                    .setPreferredDeviceForCapturePreset(preset, getUsbHeadsetDeviceAttributes());
        }
        verify(mAudioManager, atLeastOnce())
                .setPreferredDeviceForCapturePreset(
                        MediaRecorder.AudioSource.HOTWORD, getUsbHeadsetDeviceAttributes());
    }

    @Test
    public void selectDevice() {
        final MediaDevice builtinMicDevice =
                InputMediaDevice.create(
                        mContext,
                        String.valueOf(BUILTIN_MIC_ID),
                        "",
                        AudioDeviceInfo.TYPE_BUILTIN_MIC,
                        MAX_VOLUME,
                        CURRENT_VOLUME,
                        VOLUME_FIXED_TRUE,
                        /* isSelected= */ false,
                        PRODUCT_NAME_BUILTIN_MIC);
        mInputRouteManager.mInputMediaDevices.add(builtinMicDevice);

        // Setup mock for retrieveDefaultSelectedInputDeviceAttrs in constructor.
        when(mAudioManager.getDevicesForAttributes(INPUT_ATTRIBUTES))
                .thenReturn(Collections.singletonList(getWiredHeadsetDeviceAttributes()));
        mInputRouteManager = new InputRouteManager(mContext, mAudioManager, mInfoMediaManager);
        mInputRouteManager.mInputMediaDevices.add(builtinMicDevice);

        mInputRouteManager.selectDevice(builtinMicDevice);

        for (@MediaRecorder.Source int preset : PRESETS) {
            verify(mAudioManager, times(1))
                    .setPreferredDeviceForCapturePreset(preset, getBuiltinMicDeviceAttributes());
        }
        verify(mAudioManager, times(1))
                .setPreferredDeviceForCapturePreset(
                        MediaRecorder.AudioSource.HOTWORD, getBuiltinMicDeviceAttributes());
    }

    @Test
    public void selectDevice_bluetoothSco_setsHotwordToBuiltinMic() {
        final MediaDevice btScoDevice =
                InputMediaDevice.create(
                        mContext,
                        String.valueOf(INPUT_BLUETOOTH_SCO_ID),
                        BT_DEVICE_ADDRESS,
                        AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                        MAX_VOLUME,
                        CURRENT_VOLUME,
                        VOLUME_FIXED_TRUE,
                        /* isSelected= */ false,
                        PRODUCT_NAME_BT_SCO);
        mInputRouteManager.mInputMediaDevices.add(btScoDevice);

        mInputRouteManager.selectDevice(btScoDevice);

        for (@MediaRecorder.Source int preset : PRESETS) {
            verify(mAudioManager, times(1))
                    .setPreferredDeviceForCapturePreset(preset, new AudioDeviceAttributes(
                            AudioDeviceAttributes.ROLE_INPUT,
                            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                            BT_DEVICE_ADDRESS));
        }

        verify(mAudioManager, times(1))
                .setPreferredDeviceForCapturePreset(
                        MediaRecorder.AudioSource.HOTWORD,
                        createInputDeviceAttributes(AudioDeviceInfo.TYPE_BUILTIN_MIC, "bottom"));
    }

    @Test
    public void selectDevice_withAddress_updatesSelectionCorrectly() {
        // 1. Setup: Create devices with same type but different addresses.
        final AudioDeviceInfo builtinMicInfo = mockBuiltinMicInfo();
        final AudioDeviceInfo usbDevice1Info =
                mockUsbDeviceInfoWithAddress(
                        INPUT_USB_DEVICE_ID, "address1", PRODUCT_NAME_USB_DEVICE_1);
        final AudioDeviceInfo usbDevice2Info =
                mockUsbDeviceInfoWithAddress(
                        INPUT_USB_DEVICE_2_ID, "address2", PRODUCT_NAME_USB_DEVICE_2);

        AudioDeviceInfo[] devices = {builtinMicInfo, usbDevice1Info, usbDevice2Info};
        when(mAudioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)).thenReturn(devices);

        // Initial state: Built-in mic is selected by default.
        when(mAudioManager.getDevicesForAttributes(INPUT_ATTRIBUTES))
                .thenReturn(Collections.singletonList(getBuiltinMicDeviceAttributes()));
        mInputRouteManager = new InputRouteManager(mContext, mAudioManager, mInfoMediaManager);
        onPreferredDevicesForCapturePresetChanged();

        assertThat(getSelectedInputDevice().getAudioDeviceInfoType())
                .isEqualTo(AudioDeviceInfo.TYPE_BUILTIN_MIC);

        // 2. Action: Select the first USB device.
        // Ensure we're starting from a clean state with a different default.
        when(mAudioManager.getDevicesForAttributes(INPUT_ATTRIBUTES))
                .thenReturn(Collections.singletonList(getWiredHeadsetDeviceAttributes()));
        mInputRouteManager = new InputRouteManager(mContext, mAudioManager, mInfoMediaManager);

        // Make sure the device list is populated correctly.
        AudioDeviceInfo[] allDevices = {builtinMicInfo, usbDevice1Info, usbDevice2Info};
        when(mAudioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)).thenReturn(allDevices);
        // Trigger the list update.
        onPreferredDevicesForCapturePresetChanged();

        InputMediaDevice usbDevice1 = getInputDeviceById(INPUT_USB_DEVICE_ID);
        assertThat(usbDevice1).isNotNull();

        mInputRouteManager.selectDevice(usbDevice1);
        when(mAudioManager.getDevicesForAttributes(INPUT_ATTRIBUTES))
                .thenReturn(
                        Collections.singletonList(getUsbDeviceAttributesWithAddress("address1")));

        // 3. Assertions.
        // Verify the selected device in the list is correct.
        InputMediaDevice selectedDevice = getSelectedInputDevice();
        assertThat(selectedDevice).isNotNull();
        assertThat(selectedDevice.getId()).isEqualTo(String.valueOf(INPUT_USB_DEVICE_ID));

        // Verify other devices are not selected.
        assertThat(getInputDeviceById(INPUT_USB_DEVICE_2_ID).isSelected())
                .isFalse();
        assertThat(getInputDeviceById(BUILTIN_MIC_ID).isSelected())
                .isFalse();
    }

    @Test
    public void onInitiation_shouldNotApplyDefaultSelectedDeviceToAllPresets() {
        for (@MediaRecorder.Source int preset : PRESETS) {
            verify(mAudioManager, never())
                    .setPreferredDeviceForCapturePreset(preset, getBuiltinMicDeviceAttributes());
        }
    }

    @Test
    public void onAudioDevicesAdded_shouldNotActivateAddedDevice() {
        AudioDeviceInfo[] devices = {mockWiredHeadsetInfo()};
        mInputRouteManager.mAudioDeviceCallback.onAudioDevicesAdded(devices);

        // The added wired headset will NOT be activated.
        for (@MediaRecorder.Source int preset : PRESETS) {
            verify(mAudioManager, never())
                    .setPreferredDeviceForCapturePreset(preset, getWiredHeadsetDeviceAttributes());
        }
    }

    @Test
    public void onAudioDevicesAdded_shouldNotActivateLastAddedDevice() {
        AudioDeviceInfo[] devices = {mockWiredHeadsetInfo(), mockUsbHeadsetInfo()};
        mInputRouteManager.mAudioDeviceCallback.onAudioDevicesAdded(devices);

        // No device will be activated.
        for (@MediaRecorder.Source int preset : PRESETS) {
            verify(mAudioManager, never())
                    .setPreferredDeviceForCapturePreset(preset, getWiredHeadsetDeviceAttributes());
            verify(mAudioManager, never())
                    .setPreferredDeviceForCapturePreset(preset, getUsbHeadsetDeviceAttributes());
        }
    }

    @Test
    public void onAudioDevicesAdded_doNotActivateInvalidAddedDevice() {
        AudioDeviceInfo[] devices = {mockHdmiInfo()};
        mInputRouteManager.mAudioDeviceCallback.onAudioDevicesAdded(devices);

        // Do not activate since HDMI is not a valid input device.
        for (@MediaRecorder.Source int preset : PRESETS) {
            verify(mAudioManager, never())
                    .setPreferredDeviceForCapturePreset(preset, getHdmiDeviceAttributes());
        }
    }

    @Test
    public void onAudioDevicesAdded_doNotActivateOnOutputDeviceAdded() {
        AudioDeviceInfo[] devices = {mockUsbHeadsetOutputInfo()};
        mInputRouteManager.mAudioDeviceCallback.onAudioDevicesAdded(devices);

        // Do not activate input since the added device is output.
        for (@MediaRecorder.Source int preset : PRESETS) {
            verify(mAudioManager, never())
                    .setPreferredDeviceForCapturePreset(preset, getUsbHeadsetDeviceAttributes());
        }
    }

    @Test
    public void onAudioDevicesAdded_doNotActivatePreexistingDevice() {
        final AudioDeviceInfo info = mockWiredHeadsetInfo();
        InputMediaDevice device = createInputMediaDeviceFromDeviceInfo(info);
        mInputRouteManager.mInputMediaDevices.add(device);

        // Trigger onAudioDevicesAdded with a device that already exists in the device list.
        AudioDeviceInfo[] devices = {info};
        mInputRouteManager.mAudioDeviceCallback.onAudioDevicesAdded(devices);

        // The device should not be activated.
        for (@MediaRecorder.Source int preset : PRESETS) {
            verify(mAudioManager, never())
                    .setPreferredDeviceForCapturePreset(preset, getWiredHeadsetDeviceAttributes());
        }
    }

    @Test
    public void onAudioDevicesRemoved_shouldNotApplyDefaultSelectedDeviceToAllPresets() {
        AudioDeviceInfo[] devices = {mockWiredHeadsetInfo()};
        MediaDevice inputWiredHeadset = createInputMediaDeviceFromDeviceInfo(devices[0]);

        addListOfAudioDevices();
        mInputRouteManager.selectDevice(inputWiredHeadset);
        mInputRouteManager.mAudioDeviceCallback.onAudioDevicesRemoved(devices);

        // It was called once when the device was selected.
        // Default is not applied at devices added call or onAudioDevicesRemoved call.
        for (@MediaRecorder.Source int preset : PRESETS) {
            verify(mAudioManager, times(1))
                    .setPreferredDeviceForCapturePreset(preset, getWiredHeadsetDeviceAttributes());
        }
    }

    @Test
    public void onAudioDevicesRemoved_doNotApplyDefaultSelectedTypeUnselectedDevRemoved() {
        final MediaDevice usbAccessory =
                InputMediaDevice.create(
                        mContext,
                        String.valueOf(INPUT_USB_ACCESSORY_ID),
                        "",
                        AudioDeviceInfo.TYPE_USB_ACCESSORY,
                        MAX_VOLUME,
                        CURRENT_VOLUME,
                        VOLUME_FIXED_TRUE,
                        /* isSelected= */ false,
                        PRODUCT_NAME_USB_ACCESSORY);
        AudioDeviceInfo[] devices = {mockUsbHeadsetInfo()};

        addListOfAudioDevices();
        mInputRouteManager.selectDevice(usbAccessory);
        mInputRouteManager.mAudioDeviceCallback.onAudioDevicesRemoved(devices);

        // Called one time when device was selected.
        for (@MediaRecorder.Source int preset : PRESETS) {
            verify(mAudioManager, times(1))
                    .setPreferredDeviceForCapturePreset(
                            preset,
                            createInputDeviceAttributes(
                                    ((InputMediaDevice) usbAccessory).getAudioDeviceInfoType(),
                                    ((InputMediaDevice) usbAccessory).getAddress()));
        }
    }

    @Test
    public void onAudioDevicesRemoved_doNotApplyDefaultSelectedTypeAtOutputRemoval() {
        AudioDeviceInfo[] devices = {mockUsbHeadsetOutputInfo()};

        mInputRouteManager.mAudioDeviceCallback.onAudioDevicesRemoved(devices);

        // Should not be called.
        for (@MediaRecorder.Source int preset : PRESETS) {
            verify(mAudioManager, never())
                    .setPreferredDeviceForCapturePreset(preset, getBuiltinMicDeviceAttributes());
        }
    }

    @Test
    public void onAudioDevicesRemoved_outputDeviceRemoved_updatesInputsAndNotifiesCallback() {
        AudioDeviceInfo builtinMicInfo = mockBuiltinMicInfo();
        AudioDeviceInfo usbHeadsetInputInfo = mockUsbHeadsetInfo();
        AudioDeviceInfo[] initialInputDevices = {builtinMicInfo, usbHeadsetInputInfo};
        when(mAudioManager.getDevices(AudioManager.GET_DEVICES_INPUTS))
                .thenReturn(initialInputDevices);

        mInputRouteManager.mAudioDeviceCallback.onAudioDevicesAdded(initialInputDevices);
        assertThat(mInputRouteManager.mInputMediaDevices).hasSize(2);

        InputRouteManager.InputDeviceCallback callback =
                mock(InputRouteManager.InputDeviceCallback.class);
        mInputRouteManager.registerCallback(callback);
        clearInvocations(callback);

        // Simulate USB headset output removal where the input device was also removed from
        // AudioManager.
        when(mAudioManager.getDevices(AudioManager.GET_DEVICES_INPUTS))
                .thenReturn(new AudioDeviceInfo[] {builtinMicInfo});

        AudioDeviceInfo[] removedOutputDevices = {mockUsbHeadsetOutputInfo()};
        mInputRouteManager.mAudioDeviceCallback.onAudioDevicesRemoved(removedOutputDevices);

        assertThat(mInputRouteManager.mInputMediaDevices).hasSize(1);
        assertThat(mInputRouteManager.mInputMediaDevices.get(0).getId())
                .isEqualTo(String.valueOf(BUILTIN_MIC_ID));
        verify(callback).onInputDeviceListUpdated(mInputRouteManager.mInputMediaDevices);
    }

    @Test
    public void onAudioDevicesAdded_inputDeviceAdded_updatesInputsAndNotifiesCallback() {
        AudioDeviceInfo builtinMicInfo = mockBuiltinMicInfo();
        AudioDeviceInfo[] initialInputDevices = {builtinMicInfo};
        when(mAudioManager.getDevices(AudioManager.GET_DEVICES_INPUTS))
                .thenReturn(initialInputDevices);

        mInputRouteManager.mAudioDeviceCallback.onAudioDevicesAdded(initialInputDevices);
        assertThat(mInputRouteManager.mInputMediaDevices).hasSize(1);

        InputRouteManager.InputDeviceCallback callback =
                mock(InputRouteManager.InputDeviceCallback.class);
        mInputRouteManager.registerCallback(callback);
        clearInvocations(callback);

        // Simulate a USB headset input device being added.
        AudioDeviceInfo usbHeadsetInputInfo = mockUsbHeadsetInfo();
        when(mAudioManager.getDevices(AudioManager.GET_DEVICES_INPUTS))
                .thenReturn(new AudioDeviceInfo[] {builtinMicInfo, usbHeadsetInputInfo});

        AudioDeviceInfo[] addedInputDevices = {usbHeadsetInputInfo};
        mInputRouteManager.mAudioDeviceCallback.onAudioDevicesAdded(addedInputDevices);

        assertThat(mInputRouteManager.mInputMediaDevices).hasSize(2);
        verify(callback).onInputDeviceListUpdated(mInputRouteManager.mInputMediaDevices);
    }

    @Test
    public void onAudioDevicesRemoved_outputOnlyRemoved_inputsUnchanged_notifiesCallback() {
        AudioDeviceInfo builtinMicInfo = mockBuiltinMicInfo();
        AudioDeviceInfo[] inputDevices = {builtinMicInfo};
        when(mAudioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)).thenReturn(inputDevices);

        mInputRouteManager.mAudioDeviceCallback.onAudioDevicesAdded(inputDevices);
        assertThat(mInputRouteManager.mInputMediaDevices).hasSize(1);

        InputRouteManager.InputDeviceCallback callback =
                mock(InputRouteManager.InputDeviceCallback.class);
        mInputRouteManager.registerCallback(callback);
        clearInvocations(callback);

        // An output-only device is removed and the input device list is unaffected. The callback
        // is still notified because input updates are dispatched on any add/remove event.
        AudioDeviceInfo[] removedOutputDevices = {mockUsbHeadsetOutputInfo()};
        mInputRouteManager.mAudioDeviceCallback.onAudioDevicesRemoved(removedOutputDevices);

        assertThat(mInputRouteManager.mInputMediaDevices).hasSize(1);
        verify(callback).onInputDeviceListUpdated(mInputRouteManager.mInputMediaDevices);
    }

    @Test
    public void getMaxInputGain_returnMaxInputGain() {
        assertThat(mInputRouteManager.getMaxInputGain()).isEqualTo(100);
    }

    @Test
    public void getCurrentInputGain_returnCurrentInputGain() {
        assertThat(mInputRouteManager.getCurrentInputGain()).isEqualTo(100);
    }

    @Test
    public void isInputGainFixed() {
        assertThat(mInputRouteManager.isInputGainFixed()).isTrue();
    }

    @Test
    public void destroy_unregistersCallbacks() {
        mInputRouteManager.destroy();

        verify(mAudioManager)
                .unregisterAudioDeviceCallback(mInputRouteManager.mAudioDeviceCallback);
        verify(mAudioManager).removeOnPreferredDevicesForCapturePresetChangedListener(any());
    }

    @Test
    public void onAudioDevicesAdded_bluetoothDevice_shouldUseAliasAsName() {
        BluetoothAdapter bluetoothAdapter = BluetoothAdapter.getDefaultAdapter();
        assertThat(bluetoothAdapter).isNotNull();

        BluetoothDevice bluetoothDevice = bluetoothAdapter.getRemoteDevice(BT_DEVICE_ADDRESS);
        ShadowBluetoothDevice shadowDevice = Shadow.extract(bluetoothDevice);
        shadowDevice.setAlias("Bluetooth_Alias_A");

        AudioDeviceInfo[] devices = {mockBluetoothScoInfo()};
        when(mAudioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)).thenReturn(devices);

        mInputRouteManager.mAudioDeviceCallback.onAudioDevicesAdded(devices);
        onPreferredDevicesForCapturePresetChanged();

        assertThat(mInputRouteManager.mInputMediaDevices).hasSize(1);
        assertThat(mInputRouteManager.mInputMediaDevices.get(0).getName())
                .isEqualTo("Bluetooth_Alias_A");
    }

    @Test
    public void onBluetoothAliasChanged_shouldUpdateDeviceName() {
        BluetoothAdapter bluetoothAdapter = BluetoothAdapter.getDefaultAdapter();
        BluetoothDevice bluetoothDevice = bluetoothAdapter.getRemoteDevice(BT_DEVICE_ADDRESS);
        ShadowBluetoothDevice shadowDevice = Shadow.extract(bluetoothDevice);
        shadowDevice.setAlias("Bluetooth_Alias_A");

        AudioDeviceInfo[] devices = {mockBluetoothScoInfo()};
        when(mAudioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)).thenReturn(devices);
        mInputRouteManager.mAudioDeviceCallback.onAudioDevicesAdded(devices);
        onPreferredDevicesForCapturePresetChanged();

        assertThat(mInputRouteManager.mInputMediaDevices.get(0).getName())
                .isEqualTo("Bluetooth_Alias_A");

        shadowDevice.setAlias("Bluetooth_Alias_B");

        Intent intent = new Intent(BluetoothDevice.ACTION_ALIAS_CHANGED);
        intent.putExtra(BluetoothDevice.EXTRA_DEVICE, bluetoothDevice);
        mContext.sendBroadcast(intent);

        // Idle the main looper to process the broadcast
        ShadowLooper.idleMainLooper();

        assertThat(mInputRouteManager.mInputMediaDevices.get(0).getName())
                .isEqualTo("Bluetooth_Alias_B");
    }

    @Test
    public void onAudioDevicesAdded_shouldSetProductNameCorrectly() {
        final AudioDeviceInfo info1 = mockWiredHeadsetInfo();
        String firstProductName = "My first headset";
        when(info1.getProductName()).thenReturn(firstProductName);
        InputMediaDevice inputMediaDevice1 = createInputMediaDeviceFromDeviceInfo(info1);

        final AudioDeviceInfo info2 = mockWiredHeadsetInfo();
        String secondProductName = "My second headset";
        when(info2.getProductName()).thenReturn(secondProductName);
        InputMediaDevice inputMediaDevice2 = createInputMediaDeviceFromDeviceInfo(info2);

        final AudioDeviceInfo infoWithNullProductName = mockWiredHeadsetInfo();
        when(infoWithNullProductName.getProductName()).thenReturn(null);
        InputMediaDevice inputMediaDevice3 =
                createInputMediaDeviceFromDeviceInfo(infoWithNullProductName);

        final AudioDeviceInfo infoWithBlankProductName = mockWiredHeadsetInfo();
        when(infoWithBlankProductName.getProductName()).thenReturn("");
        InputMediaDevice inputMediaDevice4 =
                createInputMediaDeviceFromDeviceInfo(infoWithBlankProductName);

        AudioDeviceInfo[] devices = {
            info1, info2, infoWithNullProductName, infoWithBlankProductName
        };
        when(mAudioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)).thenReturn(devices);

        assertThat(mInputRouteManager.mInputMediaDevices).isEmpty();

        mInputRouteManager.mAudioDeviceCallback.onAudioDevicesAdded(devices);
        onPreferredDevicesForCapturePresetChanged();

        assertThat(mInputRouteManager.mInputMediaDevices)
                .containsExactly(
                        inputMediaDevice1, inputMediaDevice2, inputMediaDevice3, inputMediaDevice4)
                .inOrder();
    }

    private InputMediaDevice createInputMediaDeviceFromDeviceInfo(AudioDeviceInfo info) {
        return InputMediaDevice.create(
                mContext,
                String.valueOf(info.getId()),
                info.getAddress(),
                info.getType(),
                MAX_VOLUME,
                CURRENT_VOLUME,
                VOLUME_FIXED_TRUE,
                /* isSelected= */ false,
                info.getProductName() == null ? null : info.getProductName().toString());
    }

    @Nullable
    private InputMediaDevice getSelectedInputDevice() {
        return (InputMediaDevice) mInputRouteManager.mInputMediaDevices.stream().filter(
                MediaDevice::isSelected).findFirst().orElse(null);
    }

    @Nullable
    private InputMediaDevice getInputDeviceById(int deviceId) {
        return (InputMediaDevice) mInputRouteManager.mInputMediaDevices.stream()
                        .filter(d -> d.getId().equals(String.valueOf(deviceId)))
                        .findFirst()
                        .orElse(null);
    }
    private AudioDeviceAttributes createInputDeviceAttributes(int type, String address) {
        return new AudioDeviceAttributes(AudioDeviceAttributes.ROLE_INPUT, type, address);
    }
}
