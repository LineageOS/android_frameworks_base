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
package com.android.systemui.statusbar.notification.row

import android.R
import android.app.AppOpsManager
import android.app.INotificationManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.NotificationRule
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ShortcutManager
import android.content.pm.UserInfo
import android.content.pm.launcherApps
import android.graphics.Color
import android.os.Binder
import android.os.fakeExecutorHandler
import android.os.userManager
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.FlagsParameterization
import android.provider.Settings
import android.testing.TestableLooper.RunWithLooper
import android.util.ArraySet
import android.view.View
import android.view.accessibility.accessibilityManager
import androidx.test.filters.SmallTest
import com.android.compose.animation.scene.ObservableTransitionState
import com.android.internal.logging.MetricsLogger
import com.android.internal.logging.UiEventLogger
import com.android.internal.logging.metricsLogger
import com.android.internal.logging.testing.UiEventLoggerFake
import com.android.internal.statusbar.statusBarService
import com.android.systemui.SysuiTestCase
import com.android.systemui.concurrency.fakeExecutor
import com.android.systemui.flags.andSceneContainer
import com.android.systemui.keyguard.data.repository.FakeKeyguardRepository
import com.android.systemui.kosmos.testScope
import com.android.systemui.notifications.content.icon.appIconProvider
import com.android.systemui.notifications.content.icon.bridgedIconProvider
import com.android.systemui.notifications.content.icon.notificationIconStyleProvider
import com.android.systemui.notifications.intelligence.rules.shared.NmContextualDisplayLaunch
import com.android.systemui.people.widget.PeopleSpaceWidgetManager
import com.android.systemui.plugins.activityStarter
import com.android.systemui.plugins.statusbar.NotificationMenuRowPlugin
import com.android.systemui.plugins.statusbar.statusBarStateController
import com.android.systemui.power.domain.interactor.PowerInteractorFactory.create
import com.android.systemui.power.domain.interactor.powerInteractor
import com.android.systemui.scene.data.repository.WindowRootViewVisibilityRepository
import com.android.systemui.scene.domain.interactor.WindowRootViewVisibilityInteractor
import com.android.systemui.scene.domain.interactor.sceneInteractor
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.settings.UserContextProvider
import com.android.systemui.shade.domain.interactor.disableDualShade
import com.android.systemui.shade.domain.interactor.shadeInteractor
import com.android.systemui.shade.shadeControllerSceneImpl
import com.android.systemui.shared.system.activityManagerWrapper
import com.android.systemui.statusbar.NotificationPresenter
import com.android.systemui.statusbar.notification.NotificationActivityStarter
import com.android.systemui.statusbar.notification.collection.NotificationEntryBuilder
import com.android.systemui.statusbar.notification.collection.buildNotificationEntry
import com.android.systemui.statusbar.notification.collection.provider.HighPriorityProvider
import com.android.systemui.statusbar.notification.collection.provider.mockHighPriorityProvider
import com.android.systemui.statusbar.notification.domain.interactor.activeNotificationsInteractor
import com.android.systemui.statusbar.notification.headsup.mockHeadsUpManager
import com.android.systemui.statusbar.notification.people.PeopleNotificationIdentifier
import com.android.systemui.statusbar.notification.promoted.domain.interactor.PackageDemotionInteractor
import com.android.systemui.statusbar.notification.stack.NotificationListContainer
import com.android.systemui.statusbar.notification.stack.domain.interactor.headsUpNotificationInteractor
import com.android.systemui.statusbar.notificationLockscreenUserManager
import com.android.systemui.statusbar.policy.deviceProvisionedController
import com.android.systemui.testKosmos
import com.android.systemui.util.kotlin.javaAdapter
import com.android.systemui.wmshell.BubblesManager
import java.util.Optional
import kotlin.test.assertEquals
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.Mock
import org.mockito.MockitoAnnotations
import org.mockito.invocation.InvocationOnMock
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.clearInvocations
import org.mockito.kotlin.doNothing
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.spy
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import platform.test.runner.parameterized.ParameterizedAndroidJunit4
import platform.test.runner.parameterized.Parameters

