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

import android.content.Context
import com.android.settingslib.datastore.AllOfPermissions
import com.android.settingslib.datastore.AnyOfPermissions
import com.android.settingslib.datastore.Permissions
import com.android.settingslib.metadata.PersistentPreference
import com.android.settingslib.metadata.PreferenceMetadata
import com.android.settingslib.metadata.PreferenceScreenMetadata
import com.android.settingslib.metadata.SensitivityLevel
import com.android.settingslib.metadata.getTrampolinedLaunchIntent
import com.android.settingslib.metadata.preferencesapi.ApiPreference
import com.android.settingslib.metadata.preferencesapi.PreferencesApiScreen
import com.android.settingslib.metadata.KeyParametersSchema
import com.android.settingslib.metadata.preferencesapi.types.ApiType
import com.android.settingslib.metadata.preferencesapi.types.FiniteOptionsType
import com.android.settingslib.datastore.ApiContext
import com.android.settingslib.metadata.preferencesapi.extractSafety
import com.android.settingslib.metadata.preferencesapi.preconditions.Precondition as MetadataPrecondition
import com.android.settingslib.metadata.preferencesapi.preconditions.PreconditionStability
import com.android.settingslib.metadata.preferencesapi.multiusers.ManagementScope as MetadataManagementScope

/**
 * Converts [PreferenceMetadata] to [PreferenceDefinition] directly.
 */
fun PreferenceMetadata.toDefinition(
    context: Context,
    screenMetadata: PreferenceScreenMetadata,
    apiContext: ApiContext
): PreferenceDefinition {
    val readPerms = (this as? PersistentPreference<*>)?.getReadPermissions(context)
    val writePerms = (this as? PersistentPreference<*>)?.getWritePermissions(context)

    val readReq = readPerms?.toRequirement()
    val writeReq = writePerms?.toRequirement()

    val permissionsRequirement = if (readReq != null && writeReq != null) {
        PermissionRequirement.and(readReq, writeReq)
    } else {
        readReq ?: writeReq
        ?: PermissionRequirement.permission("android.permission.READ_SYSTEM_PREFERENCES")
    }

    val isWritable = when (this) {
        is ApiPreference<*, *> -> set != null
        is PersistentPreference<*> -> supportsWrite
        else -> false
    }

    val readPermit = (this as? PersistentPreference<*>)?.evalReadPermit(context, apiContext, 0, 0)
    val writePermit = (this as? PersistentPreference<*>)?.evalWritePermit(context, apiContext, 0, 0)

    val tagsSet = this.tags(context).toSet()

    val resolvedPurpose = if (this.purpose != 0) {
        try {
            context.getString(this.purpose)
        } catch (e: Exception) {
            this.purpose.toString()
        }
    } else ""
    val preconditions = if (this is ApiPreference<*, *>) {
        val list = mutableListOf<PreconditionRelation>()
        this.preconditions.forEach { list.add(it.toPreconditionRelation(context)) }
        this.get.preconditions.forEach { list.add(it.toPreconditionRelation(context)) }
        list.toSet()
    } else {
        emptySet()
    }

    val setPreconditions = if (this is ApiPreference<*, *>) {
        val list = mutableListOf<PreconditionRelation>()
        this.set?.preconditions?.forEach { list.add(it.toPreconditionRelation(context)) }
        list.toSet()
    } else {
        emptySet()
    }
    val typeKey = if (this is ApiPreference<*, *>) {
        this.type.getKey()
    } else {
        this.key
    }

    val appliesTo = (this as? ApiPreference<*, *>)?.appliesTo
    val preferenceTarget = when (appliesTo) {
        is com.android.settingslib.metadata.preferencesapi.multiusers.PreferenceTarget.DEVICE -> PreferenceTarget.DEVICE
        is com.android.settingslib.metadata.preferencesapi.multiusers.PreferenceTarget.PROFILE_GROUP -> PreferenceTarget.PROFILE_GROUP
        is com.android.settingslib.metadata.preferencesapi.multiusers.PreferenceTarget.USER -> PreferenceTarget.USER
        null -> null
    }
    val preferenceManagementScope = when (appliesTo) {
        is com.android.settingslib.metadata.preferencesapi.multiusers.PreferenceTarget.USER -> appliesTo.canManage.toGraph()
        else -> null
    }

    return PreferenceDefinition(
        key = key,
        purpose = resolvedPurpose,
        permissions = permissionsRequirement,
        preferenceTarget = preferenceTarget,
        preferenceManagementScope = preferenceManagementScope,
        preconditions = preconditions,
        setPreconditions = setPreconditions,
        type = TypeSpecReference(typeKey),
        isWritable = isWritable,
        sensitivity = sensitivityLevel.toSensitivity(),
        tags = tagsSet,
        readPermit = readPermit,
        writePermit = writePermit,
        readPermissions = readReq,
        writePermissions = writeReq,
    )
}

