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

package com.android.systemui.statusbar.pipeline.shared.ui.viewmodel

import com.android.systemui.headline.ui.viewmodel.HeadlineItemsAdapter
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.media.remedia.domain.interactor.mediaInteractor
import com.android.systemui.statusbar.chips.ui.viewmodel.ongoingActivityChipsViewModel
import com.android.systemui.statusbar.notification.domain.interactor.mediaChipInteractor
import com.android.systemui.statusbar.notification.stack.domain.interactor.headsUpNotificationInteractor
import com.android.systemui.statusbar.pipeline.shared.domain.interactor.homeStatusBarVisibilityInteractor

var Kosmos.headlineItemsAdapter: HeadlineItemsAdapter by Kosmos.Fixture { headlineItemsAdapterImpl }

val Kosmos.fakeHeadlineItemsAdapter: FakeHeadlineItemsAdapter by
    Kosmos.Fixture { FakeHeadlineItemsAdapter() }

val Kosmos.headlineItemsAdapterImpl: HeadlineItemsAdapterImpl by
    Kosmos.Fixture {
        HeadlineItemsAdapterImpl(
            homeStatusBarVisibilityInteractor,
            ongoingActivityChipsViewModel,
            mediaInteractor,
            mediaChipInteractor,
            headsUpNotificationInteractor,
        )
    }
