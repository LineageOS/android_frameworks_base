/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.systemui.statusbar.phone

import android.content.applicationContext
import com.android.systemui.animation.dialogTransitionAnimator
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.model.sysuiStateInteractor
import com.android.systemui.statusbar.policy.configurationController
import com.android.systemui.window.domain.interactor.windowRootViewBlurInteractor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.mockito.kotlin.mock

var Kosmos.systemUIDialogFactory: SystemUIDialogFactory by Kosmos.Fixture {
    SystemUIDialogFactory(
        applicationContext,
        systemUIDialogManager,
        systemUIDialogDismissReceiverFactory,
        dialogTransitionAnimator,
        windowRootViewBlurInteractor,
    )
}

val Kosmos.mockSystemUIDialogFactory: SystemUIDialog.Factory by Kosmos.Fixture {
    mock<SystemUIDialog.Factory>()
}

val Kosmos.systemUIDialogDismissReceiverFactory: SystemUIDialog.DismissReceiver.Factory by Kosmos
    .Fixture {
        SystemUIDialog.DismissReceiver.Factory { _, _ -> mock<SystemUIDialog.DismissReceiver>() }
    }

val Kosmos.systemUIDialogDotFactory by Kosmos.Fixture {
    SystemUIDialog.Factory(
        applicationContext,
        systemUIDialogManager,
        systemUIDialogDismissReceiverFactory,
        dialogTransitionAnimator,
        windowRootViewBlurInteractor,
    )
}

val Kosmos.systemUIBottomSheetDialogFactory by Kosmos.Fixture {
    SystemUIBottomSheetDialog.Factory(
        applicationContext,
        CoroutineScope(Dispatchers.Main.immediate),
        {
            SystemUIBottomSheetDialog.WindowLayout.LimitedEdgeToEdge(
                applicationContext,
                configurationController,
            )
        },
        configurationController,
        systemUIDialogManager,
        sysuiStateInteractor,
    )
}
