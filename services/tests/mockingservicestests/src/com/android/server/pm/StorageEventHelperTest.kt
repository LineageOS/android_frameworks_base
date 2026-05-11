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

package com.android.server.pm

import android.app.ApplicationExitInfo.REASON_OTHER
import android.app.ApplicationExitInfo.SUBREASON_VOLUME_MOUNT
import android.app.ApplicationExitInfo.SUBREASON_VOLUME_UNMOUNT
import android.app.ResourcesManager
import android.os.Build
import android.os.UserHandle
import android.os.storage.VolumeInfo
import com.android.internal.pm.parsing.pkg.AndroidPackageInternal
import com.android.internal.policy.AttributeCache
import com.android.server.extendedtestutils.wheneverStatic
import com.android.server.pm.pkg.PackageStateInternal
import com.android.server.testutils.any
import com.android.server.testutils.spy
import com.android.server.testutils.whenever
import java.io.File
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4
import org.mockito.ArgumentMatchers
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mockito.doReturn
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify

/**
 * Tests that StorageEventHelper correctly orchestrates application freezing and killing
 * with the appropriate ApplicationExitInfo reasons during storage volume events.
 */
@RunWith(JUnit4::class)
class StorageEventHelperTest {
    companion object {
        private const val TEST_VOLUME_UUID = "test-uuid"
        private const val TEST_PACKAGE_NAME = "com.test.package"
        private const val TEST_VOLUME_ID = "id"
        private const val TEST_PATH = "/dev/null"
    }

    private lateinit var mMockSystem: MockSystem
    private lateinit var mPms: PackageManagerService
    private lateinit var mStorageEventHelper: StorageEventHelper
    private lateinit var mDeletePackageHelper: DeletePackageHelper

    @Before
    @Throws(Exception::class)
    fun setup() {
        mMockSystem = MockSystem {
            it.mockStatic(AttributeCache::class.java)
            it.mockStatic(ResourcesManager::class.java)
        }
        mMockSystem.stageNominalSystemState()

        mPms = spy(createPackageManagerService())
        mDeletePackageHelper = mock(DeletePackageHelper::class.java)
        mStorageEventHelper = StorageEventHelper(mPms, mock(BroadcastHelper::class.java),
            mDeletePackageHelper, mock(RemovePackageHelper::class.java))

        wheneverStatic { AttributeCache.instance() }
            .thenReturn(mock(AttributeCache::class.java))
        wheneverStatic { ResourcesManager.getInstance() }
            .thenReturn(mock(ResourcesManager::class.java))

        whenever(mPms.mSettings.internalVersion).thenReturn(MockSystem.DEFAULT_VERSION_INFO)
    }

    @After
    fun tearDown() {
        mMockSystem.cleanup()
    }

    private fun createPackageManagerService(): PackageManagerService {
        val sdkVersion = Build.VERSION_CODES.CUR_DEVELOPMENT
        val sdkVersionFull = Build.parseFullVersion(sdkVersion.toString())
        return PackageManagerService(mMockSystem.mocks.injector,
            /* factoryTest= */ false,
            MockSystem.DEFAULT_VERSION_INFO.fingerprint,
            /* isEngBuild= */ false,
            /* isUserDebugBuild= */ false,
            sdkVersion,
            Build.VERSION.INCREMENTAL,
            sdkVersionFull)
    }

    @Test
    fun testLoadPrivatePackagesInner_usesCorrectSubReason() {
        val vol = VolumeInfo(TEST_VOLUME_ID, VolumeInfo.TYPE_PRIVATE, null, TEST_VOLUME_ID)
        vol.fsUuid = TEST_VOLUME_UUID
        vol.state = VolumeInfo.STATE_MOUNTED
        vol.path = TEST_PATH

        val packageState = mock(PackageStateInternal::class.java)
        whenever(packageState.packageName).thenReturn(TEST_PACKAGE_NAME)
        whenever(packageState.path).thenReturn(File(TEST_PATH))

        synchronized(mPms.mLock) {
            whenever(mPms.mSettings.getVolumePackagesLPr(TEST_VOLUME_UUID))
                    .thenReturn(listOf(packageState))
            whenever(mPms.mSettings.findOrCreateVersion(TEST_VOLUME_UUID))
                    .thenReturn(MockSystem.DEFAULT_VERSION_INFO)
        }

        doReturn(mock(AndroidPackageInternal::class.java)).whenever(mPms)
                .initPackageTracedLI(any(), anyInt(), anyInt())

        mStorageEventHelper.loadPrivatePackagesInner(vol)

        verify(mPms).freezePackage(
                eq(TEST_PACKAGE_NAME),
                eq(UserHandle.USER_ALL),
                anyString(),
                eq(REASON_OTHER),
                eq(SUBREASON_VOLUME_MOUNT),
                ArgumentMatchers.any()
        )
    }

    @Test
    fun testUnloadPrivatePackagesInner_usesCorrectSubReason() {
        val vol = VolumeInfo(TEST_VOLUME_ID, VolumeInfo.TYPE_PRIVATE, null, TEST_VOLUME_ID)
        vol.fsUuid = TEST_VOLUME_UUID
        vol.state = VolumeInfo.STATE_EJECTING
        vol.path = TEST_PATH

        val packageState = mock(PackageStateInternal::class.java)
        whenever(packageState.packageName).thenReturn(TEST_PACKAGE_NAME)
        whenever(packageState.pkg).thenReturn(mock(AndroidPackageInternal::class.java))
        whenever(packageState.path).thenReturn(File(TEST_PATH))

        synchronized(mPms.mLock) {
            whenever(mPms.mSettings.getVolumePackagesLPr(TEST_VOLUME_UUID))
                    .thenReturn(listOf(packageState))
        }

        whenever(mDeletePackageHelper.deletePackageLIF(anyString(), any(), anyBoolean(),
                any(), anyInt(), any(), anyBoolean(), anyInt())).thenReturn(true)

        mStorageEventHelper.unloadPrivatePackagesInner(vol)

        verify(mPms).freezePackageForDelete(
                eq(TEST_PACKAGE_NAME),
                eq(UserHandle.USER_ALL),
                anyInt(),
                anyString(),
                eq(REASON_OTHER),
                eq(SUBREASON_VOLUME_UNMOUNT)
        )
    }
}
