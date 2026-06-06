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

package com.android.wm.shell.splitscreen

import android.content.Context
import com.android.launcher3.icons.IconProvider
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.bubbles.BubbleController
import com.android.wm.shell.common.SyncTransactionQueue
import com.android.wm.shell.windowdecor.WindowDecorViewModel
import java.util.Optional

/**
 * Responsible for creating [StageTaskListener]s and maintaining their ordering on screen.
 *
 * This class must be notified whenever stages positions change via swapping or starting/ending tasks.
 */
class StageOrderOperator(
    context: Context,
    taskOrganizer: ShellTaskOrganizer,
    displayId: Int,
    stageCallbacks: StageTaskListener.StageListenerCallbacks,
    syncQueue: SyncTransactionQueue,
    iconProvider: IconProvider,
    windowDecorViewModel: Optional<WindowDecorViewModel>,
    bubbleController: Optional<BubbleController>,
) {

    private val MAX_STAGES = 3

    val allStages = mutableListOf<StageTaskListener>()

    init {
        for (i in 0 until MAX_STAGES) {
            allStages.add(
                StageTaskListener(
                    context,
                    taskOrganizer,
                    displayId,
                    stageCallbacks,
                    syncQueue,
                    iconProvider,
                    windowDecorViewModel,
                    // This somewhat acts as a replacement to stageTypes in the intermediary, so
                    // we want to start it after the @StageType constant values just to be safe
                    // and avoid potentially subtle bugs.
                    i + 2,
                    bubbleController,
                )
            )
        }
    }
}
