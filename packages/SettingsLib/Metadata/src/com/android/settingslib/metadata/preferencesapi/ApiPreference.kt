/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.settingslib.metadata.preferencesapi

import android.content.Context
import android.os.Process
import android.os.UserHandle
import android.provider.Settings
import android.util.Log
import androidx.annotation.StringRes
import com.android.settingslib.datastore.ApiContext
import com.android.settingslib.datastore.KeyValueStore
import com.android.settingslib.datastore.NoOpKeyedObservable
import com.android.settingslib.datastore.Permissions
import com.android.settingslib.datastore.and
import com.android.settingslib.datastore.or
import com.android.settingslib.metadata.KeyParametersSchema
import com.android.settingslib.metadata.PersistentPreference
import com.android.settingslib.metadata.ReadWritePermit
import com.android.settingslib.metadata.SensitivityLevel
import com.android.settingslib.metadata.ValidatedKeyParameters
import com.android.settingslib.metadata.preferencesapi.Utils.getExceptionMessageMultipleDefines
import com.android.settingslib.metadata.preferencesapi.Utils.getExceptionMessageWrongOrder
import com.android.settingslib.metadata.preferencesapi.multiusers.PreferenceTarget
import com.android.settingslib.metadata.preferencesapi.preconditions.Allowed
import com.android.settingslib.metadata.preferencesapi.preconditions.ApiPreconditions
import com.android.settingslib.metadata.preferencesapi.preconditions.Disallowed
import com.android.settingslib.metadata.preferencesapi.preconditions.Precondition
import com.android.settingslib.metadata.preferencesapi.preconditions.ValuePrecondition
import com.android.settingslib.metadata.preferencesapi.types.ApiType
import com.android.settingslib.utils.applications.AppUtils
import kotlinx.coroutines.runBlocking

/**
 * The context for an API-first operation, providing access to the application [Context] and any
 * necessary environmental information for executing preference operations, ensuring that each
 * operation has a consistent and secure context to run in.
 *
 * @property context The application context, used for accessing system services and resources.
 * @property apiContext A wrapper for accessing system services
 * @property userId The user id of the user to which the preference belongs.
 * @property userHandle The user handle of the user to which the preference belongs.
 * @property parameters A map of validated key-value pairs that can be used to parameterize the
 *   behavior of the preference. These parameters are derived from the preference screen's
 *   configuration and are guaranteed to be valid.
 */
class ApiOperationContext(
    @Deprecated("All context usages will be replaced with ApiContext") val context: Context,
    val apiContext: ApiContext,
    val userId: Int = Process.myUserHandle().hashCode(),
    val userHandle: UserHandle = Process.myUserHandle(),
    val parameters: ValidatedKeyParameters,
)

/**
 * The context for a flag check, providing access to the application [Context].
 *
 * @property context The application context, used for accessing system services and resources.
 */
class FlagContext(val context: Context)

/** Configuration of the [ApiPreference] flag. */
class FlagConfig(val check: FlagContext.() -> Boolean)

/** Configuration of the [ApiPreference] precondition. */
class PreconditionConfig
private constructor(
    @StringRes override val descriptionRes: Int?,
    val description: String?,
    val check: suspend ApiOperationContext.() -> ApiPreconditions,
) : Precondition {
    init {
        if (descriptionRes == null && description == null) {
            throw ApiDslValidationException(
                "A description (either string or resource) must be provided for preconditions."
            )
        }
    }

    constructor(
        @StringRes description: Int,
        check: suspend ApiOperationContext.() -> ApiPreconditions,
    ) : this(descriptionRes = description, description = null, check = check)

    constructor(
        description: String,
        check: suspend ApiOperationContext.() -> ApiPreconditions,
    ) : this(descriptionRes = null, description = description, check = check)

    override fun getDescription(context: Context): String =
        resolveString(context, descriptionRes, description)

    override suspend fun evaluate(apiContext: ApiOperationContext): ApiPreconditions =
        apiContext.check()
}

/** Configuration of the [ApiPreference] get. */
class GetConfig<V : Any>(
    val permissions: Permissions? = null,
    val preconditions: List<Precondition> = emptyList(),
    val execute: suspend ApiOperationContext.() -> V,
)

/** Configuration of the [ApiPreference] value precondition. */
class ValuePreconditionConfig<V : Any>
private constructor(
    @StringRes override val descriptionRes: Int?,
    val description: String?,
    val check: suspend (ApiOperationContext.(V) -> ApiPreconditions),
) : ValuePrecondition<V> {
    init {
        if (descriptionRes == null && description == null) {
            throw ApiDslValidationException(
                "A description (either string or resource) must be provided for value preconditions."
            )
        }
    }

    constructor(
        @StringRes description: Int,
        check: suspend (ApiOperationContext.(V) -> ApiPreconditions),
    ) : this(descriptionRes = description, description = null, check = check)

    constructor(
        description: String,
        check: suspend (ApiOperationContext.(V) -> ApiPreconditions),
    ) : this(descriptionRes = null, description = description, check = check)

    override fun getDescription(context: Context): String =
        resolveString(context, descriptionRes, description)

    override suspend fun evaluate(apiContext: ApiOperationContext, value: V): ApiPreconditions =
        apiContext.check(value)
}

/**
 * Configuration of the [ApiPreference] set operation's warning. If preconditions are defined,
 * warning is triggered based on them.
 */
