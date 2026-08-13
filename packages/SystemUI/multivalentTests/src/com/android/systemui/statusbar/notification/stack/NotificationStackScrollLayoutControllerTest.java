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

package com.android.systemui.statusbar.notification.stack;


import static com.android.systemui.Flags.FLAG_NSSL_TOUCH_DISPATCH_FIX;
import static com.android.systemui.log.LogBufferHelperKt.logcatLogBuffer;
import static com.android.systemui.statusbar.StatusBarState.KEYGUARD;
import static com.android.systemui.statusbar.StatusBarState.SHADE;
import static com.android.systemui.statusbar.notification.stack.NotificationStackScrollLayout.ROWS_ALL;

import static com.google.common.truth.Truth.assertThat;

import static kotlinx.coroutines.flow.FlowKt.emptyFlow;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.metrics.LogMaker;
import android.platform.test.annotations.DisableFlags;
import android.testing.TestableLooper;
import android.view.MotionEvent;
import android.view.ViewTreeObserver;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.internal.jank.Cuj;
import com.android.internal.logging.MetricsLogger;
import com.android.internal.logging.UiEventLogger;
import com.android.internal.logging.nano.MetricsProto;
import com.android.internal.statusbar.IStatusBarService;
import com.android.systemui.ExpandHelper;
import com.android.systemui.SysuiTestCase;
import com.android.systemui.animation.Expandable;
import com.android.systemui.animation.SharedContainerTransitionAnimator;
import com.android.systemui.classifier.FalsingCollectorFake;
import com.android.systemui.classifier.FalsingManagerFake;
import com.android.systemui.display.domain.interactor.DisplayStateInteractor;
import com.android.systemui.dump.DumpManager;
import com.android.systemui.flags.DisableSceneContainer;
import com.android.systemui.flags.EnableSceneContainer;
import com.android.systemui.headline.shared.EnableHeadline;
import com.android.systemui.keyguard.data.repository.KeyguardTransitionRepository;
import com.android.systemui.kosmos.KosmosJavaAdapter;
import com.android.systemui.media.controls.ui.controller.KeyguardMediaController;
import com.android.systemui.plugins.ActivityStarter;
import com.android.systemui.plugins.statusbar.NotificationMenuRowPlugin;
import com.android.systemui.plugins.statusbar.NotificationMenuRowPlugin.OnMenuEventListener;
import com.android.systemui.plugins.statusbar.StatusBarStateController;
import com.android.systemui.power.domain.interactor.PowerInteractor;
import com.android.systemui.scene.ui.view.WindowRootView;
import com.android.systemui.shade.ShadeController;
import com.android.systemui.statusbar.DragDownHelper;
import com.android.systemui.statusbar.LockscreenShadeTransitionController;
import com.android.systemui.statusbar.NotificationLockscreenUserManager;
import com.android.systemui.statusbar.NotificationLockscreenUserManager.UserChangedListener;
import com.android.systemui.statusbar.SysuiStatusBarStateController;
import com.android.systemui.statusbar.notification.ColorUpdateLogger;
import com.android.systemui.statusbar.notification.DynamicPrivacyController;
import com.android.systemui.statusbar.notification.NotificationWakeUpCoordinator;
import com.android.systemui.statusbar.notification.collection.NotifCollection;
import com.android.systemui.statusbar.notification.collection.NotifPipeline;
import com.android.systemui.statusbar.notification.collection.NotificationEntry;
import com.android.systemui.statusbar.notification.collection.NotificationEntryBuilder;
import com.android.systemui.statusbar.notification.collection.provider.NotificationDismissibilityProvider;
import com.android.systemui.statusbar.notification.collection.provider.VisibilityLocationProviderDelegator;
import com.android.systemui.statusbar.notification.collection.render.GroupExpansionManager;
import com.android.systemui.statusbar.notification.collection.render.NotificationVisibilityProvider;
import com.android.systemui.statusbar.notification.domain.interactor.HeadsUpNotificationInteractor;
import com.android.systemui.statusbar.notification.headsup.HeadsUpTouchHelper;
import com.android.systemui.statusbar.notification.init.NotificationsController;
import com.android.systemui.statusbar.notification.row.ExpandableNotificationRow;
import com.android.systemui.statusbar.notification.row.NotificationGutsManager;
import com.android.systemui.statusbar.notification.stack.NotificationStackScrollLayoutController.NotificationPanelEvent;
import com.android.systemui.statusbar.notification.stack.NotificationSwipeHelper.NotificationCallback;
import com.android.systemui.statusbar.notification.stack.ui.viewbinder.NotificationListViewBinder;
import com.android.systemui.statusbar.phone.HeadsUpAppearanceController;
import com.android.systemui.statusbar.phone.KeyguardBypassController;
import com.android.systemui.statusbar.policy.ConfigurationController;
import com.android.systemui.statusbar.policy.ResourcesSplitShadeStateController;
import com.android.systemui.statusbar.policy.SensitiveNotificationProtectionController;
import com.android.systemui.tuner.TunerService;
import com.android.systemui.util.kotlin.JavaAdapter;
import com.android.systemui.util.settings.SecureSettings;

import kotlin.Unit;
import kotlin.jvm.functions.Function1;

import kotlinx.coroutines.flow.StateFlow;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Answers;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatcher;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.MockitoAnnotations;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import javax.inject.Provider;

/**
 * Tests for {@link NotificationStackScrollLayoutController}.
 */
@SmallTest
@TestableLooper.RunWithLooper(setAsMainLooper = true)
@RunWith(AndroidJUnit4.class)
public class NotificationStackScrollLayoutControllerTest extends SysuiTestCase {

    protected KosmosJavaAdapter mKosmos = new KosmosJavaAdapter(this);
    @Mock private NotificationGutsManager mNotificationGutsManager;
    @Mock private NotificationsController mNotificationsController;
    @Mock private NotificationVisibilityProvider mVisibilityProvider;
    @Mock private NotificationWakeUpCoordinator mNotificationWakeUpCoordinator;
    @Mock private HeadsUpTouchHelper.Callback mHeadsUpCallback;
    @Mock private Provider<IStatusBarService> mStatusBarService;
    @Mock private NotificationRoundnessManager mNotificationRoundnessManager;
    @Mock private TunerService mTunerService;
    @Mock private DynamicPrivacyController mDynamicPrivacyController;
    @Mock private ConfigurationController mConfigurationController;
    @Mock private NotificationStackScrollLayout mNotificationStackScrollLayout;
    @Mock private KeyguardMediaController mKeyguardMediaController;
    @Mock private SysuiStatusBarStateController mSysuiStatusBarStateController;
    @Mock private KeyguardBypassController mKeyguardBypassController;
    @Mock private PowerInteractor mPowerInteractor;
    @Mock private NotificationLockscreenUserManager mNotificationLockscreenUserManager;
    @Mock private MetricsLogger mMetricsLogger;
    @Mock private ColorUpdateLogger mColorUpdateLogger;
    @Mock private DumpManager mDumpManager;
    @Mock(answer = Answers.RETURNS_SELF)
    private NotificationSwipeHelper.Builder mNotificationSwipeHelperBuilder;
    @Mock private NotificationSwipeHelper mNotificationSwipeHelper;
    @Mock private GroupExpansionManager mGroupExpansionManager;
    @Mock private NotifPipeline mNotifPipeline;
    @Mock private NotifCollection mNotifCollection;
    @Mock private UiEventLogger mUiEventLogger;
    @Mock private LockscreenShadeTransitionController mLockscreenShadeTransitionController;
    @Mock private DragDownHelper mDragDownHelper;
    @Mock private VisibilityLocationProviderDelegator mVisibilityLocationProviderDelegator;
    @Mock private ShadeController mShadeController;
    @Mock private Provider<WindowRootView> mWindowRootView;
    private final StackStateLogger mStackLogger = new StackStateLogger(logcatLogBuffer(),
            logcatLogBuffer());
    private final NotificationStackScrollLogger mLogger = new NotificationStackScrollLogger(
            logcatLogBuffer(), logcatLogBuffer(), logcatLogBuffer());
    @Mock private NotificationStackSizeCalculator mNotificationStackSizeCalculator;
    @Mock private NotificationTargetsHelper mNotificationTargetsHelper;
    @Mock private SecureSettings mSecureSettings;
    @Mock private ActivityStarter mActivityStarter;
    @Mock private KeyguardTransitionRepository mKeyguardTransitionRepo;
    @Mock private NotificationListViewBinder mViewBinder;
    @Mock
    private SensitiveNotificationProtectionController mSensitiveNotificationProtectionController;
    @Mock private ExpandHelper mExpandHelper;
    @Mock private MagneticNotificationRowManager mMagneticNotificationRowManager;
    @Mock private NotificationSectionsManager mSectionsManager;
    @Mock private HeadsUpNotificationInteractor mHeadsUpNotificationInteractor;
    @Mock private DisplayStateInteractor mDisplayStateInteractor;
    @Mock private SharedContainerTransitionAnimator mSharedContainerTransitionAnimator;
    @Mock private JavaAdapter mJavaAdapter;
    @Mock private StateFlow<Boolean> mIsLargeScreenFlow;

