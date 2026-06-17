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

package com.android.settingslib.service

import android.Manifest.permission.WRITE_SYSTEM_PREFERENCES
import android.os.Binder
import android.os.Build
import android.os.DeadSystemException
import android.os.OutcomeReceiver
import android.service.settings.preferences.GetValueRequest
import android.service.settings.preferences.GetValueResult
import android.service.settings.preferences.MetadataRequest
import android.service.settings.preferences.MetadataResult
import android.service.settings.preferences.SetValueRequest
import android.service.settings.preferences.SetValueResult
import android.util.Log
import androidx.annotation.RequiresApi
import com.android.settingslib.graph.GetPreferenceGraphApiHandler
import com.android.settingslib.graph.GetPreferenceGraphRequest
import com.android.settingslib.graph.PreferenceGetterApiHandler
import com.android.settingslib.graph.PreferenceGetterFlags
import com.android.settingslib.graph.PreferenceSetterApiHandler
import com.android.settingslib.ipc.ApiPermissionChecker
import com.android.settingslib.ipc.AppOpApiPermissionChecker
import com.android.settingslib.metadata.PreferenceRemoteOpMetricsLogger
import com.android.settingslib.metadata.PreferenceScreenRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

@RequiresApi(Build.VERSION_CODES.BAKLAVA)
class SettingsPreferenceService
@JvmOverloads
constructor(
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    metricsLogger: PreferenceRemoteOpMetricsLogger? = null,
) : android.service.settings.preferences.SettingsPreferenceService() {

    private val getApiHandler: PreferenceGetterApiHandler
    private val setApiHandler: PreferenceSetterApiHandler
    private val graphApi: GetPreferenceGraphApiHandler

    init {
        // SettingsPreferenceService specifies READ_SYSTEM_PREFERENCES permission in
        // AndroidManifest.xml
        getApiHandler =
            PreferenceGetterApiHandler(1, ApiPermissionChecker.alwaysAllow(), metricsLogger)
        setApiHandler =
            PreferenceSetterApiHandler(
                2,
                AppOpApiPermissionChecker(OPSTR_WRITE_SYSTEM_PREFERENCES, WRITE_SYSTEM_PREFERENCES),
                metricsLogger,
            )
        graphApi =
            GetPreferenceGraphApiHandler(3, ApiPermissionChecker.alwaysAllow(), metricsLogger)
    }

    override fun onGetAllPreferenceMetadata(
        request: MetadataRequest,
        callback: OutcomeReceiver<MetadataResult, Exception>,
    ) {
        // MUST get pid/uid in binder thread
        val callingPid = Binder.getCallingPid()
        val callingUid = Binder.getCallingUid()
        launchSafe("GetAllPreferenceMetadata", callingPid, callingUid, callback::onError) {
            val graphProto =
                graphApi.invoke(
                    application,
                    callingPid,
                    callingUid,
                    GetPreferenceGraphRequest(flags = PreferenceGetterFlags.METADATA),
                )
            val result =
                transformCatalystGetMetadataResponse(this@SettingsPreferenceService, graphProto)
            callback.onResult(result)
        }
    }

    override fun onGetPreferenceValue(
        request: GetValueRequest,
        callback: OutcomeReceiver<GetValueResult, Exception>,
    ) {
        // MUST get pid/uid in binder thread
        val callingPid = Binder.getCallingPid()
        val callingUid = Binder.getCallingUid()
        launchSafe("GetPreferenceValue", callingPid, callingUid, callback::onError) {
            val rawPrefKey = request.preferenceKey
            val hasSlash = rawPrefKey.contains("/")
            val screenKey = when {
                hasSlash -> rawPrefKey.substringBefore("/")
                PreferenceScreenRegistry.apiPreferenceScreenFactories[request.screenKey] != null -> request.screenKey
                else -> PreferenceScreenRegistry.getScreenKeyForPreference(this@SettingsPreferenceService, rawPrefKey)
            }
            val preferenceKey = if (hasSlash) rawPrefKey.substringAfter("/") else rawPrefKey

            if (screenKey == null) {
                callback.onResult(GetValueResult.Builder(GetValueResult.RESULT_UNSUPPORTED).build())
                return@launchSafe
            }

            val resolvedRequest = GetValueRequest.Builder(screenKey, preferenceKey).build()
            val apiRequest = transformFrameworkGetValueRequest(resolvedRequest)
            val response = getApiHandler.invoke(application, callingPid, callingUid, apiRequest)
            val result =
                transformCatalystGetValueResponse(
                    this@SettingsPreferenceService,
                    resolvedRequest,
                    response,
                )
            if (result == null) {
                callback.onError(IllegalStateException("No response"))
            } else {
                callback.onResult(result)
            }
        }
    }

    override fun onSetPreferenceValue(
        request: SetValueRequest,
        callback: OutcomeReceiver<SetValueResult, Exception>,
    ) {
        // MUST get pid/uid in binder thread
        val callingPid = Binder.getCallingPid()
        val callingUid = Binder.getCallingUid()
        launchSafe("SetPreferenceValue", callingPid, callingUid, callback::onError) {
            val rawPrefKey = request.preferenceKey
            val hasSlash = rawPrefKey.contains("/")
            val screenKey = when {
                hasSlash -> rawPrefKey.substringBefore("/")
                PreferenceScreenRegistry.apiPreferenceScreenFactories[request.screenKey] != null -> request.screenKey
                else -> PreferenceScreenRegistry.getScreenKeyForPreference(this@SettingsPreferenceService, rawPrefKey)
            }
            val preferenceKey = if (hasSlash) rawPrefKey.substringAfter("/") else rawPrefKey

            if (screenKey == null) {
                callback.onResult(
                    SetValueResult.Builder(SetValueResult.RESULT_UNSUPPORTED).build()
                )
                return@launchSafe
            }

            val resolvedRequest = SetValueRequest.Builder(screenKey, preferenceKey, request.preferenceValue).build()
            val apiRequest = transformFrameworkSetValueRequest(resolvedRequest)
            if (apiRequest == null) {
                callback.onResult(
                    SetValueResult.Builder(SetValueResult.RESULT_INVALID_REQUEST).build()
                )
            } else {
                val response =
                    setApiHandler.invoke(application, callingPid, callingUid, apiRequest)
                callback.onResult(transformCatalystSetValueResponse(response))
            }
        }
    }

    private fun launchSafe(
        methodName: String,
        callingPid: Int,
        callingUid: Int,
        onError: (Exception) -> Unit,
        block: suspend () -> Unit,
    ) {
        Log.i(TAG, "$methodName pid=$callingPid uid=$callingUid")
        scope.launch {
            try {
                block()
            } catch (e: Exception) {
                // Check for DeadSystemException or its runtime wrapper cause.
                // This is necessary because DeadSystemRuntimeException is @hide.
                if (e is DeadSystemException || e.cause is DeadSystemException) {
                    Log.w(TAG, "DeadSystemException (swallowing) in $methodName", e)
                    return@launch
                }

                Log.e(TAG, "$methodName pid=$callingPid uid=$callingUid", e)
                try {
                    onError(e)
                } catch (ex: Exception) {
                    if (ex is DeadSystemException || ex.cause is DeadSystemException) {
                        Log.w(TAG, "Failed to report error due to DeadSystemException", ex)
                    } else {
                        throw ex
                    }
                }
            }
        }
    }

    companion object {
        private const val TAG = "PrefServiceForGraph"
        // AppOpsManager.OPSTR_WRITE_SYSTEM_PREFERENCES is hidden
        private const val OPSTR_WRITE_SYSTEM_PREFERENCES = "android:write_system_preferences"
    }
}
