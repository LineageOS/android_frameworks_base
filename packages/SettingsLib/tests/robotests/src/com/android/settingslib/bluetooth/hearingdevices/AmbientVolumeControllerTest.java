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

package com.android.settingslib.bluetooth.hearingdevices;

import static android.bluetooth.AudioInputControl.MUTE_MUTED;
import static android.bluetooth.AudioInputControl.MUTE_NOT_MUTED;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.bluetooth.AudioInputControl;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothProfile;
import android.content.Context;

import androidx.test.core.app.ApplicationProvider;

import com.android.settingslib.bluetooth.LocalBluetoothProfileManager;
import com.android.settingslib.bluetooth.VolumeControlProfile;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;
import org.robolectric.RobolectricTestRunner;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;

/** Tests for {@link AmbientVolumeController}. */
@RunWith(RobolectricTestRunner.class)
public class AmbientVolumeControllerTest {

    @Rule
    public MockitoRule mMockitoRule = MockitoJUnit.rule();

    private static final String TEST_ADDRESS = "00:00:00:00:11";

    @Mock
    private LocalBluetoothProfileManager mProfileManager;
    @Mock
    private VolumeControlProfile mVolumeControlProfile;
    @Mock
    private AmbientVolumeController.AmbientVolumeControlCallback mCallback;
    @Mock
    private BluetoothDevice mDevice;

    private final Context mContext = ApplicationProvider.getApplicationContext();
    private AmbientVolumeController mVolumeController;

    @Before
    public void setUp() {
        when(mProfileManager.getVolumeControlProfile()).thenReturn(mVolumeControlProfile);
        when(mVolumeControlProfile.isProfileReady()).thenReturn(true);
        when(mVolumeControlProfile.getConnectionStatus(mDevice)).thenReturn(
                BluetoothProfile.STATE_CONNECTED);
        when(mDevice.getAddress()).thenReturn(TEST_ADDRESS);
        when(mDevice.isConnected()).thenReturn(true);
        mVolumeController = new AmbientVolumeController(mProfileManager, mCallback);
    }

    @Test
    public void onServiceConnected_notifyCallback() {
        mVolumeController.onServiceConnected();

        verify(mCallback).onVolumeControlServiceConnected();
    }

    @Test
    public void isAmbientControlAvailable_validControls_assertTrue() {
        prepareValidAmbientControls();

        assertThat(mVolumeController.isAmbientControlAvailable(mDevice)).isTrue();
    }

    @Test
    public void isAmbientControlAvailable_streamingControls_assertFalse() {
        prepareStreamingControls();

        assertThat(mVolumeController.isAmbientControlAvailable(mDevice)).isFalse();
    }

    @Test
    public void isAmbientControlAvailable_automaticAmbientControls_assertFalse() {
        prepareAutomaticAmbientControls();

        assertThat(mVolumeController.isAmbientControlAvailable(mDevice)).isFalse();
    }

    @Test
    public void isAmbientControlAvailable_inactiveAmbientControls_assertFalse() {
        prepareInactiveAmbientControls();

        assertThat(mVolumeController.isAmbientControlAvailable(mDevice)).isFalse();
    }

    @Test
    public void isAmbientControlAvailable_nullVolumeControlProfile_assertFalse() {
        // Setup profile manager to return null for VolumeControlProfile
        when(mProfileManager.getVolumeControlProfile()).thenReturn(null);
        AmbientVolumeController volumeController = new AmbientVolumeController(
                mProfileManager, mCallback);

        // Verify that it returns false when VolumeControlProfile is null, avoiding NPE
        assertThat(volumeController.isAmbientControlAvailable(mDevice)).isFalse();
    }

    @Test
    public void isAmbientControlAvailable_vcpNotConnected_assertFalse() {
        prepareValidAmbientControls();
        // Setup VolumeControlProfile to be disconnected
        when(mVolumeControlProfile.getConnectionStatus(mDevice)).thenReturn(
                BluetoothProfile.STATE_DISCONNECTED);

        // Verify that it returns false when VCP is not connected
        assertThat(mVolumeController.isAmbientControlAvailable(mDevice)).isFalse();
    }

    @Test
    public void registerCallback_verifyRegisterOnAllControls() {
        List<AudioInputControl> controls = prepareValidAmbientControls();

        mVolumeController.registerCallback(mContext.getMainExecutor(), mDevice);

        for (AudioInputControl control : controls) {
            verify(control).registerCallback(any(Executor.class), any());
        }
    }

