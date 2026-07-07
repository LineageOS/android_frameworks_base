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

package com.android.systemui.media.dialog.ui.composable

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.android.systemui.media.dialog.ui.model.MediaOutputUiState

/**
 * Main entry point for the Media Output Switcher Dialog Compose UI.
 *
 * This composable renders the layout for the Media Output Switcher, which allows users to route
 * audio to different devices and control media volume. It is hosted within a
 * [com.android.systemui.statusbar.phone.SystemUIDialog] for proper window management.
 *
 * @param uiState The state holding available routing devices, the active session info, and volume.
 * @param modifier Optional modifier to be applied to the root layout.
 */
@Composable
fun MediaOutputDialogContent(uiState: MediaOutputUiState, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MediaOutputTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(20.dp),
    ) {
        // TODO: b/499024704 - Content will be implemented here in subsequent tasks.
    }
}
