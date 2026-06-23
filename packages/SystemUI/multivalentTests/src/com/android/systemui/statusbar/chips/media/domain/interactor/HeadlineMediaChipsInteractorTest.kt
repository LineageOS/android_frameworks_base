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
import com.android.systemui.SysuiTestCase
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.headline.shared.HeadlineUmo
import com.android.systemui.headline.shared.StatusBarHeadline
import com.android.systemui.kairos.State
import com.android.systemui.kairos.kairos
import com.android.systemui.kairos.mapCheap
import com.android.systemui.kairos.runKairosTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.media.remedia.data.repository.fakeActiveMediaData
import com.android.systemui.media.remedia.data.repository.mediaRepository
import com.android.systemui.media.remedia.data.repository.setFakeCurrentMediaData
import com.android.systemui.notifications.visualalerts.shared.PinnedStatus
import com.android.systemui.statusbar.notification.stack.data.repository.FakeHeadsUpRowRepository
import com.android.systemui.statusbar.notification.stack.data.repository.headsUpNotificationRepository
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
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
        get() = kosmos.mediaChipInteractor

    @Test
    @EnableFlags(HeadlineUmo.FLAG_NAME)
    fun chipsById_hasActiveSession_containsInteractor() =
        kosmos.runKairosTest {
            setFakeCurrentMediaData(listOf(fakeActiveMediaData))

            val chips = underTest.chipsById.sample()
            assertThat(chips).containsKey(fakeActiveMediaData.instanceId)

            val mediaChipInteractor = chips[fakeActiveMediaData.instanceId]!!
            val session = mediaChipInteractor.session.sample()
            assertThat(session.key).isEqualTo(fakeActiveMediaData.instanceId)
        }

    @Test
    @EnableFlags(HeadlineUmo.FLAG_NAME)
    fun chipsById_sessionBecomesInactive_removed() =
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

    @Test
    @DisableFlags(HeadlineUmo.FLAG_NAME)
    fun chipsById_flagDisabled_empty() =
        kosmos.runKairosTest {
            setFakeCurrentMediaData(listOf(fakeActiveMediaData))
            assertThat(underTest.chipsById.sample()).isEmpty()
        }

    @Test
    @EnableFlags(HeadlineUmo.FLAG_NAME)
    fun mediaChipInteractor_showMediaHun_lifecycle() =
        kosmos.runKairosTest {
            setFakeCurrentMediaData(listOf(fakeActiveMediaData))

            val chips = underTest.chipsById.sample()
            val mediaChipInteractor = chips[fakeActiveMediaData.instanceId]!!

            // Activate showMediaAlert spec
            lateinit var alertCompleted: State<Boolean>
            testScope.backgroundScope.launch {
                kairos.activateSpec {
                    alertCompleted =
                        mediaChipInteractor
                            .showMediaAlert()
                            .applySpec()
                            .mapCheap { true }
                            .holdState(false)
                }
            }

            // It should be waiting for isShowing to become true (pinned)
            assertThat(alertCompleted.sample()).isFalse()

            // Verify it called showMediaAlert
            val rowRepo =
                headsUpNotificationRepository.orderedHeadsUpRows.value.first {
                    it.key == fakeActiveMediaData.instanceId.toString()
                } as FakeHeadsUpRowRepository

            // Simulate pinned
            rowRepo.pinnedStatus.value = PinnedStatus.PinnedBySystem

            // Simulate unpinned
            rowRepo.pinnedStatus.value = PinnedStatus.NotPinned

            // Verify that the Events triggered
            assertThat(alertCompleted.sample()).isTrue()
        }
}
