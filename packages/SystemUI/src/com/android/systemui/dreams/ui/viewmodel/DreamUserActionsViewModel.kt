/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.systemui.dreams.ui.viewmodel

import android.content.res.Resources
import com.android.compose.animation.scene.UserAction
import com.android.compose.animation.scene.UserActionResult
import com.android.systemui.res.R
import com.android.systemui.scene.ui.viewmodel.UserActionsViewModel
import com.android.systemui.shade.ShadeDisplayAware
import com.android.systemui.shade.domain.interactor.ShadeInteractor
import com.android.systemui.shade.domain.interactor.ShadeModeInteractor
import com.android.systemui.shade.shared.model.ShadeMode
import com.android.systemui.shade.ui.viewmodel.dualShadeActions
import com.android.systemui.shade.ui.viewmodel.singleShadeActions
import com.android.systemui.shade.ui.viewmodel.splitShadeActions
import com.android.systemui.utils.coroutines.flow.flatMapLatestConflated
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/** Handles user input for the dream scene. */
class DreamUserActionsViewModel
@AssistedInject
constructor(
    private val shadeInteractor: ShadeInteractor,
    private val shadeModeInteractor: ShadeModeInteractor,
    @ShadeDisplayAware private val resources: Resources,
) : UserActionsViewModel() {

    override suspend fun hydrateActions(setActions: (Map<UserAction, UserActionResult>) -> Unit) {
        val twoFingerSwipeEnabled =
            resources.getBoolean(R.bool.config_enableTwoFingerSwipeDownShade)
        shadeInteractor.isShadeTouchable
            .flatMapLatestConflated { isShadeTouchable ->
                if (!isShadeTouchable) {
                    flowOf(emptyMap())
                } else {
                    shadeModeInteractor.shadeModeFlow.map { shadeMode ->
                        buildList {
                                addAll(
                                    when (shadeMode) {
                                        ShadeMode.Single ->
                                            singleShadeActions(isDownFromTopEdgeEnabled = false)
                                        ShadeMode.Split -> splitShadeActions()
                                        ShadeMode.Dual ->
                                            dualShadeActions(
                                                twoFingerSwipeEnabled = twoFingerSwipeEnabled
                                            )
                                    }
                                )
                            }
                            .associate { it }
                    }
                }
            }
            .collect { setActions(it) }
    }

    @AssistedFactory
    interface Factory {
        fun create(): DreamUserActionsViewModel
    }
}
