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

package com.android.systemui.screencapture.record.markup.data.repository

import com.android.systemui.lifecycle.ExclusiveActivatable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

class FakeMarkupServiceRepository(initialIsAvailable: Boolean = false) :
    ExclusiveActivatable(), MarkupServiceRepository {

    private val _isAvailable = MutableStateFlow(initialIsAvailable)
    override val isAvailable: Flow<Boolean> = _isAvailable.asStateFlow()

    var lastShownDisplayId: Int? = null
        private set

    var showCallCount = 0
        private set

    var hideCallCount = 0
        private set

    var lastSetColor: Int? = null
        private set

    var setColorCallCount = 0
        private set

    override suspend fun onActivated() {}

    override suspend fun onDeactivated() {}

    override suspend fun show(displayId: Int, windowType: Int) {
        lastShownDisplayId = displayId
        showCallCount++
    }

    override suspend fun hide() {
        hideCallCount++
    }

    override suspend fun setColor(color: Int) {
        lastSetColor = color
        setColorCallCount++
    }

    fun setIsAvailable(available: Boolean) {
        _isAvailable.value = available
    }
}
