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

package com.android.systemui.agenticon.ui.composable

import android.graphics.drawable.Animatable
import com.android.systemui.agenticon.shared.model.AgentIconConfig
import kotlin.time.Duration
import kotlinx.coroutines.delay

/** Fallback [AgentIconAnimatable] implementation for generic [Animatable] instances. */
class AgentIconAnimatableDefault(private val animatable: Animatable) : AgentIconAnimatable {
    override val cycleDuration: Duration = AgentIconConfig.Icon.maxSingleLoopAnimationDuration

    override fun seekToOffset(offset: Duration) {
        // Generic Animatable doesn't support seeking
    }

    override suspend fun playCycle(startOffset: Duration) {
        animatable.start()
        delay(AgentIconConfig.Icon.maxSingleLoopAnimationDuration)
    }

    override fun start(shouldLoop: Boolean) {
        animatable.start()
    }

    override fun stop() {
        animatable.stop()
    }

    override fun jumpToLastFrame() {
        animatable.start()
        animatable.stop()
    }
}
