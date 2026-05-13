/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.systemui.qs.panels.ui.compose.toolbar

import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.focusable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.android.compose.animation.Expandable
import com.android.compose.animation.rememberExpandableController
import com.android.systemui.Flags.qsToolbarTweaks
import com.android.systemui.animation.Expandable
import com.android.systemui.common.ui.compose.Icon
import com.android.systemui.qs.footer.ui.viewmodel.FooterActionsSecurityButtonViewModel
import com.android.systemui.qs.panels.ui.compose.Tooltip

@Composable
fun SecurityInfo(
    viewModel: FooterActionsSecurityButtonViewModel?,
    showCollapsed: Boolean,
    modifier: Modifier = Modifier,
) {
    if (viewModel == null) {
        return
    }
    val onClick: ((Expandable) -> Unit)? =
        viewModel.onClick?.let { onClick ->
            val context = LocalContext.current
            { expandable -> onClick(context, expandable) }
        }
    val interactionSource = remember { MutableInteractionSource() }
    Tooltip(text = viewModel.model.text, modifier = modifier, enabled = qsToolbarTweaks()) {
        modifier ->
        CompositionLocalProvider(
            value = LocalContentColor provides MaterialTheme.colorScheme.onSurface
        ) {
            Expandable(
                controller =
                    rememberExpandableController(color = Color.Transparent, shape = CircleShape),
                modifier =
                    modifier
                        .then(
                            if (onClick != null) {
                                Modifier.clip(CircleShape)
                                    .focusable(interactionSource = interactionSource)
                                    .indication(
                                        interactionSource = interactionSource,
                                        indication = ripple(focusRingShape = CircleShape),
                                    )
                            } else {
                                Modifier
                            }
                        )
                        .semantics {
                            if (onClick != null) {
                                role = Role.Button
                            }
                        },
                onClick = onClick,
                interactionSource = interactionSource,
                useModifierBasedImplementation = true,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        icon = viewModel.model.icon,
                        modifier =
                            Modifier.minimumInteractiveComponentSize().size(24.dp).semantics {
                                if (showCollapsed) {
                                    contentDescription = viewModel.model.text
                                }
                            },
                    )
                    if (!showCollapsed) {
                        Text(
                            text = viewModel.model.text,
                            maxLines = 1,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier =
                                Modifier.basicMarquee(iterations = 1, initialDelayMillis = 1000),
                        )
                    }
                }
            }
        }
    }
}
