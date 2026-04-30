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
package com.android.systemui.statusbar.notification.collection.coordinator

import android.app.Flags.FLAG_ENABLE_ANIMATED_NOTIFICATION_UI
import android.app.Flags.FLAG_ENABLE_AUTOMATION_NOTIFICATION_UI
import android.app.Notification
import android.app.Notification.FLAG_FOREGROUND_SERVICE
import android.app.NotificationChannel.SYSTEM_RESERVED_IDS
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.content.Intent
import android.graphics.Color
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.testing.TestableLooper.RunWithLooper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.applicationCoroutineScope
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.useUnconfinedTestDispatcher
import com.android.systemui.mediaprojection.data.model.MediaProjectionState
import com.android.systemui.mediaprojection.data.repository.fakeMediaProjectionRepository
import com.android.systemui.screenrecord.data.model.ScreenRecordModel
import com.android.systemui.screenrecord.data.repository.screenRecordRepository
import com.android.systemui.statusbar.chips.notification.domain.interactor.statusBarNotificationChipsInteractor
import com.android.systemui.statusbar.notification.collection.buildEntry
import com.android.systemui.statusbar.notification.collection.buildNotificationEntry
import com.android.systemui.statusbar.notification.collection.buildOngoingCallEntry
import com.android.systemui.statusbar.notification.collection.buildPromotedOngoingEntry
import com.android.systemui.statusbar.notification.collection.listbuilder.pluggable.NotifPromoter
import com.android.systemui.statusbar.notification.collection.listbuilder.pluggable.NotifSectioner
import com.android.systemui.statusbar.notification.collection.makeClassifiedConversation
import com.android.systemui.statusbar.notification.collection.notifPipeline
import com.android.systemui.statusbar.notification.collection.notifcollection.NotifCollectionListener
import com.android.systemui.statusbar.notification.domain.interactor.renderNotificationListInteractor
import com.android.systemui.statusbar.notification.promoted.domain.interactor.promotedNotificationsInteractor
import com.android.systemui.statusbar.notification.row.DisableAnimatedNotificationUi
import com.android.systemui.statusbar.notification.row.EnableAnimatedNotificationUi
import com.android.systemui.statusbar.notification.row.fakeNotificationUiEligibilityChecker
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.never
import org.mockito.kotlin.verify

@SmallTest
@RunWith(AndroidJUnit4::class)
@RunWithLooper
class OngoingNotifsCoordinatorTest : SysuiTestCase() {
    private val kosmos = testKosmos().useUnconfinedTestDispatcher()
    private val notifPipeline
        get() = kosmos.notifPipeline

    private lateinit var ongoingNotifsCoordinator: OngoingNotifsCoordinator
    private lateinit var sectioner: NotifSectioner

    @Before
    fun setup() {
        allowTestableLooperAsMainThread()

        kosmos.statusBarNotificationChipsInteractor.start()

        ongoingNotifsCoordinator =
            OngoingNotifsCoordinator(
                kosmos.applicationCoroutineScope,
                kosmos.promotedNotificationsInteractor,
                kosmos.fakeNotificationUiEligibilityChecker,
            )
        ongoingNotifsCoordinator.attach(notifPipeline)
        sectioner = ongoingNotifsCoordinator.sectioner
    }

    @Test
    @DisableFlags(FLAG_ENABLE_AUTOMATION_NOTIFICATION_UI, FLAG_ENABLE_ANIMATED_NOTIFICATION_UI)
    fun automationAndAnimationFlagsOff_collectionListenerNotAdded() =
        kosmos.runTest { verify(notifPipeline, never()).addCollectionListener(any()) }

    @Test
    @EnableFlags(FLAG_ENABLE_AUTOMATION_NOTIFICATION_UI)
    @DisableFlags(FLAG_ENABLE_ANIMATED_NOTIFICATION_UI)
    fun automationFlagOn_animatedFlagOff_collectionListenerAdded() =
        kosmos.runTest { verify(notifPipeline).addCollectionListener(any()) }

