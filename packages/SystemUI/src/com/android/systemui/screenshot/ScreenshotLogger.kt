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

package com.android.systemui.screenshot

import com.android.internal.logging.InstanceId
import com.android.internal.logging.InstanceIdSequence
import com.android.internal.logging.UiEventLogger
import com.android.systemui.dagger.SysUISingleton
import javax.inject.Inject

@SysUISingleton
class ScreenshotLogger @Inject constructor(private val uiEventLogger: UiEventLogger) {
    private val instanceIdSequence = InstanceIdSequence(1 shl 20)

    /** Get a new instance ID for a new screenshot session */
    fun getNewInstanceId(): InstanceId {
        return instanceIdSequence.newInstanceId()
    }

    fun log(event: UiEventLogger.UiEventEnum, packageName: String?, sessionId: InstanceId?) {
        uiEventLogger.logWithInstanceId(event, 0, packageName, sessionId)
    }

    fun log(event: UiEventLogger.UiEventEnum, data: ScreenshotData?) {
        uiEventLogger.logWithInstanceId(event, 0, data?.packageNameString, data?.sessionId)
    }
}
