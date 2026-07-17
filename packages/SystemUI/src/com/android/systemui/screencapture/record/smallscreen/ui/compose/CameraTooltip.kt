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

package com.android.systemui.screencapture.record.smallscreen.ui.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon as MaterialIcon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.android.systemui.common.shared.model.Icon as IconModel
import com.android.systemui.common.shared.model.Text as TextModel
import com.android.systemui.common.ui.compose.Icon
import com.android.systemui.common.ui.compose.load
import com.android.systemui.res.R

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CameraTooltip(
    icon: IconModel,
    title: TextModel,
    message: TextModel,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceBright,
        shape = remember { CameraTooltipShape() },
        shadowElevation = 2.dp,
        modifier = modifier,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.padding(16.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier =
                    Modifier.size(56.dp)
                        .background(
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            shape = RoundedCornerShape(16.dp),
                        ),
            ) {
                Icon(icon = icon, modifier = Modifier.size(28.dp))
            }

            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    text = title.load() ?: "",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = message.load() ?: "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Box(modifier = Modifier.size(24.dp).wrapContentSize(unbounded = true)) {
                IconButton(onClick = onDismiss, modifier = Modifier) {
                    MaterialIcon(
                        painter = painterResource(R.drawable.ic_close),
                        contentDescription = stringResource(R.string.close_dialog_button),
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
private class CameraTooltipShape : Shape {
    private val tooltipShape = RoundedCornerShape(28.dp)
    private val tooltipPath: Path = Path()

    private val caretShape = TooltipDefaults.caretShape()
    private val caretPath: Path = Path()

    private val combinedPath: Path = Path()

    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val tooltipOutline = tooltipShape.createOutline(size, layoutDirection, density)

        val tooltipPath = tooltipPath.apply {
            reset()
            when (tooltipOutline) {
                is Outline.Generic -> addPath(tooltipOutline.path)
                is Outline.Rounded -> addRoundRect(tooltipOutline.roundRect)
                is Outline.Rectangle -> addRect(tooltipOutline.rect)
            }
        }

        val caretOutline = caretShape.createOutline(size, layoutDirection, density)
        val caretPath = caretPath.apply {
            reset()
            when (caretOutline) {
                is Outline.Generic -> addPath(caretOutline.path)
                is Outline.Rounded -> addRoundRect(caretOutline.roundRect)
                is Outline.Rectangle -> addRect(caretOutline.rect)
            }
            translate(Offset(x = size.width / 2f, y = size.height))
        }

        val combinedPath = combinedPath.apply {
            reset()
            op(path1 = tooltipPath, path2 = caretPath, operation = PathOperation.Union)
        }

        return Outline.Generic(combinedPath)
    }
}
