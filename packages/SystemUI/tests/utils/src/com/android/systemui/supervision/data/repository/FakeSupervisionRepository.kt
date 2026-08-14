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

package com.android.systemui.supervision.data.repository

import android.graphics.drawable.Drawable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.android.systemui.supervision.data.model.SupervisionModel
import com.android.systemui.supervision.shared.model.LockMode
import com.android.systemui.supervision.shared.model.RestrictionMode
import com.android.systemui.supervision.shared.model.SupervisionLockStateModel
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

class FakeSupervisionRepository : SupervisionRepository {
    private var currentModel =
        SupervisionModel(
            isSupervisionEnabled = false,
            label = null,
            icon = null,
            footerText = null,
            disclaimerText = null,
        )
    private val supervisionStateFlow: MutableStateFlow<SupervisionModel> =
        MutableStateFlow(currentModel)

    override val supervision: Flow<SupervisionModel> = supervisionStateFlow

    override var restrictionMode: RestrictionMode = RestrictionMode.NONE

    override var lockMode: LockMode = LockMode.HARD_LOCK

    override var lockStateDetails: SupervisionLockStateModel by
        mutableStateOf(SupervisionLockStateModel(allowedAppsCount = 0, downtimeEndTimeMillis = 0L))

    fun updateState(newModel: SupervisionModel) {
        currentModel = newModel
        supervisionStateFlow.value = currentModel
    }

    var activateCallCount = 0
    var deactivateCallCount = 0

    override suspend fun activate(): Nothing {
        activateCallCount++
        try {
            awaitCancellation()
        } finally {
            deactivateCallCount++
        }
    }

    // Helper methods for Java
    fun getSupervisionModel(): SupervisionModel = currentModel

    fun setIsSupervisionEnabled(value: Boolean) {
        updateState(currentModel.copy(isSupervisionEnabled = value))
    }

    fun setIcon(value: Drawable?) {
        updateState(currentModel.copy(icon = value))
    }

    fun setLabel(value: CharSequence?) {
        updateState(currentModel.copy(label = value))
    }

    fun setFooterText(value: CharSequence?) {
        updateState(currentModel.copy(footerText = value))
    }

    fun setDisclaimerText(value: CharSequence?) {
        updateState(currentModel.copy(disclaimerText = value))
    }
}
