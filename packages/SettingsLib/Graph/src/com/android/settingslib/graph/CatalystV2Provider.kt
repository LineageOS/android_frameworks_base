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
import android.os.Binder
import android.util.Log
import com.android.settingslib.graph.proto.PreconditionStability as PreconditionStabilityProto
import com.android.settingslib.catalyst.flags.Flags
import com.android.settingslib.ipc.ApiPermissionChecker
import com.android.settingslib.metadata.PersistentPreference
import com.android.settingslib.metadata.PreferenceMetadata
import com.android.settingslib.metadata.PreferenceScreenCoordinate
import com.android.settingslib.metadata.PreferenceScreenMetadata
import com.android.settingslib.datastore.ApiContext
import android.content.Context
import com.android.settingslib.metadata.PreferenceScreenRegistry
import com.android.settingslib.metadata.isExposable
import com.android.settingslib.metadata.preferencesapi.ApiPreference
import com.android.settingslib.metadata.preferencesapi.preconditions.Precondition
import com.android.settingslib.metadata.preferencesapi.preconditions.ApiPreconditions
import com.android.settingslib.metadata.usePreferenceHierarchyScope
import kotlinx.coroutines.CoroutineScope
import com.android.settingslib.metadata.preferencesapi.PreferencesApiScreen
import com.android.settingslib.metadata.preferencesapi.ApiOperationContext
import com.android.settingslib.metadata.preferencesapi.preconditions.Allowed
import com.android.settingslib.metadata.preferencesapi.preconditions.Disallowed
import com.android.settingslib.metadata.ValidatedKeyParameters
import com.android.settingslib.metadata.KeyParametersSchema
import com.android.settingslib.metadata.PreferenceAvailabilityProvider
import com.android.settingslib.metadata.PreferenceRestrictionProvider
import com.android.settingslib.metadata.ReadWritePermit
import kotlinx.coroutines.runBlocking
import android.os.Build
import androidx.annotation.RequiresApi
import com.android.settingslib.metadata.preferencesapi.preconditions.PreconditionStability

/**
 * A reference to a screen instance, consisting of the screen key and its validated parameters.
 */
typealias ScreenInstanceReference = Pair<String, ValidatedKeyParameters>

/**
 * A unique identifier for a preference screen.
 */
typealias ScreenKey = String

/**
 * Provider interface for accessing catalyst metadata and values.
 */
@RequiresApi(Build.VERSION_CODES.BAKLAVA)
interface CatalystV2Provider {
  /**
   * Retrieves preferences based on the provided request filters and pagination options.
   *
   * @param request The request containing filters and pagination token.
   * @return A [GetPreferencesResponse] with the matching preferences.
   */
  suspend fun getPreferences(request: GetPreferencesRequest): GetPreferencesResponse

  /**
   * Retrieves type specifications for preferences.
   *
   * @param request The request containing filters for type specs.
   * @return A [GetTypeSpecsResponse] with the matching type specifications.
   */
  suspend fun getTypeSpecs(request: GetTypeSpecsRequest): GetTypeSpecsResponse

  /**
   * Sets values for one or more preferences.
   *
   * @param request The request containing the preferences to update and their new values.
   */
  fun setPreferences(request: SetPreferencesRequest): Unit
}

/**
 * Local implementation of [CatalystV2Provider] that handles preference requests locally
 * within the application process.
 */
