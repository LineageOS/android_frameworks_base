/*
 * Copyright (C) 2020 The Android Open Source Project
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
package com.android.systemui.statusbar.notification.collection.inflation

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationChannel.SOCIAL_MEDIA_ID
import android.app.NotificationManager.IMPORTANCE_LOW
import android.app.NotificationRule
import android.database.ContentObserver
import android.os.Handler
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.provider.Settings.Secure.SHOW_NOTIFICATION_SNOOZE
import android.testing.TestableLooper.RunWithLooper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.notifications.intelligence.rules.shared.NmContextualDisplayLaunch
import com.android.systemui.settings.UserTracker
import com.android.systemui.statusbar.NotificationLockscreenUserManager
import com.android.systemui.statusbar.NotificationLockscreenUserManager.REDACTION_TYPE_NONE
import com.android.systemui.statusbar.NotificationLockscreenUserManager.REDACTION_TYPE_PUBLIC
import com.android.systemui.statusbar.RankingBuilder
import com.android.systemui.statusbar.notification.collection.GroupEntry
import com.android.systemui.statusbar.notification.collection.NotificationEntryBuilder
import com.android.systemui.statusbar.notification.collection.listbuilder.NotifSection
import com.android.systemui.statusbar.notification.collection.provider.SectionStyleProvider
import com.android.systemui.statusbar.notification.collection.render.GroupMembershipManager
import com.android.systemui.statusbar.notification.stack.shared.HighlightsSectionUi
import com.android.systemui.statusbar.policy.SensitiveNotificationProtectionController
import com.android.systemui.util.mockito.any
import com.android.systemui.util.mockito.eq
import com.android.systemui.util.mockito.mock
import com.android.systemui.util.mockito.withArgCaptor
import com.android.systemui.util.settings.FakeSettings
import com.android.systemui.util.settings.SecureSettings
import com.android.systemui.util.time.FakeSystemClock
import com.google.common.truth.Truth.assertThat
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.clearInvocations
import org.mockito.Mockito.inOrder
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoMoreInteractions
import org.mockito.Mockito.`when` as whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
@RunWithLooper
class NotifUiAdjustmentProviderTest : SysuiTestCase() {
    private val lockscreenUserManager: NotificationLockscreenUserManager = mock()
    private val sensitiveNotifProtectionController: SensitiveNotificationProtectionController =
        mock()
    private val sectionStyleProvider: SectionStyleProvider = mock()
    private val handler: Handler = mock()
    private val secureSettings: SecureSettings = mock()
    private val uri = FakeSettings().getUriFor(SHOW_NOTIFICATION_SNOOZE)
    private val dirtyListener: Runnable = mock()
    private val userTracker: UserTracker = mock()
    private val groupMembershipManager: GroupMembershipManager = mock()
    private val systemClock = FakeSystemClock()

    private val section = NotifSection(mock(), 0)
    private val entry =
        NotificationEntryBuilder()
            .setSection(section)
            .setParent(GroupEntry.ROOT_ENTRY)
            .setChannel(NotificationChannel("id", "name", IMPORTANCE_LOW))
            .build()

    private lateinit var contentObserver: ContentObserver

    private val adjustmentProvider =
        NotifUiAdjustmentProvider(
            handler,
            secureSettings,
            lockscreenUserManager,
            sensitiveNotifProtectionController,
            sectionStyleProvider,
            userTracker,
            groupMembershipManager,
            systemClock,
        )

    @Before
    fun setup() {
        verifyNoMoreInteractions(secureSettings)
        adjustmentProvider.addDirtyListener(dirtyListener)
        verify(secureSettings).getIntForUser(eq(SHOW_NOTIFICATION_SNOOZE), any(), any())
        contentObserver = withArgCaptor {
            verify(secureSettings)
                .registerContentObserverForUserSync(eq(SHOW_NOTIFICATION_SNOOZE), capture(), any())
        }
        verifyNoMoreInteractions(secureSettings, dirtyListener)
    }

    @Test
    fun notifLockscreenStateChangeWillNotifDirty() {
        val dirtyListener = mock<Runnable>()
        adjustmentProvider.addDirtyListener(dirtyListener)
        val notifLocksreenStateChangeListener =
            withArgCaptor<NotificationLockscreenUserManager.NotificationStateChangedListener> {
                verify(lockscreenUserManager).addNotificationStateChangedListener(capture())
            }
        notifLocksreenStateChangeListener.onNotificationStateChanged()
        verify(dirtyListener).run()
    }

    @Test
    fun sensitiveNotifProtectionStateChangeWillNotifDirty() {
        val dirtyListener = mock<Runnable>()
        adjustmentProvider.addDirtyListener(dirtyListener)
        val sensitiveStateChangedListener =
            withArgCaptor<Runnable> {
                verify(sensitiveNotifProtectionController).registerSensitiveStateListener(capture())
            }
        sensitiveStateChangedListener.run()
        verify(dirtyListener).run()
    }

    @Test
    fun additionalAddDoesNotRegisterAgain() {
        clearInvocations(secureSettings)
        adjustmentProvider.addDirtyListener(mock())
        verifyNoMoreInteractions(secureSettings)
    }

    @Test
    fun onChangeWillQueryThenNotifyDirty() {
        contentObserver.onChange(false, listOf(uri), 0, 0)
        with(inOrder(secureSettings, dirtyListener)) {
            verify(secureSettings).getIntForUser(eq(SHOW_NOTIFICATION_SNOOZE), any(), any())
            verify(dirtyListener).run()
        }
    }

    @Test
    fun changingSnoozeChangesProvidedAdjustment() {
        whenever(secureSettings.getIntForUser(eq(SHOW_NOTIFICATION_SNOOZE), any(), any()))
            .thenReturn(0)
        val original = adjustmentProvider.calculateAdjustment(entry)
        assertThat(original.isSnoozeEnabled).isFalse()

        whenever(secureSettings.getIntForUser(eq(SHOW_NOTIFICATION_SNOOZE), any(), any()))
            .thenReturn(1)
        contentObserver.onChange(false, listOf(uri), 0, 0)
        val withSnoozing = adjustmentProvider.calculateAdjustment(entry)
        assertThat(withSnoozing.isSnoozeEnabled).isTrue()
        assertThat(withSnoozing).isNotEqualTo(original)
    }

    @Test
    fun becomeChildInGroup_asyncHybirdFlagEnabled_needReInflation() {
        // Given: an Entry that is not child in group
        val oldAdjustment = adjustmentProvider.calculateAdjustment(entry)
        assertThat(oldAdjustment.isChildInGroup).isFalse()

        // When: the Entry becomes a group child
        entry.markAsGroupChild()
        val newAdjustment = adjustmentProvider.calculateAdjustment(entry)
        assertThat(newAdjustment.isChildInGroup).isTrue()
        assertThat(newAdjustment).isNotEqualTo(oldAdjustment)

        // Then: need re-inflation
        assertTrue(NotifUiAdjustment.needReinflate(oldAdjustment, newAdjustment))
    }

    @Test
    fun changeIsGroupSummary_needReInflation() {
        // Given: an Entry that is not a group summary
        val oldAdjustment = adjustmentProvider.calculateAdjustment(entry)
        assertThat(oldAdjustment.isGroupSummary).isFalse()

        // When: the Entry becomes a group summary
        entry.markAsGroupSummary()
        val newAdjustment = adjustmentProvider.calculateAdjustment(entry)
        assertThat(newAdjustment.isGroupSummary).isTrue()
        assertThat(newAdjustment).isNotEqualTo(oldAdjustment)

        // Then: Need re-inflation
        assertTrue(NotifUiAdjustment.needReinflate(oldAdjustment, newAdjustment))
    }

    @Test
    fun changeSensitiveNotifProtection_screenshareNotificationHidingEnabled_needReinflate() {
        whenever(sensitiveNotifProtectionController.shouldProtectNotification(entry))
            .thenReturn(false)
        val oldAdjustment: NotifUiAdjustment = adjustmentProvider.calculateAdjustment(entry)
        assertEquals(REDACTION_TYPE_NONE, oldAdjustment.redactionType)

        whenever(sensitiveNotifProtectionController.shouldProtectNotification(entry))
            .thenReturn(true)
        val newAdjustment = adjustmentProvider.calculateAdjustment(entry)
        assertEquals(REDACTION_TYPE_PUBLIC, newAdjustment.redactionType)

        // Then: need re-inflation
        assertTrue(NotifUiAdjustment.needReinflate(oldAdjustment, newAdjustment))
    }

    @Test
    fun changeIsSummarization_needReInflation_newlySummarized() {
        // Given: an Entry with no summarization
        val oldAdjustment = adjustmentProvider.calculateAdjustment(entry)
        assertThat(oldAdjustment.summarization).isNull()

        // When: the Entry now has a summarization
        val rb = RankingBuilder(entry.ranking)
        rb.setSummarization("summary!")
        entry.ranking = rb.build()
        val newAdjustment = adjustmentProvider.calculateAdjustment(entry)
        assertThat(newAdjustment).isNotEqualTo(oldAdjustment)

        // Then: Need re-inflation
        assertTrue(NotifUiAdjustment.needReinflate(oldAdjustment, newAdjustment))
    }

    @Test
    fun changeIsSummarization_needReInflation_summarizationChanged() {
        // Given: an Entry with no summarization
        val rb = RankingBuilder(entry.ranking)
        rb.setSummarization("summary!")
        entry.ranking = rb.build()
        val oldAdjustment = adjustmentProvider.calculateAdjustment(entry)

        // When: the Entry now has a new summarization
        val rb2 = RankingBuilder(entry.ranking)
        rb2.setSummarization("summary new!")
        entry.ranking = rb2.build()
        val newAdjustment = adjustmentProvider.calculateAdjustment(entry)
        assertThat(newAdjustment).isNotEqualTo(oldAdjustment)

        // Then: Need re-inflation
        assertTrue(NotifUiAdjustment.needReinflate(oldAdjustment, newAdjustment))
    }

    @Test
    fun changeIsBundled_needReInflation_becomesBundled() {
        // Given: an Entry that is not bundled
        val oldAdjustment = adjustmentProvider.calculateAdjustment(entry)

        // When: the Entry is now bundled
        val rb = RankingBuilder(entry.ranking)
        rb.setChannel(NotificationChannel(SOCIAL_MEDIA_ID, "social", IMPORTANCE_LOW))
        entry.ranking = rb.build()
        val newAdjustment = adjustmentProvider.calculateAdjustment(entry)
        assertThat(newAdjustment).isNotEqualTo(oldAdjustment)

        // Then: Need re-inflation
        assertTrue(NotifUiAdjustment.needReinflate(oldAdjustment, newAdjustment))
    }

    @Test
    fun changeIsBundled_needReInflation_becomesUnbundled() {
        // Given: an Entry that is bundled
        val rb = RankingBuilder(entry.ranking)
        rb.setChannel(NotificationChannel(SOCIAL_MEDIA_ID, "social", IMPORTANCE_LOW))
        entry.ranking = rb.build()
        val oldAdjustment = adjustmentProvider.calculateAdjustment(entry)

        // When: the Entry is now not bundled
        val rb2 = RankingBuilder(entry.ranking)
        rb2.setChannel(NotificationChannel("anything", "anything", IMPORTANCE_LOW))
        entry.ranking = rb2.build()
        val newAdjustment = adjustmentProvider.calculateAdjustment(entry)
        assertThat(newAdjustment).isNotEqualTo(oldAdjustment)

        // Then: Need re-inflation
        assertTrue(NotifUiAdjustment.needReinflate(oldAdjustment, newAdjustment))
    }

    @Test
    fun isPromotedNotifShowingFutureTime_false_whenNotPromotedOngoing() {
        val notif =
            Notification.Builder(mContext, "id")
                .setFlag(Notification.FLAG_PROMOTED_ONGOING, false)
                .setShowWhen(true)
                .setUsesChronometer(false)
                .setWhen(systemClock.currentTimeMillis() + 1000)
                .build()
        val newEntry =
            NotificationEntryBuilder()
                .setSection(section)
                .setParent(GroupEntry.ROOT_ENTRY)
                .setNotification(notif)
                .build()

        val adjustment = adjustmentProvider.calculateAdjustment(newEntry)
        assertThat(adjustment.isPromotedNotifShowingFutureTime).isFalse()

        systemClock.advanceTime(2000)
        val newAdjustment = adjustmentProvider.calculateAdjustment(newEntry)
        assertThat(NotifUiAdjustment.needReinflate(adjustment, newAdjustment)).isFalse()
    }

    @Test
    fun isPromotedNotifShowingFutureTime_false_whenShowsChronometer() {
        val notif =
            Notification.Builder(mContext, "id")
                .setFlag(Notification.FLAG_PROMOTED_ONGOING, true)
                .setShowWhen(true)
                .setUsesChronometer(true)
                .setWhen(systemClock.currentTimeMillis() + 1000)
                .build()
        val newEntry =
            NotificationEntryBuilder()
                .setSection(section)
                .setParent(GroupEntry.ROOT_ENTRY)
                .setNotification(notif)
                .build()

        val adjustment = adjustmentProvider.calculateAdjustment(newEntry)
        assertThat(adjustment.isPromotedNotifShowingFutureTime).isFalse()

        systemClock.advanceTime(2000)
        val newAdjustment = adjustmentProvider.calculateAdjustment(newEntry)
        assertThat(NotifUiAdjustment.needReinflate(adjustment, newAdjustment)).isFalse()
    }

    @Test
    fun isPromotedNotifShowingFutureTime_false_whenNotShowsTime() {
        val notif =
            Notification.Builder(mContext, "id")
                .setFlag(Notification.FLAG_PROMOTED_ONGOING, true)
                .setShowWhen(false)
                .setUsesChronometer(false)
                .setWhen(systemClock.currentTimeMillis() + 1000)
                .build()
        val newEntry =
            NotificationEntryBuilder()
                .setSection(section)
                .setParent(GroupEntry.ROOT_ENTRY)
                .setNotification(notif)
                .build()

        val adjustment = adjustmentProvider.calculateAdjustment(newEntry)
        assertThat(adjustment.isPromotedNotifShowingFutureTime).isFalse()

        systemClock.advanceTime(2000)
        val newAdjustment = adjustmentProvider.calculateAdjustment(newEntry)
        assertThat(NotifUiAdjustment.needReinflate(adjustment, newAdjustment)).isFalse()
    }

    @Test
    fun isPromotedNotifShowingFutureTime_false_whenTimeInPast() {
        val notif =
            Notification.Builder(mContext, "id")
                .setFlag(Notification.FLAG_PROMOTED_ONGOING, true)
                .setShowWhen(true)
                .setUsesChronometer(false)
                .setWhen(systemClock.currentTimeMillis() - 1000)
                .build()
        val newEntry =
            NotificationEntryBuilder()
                .setSection(section)
                .setParent(GroupEntry.ROOT_ENTRY)
                .setNotification(notif)
                .build()

        val adjustment = adjustmentProvider.calculateAdjustment(newEntry)
        assertThat(adjustment.isPromotedNotifShowingFutureTime).isFalse()

        systemClock.advanceTime(2000)
        val newAdjustment = adjustmentProvider.calculateAdjustment(newEntry)
        assertThat(NotifUiAdjustment.needReinflate(adjustment, newAdjustment)).isFalse()
    }

    @Test
    fun isPromotedNotifShowingFutureTime_true() {
        val notif =
            Notification.Builder(mContext, "id")
                .setFlag(Notification.FLAG_PROMOTED_ONGOING, true)
                .setShowWhen(true)
                .setUsesChronometer(false)
                .setWhen(systemClock.currentTimeMillis() + 1000)
                .build()
        val newEntry =
            NotificationEntryBuilder()
                .setSection(section)
                .setParent(GroupEntry.ROOT_ENTRY)
                .setNotification(notif)
                .build()

        val adjustment = adjustmentProvider.calculateAdjustment(newEntry)
        assertThat(adjustment.isPromotedNotifShowingFutureTime).isTrue()

        systemClock.advanceTime(2000)
        val newAdjustment = adjustmentProvider.calculateAdjustment(newEntry)
        assertThat(NotifUiAdjustment.needReinflate(adjustment, newAdjustment)).isTrue()
    }

    @Test
    @EnableFlags(NmContextualDisplayLaunch.FLAG_NAME, HighlightsSectionUi.FLAG_NAME)
    fun highestMatchingPriorityRule_highlighted_needsReinflation() {
        // when: no matching rule prior
        val rb = RankingBuilder(entry.ranking)
        rb.setHighestPriorityMatchingRule(0)
        entry.ranking = rb.build()
        val oldAdjustment = adjustmentProvider.calculateAdjustment(entry)

        // and: new adjustment has matching highlight rule
        val rb2 = RankingBuilder(entry.ranking)
        rb2.setHighestPriorityMatchingRule(NotificationRule.RESERVED_ID_IMPORTANT_NOTIFICATIONS)
        entry.ranking = rb2.build()
        val newAdjustment = adjustmentProvider.calculateAdjustment(entry)

        // then: needs reinflation
        assertThat(newAdjustment).isNotEqualTo(oldAdjustment)
        assertThat(NotifUiAdjustment.needReinflate(oldAdjustment, newAdjustment)).isTrue()
    }

    @Test
    @EnableFlags(NmContextualDisplayLaunch.FLAG_NAME, HighlightsSectionUi.FLAG_NAME)
    fun highestMatchingPriorityRule_unhighlighted_needsReinflation() {
        // when: notification matches highlight rule
        val rb = RankingBuilder(entry.ranking)
        rb.setHighestPriorityMatchingRule(NotificationRule.RESERVED_ID_IMPORTANT_NOTIFICATIONS)
        entry.ranking = rb.build()
        val oldAdjustment = adjustmentProvider.calculateAdjustment(entry)

        // and: new adjustment has no matching rule
        val rb2 = RankingBuilder(entry.ranking)
        rb2.setHighestPriorityMatchingRule(0)
        entry.ranking = rb2.build()
        val newAdjustment = adjustmentProvider.calculateAdjustment(entry)

        // then: needs reinflation
        assertThat(newAdjustment).isNotEqualTo(oldAdjustment)
        assertThat(NotifUiAdjustment.needReinflate(oldAdjustment, newAdjustment)).isTrue()
    }

    @Test
    @EnableFlags(NmContextualDisplayLaunch.FLAG_NAME, HighlightsSectionUi.FLAG_NAME)
    fun highestMatchingPriorityRule_unchanged_doesNotNeedReinflation() {
        // when: notification matches highlight rule
        val rb = RankingBuilder(entry.ranking)
        rb.setHighestPriorityMatchingRule(NotificationRule.RESERVED_ID_IMPORTANT_NOTIFICATIONS)
        entry.ranking = rb.build()
        val oldAdjustment = adjustmentProvider.calculateAdjustment(entry)

        // and: new adjustment still matches highlight rule
        val rb2 = RankingBuilder(entry.ranking)
        rb2.setHighestPriorityMatchingRule(NotificationRule.RESERVED_ID_IMPORTANT_NOTIFICATIONS)
        entry.ranking = rb2.build()
        val newAdjustment = adjustmentProvider.calculateAdjustment(entry)

        // then: no need for reinflation
        assertThat(NotifUiAdjustment.needReinflate(oldAdjustment, newAdjustment)).isFalse()
    }

    @Test
    @DisableFlags(NmContextualDisplayLaunch.FLAG_NAME, HighlightsSectionUi.FLAG_NAME)
    fun highestMatchingPriorityRule_flagsOff_doesNotNeedReinflation() {
        // when: no matching rule prior
        val rb = RankingBuilder(entry.ranking)
        rb.setHighestPriorityMatchingRule(0)
        entry.ranking = rb.build()
        val oldAdjustment = adjustmentProvider.calculateAdjustment(entry)

        // and: new adjustment has matching highlight rule
        val rb2 = RankingBuilder(entry.ranking)
        rb2.setHighestPriorityMatchingRule(NotificationRule.RESERVED_ID_IMPORTANT_NOTIFICATIONS)
        entry.ranking = rb2.build()
        val newAdjustment = adjustmentProvider.calculateAdjustment(entry)

        // because flags are off, does not need reinflation
        assertThat(NotifUiAdjustment.needReinflate(oldAdjustment, newAdjustment)).isFalse()
    }
}
