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

/** ViewModel for a mutable variant of [HeadlineViewModel]. */
interface MutableHeadlineViewModel : HeadlineViewModel {

    /**
     * Updates the [HeadlineViewModel.chips] list with the [newChips] list.
     *
     * Important: This is not guaranteed to immediately update the items provided by the viewmodel,
     * see [HeadlineViewModel.chips] for details.
     */
    fun updateChips(newChips: List<HeadlineItemViewModel.HeadlineChipItemViewModel>)

    /**
     * Updates the [HeadlineViewModel.briefs] list with the [newBriefs] list.
     *
     * Important: This is not guaranteed to immediately update the items provided by the viewmodel,
     * see [HeadlineViewModel.briefs] for details.
     */
    fun updateBriefs(newBriefs: List<HeadlineItemViewModel.HeadlineBriefItemViewModel>)

    /** Updates the [HeadlineViewModel.hasVisibleHun] flag with the new [hasVisibleHun] value. */
    fun updateHasVisibleHun(hasVisibleHun: Boolean)
}
