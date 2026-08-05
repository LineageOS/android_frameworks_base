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

package com.android.server.display;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.mockitoSession;
import static com.android.server.display.DisplayTopologyStoreManager.getProductTopologyFile;
import static com.android.server.display.DisplayTopologyStoreManager.getSystemTopologyFile;
import static com.android.server.display.DisplayTopologyStoreManager.getUserTopologyFile;
import static com.android.server.display.DisplayTopologyStoreManager.getVendorTopologyFile;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.hardware.display.DisplayTopology;
import android.os.UserHandle;
import android.os.UserManager;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.util.SparseArray;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.dx.mockito.inline.extended.ExtendedMockito;
import com.android.dx.mockito.inline.extended.StaticMockitoSession;
import com.android.server.display.feature.flags.Flags;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.mockito.quality.Strictness;

import java.util.HashMap;
import java.util.Map;

/**
 * Tests for {@link DisplayTopologyStoreManager}.
 */
@SmallTest
@RunWith(AndroidJUnit4.class)
public class DisplayTopologyStoreManagerTest {

    private static final String TEST_FILE_NAME = "test_file";

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Mock
    private DisplayTopologyStoreManager.DisplayTopologyStoreBuilder mStoreBuilder;
    @Mock
    private DisplayTopologyStore mUserStore;
    @Mock
    private DisplayTopologyStore mVendorStore;
    @Mock
    private DisplayTopologyStore mProductStore;
    @Mock
    private DisplayTopologyStore mSystemStore;
    @Mock
    private DisplayTopology mTopology;
    @Mock
    private DisplayTopology mRestoredTopology;
    @Mock
    private Runnable mTopologySavedCallback;

    private AutoCloseable mMockCloseable;
    private StaticMockitoSession mStaticMockitoSession;
    private final SparseArray<String> mDisplayIdToUniqueIdMapping = new SparseArray<>();
    private final Map<String, Integer> mUniqueIdToDisplayIdMapping = new HashMap<>();
    private DisplayTopologyStoreManager mStoreManager;

    @Before
    public void setUp() {
        mMockCloseable = MockitoAnnotations.openMocks(this);
        mStaticMockitoSession = mockitoSession()
                .mockStatic(UserManager.class)
                .strictness(Strictness.LENIENT)
                .startMocking();

        // Default: not in headless system user mode
        ExtendedMockito.doReturn(false).when(UserManager::isHeadlessSystemUserMode);

        mDisplayIdToUniqueIdMapping.put(0, "display_0");
        mUniqueIdToDisplayIdMapping.put("display_0", 0);

        when(mStoreBuilder.build(eq(mDisplayIdToUniqueIdMapping), eq(mUniqueIdToDisplayIdMapping),
                eq("user"), /* immutable= */ eq(false))).thenReturn(mUserStore);
        when(mStoreBuilder.build(eq(mDisplayIdToUniqueIdMapping), eq(mUniqueIdToDisplayIdMapping),
                eq("vendor"), /* immutable= */ eq(true))).thenReturn(mVendorStore);
        when(mStoreBuilder.build(eq(mDisplayIdToUniqueIdMapping), eq(mUniqueIdToDisplayIdMapping),
                eq("product"), /* immutable= */ eq(true))).thenReturn(mProductStore);
        when(mStoreBuilder.build(eq(mDisplayIdToUniqueIdMapping), eq(mUniqueIdToDisplayIdMapping),
                eq("system"), /* immutable= */ eq(false))).thenReturn(mSystemStore);

        mStoreManager = new DisplayTopologyStoreManager(mDisplayIdToUniqueIdMapping,
                mUniqueIdToDisplayIdMapping, TEST_FILE_NAME, mStoreBuilder, mTopologySavedCallback,
                Runnable::run);
        mStoreManager.loadTopologies();
    }

