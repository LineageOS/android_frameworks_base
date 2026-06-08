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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.android.compose.animation.scene.ContentScope
import com.android.compose.animation.scene.ElementKey
import com.android.systemui.compose.modifiers.sysuiResTag
import com.android.systemui.scene.ui.composable.OverlayPanel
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
        val dateFormatter = remember { DatePickerDefaults.dateFormatter() }
        val colors =
            DatePickerDefaults.colors(
                containerColor = OverlayPanel.Colors.panelBackground(transparencyEnabled = false),
                // Override colors to ensure sufficient contrast against the custom panel background
                // (b/520285060).
                todayContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                todayDateBorderColor = MaterialTheme.colorScheme.onPrimaryContainer,
                selectedDayContainerColor = MaterialTheme.colorScheme.onPrimaryContainer,
                selectedDayContentColor = MaterialTheme.colorScheme.onPrimary,
                titleContentColor = MaterialTheme.colorScheme.onSurface,
                headlineContentColor = MaterialTheme.colorScheme.onSurface,
                navigationContentColor = MaterialTheme.colorScheme.onSurface,
                subheadContentColor = MaterialTheme.colorScheme.onSurface,
                yearContentColor = MaterialTheme.colorScheme.onSurface,
                selectedYearContainerColor = MaterialTheme.colorScheme.onPrimaryContainer,
                selectedYearContentColor = MaterialTheme.colorScheme.onPrimary,
            )
        VerticalExpandContainer(
            panelElement = CalendarPopupPanel,
            panelSpec = panelSpec,
            enableTransparency = false,
            // Shadow should not be added to the container because it causes the drop shadow to
            // linger after the window disappears, leaving a weird halo.
            addShadow = false,
        ) {
            Surface(color = MaterialTheme.colorScheme.surface) {
                DatePicker(
                    state = datePickerState,
                    showModeToggle = false,
                    title = null,
                    headline = {
                        DatePickerDefaults.DatePickerHeadline(
                            selectedDateMillis = datePickerState.selectedDateMillis,
                            displayMode = datePickerState.displayMode,
                            dateFormatter = dateFormatter,
                            contentColor = colors.headlineContentColor,
                            modifier =
                                Modifier.padding(
                                    PaddingValues(
                                        start = 24.dp,
                                        end = 12.dp,
                                        top = 16.dp,
                                        bottom = 12.dp,
                                    )
                                ),
                        )
                    },
                    colors = colors,
                )
            }
        }
    }
}
