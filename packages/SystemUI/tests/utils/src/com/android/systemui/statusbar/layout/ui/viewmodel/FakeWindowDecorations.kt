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

package com.android.systemui.statusbar.layout.ui.viewmodel

import com.android.wm.shell.windowdecor.WindowDecorations
import com.android.wm.shell.windowdecor.caption.apphandle.AppHandleIdentifier
import com.android.wm.shell.windowdecor.caption.apphandle.AppHandlePositionCallback
import java.util.concurrent.Executor

class FakeWindowDecorations : WindowDecorations {
    private var currentAppHandles: Map<Int, AppHandleIdentifier> = emptyMap()

    val listeners = mutableSetOf<AppHandlePositionCallback>()

    override fun addAppHandlePositionListener(
        sysuiExecutor: Executor,
        listener: AppHandlePositionCallback,
    ) {
        listeners.add(listener)
    }

    override fun removeAppHandlePositionListener(listener: AppHandlePositionCallback) {
        listeners.remove(listener)
    }

    override fun onStatusBarHoverChanged(displayId: Int, hovered: Boolean, x: Float, y: Float) {
        // No-op
    }

    fun setAppHandles(handles: Map<Int, AppHandleIdentifier>) {
        currentAppHandles = handles
        listeners.forEach { it.onAppHandlesUpdated(handles) }
    }
}
