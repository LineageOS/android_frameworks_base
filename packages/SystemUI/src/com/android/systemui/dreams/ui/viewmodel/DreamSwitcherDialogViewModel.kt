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

import android.content.Intent
import android.provider.Settings
import android.util.Log
import com.android.app.tracing.coroutines.coroutineScopeTraced
import com.android.app.tracing.coroutines.withContextTraced
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.dreams.domain.interactor.DreamInteractor
import com.android.systemui.dreams.shared.DreamOcclusionRefactor
import com.android.systemui.dreams.shared.model.toUiState
import com.android.systemui.dreams.ui.model.DreamItemUiModel
import com.android.systemui.graphics.ImageLoader
import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.plugins.ActivityStartOptions
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.power.domain.interactor.PowerInteractor
import com.android.systemui.settings.UserTracker
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

/** View model for the dream switcher dialog. */
class DreamSwitcherDialogViewModel
@AssistedInject
constructor(
    private val dreamInteractor: DreamInteractor,
    private val userTracker: UserTracker,
    @param:Background private val bgDispatcher: CoroutineDispatcher,
    private val activityStarter: ActivityStarter,
    private val powerInteractor: PowerInteractor,
    private val imageLoader: ImageLoader,
    @Assisted private val dialogController: DreamDialogController,
) : HydratedActivatable(enableEnqueuedActivations = true) {

    private companion object {
        const val TAG = "DreamSwitcherDialogViewModel"
        const val DISMISS_DELAY_MS = 5000L
    }

    private val interactionChannel = Channel<Unit>(Channel.CONFLATED)

    /** Called when user interaction is detected. */
    fun onUserInteraction() {
        if (DreamOcclusionRefactor.isEnabled) {
            powerInteractor.onUserTouch()
        } else {
            interactionChannel.trySend(Unit)
        }
    }

    override suspend fun onActivated() {
        coroutineScopeTraced("$TAG#onActivated") {
            if (!DreamOcclusionRefactor.isEnabled) {
                launch {
                    merge(flowOf(Unit), interactionChannel.receiveAsFlow()).collectLatest {
                        delay(DISMISS_DELAY_MS)
                        dialogController.dismissDialog()
                    }
                }
            }
        }
    }

    /** The list of dream items to display in the switcher dialog. */
    val dreamItems: List<DreamItemUiModel> by
        dreamInteractor.dreamState
            .mapLatest { playlist ->
                withContextTraced("$TAG#toUiState", bgDispatcher) {
                    val userContext = userTracker.userContext
                    playlist.toUiState { icon ->
                        imageLoader.loadDrawableSync(icon, userContext)
                            ?: icon.loadDrawable(userContext)
                    }
                }
            }
            .hydratedStateOf(initialValue = emptyList())

    /** Whether the currently active dream has an edit action (settings or launch app). */
    val hasEditAction: Boolean
        get() {
            val selected = dreamItems.firstOrNull { it.active } ?: return false
            return (selected.settingsActivity != null && selected.title != null) ||
                selected.appInfo?.launchIntent != null
        }

    /**
     * Called when a dream is selected by the user.
     *
     * @param dream The dream that was selected.
     */
    fun onDreamSelected(dream: DreamItemUiModel) {
        onUserInteraction()
        if (dream.active) {
            Log.d(TAG, "Dream is already active: $dream")
            return
        }
        enqueueOnActivatedScope {
            dreamInteractor.setActiveDream(dream.componentName, userTracker.userHandle)
        }
    }

    /**
     * Called when the edit button for a dream is clicked.
     *
     * @param dream The dream for which the edit button was clicked.
     */
    fun onEditDreamClicked(dream: DreamItemUiModel) {
        val intent =
            if (dream.settingsActivity != null) {
                Intent().setComponent(dream.settingsActivity)
            } else {
                dream.appInfo?.launchIntent
            }

        if (intent == null) {
            Log.e(TAG, "No launch intent found for dream: $dream")
            return
        }
        val options = ActivityStartOptions(intent)
        activityStarter.startActivityDismissingKeyguard(options)
        dialogController.dismissDialog()
    }

    /** Called when the "Open settings" button is clicked. */
    fun onOpenSettingsClicked() {
        val options = ActivityStartOptions(Intent(Settings.ACTION_DREAM_SETTINGS))
        activityStarter.startActivityDismissingKeyguard(options)
        dialogController.dismissDialog()
    }

    /** Factory for [DreamSwitcherDialogViewModel]. */
    @AssistedFactory
    fun interface Factory {
        /** Creates a new [DreamSwitcherDialogViewModel]. */
        fun create(dialogController: DreamDialogController): DreamSwitcherDialogViewModel
    }
}