class WarningConfig<V : Any>
private constructor(
    @StringRes val warningRes: Int?,
    val warning: String?,
    val preconditions: List<Precondition> = emptyList(),
    val valuePreconditions: List<ValuePrecondition<V>> = emptyList(),
) {
    init {
        if (warningRes == null && warning == null) {
            throw ApiDslValidationException(
                "A warning message (either string or resource) must be provided for warnings."
            )
        }
    }

    constructor(
        @StringRes warning: Int,
        preconditions: List<Precondition> = emptyList(),
        valuePreconditions: List<ValuePrecondition<V>> = emptyList(),
    ) : this(
        warningRes = warning,
        warning = null,
        preconditions = preconditions,
        valuePreconditions = valuePreconditions,
    )

    constructor(
        warning: String,
        preconditions: List<Precondition> = emptyList(),
        valuePreconditions: List<ValuePrecondition<V>> = emptyList(),
    ) : this(
        warningRes = null,
        warning = warning,
        preconditions = preconditions,
        valuePreconditions = valuePreconditions,
    )

    /** Get the warning message as a string using the provided context. */
    fun getWarning(context: Context): String = resolveString(context, warningRes, warning)
}

/** Configuration of the [ApiPreference] set. */
class SetConfig<V : Any>(
    val permissions: Permissions? = null,
    val preconditions: List<Precondition> = emptyList(),
    val valuePreconditions: List<ValuePrecondition<V>> = emptyList(),
    val warning: WarningConfig<V>? = null,
    val execute: (suspend ApiOperationContext.(V) -> Unit),
)

/**
 * A preference abstraction to describe the ability of getting and (optionally) setting a value
 * specific to that preference, without relying on binding to an actual UI widget. This class is
 * produced when an Engineer in a partner team migrates their preference to Catalyst using the 2026
 * "Lightweight" way. It sets suitable defaults, and converts between the code we are asking partner
 * teams to write and the methods which Catalyst expects.
 *
 * @property flagConfig Flag configuration for the preference.
 * @property appliesTo The [PreferenceTarget] to which the preference applies.
 * @property delegateKey The key of the preference to which this preference delegates its value.
 */
