package com.android.systemui.statusbar

import android.app.StatusBarManager.DISABLE2_NOTIFICATION_SHADE
import android.testing.TestableLooper.RunWithLooper
import android.view.MotionEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.ExpandHelper
import com.android.systemui.SysuiTestCase
import com.android.systemui.authentication.data.repository.fakeAuthenticationRepository
import com.android.systemui.authentication.shared.model.AuthenticationMethodModel
import com.android.systemui.classifier.FalsingCollectorFake
import com.android.systemui.classifier.FalsingManagerFake
import com.android.systemui.deviceentry.domain.interactor.deviceEntryInteractor
import com.android.systemui.flags.DisableSceneContainer
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.flags.Flags
import com.android.systemui.flags.fakeFeatureFlagsClassic
import com.android.systemui.keyguard.data.repository.fakeKeyguardRepository
import com.android.systemui.keyguard.domain.interactor.NaturalScrollingSettingObserver
import com.android.systemui.kosmos.testScope
import com.android.systemui.media.controls.ui.controller.KeyguardMediaController
import com.android.systemui.media.controls.ui.controller.MediaHierarchyManager
import com.android.systemui.plugins.qs.QS
import com.android.systemui.res.R
import com.android.systemui.shade.data.repository.shadeRepository
import com.android.systemui.shade.domain.interactor.ShadeLockscreenInteractor
import com.android.systemui.shade.domain.interactor.fakeShadeModeInteractor
import com.android.systemui.shade.domain.interactor.shadeInteractor
import com.android.systemui.shade.shadeTestUtil
import com.android.systemui.shade.shared.model.ShadeMode
import com.android.systemui.statusbar.disableflags.data.repository.fakeDisableFlagsRepository
import com.android.systemui.statusbar.disableflags.shared.model.DisableFlagsModel
import com.android.systemui.statusbar.notification.collection.EntryAdapter
import com.android.systemui.statusbar.notification.row.ExpandableNotificationRow
import com.android.systemui.statusbar.notification.row.createRow
import com.android.systemui.statusbar.notification.stack.NotificationStackScrollLayout
import com.android.systemui.statusbar.notification.stack.NotificationStackScrollLayoutController
import com.android.systemui.statusbar.phone.CentralSurfaces
import com.android.systemui.statusbar.phone.KeyguardBypassController
import com.android.systemui.statusbar.phone.ScrimController
import com.android.systemui.statusbar.policy.ResourcesSplitShadeStateController
import com.android.systemui.statusbar.policy.fakeConfigurationController
import com.android.systemui.testKosmos
import com.android.systemui.util.mockito.any
import com.android.systemui.util.mockito.argumentCaptor
import com.android.systemui.util.mockito.mock
import com.android.systemui.util.mockito.nullable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.ArgumentMatchers.anyFloat
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.ArgumentMatchers.eq
import org.mockito.ArgumentMatchers.isNull
import org.mockito.Mock
import org.mockito.Mockito.clearInvocations
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoMoreInteractions
import org.mockito.Mockito.`when` as whenever
import org.mockito.junit.MockitoJUnit

@SmallTest
@RunWithLooper(setAsMainLooper = true)
@RunWith(AndroidJUnit4::class)
class LockscreenShadeTransitionControllerTest : SysuiTestCase() {
    private val kosmos =
        testKosmos().apply {
            fakeFeatureFlagsClassic.apply { set(Flags.FULL_SCREEN_USER_SWITCHER, false) }
        }
    private lateinit var transitionController: LockscreenShadeTransitionController
    private val configurationController = kosmos.fakeConfigurationController
    private val disableFlagsRepository = kosmos.fakeDisableFlagsRepository
    private val fakeShadeModeInteractor = kosmos.fakeShadeModeInteractor
    private val testScope = kosmos.testScope

    lateinit var row: ExpandableNotificationRow

