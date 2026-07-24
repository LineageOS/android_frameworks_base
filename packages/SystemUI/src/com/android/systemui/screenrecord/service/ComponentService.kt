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

package com.android.systemui.screenrecord.service

import android.app.Service
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.android.systemui.utils.lifecycle.sysuiLifecycleScope
import kotlinx.coroutines.CoroutineScope

/**
 * [Service] with a [lifecycle] that provides a [CoroutineScope] attached to it. This scope runs
 * between [Service.onCreate] and [Service.onDestroy].
 */
abstract class ComponentService : Service(), LifecycleOwner {

    val coroutineScope: CoroutineScope
        get() = sysuiLifecycleScope

    override val lifecycle: Lifecycle
        get() = lifecycleRegistry

    private val lifecycleRegistry by lazy { LifecycleRegistry(this) }

    override fun onCreate() {
        super.onCreate()
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
    }

    override fun onDestroy() {
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        super.onDestroy()
    }
}
