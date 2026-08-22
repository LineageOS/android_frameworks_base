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

package com.android.systemui.keyguard.shared.model

import android.app.DreamManager
import android.service.dreams.DreamService
import com.android.internal.policy.IKeyguardService
import com.android.systemui.keyguard.data.repository.KeyguardOcclusionRepository
import com.android.systemui.log.table.Diffable
import com.android.systemui.log.table.TableRowLogger
import com.android.systemui.scene.shared.model.Scenes

/**
 * Models whether a [DreamService] is running, whether the dream overlay is active, and the reason
 * why the dream started.
 *
 * This signal originates from [DreamManager] via [IKeyguardService.onDreamingStarted] and indicates
 * the lifecycle of the background dream service.
 *
 * **Note:** This is distinct from tracking whether a dream **activity** is showing on top of the
 * task stack. The visible dream activity state is tracked separately by
 * [KeyguardOcclusionRepository].
 *
 * Any logic that tracks or responds to visible user state (such as [Scenes.Dream]) should rely on
 * the activity state, rather than this service state.
 */
data class DreamingModel(
    /** Whether a dream **service** is running. This doesn't necessarily map to a dream activity. */
    val isDreaming: Boolean = false,
    /** Whether the dream overlay service is currently active. */
    val isOverlayActive: Boolean = false,
    /**
     * The reason why the dream started. Updated whenever dreaming starts and preserved when
     * dreaming stops.
     */
    val lastStartReason: DreamStartReason = DreamStartReason.UNKNOWN,
) : Diffable<DreamingModel> {

    /** True if either the dream service is running or the dream overlay is active. */
    val isAnyDreaming: Boolean
        get() = isDreaming || isOverlayActive

    override fun logDiffs(prevVal: DreamingModel, row: TableRowLogger) {
        if (prevVal.isDreaming != isDreaming) {
            row.logChange(columnName = "isDreaming", value = isDreaming)
        }
        if (prevVal.isOverlayActive != isOverlayActive) {
            row.logChange(columnName = "isOverlayActive", value = isOverlayActive)
        }
        if (prevVal.lastStartReason != lastStartReason) {
            row.logChange(columnName = "lastStartReason", value = lastStartReason.name)
        }
    }
}
