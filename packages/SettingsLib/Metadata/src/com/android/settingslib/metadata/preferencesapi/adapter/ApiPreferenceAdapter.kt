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
import android.os.Binder
import com.android.settingslib.datastore.ApiContext
import com.android.settingslib.datastore.Permissions
import com.android.settingslib.metadata.IntRangeValuePreference
import com.android.settingslib.metadata.KeyParametersSchema
import com.android.settingslib.metadata.PersistentPreference
import com.android.settingslib.metadata.PreferenceAvailabilityProvider
import com.android.settingslib.metadata.PreferenceRestrictionProvider
import com.android.settingslib.metadata.PreferenceSetWarningProvider
import com.android.settingslib.metadata.ReadWritePermit
import com.android.settingslib.metadata.ValidatedKeyParameters
import com.android.settingslib.metadata.preferencesapi.ApiPreference
import com.android.settingslib.metadata.preferencesapi.GetConfig
import com.android.settingslib.metadata.preferencesapi.PreconditionConfig
import com.android.settingslib.metadata.preferencesapi.PreferencesApiScreen
import com.android.settingslib.metadata.preferencesapi.SetConfig
import com.android.settingslib.metadata.preferencesapi.Stability
import com.android.settingslib.metadata.preferencesapi.ValuePreconditionConfig
import com.android.settingslib.metadata.preferencesapi.WarningConfig
import com.android.settingslib.metadata.preferencesapi.multiusers.ManagementScope
import com.android.settingslib.metadata.preferencesapi.multiusers.PreferenceTarget
import com.android.settingslib.metadata.preferencesapi.preconditions.Allowed
import com.android.settingslib.metadata.preferencesapi.preconditions.Custom
import com.android.settingslib.metadata.preferencesapi.preconditions.EnterpriseRestriction
import com.android.settingslib.metadata.preferencesapi.types.AnyBoolean
import com.android.settingslib.metadata.preferencesapi.types.AnyInt
import com.android.settingslib.metadata.preferencesapi.types.AnyString
import com.android.settingslib.metadata.preferencesapi.types.ApiType
import com.android.settingslib.metadata.preferencesapi.types.IntInRange

/**
 * Adapter to convert a legacy [PersistentPreference] into an [ApiPreference].
 *
 * Use the [create] method to instantiate an API preference based on the information declared in the
 * given legacy preference.
 */
