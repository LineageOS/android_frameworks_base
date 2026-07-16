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

package com.android.systemui.headline.ui.viewmodel

import android.annotation.CurrentTimeMillisLong
import android.annotation.DrawableRes
import android.annotation.RawRes
import android.graphics.drawable.Drawable
import android.widget.ImageView
import androidx.compose.ui.geometry.Rect
import com.android.compose.animation.scene.SceneKey
import com.android.systemui.animation.Expandable
import com.android.systemui.common.shared.model.ContentDescription
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.common.shared.model.Text
import com.android.systemui.headline.ui.model.HeadlineFormat
import com.android.systemui.headline.ui.model.HeadlineIconBackgroundModel
import com.android.systemui.headline.ui.viewmodel.HeadlineItemViewModel.HeadlineBriefItemViewModel
import com.android.systemui.headline.ui.viewmodel.HeadlineItemViewModel.HeadlineChipItemViewModel
import com.android.systemui.statusbar.chips.ui.model.OngoingActivityChipModel.Content
import com.android.systemui.util.time.SystemClock

/** ViewModel for the Headline. */
public interface HeadlineViewModel {
    /** The different chips in the Headline */
    public val chips: List<HeadlineChipItemViewModel>

    /** The different full-width briefs in the Headline */
    public val briefs: List<HeadlineBriefItemViewModel>

    /** Format to use when displaying Headline. */
    public val format: HeadlineFormat

    /** Called when an active item is clicked, i.e. it was shown as the current item/scene/pill. */
    public fun onItemClicked(item: HeadlineItemViewModel, expandable: Expandable)

    /** Called when an active item is long clicked. */
    public fun onItemLongClicked(item: HeadlineItemViewModel)

    /**
     * Returns the [ImageView] associated with the [key] of a [HeadlineItemContent.ImageViewItem],
     * or null if none exists.
     */
    public fun iconView(key: String): ImageView?

    public var uiBounds: Rect

    public companion object {
        /**
         * A special scene that indicates that Headline should be collapsed and should not show any
         * item.
         */
        public val GoneScene: SceneKey = HeadlineItemKey.None.toSceneKey()
    }

    interface Factory {
        fun create(): HeadlineViewModel
    }
}

public sealed interface HeadlineItemContent {

    sealed interface TextBasedContent : HeadlineItemContent {

        public data class TextItem(val text: Text) : TextBasedContent

        public data class TimerItem(val timer: Content.Timer) : TextBasedContent

        public data class ShortTimeDelta(
            @CurrentTimeMillisLong val time: Long,
            val timeSource: SystemClock,
        ) : TextBasedContent
    }

    sealed interface IconBasedContent : HeadlineItemContent {
        val iconBackgroundModel: HeadlineIconBackgroundModel

        public data class IconItem(
            val icon: Icon,
            override val iconBackgroundModel: HeadlineIconBackgroundModel =
                HeadlineIconBackgroundModel.Default,
        ) : IconBasedContent

        public data class ClippedIconItem(
            val icon: Icon,
            override val iconBackgroundModel: HeadlineIconBackgroundModel =
                HeadlineIconBackgroundModel.Default,
        ) : IconBasedContent

        public data class DrawableItem(
            val drawable: Drawable,
            val contentDescription: ContentDescription,
            override val iconBackgroundModel: HeadlineIconBackgroundModel =
                HeadlineIconBackgroundModel.Default,
        ) : IconBasedContent

        public data class ImageViewItem(
            val iconKey: String,
            val contentDescription: ContentDescription,
            override val iconBackgroundModel: HeadlineIconBackgroundModel =
                HeadlineIconBackgroundModel.Default,
        ) : IconBasedContent

        public data class AnimatedIconItem(
            @RawRes val playingRes: Int,
            @RawRes val inRes: Int,
            @RawRes val outRes: Int,
            @DrawableRes val idleRes: Int,
            val isPlaying: Boolean,
            override val iconBackgroundModel: HeadlineIconBackgroundModel =
                HeadlineIconBackgroundModel.Default,
        ) : IconBasedContent
    }
}

sealed interface HeadlineItemKey {
    val key: Any

    /** Convert this [HeadlineItemKey] into the associated [SceneKey]. */
    fun toSceneKey(): SceneKey = toSceneKey(key.toString())

    fun toSceneKey(debugName: String): SceneKey {
        return SceneKey(debugName, identity = this)
    }

    /** A key associated to a [HeadlineItemViewModel]. */
    @JvmInline
    value class HeadlineChipItemKey(override val key: Any) : HeadlineItemKey {
        override fun toString(): String {
            return "HeadlineChipItemKey(key=$key)"
        }
    }

    @JvmInline
    value class HeadlineBriefItemKey(override val key: Any) : HeadlineItemKey {
        override fun toString(): String {
            return "HeadlineBriefItemKey(key=$key)"
        }
    }

    /**
     * A special key that can be used to indicate that there is no item selected and the Headline
     * should be collapsed.
     */
    object None : HeadlineItemKey {
        override val key: Any =
            object : Any() {
                override fun toString(): String {
                    return "HeadlineItemKey.None"
                }
            }
    }
}

/** Convert this [SceneKey] into the associated [HeadlineItemKey]. */
public fun SceneKey.toHeadlineItemKey(): HeadlineItemKey {
    return (identity as? HeadlineItemKey)
        ?: error("$this was not created using HeadlineItemKey.toScene()")
}