@SmallTest
@RunWith(ParameterizedAndroidJunit4::class)
@RunWithLooper
class NotificationGutsManagerWithScenesTest(flags: FlagsParameterization) : SysuiTestCase() {
    init {
        mSetFlagsRule.setFlagsParameterization(flags)
    }

    private val testNotificationChannel =
        NotificationChannel(
            TEST_CHANNEL_ID,
            TEST_CHANNEL_ID,
            NotificationManager.IMPORTANCE_DEFAULT,
        )

    private val kosmos = testKosmos().apply { disableDualShade() }
    private val testScope = kosmos.testScope
    private val executor = kosmos.fakeExecutor
    private val handler = kosmos.fakeExecutorHandler
    private lateinit var gutsManager: NotificationGutsManager
    private lateinit var windowRootViewVisibilityInteractor: WindowRootViewVisibilityInteractor

    private val metricsLogger by lazy { kosmos.metricsLogger }
    private val deviceProvisionedController by lazy { kosmos.deviceProvisionedController }
    private val accessibilityManager by lazy { kosmos.accessibilityManager }
    private val statusBarService by lazy { kosmos.statusBarService }
    private val launcherApps by lazy { kosmos.launcherApps }
    private val shadeController by lazy { kosmos.shadeControllerSceneImpl }
    private val notificationLockscreenUserManager by lazy {
        kosmos.notificationLockscreenUserManager
    }
    private val statusBarStateController by lazy { kosmos.statusBarStateController }
    private val headsUpManager by lazy { kosmos.mockHeadsUpManager }
    private val activityStarter by lazy { kosmos.activityStarter }
    private val appIconProvider by lazy { kosmos.appIconProvider }
    private val bridgedIconProvider = kosmos.bridgedIconProvider
    private val iconStyleProvider by lazy { kosmos.notificationIconStyleProvider }
    private val userManager by lazy { kosmos.userManager }
    private val activeNotificationsInteractor by lazy { kosmos.activeNotificationsInteractor }
    private val sceneInteractor by lazy { kosmos.sceneInteractor }

    @Mock private lateinit var onUserInteractionCallback: OnUserInteractionCallback
    @Mock private lateinit var presenter: NotificationPresenter
    @Mock private lateinit var notificationActivityStarter: NotificationActivityStarter
    @Mock private lateinit var notificationListContainer: NotificationListContainer
    @Mock
    private lateinit var onSettingsClickListener: NotificationGutsManager.OnSettingsClickListener
    @Mock private lateinit var highPriorityProvider: HighPriorityProvider
    @Mock private lateinit var iNotificationManager: INotificationManager
    @Mock private lateinit var notificationManager: NotificationManager
    @Mock private lateinit var shortcutManager: ShortcutManager
    @Mock private lateinit var channelEditorDialogController: ChannelEditorDialogController
    @Mock private lateinit var packageDemotionInteractor: PackageDemotionInteractor
    @Mock private lateinit var peopleNotificationIdentifier: PeopleNotificationIdentifier
    @Mock private lateinit var contextTracker: UserContextProvider
    @Mock private lateinit var bubblesManager: BubblesManager
    @Mock private lateinit var peopleSpaceWidgetManager: PeopleSpaceWidgetManager

    @Before
    fun setUp() {
        MockitoAnnotations.initMocks(this)
        allowTestableLooperAsMainThread()
        whenever(accessibilityManager.isTouchExplorationEnabled).thenReturn(false)
        windowRootViewVisibilityInteractor =
            WindowRootViewVisibilityInteractor(
                testScope.backgroundScope,
                WindowRootViewVisibilityRepository(statusBarService, executor),
                FakeKeyguardRepository(),
                headsUpManager,
                kosmos.shadeInteractor,
                create().powerInteractor,
                activeNotificationsInteractor,
                kosmos.headsUpNotificationInteractor,
            ) {
                sceneInteractor
            }
        gutsManager =
            NotificationGutsManager(
                mContext,
                handler,
                handler,
                kosmos.javaAdapter,
                accessibilityManager,
                highPriorityProvider,
                notificationManager,
                iNotificationManager,
                appIconProvider,
                bridgedIconProvider,
                iconStyleProvider,
                userManager,
                peopleSpaceWidgetManager,
                launcherApps,
                shortcutManager,
                channelEditorDialogController,
                packageDemotionInteractor,
                contextTracker,
                Optional.of(bubblesManager),
                UiEventLoggerFake(),
                onUserInteractionCallback,
                shadeController,
                windowRootViewVisibilityInteractor,
                notificationLockscreenUserManager,
                statusBarStateController,
                deviceProvisionedController,
                metricsLogger,
                headsUpManager,
                activityStarter,
                kosmos.activityManagerWrapper,
                kosmos.powerInteractor,
            )
        gutsManager.setUpWithPresenter(
            presenter,
            notificationListContainer,
            onSettingsClickListener,
        )
        gutsManager.setNotificationActivityStarter(notificationActivityStarter)
        gutsManager.start()
    }

