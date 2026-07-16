/*
 * Copyright (C) 2019 The Android Open Source Project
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
package com.android.systemui.statusbar.notification.stack

import android.annotation.ColorInt
import android.annotation.MainThread
import android.util.Log
import android.view.View
import com.android.internal.annotations.VisibleForTesting
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.media.controls.ui.controller.KeyguardMediaController
import com.android.systemui.notifications.intelligence.rules.shared.NmContextualDisplayLaunch
import com.android.systemui.notifications.stack.shared.BUCKET_ALERTING
import com.android.systemui.notifications.stack.shared.BUCKET_FOREGROUND_SERVICE
import com.android.systemui.notifications.stack.shared.BUCKET_HEADS_UP
import com.android.systemui.notifications.stack.shared.BUCKET_HIGHLIGHTS
import com.android.systemui.notifications.stack.shared.BUCKET_MEDIA_CONTROLS
import com.android.systemui.notifications.stack.shared.BUCKET_PEOPLE
import com.android.systemui.notifications.stack.shared.BUCKET_SILENT
import com.android.systemui.notifications.stack.shared.PriorityBucket
import com.android.systemui.scene.shared.flag.SceneContainerFlag
import com.android.systemui.shade.ShadeDisplayAware
import com.android.systemui.statusbar.notification.SourceType
import com.android.systemui.statusbar.notification.collection.render.MediaContainerController
import com.android.systemui.statusbar.notification.collection.render.SectionHeaderController
import com.android.systemui.statusbar.notification.dagger.AlertingHeader
import com.android.systemui.statusbar.notification.dagger.HighlightsHeader
import com.android.systemui.statusbar.notification.dagger.IncomingHeader
import com.android.systemui.statusbar.notification.dagger.PeopleHeader
import com.android.systemui.statusbar.notification.dagger.SilentHeader
import com.android.systemui.statusbar.notification.row.ExpandableNotificationRow
import com.android.systemui.statusbar.notification.row.ExpandableView
import com.android.systemui.statusbar.notification.stack.StackScrollAlgorithm.SectionProvider
import com.android.systemui.statusbar.notification.stack.shared.HighlightsSectionUi
import com.android.systemui.statusbar.policy.ConfigurationController
import java.util.Optional
import javax.inject.Inject

/** Manages section headers in the NSSL. */
@MainThread
@SysUISingleton
class NotificationSectionsManager
@Inject
@VisibleForTesting
constructor(
    @param:ShadeDisplayAware private val configurationController: ConfigurationController,
    private val keyguardMediaController: KeyguardMediaController,
    private val mediaContainerController: MediaContainerController,
    private val notificationRoundnessManager: NotificationRoundnessManager,
    @param:IncomingHeader private val incomingHeaderController: SectionHeaderController,
    @param:PeopleHeader private val peopleHeaderController: SectionHeaderController,
    @param:AlertingHeader private val alertingHeaderController: SectionHeaderController,
    @param:SilentHeader private val silentHeaderController: SectionHeaderController,
    @param:HighlightsHeader private val highlightsHeaderController: SectionHeaderController,
    private val sectionOverlayProvider: Optional<SectionOverlayProvider>,
) : SectionProvider {

    private val roundedClusterDisabledBuckets = buildSet {
        if (android.app.Flags.richOngoingImprovements()) {
            add(BUCKET_FOREGROUND_SERVICE)
        }
    }
    private val configurationListener =
        object : ConfigurationController.ConfigurationListener {
            override fun onLocaleListChanged() {
                reinflateViews()
            }
        }

    private val oldFirstChildrenSet = mutableSetOf<ExpandableView>()
    private val oldLastChildrenSet = mutableSetOf<ExpandableView>()

    private lateinit var parent: NotificationStackScrollLayout
    private var initialized = false

    private lateinit var sections: List<NotificationSection>

    @VisibleForTesting
    val silentHeaderView: SectionHeaderView?
        get() = silentHeaderController.headerView

    @VisibleForTesting
    val alertingHeaderView: SectionHeaderView?
        get() = alertingHeaderController.headerView

    @VisibleForTesting
    val incomingHeaderView: SectionHeaderView?
        get() = incomingHeaderController.headerView

    @VisibleForTesting
    val peopleHeaderView: SectionHeaderView?
        get() = peopleHeaderController.headerView

    @VisibleForTesting
    val mediaControlsView: MediaContainerView?
        get() = mediaContainerController.mediaContainerView

    @VisibleForTesting
    val highlightsHeaderView: SectionHeaderView?
        get() = highlightsHeaderController.headerView

    private var highlightsOverlay: SectionOverlay? = null

    /** Must be called before use. */
    fun initialize(parent: NotificationStackScrollLayout) {
        check(!initialized) { "NotificationSectionsManager already initialized" }

        createSectionsForBuckets()
        highlightsOverlay =
            if (HighlightsSectionUi.isEnabled) sectionOverlayProvider.get().get(parent.context)
            else null

        initialized = true
        this.parent = parent
        reinflateViews()
        configurationController.addCallback(configurationListener)
    }

    fun createSectionsForBuckets() {
        sections = PriorityBucket.getAllInOrder().map { NotificationSection(it) }
    }

    /** Reinflates the entire notification header, including all decoration views. */
    fun reinflateViews() {
        silentHeaderController.reinflateView(parent)
        alertingHeaderController.reinflateView(parent)
        peopleHeaderController.reinflateView(parent)
        incomingHeaderController.reinflateView(parent)
        mediaContainerController.reinflateView(parent)
        if (!SceneContainerFlag.isEnabled) {
            keyguardMediaController.attachSinglePaneContainer(mediaControlsView)
        }
        if (NmContextualDisplayLaunch.isEnabled) {
            highlightsHeaderController.reinflateView(parent)
        }
    }

    override fun areRoundedClustersEnabled(view: View): Boolean {
        return getBucket(view) !in roundedClusterDisabledBuckets
    }

    override fun beginsSection(view: View, previous: View?): Boolean =
        (view === silentHeaderView ||
            view === mediaControlsView ||
            view === peopleHeaderView ||
            view === alertingHeaderView ||
            view === incomingHeaderView ||
            (NmContextualDisplayLaunch.isEnabled && view === highlightsHeaderView) ||
            getBucket(view) != getBucket(previous)) &&
            // don't consider the first notification after onboarding to be a new section, so that
            // the onboarding affordance remains close to the notification
            previous !is OnboardingAffordanceView

    private fun getBucket(view: View?): Int? =
        when (view) {
            silentHeaderView -> BUCKET_SILENT
            incomingHeaderView -> BUCKET_HEADS_UP
            mediaControlsView -> BUCKET_MEDIA_CONTROLS
            peopleHeaderView -> BUCKET_PEOPLE
            alertingHeaderView -> BUCKET_ALERTING
            highlightsHeaderView -> BUCKET_HIGHLIGHTS
            is ExpandableNotificationRow -> view.entryAdapter.sectionBucket
            else -> null
        }

    fun getSectionOverlay(): SectionOverlay? {
        return highlightsOverlay
    }

    private sealed class SectionBounds {

        data class Many(val first: ExpandableView, val last: ExpandableView) : SectionBounds()

        data class One(val lone: ExpandableView) : SectionBounds()

        object None : SectionBounds()

        fun updateSection(section: NotificationSection): Boolean =
            when (this) {
                is None -> section.setFirstAndLastVisibleChildren(null, null)
                is One -> section.setFirstAndLastVisibleChildren(lone, lone)
                is Many -> section.setFirstAndLastVisibleChildren(first, last)
            }

        private fun NotificationSection.setFirstAndLastVisibleChildren(
            first: ExpandableView?,
            last: ExpandableView?,
        ): Boolean {
            val firstChanged = setFirstVisibleChild(first)
            val lastChanged = setLastVisibleChild(last)
            return firstChanged || lastChanged
        }
    }

    /**
     * Updates the boundaries (as tracked by their first and last views) of the priority sections.
     *
     * @return `true` If the last view in the top section changed (so we need to animate).
     */
    fun updateFirstAndLastViewsForAllSections(children: List<ExpandableView>): Boolean {
        // Create mapping of bucket to section
        val sectionBoundsMap =
            children
                .groupBy {
                    getBucket(it)
                        ?: throw IllegalArgumentException("Cannot find section bucket for view")
                }
                .mapValues { (_, childrenInBucket) ->
                    when (childrenInBucket.size) {
                        0 -> SectionBounds.None // Should not happen with groupBy
                        1 -> SectionBounds.One(childrenInBucket.first())
                        else ->
                            SectionBounds.Many(childrenInBucket.first(), childrenInBucket.last())
                    }
                }

        // Build a set of the old first/last Views of the sections
        oldFirstChildrenSet.clear()
        sections.mapNotNullTo(oldFirstChildrenSet) { it.firstVisibleChild }

        oldLastChildrenSet.clear()
        sections.mapNotNullTo(oldLastChildrenSet) { it.lastVisibleChild }

        // Update each section with the associated boundary, tracking if there was a change
        val changed =
            sections.fold(false) { changed, section ->
                val bounds = sectionBoundsMap[section.bucket] ?: SectionBounds.None
                val isSectionChanged = bounds.updateSection(section)
                isSectionChanged || changed
            }

        // Update the roundness of Views that weren't already in the first/last position
        sections.forEach { section ->
            val firstChild = section.firstVisibleChild ?: return@forEach
            val wasFirstChild = oldFirstChildrenSet.remove(firstChild)
            if (!wasFirstChild) {
                val notAnimatedChild = !notificationRoundnessManager.isAnimatedChild(firstChild)
                val animated = firstChild.isShown && notAnimatedChild
                firstChild.requestTopRoundness(1f, SECTION, animated)
            }
        }
        sections.forEach { section ->
            val lastChild = section.lastVisibleChild ?: return@forEach
            val wasLastChild = oldLastChildrenSet.remove(lastChild)
            if (!wasLastChild) {
                val notAnimatedChild = !notificationRoundnessManager.isAnimatedChild(lastChild)
                val animated = lastChild.isShown && notAnimatedChild
                lastChild.requestBottomRoundness(1f, SECTION, animated)
            }
        }

        // The Views left in the set are no longer in the first/last position
        oldFirstChildrenSet.forEach { noMoreFirstChild ->
            noMoreFirstChild.requestTopRoundness(0f, SECTION)
        }
        oldLastChildrenSet.forEach { noMoreLastChild ->
            noMoreLastChild.requestBottomRoundness(0f, SECTION)
        }

        if (android.app.Flags.richOngoingImprovements() || NmContextualDisplayLaunch.isEnabled) {
            for ((index, child) in children.withIndex()) {
                if (child is ExpandableNotificationRow) {
                    if (android.app.Flags.richOngoingImprovements()) {
                        if (areRoundedClustersEnabled(child)) {
                            child.requestRoundness(0f, 0f, ROUNDED_CLUSTERS_ENABLED_SECTION)
                        } else {
                            child.requestRoundness(1f, 1f, ROUNDED_CLUSTERS_ENABLED_SECTION)
                        }
                    }
                    if (NmContextualDisplayLaunch.isEnabled) {
                        if (child.entryAdapter.isBundle) {
                            child.requestRoundness(1f, 1f, BUNDLE)
                        }
                    }

                    val previousIndex = index - 1
                    val nextIndex = index + 1

                    if (previousIndex >= 0) {
                        if (
                            hasIntrinsicTopRoundness(child) &&
                                children[previousIndex] is ExpandableNotificationRow &&
                                isInSameSection(
                                    child,
                                    children[previousIndex] as ExpandableNotificationRow,
                                )
                        ) {
                            children[previousIndex].requestBottomRoundness(1f, FOLLOWING)
                        } else {
                            children[previousIndex].requestBottomRoundness(0f, FOLLOWING)
                        }
                    }
                    if (nextIndex < children.size) {
                        if (
                            hasIntrinsicBottomRoundness(child) &&
                                children[nextIndex] is ExpandableNotificationRow &&
                                isInSameSection(
                                    child,
                                    children[nextIndex] as ExpandableNotificationRow,
                                )
                        ) {
                            children[nextIndex].requestTopRoundness(1f, PREVIOUS)
                        } else {
                            children[nextIndex].requestTopRoundness(0f, PREVIOUS)
                        }
                    }
                }
            }
        }

        if (DEBUG) {
            logSections(sections)
        }

        // Free memory as soon as possible
        oldFirstChildrenSet.clear()
        oldLastChildrenSet.clear()

        return changed
    }

    /**
     * Whether the top of the view is rounded due to state internal to the view rather than being
     * rounded just because a neighbor is rounded
     */
    @VisibleForTesting
    fun hasIntrinsicTopRoundness(view: ExpandableView): Boolean {
        return view.getTopRoundnessSources().contains(BUNDLE) ||
            view.getTopRoundnessSources().contains(ROUNDED_CLUSTERS_ENABLED_SECTION)
    }

    /** Whether the two rows are in the same section. */
    fun isInSameSection(
        view: ExpandableNotificationRow,
        view2: ExpandableNotificationRow,
    ): Boolean {
        return view.entryAdapter.sectionBucket == view2.entryAdapter.sectionBucket
    }

    /** Whether the row belongs to the section corresponding to [bucket]. */
    fun isInSection(view: ExpandableNotificationRow, @PriorityBucket bucket: Int): Boolean {
        return view.entryAdapter.sectionBucket == bucket
    }

    /**
     * Whether the bottom of the view is rounded due to state internal to the view rather than being
     * rounded just because a neighbor is rounded
     */
    @VisibleForTesting
    fun hasIntrinsicBottomRoundness(view: ExpandableView): Boolean {
        return view.getBottomRoundnessSources().contains(BUNDLE) ||
            view.getBottomRoundnessSources().contains(ROUNDED_CLUSTERS_ENABLED_SECTION)
    }

    private fun logSections(sections: List<NotificationSection>) {
        for (i in sections.indices) {
            val s = sections[i]
            val fs =
                when (val first = s.firstVisibleChild) {
                    null -> "(null)"
                    is ExpandableNotificationRow -> first.loggingKey
                    else -> Integer.toHexString(System.identityHashCode(first))
                }
            val ls =
                when (val last = s.lastVisibleChild) {
                    null -> "(null)"
                    is ExpandableNotificationRow -> last.loggingKey
                    else -> Integer.toHexString(System.identityHashCode(last))
                }
            Log.d(TAG, "updateSections: f=$fs s=$i")
            Log.d(TAG, "updateSections: l=$ls s=$i")
        }
    }

    fun setHeaderForegroundColors(@ColorInt onSurface: Int, @ColorInt onSurfaceVariant: Int) {
        peopleHeaderView?.setForegroundColors(onSurface, onSurfaceVariant)
        silentHeaderView?.setForegroundColors(onSurface, onSurfaceVariant)
        alertingHeaderView?.setForegroundColors(onSurface, onSurfaceVariant)
        if (NmContextualDisplayLaunch.isEnabled) {
            highlightsHeaderView?.setForegroundColors(onSurface, onSurfaceVariant)
        }
    }

    fun getFirstVisibleSection(): NotificationSection? {
        return sections.firstOrNull { it.firstVisibleChild != null }
    }

    fun getLastVisibleSection(): NotificationSection? {
        return sections.lastOrNull { it.lastVisibleChild != null }
    }

    fun getSection(bucket: Int): NotificationSection? = sections.firstOrNull { it.bucket == bucket }

    companion object {
        private const val TAG = "NotifSectionsManager"
        private const val DEBUG = false
        val SECTION = SourceType.from("Section")
        @JvmStatic
        val ROUNDED_CLUSTERS_ENABLED_SECTION = SourceType.from("Rounded Clusters Enabled Section")
        val BUNDLE = SourceType.from("Bundle")
        val PREVIOUS = SourceType.from("Previous view bottom rounded")
        val FOLLOWING = SourceType.from("Following view top rounded")
    }
}