abstract class ApiPreference<InternalType : Any, ExternalType : Any>(
    val flagConfig: FlagConfig?,
    val appliesTo: PreferenceTarget,
    override val delegateKey: String? = null,
) : PersistentPreference<ExternalType> {
    companion object {
        private const val TAG = "ApiPreference"

        private const val VALUE_TYPE_MISMATCH_ERROR = "Value type mismatch. Expected %s, got %s"

        private fun buildValueTypeMismatchError(expected: Class<*>, actual: Class<*>) =
            String.format(VALUE_TYPE_MISMATCH_ERROR, expected.name, actual.name)
    }

    open val isHidden: Boolean = false

    /**
     * Returns true if the flag is enabled so the preference should be shown in API outputs and UI.
     */
    fun isFlagEnabled(context: Context) = flagConfig?.check(FlagContext(context)) ?: true

    private val cachedKeyParameters: ValidatedKeyParameters by lazy {
        getScreenParameters.invoke() ?: ValidatedKeyParameters.EMPTY
    }

    /**
     * Builds the final [Permissions] object by combining screen-level, common, and
     * operation-specific permissions.
     */
    private fun buildPermissions(operationPermissions: Permissions?): Permissions {
        var permissions = Permissions.EMPTY
        screenPermissions?.let { permissions = permissions and it }
        this.permissions?.let { permissions = permissions and it }
        operationPermissions?.let { permissions = permissions and it }
        return permissions
    }

    /**
     * Creates and returns an [ApiOperationContext] for the current preference.
     *
     * This method encapsulates the creation of the operation context, ensuring that it is
     * consistently initialized with the necessary application [Context] and validated key
     * parameters from the preference screen. If no screen parameters are available, it defaults to
     * an empty set of parameters.
     *
     * @param context The application context to be used in the operation context.
     * @param apiContext The API context to be used when calling external services.
     * @return An initialized [ApiOperationContext] instance.
     */
    fun getApiOperationContext(context: Context, apiContext: ApiContext) =
        ApiOperationContext(
            context = context,
            apiContext = apiContext,
            parameters = cachedKeyParameters,
        )

    /**
     * Evaluates preconditions in order: screen-level, common, and operation-specific. Returns the
     * first precondition that is not [Allowed], or [Allowed] if all preconditions are met.
     */
    suspend fun evaluatePreconditions(
        context: Context,
        apiContext: ApiContext,
        operationPreconditions: List<Precondition>,
    ): ApiPreconditions {
        val operationContext: ApiOperationContext by lazy {
            getApiOperationContext(context, apiContext)
        }

        for (precondition in screenPreconditions) {
            val it = precondition.evaluate(operationContext)
            if (it is Disallowed) {
                Log.d(TAG, "Screen precondition failed: ${it.getReason(context)}")
            }
            if (it != Allowed) return it
        }

        for (precondition in preconditions) {
            val it = precondition.evaluate(operationContext)
            if (it is Disallowed) {
                Log.d(TAG, "Preference precondition failed: ${it.getReason(context)}")
            }
            if (it != Allowed) return it
        }

        for (precondition in operationPreconditions) {
            val it = precondition.evaluate(operationContext)
            if (it is Disallowed) {
                Log.d(TAG, "Operation precondition failed: ${it.getReason(context)}")
            }
            if (it != Allowed) return it
        }

        return Allowed
    }

    override fun getReadPermissions(context: Context) = buildPermissions(get.permissions)

    override fun getWritePermissions(context: Context) = buildPermissions(set?.permissions)

    // This method is part of the legacy PersistentPreference interface and is not intended
    // for direct use within the Api-First framework. In an Api-First context, permissions
    // and preconditions are checked via the getReadPermit method that accepts ApiContext.
    // Throwing ApiDslValidationException helps catch misconfigurations during development.
    override fun getReadPermit(context: Context, callingPid: Int, callingUid: Int) =
        throw ApiDslValidationException(
            "The getReadPermit operation should not be called without an ApiContext. " +
                    "This indicates a potential misconfiguration in an Api-First preference setup."
        )

    fun getReadPermit(context: Context, apiContext: ApiContext): @ReadWritePermit Int =
        // TODO(b/469317113): This should run asynchronously
        runBlocking {
            when (evaluatePreconditions(context, apiContext, get.preconditions)) {
                Allowed -> ReadWritePermit.ALLOW
                else -> ReadWritePermit.DISALLOW
            }
        }

    // This method is part of the legacy PersistentPreference interface and is not intended
    // for direct use within the Api-First framework. In an Api-First context, permissions
    // and preconditions are checked via the getWritePermit method that accepts ApiContext.
    // Throwing ApiDslValidationException helps catch misconfigurations during development.
    override fun getWritePermit(context: Context, callingPid: Int, callingUid: Int) =
        throw ApiDslValidationException(
            "The getWritePermit operation should not be called without an ApiContext. " +
                    "This indicates a potential misconfiguration in an Api-First preference setup."
        )

    open fun getWritePermit(context: Context, apiContext: ApiContext): @ReadWritePermit Int =
        // TODO(b/469317113): This should run asynchronously
        runBlocking {
            if (!supportsWrite) {
                return@runBlocking ReadWritePermit.DISALLOW
            }
            when (evaluatePreconditions(context, apiContext, set?.preconditions ?: emptyList())) {
                Allowed -> ReadWritePermit.ALLOW
                else -> ReadWritePermit.DISALLOW
            }
        }

    // This method is part of the legacy PersistentPreference interface and is not intended
    // for direct use within the Api-First framework. In an Api-First context, permissions
    // and preconditions are checked via the storage method that accepts ApiContext.
    // Throwing ApiDslValidationException helps catch misconfigurations during development.
    override fun storage(context: Context): KeyValueStore =
        throw ApiDslValidationException(
            "The storage operation should not be called without an ApiContext. " +
                    "This indicates a potential misconfiguration in an Api-First preference setup."
        )

    fun storage(context: Context, apiContext: ApiContext): KeyValueStore =
        object : NoOpKeyedObservable<String>(), KeyValueStore {
            private val operationContext by lazy {
                getApiOperationContext(context, apiContext)
            }

            override fun contains(storeKey: String): Boolean = storeKey == key

            override fun <T : Any> getValue(storeKey: String, valueType: Class<T>): T? =
                // TODO(b/469317113): This should run asynchronously
                runBlocking {
                    when {
                        storeKey == key -> {
                            get.execute(operationContext) as T?
                        }

                        else -> null
                    }
                }

            override fun <T : Any> setValue(storeKey: String, valueType: Class<T>, value: T?) =
                // TODO(b/469317113): This should run asynchronously
                runBlocking {
                    // Catalyst's KeyValueStore is designed to handle arbitrary key/value pairs.
                    // However, the API-first approach dictates that each [ApiPreference] instance
                    // is responsible for a single, specific key. Thus, ignoring calls for other
                    // keys.
                    if (storeKey != key) {
                        return@runBlocking
                    }

                    // If value type is not of the preference valueType (V), throw an exception
                    // Normalize expected and actual types to their object wrapper equivalents to
                    // prevent primitive/boxed type mismatches.
                    val expectedType = this@ApiPreference.valueType.kotlin.javaObjectType
                    val actualType = value?.javaClass?.kotlin?.javaObjectType
                    if (actualType != null && !expectedType.isAssignableFrom(actualType)) {
                        throw IllegalArgumentException(
                            buildValueTypeMismatchError(
                                this@ApiPreference.valueType,
                                value.javaClass,
                            )
                        )
                    }

                    // This cast is safe because we already checked the `value` is of type `V`
                    val valueV = value as ExternalType
                    val preconditionResult =
                        evaluatePreconditions(
                            context,
                            apiContext,
                            set?.preconditions ?: emptyList(),
                        )
                    if (preconditionResult is Disallowed) {
                        error(preconditionResult.getReason(operationContext.context))
                    }
                    val valuePreconditions = set?.valuePreconditions ?: emptyList()
                    for (precondition in valuePreconditions) {
                        val result = precondition.evaluate(operationContext, valueV)
                        if (result is Disallowed) {
                            error(result.getReason(operationContext.context))
                        }
                    }
                    set?.execute(operationContext, valueV)
                }
        }

    /**
     * A function that returns the validated key-value parameters from the preference screen this
     * preference belongs to.
     *
     * Added as a function because initializeParameters runs after the preferences are built in init
     * block.
     */
    abstract val getScreenParameters: () -> ValidatedKeyParameters?

    /** A function that returns the key parameters schema for the preference. */
    abstract val getParametersSchema: () -> KeyParametersSchema?

    /** A function that returns the validated key parameters for the preference. */
    abstract val getParameters: () -> ValidatedKeyParameters?

    /** Preference's permission on the screen level. */
    abstract val screenPermissions: Permissions?

    /** Preference's preconditions on the screen level. */
    abstract val screenPreconditions: List<Precondition>

    /** Preference's permission. */
    abstract val permissions: Permissions?

    /** Preference's preconditions. */
    abstract val preconditions: List<Precondition>

    /** Get block with logic for retrieving the preference's value. */
    abstract val get: GetConfig<ExternalType>

    /** Set block with logic for changing a preference's value. */
    abstract val set: SetConfig<ExternalType>?

    /**
     * The type of this preference. This defines both the raw type (e.g. String, Int) and also which
     * options are acceptable, both programmatically and in a human-readable way.
     */
    abstract val type: ApiType<InternalType, ExternalType>

    /**
     * The stability of this preference.
     *
     * This defines how frequently the preference's value can change. It is permissable to set a
     * stability level which is less stable than the actual stability of the preference, but not to
     * set a level which is more stable.
     */
    abstract val stability: Stability
}

