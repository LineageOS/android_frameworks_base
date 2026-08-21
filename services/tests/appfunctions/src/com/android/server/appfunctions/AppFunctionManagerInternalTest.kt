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

package com.android.server.appfunctions

import android.Manifest
import android.app.appsearch.AppSearchManager
import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.UserHandle
import com.android.server.appfunctions.allowlist.AppFunctionAllowlistReader
import com.android.server.appfunctions.reader.AppFunctionMetadataReader
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.Assert.assertThrows
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mock
import org.mockito.Mockito.doReturn
import org.mockito.MockitoAnnotations
import java.util.concurrent.CompletableFuture

class AppFunctionManagerInternalTest {

    @Mock private lateinit var mockContext: Context
    @Mock private lateinit var mockUserContext: Context
    @Mock private lateinit var mockPackageManager: PackageManager
    @Mock private lateinit var mockAllowlistReader: AppFunctionAllowlistReader
    @Mock private lateinit var mockMetadataReader: AppFunctionMetadataReader
    @Mock private lateinit var mockAppSearchManager: AppSearchManager
    @Mock private lateinit var mockPackageUtils: PackageUtils

    private lateinit var service: AppFunctionManagerInternalImpl

    @Before
    fun setUp() {
        MockitoAnnotations.initMocks(this)
        doReturn(mockUserContext)
            .`when`(mockContext)
            .createContextAsUser(any(UserHandle::class.java), anyInt())
        doReturn(mockPackageManager).`when`(mockUserContext).packageManager
        doReturn(mockAppSearchManager)
            .`when`(mockUserContext)
            .getSystemService(AppSearchManager::class.java)
        doReturn(PackageManager.PERMISSION_GRANTED)
            .`when`(mockPackageManager)
            .checkPermission(eq(Manifest.permission.EXECUTE_APP_FUNCTIONS), any())

        service = AppFunctionManagerInternalImpl(
            mockContext, mockAllowlistReader, mockMetadataReader, mockPackageUtils)
    }

    @Test
    fun service_initialization_isNotNull() {
        assertThat(service).isNotNull()
    }

    @Test
    fun getAgentPackageNames_noPermissionHolders_returnsEmpty() {
        doReturn(null).`when`(mockPackageManager).getPackagesHoldingPermissions(
            eq(arrayOf(Manifest.permission.EXECUTE_APP_FUNCTIONS)), anyInt())

        val result = service.getAgentPackageNames(0)

        assertThat(result).isEmpty()
    }

    @Test
    fun constructor_allowlistReaderNull_throwsNPE() {
        val constructor = AppFunctionManagerInternalImpl::class.java.getConstructor(
            Context::class.java,
            AppFunctionAllowlistReader::class.java,
            AppFunctionMetadataReader::class.java,
            PackageUtils::class.java
        )
        val exception = assertThrows(java.lang.reflect.InvocationTargetException::class.java) {
            constructor.newInstance(mockContext, null, mockMetadataReader, mockPackageUtils)
        }
        assertThat(exception.cause).isInstanceOf(NullPointerException::class.java)
    }

    @Test
    fun getAgentPackageNames_hasNonAllowlistedHolders_returnsAllowlistedOnly() {
        val pkg1 = PackageInfo().apply { packageName = HOLDER_PACKAGE_1 }
        val pkg2 = PackageInfo().apply { packageName = HOLDER_PACKAGE_2 }
        doReturn(listOf(pkg1, pkg2)).`when`(mockPackageManager).getPackagesHoldingPermissions(
            eq(arrayOf(Manifest.permission.EXECUTE_APP_FUNCTIONS)), anyInt())

        doReturn(CompletableFuture.completedFuture(true))
            .`when`(mockAllowlistReader)
            .isAllowlistedAgent(eq(HOLDER_PACKAGE_1), anyInt())
        doReturn(CompletableFuture.completedFuture(false))
            .`when`(mockAllowlistReader)
            .isAllowlistedAgent(eq(HOLDER_PACKAGE_2), anyInt())

        val result = service.getAgentPackageNames(0)

        assertThat(result).containsExactly(HOLDER_PACKAGE_1)
    }

