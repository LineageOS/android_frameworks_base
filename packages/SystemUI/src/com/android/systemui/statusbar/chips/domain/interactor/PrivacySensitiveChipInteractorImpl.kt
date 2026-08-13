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

package com.android.systemui.statusbar.chips.domain.interactor

import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.statusbar.chips.casttootherdevice.domain.interactor.MediaRouterChipInteractor
import com.android.systemui.statusbar.chips.mediaprojection.domain.interactor.MediaProjectionChipInteractor
import com.android.systemui.statusbar.chips.screenrecord.domain.interactor.ScreenRecordChipInteractor
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

@SysUISingleton
class PrivacySensitiveChipInteractorImpl
@Inject
constructor(
    @Application scope: CoroutineScope,
    screenRecordChipInteractor: ScreenRecordChipInteractor,
    mediaRouterChipInteractor: MediaRouterChipInteractor,
    mediaProjectionChipInteractor: MediaProjectionChipInteractor,
) : PrivacySensitiveChipInteractor {

    override val hasPrivacySensitiveChip: StateFlow<Boolean> =
        combine(
                screenRecordChipInteractor.screenRecordState,
                mediaRouterChipInteractor.mediaRouterCastingState,
                mediaProjectionChipInteractor.projection,
            ) { screenRecord, mediaRouter, projection ->
                screenRecord.isPrivacySensitive ||
                    mediaRouter.isPrivacySensitive ||
                    projection.isPrivacySensitive
            }
            .stateIn(scope, SharingStarted.WhileSubscribed(), false)
}