    @Test
    @DisableFlags(FLAG_ENABLE_AUTOMATION_NOTIFICATION_UI)
    @EnableFlags(FLAG_ENABLE_ANIMATED_NOTIFICATION_UI)
    fun automationFlagOff_animatedFlagOn_collectionListenerNotAdded() =
        kosmos.runTest { verify(notifPipeline, never()).addCollectionListener(any()) }

    @Test
    @EnableFlags(FLAG_ENABLE_AUTOMATION_NOTIFICATION_UI, FLAG_ENABLE_ANIMATED_NOTIFICATION_UI)
    fun automationAndAnimationFlagsOn_collectionListenerAdded() =
        kosmos.runTest { verify(notifPipeline).addCollectionListener(any()) }

    @Test
    @EnableFlags(FLAG_ENABLE_AUTOMATION_NOTIFICATION_UI)
    @DisableFlags(FLAG_ENABLE_ANIMATED_NOTIFICATION_UI)
    fun animatedBackgroundCollectionListener_onlyAutomationFlagOn_usesChecker_false() =
        kosmos.runTest {
            val collectionListener = getNotifListener()

            fakeNotificationUiEligibilityChecker.isEligible = false
            val entry = buildEntry {}
            collectionListener.onEntryBind(entry, entry.sbn)

            assertThat(entry.isEligibleForAnimatedBackground).isFalse()
        }

    @Test
    @EnableFlags(FLAG_ENABLE_AUTOMATION_NOTIFICATION_UI)
    @DisableFlags(FLAG_ENABLE_ANIMATED_NOTIFICATION_UI)
    fun animatedBackgroundCollectionListener_onlyAutomationFlagOn_usesChecker_true() =
        kosmos.runTest {
            val collectionListener = getNotifListener()

            fakeNotificationUiEligibilityChecker.isEligible = true
            val entry = buildEntry {}
            collectionListener.onEntryBind(entry, entry.sbn)

            assertThat(entry.isEligibleForAnimatedBackground).isTrue()
        }

    @Test
    @EnableAnimatedNotificationUi
    fun animatedBackgroundCollectionListener_animationFlagOn_usesChecker_false() =
        kosmos.runTest {
            val collectionListener = getNotifListener()

            fakeNotificationUiEligibilityChecker.isEligible = false
            val entry = buildEntry {}
            collectionListener.onEntryBind(entry, entry.sbn)

            assertThat(entry.isEligibleForAnimatedBackground).isFalse()
        }

    @Test
    @EnableAnimatedNotificationUi
    fun animatedBackgroundCollectionListener_animationFlagOn_usesChecker_true() =
        kosmos.runTest {
            val collectionListener = getNotifListener()

            fakeNotificationUiEligibilityChecker.isEligible = true
            val entry = buildEntry {}
            collectionListener.onEntryBind(entry, entry.sbn)

            assertThat(entry.isEligibleForAnimatedBackground).isTrue()
        }

    @Test
    fun testIncludeFGSInSection_importanceDefault() {
        // GIVEN the notification represents a colorized foreground service with > min importance
        val entry = buildEntry {
            setFlag(mContext, FLAG_FOREGROUND_SERVICE, true)
            setImportance(NotificationManager.IMPORTANCE_DEFAULT)
            modifyNotification(mContext).setColorized(true).setColor(Color.WHITE)
        }

        // THEN the entry is in the fgs section
        assertThat(sectioner.isInSection(entry)).isTrue()
    }

    @Test
    fun testSectioner_reject_classifiedConversation() {
        kosmos.runTest {
            for (id in SYSTEM_RESERVED_IDS) {
                assertThat(sectioner.isInSection(kosmos.makeClassifiedConversation(id))).isFalse()
            }
        }
    }

