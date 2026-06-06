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
package com.android.systemui.statusbar.phone

import android.app.Notification
import android.app.Notification.Builder
import android.app.PendingIntent
import android.app.StatusBarManager
import android.testing.TestableLooper
import android.testing.TestableLooper.RunWithLooper
import android.view.Display.DEFAULT_DISPLAY
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.InitController
import com.android.systemui.SysuiTestCase
import com.android.systemui.authentication.data.repository.fakeAuthenticationRepository
import com.android.systemui.authentication.shared.model.AuthenticationMethodModel
import com.android.systemui.deviceentry.domain.interactor.deviceUnlockedInteractor
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.runTest
import com.android.systemui.plugins.activityStarter
import com.android.systemui.power.domain.interactor.powerInteractor
import com.android.systemui.settings.FakeDisplayTracker
import com.android.systemui.shade.domain.interactor.panelExpansionInteractor
import com.android.systemui.shade.notificationShadeWindowView
import com.android.systemui.statusbar.CommandQueue
import com.android.systemui.statusbar.StatusBarState
import com.android.systemui.statusbar.commandQueue
import com.android.systemui.statusbar.lockscreenShadeTransitionController
import com.android.systemui.statusbar.notification.collection.EntryAdapterFactoryImpl
import com.android.systemui.statusbar.notification.collection.NotificationEntry
import com.android.systemui.statusbar.notification.collection.NotificationEntryBuilder
import com.android.systemui.statusbar.notification.collection.render.NotifShadeEventSource
import com.android.systemui.statusbar.notification.domain.interactor.notificationAlertsInteractor
import com.android.systemui.statusbar.notification.dynamicPrivacyController
import com.android.systemui.statusbar.notification.headsup.headsUpManager
import com.android.systemui.statusbar.notification.interruption.VisualInterruptionCondition
import com.android.systemui.statusbar.notification.interruption.VisualInterruptionFilter
import com.android.systemui.statusbar.notification.interruption.VisualInterruptionType
import com.android.systemui.statusbar.notification.row.ExpandableNotificationRow
import com.android.systemui.statusbar.notification.row.entryAdapterFactory
import com.android.systemui.statusbar.notification.stack.notificationStackScrollLayoutController
import com.android.systemui.statusbar.notification.visualInterruptionDecisionProvider
import com.android.systemui.statusbar.notificationLockscreenUserManager
import com.android.systemui.statusbar.notificationRemoteInputManager
import com.android.systemui.statusbar.notificationShadeWindowController
import com.android.systemui.statusbar.policy.KeyguardStateController
import com.android.systemui.statusbar.policy.keyguardStateController
import com.android.systemui.statusbar.sysuiStatusBarStateController
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
@RunWithLooper
class StatusBarNotificationPresenterTest : SysuiTestCase() {
    private val kosmos: Kosmos =
        testKosmos().apply {
            whenever(notificationShadeWindowView.resources).thenReturn(mContext.resources)
            whenever(notificationStackScrollLayoutController.view).thenReturn(mock())
            whenever(notificationAlertsInteractor.areNotificationAlertsEnabled()).thenReturn(true)
            commandQueue = CommandQueue(mContext, FakeDisplayTracker(mContext))

            // override this controller with a mock, otherwise it would start some animators which
            // are not cleaned up after these tests
            lockscreenShadeTransitionController = mock()
        }

    private val notifShadeEventSource: NotifShadeEventSource = mock()

    // initiated by argumentCaptors later in the setup step,
    private var alertsDisabledCondition: VisualInterruptionCondition? = null
    private var vrModeCondition: VisualInterruptionCondition? = null
    private var needsRedactionFilter: VisualInterruptionFilter? = null
    private var panelsDisabledCondition: VisualInterruptionCondition? = null