    @Test
    fun getAgentPackageNames_someQueriesFail_returnsSuccessfulPackages() {
        val pkg1 = PackageInfo().apply { packageName = HOLDER_PACKAGE_1 }
        val pkg2 = PackageInfo().apply { packageName = HOLDER_PACKAGE_2 }
        doReturn(listOf(pkg1, pkg2)).`when`(mockPackageManager).getPackagesHoldingPermissions(
            eq(arrayOf(Manifest.permission.EXECUTE_APP_FUNCTIONS)), anyInt())

        doReturn(CompletableFuture.completedFuture(true))
            .`when`(mockAllowlistReader)
            .isAllowlistedAgent(eq(HOLDER_PACKAGE_1), anyInt())
        val failedFuture = CompletableFuture<Boolean>()
        failedFuture.completeExceptionally(RuntimeException("Allowlist error"))
        doReturn(failedFuture)
            .`when`(mockAllowlistReader)
            .isAllowlistedAgent(eq(HOLDER_PACKAGE_2), anyInt())

        val result = service.getAgentPackageNames(0)

        assertThat(result).containsExactly(HOLDER_PACKAGE_1)
    }

    @Test
    fun getAgentPackageNames_allQueriesFail_returnsEmpty() {
        val pkg = PackageInfo().apply { packageName = HOLDER_PACKAGE_1 }
        doReturn(listOf(pkg)).`when`(mockPackageManager).getPackagesHoldingPermissions(
            eq(arrayOf(Manifest.permission.EXECUTE_APP_FUNCTIONS)), anyInt())

        val failedFuture = CompletableFuture<Boolean>()
        failedFuture.completeExceptionally(RuntimeException("Allowlist error"))
        doReturn(failedFuture)
            .`when`(mockAllowlistReader)
            .isAllowlistedAgent(any(), anyInt())

        val result = service.getAgentPackageNames(0)

        assertThat(result).isEmpty()
    }

    /**
     * Verifies that getTargetPackageNamesForAgent returns null when the requesting agent package
     * does not hold the EXECUTE_APP_FUNCTIONS permission.
     */
    @Test
    fun getTargetPackageNamesForAgent_permissionDenied_returnsNull() {
        // Arrange: Agent package is denied EXECUTE_APP_FUNCTIONS permission.
        doReturn(PackageManager.PERMISSION_DENIED)
            .`when`(mockPackageManager)
            .checkPermission(eq(Manifest.permission.EXECUTE_APP_FUNCTIONS), eq(HOLDER_PACKAGE_1))

        // Act: Query target packages for the agent lacking permission.
        val result = service.getTargetPackageNamesForAgent(HOLDER_PACKAGE_1, 0, false)

        // Assert: Access is denied and null is returned.
        assertThat(result).isNull()
    }

    @Test
    fun getTargetPackageNamesForAgent_allowlistEmpty_returnsNull() {
        doReturn(CompletableFuture.completedFuture(null))
            .`when`(mockAllowlistReader)
            .getAllowlistedTargetPackages(eq(HOLDER_PACKAGE_1), anyInt())

        val result = service.getTargetPackageNamesForAgent(
            HOLDER_PACKAGE_1, 0, false)

        assertThat(result).isNull()
    }

    @Test
    fun getTargetPackageNamesForAgent_allowlistExistsButEmptyTargets_returnsEmpty() {
        doReturn(CompletableFuture.completedFuture(setOf<String>()))
            .`when`(mockAllowlistReader)
            .getAllowlistedTargetPackages(eq(HOLDER_PACKAGE_1), anyInt())

        val result = service.getTargetPackageNamesForAgent(
            HOLDER_PACKAGE_1, 0, false)

        assertThat(result).isEmpty()
    }

    @Test
    fun getTargetPackageNamesForAgent_appSearchManagerNull_returnsEmpty() {
        doReturn(null)
            .`when`(mockUserContext)
            .getSystemService(AppSearchManager::class.java)
        doReturn(CompletableFuture.completedFuture(setOf(TARGET_PACKAGE_1)))
            .`when`(mockAllowlistReader)
            .getAllowlistedTargetPackages(eq(HOLDER_PACKAGE_1), anyInt())

        val result = service.getTargetPackageNamesForAgent(HOLDER_PACKAGE_1, 0, false)

        assertThat(result).isEmpty()
    }

