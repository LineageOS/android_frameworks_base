/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.brightness.ui.viewmodel

import com.android.systemui.brightness.domain.interactor.amberBacklightInteractor
import com.android.systemui.haptics.slider.sliderHapticsViewModelFactory
import com.android.systemui.kosmos.Kosmos

val Kosmos.amberBacklightSliderViewModel by
    Kosmos.Fixture {
        AmberBacklightSliderViewModel(amberBacklightInteractor, sliderHapticsViewModelFactory)
    }
