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

package com.android.systemui.statusbar.phone;

import static android.service.notification.NotificationListenerService.REASON_CLICK;
import static com.android.systemui.log.LogBufferHelperKt.logcatLogBuffer;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.AdditionalAnswers.answerVoid;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import android.app.ActivityManager;
import android.app.KeyguardManager;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ResolveInfo;
import android.os.Handler;
import android.os.RemoteException;
import android.os.UserHandle;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.FlagsParameterization;
import android.service.dreams.IDreamManager;
import android.service.notification.StatusBarNotification;
import android.testing.TestableLooper;

import androidx.test.filters.SmallTest;

import com.android.internal.jank.InteractionJankMonitor;
import com.android.internal.logging.MetricsLogger;
import com.android.internal.statusbar.NotificationVisibility;
import com.android.internal.util.FrameworkStatsLog;
import com.android.internal.widget.LockPatternUtils;
import com.android.systemui.ActivityIntentHelper;
import com.android.systemui.Flags;
import com.android.systemui.SysuiTestCase;
import com.android.systemui.animation.ActivityTransitionAnimator;
import com.android.systemui.assist.AssistManager;
import com.android.systemui.classifier.FalsingCollectorFake;
import com.android.systemui.flags.SceneContainerFlagParameterizationKt;
import com.android.systemui.kosmos.KosmosJavaAdapter;
import com.android.systemui.log.FrameworkStatsLogWrapper;
import com.android.systemui.plugins.ActivityStarter;
import com.android.systemui.plugins.ActivityStarter.OnDismissAction;
import com.android.systemui.plugins.statusbar.StatusBarStateController;
import com.android.systemui.power.data.repository.FakePowerRepository;
import com.android.systemui.power.domain.interactor.PowerInteractor;
import com.android.systemui.power.domain.interactor.PowerInteractorFactory;
import com.android.systemui.scene.shared.flag.SceneContainerFlag;
import com.android.systemui.settings.UserTracker;
import com.android.systemui.shade.ShadeControllerImpl;
import com.android.systemui.shade.ShadeWindowLogger;
import com.android.systemui.shade.data.repository.FakeShadeRepository;
import com.android.systemui.shade.data.repository.ShadeAnimationRepository;
import com.android.systemui.shade.domain.interactor.FakeShadeDialogContextInteractor;
import com.android.systemui.shade.domain.interactor.PanelExpansionInteractor;
import com.android.systemui.shade.domain.interactor.ShadeAnimationInteractorLegacyImpl;
import com.android.systemui.statusbar.CommandQueue;
import com.android.systemui.statusbar.NotificationClickNotifier;
import com.android.systemui.statusbar.NotificationLockscreenUserManager;
import com.android.systemui.statusbar.NotificationPresenter;
import com.android.systemui.statusbar.NotificationRemoteInputManager;
import com.android.systemui.statusbar.NotificationShadeWindowController;
import com.android.systemui.statusbar.StatusBarState;
import com.android.systemui.statusbar.notification.NotificationLaunchAnimatorControllerProvider;
import com.android.systemui.statusbar.notification.collection.NotificationEntry;
import com.android.systemui.statusbar.notification.collection.NotificationEntryBuilder;
import com.android.systemui.statusbar.notification.collection.provider.LaunchFullScreenIntentProvider;
import com.android.systemui.statusbar.notification.collection.render.NotificationVisibilityProvider;
import com.android.systemui.statusbar.notification.data.repository.NotificationLaunchAnimationRepository;
import com.android.systemui.statusbar.notification.domain.interactor.NotificationLaunchAnimationInteractor;
import com.android.systemui.statusbar.notification.headsup.HeadsUpManager;
import com.android.systemui.statusbar.notification.row.ExpandableNotificationRow;
import com.android.systemui.statusbar.notification.row.OnUserInteractionCallback;
import com.android.systemui.statusbar.notification.stack.NotificationListContainer;
import com.android.systemui.statusbar.policy.KeyguardStateController;
import com.android.systemui.util.concurrency.FakeExecutor;
import com.android.systemui.util.time.FakeSystemClock;
import com.android.systemui.wmshell.BubblesManager;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.MockitoAnnotations;
import org.mockito.stubbing.Answer;

import platform.test.runner.parameterized.ParameterizedAndroidJunit4;
import platform.test.runner.parameterized.Parameters;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import com.android.systemui.activity.data.repository.ActivityIntentRepository;
import com.android.systemui.activity.data.repository.WouldPendingIntentShowOverLockscreenCallback;