class ApiPreferenceAdapter<InternalType : Any, ExternalType : Any>(
    private val context: Context,
    private val v1Pref: PersistentPreference<ExternalType>,
    private val screen: PreferencesApiScreen?,
    override val type: ApiType<InternalType, ExternalType>
) : ApiPreference<InternalType, ExternalType>(
    flagConfig = null,
    appliesTo = PreferenceTarget.USER(ManagementScope.OWN_USER)
) {
    override val key: String get() = v1Pref.key
    override val purpose: Int get() = v1Pref.purpose
    override val introducedVersion: String get() = v1Pref.introducedVersion
    override val sensitivityLevel: Int get() = v1Pref.sensitivityLevel
    override fun tags(context: Context): Array<String> {
        val tags = v1Pref.tags(context).toMutableList()
        if (!tags.contains(v1Pref.introducedVersion)) {
            tags.add(v1Pref.introducedVersion)
        }

        tags.add("api-first-adapted")
        return tags.toTypedArray()
    }

    override val getScreenParameters: () -> ValidatedKeyParameters? = { screen?.keyParameters }
    override val getParametersSchema: () -> KeyParametersSchema? = { screen?.keyParametersSchema }
    override val getParameters: () -> ValidatedKeyParameters? = { screen?.keyParameters }

    override val screenPermissions = screen?.screenPermissions
    override val screenPreconditions = screen?.screenPreconditions ?: emptyList()
    override val permissions = null // there are no common get/set permissions for Catalyst V1
    override val stability =
        Stability.UNSTABLE // We assume all Catalyst V1 preferences are unstable.

    override val preconditions: List<PreconditionConfig> = buildList {
        if (v1Pref is PreferenceAvailabilityProvider) {
            add(
                PreconditionConfig(
                    description = v1Pref.availabilityDescription,
                    check = {
                        if (v1Pref.isAvailable(this@ApiPreferenceAdapter.context)) {
                            Allowed
                        } else {
                            val stability = v1Pref.getAvailabilityStability()
                            Custom(v1Pref.availabilityDescription, stability)
                        }
                    }
                )
            )
        }

        if (!v1Pref.getEnabledDescription().isNullOrEmpty()) {
            add(
                PreconditionConfig(
                    description = v1Pref.getEnabledDescription() ?: "Enabled check",
                    check = {
                        if (v1Pref.isEnabled(this@ApiPreferenceAdapter.context)) {
                            Allowed
                        } else {
                            val stability = v1Pref.getEnabledStability() ?: Stability.UNSTABLE
                            Custom(v1Pref.getEnabledDescription() ?: "Disabled", stability)
                        }
                    }
                )
            )
        }

        if (v1Pref is PreferenceRestrictionProvider) {
            add(
                PreconditionConfig(
                    description = "Enterprise restriction enabled check",
                    check = {
                        if (v1Pref.isRestricted(this@ApiPreferenceAdapter.context)) {
                            EnterpriseRestriction("Disabled by enterprise restriction")
                        } else {
                            Allowed
                        }
                    }
                )
            )
        }
    }

    override fun getReadPermissions(context: Context): Permissions =
        v1Pref.getReadPermissions(this@ApiPreferenceAdapter.context) ?: Permissions.EMPTY

    override fun getWritePermissions(context: Context): Permissions =
        v1Pref.getWritePermissions(this@ApiPreferenceAdapter.context) ?: Permissions.EMPTY

    override val get: GetConfig<ExternalType> = GetConfig {
        v1Pref
            .storage(this@ApiPreferenceAdapter.context)
            .getValue(v1Pref.storageKey, v1Pref.valueType)
            ?: error("Value missing for key: ${v1Pref.key}")
    }

    override val set: SetConfig<ExternalType>? = buildSetConfig()

    override val valueType: Class<ExternalType> get() = v1Pref.valueType
    override val supportsWrite: Boolean get() = v1Pref.supportsWrite

    private fun buildSetConfig(): SetConfig<ExternalType>? {
        if (!v1Pref.supportsWrite) {
            return null
        }

        val warningProvider = v1Pref as? PreferenceSetWarningProvider
        val warningInfo = warningProvider?.setWarning
        val warningConfig = warningInfo?.let { info ->
            WarningConfig<ExternalType>(
                warning = info.warningMessage,
                preconditions =
                    info.preconditionsDescription?.let { desc ->
                        listOf(PreconditionConfig(description = desc, check = { Allowed }))
                    } ?: emptyList(),
            )
        }

        val valuePreconditions = buildList {
            if (
                v1Pref.getWritePermit(
                    this@ApiPreferenceAdapter.context,
                    Binder.getCallingPid(),
                    Binder.getCallingUid()
                ) == null
            ) {
                add(
                    ValuePreconditionConfig<ExternalType>(
                        description = "Legacy getWritePermit check"
                    ) { value ->
                        val permit =
                            v1Pref.getWritePermit(
                                this@ApiPreferenceAdapter.context,
                                value,
                                Binder.getCallingPid(),
                                Binder.getCallingUid(),
                            )
                        if (permit == ReadWritePermit.ALLOW) {
                            Allowed
                        } else {
                            val description = v1Pref.getEnabledDescription()
                            val reason =
                                if (description.isNullOrEmpty()) "Write disallowed" else description
                            Custom(reason, Stability.UNSTABLE)
                        }
                    }
                )
            }
        }

        return SetConfig(valuePreconditions = valuePreconditions, warning = warningConfig) { value
            ->
            v1Pref
                .storage(this@ApiPreferenceAdapter.context)
                .setValue(v1Pref.storageKey, v1Pref.valueType, value)
        }
    }

    override fun getWritePermit(context: Context, apiContext: ApiContext): Int {
        val basePermit = super.getWritePermit(context, apiContext)
        if (basePermit != ReadWritePermit.ALLOW) {
            return basePermit
        }
        return v1Pref.getWritePermit(context, Binder.getCallingPid(), Binder.getCallingUid())
            ?: ReadWritePermit.ALLOW
    }

    companion object {
        /**
         * Factory method to create a wrapper with type inference.
         */
        @JvmStatic
        @Suppress("UNCHECKED_CAST")
        fun create(
            context: Context,
            v1Pref: PersistentPreference<*>,
            screen: PreferencesApiScreen? = null
        ): ApiPreference<*, *> {
            // adapt only legacy preferences, the API preferences remain the same
            if (v1Pref is ApiPreference<*, *>) {
                return v1Pref
            }

            val apiType = v1Pref.getApiType(context)

            return ApiPreferenceAdapter(
                context,
                v1Pref as PersistentPreference<Any>,
                screen,
                apiType as ApiType<Any, Any>
            )
        }
    }
}

private fun PersistentPreference<*>.getApiType(context: Context): ApiType<*, *> = when {
    this is IntRangeValuePreference -> IntInRange(
        min = getMinValue(context),
        max = getMaxValue(context),
        step = getIncrementStep(context).takeIf { it != 0 } ?: 1
    )

    valueType == Boolean::class.javaObjectType || valueType == Boolean::class.java -> AnyBoolean

    valueType == String::class.java ||
            CharSequence::class.java.isAssignableFrom(valueType) -> AnyString

    valueType == Int::class.javaObjectType || valueType == Int::class.java -> AnyInt

    else -> error("Unsupported value type: $valueType")
}
