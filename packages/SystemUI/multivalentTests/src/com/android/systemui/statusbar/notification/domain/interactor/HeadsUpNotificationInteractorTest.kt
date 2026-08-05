/*
 * Copyright (C) 2024 The Android Open Source Project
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

@file:OptIn(ExperimentalCoroutinesApi::class)

package com.android.systemui.statusbar.notification.domain.interactor

import android.platform.test.annotations.EnableFlags
import android.testing.TestableLooper.RunWithLooper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.animation.Expandable
import com.android.systemui.concurrency.fakeExecutor
import com.android.systemui.coroutines.collectLastValue
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.headline.shared.EnableHeadline
import com.android.systemui.headline.shared.HeadlineHunAnimation
import com.android.systemui.headline.shared.HeadlineUmo
import com.android.systemui.keyguard.data.repository.FakeKeyguardTransitionRepository
import com.android.systemui.keyguard.data.repository.fakeDeviceEntryFaceAuthRepository
import com.android.systemui.keyguard.data.repository.fakeKeyguardTransitionRepository
import com.android.systemui.keyguard.shared.model.KeyguardState
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.media.controls.data.repository.mediaDataRepository
import com.android.systemui.media.remedia.data.repository.fakeActiveMediaData
import com.android.systemui.media.remedia.domain.model.fakeMediaSessionModel
import com.android.systemui.notifications.visualalerts.headsup.data.repository.FakeHeadsUpRowRepository
import com.android.systemui.notifications.visualalerts.headsup.shared.UmoHeadsUp
import com.android.systemui.notifications.visualalerts.shared.PinnedStatus
import com.android.systemui.shade.data.repository.fakeShadeRepository
import com.android.systemui.shade.shadeTestUtil
import com.android.systemui.statusbar.notification.data.repository.notificationsKeyguardViewStateRepository
import com.android.systemui.statusbar.notification.domain.model.TopPinnedState
import com.android.systemui.statusbar.notification.headsup.AlertingMediaEntryImpl
import com.android.systemui.statusbar.notification.stack.data.repository.FakeHeadsUpNotificationRepository
import com.android.systemui.statusbar.notification.stack.data.repository.headsUpNotificationRepository
import com.android.systemui.statusbar.notification.stack.domain.interactor.headsUpNotificationInteractor
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock

@SmallTest
@RunWithLooper(setAsMainLooper = true)
@RunWith(AndroidJUnit4::class)
@EnableSceneContainer
class HeadsUpNotificationInteractorTest : SysuiTestCase() {
    private val kosmos =
        testKosmos().apply {
            fakeKeyguardTransitionRepository =
                FakeKeyguardTransitionRepository(initInLockscreen = false, testScope = testScope)
        }
    private val testScope = kosmos.testScope
    private val faceAuthRepository by lazy { kosmos.fakeDeviceEntryFaceAuthRepository }
    private val headsUpRepository by lazy { kosmos.headsUpNotificationRepository }
    private val keyguardTransitionRepository by lazy { kosmos.fakeKeyguardTransitionRepository }
    private val keyguardViewStateRepository by lazy {
        kosmos.notificationsKeyguardViewStateRepository
    }
    private val shadeTestUtil by lazy { kosmos.shadeTestUtil }

    private val underTest = kosmos.headsUpNotificationInteractor

    @Test
    fun hasPinnedRows_emptyList_false() {
        testScope.runTest {
            val hasPinnedRows by collectLastValue(underTest.hasPinnedRows)

            assertThat(hasPinnedRows).isFalse()
        }
    }

    @Test
    fun hasPinnedRows_noPinnedRows_false() {
        testScope.runTest {
            val hasPinnedRows by collectLastValue(underTest.hasPinnedRows)
            // WHEN no pinned rows are set
            headsUpRepository.setNotifications(
                fakeHeadsUpRowRepository("key 0"),
                fakeHeadsUpRowRepository("key 1"),
                fakeHeadsUpRowRepository("key 2"),
            )
            runCurrent()

            // THEN hasPinnedRows is false
            assertThat(hasPinnedRows).isFalse()
        }
    }

    @Test
    fun hasPinnedRows_hasPinnedRows_true() {
        testScope.runTest {
            val hasPinnedRows by collectLastValue(underTest.hasPinnedRows)
            // WHEN a pinned rows is set
            headsUpRepository.setNotifications(
                fakeHeadsUpRowRepository("key 0", isPinned = true),
                fakeHeadsUpRowRepository("key 1"),
                fakeHeadsUpRowRepository("key 2"),
            )
            runCurrent()

            // THEN hasPinnedRows is true
            assertThat(hasPinnedRows).isTrue()
        }
    }

    @Test
    fun hasPinnedRows_rowGetsPinnedNormally_true() {
        testScope.runTest {
            val hasPinnedRows by collectLastValue(underTest.hasPinnedRows)
            // GIVEN no rows are pinned
            val rows =
                arrayListOf(
                    fakeHeadsUpRowRepository("key 0"),
                    fakeHeadsUpRowRepository("key 1"),
                    fakeHeadsUpRowRepository("key 2"),
                )
            headsUpRepository.setNotifications(rows)
            runCurrent()

            // WHEN a row gets pinned normally
            rows[0].pinnedStatus.value = PinnedStatus.PinnedBySystem
            runCurrent()

            // THEN hasPinnedRows updates to true
            assertThat(hasPinnedRows).isTrue()
        }
    }

    @Test
    fun hasPinnedRows_rowGetsPinnedByUser_true() {
        testScope.runTest {
            val hasPinnedRows by collectLastValue(underTest.hasPinnedRows)
            // GIVEN no rows are pinned
            val rows =
                arrayListOf(
                    fakeHeadsUpRowRepository("key 0"),
                    fakeHeadsUpRowRepository("key 1"),
                    fakeHeadsUpRowRepository("key 2"),
                )
            headsUpRepository.setNotifications(rows)
            runCurrent()

            // WHEN a row gets pinned due to a chip tap
            rows[0].pinnedStatus.value = PinnedStatus.PinnedByUser
            runCurrent()

            // THEN hasPinnedRows updates to true
            assertThat(hasPinnedRows).isTrue()
        }
    }

    @Test
    fun hasPinnedRows_rowGetsUnPinned_false() {
        testScope.runTest {
            val hasPinnedRows by collectLastValue(underTest.hasPinnedRows)
            // GIVEN one row is pinned
            val rows =
                arrayListOf(
                    fakeHeadsUpRowRepository("key 0", isPinned = true),
                    fakeHeadsUpRowRepository("key 1"),
                    fakeHeadsUpRowRepository("key 2"),
                )
            headsUpRepository.setNotifications(rows)
            runCurrent()

            // THEN that row gets unpinned
            rows[0].pinnedStatus.value = PinnedStatus.NotPinned
            runCurrent()

            // THEN hasPinnedRows updates to false
            assertThat(hasPinnedRows).isFalse()
        }
    }

    @Test
    fun activeRows_noRows_isEmpty() {
        testScope.runTest {
            val activeHeadsUpRows by collectLastValue(underTest.activeHeadsUpRowKeys)

            assertThat(activeHeadsUpRows).isEmpty()
        }
    }

    @Test
    fun pinnedRows_noRows_isEmpty() {
        testScope.runTest {
            val pinnedHeadsUpRows by collectLastValue(underTest.pinnedHeadsUpRowKeys)

            assertThat(pinnedHeadsUpRows).isEmpty()
        }
    }

    @Test
    fun pinnedRows_noPinnedRows_isEmpty() {
        testScope.runTest {
            val pinnedHeadsUpRows by collectLastValue(underTest.pinnedHeadsUpRowKeys)
            // WHEN no rows are pinned
            headsUpRepository.setNotifications(
                fakeHeadsUpRowRepository("key 0"),
                fakeHeadsUpRowRepository("key 1"),
                fakeHeadsUpRowRepository("key 2"),
            )
            runCurrent()

            // THEN all rows are filtered
            assertThat(pinnedHeadsUpRows).isEmpty()
        }
    }

    @Test
    fun activeRows_noPinnedRows_containsAllRows() {
        testScope.runTest {
            val activeHeadsUpRows by collectLastValue(underTest.activeHeadsUpRowKeys)
            // WHEN no rows are pinned
            val rows =
                arrayListOf(
                    fakeHeadsUpRowRepository("key 0"),
                    fakeHeadsUpRowRepository("key 1"),
                    fakeHeadsUpRowRepository("key 2"),
                )
            headsUpRepository.setNotifications(rows)
            runCurrent()

            // THEN all rows are present
            assertThat(activeHeadsUpRows).containsExactly(rows[0], rows[1], rows[2])
        }
    }

    @Test
    fun pinnedRows_hasPinnedRows_containsPinnedRows() {
        testScope.runTest {
            val pinnedHeadsUpRows by collectLastValue(underTest.pinnedHeadsUpRowKeys)
            // WHEN some rows are pinned
            val rows =
                arrayListOf(
                    fakeHeadsUpRowRepository("key 0", isPinned = true),
                    fakeHeadsUpRowRepository("key 1", isPinned = true),
                    fakeHeadsUpRowRepository("key 2"),
                )
            headsUpRepository.setNotifications(rows)
            runCurrent()

            // THEN the unpinned rows are filtered
            assertThat(pinnedHeadsUpRows).containsExactly(rows[0], rows[1])
        }
    }

    @Test
    fun pinnedRows_hasPinnedRows_containsAllRows() {
        testScope.runTest {
            val activeHeadsUpRows by collectLastValue(underTest.activeHeadsUpRowKeys)
            // WHEN no rows are pinned
            val rows =
                arrayListOf(
                    fakeHeadsUpRowRepository("key 0", isPinned = true),
                    fakeHeadsUpRowRepository("key 1", isPinned = true),
                    fakeHeadsUpRowRepository("key 2"),
                )
            headsUpRepository.setNotifications(rows)
            runCurrent()

            // THEN all rows are present
            assertThat(activeHeadsUpRows).containsExactly(rows[0], rows[1], rows[2])
        }
    }

    @Test
    fun pinnedRows_rowGetsPinned_containsPinnedRows() {
        testScope.runTest {
            val pinnedHeadsUpRows by collectLastValue(underTest.pinnedHeadsUpRowKeys)
            // GIVEN some rows are pinned
            val rows =
                arrayListOf(
                    fakeHeadsUpRowRepository("key 0", isPinned = true),
                    fakeHeadsUpRowRepository("key 1", isPinned = true),
                    fakeHeadsUpRowRepository("key 2"),
                )
            headsUpRepository.setNotifications(rows)
            runCurrent()

            // WHEN all rows gets pinned
            rows[2].pinnedStatus.value = PinnedStatus.PinnedBySystem
            runCurrent()

            // THEN no rows are filtered
            assertThat(pinnedHeadsUpRows).containsExactly(rows[0], rows[1], rows[2])
        }
    }

    @Test
    fun activeRows_rowGetsPinned_containsAllRows() {
        testScope.runTest {
            val activeHeadsUpRows by collectLastValue(underTest.activeHeadsUpRowKeys)
            // GIVEN some rows are pinned
            val rows =
                arrayListOf(
                    fakeHeadsUpRowRepository("key 0", isPinned = true),
                    fakeHeadsUpRowRepository("key 1", isPinned = true),
                    fakeHeadsUpRowRepository("key 2"),
                )
            headsUpRepository.setNotifications(rows)
            runCurrent()

            // THEN all rows are present
            assertThat(activeHeadsUpRows).containsExactly(rows[0], rows[1], rows[2])

            // WHEN all rows gets pinned
            rows[2].pinnedStatus.value = PinnedStatus.PinnedBySystem
            runCurrent()

            // THEN no change
            assertThat(activeHeadsUpRows).containsExactly(rows[0], rows[1], rows[2])
        }
    }

    @Test
    fun pinnedRows_allRowsPinned_containsAllRows() {
        testScope.runTest {
            val pinnedHeadsUpRows by collectLastValue(underTest.pinnedHeadsUpRowKeys)
            // WHEN all rows are pinned
            val rows =
                arrayListOf(
                    fakeHeadsUpRowRepository("key 0", isPinned = true),
                    fakeHeadsUpRowRepository("key 1", isPinned = true),
                    fakeHeadsUpRowRepository("key 2", isPinned = true),
                )
            headsUpRepository.setNotifications(rows)
            runCurrent()

            // THEN no rows are filtered
            assertThat(pinnedHeadsUpRows).containsExactly(rows[0], rows[1], rows[2])
        }
    }

    @Test
    fun activeRows_allRowsPinned_containsAllRows() {
        testScope.runTest {
            val activeHeadsUpRows by collectLastValue(underTest.activeHeadsUpRowKeys)
            // WHEN all rows are pinned
            val rows =
                arrayListOf(
                    fakeHeadsUpRowRepository("key 0", isPinned = true),
                    fakeHeadsUpRowRepository("key 1", isPinned = true),
                    fakeHeadsUpRowRepository("key 2", isPinned = true),
                )
            headsUpRepository.setNotifications(rows)
            runCurrent()

            // THEN no rows are filtered
            assertThat(activeHeadsUpRows).containsExactly(rows[0], rows[1], rows[2])
        }
    }

    @Test
    fun pinnedRows_rowGetsUnPinned_containsPinnedRows() {
        testScope.runTest {
            val pinnedHeadsUpRows by collectLastValue(underTest.pinnedHeadsUpRowKeys)
            // GIVEN all rows are pinned
            val rows =
                arrayListOf(
                    fakeHeadsUpRowRepository("key 0", isPinned = true),
                    fakeHeadsUpRowRepository("key 1", isPinned = true),
                    fakeHeadsUpRowRepository("key 2", isPinned = true),
                )
            headsUpRepository.setNotifications(rows)
            runCurrent()

            // WHEN a row gets unpinned
            rows[0].pinnedStatus.value = PinnedStatus.NotPinned
            runCurrent()

            // THEN the unpinned row is filtered
            assertThat(pinnedHeadsUpRows).containsExactly(rows[1], rows[2])
        }
    }

    @Test
    fun activeRows_rowGetsUnPinned_containsAllRows() {
        testScope.runTest {
            val activeHeadsUpRows by collectLastValue(underTest.activeHeadsUpRowKeys)
            // GIVEN all rows are pinned
            val rows =
                arrayListOf(
                    fakeHeadsUpRowRepository("key 0", isPinned = true),
                    fakeHeadsUpRowRepository("key 1", isPinned = true),
                    fakeHeadsUpRowRepository("key 2", isPinned = true),
                )
            headsUpRepository.setNotifications(rows)
            runCurrent()

            // WHEN a row gets unpinned
            rows[0].pinnedStatus.value = PinnedStatus.NotPinned
            runCurrent()

            // THEN all rows are still present
            assertThat(activeHeadsUpRows).containsExactly(rows[0], rows[1], rows[2])
        }
    }

    @Test
    fun pinnedRows_rowGetsPinnedAndUnPinned_containsTheSameInstance() {
        testScope.runTest {
            val pinnedHeadsUpRows by collectLastValue(underTest.pinnedHeadsUpRowKeys)

            val rows =
                arrayListOf(
                    fakeHeadsUpRowRepository("key 0"),
                    fakeHeadsUpRowRepository("key 1"),
                    fakeHeadsUpRowRepository("key 2"),
                )
            headsUpRepository.setNotifications(rows)
            runCurrent()

            rows[0].pinnedStatus.value = PinnedStatus.PinnedBySystem
            runCurrent()
            assertThat(pinnedHeadsUpRows).containsExactly(rows[0])

            rows[0].pinnedStatus.value = PinnedStatus.NotPinned
            runCurrent()
            assertThat(pinnedHeadsUpRows).isEmpty()

            rows[0].pinnedStatus.value = PinnedStatus.PinnedBySystem
            runCurrent()
            assertThat(pinnedHeadsUpRows).containsExactly(rows[0])
        }
    }

    @Test
    fun statusBarHeadsUpState_pinnedBySystem() {
        testScope.runTest {
            val state by collectLastValue(underTest.statusBarHeadsUpState)
            val status by collectLastValue(underTest.statusBarHeadsUpStatus)

            headsUpRepository.setNotifications(
                FakeHeadsUpRowRepository(key = "key 0", pinnedStatus = PinnedStatus.PinnedBySystem)
            )
            runCurrent()

            assertThat(state).isEqualTo(TopPinnedState.Pinned("key 0", PinnedStatus.PinnedBySystem))
            assertThat(status).isEqualTo(PinnedStatus.PinnedBySystem)
        }
    }

    @Test
    fun statusBarHeadsUpState_pinnedByUser() {
        testScope.runTest {
            val state by collectLastValue(underTest.statusBarHeadsUpState)
            val status by collectLastValue(underTest.statusBarHeadsUpStatus)

            headsUpRepository.setNotifications(
                FakeHeadsUpRowRepository(key = "key 0", pinnedStatus = PinnedStatus.PinnedByUser)
            )
            runCurrent()

            assertThat(state).isEqualTo(TopPinnedState.Pinned("key 0", PinnedStatus.PinnedByUser))
            assertThat(status).isEqualTo(PinnedStatus.PinnedByUser)
        }
    }

    @Test
    fun statusBarHeadsUpState_withoutPinnedNotifications_notPinned() {
        testScope.runTest {
            val state by collectLastValue(underTest.statusBarHeadsUpState)
            val status by collectLastValue(underTest.statusBarHeadsUpStatus)

            headsUpRepository.setNotifications(
                FakeHeadsUpRowRepository(key = "key 0", pinnedStatus = PinnedStatus.NotPinned)
            )
            runCurrent()

            assertThat(state).isEqualTo(TopPinnedState.NothingPinned)
            assertThat(status).isEqualTo(PinnedStatus.NotPinned)
        }
    }

    @Test
    fun topHeadsUpRowIfPinned_returnsNullWhenNotPinned() {
        testScope.runTest {
            val topHeadsUpRowIfPinned by collectLastValue(underTest.topHeadsUpRowIfPinned)

            headsUpRepository.setNotifications(
                FakeHeadsUpRowRepository(key = "key 0", pinnedStatus = PinnedStatus.NotPinned)
            )
            runCurrent()

            assertThat(topHeadsUpRowIfPinned).isNull()
        }
    }

    @Test
    fun topHeadsUpRowIfPinned_returnsTopRowWhenPinned() {
        testScope.runTest {
            val topHeadsUpRowIfPinned by collectLastValue(underTest.topHeadsUpRowIfPinned)

            val row =
                FakeHeadsUpRowRepository(key = "key 0", pinnedStatus = PinnedStatus.PinnedBySystem)
            headsUpRepository.setNotifications(row)
            runCurrent()

            assertThat(topHeadsUpRowIfPinned).isEqualTo(row)
        }
    }

    @Test
    fun statusBarHeadsUpState_whenShadeExpanded_false() {
        testScope.runTest {
            val state by collectLastValue(underTest.statusBarHeadsUpState)
            val status by collectLastValue(underTest.statusBarHeadsUpStatus)

            // WHEN a row is pinned
            headsUpRepository.setNotifications(fakeHeadsUpRowRepository("key 0", isPinned = true))
            runCurrent()
            // AND the shade is expanded
            shadeTestUtil.setShadeExpansion(1.0f)
            // Needed if SceneContainer flag is off: `ShadeTestUtil.setShadeExpansion(1f)`
            // incorrectly causes `ShadeInteractor.isShadeFullyCollapsed` to emit `true`, when it
            // should emit `false`.
            kosmos.fakeShadeRepository.setLegacyShadeExpansion(1.0f)

            assertThat(state).isEqualTo(TopPinnedState.NothingPinned)
            assertThat(status!!.isPinned).isFalse()
        }
    }

    @Test
    fun statusBarHeadsUpState_notificationsAreHidden_false() {
        testScope.runTest {
            val state by collectLastValue(underTest.statusBarHeadsUpState)
            val status by collectLastValue(underTest.statusBarHeadsUpStatus)

            // WHEN a row is pinned
            headsUpRepository.setNotifications(fakeHeadsUpRowRepository("key 0", isPinned = true))
            runCurrent()
            // AND the notifications are hidden
            keyguardViewStateRepository.areNotificationsFullyHidden.value = true

            assertThat(state).isEqualTo(TopPinnedState.NothingPinned)
            assertThat(status!!.isPinned).isFalse()
        }
    }

    @Test
    fun statusBarHeadsUpState_onLockScreen_false() {
        testScope.runTest {
            val state by collectLastValue(underTest.statusBarHeadsUpState)
            val status by collectLastValue(underTest.statusBarHeadsUpStatus)

            // WHEN a row is pinned
            headsUpRepository.setNotifications(fakeHeadsUpRowRepository("key 0", isPinned = true))
            runCurrent()
            // AND the lock screen is shown
            keyguardTransitionRepository.emitInitialStepsFromOff(
                to = KeyguardState.LOCKSCREEN,
                testSetup = true,
            )

            assertThat(state).isEqualTo(TopPinnedState.NothingPinned)
            assertThat(status!!.isPinned).isFalse()
        }
    }

    @Test
    fun statusBarHeadsUpState_onByPassLockScreen_true() {
        testScope.runTest {
            val state by collectLastValue(underTest.statusBarHeadsUpState)
            val status by collectLastValue(underTest.statusBarHeadsUpStatus)

            // WHEN a row is pinned
            headsUpRepository.setNotifications(fakeHeadsUpRowRepository("key 0", isPinned = true))
            runCurrent()
            // AND the lock screen is shown
            keyguardTransitionRepository.emitInitialStepsFromOff(
                to = KeyguardState.LOCKSCREEN,
                testSetup = true,
            )
            // AND bypass is enabled
            faceAuthRepository.isBypassEnabled.value = true

            assertThat(state).isInstanceOf(TopPinnedState.Pinned::class.java)
            assertThat(status!!.isPinned).isTrue()
        }
    }

    @Test
    fun statusBarHeadsUpState_onByPassLockScreen_withoutNotifications_false() {
        testScope.runTest {
            val state by collectLastValue(underTest.statusBarHeadsUpState)
            val status by collectLastValue(underTest.statusBarHeadsUpStatus)

            // WHEN no pinned rows
            // AND the lock screen is shown
            keyguardTransitionRepository.emitInitialStepsFromOff(
                to = KeyguardState.LOCKSCREEN,
                testSetup = true,
            )
            // AND bypass is enabled
            faceAuthRepository.isBypassEnabled.value = true

            assertThat(state).isEqualTo(TopPinnedState.NothingPinned)
            assertThat(status!!.isPinned).isFalse()
        }
    }

    @Test
    @EnableFlags(HeadlineHunAnimation.FLAG_NAME)
    fun testHunExpandables_areUpdated() {
        kosmos.runTest {
            val expandables by collectLastValue(underTest.hunExpandables)
            assertThat(expandables).isEmpty()

            val notifKey = "test"
            val expandable = mock<Expandable>()

            // WHEN an expandable is added
            underTest.setHunExpandables(mapOf(notifKey to expandable))
            // THEN the map is updated
            assertThat(expandables).hasSize(1)
            assertThat(expandables!![notifKey]).isEqualTo(expandable)

            // WHEN an expandable is removed
            underTest.setHunExpandables(mapOf())
            // THEN the map is updated
            assertThat(expandables).isEmpty()
        }
    }

    @Test
    @EnableFlags(HeadlineHunAnimation.FLAG_NAME)
    fun testVisibleHuns_areUpdated() {
        kosmos.runTest {
            val huns by collectLastValue(underTest.visibleHuns)
            assertThat(huns).isEmpty()

            val notifKey1 = "notif1"
            val notifKey2 = "notif2"

            // WHEN a visible HUN key is added
            underTest.addVisibleHun(notifKey1)
            // THEN the set is updated
            assertThat(huns).hasSize(1)
            assertThat(huns!!.contains(notifKey1)).isTrue()

            // WHEN another visible HUN key is added
            underTest.addVisibleHun(notifKey2)
            // THEN the set is updated
            assertThat(huns).hasSize(2)
            assertThat(huns!!.contains(notifKey1)).isTrue()
            assertThat(huns!!.contains(notifKey2)).isTrue()

            // WHEN a visible HUN key is removed
            underTest.removeVisibleHun(notifKey1)
            // THEN the set is updated
            assertThat(huns).hasSize(1)
            assertThat(huns!!.contains(notifKey2)).isTrue()

            // WHEN the last visible HUN key is removed
            underTest.removeVisibleHun(notifKey2)
            // THEN the set is empty
            assertThat(huns).isEmpty()
        }
    }

    private fun fakeHeadsUpRowRepository(key: String, isPinned: Boolean = false) =
        FakeHeadsUpRowRepository(key = key, isPinned = isPinned)

    @Test
    @EnableFlags(HeadlineUmo.FLAG_NAME, UmoHeadsUp.FLAG_NAME)
    fun mediaHun_onSwipeUp_removesNotificationCorrectly() {
        testScope.runTest {
            // GIVEN a pinned media HUN
            val session = kosmos.fakeMediaSessionModel
            val mediaAlert = AlertingMediaEntryImpl(session.key)
            val row = FakeHeadsUpRowRepository(key = mediaAlert.key, elementKey = mediaAlert)
            headsUpRepository.setNotifications(row)
            runCurrent()

            val hunInteractor = underTest.headsUpMedia(row)
            assertThat(hunInteractor).isNotNull()

            // WHEN onSwipeUp is called
            hunInteractor!!.onSwipeUp()

            // THEN the correct notification is removed with releaseImmediately = true
            val fakeRepo = headsUpRepository as FakeHeadsUpNotificationRepository
            assertThat(fakeRepo.removedNotifications).hasSize(1)
            val removed = fakeRepo.removedNotifications[0]
            assertThat(removed.key).isEqualTo(mediaAlert.key)
            assertThat(removed.releaseImmediately).isTrue()
            assertThat(removed.reason).isEqualTo("media hun swipe up")
        }
    }

    @Test
    @EnableFlags(HeadlineUmo.FLAG_NAME, UmoHeadsUp.FLAG_NAME)
    fun mediaHun_onSwipeDismiss_removesHunAndChip() {
        testScope.runTest {
            // GIVEN a media HUN
            val session = kosmos.fakeMediaSessionModel
            val mediaAlert = AlertingMediaEntryImpl(session.key)
            val row = FakeHeadsUpRowRepository(key = mediaAlert.key, elementKey = mediaAlert)
            headsUpRepository.setNotifications(row)

            val mediaData = kosmos.fakeActiveMediaData.copy(instanceId = session.key)
            kosmos.mediaDataRepository.addMediaEntry(mediaAlert.key, mediaData)
            runCurrent()

            val hunInteractor = underTest.headsUpMedia(row)
            assertThat(hunInteractor).isNotNull()

            // WHEN onSwipeDismiss is called
            hunInteractor!!.onSwipeDismiss()

            // THEN the HUN is removed with releaseImmediately = true
            val fakeRepo = headsUpRepository as FakeHeadsUpNotificationRepository
            assertThat(fakeRepo.removedNotifications).hasSize(1)
            val removed = fakeRepo.removedNotifications[0]
            assertThat(removed.key).isEqualTo(mediaAlert.key)
            assertThat(removed.releaseImmediately).isTrue()
            assertThat(removed.reason).isEqualTo("media hun swipe dismiss")

            // AND the media card stays in carousel but is marked inactive
            kosmos.fakeExecutor.runAllReady()
            runCurrent()
            val mediaEntry = kosmos.mediaDataRepository.mediaEntries.value[mediaAlert.key]
            assertThat(mediaEntry).isNotNull()
            assertThat(mediaEntry!!.active).isFalse()
        }
    }

    @Test
    @EnableFlags(HeadlineUmo.FLAG_NAME, UmoHeadsUp.FLAG_NAME)
    fun mediaHun_onTouchDown_pausesTimer() = testScope.runTest {
        // GIVEN a media HUN
        val session = kosmos.fakeMediaSessionModel
        val mediaAlert = AlertingMediaEntryImpl(session.key)
        val row = FakeHeadsUpRowRepository(key = mediaAlert.key, elementKey = mediaAlert)
        headsUpRepository.setNotifications(row)
        runCurrent()

        val interactor = underTest.headsUpMedia(row)
        assertThat(interactor).isNotNull()

        // WHEN onTouchDown is called
        interactor!!.onTouchDown()

        // THEN the timer is paused
        val fakeRepo = headsUpRepository as FakeHeadsUpNotificationRepository
        assertThat(fakeRepo.pausedTimers[mediaAlert.key]).isTrue()
    }

    @Test
    @EnableFlags(HeadlineUmo.FLAG_NAME, UmoHeadsUp.FLAG_NAME)
    fun mediaHun_onTouchUp_resumesTimerAndResetsTimeout() = testScope.runTest {
        // GIVEN a media HUN
        val session = kosmos.fakeMediaSessionModel
        val mediaAlert = AlertingMediaEntryImpl(session.key)
        val row = FakeHeadsUpRowRepository(key = mediaAlert.key, elementKey = mediaAlert)
        headsUpRepository.setNotifications(row)
        runCurrent()

        val interactor = underTest.headsUpMedia(row)
        assertThat(interactor).isNotNull()

        // WHEN onTouchUp is called
        interactor!!.onTouchUp()

        // THEN the timer is resumed (paused = false)
        val fakeRepo = headsUpRepository as FakeHeadsUpNotificationRepository
        assertThat(fakeRepo.pausedTimers[mediaAlert.key]).isFalse()

        // AND the timeout is reset
        assertThat(fakeRepo.resetTimeoutKeys).contains(mediaAlert.key)
    }

    @Test
    @EnableHeadline
    fun testSnooze_resetsHunStates() = kosmos.runTest {
        // GIVEN two HUNs
        headsUpRepository.hunExpandables.value =
            mapOf("key1" to mock<Expandable>(), "key2" to mock<Expandable>())
        headsUpRepository.visibleHuns.value = setOf("key1", "key2")

        // WHEN snooze is called
        underTest.snooze()

        // THEN the HUN states are reset
        assertThat(headsUpRepository.hunExpandables.value).isEmpty()
        assertThat(headsUpRepository.visibleHuns.value).isEmpty()
    }
}
