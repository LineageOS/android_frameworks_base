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
package com.android.settingslib.bluetooth;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.Mockito.*;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothLeBroadcast;
import android.bluetooth.BluetoothProfile;
import android.content.Context;

import androidx.test.core.app.ApplicationProvider;

import com.android.settingslib.testutils.shadow.ShadowBluetoothAdapter;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;

@RunWith(RobolectricTestRunner.class)
@Config(shadows = {ShadowBluetoothAdapter.class})
public class LocalBluetoothLeBroadcastTest {

    @Mock
    private CachedBluetoothDeviceManager mDeviceManager;
    @Mock
    private LocalBluetoothProfileManager mProfileManager;
    @Mock
    private BluetoothLeBroadcast mBluetoothLeBroadcast;

    private Context mContext;
    private LocalBluetoothLeBroadcast mProfile;
    private ShadowBluetoothAdapter mShadowBluetoothAdapter;
    private BluetoothProfile.ServiceListener mServiceListener;

    @Before
    public void setUp() {
        MockitoAnnotations.openMocks(this);
        mContext = ApplicationProvider.getApplicationContext();
        mShadowBluetoothAdapter = Shadow.extract(BluetoothAdapter.getDefaultAdapter());

        mProfile = new LocalBluetoothLeBroadcast(mContext, mDeviceManager, mProfileManager);

        mServiceListener = mShadowBluetoothAdapter.getServiceListener();
        mServiceListener.onServiceConnected(
                BluetoothProfile.LE_AUDIO_BROADCAST, mBluetoothLeBroadcast);
    }

    @Test
    public void setProgramInfo_null_setsEmptyString() {
        mProfile.setProgramInfo("TestProgram");
        assertThat(mProfile.getProgramInfo()).isEqualTo("TestProgram");

        mProfile.setProgramInfo(null);
        assertThat(mProfile.getProgramInfo()).isEqualTo("");
    }

    @Test
    public void setProgramInfo_emptyString_setsEmptyString() {
        mProfile.setProgramInfo("TestProgram");
        assertThat(mProfile.getProgramInfo()).isEqualTo("TestProgram");

        mProfile.setProgramInfo("");
        assertThat(mProfile.getProgramInfo()).isEqualTo("");
    }

    @Test
    public void setProgramInfo_validString_setsValidString() {
        String programInfo = "TestProgram";
        mProfile.setProgramInfo(programInfo);
        assertThat(mProfile.getProgramInfo()).isEqualTo(programInfo);
    }

    @Test
    public void onServiceDisconnected_clearsProgramInfo() {
        mProfile.setProgramInfo("TestProgram");
        assertThat(mProfile.getProgramInfo()).isEqualTo("TestProgram");

        mServiceListener.onServiceDisconnected(BluetoothProfile.LE_AUDIO_BROADCAST);

        assertThat(mProfile.getProgramInfo()).isEqualTo("");
    }
}
