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
import android.service.settings.preferences.SettingsPreferenceMetadata
import android.util.Log
import com.android.settingslib.datastore.AllOfPermissions
import com.android.settingslib.datastore.AnyOfPermissions
import com.android.settingslib.datastore.ApiContext
import com.android.settingslib.datastore.KeyValueStore
import com.android.settingslib.datastore.Permissions
import com.android.settingslib.metadata.KeyParametersSchema
import com.android.settingslib.metadata.PersistentPreference
import com.android.settingslib.metadata.PreferenceMetadata
import com.android.settingslib.metadata.PreferenceScreenMetadata
import com.android.settingslib.metadata.isSetAllowed
import com.android.settingslib.metadata.preferencesapi.ApiPreference
import com.android.settingslib.metadata.preferencesapi.PreferencesApiScreen
import com.android.settingslib.metadata.preferencesapi.extractSafety
import com.android.settingslib.metadata.preferencesapi.preconditions.Precondition as MetadataPrecondition
import com.android.settingslib.metadata.preferencesapi.preconditions.ValuePrecondition
import com.android.settingslib.metadata.preferencesapi.types.AnyInt
import com.android.settingslib.metadata.preferencesapi.types.ApiType
import com.android.settingslib.metadata.preferencesapi.types.FiniteOptionsType
import com.android.settingslib.metadata.preferencesapi.types.IntInRange
import com.android.settingslib.metadata.setWarningAsString

