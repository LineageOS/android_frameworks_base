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

package com.android.systemui.agenticon.domain.interactor

import android.os.UserHandle
import com.android.systemui.agenticon.data.repository.AgentEgressRepository
import com.android.systemui.agenticon.shared.AgentIconLog
import com.android.systemui.agenticon.shared.model.AppEgressModel
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.log.LogBuffer
import com.android.systemui.log.core.Logger
import com.android.systemui.user.domain.interactor.SelectedUserInteractor
import javax.inject.Inject
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@SysUISingleton
class AgentEgressInteractorImpl
@Inject
constructor(
    private val repository: AgentEgressRepository,
    @Background private val backgroundScope: CoroutineScope,
    private val selectedUserInteractor: SelectedUserInteractor,
    @AgentIconLog logBuffer: LogBuffer,
) : AgentEgressInteractor {
    private val logger = Logger(logBuffer, tag = "EgressInteractor")

    private var egressTimeoutJob by repository::egressTimeoutJob

    override val egress: AppEgressModel
        get() = repository.egress

    override fun notePccEgressFromApp(egress: AppEgressModel.Egress) {
        if (
            egress.userId != UserHandle.USER_NULL &&
                egress.userId != selectedUserInteractor.getSelectedUserId()
        ) {
            logger.w({ "Egress requested for non-current user $int1" }) { int1 = egress.userId }
            return
        }
        logger.d({ "Egress noted for $str1 ($int1)" }) {
            str1 = egress.packageName
            int1 = egress.userId
        }
        egressTimeoutJob?.cancel()
        egressTimeoutJob = backgroundScope.launch {
            repository.egress = egress

            delay(5.seconds)

            repository.egress = AppEgressModel.None
        }
    }
}
