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

package com.android.systemui.accessibility.data.repository

import android.content.applicationContext
import com.android.systemui.accessibility.data.model.NightDisplayState
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.Kosmos.Fixture
import kotlinx.coroutines.flow.flowOf
import org.mockito.kotlin.any
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock

var Kosmos.nightDisplayRepository: NightDisplayRepository by Fixture {
    mock<NightDisplayRepository> {
        on { nightDisplayState(any()) } doReturn flowOf(NightDisplayState())
        on { isNightLightButtonNextToSlider } doAnswer
            {
                applicationContext.resources.getBoolean(
                    com.android.systemui.res.R.bool
                        .config_qsShowNightLightButtonNextToBrightnessSlider
                )
            }
    }
}
