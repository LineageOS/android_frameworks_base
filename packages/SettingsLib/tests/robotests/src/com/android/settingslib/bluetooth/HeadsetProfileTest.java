package com.android.settingslib.bluetooth;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothClass;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothHeadset;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;

import com.android.settingslib.R;
import com.android.settingslib.flags.Flags;
import com.android.settingslib.testutils.shadow.ShadowBluetoothAdapter;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;

@RunWith(RobolectricTestRunner.class)
@Config(shadows = {ShadowBluetoothAdapter.class})
public class HeadsetProfileTest {

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Mock
    private CachedBluetoothDeviceManager mDeviceManager;
    @Mock
    private LocalBluetoothProfileManager mProfileManager;
    @Mock
    private BluetoothHeadset mService;
    @Mock
    private CachedBluetoothDevice mCachedBluetoothDevice;
    @Mock
    private BluetoothDevice mBluetoothDevice;
    private BluetoothProfile.ServiceListener mServiceListener;
    private HeadsetProfile mProfile;
    private ShadowBluetoothAdapter mShadowBluetoothAdapter;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        Context context = spy(RuntimeEnvironment.application);
        mShadowBluetoothAdapter = Shadow.extract(BluetoothAdapter.getDefaultAdapter());

        when(mCachedBluetoothDevice.getDevice()).thenReturn(mBluetoothDevice);

        mProfile = new HeadsetProfile(context, mDeviceManager, mProfileManager);
        mServiceListener = mShadowBluetoothAdapter.getServiceListener();
        mServiceListener.onServiceConnected(BluetoothProfile.HEADSET, mService);
    }

    @Test
    public void testHeadsetProfile_shouldReturnAudioState() {
        when(mService.getAudioState(mBluetoothDevice)).
                thenReturn(BluetoothHeadset.STATE_AUDIO_DISCONNECTED);
        assertThat(mProfile.getAudioState(mBluetoothDevice)).
                isEqualTo(BluetoothHeadset.STATE_AUDIO_DISCONNECTED);

        when(mService.getAudioState(mBluetoothDevice)).
                thenReturn(BluetoothHeadset.STATE_AUDIO_CONNECTED);
        assertThat(mProfile.getAudioState(mBluetoothDevice)).
                isEqualTo(BluetoothHeadset.STATE_AUDIO_CONNECTED);
    }

    @Test
    public void setActiveDevice_returnTrue() {
        assertThat(mProfile.setActiveDevice(null)).isTrue();
        assertThat(mProfile.setActiveDevice(mBluetoothDevice)).isTrue();
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_BLUETOOTH_DEVICE_TYPE_ICON)
    public void getDrawableResource_speakerBtClass_returnSpeakerDrawable() {
        BluetoothClass btClass = mock(BluetoothClass.class);
        when(btClass.getDeviceClass()).thenReturn(BluetoothClass.Device.AUDIO_VIDEO_LOUDSPEAKER);

        assertThat(mProfile.getDrawableResource(btClass))
                .isEqualTo(R.drawable.ic_media_speaker_device);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_BLUETOOTH_DEVICE_TYPE_ICON)
    public void getDrawableResource_carBtClass_returnCarDrawable() {
        BluetoothClass btClass = mock(BluetoothClass.class);
        when(btClass.getDeviceClass()).thenReturn(BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO);

        assertThat(mProfile.getDrawableResource(btClass))
                .isEqualTo(R.drawable.ic_media_car);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_BLUETOOTH_DEVICE_TYPE_ICON)
    public void getDrawableResource_watchBtClass_returnWatchDrawable() {
        BluetoothClass btClass = mock(BluetoothClass.class);
        when(btClass.getDeviceClass()).thenReturn(BluetoothClass.Device.WEARABLE_WRIST_WATCH);

        assertThat(mProfile.getDrawableResource(btClass))
                .isEqualTo(R.drawable.ic_media_smartwatch);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_BLUETOOTH_DEVICE_TYPE_ICON)
    public void getDrawableResource_headsetBtClass_returnHeadsetDrawable() {
        BluetoothClass btClass = mock(BluetoothClass.class);
        when(btClass.getDeviceClass()).thenReturn(BluetoothClass.Device.AUDIO_VIDEO_HEADPHONES);

        assertThat(mProfile.getDrawableResource(btClass))
                .isEqualTo(com.android.internal.R.drawable.ic_bt_headset_hfp);
    }
}
