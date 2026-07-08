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

package com.android.wm.shell.windowdecor

import com.android.wm.shell.shared.annotations.ExternalThread
import com.android.wm.shell.shared.annotations.ShellMainThreadImmediate
import com.android.wm.shell.windowdecor.caption.apphandle.AppHandleNotifier
import com.android.wm.shell.windowdecor.caption.apphandle.AppHandlePositionCallback
import java.util.concurrent.Executor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * An implementation of {@link WindowDecorations} that relays events to {@link
 * DesktopModeWindowDecorViewModel}.
 */
@ExternalThread
class WindowDecorationsImpl(
    private val viewModel: DesktopModeWindowDecorViewModel,
    private val appHandleNotifier: AppHandleNotifier,
    @ShellMainThreadImmediate private val mainScopeImmediate: CoroutineScope,
) : WindowDecorations {
    override fun onStatusBarHoverChanged(displayId: Int, hovered: Boolean, x: Float, y: Float) {
        mainScopeImmediate.launch { viewModel.onStatusBarHoverChanged(displayId, hovered, x, y) }
    }

    override fun addAppHandlePositionListener(
        sysuiExecutor: Executor,
        listener: AppHandlePositionCallback,
    ) {
        mainScopeImmediate.launch { appHandleNotifier.addListener(sysuiExecutor, listener) }
    }

    override fun removeAppHandlePositionListener(listener: AppHandlePositionCallback) {
        mainScopeImmediate.launch { appHandleNotifier.removeListener(listener) }
    }
}
