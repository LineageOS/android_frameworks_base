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

package com.android.systemui.dreams.ui.viewmodel

import android.os.PowerManager
import android.view.accessibility.AccessibilityManager
import com.android.app.tracing.coroutines.coroutineScopeTraced
import com.android.keyguard.BouncerPanelExpansionCalculator
import com.android.systemui.accessibility.domain.interactor.AccessibilityInteractor
import com.android.systemui.bouncer.domain.interactor.PrimaryBouncerInteractor
import com.android.systemui.dreams.domain.interactor.DreamOcclusionInteractor
import com.android.systemui.dreams.domain.interactor.DreamOverlayInteractor
import com.android.systemui.dreams.shared.DreamOcclusionRefactor
import com.android.systemui.dreams.shared.model.AccessibilityActionModel
import com.android.systemui.dreams.shared.model.DreamOverlayStateModel
import com.android.systemui.dreams.touch.DreamSwipeDelegate
import com.android.systemui.dreams.ui.DreamSwitcherDialogDelegate
import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.power.domain.interactor.PowerInteractor
import com.android.systemui.res.R
import com.android.systemui.statusbar.phone.SystemUIDialog
import com.android.systemui.statusbar.phone.SystemUIDialog.registerDismissListener
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** View model for the [com.android.systemui.dreams.DreamOverlayContainerView] */
class DreamOverlayContainerViewModel
@AssistedInject
constructor(
    private val dreamOcclusionInteractor: DreamOcclusionInteractor,
    private val dialogDelegateFactory: DreamSwitcherDialogDelegate.Factory,
    edgeSwipeViewModelFactory: DreamEdgeSwipeViewModel.Factory,
    private val powerInteractor: PowerInteractor,
    private val accessibilityInteractor: AccessibilityInteractor,
    private val dismissReceiverFactory: SystemUIDialog.DismissReceiver.Factory,
    private val dreamOverlayInteractor: DreamOverlayInteractor,
    private val primaryBouncerInteractor: PrimaryBouncerInteractor,
) : HydratedActivatable(enableEnqueuedActivations = true), DreamDialogController {
    companion object {
        private const val TAG = "DreamOverlayContainerViewModel"
        val DEFAULT_OCCLUSION_TIMEOUT = 15.seconds
    }

    private val occlusionTimeout: Duration
        get() =
            accessibilityInteractor.getRecommendedTimeout(
                DEFAULT_OCCLUSION_TIMEOUT,
                AccessibilityManager.FLAG_CONTENT_CONTROLS or
                    AccessibilityManager.FLAG_CONTENT_ICONS,
            )

    private val dialogDelegate: DreamSwitcherDialogDelegate by lazy {
        dialogDelegateFactory.create(this)
    }

    private var currentDialog: SystemUIDialog? = null

    /**
     * An [AccessibilityActionModel] that provides an accessibility action for opening the dream
     * switcher.
     */
    val dreamSwitcherAction: AccessibilityActionModel =
        AccessibilityActionModel(
            labelResId = R.string.dreams_switcher_accessibility_action,
            action = { showDialog() },
        )

    /** Child ViewModel which handles edge swipe gestures to switch dreams */
    val edgeSwipeViewModel by lazy { edgeSwipeViewModelFactory.create() }

    /** Delegate for handling edge swipe gesture events. */
    val swipeDelegate: DreamSwipeDelegate
        get() = edgeSwipeViewModel

    private data class ComplicationState(
        val shouldShowComplications: Boolean,
        val availableComplicationTypes: Int,
    )

    private val complicationState =
        combine(
            dreamOverlayInteractor.shouldShowComplications,
            dreamOverlayInteractor.availableComplicationTypes,
        ) { showComplications: Boolean, types: Int ->
            ComplicationState(showComplications, types)
        }

    val uiState: Flow<DreamOverlayUiState> =
        combine(
                dreamOverlayInteractor.dreamOverlayState,
                complicationState,
                dreamOverlayInteractor.burnInOffsets,
                primaryBouncerInteractor.bouncerExpansion,
                primaryBouncerInteractor.isShowing,
            ) {
                domainState: DreamOverlayStateModel,
                compState: ComplicationState,
                burnInOffsets: Pair<Int, Int>,
                bouncerExpansion: Float,
                isBouncerShowing: Boolean ->
                DreamOverlayUiState(
                    shouldShowComplications = compState.shouldShowComplications,
                    availableComplicationTypes = compState.availableComplicationTypes,

                    // Map bouncer interactor state to our UI state
                    bouncerShowAmount = bouncerExpansion,
                    isAnyBouncerShowing = isBouncerShowing,
                    isBouncerAnimating =
                        bouncerExpansion > 0f && bouncerExpansion < 1f && isBouncerShowing,
                    overlayAlpha =
                        BouncerPanelExpansionCalculator.getDreamAlphaScaledExpansion(
                            1f - bouncerExpansion
                        ),

                    // Map burn-in offsets
                    burnInTranslationX = burnInOffsets.first,
                    burnInTranslationY = burnInOffsets.second,
                )
            }
            .distinctUntilChanged()

    override fun showDialog(): Boolean {
        if (currentDialog == null) {
            currentDialog =
                dialogDelegate.createDialog().apply {
                    setOnShowListener {
                        dreamOcclusionInteractor.setDreamSwitcherDialogShowing(true)
                    }
                    registerDismissListener(this, dismissReceiverFactory) {
                        dreamOcclusionInteractor.setDreamSwitcherDialogShowing(false)
                        currentDialog = null
                    }
                    show()
                }
            return true
        }
        return false
    }

    fun wakeUp() {
        powerInteractor.wakeUpIfDreaming("dreamTouch", PowerManager.WAKE_REASON_TAP)
    }

    fun onComeToFront() {
        dreamOverlayInteractor.onComeToFront()
    }

    fun onPickupDetected() {
        dreamOverlayInteractor.onPickupDetected()
    }

    fun onBouncerSwipe() {
        primaryBouncerInteractor.show(true, "DREAM_SWIPE_UP")
    }

    override fun dismissDialog() {
        currentDialog?.dismiss()
    }

    override suspend fun onActivated() {
        coroutineScopeTraced("$TAG#onActivated") {
            if (DreamOcclusionRefactor.isEnabled) {
                launch { dreamOcclusionInteractor.hydrateOcclusionReasons() }
                launch { listenForOcclusionTimeout() }
            }
            launch { edgeSwipeViewModel.activate() }
        }
    }

    /**
     * Monitors dream occlusion state and user interaction to automatically unocclude the dream
     * after a timeout of inactivity.
     */
    private suspend fun listenForOcclusionTimeout() {
        dreamOcclusionInteractor.occlusionReasons
            .map { it.isNotEmpty() }
            .distinctUntilChanged()
            .flatMapLatest { isOccluded ->
                if (isOccluded) {
                    powerInteractor.lastUserTouchTime.debounce(occlusionTimeout)
                } else {
                    flowOf()
                }
            }
            .collect { dreamOcclusionInteractor.unocclude("timeout") }
    }

    override suspend fun onDeactivated() {
        dismissDialog()
    }

    @AssistedFactory
    fun interface Factory {
        fun create(): DreamOverlayContainerViewModel
    }
}
