/*
 * Copyright 2024 The Android Open Source Project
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

package com.android.wm.shell.compatui.letterbox

import android.graphics.Point
import android.graphics.Rect
import android.view.SurfaceControl
import android.view.SurfaceControl.Transaction
import android.window.WindowContainerToken
import com.android.internal.protolog.ProtoLog
import com.android.window.flags.Flags
import com.android.wm.shell.compatui.letterbox.LetterboxUtils.Maps.runOnItem
import com.android.wm.shell.compatui.letterbox.LetterboxUtils.Transactions.moveAndCrop
import com.android.wm.shell.dagger.WMSingleton
import com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_APP_COMPAT
import javax.inject.Inject

/** Component responsible for handling the lifecycle of a single letterbox surface. */
@WMSingleton
class SingleSurfaceLetterboxController
@Inject
constructor(private val letterboxBuilder: LetterboxSurfaceBuilder) : LetterboxController {

    companion object {
        @JvmStatic private val TAG = "SingleSurfaceLetterboxController"
    }

    // Key is taskId (Int) when appCompatRefactoringUseActivityLeashForLetterboxing is disabled,
    // and LetterboxKey when enabled.
    // TODO(b/443245627): Change the key of letterboxMap to LetterboxKey when cleaning up the flag.
    private val letterboxMap = mutableMapOf<Any, SurfaceControl>()

    /** Creates a Letterbox Surface for a given displayId/taskId if it doesn't exist. */
    override fun createLetterboxSurface(
        key: LetterboxKey,
        transaction: Transaction,
        parentLeash: SurfaceControl,
        token: WindowContainerToken?,
        taskLeash: SurfaceControl,
    ) {
        letterboxMap.runOnItem(
            key.toMapKey(),
            onMissed = { k, m ->
                m[k] =
                    letterboxBuilder.createSurface(
                        transaction,
                        parentLeash,
                        surfaceName = "ShellLetterboxSurface-$key",
                        callSite = "LetterboxController-createLetterboxSurface",
                    )
            },
        )
    }

    /** Invoked to destroy the surfaces for a letterbox session for given displayId/taskId. */
    override fun destroyLetterboxSurface(key: LetterboxKey, transaction: Transaction) {
        // When a Task vanishes or is destroyed the destroy request arrives with
        // activityToken = null. In this case, clean up all letterbox surfaces associated with the
        // taskId.
        if (
            Flags.appCompatRefactoringUseActivityLeashForLetterboxing() && key.activityToken == null
        ) {
            val toRemove =
                letterboxMap.filterKeys { k -> (k as? LetterboxKey)?.taskId == key.taskId }
            toRemove.forEach { (k, item) ->
                item.run { transaction.remove(this) }
                letterboxMap.remove(k)
            }
            return
        }
        val mapKey = key.toMapKey()
        letterboxMap.runOnItem(mapKey, onFound = { item -> item.run { transaction.remove(this) } })
        letterboxMap.remove(mapKey)
    }

    /** Invoked to show/hide the letterbox surfaces for given displayId/taskId. */
    override fun updateLetterboxSurfaceVisibility(
        key: LetterboxKey,
        transaction: Transaction,
        visible: Boolean,
    ) {
        letterboxMap.runOnItem(
            key.toMapKey(),
            onFound = { item -> item.run { transaction.setVisibility(this, visible) } },
        )
    }

    /** Updates the bounds for the letterbox surfaces for given displayId/taskId. */
    override fun updateLetterboxSurfaceBounds(
        key: LetterboxKey,
        transaction: Transaction,
        taskBounds: Rect,
        activityBounds: Rect,
        activityOffset: Point,
    ) {
        letterboxMap.runOnItem(
            key.toMapKey(),
            onFound = { item ->
                item.run {
                    transaction.moveAndCrop(
                        this,
                        taskBounds.offsetToActivityCoordinates(activityOffset),
                    )
                }
            },
        )
    }

    override fun dump() {
        ProtoLog.v(WM_SHELL_APP_COMPAT, "%s", letterboxMap.keys)
    }
}
