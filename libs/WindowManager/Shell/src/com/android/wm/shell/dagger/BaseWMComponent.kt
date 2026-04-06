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

package com.android.wm.shell.dagger

import android.os.HandlerThread
import com.android.wm.shell.appzoomout.AppZoomOut
import com.android.wm.shell.back.BackAnimation
import com.android.wm.shell.bubbles.Bubbles
import com.android.wm.shell.desktopmode.api.DesktopMode
import com.android.wm.shell.displayareahelper.DisplayAreaHelper
import com.android.wm.shell.keyguard.KeyguardTransitions
import com.android.wm.shell.onehanded.OneHanded
import com.android.wm.shell.pip.Pip
import com.android.wm.shell.recents.RecentTasks
import com.android.wm.shell.scrolltotop.ScrollToTop
import com.android.wm.shell.shared.ShellTransitions
import com.android.wm.shell.shared.annotations.ShellMainThread
import com.android.wm.shell.splitscreen.SplitScreen
import com.android.wm.shell.startingsurface.StartingSurface
import com.android.wm.shell.sysui.ShellInterface
import com.android.wm.shell.taskview.TaskViewFactory
import com.android.wm.shell.windowdecor.WindowDecorations
import com.android.wm.shell.windowdecor.caption.apphandle.AppHandles
import dagger.BindsInstance
import java.util.Optional

/**
 * A shared interface that can be extended by WM Components of all form factors, e.g. wear, tv
 *
 * Provision and field injector methods that are form-factor-specific must be declared in the
 * specific subcomponent interface.
 */
interface BaseWMComponent {

    interface Builder {
        @BindsInstance fun setShellMainThread(@ShellMainThread t: HandlerThread?): Builder

        fun build(): BaseWMComponent
    }

    /** Initializes all the WMShell components before starting any of the SystemUI components. */
    fun init() {
        getShell().onInit()
    }

    // Interfaces provided to SysUI
    fun getShell(): ShellInterface

    fun getTaskViewFactory(): Optional<TaskViewFactory>

    fun getShellTransitions(): ShellTransitions

    fun getKeyguardTransitions(): KeyguardTransitions

    fun getStartingSurface(): Optional<StartingSurface>

    fun getDisplayAreaHelper(): Optional<DisplayAreaHelper>

    fun getRecentTasks(): Optional<RecentTasks>

    fun getBackAnimation(): Optional<BackAnimation>

    fun getOneHanded(): Optional<OneHanded>

    fun getPip(): Optional<Pip>

    fun getSplitScreen(): Optional<SplitScreen>

    fun getBubbles(): Optional<Bubbles>

    /** Optional [DesktopMode] component for interacting with desktop mode. */
    fun getDesktopMode(): Optional<DesktopMode>

    fun getAppZoomOut(): Optional<AppZoomOut>

    fun getAppHandles(): Optional<AppHandles>

    fun getScrollToTop(): Optional<ScrollToTop>

    /** Optional [WindowDecorations] component to notify status bar hover to headers */
    fun getWindowDecorations(): Optional<WindowDecorations>
}
