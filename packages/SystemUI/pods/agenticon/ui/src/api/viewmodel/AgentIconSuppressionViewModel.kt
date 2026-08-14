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

package com.android.systemui.agenticon.ui.viewmodel

import kotlinx.coroutines.flow.Flow

/**
 * View model deciding whether the agent icon is currently showing a whisper on a specific display,
 * which can be used by other status bar view models to suppress their UI.
 */
interface AgentIconSuppressionViewModel {
    /** Whether the agent icon is currently showing a whisper on this display. */
    val isAgentWhispering: Flow<Boolean>
}
