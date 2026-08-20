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
package com.android.wm.shell.windowdecor.caption.pinnedheader

import android.app.ActivityManager.RunningTaskInfo
import android.content.Context
import android.graphics.Rect
import android.os.Binder
import android.os.Trace
import android.view.Display
import android.view.LayoutInflater
import android.view.SurfaceControl
import android.view.View
import android.window.WindowContainerTransaction
import com.android.app.tracing.traceSection
import com.android.wm.shell.R
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.shared.annotations.ShellBackgroundThread
import com.android.wm.shell.shared.annotations.ShellMainThread
import com.android.wm.shell.shared.annotations.ShellMainThreadImmediate
import com.android.wm.shell.windowdecor.WindowDecorLinearLayout
import com.android.wm.shell.windowdecor.WindowDecoration2
import com.android.wm.shell.windowdecor.WindowDecorationActions
import com.android.wm.shell.windowdecor.caption.CaptionController
import com.android.wm.shell.windowdecor.caption.OccludingElement
import com.android.wm.shell.windowdecor.caption.WindowDecorationViewHolder
import com.android.wm.shell.windowdecor.common.DecorThemeUtil
import com.android.wm.shell.windowdecor.common.WindowDecorTaskResourceLoader
import com.android.wm.shell.windowdecor.common.viewhost.WindowDecorViewHost
import com.android.wm.shell.windowdecor.common.viewhost.WindowDecorViewHostSupplier
import kotlinx.coroutines.CoroutineScope

/**
 * Controller for the Pinned Caption, used for exclusive floating windows, interactive PiP, or
 * whatever this feature ends up being called. Names are TBD and this comment will get updated.
 */
class AppPinnedController(
    taskInfo: RunningTaskInfo,
    windowDecorViewHostSupplier: WindowDecorViewHostSupplier<WindowDecorViewHost>,
    private val decorWindowContext: Context,
    private val displayController: DisplayController,
    private val onTouchListener: View.OnTouchListener,
    private val onGenericMotionEventListener: View.OnGenericMotionListener,
    private val gestureInterceptor: WindowDecorLinearLayout.GestureInterceptor,
    private val windowDecorationActions: WindowDecorationActions,
    private val taskResourceLoader: WindowDecorTaskResourceLoader,
    taskOrganizer: ShellTaskOrganizer,
    @ShellMainThread mainScope: CoroutineScope,
    @ShellMainThreadImmediate mainScopeImmediate: CoroutineScope,
    @ShellBackgroundThread bgScope: CoroutineScope,
    private val decorThemeUtilFactory: DecorThemeUtil.Factory,
) :
    CaptionController<WindowDecorLinearLayout>(
        taskInfo,
        windowDecorViewHostSupplier,
        taskOrganizer,
        bgScope,
        mainScope,
        mainScopeImmediate,
    ) {

    private lateinit var viewHolder: AppPinnedViewHolder

    override fun createCaptionView(): WindowDecorationViewHolder<*> {
        val rootView =
            LayoutInflater.from(decorWindowContext).inflate(R.layout.desktop_mode_app_pinned, null)
        return AppPinnedViewHolder(
                rootView = rootView,
                windowDecorationActions = windowDecorationActions,
                gestureInterceptor = gestureInterceptor,
                onTouchListener = onTouchListener,
                onGenericMotionEventListener = onGenericMotionEventListener,
                decorThemeUtilFactory = decorThemeUtilFactory,
            )
            .also {
                viewHolder = it
                taskResourceLoader.getNameAndHeaderIcon(taskInfo) { name, _ ->
                    viewHolder.setAppName(name)
                    setCaptionAppName(name)
                }
            }
    }

    override val captionType = CaptionType.APP_PINNED

    override fun relayout(
        params: WindowDecoration2.RelayoutParams,
        parentContainer: SurfaceControl,
        display: Display,
        decorWindowContext: Context,
        startT: SurfaceControl.Transaction,
        finishT: SurfaceControl.Transaction,
        insetsOwner: Binder,
    ): CaptionRelayoutResult =
        traceSection(
            traceTag = Trace.TRACE_TAG_WINDOW_MANAGER,
            name = "AppPinnedController#relayout",
        ) {
            val relayoutParams =
                super.relayout(
                    params = params,
                    parentContainer = parentContainer,
                    display = display,
                    decorWindowContext = decorWindowContext,
                    startT = startT,
                    finishT = finishT,
                    insetsOwner = insetsOwner,
                )

            updateViewHolder(useFocusedStyle = params.hasGlobalFocus)
            viewHolder.setTaskFocusState(params.hasGlobalFocus)
            return relayoutParams
        }

    override fun shouldExcludeCaptionFromTaskSnapshot(): Boolean = true

    override fun updateViewHolder(
        captionLayoutResult: CaptionRelayoutResult?,
        useFocusedStyle: Boolean,
        animatingTaskResizeOrReposition: Boolean,
    ) =
        traceSection("AppPinnedController#updateViewHolder") {
            viewHolder.bindData(AppPinnedViewHolder.AppPinnedData(taskInfo, useFocusedStyle))
        }

    override val occludingElements: List<OccludingElement> =
        arrayListOf(
            OccludingElement(
                size =
                    decorWindowContext.resources.getDimensionPixelSize(
                        R.dimen.desktop_mode_pinned_header_margin_start
                    ),
                alignment = OccludingElement.Alignment.START,
            ),
            OccludingElement(
                size =
                    decorWindowContext.resources.getDimensionPixelSize(
                        R.dimen.desktop_mode_pinned_header_margin_end
                    ),
                alignment = OccludingElement.Alignment.END,
            ),
        )

    override fun getCaptionHeight(): Int =
        decorWindowContext.resources.getDimensionPixelSize(
            R.dimen.desktop_mode_pinned_header_height
        ) + getCaptionTopPadding()

    override fun getCaptionWidth(): Int =
        taskInfo.getConfiguration().windowConfiguration.bounds.width()

    override fun calculateValidDragArea(displayId: Int): Rect? {
        val taskBounds = taskInfo.configuration.windowConfiguration.bounds
        val displayLayout = displayController.getDisplayLayout(displayId) ?: return Rect()
        val stableBounds = Rect().also { displayLayout.getStableBounds(it) }

        return Rect(
            0,
            stableBounds.top,
            stableBounds.right - taskBounds.width(),
            stableBounds.bottom - taskBounds.height(),
        )
    }
}
