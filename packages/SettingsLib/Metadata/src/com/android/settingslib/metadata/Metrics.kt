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

package com.android.settingslib.metadata

import android.content.Context
import androidx.annotation.IntDef
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/** Caller source for Settings API operations. */
@Target(AnnotationTarget.TYPE, AnnotationTarget.PROPERTY, AnnotationTarget.VALUE_PARAMETER)
@IntDef(
    SettingsApiCallerSource.UNKNOWN,
    SettingsApiCallerSource.INTERNAL,
    SettingsApiCallerSource.API,
    SettingsApiCallerSource.APP_FUNCTION,
)
@Retention(AnnotationRetention.SOURCE)
annotation class SettingsApiCallerSource {
    companion object {
        const val UNKNOWN = 0
        const val INTERNAL = 1
        const val API = 2
        const val APP_FUNCTION = 3
    }
}

/** Operation types for Settings API provider. */
@Target(AnnotationTarget.TYPE, AnnotationTarget.PROPERTY, AnnotationTarget.VALUE_PARAMETER)
@IntDef(
    SettingsApiOperationType.UNKNOWN,
    SettingsApiOperationType.GET_PREFERENCES,
    SettingsApiOperationType.GET_TYPE_SPECS,
    SettingsApiOperationType.GET_SCREENS,
    SettingsApiOperationType.SET_PREFERENCES,
)
@Retention(AnnotationRetention.SOURCE)
annotation class SettingsApiOperationType {
    companion object {
        const val UNKNOWN = 0
        const val GET_PREFERENCES = 1
        const val GET_TYPE_SPECS = 2
        const val GET_SCREENS = 3
        const val SET_PREFERENCES = 4
    }
}

/** Result status for Settings API provider operations. */
@Target(AnnotationTarget.TYPE, AnnotationTarget.PROPERTY, AnnotationTarget.VALUE_PARAMETER)
@IntDef(
    SettingsApiResult.UNKNOWN,
    SettingsApiResult.SUCCESS,
    SettingsApiResult.FAILED,
    SettingsApiResult.PRECONDITION_FAILED,
    SettingsApiResult.PERMISSION_DENIED,
    SettingsApiResult.NOT_FOUND,
    SettingsApiResult.TIMEOUT,
    SettingsApiResult.INVALID_ARGUMENT,
    SettingsApiResult.CANCELLED,
)
@Retention(AnnotationRetention.SOURCE)
annotation class SettingsApiResult {
    companion object {
        const val UNKNOWN = 0
        const val SUCCESS = 1
        const val FAILED = 2
        const val PRECONDITION_FAILED = 3
        const val PERMISSION_DENIED = 4
        const val NOT_FOUND = 5
        const val TIMEOUT = 6
        const val INVALID_ARGUMENT = 7
        const val CANCELLED = 8
    }
}

/** Metrics logger for preference actions triggered by user interaction. */
interface PreferenceUiActionMetricsLogger {

    /**
     * Logs preference value change due to user interaction.
     *
     * Note: Preference value changed by external Set is excluded.
     */
    fun logPreferenceValueChange(
        screen: PreferenceScreenMetadata,
        preference: PreferenceMetadata,
        value: Any?,
    )
}

/** Metrics logger for preference remote operations (e.g. external get/set). */
interface PreferenceRemoteOpMetricsLogger {

    /** Logs get preference metadata operation. */
    fun logGetterApi(
        context: Context,
        callingUid: Int,
        preferenceCoordinate: PreferenceCoordinate,
        screen: PreferenceScreenMetadata?,
        preference: PreferenceMetadata?,
        errorCode: Int,
        latencyMs: Long,
    )

    /** Logs set preference value operation. */
    fun logSetterApi(
        context: Context,
        callingUid: Int,
        preferenceCoordinate: PreferenceCoordinate,
        screen: PreferenceScreenMetadata?,
        preference: PreferenceMetadata?,
        errorCode: Int,
        latencyMs: Long,
    )

    /** Logs get preference graph operation. */
    fun logGraphApi(context: Context, callingUid: Int, success: Boolean, latencyMs: Long)
}

/** Interface for logging App Function events. */
interface AppFunctionMetricsLoggerInterface {

    /** Logs app function execution. */
    fun logAppFunction(
        functionType: Int,
        callingPackage: String,
        latencyMs: Long,
        context: Context,
    ) {
        logAppFunction(functionType, callingPackage, latencyMs, context, emptyList())
    }

    /** Logs app function execution with preference keys. */
    fun logAppFunction(
        functionType: Int,
        callingPackage: String,
        latencyMs: Long,
        context: Context,
        keys: List<String>,
    )

    /** Logs app function execution error. */
    fun logAppFunctionError(
        callingPackage: String,
        errorCode: Int,
        context: Context,
        functionType: Int?,
    ) {
        logAppFunctionError(callingPackage, errorCode, context, functionType, emptyList())
    }

    /** Logs app function execution error with preference keys. */
    fun logAppFunctionError(
        callingPackage: String,
        errorCode: Int,
        context: Context,
        functionType: Int?,
        keys: List<String>,
    )
}

/** Metrics logger for Settings API provider operations. */
interface SettingsApiProviderMetricsLogger {

    /** Logs a Settings API provider operation. */
    fun logOperation(
        @SettingsApiCallerSource callerSource: Int,
        callingUid: Int,
        @SettingsApiOperationType operationType: Int,
        screenKeys: List<String>,
        preferenceKeys: List<String>,
        @SettingsApiResult result: Int,
        latencyMs: Long,
    )

    companion object {
        // Operation Types
        const val OPERATION_UNKNOWN = 0
        const val OPERATION_GET_PREFERENCES = 1
        const val OPERATION_GET_TYPE_SPECS = 2
        const val OPERATION_GET_SCREENS = 3
        const val OPERATION_SET_PREFERENCES = 4

        // Result Codes
        const val RESULT_UNKNOWN = 0
        const val RESULT_SUCCESS = 1
        const val RESULT_FAILED = 2
        const val RESULT_PRECONDITION_FAILED = 3
        const val RESULT_PERMISSION_DENIED = 4
        const val RESULT_NOT_FOUND = 5
        const val RESULT_TIMEOUT = 6
        const val RESULT_INVALID_ARGUMENT = 7
        const val RESULT_CANCELLED = 8

        // Caller Sources
        const val CALLER_SOURCE_UNKNOWN = 0
        const val CALLER_SOURCE_INTERNAL = 1
        const val CALLER_SOURCE_API = 2
        const val CALLER_SOURCE_APP_FUNCTION = 3
    }
}

/** Coroutine context element for propagating the caller source invoking Settings API providers. */
class SettingsApiCallerSourceContext(@SettingsApiCallerSource val callerSource: Int) :
    AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<SettingsApiCallerSourceContext>
}
