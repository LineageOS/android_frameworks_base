/*
 * Copyright (C) 2018 The Android Open Source Project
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
package com.android.systemui.statusbar.notification.headsup

import android.app.Notification
import android.app.Notification.FLAG_PROMOTED_ONGOING
import android.app.PendingIntent
import android.app.Person
import android.os.Handler
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.FlagsParameterization
import android.testing.TestableLooper.RunWithLooper
import android.view.accessibility.accessibilityManager
import android.view.accessibility.accessibilityManagerWrapper
import androidx.test.filters.SmallTest
import com.android.internal.logging.uiEventLoggerFake
import com.android.systemui.SysuiTestCase
import com.android.systemui.concurrency.fakeExecutor
import com.android.systemui.dump.dumpManager
import com.android.systemui.flags.BrokenWithSceneContainer
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.flags.andSceneContainer
import com.android.systemui.headline.shared.EnableHeadline
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.useUnconfinedTestDispatcher
import com.android.systemui.notifications.visualalerts.briefs.shared.EnableNotifBriefs
import com.android.systemui.notifications.visualalerts.shared.PinnedStatus
import com.android.systemui.res.R
import com.android.systemui.scene.data.repository.Idle
import com.android.systemui.scene.data.repository.Transition
import com.android.systemui.scene.data.repository.setSceneTransition
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.shade.domain.interactor.enableSingleShade
import com.android.systemui.shade.domain.interactor.shadeInteractor
import com.android.systemui.shade.shadeTestUtil
import com.android.systemui.statusbar.StatusBarState
import com.android.systemui.statusbar.notification.collection.NotificationEntry
import com.android.systemui.statusbar.notification.collection.NotificationEntryBuilder
import com.android.systemui.statusbar.notification.collection.provider.resetHeadsUpSuppressCommandProvider
import com.android.systemui.statusbar.notification.collection.provider.visualStabilityProvider
import com.android.systemui.statusbar.notification.collection.render.GroupMembershipManager
import com.android.systemui.statusbar.notification.row.ExpandableNotificationRow
import com.android.systemui.statusbar.notification.row.createRow
import com.android.systemui.statusbar.notification.shared.SuppressReorderingAllowedDuringInteraction
import com.android.systemui.statusbar.phone.keyguardBypassController
import com.android.systemui.statusbar.policy.configurationController
import com.android.systemui.statusbar.sysuiStatusBarStateController
import com.android.systemui.testKosmos
import com.android.systemui.util.concurrency.mockExecutorHandler
import com.android.systemui.util.kotlin.javaAdapter
import com.android.systemui.util.mockito.withArgCaptor
import com.android.systemui.util.settings.fakeGlobalSettings
import com.android.systemui.util.time.fakeSystemClock
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import org.junit.Before
import org.junit.Ignore
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import platform.test.runner.parameterized.ParameterizedAndroidJunit4
import platform.test.runner.parameterized.Parameters

@SmallTest
@RunWith(ParameterizedAndroidJunit4::class)
@RunWithLooper
class HeadsUpManagerImplTest(flags: FlagsParameterization) : SysuiTestCase() {
    init {
        mSetFlagsRule.setFlagsParameterization(flags)
    }

    private val kosmos = testKosmos().useUnconfinedTestDispatcher()

    private val groupManager = mock<GroupMembershipManager>()
    private val bgHandler = mock<Handler>()
    private val headsUpManagerLogger = mock<HeadsUpManagerLogger>()

    val statusBarStateController = kosmos.sysuiStatusBarStateController
    private val globalSettings = kosmos.fakeGlobalSettings
    private val systemClock = kosmos.fakeSystemClock
    private val executor = kosmos.fakeExecutor
    private val uiEventLoggerFake = kosmos.uiEventLoggerFake

    private lateinit var avalancheController: AvalancheController
    private lateinit var underTest: HeadsUpManagerImpl

    @Before
    fun setUp() {
        mContext.getOrCreateTestableResources().apply {
            this.addOverride(R.integer.ambient_notification_extension_time, TEST_EXTENSION_TIME)
            this.addOverride(R.integer.touch_acceptance_delay, TEST_TOUCH_ACCEPTANCE_TIME)
            this.addOverride(
                R.integer.heads_up_notification_minimum_time,
                TEST_MINIMUM_DISPLAY_TIME_DEFAULT,
            )
            this.addOverride(
                R.integer.heads_up_notification_minimum_time_with_throttling,
                TEST_MINIMUM_DISPLAY_TIME_DEFAULT,
            )
            this.addOverride(
                R.integer.heads_up_notification_minimum_time_for_user_initiated,
                TEST_MINIMUM_DISPLAY_TIME_FOR_USER_INITIATED,
            )
            this.addOverride(R.integer.heads_up_notification_decay, TEST_AUTO_DISMISS_TIME)
            this.addOverride(
                R.integer.sticky_heads_up_notification_time,
                TEST_STICKY_AUTO_DISMISS_TIME,
            )
        }

        allowTestableLooperAsMainThread()

        whenever(kosmos.keyguardBypassController.bypassEnabled).thenReturn(false)
        kosmos.visualStabilityProvider.isReorderingAllowed = true
        avalancheController =
            AvalancheController(
                kosmos.dumpManager,
                uiEventLoggerFake,
                headsUpManagerLogger,
                bgHandler,
            )
        underTest =
            HeadsUpManagerImpl(
                mContext,
                headsUpManagerLogger,
                statusBarStateController,
                kosmos.keyguardBypassController,
                kosmos.visualStabilityProvider,
                kosmos.configurationController,
                mockExecutorHandler(executor),
                globalSettings,
                systemClock,
                executor,
                kosmos.accessibilityManagerWrapper,
                uiEventLoggerFake,
                kosmos.javaAdapter,
                kosmos.shadeInteractor,
                avalancheController,
                kosmos.resetHeadsUpSuppressCommandProvider,
            )
    }

    @Test
    fun testHasNotifications_headsUpManagerMapNotEmpty_true() {
        val entry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)
        underTest.showNotification(entry)

        assertThat(underTest.mHeadsUpEntryMap).isNotEmpty()
        assertThat(underTest.hasNotifications()).isTrue()
    }

    @Test
    fun testHasNotifications_avalancheMapNotEmpty_true() {
        val notifEntry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)
        val headsUpEntry = underTest.createHeadsUpEntry(notifEntry)
        avalancheController.addToNext(headsUpEntry) {}

        assertThat(avalancheController.getWaitingEntryList()).isNotEmpty()
        assertThat(underTest.hasNotifications()).isTrue()
    }

    @Test
    fun testHasNotifications_false() {
        assertThat(underTest.mHeadsUpEntryMap).isEmpty()
        assertThat(avalancheController.getWaitingEntryList()).isEmpty()
        assertThat(underTest.hasNotifications()).isFalse()
    }

    @Test
    fun pinnedHeadsUpStatuses_noHeadsUp() {
        assertThat(underTest.hasPinnedHeadsUp()).isFalse()
        assertThat(underTest.pinnedHeadsUpStatus()).isEqualTo(PinnedStatus.NotPinned)
    }

    @Test
    fun pinnedHeadsUpStatuses_fromSystem() {
        val entry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)
        entry.row = kosmos.createRow()
        underTest.showNotification(entry, isFromUserOpenAction = false)

        assertThat(underTest.hasPinnedHeadsUp()).isTrue()
        assertThat(underTest.pinnedHeadsUpStatus()).isEqualTo(PinnedStatus.PinnedBySystem)
    }

    @Test
    fun pinnedHeadsUpStatuses_fromUser() {
        val entry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)
        entry.row = kosmos.createRow()
        underTest.showNotification(entry, isFromUserOpenAction = true)

        assertThat(underTest.hasPinnedHeadsUp()).isTrue()
        assertThat(underTest.pinnedHeadsUpStatus()).isEqualTo(PinnedStatus.PinnedByUser)
    }

    @Test
    fun testGetHeadsUpEntryList_includesAvalancheEntryList() {
        val notifEntry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)
        val headsUpEntry = underTest.createHeadsUpEntry(notifEntry)
        avalancheController.addToNext(headsUpEntry) {}

        assertThat(underTest.headsUpEntryList).contains(headsUpEntry)
    }

    @Test
    fun testGetHeadsUpEntry_returnsAvalancheEntry() {
        val notifEntry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)
        val headsUpEntry = underTest.createHeadsUpEntry(notifEntry)
        avalancheController.addToNext(headsUpEntry) {}

        assertThat(underTest.getHeadsUpEntry(notifEntry.key)).isEqualTo(headsUpEntry)
    }

    @Test
    fun testShowNotification_notFromUser_addsEntry() {
        val entry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)

        underTest.showNotification(entry, isFromUserOpenAction = false)

        assertThat(underTest.isHeadsUpEntry(entry.key)).isTrue()
        assertThat(underTest.hasNotifications()).isTrue()
        assertThat(underTest.getAlert(entry.key)?.entry).isEqualTo(entry)
    }

    @Test
    fun testShowNotification_fromUser_addsEntry() {
        val entry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)

        underTest.showNotification(entry, isFromUserOpenAction = true)

        assertThat(underTest.isHeadsUpEntry(entry.key)).isTrue()
        assertThat(underTest.hasNotifications()).isTrue()
        assertThat(underTest.getAlert(entry.key)?.entry).isEqualTo(entry)
    }

    @Test
    fun testShowNotification_notFromUser_autoDismisses() {
        val entry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)

        underTest.showNotification(entry, isFromUserOpenAction = false)
        systemClock.advanceTime((TEST_AUTO_DISMISS_TIME * 3 / 2).toLong())

        assertThat(underTest.isHeadsUpEntry(entry.key)).isFalse()
    }

    @Test
    fun testShowNotification_isFromUser_autoDismisses() {
        val entry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)

        underTest.showNotification(entry, isFromUserOpenAction = true)
        systemClock.advanceTime((TEST_AUTO_DISMISS_TIME * 3 / 2).toLong())

        assertThat(underTest.isHeadsUpEntry(entry.key)).isFalse()
    }

    @Test
    fun testRemoveNotification_notFromUser_removeDeferred() {
        val entry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)

        underTest.showNotification(entry, isFromUserOpenAction = false)

        val removedImmediately =
            underTest.removeNotification(
                entry.key,
                /* releaseImmediately= */ false,
                "removeDeferred",
            )
        assertThat(removedImmediately).isFalse()
        assertThat(underTest.isHeadsUpEntry(entry.key)).isTrue()
    }

    @Test
    fun testRemoveNotification_fromUser_removeDeferred() {
        val entry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)

        underTest.showNotification(entry, isFromUserOpenAction = true)

        val removedImmediately =
            underTest.removeNotification(
                entry.key,
                /* releaseImmediately= */ false,
                "removeDeferred",
            )
        assertThat(removedImmediately).isFalse()
        assertThat(underTest.isHeadsUpEntry(entry.key)).isTrue()
    }

    @Test
    fun testRemoveNotification_notFromUser_forceRemove() {
        val entry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)

        underTest.showNotification(entry, isFromUserOpenAction = false)

        val removedImmediately =
            underTest.removeNotification(entry.key, /* releaseImmediately= */ true, "forceRemove")
        assertThat(removedImmediately).isTrue()
        assertThat(underTest.isHeadsUpEntry(entry.key)).isFalse()
    }

    @Test
    fun testRemoveNotification_isFromUser_forceRemove() {
        val entry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)

        underTest.showNotification(entry, isFromUserOpenAction = true)

        val removedImmediately =
            underTest.removeNotification(entry.key, /* releaseImmediately= */ true, "forceRemove")
        assertThat(removedImmediately).isTrue()
        assertThat(underTest.isHeadsUpEntry(entry.key)).isFalse()
    }

    @Test
    fun testReleaseAllImmediately() {
        for (i in 0 until 4) {
            val entry = HeadsUpManagerTestUtil.createEntry(i, mContext)
            entry.row = kosmos.createRow()
            val isFromUserOpenAction = i % 2 == 0
            underTest.showNotification(entry, isFromUserOpenAction)
        }

        underTest.releaseAllImmediately("test")

        assertThat(underTest.allEntries.count()).isEqualTo(0)
    }

    @Test
    fun testCanRemoveImmediately_notShownLongEnough_notFromUser() {
        val entry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)

        underTest.showNotification(entry, isFromUserOpenAction = false)

        // The entry has just been added so we should not remove immediately.
        assertThat(underTest.canRemoveImmediately(entry.key)).isFalse()
    }

    @Test
    fun testCanRemoveImmediately_notShownLongEnough_fromUser() {
        val entry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)

        underTest.showNotification(entry, isFromUserOpenAction = true)

        // The entry has just been added so we should not remove immediately.
        assertThat(underTest.canRemoveImmediately(entry.key)).isFalse()
    }

    @Test
    fun testHunRemovedLogging() {
        val notifEntry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)
        val headsUpEntry = underTest.createHeadsUpEntry(notifEntry)
        headsUpEntry.setRowPinnedStatus(PinnedStatus.NotPinned)

        underTest.onEntryRemoved(headsUpEntry, "test")

        val adapter = withArgCaptor {
            verify(headsUpManagerLogger, times(1)).logNotificationActuallyRemoved(capture())
        }
        assertThat(adapter.entry).isEqualTo(notifEntry)
    }

    @Test
    fun testShowNotification_autoDismissesWithDefaultTimeout() {
        val entry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)
        useAccessibilityTimeout(false)

        underTest.showNotification(entry)
        systemClock.advanceTime((TEST_AUTO_DISMISS_TIME / 2).toLong())
        assertThat(underTest.isHeadsUpEntry(entry.key)).isTrue()

        systemClock.advanceTime((TEST_AUTO_DISMISS_TIME / 2 + 1).toLong())
        assertThat(underTest.isHeadsUpEntry(entry.key)).isFalse()
    }

    @Test
    fun testRemoveNotification_beforeMinimumDisplayTime_notUserInitiatedHun() {
        val entry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)
        useAccessibilityTimeout(false)

        underTest.showNotification(entry)

        val removedImmediately =
            underTest.removeNotification(
                entry.key,
                /* releaseImmediately = */ false,
                "beforeMinimumDisplayTime",
            )
        assertThat(removedImmediately).isFalse()
        assertThat(underTest.isHeadsUpEntry(entry.key)).isTrue()

        systemClock.advanceTime(
            ((TEST_MINIMUM_DISPLAY_TIME_DEFAULT + TEST_AUTO_DISMISS_TIME) / 2).toLong()
        )

        assertThat(underTest.isHeadsUpEntry(entry.key)).isFalse()
    }

    @Test
    fun testRemoveNotification_afterMinimumDisplayTime_notUserInitiatedHun() {
        val entry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)
        useAccessibilityTimeout(false)

        underTest.showNotification(entry)
        systemClock.advanceTime(
            ((TEST_MINIMUM_DISPLAY_TIME_DEFAULT + TEST_AUTO_DISMISS_TIME) / 2).toLong()
        )

        assertThat(underTest.isHeadsUpEntry(entry.key)).isTrue()

        val removedImmediately =
            underTest.removeNotification(
                entry.key,
                /* releaseImmediately = */ false,
                "afterMinimumDisplayTime",
            )
        assertThat(removedImmediately).isTrue()
        assertThat(underTest.isHeadsUpEntry(entry.key)).isFalse()
    }

    @Test
    fun testRemoveNotification_beforeMinimumDisplayTime_forUserInitiatedHun() {
        useAccessibilityTimeout(false)

        val entry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)
        entry.row = kosmos.createRow()
        underTest.showNotification(entry, isFromUserOpenAction = true)

        val removedImmediately =
            underTest.removeNotification(
                entry.key,
                /* releaseImmediately = */ false,
                "beforeMinimumDisplayTime",
            )
        assertThat(removedImmediately).isFalse()
        assertThat(underTest.isHeadsUpEntry(entry.key)).isTrue()

        systemClock.advanceTime(
            ((TEST_MINIMUM_DISPLAY_TIME_FOR_USER_INITIATED + TEST_AUTO_DISMISS_TIME) / 2).toLong()
        )

        assertThat(underTest.isHeadsUpEntry(entry.key)).isFalse()
    }

    @Test
    fun testRemoveNotification_afterMinimumDisplayTime_forUserInitiatedHun() {
        useAccessibilityTimeout(false)

        val entry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)
        entry.row = kosmos.createRow()
        underTest.showNotification(entry, isFromUserOpenAction = true)

        systemClock.advanceTime(
            ((TEST_MINIMUM_DISPLAY_TIME_FOR_USER_INITIATED + TEST_AUTO_DISMISS_TIME) / 2).toLong()
        )

        assertThat(underTest.isHeadsUpEntry(entry.key)).isTrue()

        val removedImmediately =
            underTest.removeNotification(
                entry.key,
                /* releaseImmediately = */ false,
                "afterMinimumDisplayTime",
            )

        assertThat(removedImmediately).isTrue()
        assertThat(underTest.isHeadsUpEntry(entry.key)).isFalse()
    }

    @Test
    fun testRemoveNotification_releaseImmediately() {
        val entry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)

        underTest.showNotification(entry)

        val removedImmediately =
            underTest.removeNotification(
                entry.key,
                /* releaseImmediately = */ true,
                "afterMinimumDisplayTime",
            )
        assertThat(removedImmediately).isTrue()
        assertThat(underTest.isHeadsUpEntry(entry.key)).isFalse()
    }

    @Test
    fun testSnooze_notFromUserOpenAction() {
        val entry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)
        underTest.showNotification(entry, isFromUserOpenAction = false)

        underTest.snooze()

        assertThat(underTest.isSnoozed(entry.sbn.packageName)).isTrue()
        assertThat(underTest.isHeadsUpEntry(entry.key)).isFalse()
    }

    @Test
    fun testSnooze_fromUserOpenAction() {
        val entry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)
        underTest.showNotification(entry, isFromUserOpenAction = true)

        underTest.snooze()

        assertThat(underTest.isSnoozed(entry.sbn.packageName)).isTrue()
        assertThat(underTest.isHeadsUpEntry(entry.key)).isFalse()
    }

    @Test
    fun testSwipedOutNotification_notFromUserOpenAction() {
        val entry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)
        underTest.showNotification(entry, isFromUserOpenAction = false)
        underTest.addSwipedOutNotification(entry.key)

        // Remove should succeed because the notification is swiped out
        val removedImmediately =
            underTest.removeNotification(
                entry.key,
                /* releaseImmediately= */ false,
                /* reason= */ "swipe out",
            )
        assertThat(removedImmediately).isTrue()
        assertThat(underTest.isHeadsUpEntry(entry.key)).isFalse()
    }

    @Test
    fun testSwipedOutNotification_fromUserOpenAction() {
        val entry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)
        underTest.showNotification(entry, isFromUserOpenAction = true)
        underTest.addSwipedOutNotification(entry.key)

        // Remove should succeed because the notification is swiped out
        val removedImmediately =
            underTest.removeNotification(
                entry.key,
                /* releaseImmediately= */ false,
                /* reason= */ "swipe out",
            )
        assertThat(removedImmediately).isTrue()
        assertThat(underTest.isHeadsUpEntry(entry.key)).isFalse()
    }

    @Test
    fun testCanRemoveImmediately_swipedOut() {
        val entry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)
        underTest.showNotification(entry)
        underTest.addSwipedOutNotification(entry.key)

        // Notification is swiped so it can be immediately removed.
        assertThat(underTest.canRemoveImmediately(entry.key)).isTrue()
    }

    @Ignore("b/141538055")
    @Test
    fun testCanRemoveImmediately_notTopEntry() {
        val earlierEntry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)
        val laterEntry = HeadsUpManagerTestUtil.createEntry(/* id= */ 1, mContext)
        laterEntry.row = mock<ExpandableNotificationRow>()
        underTest.showNotification(earlierEntry)
        underTest.showNotification(laterEntry)

        // Notification is "behind" a higher priority notification so we can remove it immediately.
        assertThat(underTest.canRemoveImmediately(earlierEntry.key)).isTrue()
    }

    @Test
    fun testExtendHeadsUp_notFromUserOpenAction() {
        val entry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)
        useAccessibilityTimeout(false)
        underTest.showNotification(entry, isFromUserOpenAction = false)

        underTest.extendHeadsUp()

        systemClock.advanceTime(((TEST_AUTO_DISMISS_TIME + TEST_EXTENSION_TIME) / 2).toLong())
        assertThat(underTest.isHeadsUpEntry(entry.key)).isTrue()
    }

    @Test
    fun testExtendHeadsUp_fromUserOpenAction() {
        val entry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)
        useAccessibilityTimeout(false)
        underTest.showNotification(entry, isFromUserOpenAction = true)

        underTest.extendHeadsUp()

        systemClock.advanceTime(((TEST_AUTO_DISMISS_TIME + TEST_EXTENSION_TIME) / 2).toLong())
        assertThat(underTest.isHeadsUpEntry(entry.key)).isTrue()
    }

    @Test
    fun testShowNotification_trackedAsHeadsUp() {
        kosmos.visualStabilityProvider.isReorderingAllowed = true

        val notifEntry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)
        underTest.showNotification(notifEntry)
        assertThat(underTest.isHeadsUpEntry(notifEntry.key)).isTrue()
    }

    class TestAnimationStateHandler : AnimationStateHandler {
        override fun setHeadsUpGoingAwayAnimationsAllowed(allowed: Boolean) {}
    }

    @Test
    fun testReorderingAllowed_clearsAllHeadsUpEntries() {
        kosmos.visualStabilityProvider.isReorderingAllowed = true

        val notifEntry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)
        underTest.showNotification(notifEntry)
        assertThat(underTest.isHeadsUpEntry(notifEntry.key)).isTrue()

        underTest.setAnimationStateHandler(TestAnimationStateHandler())
        underTest.mOnReorderingAllowedListener.onReorderingAllowed()
        assertThat(underTest.isHeadsUpEntry(notifEntry.key)).isFalse()
    }

    @Test
    @DisableFlags(SuppressReorderingAllowedDuringInteraction.FLAG_NAME)
    @EnableSceneContainer
    fun testReorderingAllowed_wasTracking_removesTopEntryWithFlagDisabled() {
        // GIVEN user was tracking heads up (gesture ended)
        underTest.setTrackingHeadsUp(true)
        underTest.setTrackingHeadsUp(false)

        // GIVEN a notification is showing
        val notifEntry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)
        underTest.showNotification(notifEntry)

        // GIVEN mock state handler
        underTest.setAnimationStateHandler(TestAnimationStateHandler())

        // WHEN reordering becomes allowed
        underTest.mOnReorderingAllowedListener.onReorderingAllowed()

        // THEN the top entry was removed with the "remove top entry on reordering" reason
        verify(headsUpManagerLogger)
            .logRemoveEntry(eq(notifEntry.key), eq("remove top entry on reordering"), any())
    }

    @Test
    @DisableFlags(SuppressReorderingAllowedDuringInteraction.FLAG_NAME)
    @EnableSceneContainer
    fun testReorderingAllowed_wasNotTracking_doesNotRemoveTopEntryWithFlagDisabled() {
        // GIVEN user was NOT tracking heads up
        underTest.setTrackingHeadsUp(false)

        // GIVEN a notification is showing
        val notifEntry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)
        underTest.showNotification(notifEntry)

        // GIVEN mock state handler
        underTest.setAnimationStateHandler(TestAnimationStateHandler())

        // WHEN reordering becomes allowed
        underTest.mOnReorderingAllowedListener.onReorderingAllowed()

        // THEN the top entry was NOT removed with the "remove top entry on reordering" reason
        verify(headsUpManagerLogger, never())
            .logRemoveEntry(any(), eq("remove top entry on reordering"), any())
    }

    @Test
    @EnableFlags(SuppressReorderingAllowedDuringInteraction.FLAG_NAME)
    @EnableSceneContainer
    fun testReorderingAllowed_removesTopEntryWithFlagEnabled() {
        // GIVEN user was NOT tracking heads up
        underTest.setTrackingHeadsUp(false)

        // GIVEN a notification is showing
        val notifEntry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)
        underTest.showNotification(notifEntry)

        // GIVEN mock state handler
        underTest.setAnimationStateHandler(TestAnimationStateHandler())

        // WHEN reordering becomes allowed
        underTest.mOnReorderingAllowedListener.onReorderingAllowed()

        // THEN the top entry was removed with the "remove top entry on reordering" reason (because
        // flag is enabled)
        verify(headsUpManagerLogger)
            .logRemoveEntry(eq(notifEntry.key), eq("remove top entry on reordering"), any())
    }

    @Test
    @EnableFlags(SuppressReorderingAllowedDuringInteraction.FLAG_NAME)
    @EnableSceneContainer
    fun testIsSticky_userInteracting_true() = kosmos.runTest {
        enableSingleShade()
        // GIVEN a notification is showing
        val notifEntry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)
        underTest.showNotification(notifEntry)
        val headsUpEntry = underTest.getHeadsUpEntry(notifEntry.key)!!

        // WHEN user starts interacting with the shade
        kosmos.setSceneTransition(
            Transition(
                from = Scenes.Gone,
                to = Scenes.Shade,
                progress = MutableStateFlow(0.5f),
                isInitiatedByUserInput = true,
                isUserInputOngoing = flowOf(true),
            )
        )
        runCurrent()

        // THEN the HUN is sticky (so it won't auto-dismiss)
        assertThat(headsUpEntry.isSticky).isTrue()

        // WHEN user finishes interacting
        kosmos.setSceneTransition(Idle(Scenes.Shade))
        runCurrent()

        // THEN the HUN is no longer sticky
        assertThat(headsUpEntry.isSticky).isFalse()
    }

    @Test
    @DisableFlags(SuppressReorderingAllowedDuringInteraction.FLAG_NAME)
    @EnableSceneContainer
    fun testIsSticky_userInteracting_falseWhenFlagDisabled() = kosmos.runTest {
        enableSingleShade()
        // GIVEN a notification is showing
        val notifEntry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)
        underTest.showNotification(notifEntry)
        val headsUpEntry = underTest.getHeadsUpEntry(notifEntry.key)!!

        // WHEN user starts interacting with the shade
        kosmos.setSceneTransition(
            Transition(
                from = Scenes.Gone,
                to = Scenes.Shade,
                progress = MutableStateFlow(0.5f),
                isInitiatedByUserInput = true,
                isUserInputOngoing = flowOf(true),
            )
        )
        runCurrent()

        // THEN the HUN is NOT sticky because the flag is disabled
        assertThat(headsUpEntry.isSticky).isFalse()
    }

    @Test
    fun testShowNotification_reorderNotAllowed_seenInShadeTrue() {
        kosmos.visualStabilityProvider.isReorderingAllowed = false

        val notifEntry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)
        underTest.showNotification(notifEntry)
        assertThat(notifEntry.isSeenInShade).isTrue()
    }

    @Test
    fun testShowNotification_reorderAllowed_seenInShadeFalse() {
        kosmos.visualStabilityProvider.isReorderingAllowed = true

        val notifEntry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)
        underTest.showNotification(notifEntry, isFromUserOpenAction = false)
        assertThat(notifEntry.isSeenInShade).isFalse()
    }

    @Test
    fun testShowNotification_previouslySeenInShade_resetsSeenInShadeFalse() {
        kosmos.visualStabilityProvider.isReorderingAllowed = true
        val notifEntry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)
        notifEntry.isSeenInShade = true

        underTest.showNotification(notifEntry, isFromUserOpenAction = true)
        assertThat(notifEntry.isSeenInShade).isFalse()
    }

    @Test
    fun testUpdateNotification_previouslySeenInShade_resetsSeenInShadeFalse() {
        kosmos.visualStabilityProvider.isReorderingAllowed = true
        val notifEntry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)
        underTest.showNotification(notifEntry)
        notifEntry.isSeenInShade = true

        underTest.updateNotification(notifEntry.key, PinnedStatus.PinnedBySystem)
        assertThat(notifEntry.isSeenInShade).isFalse()
    }

    @Test
    fun testUpdateNotification_reorderNotAllowed_preservesSeenInShadeTrue() {
        kosmos.visualStabilityProvider.isReorderingAllowed = true
        val notifEntry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)
        underTest.showNotification(notifEntry)
        notifEntry.isSeenInShade = true

        kosmos.visualStabilityProvider.isReorderingAllowed = false
        underTest.updateNotification(notifEntry.key, PinnedStatus.PinnedBySystem)
        assertThat(notifEntry.isSeenInShade).isTrue()
    }

    @Test
    fun testShowNotification_sticky_neverAutoDismisses() {
        val entry = createStickyEntry(id = 0)
        useAccessibilityTimeout(false)

        underTest.showNotification(entry)
        systemClock.advanceTime(
            (TEST_TOUCH_ACCEPTANCE_TIME + 2 * TEST_A11Y_AUTO_DISMISS_TIME).toLong()
        )

        assertThat(underTest.isHeadsUpEntry(entry.key)).isTrue()
    }

    @Test
    fun testShowNotification_autoDismissesWithAccessibilityTimeout() {
        val entry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)
        useAccessibilityTimeout(true)

        underTest.showNotification(entry)
        systemClock.advanceTime(
            ((TEST_AUTO_DISMISS_TIME + TEST_A11Y_AUTO_DISMISS_TIME) / 2).toLong()
        )

        assertThat(underTest.isHeadsUpEntry(entry.key)).isTrue()
    }

    @Test
    fun testShowNotification_stickyForSomeTime_autoDismissesWithStickyTimeout() {
        val entry = createStickyForSomeTimeEntry(id = 0)
        useAccessibilityTimeout(false)

        underTest.showNotification(entry)
        systemClock.advanceTime(
            ((TEST_AUTO_DISMISS_TIME + TEST_STICKY_AUTO_DISMISS_TIME) / 2).toLong()
        )

        assertThat(underTest.isHeadsUpEntry(entry.key)).isTrue()
    }

    @Test
    fun testShowNotification_stickyForSomeTime_autoDismissesWithAccessibilityTimeout() {
        val entry = createStickyForSomeTimeEntry(id = 0)
        useAccessibilityTimeout(true)

        underTest.showNotification(entry)
        systemClock.advanceTime(
            ((TEST_STICKY_AUTO_DISMISS_TIME + TEST_A11Y_AUTO_DISMISS_TIME) / 2).toLong()
        )

        assertThat(underTest.isHeadsUpEntry(entry.key)).isTrue()
    }

    @Test
    fun testIsSticky_promotedAndExpanded_false() {
        assertThat(getIsSticky_promotedAndExpanded()).isFalse()
    }

    private fun getIsSticky_promotedAndExpanded(): Boolean {
        val notif = Notification.Builder(mContext, "").setSmallIcon(R.drawable.ic_person).build()
        notif.flags = FLAG_PROMOTED_ONGOING
        val notifEntry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, notif)
        val row = kosmos.createRow().apply { setPinnedStatus(PinnedStatus.PinnedBySystem) }
        notifEntry.row = row

        underTest.showNotification(notifEntry)

        val headsUpEntry = underTest.getHeadsUpEntry(notifEntry.key)
        headsUpEntry!!.setExpanded(true)

        return underTest.isSticky(notifEntry.key)
    }

    @Test
    fun testIsSticky_remoteInputActive_true() {
        val notifEntry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)

        underTest.showNotification(notifEntry)

        val headsUpEntry = underTest.getHeadsUpEntry(notifEntry.key)
        headsUpEntry!!.mRemoteInputActive = true

        assertThat(underTest.isSticky(notifEntry.key)).isTrue()
    }

    @Test
    fun testIsSticky_hasFullScreenIntent_true() {
        val notifEntry = HeadsUpManagerTestUtil.createFullScreenIntentEntry(/* id= */ 0, mContext)

        underTest.showNotification(notifEntry)

        assertThat(underTest.isSticky(notifEntry.key)).isTrue()
    }

    @Test
    fun testIsSticky_stickyForSomeTime_false() {
        val entry = createStickyForSomeTimeEntry(id = 0)

        underTest.showNotification(entry)

        assertThat(underTest.isSticky(entry.key)).isFalse()
    }

    @Test
    fun testIsSticky_false() {
        val notifEntry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)

        underTest.showNotification(notifEntry)

        val headsUpEntry = underTest.getHeadsUpEntry(notifEntry.key)
        headsUpEntry!!.setExpanded(false)
        headsUpEntry.mRemoteInputActive = false

        assertThat(underTest.isSticky(notifEntry.key)).isFalse()
    }

    @Test
    fun testShouldHeadsUpBecomePinned_noFSI_false() = kosmos.runTest {
        statusBarStateController.setState(StatusBarState.KEYGUARD)

        val entry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)

        assertThat(underTest.shouldHeadsUpBecomePinned(entry)).isFalse()
    }

    @Test
    fun testShouldHeadsUpBecomePinned_hasFSI_notUnpinned_true() = kosmos.runTest {
        statusBarStateController.setState(StatusBarState.KEYGUARD)

        val notifEntry = HeadsUpManagerTestUtil.createFullScreenIntentEntry(/* id= */ 0, mContext)

        // Add notifEntry to ANM mAlertEntries map and make it NOT unpinned
        underTest.showNotification(notifEntry, isFromUserOpenAction = false)

        val headsUpEntry = underTest.getHeadsUpEntry(notifEntry.key)
        headsUpEntry!!.mWasUnpinned = false

        assertThat(underTest.shouldHeadsUpBecomePinned(notifEntry)).isTrue()
    }

    @Test
    fun testShouldHeadsUpBecomePinned_wasUnpinned_false() = kosmos.runTest {
        statusBarStateController.setState(StatusBarState.KEYGUARD)

        val notifEntry = HeadsUpManagerTestUtil.createFullScreenIntentEntry(/* id= */ 0, mContext)

        // Add notifEntry to ANM mAlertEntries map and make it unpinned
        underTest.showNotification(notifEntry, isFromUserOpenAction = false)

        val headsUpEntry = underTest.getHeadsUpEntry(notifEntry.key)
        headsUpEntry!!.mWasUnpinned = true

        assertThat(underTest.shouldHeadsUpBecomePinned(notifEntry)).isFalse()
    }

    @Test
    @Ignore("b/470835197")
    @BrokenWithSceneContainer(381869885) // because `ShadeTestUtil.setShadeExpansion(0f)`
    // still causes `ShadeInteractor.isAnyExpanded` to emit `true`, when it should emit `false`.
    fun shouldHeadsUpBecomePinned_shadeNotExpanded_true() = kosmos.runTest {
        // GIVEN
        // TODO(b/381869885): We should be able to use `ShadeTestUtil.setShadeExpansion(0f)`
        // instead.
        shadeTestUtil.setLegacyExpandedOrAwaitingInputTransfer(false)

        val entry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)
        statusBarStateController.setState(StatusBarState.SHADE)

        // THEN
        assertThat(underTest.shouldHeadsUpBecomePinned(entry)).isTrue()
    }

    @Test
    fun shouldHeadsUpBecomePinned_shadeLocked_false() = kosmos.runTest {
        // GIVEN
        val entry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)
        statusBarStateController.setState(StatusBarState.SHADE_LOCKED)

        // THEN
        assertThat(underTest.shouldHeadsUpBecomePinned(entry)).isFalse()
    }

    @Test
    fun shouldHeadsUpBecomePinned_shadeUnknown_false() = kosmos.runTest {
        // GIVEN
        val entry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)
        statusBarStateController.setState(1207)

        // THEN
        assertThat(underTest.shouldHeadsUpBecomePinned(entry)).isFalse()
    }

    @Test
    fun shouldHeadsUpBecomePinned_keyguardWithBypassOn_true() = kosmos.runTest {
        // GIVEN
        whenever(keyguardBypassController.bypassEnabled).thenReturn(true)

        val entry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)
        statusBarStateController.setState(StatusBarState.KEYGUARD)

        // THEN
        assertThat(underTest.shouldHeadsUpBecomePinned(entry)).isTrue()
    }

    @Test
    fun shouldHeadsUpBecomePinned_keyguardWithBypassOff_false() = kosmos.runTest {
        // GIVEN
        whenever(keyguardBypassController.bypassEnabled).thenReturn(false)

        val entry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)
        statusBarStateController.setState(StatusBarState.KEYGUARD)

        // THEN
        assertThat(underTest.shouldHeadsUpBecomePinned(entry)).isFalse()
    }

    @Test
    @Ignore("b/470835197")
    fun shouldHeadsUpBecomePinned_shadeExpanded_false() = kosmos.runTest {
        // GIVEN
        shadeTestUtil.setShadeExpansion(1f)
        // TODO(b/381869885): Determine why we need both of these ShadeTestUtil calls.
        shadeTestUtil.setLegacyExpandedOrAwaitingInputTransfer(true)

        val entry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)
        statusBarStateController.setState(StatusBarState.SHADE)

        // THEN
        assertThat(underTest.shouldHeadsUpBecomePinned(entry)).isFalse()
    }

    @Test
    fun testCompareTo_withNullEntries() {
        val alertEntry = NotificationEntryBuilder().setTag("alert").build()

        underTest.showNotification(alertEntry)

        assertThat(underTest.compare(alertEntry, null)).isLessThan(0)
        assertThat(underTest.compare(null, alertEntry)).isGreaterThan(0)
        assertThat(underTest.compare(null, null)).isEqualTo(0)
    }

    @Test
    fun testCompareTo_withNonAlertEntries() {
        val nonAlertEntry1 = NotificationEntryBuilder().setTag("nae1").build()
        val nonAlertEntry2 = NotificationEntryBuilder().setTag("nae2").build()
        val alertEntry = NotificationEntryBuilder().setTag("alert").build()
        underTest.showNotification(alertEntry)

        assertThat(underTest.compare(alertEntry, nonAlertEntry1)).isLessThan(0)
        assertThat(underTest.compare(nonAlertEntry1, alertEntry)).isGreaterThan(0)
        assertThat(underTest.compare(nonAlertEntry1, nonAlertEntry2)).isEqualTo(0)
    }

    @Test
    fun testAlertEntryCompareTo_ongoingCallLessThanActiveRemoteInput() {
        val ongoingCall =
            underTest.createHeadsUpEntry(
                NotificationEntryBuilder()
                    .setSbn(
                        HeadsUpManagerTestUtil.createSbn(
                            /* id = */ 0,
                            Notification.Builder(mContext, "")
                                .setCategory(Notification.CATEGORY_CALL)
                                .setOngoing(true),
                        )
                    )
                    .build()
            )

        val activeRemoteInput =
            underTest.createHeadsUpEntry(HeadsUpManagerTestUtil.createEntry(/* id= */ 1, mContext))
        activeRemoteInput.mRemoteInputActive = true

        assertThat(ongoingCall.compareTo(activeRemoteInput)).isLessThan(0)
        assertThat(activeRemoteInput.compareTo(ongoingCall)).isGreaterThan(0)
    }

    @Test
    fun testAlertEntryCompareTo_incomingCallLessThanActiveRemoteInput() {
        val person = Person.Builder().setName("person").build()
        val intent = mock<PendingIntent>()
        val incomingCall =
            underTest.createHeadsUpEntry(
                NotificationEntryBuilder()
                    .setSbn(
                        HeadsUpManagerTestUtil.createSbn(
                            /* id = */ 0,
                            Notification.Builder(mContext, "")
                                .setStyle(
                                    Notification.CallStyle.forIncomingCall(person, intent, intent)
                                ),
                        )
                    )
                    .build()
            )

        val activeRemoteInput =
            underTest.createHeadsUpEntry(HeadsUpManagerTestUtil.createEntry(/* id= */ 1, mContext))
        activeRemoteInput.mRemoteInputActive = true

        assertThat(incomingCall.compareTo(activeRemoteInput)).isLessThan(0)
        assertThat(activeRemoteInput.compareTo(incomingCall)).isGreaterThan(0)
    }

    @Test
    fun testPinEntry_logsPeek_throttleEnabled() {
        // Needs full screen intent in order to be pinned
        val entryToPin =
            underTest.createHeadsUpEntry(
                HeadsUpManagerTestUtil.createFullScreenIntentEntry(/* id= */ 0, mContext)
            )

        // Note: the standard way to show a notification would be calling showNotification rather
        // than onEntryAdded. However, in practice showNotification in effect adds
        // the notification and then updates it; in order to not log twice, the entry needs
        // to have a functional ExpandableNotificationRow that can keep track of whether it's
        // pinned or not (via isRowPinned()). That feels like a lot to pull in to test this one bit.
        underTest.onEntryAdded(entryToPin, /* requestedPinnedStatus= */ PinnedStatus.PinnedBySystem)

        assertThat(uiEventLoggerFake.numLogs()).isEqualTo(2)
        assertThat(AvalancheController.ThrottleEvent.AVALANCHE_THROTTLING_HUN_SHOWN.getId())
            .isEqualTo(uiEventLoggerFake.eventId(0))
        assertThat(HeadsUpManagerImpl.NotificationPeekEvent.NOTIFICATION_PEEK.id)
            .isEqualTo(uiEventLoggerFake.eventId(1))
    }

    @Test
    fun testSetUserActionMayIndirectlyRemove() {
        val notifEntry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)

        underTest.showNotification(notifEntry)

        assertThat(underTest.canRemoveImmediately(notifEntry.key)).isFalse()

        underTest.setUserActionMayIndirectlyRemove(notifEntry.key)

        assertThat(underTest.canRemoveImmediately(notifEntry.key)).isTrue()
    }

    @Test
    fun testHunTimerPausedOnHover() {
        val timeout = TEST_AUTO_DISMISS_TIME.toLong()
        val entry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)
        useAccessibilityTimeout(false)

        underTest.showNotification(entry)

        assertThat(underTest.isHeadsUpEntry(entry.key)).isTrue()

        // When time is advanced to almost the timeout and the hover starts
        systemClock.advanceTime(timeout - 10L)
        underTest.setHeadsUpDismissTimerPaused(entry.key, true)
        systemClock.advanceTime(20L)

        assertThat(underTest.isHeadsUpEntry(entry.key)).isTrue()

        // When the hover ends
        underTest.setHeadsUpDismissTimerPaused(entry.key, false)
        systemClock.advanceTime(1L)

        assertThat(underTest.isHeadsUpEntry(entry.key)).isTrue()

        systemClock.advanceTime(TEST_MINIMUM_DISPLAY_TIME_DEFAULT.toLong())

        assertThat(underTest.isHeadsUpEntry(entry.key)).isFalse()
    }

    @Test
    @EnableHeadline
    fun testOnEntryAdded_cachesVisibleHun() {
        // GIVEN entry
        val entry =
            underTest.createHeadsUpEntry(
                HeadsUpManagerTestUtil.createFullScreenIntentEntry(/* id= */ 0, mContext)
            )

        // WHEN the entry is added
        underTest.onEntryAdded(entry, /* requestedPinnedStatus= */ PinnedStatus.PinnedBySystem)

        // THEN its key is added to the set of visible HUNs
        assertThat(underTest.visibleHuns.value).contains(entry.key)
    }

    @Test
    fun testOnEntryRemoved_otherReason_removesFromList() {
        // GIVEN entry is in the list
        val entry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)
        val headsUpEntry = underTest.createHeadsUpEntry(entry)
        underTest.mEntriesToRemoveAfterExpand.add(entry.key)

        // WHEN the entry is removed with a different reason
        underTest.onEntryRemoved(headsUpEntry, "user_dismiss")

        // THEN it IS removed from the list
        assertThat(underTest.mEntriesToRemoveAfterExpand).doesNotContain(entry.key)
    }

    @Test
    @EnableHeadline
    fun testOnEntryRemoved_removesVisibleHun() {
        // GIVEN entry is registered in the set of visible HUNs
        val entry =
            underTest.createHeadsUpEntry(
                HeadsUpManagerTestUtil.createFullScreenIntentEntry(/* id= */ 0, mContext)
            )
        underTest.visibleHuns.update { it + entry.key }

        // WHEN the entry is removed
        underTest.onEntryRemoved(entry, /* reason= */ "tests")

        // THEN its key is removed from the set of visible HUNs
        assertThat(underTest.visibleHuns.value).doesNotContain(entry.key)
    }

    @Test
    fun testDropWhileAvalanche_clearsTrackedEntries() {
        // GIVEN three notifications arrive in succession
        val entryA = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)
        val entryB = HeadsUpManagerTestUtil.createEntry(/* id= */ 1, mContext)
        val entryC = HeadsUpManagerTestUtil.createEntry(/* id= */ 2, mContext)

        underTest.showNotification(entryA) // Showing
        underTest.showNotification(entryB) // Waiting in avalanche queue
        underTest.showNotification(entryC) // Waiting in Avalanche queue

        // AND they are tracked as heads-up entries
        assertThat(underTest.isHeadsUpEntry(entryC.key)).isTrue()

        // WHEN the showing one is removed, triggering the next batch (B) and dropping the rest (C)
        underTest.removeNotification(
            entryA.key,
            /* releaseImmediately= */ true,
            "test remove notification",
        )

        // THEN the dropped entry (C) is automatically cleared
        assertThat(underTest.isHeadsUpEntry(entryC.key)).isFalse()
    }

    @Test
    @EnableNotifBriefs
    fun getNewPinnedStatus_briefsEnabled_qsFullscreen_returnsRequested() = kosmos.runTest {
        // GIVEN
        enableSingleShade()
        kosmos.shadeTestUtil.setQsFullscreen(true)
        val entry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)
        entry.row = kosmos.createRow()

        // WHEN
        underTest.showNotification(entry)

        // THEN
        assertThat(entry.row.pinnedStatus).isEqualTo(PinnedStatus.PinnedBySystem)
    }

    @Test
    @EnableNotifBriefs
    fun getNewPinnedStatus_briefsEnabled_keyguardBypass_returnsRequested() = kosmos.runTest {
        // GIVEN
        whenever(kosmos.keyguardBypassController.bypassEnabled).thenReturn(true)
        statusBarStateController.setState(StatusBarState.KEYGUARD)
        val entry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)
        entry.row = kosmos.createRow()

        // WHEN
        underTest.showNotification(entry)

        // THEN
        assertThat(entry.row.pinnedStatus).isEqualTo(PinnedStatus.PinnedBySystem)
    }

    @Test
    @EnableNotifBriefs
    fun getNewPinnedStatus_briefsEnabled_hasFSI_notUnpinned_returnsRequested() = kosmos.runTest {
        // GIVEN
        val entry = HeadsUpManagerTestUtil.createFullScreenIntentEntry(/* id= */ 0, mContext)
        entry.row = kosmos.createRow()

        // WHEN
        underTest.showNotification(entry)

        // THEN
        assertThat(entry.row.pinnedStatus).isEqualTo(PinnedStatus.PinnedBySystem)
    }

    @Test
    @EnableNotifBriefs
    fun getNewPinnedStatus_briefsEnabled_hasFSI_wasUnpinned_downgradesToBriefing() =
        kosmos.runTest {
            // GIVEN
            val entry = HeadsUpManagerTestUtil.createFullScreenIntentEntry(/* id= */ 0, mContext)
            entry.row = kosmos.createRow()
            underTest.showNotification(entry)

            // WHEN
            val headsUpEntry = underTest.getHeadsUpEntry(entry.key)!!
            headsUpEntry.mWasUnpinned = true
            // Force update
            underTest.updateNotification(entry.key, PinnedStatus.PinnedBySystem)

            // THEN (downgraded to Briefing because SHADE and not expanded is default)
            assertThat(entry.row.pinnedStatus).isEqualTo(PinnedStatus.Briefing)
        }

    @Test
    @EnableNotifBriefs
    fun getNewPinnedStatus_briefsEnabled_shadeNotExpanded_downgradesToBriefing() = kosmos.runTest {
        // GIVEN
        statusBarStateController.setState(StatusBarState.SHADE)
        kosmos.shadeTestUtil.setShadeExpansion(0f)
        val entry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)
        entry.row = kosmos.createRow()

        // WHEN
        underTest.showNotification(entry)

        // THEN
        assertThat(entry.row.pinnedStatus).isEqualTo(PinnedStatus.Briefing)
    }

    @Test
    @EnableNotifBriefs
    fun getNewPinnedStatus_briefsEnabled_shadeExpanded_downgradesToNotPinned() = kosmos.runTest {
        // GIVEN
        statusBarStateController.setState(StatusBarState.SHADE)
        kosmos.shadeTestUtil.setShadeExpansion(1f)
        val entry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)
        entry.row = kosmos.createRow()

        // WHEN
        underTest.showNotification(entry)

        // THEN
        assertThat(entry.row.pinnedStatus).isEqualTo(PinnedStatus.NotPinned)
    }

    @Test
    fun testShouldSwallowClick_duringInitialGracePeriod_returnsTrue() {
        val entry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)
        underTest.showNotification(entry)

        // Immediately after being shown, clicks should be swallowed
        assertThat(underTest.shouldSwallowClick(entry.key)).isTrue()
    }

    @Test
    fun testShouldSwallowClick_fromUserOpenAction_returnsFalse() {
        val entry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)

        // Show the notification with isFromUserOpenAction = true
        underTest.showNotification(entry, /* isFromUserOpenAction= */ true)

        // Clicks should NOT be swallowed, even immediately after appearing
        assertThat(underTest.shouldSwallowClick(entry.key)).isFalse()
    }

    @Test
    fun testShouldSwallowClick_afterGracePeriod_returnsFalse() {
        val entry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)
        underTest.showNotification(entry)

        // After touch acceptance delay has elapsed, clicks are allowed
        systemClock.advanceTime((TEST_TOUCH_ACCEPTANCE_TIME + 1).toLong())
        assertThat(underTest.shouldSwallowClick(entry.key)).isFalse()
    }

    @Test
    fun testShouldSwallowClick_afterNotificationUpdate_stillReturnsFalse() {
        val entry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)
        underTest.showNotification(entry)

        // Wait past initial touch acceptance delay
        systemClock.advanceTime((TEST_TOUCH_ACCEPTANCE_TIME + 1).toLong())
        assertThat(underTest.shouldSwallowClick(entry.key)).isFalse()

        // Notification receives an update (e.g. progress bar)
        val headsUpEntry = underTest.getHeadsUpEntry(entry.key)!!
        headsUpEntry.updateEntry(true /* updatePostTime */, "test update")

        // Touch acceptance delay should NOT be reset by the update
        assertThat(underTest.shouldSwallowClick(entry.key)).isFalse()
    }

    @Test
    fun testPausedNotificationUpdate_doesNotInflateAutoDismissTimer() {
        val entry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)
        useAccessibilityTimeout(false)

        underTest.showNotification(entry)
        systemClock.advanceTime(100L)

        // User hovers over notification, pausing the auto-dismiss timer
        underTest.setHeadsUpDismissTimerPaused(entry.key, true)
        systemClock.advanceTime(500L)

        // Live notification update occurs while paused
        val headsUpEntry = underTest.getHeadsUpEntry(entry.key)!!
        headsUpEntry.updateEntry(true /* updatePostTime */, "update while paused")
        systemClock.advanceTime(500L)

        // User stops hovering, unpausing the dismiss timer
        underTest.setHeadsUpDismissTimerPaused(entry.key, false)

        // After auto-dismiss time elapses from the unpause, notification should dismiss normally
        systemClock.advanceTime(TEST_AUTO_DISMISS_TIME.toLong())
        assertThat(underTest.isHeadsUpEntry(entry.key)).isFalse()
    }

    @Test
    fun testShouldSwallowClick_afterPausedNotificationUpdate_returnsFalse() {
        val entry = HeadsUpManagerTestUtil.createEntry(/* id= */ 0, mContext)
        underTest.showNotification(entry)

        // Advance past initial grace period
        systemClock.advanceTime((TEST_TOUCH_ACCEPTANCE_TIME + 1).toLong())
        assertThat(underTest.shouldSwallowClick(entry.key)).isFalse()

        // User hovers (pause)
        underTest.setHeadsUpDismissTimerPaused(entry.key, true)
        systemClock.advanceTime(500L)

        // Notification receives a live update while paused
        val headsUpEntry = underTest.getHeadsUpEntry(entry.key)!!
        headsUpEntry.updateEntry(true /* updatePostTime */, "update while paused")
        systemClock.advanceTime(500L)

        // User unhovers (resume)
        underTest.setHeadsUpDismissTimerPaused(entry.key, false)

        // Clicks should NOT be swallowed
        assertThat(underTest.shouldSwallowClick(entry.key)).isFalse()
    }

    private fun createStickyEntry(id: Int): NotificationEntry {
        val notif =
            Notification.Builder(mContext, "")
                .setSmallIcon(R.drawable.ic_person)
                .setFullScreenIntent(mock<PendingIntent>(), /* highPriority= */ true)
                .build()
        return HeadsUpManagerTestUtil.createEntry(id, notif)
    }

    private fun createStickyForSomeTimeEntry(id: Int): NotificationEntry {
        val notif =
            Notification.Builder(mContext, "")
                .setSmallIcon(R.drawable.ic_person)
                .setFlag(Notification.FLAG_FSI_REQUESTED_BUT_DENIED, true)
                .build()
        return HeadsUpManagerTestUtil.createEntry(id, notif)
    }

    private fun useAccessibilityTimeout(use: Boolean) {
        if (use) {
            whenever(kosmos.accessibilityManager.getRecommendedTimeoutMillis(any(), any()))
                .thenReturn(TEST_A11Y_AUTO_DISMISS_TIME)
        } else {
            doAnswer { it.getArgument(0) as Int }
                .whenever(kosmos.accessibilityManager)
                .getRecommendedTimeoutMillis(any(), any())
        }
    }

    companion object {
        private const val TEST_TOUCH_ACCEPTANCE_TIME = 200
        private const val TEST_A11Y_AUTO_DISMISS_TIME = 1000
        private const val TEST_EXTENSION_TIME = 500

        private const val TEST_MINIMUM_DISPLAY_TIME_DEFAULT = 400
        private const val TEST_MINIMUM_DISPLAY_TIME_FOR_USER_INITIATED = 500
        private const val TEST_AUTO_DISMISS_TIME = 600
        private const val TEST_STICKY_AUTO_DISMISS_TIME = 800

        init {
            assertThat(TEST_MINIMUM_DISPLAY_TIME_DEFAULT)
                .isLessThan(TEST_MINIMUM_DISPLAY_TIME_FOR_USER_INITIATED)
            assertThat(TEST_MINIMUM_DISPLAY_TIME_DEFAULT).isLessThan(TEST_AUTO_DISMISS_TIME)
            assertThat(TEST_MINIMUM_DISPLAY_TIME_FOR_USER_INITIATED)
                .isLessThan(TEST_AUTO_DISMISS_TIME)
            assertThat(TEST_AUTO_DISMISS_TIME).isLessThan(TEST_STICKY_AUTO_DISMISS_TIME)
            assertThat(TEST_STICKY_AUTO_DISMISS_TIME).isLessThan(TEST_A11Y_AUTO_DISMISS_TIME)
        }

        @get:Parameters(name = "{0}")
        @JvmStatic
        val flags: List<FlagsParameterization>
            get() = buildList {
                addAll(FlagsParameterization.allCombinationsOf().andSceneContainer())
            }
    }
}
