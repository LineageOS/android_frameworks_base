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

package com.android.systemui.screencapture.record.camera.domain.model

import com.android.systemui.common.shared.model.Icon
import com.android.systemui.common.shared.model.Text
import com.android.systemui.res.R

/** Models a tooltip for the camera. */
sealed interface CameraTooltip {
    val icon: Icon?
    val title: Text?
    val message: Text?

    val logName: String

    data object Invisible : CameraTooltip {
        override val icon: Icon? = null
        override val title: Text? = null
        override val message: Text? = null
        override val logName: String = "invisible"
    }

    sealed interface Visible : CameraTooltip {
        override val icon: Icon
        override val title: Text
        override val message: Text
    }

    data object Adjust : Visible {
        override val icon: Icon = Icon.Resource(R.drawable.ic_pinch, null)
        override val title: Text = Text.Resource(R.string.screen_record_tooltip_adjust_title)
        override val message: Text = Text.Resource(R.string.screen_record_tooltip_adjust_message)
        override val logName: String = "adjust"
    }

    data object ChangeShape : Visible {
        override val icon: Icon = Icon.Resource(R.drawable.ic_touch, null)
        override val title: Text = Text.Resource(R.string.screen_record_tooltip_change_shape_title)
        override val message: Text =
            Text.Resource(R.string.screen_record_tooltip_change_shape_message)
        override val logName: String = "change-shape"
    }
}
