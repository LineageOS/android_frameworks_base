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

package com.android.testing.wm.util

import android.app.ActivityManager
import android.graphics.Rect
import android.os.IBinder
import android.view.Display.INVALID_DISPLAY
import android.view.Surface
import android.view.SurfaceControl
import android.view.WindowManager
import android.window.ActivityTransitionInfo
import android.window.TopActivityCompatInfo
import android.window.TransitionInfo
import android.window.WindowContainerToken
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock

/** Utility for creating/editing synthetic [TransitionInfo.Change] for tests. */
class ChangeBuilder
private constructor(
    taskInfo: ActivityManager.RunningTaskInfo? = null,
    token: WindowContainerToken? =
        if (com.android.window.flags.Flags.transitMixpatcherBase()) {
            WindowContainerToken.createProxy("Change")
        } else null,
    leash: SurfaceControl = createMockSurface(),
    @WindowManager.TransitionType mode: Int,
) {
    private val change =
        TransitionInfo.Change(token, leash).apply {
            this.mode = mode
            if (taskInfo != null) {
                this.taskInfo = taskInfo
            }
        }

    fun setFlags(@TransitionInfo.ChangeFlags flags: Int): ChangeBuilder {
        change.flags = flags
        return this
    }

    fun setRotate(anim: Int): ChangeBuilder {
        return setRotate(Surface.ROTATION_90, anim)
    }

    fun setRotate(): ChangeBuilder {
        return setRotate(WindowManager.LayoutParams.ROTATION_ANIMATION_UNSPECIFIED)
    }

    fun setRotate(@Surface.Rotation target: Int, anim: Int): ChangeBuilder {
        change.setRotation(Surface.ROTATION_0, target)
        change.rotationAnimation = anim
        return this
    }

    fun setActivityTransitionInfo(activityTransitionInfo: ActivityTransitionInfo?): ChangeBuilder {
        change.activityTransitionInfo = activityTransitionInfo
        return this
    }

    fun setTopActivityCompatInfo(topActivityCompatInfo: TopActivityCompatInfo?): ChangeBuilder {
        change.topActivityCompatInfo = topActivityCompatInfo
        return this
    }

    fun setTaskFragmentToken(taskFragmentToken: IBinder?): ChangeBuilder {
        change.taskFragmentToken = taskFragmentToken
        return this
    }

    fun setParent(parent: WindowContainerToken?): ChangeBuilder {
        change.parent = parent
        return this
    }

    fun setDisplayId(id: Int): ChangeBuilder {
        change.setDisplayId(id, id)
        return this
    }

    fun moveToDisplay(startId: Int, endId: Int): ChangeBuilder {
        change.setDisplayId(startId, endId)
        return this
    }

    fun setBounds(startBounds: Rect, endBounds: Rect = startBounds): ChangeBuilder {
        change.setStartAbsBounds(startBounds)
        change.setEndAbsBounds(endBounds)
        return this
    }

    fun setSnapshot(snapshot: SurfaceControl?, luma: Float): ChangeBuilder {
        change.setSnapshot(snapshot, luma)
        return this
    }

    /** @return the constructed [TransitionInfo.Change]. */
    fun build(): TransitionInfo.Change {
        if (change.startDisplayId == INVALID_DISPLAY) {
            change.setDisplayId(DEFAULT_DISPLAY_ID, DEFAULT_DISPLAY_ID)
        }
        return change
    }

    companion object {
        const val DEFAULT_DISPLAY_ID = 0

        private fun createMockSurface(valid: Boolean = true) =
            mock<SurfaceControl> {
                on { isValid } doReturn valid
                on { toString() } doReturn "TestSurface"
            }

        @JvmStatic
        fun forContainer(container: WindowContainerToken, @WindowManager.TransitionType mode: Int) =
            ChangeBuilder(token = container, mode = mode)

        @JvmStatic
        @JvmOverloads
        fun forTask(
            taskInfo: ActivityManager.RunningTaskInfo,
            @WindowManager.TransitionType mode: Int,
            leash: SurfaceControl = createMockSurface(),
        ) = ChangeBuilder(token = taskInfo.token, leash = leash, mode = mode, taskInfo = taskInfo)

        @JvmStatic fun withMode(@WindowManager.TransitionType mode: Int) = ChangeBuilder(mode = mode)

        @JvmStatic
        fun withLeash(@WindowManager.TransitionType mode: Int, leash: SurfaceControl) =
            ChangeBuilder(leash = leash, mode = mode)
    }
}
