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
import com.android.compose.animation.scene.HoistedSceneTransitionLayoutState
import com.android.compose.animation.scene.SceneKey
import com.android.systemui.common.shared.model.ContentDescription
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.common.shared.model.Text
import com.android.systemui.headline.ui.preview.R
import com.android.systemui.headline.ui.viewmodel.HeadlineItemViewModel.HeadlineBriefItemViewModel
import com.android.systemui.headline.ui.viewmodel.HeadlineItemViewModel.HeadlineChipItemViewModel

/** A fake implementation of [HeadlineViewModel]. */
class FakeHeadlineViewModel(
    override val chips: List<HeadlineChipItemViewModel> = fakeHeadlineItems(),
    override val briefs: List<HeadlineBriefItemViewModel> = emptyList(),
    override val state: HoistedSceneTransitionLayoutState =
        HoistedSceneTransitionLayoutState(defaultInitialScene(briefs + chips)),
    private val onItemClicked: (HeadlineItemViewModel) -> Unit = {
        // TODO(b/450236706): Call state.animateOrSnapTo(item.key.toSceneKey()) by default.
    },
    private val iconViewStore: (key: String) -> ImageView? = { null },
) : HeadlineViewModel {
    constructor(
        chips: List<HeadlineChipItemViewModel> = fakeHeadlineItems(),
        briefs: List<HeadlineBriefItemViewModel> = emptyList(),
        currentItem: HeadlineItemViewModel? = chips.first(),
        onItemClicked: (HeadlineItemViewModel) -> Unit = {},
        iconViewStore: (key: String) -> ImageView? = { null },
    ) : this(
        chips = chips,
        briefs = briefs,
        state =
            HoistedSceneTransitionLayoutState(
                currentItem?.key?.toSceneKey() ?: HeadlineViewModel.GoneScene
            ),
        onItemClicked = onItemClicked,
        iconViewStore = iconViewStore,
    )

    override fun onItemClicked(item: HeadlineItemViewModel) {
        onItemClicked.invoke(item)
    }

    override fun onDotClicked(item: HeadlineItemViewModel) {
        onItemClicked.invoke(item)
    }

    override fun iconView(key: String): ImageView? = iconViewStore.invoke(key)

    override var uiBounds: Rect by mutableStateOf(Rect.Zero)

    companion object {
        private fun defaultInitialScene(items: List<HeadlineItemViewModel>): SceneKey =
            (items.firstOrNull()?.key ?: HeadlineItemKey.None).toSceneKey()
    }
}

fun fakeHeadlineItems(): List<HeadlineChipItemViewModel> {
    return listOf(
        createHeadlineChipItem("timer", R.drawable.timer, "4:42"),
        createHeadlineChipItem("spotify", R.drawable.music_note, "Espresso"),
        createHeadlineChipItem("car", R.drawable.directions_car, "3 min"),
        createHeadlineChipItem("phone", R.drawable.phone, "incoming call"),
    )
}

fun createHeadlineChipItem(
    key: Any = "spotify",
    icon: Int = R.drawable.music_note,
    text: String = "Espresso",
): HeadlineChipItemViewModel {
    return HeadlineChipItemViewModel(
        key = HeadlineItemKey.HeadlineChipItemKey(key),
        startContents =
            listOf(
                HeadlineItemContent.IconItem(Icon.Resource(icon, ContentDescription.Loaded(null)))
            ),
        endContents = listOf(HeadlineItemContent.TextBasedContent.TextItem(Text.Loaded(text))),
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
            listOf(
                HeadlineItemContent.IconItem(Icon.Resource(icon, ContentDescription.Loaded(null)))
            ),
        endContents = listOf(HeadlineItemContent.TextBasedContent.TextItem(Text.Loaded(text))),
    )
}
