/*
 * Copyright (C) 2025 The Android Open Source Project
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
import android.annotation.NonNull
import android.app.appsearch.AppSearchManager
import android.app.appsearch.AppSearchResult
import android.app.appsearch.AppSearchSession
import android.app.appfunctions.AppFunctionActivityState
import android.app.appfunctions.AppFunctionMetadata
import java.util.function.Consumer
import android.app.appfunctions.AppFunctionActivityId
import android.app.appfunctions.AppFunctionName
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.PackageManagerInternal
import android.os.IBinder
import android.os.UserHandle
import android.util.ArraySet
import com.android.server.appfunctions.allowlist.AppFunctionAllowlistReader
import com.android.server.appfunctions.reader.AppFunctionMetadataReader
import com.google.common.truth.Truth.assertThat
import android.app.appfunctions.flags.Flags
import android.platform.test.annotations.RequiresFlagsEnabled
import android.platform.test.flag.junit.CheckFlagsRule
import android.platform.test.flag.junit.DeviceFlagsValueProvider
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import java.util.concurrent.CompletableFuture

class VisibilityHelperWithAllowlistImplTest {
    @get:Rule val checkFlagsRule: CheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule()

    private lateinit var context: Context
    private lateinit var pmInternal: PackageManagerInternal
    private lateinit var allowlistReader: AppFunctionAllowlistReader
    private lateinit var metadataReader: AppFunctionMetadataReader
    private lateinit var visibilityHelper: VisibilityHelper

    @Before
    fun setUp() {
        context = mock(Context::class.java)
        pmInternal = mock(PackageManagerInternal::class.java)
        allowlistReader = mock(AppFunctionAllowlistReader::class.java)
        metadataReader = mock(AppFunctionMetadataReader::class.java)

        `when`(context.checkPermission(anyString(), anyInt(), anyInt())).thenReturn(PackageManager.PERMISSION_DENIED)
        `when`(context.checkPermission(eq(Manifest.permission.EXECUTE_APP_FUNCTIONS), anyInt(), anyInt()))
            .thenReturn(PackageManager.PERMISSION_GRANTED)
        `when`(pmInternal.canQueryPackage(anyInt(), anyString())).thenReturn(true)

        val mockUserContext = mock(Context::class.java)
        `when`(context.createContextAsUser(any(UserHandle::class.java), anyInt())).thenReturn(mockUserContext)
        val mockAppSearchManager = mock(AppSearchManager::class.java)
        `when`(mockUserContext.getSystemService(eq(AppSearchManager::class.java)))
            .thenReturn(mockAppSearchManager)

        `when`(mockAppSearchManager.createSearchSession(any(), any(), any())).thenAnswer { invocation ->
            val callback = invocation.getArgument<Consumer<AppSearchResult<AppSearchSession>>>(2)
            callback.accept(AppSearchResult.newSuccessfulResult(mock(AppSearchSession::class.java)))
            null
        }

        `when`(metadataReader.getAppFunctionAccessLevels(any(), any()))
            .thenReturn(CompletableFuture.completedFuture(emptyMap<AppFunctionName, Int>()))

        visibilityHelper = VisibilityHelperWithAllowlistImpl(
            context, pmInternal, allowlistReader, metadataReader
        )
    }

    @Test
    fun isPackageVisible_allowlisted_returnsTrue() {
        `when`(allowlistReader.isAllowlisted("com.caller", "com.target", 0))
            .thenReturn(CompletableFuture.completedFuture(true))

        val result = visibilityHelper.isPackageVisible("com.target", "com.caller", 1001, 1001).get()

        assertThat(result).isTrue()
    }

    @Test
    fun isPackageVisible_notAllowlisted_returnsFalse() {
        `when`(allowlistReader.isAllowlisted("com.caller", "com.target", 0))
            .thenReturn(CompletableFuture.completedFuture(false))

        val result = visibilityHelper.isPackageVisible("com.target", "com.caller", 1001, 1001).get()

        assertThat(result).isFalse()
    }

    @Test
    fun filterVisiblePackages_allowlisted_returnsVisiblePackages() {
        val callerIdentity = CallerIdentity("com.caller", UserHandle.of(0), 1001, 1001)
        `when`(allowlistReader.isAllowlisted("com.caller", "com.target1", 0))
            .thenReturn(CompletableFuture.completedFuture(true))
        `when`(allowlistReader.isAllowlisted("com.caller", "com.target2", 0))
            .thenReturn(CompletableFuture.completedFuture(false))

        val filtered = visibilityHelper.filterVisiblePackages(setOf("com.target1", "com.target2", "com.caller"), callerIdentity).get()

        assertThat(filtered).containsExactly("com.caller", "com.target1")
    }

    @Test
    fun filterVisibleAppFunctions_allowlisted_returnsVisibleFunctions() {
        val callerIdentity = CallerIdentity("com.caller", UserHandle.of(0), 1001, 1001)
        val funcCaller = AppFunctionName("com.caller", "id0")
        val funcTarget1 = AppFunctionName("com.target1", "id1")
        val funcTarget2 = AppFunctionName("com.target2", "id2")

        `when`(allowlistReader.isAllowlisted("com.caller", "com.target1", 0))
            .thenReturn(CompletableFuture.completedFuture(true))
        `when`(allowlistReader.isAllowlisted("com.caller", "com.target2", 0))
            .thenReturn(CompletableFuture.completedFuture(false))

        val filtered = visibilityHelper.filterVisibleAppFunctions(setOf(funcCaller, funcTarget1, funcTarget2), callerIdentity).get()

        assertThat(filtered).containsExactly(funcCaller, funcTarget1)
    }

    @Test
    fun filterVisibleAppFunctionActivityStates_allowlisted_returnsVisibleStates() {
        val mockBinder = mock(IBinder::class.java)
        val activityId = AppFunctionActivityId(mockBinder)

        val funcCaller = AppFunctionName("com.caller", "id0")
        val funcTarget1 = AppFunctionName("com.target1", "id1")
        val funcTarget2 = AppFunctionName("com.target2", "id2")

        val stateCaller = AppFunctionActivityState(activityId, ArraySet(setOf(funcCaller)))
        val stateTarget1 = AppFunctionActivityState(activityId, ArraySet(setOf(funcTarget1)))
        val stateTarget2 = AppFunctionActivityState(activityId, ArraySet(setOf(funcTarget2)))

        `when`(allowlistReader.isAllowlisted("com.caller", "com.target1", 0))
            .thenReturn(CompletableFuture.completedFuture(true))
        `when`(allowlistReader.isAllowlisted("com.caller", "com.target2", 0))
            .thenReturn(CompletableFuture.completedFuture(false))

        val filtered = visibilityHelper.filterVisibleAppFunctionActivityStates(
            listOf(stateCaller, stateTarget1, stateTarget2),
            "com.caller",
            1001,
            1001
        ).get()

        assertThat(filtered).containsExactly(stateCaller, stateTarget1)
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_RESTRICTING_FUNCTION_CALLERS)
    fun filterVisibleAppFunctions_normalCaller_targetSystem_returnsEmpty() {
        val callerIdentity = CallerIdentity("com.caller", UserHandle.of(0), 1001, 1001)
        val funcTarget = AppFunctionName("com.target", "systemFunc")

        `when`(allowlistReader.isAllowlisted("com.caller", "com.target", 0))
            .thenReturn(CompletableFuture.completedFuture(true))
        `when`(metadataReader.getAppFunctionAccessLevels(any(), eq(setOf(funcTarget))))
            .thenReturn(CompletableFuture.completedFuture(mapOf(funcTarget to AppFunctionMetadata.ACCESS_LEVEL_SYSTEM)))

        val filtered = visibilityHelper.filterVisibleAppFunctions(setOf(funcTarget), callerIdentity).get()

        assertThat(filtered).isEmpty()
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_RESTRICTING_FUNCTION_CALLERS)
    fun filterVisibleAppFunctions_systemCaller_targetSystem_returnsFunction_bypassesAllowlist() {
        val callerIdentity = CallerIdentity("com.caller", UserHandle.of(0), 1002, 1002)
        val funcTarget = AppFunctionName("com.target", "systemFunc")

        `when`(allowlistReader.isAllowlisted("com.caller", "com.target", 0))
            .thenReturn(CompletableFuture.completedFuture(false))
        `when`(metadataReader.getAppFunctionAccessLevels(any(), eq(setOf(funcTarget))))
            .thenReturn(CompletableFuture.completedFuture(mapOf(funcTarget to AppFunctionMetadata.ACCESS_LEVEL_SYSTEM)))
        `when`(context.checkPermission(eq(Manifest.permission.EXECUTE_APP_FUNCTIONS_SYSTEM), eq(1002), eq(1002)))
            .thenReturn(PackageManager.PERMISSION_GRANTED)

        val filtered = visibilityHelper.filterVisibleAppFunctions(setOf(funcTarget), callerIdentity).get()

        assertThat(filtered).containsExactly(funcTarget)
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_RESTRICTING_FUNCTION_CALLERS)
    fun filterVisibleAppFunctions_normalCaller_targetTrusted_returnsFunction() {
        val callerIdentity = CallerIdentity("com.caller", UserHandle.of(0), 1001, 1001)
        val funcTarget = AppFunctionName("com.target", "trustedFunc")

        `when`(allowlistReader.isAllowlisted("com.caller", "com.target", 0))
            .thenReturn(CompletableFuture.completedFuture(true))
        `when`(metadataReader.getAppFunctionAccessLevels(any(), eq(setOf(funcTarget))))
            .thenReturn(CompletableFuture.completedFuture(mapOf(funcTarget to AppFunctionMetadata.ACCESS_LEVEL_ANDROID_TRUSTED)))

        val filtered = visibilityHelper.filterVisibleAppFunctions(setOf(funcTarget), callerIdentity).get()

        assertThat(filtered).containsExactly(funcTarget)
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_RESTRICTING_FUNCTION_CALLERS)
    fun filterVisibleAppFunctions_normalCaller_targetSelf_returnsEmpty() {
        val callerIdentity = CallerIdentity("com.caller", UserHandle.of(0), 1001, 1001)
        val funcTarget = AppFunctionName("com.target", "selfFunc")

        `when`(allowlistReader.isAllowlisted("com.caller", "com.target", 0))
            .thenReturn(CompletableFuture.completedFuture(true))
        `when`(metadataReader.getAppFunctionAccessLevels(any(), eq(setOf(funcTarget))))
            .thenReturn(CompletableFuture.completedFuture(mapOf(funcTarget to AppFunctionMetadata.ACCESS_LEVEL_SELF)))

        val filtered = visibilityHelper.filterVisibleAppFunctions(setOf(funcTarget), callerIdentity).get()

        assertThat(filtered).isEmpty()
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_RESTRICTING_FUNCTION_CALLERS)
    fun filterVisibleAppFunctions_samePackage_targetSelf_returnsFunction() {
        val callerIdentity = CallerIdentity("com.target", UserHandle.of(0), 1001, 1001)
        val funcTarget = AppFunctionName("com.target", "selfFunc")

        `when`(metadataReader.getAppFunctionAccessLevels(any(), eq(setOf(funcTarget))))
            .thenReturn(CompletableFuture.completedFuture(mapOf(funcTarget to AppFunctionMetadata.ACCESS_LEVEL_SELF)))

        val filtered = visibilityHelper.filterVisibleAppFunctions(setOf(funcTarget), callerIdentity).get()

        assertThat(filtered).containsExactly(funcTarget)
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_RESTRICTING_FUNCTION_CALLERS)
    fun filterVisibleAppFunctions_discoverCaller_targetSystem_returnsFunction_bypassesAllowlist() {
        val callerIdentity = CallerIdentity("com.caller", UserHandle.of(0), 1003, 1003)
        val funcTarget = AppFunctionName("com.target", "systemFunc")

        `when`(allowlistReader.isAllowlisted("com.caller", "com.target", 0))
            .thenReturn(CompletableFuture.completedFuture(false))
        `when`(metadataReader.getAppFunctionAccessLevels(any(), eq(setOf(funcTarget))))
            .thenReturn(CompletableFuture.completedFuture(mapOf(funcTarget to AppFunctionMetadata.ACCESS_LEVEL_SYSTEM)))
        `when`(context.checkPermission(eq(Manifest.permission.DISCOVER_APP_FUNCTIONS), eq(1003), eq(1003)))
            .thenReturn(PackageManager.PERMISSION_GRANTED)

        val filtered = visibilityHelper.filterVisibleAppFunctions(setOf(funcTarget), callerIdentity).get()

        assertThat(filtered).containsExactly(funcTarget)
    }
}
