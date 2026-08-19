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

package com.android.settingslib.metadata.preferencesapi.preconditions

import com.android.settingslib.metadata.PreferenceScreenRegistry
import com.android.settingslib.metadata.ValidatedKeyParameters
import com.android.settingslib.metadata.preferencesapi.ApiOperationContext
import com.android.settingslib.metadata.preferencesapi.ApiPreference
import com.android.settingslib.metadata.preferencesapi.PreferencesApiScreen
import com.android.settingslib.metadata.preferencesapi.Stability

/**
 * A precondition that evaluates the value of a preference.
 *
 * It is intended that ultimately all preconditions will be implemented as
 * preference preconditions.
 */
interface PreferencePrecondition {
    /**
     * Evaluates the precondition.
     *
     * @param operationContext the operation context
     * @return true if the precondition is satisfied, false otherwise
     */
    suspend fun evaluate(operationContext: ApiOperationContext): Boolean

    /**
     * Returns the stability of the precondition. This matches the stability of
     * the preference that is being evaluated.
     *
     * @param operationContext the operation context
     * @return the stability of the precondition
     */
    suspend fun getStability(operationContext: ApiOperationContext): Stability
}

/**
 * A precondition that evaluates the value of a preference to be equal to a given value.
 *
 * @param key the key of the preference to evaluate
 * @param keyParameters the key parameters of the preference to evaluate
 * @param value the value to compare the preference value to
 */
class IsEqualToPreferencePrecondition(private val key: String, private val keyParameters: ValidatedKeyParameters? = null, val value: Any) : PreferencePrecondition {
    private suspend fun getPreference(operationContext: ApiOperationContext): ApiPreference<*, *>? {
        val screenKey = PreferenceScreenRegistry.getScreenKeyForPreference(operationContext.context, key) ?: return null
        val screen =
            PreferenceScreenRegistry.createScreenInstanceForMetadata(
                context = operationContext.context,
                screenKey = screenKey,
                apiContext = operationContext.apiContext,
            ) as? PreferencesApiScreen ?: return null
        return screen.preferences.find { it.key == key }
    }

    override suspend fun evaluate(operationContext: ApiOperationContext): Boolean {
        val pref = getPreference(operationContext) ?: return false

        val liveValue = pref.storage(operationContext.context, operationContext.apiContext).getValue(key, value.javaClass)
        return liveValue == value
    }

    override suspend fun getStability(operationContext: ApiOperationContext): Stability {
        val pref = getPreference(operationContext) ?: return Stability.UNSTABLE
        return pref.stability
    }
}

/**
 * A reference to a preference value.
 *
 * @param key the key of the preference to evaluate
 * @param keyParameters the key parameters of the preference to evaluate
 */
class PreferenceValueReference(private val key: String, private val keyParameters: ValidatedKeyParameters? = null) {
  fun isEqualTo(value: Any): PreferencePrecondition =
        IsEqualToPreferencePrecondition(key, keyParameters, value)
}

/**
 * The entry point for creating preference value preconditions.
 */
fun preferenceValue(key: String, keyParameters: ValidatedKeyParameters? = null): PreferenceValueReference =
    PreferenceValueReference(key, keyParameters)