    @Mock lateinit var centralSurfaces: CentralSurfaces
    @Mock lateinit var depthController: NotificationShadeDepthController
    @Mock lateinit var expandHelperCallback: ExpandHelper.Callback
    @Mock lateinit var keyguardBypassController: KeyguardBypassController
    @Mock lateinit var lockScreenUserManager: NotificationLockscreenUserManager
    @Mock lateinit var mediaHierarchyManager: MediaHierarchyManager
    @Mock lateinit var keyguardMediaController: KeyguardMediaController
    @Mock lateinit var nsslController: NotificationStackScrollLayoutController
    @Mock lateinit var qS: QS
    @Mock lateinit var qsTransitionController: LockscreenShadeQsTransitionController
    @Mock lateinit var scrimController: ScrimController
    @Mock lateinit var shadeLockscreenInteractor: ShadeLockscreenInteractor
    @Mock lateinit var singleShadeOverScroller: SingleShadeLockScreenOverScroller
    @Mock lateinit var splitShadeOverScroller: SplitShadeLockScreenOverScroller
    @Mock lateinit var stackscroller: NotificationStackScrollLayout
    @Mock lateinit var statusbarStateController: SysuiStatusBarStateController
    @Mock lateinit var transitionControllerCallback: LockscreenShadeTransitionController.Callback
    @Mock lateinit var naturalScrollingSettingObserver: NaturalScrollingSettingObserver

    @JvmField @Rule val mockito = MockitoJUnit.rule()

    @Before
    fun setup() {
        row = kosmos.createRow()
        context
            .getOrCreateTestableResources()
            .addOverride(R.bool.config_use_split_notification_shade, false)
        context
            .getOrCreateTestableResources()
            .addOverride(R.dimen.lockscreen_shade_depth_controller_transition_distance, 100)

        whenever(nsslController.view).thenReturn(stackscroller)
        whenever(nsslController.expandHelperCallback).thenReturn(expandHelperCallback)
        whenever(statusbarStateController.state).thenReturn(StatusBarState.KEYGUARD)
        whenever(nsslController.isInLockedDownShade).thenReturn(false)
        whenever(qS.isFullyCollapsed).thenReturn(true)
        whenever(lockScreenUserManager.userAllowsPrivateNotificationsInPublic(anyInt()))
            .thenReturn(true)
        whenever(lockScreenUserManager.shouldShowLockscreenNotifications()).thenReturn(true)
        whenever(lockScreenUserManager.isLockscreenPublicMode(anyInt())).thenReturn(true)
        whenever(keyguardBypassController.bypassEnabled).thenReturn(false)
        whenever(naturalScrollingSettingObserver.isNaturalScrollingEnabled).thenReturn(true)

        transitionController =
            LockscreenShadeTransitionController(
                statusBarStateController = statusbarStateController,
                logger = mock(),
                keyguardBypassController = keyguardBypassController,
                lockScreenUserManager = lockScreenUserManager,
                falsingCollector = FalsingCollectorFake(),
                ambientState = mock(),
                mediaHierarchyManager = mediaHierarchyManager,
                keyguardMediaController = keyguardMediaController,
                scrimTransitionController =
                    LockscreenShadeScrimTransitionController(
                        scrimController = { scrimController },
                        context = context,
                        configurationController = configurationController,
                        dumpManager = mock(),
                        splitShadeStateController = ResourcesSplitShadeStateController(),
                        shadeModeInteractor = fakeShadeModeInteractor,
                        backgroundScope = testScope.backgroundScope,
                    ),
                keyguardTransitionControllerFactory = { notificationPanelController ->
                    LockscreenShadeKeyguardTransitionController(
                        mediaHierarchyManager = mediaHierarchyManager,
                        shadeLockscreenInteractor = notificationPanelController,
                        context = context,
                        configurationController = configurationController,
                        dumpManager = mock(),
                        splitShadeStateController = ResourcesSplitShadeStateController(),
                        shadeModeInteractor = fakeShadeModeInteractor,
                        backgroundScope = testScope.backgroundScope,
                    )
                },
                depthController = depthController,
                context = context,
                splitShadeOverScrollerFactory = { _, _ -> splitShadeOverScroller },
                singleShadeOverScrollerFactory = { singleShadeOverScroller },
                activityStarter = mock(),
                wakefulnessLifecycle = mock(),
                configurationController = configurationController,
                falsingManager = FalsingManagerFake(),
                dumpManager = mock(),
                qsTransitionControllerFactory = { qsTransitionController },
                shadeRepository = kosmos.shadeRepository,
                shadeInteractor = kosmos.shadeInteractor,
                splitShadeStateController = ResourcesSplitShadeStateController(),
                shadeModeInteractor = fakeShadeModeInteractor,
                shadeLockscreenInteractorLazy = { shadeLockscreenInteractor },
                naturalScrollingSettingObserver = naturalScrollingSettingObserver,
                deviceEntryInteractor = kosmos.deviceEntryInteractor,
            )

        transitionController.addCallback(transitionControllerCallback)
        transitionController.centralSurfaces = centralSurfaces
        transitionController.qS = qS
        transitionController.setStackScroller(nsslController)
        clearInvocations(centralSurfaces)

        testScope.runCurrent()
    }

