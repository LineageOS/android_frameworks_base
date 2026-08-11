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

package com.android.server.companion.virtual.computercontrol;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.Mockito.when;

import android.companion.AssociationInfo;
import android.companion.CompanionDeviceManager;
import android.companion.virtual.computercontrol.ComputerControlNotificationParams;
import android.content.AttributionSource;
import android.os.UserHandle;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.UUID;

@RunWith(AndroidJUnit4.class)
public class ComputerControlPeripheralNotificationControllerTest {

    private static final int ASSOCIATION_ID = 1;
    private static final int USER_ID = UserHandle.myUserId();
    private static final String PACKAGE_NAME = "com.test.pkg";

    @Mock
    private CompanionDeviceManager mCompanionDeviceManager;
    @Mock
    private ComputerControlNotificationParams mParams;
    @Mock
    private AttributionSource mAttributionSource;

    private ComputerControlPeripheralNotificationController mController;
    private AutoCloseable mMockitoSession;

    @Before
    public void setUp() throws Exception {
        mMockitoSession = MockitoAnnotations.openMocks(this);
        mController = new ComputerControlPeripheralNotificationController(mCompanionDeviceManager);

        when(mAttributionSource.getPackageName()).thenReturn(PACKAGE_NAME);
    }

    @After
    public void tearDown() throws Exception {
        mMockitoSession.close();
    }

    @Test
    public void setNotification_validToken_hasNotification() {
        UUID token = UUID.randomUUID();
        when(mCompanionDeviceManager.getAssociationByAssociationToken(token))
                .thenReturn(createAssociation());

        mController.setComputerControlPeripheralNotification(token, mParams, mAttributionSource);

        assertThat(mController.hasComputerControlPeripheralNotification(
                PACKAGE_NAME, USER_ID, ASSOCIATION_ID)).isTrue();
    }

    @Test
    public void setNotification_invalidToken_doesNotHaveNotification() {
        UUID token = UUID.randomUUID();
        when(mCompanionDeviceManager.getAssociationByAssociationToken(token)).thenReturn(null);

        mController.setComputerControlPeripheralNotification(token, mParams, mAttributionSource);

        assertThat(mController.hasComputerControlPeripheralNotification(
                PACKAGE_NAME, USER_ID, ASSOCIATION_ID)).isFalse();
    }

    @Test
    public void setNotification_nullPackageName_doesNotHaveNotification() {
        UUID token = UUID.randomUUID();
        when(mAttributionSource.getPackageName()).thenReturn(null);
        when(mCompanionDeviceManager.getAssociationByAssociationToken(token))
                .thenReturn(createAssociation());

        mController.setComputerControlPeripheralNotification(token, mParams, mAttributionSource);

        assertThat(mController.hasComputerControlPeripheralNotification(
                PACKAGE_NAME, USER_ID, ASSOCIATION_ID)).isFalse();
    }

    private static AssociationInfo createAssociation() {
        return new AssociationInfo.Builder(ASSOCIATION_ID, USER_ID, PACKAGE_NAME)
                .setDisplayName("Device")
                .build();
    }
}
