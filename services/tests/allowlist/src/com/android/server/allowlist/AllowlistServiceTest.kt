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

package com.android.server.allowlist

import android.Manifest
import android.app.appfunctions.flags.Flags
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.RemoteCallback
import android.os.UserHandle
import android.os.allowlist.AllowlistManagerInternal
import android.os.allowlist.AllowlistRequest
import android.os.test.FakePermissionEnforcer
import android.platform.test.annotations.RequiresFlagsEnabled
import android.platform.test.flag.junit.DeviceFlagsValueProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.internal.util.test.LocalServiceKeeperRule
import com.android.server.LocalServices
import com.android.server.appbinding.AppBindingService
import com.android.server.appbinding.finders.AllowlistProviderServiceFinder
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.ArgumentMatchers.anyString
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mock
import org.mockito.Mockito.doReturn
import org.mockito.Mockito.verify
import org.mockito.junit.MockitoJUnit

@RunWith(AndroidJUnit4::class)
@RequiresFlagsEnabled(Flags.FLAG_ENABLE_APP_FUNCTION_PERMISSION_V2)
class AllowlistServiceTest {

    @get:Rule
    val checkFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule()

    @get:Rule
    val mockitoRule = MockitoJUnit.rule()

    @get:Rule
    val localServiceKeeperRule = LocalServiceKeeperRule()

    private val fakePermissionEnforcer = FakePermissionEnforcer()

    @Mock private lateinit var mockContext: Context
    @Mock private lateinit var mockAppBindingService: AppBindingService

    private lateinit var service: AllowlistService

    @Before
    fun setUp() {
        localServiceKeeperRule.overrideLocalService(
            AppBindingService::class.java,
            mockAppBindingService,
        )

        fakePermissionEnforcer.grant(Manifest.permission.QUERY_ALLOWLIST)
        doReturn(fakePermissionEnforcer)
            .`when`(mockContext).getSystemService(Context.PERMISSION_ENFORCER_SERVICE)
        doReturn(PackageManager.PERMISSION_GRANTED)
            .`when`(mockContext).checkCallingOrSelfPermission(anyString())

        service = AllowlistService(mockContext)
        assertNotNull(service.binderService)
    }

    @After
    fun tearDown() {
        LocalServices.removeServiceForTest(AllowlistManagerInternal::class.java)
    }

    @Test
    fun testQueryAllowlist_dispatchesWithSystemUserId() {
        val request = AllowlistRequest(123, Bundle())
        val callback = RemoteCallback {}

        service.binderService.queryAllowlist(request, callback)

        verify(mockAppBindingService).dispatchAppServiceEvent(
            eq(AllowlistProviderServiceFinder::class.java),
            eq(UserHandle.USER_SYSTEM),
            any(),
            anyLong()
        )
    }
}
