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
import com.android.settingslib.ipc.ApiPermissionChecker
import com.android.settingslib.metadata.PersistentPreference
import com.android.settingslib.metadata.PreferenceHierarchy
import com.android.settingslib.metadata.PreferenceHierarchyNode
import com.android.settingslib.metadata.PreferenceScreenCoordinate
import com.android.settingslib.metadata.PreferenceScreenMetadata
import com.android.settingslib.datastore.ApiContext
import com.android.settingslib.metadata.PreferenceScreenRegistry
import com.android.settingslib.metadata.isExposable
import com.android.settingslib.metadata.preferencesapi.ApiPreference
import com.android.settingslib.metadata.usePreferenceHierarchyScope
import kotlinx.coroutines.CoroutineScope
import com.android.settingslib.metadata.preferencesapi.PreferencesApiScreen
import com.android.settingslib.metadata.preferencesapi.ApiOperationContext
import com.android.settingslib.metadata.preferencesapi.preconditions.Allowed
import com.android.settingslib.metadata.preferencesapi.preconditions.Disallowed
import com.android.settingslib.metadata.ValidatedKeyParameters
import com.android.settingslib.metadata.PreferenceAvailabilityProvider
import com.android.settingslib.metadata.PreferenceRestrictionProvider
import com.android.settingslib.metadata.ReadWritePermit
import kotlinx.coroutines.runBlocking
import android.os.Build
import androidx.annotation.RequiresApi