/**
 * Warning configuration builder for an [ApiPreference] set operation. The warning message can be
 * triggered in two ways:
 * * always triggered if using just a warning message;
 * * conditionally triggered by using preconditions or value preconditions before the warning
 *   message.
 *
 * ```
 * warning {
 *     warn("Foo warning")
 * }
 * ```
 *
 * or
 *
 * ```
 * warning {
 *     precondition("Foo description") { ... }
 *     warn("Bar warning")
 * }
 * ```
 *
 * or
 *
 * ```
 * warning {
 *     valuePrecondition("Foo description") { value -> ... }
 *     warn("Bar warning")
 * }
 * ```
 */
@ApiPreferenceDsl
class WarningConfigBuilder<V : Any> {
    private val preconditionsList = mutableListOf<Precondition>()
    private val valuePreconditionsList = mutableListOf<ValuePrecondition<V>>()
    private var warning: String? = null
    private var warningRes: Int? = null

    /**
     * Defines a precondition check that will trigger the warning in case of [Allowed], with a
     * string resource description.
     */
    fun precondition(
        @StringRes description: Int,
        lambda: suspend ApiOperationContext.() -> ApiPreconditions,
    ) {
        setPreconditions(PreconditionConfig(description, lambda))
    }

    /**
     * Defines a precondition check that will trigger the warning in case of [Allowed], with a
     * string description.
     */
    fun precondition(
        description: String,
        lambda: suspend ApiOperationContext.() -> ApiPreconditions,
    ) {
        setPreconditions(PreconditionConfig(description, lambda))
    }

    /**
     * Defines a precondition check that will trigger the warning in case of [Allowed] using a
     * reusable [Precondition].
     */
    fun precondition(precondition: Precondition) {
        setPreconditions(precondition)
    }

    /** @deprecated Use [precondition] instead. */
    @Deprecated(
        message = "Use precondition instead",
        replaceWith = ReplaceWith("precondition(description, lambda)"),
    )
    fun preconditions(
        @StringRes description: Int,
        lambda: suspend ApiOperationContext.() -> ApiPreconditions,
    ) {
        precondition(description, lambda)
    }

    /** @deprecated Use [precondition] instead. */
    @Deprecated(
        message = "Use precondition instead",
        replaceWith = ReplaceWith("precondition(description, lambda)"),
    )
    fun preconditions(
        description: String,
        lambda: suspend ApiOperationContext.() -> ApiPreconditions,
    ) {
        precondition(description, lambda)
    }

    private fun setPreconditions(config: Precondition) {
        if (valuePreconditionsList.isNotEmpty() || warning != null || warningRes != null) {
            throw ApiDslValidationException(getExceptionMessageWrongOrder("preconditions"))
        }

        preconditionsList.add(config)
    }

    /**
     * Defines a precondition check that will trigger the warning in case of [Allowed], with a
     * string resource description.
     */
    fun valuePrecondition(
        @StringRes description: Int,
        lambda: suspend ApiOperationContext.(V) -> ApiPreconditions,
    ) {
        setValuePreconditions(ValuePreconditionConfig(description, lambda))
    }

    /**
     * Defines a precondition check that will trigger the warning in case of [Allowed], with a
     * string description.
     */
    fun valuePrecondition(
        description: String,
        lambda: suspend ApiOperationContext.(V) -> ApiPreconditions,
    ) {
        setValuePreconditions(ValuePreconditionConfig(description, lambda))
    }

    /**
     * Defines a value precondition check that will trigger the warning using a reusable
     * [ValuePrecondition].
     */
    fun valuePrecondition(precondition: ValuePrecondition<V>) {
        setValuePreconditions(precondition)
    }

    /** @deprecated Use [valuePrecondition] instead. */
    @Deprecated(
        message = "Use valuePrecondition instead",
        replaceWith = ReplaceWith("valuePrecondition(description, lambda)"),
    )
    fun valuePreconditions(
        @StringRes description: Int,
        lambda: suspend ApiOperationContext.(V) -> ApiPreconditions,
    ) {
        valuePrecondition(description, lambda)
    }

    /** @deprecated Use [valuePrecondition] instead. */
    @Deprecated(
        message = "Use valuePrecondition instead",
        replaceWith = ReplaceWith("valuePrecondition(description, lambda)"),
    )
    fun valuePreconditions(
        description: String,
        lambda: suspend ApiOperationContext.(V) -> ApiPreconditions,
    ) {
        valuePrecondition(description, lambda)
    }

    private fun setValuePreconditions(precondition: ValuePrecondition<V>) {
        if (warning != null || warningRes != null) {
            throw ApiDslValidationException(getExceptionMessageWrongOrder("valuePreconditions"))
        }

        valuePreconditionsList.add(precondition)
    }

    /**
     * Sets the warning message as a string resource to display when triggered before setting a
     * value.
     */
    fun warn(@StringRes message: Int) {
        if (warning != null || warningRes != null) {
            throw ApiDslValidationException(getExceptionMessageMultipleDefines("warn"))
        }
        warningRes = message
    }

    /** Sets the warning message as a string to display when triggered before setting a value. */
    fun warn(message: String) {
        if (warning != null || warningRes != null) {
            throw ApiDslValidationException(getExceptionMessageMultipleDefines("warn"))
        }
        warning = message
    }

    internal fun build(): WarningConfig<V> {
        return when {
            warning != null ->
                WarningConfig(
                    warning = warning!!,
                    preconditions = preconditionsList,
                    valuePreconditions = valuePreconditionsList,
                )

            warningRes != null ->
                WarningConfig(
                    warning = warningRes!!,
                    preconditions = preconditionsList,
                    valuePreconditions = valuePreconditionsList,
                )

            else -> throw ApiDslValidationException("warning 'warn' block is required")
        }
    }
}

