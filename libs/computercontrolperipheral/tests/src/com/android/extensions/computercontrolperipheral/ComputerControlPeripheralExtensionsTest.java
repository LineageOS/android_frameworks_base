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

package com.android.extensions.computercontrolperipheral;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.testng.Assert.assertThrows;

import android.app.Notification;
import android.companion.virtual.VirtualDeviceManager;
import android.security.authenticationpolicy.AuthenticationPolicyManager;
import android.testing.TestableContext;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.android.modules.utils.testing.ExtendedMockitoRule;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;

import java.util.UUID;

@RunWith(AndroidJUnit4.class)
public class ComputerControlPeripheralExtensionsTest {
    @Rule
    public final TestableContext mContext = spy(
            new TestableContext(InstrumentationRegistry.getInstrumentation().getTargetContext()));
    @Rule
    public final ExtendedMockitoRule mExtendedMockitoRule =
            new ExtendedMockitoRule.Builder(this).build();

    @Mock
    private VirtualDeviceManager mVirtualDeviceManager;
    @Mock
    private AuthenticationPolicyManager mAuthenticationPolicyManager;
    @Mock
    private Notification mNotification;
    private ComputerControlNotificationParams mParams;

    @Before
    public void setUp() throws Exception {
        mContext.addMockSystemService(VirtualDeviceManager.class, mVirtualDeviceManager);
        mContext.addMockSystemService(
                AuthenticationPolicyManager.class, mAuthenticationPolicyManager);

        when(mNotification.hasPromotableCharacteristics()).thenReturn(true);
        mParams = new ComputerControlNotificationParams.Builder(mNotification, 1).build();
    }

    @Test
    public void getVersion_returnsVersion() {
        assertThat(ComputerControlPeripheralExtensions.getVersion())
                .isEqualTo(VirtualDeviceManager.COMPUTER_CONTROL_PERIPHERAL_VERSION);
    }

    @Test
    public void isAvailable_bothServicesPresent_returnsTrue() {
        assertThat(ComputerControlPeripheralExtensions.isAvailable(mContext)).isTrue();
    }

    @Test
    public void isAvailable_missingVirtualDeviceManager_returnsFalse() {
        mContext.addMockSystemService(VirtualDeviceManager.class, null);
        assertThat(ComputerControlPeripheralExtensions.isAvailable(mContext)).isFalse();
    }

    @Test
    public void isAvailable_missingAuthPolicyManager_returnsFalse() {
        mContext.addMockSystemService(AuthenticationPolicyManager.class, null);
        assertThat(ComputerControlPeripheralExtensions.isAvailable(mContext)).isFalse();
    }

    @Test
    public void setComputerControlNotification_notAvailable_throwsException() {
        mContext.addMockSystemService(VirtualDeviceManager.class, null);
        assertThrows(UnsupportedOperationException.class, () ->
                ComputerControlPeripheralExtensions.setComputerControlSessionNotification(
                        mContext, UUID.randomUUID(), mParams));
    }

    @Test
    public void setComputerControlNotification_available_callsVdm() {
        ComputerControlPeripheralExtensions.setComputerControlSessionNotification(
                mContext, UUID.randomUUID(), mParams);

        verify(mVirtualDeviceManager).setComputerControlPeripheralNotification(
                any(), any());
    }
}
