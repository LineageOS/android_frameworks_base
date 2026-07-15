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

package com.android.systemui.contextualcursor.data.repository

import android.provider.DeviceConfig
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.android.internal.config.sysui.SystemUiDeviceConfigFlags
import com.android.systemui.contextualcursor.data.model.GestureDetectionParameters
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.util.DeviceConfigProxy
import java.util.concurrent.Executor
import javax.inject.Inject
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.withContext

@SysUISingleton
class GestureDetectionRepository
@Inject
constructor(
    private val deviceConfigProxy: DeviceConfigProxy,
    @Background private val backgroundContext: CoroutineContext,
    @Background private val backgroundExecutor: Executor,
) {
    var parameters by mutableStateOf(GestureDetectionParameters())
        private set

    /**
     * Asynchronously updates the parameters to reflect the values in
     * SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_* flags.
     */
    suspend fun syncWithDeviceConfig() {
        withContext(backgroundContext) {
            setFromDeviceConfig()

            callbackFlow {
                    val listener = DeviceConfig.OnPropertiesChangedListener { trySend(it) }

                    deviceConfigProxy.addOnPropertiesChangedListener(
                        DeviceConfig.NAMESPACE_SYSTEMUI,
                        backgroundExecutor,
                        listener,
                    )

                    awaitClose { deviceConfigProxy.removeOnPropertiesChangedListener(listener) }
                }
                .filter { properties ->
                    properties.namespace == DeviceConfig.NAMESPACE_SYSTEMUI &&
                        allDeviceConfigFlags.any { properties.keyset.contains(it) }
                }
                .collect { setFromDeviceConfig() }
        }
    }

    private suspend fun setFromDeviceConfig() {
        // LINT.IfChange(setFromDeviceConfig)
        parameters =
            GestureDetectionParameters(
                loggingForFeedback =
                    deviceConfigProxy.getBoolean(
                        DeviceConfig.NAMESPACE_SYSTEMUI,
                        SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_LOGGING_FOR_FEEDBACK,
                        default.loggingForFeedback,
                    ),
                cooldownMs =
                    deviceConfigProxy.getLong(
                        DeviceConfig.NAMESPACE_SYSTEMUI,
                        SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_COOLDOWN_MS,
                        default.cooldownMs,
                    ),
                idleThresholdMs =
                    deviceConfigProxy.getLong(
                        DeviceConfig.NAMESPACE_SYSTEMUI,
                        SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_IDLE_THRESHOLD_MS,
                        default.idleThresholdMs,
                    ),
                idleIgnoreForwardMs =
                    deviceConfigProxy.getLong(
                        DeviceConfig.NAMESPACE_SYSTEMUI,
                        SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_IDLE_IGNORE_FORWARD_MS,
                        default.idleIgnoreForwardMs,
                    ),
                postClickIgnoreMs =
                    deviceConfigProxy.getLong(
                        DeviceConfig.NAMESPACE_SYSTEMUI,
                        SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_POST_CLICK_IGNORE_MS,
                        default.postClickIgnoreMs,
                    ),
            )
        // LINT.ThenChange(:allDeviceConfigFlags)
    }

    companion object {
        private val allDeviceConfigFlags =
            setOf(
                // LINT.IfChange(allDeviceConfigFlags)
                SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_LOGGING_FOR_FEEDBACK,
                SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_COOLDOWN_MS,
                SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_IDLE_THRESHOLD_MS,
                SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_POST_CLICK_IGNORE_MS,
                // LINT.ThenChange(:setFromDeviceConfig)
            )

        private val default = GestureDetectionParameters()
    }
}
