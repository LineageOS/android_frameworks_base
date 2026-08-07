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

package com.android.settingslib.graph

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.settingslib.metadata.PreferenceScreenMetadata
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class UtilsTest {

    @Test
    fun getAppFunctionLaunchIntent_basicScreenKey_setsActionPackageAndExtra() {
        val intentUri = getAppFunctionLaunchIntent(screenKey = "test_screen")

        val parsedIntent = Intent.parseUri(intentUri, Intent.URI_INTENT_SCHEME)
        assertThat(parsedIntent.action).isEqualTo(PreferenceScreenMetadata.LAUNCH_SETTINGS_PAGES_ACTION)
        assertThat(parsedIntent.`package`).isEqualTo("com.android.settings")
        assertThat(parsedIntent.getStringExtra(PreferenceScreenMetadata.EXTRA_SCREEN_KEY)).isEqualTo("test_screen")
        assertThat(parsedIntent.hasExtra(PreferenceScreenMetadata.EXTRA_ITEMIZATION)).isFalse()
    }

    @Test
    fun getAppFunctionLaunchIntent_withCustomPackageName_setsPackage() {
        val intentUri = getAppFunctionLaunchIntent(
            screenKey = "test_screen",
            packageName = "com.custom.settings",
        )

        val parsedIntent = Intent.parseUri(intentUri, Intent.URI_INTENT_SCHEME)
        assertThat(parsedIntent.`package`).isEqualTo("com.custom.settings")
    }

    @Test
    fun getAppFunctionLaunchIntent_withStaticParams_setsItemizationExtra() {
        val paramsMap = ParametersMap.ofStatic(mapOf("pkg" to "com.example.app"))

        val intentUri = getAppFunctionLaunchIntent(screenKey = "app_details", parametersMap = paramsMap)

        val parsedIntent = Intent.parseUri(intentUri, Intent.URI_INTENT_SCHEME)
        assertThat(parsedIntent.getStringExtra(PreferenceScreenMetadata.EXTRA_SCREEN_KEY)).isEqualTo("app_details")
        assertThat(parsedIntent.getStringExtra(PreferenceScreenMetadata.EXTRA_ITEMIZATION)).isEqualTo("com.example.app")
    }

    @Test
    fun getAppFunctionLaunchIntent_withIntParam_setsItemizationExtra() {
        val paramsMap = ParametersMap.of(mapOf("subId" to Parameter.ofValue(BasicValue.ofInt(42))))

        val intentUri = getAppFunctionLaunchIntent(screenKey = "mobile_network", parametersMap = paramsMap)

        val parsedIntent = Intent.parseUri(intentUri, Intent.URI_INTENT_SCHEME)
        assertThat(parsedIntent.getStringExtra(PreferenceScreenMetadata.EXTRA_SCREEN_KEY)).isEqualTo("mobile_network")
        assertThat(parsedIntent.getStringExtra(PreferenceScreenMetadata.EXTRA_ITEMIZATION)).isEqualTo("42")
    }

    @Test
    fun getAppFunctionLaunchIntent_withBooleanParam_setsItemizationExtra() {
        val paramsMap = ParametersMap.of(mapOf("enabled" to Parameter.ofValue(BasicValue.ofBoolean(true))))

        val intentUri = getAppFunctionLaunchIntent(screenKey = "wifi_settings", parametersMap = paramsMap)

        val parsedIntent = Intent.parseUri(intentUri, Intent.URI_INTENT_SCHEME)
        assertThat(parsedIntent.getStringExtra(PreferenceScreenMetadata.EXTRA_SCREEN_KEY)).isEqualTo("wifi_settings")
        assertThat(parsedIntent.getStringExtra(PreferenceScreenMetadata.EXTRA_ITEMIZATION)).isEqualTo("true")
    }

    @Test
    fun getAppFunctionLaunchIntent_withDoubleParam_setsItemizationExtra() {
        val paramsMap = ParametersMap.of(mapOf("ratio" to Parameter.ofValue(BasicValue.ofDouble(3.14))))

        val intentUri = getAppFunctionLaunchIntent(screenKey = "display_scaling", parametersMap = paramsMap)

        val parsedIntent = Intent.parseUri(intentUri, Intent.URI_INTENT_SCHEME)
        assertThat(parsedIntent.getStringExtra(PreferenceScreenMetadata.EXTRA_SCREEN_KEY)).isEqualTo("display_scaling")
        assertThat(parsedIntent.getStringExtra(PreferenceScreenMetadata.EXTRA_ITEMIZATION)).isEqualTo("3.14")
    }

    @Test
    fun getAppFunctionLaunchIntent_withLongParam_setsItemizationExtra() {
        val paramsMap = ParametersMap.of(mapOf("timestamp" to Parameter.ofValue(BasicValue.ofLong(1234567890123L))))

        val intentUri = getAppFunctionLaunchIntent(screenKey = "log_details", parametersMap = paramsMap)

        val parsedIntent = Intent.parseUri(intentUri, Intent.URI_INTENT_SCHEME)
        assertThat(parsedIntent.getStringExtra(PreferenceScreenMetadata.EXTRA_SCREEN_KEY)).isEqualTo("log_details")
        assertThat(parsedIntent.getStringExtra(PreferenceScreenMetadata.EXTRA_ITEMIZATION)).isEqualTo("1234567890123")
    }

    @Test
    fun getAppFunctionLaunchIntent_withEmptyParamsMap_noItemizationExtra() {
        val paramsMap = ParametersMap.of(emptyMap())

        val intentUri = getAppFunctionLaunchIntent(screenKey = "general_settings", parametersMap = paramsMap)

        val parsedIntent = Intent.parseUri(intentUri, Intent.URI_INTENT_SCHEME)
        assertThat(parsedIntent.getStringExtra(PreferenceScreenMetadata.EXTRA_SCREEN_KEY)).isEqualTo("general_settings")
        assertThat(parsedIntent.hasExtra(PreferenceScreenMetadata.EXTRA_ITEMIZATION)).isFalse()
    }

    @Test
    fun getAppFunctionLaunchIntent_withUnknownValueType_noItemizationExtra() {
        val paramsMap = ParametersMap.of(mapOf("unknown_param" to Parameter.ofValue(BasicValue.ofUnknown())))

        val intentUri = getAppFunctionLaunchIntent(screenKey = "unknown_screen", parametersMap = paramsMap)

        val parsedIntent = Intent.parseUri(intentUri, Intent.URI_INTENT_SCHEME)
        assertThat(parsedIntent.getStringExtra(PreferenceScreenMetadata.EXTRA_SCREEN_KEY)).isEqualTo("unknown_screen")
        assertThat(parsedIntent.hasExtra(PreferenceScreenMetadata.EXTRA_ITEMIZATION)).isFalse()
    }
}
