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

package com.android.systemui.qs.panels.ui.viewmodel

import com.google.android.msdl.data.model.MSDLToken
import com.google.android.msdl.domain.MSDLPlayer
import javax.inject.Inject

class EditModeHapticsViewModelImpl @Inject constructor(private val msdlPlayer: MSDLPlayer) :
    EditModeHapticsViewModel {
    override fun onResize() {
        msdlPlayer.playToken(MSDLToken.SWIPE_THRESHOLD_INDICATOR)
    }

    override fun onLongPress() {
        msdlPlayer.playToken(MSDLToken.LONG_PRESS)
    }

    override fun onReorder() {
        msdlPlayer.playToken(MSDLToken.DRAG_INDICATOR_DISCRETE)
    }
}
