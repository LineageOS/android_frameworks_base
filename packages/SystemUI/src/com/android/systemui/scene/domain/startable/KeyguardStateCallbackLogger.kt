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

package com.android.systemui.scene.domain.startable

import com.android.systemui.log.LogBuffer
import com.android.systemui.log.core.LogLevel
import com.android.systemui.log.dagger.KeyguardLog
import com.android.systemui.scene.domain.startable.KeyguardStateCallbackStartable.CallbackAction
import com.android.systemui.scene.domain.startable.KeyguardStateCallbackStartable.Companion.TAG
import javax.inject.Inject

/** Logger for [KeyguardStateCallbackStartable]. */
class KeyguardStateCallbackLogger
@Inject
constructor(@param:KeyguardLog private val logBuffer: LogBuffer) {
    /** Logs callback registration and the synchronous initial state snapshot. */
    fun logCallbackAdded(
        isShowing: Boolean,
        userId: Int,
        isInputRestricted: Boolean,
        isTrusted: Boolean,
        isSimSecure: Boolean,
        totalRegistered: Int,
    ) {
        logBuffer.log(
            TAG,
            LogLevel.INFO,
            {
                int1 = userId
                int2 = totalRegistered
                bool1 = isShowing
                bool2 = isInputRestricted
                bool3 = isTrusted
                bool4 = isSimSecure
            },
            {
                "addCallback() -> snapshot [showing=$bool1, user=$int1, " +
                    "inputRestricted=$bool2, trusted=$bool3, simSecure=$bool4], totalRegistered=$int2"
            },
        )
    }

    fun logBroadcastDispatch(action: CallbackAction, clientCount: Int) {
        action.logDispatch(logBuffer, clientCount)
    }
}
