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

package com.android.systemui.dreams.domain.interactor

import android.annotation.MainThread
import androidx.annotation.GuardedBy
import com.android.app.tracing.coroutines.flow.collectTraced
import com.android.keyguard.KeyguardViewController
import com.android.systemui.biometrics.domain.interactor.PromptCredentialInteractor
import com.android.systemui.bouncer.domain.interactor.AlternateBouncerInteractor
import com.android.systemui.broadcast.BroadcastSender
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.UiBackground
import com.android.systemui.dreams.DreamLogger
import com.android.systemui.dreams.data.repository.DreamRepository
import com.android.systemui.dreams.shared.model.OcclusionReason
import com.android.systemui.keyguard.domain.interactor.KeyguardInteractor
import com.android.systemui.log.LogBuffer
import com.android.systemui.log.dagger.DreamLog
import com.android.systemui.scene.domain.interactor.LegacySceneInteractor
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.util.Assert
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Calculates and manages the occlusion state of the dream.
 *
 * A dream is considered occluded when another SystemUI element (like the shade, bouncer, or a
 * dialog) is showing on top of it. This interactor calculates the reasons for occlusion and pushes
 * the state to [DreamRepository]. It is activated by the ViewModel to ensure collection only
 * happens when the dream is active.
 */
@SysUISingleton
class DreamOcclusionInteractor
@Inject
constructor(
    alternateBouncerInteractor: AlternateBouncerInteractor,
    private val dreamRepository: DreamRepository,
    private val keyguardViewController: KeyguardViewController,
    private val sceneInteractor: LegacySceneInteractor,
    private val broadcastSender: BroadcastSender,
    promptCredentialInteractor: PromptCredentialInteractor,
    private val keyguardInteractor: KeyguardInteractor,
    @param:UiBackground private val bgDispatcher: CoroutineDispatcher,
    @DreamLog logBuffer: LogBuffer,
    @param:Application private val applicationScope: CoroutineScope,
) {
    private val logger = DreamLogger(logBuffer, TAG)
    private val _dreamSwitcherDialogShowing = MutableStateFlow(false)
    private val mutex = Mutex()
    @GuardedBy("mutex") private var subscriberCount = 0
    private var hydrationJob: Job? = null

    /**
     * Whether the dream switcher dialog is currently showing.
     *
     * @deprecated Replaced by [occlusionReasons] when DreamOcclusionRefactor is enabled.
     */
    @Deprecated("Replaced by occlusionReasons when DreamOcclusionRefactor is enabled")
    val dreamSwitcherDialogShowing: StateFlow<Boolean> = _dreamSwitcherDialogShowing.asStateFlow()

    /**
     * A flow of sets containing all reasons why the dream is currently occluded.
     *
     * This combines signals from various systems like scene container, alternate bouncer, and
     * biometric prompt to determine if the dream should be considered occluded.
     */
    val occlusionReasons: StateFlow<Set<OcclusionReason>> = dreamRepository.occlusionReasons

    private val nonDreamSceneShowing: Flow<Boolean> =
        combine(keyguardInteractor.isDreaming, sceneInteractor.currentScene) {
            isDreaming,
            currentScene ->
            isDreaming && currentScene != Scenes.Dream
        }

    private val occlusionReasonsFlow: Flow<Set<OcclusionReason>> =
        combine(
                nonDreamSceneShowing,
                sceneInteractor.currentOverlays,
                alternateBouncerInteractor.isVisible,
                promptCredentialInteractor.isShowing,
                _dreamSwitcherDialogShowing,
            ) { isNonDreamSceneShowing, currentOverlays, altBouncer, biometricPrompt, dialog ->
                setOfNotNull(
                    OcclusionReason.NON_DREAM_SCENE.takeIf { isNonDreamSceneShowing },
                    OcclusionReason.OVERLAY_OVER_DREAM.takeIf { currentOverlays.isNotEmpty() },
                    OcclusionReason.ALTERNATE_BOUNCER.takeIf { altBouncer },
                    OcclusionReason.BIOMETRIC_PROMPT.takeIf { biometricPrompt },
                    OcclusionReason.DREAM_SWITCHER_DIALOG.takeIf { dialog },
                )
            }
            .distinctUntilChanged()

    /**
     * Starts the continuous collection and calculation of occlusion reasons.
     *
     * ViewModels call this to indicate they need occlusion tracking. Since this is a singleton
     * shared by multiple ViewModels, we use manual reference counting to ensure that:
     * 1. The background worker is only created when the first caller arrives.
     * 2. The worker stays active if one ViewModel is cancelled but others are still active.
     * 3. The worker is safely destroyed and repository state reset when the LAST caller cancels.
     *
     * Uses [NonCancellable] during cleanup to ensure that cancellation of the calling coroutine
     * does not prevent the mutex from unlocking and correctly resetting the state.
     */
    suspend fun hydrateOcclusionReasons(): Nothing {
        mutex.withLock {
            subscriberCount++
            if (subscriberCount == 1) {
                startHydrationWorker()
            }
        }

        try {
            awaitCancellation()
        } finally {
            // NonCancellable is required here so the Mutex lock and repository
            // cleanup don't get skipped due to the parent coroutine's cancellation.
            withContext(NonCancellable) {
                mutex.withLock {
                    subscriberCount--
                    if (subscriberCount == 0) {
                        stopHydrationWorker()
                    }
                }
            }
        }
    }

    private fun startHydrationWorker() {
        hydrationJob =
            applicationScope.launch(bgDispatcher) {
                occlusionReasonsFlow.collectTraced("$TAG#hydrateOcclusionReason") { reasons ->
                    logger.logOcclusionState(reasons)
                    dreamRepository.setDreamOcclusionReasons(reasons)
                }
            }
    }

    private suspend fun stopHydrationWorker() {
        hydrationJob?.cancelAndJoin()
        hydrationJob = null
        dreamRepository.setDreamOcclusionReasons(emptySet())
    }

    /**
     * Sets whether the dream switcher dialog is showing.
     *
     * This updates the occlusion state to reflect whether the dialog is currently visible.
     */
    fun setDreamSwitcherDialogShowing(showing: Boolean) {
        _dreamSwitcherDialogShowing.value = showing
    }

    /**
     * Attempts to unocclude the dream by hiding elements that are causing occlusion.
     *
     * This includes hiding the alternate bouncer and system dialogs, and transitioning back to the
     * dream scene.
     *
     * NOTE: This does not handle hiding of [OcclusionReason.BIOMETRIC_PROMPT].
     *
     * @param reason The human-readable reason why we are unoccluding (for logging).
     */
    @MainThread
    fun unocclude(reason: String) {
        logger.logUnocclude(reason)
        Assert.isMainThread()

        val currentReasons = occlusionReasons.value
        if (currentReasons.contains(OcclusionReason.ALTERNATE_BOUNCER)) {
            keyguardViewController.hideAlternateBouncer(true, true)
        }
        sceneInteractor.changeScene(Scenes.Dream, "unocclude dream: $reason")
        broadcastSender.closeSystemDialogs()
    }

    private companion object {
        const val TAG = "DreamOcclusionInteractor"
    }
}
