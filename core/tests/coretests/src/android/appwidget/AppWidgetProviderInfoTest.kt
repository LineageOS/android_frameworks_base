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

package android.appwidget

import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mock
import org.mockito.kotlin.whenever
import org.mockito.MockitoAnnotations

@SmallTest
@RunWith(AndroidJUnit4::class)
class AppWidgetProviderInfoTest {

    @Mock
    private lateinit var context: Context
    @Mock
    private lateinit var packageManager: PackageManager

    private lateinit var appWidgetProviderInfo: AppWidgetProviderInfo

    @Before
    fun setUp() {
        MockitoAnnotations.initMocks(this)
        whenever(context.packageManager).thenReturn(packageManager)

        val providerInfo = ActivityInfo().apply {
            packageName = "com.android.test"
            applicationInfo = ApplicationInfo()
        }
        appWidgetProviderInfo = AppWidgetProviderInfo().apply {
            this.providerInfo = providerInfo
        }
    }

    @Test
    fun loadDescription_normalLength_returnsOriginal() {
        appWidgetProviderInfo.descriptionRes = 0x7f010001
        val description = "Short description"
        whenever(packageManager.getText(
                eq("com.android.test"), eq(0x7f010001), any(ApplicationInfo::class.java)))
                .thenReturn(description)

        val result = appWidgetProviderInfo.loadDescription(context)

        assertThat(result).isEqualTo(description)
    }

    @Test
    fun loadDescription_tooLong_truncatesToMaxSafeLength() {
        appWidgetProviderInfo.descriptionRes = 0x7f010001
        val sb = StringBuilder()
        for (i in 0 until 2000) {
            sb.append("a")
        }
        val description = sb.toString()
        whenever(packageManager.getText(
                eq("com.android.test"), eq(0x7f010001), any(ApplicationInfo::class.java)))
                .thenReturn(description)

        val result = appWidgetProviderInfo.loadDescription(context)

        assertThat(result?.length).isEqualTo(1000) // MAX_SAFE_DESCRIPTION_LENGTH
        assertThat(result).isEqualTo(description.substring(0, 1000))
    }
}
