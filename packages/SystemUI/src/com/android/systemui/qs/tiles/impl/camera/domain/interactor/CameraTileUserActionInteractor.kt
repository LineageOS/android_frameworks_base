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

package com.android.systemui.qs.tiles.impl.camera.domain.interactor

import android.app.StatusBarManager
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.qs.tiles.base.domain.interactor.QSTileUserActionInteractor
import com.android.systemui.qs.tiles.base.domain.model.QSTileInput
import com.android.systemui.qs.tiles.base.shared.model.QSTileUserAction
import com.android.systemui.qs.tiles.impl.camera.domain.model.CameraTileModel
import com.android.systemui.shade.CameraLauncher
import com.android.systemui.shade.domain.interactor.ShadeInteractor
import javax.inject.Inject

@SysUISingleton
class CameraTileUserActionInteractor
@Inject
constructor(
    private val cameraLauncher: CameraLauncher,
    private val shadeInteractor: ShadeInteractor,
) : QSTileUserActionInteractor<CameraTileModel> {

    override suspend fun handleInput(input: QSTileInput<CameraTileModel>) {
        when (input.action) {
            is QSTileUserAction.Click -> {
                handleClick()
            }
            is QSTileUserAction.ToggleClick -> {}
            is QSTileUserAction.LongClick -> {}
        }
    }

    fun handleClick() {
        cameraLauncher.launchCamera(
            StatusBarManager.CAMERA_LAUNCH_SOURCE_QS_TILE,
            !shadeInteractor.isAnyExpanded.value,
        )
    }
}
