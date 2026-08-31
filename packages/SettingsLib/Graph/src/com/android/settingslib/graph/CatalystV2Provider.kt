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

import android.app.Application
import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.annotation.RequiresApi
import com.android.settingslib.datastore.ApiContext
import com.android.settingslib.graph.proto.PreconditionStability as PreconditionStabilityProto
import com.android.settingslib.ipc.ApiPermissionChecker
import com.android.settingslib.metadata.KeyParametersSchema
import com.android.settingslib.metadata.PreferenceMetadata
import com.android.settingslib.metadata.PreferenceScreenMetadata
import com.android.settingslib.metadata.PreferenceScreenRegistry
import com.android.settingslib.metadata.ReadWritePermit
import com.android.settingslib.metadata.SettingsApiCallerSource
import com.android.settingslib.metadata.SettingsApiCallerSourceContext
import com.android.settingslib.metadata.SettingsApiOperationType
import com.android.settingslib.metadata.SettingsApiProviderMetricsLogger
import com.android.settingslib.metadata.SettingsApiResult
import com.android.settingslib.metadata.ValidatedKeyParameters
import com.android.settingslib.metadata.isExposable
import com.android.settingslib.metadata.preferencesapi.ApiOperationContext
import com.android.settingslib.metadata.preferencesapi.ApiPreference
import com.android.settingslib.metadata.preferencesapi.PreferencesApiScreen
import com.android.settingslib.metadata.preferencesapi.Stability
import com.android.settingslib.metadata.preferencesapi.preconditions.Allowed
import com.android.settingslib.metadata.preferencesapi.preconditions.ApiPreconditions
import com.android.settingslib.metadata.preferencesapi.preconditions.Disallowed
import com.android.settingslib.metadata.preferencesapi.preconditions.Precondition
import com.android.settingslib.metadata.preferencesapi.preconditions.ValuePrecondition
import com.android.settingslib.metadata.usePreferenceHierarchyScope
import java.util.Base64
import java.util.Objects
import java.util.Optional
import java.util.concurrent.ConcurrentHashMap
import kotlin.collections.forEach
import kotlin.text.Charsets
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import com.android.settingslib.metadata.SensitivityLevel
import com.android.settingslib.metadata.preferencesapi.extractSafety
import com.android.settingslib.metadata.preferencesapi.types.FiniteOptionsType
import com.android.settingslib.utils.applications.AppUtils

/** A reference to a screen instance, consisting of the screen key and its validated parameters. */
typealias ScreenInstanceReference = Pair<String, ValidatedKeyParameters>

/** A unique identifier for a preference screen. */
typealias ScreenKey = String

/** Provider interface for accessing catalyst metadata and values. */
@RequiresApi(Build.VERSION_CODES.BAKLAVA)
interface CatalystV2Provider {
    /**
     * Retrieves preferences based on the provided request filters and pagination options.
     *
     * @param request The request containing filters and pagination token.
     * @return A [GetPreferencesResponse] with the matching preferences.
     */
    suspend fun getPreferences(
        request: GetPreferencesRequest,
        callingPid: Int,
        callingUid: Int,
    ): GetPreferencesResponse

    /**
     * Retrieves type specifications for preferences.
     *
     * @param request The request containing filters for type specs.
     * @return A [GetTypeSpecsResponse] with the matching type specifications.
     */
    suspend fun getTypeSpecs(
        request: GetTypeSpecsRequest,
        callingPid: Int,
        callingUid: Int,
    ): GetTypeSpecsResponse

    /**
     * Retrieves screen definitions and their associated metadata (preferences, type specs,
     * preconditions) based on the provided request filters.
     *
     * @param request The request containing filters and inclusion flags.
     * @param callingPid The process ID of the calling application.
     * @param callingUid The user ID of the calling application.
     * @return A [GetScreensResponse] containing the resolved screens and metadata.
     */
    suspend fun getScreens(
        request: GetScreensRequest,
        callingPid: Int,
        callingUid: Int,
    ): GetScreensResponse

    /**
     * Sets values for one or more preferences.
     *
     * @param request The request containing the preferences to update and their new values.
     * @param callingPid The process ID of the calling application.
     * @param callingUid The user ID of the calling application.
     * @return A [SetPreferencesResult] with the outcome after set operations.
     */
    suspend fun setPreferences(
        request: SetPreferencesRequest,
        callingPid: Int,
        callingUid: Int
    ): SetPreferencesResult
}

private const val FALLBACK_TO_EMPTY_PARAMETERS = true
private const val DEFAULT_MAX_PARALLELISM = 3
private const val DEFAULT_PER_SCREEN_TIMEOUT_MS = 1000L
private const val DEFAULT_MAX_EXECUTION_TIME_MS = 25000L
private const val SETTING_MAX_PARALLELISM =
    "com.android.settings.APP_FUNCTION_MAX_PARALLELISM"
private const val SETTING_PER_SCREEN_TIMEOUT_MS =
    "com.android.settings.APP_FUNCTION_PER_SCREEN_TIMEOUT_MS"
private const val SETTING_MAX_EXECUTION_TIME_MS =
    "com.android.settings.APP_FUNCTION_MAX_EXECUTION_TIME_MS"
private const val DEFAULT_LOG_APPFUNCTION_TIME = 0
private const val SETTING_LOG_APPFUNCTION_TIME = "com.android.settings.APP_FUNCTION_LOG_TIME"

/**
 * Local implementation of [CatalystV2Provider] that handles preference requests locally within the
 * application process.
 */
