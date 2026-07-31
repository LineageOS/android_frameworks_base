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

import android.widget.ImageView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.core.graphics.toColorInt
import com.android.compose.animation.scene.SceneKey
import com.android.systemui.animation.Expandable
import com.android.systemui.common.shared.model.ContentDescription
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.common.shared.model.Text
import com.android.systemui.headline.ui.model.HeadlineFormat
import com.android.systemui.headline.ui.model.HeadlineIconBackgroundModel
import com.android.systemui.headline.ui.preview.R
import com.android.systemui.headline.ui.viewmodel.HeadlineItemContent.IconBasedContent
import com.android.systemui.headline.ui.viewmodel.HeadlineItemViewModel.HeadlineBriefItemViewModel
import com.android.systemui.headline.ui.viewmodel.HeadlineItemViewModel.HeadlineChipItemViewModel

/** A fake implementation of [HeadlineViewModel]. */
class FakeHeadlineViewModel(
    override val chips: List<HeadlineChipItemViewModel> = fakeHeadlineItems(),
    override val briefs: List<HeadlineBriefItemViewModel> = emptyList(),
    override val hasVisibleHun: Boolean = false,
    private val onItemClicked: (HeadlineItemViewModel) -> Unit = {},
    private val onItemLongClicked: (HeadlineItemViewModel) -> Unit = {},
    private val iconViewStore: (key: String) -> ImageView? = { null },
    override val format: HeadlineFormat = HeadlineFormat.CAROUSEL,
    override val cameraProtectionBounds: android.graphics.Rect? = null,
) : HeadlineViewModel {
    override fun onItemClicked(item: HeadlineItemViewModel, expandable: Expandable?) {
        onItemClicked.invoke(item)
    }

    override fun onItemLongClicked(item: HeadlineItemViewModel) {
        onItemLongClicked.invoke(item)
    }

    override fun onOverflowDotClicked() {}

    override fun iconView(key: String): ImageView? = iconViewStore.invoke(key)

    override var uiBounds: Rect by mutableStateOf(Rect.Zero)

    fun getCarouselTargetScene(targetIndex: Int?): SceneKey {
        if (targetIndex == null) return HeadlineViewModel.GoneScene

        val allItems = briefs + chips
        return allItems.getOrNull(targetIndex)?.key?.toSceneKey() ?: HeadlineViewModel.GoneScene
    }
}

fun fakeHeadlineItems(): List<HeadlineChipItemViewModel> {
    return listOf(
        createHeadlineChipItem(
            "timer",
            R.drawable.timer,
            "4:42",
            HeadlineIconBackgroundModel.Custom("#1B5E20".toColorInt()),
        ),
        createHeadlineChipItem("spotify", R.drawable.music_note, "Espresso"),
        createHeadlineChipItem("car", R.drawable.directions_car, "3 min"),
        createHeadlineChipItem(
            "phone",
            R.drawable.phone,
            "incoming call",
            HeadlineIconBackgroundModel.Red,
        ),
    )
}

fun createHeadlineChipItem(
    key: Any = "spotify",
    icon: Int = R.drawable.music_note,
    text: String = "Espresso",
    colors: HeadlineIconBackgroundModel = HeadlineIconBackgroundModel.Default,
): HeadlineChipItemViewModel {
    return HeadlineChipItemViewModel(
        key = HeadlineItemKey.HeadlineChipItemKey(key),
        startContents =
            listOf(
                IconBasedContent.IconItem(
                    Icon.Resource(icon, ContentDescription.Loaded(null)),
                    colors,
                )
            ),
        endContents = listOf(HeadlineItemContent.TextBasedContent.TextItem(Text.Loaded(text))),
        expandable = Expandable.empty(),
    )
}

fun createHeadlineBriefItem(
    key: Any = "brief",
    icon: Int = com.android.systemui.res.R.drawable.ic_message,
    text: String = "We've been trying to reach you about your car's extended warranty",
): HeadlineBriefItemViewModel {
    return HeadlineBriefItemViewModel(
        key = HeadlineItemKey.HeadlineBriefItemKey(key),
        startContents =
            listOf(IconBasedContent.IconItem(Icon.Resource(icon, ContentDescription.Loaded(null)))),
        endContents = listOf(HeadlineItemContent.TextBasedContent.TextItem(Text.Loaded(text))),
        expandable = Expandable.empty(),
    )
}
