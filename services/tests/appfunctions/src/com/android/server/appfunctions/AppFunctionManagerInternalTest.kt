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

        service = AppFunctionManagerInternalImpl(
            mockContext, mockAllowlistReader, mockMetadataReader)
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
    fun getAgentPackageNames_allowlistReaderNull_returnsEmpty() {
        val serviceNoReader = AppFunctionManagerInternalImpl(
            mockContext, null, mockMetadataReader)
        val pkg1 = PackageInfo().apply { packageName = HOLDER_PACKAGE_1 }
        doReturn(listOf(pkg1)).`when`(mockPackageManager).getPackagesHoldingPermissions(
            eq(arrayOf(Manifest.permission.EXECUTE_APP_FUNCTIONS)), anyInt())

        val result = serviceNoReader.getAgentPackageNames(0)

        assertThat(result).isEmpty()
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

    @Test
    fun getTargetPackageNamesForAgent_allowlistReaderNull_returnsNull() {
        val serviceNoReader = AppFunctionManagerInternalImpl(
            mockContext, null, mockMetadataReader)

        val result = serviceNoReader.getTargetPackageNamesForAgent(
            HOLDER_PACKAGE_1, 0)

        assertThat(result).isNull()
    }

    @Test
    fun getTargetPackageNamesForAgent_allowlistEmpty_returnsNull() {
        doReturn(CompletableFuture.completedFuture(null))
            .`when`(mockAllowlistReader)
            .getAllowlistedTargetPackages(eq(HOLDER_PACKAGE_1), anyInt())

        val result = service.getTargetPackageNamesForAgent(
            HOLDER_PACKAGE_1, 0)

        assertThat(result).isNull()
    }

    @Test
    fun getTargetPackageNamesForAgent_allowlistExistsButEmptyTargets_returnsEmpty() {
        doReturn(CompletableFuture.completedFuture(setOf<String>()))
            .`when`(mockAllowlistReader)
            .getAllowlistedTargetPackages(eq(HOLDER_PACKAGE_1), anyInt())

        val result = service.getTargetPackageNamesForAgent(
            HOLDER_PACKAGE_1, 0)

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

        val result = service.getTargetPackageNamesForAgent(HOLDER_PACKAGE_1, 0)

        assertThat(result).isEmpty()
    }

    @Test
    fun getTargetPackageNamesForAgent_metadataReaderThrows_returnsEmpty() {
        doReturn(CompletableFuture.completedFuture(setOf(TARGET_PACKAGE_1)))
            .`when`(mockAllowlistReader)
            .getAllowlistedTargetPackages(eq(HOLDER_PACKAGE_1), anyInt())
        val failedFuture = CompletableFuture<Set<String>>()
        failedFuture.completeExceptionally(RuntimeException("Metadata error"))
        doReturn(failedFuture)
            .`when`(mockMetadataReader)
            .getTargetAppsWithAppFunctions(any())

        val result = service.getTargetPackageNamesForAgent(HOLDER_PACKAGE_1, 0)

        assertThat(result).isEmpty()
    }

    @Test
    fun getTargetPackageNamesForAgent_metadataReaderReturnsEmpty_returnsEmpty() {
        doReturn(CompletableFuture.completedFuture(setOf(TARGET_PACKAGE_1)))
            .`when`(mockAllowlistReader)
            .getAllowlistedTargetPackages(eq(HOLDER_PACKAGE_1), anyInt())
        doReturn(CompletableFuture.completedFuture(setOf<String>()))
            .`when`(mockMetadataReader)
            .getTargetAppsWithAppFunctions(any())

        val result = service.getTargetPackageNamesForAgent(HOLDER_PACKAGE_1, 0)

        assertThat(result).isEmpty()
    }

    @Test
    fun getTargetPackageNamesForAgent_hasAllowlistedTargets_returnsIntersectionWithAppSearch() {
        doReturn(CompletableFuture.completedFuture(setOf(TARGET_PACKAGE_1)))
            .`when`(mockAllowlistReader)
            .getAllowlistedTargetPackages(eq(HOLDER_PACKAGE_1), anyInt())
        doReturn(CompletableFuture.completedFuture(setOf(TARGET_PACKAGE_1, TARGET_PACKAGE_2)))
            .`when`(mockMetadataReader)
            .getTargetAppsWithAppFunctions(any())

        val result = service.getTargetPackageNamesForAgent(HOLDER_PACKAGE_1, 0)

        assertThat(result).containsExactly(TARGET_PACKAGE_1)
    }

    @Test
    fun getTargetPackageNamesForAgent_hasWildcardTarget_returnsAllAppSearchTargets() {
        doReturn(CompletableFuture.completedFuture(setOf("*")))
            .`when`(mockAllowlistReader)
            .getAllowlistedTargetPackages(eq(HOLDER_PACKAGE_1), anyInt())
        doReturn(CompletableFuture.completedFuture(setOf(TARGET_PACKAGE_1, TARGET_PACKAGE_2)))
            .`when`(mockMetadataReader)
            .getTargetAppsWithAppFunctions(any())

        val result = service.getTargetPackageNamesForAgent(HOLDER_PACKAGE_1, 0)

        assertThat(result).containsExactly(TARGET_PACKAGE_1, TARGET_PACKAGE_2)
    }

    companion object {
        private const val HOLDER_PACKAGE_1 = "com.example.holder1"
        private const val HOLDER_PACKAGE_2 = "com.example.holder2"
        private const val TARGET_PACKAGE_1 = "com.example.target1"
        private const val TARGET_PACKAGE_2 = "com.example.target2"
    }
}