@RequiresApi(Build.VERSION_CODES.BAKLAVA)
class LocalCatalystV2Provider
@JvmOverloads
constructor(
    // TODO(b/549063002): Re-evaluate the usage of English context.
    private val context: Context,
    private val readPermissionChecker: ApiPermissionChecker<Any>,
    private val writePermissionChecker: ApiPermissionChecker<SetPreferencesRequest>,
    private val timeoutRunner: ScreenTimeoutRunner = AsyncScreenTimeoutRunner(),
    @SettingsApiCallerSource
    private val callerSource: Int = SettingsApiCallerSource.INTERNAL,
    private val metricsLogger: SettingsApiProviderMetricsLogger? = null,
) : CatalystV2Provider {
    private val TAG = "LocalCatalystV2Provider"

    private suspend fun resolveCallerSource(): Int {
        val contextCallerSource =
            currentCoroutineContext()[SettingsApiCallerSourceContext.Key]?.callerSource
        val resolvedCallerSource = contextCallerSource ?: callerSource
        Log.d(
            TAG,
            "LocalCatalystV2Provider: resolved callerSource=$resolvedCallerSource (fromContext=$contextCallerSource, default=$callerSource)",
        )
        return resolvedCallerSource
    }

    /**
     * Retrieves screen definitions and their associated metadata (preferences, type specs,
     * preconditions) based on the provided request filters.
     *
     * This is a suspend function and must be called from a coroutine context.
     *
     * @param request The request containing filters and inclusion flags.
     * @return A [GetScreensResponse] containing the resolved screens and metadata.
     * @throws SecurityException If the caller does not have permission to access the screens.
     */
    override suspend fun getScreens(
        request: GetScreensRequest,
        callingPid: Int,
        callingUid: Int,
    ): GetScreensResponse {
        val resolvedCallerSource = resolveCallerSource()
        val startTime = SystemClock.elapsedRealtime()
        val requestedScreenKeys = request.includeFilters.mapNotNull { it.key }
        var topLevelExceptionResult: Int? = null
        val screenKeyResults = mutableMapOf<String, Int>()
        try {
            checkPermission(readPermissionChecker, request, callingPid, callingUid)
            return getScreensInternal(request, callingPid, callingUid, screenKeyResults)
        } catch (e: SecurityException) {
            topLevelExceptionResult = SettingsApiResult.PERMISSION_DENIED
            throw e
        } catch (e: IllegalArgumentException) {
            topLevelExceptionResult = SettingsApiResult.INVALID_ARGUMENT
            throw e
        } catch (e: TimeoutCancellationException) {
            topLevelExceptionResult = SettingsApiResult.TIMEOUT
            throw e
        } catch (e: CancellationException) {
            topLevelExceptionResult = SettingsApiResult.CANCELLED
            throw e
        } catch (e: Exception) {
            topLevelExceptionResult = SettingsApiResult.FAILED
            throw e
        } finally {
            val latencyMs = SystemClock.elapsedRealtime() - startTime
            if (topLevelExceptionResult != null) {
                metricsLogger?.logOperation(
                    callerSource = resolvedCallerSource,
                    callingUid = callingUid,
                    operationType = SettingsApiOperationType.GET_SCREENS,
                    screenKeys = requestedScreenKeys,
                    preferenceKeys = emptyList(),
                    result = topLevelExceptionResult,
                    latencyMs = latencyMs,
                )
            } else if (screenKeyResults.isNotEmpty()) {
                val groupedResults = screenKeyResults.entries.groupBy({ it.value }, { it.key })
                for ((apiResult, group) in groupedResults) {
                    metricsLogger?.logOperation(
                        callerSource = resolvedCallerSource,
                        callingUid = callingUid,
                        operationType = SettingsApiOperationType.GET_SCREENS,
                        screenKeys = group,
                        preferenceKeys = emptyList(),
                        result = apiResult,
                        latencyMs = latencyMs,
                    )
                }
            } else {
                metricsLogger?.logOperation(
                    callerSource = resolvedCallerSource,
                    callingUid = callingUid,
                    operationType = SettingsApiOperationType.GET_SCREENS,
                    screenKeys = emptyList(),
                    preferenceKeys = emptyList(),
                    result = SettingsApiResult.SUCCESS,
                    latencyMs = latencyMs,
                )
            }
        }
    }

    /**
     * Retrieves preferences based on the provided request filters and pagination options.
     *
     * This implementation handles the request locally, verifying permissions and processing the
     * preference keys.
     *
     * @param request The request containing filters and pagination token.
     * @param callingPid The process ID of the calling application.
     * @param callingUid The user ID of the calling application.
     * @return A [GetPreferencesResponse] with the matching preferences.
     * @throws SecurityException If the caller does not have permission.
     */
    override suspend fun getPreferences(
        request: GetPreferencesRequest,
        callingPid: Int,
        callingUid: Int,
    ): GetPreferencesResponse {
        val resolvedCallerSource = resolveCallerSource()
        val startTime = SystemClock.elapsedRealtime()
        val requestedPreferenceKeys = request.includeFilters.mapNotNull { it.key }
        var topLevelExceptionResult: Int? = null
        val preferenceKeyResults = mutableMapOf<String, Int>()
        try {
            checkPermission(readPermissionChecker, request, callingPid, callingUid)
            return getPreferencesInternal(request, callingPid, callingUid, preferenceKeyResults)
        } catch (e: SecurityException) {
            topLevelExceptionResult = SettingsApiResult.PERMISSION_DENIED
            throw e
        } catch (e: IllegalArgumentException) {
            topLevelExceptionResult = SettingsApiResult.INVALID_ARGUMENT
            throw e
        } catch (e: TimeoutCancellationException) {
            topLevelExceptionResult = SettingsApiResult.TIMEOUT
            throw e
        } catch (e: CancellationException) {
            topLevelExceptionResult = SettingsApiResult.CANCELLED
            throw e
        } catch (e: Exception) {
            topLevelExceptionResult = SettingsApiResult.FAILED
            throw e
        } finally {
            val latencyMs = SystemClock.elapsedRealtime() - startTime
            if (topLevelExceptionResult != null) {
                metricsLogger?.logOperation(
                    callerSource = resolvedCallerSource,
                    callingUid = callingUid,
                    operationType = SettingsApiOperationType.GET_PREFERENCES,
                    screenKeys = emptyList(),
                    preferenceKeys = requestedPreferenceKeys,
                    result = topLevelExceptionResult,
                    latencyMs = latencyMs,
                )
            } else if (preferenceKeyResults.isNotEmpty()) {
                val groupedResults = preferenceKeyResults.entries.groupBy({ it.value }, { it.key })
                for ((apiResult, group) in groupedResults) {
                    metricsLogger?.logOperation(
                        callerSource = resolvedCallerSource,
                        callingUid = callingUid,
                        operationType = SettingsApiOperationType.GET_PREFERENCES,
                        screenKeys = emptyList(),
                        preferenceKeys = group,
                        result = apiResult,
                        latencyMs = latencyMs,
                    )
                }
            } else {
                metricsLogger?.logOperation(
                    callerSource = resolvedCallerSource,
                    callingUid = callingUid,
                    operationType = SettingsApiOperationType.GET_PREFERENCES,
                    screenKeys = emptyList(),
                    preferenceKeys = emptyList(),
                    result = SettingsApiResult.SUCCESS,
                    latencyMs = latencyMs,
                )
            }
        }
    }

    private suspend fun getPreferencesInternal(
        request: GetPreferencesRequest,
        callingPid: Int,
        callingUid: Int,
        preferenceKeyResults: MutableMap<String, Int>,
    ): GetPreferencesResponse = usePreferenceHierarchyScope {
        val apiContext = PreferenceScreenRegistry.apiContextGenerator(context)
        val state =
            RequestState(
                apiContext = apiContext,
                scope = this,
                request = request,
                typeSpecGenerator = TypeSpecGenerator(context, apiContext),
                preconditionEvaluator = PreconditionEvaluator(context),
                callingPid = callingPid,
                callingUid = callingUid,
            )

        val checksum =
            calculateFiltersChecksum(state.validIncludeFilters, state.validExcludeFilters)
        val prefToScreenMap = PreferenceScreenRegistry.getPreferenceToScreenMap(context)
        val keysToProcess = getKeysToProcess(state, prefToScreenMap)
        val requestedPreferenceKeys = request.includeFilters.mapNotNull { it.key }
        requestedPreferenceKeys.filter { it !in prefToScreenMap }.forEach {
            preferenceKeyResults[it] = SettingsApiResult.NOT_FOUND
        }
        val startIndex = getStartIndex(request.pageToken, checksum, keysToProcess)

        val (nextIndex, lastProcessedKey) =
            processKeysUntilLimit(state, keysToProcess, startIndex, prefToScreenMap, preferenceKeyResults)

        GetPreferencesResponse(
            preferences = state.pagePreferences,
            typeSpecs = getFinalTypeSpecs(request, state.pageTypeSpecs),
            preconditions = state.pagePreconditions.values.toSet(),
            nextPageToken =
                getNextPageToken(nextIndex, keysToProcess.size, lastProcessedKey, checksum),
        )
    }

    /**
     * Internal implementation of [getScreens] executed within a preference hierarchy scope.
     *
     * Manages state resolution, pagination, and constructs the final response.
     *
     * @param request The request filters.
     * @param callingPid The calling process ID.
     * @param callingUid The calling user ID.
     * @return The resolved [GetScreensResponse].
     */
    private suspend fun getScreensInternal(
        request: GetScreensRequest,
        callingPid: Int,
        callingUid: Int,
        screenKeyResults: MutableMap<String, Int>,
    ): GetScreensResponse = usePreferenceHierarchyScope {
        val apiContext = PreferenceScreenRegistry.apiContextGenerator(context)
        val state =
            GetScreensRequestState(
                apiContext = apiContext,
                scope = this,
                request = request,
                typeSpecGenerator = TypeSpecGenerator(context, apiContext),
                preconditionEvaluator = PreconditionEvaluator(context),
                callingPid = callingPid,
                callingUid = callingUid,
            )

        val checksum =
            calculateFiltersChecksum(state.validIncludeFilters, state.validExcludeFilters)
        val keysToProcess = getScreenKeysToProcess(state)
        val requestedScreenKeys = request.includeFilters.mapNotNull { it.key }
        requestedScreenKeys.filter { it !in keysToProcess }.forEach {
            screenKeyResults[it] = SettingsApiResult.NOT_FOUND
        }
        val startIndex = getStartIndexForScreens(request.pageToken, checksum, keysToProcess)

        val (nextIndex, lastProcessedKey) =
            processScreensUntilLimit(state, keysToProcess, startIndex, screenKeyResults)

        GetScreensResponse(
            screens = state.pageScreens,
            preferences = if (request.includePreferences) state.pagePreferences else emptySet(),
            typeSpecs = getFinalTypeSpecsForScreens(request, state.pageTypeSpecs),
            preconditions =
                if (request.includePreconditions) {
                    state.pagePreconditions.values.toSet()
                } else {
                    emptySet()
                },
            nextPageToken =
                getNextPageToken(nextIndex, keysToProcess.size, lastProcessedKey, checksum),
        )
    }

    /**
     * Collects definitions of preconditions and adds them to the target map if they don't already
     * exist.
     *
     * @param preconditions The list of preconditions to collect.
     * @param paramsSchema The parameters schema map.
     * @param targetPreconditions The map to accumulate the precondition states.
     */
    private fun collectPreconditionDefinitionsOnly(
        preconditions: List<Precondition>,
        paramsSchema: ParametersSchemaMap?,
        targetPreconditions: MutableMap<String, PreconditionState>,
    ) {
        preconditions.forEach { precondition ->
            val id = precondition.getKey(context)
            val def = precondition.toPrecondition(context, paramsSchema)

            val existing = targetPreconditions[id]
            if (existing == null) {
                targetPreconditions[id] = PreconditionState(def, null)
            }
        }
    }

    /**
     * Collects definitions of value preconditions and adds them to the target map if they don't
     * already exist.
     *
     * @param preconditions The list of value preconditions to collect.
     * @param paramsSchema The parameters schema map.
     * @param targetPreconditions The map to accumulate the precondition states.
     */
    private fun collectValuePreconditionDefinitionsOnly(
        preconditions: List<ValuePrecondition<*>>,
        paramsSchema: ParametersSchemaMap?,
        targetPreconditions: MutableMap<String, PreconditionState>,
    ) {
        preconditions.forEach { precondition ->
            val id = precondition.getKey(context)
            val def = precondition.toPrecondition(context, paramsSchema)

            val existing = targetPreconditions[id]
            if (existing == null) {
                targetPreconditions[id] = PreconditionState(def, null)
            }
        }
    }

    private fun getScreenKeysToProcess(state: GetScreensRequestState): List<String> {
        val hasKeyLessIncludeFilter =
            state.validIncludeFilters.isEmpty() || state.validIncludeFilters.any { it.key == null }
        return if (hasKeyLessIncludeFilter) {
            val allScreenKeys = mutableListOf<String>()
            PreferenceScreenRegistry.apiPreferenceScreenFactories.forEachKey {
                if (it !in state.keyOnlyExcludeFilters) {
                    allScreenKeys.add(it)
                }
            }
            allScreenKeys.sorted()
        } else {
            state.validIncludeFilters
                .map { it.key!! }
                .filter {
                    PreferenceScreenRegistry.apiPreferenceScreenFactories[it] != null &&
                        it !in state.keyOnlyExcludeFilters
                }
                .distinct()
                .sorted()
        }
    }

    private data class ScreenProcessedResult(
        val screenKey: String,
        val screens: Set<ScreenDefinitionResponse>,
        val preferences: Set<PreferenceState>,
        val typeSpecs: Set<TypeSpecState>,
        val preconditions: Map<String, PreconditionState>,
    )

    /**
     * Processes a list of screen keys starting from a specific index, accumulating results in the
     * request state until the page size limit is exceeded (unless ignored).
     *
     * @param state The current request state to accumulate results.
     * @param keysToProcess The sorted list of screen keys to process.
     * @param startIndex The index in [keysToProcess] to start from.
     * @return A [ProcessResult] containing the next index to process and the last processed key.
     */
    private suspend fun processScreensUntilLimit(
        state: GetScreensRequestState,
        keysToProcess: List<String>,
        startIndex: Int,
        screenKeyResults: MutableMap<String, Int>,
    ): ProcessResult {
        var lastProcessedKey: String? = null
        var nextIndex = startIndex

        val maxParallelism =
            try {
                Settings.Global.getInt(
                    context.contentResolver,
                    SETTING_MAX_PARALLELISM,
                    DEFAULT_MAX_PARALLELISM,
                )
            } catch (e: Throwable) {
                DEFAULT_MAX_PARALLELISM
            }
        val perScreenTimeout =
            if (state.request.overwritePerScreenTimeout != null) {
                state.request.overwritePerScreenTimeout.milliseconds
            } else {
                getDefaultPerScreenTimeout()
            }
        val maxExecutionTime =
            try {
                Settings.Global.getLong(
                    context.contentResolver,
                    SETTING_MAX_EXECUTION_TIME_MS,
                    DEFAULT_MAX_EXECUTION_TIME_MS,
                ).milliseconds
            } catch (e: Throwable) {
                DEFAULT_MAX_EXECUTION_TIME_MS.milliseconds
            }
        val logAppFunctionTime =
            try {
                Settings.Global.getInt(
                    context.contentResolver,
                    SETTING_LOG_APPFUNCTION_TIME,
                    DEFAULT_LOG_APPFUNCTION_TIME,
                ) == 1
            } catch (e: Throwable) {
                DEFAULT_LOG_APPFUNCTION_TIME == 1
            }
        val remainingKeys = keysToProcess.subList(startIndex, keysToProcess.size)
        val semaphore = Semaphore(maxParallelism)
        var deferredList = emptyList<Pair<String, Deferred<ScreenProcessedResult?>>>()
        val timeLogs = ConcurrentHashMap<String, Long>()

        val startTimeAll = SystemClock.elapsedRealtime()
        val timedOut =
            withTimeoutOrNull(maxExecutionTime) {
                supervisorScope {
                    deferredList =
                        remainingKeys.map { screenKey ->
                            screenKey to
                                async {
                                    var executionTime = -1L
                                    try {
                                        semaphore.withPermit {
                                            val startTime = SystemClock.elapsedRealtime()
                                            try {
                                                val tempScreens =
                                                    mutableSetOf<ScreenDefinitionResponse>()
                                                val tempPreferences =
                                                    mutableSetOf<PreferenceState>()
                                                val tempTypeSpecs =
                                                    mutableSetOf<TypeSpecState>()
                                                val tempPreconditions =
                                                    mutableMapOf<String, PreconditionState>()

                                                val result =
                                                    timeoutRunner.runWithTimeout(perScreenTimeout) {
                                                        state.processScreenKey(
                                                            screenKey,
                                                            tempScreens,
                                                            tempPreferences,
                                                            tempTypeSpecs,
                                                            tempPreconditions,
                                                        )
                                                    }

                                                when (result) {
                                                    is ScreenTimeoutResult.Success -> {
                                                        if (result.value) {
                                                            val hasFailedPrecondition =
                                                                tempPreconditions.values.any { pState ->
                                                                    pState.instances?.any { !it.allowed } == true
                                                                }
                                                            screenKeyResults[screenKey] =
                                                                if (hasFailedPrecondition) {
                                                                    SettingsApiResult.PRECONDITION_FAILED
                                                                } else {
                                                                    SettingsApiResult.SUCCESS
                                                                }
                                                            ScreenProcessedResult(
                                                                screenKey,
                                                                tempScreens,
                                                                tempPreferences,
                                                                tempTypeSpecs,
                                                                tempPreconditions,
                                                            )
                                                        } else {
                                                            screenKeyResults[screenKey] = SettingsApiResult.NOT_FOUND
                                                            null
                                                        }
                                                    }
                                                    is ScreenTimeoutResult.TimedOut -> {
                                                        Log.e(
                                                            TAG,
                                                            "Timed out processing screen: $screenKey, with timeout ${perScreenTimeout.inWholeMilliseconds}ms",
                                                        )
                                                        if (logAppFunctionTime) {
                                                            timeLogs[screenKey] = -1L
                                                        }
                                                        screenKeyResults[screenKey] = SettingsApiResult.TIMEOUT
                                                        null
                                                    }
                                                    is ScreenTimeoutResult.Failure -> {
                                                        Log.e(TAG, "Failed to process screen $screenKey", result.cause)
                                                        screenKeyResults[screenKey] = SettingsApiResult.FAILED
                                                        null
                                                    }
                                                }
                                            } finally {
                                                executionTime = SystemClock.elapsedRealtime() - startTime
                                            }
                                        }
                                    } finally {
                                        if (logAppFunctionTime && !timeLogs.containsKey(screenKey)) {
                                            if (executionTime == -1L) {
                                                Log.e(TAG, "executionTime is -1 for screen: $screenKey")
                                                timeLogs[screenKey] = -1L
                                            } else {
                                                timeLogs[screenKey] = executionTime
                                            }
                                        }
                                    }
                                }
                        }
                    try {
                        deferredList.map { it.second }.awaitAll()
                    } catch (e: Exception) {
                        Log.w(TAG, "Some tasks failed during awaitAll", e)
                    }
                }
            } == null

        if (timedOut) {
            Log.w(TAG, "Max execution time of $maxExecutionTime exceeded.")
        }

        if (logAppFunctionTime) {
            val totalTime = SystemClock.elapsedRealtime() - startTimeAll
            Log.d(TAG, "AppFunction took ${totalTime}ms")
            timeLogs.entries
                .sortedByDescending { if (it.value == -1L) Long.MAX_VALUE else it.value }
                .forEach { entry ->
                    val timeStr = if (entry.value == -1L) "timed out" else "${entry.value}ms"
                    Log.d(TAG, "Screen ${entry.key} took $timeStr")
                }
        }

        for ((screenKey, deferred) in deferredList) {
            if (deferred.isCompleted && !deferred.isCancelled) {
                val result =
                    try {
                        deferred.getCompleted()
                    } catch (e: Exception) {
                        Log.e(TAG, "Failed to get result for screen: $screenKey", e)
                        null
                    }
                if (result != null) {
                    val wouldExceed =
                        !state.request.ignorePageLimit &&
                            exceedsBinderLimitForScreens(
                                state.pageScreens + result.screens,
                                state.pagePreferences + result.preferences,
                                state.pageTypeSpecs + result.typeSpecs,
                                state.pagePreconditions.values.toSet() +
                                    result.preconditions.values.toSet(),
                            )

                    if (!wouldExceed) {
                        state.pageScreens.addAll(result.screens)
                        state.pagePreferences.addAll(result.preferences)
                        state.pageTypeSpecs.addAll(result.typeSpecs)
                        state.mergePreconditions(result.preconditions)
                        lastProcessedKey = result.screenKey
                        nextIndex++
                    } else {
                        break
                    }
                } else {
                    nextIndex++
                }
            } else {
                break
            }
        }

        return ProcessResult(nextIndex, lastProcessedKey)
    }

    private fun getDefaultPerScreenTimeout(): Duration =
        try {
            Settings.Global.getLong(
                context.contentResolver,
                SETTING_PER_SCREEN_TIMEOUT_MS,
                DEFAULT_PER_SCREEN_TIMEOUT_MS,
            ).milliseconds
        } catch (e: Throwable) {
            DEFAULT_PER_SCREEN_TIMEOUT_MS.milliseconds
        }

    private fun exceedsBinderLimitForScreens(
        screens: Set<ScreenDefinitionResponse>,
        preferences: Set<PreferenceState>,
        typeSpecs: Set<TypeSpecState>,
        preconditions: Set<PreconditionState>,
    ): Boolean {
        // TODO b/507809405
        return screens.size >= 1000 || preferences.size >= 1000
    }

    private fun getFinalTypeSpecsForScreens(
        request: GetScreensRequest,
        pageTypeSpecs: Set<TypeSpecState>,
    ): Set<TypeSpecState> {
        return if (request.includeDynamicData || request.includePreconditionsInstanceDataForMetadata) {
            pageTypeSpecs
        } else {
            pageTypeSpecs.map { it.copy(instances = emptySet()) }.toSet()
        }
    }

    private fun getStartIndexForScreens(
        pageToken: String?,
        currentChecksum: Int,
        matchedScreenKeys: List<String>,
    ): Int {
        if (pageToken == null) return 0
        val decodedToken =
            PageTokenData.deserialize(pageToken)
                ?: run {
                    throw IllegalArgumentException("Malformed pageToken received: $pageToken.")
                }
        if (decodedToken.checksum != currentChecksum) {
            throw IllegalArgumentException(
                "Filters changed since the last request. Page token is invalid. Restart query without page token."
            )
        }
        val idx = matchedScreenKeys.indexOfFirst { it > decodedToken.lastKey }
        return if (idx == -1) matchedScreenKeys.size else idx
    }

    private fun emptyPreferencesResponse() =
        GetPreferencesResponse(
            preferences = emptySet(),
            typeSpecs = emptySet(),
            preconditions = emptySet(),
        )

    private fun getKeysToProcess(
        state: RequestState,
        prefToScreenMap: Map<String, String>,
    ): List<String> {
        val allPrefKeys = prefToScreenMap.keys.sorted()
        val hasFiltersWhichCanAffectAllKeys =
            state.validIncludeFilters.isEmpty() || state.validIncludeFilters.any { it.key == null }
        return if (hasFiltersWhichCanAffectAllKeys) {
            allPrefKeys
        } else {
            state.validIncludeFilters
                .map { it.key!! }
                .filter { it in prefToScreenMap && it !in state.keyOnlyExcludeFilters }
                .distinct()
                .sorted()
        }
    }

    /**
     * Result of processing a batch of preference keys.
     *
     * @property nextIndex The index of the next key to process in the list.
     * @property lastProcessedKey The key of the last successfully processed preference, used as the
     *   cursor for the next page token.
     */
    private data class ProcessResult(val nextIndex: Int, val lastProcessedKey: String?)

    /**
     * Processes preference keys starting from [startIndex] until the Binder transaction limit is
     * reached or all keys are processed.
     *
     * @param state The current request state containing caches and accumulated page data.
     * @param keysToProcess The sorted list of preference keys to evaluate.
     * @param startIndex The index in [keysToProcess] to start processing from.
     * @param prefToScreenMap Mapping from preference key to its containing screen key.
     * @return A [ProcessResult] indicating progress.
     */
    private suspend fun processKeysUntilLimit(
        state: RequestState,
        keysToProcess: List<String>,
        startIndex: Int,
        prefToScreenMap: Map<String, String>,
        preferenceKeyResults: MutableMap<String, Int>,
    ): ProcessResult {
        var lastProcessedKey: String? = null
        var nextIndex = startIndex

        while (nextIndex < keysToProcess.size) {
            val prefKey = keysToProcess[nextIndex]

            val tempPreferences = mutableSetOf<PreferenceState>()
            val tempTypeSpecs = mutableSetOf<TypeSpecState>()
            val tempPreconditions = mutableMapOf<String, PreconditionState>()

            val processed =
                state.processPreferenceKey(
                    prefKey,
                    prefToScreenMap,
                    tempPreferences,
                    tempTypeSpecs,
                    tempPreconditions,
                    preferenceKeyResults,
                )

            if (processed) {
                val wouldExceed =
                    exceedsBinderLimit(
                        state.pagePreferences + tempPreferences,
                        state.pageTypeSpecs + tempTypeSpecs,
                        tempPreconditions.values.toSet(),
                    )

                if (!wouldExceed) {
                    state.pagePreferences.addAll(tempPreferences)
                    state.pageTypeSpecs.addAll(tempTypeSpecs)
                    state.mergePreconditions(tempPreconditions)
                    lastProcessedKey = prefKey
                    nextIndex++
                } else {
                    break
                }
            } else {
                nextIndex++
            }
        }
        return ProcessResult(nextIndex, lastProcessedKey)
    }

    /**
     * Generates the page token for the next page of results.
     *
     * @param nextIndex The index of the next key to process.
     * @param totalKeys The total number of keys to process.
     * @param lastProcessedKey The last key processed in the current batch.
     * @param checksum The checksum of the filters used for this request.
     * @return A serialized page token String, or `null` if all keys have been processed (i.e., we
     *   reached the end of the list).
     */
    private fun getNextPageToken(
        nextIndex: Int,
        totalKeys: Int,
        lastProcessedKey: String?,
        checksum: Int,
    ): String? {
        return if (nextIndex < totalKeys && lastProcessedKey != null) {
            PageTokenData(lastProcessedKey, checksum).serialize()
        } else {
            null
        }
    }

    private fun getFinalTypeSpecs(
        request: GetPreferencesRequest,
        pageTypeSpecs: Set<TypeSpecState>,
    ): Set<TypeSpecState> {
        return pageTypeSpecs
    }

    private fun getValidFilters(filters: Set<GetFilter>): Set<GetFilter> {
        return filters
            .filter { filter ->
                val hasKey = filter.key != null
                val hasTag = filter.tag != null
                val hasParams = filter.parametersMaps.isNotEmpty()

                if (!hasKey && hasParams) return@filter false
                if (hasKey && hasTag) return@filter false

                true
            }
            .toSet()
    }

    /**
     * Resolves the starting index for pagination.
     *
     * @param pageToken The page token from the request. A `null` value indicates that we are
     *   requesting the first page (starting from index 0).
     * @param currentChecksum The expected checksum of the filters, used to detect changes between
     *   pages.
     * @param matchedPrefKeys The list of keys that matched the filters.
     * @return The index in [matchedPrefKeys] to start processing from.
     */
    private fun getStartIndex(
        pageToken: String?,
        currentChecksum: Int,
        matchedPrefKeys: List<String>,
    ): Int {
        if (pageToken == null) return 0
        val pageTokenData =
            PageTokenData.deserialize(pageToken)
                ?: run {
                    throw IllegalArgumentException("Malformed pageToken received: $pageToken.")
                }
        if (pageTokenData.checksum != currentChecksum) {
            throw IllegalArgumentException(
                "Filters changed since the last request. Page token is invalid. Restart query without page token."
            )
        }
        val idx = matchedPrefKeys.indexOfFirst { it > pageTokenData.lastKey }
        return if (idx == -1) matchedPrefKeys.size else idx
    }

    override suspend fun getTypeSpecs(
        request: GetTypeSpecsRequest,
        callingPid: Int,
        callingUid: Int,
    ): GetTypeSpecsResponse {
        val resolvedCallerSource = resolveCallerSource()
        val startTime = SystemClock.elapsedRealtime()
        val screenKeys = request.filter.mapNotNull { it.screenKey }
        val preferenceKeys = request.filter.mapNotNull { it.preferenceKey ?: it.key }
        var resultCode = SettingsApiResult.SUCCESS
        try {
            checkPermission(readPermissionChecker, request, callingPid, callingUid)

            return usePreferenceHierarchyScope {
                val apiContext = PreferenceScreenRegistry.apiContextGenerator(context)
                val resolver = TypeSpecsResolver(context, apiContext)
                val resolvedSpecs = resolver.resolve(request, this)
                GetTypeSpecsResponse(resolvedSpecs)
            }
        } catch (e: SecurityException) {
            resultCode = SettingsApiResult.PERMISSION_DENIED
            throw e
        } catch (e: IllegalArgumentException) {
            resultCode = SettingsApiResult.INVALID_ARGUMENT
            throw e
        } catch (e: TimeoutCancellationException) {
            resultCode = SettingsApiResult.TIMEOUT
            throw e
        } catch (e: CancellationException) {
            resultCode = SettingsApiResult.CANCELLED
            throw e
        } catch (e: Exception) {
            resultCode = SettingsApiResult.FAILED
            throw e
        } finally {
            val latencyMs = SystemClock.elapsedRealtime() - startTime
            metricsLogger?.logOperation(
                callerSource = resolvedCallerSource,
                callingUid = callingUid,
                operationType = SettingsApiOperationType.GET_TYPE_SPECS,
                screenKeys = screenKeys,
                preferenceKeys = preferenceKeys,
                result = resultCode,
                latencyMs = latencyMs,
            )
        }
    }

    internal class PermissionDeniedException(message: String = "Permission denied") :
        SecurityException(message)

    private fun <T> checkPermission(
        checker: ApiPermissionChecker<T>,
        request: T,
        callingPid: Int,
        callingUid: Int
    ) {
        val app = (context.applicationContext as? Application) ?: (context as? Application)
        if (app == null || !checker.hasPermission(app, callingPid, callingUid, request)) {
            throw PermissionDeniedException()
        }
    }

    private fun mapSetResultStatusToApiResult(status: Int): Int =
        when (status) {
            SetResult.STATUS_SUCCESS -> SettingsApiResult.SUCCESS
            SetResult.STATUS_FAILURE_PRECONDITION_NOT_MET -> SettingsApiResult.PRECONDITION_FAILED
            SetResult.STATUS_FAILURE_PERMISSION_DENIED -> SettingsApiResult.PERMISSION_DENIED
            SetResult.STATUS_FAILURE_TIMEOUT -> SettingsApiResult.TIMEOUT
            else -> SettingsApiResult.FAILED
        }

    override suspend fun setPreferences(
        request: SetPreferencesRequest,
        callingPid: Int,
        callingUid: Int
    ): SetPreferencesResult {
        val resolvedCallerSource = resolveCallerSource()
        val startTime = SystemClock.elapsedRealtime()
        val requestedKeys = request.requests.map { it.preferenceKey }
        val results = ArrayList<SetResult>(request.requests.size)
        var topLevelExceptionResult: Int? = null

        try {
            if (request.requests.isEmpty()) {
                return SetPreferencesResult(emptyList())
            }

            try {
                checkPermission(writePermissionChecker, request, callingPid, callingUid)
            } catch (e: PermissionDeniedException) {
                val deniedResults =
                    request.requests.map { req ->
                        SetResult(
                            req.preferenceKey,
                            SetResult.STATUS_FAILURE_PERMISSION_DENIED,
                            e.message
                        )
                    }
                results.addAll(deniedResults)
                return SetPreferencesResult(deniedResults)
            } catch (e: Exception) {
                val failureReason = if (e.message.isNullOrBlank()) {
                    e.javaClass.simpleName
                } else {
                    "${e.javaClass.simpleName}: ${e.message}"
                }

                val errorResults =
                    request.requests.map { req ->
                        SetResult(
                            req.preferenceKey,
                            SetResult.STATUS_FAILURE_INTERNAL_ERROR,
                            failureReason
                        )
                    }
                results.addAll(errorResults)
                return SetPreferencesResult(errorResults)
            }

            val apiContext = PreferenceScreenRegistry.apiContextGenerator(context)

            for (req in request.requests) {
                val result = processSetPreferenceRequest(
                    request = req,
                    apiContext = apiContext,
                    callingPid = callingPid,
                    callingUid = callingUid,
                )
                results.add(result)

                if (request.strategy == SetStrategy.ABORT_ON_FAILURE
                    && result.status != SetResult.STATUS_SUCCESS
                ) {
                    break
                }
            }

            return SetPreferencesResult(results)
        } catch (e: SecurityException) {
            topLevelExceptionResult = SettingsApiResult.PERMISSION_DENIED
            throw e
        } catch (e: IllegalArgumentException) {
            topLevelExceptionResult = SettingsApiResult.INVALID_ARGUMENT
            throw e
        } catch (e: TimeoutCancellationException) {
            topLevelExceptionResult = SettingsApiResult.TIMEOUT
            throw e
        } catch (e: CancellationException) {
            topLevelExceptionResult = SettingsApiResult.CANCELLED
            throw e
        } catch (e: Exception) {
            topLevelExceptionResult = SettingsApiResult.FAILED
            throw e
        } finally {
            val latencyMs = SystemClock.elapsedRealtime() - startTime
            if (topLevelExceptionResult != null) {
                metricsLogger?.logOperation(
                    callerSource = resolvedCallerSource,
                    callingUid = callingUid,
                    operationType = SettingsApiOperationType.SET_PREFERENCES,
                    screenKeys = emptyList(),
                    preferenceKeys = requestedKeys,
                    result = topLevelExceptionResult,
                    latencyMs = latencyMs,
                )
            } else if (results.isNotEmpty()) {
                val groupedResults = results.groupBy { mapSetResultStatusToApiResult(it.status) }
                for ((apiResult, group) in groupedResults) {
                    metricsLogger?.logOperation(
                        callerSource = resolvedCallerSource,
                        callingUid = callingUid,
                        operationType = SettingsApiOperationType.SET_PREFERENCES,
                        screenKeys = emptyList(),
                        preferenceKeys = group.map { it.preferenceKey },
                        result = apiResult,
                        latencyMs = latencyMs,
                    )
                }
            }
        }
    }

    private suspend fun processSetPreferenceRequest(
        request: SetPreferenceRequest,
        apiContext: ApiContext,
        callingPid: Int,
        callingUid: Int,
    ): SetResult {
        val prefKey = request.preferenceKey


        return try {
            val preference =
                PreferenceScreenRegistry.getScreenKeyForPreference(context, prefKey)
                    ?.let { screenKey ->
                        val validatedParams =
                            resolveValidatedParameters(screenKey, request.parametersMap)
                        getScreenInstance(context, screenKey, validatedParams, apiContext)
                                as? PreferencesApiScreen
                    }
                    ?.preferences
                    ?.firstOrNull { it.key == prefKey }
                    ?: return SetResult(
                        request.preferenceKey,
                        SetResult.STATUS_FAILURE_UNKNOWN,
                        "Preference key not found"
                    )

            validateWriteAccess(
                preference = preference,
                requestValue = request.value,
                callingPid = callingPid,
                callingUid = callingUid,
                apiContext = apiContext,
            )
            writeToStorage(preference, request.value, apiContext)
            SetResult(request.preferenceKey, SetResult.STATUS_SUCCESS)
        } catch (e: WriteValidationException) {
            val status = when (e) {
                is WriteValidationException.WriteNotSupported,
                is WriteValidationException.SensitivityDenied,
                is WriteValidationException.PermissionsDenied ->
                    SetResult.STATUS_FAILURE_PERMISSION_DENIED

                is WriteValidationException.PreconditionDisallowed,
                is WriteValidationException.ValuePreconditionDisallowed,
                is WriteValidationException.UnsupportedValue,
                is WriteValidationException.InvalidParameters,
                is WriteValidationException.NonParameterizedScreen ->
                    SetResult.STATUS_FAILURE_PRECONDITION_NOT_MET
            }

            SetResult(request.preferenceKey, status, e.message)
        } catch (e: Exception) {
            val failureReason = if (e.message.isNullOrBlank()) {
                e.javaClass.simpleName
            } else {
                "${e.javaClass.simpleName}: ${e.message}"
            }
            SetResult(
                request.preferenceKey,
                SetResult.STATUS_FAILURE_INTERNAL_ERROR,
                failureReason
            )
        }
    }

    private fun resolveValidatedParameters(
        screenKey: String,
        parametersMap: ParametersMap?
    ): ValidatedKeyParameters {
        val schema = PreferenceScreenRegistry.getScreenParametersSchema(screenKey)

        if (schema == null) {
            if (parametersMap != null && parametersMap.params.isNotEmpty()) {
                throw WriteValidationException.NonParameterizedScreen(screenKey)
            }
            return ValidatedKeyParameters.EMPTY
        }

        val stringMap = parametersMap?.toStringMap() ?: emptyMap()
        return try {
            schema.prepare(stringMap)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to prepare parameters for screen $screenKey", e)
            throw WriteValidationException.InvalidParameters(screenKey)
        }
    }

    private fun getRawValue(value: BasicValue): Any? {
        return when (value) {
            is BasicValue.BooleanValue -> value.value
            is BasicValue.IntValue -> value.value
            is BasicValue.StringValue -> value.value
            is BasicValue.DoubleValue -> value.value
            is BasicValue.LongValue -> value.value
            else -> null
        }
    }

    private fun validateReadAccess(
        metadata: PreferenceMetadata,
        callingPid: Int,
        callingUid: Int,
        apiContext: ApiContext,
    ): Boolean {
        if (metadata is ApiPreference<*, *>) {
            val readPermit =
                metadata.evalReadPermit(context, apiContext, callingPid, callingUid)
            return readPermit == ReadWritePermit.ALLOW
        } else {
            Log.e(TAG, "Preference with key ${metadata.key} is not an ApiPreference")
            return false
        }
    }

    private fun isAllowedBySensitivity(preference: ApiPreference<*, *>): Boolean {
        val isDebuggable = AppUtils.isDebuggable()
        val hasUnknownSensitivitySettings =
            Settings.Global.getInt(
                context.contentResolver,
                "com.android.settings.UNKNOWN_SENSITIVITY_IS_AVAILABLE",
                0,
            ) == 1

        return !(preference.sensitivityLevel == SensitivityLevel.DEEP_LINK_ONLY ||
            preference.sensitivityLevel == SensitivityLevel.REQUIRES_CONFIRMATION ||
            (preference.sensitivityLevel == SensitivityLevel.DO_NOT_EXPOSE &&
                    !(isDebuggable && hasUnknownSensitivitySettings)))
    }

    private suspend fun validateWriteAccess(
        preference: ApiPreference<*, *>,
        requestValue: BasicValue,
        callingPid: Int,
        callingUid: Int,
        apiContext: ApiContext,
    ) {
        if (!isAllowedBySensitivity(preference)) {
            throw WriteValidationException.SensitivityDenied(preference.key)
        }

        if (!preference.getWritePermissions(context)
                .check(context, callingPid, callingUid)
        ) {
            throw WriteValidationException.PermissionsDenied(preference.key)
        }

        if (!preference.supportsWrite) {
            throw WriteValidationException.WriteNotSupported(preference.key)
        }

        val opContext = preference.getApiOperationContext(context, apiContext)

        val preconditionResult = preference.evaluatePreconditions(
            context,
            apiContext,
            preference.set?.preconditions ?: emptyList()
        )
        if (preconditionResult is Disallowed) {
            val failureReason = preconditionResult.getReason(context)
            throw WriteValidationException.PreconditionDisallowed(preference.key, failureReason)
        }

        val rawValue = getRawValue(requestValue)
            ?: throw WriteValidationException.UnsupportedValue(preference.key)

        val valuePreconditions = preference.set?.valuePreconditions ?: emptyList()
        for (valPrecondition in valuePreconditions) {
            val result = (valPrecondition as ValuePrecondition<Any>).evaluate(opContext, rawValue)
            if (result is Disallowed) {
                val failureReason = result.getReason(context)
                throw WriteValidationException.ValuePreconditionDisallowed(
                    preference.key,
                    failureReason
                )
            }
        }
    }

    internal sealed class WriteValidationException(message: String) : SecurityException(message) {
        class WriteNotSupported(key: String) :
            WriteValidationException("Set is not supported for preference $key")

        class PreconditionDisallowed(key: String, val reason: String) :
            WriteValidationException("Failing precondition for preference $key with: $reason")

        class ValuePreconditionDisallowed(key: String, val reason: String) :
            WriteValidationException("Failing value precondition for preference $key with: $reason")

        class SensitivityDenied(key: String) :
            WriteValidationException("Set unavailable for preference $key due to sensitivity level restrictions")

        class PermissionsDenied(key: String) :
            WriteValidationException("Set unavailable for preference $key due to required permissions")

        class UnsupportedValue(key: String) :
            WriteValidationException("Unsupported or invalid value provided for preference $key")

        class InvalidParameters(val screenKey: String) :
            WriteValidationException("Failed to prepare parameters for screen $screenKey")

        class NonParameterizedScreen(val screenKey: String) :
            WriteValidationException("Parameters provided for non-parameterized screen $screenKey")
    }

    private fun writeToStorage(
        preference: ApiPreference<*, *>,
        requestValue: BasicValue,
        apiContext: ApiContext
    ) {
        val prefKey = preference.key
        val storage = preference.getStorage(context, apiContext)
        when (requestValue) {
            is BasicValue.BooleanValue -> storage.setBoolean(prefKey, requestValue.value)
            is BasicValue.IntValue -> storage.setInt(prefKey, requestValue.value)
            is BasicValue.StringValue -> storage.setString(prefKey, requestValue.value)

            // TODO(b/545555747): Add a getter/setter for Double type
            is BasicValue.DoubleValue -> storage.setFloat(prefKey, requestValue.value.toFloat())

            is BasicValue.LongValue -> storage.setLong(prefKey, requestValue.value)
            else -> {}
        }
    }

    private data class StaticMetadataResult(
        val staticEvalParams: ValidatedKeyParameters,
        val firstScreenMetadata: PreferenceScreenMetadata,
        val staticMetadata: PreferenceMetadata,
        val tags: Set<String>,
    )

    /**
     * Holds the state for a single `getPreferences` request.
     *
     * This class acts as a container for request-scoped caches, accumulated results for the current
     * page, and parsed filters.
     */
    private inner class RequestState(
        val apiContext: ApiContext,
        val scope: CoroutineScope,
        val request: GetPreferencesRequest,
        val typeSpecGenerator: TypeSpecGenerator,
        val preconditionEvaluator: PreconditionEvaluator,
        val callingPid: Int,
        val callingUid: Int,
    ) {
        val screenCache = mutableMapOf<ScreenInstanceReference, PreferenceScreenMetadata?>()
        val prefMetadataCache =
            mutableMapOf<ScreenInstanceReference, Map<String, PreferenceMetadata>>()
        val screenParamsCache = mutableMapOf<ScreenKey, Set<ValidatedKeyParameters>>()

        // Accumulators for the data collected for the current page of the response
        val pagePreferences = mutableSetOf<PreferenceState>()
        val pageTypeSpecs = mutableSetOf<TypeSpecState>()
        val pagePreconditions = mutableMapOf<String, PreconditionState>()

        // Categorized Filters
        val validIncludeFilters = getValidFilters(request.includeFilters)
        val validExcludeFilters = getValidFilters(request.excludeFilters)

        val includeKeyFilters = validIncludeFilters.filter { it.key != null }
        val includeTagFilters = validIncludeFilters.filter { it.key == null && it.tag != null }
        val excludeKeyFilters = validExcludeFilters.filter { it.key != null }
        val excludeTagFilters = validExcludeFilters.filter { it.key == null && it.tag != null }

        val keyOnlyExcludeFilters =
            excludeKeyFilters
                .filter { it.tag == null && it.parametersMaps.isEmpty() }
                .mapNotNull { it.key }
                .toSet()

        /**
         * Merges a map of new preconditions into the request-scoped [pagePreconditions] map.
         *
         * If a precondition key already exists, its instances are combined.
         */
        fun mergePreconditions(newPreconditions: Map<String, PreconditionState>) {
            for ((id, newState) in newPreconditions) {
                val existing = pagePreconditions[id]
                if (existing == null) {
                    pagePreconditions[id] = newState
                } else {
                    val mergedInstances =
                        if (existing.instances != null && newState.instances != null) {
                            existing.instances + newState.instances
                        } else {
                            existing.instances ?: newState.instances
                        }
                    pagePreconditions[id] = PreconditionState(existing.definition, mergedInstances)
                }
            }
        }

        /**
         * Processes a single preference key, resolving its metadata, types, and preconditions.
         *
         * If the key matches include/exclude filters, it is evaluated and added to target
         * collections.
         *
         * @param prefKey The preference key to process.
         * @param prefToScreenMap Mapping from preference key to screen key.
         * @param targetPreferences Output set to add resolved preference state.
         * @param targetTypeSpecs Output set to add resolved type specs.
         * @param targetPreconditions Output map to add resolved preconditions.
         * @return `true` if the preference was successfully processed, `false` if skipped.
         */
        suspend fun processPreferenceKey(
            prefKey: String,
            prefToScreenMap: Map<String, String>,
            targetPreferences: MutableSet<PreferenceState>,
            targetTypeSpecs: MutableSet<TypeSpecState>,
            targetPreconditions: MutableMap<String, PreconditionState>,
            preferenceKeyResults: MutableMap<String, Int>? = null,
        ): Boolean {
            val screenKey = prefToScreenMap[prefKey] ?: run {
                preferenceKeyResults?.put(prefKey, SettingsApiResult.NOT_FOUND)
                return false
            }

            val matchingKeyFilters = includeKeyFilters.filter { it.key == prefKey }

            val staticMetadataResult = resolveStaticMetadata(screenKey, prefKey) ?: run {
                preferenceKeyResults?.put(prefKey, SettingsApiResult.NOT_FOUND)
                return false
            }

            val matchingTagFilters = includeTagFilters.filter {
                staticMetadataResult.tags.contains(it.tag)
            }
            val matchingFilters = matchingKeyFilters + matchingTagFilters

            if (matchingFilters.isEmpty() && validIncludeFilters.isNotEmpty()) {
                return false
            }

            // Check if it is excluded by exclude filters
            val matchingKeyExcludes = excludeKeyFilters.filter { it.key == prefKey }
            val matchingTagExcludes = excludeTagFilters.filter {
                staticMetadataResult.tags.contains(it.tag)
            }
            val matchingExcludes = matchingKeyExcludes + matchingTagExcludes

            val isExcludedByFilter = matchingExcludes.any { it.parametersMaps.isEmpty() }
            if (isExcludedByFilter) {
                return false
            }

            val paramsToEvaluate =
                resolveParamsToEvaluate(screenKey, prefKey, staticMetadataResult.tags)
            if (paramsToEvaluate.isEmpty()) {
                Log.d(
                    TAG,
                    "resolvePreference: No parameters to evaluate for key $prefKey on screen $screenKey",
                )
                preferenceKeyResults?.put(prefKey, SettingsApiResult.NOT_FOUND)
                return false
            }

            val prefDef = resolveDefinition(screenKey, staticMetadataResult, targetTypeSpecs)

            val instances =
                if (request.dynamicDataIncluded) {
                    evaluateInstances(
                        screenKey,
                        prefKey,
                        paramsToEvaluate,
                        staticMetadataResult,
                        prefDef,
                        targetTypeSpecs,
                        targetPreconditions,
                    )
                } else {
                    if (request.preconditionsIncluded) {
                        collectPreconditionDefinitions(
                            screenKey,
                            staticMetadataResult,
                            prefDef,
                            targetTypeSpecs,
                            targetPreconditions,
                        )
                    }
                    null
                }

            if (preferenceKeyResults != null) {
                val hasDisallowedPrecondition = targetPreconditions.values.any { pState ->
                    pState.instances?.any { !it.allowed } == true
                }
                if (hasDisallowedPrecondition) {
                    preferenceKeyResults[prefKey] = SettingsApiResult.PRECONDITION_FAILED
                } else {
                    preferenceKeyResults[prefKey] = SettingsApiResult.SUCCESS
                }
            }

            targetPreferences.add(PreferenceState(prefDef, instances))
            return true
        }

        private fun isParamExcluded(
            prefKey: String,
            tags: Set<String>,
            validatedParams: ValidatedKeyParameters,
        ): Boolean {
            val matchingKeyExcludes = excludeKeyFilters.filter { it.key == prefKey }

            if (matchingKeyExcludes.isEmpty()) {
                return false
            }

            return matchingKeyExcludes.any { filter ->
                filter.parametersMaps.isEmpty() ||
                    filter.parametersMaps.any { paramsMap ->
                        paramsMap.toStringMap() == validatedParams.values
                    }
            }
        }

        suspend fun resolveStaticMetadata(
            screenKey: ScreenKey,
            prefKey: String,
        ): StaticMetadataResult? {
            val staticEvalParams = getStaticEvalParams(screenKey, prefKey) ?: return null

            val firstCacheKey = Pair(screenKey, staticEvalParams)
            val firstScreenMetadata =
                screenCache.getOrPut(firstCacheKey) {
                    val metadata =
                        getScreenInstance(context, screenKey, staticEvalParams, apiContext)
                    if (metadata != null && metadata.isExposable(context)) metadata else null
                } ?: return null

            val firstPrefMetadataMap =
                prefMetadataCache.getOrPut(firstCacheKey) {
                    val map = mutableMapOf<String, PreferenceMetadata>()
                    firstScreenMetadata
                        .getPreferenceHierarchy(context, scope)
                        .forEachRecursivelyAsync { node ->
                            val metadata = node.metadata
                            if (
                                metadata.isExposable(context) &&
                                    metadata !is PreferenceScreenMetadata
                            ) {
                                map[metadata.key] = metadata
                            }
                        }
                    map
                }
            val staticMetadata =
                firstPrefMetadataMap[prefKey]
                    ?: run {
                        Log.w(
                            TAG,
                            "resolveStaticMetadata: Preference metadata not found for key $prefKey on screen $screenKey",
                        )
                        return null
                    }
            val tags = staticMetadata.tags(context).toSet()
            return StaticMetadataResult(staticEvalParams, firstScreenMetadata, staticMetadata, tags)
        }

        /**
         * Resolves the list of key parameters that need to be evaluated for a given preference.
         *
         * This method checks the include filters to determine if we should evaluate all parameter
         * combinations for the screen or only a specific subset defined by the filters.
         *
         * @param screenKey The key of the screen containing the preference.
         * @param prefKey The key of the preference.
         * @param tags The tags associated with the preference.
         * @return A set of [ValidatedKeyParameters] to evaluate.
         */
        suspend fun resolveParamsToEvaluate(
            screenKey: ScreenKey,
            prefKey: String,
            tags: Set<String>,
        ): Set<ValidatedKeyParameters> {
            val matchingKeyFilters = includeKeyFilters.filter { it.key == prefKey }

            val hasAllowAll =
                matchingKeyFilters.isEmpty() ||
                    matchingKeyFilters.any { filter -> filter.parametersMaps.isEmpty() }

            val rawParams =
                if (hasAllowAll) {
                    resolveAllParamsForScreen(screenKey)
                } else {
                    resolveFilteredParams(screenKey, matchingKeyFilters)
                }

            return rawParams.filterTo(mutableSetOf()) { !isParamExcluded(prefKey, tags, it) }
        }

        private fun resolveFilteredParams(
            screenKey: ScreenKey,
            filters: List<GetFilter>,
        ): Set<ValidatedKeyParameters> {
            val keyParamsSchema =
                PreferenceScreenRegistry.getScreenParametersSchema(screenKey) ?: return emptySet()
            return filters
                .flatMap { filter ->
                    filter.parametersMaps.mapNotNull {
                        it.toValidatedKeyParameters(screenKey, keyParamsSchema)
                    }
                }
                .toSet()
        }

        private fun ParametersMap.toValidatedKeyParameters(
            screenKey: ScreenKey,
            schema: KeyParametersSchema,
        ): ValidatedKeyParameters? {
            return try {
                schema.prepare(toStringMap())
            } catch (e: IllegalArgumentException) {
                Log.w(TAG, "Failed to prepare evaluation parameters for screen $screenKey", e)
                null
            }
        }

        suspend fun resolveDefinition(
            screenKey: ScreenKey,
            staticMetadataResult: StaticMetadataResult,
            targetTypeSpecs: MutableSet<TypeSpecState>,
        ): PreferenceDefinition {
            val keyParamsSchema = PreferenceScreenRegistry.getScreenParametersSchema(screenKey)
            val screenParamsSchema =
                keyParamsSchema?.toParametersSchema(
                    context,
                    apiContext,
                    targetTypeSpecs,
                    typeSpecGenerator,
                    request.typeSpecsIncluded,
                )

            return staticMetadataResult.staticMetadata.toDefinition(
                context,
                staticMetadataResult.firstScreenMetadata,
                apiContext,
                targetTypeSpecs,
                typeSpecGenerator,
                screenParamsSchema,
                request.typeSpecsIncluded,
            )
        }

        private suspend fun evaluateAndAccumulatePreconditions(
            preconditions: List<Precondition>,
            opContext: ApiOperationContext,
            params: ParametersMap?,
            screenKey: ScreenKey,
            paramsSchema: ParametersSchemaMap?,
            targetPreconditions: MutableMap<String, PreconditionState>,
        ) {
            preconditions.forEach { precondition ->
                val id = precondition.getKey(context)
                val def = precondition.toPrecondition(context, paramsSchema)

                val filteredInstances =
                    if (request.dynamicDataIncluded && request.preconditionsIncluded) {
                        val result = preconditionEvaluator.evaluate(precondition, opContext)
                        val evaluated =
                            PreconditionInstance(
                                parametersMap = params,
                                allowed = result == Allowed,
                                disallowedReason =
                                    if (result is Disallowed) {
                                        result.getReason(context)
                                    } else {
                                        null
                                    },
                                stabilityLevel =
                                    if (result is Disallowed) {
                                        when (result.stability) {
                                            Stability.STABLE_UNTIL_APK_UPDATE ->
                                                PreconditionStabilityProto.STABLE_UNTIL_APK_UPDATE
                                                    .number
                                            Stability.UNSTABLE ->
                                                PreconditionStabilityProto.UNSTABLE.number
                                        }
                                    } else {
                                        PreconditionStabilityProto.UNSTABLE.number
                                    },
                            )
                        setOf(evaluated)
                    } else {
                        null
                    }

                val existing = targetPreconditions[id]
                if (existing == null) {
                    targetPreconditions[id] = PreconditionState(def, filteredInstances)
                } else {
                    val mergedInstances =
                        if (existing.instances != null && filteredInstances != null) {
                            existing.instances + filteredInstances
                        } else {
                            existing.instances ?: filteredInstances
                        }
                    targetPreconditions[id] = PreconditionState(def, mergedInstances)
                }
            }
        }

        /**
         * Evaluates and retrieves the state for all instances of a preference.
         *
         * "Evaluation" here refers to resolving the dynamic state of the preference for each valid
         * combination of key parameters (represented by [paramsToEvaluate]). For each combination:
         * 1. Resolves the parameter-specific metadata.
         * 2. Validates read access and reads the dynamic value if permitted.
         * 3. Evaluates the associated preconditions (e.g., availability, restrictions) and
         *    accumulates their states.
         *
         * @param screenKey The key of the screen containing the preference.
         * @param prefKey The key of the preference.
         * @param paramsToEvaluate The collection of key parameter combinations to evaluate.
         * @param staticMetadataResult Cache of static metadata resolved for the first instance.
         * @param prefDef The definition of the preference.
         * @param targetTypeSpecs Output set to accumulate resolved type specs.
         * @param targetPreconditions Output map to accumulate resolved precondition states.
         * @return A set of evaluated [PreferenceInstance]s containing resolved values.
         */
        suspend fun evaluateInstances(
            screenKey: ScreenKey,
            prefKey: String,
            paramsToEvaluate: Collection<ValidatedKeyParameters>,
            staticMetadataResult: StaticMetadataResult,
            prefDef: PreferenceDefinition,
            targetTypeSpecs: MutableSet<TypeSpecState>,
            targetPreconditions: MutableMap<String, PreconditionState>,
        ): Set<PreferenceInstance> {
            val instances = mutableSetOf<PreferenceInstance>()
            val keyParamsSchema = PreferenceScreenRegistry.getScreenParametersSchema(screenKey)
            val screenParamsSchema =
                keyParamsSchema?.toParametersSchema(
                    context,
                    apiContext,
                    targetTypeSpecs,
                    typeSpecGenerator,
                    request.typeSpecsIncluded,
                )

            for (validatedParams in paramsToEvaluate) {
                val screenMetadata =
                    resolveScreenMetadata(screenKey, validatedParams, staticMetadataResult)
                        ?: continue
                val metadata =
                    resolvePreferenceMetadata(
                        screenKey,
                        prefKey,
                        validatedParams,
                        screenMetadata,
                        staticMetadataResult,
                    ) ?: continue
                val prefParams = resolvePreferenceParameters(metadata, validatedParams)

                val hasReadAccess = validateReadAccess(metadata, callingPid, callingUid, apiContext)
                val value = if (hasReadAccess) metadata.readValue(context, apiContext) else null
                instances.add(PreferenceInstance(prefParams, value))

                evaluatePreconditionsForPreference(
                    metadata,
                    screenMetadata,
                    validatedParams,
                    prefParams,
                    screenKey,
                    prefDef,
                    screenParamsSchema,
                    targetTypeSpecs,
                    targetPreconditions,
                )
            }
            return instances
        }

        private suspend fun resolveScreenMetadata(
            screenKey: ScreenKey,
            validatedParams: ValidatedKeyParameters,
            staticMetadataResult: StaticMetadataResult,
        ): PreferenceScreenMetadata? {
            return if (validatedParams == staticMetadataResult.staticEvalParams) {
                staticMetadataResult.firstScreenMetadata
            } else {
                val cacheKey = Pair(screenKey, validatedParams)
                screenCache.getOrPut(cacheKey) {
                    val metadata =
                        getScreenInstance(context, screenKey, validatedParams, apiContext)
                    if (metadata != null && metadata.isExposable(context)) metadata else null
                }
            }
        }

        private suspend fun getPreferenceMetadataMap(
            screenKey: ScreenKey,
            validatedParams: ValidatedKeyParameters,
            screenMetadata: PreferenceScreenMetadata,
        ): Map<String, PreferenceMetadata> {
            val cacheKey = Pair(screenKey, validatedParams)
            return prefMetadataCache.getOrPut(cacheKey) {
                val map = mutableMapOf<String, PreferenceMetadata>()
                screenMetadata.getPreferenceHierarchy(context, scope).forEachRecursivelyAsync {
                    node ->
                    val metadata = node.metadata
                    if (
                        metadata.isExposable(context) && metadata !is PreferenceScreenMetadata
                    ) {
                        map[metadata.key] = metadata
                    }
                }
                map
            }
        }

        private suspend fun resolvePreferenceMetadata(
            screenKey: ScreenKey,
            prefKey: String,
            validatedParams: ValidatedKeyParameters,
            screenMetadata: PreferenceScreenMetadata,
            staticMetadataResult: StaticMetadataResult,
        ): PreferenceMetadata? {
            return if (validatedParams == staticMetadataResult.staticEvalParams) {
                staticMetadataResult.staticMetadata
            } else {
                getPreferenceMetadataMap(screenKey, validatedParams, screenMetadata)[prefKey]
            }
        }

        private fun resolvePreferenceParameters(
            metadata: PreferenceMetadata,
            validatedParams: ValidatedKeyParameters,
        ): ParametersMap? {
            val apiParams = (metadata as? ApiPreference<*, *>)?.getParameters()?.values
            if (apiParams != null) {
                return ParametersMap.ofStatic(apiParams)
            }
            if (!validatedParams.isEmpty) {
                return ParametersMap.ofStatic(validatedParams.values)
            }
            return null
        }

        private suspend fun evaluatePreconditionsForPreference(
            metadata: PreferenceMetadata,
            screenMetadata: PreferenceScreenMetadata,
            validatedParams: ValidatedKeyParameters,
            prefParams: ParametersMap?,
            screenKey: ScreenKey,
            prefDef: PreferenceDefinition,
            screenParamsSchema: ParametersSchemaMap?,
            targetTypeSpecs: MutableSet<TypeSpecState>,
            targetPreconditions: MutableMap<String, PreconditionState>,
        ) {
            if (!request.preconditionsIncluded) return

            val opContext =
                ApiOperationContext(
                    context = context,
                    apiContext = apiContext,
                    parameters = validatedParams,
                )
            if (metadata is ApiPreference<*, *>) {
                evaluateAndAccumulatePreconditions(
                    metadata.preconditions,
                    opContext,
                    prefParams,
                    screenKey,
                    prefDef.params,
                    targetPreconditions,
                )
                evaluateAndAccumulatePreconditions(
                    metadata.get.preconditions,
                    opContext,
                    prefParams,
                    screenKey,
                    prefDef.params,
                    targetPreconditions,
                )
                metadata.set?.preconditions?.let {
                    evaluateAndAccumulatePreconditions(
                        it,
                        opContext,
                        prefParams,
                        screenKey,
                        prefDef.params,
                        targetPreconditions,
                    )
                }
            }
            if (screenMetadata is PreferencesApiScreen) {
                evaluateAndAccumulatePreconditions(
                    screenMetadata.screenPreconditions,
                    opContext,
                    prefParams,
                    screenKey,
                    screenParamsSchema,
                    targetPreconditions,
                )
            }
        }

        suspend fun collectPreconditionDefinitions(
            screenKey: ScreenKey,
            staticMetadataResult: StaticMetadataResult,
            prefDef: PreferenceDefinition,
            targetTypeSpecs: MutableSet<TypeSpecState>,
            targetPreconditions: MutableMap<String, PreconditionState>,
        ) {
            val metadata = staticMetadataResult.staticMetadata
            val screenMetadata = staticMetadataResult.firstScreenMetadata
            val keyParamsSchema = PreferenceScreenRegistry.getScreenParametersSchema(screenKey)
            val screenParamsSchema =
                keyParamsSchema?.toParametersSchema(
                    context,
                    apiContext,
                    targetTypeSpecs,
                    typeSpecGenerator,
                    request.typeSpecsIncluded,
                )

            if (metadata is ApiPreference<*, *>) {
                collectPreconditionDefinitionsOnly(
                    metadata.preconditions,
                    prefDef.params,
                    targetPreconditions,
                )
                collectPreconditionDefinitionsOnly(
                    metadata.get.preconditions,
                    prefDef.params,
                    targetPreconditions,
                )
                metadata.set?.preconditions?.let {
                    collectPreconditionDefinitionsOnly(it, prefDef.params, targetPreconditions)
                }
                val valuePreconditions = metadata.set?.valuePreconditions
                if (valuePreconditions != null) {
                    collectValuePreconditionDefinitionsOnly(
                        valuePreconditions,
                        prefDef.params,
                        targetPreconditions,
                    )
                }
            }
            if (screenMetadata is PreferencesApiScreen) {
                collectPreconditionDefinitionsOnly(
                    screenMetadata.screenPreconditions,
                    screenParamsSchema,
                    targetPreconditions,
                )
            }
        }

        private suspend fun getStaticEvalParams(
            screenKey: ScreenKey,
            prefKey: String,
        ): ValidatedKeyParameters? {
            if (!PreferenceScreenRegistry.isParameterized(context, screenKey)) {
                return ValidatedKeyParameters.EMPTY
            }

            screenParamsCache[screenKey]?.firstOrNull()?.let {
                return it
            }

            val keyFilters = includeKeyFilters.filter { it.key == prefKey }
            if (keyFilters.isNotEmpty()) {
                val filterParams = keyFilters.flatMap { it.parametersMaps }
                val hasAllowAll = filterParams.isEmpty() || filterParams.any { it.params.isEmpty() }
                if (!hasAllowAll) {
                    val keyParamsSchema =
                        PreferenceScreenRegistry.getScreenParametersSchema(screenKey)
                    for (paramsMap in filterParams) {
                        try {
                            return keyParamsSchema?.prepare(paramsMap.toStringMap())
                                ?: ValidatedKeyParameters.EMPTY
                        } catch (e: IllegalArgumentException) {
                            Log.w(
                                TAG,
                                "Failed to prepare static parameters for screen $screenKey",
                                e,
                            )
                        }
                    }
                }
            }

            val allParams = resolveAllParamsForScreen(screenKey)
            return allParams.firstOrNull()
        }

        private suspend fun resolveAllParamsForScreen(
            screenKey: ScreenKey
        ): Set<ValidatedKeyParameters> {
            return screenParamsCache.getOrPut(screenKey) {
                val set = mutableSetOf<ValidatedKeyParameters>()
                if (PreferenceScreenRegistry.isParameterized(context, screenKey)) {
                    set.addAll(getParametersFromSchema(context, apiContext, screenKey))
                } else {
                    set.add(ValidatedKeyParameters.EMPTY)
                }
                set
            }
        }
    }

    /**
     * Represents the state of a single [getScreens] request.
     *
     * Holds caches, request filters, and accumulated page responses (screens, preferences, type
     * specs, preconditions) for the current page being constructed.
     */
    private inner class GetScreensRequestState(
        val apiContext: ApiContext,
        val scope: CoroutineScope,
        val request: GetScreensRequest,
        val typeSpecGenerator: TypeSpecGenerator,
        val preconditionEvaluator: PreconditionEvaluator,
        val callingPid: Int,
        val callingUid: Int,
    ) {
        val screenCache =
            ConcurrentHashMap<
                Pair<String, ValidatedKeyParameters>,
                Optional<PreferenceScreenMetadata>,
            >()
        val screenCacheMutex = Mutex()

        val pageScreens = mutableSetOf<ScreenDefinitionResponse>()
        val pagePreferences = mutableSetOf<PreferenceState>()
        val pageTypeSpecs = mutableSetOf<TypeSpecState>()
        val pagePreconditions = mutableMapOf<String, PreconditionState>()

        val validIncludeFilters = getValidFilters(request.includeFilters)
        val validExcludeFilters = getValidFilters(request.excludeFilters)

        val includeKeyFilters = validIncludeFilters.filter { it.key != null }
        val includeTagFilters = validIncludeFilters.filter { it.key == null && it.tag != null }
        val excludeKeyFilters = validExcludeFilters.filter { it.key != null }
        val excludeTagFilters = validExcludeFilters.filter { it.key == null && it.tag != null }

        val keyOnlyExcludeFilters =
            excludeKeyFilters
                .filter { it.tag == null && it.parametersMaps.isEmpty() }
                .map { it.key!! }
                .toSet()

        fun mergePreconditions(newPreconditions: Map<String, PreconditionState>) {
            for ((id, newState) in newPreconditions) {
                val existing = pagePreconditions[id]
                if (existing == null) {
                    pagePreconditions[id] = newState
                } else {
                    val mergedInstances =
                        if (existing.instances != null && newState.instances != null) {
                            existing.instances + newState.instances
                        } else {
                            existing.instances ?: newState.instances
                        }
                    pagePreconditions[id] = PreconditionState(existing.definition, mergedInstances)
                }
            }
        }

        private val EXCLUDED_SCREENS =
            setOf(
                "aspect_ratio_app",
                "launch_by_default",
                "app_data_usage_screen",
                "api_app_data_usage_screen",
                "api_app_storage_settings",
                "api_installed_app_detail_settings_screen",
                "device_state_app_info_storage",
                "wifi_app_data_usage_screen",
                "advanced_power_usage_detail",
                "app_bubble_notification_settings",
                "app_notifications",
                "power_background_usage_detail",
            )

        suspend fun processScreenKey(
            screenKey: String,
            targetScreens: MutableSet<ScreenDefinitionResponse>,
            targetPreferences: MutableSet<PreferenceState>,
            targetTypeSpecs: MutableSet<TypeSpecState>,
            targetPreconditions: MutableMap<String, PreconditionState>,
        ): Boolean {
            val matchingKeyFilters = includeKeyFilters.filter { it.key == screenKey }
            if (
                matchingKeyFilters.isEmpty() &&
                    includeKeyFilters.isNotEmpty() &&
                    includeTagFilters.isEmpty()
            ) {
                return false
            }

            val matchingKeyExcludes = excludeKeyFilters.filter { it.key == screenKey }
            if (matchingKeyExcludes.any { it.parametersMaps.isEmpty() }) {
                return false
            }

            val paramsToEvaluate = resolveParamsToEvaluateForScreen(screenKey)
            if (paramsToEvaluate.isEmpty()) {
                return false
            }

            val firstParams = paramsToEvaluate.first()
            val firstScreenMetadata = resolveScreenMetadata(screenKey, firstParams) ?: return false

            val tags = firstScreenMetadata.tags(context).toSet()

            val matchingTagFilters = includeTagFilters.filter { tags.contains(it.tag) }
            val matchingFilters = matchingKeyFilters + matchingTagFilters

            if (matchingFilters.isEmpty() && validIncludeFilters.isNotEmpty()) {
                return false
            }

            val matchingTagExcludes = excludeTagFilters.filter { tags.contains(it.tag) }
            val matchingExcludes = matchingKeyExcludes + matchingTagExcludes

            if (matchingExcludes.any { it.parametersMaps.isEmpty() }) {
                return false
            }

            val preferenceRefs = mutableSetOf<PreferenceDefinitionReference>()

            if (request.includeDynamicData && (request.includePreferences || request.includePreconditions)) {
                var preferenceRefsAdded = false
                for (params in paramsToEvaluate) {
                    if (isParamExcludedForScreen(screenKey, tags, params)) {
                        continue
                    }
                    val screenMetadata = resolveScreenMetadata(screenKey, params) ?: continue

                    val screenPrefRefs =
                        collectPreferencesForScreenInstance(
                            screenKey,
                            screenMetadata,
                            params,
                            targetPreferences,
                            targetTypeSpecs,
                            targetPreconditions,
                        )
                    if (!preferenceRefsAdded) {
                        preferenceRefs.addAll(screenPrefRefs)
                        preferenceRefsAdded = true
                    }

                    if (request.includePreconditions) {
                        evaluateScreenPreconditions(
                            screenKey,
                            screenMetadata,
                            params,
                            targetTypeSpecs,
                            targetPreconditions,
                        )
                    }
                }
            } else {
                if (isParamExcludedForScreen(screenKey, tags, firstParams)) {
                    return false
                }
                val screenPrefRefs =
                    collectPreferencesForScreenInstance(
                        screenKey,
                        firstScreenMetadata,
                        firstParams,
                        targetPreferences,
                        targetTypeSpecs,
                        targetPreconditions,
                    )
                preferenceRefs.addAll(screenPrefRefs)

                if (request.includePreconditions) {
                    evaluateScreenPreconditions(
                        screenKey,
                        firstScreenMetadata,
                        firstParams,
                        targetTypeSpecs,
                        targetPreconditions,
                    )
                }
            }

            val keyParamsSchema = PreferenceScreenRegistry.getScreenParametersSchema(screenKey)
            val screenParamsSchema =
                keyParamsSchema?.toParametersSchema(
                    context,
                    apiContext,
                    targetTypeSpecs,
                    typeSpecGenerator,
                    request.includeTypeSpecs || request.includePreconditionsInstanceDataForMetadata,
                )

            val screenDefinition =
                firstScreenMetadata.toScreenDefinition(
                    context,
                    screenParamsSchema,
                    preferenceRefs,
                )
            targetScreens.add(ScreenDefinitionResponse(screenDefinition))

            return true
        }

        private suspend fun getFirstValidParameterFromSchema(
            screenKey: String,
            screenExcludes: List<GetFilter>,
        ): ValidatedKeyParameters {
            val schema =
                PreferenceScreenRegistry.getScreenParametersSchema(screenKey)
                    ?: return ValidatedKeyParameters.EMPTY

            return getParametersFromSchema(context, apiContext, screenKey).firstOrNull { validatedParams ->
                !screenExcludes.any { filter ->
                    filter.parametersMaps.any { it.toStringMap() == validatedParams.values }
                }
            } ?: schema.prepareEmpty()
        }

        private suspend fun resolveParamsToEvaluateForScreen(
            screenKey: String
        ): List<ValidatedKeyParameters> {
            val matchingKeyFilters = includeKeyFilters.filter { it.key == screenKey }

            val hasAllowAll =
                matchingKeyFilters.isEmpty() ||
                    matchingKeyFilters.any { filter -> filter.parametersMaps.isEmpty() }

            val screenExcludes = excludeKeyFilters.filter { it.key == screenKey }

            if (!hasAllowAll) {
                val filtered = resolveFilteredParams(screenKey, matchingKeyFilters)
                return filtered.filter { validatedParams ->
                    !screenExcludes.any { filter ->
                        filter.parametersMaps.any { paramsMap ->
                            paramsMap.toStringMap() == validatedParams.values
                        }
                    }
                }
            }

            if (!PreferenceScreenRegistry.isParameterized(context, screenKey)) {
                return listOf(ValidatedKeyParameters.EMPTY)
            }

            if (request.includeDynamicData) {
                return resolveAllParamsForScreen(screenKey).filter { validatedParams ->
                    !screenExcludes.any { filter ->
                        filter.parametersMaps.any { paramsMap ->
                            paramsMap.toStringMap() == validatedParams.values
                        }
                    }
                }
            }

            val firstValid = getFirstValidParameterFromSchema(screenKey, screenExcludes)
            return listOf(firstValid)
        }

        private fun resolveFilteredParams(
            screenKey: String,
            filters: List<GetFilter>,
        ): Set<ValidatedKeyParameters> {
            val keyParamsSchema =
                PreferenceScreenRegistry.getScreenParametersSchema(screenKey) ?: return emptySet()
            return filters
                .flatMap { filter ->
                    filter.parametersMaps.mapNotNull {
                        it.toValidatedKeyParameters(screenKey, keyParamsSchema)
                    }
                }
                .toSet()
        }

        private suspend fun resolveAllParamsForScreen(
            screenKey: String
        ): List<ValidatedKeyParameters> {
            val list = mutableListOf<ValidatedKeyParameters>()
            if (PreferenceScreenRegistry.isParameterized(context, screenKey)) {
                list.addAll(getParametersFromSchema(context, apiContext, screenKey))
                if (FALLBACK_TO_EMPTY_PARAMETERS && list.isEmpty()) {
                    val schema = PreferenceScreenRegistry.getScreenParametersSchema(screenKey)
                    if (schema != null) {
                        list.add(schema.prepareEmpty())
                    }
                }
            } else {
                list.add(ValidatedKeyParameters.EMPTY)
            }
            return list
        }

        private suspend fun resolveScreenMetadata(
            screenKey: String,
            validatedParams: ValidatedKeyParameters,
        ): PreferenceScreenMetadata? {
            val cacheKey = Pair(screenKey, validatedParams)
            val cached = screenCache[cacheKey]
            if (cached != null) {
                return cached.orElse(null)
            }
            return screenCacheMutex.withLock {
                val doubleCheck = screenCache[cacheKey]
                if (doubleCheck != null) {
                    doubleCheck.orElse(null)
                } else {
                    val metadata =
                        getScreenInstance(context, screenKey, validatedParams, apiContext)
                    val result =
                        if (
                            metadata != null &&
                                metadata.isExposable(context) &&
                                metadata.isFlagEnabled(context)
                        ) {
                            metadata
                        } else {
                            null
                        }
                    screenCache[cacheKey] = Optional.ofNullable(result)
                    result
                }
            }
        }

        private fun isParamExcludedForScreen(
            screenKey: String,
            tags: Set<String>,
            validatedParams: ValidatedKeyParameters,
        ): Boolean {
            val matchingKeyExcludes = excludeKeyFilters.filter { it.key == screenKey }
            val matchingTagExcludes = excludeTagFilters.filter { tags.contains(it.tag) }
            val matchingExcludes = matchingKeyExcludes + matchingTagExcludes

            return matchingExcludes.any { filter ->
                filter.parametersMaps.any { paramsMap ->
                    paramsMap.toStringMap() == validatedParams.values
                }
            }
        }

        /**
         * Traverses the preference hierarchy of a screen instance, collecting exposed preferences,
         * resolving their definitions, reading values (if requested and permitted), and evaluating
         * preconditions.
         *
         * @param screenKey The key of the screen.
         * @param screenMetadata The metadata of the screen instance.
         * @param screenParams The parameters used to instantiate the screen.
         * @param targetPreferences Output set to accumulate resolved preference states.
         * @param targetTypeSpecs Output set to accumulate resolved type specs.
         * @param targetPreconditions Output map to accumulate resolved precondition states.
         * @return A set of references to the collected preferences.
         */
        private suspend fun collectPreferencesForScreenInstance(
            screenKey: String,
            screenMetadata: PreferenceScreenMetadata,
            screenParams: ValidatedKeyParameters,
            targetPreferences: MutableSet<PreferenceState>,
            targetTypeSpecs: MutableSet<TypeSpecState>,
            targetPreconditions: MutableMap<String, PreconditionState>,
        ): Set<PreferenceDefinitionReference> {
            val preferenceRefs = mutableSetOf<PreferenceDefinitionReference>()

            screenMetadata.getPreferenceHierarchy(context, scope).forEachRecursivelyAsync { node
                ->
                val metadata = node.metadata
                if (metadata.isExposable(context) && metadata !is PreferenceScreenMetadata) {
                    val prefKey = metadata.key
                    val prefParamsMap = resolvePreferenceParameters(metadata, screenParams)
                    preferenceRefs.add(PreferenceDefinitionReference(prefKey, prefParamsMap))

                    if (request.includePreferences) {
                        val prefDef =
                            try {
                                metadata.toDefinition(
                                    context,
                                    screenMetadata,
                                    apiContext,
                                    targetTypeSpecs,
                                    typeSpecGenerator,
                                    null,
                                    request.includeTypeSpecs ||
                                        request.includePreconditionsInstanceDataForMetadata,
                                )
                            } catch (e: Throwable) {
                                Log.e("CatalystV2Provider", "Error converting pref $prefKey to definition", e)
                                null
                            }

                        if (prefDef != null) {
                            val instances =
                                if (request.includeDynamicData) {
                                    val hasReadAccess =
                                        validateReadAccess(metadata, callingPid, callingUid, apiContext)
                                    val value =
                                        if (hasReadAccess) metadata.readValue(context, apiContext)
                                        else null
                                    val prefInstance = PreferenceInstance(prefParamsMap, value)
                                    setOf(prefInstance)
                                } else {
                                    null
                                }

                            val existingPrefState = targetPreferences.find {
                                it.definition.key == prefKey
                            }
                            if (existingPrefState == null) {
                                targetPreferences.add(PreferenceState(prefDef, instances))
                            } else {
                                if (instances != null) {
                                    val mergedInstances =
                                        (existingPrefState.instances ?: emptySet()) + instances
                                    targetPreferences.remove(existingPrefState)
                                    targetPreferences.add(
                                        existingPrefState.copy(instances = mergedInstances)
                                    )
                                }
                            }

                            if (request.includePreconditions) {
                                evaluatePreconditionsForPreferenceInScreen(
                                    metadata,
                                    screenMetadata,
                                    screenParams,
                                    prefParamsMap,
                                    screenKey,
                                    prefDef,
                                    targetTypeSpecs,
                                    targetPreconditions,
                                )
                            }
                        }
                    }
                }
            }
            return preferenceRefs
        }

        private fun resolvePreferenceParameters(
            metadata: PreferenceMetadata,
            validatedParams: ValidatedKeyParameters,
        ): ParametersMap? {
            val apiParams = (metadata as? ApiPreference<*, *>)?.getParameters()?.values
            if (apiParams != null) {
                return ParametersMap.ofStatic(apiParams)
            }
            if (!validatedParams.isEmpty) {
                return ParametersMap.ofStatic(validatedParams.values)
            }
            return null
        }

        private suspend fun evaluatePreconditionsForPreferenceInScreen(
            metadata: PreferenceMetadata,
            screenMetadata: PreferenceScreenMetadata,
            validatedParams: ValidatedKeyParameters,
            prefParams: ParametersMap?,
            screenKey: String,
            prefDef: PreferenceDefinition,
            targetTypeSpecs: MutableSet<TypeSpecState>,
            targetPreconditions: MutableMap<String, PreconditionState>,
        ) {
            val opContext =
                ApiOperationContext(
                    context = context,
                    apiContext = apiContext,
                    parameters = validatedParams,
                )
            if (metadata is ApiPreference<*, *>) {
                evaluateAndAccumulatePreconditions(
                    metadata.preconditions,
                    opContext,
                    prefParams,
                    screenKey,
                    prefDef.params,
                    targetPreconditions,
                    isAccessPrecondition = true,
                )
                evaluateAndAccumulatePreconditions(
                    metadata.get.preconditions,
                    opContext,
                    prefParams,
                    screenKey,
                    prefDef.params,
                    targetPreconditions,
                    isAccessPrecondition = false,
                )
                metadata.set?.preconditions?.let {
                    evaluateAndAccumulatePreconditions(
                        it,
                        opContext,
                        prefParams,
                        screenKey,
                        prefDef.params,
                        targetPreconditions,
                        isAccessPrecondition = false,
                    )
                }
                val valuePreconditions = metadata.set?.valuePreconditions
                if (valuePreconditions != null) {
                    collectValuePreconditionDefinitionsOnly(
                        valuePreconditions,
                        prefDef.params,
                        targetPreconditions,
                    )
                }
            }
        }

        private suspend fun evaluateScreenPreconditions(
            screenKey: String,
            screenMetadata: PreferenceScreenMetadata,
            validatedParams: ValidatedKeyParameters,
            targetTypeSpecs: MutableSet<TypeSpecState>,
            targetPreconditions: MutableMap<String, PreconditionState>,
        ) {
            if (!request.includePreconditions) return

            val opContext =
                ApiOperationContext(
                    context = context,
                    apiContext = apiContext,
                    parameters = validatedParams,
                )

            val keyParamsSchema = PreferenceScreenRegistry.getScreenParametersSchema(screenKey)
            val screenParamsSchema =
                keyParamsSchema?.toParametersSchema(
                    context,
                    apiContext,
                    targetTypeSpecs,
                    typeSpecGenerator,
                    request.includeTypeSpecs ||
                        request.includePreconditionsInstanceDataForMetadata,
                )

            if (screenMetadata is PreferencesApiScreen) {
                val screenParams = resolvePreferenceParameters(screenMetadata, validatedParams)
                evaluateAndAccumulatePreconditions(
                    screenMetadata.screenPreconditions,
                    opContext,
                    screenParams,
                    screenKey,
                    screenParamsSchema,
                    targetPreconditions,
                    isAccessPrecondition = true,
                )
            }
        }

        private suspend fun evaluateAndAccumulatePreconditions(
            preconditions: List<Precondition>,
            opContext: ApiOperationContext,
            params: ParametersMap?,
            screenKey: String,
            paramsSchema: ParametersSchemaMap?,
            targetPreconditions: MutableMap<String, PreconditionState>,
            isAccessPrecondition: Boolean = false,
        ) {
            preconditions.forEach { precondition ->
                val id = precondition.getKey(context)
                val def = precondition.toPrecondition(context, paramsSchema)

                val shouldEvaluate =
                    request.includePreconditions &&
                        (request.includeDynamicData ||
                            (request.includePreconditionsInstanceDataForMetadata &&
                                isAccessPrecondition))

                val filteredInstances =
                    if (shouldEvaluate) {
                        val result = preconditionEvaluator.evaluate(precondition, opContext)
                        val evaluated =
                            PreconditionInstance(
                                parametersMap = params,
                                allowed = result == Allowed,
                                disallowedReason =
                                    if (result is Disallowed) {
                                        result.getReason(context)
                                    } else {
                                        null
                                    },
                                stabilityLevel =
                                    if (result is Disallowed) {
                                        when (result.stability) {
                                            Stability.STABLE_UNTIL_APK_UPDATE ->
                                                PreconditionStabilityProto.STABLE_UNTIL_APK_UPDATE
                                                    .number
                                            Stability.UNSTABLE ->
                                                PreconditionStabilityProto.UNSTABLE.number
                                        }
                                    } else {
                                        PreconditionStabilityProto.UNSTABLE.number
                                    },
                            )
                        setOf(evaluated)
                    } else {
                        null
                    }

                val existing = targetPreconditions[id]
                if (existing == null) {
                    targetPreconditions[id] = PreconditionState(def, filteredInstances)
                } else {
                    val mergedInstances =
                        if (existing.instances != null && filteredInstances != null) {
                            existing.instances + filteredInstances
                        } else {
                            existing.instances ?: filteredInstances
                        }
                    targetPreconditions[id] = PreconditionState(def, mergedInstances)
                }
            }
        }
    }

    fun ParametersMap.toValidatedKeyParameters(
        screenKey: String,
        schema: KeyParametersSchema,
    ): ValidatedKeyParameters? {
        return try {
            schema.prepare(toStringMap())
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Failed to prepare evaluation parameters for screen $screenKey", e)
            null
        }
    }

    suspend fun getParametersFromSchema(
        context: Context,
        apiContext: ApiContext,
        screenKey: String,
    ): List<ValidatedKeyParameters> {
        val schema =
            PreferenceScreenRegistry.getScreenParametersSchema(screenKey) ?: return emptyList()
        val schemaMap = schema.schema
        if (schemaMap.size > 1) {
            Log.e(TAG, "Screen $screenKey has more than one parameter, parse accordingly")
            return emptyList()
        }

        val (schemaKey, definition) = schemaMap.entries.firstOrNull() ?: return emptyList()
        val finiteType =
            definition.type as? FiniteOptionsType
                ?: run {
                    Log.w(
                        TAG,
                        "Parameter schema of $screenKey is not finite, cannot iterate through all parameters",
                    )
                    return emptyList()
                }

        val validatedParamsList = mutableListOf<ValidatedKeyParameters>()
        for (pair in finiteType.getCachedOptions(context, apiContext)) {
            val extractedVal = extractSafety(pair.first, markup = false)
            val basicVal =
                when (extractedVal) {
                    is Int, is Boolean, is String -> BasicValue.ofString(extractedVal.toString())
                    else -> {
                        Log.e(TAG, "Unknown parameter value for $extractedVal")
                        null
                    }
                } ?: continue

            val validatedParams =
                ParametersMap(mapOf(schemaKey to Parameter.ofValue(basicVal)))
                    .toValidatedKeyParameters(screenKey, schema)
            if (validatedParams != null) {
                validatedParamsList.add(validatedParams)
            } else {
                Log.e(TAG, "Parameter $basicVal could not be validated by schema")
            }
        }
        return validatedParamsList
    }
    companion object {
        private const val TAG = "LocalCatalystV2Provider"
    }
}

