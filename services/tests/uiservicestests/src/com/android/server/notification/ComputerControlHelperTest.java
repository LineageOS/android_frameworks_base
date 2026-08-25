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

package com.android.server.notification;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import android.os.Process;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.server.LocalServices;
import com.android.server.UiServiceTestCase;
import com.android.server.companion.virtual.ComputerControlPeripheralManagerInternal;
import com.android.server.companion.virtual.VirtualDeviceManagerInternal;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class ComputerControlHelperTest extends UiServiceTestCase {

    private static final String PKG = "com.android.test";
    private static final String CHANNEL_ID = "test_channel";
    private static final String NOTIF_TAG = "test_tag";
    private static final int NOTIF_ID = 100;
    private static final int USER_ID = 10;

    @Mock
    private VirtualDeviceManagerInternal mVirtualDeviceManagerInternal;
    @Mock
    private ComputerControlPeripheralManagerInternal mComputerControlPeripheralManagerInternal;

    private ComputerControlHelper mComputerControlHelper;
    private AutoCloseable mMocks;

    @Before
    public void setUp() {
        mMocks = MockitoAnnotations.openMocks(this);
        mComputerControlHelper = ComputerControlHelper.forLocalService();
    }

    @After
    public void tearDown() throws Exception {
        LocalServices.removeServiceForTest(VirtualDeviceManagerInternal.class);
        LocalServices.removeServiceForTest(ComputerControlPeripheralManagerInternal.class);
        mMocks.close();
    }

    @Test
    public void isComputerControlNotification_noVdm_returnsFalse() {
        LocalServices.addService(VirtualDeviceManagerInternal.class, null);
        assertThat(mComputerControlHelper.isComputerControlNotification(NOTIF_ID, NOTIF_TAG, PKG))
                .isFalse();
    }

    @Test
    public void isComputerControlNotification_withVdmTrue_returnsTrue() {
        LocalServices.addService(VirtualDeviceManagerInternal.class, mVirtualDeviceManagerInternal);
        when(mVirtualDeviceManagerInternal.isComputerControlNotification(NOTIF_ID, NOTIF_TAG, PKG))
                .thenReturn(true);

        assertThat(mComputerControlHelper.isComputerControlNotification(NOTIF_ID, NOTIF_TAG, PKG))
                .isTrue();
    }

    @Test
    public void isComputerControlNotification_withVdmFalse_returnsFalse() {
        LocalServices.addService(VirtualDeviceManagerInternal.class, mVirtualDeviceManagerInternal);
        when(mVirtualDeviceManagerInternal.isComputerControlNotification(NOTIF_ID, NOTIF_TAG, PKG))
                .thenReturn(false);

        assertThat(mComputerControlHelper.isComputerControlNotification(NOTIF_ID, NOTIF_TAG, PKG))
                .isFalse();
    }

    @Test
    public void isNotificationChannelAssociated_noManagers_returnsFalse() {
        LocalServices.addService(VirtualDeviceManagerInternal.class, null);
        LocalServices.addService(ComputerControlPeripheralManagerInternal.class, null);
        assertThat(
                mComputerControlHelper.isNotificationChannelAssociatedWithAnyComputerControlSession(
                        PKG, USER_ID, CHANNEL_ID)).isFalse();
    }

    @Test
    public void isNotificationChannelAssociated_withVdmTrue_returnsTrue() {
        LocalServices.addService(VirtualDeviceManagerInternal.class, mVirtualDeviceManagerInternal);
        LocalServices.addService(ComputerControlPeripheralManagerInternal.class,
                mComputerControlPeripheralManagerInternal);
        when(mVirtualDeviceManagerInternal.isNotificationChannelAssociatedWithAnyComputerControlSession(
                PKG, USER_ID, CHANNEL_ID)).thenReturn(true);

        assertThat(
                mComputerControlHelper.isNotificationChannelAssociatedWithAnyComputerControlSession(
                        PKG, USER_ID, CHANNEL_ID)).isTrue();
        verifyNoMoreInteractions(mComputerControlPeripheralManagerInternal);
    }

    @Test
    public void isNotificationChannelAssociated_withVdmFalse_withCcpmTrue_returnsTrue() {
        LocalServices.addService(VirtualDeviceManagerInternal.class, mVirtualDeviceManagerInternal);
        LocalServices.addService(ComputerControlPeripheralManagerInternal.class,
                mComputerControlPeripheralManagerInternal);
        when(mVirtualDeviceManagerInternal.isNotificationChannelAssociatedWithAnyComputerControlSession(
                PKG, USER_ID, CHANNEL_ID)).thenReturn(false);
        when(mComputerControlPeripheralManagerInternal.hasComputerControlPeripheralNotificationChannel(
                PKG, USER_ID, CHANNEL_ID)).thenReturn(true);

        assertThat(
                mComputerControlHelper.isNotificationChannelAssociatedWithAnyComputerControlSession(
                        PKG, USER_ID, CHANNEL_ID)).isTrue();
    }

    @Test
    public void isNotificationChannelAssociated_withVdmFalse_withCcpmFalse_returnsFalse() {
        LocalServices.addService(VirtualDeviceManagerInternal.class, mVirtualDeviceManagerInternal);
        LocalServices.addService(ComputerControlPeripheralManagerInternal.class,
                mComputerControlPeripheralManagerInternal);
        when(mVirtualDeviceManagerInternal.isNotificationChannelAssociatedWithAnyComputerControlSession(
                PKG, USER_ID, CHANNEL_ID)).thenReturn(false);
        when(mComputerControlPeripheralManagerInternal.hasComputerControlPeripheralNotificationChannel(
                PKG, USER_ID, CHANNEL_ID)).thenReturn(false);

        assertThat(
                mComputerControlHelper.isNotificationChannelAssociatedWithAnyComputerControlSession(
                        PKG, USER_ID, CHANNEL_ID)).isFalse();
    }

    @Test
    public void isUidEligibleToSetComputerControlFlag_systemUid_returnsTrue() {
        assertThat(mComputerControlHelper.isUidEligibleToSetComputerControlFlag(Process.SYSTEM_UID))
                .isTrue();
    }

    @Test
    public void isUidEligibleToSetComputerControlFlag_nonSystemUid_returnsFalse() {
        assertThat(mComputerControlHelper.isUidEligibleToSetComputerControlFlag(Process.SYSTEM_UID + 1))
                .isFalse();
    }
}