    @After
    fun tearDown() {
        transitionController.dragDownAnimator?.cancel()
    }

    @Test
    @DisableSceneContainer
    fun testCantDragDownWhenQSExpanded() =
        testScope.runTest {
            assertTrue("Can't drag down on keyguard", transitionController.canDragDown())
            whenever(qS.isFullyCollapsed).thenReturn(false)
            assertFalse("Can drag down when QS is expanded", transitionController.canDragDown())
        }

    @Test
    @EnableSceneContainer
    fun testCantDragDownOnLockscreen_inFlexiglass() =
        testScope.runTest {
            assertFalse("Can drag down on keyguard", transitionController.canDragDown())
        }

    @Test
    @DisableSceneContainer
    fun testCanDragDownInLockedDownShade() =
        testScope.runTest {
            whenever(statusbarStateController.state).thenReturn(StatusBarState.SHADE_LOCKED)
            assertFalse("Can drag down in shade locked", transitionController.canDragDown())
            whenever(nsslController.isInLockedDownShade).thenReturn(true)
            assertTrue("Can't drag down in locked down shade", transitionController.canDragDown())
        }

    @Test
    @EnableSceneContainer
    fun testCanDragDownOnLockscreen_inFlexiglass_ifLockShadeSensitive() =
        testScope.runTest {
            val childView: ExpandableNotificationRow = mock()
            val mockEntryAdapter: EntryAdapter = mock()
            whenever(childView.getEntryAdapter()).thenReturn(mockEntryAdapter)
            whenever(mockEntryAdapter.isSensitive()).thenReturn(MutableStateFlow(true))

            kosmos.fakeKeyguardRepository.setKeyguardEnabledPerKeyguardService(true)
            kosmos.fakeAuthenticationRepository.setAuthenticationMethod(
                AuthenticationMethodModel.Pin
            )
            kosmos.deviceEntryInteractor.tryLockNow("test")
            kosmos.shadeTestUtil.setShadeExpansion(1f)

            assertTrue("Can't drag down on keyguard", transitionController.canDragDown(childView))
        }

    @Test
    @EnableSceneContainer
    fun testCanNotDragDownOnLockscreen_inFlexiglass_ifLockShadeSensitiveFalse() =
        testScope.runTest {
            val childView: ExpandableNotificationRow = mock()
            val mockEntryAdapter: EntryAdapter = mock()
            whenever(childView.getEntryAdapter()).thenReturn(mockEntryAdapter)
            whenever(mockEntryAdapter.isSensitive()).thenReturn(MutableStateFlow(true))

            kosmos.fakeKeyguardRepository.setKeyguardEnabledPerKeyguardService(true)
            kosmos.fakeAuthenticationRepository.setAuthenticationMethod(
                AuthenticationMethodModel.Pin
            )
            kosmos.deviceEntryInteractor.tryLockNow("test")
            kosmos.shadeTestUtil.setShadeExpansion(0f)

            assertFalse("Can drag down on keyguard", transitionController.canDragDown(childView))
        }