    private val commandQueue: CommandQueue = kosmos.commandQueue
    private val keyguardStateController: KeyguardStateController = kosmos.keyguardStateController
    private val notificationAlertsInteractor = kosmos.notificationAlertsInteractor
    private val visualInterruptionDecisionProvider = kosmos.visualInterruptionDecisionProvider

    private lateinit var factory: EntryAdapterFactoryImpl

    private lateinit var underTest: StatusBarNotificationPresenter

    @Before
    fun setup() {
        factory = kosmos.entryAdapterFactory

        underTest = createPresenter()
        verifyAndCaptureSuppressors()
    }

    @Test
    fun testInit_refactorEnabled() {
        assertThat(alertsDisabledCondition).isNotNull()
        assertThat(vrModeCondition).isNotNull()
        assertThat(needsRedactionFilter).isNotNull()
        assertThat(panelsDisabledCondition).isNotNull()
    }

    @Test
    fun testNoSuppressHeadsUp_default_refactorEnabled() {
        assertThat(alertsDisabledCondition!!.shouldSuppress()).isFalse()
        assertThat(vrModeCondition!!.shouldSuppress()).isFalse()
        assertThat(needsRedactionFilter!!.shouldSuppress(createNotificationEntry())).isFalse()
        assertThat(alertsDisabledCondition!!.shouldSuppress()).isFalse()
    }

    @Test
    fun testSuppressHeadsUp_disabledStatusBar_refactorEnabled() {
        commandQueue.disable(
            /* displayId = */ DEFAULT_DISPLAY,
            /* flags = */ StatusBarManager.DISABLE_EXPAND,
            /* reason = */ 0,
            /* animate = */ false,
        )
        TestableLooper.get(this).processAllMessages()
        assertWithMessage("The panel should suppress heads up while disabled")
            .that(panelsDisabledCondition!!.shouldSuppress())
            .isTrue()
    }

    @Test
    fun testSuppressHeadsUp_disabledNotificationShade_refactorEnabled() {
        commandQueue.disable(
            /* displayId = */ DEFAULT_DISPLAY,
            /* flags = */ 0,
            /* reason = */ StatusBarManager.DISABLE2_NOTIFICATION_SHADE,
            /* animate = */ false,
        )
        TestableLooper.get(this).processAllMessages()
        assertWithMessage(
                "The panel should suppress interruptions while notification shade disabled"
            )
            .that(panelsDisabledCondition!!.shouldSuppress())
            .isTrue()
    }

    @Test
    fun testPanelsDisabledConditionSuppressesPeek() {
        val types: Set<VisualInterruptionType> = panelsDisabledCondition!!.types
        assertThat(types).contains(VisualInterruptionType.PEEK)
        assertThat(types)
            .containsNoneOf(VisualInterruptionType.BUBBLE, VisualInterruptionType.PULSE)
    }

    @Test
    fun testNoSuppressHeadsUp_FSI_nonOccludedKeyguard_refactorEnabled() {
        whenever(keyguardStateController.isShowing()).thenReturn(true)
        whenever(keyguardStateController.isOccluded()).thenReturn(false)
        assertThat(needsRedactionFilter!!.shouldSuppress(createFsiNotificationEntry())).isFalse()
        val types: Set<VisualInterruptionType> = needsRedactionFilter!!.types
        assertThat(types).contains(VisualInterruptionType.PEEK)
        assertThat(types)
            .containsNoneOf(VisualInterruptionType.BUBBLE, VisualInterruptionType.PULSE)
    }

    @Test
    fun testSuppressInterruptions_vrMode_refactorEnabled() {
        underTest.mVrMode = true
        assertWithMessage("Vr mode should suppress interruptions")
            .that(vrModeCondition!!.shouldSuppress())
            .isTrue()
        val types: Set<VisualInterruptionType> = vrModeCondition!!.types
        assertThat(types).contains(VisualInterruptionType.PEEK)
        assertThat(types).doesNotContain(VisualInterruptionType.PULSE)
        assertThat(types).contains(VisualInterruptionType.BUBBLE)
    }

