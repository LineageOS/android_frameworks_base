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

import android.content.pm.PackageManager
import android.content.pm.SignedPackage
import android.content.pm.SigningDetails
import android.os.Process
import android.platform.test.flag.junit.SetFlagsRule
import com.android.server.testutils.whenever
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mockito.doReturn
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import java.io.File
import java.util.UUID

@RunWith(JUnit4::class)
class InstallPackageHelperTest : PackageHelperTestBase() {

    @Rule
    @JvmField
    val setFlagsRule = SetFlagsRule()

    private lateinit var installPackageHelper: InstallPackageHelper
    private lateinit var mockComputer: Computer
    private lateinit var storeSigningDetails: SigningDetails
    private lateinit var differentSigningDetails: SigningDetails
    private lateinit var storeSignedPackage: SignedPackage

    companion object {
        private const val STORE_PACKAGE = "com.example.store"
        private const val STORE_UID = 10100
        private const val INTERIM_STORE_PACKAGE = "com.example.other.store"
        private const val INTERIM_STORE_UID = 10200
    }

    @Before
    override fun setup() {
        super.setup()
        // Mock getPreparingPackageParser on mock injector to return our spied packageParser
        whenever(rule.mocks().injector.preparingPackageParser).thenReturn(rule.mocks().packageParser)

        storeSigningDetails = rule.system().createRandomSigningDetails()
        differentSigningDetails = rule.system().createRandomSigningDetails()
        storeSignedPackage = PackageSignatures(storeSigningDetails).toSignedPackage(STORE_PACKAGE)

        mockComputer = mock(Computer::class.java)
        whenever(pms.snapshotComputer()).thenReturn(mockComputer)

        // Grant registered app store permission to STORE_UID by default
        whenever(mockComputer.checkUidPermission(
            eq(android.Manifest.permission.INSTALL_PACKAGES_AS_REGISTERED_APP_STORE),
            eq(STORE_UID)
        )).thenReturn(PackageManager.PERMISSION_GRANTED)

        // Setup the store's package setting in PMS and mockComputer
        val storePs = createPackageSetting(STORE_PACKAGE, PackageSignatures(storeSigningDetails))
        pms.mSettings.packagesLocked.put(STORE_PACKAGE, storePs)
        whenever(mockComputer.getPackageStateInternal(STORE_PACKAGE)).thenReturn(storePs)

        installPackageHelper = InstallPackageHelper(
            pms,
            mock(AppDataHelper::class.java),
            mock(RemovePackageHelper::class.java),
            mock(DeletePackageHelper::class.java),
            broadcastHelper
        )

        doReturn(true).`when`(pms).isSameRegisteredAppStore(
            eq(storeSignedPackage), eq(STORE_PACKAGE), eq(STORE_UID)
        )
    }

    private fun createPackageSetting(
        packageName: String,
        signatures: PackageSignatures,
        appId: Int = STORE_UID,
        installSource: InstallSource = InstallSource.EMPTY
    ): PackageSetting {
        val ps = PackageSetting(
            packageName,
            null,
            File("/data/app/$packageName"),
            0,
            0,
            UUID.randomUUID()
        )
        ps.setAppId(appId)
        ps.signatures = signatures
        ps.installSource = installSource
        return ps
    }

    private fun createInstallSource(
        installerPackageName: String? = STORE_PACKAGE,
        installerPackageUid: Int = STORE_UID,
        updateOwnerPackageName: String? = null
    ): InstallSource {
        return InstallSource.Builder()
            .setInitiatingPackageName(installerPackageName)
            .setInstallerPackageName(installerPackageName)
            .setInstallerPackageUid(installerPackageUid)
            .setUpdateOwnerPackageName(updateOwnerPackageName)
            .build()
    }

    @Test
    fun installPackages_deviceAdminOnExternalStorage_failsVerification() {
        // Create an InstallRequest mock targeting external storage
        val request = mock(InstallRequest::class.java)
        whenever(request.volumeUuid).thenReturn("some-external-uuid")
        whenever(request.installFlags).thenReturn(0)
        whenever(request.installReason).thenReturn(0)
        whenever(request.packageLite).thenReturn(null)
        whenever(request.isArchived).thenReturn(false)

        // Point codePath to the staged DEVICE_ADMIN_PACKAGE's mock base APK path
        val dummyApkFile =
            File(
                File(rule.system().dataAppDirectory, DEVICE_ADMIN_PACKAGE),
                "base.apk"
            )
        whenever(request.codePath).thenReturn(dummyApkFile.absolutePath)

        // Trigger the installation phase using the InstallPackageHelper instance directly
        val requests = listOf(request)
        installPackageHelper.installPackagesTraced(requests, null)

        // Capture error callback on request
        val codeCaptor = ArgumentCaptor.forClass(Int::class.java)
        val msgCaptor = ArgumentCaptor.forClass(String::class.java)
        verify(request).setError(codeCaptor.capture(), msgCaptor.capture())

        // Verify that the prepare phase failed specifically because Device Admin cannot be installed externally
        assertThat(codeCaptor.value).isEqualTo(PackageManager.INSTALL_FAILED_INVALID_INSTALL_LOCATION)
        assertThat(msgCaptor.value).contains("Device Admin can only be installed on internal storage.")
    }

