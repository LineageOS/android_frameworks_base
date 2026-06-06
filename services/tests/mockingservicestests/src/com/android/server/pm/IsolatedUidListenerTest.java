/*
 * Copyright 2026 The Android Open Source Project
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

package com.android.server.pm;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import android.content.pm.PackageManagerInternal;
import android.os.Process;
import android.platform.test.annotations.Postsubmit;
import android.util.ArrayMap;

import androidx.test.runner.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.List;
import java.util.Map;

@Postsubmit
@RunWith(AndroidJUnit4.class)
public class IsolatedUidListenerTest {

    @Rule public final MockSystemRule rule = new MockSystemRule();

    private PackageManagerInternalBase mPackageManagerInternal;
    private AutoCloseable mCloseable;

    @Mock private PackageManagerInternal.IsolatedUidListener mListener;

    @Before
    public void setUp() throws Exception {
        mCloseable = MockitoAnnotations.openMocks(this);

        PackageManagerServiceInjector injector = rule.mocks().getInjector();
        rule.system().stageNominalSystemState();

        PackageManagerServiceTestParams mTestParams = new PackageManagerServiceTestParams();
        mTestParams.packages = new ArrayMap<>();
        PackageManagerService packageManagerService =
                spy(new PackageManagerService(injector, mTestParams));

        mPackageManagerInternal = packageManagerService.new PackageManagerInternalImpl();
    }

    @After
    public void tearDown() throws Exception {
        mCloseable.close();
    }

    @Test
    public void testAddIsolatedUid_notifiesListener() {
        mPackageManagerInternal.addIsolatedUidListener(mListener, Runnable::run);

        int isolatedUid = 10001;
        int ownerUid = 10000;

        mPackageManagerInternal.addIsolatedUid(isolatedUid, ownerUid);

        verify(mListener, times(1)).onIsolatedUidAdded(isolatedUid, ownerUid);
    }

    @Test
    public void testRemoveIsolatedUid_notifiesListener() {
        mPackageManagerInternal.addIsolatedUidListener(mListener, Runnable::run);

        int isolatedUid = 10001;

        mPackageManagerInternal.removeIsolatedUid(isolatedUid);

        verify(mListener, times(1)).onIsolatedUidRemoved(isolatedUid);
    }

    @Test
    public void testRemoveListener_stopsNotifications() {
        mPackageManagerInternal.addIsolatedUidListener(mListener, Runnable::run);
        mPackageManagerInternal.removeIsolatedUidListener(mListener);

        int isolatedUid = 10001;
        int ownerUid = 10000;

        mPackageManagerInternal.addIsolatedUid(isolatedUid, ownerUid);
        mPackageManagerInternal.removeIsolatedUid(isolatedUid);

        verify(mListener, never()).onIsolatedUidAdded(anyInt(), anyInt());
        verify(mListener, never()).onIsolatedUidRemoved(anyInt());
    }

    @Test
    public void testGetIsolatedUids() {
        int ownerUid1 = 10000;
        int isolatedUid1 = 10001;
        int isolatedUid2 = 10002;
        int ownerUid2 = 20000;
        int isolatedUid3 = 20001;

        mPackageManagerInternal.addIsolatedUid(isolatedUid1, ownerUid1);
        mPackageManagerInternal.addIsolatedUid(isolatedUid2, ownerUid1);
        mPackageManagerInternal.addIsolatedUid(isolatedUid3, ownerUid2);

        Map<Integer, List<Integer>> isolatedUids = mPackageManagerInternal.getIsolatedUids();

        assertThat(isolatedUids).containsKey(ownerUid1);
        assertThat(isolatedUids.get(ownerUid1)).containsExactly(isolatedUid1, isolatedUid2);
        assertThat(isolatedUids).containsKey(ownerUid2);
        assertThat(isolatedUids.get(ownerUid2)).containsExactly(isolatedUid3);

        mPackageManagerInternal.removeIsolatedUid(isolatedUid1);
        isolatedUids = mPackageManagerInternal.getIsolatedUids();
        assertThat(isolatedUids.get(ownerUid1)).containsExactly(isolatedUid2);

        mPackageManagerInternal.removeIsolatedUid(isolatedUid2);
        isolatedUids = mPackageManagerInternal.getIsolatedUids();
        assertThat(isolatedUids).doesNotContainKey(ownerUid1);
    }

    @Test
    public void testGetIsolatedUidOwner() {
        int ownerUid1 = 10000;
        int isolatedUid1 = 10001;
        int isolatedUid2 = 10002;
        int ownerUid2 = 20000;
        int isolatedUid3 = 20001;
        int unmappedUid = 30000;

        // Initially no owner should be found (returns INVALID_UID)
        assertThat(mPackageManagerInternal.getIsolatedUidOwner(isolatedUid1)).isEqualTo(
                Process.INVALID_UID);

        mPackageManagerInternal.addIsolatedUid(isolatedUid1, ownerUid1);
        mPackageManagerInternal.addIsolatedUid(isolatedUid2, ownerUid1);
        mPackageManagerInternal.addIsolatedUid(isolatedUid3, ownerUid2);

        // Verify correct owner UIDs are returned
        assertThat(mPackageManagerInternal.getIsolatedUidOwner(isolatedUid1)).isEqualTo(ownerUid1);
        assertThat(mPackageManagerInternal.getIsolatedUidOwner(isolatedUid2)).isEqualTo(ownerUid1);
        assertThat(mPackageManagerInternal.getIsolatedUidOwner(isolatedUid3)).isEqualTo(ownerUid2);
        assertThat(mPackageManagerInternal.getIsolatedUidOwner(unmappedUid)).isEqualTo(
                Process.INVALID_UID);

        // Remove an isolated UID and verify it returns INVALID_UID
        mPackageManagerInternal.removeIsolatedUid(isolatedUid1);
        assertThat(mPackageManagerInternal.getIsolatedUidOwner(isolatedUid1)).isEqualTo(
                Process.INVALID_UID);
        assertThat(mPackageManagerInternal.getIsolatedUidOwner(isolatedUid2)).isEqualTo(
                ownerUid1); // Others still valid
    }
}
