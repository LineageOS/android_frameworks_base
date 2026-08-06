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

package com.android.systemui.statusbar.quickactions.calendar.ui.compose

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.dimensionResource
import com.android.compose.animation.scene.ContentScope
import com.android.compose.animation.scene.ElementKey
import com.android.systemui.Flags
import com.android.systemui.compose.modifiers.sysuiResTag
import com.android.systemui.res.R
import com.android.systemui.scene.ui.composable.OverlayPanel
import com.android.systemui.scene.ui.composable.ShadeDimens
import com.android.systemui.scene.ui.composable.VerticalExpandContainer
import com.android.systemui.statusbar.quickactions.calendar.ui.viewmodel.CalendarPopupViewModel
import java.time.LocalDate

private val CalendarPopupPanel = ElementKey("CalendarPopupPanel")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContentScope.CalendarPopup(viewModel: CalendarPopupViewModel, modifier: Modifier = Modifier) {
    val datePickerState = rememberDatePickerState(initialSelectedDate = LocalDate.now())
    val panelSpec = OverlayPanel.rememberPanelExpansionMotion(isFullWidth = false)

    Box(modifier = modifier.sysuiResTag("calendar_popup_panel")) {
        val colors =
            DatePickerDefaults.colors(
                containerColor = OverlayPanel.Colors.panelBackground(transparencyEnabled = false),
                // Ensure sufficient contrast against the custom panel background across all
                // schemes, incl. MONOCHROMATIC (b/520285060, b/537952623).
                // "today" is drawn un-filled on the panel, so use a surface role (dark in
                // light mode for every seed) rather than an accent role.
                todayContentColor = MaterialTheme.colorScheme.onSurface,
                todayDateBorderColor = MaterialTheme.colorScheme.onSurface,
                // Selected day is a filled chip: use the matched primary/onPrimary pair so
                // the text contrasts with its own fill, not the panel.
                selectedDayContainerColor = MaterialTheme.colorScheme.primary,
                selectedDayContentColor = MaterialTheme.colorScheme.onPrimary,
                titleContentColor = MaterialTheme.colorScheme.onSurface,
                headlineContentColor = MaterialTheme.colorScheme.onSurface,
                navigationContentColor = MaterialTheme.colorScheme.onSurface,
                subheadContentColor = MaterialTheme.colorScheme.onSurface,
                yearContentColor = MaterialTheme.colorScheme.onSurface,
                selectedYearContainerColor = MaterialTheme.colorScheme.primary,
                selectedYearContentColor = MaterialTheme.colorScheme.onPrimary,
            )
        VerticalExpandContainer(
            panelElement = CalendarPopupPanel,
            panelSpec = panelSpec,
            panelWidth =
                if (Flags.unifiedShadeDimensions()) {
                    ShadeDimens.Notifications.width
                } else {
                    dimensionResource(R.dimen.overlay_panel_width)
                },
            enableTransparency = false,
            addShadow = viewModel.addShadow,
        ) {
            Surface(color = MaterialTheme.colorScheme.surface) {
                DatePicker(
                    state = datePickerState,
                    showModeToggle = false,
                    title = null,
                    headline = null,
                    colors = colors,
                )
            }
        }
    }
}
