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

import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.internal.logging.InstanceId
import com.android.systemui.SysuiTestCase
import com.android.systemui.animation.Expandable
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.headline.shared.HeadlineUmo
import com.android.systemui.headline.shared.StatusBarHeadline
import com.android.systemui.kairos.runKairosTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.media.remedia.data.repository.fakeActiveMediaData
import com.android.systemui.media.remedia.data.repository.mediaRepository
import com.android.systemui.media.remedia.data.repository.setFakeCurrentMediaData
import com.android.systemui.media.remedia.domain.interactor.mediaInteractor
import com.android.systemui.notifications.visualalerts.headsup.shared.UmoHeadsUp
import com.android.systemui.notifications.visualalerts.shared.PinnedStatus
import com.android.systemui.statusbar.notification.stack.data.repository.FakeHeadsUpRowRepository
import com.android.systemui.statusbar.notification.stack.data.repository.headsUpNotificationRepository
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
@EnableSceneContainer
@EnableFlags(StatusBarHeadline.FLAG_NAME)
@OptIn(ExperimentalCoroutinesApi::class)
class HeadlineMediaChipsInteractorTest : SysuiTestCase() {

    private val kosmos = testKosmosNew()

    private val underTest: HeadlineMediaChipsInteractor
        get() {
            return kosmos.mediaChipInteractor
        }

    @Test
    @EnableFlags(HeadlineUmo.FLAG_NAME)
    fun chipsById_hasActiveSession_containsInteractor() {
        kosmos.runKairosTest {
            setFakeCurrentMediaData(listOf(fakeActiveMediaData))

            val chips = underTest.chipsById.sample()
            assertThat(chips).containsKey(fakeActiveMediaData.instanceId)

            val mediaChipInteractor = chips[fakeActiveMediaData.instanceId]!!
            val session = mediaChipInteractor.sample().sessionId
            assertThat(session).isEqualTo(fakeActiveMediaData.instanceId)
        }
    }

    @Test
    @EnableFlags(HeadlineUmo.FLAG_NAME)
    fun chipsById_sessionBecomesInactive_removed() {
        kosmos.runKairosTest {
            // Add active session
            setFakeCurrentMediaData(listOf(fakeActiveMediaData))
            var chips = underTest.chipsById.sample()
            assertThat(chips).containsKey(fakeActiveMediaData.instanceId)

            // Remove it by clearing the repository
            mediaRepository.clearCurrentUserMedia()

            chips = underTest.chipsById.sample()
            assertThat(chips).doesNotContainKey(fakeActiveMediaData.instanceId)
        }
    }

    @Test
    @DisableFlags(HeadlineUmo.FLAG_NAME)
    fun chipsById_flagDisabled_empty() {
        kosmos.runKairosTest {
            setFakeCurrentMediaData(listOf(fakeActiveMediaData))
            assertThat(underTest.chipsById.sample()).isEmpty()
        }
    }

    @Test
    @EnableFlags(HeadlineUmo.FLAG_NAME)
    fun mediaChipInteractor_showMediaHun_lifecycle() {
        kosmos.runKairosTest {
            setFakeCurrentMediaData(listOf(fakeActiveMediaData))

            val chips = underTest.chipsById.sample()
            val mediaChipInteractor = chips[fakeActiveMediaData.instanceId]!!

            // Show the alert
            mediaChipInteractor.sample().showMediaAlert()

            // Verify it called showMediaAlert
            val rowRepo =
                headsUpNotificationRepository.orderedHeadsUpRows.value.first {
                    it.key == fakeActiveMediaData.instanceId.toString()
                } as FakeHeadsUpRowRepository

            // Simulate pinned
            rowRepo.pinnedStatus.value = PinnedStatus.PinnedBySystem

            // It should be waiting for isShowing to become false (unpinned)
            assertThat(headsUpNotificationRepository.removedAlerts)
                .doesNotContain(fakeActiveMediaData.instanceId.toString())

            // Simulate unpinned
            rowRepo.pinnedStatus.value = PinnedStatus.NotPinned

            // Verify that it has completed
            assertThat(headsUpNotificationRepository.removedAlerts)
                .contains(fakeActiveMediaData.instanceId.toString())
        }
    }

    @Test
    @EnableFlags(HeadlineUmo.FLAG_NAME)
    fun orderedChipIds_matchesSessionOrder() {
        kosmos.runKairosTest {
            val session1 =
                fakeActiveMediaData.copy(
                    instanceId = InstanceId.fakeInstanceId(1),
                    notificationKey = "key1",
                )
            val session2 =
                fakeActiveMediaData.copy(
                    instanceId = InstanceId.fakeInstanceId(2),
                    notificationKey = "key2",
                )

            setFakeCurrentMediaData(listOf(session1, session2))

            val expectedOrder = kosmos.mediaInteractor.sessions.map { it.key }
            assertThat(expectedOrder).hasSize(2)

            assertThat(underTest.orderedChipIds.sample()).isEqualTo(expectedOrder)
        }
    }

    @Test
    @EnableFlags(HeadlineUmo.FLAG_NAME, UmoHeadsUp.FLAG_NAME, StatusBarHeadline.FLAG_NAME)
    fun showMediaAlertWithExpandable_updatesVisibleHunsLifecycle() {
        kosmos.runKairosTest {
            setFakeCurrentMediaData(listOf(fakeActiveMediaData))

            val chips = underTest.chipsById.sample()
            val mediaChipInteractor = chips[fakeActiveMediaData.instanceId]!!

            // Trigger showMediaAlert with Expandable
            mediaChipInteractor.sample().showMediaAlert(Expandable.empty())
            kosmos.testScope.testScheduler.runCurrent()

            val rowRepo =
                headsUpNotificationRepository.orderedHeadsUpRows.value.first()
                    as FakeHeadsUpRowRepository
            val hunKey = rowRepo.key

            rowRepo.pinnedStatus.value = PinnedStatus.PinnedBySystem
            kosmos.testScope.testScheduler.runCurrent()

            // Verify visibleHuns set contains key while alert is pinned/showing
            assertThat(headsUpNotificationRepository.visibleHuns.value).contains(hunKey)

            // Simulate unpinned
            rowRepo.pinnedStatus.value = PinnedStatus.NotPinned
            kosmos.testScope.testScheduler.runCurrent()

            // Verify visibleHuns set clears key in finally block
            assertThat(headsUpNotificationRepository.visibleHuns.value).doesNotContain(hunKey)
        }
    }
}
