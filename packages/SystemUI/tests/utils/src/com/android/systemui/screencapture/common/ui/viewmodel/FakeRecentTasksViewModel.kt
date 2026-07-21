/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.systemui.screencapture.common.ui.viewmodel

import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import com.android.systemui.screencapture.common.domain.model.CaptureItem
import com.android.systemui.screencapture.common.domain.model.ScreenCaptureRecentTask
import kotlinx.coroutines.awaitCancellation

class FakeRecentTasksViewModel(
    var fakeViewModelFactory: RecentTaskViewModel.Factory,
    fakeDrawableLoaderViewModel: DrawableLoaderViewModel,
    fakeAudioSwitchViewModel: AudioSwitchViewModel = AudioSwitchViewModelImpl(),
) :
    RecentTasksViewModel,
    DrawableLoaderViewModel by fakeDrawableLoaderViewModel,
    AudioSwitchViewModel by fakeAudioSwitchViewModel {

    private val _items = mutableStateOf<List<ScreenCaptureRecentTask>?>(null)

    override val items: State<List<ScreenCaptureRecentTask>?> = _items

    private val _selectedItemViewModel = mutableStateOf<RecentTaskViewModel?>(null)
    override val selectedItemViewModel: State<RecentTaskViewModel?> = _selectedItemViewModel

    override fun setSelectedItemViewModel(item: CaptureItemViewModel?) {
        _selectedItemViewModel.value = item as RecentTaskViewModel?
    }

    override fun createViewModelFor(item: CaptureItem): RecentTaskViewModel =
        fakeViewModelFactory.create(item as ScreenCaptureRecentTask)

    fun setRecentTasks(tasks: List<ScreenCaptureRecentTask>?) {
        _items.value = tasks
    }

    fun setRecentTasks(vararg tasks: ScreenCaptureRecentTask) {
        _items.value = tasks.toList()
    }

    var activateCallCount = 0
    var deactivateCallCount = 0

    override suspend fun activate(): Nothing {
        activateCallCount++
        try {
            awaitCancellation()
        } finally {
            deactivateCallCount++
        }
    }
}
