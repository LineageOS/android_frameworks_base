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

package com.android.systemui.qs.tiles.impl.camera.ui.mapper

import android.content.res.Resources
import android.content.res.Resources.Theme
import android.widget.Button
import com.android.systemui.qs.tiles.base.shared.model.QSTileConfig
import com.android.systemui.qs.tiles.base.shared.model.QSTileState
import com.android.systemui.qs.tiles.base.ui.model.QSTileDataToStateMapper
import com.android.systemui.qs.tiles.impl.camera.domain.model.CameraTileModel
import com.android.systemui.shade.ShadeDisplayAware
import javax.inject.Inject

/** Maps [CameraTileModel] to [QSTileState]. */
class CameraTileMapper
@Inject
constructor(@ShadeDisplayAware private val res: Resources, private val theme: Theme) :
    QSTileDataToStateMapper<CameraTileModel> {

    override fun map(config: QSTileConfig, data: CameraTileModel): QSTileState =
        QSTileState.build(res, theme, config.uiConfig) {
            activationState =
                if (data.enabled) {
                    QSTileState.ActivationState.INACTIVE
                } else {
                    QSTileState.ActivationState.UNAVAILABLE
                }
            contentDescription = label
            supportedActions = setOf(QSTileState.UserAction.CLICK)
            expandedAccessibilityClass = Button::class
        }
}
