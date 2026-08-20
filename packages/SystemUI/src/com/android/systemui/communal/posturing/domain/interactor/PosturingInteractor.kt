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

import com.android.systemui.communal.posturing.data.model.DeviceAngle
import com.android.systemui.communal.posturing.domain.model.PosturingResult
import com.android.systemui.communal.posturing.shared.model.PosturedState
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

interface PosturingInteractor {
    val posturedState: StateFlow<PosturedState>
    val postured: Flow<PosturingResult>
    val mayBePostured: Flow<Boolean>

    fun setValueForDebug(value: PosturedState)

    companion object {
        const val TAG = "PosturingInteractor"
        const val ANGLE_BUCKET_SIZE = 5
        val SLIDING_WINDOW_DURATION = 10.seconds

        /**
         * The confidence threshold required to enter a stationary / orientation state. If the
         * confidence is greater than this, we may enter a postured state.
         */
        const val ENTER_CONFIDENCE_THRESHOLD = 0.8f

        /**
         * The confidence threshold required to exit a stationary / orientation state. If the
         * confidence is less than this, we may exit the postured state. This is smaller than
         * [ENTER_CONFIDENCE_THRESHOLD] to help ensure we don't exit the state due to small amounts
         * of motion, such as the user tapping on the screen.
         */
        const val EXIT_CONFIDENCE_THRESHOLD = 0.5f

        /**
         * Amount of time to keep the posturing algorithm running after the last subscriber
         * unsubscribes. This helps ensure that if the charging connection is flaky, we don't lose
         * the posturing state.
         */
        val STOP_TIMEOUT_AFTER_UNSUBSCRIBE = 5.seconds

        /** Debounce duration to batch the processing of events. */
        val BATCHING_DEBOUNCE_DURATION = 10.milliseconds

        fun bucketAngle(angle: DeviceAngle): DeviceAngle {
            if (angle == DeviceAngle.UNKNOWN) return DeviceAngle.UNKNOWN
            return DeviceAngle(angle.degrees / ANGLE_BUCKET_SIZE * ANGLE_BUCKET_SIZE)
        }
    }
}

fun PosturedState.asBoolean(): Boolean? {
    return when (this) {
        PosturedState.Unknown -> null
        else -> isStationary && inOrientation
    }
}
