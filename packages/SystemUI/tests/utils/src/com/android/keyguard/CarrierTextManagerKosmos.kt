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

package com.android.keyguard

import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.Kosmos.Fixture
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

val Kosmos.carrierTextManager: CarrierTextManager by Fixture { mock<CarrierTextManager>() }

val Kosmos.carrierTextManagerBuilder: CarrierTextManager.Builder by Fixture {
    mock<CarrierTextManager.Builder>().also {
        whenever(it.setShowAirplaneMode(any())).thenReturn(it)
        whenever(it.setShowMissingSim(any())).thenReturn(it)
        whenever(it.setDebugLocationString(anyOrNull())).thenReturn(it)
        whenever(it.build()).thenReturn(carrierTextManager)
    }
}
