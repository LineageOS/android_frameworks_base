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
import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.fragment.app.Fragment
import com.android.settingslib.metadata.preferencesapi.PreferencesApiScreen
import com.android.settingslib.metadata.preferencesapi.category.Category
import com.android.settingslib.metadata.preferencesapi.multiusers.ManagementScope
import com.android.settingslib.metadata.PreferenceMetadata
import com.android.settingslib.metadata.PersistentPreference
import com.android.settingslib.metadata.PreferenceScreenMetadata
import com.android.settingslib.metadata.UI_ONLY_PREFERENCE
import com.android.settingslib.datastore.Permissions
import com.android.settingslib.metadata.KeyParametersSchema
import com.android.settingslib.metadata.ValidatedKeyParameters
import kotlinx.coroutines.runBlocking
import com.android.settingslib.metadata.PreferenceAvailabilityProvider
import com.android.settingslib.metadata.preferencesapi.PreconditionConfig
import com.android.settingslib.metadata.preferencesapi.preconditions.Allowed
import com.android.settingslib.metadata.preferencesapi.preconditions.Custom
import com.android.settingslib.metadata.HighlightMenuKeyProvider
import com.android.settingslib.metadata.PreferenceScreenRegistry
import kotlin.reflect.KClass

/**
 * Abstract Adapter to convert a legacy screen into a [PreferencesApiScreen].
 *
 * Use the [create] method to instantiate an API screen based on the information declared in the
 * given legacy screen.
 */
abstract class PreferencesApiScreenAdapter : PreferencesApiScreen {
    protected val context: Context
    protected val v1Screen: PreferenceScreenMetadata
    private val schema: KeyParametersSchema?
    private val params: ValidatedKeyParameters?

    constructor(
        context: Context,
        v1Screen: PreferenceScreenMetadata,
        category: Category,
        schema: KeyParametersSchema?,
        params: ValidatedKeyParameters?,
        fragment: KClass<out Fragment>
    ) : super(
        key = v1Screen.key,
        topLevelSettingsCategory = category,
        fragment = fragment,
        purpose = v1Screen.purpose,
        alreadyPartiallyMigrated = null,
        canManage = ManagementScope.OWN_USER
    ) {
        this.context = context
        this.v1Screen = v1Screen
        this.schema = schema
        this.params = params
        this.parametersSchema = schema
        screenTags = v1Screen.tags(context).toList()

        initAdapter()
    }

    constructor(
        context: Context,
        v1Screen: PreferenceScreenMetadata,
        category: Category,
        schema: KeyParametersSchema?,
        params: ValidatedKeyParameters?
    ) : super(
        key = v1Screen.key,
        topLevelSettingsCategory = category,
        purpose = v1Screen.purpose,
        alreadyPartiallyMigrated = null,
        canManage = ManagementScope.OWN_USER
    ) {
        this.context = context
        this.v1Screen = v1Screen
        this.schema = schema
        this.params = params
        this.parametersSchema = schema
        screenTags = v1Screen.tags(context).toList()
        intent { ctx -> v1Screen.getLaunchIntent(ctx, null) ?: Intent() }

        initAdapter()
    }

    override val introducedVersion: String
        get() = v1Screen.introducedVersion

    protected fun initAdapter() {
        runBlocking {
            val hierarchy = v1Screen.getPreferenceHierarchy(context, this)
            screenPermissions = Permissions.EMPTY // no screen permissions in V1
            if (v1Screen is PreferenceAvailabilityProvider) {
                screenPreconditions.add(
                    PreconditionConfig(
                        description = v1Screen.availabilityDescription,
                        check = {
                            if (v1Screen.isAvailable(this@PreferencesApiScreenAdapter.context)) {
                                Allowed
                            } else {
                                val stability = v1Screen.getAvailabilityStability()
                                Custom(v1Screen.availabilityDescription, stability)
                            }
                        }
                    )
                )
            }
            hierarchy.forEachRecursivelyAsync { node ->
                val metadata = node.metadata

                // we only care for preferences that can provide an API
                if (metadata is PersistentPreference<*> &&
                    metadata !is PreferenceScreenMetadata &&
                    !metadata.tags(context).contains(UI_ONLY_PREFERENCE)
                ) {
                    val preferenceInstance = ApiPreferenceAdapter.create(
                        context,
                        metadata,
                        this@PreferencesApiScreenAdapter
                    )
                    preferences.add(preferenceInstance)
                    PreferenceScreenRegistry.registerPreferenceToScreenMapping(
                        preferenceInstance.key,
                        this@PreferencesApiScreenAdapter.key
                    )
                }
            }
        }
    }

