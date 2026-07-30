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

package com.android.systemui.headline.ui.composable

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.systemui.headline.ui.model.HeadlineFormat
import com.android.systemui.headline.ui.viewmodel.HeadlineViewModel
import com.android.systemui.headline.ui.viewmodel.fakeHeadlineItems

@Composable
@Preview
private fun ExpandedHeadlinePreview() {
    // TODO(b/449675581): Use PlatformTheme {} once it works with previews or provide a new
    // PlatformThemeForPreviews {} composable.
    MaterialTheme { ExpandedHeadlineScreen() }
}

@Composable
fun ExpandedHeadlineScreen() {
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val content: @Composable ColumnScope.() -> Unit = {
            FakeExpandedHeadline(
                rememberViewModel(remember { emptyList() }, format = HeadlineFormat.EXPANDED)
            )
            FakeExpandedHeadline(
                rememberViewModel(
                    remember { fakeHeadlineItems().take(1) },
                    format = HeadlineFormat.EXPANDED,
                )
            )
            FakeExpandedHeadline(
                rememberViewModel(
                    remember { fakeHeadlineItems().take(2) },
                    format = HeadlineFormat.EXPANDED,
                )
            )
            FakeExpandedHeadline(
                rememberViewModel(
                    remember { fakeHeadlineItems().take(3) },
                    format = HeadlineFormat.EXPANDED,
                )
            )
            FakeExpandedHeadline(
                rememberViewModel(
                    remember { fakeHeadlineItems() },
                    format = HeadlineFormat.EXPANDED,
                )
            )
        }

        content()
        WithReversedLayoutDirection { content() }
    }
}

@Composable
fun FakeExpandedHeadline(viewModel: HeadlineViewModel, modifier: Modifier = Modifier) {
    WithHeadlineScrim(viewModel, modifier) {
        val state = rememberExpandedHeadlineState(viewModel)

        ExpandedHeadline(viewModel, state, Modifier.align(Alignment.CenterStart))
    }
}
