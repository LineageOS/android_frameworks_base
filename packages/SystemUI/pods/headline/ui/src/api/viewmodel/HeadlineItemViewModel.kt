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

import com.android.systemui.animation.Expandable
import com.android.systemui.statusbar.chips.ui.model.OngoingActivityChipModel.ClickBehavior

/** A single item in the Headline. */
sealed interface HeadlineItemViewModel {
    /** The unique key for this item. */
    val key: HeadlineItemKey

    /**
     * The contents shown to the left (in LTR) or right (in RTL) of the Headline.
     *
     * The first content in this list will be aligned with the start edge of the Headline, i.e. it
     * will be either the left-most content in the Headline (in LTR) or the right-most content (in
     * RTL).
     *
     * This is typically:
     * - listOf(Icon(...))
     * - listOf(Icon(...), Text(...))
     * - listOf(Icon(...), Icon(...)*)
     */
    val startContents: List<HeadlineItemContent>

    /**
     * The contents shown to the right (in LTR) or left (in RTL) of the Headline.
     *
     * The last content in this list will be aligned with the end edge of the Headline, i.e. it will
     * be either the right-most content in the Headline (in LTR) or the left-most content (in RTL).
     *
     * This is typically:
     * - listOf(Icon(...))
     * - listOf(Text(...), Icon(...))
     * - listOf(Icon(...), Icon(...)*)
     */
    val endContents: List<HeadlineItemContent>

    /** The cross-container animation coordinator for this Headline item. */
    val expandable: Expandable

    /** The [ClickBehavior] to use for this item. */
    val clickBehavior: ClickBehavior

    /** The [ClickBehavior] to use for this item on long press. */
    val longClickBehavior: ClickBehavior

    /** Whether this item is privacy-sensitive */
    val isImportantForPrivacy: Boolean

    data class HeadlineBriefItemViewModel(
        override val key: HeadlineItemKey.HeadlineBriefItemKey,
        override val startContents: List<HeadlineItemContent>,
        override val endContents: List<HeadlineItemContent>,
        override val expandable: Expandable,
        override val clickBehavior: ClickBehavior = ClickBehavior.None,
        override val longClickBehavior: ClickBehavior = ClickBehavior.None,
        override val isImportantForPrivacy: Boolean = false,
    ) : HeadlineItemViewModel

    data class HeadlineChipItemViewModel(
        override val key: HeadlineItemKey.HeadlineChipItemKey,
        override val startContents: List<HeadlineItemContent>,
        override val endContents: List<HeadlineItemContent>,
        override val expandable: Expandable,
        override val clickBehavior: ClickBehavior = ClickBehavior.None,
        override val longClickBehavior: ClickBehavior = ClickBehavior.None,
        override val isImportantForPrivacy: Boolean = false,
    ) : HeadlineItemViewModel
}
