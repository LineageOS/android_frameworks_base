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

package com.android.systemui.statusbar.systemstatusicons.domain.interactor

import android.content.Context
import com.android.internal.R
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.shade.domain.interactor.PrivacyChipInteractor
import com.android.systemui.shade.domain.interactor.ShadeModeInteractor
import com.android.systemui.shade.shared.model.ShadeMode
import com.android.systemui.statusbar.pipeline.mobile.domain.interactor.MobileIconsInteractor
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** Interactor for managing the status icon blocklist specifically for the Shade Header. */
sealed class ShadeHeaderStatusIconBlocklistInteractor(
    protected val context: Context,
    protected val scope: CoroutineScope,
    protected val mobileIconsInteractor: MobileIconsInteractor,
) : SystemStatusIconBlocklistInteractor {

    protected val mobileSlots =
        setOf(
            context.getString(R.string.status_bar_mobile),
            context.getString(R.string.status_bar_stacked_mobile),
        )

    @SysUISingleton
    class Collapsed
    @Inject
    constructor(
        @Application context: Context,
        @Background scope: CoroutineScope,
        shadeModeInteractor: ShadeModeInteractor,
        mobileIconsInteractor: MobileIconsInteractor,
    ) : ShadeHeaderStatusIconBlocklistInteractor(context, scope, mobileIconsInteractor) {

        override val blockedIconSlots: StateFlow<Set<String>> =
            combine(
                    shadeModeInteractor.shadeModeFlow.map { it is ShadeMode.Split },
                    mobileIconsInteractor.isSingleCarrier,
                ) { isSplitShade, isSingleCarrier ->
                    if (isSplitShade && !isSingleCarrier) {
                        mobileSlots
                    } else {
                        emptySet()
                    }
                }
                .stateIn(scope, SharingStarted.WhileSubscribed(), emptySet())
    }

    @SysUISingleton
    class Expanded
    @Inject
    constructor(
        @Application context: Context,
        @Background scope: CoroutineScope,
        mobileIconsInteractor: MobileIconsInteractor,
        privacyChipInteractor: PrivacyChipInteractor,
    ) : ShadeHeaderStatusIconBlocklistInteractor(context, scope, mobileIconsInteractor) {

        override val blockedIconSlots: StateFlow<Set<String>> =
            combine(
                    mobileIconsInteractor.isSingleCarrier,
                    privacyChipInteractor.privacyItems.map { it.isNotEmpty() },
                ) { isSingleCarrier, isPrivacyChipVisible ->
                    if (!isSingleCarrier && !isPrivacyChipVisible) {
                        mobileSlots
                    } else {
                        emptySet()
                    }
                }
                .stateIn(scope, SharingStarted.WhileSubscribed(), emptySet())
    }
}