@DslMarker
internal annotation class ApiPreferenceDsl

/**
 * Get configuration builder for an [ApiPreference].
 *
 * ```
 * get {
 *     execute { context ->
 *         // Get the value
 *         Foo(context)
 *     }
 * }
 * ```
 */
@ApiPreferenceDsl
class GetConfigBuilder<InternalType : Any, ExternalType : Any>(
    private val type: ApiType<InternalType, ExternalType>
) {
    private var permissionsConfig: Permissions? = null
    private val preconditionsList = mutableListOf<Precondition>()
    private var executeBlock: (suspend ApiOperationContext.() -> ExternalType)? = null

    /** Sets permissions for the get. */
    fun permissions(permissions: Permissions) {
        if (permissionsConfig != null) {
            throw ApiDslValidationException(getExceptionMessageMultipleDefines("permissions"))
        }

        if (preconditionsList.isNotEmpty() || executeBlock != null) {
            throw ApiDslValidationException(getExceptionMessageWrongOrder("permissions"))
        }

        permissionsConfig = permissions
    }

    /** Sets permissions for the get. */
    fun permissions(permission: String) {
        permissions(Permissions.allOf(permission))
    }

    /** Create a [Permissions] which requires two permissions. */
    infix fun String.and(other: String): Permissions = Permissions.allOf(this, other)

    /** Create a [Permissions] which requires either of two permissions. */
    infix fun String.or(other: String): Permissions = Permissions.anyOf(this, other)

    /** Create a [Permissions] which requires two permissions. */
    infix fun String.and(other: Permissions): Permissions = Permissions.allOf(this) and other

    /** Create a [Permissions] which requires either of two permissions. */
    infix fun String.or(other: Permissions): Permissions = Permissions.anyOf(this) or other

    /**
     * Defines a precondition check that must pass for the get to be executed, with a string
     * resource description.
     */
    fun precondition(
        @StringRes description: Int,
        lambda: suspend ApiOperationContext.() -> ApiPreconditions,
    ) {
        setPreconditions(PreconditionConfig(description, lambda))
    }

    /**
     * Defines a precondition check that must pass for the get to be executed, with a string
     * description.
     */
    fun precondition(
        description: String,
        lambda: suspend ApiOperationContext.() -> ApiPreconditions,
    ) {
        setPreconditions(PreconditionConfig(description, lambda))
    }

    /**
     * Defines a precondition check that must pass for the get to be executed using a reusable
     * [Precondition].
     */
    fun precondition(precondition: Precondition) {
        setPreconditions(precondition)
    }

    /** @deprecated Use [precondition] instead. */
    @Deprecated(
        message = "Use precondition instead",
        replaceWith = ReplaceWith("precondition(description, lambda)"),
    )
    fun preconditions(
        @StringRes description: Int,
        lambda: suspend ApiOperationContext.() -> ApiPreconditions,
    ) {
        precondition(description, lambda)
    }

    /** @deprecated Use [precondition] instead. */
    @Deprecated(
        message = "Use precondition instead",
        replaceWith = ReplaceWith("precondition(description, lambda)"),
    )
    fun preconditions(
        description: String,
        lambda: suspend ApiOperationContext.() -> ApiPreconditions,
    ) {
        precondition(description, lambda)
    }

    private fun setPreconditions(config: Precondition) {
        if (executeBlock != null) {
            throw ApiDslValidationException(getExceptionMessageWrongOrder("preconditions"))
        }

        preconditionsList.add(config)
    }

    /** Declare the execute block of the get. */
    fun execute(lambda: suspend ApiOperationContext.() -> InternalType) {
        if (executeBlock != null) {
            throw ApiDslValidationException(getExceptionMessageMultipleDefines("execute"))
        }

        executeBlock = {
            type.convertInternalToExternal(lambda())
        }
    }

    internal fun build(): GetConfig<ExternalType> {
        return GetConfig(
            permissions = permissionsConfig,
            preconditions = preconditionsList,
            execute =
                executeBlock ?: throw ApiDslValidationException("get 'execute' block is required"),
        )
    }
}

/**
 * Set configuration builder for an [ApiPreference].
 *
 * ```
 * set {
 *     execute { context, value ->
 *         // Set the value
 *         Bar(context, value)
 *     }
 * }
 * ```
 */
