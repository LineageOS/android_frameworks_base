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

package com.android.systemui.window.layout

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Rect
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import androidx.window.layout.WindowLayoutInfo
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull

class FakeWindowInfoTracker : WindowInfoTracker {

    private val layoutInfoByContext = mutableMapOf<Context, MutableStateFlow<WindowLayoutInfo?>>()

    fun setWindowLayoutInfo(context: Context, windowLayoutInfo: WindowLayoutInfo) {
        val stateFlow = layoutInfoByContext.getOrPut(context) { MutableStateFlow(null) }
        stateFlow.value = windowLayoutInfo
    }

    override fun windowLayoutInfo(context: Context): Flow<WindowLayoutInfo> {
        return layoutInfoByContext.getOrPut(context) { MutableStateFlow(null) }.filterNotNull()
    }

    override fun windowLayoutInfo(activity: Activity): Flow<WindowLayoutInfo> {
        return windowLayoutInfo(activity as Context)
    }

    companion object {
        @SuppressLint("RestrictedApi")
        fun createWindowLayoutInfo(
            state: FoldingFeature.State = FoldingFeature.State.FLAT,
            orientation: FoldingFeature.Orientation = FoldingFeature.Orientation.VERTICAL,
            isSeparating: Boolean = false,
            occlusionType: FoldingFeature.OcclusionType = FoldingFeature.OcclusionType.NONE,
        ): WindowLayoutInfo {
            return WindowLayoutInfo(
                listOf(
                    object : FoldingFeature {
                        override val bounds: Rect = Rect(0, 0, 100, 100)
                        override val isSeparating: Boolean = isSeparating
                        override val occlusionType: FoldingFeature.OcclusionType = occlusionType
                        override val orientation: FoldingFeature.Orientation = orientation
                        override val state: FoldingFeature.State = state
                    }
                )
            )
        }
    }
}
