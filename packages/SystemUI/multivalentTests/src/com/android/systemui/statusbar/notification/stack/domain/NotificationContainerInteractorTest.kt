/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.systemui.statusbar.notification.stack.domain

import android.platform.test.annotations.EnableFlags
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.Flags
import com.android.systemui.SysuiTestCase
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.kosmos.useUnconfinedTestDispatcher
import com.android.systemui.lifecycle.activateIn
import com.android.systemui.notifications.visualalerts.headsup.data.repository.UnconfinedFakeHeadsUpRowRepository
import com.android.systemui.notifications.visualalerts.shared.PinnedStatus
import com.android.systemui.shade.domain.interactor.enableDualShade
import com.android.systemui.shade.shadeTestUtil
import com.android.systemui.statusbar.notification.stack.data.repository.headsUpNotificationRepository
import com.android.systemui.statusbar.notification.stack.domain.interactor.notificationContainerInteractor
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
@EnableSceneContainer
class NotificationContainerInteractorTest : SysuiTestCase() {

    private val kosmos = testKosmos().useUnconfinedTestDispatcher()
    private val shadeTestUtil by lazy { kosmos.shadeTestUtil }
    private val underTest
        get() = kosmos.notificationContainerInteractor

    private fun expandShade() {
        shadeTestUtil.setShadeExpansion(1f)
    }

    private fun partiallyExpandShade() {
        shadeTestUtil.setShadeExpansion(0.5f)
    }

    private fun collapseShade() {
        shadeTestUtil.setShadeExpansion(0f)
    }

    private fun pinNotif() {
        kosmos.headsUpNotificationRepository.setNotifications(
            listOf(
                UnconfinedFakeHeadsUpRowRepository(
                    key = "key",
                    pinnedStatus = MutableStateFlow(PinnedStatus.PinnedByUser),
                )
            )
        )
    }

    @Test
    fun activate_collapsed_noUnpinAll() =
        kosmos.runTest {
            // GIVEN one pinned notif in COLLAPSED shade
            pinNotif()
            collapseShade()

            // WHEN the interactor is activated
            underTest.activateIn(testScope)

            // THEN unpinAll is NOT called because there was no false->true transition
            assertThat(headsUpNotificationRepository.orderedHeadsUpRows.value[0].pinnedStatus.value)
                .isEqualTo(PinnedStatus.PinnedByUser)
        }

    @Test
    fun activate_expanded_noUnpinAll() =
        kosmos.runTest {
            // GIVEN one pinned notif in EXPANDED shade
            pinNotif()
            expandShade()

            // WHEN the interactor is activated
            underTest.activateIn(testScope)

            // THEN unpinAll is NOT called because there was no false->true transition
            assertThat(headsUpNotificationRepository.orderedHeadsUpRows.value[0].pinnedStatus.value)
                .isEqualTo(PinnedStatus.PinnedByUser)
        }

    @Test
    fun activate_collapsedToExpanded_unpinAll() =
        kosmos.runTest {
            // GIVEN one pinned notif in COLLAPSED shade
            pinNotif()
            collapseShade()
            underTest.activateIn(testScope)

            // WHEN the shade EXPANDS
            expandShade()

            // THEN unpinned IS called
            assertThat(headsUpNotificationRepository.orderedHeadsUpRows.value[0].pinnedStatus.value)
                .isEqualTo(PinnedStatus.NotPinned)
        }

    @Test
    fun activate_collapsedToPartiallyExpanded_unpinAll() =
        kosmos.runTest {
            // GIVEN one pinned notif in COLLAPSED shade
            pinNotif()
            collapseShade()
            underTest.activateIn(testScope)

            // WHEN the shade PARTIALLY EXPANDS (starts expanding)
            partiallyExpandShade()

            // THEN unpinned IS called immediately
            assertThat(headsUpNotificationRepository.orderedHeadsUpRows.value[0].pinnedStatus.value)
                .isEqualTo(PinnedStatus.NotPinned)
        }

    @Test
    fun activate_expandedToCollapsed_noUnpin() =
        kosmos.runTest {
            // GIVEN one pinned notif in EXPANDED shade
            pinNotif()
            expandShade()
            underTest.activateIn(testScope)

            // WHEN the shade COLLAPSES
            collapseShade()

            // THEN unpinned is NOT called
            assertThat(headsUpNotificationRepository.orderedHeadsUpRows.value[0].pinnedStatus.value)
                .isEqualTo(PinnedStatus.PinnedByUser)
        }

    @Test
    @EnableFlags(Flags.FLAG_DUAL_SHADE)
    fun activate_dualShade_qsExpanded_noUnpin() =
        kosmos.runTest {
            // GIVEN Dual Shade mode and one pinned notif in COLLAPSED shade
            kosmos.enableDualShade()
            pinNotif()
            collapseShade()
            underTest.activateIn(testScope)

            // WHEN the QS overlayshade EXPANDS fully
            shadeTestUtil.setQsExpansion(1f)

            // THEN unpinned is NOT called
            assertThat(headsUpNotificationRepository.orderedHeadsUpRows.value[0].pinnedStatus.value)
                .isEqualTo(PinnedStatus.PinnedByUser)
        }
}