/** Converts [PreferenceMetadata] to [PreferenceDefinition] directly. */
suspend fun PreferenceMetadata.toDefinition(
    context: Context,
    screenMetadata: PreferenceScreenMetadata,
    apiContext: ApiContext,
    allTypeSpecs: MutableSet<TypeSpecState>,
    typeSpecGenerator: TypeSpecGenerator,
    screenParamsSchema: ParametersSchemaMap? = null,
    typeSpecsIncluded: Boolean = true
): PreferenceDefinition {
    val readPerms = (this as? PersistentPreference<*>)?.getReadPermissions(context)
    val writePerms = (this as? PersistentPreference<*>)?.getWritePermissions(context)

    val readReq = readPerms?.toRequirement()
    val writeReq = writePerms?.toRequirement()

    val isWritable = when (this) {
        is ApiPreference<*, *> -> set != null && this.isSetAllowed()
        is PersistentPreference<*> -> supportsWrite && this.isSetAllowed()
        else -> false
    }

    val tagsSet = this.tags(context).toSet()

    val resolvedPurpose = if (this.purpose != 0) {
        try {
            context.getString(this.purpose)
        } catch (e: Exception) {
            this.purpose.toString()
        }
    } else {
        ""
    }
    val hasParamsSchema = (this is ApiPreference<*, *> && this.getParametersSchema() != null) || screenParamsSchema != null

    val accessPreconditions = if (this is ApiPreference<*, *>) {
        val list = mutableListOf<PreconditionRelation>()
        this.preconditions.forEach { list.add(it.toPreconditionRelation(context, hasParamsSchema)) }
        list.toSet()
    } else {
        emptySet()
    }

    val getPreconditions = if (this is ApiPreference<*, *>) {
        val list = mutableListOf<PreconditionRelation>()
        this.get.preconditions.forEach { list.add(
            it.toPreconditionRelation(context, hasParamsSchema)
        ) }
        list.toSet()
    } else {
        emptySet()
    }

    val writePreconditions = if (this is ApiPreference<*, *>) {
        val list = mutableListOf<PreconditionRelation>()
        this.set?.preconditions?.forEach { list.add(
            it.toPreconditionRelation(context, hasParamsSchema)
        ) }
        this.set?.valuePreconditions?.forEach { list.add(
            it.toPreconditionRelation(context, hasParamsSchema)
        ) }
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
    val userScope = when (appliesTo) {
        is com.android.settingslib.metadata.preferencesapi.multiusers.PreferenceTarget.DEVICE -> PreferenceDefinition.USER_SCOPE_DEVICE
        is com.android.settingslib.metadata.preferencesapi.multiusers.PreferenceTarget.PROFILE_GROUP -> PreferenceDefinition.USER_SCOPE_PROFILE_GROUP
        is com.android.settingslib.metadata.preferencesapi.multiusers.PreferenceTarget.USER -> PreferenceDefinition.USER_SCOPE_USER
        null -> PreferenceDefinition.USER_SCOPE_UNKNOWN
    }

    val paramsSchema = if (this is ApiPreference<*, *>) {
        this.getParametersSchema()?.toParametersSchema(context, apiContext, allTypeSpecs, typeSpecGenerator, typeSpecsIncluded)
            ?: screenParamsSchema
    } else {
        screenParamsSchema
    }

    if (typeSpecsIncluded && this is ApiPreference<*, *>) {
        try {
            val typeSpecResponse = typeSpecGenerator.generate(this.type, screenParamsSchema)
            allTypeSpecs.add(typeSpecResponse)
        } catch (e: Throwable) {
            Log.e("ModelConverters", "Error generating typeSpec for ${this.key}", e)
        }
    }

    return PreferenceDefinition(
        key = key,
        params = paramsSchema,
        purpose = resolvedPurpose,
        accessPreconditions = accessPreconditions,
        getPreconditions = getPreconditions,
        writePreconditions = writePreconditions,
        type = TypeSpecReference(typeKey),
        isReadOnly = !isWritable,
        sensitivity = sensitivityLevel,
        tags = tagsSet,
        readPermissions = readReq,
        writePermissions = writeReq,
        userScope = userScope,
        setWarning = this.setWarningAsString(context)
    )
}

/**
 * Converts a [PreferenceMetadata] object to a [PreferenceDefinition] using a default [TypeSpecGenerator].
 *
 * @param context The application context.
 * @param screenMetadata The metadata of the screen containing this preference.
 * @param apiContext The context used for API evaluations.
 * @param allTypeSpecs A mutable set where resolved [TypeSpecState]s are collected.
 * @param screenParamsSchema Optional parameters schema map of the containing screen.
 * @return The resolved [PreferenceDefinition].
 */
suspend fun PreferenceMetadata.toDefinition(
    context: Context,
    screenMetadata: PreferenceScreenMetadata,
    apiContext: ApiContext,
    allTypeSpecs: MutableSet<TypeSpecState>,
    screenParamsSchema: ParametersSchemaMap? = null
): PreferenceDefinition = toDefinition(
    context,
    screenMetadata,
    apiContext,
    allTypeSpecs,
    TypeSpecGenerator(context, apiContext),
    screenParamsSchema,
    true
)

/**
 * Converts a [PreferenceMetadata] object to a [PreferenceInstance].
 *
 * @param context The application context.
 * @param screenMetadata The metadata of the screen containing this preference.
 * @param parametersMap Optional map containing parameter values for this instance.
 * @param flags Context flags.
 * @return The created [PreferenceInstance].
 */
fun PreferenceMetadata.toPreferenceInstance(
    context: Context,
    screenMetadata: PreferenceScreenMetadata,
    parametersMap: ParametersMap?,
    flags: Int
): PreferenceInstance {
    return PreferenceInstance(
        parametersMap = parametersMap,
        value = null, // Value is not typically returned in getScreens unless includeDynamicData is true
    )
}

/**
 * Converts [Permissions] into a structured [PermissionRequirement].
 *
 * @return The mapped [PermissionRequirement] or `null` if the permissions are empty.
 */
fun Permissions.toRequirement(): PermissionRequirement? {
    val reqs = mutableListOf<PermissionRequirement>()
    this.forEach { permission ->
        when (permission) {
            is String -> reqs.add(PermissionRequirement.ofPermission(permission))
            is Permissions -> permission.toRequirement()?.let { reqs.add(it) }
        }
    }
    return when (this) {
        is AllOfPermissions -> {
            if (reqs.isEmpty()) {
                null
            } else {
                reqs.reduce { acc, req -> PermissionRequirement.and(acc, req) }
            }
        }

        is AnyOfPermissions -> {
            if (reqs.isEmpty()) {
                null
            } else {
                reqs.reduce { acc, req -> PermissionRequirement.or(acc, req) }
            }
        }
    }
}

/**
 * Reads the current basic value of a [PreferenceMetadata] from its storage.
 *
 * @param context The application context.
 * @param apiContext The API context.
 * @return The [BasicValue] read, or `null` if the preference is not persistent or a read error occurs.
 */
fun PreferenceMetadata.readValue(
    context: Context,
    apiContext: ApiContext
): BasicValue? =
    try {
        if (this is PersistentPreference<*>) {
            val storage = this.getStorage(context, apiContext)
            val key = this.key
            when (this.valueType) {
                Boolean::class.java,
                Boolean::class.javaObjectType -> storage
                    .getBoolean(key)
                    ?.let { BasicValue.ofBoolean(it) }

                CharSequence::class.java,
                CharSequence::class.javaObjectType,
                String::class.java,
                String::class.javaObjectType -> storage
                    .getString(key)
                    ?.let { BasicValue.ofString(it) }

                Int::class.java,
                Int::class.javaObjectType -> storage.getInt(key)?.let { BasicValue.ofInt(it) }

                Float::class.java,
                Float::class.javaObjectType -> storage
                    .getFloat(key)
                    ?.let { BasicValue.ofDouble(it.toDouble()) }

                Double::class.java,
                Double::class.javaObjectType -> storage
                    .getFloat(key)
                    ?.let { BasicValue.ofDouble(it.toDouble()) }

                Long::class.java,
                Long::class.javaObjectType -> storage.getLong(key)?.let { BasicValue.ofLong(it) }

                List::class.java ->
                    getListStringValue(this, storage, key)?.let { BasicValue.ofString(it) }

                else -> {
                    null
                }
            }
        } else {
            null
        }
    } catch (e: Throwable) {
        android.util.Log.e("ModelConverters", "Error reading value for $key", e)
        null
    }

/**
 * Converts an [ApiType] definition to a [TypeSpecState].
 *
 * @param context The application context.
 * @param apiContext The API context.
 * @param screenParamsSchema Optional parameters schema map.
 * @return The generated [TypeSpecState] for this type.
 */
suspend fun ApiType<*, *>.toTypeSpecResponse(
    context: Context,
    apiContext: ApiContext,
    screenParamsSchema: ParametersSchemaMap? = null
): TypeSpecState {
    val typeKey = this.getKey()
    val basicType = when (this.getType()) {
        Int::class.java, Int::class.javaObjectType -> BasicType.INT
        Boolean::class.java, Boolean::class.javaObjectType -> BasicType.BOOLEAN
        String::class.java, String::class.javaObjectType -> BasicType.STRING
        else -> BasicType.STRING
    }

    val describedValues = mutableSetOf<DescribedValue>()

    if (this is FiniteOptionsType<*, *>) {
        val options = this.getCachedOptions(context, apiContext)
        options.forEach { (value, desc) ->
            val extractedVal = extractSafety(value, markup = false)
            val keyStr = extractedVal.toString()
            val valStr = extractSafety(desc).toString()

            val basicVal = when (extractedVal) {
                is Int -> BasicValue.ofInt(extractedVal)
                is Boolean -> BasicValue.ofBoolean(extractedVal)
                is String -> BasicValue.ofString(extractedVal)
                else -> BasicValue.ofString(keyStr)
            }
            describedValues.add(DescribedValue(basicVal, valStr))
        }
    }

    val unit = when (this) {
        is AnyInt -> this.unitOfMeasurement
        is IntInRange -> this.unitOfMeasurement
        else -> this.getParameters()?.values?.get("unit")
    }

    val typeDef = TypeSpecDefinition(
        typeSpecKey = typeKey,
        params = screenParamsSchema,
        type = basicType,
        description = try {
            this.getDescription(context) ?: ""
        } catch (e: Throwable) {
            Log.e("ModelConverters", "Error getting description for typeSpec ${typeKey}", e)
            ""
        },
        finite = this is FiniteOptionsType<*, *> || this is IntInRange,
        preconditions = emptySet(),
        unitOfMeasurement = unit
    )

    val typeInstances = if (describedValues.isNotEmpty()) {
        setOf(TypeSpecInstance(ParametersMap.empty(), describedValues))
    } else {
        emptySet()
    }

    return TypeSpecState(typeDef, typeInstances)
}

/**
 * Converts [KeyParametersSchema] to [ParametersSchemaMap] and populates [allTypeSpecs].
 *
 * @param context The application context.
 * @param apiContext The API context.
 * @param allTypeSpecs A mutable set where resolved [TypeSpecState]s are collected.
 * @param typeSpecGenerator The generator to resolve type specifications.
 * @param typeSpecsIncluded Whether type specifications should be resolved and added to [allTypeSpecs].
 * @return The mapped [ParametersSchemaMap].
 */
suspend fun KeyParametersSchema.toParametersSchema(
    context: Context,
    apiContext: ApiContext,
    allTypeSpecs: MutableSet<TypeSpecState>,
    typeSpecGenerator: TypeSpecGenerator,
    typeSpecsIncluded: Boolean = true
): ParametersSchemaMap {
    val parameters = mutableMapOf<String, ParameterSchema>()
    for ((name, def) in this.schema) {
        val apiType = def.type
        val typeKey = apiType.getKey()
        if (typeSpecsIncluded) {
            val typeSpecResponse = typeSpecGenerator.generate(apiType)
            allTypeSpecs.add(typeSpecResponse)
        }

        val purposeStr = try {
            def.toParameterSchemaMap(context)["purpose"] as? String ?: ""
        } catch (e: Exception) {
            def.purpose.toString()
        }

        parameters[name] = ParameterSchema(
            purpose = purposeStr,
            type = TypeSpecReference(typeKey),
        )
    }
    return ParametersSchemaMap(parameters)
}

/**
 * Converts [KeyParametersSchema] to [ParametersSchemaMap] and populates [allTypeSpecs] using a default [TypeSpecGenerator].
 *
 * @param context The application context.
 * @param apiContext The API context.
 * @param allTypeSpecs A mutable set where resolved [TypeSpecState]s are collected.
 * @return The mapped [ParametersSchemaMap].
 */
suspend fun KeyParametersSchema.toParametersSchema(
    context: Context,
    apiContext: ApiContext,
    allTypeSpecs: MutableSet<TypeSpecState>
): ParametersSchemaMap = toParametersSchema(
    context,
    apiContext,
    allTypeSpecs,
    TypeSpecGenerator(context, apiContext),
    true
)

/**
 * Converts [PreferenceScreenMetadata] to [ScreenDefinition].
 *
 * @param context The application context.
 * @param parametersSchema The parameters schema map for this screen.
 * @param preferenceRefs A set of preference definitions referenced by this screen.
 * @return The mapped [ScreenDefinition].
 */
fun PreferenceScreenMetadata.toScreenDefinition(
    context: Context,
    parametersSchema: ParametersSchemaMap?,
    preferenceRefs: Set<PreferenceDefinitionReference>
): ScreenDefinition {
    val resolvedPurpose = if (this.purpose != 0) {
        try {
            context.getString(this.purpose)
        } catch (e: Exception) {
            this.purpose.toString()
        }
    } else {
        ""
    }

    val permissionsRequirement = (this as? PreferencesApiScreen)?.screenPermissions?.toRequirement()
        ?: PermissionRequirement.ofPermission("android.permission.READ_SYSTEM_PREFERENCES")
    val preconditionsRequirement = (this as? PreferencesApiScreen)?.screenPreconditions
        ?.map { it.toPreconditionRelation(context, parametersSchema != null) }?.toSet() ?: emptySet()

    val frameworkSensitivity = this.sensitivityLevel

    val screenTags = this.tags(context).toSet()

    return ScreenDefinition(
        key = this.key,
        purpose = resolvedPurpose,
        permissions = permissionsRequirement,
        preconditions = preconditionsRequirement,
        elements = preferenceRefs.map { ref ->
            val relationType = if (ref.parametersMap != null) {
                RelationType.ofMatchContainer()
            } else {
                RelationType.ofNotApplicable()
            }
            PreferenceRelation(key = ref.key, relationType = relationType)
        },
        params = parametersSchema,
        sensitivity = frameworkSensitivity,
        tags = screenTags,
    )
}

/**
 * Converts a [MetadataPrecondition] (metadata precondition) to a [PreconditionDefinition].
 *
 * @param context The application context.
 * @param paramsSchema Optional parameters schema map.
 * @return The converted [PreconditionDefinition].
 */
fun MetadataPrecondition.toPrecondition(
    context: Context,
    paramsSchema: ParametersSchemaMap? = null
): PreconditionDefinition {
    val desc = this.getDescription(context)
    val id = this.descriptionRes?.toString() ?: desc
    return PreconditionDefinition(
        preconditionKey = id,
        description = desc,
        params = paramsSchema
    )
}

fun ValuePrecondition<*>.toPrecondition(context: Context, paramsSchema: ParametersSchemaMap? = null): PreconditionDefinition {
    val desc = this.getDescription(context)
    val id = this.descriptionRes?.toString() ?: desc
    return PreconditionDefinition(
        preconditionKey = id,
        description = desc,
        params = paramsSchema
    )
}

/**
 * Converts a [MetadataPrecondition] to a [PreconditionRelation].
 *
 * @param context The application context.
 * @param hasParamsSchema Whether the preference has a parameters schema.
 * @return The converted [PreconditionRelation].
 */
fun MetadataPrecondition.toPreconditionRelation(
    context: Context,
    hasParamsSchema: Boolean = false
): PreconditionRelation {
    val desc = this.getDescription(context)
    val id = this.descriptionRes?.toString() ?: desc
    val relationType = if (hasParamsSchema) RelationType.ofMatchContainer() else RelationType.ofNotApplicable()
    return PreconditionRelation(preconditionKey = id, relationType = relationType)
}

fun ValuePrecondition<*>.toPreconditionRelation(context: Context, hasParamsSchema: Boolean = false): PreconditionRelation {
    val desc = this.getDescription(context)
    val id = this.descriptionRes?.toString() ?: desc
    val relationType = if (hasParamsSchema) RelationType.ofMatchContainer() else RelationType.ofNotApplicable()
    return PreconditionRelation(preconditionKey = id, relationType = relationType)
}

/**
 * Generator that resolves and caches type specifications for [ApiType]s.
 *
 * @property context The application context.
 * @property apiContext The API context.
 */
class TypeSpecGenerator(private val context: Context, private val apiContext: ApiContext) {
    private val cache = mutableMapOf<String, TypeSpecState>()

    /**
     * Resolves a type specification for the given [apiType].
     *
     * Cached results will be returned if available.
     *
     * @param apiType The API type to resolve.
     * @param screenParamsSchema Optional parameters schema map.
     * @return The resolved [TypeSpecState].
     */
    suspend fun generate(
        apiType: ApiType<*, *>,
        screenParamsSchema: ParametersSchemaMap? = null
    ): TypeSpecState {
        val key = apiType.getKey()
        return cache.getOrPut(key) {
            apiType.toTypeSpecResponse(context, apiContext, screenParamsSchema)
        }
    }
}