/**
 * Converts [PreferenceMetadata] to [Preference] directly.
 */
fun PreferenceMetadata.toPreference(
    context: Context,
    screenMetadata: PreferenceScreenMetadata,
    parameters: Parameters?,
    flags: Int
): Preference {
    return Preference(
        params = parameters,
        value = null, // Value is not typically returned in getScreens unless includeDynamicData is true
        intent = screenMetadata.getTrampolinedLaunchIntent(this)
    )
}

/**
 * Converts [Permissions] to [PermissionRequirement].
 */
fun Permissions.toRequirement(): PermissionRequirement? {
    val reqs = mutableListOf<PermissionRequirement>()
    this.forEach { permission ->
        when (permission) {
            is String -> reqs.add(PermissionRequirement.permission(permission))
            is Permissions -> permission.toRequirement()?.let { reqs.add(it) }
        }
    }
    return when (this) {
        is AllOfPermissions -> {
            if (reqs.isEmpty()) null
            else reqs.reduce { acc, req -> PermissionRequirement.and(acc, req) }
        }

        is AnyOfPermissions -> {
            if (reqs.isEmpty()) null
            else reqs.reduce { acc, req -> PermissionRequirement.or(acc, req) }
        }
    }
}

/**
 * Reads the current value of a [PreferenceMetadata].
 */
fun PreferenceMetadata.readValue(
    context: Context,
    apiContext: ApiContext
): PreferenceValue? =
    try {
        if (this is PersistentPreference<*>) {
            val storage = this.getStorage(context, apiContext)
            val key = this.key
            when (this.valueType) {
                Boolean::class.java,
                Boolean::class.javaObjectType -> storage
                    .getBoolean(key)
                    ?.let { PreferenceValue.Boolean(it) }

                CharSequence::class.java,
                CharSequence::class.javaObjectType,
                String::class.java,
                String::class.javaObjectType -> storage
                    .getString(key)
                    ?.let { PreferenceValue.String(it) }

                Int::class.java,
                Int::class.javaObjectType -> storage.getInt(key)?.let { PreferenceValue.Int(it) }

                else -> null
            }
        } else {
            null
        }
    } catch (e: Throwable) {
        android.util.Log.e("ModelConverters", "Error reading value for $key", e)
        null
    }

/**
 * Converts [ApiType] to [TypeSpecDefinitionResponse].
 */
suspend fun ApiType<*, *>.toTypeSpecResponse(
    context: Context,
    apiContext: ApiContext
): TypeSpecDefinitionResponse {
    val typeKey = this.getKey()
    val basicType = when (this.getType()) {
        Int::class.java, Int::class.javaObjectType -> BasicType.INT
        Boolean::class.java, Boolean::class.javaObjectType -> BasicType.BOOLEAN
        String::class.java, String::class.javaObjectType -> BasicType.STRING
        else -> BasicType.STRING
    }

    val typeDef = TypeSpecDefinition(
        key = typeKey,
        type = basicType,
        description = this.getDescription(context) ?: "",
        finite = this is FiniteOptionsType<*, *>,
        preconditions = emptySet(),
    )

    val values = mutableSetOf<PreferenceValue>()
    val staticParams = mutableMapOf<String, String>()

    if (this is FiniteOptionsType<*, *>) {
        val options = this.getCachedOptions(context, apiContext)
        options.forEach { (value, desc) ->
            val extractedVal = extractSafety(value, markup = false)
            val keyStr = extractedVal.toString()
            val valStr = extractSafety(desc, markup = false).toString()
            staticParams[keyStr] = valStr

            values.add(
                when (extractedVal) {
                    is Int -> PreferenceValue.Int(extractedVal)
                    is Boolean -> PreferenceValue.Boolean(extractedVal)
                    is String -> PreferenceValue.String(extractedVal)
                    else -> PreferenceValue.String(keyStr)
                }
            )
        }
    }

    val typeParams =
        if (staticParams.isNotEmpty()) Parameters(typeKey, staticParams) else Parameters(typeKey)
    val typeInstances =
        if (values.isNotEmpty()) setOf(TypeSpec(params = typeParams, values = values)) else null

    return TypeSpecDefinitionResponse(typeDef, typeInstances)
}

