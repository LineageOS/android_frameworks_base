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

package com.android.wm.shell.windowdecor

import android.app.ActivityManager.RunningTaskInfo
import android.content.Context
import android.graphics.Point
import android.util.LayoutDirection
import android.view.SurfaceControl
import android.view.WindowInsets.Type.systemBars
import android.view.WindowManager
import android.window.TaskConstants
import android.window.TaskSnapshot
import androidx.compose.ui.graphics.toArgb
import com.android.internal.annotations.VisibleForTesting
import com.android.wm.shell.R
import com.android.wm.shell.RootTaskDisplayAreaOrganizer
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.desktopmode.DesktopUserRepositories
import com.android.wm.shell.shared.multiinstance.ManageWindowsViewContainer
import com.android.wm.shell.windowdecor.additionalviewcontainer.AdditionalSystemViewContainer
import com.android.wm.shell.windowdecor.additionalviewcontainer.AdditionalViewContainer
import com.android.wm.shell.windowdecor.additionalviewcontainer.AdditionalViewHostViewContainer
import com.android.wm.shell.windowdecor.common.DecorThemeUtil
import java.util.function.Supplier

/**
 * Implementation of [ManageWindowsViewContainer] meant to be used in desktop header and app handle.
 */
class DesktopHeaderManageWindowsMenu(
    private val callerTaskInfo: RunningTaskInfo,
    private val captionX: Int,
    private val captionY: Int,
    private val captionWidth: Int,
    private val displayController: DisplayController,
    private val rootTdaOrganizer: RootTaskDisplayAreaOrganizer,
    context: Context,
    private val desktopUserRepositories: DesktopUserRepositories,
    private val surfaceControlBuilderSupplier: Supplier<SurfaceControl.Builder>,
    private val surfaceControlTransactionSupplier: Supplier<SurfaceControl.Transaction>,
    snapshotList: List<Pair<Int, TaskSnapshot?>>,
    onIconClickListener: ((Int) -> Unit),
    onCloseContainerRequested: (() -> Unit),
    onCloseInstanceListener: ((Int) -> Unit),
    decorThemeUtilFactory: DecorThemeUtil.Factory,
) :
    ManageWindowsViewContainer(
        context,
        decorThemeUtilFactory.create(context).getColorScheme(callerTaskInfo).background.toArgb(),
    ) {
    @VisibleForTesting var menuViewContainer: AdditionalViewContainer? = null

    init {
        createMenu(
            snapshotList,
            onIconClickListener,
            onCloseContainerRequested,
            onCloseInstanceListener,
            updateMenuOnInstanceClose = true,
        )
        menuView.scrollableMenuView.pivotX = 0f
        menuView.scrollableMenuView.pivotY = 0f
        animateOpen()
    }

    override fun updateContainerSize() {
        val container = menuViewContainer ?: return
        val marginTop =
            context.resources.getDimensionPixelSize(
                R.dimen.desktop_mode_manage_windows_menu_margin_top
            )
        val marginStart =
            context.resources.getDimensionPixelSize(
                R.dimen.desktop_mode_manage_windows_menu_margin_start
            )
        val menuPosition =
            if (context.resources.configuration.layoutDirection == LayoutDirection.RTL)
                Point(
                    captionX + captionWidth - menuView.menuWidth - marginStart,
                    captionY + marginTop,
                )
            else Point(captionX + marginStart, captionY + marginTop)

        val t = surfaceControlTransactionSupplier.get()
        container.setPositionAndSize(
            t,
            menuPosition.x.toFloat(),
            menuPosition.y.toFloat(),
            menuView.menuWidth,
            menuView.scrollableMenuHeight,
        )
        t.apply()
    }

    override fun addToContainer(menuView: ManageWindowsView) {
        val marginTop =
            context.resources.getDimensionPixelSize(
                R.dimen.desktop_mode_manage_windows_menu_margin_top
            )
        val marginStart =
            context.resources.getDimensionPixelSize(
                R.dimen.desktop_mode_manage_windows_menu_margin_start
            )
        val menuPosition =
            if (context.resources.configuration.layoutDirection == LayoutDirection.RTL)
                Point(
                    captionX + captionWidth - menuView.menuWidth - marginStart,
                    captionY + marginTop,
                )
            else Point(captionX + marginStart, captionY + marginTop)
        val flags =
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        val desktopRepository = desktopUserRepositories.getProfile(callerTaskInfo.userId)
        menuViewContainer =
            if (desktopRepository.isTaskInFullImmersiveState(callerTaskInfo.taskId)) {
                // Use system view container so that forcibly shown system bars take effect in
                // immersive.
                createAsSystemViewContainer(menuPosition, flags)
            } else {
                createAsViewHostContainer(menuPosition, flags)
            }
    }

    private fun createAsSystemViewContainer(position: Point, flags: Int): AdditionalViewContainer {
        return AdditionalSystemViewContainer(
            windowManagerWrapper =
                WindowManagerWrapper(context.getSystemService(WindowManager::class.java)),
            taskId = callerTaskInfo.taskId,
            x = position.x,
            y = position.y,
            width = menuView.menuWidth,
            height = menuView.scrollableMenuHeight,
            flags = flags,
            forciblyShownTypes = systemBars(),
            view = menuView.scrollableMenuView,
        )
    }

    private fun createAsViewHostContainer(position: Point, flags: Int): AdditionalViewContainer {
        val builder = surfaceControlBuilderSupplier.get()
        rootTdaOrganizer.attachToDisplayArea(callerTaskInfo.displayId, builder)
        val leash = builder.setName("Manage Windows Menu").setContainerLayer().build()
        return AdditionalViewHostViewContainer.create(
            context,
            leash,
            TaskConstants.TASK_CHILD_LAYER_FLOATING_MENU,
            position.x,
            position.y,
            menuView.menuWidth,
            menuView.scrollableMenuHeight,
            flags,
            displayController.getDisplay(callerTaskInfo.displayId),
            menuView.scrollableMenuView,
            surfaceControlTransactionSupplier,
            "DesktopHeaderManageWindowsMenu",
        )
    }

    override fun removeFromContainer() {
        menuViewContainer?.releaseView()
    }
}
