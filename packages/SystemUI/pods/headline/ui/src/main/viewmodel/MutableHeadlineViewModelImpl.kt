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

package com.android.systemui.headline.ui.viewmodel

import android.widget.ImageView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import com.android.systemui.animation.Expandable
import com.android.systemui.headline.shared.HeadlineHunAnimation
import com.android.systemui.headline.ui.model.HeadlineFormat
import com.android.systemui.headline.ui.viewmodel.HeadlineItemViewModel.HeadlineBriefItemViewModel
import com.android.systemui.headline.ui.viewmodel.HeadlineItemViewModel.HeadlineChipItemViewModel
import com.android.systemui.statusbar.chips.ui.model.OngoingActivityChipModel
import javax.inject.Inject

class MutableHeadlineViewModelImpl @Inject constructor() : MutableHeadlineViewModel {
    override var chips: List<HeadlineChipItemViewModel> by mutableStateOf(emptyList())
    override var briefs: List<HeadlineBriefItemViewModel> by mutableStateOf(emptyList())
    override var hasVisibleHun: Boolean by mutableStateOf(false)

    override fun updateChips(newChips: List<HeadlineChipItemViewModel>) {
        this.chips = newChips
    }

    override fun updateBriefs(newBriefs: List<HeadlineBriefItemViewModel>) {
        this.briefs = newBriefs
    }

    override fun updateHasVisibleHun(hasVisibleHun: Boolean) {
        HeadlineHunAnimation.expectInNewMode()
        this.hasVisibleHun = hasVisibleHun
    }

    override fun onItemClicked(item: HeadlineItemViewModel, expandable: Expandable?) {
        when (val clickBehavior = item.clickBehavior) {
            is OngoingActivityChipModel.ClickBehavior.HideHeadsUpNotification -> {
                clickBehavior.onClick(expandable)
            }
            is OngoingActivityChipModel.ClickBehavior.ShowHeadsUpNotification -> {
                clickBehavior.onClick(expandable)
            }
            is OngoingActivityChipModel.ClickBehavior.ExpandAction -> {
                clickBehavior.onClick(expandable)
            }
            OngoingActivityChipModel.ClickBehavior.None -> {}
        }
    }

    override fun onItemLongClicked(item: HeadlineItemViewModel) {
        when (val longClickBehavior = item.longClickBehavior) {
            is OngoingActivityChipModel.ClickBehavior.ExpandAction -> {
                longClickBehavior.onClick(null)
            }
            OngoingActivityChipModel.ClickBehavior.None -> {}
            is OngoingActivityChipModel.ClickBehavior.ShowHeadsUpNotification,
            is OngoingActivityChipModel.ClickBehavior.HideHeadsUpNotification -> {
                error("Unsupported long click behavior: $longClickBehavior")
            }
        }
    }

    override fun onOverflowDotClicked() {
        // Unsupported for this implementation
    }

    // Default value, actual format set in the display aware viewmodel
    override val format: HeadlineFormat = HeadlineFormat.CAROUSEL

    // Default value, actual format set in the display aware viewmodel
    override val cameraProtectionBounds: android.graphics.Rect? = null

    override fun iconView(key: String): ImageView? {
        // Unsupported for this implementation
        return null
    }

    override var uiBounds: Rect by mutableStateOf(Rect.Zero)
}
