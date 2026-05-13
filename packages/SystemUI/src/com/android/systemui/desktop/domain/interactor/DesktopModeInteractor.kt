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

package com.android.systemui.desktop.domain.interactor

import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.desktop.DesktopModeRepository
import javax.inject.Inject

@SysUISingleton
class DesktopModeInteractor @Inject constructor(private val repository: DesktopModeRepository) {
    /**
     * Tries to fetch the desktop mode state for the given display id.
     *
     * @param displayId The id to use for the check
     * @return True or false if the mode can be determined or null if unable to determine the state.
     */
    fun isDisplayInDesktopMode(displayId: Int): Boolean? =
        repository.isDisplayInDesktopMode(displayId)
}