    @Test
    fun testOpenAndCloseGuts() {
        val guts = spy(NotificationGuts(mContext))
        whenever(guts.post(any())).thenAnswer { invocation: InvocationOnMock ->
            handler.post((invocation.arguments[0] as Runnable))
            null
        }

        // Test doesn't support animation since the guts view is not attached.
        doNothing()
            .whenever(guts)
            .openControls(any<Int>(), any<Int>(), any<Boolean>(), any<Runnable>())
        val realRow = createTestNotificationRow()
        val menuItem = createTestMenuItem(realRow)
        val row = spy(realRow)
        whenever(row!!.windowToken).thenReturn(Binder())
        whenever(row.guts).thenReturn(guts)
        assertTrue(gutsManager.openGutsInternal(row, 0, 0, menuItem))
        assertEquals(View.INVISIBLE.toLong(), guts.visibility.toLong())
        executor.runAllReady()
        verify(guts).openControls(any<Int>(), any<Int>(), any<Boolean>(), any<Runnable>())
        verify(kosmos.mockHeadsUpManager).setGutsShown(any<String>(), eq(true))

        assertEquals(View.VISIBLE.toLong(), guts.visibility.toLong())
        gutsManager.closeAndSaveGuts(false, false, true, 0, 0, false)
        verify(guts)
            .closeControls(any<Boolean>(), any<Boolean>(), any<Int>(), any<Int>(), any<Boolean>())
        verify(row, times(1)).setGutsView(any())
        executor.runAllReady()
        verify(kosmos.mockHeadsUpManager).setGutsShown(any<String>(), eq(false))
    }

    @Test
    fun testShadeVisible_visible_gutsNotClosed() {
        // First, start out shade as not visible
        setIsShadeVisible(false)
        testScope.testScheduler.runCurrent()
        val guts = mock<NotificationGuts>()
        gutsManager.exposedGuts = guts

        // WHEN the shade becomes visible
        setIsShadeVisible(true)
        testScope.testScheduler.runCurrent()

        // THEN the guts are not closed
        verify(guts, never()).removeCallbacks(any())
        verify(guts, never())
            .closeControls(any<Boolean>(), any<Boolean>(), any<Int>(), any<Int>(), any<Boolean>())
    }

    @Test
    fun testShadeVisible_notVisible_gutsClosed() {
        // First, start out shade as visible
        setIsShadeVisible(true)
        testScope.testScheduler.runCurrent()
        val guts = mock<NotificationGuts>()
        gutsManager.exposedGuts = guts

        // WHEN the shade is no longer visible
        setIsShadeVisible(false)
        testScope.testScheduler.runCurrent()

        // THEN the guts are closed
        verify(guts).removeCallbacks(anyOrNull())
        verify(guts)
            .closeControls(
                /* leavebehinds= */ eq(true),
                /* controls= */ eq(true),
                /* x= */ any<Int>(),
                /* y= */ any<Int>(),
                /* force= */ eq(true),
            )
    }

    @Test
    fun testShadeVisible_notVisible_listContainerReset() {
        // First, start out shade as visible
        setIsShadeVisible(true)
        testScope.testScheduler.runCurrent()
        clearInvocations(notificationListContainer)

        // WHEN the shade is no longer visible
        setIsShadeVisible(false)
        testScope.testScheduler.runCurrent()

        // THEN the list container is reset
        verify(notificationListContainer).resetExposedMenuView(any<Boolean>(), any<Boolean>())
    }