    @Test
    @EnableSceneContainer
    fun testCanNotDragDownOnLockscreen_inFlexiglass_ifNotSensitive() =
        testScope.runTest {
            val childView: ExpandableNotificationRow = mock()
            val mockEntryAdapter: EntryAdapter = mock()
            whenever(childView.getEntryAdapter()).thenReturn(mockEntryAdapter)
            whenever(mockEntryAdapter.isSensitive()).thenReturn(MutableStateFlow(false))

            kosmos.fakeKeyguardRepository.setKeyguardEnabledPerKeyguardService(true)
            kosmos.fakeAuthenticationRepository.setAuthenticationMethod(
                AuthenticationMethodModel.Pin
            )
            kosmos.deviceEntryInteractor.tryLockNow("test")
            kosmos.shadeTestUtil.setShadeExpansion(1f)

            assertFalse("Can drag down on keyguard", transitionController.canDragDown(childView))
        }

    @Test
    @EnableSceneContainer
    fun testCanDragDownOnLockscreen_inFlexiglass_initialShadeExpanded() =
        testScope.runTest {
            val childView: ExpandableNotificationRow = mock()
            val expandCallback: ExpandHelper.Callback = mock()
            transitionController.touchHelper.expandCallback = expandCallback
            whenever(expandCallback.getChildAtRawPosition(any(), any())).thenReturn(childView)

            // Set shade expanded and screen locked
            kosmos.fakeKeyguardRepository.setKeyguardEnabledPerKeyguardService(true)
            kosmos.fakeAuthenticationRepository.setAuthenticationMethod(
                AuthenticationMethodModel.Pin
            )
            kosmos.deviceEntryInteractor.tryLockNow("test")
            kosmos.shadeTestUtil.setShadeExpansion(1f)

            val startY = 10f
            val endY = 100f
            val eventDown: MotionEvent =
                MotionEvent.obtain(
                    /* downTime= */ 0,
                    /* eventTime= */ 0,
                    MotionEvent.ACTION_DOWN,
                    0f,
                    startY,
                    /* metaState= */ 0,
                )
            transitionController.touchHelper.onInterceptTouchEvent(eventDown)

            val eventMove: MotionEvent =
                MotionEvent.obtain(
                    /* downTime= */ 0,
                    /* eventTime= */ 0,
                    MotionEvent.ACTION_MOVE,
                    0f,
                    endY,
                    /* metaState= */ 0,
                )
            transitionController.touchHelper.onInterceptTouchEvent(eventMove)

            // Check that initialShadeLockdown is true
            assertTrue(
                "Not initially in shade lockdown",
                transitionController.touchHelper.initialShadeLockdown,
            )
        }

    @Test
    @EnableSceneContainer
    fun testCanNotDragDownOnLockscreen_inFlexiglass_initialShadeNotExpanded() =
        testScope.runTest {
            val childView: ExpandableNotificationRow = mock()
            val expandCallback: ExpandHelper.Callback = mock()
            transitionController.touchHelper.expandCallback = expandCallback
            whenever(expandCallback.getChildAtRawPosition(any(), any())).thenReturn(childView)

            // Set shade not expanded and screen locked
            kosmos.fakeKeyguardRepository.setKeyguardEnabledPerKeyguardService(true)
            kosmos.fakeAuthenticationRepository.setAuthenticationMethod(
                AuthenticationMethodModel.Pin
            )
            kosmos.deviceEntryInteractor.tryLockNow("test")
            kosmos.shadeTestUtil.setShadeExpansion(0f)

            val startY = 10f
            val endY = 100f
            val eventDown: MotionEvent =
                MotionEvent.obtain(
                    /* downTime= */ 0,
                    /* eventTime= */ 0,
                    MotionEvent.ACTION_DOWN,
                    0f,
                    startY,
                    /* metaState= */ 0,
                )
            transitionController.touchHelper.onInterceptTouchEvent(eventDown)

            val eventMove: MotionEvent =
                MotionEvent.obtain(
                    /* downTime= */ 0,
                    /* eventTime= */ 0,
                    MotionEvent.ACTION_MOVE,
                    0f,
                    endY,
                    /* metaState= */ 0,
                )
            transitionController.touchHelper.onInterceptTouchEvent(eventMove)
            // Check that initialShadeLockdown is false
            assertFalse(
                "Initially in shade lockdown",
                transitionController.touchHelper.initialShadeLockdown,
            )
        }

