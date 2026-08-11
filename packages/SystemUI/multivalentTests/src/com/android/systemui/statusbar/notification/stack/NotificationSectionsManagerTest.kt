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

package com.android.systemui.statusbar.notification.stack

import android.app.Flags
import android.content.testableContext
import android.platform.test.annotations.EnableFlags
import android.testing.TestableLooper
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.notifications.intelligence.rules.shared.NmContextualDisplayLaunch
import com.android.systemui.notifications.stack.shared.BUCKET_FOREGROUND_SERVICE
import com.android.systemui.notifications.stack.shared.BUCKET_HEADS_UP
import com.android.systemui.notifications.stack.shared.BUCKET_SILENT
import com.android.systemui.notifications.stack.shared.PriorityBucket
import com.android.systemui.statusbar.notification.collection.BundleSpec
import com.android.systemui.statusbar.notification.collection.buildNotificationEntry
import com.android.systemui.statusbar.notification.row.createRow
import com.android.systemui.statusbar.notification.row.createRowBundle
import com.android.systemui.statusbar.notification.row.createRowGroup
import com.android.systemui.statusbar.notification.row.createRowWithEntry
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
@TestableLooper.RunWithLooper(setAsMainLooper = true)
class NotificationSectionsManagerTest : SysuiTestCase() {

    private val kosmos = testKosmos()

    private val nssl: NotificationStackScrollLayout = mock()

    private lateinit var sectionsManager: NotificationSectionsManager

