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

package com.android.systemui.animation

import android.view.ViewGroup
import android.view.ViewGroupOverlay

/**
 * A transition controller capable of moving its animation source to a [ViewGroupOverlay] and back.
 */
interface WindowSyncTransitionController {
    /**
     * Move the drawing of the source in the overlay of [viewGroup].
     *
     * Once this method is called, and until [stopDrawingInOverlay] is called, the source controlled
     * by this Controller should be drawn in the overlay of [viewGroup] so that it is drawn above
     * all other elements in the same view root.
     */
    fun startDrawingInOverlayOf(viewGroup: ViewGroup)

    /**
     * Move the drawing of the source back in its original location.
     *
     * @see startDrawingInOverlayOf
     */
    fun stopDrawingInOverlay()
}
