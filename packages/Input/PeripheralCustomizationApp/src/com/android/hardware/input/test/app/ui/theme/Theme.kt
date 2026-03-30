/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.hardware.input.test.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.colorResource
import com.android.hardware.input.test.app.R

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val colorScheme =
        darkColorScheme(
            primary = colorResource(R.color.button_accent),
            background = colorResource(R.color.app_background),
            surface = colorResource(R.color.surface_header),
            onBackground = colorResource(R.color.text_primary),
            onSurface = colorResource(R.color.text_primary),
        )

    MaterialTheme(colorScheme = colorScheme, content = content)
}
