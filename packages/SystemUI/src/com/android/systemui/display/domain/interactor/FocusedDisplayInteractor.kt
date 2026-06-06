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

package com.android.systemui.display.domain.interactor

import android.app.WindowConfiguration
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.display.data.repository.FocusedDisplayRepository
import javax.inject.Inject

/** Interactor for tracking display focus and related states. */
@SysUISingleton
class FocusedDisplayInteractor
@Inject
constructor(private val repository: FocusedDisplayRepository) {
    /**
     * Whether the activity type of the globally focused task on the default display is HOME
     * (launcher without any app launched).
     */
    val isHomeFocused: Boolean
        get() =
            repository.globallyFocusedTask.value?.activityType ==
                WindowConfiguration.ACTIVITY_TYPE_HOME
}