    @Test
    public void unregisterCallback_verifyUnregisterOnAllControls() {
        List<AudioInputControl> controls = prepareValidAmbientControls();

        mVolumeController.registerCallback(mContext.getMainExecutor(), mDevice);
        mVolumeController.unregisterCallback(mDevice);

        for (AudioInputControl control : controls) {
            verify(control).unregisterCallback(any());
        }
    }

    @Test
    public void getAmbientMax_verifyGetOnFirstControl() {
        List<AudioInputControl> controls = prepareValidAmbientControls();

        mVolumeController.getAmbientMax(mDevice);

        verify(controls.getFirst()).getGainSettingMax();
    }

    @Test
    public void getAmbientMin_verifyGetOnFirstControl() {
        List<AudioInputControl> controls = prepareValidAmbientControls();

        mVolumeController.getAmbientMin(mDevice);

        verify(controls.getFirst()).getGainSettingMin();
    }

    @Test
    public void getAmbient_verifyGetOnFirstControl() {
        List<AudioInputControl> controls = prepareValidAmbientControls();

        mVolumeController.getAmbient(mDevice);

        verify(controls.getFirst()).getGainSetting();
    }

    @Test
    public void setAmbient_verifySetOnAllControls() {
        List<AudioInputControl> controls = prepareValidAmbientControls();

        mVolumeController.setAmbient(mDevice, 10);

        for (AudioInputControl control : controls) {
            verify(control).setGainSetting(10);
        }
    }

    @Test
    public void getMute_verifyGetOnFirstControl() {
        List<AudioInputControl> controls = prepareValidAmbientControls();

        mVolumeController.getMute(mDevice);

        verify(controls.getFirst()).getMute();
    }

    @Test
    public void setMuted_true_verifySetOnAllControls() {
        List<AudioInputControl> controls = prepareValidAmbientControls();

        mVolumeController.setMuted(mDevice, true);

        for (AudioInputControl control : controls) {
            verify(control).setMute(AudioInputControl.MUTE_MUTED);
        }
    }

    @Test
    public void setMuted_false_verifySetOnAllControls() {
        List<AudioInputControl> controls = prepareValidAmbientControls();

        mVolumeController.setMuted(mDevice, false);

        for (AudioInputControl control : controls) {
            verify(control).setMute(MUTE_NOT_MUTED);
        }
    }

    @Test
    public void ambientCallback_onGainSettingChanged_verifyCallbackIsCalledWhenStateChange() {
        AmbientVolumeController.AmbientCallback ambientCallback =
                mVolumeController.new AmbientCallback(mDevice, mCallback);
        List<AudioInputControl> controls = prepareValidAmbientControls();
        when(controls.getFirst().getGainSetting()).thenReturn(10);

        mVolumeController.refreshAmbientState(mDevice);
        // Same value as previous, should not call callback
        ambientCallback.onGainSettingChanged(10);
        verify(mCallback, never()).onAmbientChanged(mDevice, 10);
        Mockito.reset(mCallback);

        // Different value from previous, should call callback
        ambientCallback.onGainSettingChanged(20);
        verify(mCallback).onAmbientChanged(mDevice, 20);
        Mockito.reset(mCallback);

        // Same value as previous, should not call callback
        ambientCallback.onGainSettingChanged(20);
        verify(mCallback, never()).onAmbientChanged(mDevice, 20);
        Mockito.reset(mCallback);

        // Different value from previous, should call callback
        ambientCallback.onGainSettingChanged(10);
        verify(mCallback).onAmbientChanged(mDevice, 10);
        Mockito.reset(mCallback);
    }


    @Test
    public void ambientCallback_onSetAmbientFailed_verifyCallbackIsCalled() {
        AmbientVolumeController.AmbientCallback ambientCallback =
                mVolumeController.new AmbientCallback(mDevice, mCallback);

        ambientCallback.onSetGainSettingFailed();

        verify(mCallback).onCommandFailed(mDevice);
    }

