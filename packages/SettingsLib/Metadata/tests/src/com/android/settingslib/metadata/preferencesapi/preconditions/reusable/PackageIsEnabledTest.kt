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

package com.android.settingslib.metadata.preferencesapi.preconditions.reusable

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.settingslib.datastore.ApiContext
import com.android.settingslib.metadata.ValidatedKeyParameters
import com.android.settingslib.metadata.preferencesapi.ApiOperationContext
import com.android.settingslib.metadata.preferencesapi.preconditions.Allowed
import com.android.settingslib.metadata.preferencesapi.preconditions.HardwareUnsupported
import com.android.settingslib.metadata.test.R
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.stub
import org.robolectric.Shadows.shadowOf

@RunWith(AndroidJUnit4::class)
class PackageIsEnabledTest {

    private fun createOpContext(context: Context): ApiOperationContext {
        val mockApiContext = mock<ApiContext>()
        return ApiOperationContext(context, mockApiContext, parameters = ValidatedKeyParameters.EMPTY)
    }

    @Test
    fun packageNotFound_returnsDisallowed() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()

        val precondition = PackageIsEnabled("com.example.app")
        val result = precondition.evaluate(createOpContext(context))

        assertThat(result).isInstanceOf(HardwareUnsupported::class.java)
        assertThat((result as HardwareUnsupported).getReason(context))
            .isEqualTo("The package 'com.example.app' must be enabled.")
    }

    @Test
    fun packageDisabled_returnsDisallowed() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val shadowPackageManager = shadowOf(context.packageManager)

        val packageInfo = PackageInfo().apply {
            packageName = "com.example.app"
            applicationInfo = ApplicationInfo().apply {
                packageName = "com.example.app"
                enabled = false
            }
        }
        shadowPackageManager.installPackage(packageInfo)

        val precondition = PackageIsEnabled("com.example.app")
        val result = precondition.evaluate(createOpContext(context))

        assertThat(result).isInstanceOf(HardwareUnsupported::class.java)
        assertThat((result as HardwareUnsupported).getReason(context))
            .isEqualTo("The package 'com.example.app' must be enabled.")
    }

    @Test
    fun packageEnabled_returnsAllowed() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val shadowPackageManager = shadowOf(context.packageManager)

        val packageInfo = PackageInfo().apply {
            packageName = "com.example.app"
            applicationInfo = ApplicationInfo().apply {
                packageName = "com.example.app"
                enabled = true
            }
        }
        shadowPackageManager.installPackage(packageInfo)

        val precondition = PackageIsEnabled("com.example.app")
        val result = precondition.evaluate(createOpContext(context))

        assertThat(result).isEqualTo(Allowed)
    }

    @Test
    fun packageDisabled_withCustomReasonRes_returnsDisallowedWithCustomReason() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val customReasonRes = R.string.preconditions_description1

        val mockContext = mock<Context>()
        mockContext.stub {
            on { packageManager } doReturn context.packageManager
            on { getString(customReasonRes) } doReturn "Custom Reason"
        }

        val precondition = PackageIsEnabled("com.example.app", reasonRes = customReasonRes)
        val result = precondition.evaluate(createOpContext(mockContext))

        assertThat(result).isInstanceOf(HardwareUnsupported::class.java)
        assertThat(
            (result as HardwareUnsupported).getReason(mockContext)
        ).isEqualTo("Custom Reason")
    }

    @Test
    fun packageDisabled_withCustomReasonString_returnsDisallowedWithCustomReason() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()

        val precondition =
            PackageIsEnabled("com.example.app", reasonString = "Custom Reason String")
        val result = precondition.evaluate(createOpContext(context))

        assertThat(result).isInstanceOf(HardwareUnsupported::class.java)
        assertThat(
            (result as HardwareUnsupported).getReason(context)
        ).isEqualTo("Custom Reason String")
    }
}
