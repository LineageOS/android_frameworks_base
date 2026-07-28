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

import android.app.ActivityManager
import android.app.ActivityManagerInternal
import android.app.ApplicationExitInfo.REASON_OTHER
import android.app.ApplicationExitInfo.REASON_USER_REQUESTED
import android.app.ApplicationExitInfo.SUBREASON_APP_DATA_CLEARED
import android.app.ApplicationExitInfo.SUBREASON_PACKAGE_DELETED
import android.app.ApplicationExitInfo.SUBREASON_PACKAGE_HIDDEN
import android.app.ApplicationExitInfo.SUBREASON_PACKAGE_MOVED
import android.app.IActivityManager
import android.app.ResourcesManager
import android.content.Context
import android.content.pm.IPackageDataObserver
import android.content.pm.IPackageDeleteObserver2
import android.content.pm.PackageManager
import android.content.pm.VersionedPackage
import android.os.Build
import android.os.Bundle
import android.os.PermissionEnforcer
import android.os.UserHandle
import android.os.storage.StorageManager.UUID_PRIMARY_PHYSICAL
import android.os.storage.VolumeInfo
import com.android.internal.policy.AttributeCache
import com.android.server.StorageManagerInternal
import com.android.server.extendedtestutils.wheneverStatic
import com.android.server.testutils.any
import com.android.server.testutils.spy
import com.android.server.testutils.whenever
import com.android.server.wm.ActivityTaskManagerInternal
import java.io.File
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mockito.doNothing
import org.mockito.Mockito.doReturn
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.kotlin.isNull

/**
 * Tests that the Package Manager correctly assigns ApplicationExitInfo subreasons
 * for various package related events.
 */
@RunWith(JUnit4::class)
class PackageManagerAppExitReasonTest {

    companion object {
        private const val TEST_PACKAGE_NAME = "com.test.package"
        private const val TEST_UID = 12345
        private const val TEST_USER_ID = 10
    }

    private lateinit var mMockSystem: MockSystem
    private lateinit var mPms: PackageManagerService