    @Test
    @EnableSceneContainer
    fun testCanDragUpOnLockscreen_inFlexiglass() =
        testScope.runTest {
            val childView: ExpandableNotificationRow = mock()
            val expandCallback: ExpandHelper.Callback = mock()
            transitionController.touchHelper.expandCallback = expandCallback
            whenever(expandCallback.getChildAtRawPosition(any(), any())).thenReturn(childView)

            kosmos.fakeKeyguardRepository.setKeyguardEnabledPerKeyguardService(true)
            kosmos.fakeAuthenticationRepository.setAuthenticationMethod(
                AuthenticationMethodModel.Pin
            )
            kosmos.deviceEntryInteractor.tryLockNow("test")
            kosmos.shadeTestUtil.setShadeExpansion(0f)

            val startY = 100f
            val endY = 10f

            val eventDown: MotionEvent =
                MotionEvent.obtain(
                    /* downTime= */ 0,
                    /* eventTime= */ 0,
                    MotionEvent.ACTION_DOWN,
                    0f,
                    startY,
                    /* metaState= */ 0,
                )

            transitionController.touchHelper.onInterceptTouchEvent(eventDown)

            val eventMove: MotionEvent =
                MotionEvent.obtain(
                    /* downTime= */ 0,
                    /* eventTime= */ 0,
                    MotionEvent.ACTION_MOVE,
                    0f,
                    endY,
                    /* metaState= */ 0,
                )
            transitionController.touchHelper.onInterceptTouchEvent(eventMove)

            assertTrue("Can't drag up on keyguard", transitionController.touchHelper.isDraggingUp)
        }

    @Test
    @EnableSceneContainer
    fun testCanNotDragUpOnLockscreen_inFlexiglass_shadeExpanded() =
        testScope.runTest {
            val childView: ExpandableNotificationRow = mock()
            val expandCallback: ExpandHelper.Callback = mock()
            transitionController.touchHelper.expandCallback = expandCallback
            whenever(expandCallback.getChildAtRawPosition(any(), any())).thenReturn(childView)

            kosmos.fakeKeyguardRepository.setKeyguardEnabledPerKeyguardService(true)
            kosmos.fakeAuthenticationRepository.setAuthenticationMethod(
                AuthenticationMethodModel.Pin
            )
            kosmos.deviceEntryInteractor.tryLockNow("test")
            kosmos.shadeTestUtil.setShadeExpansion(1f)

            val startY = 100f
            val endY = 10f

            val eventDown: MotionEvent =
                MotionEvent.obtain(
                    /* downTime= */ 0,
                    /* eventTime= */ 0,
                    MotionEvent.ACTION_DOWN,
                    0f,
                    startY,
                    /* metaState= */ 0,
                )

            transitionController.touchHelper.onInterceptTouchEvent(eventDown)

            val eventMove: MotionEvent =
                MotionEvent.obtain(
                    /* downTime= */ 0,
                    /* eventTime= */ 0,
                    MotionEvent.ACTION_MOVE,
                    0f,
                    endY,
                    /* metaState= */ 0,
                )
            transitionController.touchHelper.onInterceptTouchEvent(eventMove)

            assertFalse("Can drag up on keyguard", transitionController.touchHelper.isDraggingUp)
        }

    @Test
    fun testGoingToLockedShade() =
        testScope.runTest {
            transitionController.goToLockedShade(null)
            verify(statusbarStateController).setState(StatusBarState.SHADE_LOCKED)
            verify(qS).setListening(true)
        }

    @Test
    fun testWakingToShadeLockedWhenDozing() =
        testScope.runTest {
            whenever(statusbarStateController.isDozing).thenReturn(true)
            transitionController.goToLockedShade(null)
            verify(statusbarStateController).setState(StatusBarState.SHADE_LOCKED)
            assertTrue("Not waking to shade locked", transitionController.isWakingToShadeLocked)
        }

    @Test
    fun testNotWakingToShadeLockedWhenNotDozing() =
        testScope.runTest {
            whenever(statusbarStateController.isDozing).thenReturn(false)
            transitionController.goToLockedShade(null)
            verify(statusbarStateController).setState(StatusBarState.SHADE_LOCKED)
            assertFalse(
                "Waking to shade locked when not dozing",
                transitionController.isWakingToShadeLocked,
            )
        }

