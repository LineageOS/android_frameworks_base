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

package com.android.wm.shell.desktopmode.multidesks

import android.os.UserHandle
import android.os.UserManager
import android.view.Display.INVALID_DISPLAY
import android.view.SurfaceControl
import android.window.WindowContainerTransaction
import com.android.internal.protolog.ProtoLog
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.desktopmode.DesktopModeEventLogger.Companion.EnterReason
import com.android.wm.shell.desktopmode.DesktopTasksController
import com.android.wm.shell.desktopmode.DesktopUserRepositories
import com.android.wm.shell.desktopmode.data.DesktopRepositoryInitializer.DeskRootHelper
import com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_DESKTOP_MODE
import com.android.wm.shell.shared.desktopmode.DesktopConfig
import com.android.wm.shell.shared.desktopmode.DesktopState
import com.android.wm.shell.sysui.ShellController
import kotlin.coroutines.suspendCoroutine

/** Encapsulate all the logic related to Desks. */
class DesksController(
    private val shellController: ShellController,
    private val userRepositories: DesktopUserRepositories,
    private val desktopConfig: DesktopConfig,
    private val desktopState: DesktopState,
    private val displayController: DisplayController,
    private val desksOrganizer: DesksOrganizer,
    private val shellTaskOrganizer: ShellTaskOrganizer,
) : DeskRootHelper {

    // Temporal reference back to the DesktopTasksController to allow an incremental moving of the
    // code. it'll be eventually removed.
    // TODO(b/467367552): Remove temporal dependency to DesktopTasksController.
    private lateinit var backDependency: DesktopTasksController

    /** Sets the temporal back dependency to [DesktopTasksController]. */
    fun setBackDependency(backDep: DesktopTasksController) {
        backDependency = backDep
    }

    /** Recreates a desk root for the specified user in the destination display. */
    override suspend fun recreateDeskRoot(
        userId: Int,
        destinationDisplayId: Int,
        deskId: Int,
    ): Int? = createDeskRootSuspending(displayId = destinationDisplayId, userId = userId)

    /** Removes desk roots matching the provided requests. */
    override suspend fun removeDeskRoots(requests: List<DeskRootHelper.DeskRootRemovalRequest>) {
        val wct = WindowContainerTransaction()
        for (request in requests) {
            desksOrganizer.removeDesk(wct, request.deskId, request.userId)
        }
        if (!wct.isEmpty()) {
            ProtoLog.d(
                WM_SHELL_DESKTOP_MODE,
                "%s: removeDeskRoots: applying removal of %s",
                TAG,
                requests,
            )
            shellTaskOrganizer.applyTransaction(wct)
        }
    }

    /** Returns whether the given display has an active desk. */
    @JvmOverloads
    fun isAnyDeskActive(displayId: Int, userId: Int = shellController.currentUserId): Boolean =
        userRepositories.getProfile(userId).isAnyDeskActive(displayId)

    /** Returns the id of the active desk in [displayId]. */
    @JvmOverloads
    fun getActiveDeskId(displayId: Int, userId: Int = shellController.currentUserId): Int? =
        userRepositories.getProfile(userId).getActiveDeskId(displayId)

    /** Returns the id of the default desk in [displayId]. */
    @JvmOverloads
    fun getDefaultDeskId(displayId: Int, userId: Int = shellController.currentUserId): Int? =
        userRepositories.getProfile(userId).getDefaultDeskId(displayId)

    /** Returns whether the given task is currently in the active desk of the given display. */
    @JvmOverloads
    fun isTaskInActiveDesk(
        taskId: Int,
        displayId: Int,
        userId: Int = shellController.currentUserId,
    ): Boolean {
        val activeDeskId = getActiveDeskId(displayId, userId) ?: return false
        return desksOrganizer.isTaskInDesk(taskId, activeDeskId)
    }

    /** Shows the leash of the given [deskId] in the [transaction]. */
    fun showDesk(deskId: Int, transaction: SurfaceControl.Transaction) {
        desksOrganizer.showDesk(deskId, transaction)
    }

    /** Hides the leash of the given [deskId] in the [transaction]. */
    fun hideDesk(deskId: Int, transaction: SurfaceControl.Transaction) {
        desksOrganizer.hideDesk(deskId, transaction)
    }

    /**
     * Re-parents the provided [sc] to the leash of the provided [deskId] in the transaction [t].
     *
     * @return true if the reparenting was successful, false otherwise.
     */
    fun reparentToDesk(deskId: Int, sc: SurfaceControl, t: SurfaceControl.Transaction): Boolean {
        return desksOrganizer.reparentToDesk(deskId, sc, t)
    }

    /** Returns whether the user can create new desks. */
    fun canCreateDesks(userId: Int = shellController.currentUserId): Boolean {
        val deskLimit = desktopConfig.maxDeskLimit
        val repository = userRepositories.getProfile(userId)
        return deskLimit == 0 || repository.getNumberOfDesks() < deskLimit
    }

    /**
     * Returns whether the user can create a new desk in the given display.
     *
     * @param enforceDeskLimit set to false to bypass the desk-limit verification.
     */
    fun canCreateDeskInDisplay(
        displayId: Int,
        userId: Int = shellController.currentUserId,
        enforceDeskLimit: Boolean = true,
    ): Boolean {
        if (!desktopState.isDesktopModeSupportedOnDisplay(displayId)) {
            return false
        }
        if (enforceDeskLimit && !canCreateDesks(userId)) {
            // At the limit, no-op.
            return false
        }
        return true
    }

    /**
     * Suspending version of [createDesk] that returns the deskId. Returns null if the desk could
     * not be created.
     */
    suspend fun createDeskSuspending(
        displayId: Int,
        userId: Int = shellController.currentUserId,
        enforceDeskLimit: Boolean = true,
        activateDesk: Boolean = false,
        enterReason: EnterReason = EnterReason.UNKNOWN_ENTER,
    ): Int? {
        val repository = userRepositories.getProfile(userId)
        val parentUserId = repository.userId
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "%s: createDeskSuspending displayId=%d, userId=%d, parentUserId=%d, enforceDeskLimit=%b",
            TAG,
            displayId,
            userId,
            parentUserId,
            enforceDeskLimit,
        )
        if (!canCreateDeskInDisplay(displayId, userId, enforceDeskLimit)) {
            ProtoLog.w(
                WM_SHELL_DESKTOP_MODE,
                "%s: createDeskSuspending new desk cannot be created, ignoring request",
                TAG,
            )
            return null
        }
        val deskId = createDeskRootSuspending(displayId, parentUserId)
        if (deskId == null) {
            ProtoLog.w(
                WM_SHELL_DESKTOP_MODE,
                "%s: Failed to add desk in displayId=%d for userId=%d (parentUserId=%d)",
                TAG,
                displayId,
                userId,
                parentUserId,
            )
            return null
        }
        onDeskCreated(displayId, deskId, parentUserId, activateDesk, enterReason)
        return deskId
    }

    /**
     * Adds a new desk to the given display for the given user and invokes [onResult] once the desk
     * is created, but not necessarily activated.
     */
    fun createDesk(
        displayId: Int,
        userId: Int = shellController.currentUserId,
        enforceDeskLimit: Boolean = true,
        activateDesk: Boolean = false,
        enterReason: EnterReason = EnterReason.UNKNOWN_ENTER,
        onResult: ((Int) -> Unit) = {},
    ) {
        val repository = userRepositories.getProfile(userId)
        val parentUserId = repository.userId
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "%s: createDesk displayId=%d, userId=%d, parentUserId=%d, enforceDeskLimit=%b",
            TAG,
            displayId,
            userId,
            parentUserId,
            enforceDeskLimit,
        )
        if (!canCreateDeskInDisplay(displayId, userId, enforceDeskLimit)) {
            ProtoLog.w(
                WM_SHELL_DESKTOP_MODE,
                "%s: createDesk new desk cannot be created, ignoring request",
                TAG,
            )
            return
        }
        createDeskRoot(displayId, parentUserId) { deskId ->
            if (deskId == null) {
                ProtoLog.w(
                    WM_SHELL_DESKTOP_MODE,
                    "%s: Failed to add desk in displayId=%d for userId=%d (parentUserId=%d)",
                    TAG,
                    displayId,
                    userId,
                    parentUserId,
                )
            } else {
                onDeskCreated(displayId, deskId, parentUserId, activateDesk, enterReason)
                onResult(deskId)
            }
        }
    }

    /**
     * Creates and returns the id of a new desk container in the given display for the given user
     * if it can be created synchronously, or null if it cannot.
     */
    @Deprecated("Use createDeskSuspending() instead.", ReplaceWith("createDeskSuspending()"))
    fun createDeskImmediate(displayId: Int, userId: Int): Int? {
        val repository = userRepositories.getProfile(userId)
        val parentUserId = repository.userId
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "%s: createDeskImmediate displayId=%d, userId=%d, parentUserId=%d",
            TAG,
            displayId,
            userId,
            parentUserId,
        )
        val deskId = createDeskRootImmediate(displayId, parentUserId)
        if (deskId == null) {
            ProtoLog.w(
                WM_SHELL_DESKTOP_MODE,
                "%s: Failed to add desk in displayId=%d for userId=%d (parentUserId=%d)",
                TAG,
                displayId,
                userId,
                parentUserId,
            )
            return null
        }
        onDeskCreated(
            displayId,
            deskId,
            parentUserId,
            activateDesk = false,
            enterReason = EnterReason.UNKNOWN_ENTER,
        )
        return deskId
    }

    private fun onDeskCreated(
        displayId: Int,
        deskId: Int,
        parentUserId: Int,
        activateDesk: Boolean,
        enterReason: EnterReason,
    ) {
        val repository = userRepositories.getProfile(parentUserId)
        repository.addDesk(
            displayId = displayId,
            deskId = deskId,
            uniqueDisplayId = displayController.getDisplayUniqueId(displayId),
        )
        if (activateDesk) {
            backDependency.activateDesk(
                deskId = deskId,
                userId = parentUserId,
                enterReason = enterReason,
            )
        }
    }

    /**
     * Creates a desk root immediately for the specified display and parent user.
     * Returns null if it cannot be created synchronously.
     */
    @Deprecated(
        "Use createDeskRootSuspending() instead.",
        ReplaceWith("createDeskRootSuspending()"),
    )
    private fun createDeskRootImmediate(displayId: Int, parentUserId: Int): Int? {
        if (displayId == INVALID_DISPLAY) {
            ProtoLog.w(
                WM_SHELL_DESKTOP_MODE,
                "%s: createDeskRootImmediate attempt with invalid displayId=%d",
                TAG,
                displayId,
            )
            return null
        }
        if (UserManager.isHeadlessSystemUserMode() && UserHandle.USER_SYSTEM == parentUserId) {
            ProtoLog.w(
                WM_SHELL_DESKTOP_MODE,
                "%s: createDeskRootImmediate ignoring attempt for system user",
                TAG,
            )
            return null
        }
        return desksOrganizer.createDeskImmediate(displayId, parentUserId)
    }

    /**
     * Returns the id of the default desk in [displayId], or creates a new one immediately if none
     * exists.
     */
    @Deprecated(
        "Use getOrCreateDefaultDeskIdSuspending() instead",
        ReplaceWith("getOrCreateDefaultDeskIdSuspending()"),
    )
    fun getOrCreateDefaultDeskId(displayId: Int, userId: Int): Int? {
        val repository = userRepositories.getProfile(userId)
        val existingDefaultDeskId = repository.getDefaultDeskId(displayId)
        if (existingDefaultDeskId != null) {
            return existingDefaultDeskId
        }
        val parentUserId = repository.userId
        val immediateDeskId = createDeskImmediate(displayId, parentUserId)
        if (immediateDeskId == null) {
            ProtoLog.e(
                WM_SHELL_DESKTOP_MODE,
                "%s: Failed to create immediate desk in displayId=%d for userId=%d (parentUserId=%d):\n%s",
                TAG,
                displayId,
                userId,
                parentUserId,
                Throwable().stackTraceToString(),
            )
        }
        return immediateDeskId
    }

    /**
     * Returns the id of the default desk in [displayId], or creates a new one suspending if none
     * exists.
     */
    suspend fun getOrCreateDefaultDeskIdSuspending(displayId: Int, userId: Int): Int? {
        val repository = userRepositories.getProfile(userId)
        val parentUserId = repository.userId
        return repository.getDefaultDeskId(displayId)
            ?: createDeskSuspending(displayId, parentUserId, enforceDeskLimit = false)
    }

    /**
     * Creates a desk root for the specified display and user, suspending the current coroutine
     * until the operation completes.
     *
     * This function acts as a suspending adapter for the callback-based [createDeskRoot] method. It
     * pauses execution until the callback is triggered and resumes with the result.
     *
     * @param displayId The ID of the display where the desk root should be created.
     * @param userId The ID of the user associated with the desk root.
     * @return The unique identifier (ID) of the created desk root, or `null` if the operation
     *   returned a null result.
     */
    // TODO(b/467367552): Consider implementing a DesksController wrapper for suspend enhancement.
    suspend fun createDeskRootSuspending(displayId: Int, userId: Int): Int? =
        suspendCoroutine { cont ->
            val parentUserId = userRepositories.getProfile(userId).userId
            createDeskRoot(displayId, parentUserId) { deskId ->
                cont.resumeWith(Result.success(deskId))
            }
        }

    private fun createDeskRoot(displayId: Int, parentUserId: Int, onResult: (Int?) -> Unit) {
        if (displayId == INVALID_DISPLAY) {
            ProtoLog.w(
                WM_SHELL_DESKTOP_MODE,
                "%s: createDesk attempt with invalid displayId: %d",
                TAG,
                displayId,
            )
            onResult(null)
            return
        }
        if (UserManager.isHeadlessSystemUserMode() && UserHandle.USER_SYSTEM == parentUserId) {
            ProtoLog.w(
                WM_SHELL_DESKTOP_MODE,
                "%s: createDesk ignoring attempt for system user",
                TAG,
            )
            onResult(null)
            return
        }
        desksOrganizer.createDesk(displayId, parentUserId) { deskId ->
            ProtoLog.d(
                WM_SHELL_DESKTOP_MODE,
                "%s: createDesk obtained deskId=%d for displayId=%d and parentUserId=%d",
                TAG,
                deskId,
                displayId,
                parentUserId,
            )
            onResult(deskId)
        }
    }

    companion object {
        private const val TAG = "DesksController"
    }
}
