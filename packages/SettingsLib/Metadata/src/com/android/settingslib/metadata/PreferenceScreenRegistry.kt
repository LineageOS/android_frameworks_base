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

package com.android.settingslib.metadata

import android.content.Context
import android.os.Bundle
import androidx.annotation.VisibleForTesting
import android.util.Log
import com.android.settingslib.datastore.KeyValueStore
import com.android.settingslib.datastore.ApiContext
import com.android.settingslib.metadata.preferencesapi.PreferencesApiScreen
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/** Generator of [ApiContext] */
typealias ApiContextGenerator = (Context) -> ApiContext

/** Registry of all available preference screens in the app. */
object PreferenceScreenRegistry {
    private const val TAG = "ScreenRegistry"

    /** Provider of key-value store. */
    private lateinit var keyValueStoreProvider: KeyValueStoreProvider

    /** The default permit for external application to read preference values. */
    var defaultReadPermit: @ReadWritePermit Int = ReadWritePermit.ALLOW

    /** The default permit for external application to write preference values. */
    var defaultWritePermit: @ReadWritePermit Int = ReadWritePermit.DISALLOW

    /**
     * Factories of all available API-first [PreferenceScreenMetadata]s.
     *
     * The map key is preference screen key.
     */
    var apiPreferenceScreenFactories = FixedArrayMap<String, PreferenceScreenMetadataFactory>()

    /**
     * Factories of all available UI [PreferenceScreenMetadata]s.
     *
     * The map key is preference screen key.
     */
    var uiPreferenceScreenFactories = FixedArrayMap<String, PreferenceScreenMetadataFactory>()

    /** Generator to instantiate [ApiContext] for the application context. */
    lateinit var apiContextGenerator: ApiContextGenerator

    /** Metrics logger for preference actions triggered by user interaction. */
    var preferenceUiActionMetricsLogger: PreferenceUiActionMetricsLogger? = null


    /** Sets the [KeyValueStoreProvider]. */
    fun setKeyValueStoreProvider(keyValueStoreProvider: KeyValueStoreProvider) {
        this.keyValueStoreProvider = keyValueStoreProvider
    }

    /**
     * Returns the key-value store for given preference.
     *
     * Must call [setKeyValueStoreProvider] before invoking this method, otherwise
     * [NullPointerException] is raised.
     */
    fun getKeyValueStore(context: Context, preference: PreferenceMetadata): KeyValueStore? =
        keyValueStoreProvider.getKeyValueStore(context, preference)

    /**
     * True if the screen requires parameters to be constructed.
     */
    fun isParameterized(context: Context, screenKey: String): Boolean {
        val factory = apiPreferenceScreenFactories[screenKey] ?: return false
        return factory is PreferenceScreenMetadataParameterizedFactory
    }

    /**
     * Returns a flow of parameters for the screen.
     *
     * If the screen is unparameterized, or there are no valid parameters, an empty flow is
     * returned.
     */
    fun getParameters(context: Context, screenKey: String): Flow<Bundle> {
        return (apiPreferenceScreenFactories[screenKey] as? PreferenceScreenMetadataParameterizedFactory)?.parameters(context) ?: emptyFlow()
    }

    fun getKeyParameters(
         context: Context,
         apiContext: ApiContext,
         screenKey: String
    ): Flow<ValidatedKeyParameters> = when (val factory = apiPreferenceScreenFactories[screenKey]) {
         is PreferenceScreenMetadataParameterizedFactory -> factory.keyParameters(context, apiContext)
         else -> emptyFlow()
    }

    fun getScreenParametersSchema(screenKey: String): KeyParametersSchema? =
        (apiPreferenceScreenFactories[screenKey] as? PreferenceScreenMetadataParameterizedFactory)?.parametersSchema

    fun getScreenParametersSchemaForUi(screenKey: String): KeyParametersSchema? =
        (uiPreferenceScreenFactories[screenKey] as? PreferenceScreenMetadataParameterizedFactory)?.parametersSchema