    @Test
    fun testDiscludeFGSInSection_importanceMin() {
        // GIVEN the notification represents a colorized foreground service with min importance
        val entry = buildEntry {
            setFlag(mContext, FLAG_FOREGROUND_SERVICE, true)
            setImportance(NotificationManager.IMPORTANCE_MIN)
            modifyNotification(mContext).setColorized(true).setColor(Color.WHITE)
        }

        // THEN the entry is NOT in the fgs section
        assertThat(sectioner.isInSection(entry)).isFalse()
    }

    @Test
    fun testDiscludeNonFGSInSection() {
        // GIVEN the notification represents a colorized notification with high importance that
        // is NOT a foreground service
        val entry = buildEntry {
            setImportance(NotificationManager.IMPORTANCE_HIGH)
            setFlag(mContext, FLAG_FOREGROUND_SERVICE, false)
            modifyNotification(mContext).setColorized(true).setColor(Color.WHITE)
        }

        // THEN the entry is NOT in the fgs section
        assertThat(sectioner.isInSection(entry)).isFalse()
    }

    @Test
    fun testIncludeCallInSection_importanceDefault() {
        // GIVEN the notification represents a call with > min importance
        val entry = buildEntry {
            setImportance(NotificationManager.IMPORTANCE_DEFAULT)
            modifyNotification(mContext).setStyle(makeCallStyle())
        }

        // THEN the entry is in the fgs section
        assertThat(sectioner.isInSection(entry)).isTrue()
    }

    @Test
    fun testDiscludeCallInSection_importanceMin() {
        // GIVEN the notification represents a call with min importance
        val entry = buildEntry {
            setImportance(NotificationManager.IMPORTANCE_MIN)
            modifyNotification(mContext).setStyle(makeCallStyle())
        }

        // THEN the entry is NOT in the fgs section
        assertThat(sectioner.isInSection(entry)).isFalse()
    }

    @Test
    fun testIncludePromotedOngoingInSection() {
        // GIVEN the notification has FLAG_PROMOTED_ONGOING
        val entry = buildEntry { setFlag(mContext, Notification.FLAG_PROMOTED_ONGOING, true) }

        // THEN the entry is in the fgs section
        assertThat(sectioner.isInSection(entry)).isTrue()
    }

    @Test
    fun testIncludeScreenRecordNotifInSection_importanceDefault() =
        kosmos.runTest {
            // GIVEN a screen record event + screen record notif that has a status bar chip
            screenRecordRepository.screenRecordState.value = ScreenRecordModel.Recording
            fakeMediaProjectionRepository.mediaProjectionState.value =
                MediaProjectionState.Projecting.EntireScreen(
                    hostPackage = "com.android.systemui.tests"
                )
            val screenRecordEntry =
                buildNotificationEntry(tag = "screenRecord", promoted = false) {
                    setImportance(NotificationManager.IMPORTANCE_DEFAULT)
                    setFlag(context, FLAG_FOREGROUND_SERVICE, true)
                }

            renderNotificationListInteractor.setRenderedList(listOf(screenRecordEntry))

            val orderedChipNotificationKeys by
                collectLastValue(promotedNotificationsInteractor.orderedChipNotificationKeys)

            assertThat(orderedChipNotificationKeys).containsExactly(screenRecordEntry.key).inOrder()

            // THEN the entry is in the fgs section
            assertThat(sectioner.isInSection(screenRecordEntry)).isTrue()
        }

    @Test
    fun testDiscludeScreenRecordNotifInSection_importanceMin() =
        kosmos.runTest {
            // GIVEN a screen record event + screen record notif that has a status bar chip
            screenRecordRepository.screenRecordState.value = ScreenRecordModel.Recording
            fakeMediaProjectionRepository.mediaProjectionState.value =
                MediaProjectionState.Projecting.EntireScreen(
                    hostPackage = "com.android.systemui.tests"
                )
            val screenRecordEntry =
                buildNotificationEntry(tag = "screenRecord", promoted = false) {
                    setImportance(NotificationManager.IMPORTANCE_MIN)
                    setFlag(context, FLAG_FOREGROUND_SERVICE, true)
                }

            renderNotificationListInteractor.setRenderedList(listOf(screenRecordEntry))

            val orderedChipNotificationKeys by
                collectLastValue(promotedNotificationsInteractor.orderedChipNotificationKeys)

            assertThat(orderedChipNotificationKeys).containsExactly(screenRecordEntry.key).inOrder()

            // THEN the entry is NOT in the fgs section
            assertThat(sectioner.isInSection(screenRecordEntry)).isFalse()
        }