    @Captor
    private ArgumentCaptor<Runnable> mSensitiveStateListenerArgumentCaptor;

    @Captor
    private ArgumentCaptor<StatusBarStateController.StateListener> mStateListenerArgumentCaptor;

    @Captor
    private ArgumentCaptor<Runnable> mOnStartRunnableCaptor;

    @Captor
    private ArgumentCaptor<Runnable> mOnEndRunnableCaptor;

    @Captor
    private ArgumentCaptor<Function1<CancellationException, Unit>> mCancellationCallbackCaptor;

    @Captor
    private ArgumentCaptor<Function1<Throwable, Unit>> mFailureCallbackCaptor;

    @Captor
    private ArgumentCaptor<Map<String, Expandable>> mHunExpandablesCaptor;

    private NotificationStackScrollLayoutController mController;

    @Before
    public void setUp() {
        allowTestableLooperAsMainThread();
        MockitoAnnotations.initMocks(this);

        when(mNotificationSwipeHelperBuilder.build()).thenReturn(mNotificationSwipeHelper);
        when(mKeyguardTransitionRepo.getTransitions()).thenReturn(emptyFlow());
        when(mDisplayStateInteractor.isLargeScreen()).thenReturn(mIsLargeScreenFlow);
    }

    @Test
    @EnableHeadline
    public void testAttach_viewAlreadyAttached() {
        initController(/* viewIsAttached= */ true);

        verify(mConfigurationController).addCallback(
                any(ConfigurationController.ConfigurationListener.class));
        verify(mJavaAdapter).alwaysCollectFlow(eq(mIsLargeScreenFlow), any());
    }

    @Test
    @EnableHeadline
    public void testAttach_viewAttachedAfterInit() {
        initController(/* viewIsAttached= */ false);
        verify(mConfigurationController, never()).addCallback(
                any(ConfigurationController.ConfigurationListener.class));

        mController.mOnAttachStateChangeListener.onViewAttachedToWindow(
                mNotificationStackScrollLayout);

        verify(mConfigurationController).addCallback(
                any(ConfigurationController.ConfigurationListener.class));
        verify(mJavaAdapter).alwaysCollectFlow(eq(mIsLargeScreenFlow), any());
    }

    @Test
    public void changeHeadsUpAnimatingAwayToTrue_onEntryAnimatingAwayEndedNotCalled()
            throws Exception {
        // Before: bind an ExpandableNotificationRow,
        initController(/* viewIsAttached= */ true);
        mController.setHeadsUpAppearanceController(mock(HeadsUpAppearanceController.class));
        NotificationListContainer listContainer = mController.getNotificationListContainer();
        ExpandableNotificationRow row = mKosmos.createRow();
        listContainer.bindRow(row);

        // When: call setHeadsUpAnimatingAway to change set mHeadsupDisappearRunning to true
        row.setHeadsUpAnimatingAway(true);

        // Then: mHeadsUpManager.onEntryAnimatingAwayEnded is not called, but
        // onAlertAnimatingAwayChanged is
        verify(mKosmos.getMockHeadsUpManager(), never()).onAlertAnimatingAwayEnded(any());
        verify(mKosmos.getMockHeadsUpManager()).onAlertAnimatingAwayChanged(row);
    }

    @Test
    public void changeHeadsUpAnimatingAwayToFalse_onEntryAnimatingAwayEndedCalled()
            throws Exception {
        // Before: bind an ExpandableNotificationRow, set its mHeadsupDisappearRunning to true
        initController(/* viewIsAttached= */ true);
        mController.setHeadsUpAppearanceController(mock(HeadsUpAppearanceController.class));
        NotificationListContainer listContainer = mController.getNotificationListContainer();
        NotificationEntry entry = mKosmos.buildNotificationEntry(NotificationEntryBuilder::done);
        ExpandableNotificationRow row = mKosmos.createRow(entry);
        listContainer.bindRow(row);
        row.setHeadsUpAnimatingAway(true);
        clearInvocations(mKosmos.getMockHeadsUpManager());

        // When: call setHeadsUpAnimatingAway to change set mHeadsupDisappearRunning to false
        row.setHeadsUpAnimatingAway(false);

        // Then: mHeadsUpManager.onEntryAnimatingAwayEnded is called, and
        // onAlertAnimatingAwayChanged is
        verify(mKosmos.getMockHeadsUpManager()).onAlertAnimatingAwayEnded(entry);
        verify(mKosmos.getMockHeadsUpManager()).onAlertAnimatingAwayChanged(row);
    }
    @Test
    public void testOnDensityOrFontScaleChanged_reInflatesFooterViews() {
        initController(/* viewIsAttached= */ true);

        mController.mConfigurationListener.onDensityOrFontScaleChanged();
        verify(mNotificationStackScrollLayout).reinflateViews();
    }

    @Test
    public void testOnUserChange_verifyNotSensitive() {
        when(mNotificationLockscreenUserManager.isAnyProfilePublicMode()).thenReturn(false);
        initController(/* viewIsAttached= */ true);

        ArgumentCaptor<UserChangedListener> userChangedCaptor = ArgumentCaptor
                .forClass(UserChangedListener.class);

        verify(mNotificationLockscreenUserManager)
                .addUserChangedListener(userChangedCaptor.capture());
        reset(mNotificationStackScrollLayout);

        UserChangedListener changedListener = userChangedCaptor.getValue();
        changedListener.onUserChanged(0);
        verify(mNotificationStackScrollLayout).updateSensitiveness(false, false);
    }