private data class PageTokenData(val lastKey: String, val checksum: Int) {
    fun serialize(): String {
        val rawToken = "$lastKey:$checksum"
        return Base64.getUrlEncoder()
            .encodeToString(rawToken.toByteArray(Charsets.UTF_8))
    }

    companion object {
        fun deserialize(token: String): PageTokenData? {
            return try {
                val decoded =
                    String(
                        Base64.getUrlDecoder().decode(token),
                        Charsets.UTF_8,
                    )
                val parts = decoded.split(":")
                if (parts.size == 2) {
                    PageTokenData(parts[0], parts[1].toInt())
                } else {
                    null
                }
            } catch (e: Exception) {
                null
            }
        }
    }
}

private fun calculateFiltersChecksum(
    includeFilters: Set<GetFilter>,
    excludeFilters: Set<GetFilter>,
): Int {
    return Objects.hash(includeFilters, excludeFilters)
}

private fun exceedsBinderLimit(
    preferences: Set<PreferenceState>,
    typeSpecs: Set<TypeSpecState>,
    preconditions: Set<PreconditionState>,
): Boolean {
    return preferences.size >= 100
}

/**
 * Evaluates [Precondition]s and caches the results to avoid redundant evaluations for the same
 * precondition and parameters.
 */
class PreconditionEvaluator(private val context: Context) {
    private val cache = mutableMapOf<Pair<String, Map<String, String>>, ApiPreconditions>()