/**
 * Converts [KeyParametersSchema] to [ParametersSchema] and populates [allTypeSpecs].
 */
suspend fun KeyParametersSchema.toParametersSchema(
    context: Context,
    apiContext: ApiContext,
    allTypeSpecs: MutableSet<TypeSpecDefinitionResponse>
): ParametersSchema {
    val parameters = mutableMapOf<String, ParameterSchema>()
    for ((name, def) in this.schema) {
        val apiType = def.type
        val typeKey = apiType.getKey()
        val typeSpecResponse = apiType.toTypeSpecResponse(context, apiContext)
        allTypeSpecs.add(typeSpecResponse)

        parameters[name] = ParameterSchema(
            purpose = if (def.purpose != 0) {
                try {
                    context.getString(def.purpose)
                } catch (e: Exception) {
                    def.purpose.toString()
                }
            } else "",
            type = TypeSpecReference(typeKey),
        )
    }
    return ParametersSchema(parameters)
}

/**
 * Converts [PreferenceScreenMetadata] to [ScreenDefinition].
 */
fun PreferenceScreenMetadata.toScreenDefinition(
    context: Context,
    parametersSchema: ParametersSchema?,
    preferenceRefs: Set<PreferenceDefinitionReference>
): ScreenDefinition {
    val resolvedPurpose = if (this.purpose != 0) {
        try {
            context.getString(this.purpose)
        } catch (e: Exception) {
            this.purpose.toString()
        }
    } else ""

    val permissionsRequirement = (this as? PreferencesApiScreen)?.screenPermissions?.toRequirement()
        ?: PermissionRequirement.permission("android.permission.READ_SYSTEM_PREFERENCES")
    val preconditionsRequirement = (this as? PreferencesApiScreen)?.screenPreconditions
        ?.map { it.toPreconditionRelation(context) }?.toSet() ?: emptySet()

    val launchIntent = this.getTrampolinedLaunchIntent(null)
    val managementScope = (this as? PreferencesApiScreen)?.canManage?.toGraph()

    return ScreenDefinition(
        key = this.key,
        purpose = resolvedPurpose,
        permissions = permissionsRequirement,
        managementScope = managementScope,
        preconditions = preconditionsRequirement,
        elements = preferenceRefs.map { ref ->
            PreferenceRelation(key = ref.key, relationType = MatchParent())
        },
        parameters = parametersSchema,
        intent = launchIntent,
    )
}

/**
 * Converts [PreconditionsConfig] to [Precondition].
 */
fun MetadataPrecondition.toPrecondition(context: Context): Precondition {
    val desc = this.getDescription(context)
    val id = this.descriptionRes?.toString() ?: desc
    return Precondition(
        id = id,
        description = desc,
        preconditionStability = PreconditionStability.UNSTABLE
    )
}

fun MetadataPrecondition.toPreconditionRelation(context: Context): PreconditionRelation {
    val desc = this.getDescription(context)
    val id = this.descriptionRes?.toString() ?: desc
    return PreconditionRelation(key = id, relationType = MatchParent())
}

fun MetadataManagementScope.toGraph(): ManagementScope {
    return when (this) {
        MetadataManagementScope.OWN_USER -> ManagementScope.OWN_USER
        MetadataManagementScope.PROFILE_GROUP -> ManagementScope.PROFILE_GROUP
    }
}

