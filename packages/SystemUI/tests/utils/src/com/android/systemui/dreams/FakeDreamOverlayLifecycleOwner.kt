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

package com.android.systemui.dreams

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.testing.TestLifecycleOwner

class FakeDreamOverlayLifecycleOwner(val testLifecycleOwner: TestLifecycleOwner) :
    DreamOverlayLifecycleOwner, LifecycleOwner by testLifecycleOwner {

    private val _lifecycles = mutableListOf<Lifecycle.State>()
    val lifecycles: List<Lifecycle.State>
        get() = _lifecycles

    override var currentState: Lifecycle.State
        get() = testLifecycleOwner.currentState
        set(value) {
            _lifecycles.add(value)
            testLifecycleOwner.currentState = value
        }
}

val DreamOverlayLifecycleOwner.fake: FakeDreamOverlayLifecycleOwner
    get() = this as FakeDreamOverlayLifecycleOwner
