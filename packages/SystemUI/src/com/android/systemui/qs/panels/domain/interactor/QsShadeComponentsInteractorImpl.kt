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

package com.android.systemui.qs.panels.domain.interactor

import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.log.LogBuffer
import com.android.systemui.log.core.LogLevel
import com.android.systemui.qs.panels.data.repository.DefaultQsShadeComponentsRepository
import com.android.systemui.qs.panels.shared.flags.QsLayoutMode
import com.android.systemui.qs.panels.shared.model.PanelsLog
import com.android.systemui.qs.panels.shared.model.QsShadeComponent
import com.android.systemui.qs.panels.shared.model.QsShadeComponentOrdering
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn

@SysUISingleton
class QsShadeComponentsInteractorImpl
@Inject
constructor(
    private val defaultQsShadeComponentsRepository: DefaultQsShadeComponentsRepository,
    private val preferencesInteractor: QSPreferencesInteractor,
    @PanelsLog private val logBuffer: LogBuffer,
    @Background private val backgroundScope: CoroutineScope,
) : QsShadeComponentsInteractor {

    /** [QsShadeComponent]s for single shade. */
    override val qsSingleShadeComponents: StateFlow<QsShadeComponentOrdering> =
        preferencesInteractor.qsSingleShadeComponents
            .distinctUntilChanged()
            .onEach { logChange(LOG_BUFFER_SINGLE_SHADE_ORDERING_CHANGE_TAG, it) }
            .stateIn(
                scope = backgroundScope,
                started = SharingStarted.WhileSubscribed(),
                initialValue = defaultQsShadeComponentsRepository.defaultSingleShadeComponents,
            )

    /** [QsShadeComponent]s for dual shade. */
    override val qsDualShadeComponents: StateFlow<QsShadeComponentOrdering> =
        preferencesInteractor.qsDualShadeComponents
            .distinctUntilChanged()
            .onEach { logChange(LOG_BUFFER_DUAL_SHADE_ORDERING_CHANGE_TAG, it) }
            .stateIn(
                scope = backgroundScope,
                started = SharingStarted.WhileSubscribed(),
                initialValue = defaultQsShadeComponentsRepository.defaultDualShadeComponents,
            )

    /** Set [QsShadeComponent]s for single shade. */
    override fun setQsSingleShadeComponents(ordering: QsShadeComponentOrdering) {
        if (!QsLayoutMode.isEnabled) return
        preferencesInteractor.setQsSingleShadeComponents(ordering)
    }

    /** Set [QsShadeComponent]s for dual shade. */
    override fun setQsDualShadeComponents(ordering: QsShadeComponentOrdering) {
        if (!QsLayoutMode.isEnabled) return
        preferencesInteractor.setQsDualShadeComponents(ordering)
    }

    /** Reset all [QsShadeComponent]s to default. */
    override fun resetAllToDefault() {
        if (!QsLayoutMode.isEnabled) return

        preferencesInteractor.setQsDualShadeComponents(
            defaultQsShadeComponentsRepository.defaultDualShadeComponents
        )
        preferencesInteractor.setQsSingleShadeComponents(
            defaultQsShadeComponentsRepository.defaultSingleShadeComponents
        )
    }

    private fun logChange(tag: String, ordering: QsShadeComponentOrdering) {
        logBuffer.log(
            tag,
            LogLevel.DEBUG,
            { str1 = ordering.toString() },
            { "Shade components ordering change: $str1" },
        )
    }

    private companion object {
        const val LOG_BUFFER_SINGLE_SHADE_ORDERING_CHANGE_TAG = "SingleShadeOrderingChange"
        const val LOG_BUFFER_DUAL_SHADE_ORDERING_CHANGE_TAG = "DualShadeOrderingChange"
    }
}
