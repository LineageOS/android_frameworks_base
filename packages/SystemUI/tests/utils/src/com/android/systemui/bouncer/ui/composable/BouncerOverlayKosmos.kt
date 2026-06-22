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

package com.android.systemui.bouncer.ui.composable

import com.android.systemui.bouncer.ui.viewmodel.bouncerOverlayContentViewModelFactory
import com.android.systemui.bouncer.ui.viewmodel.bouncerUserActionsViewModelFactory
import com.android.systemui.bouncer.ui.viewmodel.faceAuthRetryButtonViewModelFactory
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.Kosmos.Fixture
import com.android.systemui.statusbar.phone.systemUIDialogDotFactory

val Kosmos.bouncerOverlay by Fixture {
    BouncerOverlay(
        actionsViewModelFactory = bouncerUserActionsViewModelFactory,
        contentViewModelFactory = bouncerOverlayContentViewModelFactory,
        dialogFactory = systemUIDialogDotFactory,
        faceAuthRetryButtonViewModelFactory = faceAuthRetryButtonViewModelFactory,
    )
}
