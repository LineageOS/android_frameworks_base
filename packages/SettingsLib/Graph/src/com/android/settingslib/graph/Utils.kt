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
import com.android.settingslib.metadata.PreferenceScreenMetadata

/**
 * Returns an intent URI string used by AppFunction to launch a settings screen through
 * SettingsLaunchpadActivity.
 *
 * @param screenKey The unique identifier for the target screen.
 * @param parametersMap The [ParametersMap] defining parameter values of the target screen.
 * @param packageName The package name of the application handling the intent.
 * @return An intent URI string in [Intent.URI_INTENT_SCHEME] format.
 */
fun getAppFunctionLaunchIntent(
    screenKey: String,
    parametersMap: ParametersMap? = null,
    packageName: String = "com.android.settings",
): String {
    return Intent(PreferenceScreenMetadata.LAUNCH_SETTINGS_PAGES_ACTION).apply {
        setPackage(packageName)
        putExtra(PreferenceScreenMetadata.EXTRA_SCREEN_KEY, screenKey)

        val itemizationValue = parametersMap?.let { extractItemizationValue(it) }
        if (!itemizationValue.isNullOrEmpty()) {
            putExtra(PreferenceScreenMetadata.EXTRA_ITEMIZATION, itemizationValue)
        }
    }.toUri(Intent.URI_INTENT_SCHEME)
}

/**
 * Helper to extract the itemization string value from a [ParametersMap].
 */
private fun extractItemizationValue(parametersMap: ParametersMap): String? =
    parametersMap.params?.values?.firstOrNull()?.value?.let { extractRawString(it) }

/**
 * Helper to extract string representation from [BasicValue].
 */
private fun extractRawString(value: BasicValue): String? {
    return when (value) {
        is BasicValue.StringValue -> value.value
        is BasicValue.IntValue -> value.value.toString()
        is BasicValue.BooleanValue -> value.value.toString()
        is BasicValue.DoubleValue -> value.value.toString()
        is BasicValue.LongValue -> value.value.toString()
        is BasicValue.UnknownValue -> null
    }
}
