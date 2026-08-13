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

package com.android.systemui.supervision.domain.interactor

import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.supervision.data.repository.SupervisionRepository
import com.android.systemui.supervision.shared.model.LockMode
import com.android.systemui.supervision.shared.model.RestrictionMode
import javax.inject.Inject

/** Interactor that manages the core business logic and state for Supervision mode. */
@SysUISingleton
class SupervisionInteractor @Inject constructor(private val repository: SupervisionRepository) {
    /** Returns true if the device is currently restricted by supervision */
    val isRestricted: Boolean
        get() = repository.restrictionMode != RestrictionMode.NONE

    /**
     * The current active supervision restriction mode (e.g. WAKE, BREAK, DAILY_LIMIT, SCHOOL_TIME,
     * NONE).
     */
    var restrictionMode: RestrictionMode
        get() = repository.restrictionMode
        set(value) {
            repository.restrictionMode = value
        }

    /** The current lock mode enforced on the device (e.g. HARD_LOCK, SOFT_LOCK). */
    var lockMode: LockMode
        get() = repository.lockMode
        set(value) {
            repository.lockMode = value
        }
}
