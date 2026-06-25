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

package com.android.systemui.accessibility.domain.interactor

import android.content.Context
import android.hardware.display.ColorDisplayManager
import android.os.UserHandle
import com.android.systemui.accessibility.data.model.NightDisplayState
import com.android.systemui.accessibility.data.repository.NightDisplayRepository
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.res.R
import com.android.systemui.statusbar.policy.domain.interactor.UserSetupInteractor
import com.android.systemui.user.domain.interactor.SelectedUserInteractor
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest

@SysUISingleton
class NightDisplayButtonInteractor
@Inject
constructor(
    private val nightDisplayRepository: NightDisplayRepository,
    private val selectedUserInteractor: SelectedUserInteractor,
    private val userSetupInteractor: UserSetupInteractor,
    @Application private val context: Context,
) {
    /** Emits the [NightDisplayState] for the currently selected user. */
    val nightDisplayState: Flow<NightDisplayState> =
        selectedUserInteractor.selectedUser.flatMapLatest { userId ->
            nightDisplayRepository.nightDisplayState(UserHandle.of(userId))
        }

    val isNightLightButtonVisible: Flow<Boolean> =
        combine(userSetupInteractor.isUserSetUp, selectedUserInteractor.selectedUser) {
            isUserSetUp,
            userId ->
            userId != UserHandle.USER_NULL &&
                isUserSetUp &&
                context.resources.getBoolean(
                    R.bool.config_qsShowNightLightButtonNextToBrightnessSlider
                ) &&
                ColorDisplayManager.isNightDisplayAvailable(context)
        }

    fun nightDisplayState(user: UserHandle): Flow<NightDisplayState> =
        nightDisplayRepository.nightDisplayState(user)

    suspend fun setNightDisplayActivated(activated: Boolean) {
        setNightDisplayActivated(
            activated,
            UserHandle.of(selectedUserInteractor.getSelectedUserId()),
        )
    }

    suspend fun setNightDisplayActivated(activated: Boolean, user: UserHandle) {
        nightDisplayRepository.setNightDisplayActivated(activated, user)
    }
}