    override fun isFlagEnabled(context: Context): Boolean = v1Screen.isFlagEnabled(context)

    override fun getLaunchIntent(context: Context, metadata: PreferenceMetadata?): Intent? {
        return v1Screen.getLaunchIntent(context, metadata)
    }

    override fun getLaunchScreenExtra(context: Context) =
        v1Screen.getLaunchScreenExtra(context) ?: Bundle()

    override val sensitivityLevel
        get() = v1Screen.sensitivityLevel

    override val keyParametersSchema: KeyParametersSchema?
        get() = schema ?: v1Screen.keyParametersSchema

    override val keyParameters: ValidatedKeyParameters?
        get() = params ?: v1Screen.keyParameters

    companion object {
        private const val TAG = "ApiScreenAdapter"

        /**
         * Factory method to create the correct wrapper instance based on whether V1 screen has a
         * fragment.
         */
        @JvmStatic
        fun create(
            context: Context,
            v1Screen: PreferenceScreenMetadata,
            schema: KeyParametersSchema? = null,
            params: ValidatedKeyParameters? = null
        ): PreferencesApiScreen {
            // adapt only legacy screens, the API screens remain the same
            if (v1Screen is PreferencesApiScreen) {
                return v1Screen
            }

            val menuKey = (v1Screen as? HighlightMenuKeyProvider)?.highlightMenuKey ?: 0
            val category = resolveCategory(context, menuKey, v1Screen.key)

            // legacy screens did not rely on the Launchpad Activity; if they have a custom launch
            // intent it means the fragment class is not used for deeplink
            val launchIntent = v1Screen.getLaunchIntent(context, null)
            val hasCustomLaunchIntent = launchIntent != null &&
                launchIntent.action != PreferenceScreenMetadata.LAUNCH_SETTINGS_PAGES_ACTION
            val fragmentClass = if (hasCustomLaunchIntent) null else v1Screen.fragmentClass()

            return if (fragmentClass != null) {
                PreferencesApiScreenWithFragmentAdapter(
                    context,
                    v1Screen,
                    category,
                    schema,
                    params,
                    fragmentClass.kotlin
                )
            } else {
                PreferencesApiScreenWithoutFragmentAdapter(
                    context,
                    v1Screen,
                    category,
                    schema,
                    params
                )
            }
        }

        private fun resolveCategory(context: Context, menuKeyRes: Int, screenKey: String): Category {
            if (menuKeyRes == 0) return Category.SYSTEM
            return try {
                val menuKeyStr = context.getString(menuKeyRes)
                Category.entries.firstOrNull { it.value == menuKeyStr } ?: Category.SYSTEM
            } catch (_: Exception) {
                Log.d(TAG, "Error in resolving category for screen with key=$screenKey")
                Category.SYSTEM
            }
        }
    }
}

internal class PreferencesApiScreenWithFragmentAdapter(
    context: Context,
    v1Screen: PreferenceScreenMetadata,
    category: Category,
    schema: KeyParametersSchema?,
    params: ValidatedKeyParameters?,
    fragment: KClass<out Fragment>
) : PreferencesApiScreenAdapter(context, v1Screen, category, schema, params, fragment)

internal class PreferencesApiScreenWithoutFragmentAdapter(
    context: Context,
    v1Screen: PreferenceScreenMetadata,
    category: Category,
    schema: KeyParametersSchema?,
    params: ValidatedKeyParameters?
) : PreferencesApiScreenAdapter(context, v1Screen, category, schema, params)
