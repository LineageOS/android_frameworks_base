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

package com.android.systemui.communal.posturing.domain.interactor

import android.hardware.Sensor
import com.android.systemui.communal.posturing.data.model.DeviceAngle
import com.android.systemui.communal.posturing.data.model.PositionState
import com.android.systemui.communal.posturing.data.repository.PosturingRepository
import com.android.systemui.communal.posturing.domain.interactor.PosturingInteractor.Companion.ENTER_CONFIDENCE_THRESHOLD
import com.android.systemui.communal.posturing.domain.interactor.PosturingInteractor.Companion.EXIT_CONFIDENCE_THRESHOLD
import com.android.systemui.communal.posturing.domain.interactor.PosturingInteractor.Companion.STOP_TIMEOUT_AFTER_UNSUBSCRIBE
import com.android.systemui.communal.posturing.domain.interactor.PosturingInteractor.Companion.bucketAngle
import com.android.systemui.communal.posturing.domain.model.PosturingResult
import com.android.systemui.communal.posturing.shared.model.ConfidenceLevel
import com.android.systemui.communal.posturing.shared.model.PosturedState
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.log.LogBuffer
import com.android.systemui.log.core.Logger
import com.android.systemui.log.dagger.CommunalLog
import com.android.systemui.log.dagger.CommunalTableLog
import com.android.systemui.log.table.TableLogBuffer
import com.android.systemui.log.table.logDiffsForTable
import com.android.systemui.util.kotlin.observeTriggerSensor
import com.android.systemui.util.sensors.AsyncSensorManager
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filterNot
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.scan
import kotlinx.coroutines.flow.stateIn

@SysUISingleton
class PosturingInteractorImpl
@Inject
constructor(
    repository: PosturingRepository,
    private val asyncSensorManager: AsyncSensorManager,
    @param:Application private val applicationScope: CoroutineScope,
    @param:Background private val bgDispatcher: CoroutineDispatcher,
    @param:CommunalLog private val logBuffer: LogBuffer,
    @param:CommunalTableLog private val tableLogBuffer: TableLogBuffer,
) : PosturingInteractor {
    private val logger = Logger(logBuffer, TAG)

    private val debugPostured = MutableStateFlow<PosturedState>(PosturedState.Unknown)

    override fun setValueForDebug(value: PosturedState) {
        debugPostured.value = value
    }

    private val sensorResets: Flow<PositionState> =
        merge(
                observeTriggerSensor(Sensor.TYPE_PICK_UP_GESTURE).onEach {
                    logger.i("pickup gesture detected")
                },
                observeTriggerSensor(Sensor.TYPE_SIGNIFICANT_MOTION).onEach {
                    logger.i("significant motion detected")
                },
            )
            .map { SENSOR_RESET_STATE }

    private val repositoryUpdates: Flow<PositionState> =
        repository.positionState.filterNot { it.stationary is ConfidenceLevel.Unknown }

    override val posturedState: StateFlow<PosturedState> =
        merge(sensorResets, repositoryUpdates)
            .scan(
                initial = PosturedState.Unknown as PosturedState,
                operation = ::calculateNextState,
            )
            .distinctUntilChanged()
            .logDiffsForTable(tableLogBuffer = tableLogBuffer, initialValue = PosturedState.Unknown)
            .flowOn(bgDispatcher)
            .stateIn(
                scope = applicationScope,
                // Avoid losing the smoothing history if the user plug/unplugs rapidly.
                started =
                    SharingStarted.WhileSubscribed(
                        stopTimeoutMillis = STOP_TIMEOUT_AFTER_UNSUBSCRIBE.inWholeMilliseconds,
                        replayExpirationMillis = 0,
                    ),
                initialValue = PosturedState.Unknown,
            )

    override val postured: Flow<PosturingResult> =
        combine(posturedState, debugPostured) { postured, debugValue ->
            val activeState = if (debugValue != PosturedState.Unknown) debugValue else postured
            PosturingResult(
                isPostured = activeState.asBoolean() ?: false,
                angle = activeState.angle,
            )
        }

    override val mayBePostured: Flow<Boolean> = emptyFlow()

    private fun calculateNextState(
        prevState: PosturedState,
        newPosition: PositionState,
    ): PosturedState {
        val angle = bucketAngle(newPosition.angle)
        val stationaryConf = (newPosition.stationary as? ConfidenceLevel.Positive)?.confidence ?: 0f
        val orientationConf = (newPosition.postured as? ConfidenceLevel.Positive)?.confidence ?: 0f

        val isStationary = stationaryConf >= getThreshold(prevState.isStationary)
        val isInOrientation = orientationConf >= getThreshold(prevState.inOrientation)

        return if (isStationary && isInOrientation) {
            PosturedState.Postured(angle)
        } else {
            PosturedState.NotPostured(isStationary, isInOrientation, angle)
        }
    }

    /**
     * Helper for observing a trigger sensor, which automatically unregisters itself after it
     * executes once.
     */
    private fun observeTriggerSensor(type: Int): Flow<Unit> {
        val sensor = asyncSensorManager.getDefaultSensor(type) ?: return emptyFlow()
        return asyncSensorManager.observeTriggerSensor(sensor)
    }

    private fun getThreshold(currentlyMeetsThreshold: Boolean) =
        if (currentlyMeetsThreshold) {
            EXIT_CONFIDENCE_THRESHOLD
        } else {
            ENTER_CONFIDENCE_THRESHOLD
        }

    private companion object {
        const val TAG = "PosturingInteractor"
        val SENSOR_RESET_STATE =
            PositionState(
                stationary = ConfidenceLevel.Negative(1f),
                postured = ConfidenceLevel.Negative(1f),
                angle = DeviceAngle.UNKNOWN,
            )
    }
}