    @Test
    fun testAppOpsSettingsIntent_camera() {
        val ops = ArraySet<Int>()
        ops.add(AppOpsManager.OP_CAMERA)
        gutsManager.startAppOpsSettingsActivity("", 0, ops, mock<ExpandableNotificationRow>())
        val captor = argumentCaptor<Intent>()
        verify(notificationActivityStarter, times(1))
            .startNotificationGutsIntent(captor.capture(), any<Int>(), any())
        assertEquals(Intent.ACTION_MANAGE_APP_PERMISSIONS, captor.lastValue.action)
    }

    @Test
    fun testAppOpsSettingsIntent_mic() {
        val ops = ArraySet<Int>()
        ops.add(AppOpsManager.OP_RECORD_AUDIO)
        gutsManager.startAppOpsSettingsActivity("", 0, ops, mock<ExpandableNotificationRow>())
        val captor = argumentCaptor<Intent>()
        verify(notificationActivityStarter, times(1))
            .startNotificationGutsIntent(captor.capture(), any<Int>(), any())
        assertEquals(Intent.ACTION_MANAGE_APP_PERMISSIONS, captor.lastValue.action)
    }

    @Test
    fun testAppOpsSettingsIntent_camera_mic() {
        val ops = ArraySet<Int>()
        ops.add(AppOpsManager.OP_CAMERA)
        ops.add(AppOpsManager.OP_RECORD_AUDIO)
        gutsManager.startAppOpsSettingsActivity("", 0, ops, mock<ExpandableNotificationRow>())
        val captor = argumentCaptor<Intent>()
        verify(notificationActivityStarter, times(1))
            .startNotificationGutsIntent(captor.capture(), any<Int>(), any())
        assertEquals(Intent.ACTION_MANAGE_APP_PERMISSIONS, captor.lastValue.action)
    }

    @Test
    fun testAppOpsSettingsIntent_overlay() {
        val ops = ArraySet<Int>()
        ops.add(AppOpsManager.OP_SYSTEM_ALERT_WINDOW)
        gutsManager.startAppOpsSettingsActivity("", 0, ops, mock<ExpandableNotificationRow>())
        val captor = argumentCaptor<Intent>()
        verify(notificationActivityStarter, times(1))
            .startNotificationGutsIntent(captor.capture(), any<Int>(), any())
        assertEquals(Settings.ACTION_MANAGE_APP_OVERLAY_PERMISSION, captor.lastValue.action)
    }

