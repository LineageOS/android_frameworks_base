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

package com.android.server.companion.devicepresence;

import static android.companion.CompanionDeviceManager.PROTOCOL_ANY;
import static android.companion.CompanionDeviceManager.PROTOCOL_BLE;
import static android.companion.CompanionDeviceManager.PROTOCOL_BT;
import static android.companion.CompanionDeviceManager.PROTOCOL_SELF_MANAGED_APPEARED;
import static android.companion.CompanionDeviceManager.PROTOCOL_SELF_MANAGED_NEARBY;
import static android.companion.DevicePresenceEvent.EVENT_SELF_MANAGED_APPEARED;
import static android.companion.DevicePresenceEvent.EVENT_SELF_MANAGED_DISAPPEARED;
import static android.companion.DevicePresenceEvent.EVENT_SELF_MANAGED_NEARBY;
import static android.companion.DevicePresenceEvent.EVENT_SELF_MANAGED_NOT_NEARBY;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.companion.AssociationInfo;
import android.companion.DevicePresenceEvent;
import android.content.Context;
import android.os.PowerManagerInternal;
import android.os.UserManager;

import androidx.test.runner.AndroidJUnit4;

import com.android.server.companion.association.AssociationStore;
import com.android.server.companion.powerexemption.CompanionExemptionProcessor;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class DevicePresenceProcessorTest {
    private static final int USER_ID = 0;
    private static final int ASSOC_ID = 1;
    private static final String PACKAGE_NAME = "com.test.app";

    private Context mContext;
    private CompanionAppBinder mCompanionAppBinder;
    private UserManager mUserManager;
    private AssociationStore mAssociationStore;
    private ObservableUuidStore mObservableUuidStore;
    private PowerManagerInternal mPowerManagerInternal;
    private CompanionExemptionProcessor mCompanionExemptionProcessor;

    private DevicePresenceProcessor mDevicePresenceProcessor;

    private AssociationInfo mAssociation;
    private AssociationInfo mSelfManagedAssociation;

    @Before
    public void setUp() {
        mContext = mock(Context.class);
        mCompanionAppBinder = mock(CompanionAppBinder.class);
        mUserManager = mock(UserManager.class);
        mAssociationStore = mock(AssociationStore.class);
        mObservableUuidStore = mock(ObservableUuidStore.class);
        mPowerManagerInternal = mock(PowerManagerInternal.class);
        mCompanionExemptionProcessor = mock(CompanionExemptionProcessor.class);

        when(mUserManager.isUserUnlockingOrUnlocked(USER_ID)).thenReturn(true);

        mAssociation = new AssociationInfo.Builder(ASSOC_ID, USER_ID, PACKAGE_NAME)
                .setDisplayName("Test Device")
                .build();
        mSelfManagedAssociation = new AssociationInfo.Builder(ASSOC_ID, USER_ID, PACKAGE_NAME)
                .setDisplayName("Test Device")
                .setSelfManaged(true)
                .build();

        when(mAssociationStore.getAssociationById(ASSOC_ID)).thenReturn(mAssociation);

        mDevicePresenceProcessor = new DevicePresenceProcessor(
                mContext,
                mCompanionAppBinder,
                mUserManager,
                mAssociationStore,
                mObservableUuidStore,
                mPowerManagerInternal,
                mCompanionExemptionProcessor);
    }

    @Test
    public void testIsDevicePresent_defaultFalse() {
        assertFalse(mDevicePresenceProcessor.isDevicePresent(ASSOC_ID, PROTOCOL_ANY));
        assertFalse(mDevicePresenceProcessor.isDevicePresent(ASSOC_ID, PROTOCOL_BT));
        assertFalse(mDevicePresenceProcessor.isDevicePresent(ASSOC_ID, PROTOCOL_BLE));
        assertFalse(mDevicePresenceProcessor.isDevicePresent(
                ASSOC_ID, PROTOCOL_SELF_MANAGED_APPEARED));
        assertFalse(mDevicePresenceProcessor.isDevicePresent(
                ASSOC_ID, PROTOCOL_SELF_MANAGED_NEARBY));
    }

    @Test
    public void testIsDevicePresent_bleFound() {
        mDevicePresenceProcessor.onBleCompanionDeviceFound(ASSOC_ID, USER_ID);

        assertTrue(mDevicePresenceProcessor.isDevicePresent(ASSOC_ID, PROTOCOL_ANY));
        assertFalse(mDevicePresenceProcessor.isDevicePresent(ASSOC_ID, PROTOCOL_BT));
        assertTrue(mDevicePresenceProcessor.isDevicePresent(ASSOC_ID, PROTOCOL_BLE));
        assertFalse(mDevicePresenceProcessor.isDevicePresent(
                ASSOC_ID, PROTOCOL_SELF_MANAGED_APPEARED));
        assertFalse(mDevicePresenceProcessor.isDevicePresent(
                ASSOC_ID, PROTOCOL_SELF_MANAGED_NEARBY));

        mDevicePresenceProcessor.onBleCompanionDeviceLost(ASSOC_ID, USER_ID);

        assertFalse(mDevicePresenceProcessor.isDevicePresent(ASSOC_ID, PROTOCOL_BLE));
    }

    @Test
    public void testIsDevicePresent_selfManagedAppeared() {
        when(mAssociationStore.getAssociationById(ASSOC_ID)).thenReturn(mSelfManagedAssociation);

        mDevicePresenceProcessor.processSelfManagedDevicePresenceEvent(
                ASSOC_ID,
                new DevicePresenceEvent.Builder()
                        .setAssociationId(ASSOC_ID)
                        .setEvent(EVENT_SELF_MANAGED_APPEARED)
                        .build());

        assertTrue(mDevicePresenceProcessor.isDevicePresent(ASSOC_ID, PROTOCOL_ANY));
        assertFalse(mDevicePresenceProcessor.isDevicePresent(ASSOC_ID, PROTOCOL_BT));
        assertFalse(mDevicePresenceProcessor.isDevicePresent(ASSOC_ID, PROTOCOL_BLE));
        assertTrue(mDevicePresenceProcessor.isDevicePresent(
                ASSOC_ID, PROTOCOL_SELF_MANAGED_APPEARED));
        assertFalse(mDevicePresenceProcessor.isDevicePresent(
                ASSOC_ID, PROTOCOL_SELF_MANAGED_NEARBY));

        mDevicePresenceProcessor.processSelfManagedDevicePresenceEvent(
                ASSOC_ID,
                new DevicePresenceEvent.Builder()
                        .setAssociationId(ASSOC_ID)
                        .setEvent(EVENT_SELF_MANAGED_DISAPPEARED)
                        .build());

        assertFalse(mDevicePresenceProcessor.isDevicePresent(
                ASSOC_ID, PROTOCOL_SELF_MANAGED_APPEARED));
    }

    @Test
    public void testIsDevicePresent_selfManagedNearby() {
        when(mAssociationStore.getAssociationById(ASSOC_ID)).thenReturn(mSelfManagedAssociation);

        mDevicePresenceProcessor.processSelfManagedDevicePresenceEvent(
                ASSOC_ID,
                new DevicePresenceEvent.Builder()
                        .setAssociationId(ASSOC_ID)
                        .setEvent(EVENT_SELF_MANAGED_NEARBY)
                        .build());

        assertTrue(mDevicePresenceProcessor.isDevicePresent(ASSOC_ID, PROTOCOL_ANY));
        assertFalse(mDevicePresenceProcessor.isDevicePresent(ASSOC_ID, PROTOCOL_BT));
        assertFalse(mDevicePresenceProcessor.isDevicePresent(ASSOC_ID, PROTOCOL_BLE));
        assertFalse(mDevicePresenceProcessor.isDevicePresent(
                ASSOC_ID, PROTOCOL_SELF_MANAGED_APPEARED));
        assertTrue(mDevicePresenceProcessor.isDevicePresent(
                ASSOC_ID, PROTOCOL_SELF_MANAGED_NEARBY));

        mDevicePresenceProcessor.processSelfManagedDevicePresenceEvent(
                ASSOC_ID,
                new DevicePresenceEvent.Builder()
                        .setAssociationId(ASSOC_ID)
                        .setEvent(EVENT_SELF_MANAGED_NOT_NEARBY)
                        .build());

        assertFalse(mDevicePresenceProcessor.isDevicePresent(
                ASSOC_ID, PROTOCOL_SELF_MANAGED_NEARBY));
    }

    @Test
    public void testIsDevicePresent_unsupportedProtocol_returnsFalse() {
        assertFalse(mDevicePresenceProcessor.isDevicePresent(ASSOC_ID, 999));
    }
}