    @Test
    fun getTargetPackageNamesForAgent_packageUtilsReturnsEmpty_returnsEmpty() {
        doReturn(CompletableFuture.completedFuture(setOf(TARGET_PACKAGE_1)))
            .`when`(mockAllowlistReader)
            .getAllowlistedTargetPackages(eq(HOLDER_PACKAGE_1), anyInt())
        doReturn(emptySet<String>())
            .`when`(mockPackageUtils)
            .getPackagesWithAppFunctions(anyInt())

        val result = service.getTargetPackageNamesForAgent(HOLDER_PACKAGE_1, 0, false)

        assertThat(result).isEmpty()
    }

    @Test
    fun getTargetPackageNamesForAgent_hasAllowlistedTargets_returnsIntersectionWithPackageUtils() {
        doReturn(CompletableFuture.completedFuture(setOf(TARGET_PACKAGE_1)))
            .`when`(mockAllowlistReader)
            .getAllowlistedTargetPackages(eq(HOLDER_PACKAGE_1), anyInt())
        doReturn(setOf(TARGET_PACKAGE_1, TARGET_PACKAGE_2))
            .`when`(mockPackageUtils)
            .getPackagesWithAppFunctions(anyInt())

        val result = service.getTargetPackageNamesForAgent(HOLDER_PACKAGE_1, 0, false)

        assertThat(result).containsExactly(TARGET_PACKAGE_1)
    }

    @Test
    fun getTargetPackageNamesForAgent_hasWildcardTarget_returnsAllPackageUtilsTargets() {
        doReturn(CompletableFuture.completedFuture(setOf("*")))
            .`when`(mockAllowlistReader)
            .getAllowlistedTargetPackages(eq(HOLDER_PACKAGE_1), anyInt())
        doReturn(setOf(TARGET_PACKAGE_1, TARGET_PACKAGE_2))
            .`when`(mockPackageUtils)
            .getPackagesWithAppFunctions(anyInt())

        val result = service.getTargetPackageNamesForAgent(HOLDER_PACKAGE_1, 0, false)

        assertThat(result).containsExactly(TARGET_PACKAGE_1, TARGET_PACKAGE_2)
    }



    @Test
    fun getAgentPackageNamesForTarget_targetNoAppFunctions_returnsNull() {
        doReturn(false).`when`(mockPackageUtils).hasAppFunctions(eq(TARGET_PACKAGE_1), anyInt())

        val result = service.getAgentPackageNamesForTarget(TARGET_PACKAGE_1, 0, false)

        assertThat(result).isNull()
    }

    @Test
    fun getAgentPackageNamesForTarget_noAllowlistedAgents_returnsEmpty() {
        doReturn(true).`when`(mockPackageUtils).hasAppFunctions(eq(TARGET_PACKAGE_1), anyInt())
        doReturn(null).`when`(mockPackageManager).getPackagesHoldingPermissions(
            eq(arrayOf(Manifest.permission.EXECUTE_APP_FUNCTIONS)), anyInt())

        val result = service.getAgentPackageNamesForTarget(TARGET_PACKAGE_1, 0, false)

        assertThat(result).isEmpty()
    }



    @Test
    fun getAgentPackageNamesForTarget_hasAgents_returnsOnlyAllowlistedForTarget() {
        doReturn(true).`when`(mockPackageUtils).hasAppFunctions(eq(TARGET_PACKAGE_1), anyInt())

        val pkg1 = PackageInfo().apply { packageName = HOLDER_PACKAGE_1 }
        val pkg2 = PackageInfo().apply { packageName = HOLDER_PACKAGE_2 }
        doReturn(listOf(pkg1, pkg2)).`when`(mockPackageManager).getPackagesHoldingPermissions(
            eq(arrayOf(Manifest.permission.EXECUTE_APP_FUNCTIONS)), anyInt())

        doReturn(CompletableFuture.completedFuture(true))
            .`when`(mockAllowlistReader)
            .isAllowlistedAgent(eq(HOLDER_PACKAGE_1), anyInt())
        doReturn(CompletableFuture.completedFuture(true))
            .`when`(mockAllowlistReader)
            .isAllowlistedAgent(eq(HOLDER_PACKAGE_2), anyInt())

        doReturn(CompletableFuture.completedFuture(true))
            .`when`(mockAllowlistReader)
            .isAllowlisted(eq(HOLDER_PACKAGE_1), eq(TARGET_PACKAGE_1), anyInt())
        doReturn(CompletableFuture.completedFuture(false))
            .`when`(mockAllowlistReader)
            .isAllowlisted(eq(HOLDER_PACKAGE_2), eq(TARGET_PACKAGE_1), anyInt())

        val result = service.getAgentPackageNamesForTarget(TARGET_PACKAGE_1, 0, false)

        assertThat(result).containsExactly(HOLDER_PACKAGE_1)
    }

