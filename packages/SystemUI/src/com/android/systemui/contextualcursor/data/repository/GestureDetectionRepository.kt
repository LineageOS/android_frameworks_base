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
import com.android.systemui.contextualcursor.data.model.GestureDetectionParameters.V2LevelParameters
import com.android.systemui.contextualcursor.data.model.GestureDetectionParameters.V2Parameters
import com.android.systemui.contextualcursor.data.model.GestureDetectionParameters.V3TriggerThresholds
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
                useV3 =
                    deviceConfigProxy.getBoolean(
                        DeviceConfig.NAMESPACE_SYSTEMUI,
                        SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_USE_V3,
                        default.useV3,
                    ),
                v2 =
                    V2Parameters(
                        level0 =
                            V2LevelParameters(
                                windowSizeMs =
                                    deviceConfigProxy.getInt(
                                        DeviceConfig.NAMESPACE_SYSTEMUI,
                                        SystemUiDeviceConfigFlags
                                            .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_0_WINDOW_SIZE_MS,
                                        default.v2.level0.windowSizeMs,
                                    ),
                                maxTurnCosine =
                                    deviceConfigProxy.getFloat(
                                        DeviceConfig.NAMESPACE_SYSTEMUI,
                                        SystemUiDeviceConfigFlags
                                            .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_0_MAX_TURN_COSINE,
                                        default.v2.level0.maxTurnCosine,
                                    ),
                                minTurnCount =
                                    deviceConfigProxy.getInt(
                                        DeviceConfig.NAMESPACE_SYSTEMUI,
                                        SystemUiDeviceConfigFlags
                                            .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_0_MIN_TURN_COUNT,
                                        default.v2.level0.minTurnCount,
                                    ),
                                minPathLengthDip =
                                    deviceConfigProxy.getInt(
                                        DeviceConfig.NAMESPACE_SYSTEMUI,
                                        SystemUiDeviceConfigFlags
                                            .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_0_MIN_PATH_LENGTH_DIP,
                                        default.v2.level0.minPathLengthDip,
                                    ),
                                minPeakSpeedDipms =
                                    deviceConfigProxy.getFloat(
                                        DeviceConfig.NAMESPACE_SYSTEMUI,
                                        SystemUiDeviceConfigFlags
                                            .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_0_MIN_PEAK_SPEED_DIPMS,
                                        default.v2.level0.minPeakSpeedDipms,
                                    ),
                                minTurnSpeedDipms =
                                    deviceConfigProxy.getFloat(
                                        DeviceConfig.NAMESPACE_SYSTEMUI,
                                        SystemUiDeviceConfigFlags
                                            .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_0_MIN_TURN_SPEED_DIPMS,
                                        default.v2.level0.minTurnSpeedDipms,
                                    ),
                                minTurnSegmentLengthDip =
                                    deviceConfigProxy.getFloat(
                                        DeviceConfig.NAMESPACE_SYSTEMUI,
                                        SystemUiDeviceConfigFlags
                                            .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_0_MIN_TURN_SEGMENT_LENGTH_DIP,
                                        default.v2.level0.minTurnSegmentLengthDip,
                                    ),
                            ),
                        level1 =
                            V2LevelParameters(
                                windowSizeMs =
                                    deviceConfigProxy.getInt(
                                        DeviceConfig.NAMESPACE_SYSTEMUI,
                                        SystemUiDeviceConfigFlags
                                            .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_1_WINDOW_SIZE_MS,
                                        default.v2.level1.windowSizeMs,
                                    ),
                                maxTurnCosine =
                                    deviceConfigProxy.getFloat(
                                        DeviceConfig.NAMESPACE_SYSTEMUI,
                                        SystemUiDeviceConfigFlags
                                            .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_1_MAX_TURN_COSINE,
                                        default.v2.level1.maxTurnCosine,
                                    ),
                                minTurnCount =
                                    deviceConfigProxy.getInt(
                                        DeviceConfig.NAMESPACE_SYSTEMUI,
                                        SystemUiDeviceConfigFlags
                                            .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_1_MIN_TURN_COUNT,
                                        default.v2.level1.minTurnCount,
                                    ),
                                minPathLengthDip =
                                    deviceConfigProxy.getInt(
                                        DeviceConfig.NAMESPACE_SYSTEMUI,
                                        SystemUiDeviceConfigFlags
                                            .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_1_MIN_PATH_LENGTH_DIP,
                                        default.v2.level1.minPathLengthDip,
                                    ),
                                minPeakSpeedDipms =
                                    deviceConfigProxy.getFloat(
                                        DeviceConfig.NAMESPACE_SYSTEMUI,
                                        SystemUiDeviceConfigFlags
                                            .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_1_MIN_PEAK_SPEED_DIPMS,
                                        default.v2.level1.minPeakSpeedDipms,
                                    ),
                                minTurnSpeedDipms =
                                    deviceConfigProxy.getFloat(
                                        DeviceConfig.NAMESPACE_SYSTEMUI,
                                        SystemUiDeviceConfigFlags
                                            .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_1_MIN_TURN_SPEED_DIPMS,
                                        default.v2.level1.minTurnSpeedDipms,
                                    ),
                                minTurnSegmentLengthDip =
                                    deviceConfigProxy.getFloat(
                                        DeviceConfig.NAMESPACE_SYSTEMUI,
                                        SystemUiDeviceConfigFlags
                                            .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_1_MIN_TURN_SEGMENT_LENGTH_DIP,
                                        default.v2.level1.minTurnSegmentLengthDip,
                                    ),
                            ),
                        level2 =
                            V2LevelParameters(
                                windowSizeMs =
                                    deviceConfigProxy.getInt(
                                        DeviceConfig.NAMESPACE_SYSTEMUI,
                                        SystemUiDeviceConfigFlags
                                            .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_2_WINDOW_SIZE_MS,
                                        default.v2.level2.windowSizeMs,
                                    ),
                                maxTurnCosine =
                                    deviceConfigProxy.getFloat(
                                        DeviceConfig.NAMESPACE_SYSTEMUI,
                                        SystemUiDeviceConfigFlags
                                            .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_2_MAX_TURN_COSINE,
                                        default.v2.level2.maxTurnCosine,
                                    ),
                                minTurnCount =
                                    deviceConfigProxy.getInt(
                                        DeviceConfig.NAMESPACE_SYSTEMUI,
                                        SystemUiDeviceConfigFlags
                                            .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_2_MIN_TURN_COUNT,
                                        default.v2.level2.minTurnCount,
                                    ),
                                minPathLengthDip =
                                    deviceConfigProxy.getInt(
                                        DeviceConfig.NAMESPACE_SYSTEMUI,
                                        SystemUiDeviceConfigFlags
                                            .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_2_MIN_PATH_LENGTH_DIP,
                                        default.v2.level2.minPathLengthDip,
                                    ),
                                minPeakSpeedDipms =
                                    deviceConfigProxy.getFloat(
                                        DeviceConfig.NAMESPACE_SYSTEMUI,
                                        SystemUiDeviceConfigFlags
                                            .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_2_MIN_PEAK_SPEED_DIPMS,
                                        default.v2.level2.minPeakSpeedDipms,
                                    ),
                                minTurnSpeedDipms =
                                    deviceConfigProxy.getFloat(
                                        DeviceConfig.NAMESPACE_SYSTEMUI,
                                        SystemUiDeviceConfigFlags
                                            .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_2_MIN_TURN_SPEED_DIPMS,
                                        default.v2.level2.minTurnSpeedDipms,
                                    ),
                                minTurnSegmentLengthDip =
                                    deviceConfigProxy.getFloat(
                                        DeviceConfig.NAMESPACE_SYSTEMUI,
                                        SystemUiDeviceConfigFlags
                                            .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_2_MIN_TURN_SEGMENT_LENGTH_DIP,
                                        default.v2.level2.minTurnSegmentLengthDip,
                                    ),
                            ),
                        level3 =
                            V2LevelParameters(
                                windowSizeMs =
                                    deviceConfigProxy.getInt(
                                        DeviceConfig.NAMESPACE_SYSTEMUI,
                                        SystemUiDeviceConfigFlags
                                            .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_3_WINDOW_SIZE_MS,
                                        default.v2.level3.windowSizeMs,
                                    ),
                                maxTurnCosine =
                                    deviceConfigProxy.getFloat(
                                        DeviceConfig.NAMESPACE_SYSTEMUI,
                                        SystemUiDeviceConfigFlags
                                            .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_3_MAX_TURN_COSINE,
                                        default.v2.level3.maxTurnCosine,
                                    ),
                                minTurnCount =
                                    deviceConfigProxy.getInt(
                                        DeviceConfig.NAMESPACE_SYSTEMUI,
                                        SystemUiDeviceConfigFlags
                                            .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_3_MIN_TURN_COUNT,
                                        default.v2.level3.minTurnCount,
                                    ),
                                minPathLengthDip =
                                    deviceConfigProxy.getInt(
                                        DeviceConfig.NAMESPACE_SYSTEMUI,
                                        SystemUiDeviceConfigFlags
                                            .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_3_MIN_PATH_LENGTH_DIP,
                                        default.v2.level3.minPathLengthDip,
                                    ),
                                minPeakSpeedDipms =
                                    deviceConfigProxy.getFloat(
                                        DeviceConfig.NAMESPACE_SYSTEMUI,
                                        SystemUiDeviceConfigFlags
                                            .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_3_MIN_PEAK_SPEED_DIPMS,
                                        default.v2.level3.minPeakSpeedDipms,
                                    ),
                                minTurnSpeedDipms =
                                    deviceConfigProxy.getFloat(
                                        DeviceConfig.NAMESPACE_SYSTEMUI,
                                        SystemUiDeviceConfigFlags
                                            .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_3_MIN_TURN_SPEED_DIPMS,
                                        default.v2.level3.minTurnSpeedDipms,
                                    ),
                                minTurnSegmentLengthDip =
                                    deviceConfigProxy.getFloat(
                                        DeviceConfig.NAMESPACE_SYSTEMUI,
                                        SystemUiDeviceConfigFlags
                                            .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_3_MIN_TURN_SEGMENT_LENGTH_DIP,
                                        default.v2.level3.minTurnSegmentLengthDip,
                                    ),
                            ),
                        level0_mouse =
                            V2LevelParameters(
                                windowSizeMs =
                                    deviceConfigProxy.getInt(
                                        DeviceConfig.NAMESPACE_SYSTEMUI,
                                        SystemUiDeviceConfigFlags
                                            .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_0_MOUSE_WINDOW_SIZE_MS,
                                        default.v2.level0_mouse.windowSizeMs,
                                    ),
                                maxTurnCosine =
                                    deviceConfigProxy.getFloat(
                                        DeviceConfig.NAMESPACE_SYSTEMUI,
                                        SystemUiDeviceConfigFlags
                                            .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_0_MOUSE_MAX_TURN_COSINE,
                                        default.v2.level0_mouse.maxTurnCosine,
                                    ),
                                minTurnCount =
                                    deviceConfigProxy.getInt(
                                        DeviceConfig.NAMESPACE_SYSTEMUI,
                                        SystemUiDeviceConfigFlags
                                            .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_0_MOUSE_MIN_TURN_COUNT,
                                        default.v2.level0_mouse.minTurnCount,
                                    ),
                                minPathLengthDip =
                                    deviceConfigProxy.getInt(
                                        DeviceConfig.NAMESPACE_SYSTEMUI,
                                        SystemUiDeviceConfigFlags
                                            .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_0_MOUSE_MIN_PATH_LENGTH_DIP,
                                        default.v2.level0_mouse.minPathLengthDip,
                                    ),
                                minPeakSpeedDipms =
                                    deviceConfigProxy.getFloat(
                                        DeviceConfig.NAMESPACE_SYSTEMUI,
                                        SystemUiDeviceConfigFlags
                                            .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_0_MOUSE_MIN_PEAK_SPEED_DIPMS,
                                        default.v2.level0_mouse.minPeakSpeedDipms,
                                    ),
                                minTurnSpeedDipms =
                                    deviceConfigProxy.getFloat(
                                        DeviceConfig.NAMESPACE_SYSTEMUI,
                                        SystemUiDeviceConfigFlags
                                            .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_0_MOUSE_MIN_TURN_SPEED_DIPMS,
                                        default.v2.level0_mouse.minTurnSpeedDipms,
                                    ),
                                minTurnSegmentLengthDip =
                                    deviceConfigProxy.getFloat(
                                        DeviceConfig.NAMESPACE_SYSTEMUI,
                                        SystemUiDeviceConfigFlags
                                            .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_0_MOUSE_MIN_TURN_SEGMENT_LENGTH_DIP,
                                        default.v2.level0_mouse.minTurnSegmentLengthDip,
                                    ),
                            ),
                        level1_mouse =
                            V2LevelParameters(
                                windowSizeMs =
                                    deviceConfigProxy.getInt(
                                        DeviceConfig.NAMESPACE_SYSTEMUI,
                                        SystemUiDeviceConfigFlags
                                            .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_1_MOUSE_WINDOW_SIZE_MS,
                                        default.v2.level1_mouse.windowSizeMs,
                                    ),
                                maxTurnCosine =
                                    deviceConfigProxy.getFloat(
                                        DeviceConfig.NAMESPACE_SYSTEMUI,
                                        SystemUiDeviceConfigFlags
                                            .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_1_MOUSE_MAX_TURN_COSINE,
                                        default.v2.level1_mouse.maxTurnCosine,
                                    ),
                                minTurnCount =
                                    deviceConfigProxy.getInt(
                                        DeviceConfig.NAMESPACE_SYSTEMUI,
                                        SystemUiDeviceConfigFlags
                                            .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_1_MOUSE_MIN_TURN_COUNT,
                                        default.v2.level1_mouse.minTurnCount,
                                    ),
                                minPathLengthDip =
                                    deviceConfigProxy.getInt(
                                        DeviceConfig.NAMESPACE_SYSTEMUI,
                                        SystemUiDeviceConfigFlags
                                            .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_1_MOUSE_MIN_PATH_LENGTH_DIP,
                                        default.v2.level1_mouse.minPathLengthDip,
                                    ),
                                minPeakSpeedDipms =
                                    deviceConfigProxy.getFloat(
                                        DeviceConfig.NAMESPACE_SYSTEMUI,
                                        SystemUiDeviceConfigFlags
                                            .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_1_MOUSE_MIN_PEAK_SPEED_DIPMS,
                                        default.v2.level1_mouse.minPeakSpeedDipms,
                                    ),
                                minTurnSpeedDipms =
                                    deviceConfigProxy.getFloat(
                                        DeviceConfig.NAMESPACE_SYSTEMUI,
                                        SystemUiDeviceConfigFlags
                                            .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_1_MOUSE_MIN_TURN_SPEED_DIPMS,
                                        default.v2.level1_mouse.minTurnSpeedDipms,
                                    ),
                                minTurnSegmentLengthDip =
                                    deviceConfigProxy.getFloat(
                                        DeviceConfig.NAMESPACE_SYSTEMUI,
                                        SystemUiDeviceConfigFlags
                                            .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_1_MOUSE_MIN_TURN_SEGMENT_LENGTH_DIP,
                                        default.v2.level1_mouse.minTurnSegmentLengthDip,
                                    ),
                            ),
                        level2_mouse =
                            V2LevelParameters(
                                windowSizeMs =
                                    deviceConfigProxy.getInt(
                                        DeviceConfig.NAMESPACE_SYSTEMUI,
                                        SystemUiDeviceConfigFlags
                                            .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_2_MOUSE_WINDOW_SIZE_MS,
                                        default.v2.level2_mouse.windowSizeMs,
                                    ),
                                maxTurnCosine =
                                    deviceConfigProxy.getFloat(
                                        DeviceConfig.NAMESPACE_SYSTEMUI,
                                        SystemUiDeviceConfigFlags
                                            .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_2_MOUSE_MAX_TURN_COSINE,
                                        default.v2.level2_mouse.maxTurnCosine,
                                    ),
                                minTurnCount =
                                    deviceConfigProxy.getInt(
                                        DeviceConfig.NAMESPACE_SYSTEMUI,
                                        SystemUiDeviceConfigFlags
                                            .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_2_MOUSE_MIN_TURN_COUNT,
                                        default.v2.level2_mouse.minTurnCount,
                                    ),
                                minPathLengthDip =
                                    deviceConfigProxy.getInt(
                                        DeviceConfig.NAMESPACE_SYSTEMUI,
                                        SystemUiDeviceConfigFlags
                                            .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_2_MOUSE_MIN_PATH_LENGTH_DIP,
                                        default.v2.level2_mouse.minPathLengthDip,
                                    ),
                                minPeakSpeedDipms =
                                    deviceConfigProxy.getFloat(
                                        DeviceConfig.NAMESPACE_SYSTEMUI,
                                        SystemUiDeviceConfigFlags
                                            .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_2_MOUSE_MIN_PEAK_SPEED_DIPMS,
                                        default.v2.level2_mouse.minPeakSpeedDipms,
                                    ),
                                minTurnSpeedDipms =
                                    deviceConfigProxy.getFloat(
                                        DeviceConfig.NAMESPACE_SYSTEMUI,
                                        SystemUiDeviceConfigFlags
                                            .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_2_MOUSE_MIN_TURN_SPEED_DIPMS,
                                        default.v2.level2_mouse.minTurnSpeedDipms,
                                    ),
                                minTurnSegmentLengthDip =
                                    deviceConfigProxy.getFloat(
                                        DeviceConfig.NAMESPACE_SYSTEMUI,
                                        SystemUiDeviceConfigFlags
                                            .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_2_MOUSE_MIN_TURN_SEGMENT_LENGTH_DIP,
                                        default.v2.level2_mouse.minTurnSegmentLengthDip,
                                    ),
                            ),
                        level3_mouse =
                            V2LevelParameters(
                                windowSizeMs =
                                    deviceConfigProxy.getInt(
                                        DeviceConfig.NAMESPACE_SYSTEMUI,
                                        SystemUiDeviceConfigFlags
                                            .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_3_MOUSE_WINDOW_SIZE_MS,
                                        default.v2.level3_mouse.windowSizeMs,
                                    ),
                                maxTurnCosine =
                                    deviceConfigProxy.getFloat(
                                        DeviceConfig.NAMESPACE_SYSTEMUI,
                                        SystemUiDeviceConfigFlags
                                            .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_3_MOUSE_MAX_TURN_COSINE,
                                        default.v2.level3_mouse.maxTurnCosine,
                                    ),
                                minTurnCount =
                                    deviceConfigProxy.getInt(
                                        DeviceConfig.NAMESPACE_SYSTEMUI,
                                        SystemUiDeviceConfigFlags
                                            .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_3_MOUSE_MIN_TURN_COUNT,
                                        default.v2.level3_mouse.minTurnCount,
                                    ),
                                minPathLengthDip =
                                    deviceConfigProxy.getInt(
                                        DeviceConfig.NAMESPACE_SYSTEMUI,
                                        SystemUiDeviceConfigFlags
                                            .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_3_MOUSE_MIN_PATH_LENGTH_DIP,
                                        default.v2.level3_mouse.minPathLengthDip,
                                    ),
                                minPeakSpeedDipms =
                                    deviceConfigProxy.getFloat(
                                        DeviceConfig.NAMESPACE_SYSTEMUI,
                                        SystemUiDeviceConfigFlags
                                            .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_3_MOUSE_MIN_PEAK_SPEED_DIPMS,
                                        default.v2.level3_mouse.minPeakSpeedDipms,
                                    ),
                                minTurnSpeedDipms =
                                    deviceConfigProxy.getFloat(
                                        DeviceConfig.NAMESPACE_SYSTEMUI,
                                        SystemUiDeviceConfigFlags
                                            .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_3_MOUSE_MIN_TURN_SPEED_DIPMS,
                                        default.v2.level3_mouse.minTurnSpeedDipms,
                                    ),
                                minTurnSegmentLengthDip =
                                    deviceConfigProxy.getFloat(
                                        DeviceConfig.NAMESPACE_SYSTEMUI,
                                        SystemUiDeviceConfigFlags
                                            .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_3_MOUSE_MIN_TURN_SEGMENT_LENGTH_DIP,
                                        default.v2.level3_mouse.minTurnSegmentLengthDip,
                                    ),
                            ),
                    ),
                v3TriggerThresholds =
                    V3TriggerThresholds(
                        level0 =
                            deviceConfigProxy.getFloat(
                                DeviceConfig.NAMESPACE_SYSTEMUI,
                                SystemUiDeviceConfigFlags
                                    .CONTEXTUAL_CURSOR_GESTURE_V3_LEVEL_0_TRIGGER_THRESHOLD,
                                default.v3TriggerThresholds.level0,
                            ),
                        level1 =
                            deviceConfigProxy.getFloat(
                                DeviceConfig.NAMESPACE_SYSTEMUI,
                                SystemUiDeviceConfigFlags
                                    .CONTEXTUAL_CURSOR_GESTURE_V3_LEVEL_1_TRIGGER_THRESHOLD,
                                default.v3TriggerThresholds.level1,
                            ),
                        level2 =
                            deviceConfigProxy.getFloat(
                                DeviceConfig.NAMESPACE_SYSTEMUI,
                                SystemUiDeviceConfigFlags
                                    .CONTEXTUAL_CURSOR_GESTURE_V3_LEVEL_2_TRIGGER_THRESHOLD,
                                default.v3TriggerThresholds.level2,
                            ),
                        level3 =
                            deviceConfigProxy.getFloat(
                                DeviceConfig.NAMESPACE_SYSTEMUI,
                                SystemUiDeviceConfigFlags
                                    .CONTEXTUAL_CURSOR_GESTURE_V3_LEVEL_3_TRIGGER_THRESHOLD,
                                default.v3TriggerThresholds.level3,
                            ),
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
                SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_USE_V3,
                SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_0_WINDOW_SIZE_MS,
                SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_0_MAX_TURN_COSINE,
                SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_0_MIN_TURN_COUNT,
                SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_0_MIN_PATH_LENGTH_DIP,
                SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_0_MIN_PEAK_SPEED_DIPMS,
                SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_0_MIN_TURN_SPEED_DIPMS,
                SystemUiDeviceConfigFlags
                    .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_0_MIN_TURN_SEGMENT_LENGTH_DIP,
                SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_1_WINDOW_SIZE_MS,
                SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_1_MAX_TURN_COSINE,
                SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_1_MIN_TURN_COUNT,
                SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_1_MIN_PATH_LENGTH_DIP,
                SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_1_MIN_PEAK_SPEED_DIPMS,
                SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_1_MIN_TURN_SPEED_DIPMS,
                SystemUiDeviceConfigFlags
                    .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_1_MIN_TURN_SEGMENT_LENGTH_DIP,
                SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_2_WINDOW_SIZE_MS,
                SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_2_MAX_TURN_COSINE,
                SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_2_MIN_TURN_COUNT,
                SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_2_MIN_PATH_LENGTH_DIP,
                SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_2_MIN_PEAK_SPEED_DIPMS,
                SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_2_MIN_TURN_SPEED_DIPMS,
                SystemUiDeviceConfigFlags
                    .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_2_MIN_TURN_SEGMENT_LENGTH_DIP,
                SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_3_WINDOW_SIZE_MS,
                SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_3_MAX_TURN_COSINE,
                SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_3_MIN_TURN_COUNT,
                SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_3_MIN_PATH_LENGTH_DIP,
                SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_3_MIN_PEAK_SPEED_DIPMS,
                SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_3_MIN_TURN_SPEED_DIPMS,
                SystemUiDeviceConfigFlags
                    .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_3_MIN_TURN_SEGMENT_LENGTH_DIP,
                SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_0_MOUSE_WINDOW_SIZE_MS,
                SystemUiDeviceConfigFlags
                    .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_0_MOUSE_MAX_TURN_COSINE,
                SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_0_MOUSE_MIN_TURN_COUNT,
                SystemUiDeviceConfigFlags
                    .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_0_MOUSE_MIN_PATH_LENGTH_DIP,
                SystemUiDeviceConfigFlags
                    .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_0_MOUSE_MIN_PEAK_SPEED_DIPMS,
                SystemUiDeviceConfigFlags
                    .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_0_MOUSE_MIN_TURN_SPEED_DIPMS,
                SystemUiDeviceConfigFlags
                    .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_0_MOUSE_MIN_TURN_SEGMENT_LENGTH_DIP,
                SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_1_MOUSE_WINDOW_SIZE_MS,
                SystemUiDeviceConfigFlags
                    .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_1_MOUSE_MAX_TURN_COSINE,
                SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_1_MOUSE_MIN_TURN_COUNT,
                SystemUiDeviceConfigFlags
                    .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_1_MOUSE_MIN_PATH_LENGTH_DIP,
                SystemUiDeviceConfigFlags
                    .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_1_MOUSE_MIN_PEAK_SPEED_DIPMS,
                SystemUiDeviceConfigFlags
                    .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_1_MOUSE_MIN_TURN_SPEED_DIPMS,
                SystemUiDeviceConfigFlags
                    .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_1_MOUSE_MIN_TURN_SEGMENT_LENGTH_DIP,
                SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_2_MOUSE_WINDOW_SIZE_MS,
                SystemUiDeviceConfigFlags
                    .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_2_MOUSE_MAX_TURN_COSINE,
                SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_2_MOUSE_MIN_TURN_COUNT,
                SystemUiDeviceConfigFlags
                    .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_2_MOUSE_MIN_PATH_LENGTH_DIP,
                SystemUiDeviceConfigFlags
                    .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_2_MOUSE_MIN_PEAK_SPEED_DIPMS,
                SystemUiDeviceConfigFlags
                    .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_2_MOUSE_MIN_TURN_SPEED_DIPMS,
                SystemUiDeviceConfigFlags
                    .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_2_MOUSE_MIN_TURN_SEGMENT_LENGTH_DIP,
                SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_3_MOUSE_WINDOW_SIZE_MS,
                SystemUiDeviceConfigFlags
                    .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_3_MOUSE_MAX_TURN_COSINE,
                SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_3_MOUSE_MIN_TURN_COUNT,
                SystemUiDeviceConfigFlags
                    .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_3_MOUSE_MIN_PATH_LENGTH_DIP,
                SystemUiDeviceConfigFlags
                    .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_3_MOUSE_MIN_PEAK_SPEED_DIPMS,
                SystemUiDeviceConfigFlags
                    .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_3_MOUSE_MIN_TURN_SPEED_DIPMS,
                SystemUiDeviceConfigFlags
                    .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_3_MOUSE_MIN_TURN_SEGMENT_LENGTH_DIP,
                SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_V3_LEVEL_0_TRIGGER_THRESHOLD,
                SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_V3_LEVEL_1_TRIGGER_THRESHOLD,
                SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_V3_LEVEL_2_TRIGGER_THRESHOLD,
                SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_V3_LEVEL_3_TRIGGER_THRESHOLD,
                // LINT.ThenChange(:setFromDeviceConfig)
            )

        private val default = GestureDetectionParameters()
    }
}