    @Test
    fun testSuppressInterruptions_statusBarAlertsDisabled_refactorEnabled() {
        whenever(notificationAlertsInteractor.areNotificationAlertsEnabled()).thenReturn(false)
        assertWithMessage("When alerts aren't enabled, interruptions are suppressed")
            .that(alertsDisabledCondition!!.shouldSuppress())
            .isTrue()
        val types: Set<VisualInterruptionType> = alertsDisabledCondition!!.types
        assertThat(types).contains(VisualInterruptionType.PEEK)
        assertThat(types).contains(VisualInterruptionType.PULSE)
        assertThat(types).contains(VisualInterruptionType.BUBBLE)
    }

    @Test
    @EnableSceneContainer
    fun testExpandSensitiveNotification_onLockScreen_opensShade_entryAdapter() =
        kosmos.runTest {
            // Given we are on the keyguard
            kosmos.sysuiStatusBarStateController.state = StatusBarState.KEYGUARD
            // And the device is locked
            kosmos.fakeAuthenticationRepository.setAuthenticationMethod(
                AuthenticationMethodModel.Pin
            )

            // When the user expands a sensitive Notification
            val entry = createNotificationEntry()
            val row = createRow(entry)
            entry.setSensitive(/* sensitive= */ true, /* deviceSensitive= */ true)

            underTest.onExpandClicked(row, row.entryAdapter, /* nowExpanded= */ true)

            // Then we open the locked shade
            verify(kosmos.lockscreenShadeTransitionController)
                // Explicit parameters to avoid issues with Kotlin default arguments in Mockito
                .goToLockedShade(row, true)
        }

    @Test
    @EnableSceneContainer
    fun testExpandSensitiveNotification_onLockedShade_showsBouncer_entryAdapter() =
        kosmos.runTest {
            // Given we are on the locked shade
            whenever(kosmos.lockscreenShadeTransitionController.isLockdownShade()).thenReturn(true)

            // When the user expands a sensitive Notification
            val entry = createNotificationEntry()
            val row = createRow(entry)
            entry.setSensitive(/* sensitive= */ true, /* deviceSensitive= */ true)

            underTest.onExpandClicked(row, row.entryAdapter, /* nowExpanded= */ true)

            // Then we show the bouncer
            verify(kosmos.activityStarter).dismissKeyguardThenExecute(any(), eq(null), eq(false))
        }

    @Test
    fun maybeClosePanelForShadeEmptied_remainsShadeLocked_transitionsToKeyguard() {
        // Given the status bar state is SHADE_LOCKED
        kosmos.sysuiStatusBarStateController.state = StatusBarState.SHADE_LOCKED

        // And the shade is emptied
        val shadeEmptiedCallback =
            argumentCaptor<Runnable>()
                .apply { verify(notifShadeEventSource).setShadeEmptiedCallback(capture()) }
                .lastValue
        shadeEmptiedCallback.run()

        // Then we capture the runAfterAnimationFinished callback
        val animationFinishedCallback =
            argumentCaptor<Runnable>()
                .apply {
                    verify(kosmos.notificationStackScrollLayoutController)
                        .runAfterAnimationFinished(capture())
                }
                .lastValue

        // When the animation finishes
        animationFinishedCallback.run()

        // Then we should transition to KEYGUARD
        assertThat(kosmos.sysuiStatusBarStateController.state).isEqualTo(StatusBarState.KEYGUARD)
    }

