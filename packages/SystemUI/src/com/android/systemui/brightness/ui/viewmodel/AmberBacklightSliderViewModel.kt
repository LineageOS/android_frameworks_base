/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.brightness.ui.viewmodel

import androidx.compose.runtime.getValue
import com.android.systemui.brightness.domain.interactor.AmberBacklightInteractor
import com.android.systemui.haptics.slider.compose.ui.SliderHapticsViewModel
import com.android.systemui.lifecycle.HydratedActivatable
import javax.inject.Inject
import kotlinx.coroutines.channels.Channel

class AmberBacklightSliderViewModel
@Inject
constructor(
    private val interactor: AmberBacklightInteractor,
    val hapticsViewModelFactory: SliderHapticsViewModel.Factory,
) : HydratedActivatable() {

    val isVisible: Boolean = interactor.isAvailable

    val amberRate by interactor.amberRate.hydratedStateOf(0)

    val valueRange = 0..AmberBacklightInteractor.MAX_RATE

    private val pendingAmberRate = Channel<Int>(Channel.CONFLATED)

    fun onAmberRateChange(amberRate: Int) {
        pendingAmberRate.trySend(amberRate)
    }

    override suspend fun onActivated() {
        for (amberRate in pendingAmberRate) {
            interactor.setAmberRate(amberRate)
        }
    }
}