    @Test
    fun testGoToLockedShadeOnlyOnKeyguard() =
        testScope.runTest {
            whenever(statusbarStateController.state).thenReturn(StatusBarState.SHADE_LOCKED)
            transitionController.goToLockedShade(null)
            whenever(statusbarStateController.state).thenReturn(StatusBarState.SHADE)
            transitionController.goToLockedShade(null)
            verify(statusbarStateController, never()).setState(anyInt())
        }

    @Test
    fun testDontGoWhenShadeDisabled() =
        testScope.runTest {
            disableFlagsRepository.disableFlags.value =
                DisableFlagsModel(disable2 = DISABLE2_NOTIFICATION_SHADE)
            testScope.runCurrent()
            transitionController.goToLockedShade(null)
            verify(statusbarStateController, never()).setState(anyInt())
        }

    @Test
    fun testUserExpandsViewOnGoingToFullShade() =
        testScope.runTest {
            assertFalse("Row shouldn't be user expanded yet", row.isUserExpanded)
            transitionController.goToLockedShade(row)
            assertTrue("Row wasn't user expanded on drag down", row.isUserExpanded)
        }

    @Test
    fun testTriggeringBouncerNoNotificationsOnLockscreen() =
        testScope.runTest {
            whenever(lockScreenUserManager.shouldShowLockscreenNotifications()).thenReturn(false)
            transitionController.goToLockedShade(null)
            verify(statusbarStateController, never()).setState(anyInt())
            verify(statusbarStateController).setLeaveOpenOnKeyguardHide(true)
            verify(centralSurfaces).showBouncerWithDimissAndCancelIfKeyguard(nullable(), nullable())
        }

    @Test
    fun testGoToLockedShadeCreatesQSAnimation() =
        testScope.runTest {
            transitionController.goToLockedShade(null)
            verify(statusbarStateController).setState(StatusBarState.SHADE_LOCKED)
            verify(shadeLockscreenInteractor).transitionToExpandedShade(anyLong())
            assertNotNull(transitionController.dragDownAnimator)
        }

    @Test
    fun testGoToLockedShadeDoesntCreateQSAnimation() =
        testScope.runTest {
            transitionController.goToLockedShade(null, needsQSAnimation = false)
            verify(statusbarStateController).setState(StatusBarState.SHADE_LOCKED)
            verify(shadeLockscreenInteractor).transitionToExpandedShade(anyLong())
            assertNull(transitionController.dragDownAnimator)
        }

    @Test
    fun testGoToLockedShadeAlwaysCreatesQSAnimationInSplitShade() =
        testScope.runTest {
            enableSplitShade()
            transitionController.goToLockedShade(null, needsQSAnimation = true)
            verify(shadeLockscreenInteractor).transitionToExpandedShade(anyLong())
            assertNotNull(transitionController.dragDownAnimator)
        }

    @Test
    fun testGoToLockedShadeCancelDoesntLeaveShadeOpenOnKeyguardHide() =
        testScope.runTest {
            whenever(lockScreenUserManager.shouldShowLockscreenNotifications()).thenReturn(false)
            whenever(lockScreenUserManager.isLockscreenPublicMode(any())).thenReturn(true)
            transitionController.goToLockedShade(null)
            val captor = argumentCaptor<Runnable>()
            verify(centralSurfaces)
                .showBouncerWithDimissAndCancelIfKeyguard(isNull(), captor.capture())
            captor.value.run()
            verify(statusbarStateController).setLeaveOpenOnKeyguardHide(false)
        }

    @Test
    @DisableSceneContainer
    fun testDragDownAmountDoesntCallOutInLockedDownShade() =
        testScope.runTest {
            whenever(nsslController.isInLockedDownShade).thenReturn(true)
            transitionController.dragDownAmount = 10f
            verify(nsslController, never()).setTransitionToFullShadeAmount(anyFloat())
            verify(mediaHierarchyManager, never()).setTransitionToFullShadeAmount(anyFloat())
            verify(scrimController, never())
                .setTransitionToFullShadeProgress(anyFloat(), anyFloat())
            verify(transitionControllerCallback, never())
                .setTransitionToFullShadeAmount(anyFloat(), anyBoolean(), anyLong())
            verify(qsTransitionController, never()).dragDownAmount = anyFloat()
        }