    @Test
    fun getAgentPackageNamesForTarget_allowlistQueryFails_returnsSuccessfulAgents() {
        doReturn(true).`when`(mockPackageUtils).hasAppFunctions(eq(TARGET_PACKAGE_1), anyInt())

        val pkg1 = PackageInfo().apply { packageName = HOLDER_PACKAGE_1 }
        val pkg2 = PackageInfo().apply { packageName = HOLDER_PACKAGE_2 }
        doReturn(listOf(pkg1, pkg2)).`when`(mockPackageManager).getPackagesHoldingPermissions(
            eq(arrayOf(Manifest.permission.EXECUTE_APP_FUNCTIONS)), anyInt())

        doReturn(CompletableFuture.completedFuture(true))
            .`when`(mockAllowlistReader)
            .isAllowlistedAgent(eq(HOLDER_PACKAGE_1), anyInt())
        doReturn(CompletableFuture.completedFuture(true))
            .`when`(mockAllowlistReader)
            .isAllowlistedAgent(eq(HOLDER_PACKAGE_2), anyInt())

        doReturn(CompletableFuture.completedFuture(true))
            .`when`(mockAllowlistReader)
            .isAllowlisted(eq(HOLDER_PACKAGE_1), eq(TARGET_PACKAGE_1), anyInt())

        val failedFuture = CompletableFuture<Boolean>()
        failedFuture.completeExceptionally(RuntimeException("Allowlist error"))
        doReturn(failedFuture)
            .`when`(mockAllowlistReader)
            .isAllowlisted(eq(HOLDER_PACKAGE_2), eq(TARGET_PACKAGE_1), anyInt())

        val result = service.getAgentPackageNamesForTarget(TARGET_PACKAGE_1, 0, false)

        assertThat(result).containsExactly(HOLDER_PACKAGE_1)
    }

    @Test
    fun getAgentPackageNames_shellPackageInHolders_filtersOutShell() {
        val pkg1 = PackageInfo().apply { packageName = HOLDER_PACKAGE_1 }
        val shellPkg = PackageInfo().apply { packageName = SHELL_PACKAGE_NAME }
        doReturn(listOf(pkg1, shellPkg)).`when`(mockPackageManager).getPackagesHoldingPermissions(
            eq(arrayOf(Manifest.permission.EXECUTE_APP_FUNCTIONS)), anyInt())

        doReturn(CompletableFuture.completedFuture(true))
            .`when`(mockAllowlistReader)
            .isAllowlistedAgent(eq(HOLDER_PACKAGE_1), anyInt())
        doReturn(CompletableFuture.completedFuture(true))
            .`when`(mockAllowlistReader)
            .isAllowlistedAgent(eq(SHELL_PACKAGE_NAME), anyInt())

        val result = service.getAgentPackageNames(0)

        assertThat(result).containsExactly(HOLDER_PACKAGE_1)
    }

    @Test
    fun getTargetPackageNamesForAgent_shellPackage_returnsNull() {
        val result = service.getTargetPackageNamesForAgent(SHELL_PACKAGE_NAME, 0, false)

        assertThat(result).isNull()
    }