@RequiresApi(Build.VERSION_CODES.BAKLAVA)
class GetScreensServiceImpl(
    private val application: Application,
    private val permissionChecker: ApiPermissionChecker<GetScreensRequest>,
    private val typeSpecsPermissionChecker: ApiPermissionChecker<GetTypeSpecsRequest>,
    private val setPreferencesPermissionChecker: ApiPermissionChecker<SetPreferencesRequest>,
) : IGetScreensService.Stub() {

  override fun getScreens(request: GetScreensRequest): GetScreensResponse = runBlocking {
    try {
      checkPermission(request)
      getScreensInternal(request, isPaginated = true)
    } catch (e: Throwable) {
      android.util.Log.e("GetScreensServiceImpl", "Error in getScreens", e)
      throw e
    }
  }

   fun getScreensPaginated(request: GetScreensRequest): GetScreensResponse = runBlocking {
    try {
      checkPermission(request)
      getScreensInternal(request, isPaginated = true)
    } catch (e: Throwable) {
      android.util.Log.e("GetScreensServiceImpl", "Error in getScreensPaginated", e)
      throw e
    }
  }

  private suspend fun getScreensInternal(
      request: GetScreensRequest,
      isPaginated: Boolean
  ): GetScreensResponse = usePreferenceHierarchyScope {
      if (!com.android.settingslib.catalyst.flags.Flags.settingsCatalystInfraUpdate26q4()) {
          return@usePreferenceHierarchyScope GetScreensResponse(
              screens = emptySet(),
              preferences = emptySet(),
              typeSpecs = emptySet()
          )
      }

      val apiContext = PreferenceScreenRegistry.apiContextGenerator(application)

      val screens = mutableSetOf<ScreenDefinitionResponse>()
      val allPreferences = mutableSetOf<PreferenceDefinitionResponse>()
      val allTypeSpecs = mutableSetOf<TypeSpecDefinitionResponse>()

      val targetsMap = resolveTargets(request, apiContext)

      val globalPrefInstancesMap = mutableMapOf<String, MutableSet<Preference>>()
      val globalPrefDefsMap = mutableMapOf<String, PreferenceDefinition>()
      val globalPreconditionInstancesMap = mutableMapOf<String, MutableSet<EvaluatedPrecondition>>()
      val globalPreconditionDefsMap = mutableMapOf<String, Precondition>()
      val allPreconditions = mutableSetOf<PreconditionDefinitionResponse>()

      // 1. Flatten and sort all coordinates stably
      val allCoordinates = mutableListOf<Pair<String, PreferenceScreenCoordinate>>()
      for ((screenKey, coordinateSet) in targetsMap) {
          for (coordinate in coordinateSet) {
              allCoordinates.add(screenKey to coordinate)
          }
      }

      val paramTypeSpecStrings = targetsMap.keys.associateWith { screenKey ->
          val schema = PreferenceScreenRegistry.getScreenParametersSchema(screenKey)
          schema?.getParameters()?.values
              ?.map { it.type.getKey() }
              ?.sorted()
              ?.joinToString(",") ?: ""
      }

      allCoordinates.sortWith(compareBy(
          { paramTypeSpecStrings[it.first] ?: "" },
          { it.first },
          { it.second.keyParameters?.values?.toSortedMap()?.toString() ?: "" }
      ))

      val totalInstancesCount = allCoordinates.size

      // 2. Determine the slice of coordinates to process
      var nextPageToken: String? = null
      val pageCoordinates = if (isPaginated) {
          val pageSize = request.pageSize ?: 50
          val pageToken = request.pageToken

          val startIndex = if (pageToken != null) {
              val decodedCursor = deserializeCursor(pageToken)
              if (decodedCursor != null) {
                  val index = allCoordinates.indexOfFirst { isGreater(it, decodedCursor) }
                  if (index == -1) allCoordinates.size else index
              } else {
                  android.util.Log.w("GetScreensServiceImpl", "Malformed pageToken received: $pageToken. Starting from the beginning.")
                  0
              }
          } else {
              0
          }

          val endIndex = minOf(startIndex + pageSize, allCoordinates.size)
          val slice = allCoordinates.subList(startIndex, endIndex)

          if (endIndex < allCoordinates.size && slice.isNotEmpty()) {
              val lastItem = slice.last()
              nextPageToken = serializeCursor(lastItem.first, lastItem.second)
          }
          slice
      } else {
          allCoordinates
      }

      // 3. Group the page coordinates back by screenKey
      val pageTargetsMap = mutableMapOf<String, MutableSet<PreferenceScreenCoordinate>>()
      for ((screenKey, coordinate) in pageCoordinates) {
          pageTargetsMap.getOrPut(screenKey) { mutableSetOf() }.add(coordinate)
      }

      // 4. Process only the grouped targets for this page
      for ((screenKey, coordinateSet) in pageTargetsMap) {

          processTargetsSet(
              screenKey = screenKey,
              coordinates = coordinateSet,
              request = request,
              screens = screens,
              globalPrefInstancesMap = globalPrefInstancesMap,
              globalPrefDefsMap = globalPrefDefsMap,
              globalPreconditionInstancesMap = globalPreconditionInstancesMap,
              globalPreconditionDefsMap = globalPreconditionDefsMap,
              allTypeSpecs = allTypeSpecs,
              scope = this,
              apiContext = apiContext
          )
      }

      // 5. Populate allPreferences from global maps
      for ((prefKey, instances) in globalPrefInstancesMap) {
          val def = globalPrefDefsMap[prefKey] ?: continue
          allPreferences.add(
              PreferenceDefinitionResponse(
                  def,
                  if (request.includeDynamicData) instances else null
              )
          )
      }

      // 5.5 Populate allPreconditions from global maps
      for ((precondKey, instances) in globalPreconditionInstancesMap) {
          val def = globalPreconditionDefsMap[precondKey] ?: continue
          allPreconditions.add(
              PreconditionDefinitionResponse(
                  def,
                  if (request.includeDynamicData) instances else null
              )
          )
      }
      for ((precondKey, def) in globalPreconditionDefsMap) {
          if (!globalPreconditionInstancesMap.containsKey(precondKey)) {
              allPreconditions.add(
                  PreconditionDefinitionResponse(
                      def,
                      null
                  )
              )
          }
      }

      GetScreensResponse(
          screens = screens,
          preferences = if (request.includePreferences) allPreferences else emptySet(),
          typeSpecs = if (request.includeTypeSpecs) allTypeSpecs else emptySet(),
          preconditions = allPreconditions,
          nextPageToken = nextPageToken,
      )
  }

  override fun getTypeSpecs(request: GetTypeSpecsRequest): GetTypeSpecsResponse = runBlocking {
    if (!com.android.settingslib.catalyst.flags.Flags.settingsCatalystInfraUpdate26q4()) {
        return@runBlocking GetTypeSpecsResponse(emptySet())
    }
    try {
      checkPermission(request)

      val response = usePreferenceHierarchyScope {
        val apiContext = PreferenceScreenRegistry.apiContextGenerator(application)
        val resolver = TypeSpecsResolver(application, apiContext)
        val resolvedSpecs = resolver.resolve(request, this)
        GetTypeSpecsResponse(resolvedSpecs)
      }
      response
    } catch (e: Throwable) {
      throw e
    }
  }

  private fun checkPermission(request: GetScreensRequest) {
    val callingPid = Binder.getCallingPid()
    val callingUid = Binder.getCallingUid()
    if (!permissionChecker.hasPermission(application, callingPid, callingUid, request)) {
      throw SecurityException("Permission denied")
    }
  }

  private fun checkPermission(request: GetTypeSpecsRequest) {
    val callingPid = Binder.getCallingPid()
    val callingUid = Binder.getCallingUid()
    if (!typeSpecsPermissionChecker.hasPermission(application, callingPid, callingUid, request)) {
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

  private suspend fun resolveTargets(request: GetScreensRequest, apiContext: ApiContext): Map<String, Set<PreferenceScreenCoordinate>> {
    val targetsMap = mutableMapOf<String, MutableSet<PreferenceScreenCoordinate>>()

    val hasUnsupportedCategory = request.targets.any { it.tag != null && it.tag != "GET_UNCATEGORIZED" }
    if (hasUnsupportedCategory) {
        return emptyMap()
    }

    fun addTarget(key: String, coordinate: PreferenceScreenCoordinate) {
        targetsMap.getOrPut(key) { mutableSetOf() }.add(coordinate)
    }


    if (request.targets.isEmpty() ||
        (request.targets.size == 1 && request.targets.first().key == null && request.targets.first().parameters == null &&
                (request.targets.first().tag == null || request.targets.first().tag == "GET_UNCATEGORIZED"))
    ) {
      PreferenceScreenRegistry.apiPreferenceScreenFactories.forEachKey { key ->
        if (key !in request.visitedScreens) {
          addTarget(key, PreferenceScreenCoordinate(key))
        }
      }
    } else {
      for (target in request.targets) {
        val key = target.key ?: continue
        if (key in request.visitedScreens) continue

        val parametersSet = target.parameters
        if (parametersSet.isNullOrEmpty()) {
          if (PreferenceScreenRegistry.isParameterized(application, key)) {
            PreferenceScreenRegistry.getKeyParameters(application, apiContext, key).collect { keyParams ->
              addTarget(key, PreferenceScreenCoordinate(key, keyParams))
            }
          } else {
            addTarget(key, PreferenceScreenCoordinate(key))
          }
        } else {
          for (params in parametersSet) {
            val mapParams = (params as? DefaultParameters)?.staticParameters ?: emptyMap()
            val schema = PreferenceScreenRegistry.getScreenParametersSchema(key)
            val validatedParams = schema?.prepare(mapParams)
            addTarget(key, PreferenceScreenCoordinate(key, validatedParams))
          }
        }
      }
    }
    return targetsMap
  }

  private suspend fun processTargetsSet(
      screenKey: String,
      coordinates: Set<PreferenceScreenCoordinate>,
      request: GetScreensRequest,
      screens: MutableSet<ScreenDefinitionResponse>,
      globalPrefInstancesMap: MutableMap<String, MutableSet<Preference>>,
      globalPrefDefsMap: MutableMap<String, PreferenceDefinition>,
      globalPreconditionInstancesMap: MutableMap<String, MutableSet<EvaluatedPrecondition>>,
      globalPreconditionDefsMap: MutableMap<String, Precondition>,
      allTypeSpecs: MutableSet<TypeSpecDefinitionResponse>,
      scope: CoroutineScope,
      apiContext: ApiContext,
  ) {
    val screenInstances = mutableSetOf<Screen>()
    val allPreferenceRefs = mutableSetOf<PreferenceDefinitionReference>()
    var definitionMetadata: PreferenceScreenMetadata? = null

        var processedFirstCoordinate = false;

        for (coordinate in coordinates) {
            val screenMetadata = if (coordinate.keyParameters == null) {
                PreferenceScreenRegistry.createScreenInstanceForMetadata(application, screenKey, apiContext)
            } else {
                PreferenceScreenRegistry.create(application, coordinate)
            } ?: continue

            if (!screenMetadata.isExposable(application)) {
                continue
            }

            if (definitionMetadata == null) {
                definitionMetadata = screenMetadata
            }

            val values = coordinate.keyParameters?.values
            val params = if (values.isNullOrEmpty()) {
                null
            } else {
                Parameters(screenKey, values)
            }

            val instPreferenceRefs = mutableSetOf<PreferenceDefinitionReference>()

            screenMetadata.getPreferenceHierarchy(application, scope).forEachRecursivelyAsync { node ->
                val metadata = node.metadata
                if (!metadata.isExposable(application)) return@forEachRecursivelyAsync

                if (metadata !is PreferenceScreenMetadata) {
                    val prefDef = metadata.toDefinition(application, screenMetadata, apiContext)
                    globalPrefDefsMap[metadata.key] = prefDef

                if (metadata is ApiPreference<*, *>) {
                    metadata.preconditions.forEach { precondition ->
                        val desc = precondition.getDescription(application)
                        val id = precondition.descriptionRes?.toString() ?: desc
                        globalPreconditionDefsMap[id] = precondition.toPrecondition(application)
                    }
                    metadata.get.preconditions.forEach { precondition ->
                        val desc = precondition.getDescription(application)
                        val id = precondition.descriptionRes?.toString() ?: desc
                        globalPreconditionDefsMap[id] = precondition.toPrecondition(application)
                    }
                    metadata.set?.preconditions?.forEach { precondition ->
                        val desc = precondition.getDescription(application)
                        val id = precondition.descriptionRes?.toString() ?: desc
                        globalPreconditionDefsMap[id] = precondition.toPrecondition(application)
                    }
                }

                val prefInstance = metadata.toPreference(application, screenMetadata, params, PreferenceGetterFlags.ALL)
                val updatedInstance = if (request.includeDynamicData) {
                    prefInstance.copy(value = metadata.readValue(application, apiContext))
                } else {
                    prefInstance
                }

                    globalPrefInstancesMap.getOrPut(metadata.key) { mutableSetOf() }.add(updatedInstance)

                    val prefRef = PreferenceDefinitionReference(metadata.key, params)
                    instPreferenceRefs.add(prefRef)

                if(!processedFirstCoordinate){
                    allPreferenceRefs.add(prefRef)
                }
                if (request.includeTypeSpecs && metadata is ApiPreference<*, *>) {
                    allTypeSpecs.add(metadata.type.toTypeSpecResponse(application, apiContext))
                }
            }
        }
        //to evaluate only if dynamic data is true
        if (screenMetadata is PreferencesApiScreen) {
            val opContext = ApiOperationContext(
                context = application,
                apiContext = apiContext,
                parameters = screenMetadata.keyParameters ?: ValidatedKeyParameters.EMPTY
            )
            screenMetadata.screenPreconditions.forEach { precondition ->
                val result = precondition.evaluate(opContext)
                val desc = precondition.getDescription(application)
                val id = precondition.descriptionRes?.toString() ?: desc

                globalPreconditionDefsMap[id] = precondition.toPrecondition(application)

                if (request.includeDynamicData) {
                    val evaluated = EvaluatedPrecondition(
                        params = params,
                        success = result == Allowed,
                        failureReason = if (result is Disallowed) result.getReason(application) else null
                    )
                    globalPreconditionInstancesMap.getOrPut(id) { mutableSetOf() }.add(evaluated)
                }
            }
        }

            val intent = if (screenMetadata is PreferencesApiScreen) {
                screenMetadata.getLaunchIntent(application, apiContext, null)
            } else {
                screenMetadata.getLaunchIntent(application, null)
            }

        screenInstances.add(
            Screen(
                params = params,
                intent = intent,
            )
        )

            processedFirstCoordinate = true
        }

        if (definitionMetadata == null) return

        // Build Parameters Schema for the screen definition
        val keyParamsSchema = PreferenceScreenRegistry.getScreenParametersSchema(screenKey)
        val parametersSchema = keyParamsSchema?.toParametersSchema(application, apiContext, allTypeSpecs)

        // Build Screen Definition
        val screenDef = definitionMetadata.toScreenDefinition(application, parametersSchema, allPreferenceRefs)

    screens.add(
        ScreenDefinitionResponse(
            definition = screenDef,
            instances = if (request.includeDynamicData) screenInstances else null
        )
    )
  }



  override fun setPreferences(request: SetPreferencesRequest): Unit = runBlocking {
    checkPermission(request)
    if (!com.android.settingslib.catalyst.flags.Flags.settingsCatalystInfraUpdate26q4()) {
        return@runBlocking
    }
    val apiContext = PreferenceScreenRegistry.apiContextGenerator(application)
    val callingPid = Binder.getCallingPid()
    val callingUid = Binder.getCallingUid()
    for (req in request.requests) {
      var found = false
      PreferenceScreenRegistry.apiPreferenceScreenFactories.forEachKeyAsync { screenKey ->
        if (!found && req.key.startsWith(screenKey)) {
          val prefKey = req.key.substring(screenKey.length)
          val screenMetadata =
              PreferenceScreenRegistry.createScreenInstanceForMetadata(application, screenKey, apiContext)
          if (screenMetadata != null) {
            screenMetadata.getPreferenceHierarchy(application, this).forEachRecursivelyAsync {
                node ->
              val metadata = node.metadata
              if (metadata.key == prefKey) {
                if (metadata is PersistentPreference<*>) {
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

                  val reqValue = req.value
                  val rawValue = when (reqValue) {
                    is PreferenceValue.Boolean -> reqValue.value
                    is PreferenceValue.Int -> reqValue.value
                    is PreferenceValue.String -> reqValue.value
                    else -> null
                  }

                  @Suppress("UNCHECKED_CAST")
                  val preference = metadata as PersistentPreference<Any?>
                  val writePermit = preference.evalWritePermit(application, apiContext, callingPid, callingUid)
                      ?: preference.getWritePermit(application, rawValue, callingPid, callingUid)

                  if (writePermit != ReadWritePermit.ALLOW) {
                    throw SecurityException("Write permit denied ($writePermit) for preference ${metadata.key}")
                  }

                  val storage = metadata.getStorage(application, apiContext)
                  when (reqValue) {
                    is PreferenceValue.Boolean -> storage.setBoolean(prefKey, reqValue.value)
                    is PreferenceValue.Int -> storage.setInt(prefKey, reqValue.value)
                    is PreferenceValue.String -> storage.setString(prefKey, reqValue.value)
                  }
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
}

private const val DELIMITER_SECTION = "\u0000"
private const val DELIMITER_PAIR = "\u0001"
private const val DELIMITER_KV = "\u0002"

data class DecodedCursor(val screenKey: String, val params: Map<String, String>)

fun serializeCursor(screenKey: String, coordinate: PreferenceScreenCoordinate): String {
    val paramsString = coordinate.keyParameters?.values?.toSortedMap()
        ?.map { "${it.key}$DELIMITER_KV${it.value}" }
        ?.joinToString(DELIMITER_PAIR) ?: ""
    return "$screenKey$DELIMITER_SECTION$paramsString"
}

fun deserializeCursor(token: String): DecodedCursor? {
    val parts = token.split(DELIMITER_SECTION, limit = 2)
    if (parts.size != 2) return null
    val screenKey = parts[0]
    val paramsString = parts[1]
    val params = if (paramsString.isEmpty()) {
        emptyMap()
    } else {
        val map = mutableMapOf<String, String>()
        for (pairStr in paramsString.split(DELIMITER_PAIR)) {
            val kv = pairStr.split(DELIMITER_KV, limit = 2)
            if (kv.size != 2) return null
            map[kv[0]] = kv[1]
        }
        map
    }
    return DecodedCursor(screenKey, params)
}

fun isGreater(
    item: Pair<String, PreferenceScreenCoordinate>,
    cursor: DecodedCursor
): Boolean {
    if (item.first != cursor.screenKey) {
        return item.first > cursor.screenKey
    }
    val itemParamsStr = item.second.keyParameters?.values?.toSortedMap()?.toString() ?: ""
    val cursorParamsStr = cursor.params.toSortedMap().toString()
    return itemParamsStr > cursorParamsStr
}