@SmallTest
@RunWith(ParameterizedAndroidJunit4.class)
@TestableLooper.RunWithLooper(setAsMainLooper = true)
public class StatusBarNotificationActivityStarterTest extends SysuiTestCase {
    @Parameters(name = "{0}")
    public static List<FlagsParameterization> getParams() {
        return SceneContainerFlagParameterizationKt.parameterizeSceneContainerFlag();
    }

    public StatusBarNotificationActivityStarterTest(FlagsParameterization flags) {
        super();
        mSetFlagsRule.setFlagsParameterization(flags);
    }

    private final KosmosJavaAdapter mKosmos = new KosmosJavaAdapter(this);
    @Mock
    private AssistManager mAssistManager;
    @Mock
    private ActivityStarter mActivityStarter;
    @Mock
    private CommandQueue mCommandQueue;
    @Mock
    private NotificationClickNotifier mClickNotifier;
    @Mock
    private StatusBarStateController mStatusBarStateController;
    @Mock private ScreenOffAnimationController mScreenOffAnimationController;
    @Mock
    private StatusBarKeyguardViewManager mStatusBarKeyguardViewManager;
    @Mock
    private NotificationRemoteInputManager mRemoteInputManager;
    @Mock
    private KeyguardStateController mKeyguardStateController;
    @Mock
    private Handler mHandler;
    @Mock
    private BubblesManager mBubblesManager;
    @Mock
    private ShadeControllerImpl mShadeController;
    @Mock
    private NotificationVisibilityProvider mVisibilityProvider;
    @Mock
    private ActivityIntentHelper mActivityIntentHelper;
    @Mock
    private PendingIntent mContentIntent;
    @Mock
    private OnUserInteractionCallback mOnUserInteractionCallback;
    @Mock
    private Runnable mFutureDismissalRunnable;
    @Mock
    private ActivityTransitionAnimator mActivityTransitionAnimator;
    @Mock
    private InteractionJankMonitor mJankMonitor;
    private FakePowerRepository mPowerRepository;
    @Mock
    private UserTracker mUserTracker;
    @Mock
    private HeadsUpManager mHeadsUpManager;
    @Mock
    private FrameworkStatsLogWrapper mFrameworkStatsLogWrapper;

    private final FakeExecutor mMainExecutor = new FakeExecutor(new FakeSystemClock());
    private final FakeExecutor mUiBgExecutor = new FakeExecutor(new FakeSystemClock());
    private NotificationEntry mNotificationEntry;
    private ExpandableNotificationRow mNotificationRow;
    private NotificationEntry mBubbleNotificationEntry;
    private ExpandableNotificationRow mBubbleNotificationRow;
    private FakeShadeDialogContextInteractor mContextInteractor;
    private StatusBarNotificationActivityStarter mUnderTest;

