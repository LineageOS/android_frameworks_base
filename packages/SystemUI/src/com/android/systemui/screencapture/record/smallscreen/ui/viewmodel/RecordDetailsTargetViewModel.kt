/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.systemui.screencapture.record.smallscreen.ui.viewmodel

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.screencapture.common.domain.model.ScreenCaptureRecentTask
import com.android.systemui.screencapture.record.domain.interactor.WarningMessageInteractor
import com.android.systemui.screencapture.record.smallscreen.domain.interactor.RecordDetailsTargetInteractor
import com.android.systemui.screencapture.record.smallscreen.shared.model.RecordDetailsTargetModel
import com.android.systemui.screencapture.record.smallscreen.shared.model.currentTargetModel
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach

class RecordDetailsTargetViewModel
@AssistedInject
constructor(
    private val warningMessageInteractor: WarningMessageInteractor,
    private val recordDetailsTargetInteractor: RecordDetailsTargetInteractor,
) : HydratedActivatable() {

    private val model by
        recordDetailsTargetInteractor.model.hydratedStateOf("RecordDetailsTargetViewModel#model")
    val items: List<RecordDetailsTargetModel> by derivedStateOf { model.items }
    val selectedIndex: Int by derivedStateOf { model.selectedIndex }
    val shouldShowAppSelector: Boolean by derivedStateOf {
        model.currentTargetModel.shouldShowAppSelector && canChangeTarget
    }
    val canShowTouches: Boolean by derivedStateOf { model.currentTargetModel.canShowTouches }
    val selectedAppLabel: CharSequence? by derivedStateOf {
        (model.currentTargetModel as? RecordDetailsTargetModel.SingleApp)?.appLabel
    }
    var warningMessage: String? by
        mutableStateOf(
            warningMessageInteractor.getInitialMessage(
                model.currentTargetModel is RecordDetailsTargetModel.EntireScreen
            )
        )
        private set

    val canChangeTarget by
        recordDetailsTargetInteractor.canChangeTarget.hydratedStateOf(
            "RecordDetailsTargetViewModel#canChangeTarget"
        )

    override suspend fun onActivated(): Nothing = coroutineScope {
        snapshotFlow { model.currentTargetModel }
            .onEach {
                warningMessage =
                    warningMessageInteractor.getMessage(it is RecordDetailsTargetModel.EntireScreen)
            }
            .launchIn(this)
        awaitCancellation()
    }

    fun select(index: Int) {
        recordDetailsTargetInteractor.selectItem(index)
    }

    fun selectTask(task: ScreenCaptureRecentTask) {
        recordDetailsTargetInteractor.selectTask(task)
    }

    @AssistedFactory
    interface Factory {
        fun create(): RecordDetailsTargetViewModel
    }
}