    @Test
    public void testOnUserChange_verifySensitiveProfile() {
        when(mNotificationLockscreenUserManager.isAnyProfilePublicMode()).thenReturn(true);
        initController(/* viewIsAttached= */ true);

        ArgumentCaptor<UserChangedListener> userChangedCaptor = ArgumentCaptor
                .forClass(UserChangedListener.class);

        verify(mNotificationLockscreenUserManager)
                .addUserChangedListener(userChangedCaptor.capture());
        reset(mNotificationStackScrollLayout);

        UserChangedListener changedListener = userChangedCaptor.getValue();
        changedListener.onUserChanged(0);
        verify(mNotificationStackScrollLayout).updateSensitiveness(false, true);
    }

    @Test
    public void testOnUserChange_verifyNotSensitive_screenshareNotificationHidingEnabled() {
        when(mNotificationLockscreenUserManager.isAnyProfilePublicMode()).thenReturn(false);
        when(mSensitiveNotificationProtectionController.isSensitiveStateActive()).thenReturn(false);

        initController(/* viewIsAttached= */ true);

        ArgumentCaptor<UserChangedListener> userChangedCaptor = ArgumentCaptor
                .forClass(UserChangedListener.class);

        verify(mNotificationLockscreenUserManager)
                .addUserChangedListener(userChangedCaptor.capture());
        reset(mNotificationStackScrollLayout);

        UserChangedListener changedListener = userChangedCaptor.getValue();
        changedListener.onUserChanged(0);
        verify(mNotificationStackScrollLayout).updateSensitiveness(false, false);
    }

    @Test
    public void testOnUserChange_verifySensitiveProfile_screenshareNotificationHidingEnabled() {
        when(mNotificationLockscreenUserManager.isAnyProfilePublicMode()).thenReturn(true);
        when(mSensitiveNotificationProtectionController.isSensitiveStateActive()).thenReturn(false);

        initController(/* viewIsAttached= */ true);

        ArgumentCaptor<UserChangedListener> userChangedCaptor = ArgumentCaptor
                .forClass(UserChangedListener.class);

        verify(mNotificationLockscreenUserManager)
                .addUserChangedListener(userChangedCaptor.capture());
        reset(mNotificationStackScrollLayout);

        UserChangedListener changedListener = userChangedCaptor.getValue();
        changedListener.onUserChanged(0);
        verify(mNotificationStackScrollLayout).updateSensitiveness(false, true);
    }

    @Test
    public void testOnUserChange_verifySensitiveActive_screenshareNotificationHidingEnabled() {
        when(mNotificationLockscreenUserManager.isAnyProfilePublicMode()).thenReturn(false);
        when(mSensitiveNotificationProtectionController.isSensitiveStateActive()).thenReturn(true);
        initController(/* viewIsAttached= */ true);

        ArgumentCaptor<UserChangedListener> userChangedCaptor = ArgumentCaptor
                .forClass(UserChangedListener.class);

        verify(mNotificationLockscreenUserManager)
                .addUserChangedListener(userChangedCaptor.capture());
        reset(mNotificationStackScrollLayout);

        UserChangedListener changedListener = userChangedCaptor.getValue();
        changedListener.onUserChanged(0);
        verify(mNotificationStackScrollLayout).updateSensitiveness(false, true);
    }

    @Test
    public void testOnStatePostChange_verifyNotSensitive() {
        when(mNotificationLockscreenUserManager.isAnyProfilePublicMode()).thenReturn(false);

        initController(/* viewIsAttached= */ true);
        verify(mSysuiStatusBarStateController).addCallback(
                mStateListenerArgumentCaptor.capture(), anyInt());

        StatusBarStateController.StateListener stateListener =
                mStateListenerArgumentCaptor.getValue();

        stateListener.onStatePostChange();
        verify(mNotificationStackScrollLayout).updateSensitiveness(false, false);
    }

    @Test
    public void testOnStatePostChange_verifyIfProfileIsPublic() {
        when(mNotificationLockscreenUserManager.isAnyProfilePublicMode()).thenReturn(true);

        initController(/* viewIsAttached= */ true);
        verify(mSysuiStatusBarStateController).addCallback(
                mStateListenerArgumentCaptor.capture(), anyInt());

        StatusBarStateController.StateListener stateListener =
                mStateListenerArgumentCaptor.getValue();

        stateListener.onStatePostChange();
        verify(mNotificationStackScrollLayout).updateSensitiveness(false, true);
    }

    @Test
    public void testOnStatePostChange_verifyNotSensitive_screenshareNotificationHidingEnabled() {
        when(mNotificationLockscreenUserManager.isAnyProfilePublicMode()).thenReturn(false);
        when(mSensitiveNotificationProtectionController.isSensitiveStateActive()).thenReturn(false);

        initController(/* viewIsAttached= */ true);
        verify(mSysuiStatusBarStateController).addCallback(
                mStateListenerArgumentCaptor.capture(), anyInt());

        StatusBarStateController.StateListener stateListener =
                mStateListenerArgumentCaptor.getValue();

        stateListener.onStatePostChange();
        verify(mNotificationStackScrollLayout).updateSensitiveness(false, false);
    }

    @Test
    public void testOnStatePostChange_verifyIfProfileIsPublic_screenshareNotificationHidingEnabled(
    ) {
        when(mNotificationLockscreenUserManager.isAnyProfilePublicMode()).thenReturn(true);
        when(mSensitiveNotificationProtectionController.isSensitiveStateActive()).thenReturn(false);

        initController(/* viewIsAttached= */ true);
        verify(mSysuiStatusBarStateController).addCallback(
                mStateListenerArgumentCaptor.capture(), anyInt());

        StatusBarStateController.StateListener stateListener =
                mStateListenerArgumentCaptor.getValue();

        stateListener.onStatePostChange();
        verify(mNotificationStackScrollLayout).updateSensitiveness(false, true);
    }

    @Test
    public void testOnStatePostChange_verifyIfSensitiveActive_screenshareNotificationHidingEnabled(
    ) {
        when(mNotificationLockscreenUserManager.isAnyProfilePublicMode()).thenReturn(false);
        when(mSensitiveNotificationProtectionController.isSensitiveStateActive()).thenReturn(true);

        initController(/* viewIsAttached= */ true);
        verify(mSysuiStatusBarStateController).addCallback(
                mStateListenerArgumentCaptor.capture(), anyInt());

        StatusBarStateController.StateListener stateListener =
                mStateListenerArgumentCaptor.getValue();

        stateListener.onStatePostChange();
        verify(mNotificationStackScrollLayout).updateSensitiveness(false, true);
    }

    @Test
    public void testOnStatePostChange_goingFullShade_verifyNotSensitive() {
        when(mNotificationLockscreenUserManager.isAnyProfilePublicMode()).thenReturn(false);
        when(mSysuiStatusBarStateController.goingToFullShade()).thenReturn(true);

        initController(/* viewIsAttached= */ true);
        verify(mSysuiStatusBarStateController).addCallback(
                mStateListenerArgumentCaptor.capture(), anyInt());

        StatusBarStateController.StateListener stateListener =
                mStateListenerArgumentCaptor.getValue();

        stateListener.onStatePostChange();
        verify(mNotificationStackScrollLayout).updateSensitiveness(true, false);
    }

    @Test
    public void testOnStatePostChange_goingFullShade_verifyIfProfileIsPublic() {
        when(mNotificationLockscreenUserManager.isAnyProfilePublicMode()).thenReturn(true);
        when(mSysuiStatusBarStateController.goingToFullShade()).thenReturn(true);

        initController(/* viewIsAttached= */ true);
        verify(mSysuiStatusBarStateController).addCallback(
                mStateListenerArgumentCaptor.capture(), anyInt());

        StatusBarStateController.StateListener stateListener =
                mStateListenerArgumentCaptor.getValue();

        stateListener.onStatePostChange();
        verify(mNotificationStackScrollLayout).updateSensitiveness(true, true);
    }

