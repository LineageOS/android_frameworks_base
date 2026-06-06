/*
 * Copyright (C) 2025 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.systemui.statusbar.systemstatusicons.connecteddisplay.ui.viewmodel

import android.content.testableContext
import com.android.systemui.display.domain.interactor.connectedDisplayInteractor
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.testScope
import com.android.systemui.lifecycle.activateIn

val Kosmos.connectedDisplayIconViewModel: ConnectedDisplayIconViewModel by
    Kosmos.Fixture {
        ConnectedDisplayIconViewModel(
                context = testableContext,
                interactor = connectedDisplayInteractor,
            )
            .apply { activateIn(testScope) }
    }
