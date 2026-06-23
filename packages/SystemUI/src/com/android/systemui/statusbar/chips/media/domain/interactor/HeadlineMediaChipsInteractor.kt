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

package com.android.systemui.statusbar.chips.media.domain.interactor

import com.android.internal.logging.InstanceId
import com.android.systemui.KairosActivatable
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.headline.shared.HeadlineUmo
import com.android.systemui.kairos.BuildSpec
import com.android.systemui.kairos.Events
import com.android.systemui.kairos.Incremental
import com.android.systemui.kairos.State
import com.android.systemui.kairos.asyncEvent
import com.android.systemui.kairos.buildSpec
import com.android.systemui.media.remedia.domain.interactor.MediaInteractor
import com.android.systemui.media.remedia.domain.model.MediaSessionModel
import com.android.systemui.notifications.visualalerts.shared.PinnedStatus
import com.android.systemui.statusbar.notification.domain.interactor.HeadsUpNotificationInteractor
import com.android.systemui.statusbar.notification.domain.interactor.HeadsUpRowInteractor
import com.android.systemui.util.collection.kairos.associateIncrementally
import com.android.systemui.util.compose.state.SnapshotFlowBuilder
import com.android.systemui.util.lifecycle.kairos.BaseKairosActivatableWithBuilder
import dagger.Binds
import dagger.multibindings.IntoSet
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** Interactor for handling interactions with media chips in the Headline. */
@SysUISingleton
class HeadlineMediaChipsInteractor
@Inject
constructor(
    headsUpInteractor: HeadsUpNotificationInteractor,
    @Background snapshotFlowBuilder: SnapshotFlowBuilder,
    mediaInteractor: MediaInteractor,
    @param:Main private val mainDispatcher: CoroutineDispatcher,
) : BaseKairosActivatableWithBuilder() {

    private val mediaSessions: Flow<List<MediaSessionModel>> =
        if (HeadlineUmo.isEnabled) {
            snapshotFlowBuilder.snapshotFlow { mediaInteractor.sessions.filter { it.isActive } }
        } else {
            flowOf(emptyList())
        }

    /**
     * The current active media chips in the Headline.
     *
     * This [incremental state][Incremental] updates whenever new chips appear or disappear. Updates
     * to a chip that has already appeared are accessed via the [MediaChipInteractor] associated
     * with the session's [InstanceId] inside of this map.
     */
    val chipsById: Incremental<InstanceId, MediaChipInteractor> =
        builder.buildIncremental {
            mediaSessions
                .toState(emptyList())
                // [mediaSessions] emits an entirely new list whenever anything changes.
                // associateIncrementally will automatically coalesce updates to the same key.
                .associateIncrementally(extractKey = { it.key }) { session: State<MediaSessionModel>
                    ->
                    MediaChipInteractor(session, headsUpInteractor, mainDispatcher)
                }
                .applyStateful()
        }

    /** Interactor for an individual media chip in the Headline. */
    class MediaChipInteractor(
        val session: State<MediaSessionModel>,
        private val headsUpInteractor: HeadsUpNotificationInteractor,
        private val mainDispatcher: CoroutineDispatcher,
    ) {

        /**
         * Displays media controls for the [session] as a heads-up alert, and returns an [Events]
         * that emits once the alert has completed.
         */
        fun showMediaAlert(): BuildSpec<Events<Unit>> = buildSpec {
            val session = session.sample()
            asyncEvent { showMediaAlert(session) }
        }

        /**
         * Shows a media heads-up alert for [session], and suspends until the alert ends naturally.
         * If canceled, the alert will be dismissed.
         */
        private suspend fun showMediaAlert(session: MediaSessionModel) {
            withContext(mainDispatcher) {
                val alert = headsUpInteractor.showMediaAlert(session)
                try {
                    // wait for the alert to appear (heads-up manager might have something else
                    // queued)
                    alert.isShowing.first { it }
                    // once it has appeared, wait for the alert to disappear.
                    alert.isShowing.first { !it }
                } finally {
                    alert.dismissImmediately()
                }
            }
        }
    }

    @dagger.Module
    interface Module {
        @Binds @IntoSet fun kairosActivatable(impl: HeadlineMediaChipsInteractor): KairosActivatable
    }
}

private val HeadsUpRowInteractor.isShowing: Flow<Boolean>
    get() = pinnedStatus.map { it != PinnedStatus.NotPinned }.distinctUntilChanged()