@ApiPreferenceDsl
class SetConfigBuilder<InternalType : Any, ExternalType : Any>(
    private val type: ApiType<InternalType, ExternalType>
) {
    private var permissionsConfig: Permissions? = null
    private val preconditionsList = mutableListOf<Precondition>()
    private val valuePreconditionsList = mutableListOf<ValuePrecondition<ExternalType>>()
    private var warningConfig: WarningConfig<ExternalType>? = null
    private var executeBlock: (suspend ApiOperationContext.(ExternalType) -> Unit)? = null

    /** Sets permissions for the set. */
    fun permissions(permissions: Permissions) {
        if (permissionsConfig != null) {
            throw ApiDslValidationException(getExceptionMessageMultipleDefines("permissions"))
        }

        if (
            preconditionsList.isNotEmpty() ||
            valuePreconditionsList.isNotEmpty() ||
            warningConfig != null ||
            executeBlock != null
        ) {
            throw ApiDslValidationException(getExceptionMessageWrongOrder("permissions"))
        }

        permissionsConfig = permissions
    }

    /** Sets permissions for the set. */
    fun permissions(permission: String) {
        permissions(Permissions.allOf(permission))
    }

    /** Create a [Permissions] which requires two permissions. */
    infix fun String.and(other: String): Permissions = Permissions.allOf(this, other)

    /** Create a [Permissions] which requires either of two permissions. */
    infix fun String.or(other: String): Permissions = Permissions.anyOf(this, other)

    /** Create a [Permissions] which requires two permissions. */
    infix fun String.and(other: Permissions): Permissions = Permissions.allOf(this) and other

    /** Create a [Permissions] which requires either of two permissions. */
    infix fun String.or(other: Permissions): Permissions = Permissions.anyOf(this) or other

    /**
     * Defines a precondition check that must pass for the set to be executed, with a string
     * resource description.
     */
    fun precondition(
        @StringRes description: Int,
        lambda: ApiOperationContext.() -> ApiPreconditions,
    ) {
        setPreconditions(PreconditionConfig(description, lambda))
    }

    /**
     * Defines a precondition check that must pass for the set to be executed, with a string
     * description.
     */
    fun precondition(description: String, lambda: ApiOperationContext.() -> ApiPreconditions) {
        setPreconditions(PreconditionConfig(description, lambda))
    }

    /**
     * Defines a precondition check that must pass for the set to be executed using a reusable
     * [Precondition].
     */
    fun precondition(precondition: Precondition) {
        setPreconditions(precondition)
    }

    /** @deprecated Use [precondition] instead. */
    @Deprecated(
        message = "Use precondition instead",
        replaceWith = ReplaceWith("precondition(description, lambda)"),
    )
    fun preconditions(
        @StringRes description: Int,
        lambda: ApiOperationContext.() -> ApiPreconditions,
    ) {
        precondition(description, lambda)
    }

    /** @deprecated Use [precondition] instead. */
    @Deprecated(
        message = "Use precondition instead",
        replaceWith = ReplaceWith("precondition(description, lambda)"),
    )
    fun preconditions(
        description: String,
        lambda: ApiOperationContext.() -> ApiPreconditions,
    ) {
        precondition(description, lambda)
    }

    private fun setPreconditions(config: Precondition) {
        if (valuePreconditionsList.isNotEmpty() || warningConfig != null || executeBlock != null) {
            throw ApiDslValidationException(getExceptionMessageWrongOrder("preconditions"))
        }

        preconditionsList.add(config)
    }

    /**
     * Defines a value precondition check that must pass for the set to be executed, with a string
     * resource description.
     */
    fun valuePrecondition(
        @StringRes description: Int,
        lambda: suspend ApiOperationContext.(ExternalType) -> ApiPreconditions,
    ) {
        setValuePreconditions(ValuePreconditionConfig(description, lambda))
    }

    /**
     * Defines a value precondition check that must pass for the set to be executed, with a string
     * description.
     */
    fun valuePrecondition(
        description: String,
        lambda: suspend ApiOperationContext.(ExternalType) -> ApiPreconditions,
    ) {
        setValuePreconditions(ValuePreconditionConfig(description, lambda))
    }

    /**
     * Defines a value precondition check that must pass for the set to be executed using a reusable
     * [ValuePrecondition].
     */
    fun valuePrecondition(precondition: ValuePrecondition<ExternalType>) {
        setValuePreconditions(precondition)
    }

    /** @deprecated Use [valuePrecondition] instead. */
    @Deprecated(
        message = "Use valuePrecondition instead",
        replaceWith = ReplaceWith("valuePrecondition(description, lambda)"),
    )
    fun valuePreconditions(
        @StringRes description: Int,
        lambda: suspend ApiOperationContext.(ExternalType) -> ApiPreconditions,
    ) {
        valuePrecondition(description, lambda)
    }

    /** @deprecated Use [valuePrecondition] instead. */
    @Deprecated(
        message = "Use valuePrecondition instead",
        replaceWith = ReplaceWith("valuePrecondition(description, lambda)"),
    )
    fun valuePreconditions(
        description: String,
        lambda: suspend ApiOperationContext.(ExternalType) -> ApiPreconditions,
    ) {
        valuePrecondition(description, lambda)
    }

    private fun setValuePreconditions(precondition: ValuePrecondition<ExternalType>) {
        if (warningConfig != null || executeBlock != null) {
            throw ApiDslValidationException(getExceptionMessageWrongOrder("valuePreconditions"))
        }

        valuePreconditionsList.add(precondition)
    }

    /** Defines a warning to be triggered before setting the value. */
    fun warning(lambda: WarningConfigBuilder<ExternalType>.() -> Unit) {
        if (warningConfig != null) {
            throw ApiDslValidationException(getExceptionMessageMultipleDefines("warning"))
        }

        if (executeBlock != null) {
            throw ApiDslValidationException(getExceptionMessageWrongOrder("warning"))
        }

        val builder = WarningConfigBuilder<ExternalType>()
        builder.lambda()
        warningConfig = builder.build()
    }

    /** Declare the execute block of the set. */
    fun execute(lambda: suspend ApiOperationContext.(InternalType) -> Unit) {
        if (executeBlock != null) {
            throw ApiDslValidationException(getExceptionMessageMultipleDefines("execute"))
        }

        executeBlock = { value -> lambda(type.convertExternalToInternal(value)) }
    }

    internal fun build(): SetConfig<ExternalType> {
        return SetConfig(
            permissions = permissionsConfig,
            preconditions = preconditionsList,
            valuePreconditions = valuePreconditionsList,
            warning = warningConfig,
            execute =
                executeBlock ?: throw ApiDslValidationException("Set 'execute' block is required"),
        )
    }
}

/**
 * Returns true if all flag checks should be skipped for catalyst preferences.
 *
 * This allows the flag checks to be skipped for testing purposes.
 *
 * This should never be used in production.
 */
