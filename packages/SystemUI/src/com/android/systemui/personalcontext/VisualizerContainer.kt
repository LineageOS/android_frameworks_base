/*
 * Copyright 2026 The Android Open Source Project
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

package com.android.systemui.personalcontext

import android.view.View
import android.view.ViewGroup

/**
 * Interface implemented by host-side wrapper containers ([EmbeddedScrollLayout],
 * [EmbeddedHorizontalScrollView]) that hold inflated visualizer [android.widget.RemoteViews].
 */
interface VisualizerContainer : ClientInfoListener {
    /** The root container [ViewGroup] hosting the inflated content. */
    val containerView: ViewGroup
        get() = this as ViewGroup

    /** The currently inflated RemoteViews root [View] inside this container. */
    val contentView: View?
        get() = containerView.getChildAt(0)

    /** Whether this container provides horizontal scrolling. */
    val scrollsHorizontally: Boolean
}
