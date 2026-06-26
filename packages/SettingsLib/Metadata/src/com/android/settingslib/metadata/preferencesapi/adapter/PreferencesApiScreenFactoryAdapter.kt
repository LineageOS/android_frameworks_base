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

package com.android.settingslib.metadata.preferencesapi.adapter

import android.content.Context
import android.os.Bundle
import com.android.settingslib.metadata.PreferenceScreenMetadataFactory
import com.android.settingslib.metadata.PreferenceScreenMetadataParameterizedFactory
import com.android.settingslib.metadata.PreferenceScreenMetadata
import com.android.settingslib.metadata.KeyParametersSchema
import com.android.settingslib.metadata.ValidatedKeyParameters
import com.android.settingslib.datastore.ApiContext
import com.android.settingslib.metadata.FixedArrayMap
import kotlinx.coroutines.flow.Flow

/**
 * Factory adapter for non-parameterized legacy screens.
 */
class PreferencesApiScreenFactoryAdapter(
    private val v1Factory: PreferenceScreenMetadataFactory
) : PreferenceScreenMetadataFactory {
    override fun create(context: Context): PreferenceScreenMetadata =
        PreferencesApiScreenAdapter.create(context, v1Factory.create(context))
}

/**
 * Factory adapter for parameterized legacy screens.
 */
class PreferencesApiScreenParameterizedFactoryAdapter(
    private val v1Factory: PreferenceScreenMetadataParameterizedFactory
) : PreferenceScreenMetadataParameterizedFactory {

    override val parametersSchema: KeyParametersSchema
        get() = v1Factory.parametersSchema

    override fun create(context: Context): PreferenceScreenMetadata =
        PreferencesApiScreenAdapter.create(context, v1Factory.create(context))

    @Deprecated("This method will be removed once the catalyst framework stops passing the arguments as a bundle. Use createWithKeyParameters instead.")
    override fun create(context: Context, args: Bundle): PreferenceScreenMetadata =
        PreferencesApiScreenAdapter.create(context, v1Factory.create(context, args))

    override fun createWithKeyParameters(
        context: Context,
        keyParameters: ValidatedKeyParameters
    ): PreferenceScreenMetadata = PreferencesApiScreenAdapter.create(
        context,
        v1Factory.createWithKeyParameters(context, keyParameters)
    )

    override fun parameters(context: Context): Flow<Bundle> = v1Factory.parameters(context)

    override fun keyParameters(
        context: Context,
        apiContext: ApiContext
    ): Flow<ValidatedKeyParameters> = v1Factory.keyParameters(context, apiContext)

    override fun acceptEmptyArguments(): Boolean = v1Factory.acceptEmptyArguments()
}

/**
 * Utility to wrap a [FixedArrayMap] of legacy factories into adapter-wrapped factories.
 */
object ApiAdapterUtils {
    @JvmStatic
    fun wrapFactories(
        v1Factories: FixedArrayMap<String, PreferenceScreenMetadataFactory>
    ): FixedArrayMap<String, PreferenceScreenMetadataFactory> {
        return FixedArrayMap(v1Factories.size) { initializer ->
            v1Factories.forEach { key, factory ->
                val wrappedFactory = if (factory is PreferenceScreenMetadataParameterizedFactory) {
                    PreferencesApiScreenParameterizedFactoryAdapter(factory)
                } else {
                    PreferencesApiScreenFactoryAdapter(factory)
                }
                initializer.put(key, wrappedFactory)
            }
        }
    }
}
