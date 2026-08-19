/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.server.appwidget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.res.Resources
import android.content.res.TypedArray
import android.content.res.XmlResourceParser
import android.util.TypedValue
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.internal.R
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.doThrow
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.spy
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException

@SmallTest
@RunWith(AndroidJUnit4::class)
class AppWidgetManifestParserTest {

    private lateinit var context: Context
    private lateinit var packageManager: PackageManager
    private lateinit var activityInfo: ActivityInfo
    private lateinit var xmlParser: XmlResourceParser
    private lateinit var resources: Resources
    private lateinit var typedArray: TypedArray
    private lateinit var providerId: AppWidgetServiceImpl.ProviderId

    @Before
    fun setUp() {
        context = mock<Context>()
        packageManager = mock<PackageManager>()
        xmlParser = mock<XmlResourceParser>()
        resources = mock<Resources>()
        typedArray = mock<TypedArray>()

        activityInfo =
            spy(
                ActivityInfo().apply {
                    packageName = TEST_PACKAGE
                    name = TEST_CLASS
                    icon = 999
                    nonLocalizedLabel = "My Widget Label"
                    applicationInfo = ApplicationInfo().apply { icon = 999 }
                }
            )

        whenever(context.packageManager).thenReturn(packageManager)
        providerId =
            AppWidgetServiceImpl.ProviderId(TEST_UID, ComponentName(TEST_PACKAGE, TEST_CLASS), 0)
    }

    @Test
    fun parseAppWidgetProviderInfo_nullParser_returnsNull() {
        doReturn(null).whenever(activityInfo).loadXmlMetaData(packageManager, METADATA_KEY)

        val info =
            AppWidgetManifestParser.parseAppWidgetProviderInfo(
                context,
                providerId,
                activityInfo,
                METADATA_KEY,
            )

        assertThat(info).isNull()
    }

    @Test
    fun parseAppWidgetProviderInfo_invalidRootTag_returnsNull() {
        doReturn(xmlParser).whenever(activityInfo).loadXmlMetaData(packageManager, METADATA_KEY)
        whenever(xmlParser.next())
            .thenReturn(XmlPullParser.START_TAG)
            .thenReturn(XmlPullParser.END_DOCUMENT)
        whenever(xmlParser.name).thenReturn("invalid-tag")

        val info =
            AppWidgetManifestParser.parseAppWidgetProviderInfo(
                context,
                providerId,
                activityInfo,
                METADATA_KEY,
            )

        assertThat(info).isNull()
    }

    @Test
    fun parseAppWidgetProviderInfo_nameNotFoundException_returnsNull() {
        doReturn(xmlParser).whenever(activityInfo).loadXmlMetaData(packageManager, METADATA_KEY)
        whenever(xmlParser.next())
            .thenReturn(XmlPullParser.START_TAG)
            .thenReturn(XmlPullParser.END_DOCUMENT)
        whenever(xmlParser.name).thenReturn("appwidget-provider")

        whenever(packageManager.getApplicationInfoAsUser(eq(TEST_PACKAGE), any<Int>(), any<Int>()))
            .thenThrow(PackageManager.NameNotFoundException())

        val info =
            AppWidgetManifestParser.parseAppWidgetProviderInfo(
                context,
                providerId,
                activityInfo,
                METADATA_KEY,
            )

        assertThat(info).isNull()
    }

    @Test
    fun parseAppWidgetProviderInfo_xmlPullParserException_returnsNull() {
        doReturn(xmlParser).whenever(activityInfo).loadXmlMetaData(packageManager, METADATA_KEY)
        doThrow(XmlPullParserException("XML Parse Error")).whenever(xmlParser).next()

        val info =
            AppWidgetManifestParser.parseAppWidgetProviderInfo(
                context,
                providerId,
                activityInfo,
                METADATA_KEY,
            )

        assertThat(info).isNull()
    }

