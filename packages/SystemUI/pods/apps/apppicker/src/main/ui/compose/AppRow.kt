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
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.android.compose.ui.graphics.painter.rememberDrawablePainter
import com.android.systemui.apps.apppicker.R
import com.android.systemui.apps.apppicker.shared.model.AppModel
import kotlin.time.DurationUnit

/**
 * Row representing a given [com.android.systemui.apppicker.shared.model.AppModel].
 *
 * If the [viewModel] has shortcuts and [onShowShortcuts] is configured, an affordance is shown to
 * show the app shortcuts. [titleOverride] Overrides the default label for the AppItem (typically
 * the app name) with a different text.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun AppRow(
    modifier: Modifier = Modifier,
    viewModel: AppModel,
    loadIcon: suspend (AppModel) -> Drawable?,
    titleOverride: String = viewModel.label,
    onAppClick: (AppModel) -> Unit,
    onShowShortcuts: ((AppModel) -> Unit)? = null, // by default, don't show shortcuts affordance
) {
    val sharedTransitionScope = LocalSharedTransitionScope.current
    val animatedVisibilityScope = LocalAnimatedVisibilityScope.current

    var icon by remember { mutableStateOf<Drawable?>(null) }
    LaunchedEffect(viewModel) { icon = loadIcon(viewModel) }
    val sharedModifier =
        if (sharedTransitionScope != null && animatedVisibilityScope != null) {
            with(sharedTransitionScope) {
                Modifier.sharedBounds(
                    rememberSharedContentState(key = "row_${viewModel.componentName.packageName}"),
                    animatedVisibilityScope = animatedVisibilityScope,
                    enter =
                        fadeIn(tween(SharedElementDuration.toInt(DurationUnit.MILLISECONDS))) +
                            scaleIn(initialScale = 0.9f),
                    exit =
                        fadeOut(tween(SharedElementDuration.toInt(DurationUnit.MILLISECONDS))) +
                            scaleOut(targetScale = 0.9f),
                )
            }
        } else {
            Modifier
        }

    Surface(
        onClick = { onAppClick(viewModel) },
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.then(sharedModifier),
    ) {
        Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Image(
                painter = rememberDrawablePainter(drawable = icon),
                contentDescription = null,
                modifier = Modifier.size(40.dp).padding(end = 16.dp),
            )

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = titleOverride,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            if (viewModel.hasShortcuts && onShowShortcuts != null) {
                Icon(
                    painter =
                        painterResource(id = com.android.systemui.res.R.drawable.ic_chevron_right),
                    contentDescription = null,
                    modifier = Modifier.padding(start = 8.dp).size(24.dp),
                )
                VerticalDivider(modifier = Modifier.height(24.dp).padding(horizontal = 8.dp))
                IconButton(onClick = { onShowShortcuts.invoke(viewModel) }) {
                    Icon(
                        painter =
                            painterResource(id = com.android.systemui.res.R.drawable.ic_settings),
                        contentDescription =
                            stringResource(
                                R.string
                                    .accessibility_app_launch_quick_affordance_picker_show_shortcuts
                            ),
                    )
                }
            }
        }
    }
}
