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

package com.android.systemui.shade.domain.interactor

import com.android.app.tracing.coroutines.launchTraced
import com.android.systemui.CoreStartable
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.statusbar.phone.SystemUIDialogManager
import com.android.systemui.util.kotlin.pairwise
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.withContext

/**
 * Dismisses all tracked SystemUI dialogs when the shade is no longer fully expanded (i.e. starts
 * collapsing).
 */
@SysUISingleton
class ShadeDialogDismissInteractor
@Inject
constructor(
    private val dialogManager: SystemUIDialogManager,
    private val shadeInteractor: ShadeInteractor,
    @Background private val coroutineScope: CoroutineScope,
    @Main private val mainDispatcher: CoroutineDispatcher,
) : CoreStartable {
    override fun start() {
        coroutineScope.launchTraced("ShadeDialogDismissInteractor") {
            shadeInteractor.isAnyFullyExpanded.pairwise().collect { (wasExpanded, isExpanded) ->
                if (wasExpanded && !isExpanded) {
                    withContext(mainDispatcher) { dialogManager.dismissAllDialogs() }
                }
            }
        }
    }
}