    @Test
    @DisableSceneContainer
    fun testDragDownAmountCallsOut() =
        testScope.runTest {
            transitionController.dragDownAmount = 10f
            verify(nsslController).setTransitionToFullShadeAmount(anyFloat())
            verify(mediaHierarchyManager).setTransitionToFullShadeAmount(anyFloat())
            verify(scrimController).setTransitionToFullShadeProgress(anyFloat(), anyFloat())
            verify(transitionControllerCallback)
                .setTransitionToFullShadeAmount(anyFloat(), anyBoolean(), anyLong())
            verify(qsTransitionController).dragDownAmount = 10f
            verify(depthController).transitionToFullShadeProgress = anyFloat()
        }

    @Test
    @DisableSceneContainer
    fun testDragDownAmount_depthDistanceIsZero_setsProgressToZero() =
        testScope.runTest {
            context
                .getOrCreateTestableResources()
                .addOverride(R.dimen.lockscreen_shade_depth_controller_transition_distance, 0)
            configurationController.notifyConfigurationChanged()

            transitionController.dragDownAmount = 10f

            verify(depthController).transitionToFullShadeProgress = 0f
        }

    @Test
    @DisableSceneContainer
    fun testDragDownAmount_depthDistanceNonZero_setsProgressBasedOnDistance() =
        testScope.runTest {
            context
                .getOrCreateTestableResources()
                .addOverride(R.dimen.lockscreen_shade_depth_controller_transition_distance, 100)
            configurationController.notifyConfigurationChanged()

            transitionController.dragDownAmount = 10f

            verify(depthController).transitionToFullShadeProgress = 0.1f
        }

    @Test
    @DisableSceneContainer
    fun setDragDownAmount_setsValueOnMediaHierarchyManager() =
        testScope.runTest {
            transitionController.dragDownAmount = 10f

            verify(mediaHierarchyManager).setTransitionToFullShadeAmount(10f)
        }

    @Test
    @DisableSceneContainer
    fun setDragAmount_setsScrimProgressBasedOnScrimDistance() =
        testScope.runTest {
            val distance = 10
            context.orCreateTestableResources.addOverride(
                R.dimen.lockscreen_shade_scrim_transition_distance,
                distance,
            )
            configurationController.notifyConfigurationChanged()

            transitionController.dragDownAmount = 5f

            verify(scrimController)
                .transitionToFullShadeProgress(
                    progress = eq(0.5f),
                    lockScreenNotificationsProgress = anyFloat(),
                )
        }

    @Test
    @DisableSceneContainer
    fun setDragAmount_setsNotificationsScrimProgressBasedOnNotificationsScrimDistanceAndDelay() =
        testScope.runTest {
            val distance = 100
            val delay = 10
            context.orCreateTestableResources.addOverride(
                R.dimen.lockscreen_shade_notifications_scrim_transition_distance,
                distance,
            )
            context.orCreateTestableResources.addOverride(
                R.dimen.lockscreen_shade_notifications_scrim_transition_delay,
                delay,
            )
            configurationController.notifyConfigurationChanged()

            transitionController.dragDownAmount = 20f

            verify(scrimController)
                .transitionToFullShadeProgress(
                    progress = anyFloat(),
                    lockScreenNotificationsProgress = eq(0.1f),
                )
        }

    @Test
    @DisableSceneContainer
    fun setDragAmount_dragAmountLessThanNotifDelayDistance_setsNotificationsScrimProgressToZero() =
        testScope.runTest {
            val distance = 100
            val delay = 50
            context.orCreateTestableResources.addOverride(
                R.dimen.lockscreen_shade_notifications_scrim_transition_distance,
                distance,
            )
            context.orCreateTestableResources.addOverride(
                R.dimen.lockscreen_shade_notifications_scrim_transition_delay,
                delay,
            )
            configurationController.notifyConfigurationChanged()

            transitionController.dragDownAmount = 20f

            verify(scrimController)
                .transitionToFullShadeProgress(
                    progress = anyFloat(),
                    lockScreenNotificationsProgress = eq(0f),
                )
        }