    @Test
    fun updateInstallSourceForRegisteredAppStore_reinstalledStore_reclaimsUpdateOwnership() {
        setFlagsRule.enableFlags(android.permission.flags.Flags.FLAG_REGISTERED_APP_STORE)

        // 1. Initial install by store with update ownership, then store was uninstalled
        val uninstalledSource = createInstallSource(
            installerPackageName = null,
            installerPackageUid = Process.INVALID_UID,
            updateOwnerPackageName = null
        ).setRegisteredAppStore(storeSignedPackage, true)

        // 2. Store reinstalled -> updates app requesting update ownership
        val updateSource = createInstallSource(
            installerPackageName = STORE_PACKAGE,
            installerPackageUid = STORE_UID,
            updateOwnerPackageName = null
        )

        val result = installPackageHelper.updateInstallSourceForRegisteredAppStore(
            updateSource,
            uninstalledSource,
            false,
            false,
            true,
            false,
            false
        )

        assertThat(result.second).isTrue()
        assertThat(result.first.mRegisteredAppStoreClaimedUpdateOwner).isTrue()
        assertThat(result.first.mRegisteredAppStore!!.packageName).isEqualTo(STORE_PACKAGE)
    }

    @Test
    fun updateInstallSourceForRegisteredAppStore_reinstalledStore_updatesWithoutOwnership_thenWithOwnership_blocksReclaim() {
        setFlagsRule.enableFlags(android.permission.flags.Flags.FLAG_REGISTERED_APP_STORE)

        // 1. Initial install had update ownership, store was uninstalled
        val uninstalledSource = createInstallSource(
            installerPackageName = null,
            installerPackageUid = Process.INVALID_UID,
            updateOwnerPackageName = null
        ).setRegisteredAppStore(storeSignedPackage, true)

        // 2. Store reinstalled -> updates app WITHOUT requesting ownership
        val updateSource1 = createInstallSource(
            installerPackageName = STORE_PACKAGE,
            installerPackageUid = STORE_UID,
            updateOwnerPackageName = null
        )
        val result1 = installPackageHelper.updateInstallSourceForRegisteredAppStore(
            updateSource1,
            uninstalledSource,
            false,
            false,
            false,
            false,
            false
        )

        // Ownership is not granted and claim flag is cleared
        assertThat(result1.second).isFalse()
        assertThat(result1.first.mRegisteredAppStoreClaimedUpdateOwner).isFalse()

        // 3. Store updates app again WITH requesting ownership -> reclaim is blocked!
        val updateSource2 = createInstallSource(
            installerPackageName = STORE_PACKAGE,
            installerPackageUid = STORE_UID,
            updateOwnerPackageName = null
        )
        val result2 = installPackageHelper.updateInstallSourceForRegisteredAppStore(
            updateSource2,
            result1.first,
            false,
            false,
            true,
            false,
            false
        )

        assertThat(result2.second).isFalse()
        assertThat(result2.first.mRegisteredAppStoreClaimedUpdateOwner).isFalse()
    }

    @Test
    fun updateInstallSourceForRegisteredAppStore_interimUpdateByOtherInstaller_blocksOwnershipReclaim() {
        setFlagsRule.enableFlags(android.permission.flags.Flags.FLAG_REGISTERED_APP_STORE)

        // 1. Initial install had update ownership, store was uninstalled
        val uninstalledSource = createInstallSource(
            installerPackageName = null,
            installerPackageUid = Process.INVALID_UID,
            updateOwnerPackageName = null
        ).setRegisteredAppStore(storeSignedPackage, true)

        // 2. Interim update by another installer (STORE B)
        val interimSource = createInstallSource(
            installerPackageName = INTERIM_STORE_PACKAGE,
            installerPackageUid = INTERIM_STORE_UID,
            updateOwnerPackageName = null
        )
        val interimResult = installPackageHelper.updateInstallSourceForRegisteredAppStore(
            interimSource,
            uninstalledSource,
            false,
            false,
            false,
            false,
            false
        )

        // Registered app store claim flag is cleared by interim update
        assertThat(interimResult.second).isFalse()
        assertThat(interimResult.first.mRegisteredAppStoreClaimedUpdateOwner).isFalse()

        // 3. Original Store reinstalled -> updates app requesting ownership -> blocked!
        val storeUpdateSource = createInstallSource(
            installerPackageName = STORE_PACKAGE,
            installerPackageUid = STORE_UID,
            updateOwnerPackageName = null
        )
        val finalResult = installPackageHelper.updateInstallSourceForRegisteredAppStore(
            storeUpdateSource,
            interimResult.first,
            false,
            false,
            true,
            false,
            false
        )

        assertThat(finalResult.second).isFalse()
    }

