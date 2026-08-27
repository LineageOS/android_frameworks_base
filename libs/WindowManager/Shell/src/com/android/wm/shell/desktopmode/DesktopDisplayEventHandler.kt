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

package com.android.wm.shell.desktopmode

import android.app.KeyguardManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Rect
import android.os.IBinder
import android.os.Trace
import android.os.UserHandle
import android.os.UserManager
import android.view.Display
import android.view.Display.DEFAULT_DISPLAY
import android.view.SurfaceControl
import android.view.WindowManager.TRANSIT_CHANGE
import android.window.DesktopExperienceFlags
import android.window.DesktopExperienceFlags.ENABLE_MULTIPLE_DESKTOPS_ACTIVATION_IN_DESKTOP_FIRST_DISPLAYS
import android.window.DisplayAreaInfo
import android.window.TransitionInfo
import android.window.WindowContainerTransaction
import com.android.app.tracing.traceSection
import com.android.internal.protolog.ProtoLog
import com.android.window.flags.Flags
import com.android.wm.shell.RootTaskDisplayAreaOrganizer
import com.android.wm.shell.RootTaskDisplayAreaOrganizer.RootTaskDisplayAreaListener
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.DisplayController.OnDisplaysChangedListener
import com.android.wm.shell.common.DisplayLayout
import com.android.wm.shell.desktopmode.DesktopModeEventLogger.Companion.EnterReason
import com.android.wm.shell.desktopmode.data.DesktopRepository
import com.android.wm.shell.desktopmode.data.DesktopRepositoryInitializer
import com.android.wm.shell.desktopmode.desktopfirst.DesktopDisplayModeController
import com.android.wm.shell.desktopmode.desktopfirst.isDisplayDesktopFirst
import com.android.wm.shell.desktopmode.multidesks.DesksController
import com.android.wm.shell.desktopmode.multidesks.DesksOrganizer
import com.android.wm.shell.desktopmode.multidesks.DesksTransitionObserver
import com.android.wm.shell.desktopmode.multidesks.OnDeskRemovedListener
import com.android.wm.shell.desktopmode.multidesks.PreserveDisplayRequestHandler
import com.android.wm.shell.fullscreen.FullscreenReconnectHandler
import com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_DESKTOP_MODE
import com.android.wm.shell.shared.desktopmode.DesktopState
import com.android.wm.shell.sysui.KeyguardChangeListener
import com.android.wm.shell.sysui.ShellController
import com.android.wm.shell.sysui.ShellInit
import com.android.wm.shell.sysui.UserChangeListener
import com.android.wm.shell.transition.Transitions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Handles display events in desktop mode */
class DesktopDisplayEventHandler(
    shellInit: ShellInit,
    private val mainScope: CoroutineScope,
    private val shellController: ShellController,
    private val displayController: DisplayController,
    private val rootTaskDisplayAreaOrganizer: RootTaskDisplayAreaOrganizer,
    private val desksOrganizer: DesksOrganizer,
    private val desksController: DesksController,
    private val desktopRepositoryInitializer: DesktopRepositoryInitializer,
    private val desktopUserRepositories: DesktopUserRepositories,
    private val desktopTasksController: DesktopTasksController,
    private val desktopDisplayModeController: DesktopDisplayModeController,
    private val desksTransitionObserver: DesksTransitionObserver,
    private val desktopState: DesktopState,
    private val transitions: Transitions,
    private val keyguardManager: KeyguardManager,
    private val displayDisconnectTransitionHandler: DisplayDisconnectTransitionHandler?,
    private val fullscreenReconnectHandler: FullscreenReconnectHandler?,
) :
    OnDisplaysChangedListener,
    OnDeskRemovedListener,
    PreserveDisplayRequestHandler,
    Transitions.TransitionObserver,
    KeyguardChangeListener {

    private val onDisplayAreaChangeListener = OnDisplayAreaChangeListener { displayId, appeared ->
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "displayAreaChanged in displayId=%d appeared=%b",
            displayId,
            appeared,
        )
        if (appeared && displayId != DEFAULT_DISPLAY) {
            desktopDisplayModeController.updateExternalDisplayWindowingMode(displayId)
        }
        reconnectOrCreateDefaultDesk(displayId)
    }

    // Mapping of display uniqueIds to displayId. Used to match a disconnected
    // displayId to its uniqueId since we will not be able to fetch it after disconnect.
    private val uniqueIdByDisplayId = mutableMapOf<Int, String>()

    private val oldDpiLayoutByDisplayId = mutableMapOf<Int, DisplayLayout>()
    private val boundsChangedByDisplayId = mutableSetOf<Int>()
    private val stableBoundsChangedByDisplayId = mutableSetOf<Int>()
    private val displayConfigById = mutableMapOf<Int, Configuration>()

    init {
        shellInit.addInitCallback({ onInit() }, this)
    }

    private fun onInit() {
        displayController.addDisplayWindowListener(this)

        displayDisconnectTransitionHandler?.addOnDisplayDisconnectListener(
            object : DisplayDisconnectTransitionHandler.OnDisplayDisconnectListener {
                override fun onDisplayDisconnectRequested(
                    disconnectedDisplay: Int,
                    destinationDisplay: Int,
                    wct: WindowContainerTransaction,
                ) {
                    if (destinationDisplay == DEFAULT_DISPLAY) {
                        desktopDisplayModeController.updateDefaultDisplayWindowingMode(
                            wct,
                            disconnectedDisplay,
                        )
                    } else {
                        desktopDisplayModeController.updateExternalDisplayWindowingMode(
                            destinationDisplay,
                            wct,
                        )
                    }
                }

                override fun onDisplayDisconnectApplied(transition: IBinder, displayId: Int) =
                    desktopDisplayModeController.clearPendingWindowingModeTransition(displayId)

                override fun onDisplayDisconnectAborted(displayId: Int) =
                    desktopDisplayModeController.clearPendingWindowingModeTransition(displayId)
            }
        )

        fullscreenReconnectHandler?.addOnDisplayReconnectListener(
            object : FullscreenReconnectHandler.OnDisplayReconnectListener {
                override fun onDisplayReconnectRequested(
                    displayId: Int,
                    wct: WindowContainerTransaction,
                ) {
                    if (displayId == DEFAULT_DISPLAY) {
                        ProtoLog.e(
                            WM_SHELL_DESKTOP_MODE,
                            "Illegal reconnect event for default display;  " +
                                "please file a bug report.",
                        )
                        return
                    }
                    desktopDisplayModeController.updateExternalDisplayWindowingMode(displayId, wct)
                }

                override fun onDisplayReconnectApplied(transition: IBinder, displayId: Int) {
                    desktopDisplayModeController.clearPendingWindowingModeTransition(displayId)
                }

                override fun onDisplayReconnectAborted(displayId: Int) {
                    desktopDisplayModeController.clearPendingWindowingModeTransition(displayId)
                }
            }
        )

        desktopTasksController.onDeskRemovedListener = this
        shellController.addUserChangeListener(
            object : UserChangeListener {
                override fun onUserChanged(newUserId: Int, userContext: Context) {
                    val displayIds = rootTaskDisplayAreaOrganizer.displayIds.toSet()
                    ProtoLog.v(
                        WM_SHELL_DESKTOP_MODE,
                        "onUserChanged newUserId=%d displays=%s",
                        newUserId,
                        displayIds,
                    )
                    for (displayId in displayIds) {
                        reconnectOrCreateDefaultDesk(displayId, newUserId)
                    }
                }
            }
        )
        if (DesktopExperienceFlags.ENABLE_DISPLAY_RECONNECT_INTERACTION.isTrue) {
            desktopTasksController.preserveDisplayRequestHandler = this
            shellController.addKeyguardChangeListener(this)
        }
    }

    override fun onDisplayConfigurationChanged(
        displayId: Int,
        newConfig: Configuration?,
        oldLayout: DisplayLayout?,
    ) {
        val newDisplayLayout = displayController.getDisplayLayout(displayId)
        val oldDisplayLayout = oldDpiLayoutByDisplayId[displayId] ?: oldLayout
        if (oldDisplayLayout == null || newDisplayLayout == null) return
        if (
            newDisplayLayout.densityDpi() == oldDisplayLayout.densityDpi() &&
                newDisplayLayout.width() == oldDisplayLayout.width() &&
                newDisplayLayout.height() == oldDisplayLayout.height()
        ) {
            return
        }
        newConfig?.let { displayConfigById.put(displayId, it) }
        oldDpiLayoutByDisplayId[displayId] = oldDisplayLayout
        val oldStableBounds = Rect()
        val newStableBounds = Rect()
        oldDisplayLayout.getStableBounds(oldStableBounds)
        newDisplayLayout.getStableBounds(newStableBounds)
        when {
            oldStableBounds == newStableBounds -> {}
            // Width update means resolution is updated, and we should wait for TRANSIT_CHANGE
            // transition to apply new resolution logic.
            displayResolutionChanged(oldDisplayLayout, newDisplayLayout) -> {
                transitions.registerObserver(this)
                boundsChangedByDisplayId.add(displayId)
            }
            taskbarInsetsUpdated(oldStableBounds, newStableBounds) -> {
                stableBoundsChangedByDisplayId.add(displayId)
            }
        }
        resizeTasksIfPreconditionsSatisfied(displayId, newConfig)
    }

    override fun onTransitionReady(
        transition: IBinder,
        info: TransitionInfo,
        startTransaction: SurfaceControl.Transaction,
        finishTransaction: SurfaceControl.Transaction,
    ) {
        if (info.changes.isEmpty()) return
        val foundDisplayId =
            info.changes.firstOrNull { it.endDisplayId in displayConfigById }?.endDisplayId
                ?: return
        val config = displayConfigById[foundDisplayId]
        if (info.type == TRANSIT_CHANGE) {
            resizeTasksIfPreconditionsSatisfied(foundDisplayId, config, true)
        }
    }

    override fun onStableInsetsChanging(displayId: Int, oldLayout: DisplayLayout?) {
        val oldStableBounds = Rect()
        val newStableBounds = Rect()
        val oldestLayout = oldDpiLayoutByDisplayId[displayId] ?: oldLayout
        val newLayout = displayController.getDisplayLayout(displayId)
        val config = displayConfigById[displayId]
        if (oldestLayout == null || newLayout == null) return
        oldestLayout.getStableBounds(oldStableBounds)
        newLayout.getStableBounds(newStableBounds)
        when {
            oldStableBounds == newStableBounds -> {
                // No change in stable bounds.
            }
            // Width or height updates mean the resolution has changed.
            displayResolutionChanged(oldestLayout, newLayout) -> {
                boundsChangedByDisplayId.add(displayId)
            }

            taskbarInsetsUpdated(oldStableBounds, newStableBounds) -> {
                stableBoundsChangedByDisplayId.add(displayId)
            }
        }
        resizeTasksIfPreconditionsSatisfied(displayId, config, oldDisplayLayout = oldLayout)
    }

    private fun reconnectOrCreateDefaultDesk(
        displayId: Int,
        userId: Int? = desktopUserRepositories.current.userId,
    ) {
        val keyguardLocked = keyguardManager.isKeyguardLocked
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "reconnectOrCreateDefaultDesk displayId=%d, keyguardLocked=%b",
            displayId,
            keyguardLocked,
        )
        // Convert preserved desks in repository into normal desk records for the affected display
        // and user if needed. The desk activation is performed as part of this operation.
        if (handlePotentialReconnect(displayId, userId)) {
            return
        }

        if (Flags.taskRestorationOnSignIn() && reactivateActiveDesk(displayId, userId)) {
            return
        }

        // Do not create default desk if keyguard is locked. It will be handled on unlock.
        if (!keyguardManager.isKeyguardLocked) {
            createDefaultDesksIfNeeded(displayIds = listOf(displayId), userId = userId)
        }
    }

    private fun displayResolutionChanged(
        oldestLayout: DisplayLayout,
        newLayout: DisplayLayout,
    ): Boolean =
        oldestLayout.width() != newLayout.width() || oldestLayout.height() != newLayout.height()

    private fun taskbarInsetsUpdated(oldStableBounds: Rect, newStableBounds: Rect): Boolean =
        oldStableBounds.bottom != newStableBounds.bottom

    private fun resizeTasksIfPreconditionsSatisfied(
        displayId: Int,
        config: Configuration?,
        boundsChangeReady: Boolean = false,
        oldDisplayLayout: DisplayLayout? = null,
    ) {
        when {
            // Case where DisplayLayout changed but no actual display resolution/size change.
            // No new configuration is expected.
            noNewDisplayConfigurationAndInsetsReadyForDisplay(displayId, config) -> {
                desktopTasksController.onDisplayLayoutChanging(displayId, null, oldDisplayLayout)
                stableBoundsChangedByDisplayId.remove(displayId)
            }
            dpiChangedAndInsetsReadyForDisplay(displayId, config) -> {
                desktopTasksController.onDisplayLayoutChanging(
                    displayId,
                    config,
                    oldDpiLayoutByDisplayId[displayId],
                )
                displayConfigById.remove(displayId)
                oldDpiLayoutByDisplayId.remove(displayId)
                stableBoundsChangedByDisplayId.remove(displayId)
            }
            resolutionChangedAndInsetsReadyForDisplay(displayId, boundsChangeReady, config) -> {
                desktopTasksController.onDisplayLayoutChanging(
                    displayId,
                    config,
                    oldDpiLayoutByDisplayId[displayId],
                )
                transitions.unregisterObserver(this)
                displayConfigById.remove(displayId)
                oldDpiLayoutByDisplayId.remove(displayId)
                boundsChangedByDisplayId.remove(displayId)
            }
        }
    }

    private fun noNewDisplayConfigurationAndInsetsReadyForDisplay(
        displayId: Int,
        config: Configuration?,
    ): Boolean =
        config == null &&
            displayId !in oldDpiLayoutByDisplayId &&
            displayId in stableBoundsChangedByDisplayId

    private fun dpiChangedAndInsetsReadyForDisplay(
        displayId: Int,
        config: Configuration?,
    ): Boolean =
        config != null &&
            displayId in oldDpiLayoutByDisplayId &&
            displayId in stableBoundsChangedByDisplayId

    private fun resolutionChangedAndInsetsReadyForDisplay(
        displayId: Int,
        transitionReady: Boolean,
        config: Configuration?,
    ): Boolean =
        config != null &&
            displayId in oldDpiLayoutByDisplayId &&
            displayId in boundsChangedByDisplayId &&
            transitionReady

    override fun onDisplayAdded(displayId: Int) =
        traceSection(
            Trace.TRACE_TAG_WINDOW_MANAGER,
            "DesktopDisplayEventHandler#onDisplayAdded: $displayId",
        ) {
            rootTaskDisplayAreaOrganizer.registerListener(displayId, onDisplayAreaChangeListener)
            if (displayId != DEFAULT_DISPLAY) {
                desktopDisplayModeController.updateExternalDisplayWindowingMode(displayId)
            }
            // The default display's windowing mode depends on the availability of the external
            // display. So updating the default display's windowing mode regardless of the type of
            // `displayId`.
            desktopDisplayModeController.updateDefaultDisplayWindowingMode()
            if (DesktopExperienceFlags.ENABLE_DISPLAY_RECONNECT_INTERACTION.isTrue) {
                displayController.getDisplay(displayId)?.uniqueId?.let { uniqueId ->
                    uniqueIdByDisplayId[displayId] = uniqueId
                }
            }
        }

    override fun onDisplayRemoved(displayId: Int): Unit =
        traceSection(
            Trace.TRACE_TAG_WINDOW_MANAGER,
            "DesktopDisplayEventHandler#onDisplayRemoved: $displayId",
        ) {
            rootTaskDisplayAreaOrganizer.unregisterListener(displayId, onDisplayAreaChangeListener)
            if (displayId != DEFAULT_DISPLAY) {
                desktopDisplayModeController.updateDefaultDisplayWindowingMode()
            }
            uniqueIdByDisplayId.remove(displayId)
        }

    override fun requestPreserveDisplay(displayId: Int) {
        ProtoLog.v(WM_SHELL_DESKTOP_MODE, "requestPreserveDisplay displayId=%d", displayId)
        val uniqueId = uniqueIdByDisplayId[displayId] ?: return
        // TODO: b/365873835 - Preserve/restore bounds for other repositories.
        desktopUserRepositories.current.preserveDisplay(displayId, uniqueId)
    }

    override fun onDesktopModeEligibleChanged(displayId: Int) {
        if (displayId == DEFAULT_DISPLAY) return
        if (DesktopExperienceFlags.ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT.isTrue) {
            desktopDisplayModeController.updateExternalDisplayWindowingMode(displayId)
            // The default display's windowing mode depends on the desktop eligibility of the
            // external display. So updating the default display's windowing mode here.
            desktopDisplayModeController.updateDefaultDisplayWindowingMode()
        }
        if (DesktopExperienceFlags.ENABLE_DISPLAY_DISCONNECT_INTERACTION.isTrue()) {
            handlePotentialDeskDisplayChange(displayId)
        }
    }

    private fun handlePotentialDeskDisplayChange(displayId: Int) {
        if (desktopState.isDesktopModeSupportedOnDisplay(displayId)) {
            // A display has become desktop eligible. Treat this as a potential reconnect.
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "handlePotentialDeskDisplayChange: displayId=%d has become desktop eligible",
                displayId,
            )
            reconnectOrCreateDefaultDesk(displayId)
        }
    }

    override fun onKeyguardVisibilityChanged(
        visible: Boolean,
        occluded: Boolean,
        animatingDismiss: Boolean,
    ) {
        if (visible) return
        val displaysByUniqueId = displayController.allDisplaysByUniqueId ?: return
        val unrestoredDisplayIds = mutableSetOf<Int>()
        for (displayIdByUniqueId in displaysByUniqueId) {
            val displayId = displayIdByUniqueId.value
            if (!handlePotentialReconnect(displayId)) {
                unrestoredDisplayIds.add(displayIdByUniqueId.value)
            }
        }
        val defaultDeskDisplayIds: Set<Int>
        if (Flags.taskRestorationOnSignIn()) {
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "onKeyguardVisibilityChanged: unrestoredDisplayIds=%s",
                unrestoredDisplayIds,
            )
            defaultDeskDisplayIds =
                unrestoredDisplayIds.filterTo(mutableSetOf()) { displayId ->
                    !reactivateActiveDesk(displayId, desktopUserRepositories.current.userId)
                }
        } else {
            defaultDeskDisplayIds = unrestoredDisplayIds
        }
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "onKeyguardVisibilityChanged: defaultDeskDisplayIds=%s",
            defaultDeskDisplayIds,
        )
        createDefaultDesksIfNeeded(defaultDeskDisplayIds, null)
    }

    private fun handlePotentialReconnect(displayId: Int, userId: Int? = null): Boolean {
        // Do not handle restoration while locked; it will be handled when keyguard is gone.
        if (keyguardManager.isKeyguardLocked)
            return false.also {
                ProtoLog.v(
                    WM_SHELL_DESKTOP_MODE,
                    "handlePotentialReconnect: Keyguard locked; aborting.",
                )
            }
        if (displayId == DEFAULT_DISPLAY)
            return false.also {
                ProtoLog.v(
                    WM_SHELL_DESKTOP_MODE,
                    "handlePotentialReconnect: default display; aborting.",
                )
            }
        val display =
            displayController.getDisplay(displayId)
                ?: return false.also {
                    ProtoLog.v(
                        WM_SHELL_DESKTOP_MODE,
                        "handlePotentialReconnect: display(%d) not found; aborting.",
                        displayId,
                    )
                }
        val uniqueDisplayId =
            display.uniqueId
                ?: return false.also {
                    ProtoLog.v(
                        WM_SHELL_DESKTOP_MODE,
                        "handlePotentialReconnect: display(%d) uniqueId is null; aborting.",
                        displayId,
                    )
                }
        uniqueIdByDisplayId[displayId] = uniqueDisplayId
        if (!display.canHostTasks())
            return false.also {
                ProtoLog.v(
                    WM_SHELL_DESKTOP_MODE,
                    "handlePotentialReconnect: display(%d) can not host tasks; aborting.",
                    displayId,
                )
            }
        val userRepository =
            if (userId != null) {
                desktopUserRepositories.getProfile(userId)
            } else {
                desktopUserRepositories.current
            }
        if (!DesktopExperienceFlags.ENABLE_DISPLAY_RECONNECT_INTERACTION.isTrue) {
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "handlePotentialReconnect: Reconnect not supported; aborting.",
            )
            return false
        }
        if (
            !desksController.canCreateDeskInDisplay(
                displayId,
                userRepository.userId,
                enforceDeskLimit = false,
            )
        ) {
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "handlePotentialReconnect: Cannot create desk in display; aborting.",
            )
            return false
        }
        // To ensure only one restoreDisplay is actually called, remove the preserved display.
        val preservedDisplay = userRepository.removePreservedDisplay(uniqueDisplayId)
        if (preservedDisplay == null) {
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "handlePotentialReconnect: No preserved display found for " +
                    "uniqueDisplayId=%s; aborting.",
                uniqueDisplayId,
            )
            return false
        }
        val preservedTasks = userRepository.getPreservedTasks(preservedDisplay).toMutableList()
        // Projected mode: Do not move anything focused on the internal display.
        if (!desktopState.isDesktopModeSupportedOnDisplay(DEFAULT_DISPLAY)) {
            val excludedFromRestoreTasks =
                desktopTasksController
                    .getExcludedFromProjectedRestoreTasks(DEFAULT_DISPLAY, userRepository.userId)
                    .map { task -> task.taskId }
            preservedTasks.removeAll { taskId -> excludedFromRestoreTasks.contains(taskId) }
        }
        if (preservedTasks.isEmpty()) {
            // If we don't restore anything, skip the restoration and return false so we
            // create a default desk.
            return false
        }
        // In some cases, restoreDisplay can occur before the display is regarded as desktop first.
        // Update here to ensure restored tasks aren't moved to fullscreen.
        desktopDisplayModeController.updateExternalDisplayWindowingMode(displayId)
        desktopTasksController.restoreDisplay(
            displayId = displayId,
            preservedDisplay = preservedDisplay,
            userId = userRepository.userId,
        )
        return true
    }

    private fun reactivateActiveDesk(displayId: Int, userId: Int?): Boolean {
        if (keyguardManager.isKeyguardLocked) {
            return false.also {
                ProtoLog.v(
                    WM_SHELL_DESKTOP_MODE,
                    "reactivateActiveDesk: Keyguard locked; aborting.",
                )
            }
        }

        val display =
            displayController.getDisplay(displayId)
                ?: return false.also {
                    ProtoLog.v(
                        WM_SHELL_DESKTOP_MODE,
                        "reactivateActiveDesk: display(%d) not found; aborting.",
                        displayId,
                    )
                }
        val uniqueDisplayId =
            display.uniqueId
                ?: return false.also {
                    ProtoLog.v(
                        WM_SHELL_DESKTOP_MODE,
                        "reactivateActiveDesk: display(%d) uniqueId is null; aborting.",
                        displayId,
                    )
                }
        uniqueIdByDisplayId[displayId] = uniqueDisplayId
        if (!display.canHostTasks()) {
            return false.also {
                ProtoLog.v(
                    WM_SHELL_DESKTOP_MODE,
                    "reactivateActiveDesk: display(%d) can not host tasks; aborting.",
                    displayId,
                )
            }
        }
        // Projected mode: No active desk can be restored.
        if (!desktopState.isDesktopModeSupportedOnDisplay(display)) {
            return false.also {
                ProtoLog.v(
                    WM_SHELL_DESKTOP_MODE,
                    "reactivateActiveDesk: display(%d) doesn't support desktop mode; aborting.",
                    displayId,
                )
            }
        }
        // Touch-first mode: we'd like to keep the original tablet behavior that takes the user
        // home.
        if (!rootTaskDisplayAreaOrganizer.isDisplayDesktopFirst(displayId)) {
            return false.also {
                ProtoLog.v(
                    WM_SHELL_DESKTOP_MODE,
                    "reactivateActiveDesk: display(%d) isn't desktop first; aborting.",
                    displayId,
                )
            }
        }
        val userRepository =
            if (userId != null) {
                desktopUserRepositories.getProfile(userId)
            } else {
                desktopUserRepositories.current
            }
        val activeDeskId =
            userRepository.getActiveDeskId(displayId)
                ?: return false.also {
                    ProtoLog.v(
                        WM_SHELL_DESKTOP_MODE,
                        "reactivateActiveDesk: display(%d) doesn't have an active desk; aborting.",
                        displayId,
                    )
                }
        desktopTasksController.activateDesk(
            deskId = activeDeskId,
            userId = userRepository.userId,
            // TODO(b/545388145): Change it to a real enter reason.
            enterReason = EnterReason.UNKNOWN_ENTER,
        )
        return true
    }

    override fun onDeskRemoved(
        lastDisplayId: Int,
        deskId: Int,
        userId: Int,
        onlyDeskInDisplay: Boolean,
    ) {
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "onDeskRemoved deskId=%d displayId=%d userId=%d onlyDeskInDisplay=%b",
            deskId,
            lastDisplayId,
            userId,
            onlyDeskInDisplay,
        )
        if (onlyDeskInDisplay) {
            createDefaultDesksIfNeeded(listOf(lastDisplayId), userId = userId)
        }
    }

    private fun createDefaultDesksIfNeeded(displayIds: Collection<Int>, userId: Int?) {
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "createDefaultDesksIfNeeded displays=%s userId=%d",
            displayIds,
            userId,
        )
        if (userId != null && !isUserDesktopEligible(userId)) {
            ProtoLog.w(
                WM_SHELL_DESKTOP_MODE,
                "createDefaultDesksIfNeeded ignoring attempt for ineligible user",
            )
            return
        }
        if (displayIds.isEmpty()) {
            ProtoLog.w(
                WM_SHELL_DESKTOP_MODE,
                "createDefaultDesksIfNeeded ignoring attempt with empty displayIds",
            )
            return
        }
        mainScope.launch {
            desktopRepositoryInitializer.isInitialized.collect { initialized ->
                if (!initialized) return@collect
                val repository =
                    userId?.let { desktopUserRepositories.getProfile(userId) }
                        ?: desktopUserRepositories.current
                if (!isUserDesktopEligible(repository.userId)) {
                    ProtoLog.w(
                        WM_SHELL_DESKTOP_MODE,
                        "createDefaultDesksIfNeeded ignoring attempt for ineligible user",
                    )
                    cancel()
                    return@collect
                }
                for (displayId in displayIds) {
                    if (!shouldCreateOrWarmUpDesk(displayId, repository)) continue
                    if (rootTaskDisplayAreaOrganizer.isDisplayDesktopFirst(displayId)) {
                        ProtoLog.v(
                            WM_SHELL_DESKTOP_MODE,
                            "Display %d is desktop-first and needs a default desk",
                            displayId,
                        )
                        desktopTasksController.createDesk(
                            displayId = displayId,
                            userId = repository.userId,
                            enforceDeskLimit = false,
                            // TODO: b/393978539 - do not activate as a result of removing the
                            //  last desk from Overview. Let overview activate it once it is
                            //  selected or when the user goes home.
                            activateDesk =
                                ENABLE_MULTIPLE_DESKTOPS_ACTIVATION_IN_DESKTOP_FIRST_DISPLAYS
                                    .isTrue,
                            enterReason = EnterReason.DISPLAY_CONNECT,
                        )
                    } else {
                        ProtoLog.v(
                            WM_SHELL_DESKTOP_MODE,
                            "Display %d is touch-first and needs to warm up a desk",
                            displayId,
                        )
                        desksOrganizer.warmUpDefaultDesk(displayId, repository.userId)
                    }
                }
                cancel()
            }
        }
    }

    private fun shouldCreateOrWarmUpDesk(displayId: Int, repository: DesktopRepository): Boolean {
        if (displayId == Display.INVALID_DISPLAY) {
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "shouldCreateOrWarmUpDesk skipping reason: invalid display",
            )
            return false
        }
        if (!desktopState.isDesktopModeSupportedOnDisplay(displayId)) {
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "shouldCreateOrWarmUpDesk skipping displayId=%d reason: desktop ineligible",
                displayId,
            )
            return false
        }
        if (repository.getNumberOfDesks(displayId) > 0) {
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "shouldCreateOrWarmUpDesk skipping displayId=%d reason: has desk(s)",
                displayId,
            )
            return false
        }
        if (desksOrganizer.isDeskCreationInProgress(displayId, repository.userId)) {
            // TODO: b/406890311 - remove this once desk creation is synchronous.
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "shouldCreateOrWarmUpDesk skipping displayId=%d reason: desk creation in progress",
                displayId,
            )
            return false
        }
        return true
    }

    private fun isUserDesktopEligible(userId: Int): Boolean =
        !(UserManager.isHeadlessSystemUserMode() && UserHandle.USER_SYSTEM == userId)

    private class OnDisplayAreaChangeListener(
        private val onDisplayAreaChanged: (displayId: Int, appeared: Boolean) -> Unit
    ) : RootTaskDisplayAreaListener {

        override fun onDisplayAreaAppeared(displayAreaInfo: DisplayAreaInfo) {
            onDisplayAreaChanged(displayAreaInfo.displayId, true)
        }

        override fun onDisplayAreaInfoChanged(displayAreaInfo: DisplayAreaInfo) {
            onDisplayAreaChanged(displayAreaInfo.displayId, false)
        }
    }

    companion object {
        private const val TAG = "DesktopDisplayEventHandler"
    }
}