    /** Creates [PreferenceScreenMetadata] of particular screen. */
    fun create(context: Context, screenCoordinate: PreferenceScreenCoordinate) =
        if (CatalystFlagProviderFactory.catalystUseKeyParameters()) {
            val validatedKeyParameters = screenCoordinate.keyParameters?.let {
                getScreenParametersSchema(screenCoordinate.screenKey)?.prepare(it)
            }
            createWithKeyParameters(context, screenCoordinate.screenKey, validatedKeyParameters)
        } else {
            create(context, screenCoordinate.screenKey, screenCoordinate.args)
        }

    /** Creates [PreferenceScreenMetadata] of particular screen key with given arguments. */
    @Deprecated("This method will be removed once the catalyst framework stops passing the arguments as a bundle. Use createWithKeyParameters instead.")
    fun create(context: Context, screenKey: String?, args: Bundle?): PreferenceScreenMetadata? {
        if (screenKey == null) return null
        val factory = apiPreferenceScreenFactories[screenKey] ?: return null
        val appContext = context.applicationContext
        if (factory is PreferenceScreenMetadataParameterizedFactory) {
            if (args != null) return factory.create(appContext, args)
            if (factory.acceptEmptyArguments()) return factory.create(appContext)
            Log.e(TAG, "screen $screenKey is parameterized but args is not provided")
            return null
        } else {
            if (args == null) return factory.create(appContext)
            Log.e(TAG, "screen $screenKey is not parameterized but args is provided")
            return null
        }
    }

    fun createWithKeyParameters(context: Context, screenKey: String?, keyParameters: ValidatedKeyParameters?): PreferenceScreenMetadata? {
        if (screenKey == null) return null
        val factory = apiPreferenceScreenFactories[screenKey] ?: return null
        val appContext = context.applicationContext
        if (factory is PreferenceScreenMetadataParameterizedFactory) {
            if (keyParameters != null) return factory.createWithKeyParameters(appContext, keyParameters)
            if (factory.acceptEmptyArguments()) return factory.create(appContext)
            Log.e(TAG, "screen $screenKey is parameterized but keyParameters is not provided")
            return null
        } else {
            if (keyParameters == null) return factory.create(appContext)
            Log.e(TAG, "screen $screenKey is not parameterized but keyParameters is provided")
            return null
        }
    }

    @Deprecated("This method will be removed once the catalyst framework stops passing the arguments as a bundle. Use createForUiWithKeyParameters instead.")
    fun createForUi(context: Context, screenKey: String?, args: Bundle?): PreferenceScreenMetadata? {
        if (screenKey == null) return null
        val factory = uiPreferenceScreenFactories[screenKey] ?: return null
        val appContext = context.applicationContext
        if (factory is PreferenceScreenMetadataParameterizedFactory) {
            if (args != null) return factory.create(appContext, args)
            if (factory.acceptEmptyArguments()) return factory.create(appContext)
            Log.e(TAG, "screen $screenKey is parameterized but args is not provided")
            return null
        } else {
            if (args == null) return factory.create(appContext)
            Log.e(TAG, "screen $screenKey is not parameterized but args is provided")
            return null
        }
    }

    fun createForUiWithKeyParameters(context: Context, screenKey: String?, keyParameters: ValidatedKeyParameters?): PreferenceScreenMetadata? {
        if (screenKey == null) return null
        val factory = uiPreferenceScreenFactories[screenKey] ?: return null
        val appContext = context.applicationContext
        if (factory is PreferenceScreenMetadataParameterizedFactory) {
            if (keyParameters != null) return factory.createWithKeyParameters(appContext, keyParameters)
            if (factory.acceptEmptyArguments()) return factory.create(appContext)
            Log.e(TAG, "screen $screenKey is parameterized but keyParameters is not provided")
            return null
        } else {
            if (keyParameters == null) return factory.create(appContext)
            Log.e(TAG, "screen $screenKey is not parameterized but keyParameters is provided")
            return null
        }
    }

    /**
     * Create an instance of a specific screen based on key, regardless of parameterization.
     * This method is used solely for getting the metadata of a screen.
     */
    suspend fun createScreenInstanceForMetadata(
        context: Context,
        screenKey: String?,
        apiContext: ApiContext
    ): PreferenceScreenMetadata? =
        screenKey
            ?.let {apiPreferenceScreenFactories[it]}
            ?.let {
                createScreenInstanceForMetadata(
                    context,
                    it,
                    apiContext
                )
            }

