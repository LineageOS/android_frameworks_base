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

import com.android.systemui.display.dagger.DisplayAware
import com.android.systemui.display.domain.interactor.DisplayStateInteractor
import com.android.systemui.headline.ui.model.HeadlineFormat
import com.android.systemui.headline.ui.viewmodel.HeadlineFormatModel
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

class DisplayAwareHeadlineFormatModel
@Inject
constructor(@DisplayAware private val displayStateInteractor: DisplayStateInteractor) :
    HeadlineFormatModel {
    /** The format of the headline, exposed as a flow. */
    override val formatFlow: Flow<HeadlineFormat> =
        displayStateInteractor.isWideScreen.map(::headlineFormat).distinctUntilChanged()

    /** The format of the headline, exposed as a non-reactive value. */
    override val formatValue: HeadlineFormat
        get() = headlineFormat(displayStateInteractor.isWideScreen.value)

    private fun headlineFormat(largeScreen: Boolean): HeadlineFormat {
        return if (largeScreen) HeadlineFormat.EXPANDED else HeadlineFormat.CAROUSEL
    }
}
