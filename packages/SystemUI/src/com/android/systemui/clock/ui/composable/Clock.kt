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

package com.android.systemui.clock.ui.composable

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.em
import com.android.systemui.clock.ui.viewmodel.ClockTexts
import com.android.systemui.clock.ui.viewmodel.ClockViewModel

private const val SMALL_AM_PM_SCALE = 0.7f

/** Composable for the clock UI that is shown on the top left of the status bar and the shade. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun Clock(
    clockViewModel: ClockViewModel,
    textColor: Color,
    modifier: Modifier = Modifier,
    textStyle: TextStyle = MaterialTheme.typography.bodyMediumEmphasized,
) {
    Text(
        text = clockViewModel.clockTexts.toAnnotatedString(),
        color = textColor,
        style = textStyle,
        maxLines = 1,
        softWrap = false,
        modifier = modifier,
    )
}

private fun ClockTexts.toAnnotatedString(): AnnotatedString {
    if (smallSuffixLength == 0) {
        return AnnotatedString(clockText)
    }
    val smallStart = clockText.length - smallSuffixLength
    return buildAnnotatedString {
        append(clockText.substring(0, smallStart))
        withStyle(SpanStyle(fontSize = SMALL_AM_PM_SCALE.em)) {
            append(clockText.substring(smallStart))
        }
    }
}
