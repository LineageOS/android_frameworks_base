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

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.android.compose.ui.graphics.painter.rememberDrawablePainter
import com.android.systemui.common.shared.model.Icon as SysUiIcon
import com.android.systemui.common.ui.compose.load
import com.android.systemui.media.dialog.ui.model.UiMediaMetadata
import com.android.systemui.res.R

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MediaMetadataSection(metadata: UiMediaMetadata?, modifier: Modifier = Modifier) {
    if (metadata == null) return

    val albumArtSize = dimensionResource(R.dimen.media_output_dialog_header_album_icon_size)
    val appIconSize = dimensionResource(R.dimen.media_output_dialog_app_icon_size)
    val spacerWidth = dimensionResource(R.dimen.media_output_dialog_header_icon_padding)
    val appIconBottomMargin = dimensionResource(R.dimen.media_output_dialog_app_icon_bottom_margin)

    Row(modifier = modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (metadata.albumArt != null) {
            Box(modifier = Modifier.size(albumArtSize), contentAlignment = Alignment.Center) {
                IconImage(
                    icon = metadata.albumArt,
                    modifier = Modifier.fillMaxSize(),
                    clipToRoundedCorners = true,
                )
            }
            Spacer(modifier = Modifier.width(spacerWidth))
        }

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
            if (metadata.appIcon != null) {
                IconImage(icon = metadata.appIcon, modifier = Modifier.size(appIconSize))
                Spacer(modifier = Modifier.height(appIconBottomMargin))
            }

            Text(
                text = (metadata.title ?: stringResource(R.string.controls_media_title)).toString(),
                style = MaterialTheme.typography.titleMediumEmphasized,
                color = MediaOutputTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            if (!metadata.subtitle.isNullOrEmpty()) {
                Text(
                    text = metadata.subtitle.toString(),
                    style = MaterialTheme.typography.titleSmall,
                    color = MediaOutputTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun IconImage(
    icon: SysUiIcon,
    modifier: Modifier = Modifier,
    clipToRoundedCorners: Boolean = false,
) {
    if (icon !is SysUiIcon.Loaded) return

    val drawable = icon.drawable
    val aspectRatio =
        if (drawable.intrinsicWidth > 0 && drawable.intrinsicHeight > 0) {
            drawable.intrinsicWidth.toFloat() / drawable.intrinsicHeight.toFloat()
        } else {
            1f
        }
    Image(
        painter = rememberDrawablePainter(drawable = drawable),
        contentDescription = icon.contentDescription?.load(),
        modifier =
            if (clipToRoundedCorners) {
                modifier.aspectRatio(aspectRatio).clip(RoundedCornerShape(8.dp))
            } else {
                modifier.aspectRatio(aspectRatio)
            },
    )
}