    @Test
    fun getAgentPackageNamesForTarget_shellPackageInHolders_filtersOutShell() {
        doReturn(true).`when`(mockPackageUtils).hasAppFunctions(eq(TARGET_PACKAGE_1), anyInt())

        val pkg1 = PackageInfo().apply { packageName = HOLDER_PACKAGE_1 }
        val shellPkg = PackageInfo().apply { packageName = SHELL_PACKAGE_NAME }
        doReturn(listOf(pkg1, shellPkg)).`when`(mockPackageManager).getPackagesHoldingPermissions(
            eq(arrayOf(Manifest.permission.EXECUTE_APP_FUNCTIONS)), anyInt())

        doReturn(CompletableFuture.completedFuture(true))
            .`when`(mockAllowlistReader)
            .isAllowlistedAgent(eq(HOLDER_PACKAGE_1), anyInt())
        doReturn(CompletableFuture.completedFuture(true))
            .`when`(mockAllowlistReader)
            .isAllowlistedAgent(eq(SHELL_PACKAGE_NAME), anyInt())

        doReturn(CompletableFuture.completedFuture(true))
            .`when`(mockAllowlistReader)
            .isAllowlisted(eq(HOLDER_PACKAGE_1), eq(TARGET_PACKAGE_1), anyInt())
        doReturn(CompletableFuture.completedFuture(true))
            .`when`(mockAllowlistReader)
            .isAllowlisted(eq(SHELL_PACKAGE_NAME), eq(TARGET_PACKAGE_1), anyInt())

        val result = service.getAgentPackageNamesForTarget(TARGET_PACKAGE_1, 0, false)

        assertThat(result).containsExactly(HOLDER_PACKAGE_1)
    }

    @Test
    fun getTargetPackageNamesForAgent_agentInTargetList_excludeSelf_removesSelfPackage() {
        doReturn(CompletableFuture.completedFuture(setOf(HOLDER_PACKAGE_1, TARGET_PACKAGE_1)))
            .`when`(mockAllowlistReader)
            .getAllowlistedTargetPackages(eq(HOLDER_PACKAGE_1), anyInt())
        doReturn(setOf(HOLDER_PACKAGE_1, TARGET_PACKAGE_1))
            .`when`(mockPackageUtils)
            .getPackagesWithAppFunctions(anyInt())

        val result = service.getTargetPackageNamesForAgent(HOLDER_PACKAGE_1, 0, true)

        assertThat(result).containsExactly(TARGET_PACKAGE_1)
    }

    @Test
    fun getAgentPackageNamesForTarget_targetInAgents_excludeSelf_removesSelfPackage() {
        doReturn(true).`when`(mockPackageUtils).hasAppFunctions(eq(TARGET_PACKAGE_1), anyInt())

        val pkg1 = PackageInfo().apply { packageName = TARGET_PACKAGE_1 }
        val pkg2 = PackageInfo().apply { packageName = HOLDER_PACKAGE_1 }
        doReturn(listOf(pkg1, pkg2)).`when`(mockPackageManager).getPackagesHoldingPermissions(
            eq(arrayOf(Manifest.permission.EXECUTE_APP_FUNCTIONS)), anyInt())

        doReturn(CompletableFuture.completedFuture(true))
            .`when`(mockAllowlistReader)
            .isAllowlistedAgent(eq(TARGET_PACKAGE_1), anyInt())
        doReturn(CompletableFuture.completedFuture(true))
            .`when`(mockAllowlistReader)
            .isAllowlistedAgent(eq(HOLDER_PACKAGE_1), anyInt())

        doReturn(CompletableFuture.completedFuture(true))
            .`when`(mockAllowlistReader)
            .isAllowlisted(eq(TARGET_PACKAGE_1), eq(TARGET_PACKAGE_1), anyInt())
        doReturn(CompletableFuture.completedFuture(true))
            .`when`(mockAllowlistReader)
            .isAllowlisted(eq(HOLDER_PACKAGE_1), eq(TARGET_PACKAGE_1), anyInt())

        val result = service.getAgentPackageNamesForTarget(TARGET_PACKAGE_1, 0, true)

        assertThat(result).containsExactly(HOLDER_PACKAGE_1)
    }

    companion object {
        private const val HOLDER_PACKAGE_1 = "com.example.holder1"
        private const val HOLDER_PACKAGE_2 = "com.example.holder2"
        private const val TARGET_PACKAGE_1 = "com.example.target1"
        private const val TARGET_PACKAGE_2 = "com.example.target2"
        private const val SHELL_PACKAGE_NAME = "com.android.shell"
    }
}
