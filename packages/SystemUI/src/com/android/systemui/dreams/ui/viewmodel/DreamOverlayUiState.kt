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

package com.android.systemui.dreams.ui.viewmodel

/**
 * UI State for the DreamOverlay.
 *
 * This class contains all the properties that dictate how the Dream Overlay UI looks and behaves at
 * any given moment.
 */
data class DreamOverlayUiState(
    val isBouncerAnimating: Boolean = false,
    val isAnyBouncerShowing: Boolean = false,
    val burnInTranslationX: Int = 0,
    val burnInTranslationY: Int = 0,
    val bouncerShowAmount: Float = 0f,
    val shouldShowComplications: Boolean = false,
    val availableComplicationTypes: Int = 0,
    val overlayAlpha: Float = 1.0f,
)
