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
package com.android.systemui.commandqueue

import android.agenticon.AgentTaskUpdate
import android.annotation.UserIdInt
import com.android.internal.statusbar.IAgentStateScreenLocationCallback
import com.android.internal.statusbar.IAgentTaskCallback

class FakeCommandQueuePodInterface : CommandQueuePodInterface {
    private val _callbacks = mutableListOf<CommandQueuePodCallback>()
    val callbacks: List<CommandQueuePodCallback>
        get() = _callbacks.toList()

    override fun addPodCallback(callback: CommandQueuePodCallback) {
        _callbacks.add(callback)
    }

    override fun removePodCallback(callback: CommandQueuePodCallback) {
        _callbacks.remove(callback)
    }

    fun setAgentTask(
        request: AgentTaskUpdate?,
        callback: IAgentTaskCallback,
        packageName: String,
        @UserIdInt userId: Int,
    ) {
        _callbacks.forEach { it.setAgentTask(request, callback, packageName, userId) }
    }

    fun getAgentStateScreenLocation(displayId: Int, callback: IAgentStateScreenLocationCallback) {
        _callbacks.forEach { it.getAgentStateScreenLocation(displayId, callback) }
    }

    fun notePccAppEgress(packageName: String, @UserIdInt userId: Int) {
        _callbacks.forEach { it.notePccAppEgress(packageName, userId) }
    }
}
