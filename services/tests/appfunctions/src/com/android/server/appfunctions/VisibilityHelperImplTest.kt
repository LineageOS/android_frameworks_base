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
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.PackageManagerInternal
import android.os.UserHandle
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.ArgumentMatchers.anyString
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

class VisibilityHelperImplTest {
    private lateinit var context: Context
    private lateinit var pmInternal: PackageManagerInternal
    private lateinit var visibilityHelper: VisibilityHelper

    @Before
    fun setUp() {
        context = mock(Context::class.java)
        pmInternal = mock(PackageManagerInternal::class.java)

        // By default, deny permissions
        `when`(context.checkPermission(anyString(), anyInt(), anyInt())).thenReturn(PackageManager.PERMISSION_DENIED)
        `when`(pmInternal.canQueryPackage(anyInt(), anyString())).thenReturn(true)

        visibilityHelper = VisibilityHelperImpl(context, pmInternal)
    }

    @Test
    fun isPackageVisible_samePackage_returnsTrue() {
        val result = visibilityHelper.isPackageVisible("com.package", "com.package", 1001, 1001).get()
        assertThat(result).isTrue()
    }

    @Test
    fun isPackageVisible_cannotQueryPackage_returnsFalse() {
        `when`(context.checkPermission(eq(Manifest.permission.EXECUTE_APP_FUNCTIONS), anyInt(), anyInt()))
            .thenReturn(PackageManager.PERMISSION_GRANTED)
        `when`(pmInternal.canQueryPackage(anyInt(), eq("com.target"))).thenReturn(false)

        val result = visibilityHelper.isPackageVisible("com.target", "com.caller", 1001, 1001).get()
        assertThat(result).isFalse()
    }

    @Test
    fun isPackageVisible_noMetadataPermission_returnsFalse() {
        `when`(context.checkPermission(eq(Manifest.permission.EXECUTE_APP_FUNCTIONS), anyInt(), anyInt()))
            .thenReturn(PackageManager.PERMISSION_DENIED)

        val result = visibilityHelper.isPackageVisible("com.target", "com.caller", 1001, 1001).get()
        assertThat(result).isFalse()
    }

    @Test
    fun isPackageVisible_hasExecutePermission_returnsTrue() {
        `when`(context.checkPermission(eq(Manifest.permission.EXECUTE_APP_FUNCTIONS), anyInt(), anyInt()))
            .thenReturn(PackageManager.PERMISSION_GRANTED)

        val result = visibilityHelper.isPackageVisible("com.target", "com.caller", 1001, 1001).get()
        assertThat(result).isTrue()
    }

    @Test
    fun filterVisiblePackages_hasQueryAllPackagesPermission_returnsAll() {
        val callerIdentity = CallerIdentity("com.caller", UserHandle.of(0), 1001, 1001)
        `when`(context.checkPermission(eq(Manifest.permission.EXECUTE_APP_FUNCTIONS), anyInt(), anyInt()))
            .thenReturn(PackageManager.PERMISSION_GRANTED)
        `when`(context.checkPermission(eq(Manifest.permission.QUERY_ALL_PACKAGES), anyInt(), anyInt()))
            .thenReturn(PackageManager.PERMISSION_GRANTED)

        val packages = setOf("com.target1", "com.target2", "com.caller")
        val filtered = visibilityHelper.filterVisiblePackages(packages, callerIdentity).get()

        assertThat(filtered).containsExactlyElementsIn(packages)
    }

    @Test
    fun filterVisiblePackages_noQueryAllPackagesPermission_returnsFiltered() {
        val callerIdentity = CallerIdentity("com.caller", UserHandle.of(0), 1001, 1001)
        `when`(context.checkPermission(eq(Manifest.permission.EXECUTE_APP_FUNCTIONS), anyInt(), anyInt()))
            .thenReturn(PackageManager.PERMISSION_GRANTED)
        `when`(context.checkPermission(eq(Manifest.permission.QUERY_ALL_PACKAGES), anyInt(), anyInt()))
            .thenReturn(PackageManager.PERMISSION_DENIED)

        // Mock installed applications (legacy visibility list)
        val appInfo1 = ApplicationInfo().apply { packageName = "com.target1" }
        val appInfoCaller = ApplicationInfo().apply { packageName = "com.caller" }
        `when`(pmInternal.getInstalledApplications(anyLong(), anyInt(), anyInt()))
            .thenReturn(listOf(appInfo1, appInfoCaller))

        val filtered = visibilityHelper.filterVisiblePackages(setOf("com.target1", "com.target2", "com.caller"), callerIdentity).get()

        assertThat(filtered).containsExactly("com.caller", "com.target1")
    }
}