    @Test
    public void testOnStatePostChange_goingFullShade_verifyNotSensitive_screenshareHideEnabled(
    ) {
        when(mNotificationLockscreenUserManager.isAnyProfilePublicMode()).thenReturn(false);
        when(mSysuiStatusBarStateController.goingToFullShade()).thenReturn(true);
        when(mSensitiveNotificationProtectionController.isSensitiveStateActive()).thenReturn(false);

        initController(/* viewIsAttached= */ true);
        verify(mSysuiStatusBarStateController).addCallback(
                mStateListenerArgumentCaptor.capture(), anyInt());

        StatusBarStateController.StateListener stateListener =
                mStateListenerArgumentCaptor.getValue();

        stateListener.onStatePostChange();
        verify(mNotificationStackScrollLayout).updateSensitiveness(true, false);
    }

    @Test
    public void testOnStatePostChange_goingFullShade_verifyProfileIsPublic_screenshareHideEnabled(
    ) {
        when(mNotificationLockscreenUserManager.isAnyProfilePublicMode()).thenReturn(true);
        when(mSysuiStatusBarStateController.goingToFullShade()).thenReturn(true);
        when(mSensitiveNotificationProtectionController.isSensitiveStateActive()).thenReturn(false);

        initController(/* viewIsAttached= */ true);
        verify(mSysuiStatusBarStateController).addCallback(
                mStateListenerArgumentCaptor.capture(), anyInt());

        StatusBarStateController.StateListener stateListener =
                mStateListenerArgumentCaptor.getValue();

        stateListener.onStatePostChange();
        verify(mNotificationStackScrollLayout).updateSensitiveness(true, true);
    }

    @Test
    public void testOnStatePostChange_goingFullShade_verifySensitiveActive_screenshareHideEnabled(
    ) {
        when(mNotificationLockscreenUserManager.isAnyProfilePublicMode()).thenReturn(false);
        when(mSysuiStatusBarStateController.goingToFullShade()).thenReturn(true);
        when(mSensitiveNotificationProtectionController.isSensitiveStateActive()).thenReturn(true);

        initController(/* viewIsAttached= */ true);
        verify(mSysuiStatusBarStateController).addCallback(
                mStateListenerArgumentCaptor.capture(), anyInt());

        StatusBarStateController.StateListener stateListener =
                mStateListenerArgumentCaptor.getValue();

        stateListener.onStatePostChange();
        verify(mNotificationStackScrollLayout).updateSensitiveness(false, true);
    }

    @Test
    public void testOnProjectionStateChanged_verifyNotSensitive() {
        when(mNotificationLockscreenUserManager.isAnyProfilePublicMode()).thenReturn(false);
        when(mSensitiveNotificationProtectionController.isSensitiveStateActive())
                .thenReturn(false);

        initController(/* viewIsAttached= */ true);
        verify(mSensitiveNotificationProtectionController)
                .registerSensitiveStateListener(mSensitiveStateListenerArgumentCaptor.capture());

        mSensitiveStateListenerArgumentCaptor.getValue().run();

        verify(mNotificationStackScrollLayout).updateSensitiveness(false, false);
    }

    @Test
    public void testOnProjectionStateChanged_verifyIfProfileIsPublic() {
        when(mNotificationLockscreenUserManager.isAnyProfilePublicMode()).thenReturn(true);
        when(mSensitiveNotificationProtectionController.isSensitiveStateActive()).thenReturn(false);

        initController(/* viewIsAttached= */ true);
        verify(mSensitiveNotificationProtectionController)
                .registerSensitiveStateListener(mSensitiveStateListenerArgumentCaptor.capture());

        mSensitiveStateListenerArgumentCaptor.getValue().run();

        verify(mNotificationStackScrollLayout).updateSensitiveness(false, true);
    }

    @Test
    public void testOnProjectionStateChanged_verifyIfSensitiveActive() {
        when(mNotificationLockscreenUserManager.isAnyProfilePublicMode()).thenReturn(false);
        when(mSensitiveNotificationProtectionController.isSensitiveStateActive()).thenReturn(true);

        initController(/* viewIsAttached= */ true);
        verify(mSensitiveNotificationProtectionController)
                .registerSensitiveStateListener(mSensitiveStateListenerArgumentCaptor.capture());

        mSensitiveStateListenerArgumentCaptor.getValue().run();

        verify(mNotificationStackScrollLayout).updateSensitiveness(false, true);
    }

    @Test
    public void testOnMenuShownLogging() {
        ExpandableNotificationRow row = mock(ExpandableNotificationRow.class, RETURNS_DEEP_STUBS);
        when(row.getEntryAdapter().getSbn().getLogMaker()).thenReturn(new LogMaker(
                MetricsProto.MetricsEvent.VIEW_UNKNOWN));

        ArgumentCaptor<OnMenuEventListener> onMenuEventListenerArgumentCaptor =
                ArgumentCaptor.forClass(OnMenuEventListener.class);

        initController(/* viewIsAttached= */ true);
        verify(mNotificationSwipeHelperBuilder).setOnMenuEventListener(
                onMenuEventListenerArgumentCaptor.capture());

        OnMenuEventListener onMenuEventListener = onMenuEventListenerArgumentCaptor.getValue();

        onMenuEventListener.onMenuShown(row);
        // This writes most of the log data
        verify(row.getEntryAdapter().getSbn()).getLogMaker();
        verify(mMetricsLogger).write(logMatcher(MetricsProto.MetricsEvent.ACTION_REVEAL_GEAR,
                MetricsProto.MetricsEvent.TYPE_ACTION));
    }

    @Test
    public void callSwipeCallbacksDuringClearAll() {
        initController(/* viewIsAttached= */ true);
        ExpandableNotificationRow row =
                createExpandableNotificationRow();
        NotificationCallback notificationCallback = mController.mNotificationCallback;

        when(mNotificationStackScrollLayout.getClearAllInProgress()).thenReturn(true);

        notificationCallback.onBeginDrag(row);
        verify(mNotificationStackScrollLayout).onSwipeBegin(row);

        notificationCallback.handleChildViewDismissed(row);
        verify(mNotificationStackScrollLayout).onSwipeEnd();
    }

    @Test
    public void callSwipeCallbacksDuringClearNotification() {
        initController(/* viewIsAttached= */ true);
        ExpandableNotificationRow row =
                createExpandableNotificationRow();
        NotificationCallback notificationCallback = mController.mNotificationCallback;

        when(mNotificationStackScrollLayout.getClearAllInProgress()).thenReturn(false);

        notificationCallback.onBeginDrag(row);
        verify(mNotificationStackScrollLayout).onSwipeBegin(row);

        notificationCallback.handleChildViewDismissed(row);
        verify(mNotificationStackScrollLayout).onSwipeEnd();
    }

    @Test
    public void testOnMenuClickedLogging() {
        ExpandableNotificationRow row = mock(ExpandableNotificationRow.class, RETURNS_DEEP_STUBS);
        when(row.getEntryAdapter().getSbn().getLogMaker()).thenReturn(new LogMaker(
                MetricsProto.MetricsEvent.VIEW_UNKNOWN));


        ArgumentCaptor<OnMenuEventListener> onMenuEventListenerArgumentCaptor =
                ArgumentCaptor.forClass(OnMenuEventListener.class);

        initController(/* viewIsAttached= */ true);
        verify(mNotificationSwipeHelperBuilder).setOnMenuEventListener(
                onMenuEventListenerArgumentCaptor.capture());

        OnMenuEventListener onMenuEventListener = onMenuEventListenerArgumentCaptor.getValue();

        onMenuEventListener.onMenuClicked(row, 0, 0, mock(
                NotificationMenuRowPlugin.MenuItem.class));
        // This writes most of the log data
        verify(row.getEntryAdapter().getSbn()).getLogMaker();
        verify(mMetricsLogger).write(logMatcher(MetricsProto.MetricsEvent.ACTION_TOUCH_GEAR,
                MetricsProto.MetricsEvent.TYPE_ACTION));
    }

