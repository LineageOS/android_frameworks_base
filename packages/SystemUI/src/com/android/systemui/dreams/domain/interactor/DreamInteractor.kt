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

package com.android.systemui.dreams.domain.interactor

import android.content.ComponentName
import android.content.Context
import android.os.UserHandle
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.dreams.data.repository.DreamRepository
import com.android.systemui.dreams.shared.model.DreamPlaylistModel
import com.android.systemui.dreams.shared.model.toUiState
import com.android.systemui.dreams.ui.model.DreamItemUiModel
import com.android.systemui.settings.UserTracker
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext

/**
 * The DreamInteractor provides a layer of business logic over the dream repository and is used to
 * interact with the current dream state.
 */
@SysUISingleton
class DreamInteractor
@Inject
constructor(
    private val repository: DreamRepository,
    @Application private val context: Context,
    private val userTracker: UserTracker,
    @Background private val bgDispatcher: CoroutineDispatcher,
    @Application private val applicationScope: CoroutineScope,
) {
    /** The current dream playlist. */
    val dreamState: Flow<DreamPlaylistModel> = repository.dreamState

    /** The list of dream items with loaded drawables. */
    val dreamUiItems: StateFlow<List<DreamItemUiModel>> =
        repository.dreamState
            .mapLatest { playlist ->
                withContext(bgDispatcher) {
                    playlist.toUiState { icon ->
                        icon.loadDrawableAsUser(context, userTracker.userId)
                    }
                }
            }
            .stateIn(
                scope = applicationScope,
                started = SharingStarted.Eagerly,
                initialValue = emptyList(),
            )

    /** Whether the dream switcher feature is supported and enabled. */
    val isDreamSwitcherEnabled: Boolean = repository.isDreamSwitcherEnabled

    /**
     * Sets the active dream.
     *
     * @param componentName The dream to set as active.
     * @param user The user to set the active dream for.
     * @return true if the dream was successfully set, false otherwise.
     */
    suspend fun setActiveDream(componentName: ComponentName, user: UserHandle): Boolean {
        return repository.setActiveDream(componentName, user)
    }
}
