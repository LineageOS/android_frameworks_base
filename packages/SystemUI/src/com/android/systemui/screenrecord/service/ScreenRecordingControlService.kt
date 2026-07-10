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

package com.android.systemui.screenrecord.service

import android.content.Intent
import android.os.IBinder
import android.os.Process
import com.android.systemui.screencapture.record.control.ICallback
import com.android.systemui.screencapture.record.control.IScreenRecordingControlService
import com.android.systemui.screencapture.record.control.shared.model.RecordingUiParameters
import com.android.systemui.screenrecord.domain.interactor.ScreenRecordingControlServiceInteractor
import javax.inject.Inject
import kotlinx.coroutines.launch

/** Control Service for Screen Recording within System UI. */
class ScreenRecordingControlService
@Inject
constructor(
    private val screenRecordingControlServiceInteractor: ScreenRecordingControlServiceInteractor
) : ComponentService() {

    private val binder = BinderImpl()

    override fun onBind(intent: Intent?): IBinder = binder

    private inner class BinderImpl : IScreenRecordingControlService.Stub() {

        override fun showScreenRecordingUi(
            parameters: RecordingUiParameters?,
            callback: ICallback?,
        ) {
            enforceSystemOrSelf()
            coroutineScope.launch {
                screenRecordingControlServiceInteractor.showScreenRecordingUi(parameters, callback)
            }
        }

        override fun stopScreenRecording() {
            enforceSystemOrSelf()
            screenRecordingControlServiceInteractor.stopScreenRecording()
        }

        private fun enforceSystemOrSelf() {
            val callingUid = getCallingUid()
            if (callingUid != Process.SYSTEM_UID && callingUid != Process.myUid()) {
                throw SecurityException("Only system service can call this API")
            }
        }
    }
}
