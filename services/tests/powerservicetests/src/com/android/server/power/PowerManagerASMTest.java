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

package com.android.server.power;

import static com.android.internal.os.ApplicationSharedMemory.FLAG_PM_IS_DEVICE_IDLE_MODE;
import static com.android.internal.os.ApplicationSharedMemory.FLAG_PM_IS_LIGHT_DEVICE_IDLE_MODE;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.Mockito.when;

import androidx.test.filters.SmallTest;

import com.android.internal.os.ApplicationSharedMemory;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

@SmallTest
public class PowerManagerASMTest {

    private ApplicationSharedMemory mAsm;
    private PowerManagerASM mPowerManagerASM;

    @Mock private PowerManagerService mService;

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);
        mAsm = ApplicationSharedMemory.create();
        mPowerManagerASM = new PowerManagerASM(mService, mAsm);
    }

    @After
    public void tearDown() throws Exception {
        if (mAsm != null) {
            mAsm.close();
        }
    }

    @Test
    public void testSystemReady_InitializesFlagsCorrectly() {
        when(mService.isDeviceIdleModeInternal()).thenReturn(true);
        when(mService.isLightDeviceIdleModeInternal()).thenReturn(true);

        mPowerManagerASM.systemReady();

        assertThat(mAsm.getBitFlag(FLAG_PM_IS_DEVICE_IDLE_MODE)).isTrue();
        assertThat(mAsm.getBitFlag(FLAG_PM_IS_LIGHT_DEVICE_IDLE_MODE)).isTrue();
    }

    @Test
    public void testOnDeviceIdleModeChanged() {
        mPowerManagerASM.onDeviceIdleModeChanged(true);
        assertThat(mAsm.getBitFlag(FLAG_PM_IS_DEVICE_IDLE_MODE)).isTrue();

        mPowerManagerASM.onDeviceIdleModeChanged(false);
        assertThat(mAsm.getBitFlag(FLAG_PM_IS_DEVICE_IDLE_MODE)).isFalse();
    }

    @Test
    public void testOnLightDeviceIdleModeChanged() {
        mPowerManagerASM.onLightDeviceIdleModeChanged(true);
        assertThat(mAsm.getBitFlag(FLAG_PM_IS_LIGHT_DEVICE_IDLE_MODE)).isTrue();

        mPowerManagerASM.onLightDeviceIdleModeChanged(false);
        assertThat(mAsm.getBitFlag(FLAG_PM_IS_LIGHT_DEVICE_IDLE_MODE)).isFalse();
    }
}
