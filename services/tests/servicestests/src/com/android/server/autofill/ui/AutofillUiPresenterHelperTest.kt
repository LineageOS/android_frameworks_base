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

package com.android.server.autofill.ui

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.testing.TestableContext

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest

import com.google.common.truth.Truth.assertThat

import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.doThrow
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.stub

/**
 * Unit tests for [AutofillUiPresenterHelper].
 *
 * TODO(b/503626198): Restore a preferredMissingBindPermission_returnsNull test once the
 * signature-level android.permission.BIND_AUTOFILL_UI_SERVICE permission is declared (in a
 * follow-up CL) and AutofillUiPresenterHelper enforces it.
 */
@SmallTest
@RunWith(AndroidJUnit4::class)
class AutofillUiPresenterHelperTest {

    @get:Rule
    val context = TestableContext(ApplicationProvider.getApplicationContext<Context>())

    private val packageManager: PackageManager = mock()

    @Before
    fun setUp() {
        context.setMockPackageManager(packageManager)
    }

    @Test
    fun bothConfigsEmpty_returnsNull() {
        setPreferredConfig("")
        setFallbackConfig("")

        assertThat(AutofillUiPresenterHelper.getAutofillUiServiceNameIfAvailable(context)).isNull()
    }

    @Test
    fun preferredAvailable_returnsPreferred() {
        setPreferredConfig(PREFERRED_FLATTENED)
        setComponentAvailable(PREFERRED_COMPONENT, exported = true, enabled = true)

        assertThat(AutofillUiPresenterHelper.getAutofillUiServiceNameIfAvailable(context))
            .isEqualTo(PREFERRED_COMPONENT)
    }

    @Test
    fun preferredUnavailable_returnsFallback() {
        setPreferredConfig(PREFERRED_FLATTENED)
        setFallbackConfig(FALLBACK_FLATTENED)
        setComponentNotFound(PREFERRED_COMPONENT)
        setComponentAvailable(FALLBACK_COMPONENT, exported = true, enabled = true)

        assertThat(AutofillUiPresenterHelper.getAutofillUiServiceNameIfAvailable(context))
            .isEqualTo(FALLBACK_COMPONENT)
    }

    @Test
    fun bothUnavailable_returnsNull() {
        setPreferredConfig(PREFERRED_FLATTENED)
        setFallbackConfig(FALLBACK_FLATTENED)
        setComponentNotFound(PREFERRED_COMPONENT)
        setComponentNotFound(FALLBACK_COMPONENT)

        assertThat(AutofillUiPresenterHelper.getAutofillUiServiceNameIfAvailable(context)).isNull()
    }

    @Test
    fun preferredNotExported_returnsNull() {
        setPreferredConfig(PREFERRED_FLATTENED)
        setFallbackConfig("")
        setComponentAvailable(PREFERRED_COMPONENT, exported = false, enabled = true)

        assertThat(AutofillUiPresenterHelper.getAutofillUiServiceNameIfAvailable(context)).isNull()
    }

    @Test
    fun preferredDisabledBySetting_returnsNull() {
        setPreferredConfig(PREFERRED_FLATTENED)
        setFallbackConfig("")
        val serviceInfo = ServiceInfo().apply {
            exported = true
            enabled = true
        }
        packageManager.stub {
            on { getServiceInfo(eq(PREFERRED_COMPONENT), anyInt()) } doReturn serviceInfo
            on { getComponentEnabledSetting(PREFERRED_COMPONENT) } doReturn
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        }

        assertThat(AutofillUiPresenterHelper.getAutofillUiServiceNameIfAvailable(context)).isNull()
    }

    @Test
    fun invalidComponentString_returnsNull() {
        setPreferredConfig("not-a-valid-component")
        setFallbackConfig("")

        assertThat(AutofillUiPresenterHelper.getAutofillUiServiceNameIfAvailable(context)).isNull()
    }

    private fun setPreferredConfig(value: String) {
        context.getOrCreateTestableResources()
            .addOverride(com.android.internal.R.string.config_autofillUiService, value)
    }

    private fun setFallbackConfig(value: String) {
        context.getOrCreateTestableResources()
            .addOverride(com.android.internal.R.string.config_fallbackAutofillUiService, value)
    }

    private fun setComponentAvailable(
        component: ComponentName,
        exported: Boolean,
        enabled: Boolean,
    ) {
        val serviceInfo = ServiceInfo().apply {
            this.exported = exported
            this.enabled = enabled
        }
        packageManager.stub {
            on { getServiceInfo(eq(component), anyInt()) } doReturn serviceInfo
            on { getComponentEnabledSetting(component) } doReturn
                PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
        }
    }

    private fun setComponentNotFound(component: ComponentName) {
        packageManager.stub {
            on { getServiceInfo(eq(component), anyInt()) } doThrow
                PackageManager.NameNotFoundException()
        }
    }

    private companion object {
        const val PREFERRED_FLATTENED = "com.preferred/.UiService"
        const val FALLBACK_FLATTENED = "com.fallback/.UiService"
        val PREFERRED_COMPONENT: ComponentName =
            ComponentName.unflattenFromString(PREFERRED_FLATTENED)!!
        val FALLBACK_COMPONENT: ComponentName =
            ComponentName.unflattenFromString(FALLBACK_FLATTENED)!!
    }
}