    /**
     * Create an instance of a specific screen based on key, regardless of parameterization.
     * This method is used solely for getting the metadata of a screen.
     */
    suspend fun createScreenInstanceForMetadata(context: Context, factory: PreferenceScreenMetadataFactory, apiContext: ApiContext): PreferenceScreenMetadata? =
        when (factory) {
            !is PreferenceScreenMetadataParameterizedFactory -> factory.create(context)
            else -> {
                if (CatalystFlagProviderFactory.catalystUseKeyParameters()) {
                    factory.keyParameters(context, apiContext).firstOrNull()?.let {
                        factory.createWithKeyParameters(context, it)
                    }
                } else {
                    factory.parameters(context).firstOrNull() ?.let {
                        factory.create(context, it)
                    }
                }
            }
        }

    private val preferenceToScreenMap = ConcurrentHashMap<String, String>()
    private val isEagerInitDone = AtomicBoolean(false)
    private val mutex = Mutex()

    var isEagerInitEnabled: Boolean = true

    /** Registers a [PreferenceScreenMetadata] to the registry and maps its preferences. */
    fun registerScreen(screen: PreferenceScreenMetadata) {
        val singleFactory =
            FixedArrayMap<String, PreferenceScreenMetadataFactory>(1) { initializer ->
                initializer.put(screen.key, PreferenceScreenMetadataFactory { screen })
            }
        apiPreferenceScreenFactories = apiPreferenceScreenFactories.merge(singleFactory)
        if (screen is PreferencesApiScreen) {
            screen.preferences.forEach { pref ->
                registerPreferenceToScreenMapping(pref.key, screen.key)
            }
        }
    }

    /** Registers a mapping between preference key and screen key. */
    @JvmStatic
    fun registerPreferenceToScreenMapping(preferenceKey: String, screenKey: String) {
        preferenceToScreenMap[preferenceKey] = screenKey
    }

    /**
     * Returns the full preference-to-screen mapping, ensuring eager initialization is completed.
     */
    suspend fun getPreferenceToScreenMap(context: Context): Map<String, String> {
        mutex.withLock {
            if (!isEagerInitDone.getAndSet(true)) {
                eagerInitialize(context)
            }
            return preferenceToScreenMap
        }
    }

    /**
     * Returns the screen key for the given preference key.
     * If the mapping is not found, it triggers eager initialization of all screens.
     */
    suspend fun getScreenKeyForPreference(context: Context, preferenceKey: String): String? {
        preferenceToScreenMap[preferenceKey]?.let { return it }

        if (!isEagerInitEnabled) {
            throw IllegalStateException(
                "In tests using ApiTester, eager initialization of screens is disabled. Please provide the screen as an additionalScreen to ApiTester."
            )
        }

        // Synchronize the eager initialization process to prevent race conditions.
        mutex.withLock {
            // Check again inside the synchronized block in case another thread
            // completed the initialization while this thread was waiting for the lock.
            preferenceToScreenMap[preferenceKey]?.let { return it }
            if (!isEagerInitDone.getAndSet(true)) {
                eagerInitialize(context)
            }
            // After eager initialization is complete, try reading from the map again.
            return preferenceToScreenMap[preferenceKey]
        }
    }

    private suspend fun eagerInitialize(context: Context) {
        val apiContext = apiContextGenerator(context)
        apiPreferenceScreenFactories.forEachAsync { screenKey, factory ->
            try {
                // Trigger screen creation to run its DSL and register preferences
                createScreenInstanceForMetadata(context, factory, apiContext)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to eagerly create screen $screenKey for mapping", e)
            }
        }
    }

    @VisibleForTesting
    fun clearForTesting() {
        preferenceToScreenMap.clear()
        isEagerInitDone.set(false)
        isEagerInitEnabled = true
    }
}

/** Provider of [KeyValueStore]. */
fun interface KeyValueStoreProvider {

    /**
     * Returns the key-value store for given preference.
     *
     * Here are some use cases:
     * - provide the default storage for all preferences
     * - determine the storage per preference keys or the interfaces implemented by the preference
     */
    fun getKeyValueStore(context: Context, preference: PreferenceMetadata): KeyValueStore?
}
