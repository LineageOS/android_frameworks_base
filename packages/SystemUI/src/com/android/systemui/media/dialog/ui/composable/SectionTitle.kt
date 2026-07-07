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

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.android.systemui.media.dialog.ui.model.MediaItem.SectionTitleMediaItem
import com.android.systemui.res.R

/**
 * A stateless Composable that renders a section title/header in the Media Output Dialog list.
 *
 * @param item The section title model representing this header.
 * @param onExpandClick Callback triggered when the collapse/expand icon is tapped, or null if not
 *   expandable.
 * @param modifier Optional modifier for styling.
 */
@Composable
fun SectionTitle(
    item: SectionTitleMediaItem,
    onExpandClick: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        if (item.hasTopSeparator) {
            HorizontalDivider(
                modifier = Modifier.padding(vertical = 8.dp).testTag("TitleSectionSeparator"),
                thickness = 1.dp,
                color = MediaOutputTheme.colorScheme.outlineVariant,
            )
        }

        Row(
            modifier =
                Modifier.fillMaxWidth().minimumInteractiveComponentSize().heightIn(min = 40.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(item.titleResId),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelLargeEmphasized,
                color = MediaOutputTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            if (item.hasGroupExpandButton) {
                val isExpanded = !item.isGroupCollapsed
                IconButton(
                    onClick = onExpandClick,
                    modifier =
                        Modifier.padding(
                                start = dimensionResource(R.dimen.media_output_item_horizontal_gap)
                            )
                            .size(dimensionResource(R.dimen.media_output_item_icon_size)),
                ) {
                    val icon =
                        if (isExpanded) {
                            ImageVector.vectorResource(R.drawable.ic_expand_less_rounded)
                        } else {
                            ImageVector.vectorResource(R.drawable.ic_expand_more_rounded)
                        }

                    Icon(
                        imageVector = icon,
                        contentDescription =
                            stringResource(
                                if (isExpanded) R.string.accessibility_collapse_group
                                else R.string.accessibility_expand_group
                            ),
                        modifier =
                            Modifier.size(
                                    width =
                                        dimensionResource(
                                            R.dimen.media_output_item_expand_icon_width
                                        ),
                                    height =
                                        dimensionResource(
                                            R.dimen.media_output_item_expand_icon_height
                                        ),
                                )
                                .background(
                                    color =
                                        MediaOutputTheme.colorScheme.onSurface.copy(alpha = 0.1f),
                                    shape =
                                        RoundedCornerShape(
                                            dimensionResource(
                                                R.dimen.media_output_item_expand_icon_height
                                            )
                                        ),
                                )
                                .padding(vertical = 2.dp, horizontal = 4.dp),
                        tint = MediaOutputTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}
