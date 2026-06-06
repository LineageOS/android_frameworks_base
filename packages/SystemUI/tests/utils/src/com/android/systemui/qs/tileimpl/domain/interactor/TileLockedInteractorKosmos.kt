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

package com.android.systemui.qs.tileimpl.domain.interactor

import com.android.systemui.deviceentry.domain.interactor.deviceUnlockedInteractor
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.qs.tileimpl.data.repository.disallowTileClickLockedRepository
import com.android.systemui.statusbar.policy.keyguardStateController
import org.mockito.kotlin.mock

var Kosmos.tileLockedInteractor by
    Kosmos.Fixture {
        TileLockedInteractor(
            deviceUnlockedInteractor,
            keyguardStateController,
            disallowTileClickLockedRepository,
        )
    }

val Kosmos.mockTileLockedInteractor by Kosmos.Fixture { mock<TileLockedInteractor>() }
