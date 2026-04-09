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

package com.android.systemui.decor.dagger

import com.android.app.displaylib.DisplayInstanceLifecycleManager
import com.android.systemui.display.dagger.SystemUIDisplaySubcomponent.DisplayAware
import com.android.systemui.display.dagger.SystemUIDisplaySubcomponent.PerDisplaySingleton
import com.android.systemui.display.data.repository.DisplayRepository
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * Determines which displays should have a status bar.
 *
 * Used by [com.android.app.displaylib.DisplayLib] to decide when to create a
 * [SystemDecorationsSubcomponent].
 */
@PerDisplaySingleton
class SystemDecorationsSubcomponentInstanceLifecycleManager
@Inject
constructor(
    @DisplayAware private val displayId: Int,
    displayRepository: DisplayRepository,
    @DisplayAware displayScope: CoroutineScope,
) : DisplayInstanceLifecycleManager {

    override val displayIds: StateFlow<Set<Int>> =
        displayRepository.displayIdsWithSystemDecorations
            .map { ids -> setOfCurrentDisplayIfAllowed(ids) }
            .distinctUntilChanged()
            .stateIn(
                scope = displayScope,
                started = SharingStarted.Eagerly,
                initialValue =
                    setOfCurrentDisplayIfAllowed(
                        displayRepository.displayIdsWithSystemDecorations.value
                    ),
            )

    private fun setOfCurrentDisplayIfAllowed(displayIdsWithSystemDecorations: Set<Int>): Set<Int> {
        return if (displayId in displayIdsWithSystemDecorations) {
            setOf(displayId)
        } else {
            emptySet()
        }
    }
}