    /**
     * Evaluates the given [precondition] within the provided [opContext].
     *
     * @param precondition The precondition to evaluate.
     * @param opContext The context containing parameters and API context.
     * @return The evaluation result.
     */
    suspend fun evaluate(
        precondition: Precondition,
        opContext: ApiOperationContext,
    ): ApiPreconditions {
        val key = Pair(precondition.getKey(context), opContext.parameters.values)
        return cache.getOrPut(key) { precondition.evaluate(opContext) }
    }
}

/**
 * Returns a unique key representing this [Precondition], utilizing the description resource if
 * available, otherwise falling back to the description string.
 *
 * @param context The context used to retrieve description string if needed.
 * @return A unique key string.
 */
fun Precondition.getKey(context: Context): String {
    return this.descriptionRes?.toString() ?: this.getDescription(context)
}

fun ValuePrecondition<*>.getKey(context: Context): String {
    return this.descriptionRes?.toString() ?: this.getDescription(context)
}

private suspend fun getScreenInstance(
    context: Context,
    screenKey: ScreenKey,
    validatedParams: ValidatedKeyParameters,
    apiContext: ApiContext,
): PreferenceScreenMetadata? {
    return if (PreferenceScreenRegistry.isParameterized(context, screenKey)) {
        PreferenceScreenRegistry.createWithKeyParameters(context, screenKey, validatedParams)
    } else {
        PreferenceScreenRegistry.createScreenInstanceForMetadata(context, screenKey, apiContext)
    }
}

// TODO(b/548040106): Support non-string parameter values
private fun ParametersMap.toStringMap(): Map<String, String> {
    return this.params?.mapValues {
        val basicVal = it.value.value
        if (basicVal is BasicValue.StringValue) {
            basicVal.value
        } else {
            ""
        }
    } ?: emptyMap()
}