    @Test
    public void testDismissListener() {
        ArgumentCaptor<NotificationStackScrollLayout.ClearAllListener>
                dismissListenerArgumentCaptor = ArgumentCaptor.forClass(
                NotificationStackScrollLayout.ClearAllListener.class);

        initController(/* viewIsAttached= */ true);

        verify(mNotificationStackScrollLayout).setClearAllListener(
                dismissListenerArgumentCaptor.capture());
        NotificationStackScrollLayout.ClearAllListener dismissListener =
                dismissListenerArgumentCaptor.getValue();

        dismissListener.onClearAll(ROWS_ALL);
        verify(mUiEventLogger).log(NotificationPanelEvent.fromSelection(ROWS_ALL));
    }

    @Test
    public void testAttach_updatesViewStatusBarState() {
        // GIVEN: Controller is attached
        initController(/* viewIsAttached= */ true);
        ArgumentCaptor<StatusBarStateController.StateListener> captor =
                ArgumentCaptor.forClass(StatusBarStateController.StateListener.class);
        verify(mSysuiStatusBarStateController).addCallback(captor.capture(), anyInt());
        StatusBarStateController.StateListener stateListener = captor.getValue();

        // WHEN: StatusBarState changes to SHADE
        when(mSysuiStatusBarStateController.getState()).thenReturn(SHADE);
        stateListener.onStateChanged(SHADE);

        // THEN: NSSL is updated with the current state
        verify(mNotificationStackScrollLayout).setStatusBarState(SHADE);

        // WHEN: Controller is detached
        mController.mOnAttachStateChangeListener
                .onViewDetachedFromWindow(mNotificationStackScrollLayout);

        // WHEN: StatusBarState changes to KEYGUARD
        when(mSysuiStatusBarStateController.getState()).thenReturn(KEYGUARD);

        // WHEN: Controller is re-attached
        mController.mOnAttachStateChangeListener
                .onViewAttachedToWindow(mNotificationStackScrollLayout);

        // THEN: NSSL is updated with the current state
        verify(mNotificationStackScrollLayout).setStatusBarState(KEYGUARD);
    }

    @Test
    public void sensitiveNotificationProtectionControllerListenerRegistered() {
        initController(/* viewIsAttached= */ true);
        verify(mSensitiveNotificationProtectionController).registerSensitiveStateListener(any());
    }

    @Test
    @EnableSceneContainer
    @DisableFlags(FLAG_NSSL_TOUCH_DISPATCH_FIX) // Not relevant, because ExpandHelper is removed.
    public void onTouchEvent_stopExpandingNotification_sceneContainerEnabled() {
        stopExpandingNotification();

        verify(mExpandHelper).finishExpanding();
        verify(mNotificationStackScrollLayout, never()).dispatchDownEventToScroller(any());
    }

    @Test
    @DisableSceneContainer
    public void onTouchEvent_stopExpandingNotification_sceneContainerDisabled() {
        stopExpandingNotification();

        verify(mExpandHelper, never()).finishExpanding();
        verify(mNotificationStackScrollLayout).dispatchDownEventToScroller(any());
    }

    private void stopExpandingNotification() {
        when(mNotificationStackScrollLayout.getExpandHelper()).thenReturn(mExpandHelper);
        when(mNotificationStackScrollLayout.getIsExpanded()).thenReturn(true);
        when(mNotificationStackScrollLayout.getExpandedInThisMotion()).thenReturn(true);
        when(mNotificationStackScrollLayout.isExpandingNotification()).thenReturn(true);

        when(mExpandHelper.onTouchEvent(any())).thenAnswer(i -> {
            when(mNotificationStackScrollLayout.isExpandingNotification()).thenReturn(false);
            return false;
        });

        initController(/* viewIsAttached= */ true);
        NotificationStackScrollLayoutController.TouchHandler touchHandler =
                mController.getTouchHandler();

        touchHandler.onTouchEvent(MotionEvent.obtain(
            /* downTime= */ 0,
            /* eventTime= */ 0,
            MotionEvent.ACTION_DOWN,
            0,
            0,
            /* metaState= */ 0
        ));
    }

    @Test
    @EnableSceneContainer
    public void onTouchEvent_lockScreenExpandSwallowsIt() {
        // GIVEN: Controller is attached and SceneContainer is enabled
        initController(/* viewIsAttached= */ true);

        // GIVEN: NSSL reports being on Lockscreen (Required for LockscreenShadeTransitionController
        // to run)
        when(mNotificationStackScrollLayout.isOnLockscreen()).thenReturn(true);

        // VERIFY: The controller knows it is on the lockscreen
        assertThat(mController.isOnLockscreen()).isTrue();

        // GIVEN: ExpandHelper is available and the stack is expanded
        when(mNotificationStackScrollLayout.getExpandHelper()).thenReturn(mExpandHelper);
        when(mNotificationStackScrollLayout.isExpanded()).thenReturn(true);
        NotificationStackScrollLayoutController.TouchHandler touchHandler =
                mController.getTouchHandler();

        // WHEN: A touch event occurs that the DragDownHelper wants to handle
        MotionEvent event = MotionEvent.obtain(
                /* downTime= */ 0,
                /* eventTime= */ 0,
                MotionEvent.ACTION_DOWN,
                0,
                0,
                /* metaState= */ 0
        );
        when(mDragDownHelper.onTouchEvent(event)).thenReturn(true);
        boolean touchHandled = touchHandler.onTouchEvent(event);

        // THEN: The touch is handled by the DragDownHelper and NOT the NSSL
        assertThat(touchHandled).isTrue();
        verify(mDragDownHelper).onTouchEvent(event);
        verify(mNotificationStackScrollLayout, never()).onScrollTouch(any());
    }

    @Test
    @EnableSceneContainer
    public void onInterceptTouchEvent_lockScreenExpandSwallowsIt() {
        // GIVEN: Controller is attached and SceneContainer is enabled
        initController(/* viewIsAttached= */ true);

        // GIVEN: NSSL reports being on Lockscreen (Required for LockscreenShadeTransitionController
        // to run)
        when(mNotificationStackScrollLayout.isOnLockscreen()).thenReturn(true);

        // VERIFY: The controller knows it is on the lockscreen
        assertThat(mController.isOnLockscreen()).isTrue();

        // GIVEN: ExpandHelper is available and the stack is expanded
        when(mNotificationStackScrollLayout.getExpandHelper()).thenReturn(mExpandHelper);
        when(mNotificationStackScrollLayout.isExpanded()).thenReturn(true);
        NotificationStackScrollLayoutController.TouchHandler touchHandler =
                mController.getTouchHandler();

        // WHEN: An intercept touch event occurs that DragDownHelper wants to intercept
        MotionEvent event = MotionEvent.obtain(
                /* downTime= */ 0,
                /* eventTime= */ 0,
                MotionEvent.ACTION_DOWN,
                0,
                0,
                /* metaState= */ 0
        );
        when(mDragDownHelper.onInterceptTouchEvent(event)).thenReturn(true);
        boolean touchIntercepted = touchHandler.onInterceptTouchEvent(event);

        // THEN: The touch is intercepted by DragDownHelper and NOT the NSSL
        assertThat(touchIntercepted).isTrue();
        verify(mDragDownHelper).onInterceptTouchEvent(event);
        verify(mNotificationStackScrollLayout, never()).onInterceptTouchEventScroll(event);
    }

