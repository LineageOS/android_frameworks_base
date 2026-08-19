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

package com.android.systemui.screencapture

import android.content.Context
import android.os.UserHandle
import android.view.Display
import com.android.app.tracing.coroutines.launchInTraced
import com.android.systemui.CoreStartable
import com.android.systemui.broadcast.BroadcastDispatcher
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.display.data.repository.DisplayRepository
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.screencapture.common.ScreenCaptureComponent
import com.android.systemui.screencapture.common.shared.model.ScreenCaptureType
import com.android.systemui.screencapture.common.shared.model.ScreenCaptureUiState
import com.android.systemui.screencapture.domain.interactor.ScreenCaptureComponentInteractor
import com.android.systemui.screencapture.domain.interactor.ScreenCaptureTargetDisplayInteractor
import com.android.systemui.screencapture.domain.interactor.ScreenCaptureTracingInteractor
import com.android.systemui.screencapture.domain.interactor.ScreenCaptureUiInteractor
import com.android.systemui.screencapture.record.domain.interactor.ScreenCaptureRecordFeaturesInteractor
import com.android.systemui.screencapture.record.smallscreen.ui.SmallScreenPostRecordingActivity
import com.android.systemui.screencapture.ui.PostRecordingShelf
import com.android.systemui.screenrecord.domain.interactor.ScreenRecordingServiceInteractor
import com.android.systemui.screenrecord.shared.model.ScreenRecording
import com.android.systemui.statusbar.notification.domain.interactor.HeadsUpNotificationInteractor
import javax.inject.Inject
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine

