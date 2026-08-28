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

package com.android.systemui.screencapture.record.smallscreen.ui.viewmodel

import android.graphics.Region
import android.view.ViewTreeObserver
import android.view.ViewTreeObserver.InternalInsetsInfo
import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.util.time.SystemClock
import com.android.systemui.util.view.listenToComputeInternalInsets
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

enum class TouchableBounds {
    Toolbar,
    Dim,
    Palette,
    Settings,
    Camera,
}

/**
 * Sample duration for the [android.view.ViewTreeObserver.OnComputeInternalInsetsListener] region
 * changes. Updating it every time causes an underlying binder to overflow the cache and cause a
 * crash.
 */
private val fillDelay = 200.milliseconds

class TouchableBoundsViewModel
@AssistedInject
constructor(
    @Assisted private val viewTreeObserver: ViewTreeObserver?,
    private val clock: SystemClock,
) : HydratedActivatable() {

    private val bounds = mutableMapOf<TouchableBounds, Region>()
    private val lastJoinedBounds by lazy { Region.obtain() }

    private var lastFillTimestamp: Long = 0

    override suspend fun onActivated(): Unit = coroutineScope {
        launch {
            viewTreeObserver?.listenToComputeInternalInsets {
                setTouchableInsets(InternalInsetsInfo.TOUCHABLE_INSETS_REGION)

                val timestamp = clock.elapsedRealtime()
                if (timestamp - lastFillTimestamp > fillDelay.inWholeMilliseconds) {
                    bounds.values.forEach { touchableRegion.op(it, Region.Op.UNION) }
                    lastJoinedBounds.set(touchableRegion)
                    lastFillTimestamp = timestamp
                } else {
                    touchableRegion.set(lastJoinedBounds)
                }
            }
        }
    }

    fun getBoundsRegion(touchableBounds: TouchableBounds): Region {
        return bounds.getOrPut(touchableBounds) { Region.obtain() }
    }

    @AssistedFactory
    interface Factory {
        fun create(viewTreeObserver: ViewTreeObserver?): TouchableBoundsViewModel
    }
}

fun TouchableBoundsViewModel.setEmpty(touchableBounds: TouchableBounds) {
    getBoundsRegion(touchableBounds).setEmpty()
}