    @Test
    @EnableSceneContainer
    @DisableFlags(FLAG_NSSL_TOUCH_DISPATCH_FIX) // Not relevant, because ExpandHelper is removed.
    public void onTouchEvent_shadeState_lockScreenExpandIgnored() {
        // GIVEN: Controller is attached and SceneContainer is enabled
        initController(/* viewIsAttached= */ true);

        // GIVEN: NSSL reports NOT being on Lockscreen (e.g. SHADE)
        when(mNotificationStackScrollLayout.isOnLockscreen()).thenReturn(false);

        // VERIFY: The controller knows it is NOT on the lockscreen
        assertThat(mController.isOnLockscreen()).isFalse();

        // GIVEN: ExpandHelper is available and the stack is expanded
        when(mNotificationStackScrollLayout.getExpandHelper()).thenReturn(mExpandHelper);
        when(mNotificationStackScrollLayout.isExpanded()).thenReturn(true);
        when(mNotificationStackScrollLayout.onScrollTouch(any())).thenReturn(true);

        // WHEN: A touch event occurs that DragDownHelper wants to intercept
        MotionEvent event = MotionEvent.obtain(
                /* downTime= */ 0,
                /* eventTime= */ 0,
                MotionEvent.ACTION_DOWN,
                0,
                0,
                /* metaState= */ 0
        );
        when(mDragDownHelper.onTouchEvent(event)).thenReturn(true);
        mController.getTouchHandler().onTouchEvent(event);

        // THEN: The Lockscreen DragDownHelper should NOT receive the event
        verify(mDragDownHelper, never()).onTouchEvent(any());

        // THEN: The event should fall through to the NSSL scroll handler
        verify(mNotificationStackScrollLayout).onScrollTouch(event);
    }

    @Test
    @EnableSceneContainer
    public void onInterceptTouchEvent_shadeState_lockScreenExpandIgnored() {
        // GIVEN: Controller is attached and SceneContainer is enabled
        initController(/* viewIsAttached= */ true);

        // GIVEN: NSSL reports NOT being on Lockscreen (e.g. SHADE)
        when(mNotificationStackScrollLayout.isOnLockscreen()).thenReturn(false);

        // VERIFY: The controller knows it is NOT on the lockscreen
        assertThat(mController.isOnLockscreen()).isFalse();

        // GIVEN: ExpandHelper is available and the stack is expanded
        when(mNotificationStackScrollLayout.getExpandHelper()).thenReturn(mExpandHelper);
        when(mNotificationStackScrollLayout.isExpanded()).thenReturn(true);

        // WHEN: An intercept touch event occurs that DragDownHelper wants to intercept
        MotionEvent event = MotionEvent.obtain(
                /* downTime= */ 0,
                /* eventTime= */ 0,
                MotionEvent.ACTION_DOWN,
                0,
                0,
                /* metaState= */ 0
        );
        when(mDragDownHelper.onInterceptTouchEvent(event)).thenReturn(true);
        mController.getTouchHandler().onInterceptTouchEvent(event);

        // THEN: The Lockscreen DragDownHelper should NOT receive the event
        verify(mDragDownHelper, never()).onInterceptTouchEvent(any());

        // THEN: The event should fall through to the NSSL scroll interceptor
        verify(mNotificationStackScrollLayout).onInterceptTouchEventScroll(event);
    }

    @Test
    @EnableHeadline
    public void updatingActiveHuns_updatesTheNotificationStackInteractor() {
        // GIVEN: the controller is initialized and Headline<>Hun animations are enabled.
        initController(/* viewIsAttached= */ true);

        // WHEN: a new active HUN is added.
        String key1 = "key1";
        ExpandableNotificationRow row1 = mock(ExpandableNotificationRow.class);
        when(row1.getKey()).thenReturn(key1);
        when(row1.getViewState()).thenReturn(new ExpandableViewState());
        mController.addActiveHun(row1);

        // THEN: the notification stack interactor is updated correctly.
        verify(mHeadsUpNotificationInteractor).setHunExpandables(mHunExpandablesCaptor.capture());
        Map<String, Expandable> expandables = mHunExpandablesCaptor.getValue();
        assertThat(expandables).hasSize(1);
        assertThat(expandables.get(key1)).isEqualTo(row1.getViewState().getExpandable());

        Mockito.reset(mHeadsUpNotificationInteractor);

        // WHEN: another active HUN is added.
        String key2 = "key2";
        ExpandableNotificationRow row2 = mock(ExpandableNotificationRow.class);
        when(row2.getKey()).thenReturn(key2);
        when(row2.getViewState()).thenReturn(new ExpandableViewState());
        mController.addActiveHun(row2);

        // THEN: the notification stack interactor is updated correctly.
        verify(mHeadsUpNotificationInteractor).setHunExpandables(mHunExpandablesCaptor.capture());
        expandables = mHunExpandablesCaptor.getValue();
        assertThat(expandables).hasSize(2);
        assertThat(expandables.get(key1)).isEqualTo(row1.getViewState().getExpandable());
        assertThat(expandables.get(key2)).isEqualTo(row2.getViewState().getExpandable());

        Mockito.reset(mHeadsUpNotificationInteractor);

        // WHEN: an existing HUN is removed.
        mController.removeActiveHun("key1");

        // THEN: the notification stack interactor is updated correctly.
        verify(mHeadsUpNotificationInteractor).setHunExpandables(mHunExpandablesCaptor.capture());
        expandables = mHunExpandablesCaptor.getValue();
        assertThat(expandables).hasSize(1);
        assertThat(expandables.containsKey(key1)).isFalse();
        assertThat(expandables.get(key2)).isEqualTo(row2.getViewState().getExpandable());

        Mockito.reset(mHeadsUpNotificationInteractor);

        // WHEN: a non-existing HUN is removed.
        mController.removeActiveHun("key1");

        // THEN: the notification stack interactor is updated correctly.
        verify(mHeadsUpNotificationInteractor).setHunExpandables(mHunExpandablesCaptor.capture());
        expandables = mHunExpandablesCaptor.getValue();
        assertThat(expandables).hasSize(1);
        assertThat(expandables.containsKey(key1)).isFalse();
        assertThat(expandables.get(key2)).isEqualTo(row2.getViewState().getExpandable());

        Mockito.reset(mHeadsUpNotificationInteractor);

        // WHEN: the last HUN is removed.
        mController.removeActiveHun("key2");

        // THEN: the notification stack interactor is updated correctly.
        verify(mHeadsUpNotificationInteractor).setHunExpandables(mHunExpandablesCaptor.capture());
        expandables = mHunExpandablesCaptor.getValue();
        assertThat(expandables).isEmpty();
    }