    @Test
    @Suppress("DEPRECATION")
    fun parseAppWidgetProviderInfo_success() {
        doReturn(xmlParser).whenever(activityInfo).loadXmlMetaData(packageManager, METADATA_KEY)
        whenever(xmlParser.next())
            .thenReturn(XmlPullParser.START_TAG)
            .thenReturn(XmlPullParser.END_DOCUMENT)
        whenever(xmlParser.name).thenReturn("appwidget-provider")

        val appInfo = ApplicationInfo()
        whenever(packageManager.getApplicationInfoAsUser(eq(TEST_PACKAGE), any<Int>(), any<Int>()))
            .thenReturn(appInfo)
        whenever(packageManager.getResourcesForApplication(appInfo)).thenReturn(resources)
        whenever(resources.obtainAttributes(any(), eq(R.styleable.AppWidgetProviderInfo)))
            .thenReturn(typedArray)

        val minWidthVal = TypedValue().apply { data = 100 }
        val minHeightVal = TypedValue().apply { data = 200 }
        val minResizeWidthVal = TypedValue().apply { data = 150 }
        val minResizeHeightVal = TypedValue().apply { data = 250 }
        val maxResizeWidthVal = TypedValue().apply { data = 300 }
        val maxResizeHeightVal = TypedValue().apply { data = 400 }

        whenever(typedArray.peekValue(R.styleable.AppWidgetProviderInfo_minWidth))
            .thenReturn(minWidthVal)
        whenever(typedArray.peekValue(R.styleable.AppWidgetProviderInfo_minHeight))
            .thenReturn(minHeightVal)
        whenever(typedArray.peekValue(R.styleable.AppWidgetProviderInfo_minResizeWidth))
            .thenReturn(minResizeWidthVal)
        whenever(typedArray.peekValue(R.styleable.AppWidgetProviderInfo_minResizeHeight))
            .thenReturn(minResizeHeightVal)
        whenever(typedArray.peekValue(R.styleable.AppWidgetProviderInfo_maxResizeWidth))
            .thenReturn(maxResizeWidthVal)
        whenever(typedArray.peekValue(R.styleable.AppWidgetProviderInfo_maxResizeHeight))
            .thenReturn(maxResizeHeightVal)

        whenever(typedArray.getInt(R.styleable.AppWidgetProviderInfo_targetCellWidth, 0))
            .thenReturn(2)
        whenever(typedArray.getInt(R.styleable.AppWidgetProviderInfo_targetCellHeight, 0))
            .thenReturn(3)
        whenever(typedArray.getInt(R.styleable.AppWidgetProviderInfo_updatePeriodMillis, 0))
            .thenReturn(86400000)
        whenever(
                typedArray.getResourceId(
                    eq(R.styleable.AppWidgetProviderInfo_initialLayout),
                    any<Int>(),
                )
            )
            .thenReturn(1234)
        whenever(
                typedArray.getResourceId(
                    eq(R.styleable.AppWidgetProviderInfo_initialKeyguardLayout),
                    any<Int>(),
                )
            )
            .thenReturn(5678)
        whenever(typedArray.getString(R.styleable.AppWidgetProviderInfo_configure))
            .thenReturn("com.example.widget.ConfigureActivity")
        whenever(
                typedArray.getResourceId(
                    eq(R.styleable.AppWidgetProviderInfo_previewImage),
                    any<Int>(),
                )
            )
            .thenReturn(4321)
        whenever(
                typedArray.getResourceId(
                    eq(R.styleable.AppWidgetProviderInfo_previewLayout),
                    any<Int>(),
                )
            )
            .thenReturn(8765)
        whenever(
                typedArray.getResourceId(
                    eq(R.styleable.AppWidgetProviderInfo_autoAdvanceViewId),
                    any<Int>(),
                )
            )
            .thenReturn(1111)
        whenever(typedArray.getInt(eq(R.styleable.AppWidgetProviderInfo_resizeMode), any<Int>()))
            .thenReturn(AppWidgetProviderInfo.RESIZE_BOTH)
        whenever(
                typedArray.getInt(eq(R.styleable.AppWidgetProviderInfo_widgetCategory), any<Int>())
            )
            .thenReturn(
                AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN or
                    AppWidgetProviderInfo.WIDGET_CATEGORY_KEYGUARD
            )
        whenever(
                typedArray.getInt(eq(R.styleable.AppWidgetProviderInfo_widgetFeatures), any<Int>())
            )
            .thenReturn(AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL)
        whenever(
                typedArray.getResourceId(
                    eq(R.styleable.AppWidgetProviderInfo_description),
                    any<Int>(),
                )
            )
            .thenReturn(2222)

        val info =
            AppWidgetManifestParser.parseAppWidgetProviderInfo(
                context,
                providerId,
                activityInfo,
                METADATA_KEY,
            )

        assertThat(info).isNotNull()
        assertThat(info!!.provider).isEqualTo(ComponentName(TEST_PACKAGE, TEST_CLASS))
        assertThat(info.providerInfo).isEqualTo(activityInfo)
        assertThat(info.minWidth).isEqualTo(100)
        assertThat(info.minHeight).isEqualTo(200)
        assertThat(info.minResizeWidth).isEqualTo(150)
        assertThat(info.minResizeHeight).isEqualTo(250)
        assertThat(info.maxResizeWidth).isEqualTo(300)
        assertThat(info.maxResizeHeight).isEqualTo(400)
        assertThat(info.targetCellWidth).isEqualTo(2)
        assertThat(info.targetCellHeight).isEqualTo(3)
        assertThat(info.updatePeriodMillis).isEqualTo(86400000)
        assertThat(info.initialLayout).isEqualTo(1234)
        assertThat(info.initialKeyguardLayout).isEqualTo(5678)
        assertThat(info.configure)
            .isEqualTo(ComponentName(TEST_PACKAGE, "com.example.widget.ConfigureActivity"))
        assertThat(info.label).isEqualTo("My Widget Label")
        assertThat(info.icon).isEqualTo(999)
        assertThat(info.previewImage).isEqualTo(4321)
        assertThat(info.previewLayout).isEqualTo(8765)
        assertThat(info.autoAdvanceViewId).isEqualTo(1111)
        assertThat(info.resizeMode).isEqualTo(AppWidgetProviderInfo.RESIZE_BOTH)
        assertThat(info.widgetCategory)
            .isEqualTo(
                AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN or
                    AppWidgetProviderInfo.WIDGET_CATEGORY_KEYGUARD
            )
        assertThat(info.widgetFeatures)
            .isEqualTo(AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL)
        assertThat(info.descriptionRes).isEqualTo(2222)

        verify(typedArray).recycle()
    }

