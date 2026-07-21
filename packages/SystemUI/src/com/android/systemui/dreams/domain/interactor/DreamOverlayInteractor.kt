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

package com.android.systemui.dreams.domain.interactor

import android.app.WindowConfiguration
import androidx.lifecycle.Lifecycle
import com.android.systemui.communal.domain.interactor.CommunalSceneInteractor
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.dreams.DreamOverlayStateController
import com.android.systemui.dreams.shared.model.DreamOverlayStateModel
import com.android.systemui.keyguard.domain.interactor.KeyguardInteractor
import com.android.systemui.navigationbar.gestural.domain.GestureInteractor
import com.android.systemui.navigationbar.gestural.domain.TaskMatcher
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

@SysUISingleton
class DreamOverlayInteractor
@Inject
constructor(
    dreamOverlayStateController: DreamOverlayStateController,
    communalSceneInteractor: CommunalSceneInteractor,
    dreamOcclusionInteractor: DreamOcclusionInteractor,
    keyguardInteractor: KeyguardInteractor,
    private val gestureInteractor: GestureInteractor,
    @Background backgroundScope: CoroutineScope,
    @Background private val bgDispatcher: CoroutineDispatcher,
) {
    val availableComplicationTypes: Flow<Int> =
        callbackFlow {
                val callback =
                    object : DreamOverlayStateController.Callback {
                        override fun onAvailableComplicationTypesChanged() {
                            trySend(dreamOverlayStateController.availableComplicationTypes)
                        }
                    }
                dreamOverlayStateController.addCallback(callback)
                callback.onAvailableComplicationTypesChanged()

                awaitClose { dreamOverlayStateController.removeCallback(callback) }
            }
            .flowOn(bgDispatcher)

    /** Exposes the overall domain state of the dream overlay. */
    val dreamOverlayState: StateFlow<DreamOverlayStateModel> =
        combine(
                keyguardInteractor.isDreaming,
                communalSceneInteractor.isCommunalVisible,
                dreamOcclusionInteractor.occlusionReasons,
            ) { isDreaming, isCommunalVisible, occlusionReasons ->
                DreamOverlayStateModel(
                    isDreaming = isDreaming,
                    isOccluded = isCommunalVisible || occlusionReasons.isNotEmpty(),
                )
            }
            .stateIn(
                scope = backgroundScope,
                initialValue = DreamOverlayStateModel(),
                started = SharingStarted.WhileSubscribed(),
            )

    /** The target lifecycle state of the dream overlay based on system state. */
    val dreamLifecycleState: StateFlow<Lifecycle.State> =
        dreamOverlayState
            .map { state ->
                if (!state.isDreaming || state.isOccluded) {
                    Lifecycle.State.STARTED
                } else {
                    Lifecycle.State.RESUMED
                }
            }
            .stateIn(
                scope = backgroundScope,
                initialValue = Lifecycle.State.CREATED,
                started = SharingStarted.WhileSubscribed(),
            )

    suspend fun syncGestureBlockingWithDreamState(isPreviewMode: Boolean): Nothing {
        if (isPreviewMode) {
            awaitCancellation()
        }
        try {
            dreamOverlayState
                .map { state -> state.isDreaming && !state.isOccluded }
                .distinctUntilChanged()
                .collect { shouldBlock ->
                    if (shouldBlock) {
                        gestureInteractor.addGestureBlockedMatcher(
                            DREAM_TYPE_MATCHER,
                            GestureInteractor.Scope.Global,
                        )
                    } else {
                        gestureInteractor.removeGestureBlockedMatcher(
                            DREAM_TYPE_MATCHER,
                            GestureInteractor.Scope.Global,
                        )
                    }
                }
            awaitCancellation()
        } finally {
            gestureInteractor.removeGestureBlockedMatcher(
                DREAM_TYPE_MATCHER,
                GestureInteractor.Scope.Global,
            )
        }
    }

    private companion object {
        val DREAM_TYPE_MATCHER =
            TaskMatcher.TopActivityType(WindowConfiguration.ACTIVITY_TYPE_DREAM)
    }
}
