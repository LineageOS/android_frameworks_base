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
import com.android.systemui.animation.SharedContainerTransitionAnimator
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
import com.android.systemui.headline.shared.StatusBarHeadline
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
import com.android.systemui.kairos.mergeWith
import com.android.systemui.kairos.stateOf
import com.android.systemui.kairos.switchEvents
import com.android.systemui.kairos.util.Maybe
import com.android.systemui.kairos.util.isPresent
import com.android.systemui.kairos.util.map
import com.android.systemui.kairos.util.maybeOf
import com.android.systemui.kairos.util.orElse
import com.android.systemui.media.remedia.domain.interactor.MediaInteractor
import com.android.systemui.media.remedia.domain.model.MediaSessionModel
import com.android.systemui.media.remedia.shared.model.MediaAppIconModel
import com.android.systemui.media.remedia.shared.model.MediaSessionState
import com.android.systemui.notifications.visualalerts.shared.PinnedStatus
import com.android.systemui.statusbar.notification.domain.interactor.HeadsUpNotificationInteractor
import com.android.systemui.statusbar.notification.domain.interactor.HeadsUpRowInteractor
import com.android.systemui.statusbar.notification.headsup.AlertingMediaEntryImpl
import com.android.systemui.util.collection.kairos.associateIncrementally
import com.android.systemui.util.compose.state.SnapshotFlowBuilder
import com.android.systemui.util.lifecycle.kairos.BaseKairosActivatableWithBuilder
import dagger.Binds
import dagger.multibindings.IntoSet
import javax.inject.Inject
import kotlin.collections.emptyList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Interactor for handling interactions with media chips in the Headline. */
@SysUISingleton
class HeadlineMediaChipsInteractor
@Inject
constructor(
    private val headsUpInteractor: HeadsUpNotificationInteractor,
    private val mediaInteractor: MediaInteractor,
    private val sharedContainerTransitionAnimator: SharedContainerTransitionAnimator,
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
        // Emits when a heads-up alert is requested (carrying optional origin expandable
        // to pass status bar chip view bounds to animation controller).
        val hunShowEvents = ConflatedMutableEvents<Expandable?>()
        // Emits when the heads-up alert disappears.
        var hunDisappearEvents by EventsLoop<Unit>()
        // Tracks whether the hun is requested via chip tap and visible:
        //   Maybe.present(expandable) -> hun visible, with optional expandable
        //   Maybe.absent() -> hun NOT visible
        val hunRequested: State<Maybe<Expandable?>> =
            hunShowEvents
                .map { maybeOf(it) }
                .mergeWith(hunDisappearEvents.map { maybeOf() })
                .holdState(maybeOf())
        // When hun is requested, show the media alert and return its completion event.
        hunDisappearEvents =
            hunRequested
                .mapLatestBuild { maybeFrom ->
                    maybeFrom
                        .map { from -> asyncEvent { processMediaAlertLifecycle(key, from) } }
                        .orElse(emptyEvents)
                }
                .switchEvents()
        val hunShowing: State<Boolean> = hunRequested.map { it.isPresent() }
        return combine(session, hunShowing) { session, showing ->
            MediaChipInteractorImpl(session, hunShowEvents, showing)
        }
    }

    private suspend fun processMediaAlertLifecycle(sessionId: InstanceId, from: Expandable?) {
        withContext(mainDispatcher) {
            val alert = headsUpInteractor.showMediaAlert(sessionId)
            val hunKey = alert.rowRepo.key

            try {
                showMediaAlert(alert, from, hunKey)
                waitForRemoveThenHide(alert, from, hunKey)
            } finally {
                headsUpInteractor.removeVisibleHun(hunKey)
                alert.dismissImmediately()
            }
        }
    }

    private suspend fun showMediaAlert(
        alert: HeadsUpRowInteractor,
        from: Expandable?,
        hunKey: String,
    ) {
        // Wait for the alert to appear (HeadsUpManager might have something else queued)
        alert.isShowing.first { it }
        runForwardAnimation(from, hunKey)
    }

    private suspend fun waitForRemoveThenHide(
        alert: HeadsUpRowInteractor,
        from: Expandable?,
        hunKey: String,
    ) {
        // Once HUN has appeared, wait for dismissal / expiration
        alert.isShowing.first { !it }

        val mediaEntry = alert.rowRepo.elementKey as? AlertingMediaEntryImpl
        if (mediaEntry?.wasSwipedAway != true) {
            runReturnAnimation(from, hunKey)
        }
    }

    /**
     * Runs the forward shared container transition (Status Bar Chip -> Media HUN).
     *
     * @param chip The origin [Expandable] associated with the status bar chip.
     * @param hunKey The unique key identifying the target media HUN entry.
     */
    private suspend fun runForwardAnimation(chip: Expandable?, hunKey: String) {
        // If the headline flag is off, or the origin chip has no attached transition source view,
        // bypass transition to media hun and show media hun instantly.
        if (!StatusBarHeadline.isEnabled || chip == null || chip.transitionSources.isEmpty()) {
            headsUpInteractor.addVisibleHun(hunKey)
            return
        }
        // Wait for the Compose placeholder to register its target Expandable container.
        val hunExpandable =
            withTimeoutOrNull(500) {
                    headsUpInteractor.hunExpandables.first { it.containsKey(hunKey) }
                }
                ?.get(hunKey)
        // If Compose composition/layout does not complete within the 500ms timeout window,
        // fallback to showing hun instantly.
        if (hunExpandable == null) {
            headsUpInteractor.addVisibleHun(hunKey)
            return
        }
        try {
            sharedContainerTransitionAnimator.runAnimation(
                from = chip,
                to = hunExpandable,
                onStart = { headsUpInteractor.addVisibleHun(hunKey) },
            )
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            headsUpInteractor.addVisibleHun(hunKey)
        }
    }

    /**
     * Runs the return shared container transition (Media HUN -> Status Bar Chip).
     *
     * @param chip The target [Expandable] associated with the status bar chip.
     * @param hunKey The unique key identifying the source media HUN entry.
     */
    private suspend fun runReturnAnimation(chip: Expandable?, hunKey: String) {
        // TODO: Implement return animation in follow-up.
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
        /** Whether the heads-up alert is currently showing for this chip's media session. */
        val headsUpShowing: Boolean
        /** @see MediaSessionModel.uid */
        val uid: Int
        /** @see MediaSessionModel.contentDescription */
        val contentDescription: String

        /** Shows a media heads-up alert. */
        fun showMediaAlert(expandable: Expandable? = null)

        /** Shows the application associated with this chip's media session. */
        fun showApplication(expandable: Expandable?)
    }

    private inner class MediaChipInteractorImpl(
        private val session: MediaSessionData,
        private val hunEvents: ConflatedMutableEvents<Expandable?>,
        override val headsUpShowing: Boolean,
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

        override fun showMediaAlert(expandable: Expandable?) {
            hunEvents.emit(expandable)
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