    @Test
    fun testAppOpsSettingsIntent_camera_mic_overlay() {
        val ops = ArraySet<Int>()
        ops.add(AppOpsManager.OP_CAMERA)
        ops.add(AppOpsManager.OP_RECORD_AUDIO)
        ops.add(AppOpsManager.OP_SYSTEM_ALERT_WINDOW)
        gutsManager.startAppOpsSettingsActivity("", 0, ops, mock<ExpandableNotificationRow>())
        val captor = argumentCaptor<Intent>()
        verify(notificationActivityStarter, times(1))
            .startNotificationGutsIntent(captor.capture(), any<Int>(), any())
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, captor.lastValue.action)
    }

    @Test
    fun testAppOpsSettingsIntent_camera_overlay() {
        val ops = ArraySet<Int>()
        ops.add(AppOpsManager.OP_CAMERA)
        ops.add(AppOpsManager.OP_SYSTEM_ALERT_WINDOW)
        gutsManager.startAppOpsSettingsActivity("", 0, ops, mock<ExpandableNotificationRow>())
        val captor = argumentCaptor<Intent>()
        verify(notificationActivityStarter, times(1))
            .startNotificationGutsIntent(captor.capture(), any<Int>(), any())
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, captor.lastValue.action)
    }

    @Test
    fun testAppOpsSettingsIntent_mic_overlay() {
        val ops = ArraySet<Int>()
        ops.add(AppOpsManager.OP_RECORD_AUDIO)
        ops.add(AppOpsManager.OP_SYSTEM_ALERT_WINDOW)
        gutsManager.startAppOpsSettingsActivity("", 0, ops, mock<ExpandableNotificationRow>())
        val captor = argumentCaptor<Intent>()
        verify(notificationActivityStarter, times(1))
            .startNotificationGutsIntent(captor.capture(), any<Int>(), any())
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, captor.lastValue.action)
    }

    @Test
    @Throws(Exception::class)
    fun testInitializeNotificationInfoView_highPriority() {
        val notificationInfoView = mock<NotificationInfo>()
        val row = createTestNotificationRow()

        val sbn = row.entryAdapter.sbn
        val ranking = row.entryAdapter.ranking

        whenever(highPriorityProvider.isHighPriority(any())).thenReturn(true)
        whenever(kosmos.mockHighPriorityProvider.isHighPriority(any())).thenReturn(true)

        gutsManager.initializeNotificationInfo(row, sbn, ranking, notificationInfoView)
        verify(notificationInfoView)
            .bindNotification(
                any<PackageManager>(),
                any<INotificationManager>(),
                eq(appIconProvider),
                eq(bridgedIconProvider),
                eq(iconStyleProvider),
                eq(onUserInteractionCallback),
                eq(channelEditorDialogController),
                eq(packageDemotionInteractor),
                eq(sbn?.packageName),
                eq(ranking),
                eq(sbn),
                eq(row.entryAdapter),
                any<NotificationInfo.OnSettingsClickListener>(),
                any<NotificationInfo.OnAppSettingsClickListener>(),
                any<NotificationInfo.OnFeedbackClickListener>(),
                any<UiEventLogger>(),
                eq(true),
                eq(false),
                eq(false),
                eq(true),
                any<MetricsLogger>(),
                any<View.OnClickListener>(),
            )
    }

    @Test
    @Throws(Exception::class)
    fun testInitializeNotificationInfoView_PassesAlongProvisionedState() {
        val notificationInfoView = mock<NotificationInfo>()
        val row = createTestNotificationRow()

        val sbn = row.entryAdapter.sbn
        val ranking = row.entryAdapter.ranking

        gutsManager.initializeNotificationInfo(row, sbn, ranking, notificationInfoView)
        verify(notificationInfoView)
            .bindNotification(
                any<PackageManager>(),
                any<INotificationManager>(),
                eq(appIconProvider),
                eq(bridgedIconProvider),
                eq(iconStyleProvider),
                eq(onUserInteractionCallback),
                eq(channelEditorDialogController),
                eq(packageDemotionInteractor),
                eq(sbn?.packageName),
                eq(ranking),
                eq(sbn),
                eq(row.entryAdapter),
                any<NotificationInfo.OnSettingsClickListener>(),
                any<NotificationInfo.OnAppSettingsClickListener>(),
                any<NotificationInfo.OnFeedbackClickListener>(),
                any<UiEventLogger>(),
                eq(true),
                eq(false),
                eq(false), /* wasShownHighPriority */
                eq(false),
                any<MetricsLogger>(),
                any<View.OnClickListener>(),
            )
    }

    @Test
    @Throws(Exception::class)
    fun testInitializeNotificationInfoView_withInitialAction() {
        val notificationInfoView = mock<NotificationInfo>()
        val row = createTestNotificationRow()
        val sbn = row.entryAdapter.sbn
        val ranking = row.entryAdapter.ranking

        gutsManager.initializeNotificationInfo(row, sbn, ranking, notificationInfoView)
        verify(notificationInfoView)
            .bindNotification(
                any<PackageManager>(),
                any<INotificationManager>(),
                eq(appIconProvider),
                eq(bridgedIconProvider),
                eq(iconStyleProvider),
                eq(onUserInteractionCallback),
                eq(channelEditorDialogController),
                eq(packageDemotionInteractor),
                eq(sbn?.packageName),
                eq(ranking),
                eq(sbn),
                eq(row.entryAdapter),
                any<NotificationInfo.OnSettingsClickListener>(),
                any<NotificationInfo.OnAppSettingsClickListener>(),
                any<NotificationInfo.OnFeedbackClickListener>(),
                any<UiEventLogger>(),
                eq(true),
                eq(false),
                eq(false), /* wasShownHighPriority */
                eq(false),
                any<MetricsLogger>(),
                any<View.OnClickListener>(),
            )
    }

    @Test
    @EnableFlags(NmContextualDisplayLaunch.FLAG_NAME)
    fun testInitializeNotifMatchingSystemRuleInfo_getsCorrectRuleOwner() {
        val notificationInfoView = mock<NotifMatchingSystemRuleInfo>()
        val row = createTestNotificationRow {
            setHighestPriorityMatchingRule(NotificationRule.RESERVED_ID_IMPORTANT_NOTIFICATIONS)
        }

        val sbn = row.entryAdapter.sbn!!
        val ranking = row.entryAdapter.ranking!!

        val expectedRule =
            NotificationRule.Builder(
                    NotificationRule.RESERVED_ID_IMPORTANT_NOTIFICATIONS,
                    NotificationRule.Action(NotificationRule.Action.PRIMARY_ACTION_HIGHLIGHT),
                )
                .setEditIntentAction("action")
                .build()
        val expectedUserId = sbn.normalizedUserId + 1

        // set up sbn's userid as a profile of a different userid, and NotificationRule for that
        // user
        whenever(userManager.getProfileParent(sbn.normalizedUserId))
            .thenReturn(UserInfo(expectedUserId, "user", 0))
        whenever(
                iNotificationManager.getNotificationRule(
                    expectedUserId,
                    NotificationRule.RESERVED_ID_IMPORTANT_NOTIFICATIONS,
                )
            )
            .thenReturn(expectedRule)

        gutsManager.initializeNotifMatchingSystemRuleInfo(row, sbn, ranking, notificationInfoView)

        // Verify that we bind both rule info and other notification info
        verify(notificationInfoView).bindRuleInfo(eq(expectedRule), eq(expectedUserId))
        verify(notificationInfoView)
            .bindNotification(
                any<PackageManager>(),
                any<INotificationManager>(),
                eq(appIconProvider),
                eq(bridgedIconProvider),
                eq(iconStyleProvider),
                eq(onUserInteractionCallback),
                eq(channelEditorDialogController),
                any<PackageDemotionInteractor>(),
                eq(sbn?.packageName),
                eq(ranking),
                eq(sbn),
                eq(row.entryAdapter),
                any<NotificationInfo.OnSettingsClickListener>(),
                eq(null),
                any<NotificationInfo.OnFeedbackClickListener>(),
                any<UiEventLogger>(),
                /* isDeviceProvisioned = */ eq(deviceProvisionedController.isDeviceProvisioned),
                /* isNonblockable = */ eq(false),
                /* isDismissable = */ eq(false),
                /* wasShownHighPriority = */ eq(false),
                eq(metricsLogger),
                any<View.OnClickListener>(),
            )
    }

    @Test
    fun testShowGuts_lockedPrimary_yes() {
        whenever(userManager.isManagedProfile(anyInt())).thenReturn(false)
        whenever(notificationLockscreenUserManager.isLockscreenPublicMode(anyInt()))
            .thenReturn(true)

        val guts = spy(NotificationGuts(mContext))
        whenever(guts.post(any())).thenAnswer { invocation: InvocationOnMock ->
            handler.post(((invocation.arguments[0] as Runnable)))
            null
        }

        // Test doesn't support animation since the guts view is not attached.
        doNothing().whenever(guts).openControls(anyInt(), anyInt(), anyBoolean(), any())

        val realRow = createTestNotificationRow()
        val menuItem = createTestMenuItem(realRow)

        val row = spy(realRow)
        whenever(row.windowToken).thenReturn(Binder())
        whenever(row.guts).thenReturn(guts)

        assertTrue(gutsManager.openGutsInternal(row, 0, 0, menuItem))
        executor.runAllReady()
        verify(guts).openControls(anyInt(), anyInt(), anyBoolean(), any<Runnable>())
    }

    @Test
    fun testShowGuts_unlockedWork_yes() {
        whenever(userManager.isManagedProfile(anyInt())).thenReturn(true)
        whenever(notificationLockscreenUserManager.isLockscreenPublicMode(anyInt()))
            .thenReturn(false)

        val guts = spy(NotificationGuts(mContext))
        whenever(guts.post(any())).thenAnswer { invocation: InvocationOnMock ->
            handler.post(((invocation.arguments[0] as Runnable)))
            null
        }

        // Test doesn't support animation since the guts view is not attached.
        doNothing().whenever(guts).openControls(anyInt(), anyInt(), anyBoolean(), any())

        val realRow = createTestNotificationRow()
        val menuItem = createTestMenuItem(realRow)

        val row = spy(realRow)
        whenever(row.windowToken).thenReturn(Binder())
        whenever(row.guts).thenReturn(guts)

        assertTrue(gutsManager.openGutsInternal(row, 0, 0, menuItem))
        executor.runAllReady()
        verify(guts).openControls(anyInt(), anyInt(), anyBoolean(), any<Runnable>())
    }

    @Test
    fun testShowGuts_lockedWork_no() {
        whenever(userManager.isManagedProfile(anyInt())).thenReturn(true)
        whenever(notificationLockscreenUserManager.isLockscreenPublicMode(anyInt()))
            .thenReturn(true)

        val guts = spy(NotificationGuts(mContext))
        whenever(guts.post(any())).thenAnswer { invocation: InvocationOnMock ->
            handler.post(((invocation.arguments[0] as Runnable)))
            null
        }

        // Test doesn't support animation since the guts view is not attached.
        doNothing().whenever(guts).openControls(anyInt(), anyInt(), anyBoolean(), any())

        val realRow = createTestNotificationRow()
        val menuItem = createTestMenuItem(realRow)

        val row = spy(realRow)
        whenever(row.windowToken).thenReturn(Binder())
        whenever(row.guts).thenReturn(guts)

        assertFalse(gutsManager.openGutsInternal(row, 0, 0, menuItem))
        executor.runAllReady()
        verify(guts, never()).openControls(anyInt(), anyInt(), anyBoolean(), any<Runnable>())
    }

    private fun createTestNotificationRow(
        block: NotificationEntryBuilder.() -> Unit = {}
    ): ExpandableNotificationRow {
        val nb =
            Notification.Builder(mContext, testNotificationChannel.id)
                .setContentTitle("foo")
                .setColorized(true)
                .setColor(Color.RED)
                .setFlag(Notification.FLAG_CAN_COLORIZE, true)
                .setSmallIcon(R.drawable.sym_def_app_icon)
        val entry =
            kosmos.buildNotificationEntry(nb.build()) {
                setChannel(testNotificationChannel)
                apply(block)
            }
        return kosmos.createRowWithEntry(entry)
    }

    private fun setIsShadeVisible(isVisible: Boolean) {
        if (com.android.systemui.scene.shared.flag.SceneContainerFlag.isEnabled) {
            val key =
                if (isVisible) {
                    Scenes.Shade
                } else {
                    Scenes.Communal
                }
            sceneInteractor.changeScene(key, "test")
            sceneInteractor.setTransitionState(
                MutableStateFlow<ObservableTransitionState>(ObservableTransitionState.Idle(key))
            )
        } else {
            windowRootViewVisibilityInteractor.setIsLockscreenOrShadeVisible(isVisible)
        }
        testScope.runCurrent()
    }

    private fun createTestMenuItem(
        row: ExpandableNotificationRow?
    ): NotificationMenuRowPlugin.MenuItem {
        val menuRow: NotificationMenuRowPlugin =
            NotificationMenuRow(mContext, peopleNotificationIdentifier, notificationActivityStarter)
        menuRow.createMenu(row)
        val menuItem = menuRow.getLongpressMenuItem(mContext)
        Assert.assertNotNull(menuItem)
        return menuItem
    }

    companion object {
        private const val TEST_CHANNEL_ID = "NotificationManagerServiceTestChannelId"

        @JvmStatic
        @Parameters(name = "{0}")
        fun getParams(): List<FlagsParameterization> {
            return FlagsParameterization.allCombinationsOf().andSceneContainer()
        }
    }
}
