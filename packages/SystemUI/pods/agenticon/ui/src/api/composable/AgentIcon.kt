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
import com.android.systemui.agenticon.shared.model.AgentIconLocation
import com.android.systemui.agenticon.ui.viewmodel.AgentIconViewModel
import com.android.systemui.agenticon.ui.viewmodel.IconSceneViewModel

/** Interface for the AgentIcon UI composer. */
interface AgentIcon {
    /**
     * Renders the agent icon content, including both the state icon and the temporary event
     * whisper.
     *
     * @param insetStart the amount of inset spacing to apply to the start of the icon to ensure the
     *   icon aligns with the typical status bar bounds. This is passed to the composable instead of
     *   being applied elsewhere so that the start inset area can be clickable.
     * @param onAgentIconWidthChangedForStatusBar should be invoked whenever the width of the agent
     *   **icon** changes. It should not be invoked for temporary whisper width changes. This value
     *   will be used to align the rest of the status bar content to make room for the agent icon.
     *   This means that [insetStart] will **not** be included in the width, since we assume the
     *   rest of the status bar content has already accounted for the inset.
     * @param onAgentIconBoundsChangedForExternalApp should be invoked whenever the on-screen
     *   coordinates of the agent **icon** changes. It should not be invoked for temporary whisper
     *   size changes. This value will be used by external apps to know where on-screen the agent
     *   icon is. [insetStart] will **not** be included in the bounds.
     */
    @Composable
    fun Content(
        // Important: Do not add default values for these parameters. Default values cause a runtime
        // error because of the interface / implementation split.
        viewModel: AgentIconViewModel,
        location: AgentIconLocation,
        iconColor: Color,
        insetStart: Dp,
        onAgentIconWidthChangedForStatusBar: (Dp) -> Unit,
        onAgentIconBoundsChangedForExternalApp: (Rect?) -> Unit,
        modifier: Modifier,
    )

    /** Renders **just** the agent's state icon content. Does not render the temporary whisper. */
    @Composable
    fun StateIconOnlyContent(
        // Important: Do not add default values for these parameters. Default values cause a runtime
        // error because of the interface / implementation split.
        viewModel: IconSceneViewModel,
        location: AgentIconLocation,
        iconColor: Color,
        modifier: Modifier,
    )
}
