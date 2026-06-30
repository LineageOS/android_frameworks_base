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

import android.graphics.Rect
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import com.android.systemui.agenticon.ui.viewmodel.AgentIconViewModel
import com.android.systemui.agenticon.ui.viewmodel.IconSceneViewModel

/** Interface for the AgentIcon UI composer. */
interface AgentIcon {
    /**
     * Renders the agent icon content, including both the state icon and the temporary event
     * whisper.
     *
     * @param onAgentIconWidthChanged should be invoked whenever the width of the agent **icon**
     *   changes. It should not be invoked for temporary whisper width changes. The agent icon width
     *   value will be used to align the rest of the status bar content to make room for the agent
     *   icon.
     * @param onAgentIconBoundsChanged should be invoked whenever the on-screen coordinates of the
     *   agent **icon** changes. It should not be invoked for temporary whisper size changes.
     */
    @Composable
    fun Content(
        viewModel: AgentIconViewModel,
        iconColor: Color,
        onAgentIconWidthChanged: (Dp) -> Unit,
        onAgentIconBoundsChanged: (Rect?) -> Unit,
        modifier: Modifier,
    )

    /** Renders **just** the agent's state icon content. Does not render the temporary whisper. */
    @Composable
    fun StateIconOnlyContent(viewModel: IconSceneViewModel, iconColor: Color, modifier: Modifier)
}
