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

package com.android.systemui.display

/**
 * Listens for lifecycle events of the [SystemUIDisplaySubcomponent], which correspond to the
 * lifecycle of the display associated with this [Subcomponent].
 */
interface DisplayLifecycleListener {
    /**
     * Called when the display associated with the [SystemUIDisplaySubcomponent] has been created,
     * and the [Subcomponent] has been created.
     */
    fun start() {}

    /**
     * Called when the display associated with the [SystemUIDisplaySubcomponent] has been removed,
     * and the component will be destroyed.
     */
    fun stop() {}

    companion object {
        val NOP: DisplayLifecycleListener = object : DisplayLifecycleListener {}
    }
}