    @After
    public void tearDown() throws Exception {
        if (mStaticMockitoSession != null) {
            mStaticMockitoSession.finishMocking();
        }
        if (mMockCloseable != null) {
            mMockCloseable.close();
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_LAST_USED_TOPOLOGIES_STORE)
    public void testLoadTopologies_systemStoreEnabled_reloadsStores() {
        verify(mVendorStore).reloadTopologies(getVendorTopologyFile(TEST_FILE_NAME));
        verify(mProductStore).reloadTopologies(getProductTopologyFile(TEST_FILE_NAME));
        verify(mSystemStore).reloadTopologies(getSystemTopologyFile(TEST_FILE_NAME));
        verify(mUserStore, never()).reloadTopologies(any());
    }

    @Test
    @DisableFlags(Flags.FLAG_LAST_USED_TOPOLOGIES_STORE)
    public void testLoadTopologies_systemStoreDisabled_doesNotReloadSystemStore() {
        verify(mVendorStore).reloadTopologies(getVendorTopologyFile(TEST_FILE_NAME));
        verify(mProductStore).reloadTopologies(getProductTopologyFile(TEST_FILE_NAME));
        verify(mSystemStore, never()).reloadTopologies(any());
        verify(mUserStore, never()).reloadTopologies(any());
    }

    @Test
    public void testSaveTopology_immutableInVendorStore_doesNotSave() {
        mStoreManager.reloadUserTopologies(10);
        when(mVendorStore.containsTopology(mTopology)).thenReturn(true);
        when(mUserStore.saveTopology(mTopology)).thenReturn(true);

        mStoreManager.saveTopology(mTopology);

        verify(mSystemStore, never()).saveTopology(mTopology);
        verify(mUserStore, never()).saveTopology(mTopology);
        verify(mTopologySavedCallback, never()).run();
    }

    @Test
    public void testSaveTopology_immutableInProductStore_doesNotSave() {
        mStoreManager.reloadUserTopologies(10);
        when(mProductStore.containsTopology(mTopology)).thenReturn(true);
        when(mUserStore.saveTopology(mTopology)).thenReturn(true);

        mStoreManager.saveTopology(mTopology);

        verify(mSystemStore, never()).saveTopology(mTopology);
        verify(mUserStore, never()).saveTopology(mTopology);
        verify(mTopologySavedCallback, never()).run();
    }

    @Test
    @EnableFlags(Flags.FLAG_LAST_USED_TOPOLOGIES_STORE)
    public void testSaveTopology_nonSystemUser_savesToSystemAndUserStore() {
        mStoreManager.reloadUserTopologies(10);
        ExtendedMockito.doReturn(true).when(UserManager::isHeadlessSystemUserMode);
        when(mUserStore.saveTopology(mTopology)).thenReturn(true);

        mStoreManager.saveTopology(mTopology);

        verify(mSystemStore).saveTopology(mTopology);
        verify(mUserStore).saveTopology(mTopology);
        verify(mTopologySavedCallback).run();
    }

    @Test
    @DisableFlags(Flags.FLAG_LAST_USED_TOPOLOGIES_STORE)
    public void testSaveTopology_systemStoreDisabled_savesToUserStoreOnly() {
        mStoreManager.reloadUserTopologies(UserHandle.USER_SYSTEM);
        ExtendedMockito.doReturn(true).when(UserManager::isHeadlessSystemUserMode);
        when(mUserStore.saveTopology(mTopology)).thenReturn(true);

        mStoreManager.saveTopology(mTopology);

        verify(mUserStore).saveTopology(mTopology);
        verify(mTopologySavedCallback).run();
        verify(mSystemStore, never()).saveTopology(any());
    }

    @Test
    @EnableFlags(Flags.FLAG_LAST_USED_TOPOLOGIES_STORE)
    public void testSaveTopology_nonHeadlessSystemUser_savesToSystemAndUserStore() {
        mStoreManager.reloadUserTopologies(UserHandle.USER_SYSTEM);
        when(mUserStore.saveTopology(mTopology)).thenReturn(true);

        mStoreManager.saveTopology(mTopology);

        verify(mUserStore).saveTopology(mTopology);
        verify(mTopologySavedCallback).run();
        verify(mSystemStore).saveTopology(mTopology);
    }

    @Test
    @EnableFlags(Flags.FLAG_LAST_USED_TOPOLOGIES_STORE)
    public void testSaveTopology_headlessSystemUser_savesToSystemStoreOnly() {
        ExtendedMockito.doReturn(true).when(UserManager::isHeadlessSystemUserMode);
        when(mUserStore.saveTopology(mTopology)).thenReturn(true);
        mStoreManager.reloadUserTopologies(UserHandle.USER_SYSTEM);

        mStoreManager.saveTopology(mTopology);

        verify(mSystemStore).saveTopology(mTopology);
        verify(mUserStore, never()).saveTopology(any());
        verify(mTopologySavedCallback, never()).run();
    }

    @Test
    public void testSaveTopology_userStoreFails_callbackNotInvoked() {
        mStoreManager.reloadUserTopologies(10);
        when(mUserStore.saveTopology(mTopology)).thenReturn(false);

        mStoreManager.saveTopology(mTopology);

        verify(mUserStore).saveTopology(mTopology);
        verify(mTopologySavedCallback, never()).run();
    }

    @Test
    @EnableFlags(Flags.FLAG_LAST_USED_TOPOLOGIES_STORE)
    public void testRestoreTopology_nonSystemUser_foundInUserStore_savesToSystemStore() {
        ExtendedMockito.doReturn(true).when(UserManager::isHeadlessSystemUserMode);
        mStoreManager.reloadUserTopologies(10);
        when(mUserStore.restoreTopology(mTopology)).thenReturn(mRestoredTopology);

        assertThat(mStoreManager.restoreTopology(mTopology)).isEqualTo(mRestoredTopology);
        verify(mUserStore).restoreTopology(mTopology);
        verify(mSystemStore).saveTopology(mRestoredTopology);
    }

    @Test
    @EnableFlags(Flags.FLAG_LAST_USED_TOPOLOGIES_STORE)
    public void testRestoreTopology_nonHeadlessSystemUser_foundInUserStore_savesToSystemStore() {
        mStoreManager.reloadUserTopologies(UserHandle.USER_SYSTEM);
        when(mUserStore.restoreTopology(mTopology)).thenReturn(mRestoredTopology);

        assertThat(mStoreManager.restoreTopology(mTopology)).isEqualTo(mRestoredTopology);
        verify(mUserStore).restoreTopology(mTopology);
        verify(mSystemStore).saveTopology(mRestoredTopology);
    }

    @Test
    @DisableFlags(Flags.FLAG_LAST_USED_TOPOLOGIES_STORE)
    public void testRestoreTopology_foundInUserStore_systemStoreDisabled() {
        mStoreManager.reloadUserTopologies(UserHandle.USER_SYSTEM);
        when(mUserStore.restoreTopology(mTopology)).thenReturn(mRestoredTopology);

        assertThat(mStoreManager.restoreTopology(mTopology)).isEqualTo(mRestoredTopology);
        verify(mUserStore).restoreTopology(mTopology);
        verify(mSystemStore, never()).saveTopology(any());
    }

    @Test
    @EnableFlags(Flags.FLAG_LAST_USED_TOPOLOGIES_STORE)
    public void testRestoreTopology_headlessSystemUser_doesNotUseUserStore() {
        ExtendedMockito.doReturn(true).when(UserManager::isHeadlessSystemUserMode);
        when(mSystemStore.restoreTopology(mTopology)).thenReturn(mRestoredTopology);
        mStoreManager.reloadUserTopologies(UserHandle.USER_SYSTEM);

        assertThat(mStoreManager.restoreTopology(mTopology)).isEqualTo(mRestoredTopology);
        verify(mUserStore, never()).restoreTopology(any());
        verify(mSystemStore).restoreTopology(mTopology);
        verify(mSystemStore, never()).saveTopology(any());
        verify(mUserStore, never()).saveTopology(any());
        verify(mTopologySavedCallback, never()).run();
    }

    @Test
    @EnableFlags(Flags.FLAG_LAST_USED_TOPOLOGIES_STORE)
    public void testRestoreTopology_notFoundInUserStore_foundInSystemStore() {
        mStoreManager.reloadUserTopologies(10);
        when(mUserStore.restoreTopology(mTopology)).thenReturn(null);
        when(mSystemStore.restoreTopology(mTopology)).thenReturn(mRestoredTopology);

        assertThat(mStoreManager.restoreTopology(mTopology)).isEqualTo(mRestoredTopology);
        verify(mUserStore).restoreTopology(mTopology);
        verify(mSystemStore).restoreTopology(mTopology);
        verify(mSystemStore, never()).saveTopology(any());
        verify(mUserStore).saveTopology(mRestoredTopology);
        verify(mTopologySavedCallback).run();
    }

    @Test
    @DisableFlags(Flags.FLAG_LAST_USED_TOPOLOGIES_STORE)
    public void testRestoreTopology_systemStoreDisabled_checksOtherStores() {
        when(mUserStore.restoreTopology(mTopology)).thenReturn(null);
        when(mVendorStore.restoreTopology(mTopology)).thenReturn(mRestoredTopology);

        assertThat(mStoreManager.restoreTopology(mTopology)).isEqualTo(mRestoredTopology);
        verify(mUserStore).restoreTopology(mTopology);
        verify(mVendorStore).restoreTopology(mTopology);
        verify(mSystemStore, never()).restoreTopology(any());
        verify(mSystemStore, never()).saveTopology(any());
    }

    @Test
    public void testRestoreTopology_notFoundInUserOrSystem_foundInVendorStore() {
        mStoreManager.reloadUserTopologies(10);
        when(mUserStore.restoreTopology(mTopology)).thenReturn(null);
        when(mSystemStore.restoreTopology(mTopology)).thenReturn(null);
        when(mVendorStore.restoreTopology(mTopology)).thenReturn(mRestoredTopology);

        assertThat(mStoreManager.restoreTopology(mTopology)).isEqualTo(mRestoredTopology);
        verify(mUserStore).restoreTopology(mTopology);
        if (Flags.lastUsedTopologiesStore()) {
            verify(mSystemStore).restoreTopology(mTopology);
        }
        verify(mVendorStore).restoreTopology(mTopology);
    }

    @Test
    public void testRestoreTopology_notFoundInUserSystemOrVendor_foundInProductStore() {
        mStoreManager.reloadUserTopologies(10);
        when(mUserStore.restoreTopology(mTopology)).thenReturn(null);
        when(mSystemStore.restoreTopology(mTopology)).thenReturn(null);
        when(mVendorStore.restoreTopology(mTopology)).thenReturn(null);
        when(mProductStore.restoreTopology(mTopology)).thenReturn(mRestoredTopology);

        assertThat(mStoreManager.restoreTopology(mTopology)).isEqualTo(mRestoredTopology);
        verify(mUserStore).restoreTopology(mTopology);
        if (Flags.lastUsedTopologiesStore()) {
            verify(mSystemStore).restoreTopology(mTopology);
        }
        verify(mVendorStore).restoreTopology(mTopology);
        verify(mProductStore).restoreTopology(mTopology);
    }

    @Test
    public void testRestoreTopology_notFoundInAnyStore_returnsNull() {
        mStoreManager.reloadUserTopologies(10);
        when(mUserStore.restoreTopology(mTopology)).thenReturn(null);
        when(mSystemStore.restoreTopology(mTopology)).thenReturn(null);
        when(mVendorStore.restoreTopology(mTopology)).thenReturn(null);
        when(mProductStore.restoreTopology(mTopology)).thenReturn(null);

        assertThat(mStoreManager.restoreTopology(mTopology)).isNull();
    }

    @Test
    @EnableFlags(Flags.FLAG_LAST_USED_TOPOLOGIES_STORE)
    public void testReloadUserTopologies_nonSystemUser_reloadsUserStore() {
        ExtendedMockito.doReturn(true).when(UserManager::isHeadlessSystemUserMode);
        assertThat(mStoreManager.reloadUserTopologies(10)).isTrue();
        verify(mUserStore).reloadTopologies(getUserTopologyFile(/* userId= */ 10, TEST_FILE_NAME));
    }

    @Test
    @EnableFlags(Flags.FLAG_LAST_USED_TOPOLOGIES_STORE)
    public void testReloadUserTopologies_nonHeadlessSystemUser_reloadsUserStore() {
        assertThat(mStoreManager.reloadUserTopologies(UserHandle.USER_SYSTEM)).isTrue();
        verify(mUserStore).reloadTopologies(
                getUserTopologyFile(UserHandle.USER_SYSTEM, TEST_FILE_NAME));
    }

    @Test
    @DisableFlags(Flags.FLAG_LAST_USED_TOPOLOGIES_STORE)
    public void testReloadUserTopologies_systemStoreDisabled_reloadsUserStore() {
        ExtendedMockito.doReturn(true).when(UserManager::isHeadlessSystemUserMode);
        assertThat(mStoreManager.reloadUserTopologies(UserHandle.USER_SYSTEM)).isTrue();
        verify(mUserStore).reloadTopologies(
                getUserTopologyFile(UserHandle.USER_SYSTEM, TEST_FILE_NAME));
    }

    @Test
    public void testReloadUserTopologies_sameUserId_doesNotReloadUserStore() {
        assertThat(mStoreManager.reloadUserTopologies(10)).isTrue();
        clearInvocations(mUserStore);

        assertThat(mStoreManager.reloadUserTopologies(10)).isFalse();
        verify(mUserStore, never()).reloadTopologies(any());
    }

    @Test
    public void testReloadUserTopologies_invalidUserId_doesNotReloadUserStore() {
        assertThat(mStoreManager.reloadUserTopologies(-1)).isFalse();
        verify(mUserStore, never()).reloadTopologies(any());
    }

    @Test
    @EnableFlags(Flags.FLAG_LAST_USED_TOPOLOGIES_STORE)
    public void testReloadUserTopologies_headlessSystemUser_doesNotReloadUserStore() {
        ExtendedMockito.doReturn(true).when(UserManager::isHeadlessSystemUserMode);
        assertThat(mStoreManager.reloadUserTopologies(UserHandle.USER_SYSTEM)).isFalse();
        verify(mUserStore, never()).reloadTopologies(any());
    }
}