    @Test
    @DisableFlags(FLAG_ENABLE_AUTOMATION_NOTIFICATION_UI, FLAG_ENABLE_ANIMATED_NOTIFICATION_UI)
    fun animatedAndAutomationFlagOff_doesNotIncludeAnimatedBackgroundInSection() {
        val entry = buildEntry {}.apply { isEligibleForAnimatedBackground = true }

        assertThat(sectioner.isInSection(entry)).isFalse()
    }

    @Test
    @EnableFlags(FLAG_ENABLE_AUTOMATION_NOTIFICATION_UI)
    @DisableFlags(FLAG_ENABLE_ANIMATED_NOTIFICATION_UI)
    fun onlyAutomationFlagOn_includesAnimatedBackgroundInSection() {
        val entry = buildEntry {}.apply { isEligibleForAnimatedBackground = true }

        assertThat(sectioner.isInSection(entry)).isTrue()
    }

    @Test
    @DisableFlags(FLAG_ENABLE_AUTOMATION_NOTIFICATION_UI)
    @EnableFlags(FLAG_ENABLE_ANIMATED_NOTIFICATION_UI)
    fun onlyAnimatedFlagOn_doesNotIncludeAnimatedBackgroundInSection() {
        val entry = buildEntry {}.apply { isEligibleForAnimatedBackground = true }

        assertThat(sectioner.isInSection(entry)).isFalse()
    }

    @Test
    @EnableFlags(FLAG_ENABLE_AUTOMATION_NOTIFICATION_UI, FLAG_ENABLE_ANIMATED_NOTIFICATION_UI)
    fun bothFlagsOn_includesAnimatedBackgroundInSection() {
        val entry = buildEntry {}.apply { isEligibleForAnimatedBackground = true }

        assertThat(sectioner.isInSection(entry)).isTrue()
    }

    @Test
    @EnableFlags(FLAG_ENABLE_AUTOMATION_NOTIFICATION_UI, FLAG_ENABLE_ANIMATED_NOTIFICATION_UI)
    fun bothFlagsOn_doesNotIncludeNoBackgroundNotificationInSection() {
        val entry = buildEntry {}.apply { isEligibleForAnimatedBackground = false }

        assertThat(sectioner.isInSection(entry)).isFalse()
    }

    @Test
    fun promoterSelectsPromotedOngoing() {
        val promoter = getPromoter()

        // GIVEN the notification has FLAG_PROMOTED_ONGOING
        val entry = buildEntry { setFlag(mContext, Notification.FLAG_PROMOTED_ONGOING, true) }

        // THEN the entry is promoted to top level
        assertThat(promoter.shouldPromoteToTopLevel(entry)).isTrue()
    }

    @Test
    fun promoterIgnoresNonPromotedOngoing() {
        val promoter = getPromoter()

        // GIVEN the notification does not have FLAG_PROMOTED_ONGOING
        val entry = buildEntry { setFlag(mContext, Notification.FLAG_PROMOTED_ONGOING, false) }

        // THEN the entry is NOT promoted to top level
        assertThat(promoter.shouldPromoteToTopLevel(entry)).isFalse()
    }

    @Test
    @EnableAnimatedNotificationUi
    fun animatedFlagOn_promoterSelectsAnimatedBackgroundEntry() {
        val promoter = getPromoter()

        val entry = buildEntry {}.apply { isEligibleForAnimatedBackground = true }

        assertThat(promoter.shouldPromoteToTopLevel(entry)).isTrue()
    }

