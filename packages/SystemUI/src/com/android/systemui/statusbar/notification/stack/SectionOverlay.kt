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

package com.android.systemui.statusbar.notification.stack

import android.content.Context
import android.graphics.Shader
import android.graphics.drawable.Drawable
import com.android.systemui.Dumpable
import com.android.systemui.notifications.stack.shared.PriorityBucket

/** Interface for controlling a section overlay. */
interface SectionOverlay : Dumpable {
    /** The bucket corresponding to the section this overlay is for. */
    @PriorityBucket val bucket: Int

    /** The drawable to be rendered. */
    val drawable: Drawable

    /**
     * Composes a secondary [Shader] (e.g. [android.graphics.LinearGradient]) over the overlay using
     * [android.graphics.PorterDuff.Mode.DST_IN]. Pass null to clear the composite shader.
     */
    fun setCompositeShader(shader: Shader?)

    /**
     * Whether the overlay is currently showing (entering, active, or exiting). False only when
     * fully hidden.
     */
    val isShowing: Boolean

    /**
     * Request the overlay to be shown.
     *
     * @param animated If true, plays the entry transition. If false, shows immediately.
     */
    fun show(animated: Boolean = true)

    /**
     * Request the overlay to be hidden.
     *
     * @param animated If true, plays the exit transition. If false, hides immediately.
     */
    fun hide(animated: Boolean = true)
}

/** Provider for [SectionOverlay]. */
interface SectionOverlayProvider {
    /** Returns a [SectionOverlay] instance, or null if not supported. */
    fun get(context: Context): SectionOverlay?
}