    @Test
    @DisableSceneContainer
    fun setDragAmount_dragAmountMoreThanTotalDistance_setsNotificationsScrimProgressToOne() =
        testScope.runTest {
            val distance = 100
            val delay = 50
            context.orCreateTestableResources.addOverride(
                R.dimen.lockscreen_shade_notifications_scrim_transition_distance,
                distance,
            )
            context.orCreateTestableResources.addOverride(
                R.dimen.lockscreen_shade_notifications_scrim_transition_delay,
                delay,
            )
            configurationController.notifyConfigurationChanged()

            transitionController.dragDownAmount = 999999f

            verify(scrimController)
                .transitionToFullShadeProgress(
                    progress = anyFloat(),
                    lockScreenNotificationsProgress = eq(1f),
                )
        }

    @Test
    @DisableSceneContainer
    fun setDragDownAmount_inSplitShade_setsValueOnMediaHierarchyManager() =
        testScope.runTest {
            enableSplitShade()

            transitionController.dragDownAmount = 10f

            verify(mediaHierarchyManager).setTransitionToFullShadeAmount(10f)
        }

    @Test
    @DisableSceneContainer
    fun setDragAmount_notInSplitShade_forwardsToSingleShadeOverScroller() =
        testScope.runTest {
            disableSplitShade()

            transitionController.dragDownAmount = 10f

            verify(singleShadeOverScroller).expansionDragDownAmount = 10f
            verifyNoMoreInteractions(splitShadeOverScroller)
        }

    @Test
    @DisableSceneContainer
    fun setDragAmount_inSplitShade_forwardsToSplitShadeOverScroller() =
        testScope.runTest {
            enableSplitShade()

            transitionController.dragDownAmount = 10f

            verify(splitShadeOverScroller).expansionDragDownAmount = 10f
            verifyNoMoreInteractions(singleShadeOverScroller)
        }

    @Test
    @DisableSceneContainer
    fun setDragDownAmount_inSplitShade_setsKeyguardStatusBarAlphaBasedOnDistance() =
        testScope.runTest {
            val alphaDistance =
                context.resources.getDimensionPixelSize(
                    R.dimen.lockscreen_shade_npvc_keyguard_content_alpha_transition_distance
                )
            val dragDownAmount = 10f
            enableSplitShade()

            transitionController.dragDownAmount = dragDownAmount

            val expectedAlpha = 1 - dragDownAmount / alphaDistance
            verify(shadeLockscreenInteractor).setKeyguardStatusBarAlpha(expectedAlpha)
        }

    @Test
    @DisableSceneContainer
    fun setDragDownAmount_notInSplitShade_setsKeyguardStatusBarAlphaToMinusOne() =
        testScope.runTest {
            disableSplitShade()

            transitionController.dragDownAmount = 10f

            verify(shadeLockscreenInteractor).setKeyguardStatusBarAlpha(-1f)
        }

    @Test
    @EnableSceneContainer
    fun nullQs_canDragDownFromAdapter() =
        testScope.runTest {
            transitionController.qS = null

            assertFalse("Can drag down on keyguard", transitionController.canDragDown())
        }

    private fun enableSplitShade() {
        setSplitShadeEnabled(true)
    }

    private fun disableSplitShade() {
        setSplitShadeEnabled(false)
    }

    private fun setSplitShadeEnabled(enabled: Boolean) {
        if (enabled) fakeShadeModeInteractor.shadeMode = (ShadeMode.Split)
        overrideResource(R.bool.config_use_split_notification_shade, enabled)
        configurationController.notifyConfigurationChanged()
    }

    /**
     * Wrapper around [ScrimController.transitionToFullShadeProgress] that has named parameters for
     * clarify and easier refactoring of parameter names.
     */
    private fun ScrimController.transitionToFullShadeProgress(
        progress: Float,
        lockScreenNotificationsProgress: Float,
    ) {
        setTransitionToFullShadeProgress(progress, lockScreenNotificationsProgress)
    }
}