    @Test
    @EnableHeadline
    public void performOriginAppearAnimation_triggersTheAnimation() {
        // GIVEN: the controller is initialized and Headline<>Hun animations are enabled.
        initController(/* viewIsAttached= */ true);

        // WHEN: an origin appear animation is triggered and the Expandables are available.
        String key = "key";
        ExpandableNotificationRow row = mock(ExpandableNotificationRow.class);
        ExpandableViewState viewState = new ExpandableViewState();
        when(row.getKey()).thenReturn(key);
        when(row.getViewState()).thenReturn(viewState);
        Map<String, Expandable> chipExpandables = new HashMap<>();
        Expandable chipExpandable = mock(Expandable.class);
        chipExpandables.put("key", chipExpandable);
        mController.setChipExpandables(chipExpandables);
        boolean success = mController.performOriginAppearAnimation(row);

        // THEN: the row state is updated, the animation is created, and the coroutine is started.
        assertThat(success).isTrue();
        assertThat(viewState.getExpandable().shouldBeVisible(/* default= */ true)).isFalse();
        verify(mSharedContainerTransitionAnimator).createRunAnimationTask(
                eq(chipExpandable),
                eq(viewState.getExpandable()),
                mOnStartRunnableCaptor.capture(),
                mOnEndRunnableCaptor.capture());
        verify(mJavaAdapter).runSuspend(any(), any(), any(), any());
        mOnStartRunnableCaptor.getValue().run();
        verify(mKosmos.getInteractionJankMonitor())
                .begin(row, Cuj.CUJ_NOTIFICATION_HEADS_UP_EXPAND_FROM_STATUS_BAR);
        mOnEndRunnableCaptor.getValue().run();
        verify(mKosmos.getInteractionJankMonitor())
                .end(Cuj.CUJ_NOTIFICATION_HEADS_UP_EXPAND_FROM_STATUS_BAR);
    }

    @Test
    @EnableHeadline
    public void performOriginAppearAnimation_cancellationCleansUpState() {
        // GIVEN: the controller is initialized and Headline<>Hun animations are enabled.
        initController(/* viewIsAttached= */ true);

        // WHEN: an origin appear animation is triggered and then cancelled.
        String key = "key";
        ExpandableNotificationRow row = mock(ExpandableNotificationRow.class);
        ExpandableViewState viewState = new ExpandableViewState();
        when(row.getKey()).thenReturn(key);
        when(row.getViewState()).thenReturn(viewState);
        Map<String, Expandable> chipExpandables = new HashMap<>();
        Expandable chipExpandable = mock(Expandable.class);
        chipExpandables.put("key", chipExpandable);
        mController.setChipExpandables(chipExpandables);
        boolean success = mController.performOriginAppearAnimation(row);
        verify(mJavaAdapter).runSuspend(any(), any(), mCancellationCallbackCaptor.capture(), any());
        mCancellationCallbackCaptor.getValue().invoke(new CancellationException());

        // THEN: the row and chip states are reset.
        verify(row).setSharedContainerAnimationRunning(false);
        verify(chipExpandable).resetVisibilityOverrides();
        verify(mKosmos.getInteractionJankMonitor())
                .cancel(Cuj.CUJ_NOTIFICATION_HEADS_UP_EXPAND_FROM_STATUS_BAR);
        assertThat(viewState.getExpandable().shouldBeVisible(true)).isTrue();
        assertThat(success).isTrue();
    }

    @Test
    @EnableHeadline
    public void performOriginAppearAnimation_failureCleansUpState() {
        // GIVEN: the controller is initialized and Headline<>Hun animations are enabled.
        initController(/* viewIsAttached= */ true);

        // WHEN: an origin disappear animation is triggered and then fails.
        String key = "key";
        ExpandableNotificationRow row = mock(ExpandableNotificationRow.class);
        ExpandableViewState viewState = new ExpandableViewState();
        when(row.getKey()).thenReturn(key);
        when(row.getViewState()).thenReturn(viewState);
        Map<String, Expandable> chipExpandables = new HashMap<>();
        Expandable chipExpandable = mock(Expandable.class);
        chipExpandables.put("key", chipExpandable);
        mController.setChipExpandables(chipExpandables);
        boolean success = mController.performOriginAppearAnimation(row);
        verify(mJavaAdapter).runSuspend(any(), any(), any(), mFailureCallbackCaptor.capture());
        mFailureCallbackCaptor.getValue().invoke(new TimeoutException());

        // THEN: the row and chip states are reset.
        verify(row).setSharedContainerAnimationRunning(false);
        verify(chipExpandable).resetVisibilityOverrides();
        verify(mKosmos.getInteractionJankMonitor())
                .cancel(Cuj.CUJ_NOTIFICATION_HEADS_UP_EXPAND_FROM_STATUS_BAR);
        assertThat(viewState.getExpandable().shouldBeVisible(true)).isTrue();
        assertThat(success).isTrue();
    }

    @Test
    @EnableHeadline
    public void performOriginDisappearAnimation_failsWithNoChip() {
        // GIVEN: the controller is initialized and Headline<>Hun animations are enabled.
        initController(/* viewIsAttached= */ true);

        // WHEN: an origin appear animation is triggered but the chip Expandable is not available.
        String key = "key";
        ExpandableNotificationRow row = mock(ExpandableNotificationRow.class);
        when(row.getKey()).thenReturn(key);
        when(row.getViewState()).thenReturn(new ExpandableViewState());
        boolean success = mController.performOriginAppearAnimation(row);

        // THEN: the row state is reset, the animation is not created, and the coroutine is not
        // started.
        assertThat(success).isFalse();
        verify(row).setSharedContainerAnimationRunning(false);
        verify(mSharedContainerTransitionAnimator, never())
                .createRunAnimationTask(any(), any(), any(), any());
        verify(mJavaAdapter, never()).runSuspend(any(), any(), any(), any());
    }

    @Test
    @EnableHeadline
    public void performOriginDisappearAnimation_triggersTheAnimation() {
        // GIVEN: the controller is initialized and Headline<>Hun animations are enabled.
        initController(/* viewIsAttached= */ true);

        // WHEN: an origin disappear animation is triggered and the Expandables are available.
        String key = "key";
        ExpandableNotificationRow row = mock(ExpandableNotificationRow.class);
        ExpandableViewState viewState = new ExpandableViewState();
        when(row.getKey()).thenReturn(key);
        when(row.getViewState()).thenReturn(viewState);
        Map<String, Expandable> chipExpandables = new HashMap<>();
        Expandable chipExpandable = mock(Expandable.class);
        chipExpandables.put("key", chipExpandable);
        mController.setChipExpandables(chipExpandables);
        Consumer<Boolean> then = (success) -> {};
        mController.performOriginDisappearAnimation(row, then);

        // THEN: the chip and row states are updated, the animation is created, and the coroutine is
        // started.
        verify(chipExpandable).markWaitingToAnimateIn();
        verify(mHeadsUpNotificationInteractor).removeVisibleHun("key");
        verify(mSharedContainerTransitionAnimator).createRunAnimationTask(
                eq(viewState.getExpandable()),
                eq(chipExpandable),
                mOnStartRunnableCaptor.capture(),
                mOnEndRunnableCaptor.capture());
        verify(mJavaAdapter).runSuspend(any(), any(), any(), any());
        mOnStartRunnableCaptor.getValue().run();
        verify(mKosmos.getInteractionJankMonitor())
                .begin(row, Cuj.CUJ_NOTIFICATION_HEADS_UP_COLLAPSE_INTO_STATUS_BAR);
        mOnEndRunnableCaptor.getValue().run();
        verify(mKosmos.getInteractionJankMonitor())
                .end(Cuj.CUJ_NOTIFICATION_HEADS_UP_COLLAPSE_INTO_STATUS_BAR);
    }

