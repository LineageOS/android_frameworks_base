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

package com.android.systemui.supervision.ui.viewmodel

import androidx.compose.runtime.snapshotFlow
import com.android.compose.animation.scene.Swipe
import com.android.compose.animation.scene.UserAction
import com.android.compose.animation.scene.UserActionResult
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.scene.ui.viewmodel.UserActionsViewModel
import com.android.systemui.supervision.domain.interactor.SupervisionInteractor
import com.android.systemui.supervision.shared.model.LockMode
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject

class SupervisionUserActionsViewModel
@AssistedInject
constructor(private val supervisionInteractor: SupervisionInteractor) : UserActionsViewModel() {
    override suspend fun hydrateActions(setActions: (Map<UserAction, UserActionResult>) -> Unit) {
        snapshotFlow { supervisionInteractor.lockMode }
            .collect { lockMode ->
                setActions(
                    buildList<Pair<UserAction, UserActionResult>> {
                            if (lockMode == LockMode.SOFT_LOCK) {
                                add(Swipe.Up to UserActionResult(Scenes.Gone))
                            }
                        }
                        .associate { it }
                )
            }
    }

    @AssistedFactory
    interface Factory {
        fun create(): SupervisionUserActionsViewModel
    }
}