@RequiresApi(Build.VERSION_CODES.BAKLAVA)
class LocalCatalystV2Provider(
    private val application: Application,
    private val readPermissionChecker: ApiPermissionChecker<Any>,
    private val setPreferencesPermissionChecker: ApiPermissionChecker<SetPreferencesRequest>,
) : CatalystV2Provider {

    private val TAG = "LocalCatalystV2Provider"

  override suspend fun getPreferences(request: GetPreferencesRequest): GetPreferencesResponse {
    val callingPid = Binder.getCallingPid()
    val callingUid = Binder.getCallingUid()
    checkPermission(request, callingPid, callingUid)
    return getPreferencesInternal(request, callingPid, callingUid)
  }


  private suspend fun getPreferencesInternal(
      request: GetPreferencesRequest,
      callingPid: Int,
      callingUid: Int
  ): GetPreferencesResponse = usePreferenceHierarchyScope {
      if (!Flags.settingsCatalystInfraUpdate26q4()) {
          Log.d(TAG, "getPreferences: Catalyst V2 flag disabled")
          return@usePreferenceHierarchyScope emptyPreferencesResponse()
      }

      val apiContext = PreferenceScreenRegistry.apiContextGenerator(application)
      val state = RequestState(
          apiContext = apiContext,
          scope = this,
          request = request,
          typeSpecGenerator = TypeSpecGenerator(application, apiContext),
          preconditionEvaluator = PreconditionEvaluator(application),
          callingPid = callingPid,
          callingUid = callingUid
      )

      val checksum = calculateFiltersChecksum(state.validIncludeFilters, state.validExcludeFilters)
      val prefToScreenMap = PreferenceScreenRegistry.getPreferenceToScreenMap(application)
      val keysToProcess = getKeysToProcess(state, prefToScreenMap)
      val startIndex = getStartIndex(request.pageToken, checksum, keysToProcess)

      val (nextIndex, lastProcessedKey) = processKeysUntilLimit(state, keysToProcess, startIndex, prefToScreenMap)

      GetPreferencesResponse(
          preferences = state.pagePreferences,
          typeSpecs = getFinalTypeSpecs(request, state.pageTypeSpecs),
          preconditions = state.pagePreconditions.values.toSet(),
          nextPageToken = getNextPageToken(nextIndex, keysToProcess.size, lastProcessedKey, checksum),
      )
  }

  private fun emptyPreferencesResponse() = GetPreferencesResponse(
      preferences = emptySet(),
      typeSpecs = emptySet(),
      preconditions = emptySet()
  )

  private fun getKeysToProcess(
      state: RequestState,
      prefToScreenMap: Map<String, String>
  ): List<String> {
      val allPrefKeys = prefToScreenMap.keys.sorted()
      val hasFiltersWhichCanAffectAllKeys = state.validIncludeFilters.isEmpty() ||
          state.validIncludeFilters.any { it.preferenceKey == null }
      return if (hasFiltersWhichCanAffectAllKeys) {
          allPrefKeys
      } else {
          state.validIncludeFilters.map { it.preferenceKey!! }
              .filter { it in prefToScreenMap && it !in state.keyOnlyExcludeFilters }
              .distinct()
              .sorted()
      }
  }

  /**
   * Result of processing a batch of preference keys.
   *
   * @property nextIndex The index of the next key to process in the list.
   * @property lastProcessedKey The key of the last successfully processed preference, used
   *   as the cursor for the next page token.
   */
  private data class ProcessResult(val nextIndex: Int, val lastProcessedKey: String?)

  /**
   * Processes preference keys starting from [startIndex] until the Binder transaction limit
   * is reached or all keys are processed.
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
      prefToScreenMap: Map<String, String>
  ): ProcessResult {
      var lastProcessedKey: String? = null
      var nextIndex = startIndex

      while (nextIndex < keysToProcess.size) {
          val prefKey = keysToProcess[nextIndex]

          val tempPreferences = mutableSetOf<PreferenceState>()
          val tempTypeSpecs = mutableSetOf<TypeSpecState>()
          val tempPreconditions = mutableMapOf<String, PreconditionState>()

          val processed = state.processPreferenceKey(
              prefKey,
              prefToScreenMap,
              tempPreferences,
              tempTypeSpecs,
              tempPreconditions
          )

          if (processed) {
              val wouldExceed = exceedsBinderLimit(
                  state.pagePreferences + tempPreferences,
                  state.pageTypeSpecs + tempTypeSpecs,
                  tempPreconditions.values.toSet()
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
   * @return A serialized page token String, or `null` if all keys have been processed
   *   (i.e., we reached the end of the list).
   */
  private fun getNextPageToken(
      nextIndex: Int,
      totalKeys: Int,
      lastProcessedKey: String?,
      checksum: Int
  ): String? {
      return if (nextIndex < totalKeys && lastProcessedKey != null) {
          PageTokenData(lastProcessedKey, checksum).serialize()
      } else {
          null
      }
  }

  private fun getFinalTypeSpecs(
      request: GetPreferencesRequest,
      pageTypeSpecs: Set<TypeSpecState>
  ): Set<TypeSpecState> {
      return if (request.dynamicDataIncluded) {
          pageTypeSpecs
      } else {
          pageTypeSpecs.map { it.copy(instances = emptySet()) }.toSet()
      }
  }

  private fun getValidFilters(filters: Set<GetPreferencesFilter>): Set<GetPreferencesFilter> {
      return filters.filter { filter ->
          val hasKey = filter.preferenceKey != null
          val hasTag = filter.tag != null
          val hasParams = filter.parametersMaps.isNotEmpty()

          if (!hasKey && hasParams) return@filter false
          if (hasKey && hasTag) return@filter false

          true
      }.toSet()
  }

  /**
   * Resolves the starting index for pagination.
   *
   * @param pageToken The page token from the request. A `null` value indicates that we are
   *   requesting the first page (starting from index 0).
   * @param currentChecksum The expected checksum of the filters, used to detect changes between pages.
   * @param matchedPrefKeys The list of keys that matched the filters.
   * @return The index in [matchedPrefKeys] to start processing from.
   */
  private fun getStartIndex(
      pageToken: String?,
      currentChecksum: Int,
      matchedPrefKeys: List<String>
  ): Int {
      if (pageToken == null) return 0
      val pageTokenData = PageTokenData.deserialize(pageToken) ?: run {
          throw IllegalArgumentException("Malformed pageToken received: $pageToken.")
      }
      if (pageTokenData.checksum != currentChecksum) {
          throw IllegalArgumentException("Filters changed since the last request. Page token is invalid. Restart query without page token.")
      }
      val idx = matchedPrefKeys.indexOfFirst { it > pageTokenData.lastKey }
      return if (idx == -1) matchedPrefKeys.size else idx
  }


  override suspend fun getTypeSpecs(request: GetTypeSpecsRequest): GetTypeSpecsResponse {
    if (!Flags.settingsCatalystInfraUpdate26q4()) {
        Log.d(TAG, "getTypeSpecs: Catalyst V2 flag disabled")
        return GetTypeSpecsResponse(emptySet())
    }
    val callingPid = Binder.getCallingPid()
    val callingUid = Binder.getCallingUid()
    checkPermission(request, callingPid, callingUid)

    return usePreferenceHierarchyScope {
      val apiContext = PreferenceScreenRegistry.apiContextGenerator(application)
      val resolver = TypeSpecsResolver(application, apiContext)
      val resolvedSpecs = resolver.resolve(request, this)
      GetTypeSpecsResponse(resolvedSpecs)
    }
  }

  private fun checkPermission(request: Any, callingPid: Int, callingUid: Int) {
    if (!readPermissionChecker.hasPermission(application, callingPid, callingUid, request)) {
      throw SecurityException("Permission denied")
    }
  }

  private fun checkPermission(request: SetPreferencesRequest) {
    val callingPid = Binder.getCallingPid()
    val callingUid = Binder.getCallingUid()
    if (!setPreferencesPermissionChecker.hasPermission(application, callingPid, callingUid, request)) {
      throw SecurityException("Permission denied")
    }
  }



  override fun setPreferences(request: SetPreferencesRequest): Unit = runBlocking {
    checkPermission(request)
    if (!Flags.settingsCatalystInfraUpdate26q4()) {
        return@runBlocking
    }
    val apiContext = PreferenceScreenRegistry.apiContextGenerator(application)
    val callingPid = Binder.getCallingPid()
    val callingUid = Binder.getCallingUid()
    for (req in request.requests) {
      var found = false
      PreferenceScreenRegistry.apiPreferenceScreenFactories.forEachKeyAsync { screenKey ->
        if (!found && req.preferenceKey.startsWith(screenKey)) {
          val prefKey = req.preferenceKey.substring(screenKey.length).removePrefix("/")
          val screenMetadata =
              PreferenceScreenRegistry.createScreenInstanceForMetadata(application, screenKey, apiContext)
          if (screenMetadata != null) {
            screenMetadata.getPreferenceHierarchy(application, this).forEachRecursivelyAsync { node ->
              val metadata = node.metadata
              if (metadata.key == prefKey) {
                if (metadata is PersistentPreference<*>) {
                  val reqValue = req.value
                  val rawValue = getRawValue(reqValue)
                  validateWriteAccess(metadata, rawValue, callingPid, callingUid, apiContext)
                  writeToStorage(metadata, prefKey, reqValue, apiContext)
                }
                found = true
                return@forEachRecursivelyAsync
              }
            }
          }
        }
      }
    }
  }

  private fun getRawValue(value: BasicValue): Any? {
      return when (value) {
          is BasicValue.BooleanValue -> value.value
          is BasicValue.IntValue -> value.value
          is BasicValue.StringValue -> value.value
          else -> null
      }
  }

  private fun validateReadAccess(
      metadata: PreferenceMetadata,
      callingPid: Int,
      callingUid: Int,
      apiContext: ApiContext
  ): Boolean {
      if (metadata is ApiPreference<*, *>) {
          val readPermit = metadata.evalReadPermit(application, apiContext, callingPid, callingUid)
          return readPermit == ReadWritePermit.ALLOW
      } else {
          Log.e(TAG, "Preference with key ${metadata.key} is not an ApiPreference")
          return false
      }
  }

  private fun validateWriteAccess(
      metadata: PersistentPreference<*>,
      rawValue: Any?,
      callingPid: Int,
      callingUid: Int,
      apiContext: ApiContext
  ) {
      if (!metadata.supportsWrite) {
          throw SecurityException("Preference ${metadata.key} does not support write")
      }
      if (!metadata.isEnabled(application)) {
          throw SecurityException("Preference ${metadata.key} is disabled")
      }
      if (metadata is PreferenceRestrictionProvider && metadata.isRestricted(application)) {
          throw SecurityException("Preference ${metadata.key} is restricted")
      }
      if (metadata is PreferenceAvailabilityProvider && !metadata.isAvailable(application)) {
          throw SecurityException("Preference ${metadata.key} is unavailable")
      }

      @Suppress("UNCHECKED_CAST")
      val preference = metadata as PersistentPreference<Any?>
      val writePermit = preference.evalWritePermit(application, apiContext, callingPid, callingUid)
          ?: preference.getWritePermit(application, rawValue, callingPid, callingUid)

      if (writePermit != ReadWritePermit.ALLOW) {
          throw SecurityException("Write permit denied ($writePermit) for preference ${metadata.key}")
      }
  }

  private fun writeToStorage(
      metadata: PersistentPreference<*>,
      prefKey: String,
      reqValue: BasicValue,
      apiContext: ApiContext
  ) {
      val storage = metadata.getStorage(application, apiContext)
      when (reqValue) {
          is BasicValue.BooleanValue -> storage.setBoolean(prefKey, reqValue.value)
          is BasicValue.IntValue -> storage.setInt(prefKey, reqValue.value)
          is BasicValue.StringValue -> storage.setString(prefKey, reqValue.value)
          else -> {}
      }
  }

  private data class StaticMetadataResult(
      val staticEvalParams: ValidatedKeyParameters,
      val firstScreenMetadata: PreferenceScreenMetadata,
      val staticMetadata: PreferenceMetadata,
      val tags: Set<String>
  )

  /**
   * Holds the state for a single `getPreferences` request.
   *
   * This class acts as a container for request-scoped caches, accumulated results
   * for the current page, and parsed filters.
   */
  private inner class RequestState(
      val apiContext: ApiContext,
      val scope: CoroutineScope,
      val request: GetPreferencesRequest,
      val typeSpecGenerator: TypeSpecGenerator,
      val preconditionEvaluator: PreconditionEvaluator,
      val callingPid: Int,
      val callingUid: Int
  ) {
      val screenCache = mutableMapOf<ScreenInstanceReference, PreferenceScreenMetadata?>()
      val prefMetadataCache = mutableMapOf<ScreenInstanceReference, Map<String, PreferenceMetadata>>()
      val screenParamsCache = mutableMapOf<ScreenKey, Set<ValidatedKeyParameters>>()
      // Accumulators for the data collected for the current page of the response
      val pagePreferences = mutableSetOf<PreferenceState>()
      val pageTypeSpecs = mutableSetOf<TypeSpecState>()
      val pagePreconditions = mutableMapOf<String, PreconditionState>()

      // Categorized Filters
      val validIncludeFilters = getValidFilters(request.includeFilters)
      val validExcludeFilters = getValidFilters(request.excludeFilters)

      val includeKeyFilters = validIncludeFilters.filter { it.preferenceKey != null }
      val includeTagFilters = validIncludeFilters.filter { it.preferenceKey == null && it.tag != null }
      val excludeKeyFilters = validExcludeFilters.filter { it.preferenceKey != null }
      val excludeTagFilters = validExcludeFilters.filter { it.preferenceKey == null && it.tag != null }

      val keyOnlyExcludeFilters = excludeKeyFilters.filter {
          it.tag == null && it.parametersMaps.isEmpty()
      }.mapNotNull { it.preferenceKey }.toSet()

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
                  val mergedInstances = if (existing.instances != null && newState.instances != null) {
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
       * If the key matches include/exclude filters, it is evaluated and added to target collections.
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
          targetPreconditions: MutableMap<String, PreconditionState>
      ): Boolean {
          val screenKey = prefToScreenMap[prefKey] ?: return false

          val matchingKeyFilters = includeKeyFilters.filter { it.preferenceKey == prefKey }

          val staticMetadataResult = resolveStaticMetadata(screenKey, prefKey) ?: return false

          val matchingTagFilters = includeTagFilters.filter { staticMetadataResult.tags.contains(it.tag) }
          val matchingFilters = matchingKeyFilters + matchingTagFilters

          if (matchingFilters.isEmpty() && validIncludeFilters.isNotEmpty()) {
              return false
          }

          // Check if it is excluded by exclude filters
          val matchingKeyExcludes = excludeKeyFilters.filter { it.preferenceKey == prefKey }
          val matchingTagExcludes = excludeTagFilters.filter { staticMetadataResult.tags.contains(it.tag) }
          val matchingExcludes = matchingKeyExcludes + matchingTagExcludes

          val isExcludedByFilter = matchingExcludes.any { it.parametersMaps.isEmpty() }
          if (isExcludedByFilter) {
              return false
          }

          val paramsToEvaluate = resolveParamsToEvaluate(
              screenKey,
              prefKey,
              staticMetadataResult.tags
          )
          if (paramsToEvaluate.isEmpty()) {
              Log.d(TAG, "resolvePreference: No parameters to evaluate for key $prefKey on screen $screenKey")
              return false
          }

          val prefDef = resolveDefinition(screenKey, staticMetadataResult, targetTypeSpecs)

          val instances = if (request.dynamicDataIncluded) {
              evaluateInstances(
                  screenKey,
                  prefKey,
                  paramsToEvaluate,
                  staticMetadataResult,
                  prefDef,
                  targetTypeSpecs,
                  targetPreconditions
              )
          } else {
              if (request.preconditionsIncluded) {
                  collectPreconditionDefinitions(screenKey, staticMetadataResult, prefDef, targetTypeSpecs, targetPreconditions)
              }
              null
          }

          targetPreferences.add(
              PreferenceState(
                  prefDef,
                  instances
              )
          )
          return true
      }

      private fun isParamExcluded(
          prefKey: String,
          tags: Set<String>,
          validatedParams: ValidatedKeyParameters
      ): Boolean {
          val matchingKeyExcludes = excludeKeyFilters.filter { it.preferenceKey == prefKey }

          if (matchingKeyExcludes.isEmpty()) {
              return false
          }

          return matchingKeyExcludes.any { filter ->
              filter.parametersMaps.isEmpty() || filter.parametersMaps.any { paramsMap ->
                  paramsMap.toStringMap() == validatedParams.values
              }
          }
      }

      suspend fun resolveStaticMetadata(
          screenKey: ScreenKey,
          prefKey: String
      ): StaticMetadataResult? {
          val staticEvalParams = getStaticEvalParams(screenKey, prefKey) ?: return null

          val firstCacheKey = Pair(screenKey, staticEvalParams)
          val firstScreenMetadata = screenCache.getOrPut(firstCacheKey) {
              val metadata = getScreenInstance(application, screenKey, staticEvalParams, apiContext)
              if (metadata != null && metadata.isExposable(application)) metadata else null
          } ?: return null

          val firstPrefMetadataMap = prefMetadataCache.getOrPut(firstCacheKey) {
              val map = mutableMapOf<String, PreferenceMetadata>()
              firstScreenMetadata.getPreferenceHierarchy(application, scope).forEachRecursivelyAsync { node ->
                  val metadata = node.metadata
                  if (metadata.isExposable(application) && metadata !is PreferenceScreenMetadata) {
                      map[metadata.key] = metadata
                  }
              }
              map
          }
          val staticMetadata = firstPrefMetadataMap[prefKey] ?: run {
              Log.w(TAG, "resolveStaticMetadata: Preference metadata not found for key $prefKey on screen $screenKey")
              return null
          }
          val tags = staticMetadata.tags(application).toSet()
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
          tags: Set<String>
      ): Set<ValidatedKeyParameters> {
          val matchingKeyFilters = includeKeyFilters.filter { it.preferenceKey == prefKey }

          val hasAllowAll = matchingKeyFilters.isEmpty() || matchingKeyFilters.any { filter ->
              filter.parametersMaps.isEmpty()
          }

          val rawParams = if (hasAllowAll) {
              resolveAllParamsForScreen(screenKey)
          } else {
              resolveFilteredParams(screenKey, matchingKeyFilters)
          }

          return rawParams.filterTo(mutableSetOf()) { !isParamExcluded(prefKey, tags, it) }
      }

      private fun resolveFilteredParams(
          screenKey: ScreenKey,
          filters: List<GetPreferencesFilter>
      ): Set<ValidatedKeyParameters> {
          val keyParamsSchema = PreferenceScreenRegistry.getScreenParametersSchema(screenKey) ?: return emptySet()
          return filters.flatMap { filter ->
              filter.parametersMaps.mapNotNull { it.toValidatedKeyParameters(screenKey, keyParamsSchema) }
          }.toSet()
      }

      private fun ParametersMap.toValidatedKeyParameters(
          screenKey: ScreenKey,
          schema: KeyParametersSchema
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
          targetTypeSpecs: MutableSet<TypeSpecState>
      ): PreferenceDefinition {
          val keyParamsSchema = PreferenceScreenRegistry.getScreenParametersSchema(screenKey)
          val screenParamsSchema = keyParamsSchema?.toParametersSchema(application, apiContext, targetTypeSpecs, typeSpecGenerator, request.typeSpecsIncluded)

          return staticMetadataResult.staticMetadata.toDefinition(
              application,
              staticMetadataResult.firstScreenMetadata,
              apiContext,
              targetTypeSpecs,
              typeSpecGenerator,
              screenParamsSchema,
              request.typeSpecsIncluded
          )
      }

      private suspend fun evaluateAndAccumulatePreconditions(
          preconditions: List<Precondition>,
          opContext: ApiOperationContext,
          params: ParametersMap?,
          screenKey: ScreenKey,
          paramsSchema: ParametersSchemaMap?,
          targetPreconditions: MutableMap<String, PreconditionState>
      ) {
          preconditions.forEach { precondition ->
              val id = precondition.getKey(application)
              val def = precondition.toPrecondition(application, paramsSchema)

              val filteredInstances = if (request.dynamicDataIncluded && request.preconditionsIncluded) {
                  val result = preconditionEvaluator.evaluate(precondition, opContext)
                  val evaluated = PreconditionInstance(
                      parametersMap = params,
                      allowed = result == Allowed,
                      disallowedReason = if (result is Disallowed) result.getReason(application) else null,
                      stabilityLevel = if (result is Disallowed) {
                          when (result.stability) {
                               PreconditionStability.STABLE_UNTIL_APK_UPDATE ->
                                   PreconditionStabilityProto.STABLE_UNTIL_APK_UPDATE.number
                               PreconditionStability.UNSTABLE ->
                                   PreconditionStabilityProto.UNSTABLE.number
                           }
                       } else {
                           PreconditionStabilityProto.UNSTABLE.number
                      }
                  )
                  setOf(evaluated)
              } else {
                  null
              }

              val existing = targetPreconditions[id]
              if (existing == null) {
                  targetPreconditions[id] = PreconditionState(def, filteredInstances)
              } else {
                  val mergedInstances = if (existing.instances != null && filteredInstances != null) {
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
       * "Evaluation" here refers to resolving the dynamic state of the preference for each
       * valid combination of key parameters (represented by [paramsToEvaluate]). For each combination:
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
          targetPreconditions: MutableMap<String, PreconditionState>
      ): Set<PreferenceInstance> {
          val instances = mutableSetOf<PreferenceInstance>()
          val keyParamsSchema = PreferenceScreenRegistry.getScreenParametersSchema(screenKey)
          val screenParamsSchema = keyParamsSchema?.toParametersSchema(application, apiContext, targetTypeSpecs, typeSpecGenerator, request.typeSpecsIncluded)

          for (validatedParams in paramsToEvaluate) {
              val screenMetadata = resolveScreenMetadata(screenKey, validatedParams, staticMetadataResult) ?: continue
              val metadata = resolvePreferenceMetadata(screenKey, prefKey, validatedParams, screenMetadata, staticMetadataResult) ?: continue
              val prefParams = resolvePreferenceParameters(metadata, validatedParams)

              val hasReadAccess = validateReadAccess(metadata, callingPid, callingUid, apiContext)
              val value = if (hasReadAccess) metadata.readValue(application, apiContext) else null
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
                  targetPreconditions
              )
          }
          return instances
      }

      private suspend fun resolveScreenMetadata(
          screenKey: ScreenKey,
          validatedParams: ValidatedKeyParameters,
          staticMetadataResult: StaticMetadataResult
      ): PreferenceScreenMetadata? {
          return if (validatedParams == staticMetadataResult.staticEvalParams) {
              staticMetadataResult.firstScreenMetadata
          } else {
              val cacheKey = Pair(screenKey, validatedParams)
              screenCache.getOrPut(cacheKey) {
                  val metadata = getScreenInstance(application, screenKey, validatedParams, apiContext)
                  if (metadata != null && metadata.isExposable(application)) metadata else null
              }
          }
      }

      private suspend fun getPreferenceMetadataMap(
          screenKey: ScreenKey,
          validatedParams: ValidatedKeyParameters,
          screenMetadata: PreferenceScreenMetadata
      ): Map<String, PreferenceMetadata> {
          val cacheKey = Pair(screenKey, validatedParams)
          return prefMetadataCache.getOrPut(cacheKey) {
              val map = mutableMapOf<String, PreferenceMetadata>()
              screenMetadata.getPreferenceHierarchy(application, scope).forEachRecursivelyAsync { node ->
                  val metadata = node.metadata
                  if (metadata.isExposable(application) && metadata !is PreferenceScreenMetadata) {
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
          staticMetadataResult: StaticMetadataResult
      ): PreferenceMetadata? {
          return if (validatedParams == staticMetadataResult.staticEvalParams) {
              staticMetadataResult.staticMetadata
          } else {
              getPreferenceMetadataMap(screenKey, validatedParams, screenMetadata)[prefKey]
          }
      }

      private fun resolvePreferenceParameters(
          metadata: PreferenceMetadata,
          validatedParams: ValidatedKeyParameters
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
          targetPreconditions: MutableMap<String, PreconditionState>
      ) {
          if (!request.preconditionsIncluded) return

          val opContext = ApiOperationContext(
              context = application,
              apiContext = apiContext,
              parameters = validatedParams
          )
          if (metadata is ApiPreference<*, *>) {
              evaluateAndAccumulatePreconditions(
                  metadata.preconditions,
                  opContext,
                  prefParams,
                  screenKey,
                  prefDef.params,
                  targetPreconditions
              )
              evaluateAndAccumulatePreconditions(
                  metadata.get.preconditions,
                  opContext,
                  prefParams,
                  screenKey,
                  prefDef.params,
                  targetPreconditions
              )
              metadata.set?.preconditions?.let {
                  evaluateAndAccumulatePreconditions(
                      it,
                      opContext,
                      prefParams,
                      screenKey,
                      prefDef.params,
                      targetPreconditions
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
                  targetPreconditions
              )
          }
      }

      suspend fun collectPreconditionDefinitions(
          screenKey: ScreenKey,
          staticMetadataResult: StaticMetadataResult,
          prefDef: PreferenceDefinition,
          targetTypeSpecs: MutableSet<TypeSpecState>,
          targetPreconditions: MutableMap<String, PreconditionState>
      ) {
          val metadata = staticMetadataResult.staticMetadata
          val screenMetadata = staticMetadataResult.firstScreenMetadata
          val keyParamsSchema = PreferenceScreenRegistry.getScreenParametersSchema(screenKey)
          val screenParamsSchema = keyParamsSchema?.toParametersSchema(application, apiContext, targetTypeSpecs, typeSpecGenerator, request.typeSpecsIncluded)

          if (metadata is ApiPreference<*, *>) {
              collectPreconditionDefinitionsOnly(metadata.preconditions, prefDef.params, targetPreconditions)
              collectPreconditionDefinitionsOnly(metadata.get.preconditions, prefDef.params, targetPreconditions)
              metadata.set?.preconditions?.let {
                  collectPreconditionDefinitionsOnly(it, prefDef.params, targetPreconditions)
              }
          }
          if (screenMetadata is PreferencesApiScreen) {
              collectPreconditionDefinitionsOnly(screenMetadata.screenPreconditions, screenParamsSchema, targetPreconditions)
          }
      }

      private fun collectPreconditionDefinitionsOnly(
          preconditions: List<Precondition>,
          paramsSchema: ParametersSchemaMap?,
          targetPreconditions: MutableMap<String, PreconditionState>
      ) {
          preconditions.forEach { precondition ->
              val id = precondition.getKey(application)
              val def = precondition.toPrecondition(application, paramsSchema)

              val existing = targetPreconditions[id]
              if (existing == null) {
                  targetPreconditions[id] = PreconditionState(def, null)
              }
          }
      }

      private suspend fun getStaticEvalParams(
          screenKey: ScreenKey,
          prefKey: String
      ): ValidatedKeyParameters? {
          if (!PreferenceScreenRegistry.isParameterized(application, screenKey)) {
              return ValidatedKeyParameters.EMPTY
          }

          screenParamsCache[screenKey]?.firstOrNull()?.let { return it }

          val keyFilters = includeKeyFilters.filter { it.preferenceKey == prefKey }
          if (keyFilters.isNotEmpty()) {
              val filterParams = keyFilters.flatMap { it.parametersMaps }
              val hasAllowAll = filterParams.isEmpty() || filterParams.any { it.params.isEmpty() }
              if (!hasAllowAll) {
                  val keyParamsSchema = PreferenceScreenRegistry.getScreenParametersSchema(screenKey)
                  for (paramsMap in filterParams) {
                       try {
                           return keyParamsSchema?.prepare(paramsMap.toStringMap()) ?: ValidatedKeyParameters.EMPTY
                       } catch (e: IllegalArgumentException) {
                           Log.w(TAG, "Failed to prepare static parameters for screen $screenKey", e)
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
              if (PreferenceScreenRegistry.isParameterized(application, screenKey)) {
                  PreferenceScreenRegistry.getKeyParameters(application, apiContext, screenKey).collect {
                      set.add(it)
                  }
              } else {
                  set.add(ValidatedKeyParameters.EMPTY)
              }
              set
          }
      }
  }

}

private data class PageTokenData(val lastKey: String, val checksum: Int) {
    fun serialize(): String {
        val rawToken = "$lastKey:$checksum"
        return java.util.Base64.getUrlEncoder().encodeToString(rawToken.toByteArray(kotlin.text.Charsets.UTF_8))
    }

    companion object {
        fun deserialize(token: String): PageTokenData? {
            return try {
                val decoded = String(java.util.Base64.getUrlDecoder().decode(token), kotlin.text.Charsets.UTF_8)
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

private fun calculateFiltersChecksum(includeFilters: Set<GetPreferencesFilter>, excludeFilters: Set<GetPreferencesFilter>): Int {
    return java.util.Objects.hash(includeFilters, excludeFilters)
}

private fun exceedsBinderLimit(
    preferences: Set<PreferenceState>,
    typeSpecs: Set<TypeSpecState>,
    preconditions: Set<PreconditionState>
): Boolean {
    return preferences.size >= 100
}

/**
 * Evaluates [Precondition]s and caches the results to avoid redundant evaluations
 * for the same precondition and parameters.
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
    suspend fun evaluate(precondition: Precondition, opContext: ApiOperationContext): ApiPreconditions {
        val key = Pair(precondition.getKey(context), opContext.parameters.values)
        return cache.getOrPut(key) {
            precondition.evaluate(opContext)
        }
    }
}

/**
 * Returns a unique key representing this [Precondition], utilizing the description resource
 * if available, otherwise falling back to the description string.
 *
 * @param context The context used to retrieve description string if needed.
 * @return A unique key string.
 */
fun Precondition.getKey(context: Context): String {
    return this.descriptionRes?.toString() ?: this.getDescription(context)
}

private suspend fun getScreenInstance(
    application: Application,
    screenKey: ScreenKey,
    validatedParams: ValidatedKeyParameters,
    apiContext: ApiContext
): PreferenceScreenMetadata? {
    val coordinate = PreferenceScreenCoordinate(screenKey, validatedParams)
    return if (validatedParams.isEmpty) {
        PreferenceScreenRegistry.createScreenInstanceForMetadata(application, screenKey, apiContext)
    } else {
        PreferenceScreenRegistry.create(application, coordinate)
    }
}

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