    @Test
    @EnableHeadline
    public void performOriginDisappearAnimation_cancellationCleansUpState() {
        // GIVEN: the controller is initialized and Headline<>Hun animations are enabled.
        initController(/* viewIsAttached= */ true);

        // WHEN: an origin disappear animation is triggered and then cancelled.
        String key = "key";
        ExpandableNotificationRow row = mock(ExpandableNotificationRow.class);
        ExpandableViewState viewState = new ExpandableViewState();
        when(row.getKey()).thenReturn(key);
        when(row.getViewState()).thenReturn(viewState);
        Map<String, Expandable> chipExpandables = new HashMap<>();
        Expandable chipExpandable = mock(Expandable.class);
        chipExpandables.put("key", chipExpandable);
        mController.setChipExpandables(chipExpandables);
        AtomicBoolean done = new AtomicBoolean(false);
        Consumer<Boolean> then = (success) -> done.set(true);
        mController.performOriginDisappearAnimation(row, then);
        verify(mJavaAdapter).runSuspend(any(), any(), mCancellationCallbackCaptor.capture(), any());
        mCancellationCallbackCaptor.getValue().invoke(new CancellationException());

        // THEN: the row and chip states are reset.
        verify(row).setSharedContainerAnimationRunning(false);
        verify(chipExpandable).resetVisibilityOverrides();
        verify(mKosmos.getInteractionJankMonitor())
                .cancel(Cuj.CUJ_NOTIFICATION_HEADS_UP_COLLAPSE_INTO_STATUS_BAR);
        assertThat(viewState.getExpandable().shouldBeVisible(true)).isTrue();
        assertThat(done.get()).isTrue();
    }

    @Test
    @EnableHeadline
    public void performOriginDisappearAnimation_failureCleansUpState() {
        // GIVEN: the controller is initialized and Headline<>Hun animations are enabled.
        initController(/* viewIsAttached= */ true);

        // WHEN: an origin disappear animation is triggered and then fails.
        String key = "key";
        ExpandableNotificationRow row = mock(ExpandableNotificationRow.class);
        ExpandableViewState viewState = new ExpandableViewState();
        when(row.getKey()).thenReturn(key);
        when(row.getViewState()).thenReturn(viewState);
        Map<String, Expandable> chipExpandables = new HashMap<>();
        Expandable chipExpandable = mock(Expandable.class);
        chipExpandables.put("key", chipExpandable);
        mController.setChipExpandables(chipExpandables);
        AtomicBoolean done = new AtomicBoolean(false);
        Consumer<Boolean> then = (success) -> done.set(true);
        mController.performOriginDisappearAnimation(row, then);
        verify(mJavaAdapter).runSuspend(any(), any(), any(), mFailureCallbackCaptor.capture());
        mFailureCallbackCaptor.getValue().invoke(new TimeoutException());

        // THEN: the row and chip states are reset.
        verify(row).setSharedContainerAnimationRunning(false);
        verify(chipExpandable).resetVisibilityOverrides();
        verify(mKosmos.getInteractionJankMonitor())
                .cancel(Cuj.CUJ_NOTIFICATION_HEADS_UP_COLLAPSE_INTO_STATUS_BAR);
        assertThat(viewState.getExpandable().shouldBeVisible(true)).isTrue();
        assertThat(done.get()).isTrue();
    }

    @Test
    @EnableHeadline
    public void performOriginDisappearAnimation_directlyExecutesTheFollowup() {
        // GIVEN: the controller is initialized and Headline<>Hun animations are enabled.
        initController(/* viewIsAttached= */ true);

        // WHEN: an origin disappear animation is triggered but the chip Expandable is not
        // available.
        String key = "key";
        ExpandableNotificationRow row = mock(ExpandableNotificationRow.class);
        when(row.getKey()).thenReturn(key);
        when(row.getViewState()).thenReturn(new ExpandableViewState());
        AtomicBoolean done = new AtomicBoolean(false);
        Consumer<Boolean> then = (success) -> done.set(true);
        mController.performOriginDisappearAnimation(row, then);

        // THEN: the row state is reset, the animation is not created, and the coroutine is not
        // started.
        verify(row).setSharedContainerAnimationRunning(false);
        assertThat(done.get()).isTrue();
        verify(mSharedContainerTransitionAnimator, never())
                .createRunAnimationTask(any(), any(), any(), any());
        verify(mJavaAdapter, never()).runSuspend(any(), any(), any(), any());
    }

    private LogMaker logMatcher(int category, int type) {
        return argThat(new LogMatcher(category, type));
    }

    private void initController(boolean viewIsAttached) {
        when(mNotificationStackScrollLayout.isAttachedToWindow()).thenReturn(viewIsAttached);
        ViewTreeObserver viewTreeObserver = mock(ViewTreeObserver.class);
        when(mNotificationStackScrollLayout.getViewTreeObserver())
                .thenReturn(viewTreeObserver);
        when(mNotificationStackScrollLayout.getContext()).thenReturn(getContext());
        when(mNotificationStackScrollLayout.getHeadsUpCallback()).thenReturn(mHeadsUpCallback);
        when(mHeadsUpCallback.getContext()).thenReturn(getContext());
        when(mLockscreenShadeTransitionController.getTouchHelper()).thenReturn(mDragDownHelper);
        mController = new NotificationStackScrollLayoutController(
                mNotificationStackScrollLayout,
                true,
                mNotificationGutsManager,
                mNotificationsController,
                mVisibilityProvider,
                mNotificationWakeUpCoordinator,
                mKosmos.getMockHeadsUpManager(),
                mStatusBarService,
                mNotificationRoundnessManager,
                mTunerService,
                mDynamicPrivacyController,
                mConfigurationController,
                mSysuiStatusBarStateController,
                mKeyguardMediaController,
                mKeyguardBypassController,
                mPowerInteractor,
                mNotificationLockscreenUserManager,
                mMetricsLogger,
                mColorUpdateLogger,
                mDumpManager,
                new FalsingCollectorFake(),
                new FalsingManagerFake(),
                mNotificationSwipeHelperBuilder,
                mGroupExpansionManager,
                mNotifPipeline,
                mNotifCollection,
                mLockscreenShadeTransitionController,
                mUiEventLogger,
                mVisibilityLocationProviderDelegator,
                mViewBinder,
                mShadeController,
                mWindowRootView,
                mKosmos.getInteractionJankMonitor(),
                mStackLogger,
                mLogger,
                mNotificationStackSizeCalculator,
                mNotificationTargetsHelper,
                mSecureSettings,
                mock(NotificationDismissibilityProvider.class),
                mActivityStarter,
                new ResourcesSplitShadeStateController(),
                mSensitiveNotificationProtectionController,
                mMagneticNotificationRowManager,
                mSectionsManager,
                mHeadsUpNotificationInteractor,
                mDisplayStateInteractor,
                mSharedContainerTransitionAnimator,
                mJavaAdapter);
    }


    private static ExpandableNotificationRow createExpandableNotificationRow() {
        ExpandableNotificationRow row = mock(ExpandableNotificationRow.class);
        when(row.getLoggingKey()).thenReturn("ENR_loggingKey");
        return row;
    }

    static class LogMatcher implements ArgumentMatcher<LogMaker> {
        private final int mCategory, mType;

        LogMatcher(int category, int type) {
            mCategory = category;
            mType = type;
        }
        public boolean matches(LogMaker l) {
            return (l.getCategory() == mCategory)
                    && (l.getType() == mType);
        }

        public String toString() {
            return String.format("LogMaker(%d, %d)", mCategory, mType);
        }
    }
}
