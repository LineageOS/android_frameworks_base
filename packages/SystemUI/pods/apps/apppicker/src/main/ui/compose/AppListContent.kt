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
import androidx.compose.ui.unit.dp
import com.android.systemui.apps.apppicker.shared.model.AppModel

/** Shows the given list of apps with the option to see each app's app shortcuts, if available. */
@Composable
fun AppListContent(
    modifier: Modifier = Modifier,
    apps: List<AppModel>,
    loadIcon: suspend (AppModel) -> Drawable?,
    onAppClick: (AppModel) -> Unit,
    onShowShortcuts: (AppModel) -> Unit,
) {
    LazyColumn(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        items(apps) { app ->
            AppRow(
                modifier = Modifier.fillMaxWidth(),
                viewModel = app,
                loadIcon = loadIcon,
                onAppClick = onAppClick,
                onShowShortcuts = onShowShortcuts,
            )
        }
    }
}
