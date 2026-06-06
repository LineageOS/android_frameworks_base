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

package com.android.systemui.statusbar.quickactions.av.data.repository

import com.android.systemui.kosmos.Kosmos
import com.android.systemui.statusbar.quickactions.av.shared.model.AvCapabilityFeature
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

val Kosmos.fakeVideoChatRepository: FakeVideoChatRepository by
    Kosmos.Fixture { FakeVideoChatRepository() }

val Kosmos.videoChatRepository: VideoChatRepository by Kosmos.Fixture { fakeVideoChatRepository }

class FakeVideoChatRepository : VideoChatRepository {
    private val _capabilities = MutableStateFlow<Set<AvCapabilityFeature>>(emptySet())
    override val capabilities: StateFlow<Set<AvCapabilityFeature>> = _capabilities

    fun setCapabilities(capabilities: Set<AvCapabilityFeature>) {
        _capabilities.value = capabilities
    }
}