    @Test
    fun updateInstallSourceForRegisteredAppStore_initialInstallWithoutOwnership_reinstallCannotClaimOwnership() {
        setFlagsRule.enableFlags(android.permission.flags.Flags.FLAG_REGISTERED_APP_STORE)

        // 1. Initial install WITHOUT requesting update ownership (claimed flag = false)
        val uninstalledSource = createInstallSource(
            installerPackageName = null,
            installerPackageUid = Process.INVALID_UID,
            updateOwnerPackageName = null
        ).setRegisteredAppStore(storeSignedPackage, false)

        // 2. Store reinstalled -> updates app requesting update ownership -> blocked!
        val updateSource = createInstallSource(
            installerPackageName = STORE_PACKAGE,
            installerPackageUid = STORE_UID,
            updateOwnerPackageName = null
        )
        val result = installPackageHelper.updateInstallSourceForRegisteredAppStore(
            updateSource,
            uninstalledSource,
            false,
            false,
            true,
            false,
            false
        )

        assertThat(result.second).isFalse()
        assertThat(result.first.mRegisteredAppStoreClaimedUpdateOwner).isFalse()
    }

    @Test
    fun updateInstallSourceForRegisteredAppStore_reinstalledStore_signatureMismatch_blocksOwnershipReclaim() {
        setFlagsRule.enableFlags(android.permission.flags.Flags.FLAG_REGISTERED_APP_STORE)

        // 1. Initial install by store with update ownership
        val uninstalledSource = createInstallSource(
            installerPackageName = null,
            installerPackageUid = Process.INVALID_UID,
            updateOwnerPackageName = null
        ).setRegisteredAppStore(storeSignedPackage, true)

        // 2. Store reinstalled with a DIFFERENT certificate (signature mismatch)
        val reinstalledStorePs = createPackageSetting(
            STORE_PACKAGE, PackageSignatures(differentSigningDetails)
        )
        pms.mSettings.packagesLocked.put(STORE_PACKAGE, reinstalledStorePs)
        doReturn(false).`when`(pms).isSameRegisteredAppStore(
            eq(storeSignedPackage), eq(STORE_PACKAGE), eq(STORE_UID)
        )

        // 3. Updates app requesting ownership -> blocked due to signature mismatch!
        val updateSource = createInstallSource(
            installerPackageName = STORE_PACKAGE,
            installerPackageUid = STORE_UID,
            updateOwnerPackageName = null
        )
        val result = installPackageHelper.updateInstallSourceForRegisteredAppStore(
            updateSource,
            uninstalledSource,
            false,
            false,
            true,
            false,
            false
        )

        assertThat(result.second).isFalse()
        assertThat(result.first.mRegisteredAppStoreClaimedUpdateOwner).isFalse()
    }

    @Test
    fun updateInstallSourceForRegisteredAppStore_flagDisabled_returnsUntouchedInstallSource() {
        setFlagsRule.disableFlags(android.permission.flags.Flags.FLAG_REGISTERED_APP_STORE)

        val uninstalledSource = createInstallSource(
            installerPackageName = null,
            installerPackageUid = Process.INVALID_UID,
            updateOwnerPackageName = null
        ).setRegisteredAppStore(storeSignedPackage, true)

        val updateSource = createInstallSource(
            installerPackageName = STORE_PACKAGE,
            installerPackageUid = STORE_UID,
            updateOwnerPackageName = null
        )
        val result = installPackageHelper.updateInstallSourceForRegisteredAppStore(
            updateSource,
            uninstalledSource,
            false,
            false,
            true,
            false,
            false
        )

        assertThat(result.second).isFalse()
        assertThat(result.first.mRegisteredAppStore).isNull()
        assertThat(result.first.mRegisteredAppStoreClaimedUpdateOwner).isFalse()
    }
}