    @Test
    @EnableAnimatedNotificationUi
    fun animatedFlagOn_promoterDoesNotSelectNonAnimatedBackgroundEntry() {
        val promoter = getPromoter()

        val entry = buildEntry {}.apply { isEligibleForAnimatedBackground = false }

        assertThat(promoter.shouldPromoteToTopLevel(entry)).isFalse()
    }

    @Test
    @DisableAnimatedNotificationUi
    fun animatedFlagOff_promoterIgnoresAnimatedBackgroundEntry() {
        val promoter = getPromoter()

        val entry = buildEntry {}.apply { isEligibleForAnimatedBackground = true }

        assertThat(promoter.shouldPromoteToTopLevel(entry)).isFalse()
    }

    @Test
    fun comparatorPutsCallBeforeOther() =
        kosmos.runTest {
            // GIVEN a call and a promoted ongoing notification
            val callEntry = buildOngoingCallEntry(promoted = true)
            val ronEntry = buildPromotedOngoingEntry()
            val otherEntry = buildNotificationEntry(tag = "other")

            kosmos.renderNotificationListInteractor.setRenderedList(
                listOf(callEntry, ronEntry, otherEntry)
            )

            val orderedChipNotificationKeys by
                collectLastValue(kosmos.promotedNotificationsInteractor.orderedChipNotificationKeys)

            // THEN the order of the notification keys should be the call then the RON
            assertThat(orderedChipNotificationKeys).containsExactly(callEntry.key, ronEntry.key)

            // VERIFY that the comparator puts the call before the ron
            assertThat(sectioner.comparator!!.compare(callEntry, ronEntry)).isLessThan(0)
            // VERIFY that the comparator puts the ron before the other
            assertThat(sectioner.comparator!!.compare(ronEntry, otherEntry)).isLessThan(0)
        }

    @Test
    fun comparatorPutsOngoingBeforeFgs() =
        kosmos.runTest {
            // GIVEN a promoted ongoing notif and a colorized FGS notif
            val ongoingEntry = buildEntry {
                setFlag(mContext, Notification.FLAG_PROMOTED_ONGOING, true)
            }
            val fgsEntry = buildEntry {
                setFlag(mContext, FLAG_FOREGROUND_SERVICE, true)
                setImportance(NotificationManager.IMPORTANCE_DEFAULT)
                modifyNotification(mContext).setColorized(true).setColor(Color.WHITE)
            }

            // VERIFY that the comparator puts the ongoing before the fgs
            assertThat(sectioner.comparator!!.compare(ongoingEntry, fgsEntry)).isLessThan(0)
        }

    @Test
    @EnableAnimatedNotificationUi
    fun comparatorPutsFgsBeforeAnimatedBackground() =
        kosmos.runTest {
            // GIVEN a colorized FGS notif and an animated background notif
            val fgsEntry = buildEntry {
                setFlag(mContext, FLAG_FOREGROUND_SERVICE, true)
                setImportance(NotificationManager.IMPORTANCE_DEFAULT)
                modifyNotification(mContext).setColorized(true).setColor(Color.WHITE)
            }
            val animatedEntry = buildEntry {}.apply { isEligibleForAnimatedBackground = true }

            // VERIFY that the comparator puts the fgs before the animated background
            assertThat(sectioner.comparator!!.compare(fgsEntry, animatedEntry)).isLessThan(0)
        }

    private fun makeCallStyle(): Notification.CallStyle {
        val pendingIntent =
            PendingIntent.getBroadcast(mContext, 0, Intent("action"), PendingIntent.FLAG_IMMUTABLE)
        val person = Person.Builder().setName("person").build()
        return Notification.CallStyle.forOngoingCall(person, pendingIntent)
    }

    private fun getPromoter(): NotifPromoter {
        val captor = argumentCaptor<NotifPromoter>()
        verify(notifPipeline).addPromoter(captor.capture())
        return captor.firstValue
    }

    private fun getNotifListener(): NotifCollectionListener {
        val captor = argumentCaptor<NotifCollectionListener>()
        verify(notifPipeline).addCollectionListener(captor.capture())
        return captor.firstValue
    }
}
