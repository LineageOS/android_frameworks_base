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

package com.android.systemui.apps.apppicker.ui.compose

import android.graphics.drawable.Drawable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.android.systemui.apps.apppicker.R
import com.android.systemui.apps.apppicker.shared.model.AppModel
import com.android.systemui.apps.apppicker.shared.model.AppShortcutModel

/** Shows the given app and all the app's shortcuts. */
@Composable
fun AppShortcutListContent(
    modifier: Modifier = Modifier,
    app: AppModel,
    shortcuts: List<AppShortcutModel>,
    loadAppIcon: suspend (AppModel) -> Drawable?,
    loadShortcutIcon: suspend (AppShortcutModel) -> Drawable?,
    onShortcutClick: (AppShortcutModel) -> Unit,
    onAppClick: (AppModel) -> Unit,
    nonSharedAlpha: Float,
) {
    LazyColumn(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        item {
            AppRow(
                modifier = Modifier.fillMaxWidth(),
                titleOverride =
                    stringResource(
                        R.string.app_launch_quick_affordance_picker_open_app_label,
                        app.label,
                    ),
                viewModel = app,
                loadIcon = loadAppIcon,
                onAppClick = onAppClick,
            )
        }

        items(shortcuts) { shortcut ->
            AppShortcutRow(
                modifier = Modifier.fillMaxWidth().graphicsLayer { alpha = nonSharedAlpha },
                viewModel = shortcut,
                loadIcon = loadShortcutIcon,
                onShortcutClick = onShortcutClick,
            )
        }
    }
}
