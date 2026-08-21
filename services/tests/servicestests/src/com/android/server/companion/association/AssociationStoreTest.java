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

package com.android.server.companion.association;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.companion.AssociationInfo;
import android.content.Context;
import android.content.pm.PackageManager;
import android.net.MacAddress;
import android.os.UserManager;

import androidx.test.runner.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;

import java.util.Collections;
import java.util.UUID;

@RunWith(AndroidJUnit4.class)
public class AssociationStoreTest {

    private AssociationStore mAssociationStore;
    private AssociationDiskStore mDiskStore;
    private UserManager mUserManager;
    private Context mContext;

    @Before
    public void setUp() {
        mContext = mock(Context.class);
        mUserManager = mock(UserManager.class);
        mDiskStore = mock(AssociationDiskStore.class);
        PackageManager packageManager = mock(PackageManager.class);
        when(mContext.getPackageManager()).thenReturn(packageManager);

        when(mDiskStore.readAssociationsByUsers(Collections.emptyList()))
                .thenReturn(Collections.emptyMap());
        when(mUserManager.getAliveUsers()).thenReturn(Collections.emptyList());

        mAssociationStore = new AssociationStore(mContext, mUserManager, mDiskStore);
        mAssociationStore.refreshCache();
    }

    @Test
    public void testUpdateAssociation_BroadcastsChange() {
        AssociationInfo original = new AssociationInfo.Builder(1, 10, "package")
                .setDeviceMacAddress(MacAddress.fromString("00:00:00:00:00:00"))
                .build();

        mAssociationStore.addAssociation(original);

        AssociationStore.OnChangeListener listener = mock(AssociationStore.OnChangeListener.class);
        mAssociationStore.registerLocalListener(listener);

        mAssociationStore.updateAssociation(1, info -> {
            return new AssociationInfo.Builder(1, 10, "package")
                    .setDeviceMacAddress(MacAddress.fromString("00:00:00:00:00:01"))
                    .build();
        });

        ArgumentCaptor<AssociationInfo> captor = ArgumentCaptor.forClass(AssociationInfo.class);
        verify(listener).onAssociationChanged(anyInt(), captor.capture());
        assertEquals("00:00:00:00:00:01", captor.getValue().getDeviceMacAddress().toString());
    }

    @Test
    public void testGetAssociationByAssociationToken() {
        UUID associationToken = UUID.randomUUID();
        UUID wrongToken = UUID.randomUUID();

        AssociationInfo assoc = new AssociationInfo.Builder(1, 10, "package")
                .setDeviceMacAddress(MacAddress.fromString("00:00:00:00:00:00"))
                .setAssociationToken(associationToken)
                .build();

        mAssociationStore.addAssociation(assoc);

        AssociationInfo found = mAssociationStore.getAssociationByAssociationToken(
                10, associationToken);
        assertEquals(assoc, found);

        assertNull(mAssociationStore.getAssociationByAssociationToken(10, wrongToken));
        assertNull(mAssociationStore.getAssociationByAssociationToken(99, associationToken));
    }

    @Test
    public void testUpdateAssociation_trustedChanged_broadcastsChange() {
        AssociationInfo original = new AssociationInfo.Builder(1, 10, "package")
                .setDeviceMacAddress(MacAddress.fromString("00:00:00:00:00:00"))
                .setTrusted(false)
                .build();

        mAssociationStore.addAssociation(original);

        AssociationStore.OnChangeListener listener = mock(AssociationStore.OnChangeListener.class);
        mAssociationStore.registerLocalListener(listener);

        mAssociationStore.updateAssociation(1, info -> {
            return new AssociationInfo.Builder(info)
                    .setTrusted(true)
                    .build();
        });

        ArgumentCaptor<AssociationInfo> captor = ArgumentCaptor.forClass(AssociationInfo.class);
        verify(listener).onAssociationChanged(anyInt(), captor.capture());
        assertTrue(captor.getValue().isTrusted());
    }

    @Test
    public void testUpdateAssociation_writeToDiskFalse_doesNotWriteToDisk() {
        AssociationInfo original = new AssociationInfo.Builder(1, 10, "package")
                .setDeviceMacAddress(MacAddress.fromString("00:00:00:00:00:00"))
                .build();

        mAssociationStore.addAssociation(original);
        org.mockito.Mockito.clearInvocations(mDiskStore);

        mAssociationStore.updateAssociation(1, info -> {
            return new AssociationInfo.Builder(info)
                    .setAttestationLevel(30)
                    .build();
        }, /* writeToDisk */ false);

        verify(mDiskStore, never()).writeAssociationsForUser(anyInt(), any());
        assertEquals(30, mAssociationStore.getAssociationById(1).getAttestationLevel());
    }
}