    @Before
    @Throws(Exception::class)
    fun setup() {
        mMockSystem = MockSystem {
            it.mockStatic(AttributeCache::class.java)
            it.mockStatic(ResourcesManager::class.java)
            it.mockStatic(ActivityManager::class.java)
        }
        mMockSystem.stageNominalSystemState()

        // Mock ActivityManagerInternal
        val amInternal = mock(ActivityManagerInternal::class.java)
        doReturn(amInternal).`when`(mMockSystem.mocks.injector)
                .getLocalService(ActivityManagerInternal::class.java)
        doReturn(amInternal).`when`(mMockSystem.mocks.injector).getActivityManagerInternal()

        // Mock StorageManagerInternal
        val smInternal = mock(StorageManagerInternal::class.java)
        doReturn(smInternal).`when`(mMockSystem.mocks.injector)
                .getLocalService(StorageManagerInternal::class.java)
        whenever(smInternal.isCeStoragePrepared(anyInt())).thenReturn(true)

        // Mock PackageMonitorCallbackHelper
        val pmCallbackHelper = mock(PackageMonitorCallbackHelper::class.java)
        doReturn(pmCallbackHelper).`when`(mMockSystem.mocks.injector)
                .getPackageMonitorCallbackHelper()

        // Stage the test package before creating PMS
        mMockSystem.stageScanExistingPackage(TEST_PACKAGE_NAME, 1L, mMockSystem.dataAppDirectory,
            withSetting = { it.setAppId(TEST_UID) }
        )

        mPms = spy(createPackageManagerService())

        // Mock the AppLockPackageHelper wrapper to always return false. This ensures the tests
        // in this class are isolated from the App Lock feature and can proceed to clear data.
        doReturn(false).whenever(mPms).isPackageAppLockEnabledInternal(any(), anyString(), anyInt())

        wheneverStatic { AttributeCache.instance() }
                .thenReturn(mock(AttributeCache::class.java))
        wheneverStatic { ResourcesManager.getInstance() }
                .thenReturn(mock(ResourcesManager::class.java))
        wheneverStatic { ActivityManager.getService() }
                .thenReturn(mock(IActivityManager::class.java))

        // Mock PermissionEnforcer via Context
        whenever(mMockSystem.mocks.context.getSystemService(Context.PERMISSION_ENFORCER_SERVICE))
                .thenReturn(mock(PermissionEnforcer::class.java))

        // Mock internalVersion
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
    fun testSetApplicationHidden_usesCorrectSubReason() {
        // Mock killApplication to avoid side effects
        doNothing().whenever(mPms).killApplication(anyString(), anyInt(), anyInt(),
                anyString(), anyInt(), anyInt())

        // Use the IPackageManagerImpl to trigger the logic
        val impl = mPms.IPackageManagerImpl()
        impl.setApplicationHiddenSettingAsUser(TEST_PACKAGE_NAME, true, TEST_USER_ID)

        verify(mPms).killApplication(
                eq(TEST_PACKAGE_NAME),
                eq(TEST_UID),
                eq(TEST_USER_ID),
                anyString(),
                eq(REASON_OTHER),
                eq(SUBREASON_PACKAGE_HIDDEN)
        )
    }

    @Test
    fun testClearApplicationUserData_usesCorrectSubReason() {
        // Mock freezePackage to avoid side effects
        doReturn(mock(PackageFreezer::class.java)).whenever(mPms).freezePackage(
                anyString(), anyInt(), anyString(), anyInt(), anyInt(), any(), anyBoolean())

        val impl = mPms.IPackageManagerImpl()
        val observer = mock(IPackageDataObserver::class.java)
        impl.clearApplicationUserData(TEST_PACKAGE_NAME, observer, TEST_USER_ID, false, false)

        // Process messages in TestHandler
        mMockSystem.mocks.handler.flush()

        verify(mPms).freezePackage(
                eq(TEST_PACKAGE_NAME),
                eq(TEST_USER_ID),
                anyString(),
                eq(REASON_USER_REQUESTED),
                eq(SUBREASON_APP_DATA_CLEARED),
                isNull(),
                eq(true)
        )
    }

    @Test
    fun testDeletePackage_usesCorrectSubReason() {
        // Mock ActivityTaskManagerInternal
        val atmInternal = mock(ActivityTaskManagerInternal::class.java)
        whenever(mMockSystem.mocks.injector.getLocalService(
                ActivityTaskManagerInternal::class.java)).thenReturn(atmInternal)
        whenever(atmInternal.isBaseOfLockedTask(anyString())).thenReturn(false)

        // Mock UserManagerInternal
        whenever(mMockSystem.mocks.userManagerInternal.userIds)
                .thenReturn(intArrayOf(TEST_USER_ID))
        whenever(mMockSystem.mocks.userManagerInternal.getProfileIds(
                eq(TEST_USER_ID), anyBoolean())).thenReturn(intArrayOf(TEST_USER_ID))
        whenever(mMockSystem.mocks.userManagerService.getUserRestrictions(anyInt()))
                .thenReturn(Bundle.EMPTY)

        // Mock freezePackageForDelete
        doReturn(mock(PackageFreezer::class.java)).whenever(mPms).freezePackageForDelete(
                anyString(), anyInt(), anyInt(), anyString(), anyInt(), anyInt())

        // Mock isPackageDeviceAdmin
        doReturn(false).whenever(mPms).isPackageDeviceAdmin(anyString(), anyInt())

        // Mock unsuspendForSuspendingPackage
        doNothing().whenever(mPms).unsuspendForSuspendingPackage(
                any(), anyString(), anyInt(), anyInt())

        val dph = DeletePackageHelper(mPms, mock(RemovePackageHelper::class.java),
                mock(BroadcastHelper::class.java))
        val observer = mock(IPackageDeleteObserver2::class.java)
        dph.deletePackageVersionedInternal(VersionedPackage(TEST_PACKAGE_NAME,
                PackageManager.VERSION_CODE_HIGHEST), observer, TEST_USER_ID, 0, true)

        mMockSystem.mocks.handler.flush()

        verify(mPms).freezePackageForDelete(
                eq(TEST_PACKAGE_NAME),
                eq(TEST_USER_ID),
                anyInt(),
                anyString(),
                eq(REASON_OTHER),
                eq(SUBREASON_PACKAGE_DELETED)
        )
    }

    @Test
    fun testMovePackage_usesCorrectSubReason() {
        // Mock freezePackage
        doReturn(mock(PackageFreezer::class.java)).whenever(mPms).freezePackage(
                anyString(), anyInt(), anyString(), anyInt(), anyInt(), any())

        val volumeInfo = mock(VolumeInfo::class.java)
        whenever(mMockSystem.mocks.storageManager.primaryPhysicalVolume)
                .thenReturn(volumeInfo)
        whenever(volumeInfo.getPath()).thenReturn(File("/data/misc/"))

        MovePackageHelper(mPms).movePackageInternal(TEST_PACKAGE_NAME,
                UUID_PRIMARY_PHYSICAL.toString(), /* moveId= */ 1,
                    TEST_UID, UserHandle.of(TEST_USER_ID))

        verify(mPms).freezePackage(
                eq(TEST_PACKAGE_NAME),
                eq(UserHandle.USER_ALL),
                anyString(),
                eq(REASON_USER_REQUESTED),
                eq(SUBREASON_PACKAGE_MOVED),
                isNull()
        )
    }
}