@SysUISingleton
class ScreenCaptureCoreStartable
@Inject
constructor(
    @param:Application private val appScope: CoroutineScope,
    @param:Application private val context: Context,
    private val screenCaptureComponentInteractor: ScreenCaptureComponentInteractor,
    private val screenCaptureUiInteractor: ScreenCaptureUiInteractor,
    private val screenCaptureTargetDisplayInteractor: ScreenCaptureTargetDisplayInteractor,
    private val screenRecordingServiceInteractor: ScreenRecordingServiceInteractor,
    private val postRecordingShelfFactory: PostRecordingShelf.Factory,
    private val activityStarter: ActivityStarter,
    private val headsUpInteractor: HeadsUpNotificationInteractor,
    private val screenCaptureRecordFeaturesInteractor: ScreenCaptureRecordFeaturesInteractor,
    private val screenCaptureTracingInteractor: ScreenCaptureTracingInteractor,
    private val broadcastDispatcher: BroadcastDispatcher,
    private val screenCaptureUiReceiver: ScreenCaptureUiReceiver,
    private val displayRepository: DisplayRepository,
) : CoreStartable {

    override fun start() {
        appScope.launch { screenCaptureComponentInteractor.initialize() }
        appScope.launch { screenCaptureUiInteractor.activate() }
        if (screenCaptureRecordFeaturesInteractor.isScreenReactionsEduEnabled) {
            ScreenCaptureType.entries.forEach { observeBetterUiState(it) }
        } else {
            ScreenCaptureType.entries.forEach { observeUiState(it) }
        }
        appScope.launch { dismissOnIncomingHun() }
        setupSmallScreenPostRecordings()
        setupLargeScreenPostRecordings()
        broadcastDispatcher.registerReceiver(
            receiver = screenCaptureUiReceiver,
            filter = ScreenCaptureUiReceiver.intentFilter(),
            user = UserHandle.ALL,
        )
    }

    private suspend fun dismissOnIncomingHun() {
        headsUpInteractor.topHeadsUpRowIfPinned.collect { topRowKey ->
            if (topRowKey != null) {
                screenCaptureUiInteractor.hide(ScreenCaptureType.RECORD)
            }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun observeUiState(type: ScreenCaptureType) {
        val uiStateFlow =
            screenCaptureUiInteractor.uiState(type).onEach {
                screenCaptureTracingInteractor.beginVisibilityChangeSection(it)
            }

        val componentFlow =
            screenCaptureComponentInteractor.screenCaptureComponent(type).onEach { it?.start() }

        // Combines the componentFlow and the targetDisplay inside a flatMapLatest. If targetDisplay
        // emits a new display (e.g., you moved your mouse to a second monitor), the flow
        // re-triggers the showUi function for that specific display. Adding this change to fix
        // b/503596598.
        uiStateFlow
            .flatMapLatest { state ->
                if (state !is ScreenCaptureUiState.Visible) return@flatMapLatest emptyFlow<Unit>()
                var currentDisplayId: Int? = null
                combine(
                        componentFlow,
                        screenCaptureTargetDisplayInteractor.targetDisplay.filterNotNull(),
                    ) { component, display ->
                        if (component != null) component to display else null
                    }
                    .mapLatest { pair ->
                        val prevDisplayId = currentDisplayId
                        val (component, display) = pair ?: return@mapLatest
                        // If the previous display was disconnected, hide the UI rather than moving
                        // it to the fallback/primary display. (b/459767755)
                        if (shouldHideUiOnDisplayChange(prevDisplayId, display.displayId)) {
                            screenCaptureUiInteractor.hide(type)
                            return@mapLatest
                        }
                        currentDisplayId = display.displayId
                        showUi(type, component, display)
                        screenCaptureUiInteractor.hide(type)
                    }
            }
            .launchIn(appScope)
    }

    private data class ComponentWithOverlayVisibility(
        val component: ScreenCaptureComponent,
        val isOverlayVisible: Boolean,
    )

    private fun observeBetterUiState(type: ScreenCaptureType) {
        combine(
                screenCaptureUiInteractor.uiState(type).onEach {
                    screenCaptureTracingInteractor.beginVisibilityChangeSection(it)
                },
                screenCaptureComponentInteractor.screenCaptureComponent(type).flatMapLatest {
                    component ->
                    component?.screenCaptureOverlayStateInteractor()?.isVisible?.map { isVisible ->
                        ComponentWithOverlayVisibility(
                            component = component,
                            isOverlayVisible = isVisible,
                        )
                    } ?: flowOf(null)
                },
            ) { uiState, componentWithOverlayVisibility ->
                componentWithOverlayVisibility?.component?.takeIf {
                    uiState is ScreenCaptureUiState.Visible ||
                        componentWithOverlayVisibility.isOverlayVisible
                }
            }
            .distinctUntilChanged()
            .flatMapLatest { component ->
                if (component == null) return@flatMapLatest emptyFlow()
                var currentDisplayId: Int? = null
                screenCaptureTargetDisplayInteractor.targetDisplay.filterNotNull().mapLatest {
                    display ->
                    // If the previous display was disconnected, hide the UI rather than moving
                    // it to the fallback/primary display. (b/459767755)
                    val prevDisplayId = currentDisplayId
                    if (shouldHideUiOnDisplayChange(prevDisplayId, display.displayId)) {
                        screenCaptureUiInteractor.hide(type)
                        return@mapLatest
                    }
                    currentDisplayId = display.displayId
                    showUi(type, component, display)
                    screenCaptureUiInteractor.hide(type)
                }
            }
            .launchIn(appScope)
    }

    /**
     * Shows the UI and suspends until it's dismissed. Cancelling the suspension dismisses the UI
     */
    private suspend fun showUi(
        type: ScreenCaptureType,
        screenCaptureComponent: ScreenCaptureComponent,
        display: Display,
    ) {
        val factory = screenCaptureComponent.screenCaptureUiDialogFactory()
        val dialog =
            if (screenCaptureRecordFeaturesInteractor.isScreenReactionsEduEnabled) {
                factory.createJoinedDialog(display = display, type = type)
            } else {
                factory.create(display = display, type = type)
            }
        suspendCancellableCoroutine { invocation ->
            dialog.setOnDismissListener {
                if (invocation.isActive) {
                    invocation.resume(Unit)
                }
            }
            dialog.show()
            invocation.invokeOnCancellation { dialog.dismiss() }
        }
    }

    private fun setupSmallScreenPostRecordings() {
        if (!screenCaptureRecordFeaturesInteractor.isSmallScreenRecordingEnabled) return

        screenRecordingServiceInteractor.screenRecordings
            .filterIsInstance(ScreenRecording.Saving::class)
            .onEach { recording ->
                activityStarter.startActivityDismissingKeyguard(
                    /* intent = */ SmallScreenPostRecordingActivity.waitForRecording(
                        context = context,
                        videoUri = recording.uri,
                        notificationId = recording.notificationId,
                    ),
                    /* onlyProvisioned = */ true,
                    /* dismissShade = */ true,
                    /* customMessage = */ null,
                )
            }
            .launchIn(appScope)
    }

    private fun setupLargeScreenPostRecordings() {
        if (!screenCaptureRecordFeaturesInteractor.isLargeScreen) return

        screenRecordingServiceInteractor.screenRecordings
            .filterIsInstance<ScreenRecording.Saved>()
            .onEach { recording ->
                val display =
                    screenCaptureTargetDisplayInteractor.targetDisplay.filterNotNull().first()
                val shelf =
                    postRecordingShelfFactory.create(
                        uri = recording.uri,
                        thumbnail = recording.thumbnail,
                        display = display,
                        notificationId = recording.notificationId,
                    )
                shelf.show()
            }
            .launchIn(appScope)
    }

    private fun ScreenCaptureComponent.start() {
        screenCaptureOverlayStateInteractor()
            .isVisible
            .mapLatest { visible ->
                if (visible) {
                    screenCaptureOverlayUiDialog().show()
                }
            }
            .launchInTraced("ScreenCaptureOverlayStateInteractor#show", coroutineScope())
    }

    private fun shouldHideUiOnDisplayChange(prevDisplayId: Int?, newDisplayId: Int): Boolean {
        return prevDisplayId != null &&
            prevDisplayId != newDisplayId &&
            displayRepository.getDisplay(prevDisplayId) == null
    }
}