    @Test
    fun maybeClosePanelForShadeEmptied_unlocksDuringAnimation_doesNotTransitionToKeyguard() {
        // Given the status bar state is SHADE_LOCKED
        kosmos.sysuiStatusBarStateController.state = StatusBarState.SHADE_LOCKED

        // And the shade is emptied
        val shadeEmptiedCallback =
            argumentCaptor<Runnable>()
                .apply { verify(notifShadeEventSource).setShadeEmptiedCallback(capture()) }
                .lastValue
        shadeEmptiedCallback.run()

        // Then we capture the runAfterAnimationFinished callback
        val animationFinishedCallback =
            argumentCaptor<Runnable>()
                .apply {
                    verify(kosmos.notificationStackScrollLayoutController)
                        .runAfterAnimationFinished(capture())
                }
                .lastValue

        // When the device is unlocked during the animation, state transitions to SHADE
        kosmos.sysuiStatusBarStateController.state = StatusBarState.SHADE

        // When the animation finishes
        animationFinishedCallback.run()

        // Then we should NOT transition to KEYGUARD, it remains in SHADE
        assertThat(kosmos.sysuiStatusBarStateController.state).isEqualTo(StatusBarState.SHADE)
    }

    private fun createPresenter(): StatusBarNotificationPresenter {
        val initController: InitController = InitController()
        return StatusBarNotificationPresenter(
                /* context = */ mContext,
                /* panel = */ mock(),
                kosmos.panelExpansionInteractor,
                /* quickSettingsController = */ mock(),
                kosmos.headsUpManager,
                kosmos.notificationShadeWindowView,
                kosmos.activityStarter,
                kosmos.notificationStackScrollLayoutController,
                kosmos.dozeScrimController,
                kosmos.notificationShadeWindowController,
                kosmos.dynamicPrivacyController,
                kosmos.keyguardStateController,
                kosmos.notificationAlertsInteractor,
                kosmos.lockscreenShadeTransitionController,
                kosmos.powerInteractor,
                kosmos.commandQueue,
                kosmos.notificationLockscreenUserManager,
                kosmos.sysuiStatusBarStateController,
                /* notifShadeEventSource = */ notifShadeEventSource,
                /* notificationMediaManager = */ mock(),
                /* notificationGutsManager = */ mock(),
                /* initController = */ initController,
                kosmos.visualInterruptionDecisionProvider,
                kosmos.notificationRemoteInputManager,
                /* remoteInputManagerCallback = */ mock(),
                /* notificationListContainer = */ mock(),
                kosmos.deviceUnlockedInteractor,
            )
            .also { initController.executePostInitTasks() }
    }

    private fun verifyAndCaptureSuppressors() {
        val conditionCaptor = argumentCaptor<VisualInterruptionCondition>()
        verify(visualInterruptionDecisionProvider, times(3)).addCondition(conditionCaptor.capture())

        val conditions: List<VisualInterruptionCondition> = conditionCaptor.allValues
        alertsDisabledCondition = conditions[0]
        vrModeCondition = conditions[1]
        panelsDisabledCondition = conditions[2]

        val needsRedactionFilterCaptor = argumentCaptor<VisualInterruptionFilter>()
        verify(visualInterruptionDecisionProvider).addFilter(needsRedactionFilterCaptor.capture())
        needsRedactionFilter = needsRedactionFilterCaptor.lastValue
    }

    private fun createRow(entry: NotificationEntry): ExpandableNotificationRow {
        val row: ExpandableNotificationRow = mock()
        whenever(row.entryAdapter).thenReturn(factory.create(entry))
        entry.row = row
        return row
    }

    private fun createNotificationEntry(): NotificationEntry =
        NotificationEntryBuilder()
            .setPkg("a")
            .setOpPkg("a")
            .setTag("a")
            .setNotification(Builder(mContext, "a").build())
            .build()

    private fun createFsiNotificationEntry(): NotificationEntry {
        val notification: Notification =
            Builder(mContext, "a")
                .setFullScreenIntent(mock<PendingIntent>(), /* highPriority= */ true)
                .build()
        return NotificationEntryBuilder()
            .setPkg("a")
            .setOpPkg("a")
            .setTag("a")
            .setNotification(notification)
            .build()
    }
}
