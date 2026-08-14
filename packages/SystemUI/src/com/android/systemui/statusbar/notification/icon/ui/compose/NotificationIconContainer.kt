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

package com.android.systemui.statusbar.notification.icon.ui.compose

import android.graphics.drawable.Drawable
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.compose.ui.graphics.painter.rememberDrawablePainter
import com.android.systemui.common.ui.compose.FillDirection
import com.android.systemui.common.ui.compose.NotificationIconsEllipsizingRow
import com.android.systemui.compose.modifiers.sysuiResTag
import com.android.systemui.res.R
import com.android.systemui.statusbar.notification.icon.ui.viewmodel.NotificationIconContainerStatusBarViewModel
import com.android.systemui.statusbar.notification.icon.ui.viewmodel.NotificationIconInfo
import com.android.systemui.statusbar.notification.icon.ui.viewmodel.NotificationIconsViewData
import com.android.systemui.statusbar.pipeline.shared.ui.composable.ModelDrivenVisibility
import com.android.systemui.statusbar.pipeline.shared.ui.model.VisibilityModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A composable container that displays notification icons in the status bar.
 *
 * It observes the [viewModel] to get the list of visible icons and displays them in a row. The row
 * will truncate and show an overflow indicator if the number of icons exceeds the limit.
 *
 * @param viewModel The view model providing the data for the notification icons.
 * @param visibility The visibility state of the container.
 * @param tint The color tint to apply to the notification icons.
 * @param modifier The modifier to be applied to the container.
 */
@Composable
fun NotificationIconContainer(
    viewModel: NotificationIconContainerStatusBarViewModel,
    visibility: VisibilityModel,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    val iconsData by
        viewModel.icons.collectAsStateWithLifecycle(initialValue = NotificationIconsViewData())
    NotificationIconContainer(
        iconsData = iconsData,
        visibility = visibility,
        tint = tint,
        modifier = modifier,
    )
}

/**
 * A composable container that displays notification icons in the status bar.
 *
 * @param iconsData The [NotificationIconsViewData] containing the icons to display.
 * @param visibility The visibility state of the container.
 * @param tint The color tint to apply to the notification icons.
 * @param modifier The modifier to be applied to the container.
 */
@Composable
fun NotificationIconContainer(
    iconsData: NotificationIconsViewData,
    visibility: VisibilityModel,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    ModelDrivenVisibility(visibilityModel = visibility, modifier = modifier) {
        if (iconsData.visibleIcons.isNotEmpty()) {
            CompositionLocalProvider(LocalContentColor provides tint) {
                NotificationIconsEllipsizingRow(
                    spacing = dimensionResource(R.dimen.status_bar_composable_icon_spacing),
                    fillDirection = FillDirection.FromStart,
                    iconsLimit = iconsData.iconLimit,
                    enableOverflowDot = iconsData.enableOverflowDot,
                    modifier = Modifier.padding(start = 2.dp).sysuiResTag("notificationIcons"),
                ) {
                    // Avoid composing unnecessary icons for performance
                    val limit =
                        (if (iconsData.enableOverflowDot) iconsData.iconLimit + 1
                            else iconsData.iconLimit)
                            .coerceAtMost(iconsData.visibleIcons.size)
                    repeat(limit) { index ->
                        val iconInfo = iconsData.visibleIcons[index]
                        item(key = iconInfo.notifKey) {
                            NotificationIcon(
                                iconInfo = iconInfo,
                                modifier = Modifier.sysuiResTag(iconInfo.notifKey),
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * A composable that displays a single notification icon.
 *
 * @param iconInfo The data object containing information about the icon to display.
 * @param modifier The modifier to be applied to the icon.
 */
@Composable
private fun NotificationIcon(iconInfo: NotificationIconInfo, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var drawable by remember { mutableStateOf<Drawable?>(null) }

    LaunchedEffect(iconInfo.notifKey, iconInfo.sourceIcon) {
        val newDrawable = withContext(Dispatchers.IO) { iconInfo.sourceIcon.loadDrawable(context) }
        drawable = newDrawable
    }

    val loadedDrawable = drawable
    if (loadedDrawable != null) {
        val painter = rememberDrawablePainter(loadedDrawable)
        val tint = LocalContentColor.current
        val colorFilter = if (tint == Color.Unspecified) null else ColorFilter.tint(tint)
        Image(
            painter = painter,
            contentDescription = null,
            colorFilter = colorFilter,
            modifier = modifier.height(dimensionResource(R.dimen.status_bar_composable_icon_height)),
        )
    } else {
        Box(modifier = modifier.size(dimensionResource(R.dimen.status_bar_composable_icon_height)))
    }
}