    private final Answer<Void> mCallOnDismiss = answerVoid(
            (OnDismissAction dismissAction, Runnable cancel,
                    Boolean afterKeyguardGone) -> dismissAction.onDismiss());

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);
        when(mContentIntent.isActivity()).thenReturn(true);
        when(mContentIntent.getCreatorUserHandle()).thenReturn(UserHandle.of(1));

        mContextInteractor = new FakeShadeDialogContextInteractor(mContext);

        // Create standard notification with contentIntent
        mNotificationEntry = mKosmos.buildNotificationEntry(NotificationEntryBuilder::done);
        mNotificationRow = mKosmos.createRow(mNotificationEntry);
        StatusBarNotification sbn = mNotificationEntry.getSbn();
        sbn.getNotification().contentIntent = mContentIntent;
        sbn.getNotification().flags |= Notification.FLAG_AUTO_CANCEL;

        // Create bubble notification row with contentIntent
        mBubbleNotificationEntry = mKosmos.createBubbledEntry(NotificationEntryBuilder::done);
        mBubbleNotificationRow = mKosmos.createRow(mBubbleNotificationEntry);
        StatusBarNotification bubbleSbn = mBubbleNotificationEntry.getSbn();
        bubbleSbn.getNotification().contentIntent = mContentIntent;
        bubbleSbn.getNotification().flags |= Notification.FLAG_AUTO_CANCEL;

        when(mStatusBarStateController.getState()).thenReturn(StatusBarState.SHADE);
        when(mOnUserInteractionCallback.registerFutureDismissal(eq(mNotificationEntry),
                anyInt())).thenReturn(mFutureDismissalRunnable);
        when(mVisibilityProvider.obtain(anyString(), anyBoolean()))
                .thenAnswer(invocation -> NotificationVisibility.obtain(
                        invocation.getArgument(0), 0, 1, false));
        when(mVisibilityProvider.obtain(any(NotificationEntry.class), anyBoolean()))
                .thenAnswer(invocation -> NotificationVisibility.obtain(
                        invocation.<NotificationEntry>getArgument(0).getKey(), 0, 1, false));
        when(mUserTracker.getUserHandle()).thenReturn(
                UserHandle.of(ActivityManager.getCurrentUser()));

        mPowerRepository = new FakePowerRepository();
        PowerInteractor mPowerInteractor = PowerInteractorFactory.create(
                mKosmos.getTestScope(),
                mPowerRepository,
                new FalsingCollectorFake(),
                mScreenOffAnimationController,
                mStatusBarStateController).getPowerInteractor();

        NotificationLaunchAnimatorControllerProvider notificationAnimationProvider =
                new NotificationLaunchAnimatorControllerProvider(
                        new NotificationLaunchAnimationInteractor(
                                new NotificationLaunchAnimationRepository()),
                        mock(NotificationListContainer.class),
                        mHeadsUpManager,
                        mJankMonitor);
        mUnderTest =
                new StatusBarNotificationActivityStarter(
                        getContext(),
                        mContextInteractor,
                        mHandler,
                        mMainExecutor,
                        mUiBgExecutor,
                        mKosmos.getTestScope(),
                        mVisibilityProvider,
                        mHeadsUpManager,
                        mActivityStarter,
                        mCommandQueue,
                        mClickNotifier,
                        mStatusBarKeyguardViewManager,
                        mock(KeyguardManager.class),
                        mock(IDreamManager.class),
                        Optional.of(mBubblesManager),
                        () -> mAssistManager,
                        mRemoteInputManager,
                        mock(NotificationLockscreenUserManager.class),
                        mShadeController,
                        mKeyguardStateController,
                        mock(LockPatternUtils.class),
                        mock(StatusBarRemoteInputCallback.class),
                        mActivityIntentHelper,
                        mKosmos.getActivityIntentRepository(),
                        mock(MetricsLogger.class),
                        new StatusBarNotificationActivityStarterLogger(logcatLogBuffer()),
                        mOnUserInteractionCallback,
                        mock(NotificationPresenter.class),
                        mock(PanelExpansionInteractor.class),
                        mock(NotificationShadeWindowController.class),
                        mActivityTransitionAnimator,
                        new ShadeAnimationInteractorLegacyImpl(
                                new ShadeAnimationRepository(),
                                new FakeShadeRepository(),
                                mock(ShadeWindowLogger.class)
                        ),
                        notificationAnimationProvider,
                        mock(LaunchFullScreenIntentProvider.class),
                        mPowerInteractor,
                        mUserTracker,
                        mFrameworkStatsLogWrapper
                );

        // set up dismissKeyguardThenExecute to synchronously invoke the OnDismissAction arg
        doAnswer(mCallOnDismiss).when(mActivityStarter).dismissKeyguardThenExecute(
                any(OnDismissAction.class), any(), anyBoolean());

        // set up addAfterKeyguardGoneRunnable to synchronously invoke the Runnable arg
        doAnswer(answerVoid(Runnable::run))
                .when(mStatusBarKeyguardViewManager)
                .addAfterKeyguardGoneRunnable(any(Runnable.class));

        // set up addPostCollapseAction to synchronously invoke the Runnable arg
        doAnswer(answerVoid(Runnable::run))
                .when(mShadeController).addPostCollapseAction(any(Runnable.class));

        // set up Handler to synchronously invoke the Runnable arg
        doAnswer(answerVoid(Runnable::run))
                .when(mHandler).post(any(Runnable.class));
    }

    @EnableFlags(Flags.FLAG_ANIMATION_LIBRARY_SHELL_MIGRATION)
    @Test
    public void testOnNotificationClicked_keyGuardShowing()
            throws PendingIntent.CanceledException, RemoteException {
        // To get the order right, collect posted runnables and run them later
        List<Runnable> runnables = new ArrayList<>();
        doAnswer(answerVoid(r -> runnables.add((Runnable) r)))
                .when(mHandler).post(any(Runnable.class));
        // Given
        Notification notification = mNotificationEntry.getSbn().getNotification();
        notification.contentIntent = mContentIntent;
        notification.flags |= Notification.FLAG_AUTO_CANCEL;

        when(mKeyguardStateController.isShowing()).thenReturn(true);
        when(mKeyguardStateController.isOccluded()).thenReturn(true);

        // When
        mUnderTest.onNotificationClicked(mNotificationEntry, mNotificationRow);

        // Flush any IPCs offloaded during the initial call
        if (Flags.asyncNotificationLaunchIpc()) {
            mUiBgExecutor.runAllReady();
        }

        // Run the collected runnables in fifo order, the way post() really does.
        while (!runnables.isEmpty()) runnables.remove(0).run();
        if (SceneContainerFlag.isEnabled()) {
            mMainExecutor.runAllReady();
            // Flush the IPCs that were offloaded DURING the deferred callback
            // This fixes the "zero interactions" failure and ensures they happen BEFORE dismissal.
            if (Flags.asyncNotificationLaunchIpc()) {
                mUiBgExecutor.runAllReady();
            }
            while (!runnables.isEmpty()) runnables.remove(0).run();
        }

        // Then
        verify(mShadeController, atLeastOnce()).collapseShade();

        verify(mActivityTransitionAnimator).startPendingIntentWithAnimation(any(), any(),
                eq(false) /* animate */,
                any(ActivityTransitionAnimator.PendingIntentStarter.class));

        verify(mAssistManager).hideAssist();

        InOrder orderVerifier = Mockito.inOrder(mClickNotifier, mOnUserInteractionCallback,
                mFutureDismissalRunnable);
        // Notification calls dismiss callback to remove notification due to FLAG_AUTO_CANCEL
        orderVerifier.verify(mOnUserInteractionCallback)
                .registerFutureDismissal(eq(mNotificationEntry), eq(REASON_CLICK));
        orderVerifier.verify(mClickNotifier).onNotificationClick(
                eq(mNotificationEntry.getKey()), any(NotificationVisibility.class));
        orderVerifier.verify(mFutureDismissalRunnable).run();
    }

    @DisableFlags(Flags.FLAG_ANIMATION_LIBRARY_SHELL_MIGRATION)
    @Test
    public void testOnNotificationClicked_keyGuardShowingLegacy()
            throws PendingIntent.CanceledException, RemoteException {
        // To get the order right, collect posted runnables and run them later
        List<Runnable> runnables = new ArrayList<>();
        doAnswer(answerVoid(r -> runnables.add((Runnable) r)))
                .when(mHandler).post(any(Runnable.class));
        // Given
        Notification notification = mNotificationEntry.getSbn().getNotification();
        notification.contentIntent = mContentIntent;
        notification.flags |= Notification.FLAG_AUTO_CANCEL;

        when(mKeyguardStateController.isShowing()).thenReturn(true);
        when(mKeyguardStateController.isOccluded()).thenReturn(true);

        // When
        mUnderTest.onNotificationClicked(mNotificationEntry, mNotificationRow);
        // Flush any IPCs offloaded during the initial call
        if (Flags.asyncNotificationLaunchIpc()) {
            mUiBgExecutor.runAllReady();
        }

        // Run the collected runnables in fifo order, the way post() really does.
        while (!runnables.isEmpty()) runnables.remove(0).run();
        if (SceneContainerFlag.isEnabled()) {
            mMainExecutor.runAllReady();
            // Flush the IPCs that were offloaded DURING the deferred callback
            // This fixes the "zero interactions" failure and ensures they happen BEFORE dismissal.
            if (Flags.asyncNotificationLaunchIpc()) {
                mUiBgExecutor.runAllReady();
            }
            while (!runnables.isEmpty()) runnables.remove(0).run();
        }

        // Then
        verify(mShadeController, atLeastOnce()).collapseShade();

        verify(mActivityTransitionAnimator).startPendingIntentWithAnimation(any(),
                eq(false) /* animate */, any(),
                any(ActivityTransitionAnimator.LegacyPendingIntentStarter.class));

        verify(mAssistManager).hideAssist();

        InOrder orderVerifier = Mockito.inOrder(mClickNotifier, mOnUserInteractionCallback,
                mFutureDismissalRunnable);
        // Notification calls dismiss callback to remove notification due to FLAG_AUTO_CANCEL
        orderVerifier.verify(mOnUserInteractionCallback)
                .registerFutureDismissal(eq(mNotificationEntry), eq(REASON_CLICK));
        orderVerifier.verify(mClickNotifier).onNotificationClick(
                eq(mNotificationEntry.getKey()), any(NotificationVisibility.class));
        orderVerifier.verify(mFutureDismissalRunnable).run();
    }

    @Test
    public void testOnNotificationClicked_bubble_noContentIntent_noKeyGuard()
            throws RemoteException {
        StatusBarNotification sbn = mBubbleNotificationEntry.getSbn();

        // Given
        sbn.getNotification().contentIntent = null;

        // When
        mUnderTest.onNotificationClicked(
                mBubbleNotificationEntry, mBubbleNotificationRow);
        if (SceneContainerFlag.isEnabled()) {
            mMainExecutor.runAllReady();
        }

        if (Flags.asyncNotificationLaunchIpc()) {
            mUiBgExecutor.runAllReady();
        }

        // Then
        verify(mBubblesManager).expandStackAndSelectBubble(eq(mBubbleNotificationEntry));

        // This is called regardless, and simply short circuits when there is nothing to do.
        verify(mShadeController, atLeastOnce()).collapseShade();

        verify(mAssistManager).hideAssist();

        verify(mClickNotifier).onNotificationClick(
                eq(mBubbleNotificationEntry.getKey()), any(NotificationVisibility.class));

        // The content intent should NOT be sent on click.
        verifyNoMoreInteractions(mContentIntent);

        // Notification should not be cancelled.
        verify(mOnUserInteractionCallback, never())
                .registerFutureDismissal(eq(mBubbleNotificationEntry), anyInt());
        verify(mFutureDismissalRunnable, never()).run();
    }

    @Test
    public void testOnNotificationClicked_bubble_noContentIntent_keyGuardShowing()
            throws RemoteException {
        StatusBarNotification sbn = mBubbleNotificationEntry.getSbn();

        // Given
        sbn.getNotification().contentIntent = null;
        when(mKeyguardStateController.isShowing()).thenReturn(true);
        when(mKeyguardStateController.isOccluded()).thenReturn(true);

        // When
        mUnderTest.onNotificationClicked(
                mBubbleNotificationEntry, mBubbleNotificationRow);
        if (SceneContainerFlag.isEnabled()) {
            mMainExecutor.runAllReady();
        }

        if (Flags.asyncNotificationLaunchIpc()) {
            mUiBgExecutor.runAllReady();
        }

        // Then
        verify(mBubblesManager).expandStackAndSelectBubble(eq(mBubbleNotificationEntry));

        verify(mShadeController, atLeastOnce()).collapseShade();

        verify(mAssistManager).hideAssist();

        verify(mClickNotifier).onNotificationClick(
                eq(mBubbleNotificationEntry.getKey()), any(NotificationVisibility.class));

        // The content intent should NOT be sent on click.
        verifyNoMoreInteractions(mContentIntent);
    }

    @Test
    public void testOnNotificationClicked_bubble_withContentIntent_keyGuardShowing()
            throws RemoteException {
        StatusBarNotification sbn = mBubbleNotificationEntry.getSbn();

        // Given
        sbn.getNotification().contentIntent = mContentIntent;
        when(mKeyguardStateController.isShowing()).thenReturn(true);
        when(mKeyguardStateController.isOccluded()).thenReturn(true);

        // When
        mUnderTest.onNotificationClicked(
                mBubbleNotificationEntry, mBubbleNotificationRow);
        if (SceneContainerFlag.isEnabled()) {
            mMainExecutor.runAllReady();
        }

        if (Flags.asyncNotificationLaunchIpc()) {
            mUiBgExecutor.runAllReady();
        }

        // Then
        verify(mBubblesManager).expandStackAndSelectBubble(mBubbleNotificationEntry);

        verify(mShadeController, atLeastOnce()).collapseShade();

        verify(mAssistManager).hideAssist();

        verify(mClickNotifier).onNotificationClick(
                eq(mBubbleNotificationEntry.getKey()), any(NotificationVisibility.class));

        // The content intent should NOT be sent on click.
        verify(mContentIntent).isActivity();
        verifyNoMoreInteractions(mContentIntent);
    }

    @Test
    public void testOnNotificationBubbleIconClicked_unbubble_keyGuardShowing()
            throws RemoteException {
        StatusBarNotification sbn = mBubbleNotificationEntry.getSbn();

        // Given
        sbn.getNotification().contentIntent = mContentIntent;
        when(mKeyguardStateController.isShowing()).thenReturn(true);
        when(mKeyguardStateController.isOccluded()).thenReturn(true);

        // When
        mUnderTest.onNotificationBubbleIconClicked(mBubbleNotificationEntry);
        if (SceneContainerFlag.isEnabled()) {
            mMainExecutor.runAllReady();
        }

        // Then
        verify(mBubblesManager).onUserChangedBubble(mBubbleNotificationEntry, false);

        verify(mHeadsUpManager).removeNotification(
                mBubbleNotificationEntry.getKey(),
                /* releaseImmediately= */ true,
                /* reason= */ "onNotificationBubbleIconClicked"
        );

        verifyNoMoreInteractions(mContentIntent);
        verifyNoMoreInteractions(mShadeController);
    }

    @Test
    public void testOnNotificationBubbleIconClicked_bubble_keyGuardShowing() {
        StatusBarNotification sbn = mNotificationEntry.getSbn();

        // Given
        sbn.getNotification().contentIntent = mContentIntent;
        when(mKeyguardStateController.isShowing()).thenReturn(true);
        when(mKeyguardStateController.isOccluded()).thenReturn(true);

        // When
        mUnderTest.onNotificationBubbleIconClicked(mNotificationEntry);
        if (SceneContainerFlag.isEnabled()) {
            mMainExecutor.runAllReady();
        }

        // Then
        verify(mBubblesManager).onUserChangedBubble(mNotificationEntry, true);

        verify(mHeadsUpManager).removeNotification(
                mNotificationEntry.getKey(),
                /* releaseImmediately= */ true,
                /* reason= */ "onNotificationBubbleIconClicked"
        );

        verify(mContentIntent, atLeastOnce()).isActivity();
        verifyNoMoreInteractions(mContentIntent);
    }

    @Test
    public void testOnFullScreenIntentWhenDozing_wakeUpDevice() {
        // GIVEN entry that can has a full screen intent that can show
        PendingIntent fullScreenIntent = PendingIntent.getActivity(mContext, 1,
                new Intent("fake_full_screen"), PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder nb = new Notification.Builder(mContext, "a")
                .setContentTitle("foo")
                .setSmallIcon(android.R.drawable.sym_def_app_icon)
                .setFullScreenIntent(fullScreenIntent, true);
        StatusBarNotification sbn = new StatusBarNotification("pkg", "pkg", 0,
                "tag" + System.currentTimeMillis(), 0, 0,
                nb.build(), new UserHandle(0), null, 0);
        NotificationEntry entry = mock(NotificationEntry.class);
        when(entry.getImportance()).thenReturn(NotificationManager.IMPORTANCE_HIGH);
        when(entry.getSbn()).thenReturn(sbn);

        // WHEN the intent is launched while dozing
        when(mStatusBarStateController.isDozing()).thenReturn(true);
        mUnderTest.launchFullScreenIntent(entry);

        // THEN display should try wake up for the full screen intent
        assertThat(mPowerRepository.getLastWakeReason()).isNotNull();
        assertThat(mPowerRepository.getLastWakeWhy()).isNotNull();
    }

    @Test
    public void testOnFullScreenIntentWhenDozing_logToStatsd() {
        final int kTestUid = 12345;
        final String kTestActivityName = "TestActivity";
        // GIVEN entry that can has a full screen intent that can show
        PendingIntent mockFullScreenIntent = mock(PendingIntent.class);
        when(mockFullScreenIntent.getCreatorUid()).thenReturn(kTestUid);
        when(mockFullScreenIntent.getIntent()).thenReturn(new Intent("fake_full_screen"));
        ResolveInfo resolveInfo = new ResolveInfo();
        resolveInfo.activityInfo = new ActivityInfo();
        resolveInfo.activityInfo.name = kTestActivityName;
        when(mockFullScreenIntent.queryIntentComponents(anyInt()))
                .thenReturn(Arrays.asList(resolveInfo));
        Notification.Builder nb = new Notification.Builder(mContext, "a")
                .setContentTitle("foo")
                .setSmallIcon(android.R.drawable.sym_def_app_icon)
                .setFullScreenIntent(mockFullScreenIntent, true);
        StatusBarNotification sbn = new StatusBarNotification("pkg", "pkg", 0,
                "tag" + System.currentTimeMillis(), 0, 0,
                nb.build(), new UserHandle(0), null, 0);
        NotificationEntry entry = mock(NotificationEntry.class);
        when(entry.getImportance()).thenReturn(NotificationManager.IMPORTANCE_HIGH);
        when(entry.getSbn()).thenReturn(sbn);

        // WHEN
        mUnderTest.launchFullScreenIntent(entry);

        // THEN the full screen intent should be logged to statsd.
        verify(mFrameworkStatsLogWrapper).write(FrameworkStatsLog.FULL_SCREEN_INTENT_LAUNCHED,
                kTestUid, kTestActivityName);
    }

    @Test
    @EnableFlags(Flags.FLAG_SCENE_CONTAINER)
    @DisableFlags(Flags.FLAG_ANIMATION_LIBRARY_SHELL_MIGRATION)
    public void testOnNotificationClicked_showOverLockscreen_launchesImmediately()
            throws Exception {
        // GIVEN a notification that should show over lockscreen
        Notification notification = mNotificationEntry.getSbn().getNotification();
        notification.contentIntent = mContentIntent;
        notification.flags |= Notification.FLAG_AUTO_CANCEL;

        when(mKeyguardStateController.isShowing()).thenReturn(true);
        when(mKeyguardStateController.isOccluded()).thenReturn(false); // Not yet occluded

        // Mock ActivityIntentRepository to simulate wouldPendingIntentShowOverLockscreen = true
        ActivityIntentRepository mockRepository = mock(ActivityIntentRepository.class);
        doAnswer(invocation -> {
            Object callbackArg = invocation.getArgument(4);
            WouldPendingIntentShowOverLockscreenCallback<Object> callback =
                    (WouldPendingIntentShowOverLockscreenCallback<Object>) callbackArg;
            Object params = invocation.getArgument(3);
            callback.onWouldPendingShowOverLockscreenFetched(true, params);
            return null;
        }).when(mockRepository)
                .wouldPendingIntentShowOverLockscreen(any(), anyInt(), any(), any(), any());

        mUnderTest.setActivityIntentRepository(mockRepository);

        // WHEN notification is clicked
        mUnderTest.onNotificationClicked(mNotificationEntry, mNotificationRow);
        mMainExecutor.runAllReady(); // Execute async callbacks

        // THEN:
        // Verify launch happened
        verify(mActivityTransitionAnimator).startPendingIntentWithAnimation(
                any(), eq(false), any(),
                any(ActivityTransitionAnimator.LegacyPendingIntentStarter.class));

        // Verify ShadeController was NOT asked to collapse
        verify(mShadeController, never()).collapseShade();
        verify(mShadeController, never()).collapseShade(anyBoolean());
        verify(mShadeController, never()).animateCollapseShade();
        verify(mShadeController, never()).addPostCollapseAction(any());
    }

    @Test
    @DisableFlags({Flags.FLAG_SCENE_CONTAINER, Flags.FLAG_ANIMATION_LIBRARY_SHELL_MIGRATION})
    public void testOnNotificationClicked_sceneContainerDisabled_activityLaunchesAfterCollapse()
            throws PendingIntent.CanceledException {
        // GIVEN a notification that should show over lockscreen
        NotificationEntry entry = mNotificationEntry;
        when(mKeyguardStateController.isShowing()).thenReturn(true);
        when(mActivityIntentHelper.wouldPendingShowOverLockscreen(any(), anyInt()))
                .thenReturn(true);

        // GIVEN addPostCollapseAction does NOT run immediately (override setup to verify deferral)
        ArgumentCaptor<Runnable> postCollapseActionCaptor = ArgumentCaptor.forClass(Runnable.class);
        doNothing().when(mShadeController)
                .addPostCollapseAction(postCollapseActionCaptor.capture());

        // WHEN notification is clicked
        mUnderTest.onNotificationClicked(entry, mNotificationRow);

        // THEN shade collapse is requested
        verify(mShadeController).collapseShade(eq(true));

        // THEN activity launch is NOT called yet (it is deferred)
        verify(mActivityTransitionAnimator, never())
                .startPendingIntentWithAnimation(any(), anyBoolean(), any(), any());

        // WHEN the post-collapse action finally runs
        postCollapseActionCaptor.getValue().run();

        // THEN the activity launch is now executed
        verify(mActivityTransitionAnimator)
                .startPendingIntentWithAnimation(any(), anyBoolean(), any(), any());
    }
}
