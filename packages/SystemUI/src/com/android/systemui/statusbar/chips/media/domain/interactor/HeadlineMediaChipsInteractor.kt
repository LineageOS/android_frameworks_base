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

import android.util.IndentingPrintWriter
import com.android.internal.logging.InstanceId
import com.android.systemui.KairosActivatable
import com.android.systemui.animation.Expandable
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.dump.DumpManager
import com.android.systemui.dump.util.Printable
import com.android.systemui.dump.util.PrintableRegistry
import com.android.systemui.dump.util.asDumpable
import com.android.systemui.dump.util.kairos.registerNestedPrintableState
import com.android.systemui.dump.util.kairos.registerPrintableState
import com.android.systemui.dump.util.printNested
import com.android.systemui.dump.util.printSection
import com.android.systemui.dump.util.println
import com.android.systemui.headline.shared.HeadlineUmo
import com.android.systemui.kairos.BuildScope
import com.android.systemui.kairos.ConflatedMutableEvents
import com.android.systemui.kairos.EventsLoop
import com.android.systemui.kairos.Incremental
import com.android.systemui.kairos.State
import com.android.systemui.kairos.asyncEvent
import com.android.systemui.kairos.buildSpec
import com.android.systemui.kairos.combine
import com.android.systemui.kairos.emptyEvents
import com.android.systemui.kairos.flattenStateIncrementally
import com.android.systemui.kairos.map
import com.android.systemui.kairos.mapCheap
import com.android.systemui.kairos.mergeWith
import com.android.systemui.kairos.stateOf
import com.android.systemui.kairos.switchEvents
import com.android.systemui.media.remedia.domain.interactor.MediaInteractor
import com.android.systemui.media.remedia.domain.model.MediaSessionModel
import com.android.systemui.media.remedia.shared.model.MediaAppIconModel
import com.android.systemui.media.remedia.shared.model.MediaSessionState
import com.android.systemui.notifications.visualalerts.shared.PinnedStatus
import com.android.systemui.statusbar.notification.domain.interactor.HeadsUpNotificationInteractor
import com.android.systemui.statusbar.notification.domain.interactor.HeadsUpRowInteractor
import com.android.systemui.util.collection.kairos.associateIncrementally
import com.android.systemui.util.compose.state.SnapshotFlowBuilder
import com.android.systemui.util.lifecycle.kairos.BaseKairosActivatableWithBuilder
import dagger.Binds
import dagger.multibindings.IntoSet
import javax.inject.Inject
import kotlin.collections.emptyList
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** Interactor for handling interactions with media chips in the Headline. */
@SysUISingleton
class HeadlineMediaChipsInteractor
@Inject
constructor(
    private val headsUpInteractor: HeadsUpNotificationInteractor,
    private val mediaInteractor: MediaInteractor,
    dumpManager: DumpManager,
    @Background snapshotFlowBuilder: SnapshotFlowBuilder,
    @param:Main private val mainDispatcher: CoroutineDispatcher,
) : BaseKairosActivatableWithBuilder() {
    private val printableRegistry =
        PrintableRegistry().also {
            dumpManager.registerNormalDumpable(this::class.simpleName!!, it.asDumpable())
        }

    private val mediaSessions: State<List<MediaSessionData>> =
        if (HeadlineUmo.isEnabled) {
            builder.buildState {
                snapshotFlowBuilder
                    .snapshotFlow {
                        mediaInteractor.sessions.mapNotNull {
                            if (it.isActive) extractData(it) else null
                        }
                    }
                    .distinctUntilChanged()
                    .toState(emptyList())
            }
        } else {
            stateOf(emptyList())
        }

    /** The order of the media chips in the Headline. Ids correspond to entries in [chipsById]. */
    val orderedChipIds: State<List<InstanceId>> = mediaSessions.map {
        it.map { session -> session.id }
    }

    /**
     * The current active media chips in the Headline.
     *
     * This [incremental state][Incremental] updates whenever new chips appear or disappear. Updates
     * to a chip that has already appeared are accessed via the [MediaChipInteractor] associated
     * with the session's [InstanceId] inside of this map.
     */
    val chipsById: Incremental<InstanceId, State<MediaChipInteractor>> = builder.buildIncremental {
        mediaSessions
            .also { registerPrintableState(it, printableRegistry, "mediaSessions") }
            // [mediaSessions] emits an entirely new list whenever anything changes.
            // associateIncrementally will automatically coalesce updates to the same key.
            .associateIncrementally(
                extractKey = { it.id },
                initializeValue = { key, session ->
                    // Stand up a BuildScope for the lifetime of each session, alive for as long
                    // as the session is in [mediaSession] (via "applyLatestSpecForKey" below)
                    buildSpec { activeMediaSession(key, session) }
                },
            )
            .applyStateful()
            .applyLatestSpecForKey()
            // Register to be dumped
            .also { chipsById ->
                registerNestedPrintableState(
                    chipsById.flattenStateIncrementally().map { interactorsByKey ->
                        Printable {
                            for ((key, interactor) in interactorsByKey) {
                                printNested("$key", interactor)
                            }
                        }
                    },
                    printableRegistry,
                    "chipsById",
                )
            }
    }

    private fun extractData(model: MediaSessionModel) =
        MediaSessionData(
            id = model.key,
            background = model.background,
            appIconModel = model.appIconModel,
            state = model.state,
            uid = model.uid,
            contentDescription = model.contentDescription,
        )

    private fun BuildScope.activeMediaSession(
        key: InstanceId,
        session: State<MediaSessionData>,
    ): State<MediaChipInteractorImpl> {
        // Emits when a heads-up alert is requested.
        val hunShowEvents = ConflatedMutableEvents<Unit>()
        // Emits when the heads-up alert disappears (see below).
        var hunDisappearEvents by EventsLoop<Unit>()
        // Tracks whether the heads-up alert is visible, based on the appear/disappear events above.
        val hunVisible: State<Boolean> =
            hunShowEvents
                .mapCheap { true }
                .mergeWith(hunDisappearEvents.mapCheap { false })
                .holdState(false)
        hunDisappearEvents =
            hunVisible
                .mapLatestBuild { visible ->
                    // when the heads-up alert is visible, show the media alert and return its
                    // completion event.
                    if (visible) asyncEvent { showMediaAlert(key) } else emptyEvents
                }
                // switch-in the completion event for the current alert, if present
                .switchEvents()
        return session.combine(hunVisible) { session, hunShowing ->
            MediaChipInteractorImpl(session, hunShowEvents, hunShowing)
        }
    }

    private suspend fun showMediaAlert(sessionId: InstanceId) {
        withContext(mainDispatcher) {
            val alert = headsUpInteractor.showMediaAlert(sessionId)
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

    /** Interactor for an individual media chip in the Headline. */
    interface MediaChipInteractor {
        /** @see MediaSessionModel.key */
        val sessionId: InstanceId
        /** @see MediaSessionModel.appIconModel */
        val appIconModel: MediaAppIconModel
        /** @see MediaSessionModel.background */
        val background: Icon?
        /** @see MediaSessionModel.state */
        val state: MediaSessionState
        /** @see MediaSessionModel.uid */
        val uid: Int
        /** @see MediaSessionModel.contentDescription */
        val contentDescription: String

        /** Shows a media heads-up alert. */
        fun showMediaAlert()

        /** Shows the application associated with this chip's media session. */
        fun showApplication(expandable: Expandable?)
    }

    private inner class MediaChipInteractorImpl(
        private val session: MediaSessionData,
        private val hunEvents: ConflatedMutableEvents<Unit>,
        private val headsUpShowing: Boolean,
    ) : MediaChipInteractor, Printable {
        override val sessionId: InstanceId
            get() = session.id

        override val background: Icon?
            get() = session.background

        override val appIconModel: MediaAppIconModel
            get() = session.appIconModel

        override val state: MediaSessionState
            get() = session.state

        override val uid: Int
            get() = session.uid

        override val contentDescription: String
            get() = session.contentDescription

        override fun showMediaAlert() {
            hunEvents.emit(Unit)
        }

        override fun showApplication(expandable: Expandable?) {
            mediaInteractor.sessions
                .firstOrNull { it.key == session.id }
                ?.onClick
                ?.invoke(expandable)
        }

        override fun IndentingPrintWriter.print() {
            printSection("MediaChipInteractorImpl") {
                println("session", session)
                println("headsUpShowing", headsUpShowing)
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

/** Subset of [MediaSessionModel][MediaSessionModel] used by headline media chips. */
private data class MediaSessionData(
    val id: InstanceId,
    val background: Icon?,
    val appIconModel: MediaAppIconModel,
    val state: MediaSessionState,
    val uid: Int,
    val contentDescription: String,
)
