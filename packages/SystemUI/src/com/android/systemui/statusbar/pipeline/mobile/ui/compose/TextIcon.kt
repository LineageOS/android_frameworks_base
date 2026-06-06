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

package com.android.systemui.statusbar.pipeline.mobile.ui.compose

import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * A [TextIcon] is a status bar icon that renders text in such a way that it can display nicely
 * alongside other icons. We try to match the style of other text in the status bar (e.g., the
 * network type indicators), and layout the text such that it is tight to its adjacent icons and
 * doesn't wrap to newlines.
 */
@Composable
fun TextIcon(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = textIconTextStyle,
        // 1.dp of y-offset helps align the text's baseline to adjacent icons
        modifier = modifier.wrapContentSize(unbounded = true).offset(y = 1.dp),
    )
}

// displayLargeEmphasized most closely matches the style of the other network type SVG icons based
// on the font variation axes
private val textIconTextStyle
    @Composable
    @ReadOnlyComposable
    get() =
        LocalTextStyle.current.copy(
            fontSize = 15.sp,
            fontFamily = MaterialTheme.typography.displayLargeEmphasized.fontFamily,
            fontStyle = MaterialTheme.typography.displayLargeEmphasized.fontStyle,
            fontWeight = FontWeight(650),
            platformStyle = PlatformTextStyle(includeFontPadding = false),
            lineHeightStyle =
                LineHeightStyle(
                    alignment = LineHeightStyle.Alignment.Center,
                    trim = LineHeightStyle.Trim.Both,
                    mode = LineHeightStyle.Mode.Tight,
                ),
        )
