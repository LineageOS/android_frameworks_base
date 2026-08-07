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
import com.android.compose.animation.scene.TransitionKey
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
interface HeadlineViewModel {
    /** The different chips in the Headline */
    val chips: List<HeadlineChipItemViewModel>

    /** The different full-width briefs in the Headline */
    val briefs: List<HeadlineBriefItemViewModel>

    /** Whether a HUN associated to a Headline item is currently visible. */
    val hasVisibleHun: Boolean

    /** Format to use when displaying Headline. */
    val format: HeadlineFormat

    /** Camera protection bounds around the display cutout, or null if inactive. */
    val cameraProtectionBounds: android.graphics.Rect?

    /** Called when an active item is clicked, i.e. it was shown as the current item/scene/pill. */
    fun onItemClicked(item: HeadlineItemViewModel, expandable: Expandable?)

    /** Called when an active item is long clicked. */
    fun onItemLongClicked(item: HeadlineItemViewModel)

    /** Called when the overflow dot from the [HeadlineFormat.EXPANDED] is clicked. */
    fun onOverflowDotClicked()

    /**
     * Returns the [ImageView] associated with the [key] of a [HeadlineItemContent.ImageViewItem],
     * or null if none exists.
     */
    fun iconView(key: String): ImageView?

    var uiBounds: Rect

    companion object {
        /**
         * A special scene that indicates that Headline should be collapsed and should not show any
         * item.
         */
        val GoneScene: SceneKey = HeadlineItemKey.None.toSceneKey()

        /** Transition key for the default transition between two Headline scenes. */
        val DefaultTransition: TransitionKey = TransitionKey("Default")

        /**
         * Transition key for the special transition between Gone and an item scene (in either
         * direction) when the scene change is triggered by the item's HUN appearing or
         * disappearing.
         */
        val HunTransition: TransitionKey = TransitionKey("Hun")
    }

    interface Factory {
        fun create(): HeadlineViewModel
    }
}

sealed interface HeadlineItemContent {
    object Spacer : HeadlineItemContent

    sealed interface TextBasedContent : HeadlineItemContent {

        data class TextItem(val text: Text) : TextBasedContent

        data class CountdownItem(val secondsUntilStarted: Long) : TextBasedContent

        data class TimerItem(val timer: Content.Timer) : TextBasedContent

        data class ShortTimeDelta(
            @CurrentTimeMillisLong val time: Long,
            val timeSource: SystemClock,
        ) : TextBasedContent
    }

    sealed interface IconBasedContent : HeadlineItemContent {
        val iconBackgroundModel: HeadlineIconBackgroundModel

        data class IconItem(
            val icon: Icon,
            override val iconBackgroundModel: HeadlineIconBackgroundModel =
                HeadlineIconBackgroundModel.Default,
        ) : IconBasedContent

        public data class ClippedIconItem(
            val icon: Icon,
            override val iconBackgroundModel: HeadlineIconBackgroundModel =
                HeadlineIconBackgroundModel.Default,
        ) : IconBasedContent

        data class DrawableItem(
            val drawable: Drawable,
            val contentDescription: ContentDescription,
            override val iconBackgroundModel: HeadlineIconBackgroundModel =
                HeadlineIconBackgroundModel.Default,
        ) : IconBasedContent

        data class ImageViewItem(
            val iconKey: String,
            val contentDescription: ContentDescription,
            override val iconBackgroundModel: HeadlineIconBackgroundModel =
                HeadlineIconBackgroundModel.Default,
        ) : IconBasedContent

        data class AnimatedIconItem(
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
    val cujTag: String
        get() = key.toString()

    /** Convert this [HeadlineItemKey] into the associated [SceneKey]. */
    fun toSceneKey(): SceneKey = toSceneKey(key.toString())

    fun toSceneKey(debugName: String): SceneKey {
        return SceneKey(debugName, identity = this)
    }

    /** A key associated to a [HeadlineItemViewModel]. */
    data class HeadlineChipItemKey(
        override val key: Any,
        override val cujTag: String = key.toString(),
    ) : HeadlineItemKey {
        override fun toString(): String {
            return "HeadlineChipItemKey(key=$key)"
        }
    }

    data class HeadlineBriefItemKey(override val key: Any, override val cujTag: String = "brief") :
        HeadlineItemKey {
        override fun toString(): String {
            return "HeadlineBriefItemKey(key=$key)"
        }
    }

    /**
     * A special key that can be used to indicate that there is no item selected and the Headline
     * should be collapsed.
     */
    object None : HeadlineItemKey {
        override val cujTag: String = "none"
        override val key: Any =
            object : Any() {
                override fun toString(): String {
                    return "HeadlineItemKey.None"
                }
            }
    }
}

/** Convert this [SceneKey] into the associated [HeadlineItemKey]. */
fun SceneKey.toHeadlineItemKey(): HeadlineItemKey {
    return (identity as? HeadlineItemKey)
        ?: error("$this was not created using HeadlineItemKey.toScene()")
}
