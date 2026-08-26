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
package com.android.systemui.supervision.ui.viewmodel

import androidx.annotation.RawRes
import com.android.systemui.deviceentry.domain.interactor.DeviceEntryInteractor
import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.res.R
import com.android.systemui.supervision.domain.interactor.SupervisionInteractor
import com.android.systemui.supervision.shared.model.LockMode
import com.android.systemui.supervision.shared.model.RestrictionMode
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject

class SupervisionViewModel
@AssistedInject
constructor(
    private val supervisionInteractor: SupervisionInteractor,
    private val deviceEntryInteractor: DeviceEntryInteractor,
) : HydratedActivatable() {

    val restrictedMode: RestrictionMode
        get() = supervisionInteractor.restrictionMode

    val lockMode: LockMode
        get() = supervisionInteractor.lockMode

    @get:RawRes
    val lottieResId: Int?
        get() =
            when (restrictedMode) {
                RestrictionMode.DAILY_LIMIT -> R.raw.supervision_wake
                RestrictionMode.SCHOOL_TIME -> R.raw.supervision_school_time
                RestrictionMode.BREAK -> R.raw.supervision_break
                RestrictionMode.DOWNTIME -> R.raw.supervision_downtime
                else -> null
            }

    fun onUnlockClicked() {
        // TODO: b/517612945 - Wire "unlock" button to launch
        // createConfirmSupervisionCredentialIntent
        supervisionInteractor.restrictionMode = RestrictionMode.NONE
        deviceEntryInteractor.attemptDeviceEntry(loggingReason = "dismissing supervision")
    }

    @AssistedFactory
    interface Factory {
        fun create(): SupervisionViewModel
    }
}