    @Test
    public void ambientCallback_onMuteChanged_verifyCallbackIsCalledWhenStateChange() {
        AmbientVolumeController.AmbientCallback ambientCallback =
                mVolumeController.new AmbientCallback(mDevice, mCallback);
        List<AudioInputControl> controls = prepareValidAmbientControls();
        when(controls.getFirst().getMute()).thenReturn(MUTE_NOT_MUTED);

        mVolumeController.refreshAmbientState(mDevice);
        // Same value as previous, should not call callback
        ambientCallback.onMuteChanged(MUTE_NOT_MUTED);
        verify(mCallback, never()).onMuteChanged(mDevice, MUTE_NOT_MUTED);
        Mockito.reset(mCallback);

        // Different value from previous, should call callback
        ambientCallback.onMuteChanged(MUTE_MUTED);
        verify(mCallback).onMuteChanged(mDevice, MUTE_MUTED);
        Mockito.reset(mCallback);

        // Same value as previous, should not call callback
        ambientCallback.onMuteChanged(MUTE_MUTED);
        verify(mCallback, never()).onMuteChanged(mDevice, MUTE_MUTED);
        Mockito.reset(mCallback);

        // Different value from previous, should call callback
        ambientCallback.onMuteChanged(MUTE_NOT_MUTED);
        verify(mCallback).onMuteChanged(mDevice, MUTE_NOT_MUTED);
        Mockito.reset(mCallback);
    }

    @Test
    public void ambientCallback_onSetMuteFailed_verifyCallbackIsCalled() {
        AmbientVolumeController.AmbientCallback ambientCallback =
                mVolumeController.new AmbientCallback(mDevice, mCallback);

        ambientCallback.onSetMuteFailed();

        verify(mCallback).onCommandFailed(mDevice);
    }

    private List<AudioInputControl> prepareValidAmbientControls() {
        List<AudioInputControl> controls = new ArrayList<>();
        final int controlsCount = 2;
        for (int i = 0; i < controlsCount; i++) {
            controls.add(prepareAudioInputControl(
                    AudioInputControl.AUDIO_INPUT_TYPE_AMBIENT,
                    AudioInputControl.GAIN_MODE_MANUAL,
                    AudioInputControl.AUDIO_INPUT_STATUS_ACTIVE));
        }
        when(mVolumeControlProfile.getAudioInputControlServices(mDevice)).thenReturn(controls);
        return controls;
    }

    private List<AudioInputControl> prepareStreamingControls() {
        List<AudioInputControl> controls = new ArrayList<>();
        final int controlsCount = 2;
        for (int i = 0; i < controlsCount; i++) {
            controls.add(prepareAudioInputControl(
                    AudioInputControl.AUDIO_INPUT_TYPE_STREAMING,
                    AudioInputControl.GAIN_MODE_MANUAL,
                    AudioInputControl.AUDIO_INPUT_STATUS_ACTIVE));
        }
        when(mVolumeControlProfile.getAudioInputControlServices(mDevice)).thenReturn(controls);
        return controls;
    }

    private List<AudioInputControl> prepareAutomaticAmbientControls() {
        List<AudioInputControl> controls = new ArrayList<>();
        final int controlsCount = 2;
        for (int i = 0; i < controlsCount; i++) {
            controls.add(prepareAudioInputControl(
                    AudioInputControl.AUDIO_INPUT_TYPE_STREAMING,
                    AudioInputControl.GAIN_MODE_AUTOMATIC,
                    AudioInputControl.AUDIO_INPUT_STATUS_ACTIVE));
        }
        when(mVolumeControlProfile.getAudioInputControlServices(mDevice)).thenReturn(controls);
        return controls;
    }

    private List<AudioInputControl> prepareInactiveAmbientControls() {
        List<AudioInputControl> controls = new ArrayList<>();
        final int controlsCount = 2;
        for (int i = 0; i < controlsCount; i++) {
            controls.add(prepareAudioInputControl(
                    AudioInputControl.AUDIO_INPUT_TYPE_STREAMING,
                    AudioInputControl.GAIN_MODE_AUTOMATIC,
                    AudioInputControl.AUDIO_INPUT_STATUS_INACTIVE));
        }
        when(mVolumeControlProfile.getAudioInputControlServices(mDevice)).thenReturn(controls);
        return controls;
    }

    private AudioInputControl prepareAudioInputControl(int type, int mode, int status) {
        AudioInputControl control = mock(AudioInputControl.class);
        when(control.getAudioInputType()).thenReturn(type);
        when(control.getGainMode()).thenReturn(mode);
        when(control.getAudioInputStatus()).thenReturn(status);
        return control;
    }
}