fun shouldSkipFlagCheck(context: Context): Boolean {
    return AppUtils.isDebuggable() &&
            Settings.Global.getInt(
                context.contentResolver,
                "com.android.settings.SKIP_CATALYST_FLAG_CHECKS",
                0,
            ) == 1
}

/** Configuration builder for an [ApiPreference]. */
@ApiPreferenceDsl
class ApiPreferenceConfigBuilder<InternalType : Any, ExternalType : Any>(
    val key: String,
    @StringRes val purpose: Int,
    val type: ApiType<InternalType, ExternalType>,
    val introducedVersion: String,
    val appliesTo: PreferenceTarget,
    val screenPermissions: Permissions?,
    val screenPreconditions: List<Precondition>,
    val getScreenParameterSchema: () -> KeyParametersSchema?,
    val getScreenParameters: () -> ValidatedKeyParameters?,
    val delegateKey: String? = null,
    val getPreferences: () -> List<ApiPreference<*, *>> = { emptyList() },
    val stability: Stability = Stability.UNSTABLE,
) {
    private var flagConfig: FlagConfig? = null
    private var sensitivityLevelValue: Int? = null
    private var permissionsConfig: Permissions? = null
    private val preconditionsList = mutableListOf<Precondition>()
    private var tagsList: List<String>? = null
    private var getConfig: GetConfig<ExternalType>? = null
    private var setConfig: SetConfig<ExternalType>? = null
    private val valueType: Class<ExternalType> = type.getType()
    internal var isHiddenConfig: Boolean = false
    internal var hideMessageConfig: String? = null
    private var stabilityConfig: Stability? = null

    /**
     * Sets the stability level for this preference.
     *
     * This will determine whether the value of this preference can be included in cached/static
     * data.
     */
    fun stability(stability: Stability) {
        this.stabilityConfig = stability
    }

    /** Hides the preference from external API consumers. */
    fun hide(message: String? = null) {
        isHiddenConfig = true
    }

    /** Expose delegate preference for custom execute blocks lexical reference closures. */
    val delegatePreference: ApiPreference<*, *>? by lazy {
        delegateKey?.let {
            getPreferences().firstOrNull { it.key == delegateKey }
                ?: throw ApiDslValidationException(
                    "Delegate preference '$delegateKey' not found for '$key'"
                )
        }
    }

    /** Build the [FlagConfig] from the given block. */
    fun flag(lambda: () -> Boolean) {
        if (flagConfig != null) {
            throw ApiDslValidationException(getExceptionMessageMultipleDefines("flag"))
        }

        if (
            permissionsConfig != null ||
            preconditionsList.isNotEmpty() ||
            tagsList != null ||
            getConfig != null ||
            setConfig != null
        ) {
            throw ApiDslValidationException(getExceptionMessageWrongOrder("flag"))
        }

        flagConfig = FlagConfig {
            if (shouldSkipFlagCheck(context)) {
                return@FlagConfig true
            }
            lambda()
        }
    }

    /** Sets the sensitivity level for this preference. */
    fun sensitivityLevel(level: @SensitivityLevel Int) {
        if (sensitivityLevelValue != null) {
            throw ApiDslValidationException(getExceptionMessageMultipleDefines("sensitivityLevel"))
        }

        sensitivityLevelValue = level
    }

    /** Sets tags. */
    fun tags(vararg tags: String) {
        if (tagsList != null) {
            throw ApiDslValidationException(getExceptionMessageMultipleDefines("tags"))
        }

        if (getConfig != null || setConfig != null) {
            throw ApiDslValidationException(getExceptionMessageWrongOrder("tags"))
        }

        tagsList = tags.toList()
    }

    /** Build the [Permissions] from the given permissions. */
    fun permissions(permissions: Permissions) {
        if (permissionsConfig != null) {
            throw ApiDslValidationException(getExceptionMessageMultipleDefines("permissions"))
        }

        if (preconditionsList.isNotEmpty() || getConfig != null || setConfig != null) {
            throw ApiDslValidationException(getExceptionMessageWrongOrder("permissions"))
        }

        permissionsConfig = permissions
    }

    /** Sets permissions. */
    fun permissions(permission: String) {
        permissions(Permissions.allOf(permission))
    }

    /** Create a [Permissions] which requires two permissions. */
    infix fun String.and(other: String): Permissions = Permissions.allOf(this, other)

    /** Create a [Permissions] which requires either of two permissions. */
    infix fun String.or(other: String): Permissions = Permissions.anyOf(this, other)

    /** Create a [Permissions] which requires two permissions. */
    infix fun String.and(other: Permissions): Permissions = Permissions.allOf(this) and other

    /** Create a [Permissions] which requires either of two permissions. */
    infix fun String.or(other: Permissions): Permissions = Permissions.anyOf(this) or other

    /** Build the [PreconditionConfig] from the given block, with a string resource description. */
    fun precondition(
        @StringRes description: Int,
        lambda: ApiOperationContext.() -> ApiPreconditions,
    ) {
        setPreconditions(PreconditionConfig(description = description, check = lambda))
    }

    /** Build the [PreconditionConfig] from the given block, with a string description. */
    fun precondition(description: String, lambda: ApiOperationContext.() -> ApiPreconditions) {
        setPreconditions(PreconditionConfig(description = description, check = lambda))
    }

    /** Adds a reusable [Precondition]. */
    fun precondition(precondition: Precondition) {
        setPreconditions(precondition)
    }

    /** @deprecated Use [precondition] instead. */
    @Deprecated(
        message = "Use precondition instead",
        replaceWith = ReplaceWith("precondition(description, lambda)"),
    )
    fun preconditions(
        @StringRes description: Int,
        lambda: ApiOperationContext.() -> ApiPreconditions,
    ) {
        precondition(description, lambda)
    }

    /** @deprecated Use [precondition] instead. */
    @Deprecated(
        message = "Use precondition instead",
        replaceWith = ReplaceWith("precondition(description, lambda)"),
    )
    fun preconditions(
        description: String,
        lambda: ApiOperationContext.() -> ApiPreconditions,
    ) {
        precondition(description, lambda)
    }

    private fun setPreconditions(config: Precondition) {
        if (getConfig != null || setConfig != null) {
            throw ApiDslValidationException(getExceptionMessageWrongOrder("preconditions"))
        }

        preconditionsList.add(config)
    }

    /** Build the [GetConfig] from the given [GetConfigBuilder] block. */
    fun get(lambda: GetConfigBuilder<InternalType, ExternalType>.() -> Unit) {
        if (getConfig != null) {
            throw ApiDslValidationException(getExceptionMessageMultipleDefines("get"))
        }

        if (setConfig != null) {
            throw ApiDslValidationException(getExceptionMessageWrongOrder("get"))
        }

        val builder = GetConfigBuilder<InternalType, ExternalType>(type)
        builder.lambda()
        getConfig = builder.build()
    }

    /** Build the [SetConfig] from the given [SetConfigBuilder] block. */
    fun set(lambda: SetConfigBuilder<InternalType, ExternalType>.() -> Unit) {
        if (setConfig != null) {
            throw ApiDslValidationException(getExceptionMessageMultipleDefines("set"))
        }

        val builder = SetConfigBuilder<InternalType, ExternalType>(type)
        builder.lambda()
        setConfig = builder.build()
    }

    /** Create an instance of [ApiPreference] from its configuration. */
    fun build() =
        object :
            ApiPreference<InternalType, ExternalType>(
                flagConfig,
                appliesTo,
                delegateKey,
            ) {
            // 1. Delegate preference lookup block (reusing builder lookup)
            @Suppress("UNCHECKED_CAST")
            private val delegate: ApiPreference<InternalType, ExternalType>? by lazy {
                this@ApiPreferenceConfigBuilder.delegatePreference?.let { pref ->
                    if (getConfig == null || setConfig == null) {
                        if (pref.valueType != valueType) {
                            throw ApiDslValidationException(
                                "Type mismatch for delegation. Delegate preference '$delegateKey' has type ${pref.valueType.name}, " +
                                        "but '$key' has type ${valueType.name}. Custom get/set blocks are required for type conversion."
                            )
                        }
                    }
                    pref as ApiPreference<InternalType, ExternalType>
                }
            }

            // 2. Static properties MUST be initialized first to avoid nullability issues in lazy
            // original evaluation
            override val key: String = this@ApiPreferenceConfigBuilder.key
            override val type: ApiType<InternalType, ExternalType> =
                this@ApiPreferenceConfigBuilder.type
            override val valueType: Class<ExternalType> = this@ApiPreferenceConfigBuilder.valueType
            override val isHidden: Boolean = this@ApiPreferenceConfigBuilder.isHiddenConfig

            override val introducedVersion: String =
                this@ApiPreferenceConfigBuilder.introducedVersion.takeIf { it.isNotEmpty() }
                    ?: delegate?.introducedVersion
                    ?: this@ApiPreferenceConfigBuilder.introducedVersion

            // 3. Delegated properties falling back to delegate preference (running after static
            // initialization)
            override val purpose: Int =
                this@ApiPreferenceConfigBuilder.purpose.takeIf { it != 0 }
                    ?: delegate?.purpose
                    ?: this@ApiPreferenceConfigBuilder.purpose

            override val sensitivityLevel: Int =
                this@ApiPreferenceConfigBuilder.sensitivityLevelValue
                    ?: delegate?.sensitivityLevel
                    ?: super.sensitivityLevel

            override val screenPermissions =
                this@ApiPreferenceConfigBuilder.screenPermissions ?: delegate?.screenPermissions

            override val screenPreconditions =
                this@ApiPreferenceConfigBuilder.screenPreconditions.takeIf { it.isNotEmpty() }
                    ?: delegate?.screenPreconditions
                    ?: emptyList()

            override val permissions: Permissions? = permissionsConfig ?: delegate?.permissions

            override val preconditions =
                preconditionsList.takeIf { it.isNotEmpty() }
                    ?: delegate?.preconditions
                    ?: emptyList()

            override fun tags(context: Context): Array<String> {
                val tags = tagsList?.toMutableList()
                    ?: delegate?.tags(context)?.toMutableList()
                    ?: mutableListOf()

                if (!tags.contains(introducedVersion)) {
                    tags.add(introducedVersion)
                }

                tags.add("api-first")

                return tags.toTypedArray()
            }

            override val get: GetConfig<ExternalType> =
                getConfig
                    ?: delegate?.get
                    ?: throw ApiDslValidationException("'get' block is required")

            override val set: SetConfig<ExternalType>? = setConfig ?: delegate?.set

            override val supportsWrite: Boolean = set != null

            override val getScreenParameters: () -> ValidatedKeyParameters? =
                delegate?.getScreenParameters ?: this@ApiPreferenceConfigBuilder.getScreenParameters

            override val getParametersSchema: () -> KeyParametersSchema? =
                delegate?.getParametersSchema
                    ?: this@ApiPreferenceConfigBuilder.getScreenParameterSchema

            override val getParameters: () -> ValidatedKeyParameters? =
                delegate?.getParameters ?: this@ApiPreferenceConfigBuilder.getScreenParameters

            override val stability: Stability =
                this@ApiPreferenceConfigBuilder.stabilityConfig
                    ?: delegate?.stability
                    ?: Stability.UNSTABLE
        }
}