    @Before
    fun setUp() {
        sectionsManager = kosmos.notificationSectionsManager
        // Required in order for the header inflation to work properly
        whenever(nssl.generateLayoutParams(any<AttributeSet>()))
            .thenReturn(ViewGroup.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        whenever(nssl.indexOfChild(any<View>())).thenReturn(-1)
        whenever(nssl.context).thenReturn(kosmos.testableContext)

        sectionsManager.initialize(nssl)
    }

    @Test(expected = java.lang.IllegalStateException::class)
    fun testDuplicateInitializeThrows() {
        sectionsManager.initialize(nssl)
    }

    @Test
    fun hasIntrinsicBottomRoundness_no_only_neighbor_roundness() {
        val view = kosmos.createRow()
        view.requestBottomRoundness(1f, NotificationSectionsManager.FOLLOWING)
        assertThat(sectionsManager.hasIntrinsicBottomRoundness(view)).isFalse()
    }

    @Test
    fun hasIntrinsicBottomRoundness_yes_neighbor_plus() {
        val view = kosmos.createRow()
        view.requestBottomRoundness(1f, NotificationSectionsManager.FOLLOWING)
        view.requestBottomRoundness(1f, NotificationSectionsManager.BUNDLE)
        assertThat(sectionsManager.hasIntrinsicBottomRoundness(view)).isTrue()
    }

    @Test
    fun hasIntrinsicTopRoundness_no_only_neighbor_roundness() {
        val view = kosmos.createRow()
        view.requestTopRoundness(1f, NotificationSectionsManager.PREVIOUS)
        assertThat(sectionsManager.hasIntrinsicTopRoundness(view)).isFalse()
    }

    @Test
    fun hasIntrinsicTopRoundness_yes_neighbor_plus() {
        val view = kosmos.createRow()
        view.requestTopRoundness(1f, NotificationSectionsManager.PREVIOUS)
        view.requestTopRoundness(1f, NotificationSectionsManager.BUNDLE)
        assertThat(sectionsManager.hasIntrinsicTopRoundness(view)).isTrue()
    }

    @Test
    @EnableFlags(NmContextualDisplayLaunch.FLAG_NAME)
    fun testRoundAllBundles() {
        val be1 = kosmos.createRowBundle(BundleSpec.NEWS)
        val be2 = kosmos.createRowBundle(BundleSpec.RECOMMENDED)
        val silentSolo =
            kosmos.createRowWithEntry(kosmos.buildNotificationEntry { setBucket(BUCKET_SILENT) })
        val silentSolo2 =
            kosmos.createRowWithEntry(kosmos.buildNotificationEntry { setBucket(BUCKET_SILENT) })
        val silentSolo3 =
            kosmos.createRowWithEntry(kosmos.buildNotificationEntry { setBucket(BUCKET_SILENT) })

        val views = listOf(silentSolo, be1, be2, silentSolo2, silentSolo3)
        sectionsManager.updateFirstAndLastViewsForAllSections(views)

        assertThat(silentSolo.hasRoundedTopCorners()).isTrue()
        assertThat(silentSolo.hasRoundedBottomCorners()).isTrue()
        assertThat(silentSolo.getTopRoundnessSources())
            .containsExactly(NotificationSectionsManager.SECTION)
        assertThat(silentSolo.getBottomRoundnessSources())
            .containsExactly(NotificationSectionsManager.FOLLOWING)

        assertThat(be1.hasRoundedTopCorners()).isTrue()
        assertThat(be1.hasRoundedBottomCorners()).isTrue()
        assertThat(be1.getTopRoundnessSources()).containsExactly(NotificationSectionsManager.BUNDLE)
        assertThat(be1.getBottomRoundnessSources())
            .containsExactly(
                NotificationSectionsManager.BUNDLE,
                NotificationSectionsManager.FOLLOWING,
            )

        assertThat(be2.hasRoundedTopCorners()).isTrue()
        assertThat(be2.hasRoundedBottomCorners()).isTrue()
        assertThat(be2.getTopRoundnessSources())
            .containsExactly(
                NotificationSectionsManager.BUNDLE,
                NotificationSectionsManager.PREVIOUS,
            )
        assertThat(be2.getBottomRoundnessSources())
            .containsExactly(NotificationSectionsManager.BUNDLE)

        assertThat(silentSolo2.hasRoundedTopCorners()).isTrue()
        assertThat(silentSolo2.hasRoundedBottomCorners()).isFalse()
        assertThat(silentSolo2.getTopRoundnessSources())
            .containsExactly(NotificationSectionsManager.PREVIOUS)
        assertThat(silentSolo2.getBottomRoundnessSources()).isEmpty()

        assertThat(silentSolo3.hasRoundedTopCorners()).isFalse()
        assertThat(silentSolo3.hasRoundedBottomCorners()).isTrue()
        assertThat(silentSolo3.getTopRoundnessSources()).isEmpty()
        assertThat(silentSolo3.getBottomRoundnessSources())
            .containsExactly(NotificationSectionsManager.SECTION)
    }

    @Test
    @EnableFlags(NmContextualDisplayLaunch.FLAG_NAME)
    fun testSilentSectionRounding_afterBundleRemoval() {
        val be1 = kosmos.createRowBundle(BundleSpec.NEWS)
        val silentSolo =
            kosmos.createRowWithEntry(kosmos.buildNotificationEntry { setBucket(BUCKET_SILENT) })
        val silentSolo2 =
            kosmos.createRowWithEntry(kosmos.buildNotificationEntry { setBucket(BUCKET_SILENT) })

        var views = listOf(silentSolo, be1, silentSolo2)
        sectionsManager.updateFirstAndLastViewsForAllSections(views)

        assertThat(silentSolo.hasRoundedTopCorners()).isTrue()
        assertThat(silentSolo.hasRoundedBottomCorners()).isTrue()
        assertThat(silentSolo.getTopRoundnessSources())
            .containsExactly(NotificationSectionsManager.SECTION)
        assertThat(silentSolo.getBottomRoundnessSources())
            .containsExactly(NotificationSectionsManager.FOLLOWING)

        assertThat(be1.hasRoundedTopCorners()).isTrue()
        assertThat(be1.hasRoundedBottomCorners()).isTrue()
        assertThat(be1.getTopRoundnessSources()).containsExactly(NotificationSectionsManager.BUNDLE)
        assertThat(be1.getBottomRoundnessSources())
            .containsExactly(NotificationSectionsManager.BUNDLE)

        assertThat(silentSolo2.hasRoundedTopCorners()).isTrue()
        assertThat(silentSolo2.hasRoundedBottomCorners()).isTrue()
        assertThat(silentSolo2.getTopRoundnessSources())
            .containsExactly(NotificationSectionsManager.PREVIOUS)
        assertThat(silentSolo2.getBottomRoundnessSources())
            .containsExactly(NotificationSectionsManager.SECTION)

        // remove bundle and check corners of remaining ENRs
        views = listOf(silentSolo, silentSolo2)
        sectionsManager.updateFirstAndLastViewsForAllSections(views)

        assertThat(silentSolo.hasRoundedTopCorners()).isTrue()
        assertThat(silentSolo.hasRoundedBottomCorners()).isFalse()
        assertThat(silentSolo.getTopRoundnessSources())
            .containsExactly(NotificationSectionsManager.SECTION)
        assertThat(silentSolo.getBottomRoundnessSources()).isEmpty()

        assertThat(silentSolo2.hasRoundedTopCorners()).isFalse()
        assertThat(silentSolo2.hasRoundedBottomCorners()).isTrue()
        assertThat(silentSolo2.getTopRoundnessSources()).isEmpty()
        assertThat(silentSolo2.getBottomRoundnessSources())
            .containsExactly(NotificationSectionsManager.SECTION)
    }

    @Test
    @EnableFlags(NmContextualDisplayLaunch.FLAG_NAME)
    fun testSiblingRoundingOnlyWithinSection() {
        val be1 = kosmos.createRowBundle(BundleSpec.NEWS)
        val headsUpSolo =
            kosmos.createRowWithEntry(kosmos.buildNotificationEntry { setBucket(BUCKET_HEADS_UP) })

        val views = listOf(headsUpSolo, be1)
        sectionsManager.updateFirstAndLastViewsForAllSections(views)

        assertThat(headsUpSolo.hasRoundedTopCorners()).isTrue()
        assertThat(headsUpSolo.hasRoundedBottomCorners()).isTrue()
        assertThat(headsUpSolo.getTopRoundnessSources())
            .containsExactly(NotificationSectionsManager.SECTION)
        assertThat(headsUpSolo.getBottomRoundnessSources())
            .containsExactly(NotificationSectionsManager.SECTION)

        assertThat(be1.hasRoundedTopCorners()).isTrue()
        assertThat(be1.hasRoundedBottomCorners()).isTrue()
        assertThat(be1.getTopRoundnessSources())
            .containsExactly(
                NotificationSectionsManager.SECTION,
                NotificationSectionsManager.BUNDLE,
            )
        assertThat(be1.getBottomRoundnessSources())
            .containsExactly(
                NotificationSectionsManager.SECTION,
                NotificationSectionsManager.BUNDLE,
            )
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_RICH_ONGOING_IMPROVEMENTS)
    fun hasRoundedCorners_roundedCornersDisabledSection_childInGroup_returnsFalse() {
        // GIVEN - Notification is in FGS section (which disables rounded clusters)
        val fgs =
            kosmos.createRowWithEntry(
                kosmos.buildNotificationEntry { setBucket(BUCKET_FOREGROUND_SERVICE) }
            )

        // WHEN - NSSL updates sections rounding
        sectionsManager.updateFirstAndLastViewsForAllSections(listOf(fgs))

        // THEN - FGS notification is rounded.
        assertThat(fgs.hasRoundedTopCorners()).isTrue()
        assertThat(fgs.hasRoundedBottomCorners()).isTrue()

        // GIVEN - FGS Notification is grouped.
        val group = kosmos.createRowGroup()
        group.addChildNotification(fgs, 2)

        // WHEN - NSSL updates sections rounding
        sectionsManager.updateFirstAndLastViewsForAllSections(listOf(group))

        // THEN - FGS notification is not rounded.
        assertThat(fgs.hasRoundedTopCorners()).isFalse()
        assertThat(fgs.hasRoundedBottomCorners()).isFalse()
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_RICH_ONGOING_IMPROVEMENTS)
    fun areRoundedClustersEnabled_forFgs_returnsFalse() {
        val fgsRow =
            kosmos.createRowWithEntry(
                kosmos.buildNotificationEntry { setBucket(BUCKET_FOREGROUND_SERVICE) }
            )
        assertThat(sectionsManager.areRoundedClustersEnabled(fgsRow)).isFalse()
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_RICH_ONGOING_IMPROVEMENTS)
    fun areRoundedClustersEnabled_forNonFgs_returnsTrue() {
        for (bucket in PriorityBucket.getAllInOrder()) {
            if (bucket == BUCKET_FOREGROUND_SERVICE) {
                continue
            }

            val nonFgsNotif =
                kosmos.createRowWithEntry(kosmos.buildNotificationEntry { setBucket(bucket) })

            assertThat(sectionsManager.areRoundedClustersEnabled(nonFgsNotif)).isTrue()
        }
    }

    @Test
    fun testUpdateFirstAndLastViews_clearsStateBetweenCalls() {
        val row1 = kosmos.createRow()
        val row2 = kosmos.createRow()

        // WHEN update is called with row1, then with row2
        sectionsManager.updateFirstAndLastViewsForAllSections(listOf(row1))
        sectionsManager.updateFirstAndLastViewsForAllSections(listOf(row2))

        // THEN row1's section-based rounding is reset
        assertThat(row1.getTopRoundnessSources())
            .doesNotContain(NotificationSectionsManager.SECTION)
        assertThat(row1.getBottomRoundnessSources())
            .doesNotContain(NotificationSectionsManager.SECTION)
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_NM_CONTEXTUAL_DISPLAY_LAUNCH)
    fun hasRoundedCorners_dueToBundleProximity_addedToGroup_clearsBundleRounding() {
        // GIVEN - Notification is in silent section next to bundle
        val bundle = kosmos.createRowBundle(BundleSpec.NEWS)
        val notif =
            kosmos.createRowWithEntry(kosmos.buildNotificationEntry { setBucket(BUCKET_SILENT) })

        // WHEN - NSSL updates sections rounding
        sectionsManager.updateFirstAndLastViewsForAllSections(listOf(bundle, notif))

        // THEN - notification is top rounded.
        assertThat(notif.hasRoundedTopCorners()).isTrue()

        // GIVEN - Notification is grouped.
        val group = kosmos.createRowGroup()
        group.addChildNotification(notif, 2)

        // WHEN - NSSL updates sections rounding
        sectionsManager.updateFirstAndLastViewsForAllSections(listOf(bundle, group))

        // THEN - FGS notification is not rounded on the top.
        assertThat(notif.hasRoundedTopCorners()).isFalse()
    }
}
