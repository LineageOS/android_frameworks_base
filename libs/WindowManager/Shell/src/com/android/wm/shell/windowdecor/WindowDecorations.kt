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
import com.android.wm.shell.windowdecor.caption.apphandle.AppHandlePositionCallback
import java.util.concurrent.Executor

/**
 * Interface used by SystemUI to monitor window decoration state, such as app handle positions.
 *
 * All methods must be called on the main thread.
 */
@ExternalThread
interface WindowDecorations {

    /** Adds a listener to be notified when the position of app handles changes. */
    fun addAppHandlePositionListener(sysuiExecutor: Executor, listener: AppHandlePositionCallback)

    /** Removes a previously registered app handle position listener. */
    fun removeAppHandlePositionListener(listener: AppHandlePositionCallback)
}