    @Test
    fun parseAppWidgetProviderInfo_defaultResizeDimensions() {
        doReturn(xmlParser).whenever(activityInfo).loadXmlMetaData(packageManager, METADATA_KEY)
        whenever(xmlParser.next())
            .thenReturn(XmlPullParser.START_TAG)
            .thenReturn(XmlPullParser.END_DOCUMENT)
        whenever(xmlParser.name).thenReturn("appwidget-provider")

        val appInfo = ApplicationInfo()
        whenever(packageManager.getApplicationInfoAsUser(eq(TEST_PACKAGE), any<Int>(), any<Int>()))
            .thenReturn(appInfo)
        whenever(packageManager.getResourcesForApplication(appInfo)).thenReturn(resources)
        whenever(resources.obtainAttributes(any(), eq(R.styleable.AppWidgetProviderInfo)))
            .thenReturn(typedArray)

        val minWidthVal = TypedValue().apply { data = 100 }
        val minHeightVal = TypedValue().apply { data = 200 }

        whenever(typedArray.peekValue(R.styleable.AppWidgetProviderInfo_minWidth))
            .thenReturn(minWidthVal)
        whenever(typedArray.peekValue(R.styleable.AppWidgetProviderInfo_minHeight))
            .thenReturn(minHeightVal)
        whenever(typedArray.peekValue(R.styleable.AppWidgetProviderInfo_minResizeWidth))
            .thenReturn(null)
        whenever(typedArray.peekValue(R.styleable.AppWidgetProviderInfo_minResizeHeight))
            .thenReturn(null)

        val info =
            AppWidgetManifestParser.parseAppWidgetProviderInfo(
                context,
                providerId,
                activityInfo,
                METADATA_KEY,
            )

        assertThat(info).isNotNull()
        assertThat(info!!.minWidth).isEqualTo(100)
        assertThat(info.minHeight).isEqualTo(200)
        assertThat(info.minResizeWidth).isEqualTo(100)
        assertThat(info.minResizeHeight).isEqualTo(200)
    }

    companion object {
        private const val METADATA_KEY = AppWidgetManager.META_DATA_APPWIDGET_PROVIDER
        private const val TEST_PACKAGE = "com.example.widget"
        private const val TEST_CLASS = "com.example.widget.MyProvider"
        private const val TEST_UID = 10042
    }
}
