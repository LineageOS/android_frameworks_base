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

import android.content.ComponentName
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.drawable.Drawable
import android.os.Parcel
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mock
import org.mockito.kotlin.whenever
import org.mockito.Mockito.mock
import org.mockito.MockitoAnnotations

@android.platform.test.annotations.DisabledOnRavenwood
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

    @Test
    fun parceling_worksCorrectly() {
        appWidgetProviderInfo.provider =
                ComponentName("com.android.test", "com.android.test.Provider")
        appWidgetProviderInfo.minWidth = 1
        appWidgetProviderInfo.minHeight = 2
        appWidgetProviderInfo.minResizeWidth = 3
        appWidgetProviderInfo.minResizeHeight = 4
        appWidgetProviderInfo.maxResizeWidth = 5
        appWidgetProviderInfo.maxResizeHeight = 6
        appWidgetProviderInfo.targetCellWidth = 7
        appWidgetProviderInfo.targetCellHeight = 8
        appWidgetProviderInfo.updatePeriodMillis = 9
        appWidgetProviderInfo.initialLayout = 10
        appWidgetProviderInfo.initialKeyguardLayout = 11
        appWidgetProviderInfo.configure =
                ComponentName("com.android.test", "com.android.test.Configure")
        appWidgetProviderInfo.label = "label"
        appWidgetProviderInfo.icon = 12
        appWidgetProviderInfo.previewImage = 13
        appWidgetProviderInfo.previewLayout = 14
        appWidgetProviderInfo.autoAdvanceViewId = 15
        appWidgetProviderInfo.resizeMode = AppWidgetProviderInfo.RESIZE_BOTH
        appWidgetProviderInfo.widgetCategory = AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN
        appWidgetProviderInfo.widgetFeatures = AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE
        appWidgetProviderInfo.descriptionRes = 16
        appWidgetProviderInfo.isExtendedFromAppWidgetProvider = true

        val parcel = Parcel.obtain()
        appWidgetProviderInfo.writeToParcel(parcel, 0)
        parcel.setDataPosition(0)

        val result = AppWidgetProviderInfo(parcel)

        assertThat(result.provider).isEqualTo(appWidgetProviderInfo.provider)
        assertThat(result.minWidth).isEqualTo(appWidgetProviderInfo.minWidth)
        assertThat(result.minHeight).isEqualTo(appWidgetProviderInfo.minHeight)
        assertThat(result.minResizeWidth).isEqualTo(appWidgetProviderInfo.minResizeWidth)
        assertThat(result.minResizeHeight).isEqualTo(appWidgetProviderInfo.minResizeHeight)
        assertThat(result.maxResizeWidth).isEqualTo(appWidgetProviderInfo.maxResizeWidth)
        assertThat(result.maxResizeHeight).isEqualTo(appWidgetProviderInfo.maxResizeHeight)
        assertThat(result.targetCellWidth).isEqualTo(appWidgetProviderInfo.targetCellWidth)
        assertThat(result.targetCellHeight).isEqualTo(appWidgetProviderInfo.targetCellHeight)
        assertThat(result.updatePeriodMillis).isEqualTo(appWidgetProviderInfo.updatePeriodMillis)
        assertThat(result.initialLayout).isEqualTo(appWidgetProviderInfo.initialLayout)
        assertThat(result.initialKeyguardLayout)
                .isEqualTo(appWidgetProviderInfo.initialKeyguardLayout)
        assertThat(result.configure).isEqualTo(appWidgetProviderInfo.configure)
        assertThat(result.label).isEqualTo(appWidgetProviderInfo.label)
        assertThat(result.icon).isEqualTo(appWidgetProviderInfo.icon)
        assertThat(result.previewImage).isEqualTo(appWidgetProviderInfo.previewImage)
        assertThat(result.previewLayout).isEqualTo(appWidgetProviderInfo.previewLayout)
        assertThat(result.autoAdvanceViewId).isEqualTo(appWidgetProviderInfo.autoAdvanceViewId)
        assertThat(result.resizeMode).isEqualTo(appWidgetProviderInfo.resizeMode)
        assertThat(result.widgetCategory).isEqualTo(appWidgetProviderInfo.widgetCategory)
        assertThat(result.widgetFeatures).isEqualTo(appWidgetProviderInfo.widgetFeatures)
        assertThat(result.descriptionRes).isEqualTo(appWidgetProviderInfo.descriptionRes)
        assertThat(result.isExtendedFromAppWidgetProvider)
                .isEqualTo(appWidgetProviderInfo.isExtendedFromAppWidgetProvider)

        parcel.recycle()
    }

    @Test
    fun clone_worksCorrectly() {
        appWidgetProviderInfo.provider =
                ComponentName("com.android.test", "com.android.test.Provider")
        appWidgetProviderInfo.minWidth = 1
        appWidgetProviderInfo.minHeight = 2
        appWidgetProviderInfo.minResizeWidth = 3
        appWidgetProviderInfo.minResizeHeight = 4
        appWidgetProviderInfo.maxResizeWidth = 5
        appWidgetProviderInfo.maxResizeHeight = 6
        appWidgetProviderInfo.targetCellWidth = 7
        appWidgetProviderInfo.targetCellHeight = 8
        appWidgetProviderInfo.updatePeriodMillis = 9
        appWidgetProviderInfo.initialLayout = 10
        appWidgetProviderInfo.initialKeyguardLayout = 11
        appWidgetProviderInfo.configure =
                ComponentName("com.android.test", "com.android.test.Configure")
        appWidgetProviderInfo.label = "label"
        appWidgetProviderInfo.icon = 12
        appWidgetProviderInfo.previewImage = 13
        appWidgetProviderInfo.previewLayout = 14
        appWidgetProviderInfo.autoAdvanceViewId = 15
        appWidgetProviderInfo.resizeMode = AppWidgetProviderInfo.RESIZE_BOTH
        appWidgetProviderInfo.widgetCategory = AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN
        appWidgetProviderInfo.widgetFeatures = AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE
        appWidgetProviderInfo.descriptionRes = 16
        appWidgetProviderInfo.isExtendedFromAppWidgetProvider = true

        val clone = appWidgetProviderInfo.clone()

        assertThat(clone.provider).isEqualTo(appWidgetProviderInfo.provider)
        assertThat(clone.minWidth).isEqualTo(appWidgetProviderInfo.minWidth)
        assertThat(clone.minHeight).isEqualTo(appWidgetProviderInfo.minHeight)
        assertThat(clone.minResizeWidth).isEqualTo(appWidgetProviderInfo.minResizeWidth)
        assertThat(clone.minResizeHeight).isEqualTo(appWidgetProviderInfo.minResizeHeight)
        assertThat(clone.maxResizeWidth).isEqualTo(appWidgetProviderInfo.maxResizeWidth)
        assertThat(clone.maxResizeHeight).isEqualTo(appWidgetProviderInfo.maxResizeHeight)
        assertThat(clone.targetCellWidth).isEqualTo(appWidgetProviderInfo.targetCellWidth)
        assertThat(clone.targetCellHeight).isEqualTo(appWidgetProviderInfo.targetCellHeight)
        assertThat(clone.updatePeriodMillis).isEqualTo(appWidgetProviderInfo.updatePeriodMillis)
        assertThat(clone.initialLayout).isEqualTo(appWidgetProviderInfo.initialLayout)
        assertThat(clone.initialKeyguardLayout)
                .isEqualTo(appWidgetProviderInfo.initialKeyguardLayout)
        assertThat(clone.configure).isEqualTo(appWidgetProviderInfo.configure)
        assertThat(clone.label).isEqualTo(appWidgetProviderInfo.label)
        assertThat(clone.icon).isEqualTo(appWidgetProviderInfo.icon)
        assertThat(clone.previewImage).isEqualTo(appWidgetProviderInfo.previewImage)
        assertThat(clone.previewLayout).isEqualTo(appWidgetProviderInfo.previewLayout)
        assertThat(clone.autoAdvanceViewId).isEqualTo(appWidgetProviderInfo.autoAdvanceViewId)
        assertThat(clone.resizeMode).isEqualTo(appWidgetProviderInfo.resizeMode)
        assertThat(clone.widgetCategory).isEqualTo(appWidgetProviderInfo.widgetCategory)
        assertThat(clone.widgetFeatures).isEqualTo(appWidgetProviderInfo.widgetFeatures)
        assertThat(clone.descriptionRes).isEqualTo(appWidgetProviderInfo.descriptionRes)
        assertThat(clone.isExtendedFromAppWidgetProvider)
                .isEqualTo(appWidgetProviderInfo.isExtendedFromAppWidgetProvider)
    }

    @Test
    fun loadLabel_returnsLabelFromActivityInfo() {
        appWidgetProviderInfo.providerInfo.nonLocalizedLabel = "  Test Label  "

        val result = appWidgetProviderInfo.loadLabel(packageManager)

        assertThat(result).isEqualTo("Test Label")
    }

    @Test
    fun loadIcon_returnsIconFromResources() {
        val resources = mock(Resources::class.java)
        whenever(packageManager.getResourcesForApplication(any(ApplicationInfo::class.java)))
                .thenReturn(resources)

        appWidgetProviderInfo.providerInfo.icon = 0x7f010002
        val expectedDrawable = mock(Drawable::class.java)
        whenever(resources.getDrawableForDensity(eq(0x7f010002), anyInt(), eq(null)))
                .thenReturn(expectedDrawable)

        val result = appWidgetProviderInfo.loadIcon(context, 0)

        assertThat(result).isEqualTo(expectedDrawable)
    }

    @Test
    fun loadPreviewImage_returnsPreviewFromResources() {
        val resources = mock(Resources::class.java)
        whenever(packageManager.getResourcesForApplication(any(ApplicationInfo::class.java)))
                .thenReturn(resources)

        appWidgetProviderInfo.previewImage = 0x7f010003
        val expectedDrawable = mock(Drawable::class.java)
        whenever(resources.getDrawableForDensity(eq(0x7f010003), anyInt(), eq(null)))
                .thenReturn(expectedDrawable)

        val result = appWidgetProviderInfo.loadPreviewImage(context, 0)

        assertThat(result).isEqualTo(expectedDrawable)
    }

    @Test
    fun getProfile_returnsUserHandleBasedOnUid() {
        appWidgetProviderInfo.providerInfo.applicationInfo.uid = 1010000 // User 10, App 10000

        val profile = appWidgetProviderInfo.profile

        assertThat(profile.identifier).isEqualTo(10)
    }
}
