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

import static android.service.notification.NotificationStats.DISMISSAL_SHADE;
import static android.service.notification.NotificationStats.DISMISS_SENTIMENT_NEUTRAL;

import static com.android.app.animation.Interpolators.STANDARD;
import static com.android.internal.jank.InteractionJankMonitor.CUJ_NOTIFICATION_SHADE_SCROLL_FLING;
import static com.android.systemui.Dependency.ALLOW_NOTIFICATION_LONG_PRESS_NAME;
import static com.android.systemui.statusbar.StatusBarState.KEYGUARD;
import static com.android.systemui.statusbar.notification.stack.NotificationStackScrollLayout.OnEmptySpaceClickListener;
import static com.android.systemui.statusbar.notification.stack.NotificationStackScrollLayout.OnOverscrollTopChangedListener;
import static com.android.systemui.statusbar.notification.stack.NotificationStackScrollLayout.ROWS_ALL;
import static com.android.systemui.statusbar.notification.stack.NotificationStackScrollLayout.SelectedRows;
import static com.android.systemui.statusbar.notification.stack.StackStateAnimator.ANIMATION_DURATION_STANDARD;

import android.animation.ObjectAnimator;
import android.content.res.Configuration;
import android.graphics.Point;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Trace;
import android.os.UserHandle;
import android.provider.Settings;
import android.service.notification.StatusBarNotification;
import android.util.Log;
import android.util.Property;
import android.view.Display;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.jank.Cuj;
import com.android.internal.jank.InteractionJankMonitor;
import com.android.internal.logging.MetricsLogger;
import com.android.internal.logging.UiEvent;
import com.android.internal.logging.UiEventLogger;
import com.android.internal.logging.nano.MetricsProto.MetricsEvent;
import com.android.internal.statusbar.IStatusBarService;
import com.android.internal.view.OneShotPreDrawListener;
import com.android.systemui.Dumpable;
import com.android.systemui.ExpandHelper;
import com.android.systemui.Gefingerpoken;
import com.android.systemui.animation.Expandable;
import com.android.systemui.animation.SharedContainerTransitionAnimator;
import com.android.systemui.blur.RenderEffect;
import com.android.systemui.classifier.Classifier;
import com.android.systemui.classifier.FalsingCollector;
import com.android.systemui.dagger.SysUISingleton;
import com.android.systemui.display.domain.interactor.DisplayStateInteractor;
import com.android.systemui.dump.DumpManager;
import com.android.systemui.headline.shared.StatusBarHeadline;
import com.android.systemui.media.controls.ui.controller.KeyguardMediaController;
import com.android.systemui.notifications.visualalerts.shared.PinnedStatus;
import com.android.systemui.plugins.ActivityStarter;
import com.android.systemui.plugins.FalsingManager;
import com.android.systemui.plugins.statusbar.NotificationMenuRowPlugin;
import com.android.systemui.plugins.statusbar.NotificationMenuRowPlugin.OnMenuEventListener;
import com.android.systemui.plugins.statusbar.NotificationSwipeActionHelper;
import com.android.systemui.plugins.statusbar.StatusBarStateController;
import com.android.systemui.power.domain.interactor.PowerInteractor;
import com.android.systemui.res.R;
import com.android.systemui.scene.shared.flag.SceneContainerFlag;
import com.android.systemui.scene.ui.view.WindowRootView;
import com.android.systemui.shade.QSHeaderBoundsProvider;
import com.android.systemui.shade.ShadeController;
import com.android.systemui.shade.ShadeDisplayAware;
import com.android.systemui.shade.ShadeViewController;
import com.android.systemui.statusbar.CommandQueue;
import com.android.systemui.statusbar.DragDownHelper;
import com.android.systemui.statusbar.LockscreenShadeTransitionController;
import com.android.systemui.statusbar.NotificationLockscreenUserManager;
import com.android.systemui.statusbar.NotificationLockscreenUserManager.UserChangedListener;
import com.android.systemui.statusbar.NotificationShelf;
import com.android.systemui.statusbar.RemoteInputController;
import com.android.systemui.statusbar.StatusBarState;
import com.android.systemui.statusbar.SysuiStatusBarStateController;
import com.android.systemui.statusbar.notification.ColorUpdateLogger;
import com.android.systemui.statusbar.notification.DynamicPrivacyController;
import com.android.systemui.statusbar.notification.LaunchAnimationParameters;
import com.android.systemui.statusbar.notification.NotificationWakeUpCoordinator;
import com.android.systemui.statusbar.notification.collection.EntryAdapter;
import com.android.systemui.statusbar.notification.collection.EntryWithDismissStats;
import com.android.systemui.statusbar.notification.collection.NotifCollection;
import com.android.systemui.statusbar.notification.collection.NotifPipeline;
import com.android.systemui.statusbar.notification.collection.NotificationEntry;
import com.android.systemui.statusbar.notification.collection.PipelineDumpable;
import com.android.systemui.statusbar.notification.collection.PipelineDumper;
import com.android.systemui.statusbar.notification.collection.RemoteInputEntryAdapter;
import com.android.systemui.statusbar.notification.collection.notifcollection.DismissedByUserStats;
import com.android.systemui.statusbar.notification.collection.notifcollection.NotifCollectionListener;
import com.android.systemui.statusbar.notification.collection.provider.NotificationDismissibilityProvider;
import com.android.systemui.statusbar.notification.collection.provider.VisibilityLocationProviderDelegator;
import com.android.systemui.statusbar.notification.collection.render.GroupExpansionManager;
import com.android.systemui.statusbar.notification.collection.render.NotificationVisibilityProvider;
import com.android.systemui.statusbar.notification.domain.interactor.HeadsUpNotificationInteractor;
import com.android.systemui.statusbar.notification.headsup.AlertModel;
import com.android.systemui.statusbar.notification.headsup.HeadsUpManager;
import com.android.systemui.statusbar.notification.headsup.HeadsUpNotificationViewControllerEmptyImpl;
import com.android.systemui.statusbar.notification.headsup.HeadsUpTouchHelper;
import com.android.systemui.statusbar.notification.headsup.HeadsUpTouchHelper.HeadsUpNotificationViewController;
import com.android.systemui.statusbar.notification.headsup.OnHeadsUpChangedListener;
import com.android.systemui.statusbar.notification.init.NotificationsController;
import com.android.systemui.statusbar.notification.row.ActivatableNotificationView;
import com.android.systemui.statusbar.notification.row.ExpandableNotificationRow;
import com.android.systemui.statusbar.notification.row.ExpandableView;
import com.android.systemui.statusbar.notification.row.NotificationGuts;
import com.android.systemui.statusbar.notification.row.NotificationGutsManager;
import com.android.systemui.statusbar.notification.row.NotificationSnooze;
import com.android.systemui.statusbar.notification.shared.NsslTouchDispatchFix;
import com.android.systemui.statusbar.notification.stack.ui.viewbinder.NotificationListViewBinder;
import com.android.systemui.statusbar.phone.HeadsUpAppearanceController;
import com.android.systemui.statusbar.phone.KeyguardBypassController;
import com.android.systemui.statusbar.policy.ConfigurationController;
import com.android.systemui.statusbar.policy.ConfigurationController.ConfigurationListener;
import com.android.systemui.statusbar.policy.SensitiveNotificationProtectionController;
import com.android.systemui.statusbar.policy.SplitShadeStateController;
import com.android.systemui.tuner.TunerService;
import com.android.systemui.util.kotlin.JavaAdapter;
import com.android.systemui.util.settings.SecureSettings;

import kotlin.Unit;

import kotlinx.coroutines.Job;

import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;

import javax.inject.Inject;
import javax.inject.Named;
import javax.inject.Provider;

/**
 * Controller for {@link NotificationStackScrollLayout}.
 */
@SysUISingleton
public class NotificationStackScrollLayoutController implements Dumpable {
    private static final String TAG = "StackScrollerController";
    private static final boolean DEBUG = Log.isLoggable(TAG, Log.DEBUG);
    /** Delay in milli-seconds before shade closes for clear all. */
    private static final int DELAY_BEFORE_SHADE_CLOSE = 200;

    private final boolean mAllowLongPress;
    private final NotificationGutsManager mNotificationGutsManager;
    private final NotificationsController mNotificationsController;
    private final NotificationVisibilityProvider mVisibilityProvider;
    private final NotificationWakeUpCoordinator mWakeUpCoordinator;
    private final HeadsUpManager mHeadsUpManager;
    private HeadsUpTouchHelper mHeadsUpTouchHelper;
    private final NotificationRoundnessManager mNotificationRoundnessManager;
    private final TunerService mTunerService;
    private final DynamicPrivacyController mDynamicPrivacyController;
    private final ConfigurationController mConfigurationController;
    private final MetricsLogger mMetricsLogger;
    private final ColorUpdateLogger mColorUpdateLogger;

    private final DumpManager mDumpManager;
    private final FalsingCollector mFalsingCollector;
    private final FalsingManager mFalsingManager;
    private final NotificationSwipeHelper.Builder mNotificationSwipeHelperBuilder;
    private final NotifPipeline mNotifPipeline;
    private final NotifCollection mNotifCollection;
    private final UiEventLogger mUiEventLogger;
    private final VisibilityLocationProviderDelegator mVisibilityLocationProviderDelegator;
    private final ShadeController mShadeController;
    private final Provider<WindowRootView> mWindowRootView;
    private final KeyguardMediaController mKeyguardMediaController;
    private final SysuiStatusBarStateController mStatusBarStateController;
    private final KeyguardBypassController mKeyguardBypassController;
    private final PowerInteractor mPowerInteractor;
    private final NotificationLockscreenUserManager mLockscreenUserManager;
    private final LockscreenShadeTransitionController mLockscreenShadeTransitionController;
    private final InteractionJankMonitor mJankMonitor;
    private final NotificationStackSizeCalculator mNotificationStackSizeCalculator;
    private final StackStateLogger mStackStateLogger;
    private final NotificationStackScrollLogger mLogger;
    private final MagneticNotificationRowManager mMagneticNotificationRowManager;
    private final NotificationSectionsManager mSectionsManager;
    private final HeadsUpNotificationInteractor mHeadsUpNotificationInteractor;
    private final DisplayStateInteractor mDisplayStateInteractor;
    private final SharedContainerTransitionAnimator mSharedContainerTransitionAnimator;
    private final JavaAdapter mJavaAdapter;

    private final GroupExpansionManager mGroupExpansionManager;
    private NotificationStackScrollLayout mView;
    private TouchHandler mTouchHandler;
    private NotificationSwipeHelper mSwipeHelper;
    @Nullable
    private Boolean mHistoryEnabled;

    /**
     * Current status bar state
     */
    private int mBarState;
    private HeadsUpAppearanceController mHeadsUpAppearanceController;

    private final NotificationTargetsHelper mNotificationTargetsHelper;
    private final SecureSettings mSecureSettings;
    private final NotificationDismissibilityProvider mDismissibilityProvider;
    private final ActivityStarter mActivityStarter;
    private final SensitiveNotificationProtectionController
            mSensitiveNotificationProtectionController;

    private View mLongPressedView;

    @Nullable
    private Job mIsLargeScreenJob;
    private boolean mIsLargeScreen;

    private final NotificationListContainerImpl mNotificationListContainer =
            new NotificationListContainerImpl();

    @VisibleForTesting
    final View.OnAttachStateChangeListener mOnAttachStateChangeListener =
            new View.OnAttachStateChangeListener() {
                @Override
                public void onViewAttachedToWindow(View v) {
                    mColorUpdateLogger.logTriggerEvent("NSSLC.onViewAttachedToWindow()");
                    mConfigurationController.addCallback(mConfigurationListener);
                    final int newBarState = mStatusBarStateController.getState();
                    if (newBarState != mBarState) {
                        mStateListener.onStateChanged(newBarState);
                        mStateListener.onStatePostChange();
                    }
                    mStatusBarStateController.addCallback(
                            mStateListener, SysuiStatusBarStateController.RANK_STACK_SCROLLER);
                    if (StatusBarHeadline.isEnabled()) {
                        mIsLargeScreenJob = mJavaAdapter.alwaysCollectFlow(
                                mDisplayStateInteractor.isLargeScreen(),
                                (isLargeScreen) -> mIsLargeScreen = isLargeScreen);
                    }
                }

                @Override
                public void onViewDetachedFromWindow(View v) {
                    mColorUpdateLogger.logTriggerEvent("NSSLC.onViewDetachedFromWindow()");
                    mConfigurationController.removeCallback(mConfigurationListener);
                    mStatusBarStateController.removeCallback(mStateListener);
                    if (mIsLargeScreenJob != null) {
                        mIsLargeScreenJob.cancel(null);
                        mIsLargeScreenJob = null;
                    }
                }
            };

    private static final Property<NotificationStackScrollLayoutController, Float>
            HIDE_ALPHA_PROPERTY = new Property<>(Float.class, "HideNotificationsAlpha") {
                @Override
                public Float get(NotificationStackScrollLayoutController object) {
                    return object.mMaxAlphaForUnhide;
                }

                @Override
                public void set(NotificationStackScrollLayoutController object, Float value) {
                    object.setMaxAlphaForUnhide(value);
                }
            };

    private static final Property<NotificationStackScrollLayoutController, Float>
            HIDE_DURING_REBINDING_PROPERTY = new Property<>(Float.class,
            "HideNotificationsAlphaDuringRebind") {
                @Override
                public Float get(NotificationStackScrollLayoutController object) {
                    return object.mMaxAlphaForRebind;
                }

                @Override
                public void set(NotificationStackScrollLayoutController object, Float value) {
                    object.setMaxAlphaForRebind(value);
                }
            };

    @Nullable
    private ObjectAnimator mHideAlphaAnimator = null;

    @Nullable
    private ObjectAnimator mRebindAlphaAnimator = null;

    private final Runnable mSensitiveStateChangedListener = new Runnable() {
        @Override
        public void run() {
            // Animate false to protect against screen recording capturing content
            // during the animation
            updateSensitivenessWithAnimation(false);
        }
    };

    @VisibleForTesting
    final ConfigurationListener mConfigurationListener = new ConfigurationListener() {
        @Override
        public void onDensityOrFontScaleChanged() {
            mView.reinflateViews();
        }

        @Override
        public void onUiModeChanged() {
            mColorUpdateLogger.logTriggerEvent("NSSLC.onUiModeChanged()",
                    "mode=" + mConfigurationController.getNightModeName());
            mView.updateBgColor();
            mView.updateDecorViews();
        }

        @Override
        public void onThemeChanged() {
            mColorUpdateLogger.logTriggerEvent("NSSLC.onThemeChanged()",
                    "mode=" + mConfigurationController.getNightModeName());
            mView.updateCornerRadius();
            mView.updateBgColor();
            mView.updateDecorViews();
            mView.reinflateViews();
        }

        @Override
        public void onConfigChanged(Configuration newConfig) {
            updateResources();
        }
    };

    private float mMaxAlphaForKeyguard = 1.0f;
    private String mMaxAlphaForKeyguardSource = "constructor";
    private float mMaxAlphaForUnhide = 1.0f;
    private float mMaxAlphaForRebind = 1.0f;
    private float mMaxAlphaFromView = 1.0f;

    /**
     * Maximum alpha when to and from or sitting idle on the glanceable hub. Will be 1.0f when the
     * hub is not visible or transitioning.
     */
    private float mMaxAlphaForGlanceableHub = 1.0f;

    /**
     * A list of visible status bar chips with their key and their absolute on-screen bounds.
     *
     * If [Flags.statusBarHunAnimationCall()] is enabled, then this map contains only notification
     * keys. If that flag is disabled, this map can contain both notification keys, as well as keys
     * for other types of chips like screen recording.
     */
    private Map<String, RectF> mVisibleStatusBarNotificationChips = new HashMap<>();

    private final Map<String, Expandable> mHunExpandables = new HashMap<>();
    private final Map<String, Expandable> mChipExpandables = new HashMap<>();

    private final NotificationListViewBinder mViewBinder;

    private void updateResources() {
        mNotificationStackSizeCalculator.updateResources();
    }

    private final StatusBarStateController.StateListener mStateListener =
            new StatusBarStateController.StateListener() {
                @Override
                public void onStatePreChange(int oldState, int newState) {
                    if (!SceneContainerFlag.isEnabled() && oldState == StatusBarState.SHADE_LOCKED
                            && newState == KEYGUARD) {
                        mView.requestAnimateEverything();
                    }
                }

                @Override
                public void onStateChanged(int newState) {
                    mBarState = newState;
                    mView.setStatusBarState(mBarState);
                    if (newState == KEYGUARD) {
                        mGroupExpansionManager.collapseGroups();
                    }
                }

                @Override
                public void onStatePostChange() {
                    updateSensitivenessWithAnimation(mStatusBarStateController.goingToFullShade());
                    mView.onStatePostChange(mStatusBarStateController.fromShadeLocked());
                }
            };

    private final UserChangedListener mLockscreenUserChangeListener = new UserChangedListener() {
        @Override
        public void onUserChanged(int userId) {
            updateSensitivenessWithAnimation(false);
            mHistoryEnabled = null;
        }
    };

    // Update sensitivity, because NotificationLockscreenUserManager.isAnyProfilePublicMode()
    // might have changed.
    private final NotificationLockscreenUserManager.NotificationStateChangedListener
            mLockscreenModeChangedListener = () -> updateSensitivenessWithAnimation(false);

    /**
     * Recalculate sensitiveness without animation; called when waking up while keyguard occluded,
     * or whenever we update the Lockscreen public mode.
     */
    public void updateSensitivenessWithoutAnimation() {
        updateSensitivenessWithAnimation(false);
    }

    private void updateSensitivenessWithAnimation(boolean animate) {
        Trace.beginSection("NSSLC.updateSensitivenessWithAnimation");
        boolean isAnyProfilePublic = mLockscreenUserManager.isAnyProfilePublicMode();
        boolean isSensitiveContentProtectionActive =
                mSensitiveNotificationProtectionController.isSensitiveStateActive();
        boolean isSensitive = isAnyProfilePublic || isSensitiveContentProtectionActive;

        // Only animate if in a non-sensitive state (not screen sharing)
        boolean shouldAnimate = animate && !isSensitiveContentProtectionActive;
        mLogger.logUpdateSensitivenessWithAnimation(shouldAnimate,
                isSensitive,
                isSensitiveContentProtectionActive,
                isAnyProfilePublic);
        mView.updateSensitiveness(shouldAnimate, isSensitive);
        Trace.endSection();
    }

    /**
     * Set the overexpansion of the panel to be applied to the view.
     */
    public void setOverExpansion(float overExpansion) {
        mView.setOverExpansion(overExpansion);
    }

    private final OnMenuEventListener mMenuEventListener = new OnMenuEventListener() {
        @Override
        public void onMenuClicked(
                View view, int x, int y, NotificationMenuRowPlugin.MenuItem item) {
            if (!mAllowLongPress) {
                return;
            }
            if (view instanceof ExpandableNotificationRow row) {
                StatusBarNotification sbn = row.getEntryAdapter().getSbn();
                if (sbn != null) {
                    mMetricsLogger.write(sbn.getLogMaker()
                            .setCategory(MetricsEvent.ACTION_TOUCH_GEAR)
                            .setType(MetricsEvent.TYPE_ACTION)
                    );
                }
            }
            mNotificationGutsManager.openGuts(view, x, y, item);
        }

        @Override
        public void onMenuReset(View row) {
            View translatingParentView = mSwipeHelper.getTranslatingParentView();
            if (translatingParentView != null && row == translatingParentView) {
                mSwipeHelper.clearExposedMenuView();
                mSwipeHelper.clearTranslatingParentView();
            }
        }

        @Override
        public void onMenuShown(View row) {
            if (row instanceof ExpandableNotificationRow notificationRow) {
                StatusBarNotification sbn = notificationRow.getEntryAdapter().getSbn();
                if (sbn != null) {
                    mMetricsLogger.write(sbn.getLogMaker()
                            .setCategory(MetricsEvent.ACTION_REVEAL_GEAR)
                            .setType(MetricsEvent.TYPE_ACTION));
                }

                mSwipeHelper.onMenuShown(row);
                mNotificationGutsManager.closeAndSaveGuts(true /* removeLeavebehind */,
                        false /* force */, false /* removeControls */, -1 /* x */, -1 /* y */,
                        false /* resetMenu */);

                // Check to see if we want to go directly to the notification guts
                NotificationMenuRowPlugin provider = notificationRow.getProvider();
                if (provider.shouldShowGutsOnSnapOpen()) {
                    NotificationMenuRowPlugin.MenuItem item = provider.menuItemToExposeOnSnap();
                    if (item != null) {
                        Point origin = provider.getRevealAnimationOrigin();
                        mNotificationGutsManager.openGuts(row, origin.x, origin.y, item);
                    } else {
                        Log.e(TAG, "Provider has shouldShowGutsOnSnapOpen, but provided no "
                                + "menu item in menuItemtoExposeOnSnap. Skipping.");
                    }

                    // Close the menu row since we went directly to the guts
                    mSwipeHelper.resetExposedMenuView(false, true);
                }
            }
        }
    };

    final MagneticNotificationRowManager.SwipeInfoProvider mMagneticSwipeInfoProvider =
            new MagneticNotificationRowManager.SwipeInfoProvider() {
                @Override
                public float getCurrentSwipeVelocity() {
                    return mSwipeHelper.getCurrentVelocity();
                }
            };

    @VisibleForTesting
    final NotificationSwipeHelper.NotificationCallback mNotificationCallback =
            new NotificationSwipeHelper.NotificationCallback() {

                @Override
                public void onDismiss() {
                    mNotificationGutsManager.closeAndSaveGuts(true /* removeLeavebehind */,
                            false /* force */, false /* removeControls */, -1 /* x */, -1 /* y */,
                            false /* resetMenu */);
                }

                @Override
                public void onMagneticInteractionEnd(View view, boolean dismissing,
                        float velocity) {
                    if (view instanceof ExpandableNotificationRow row) {
                        mMagneticNotificationRowManager.onMagneticInteractionEnd(row, dismissing,
                                velocity);
                    }
                }

                @Override
                public boolean isMagneticViewDismissible(View view, float endVelocity) {
                    if (view instanceof ExpandableNotificationRow row) {
                        return mMagneticNotificationRowManager.isMagneticRowSwipedDismissible(row,
                                endVelocity);
                    } else {
                        return false;
                    }
                }

                @Override
                public String getMagneticViewRejectionReason(View view, float endVelocity) {
                    if (view instanceof ExpandableNotificationRow row) {
                        return mMagneticNotificationRowManager.getMagneticRowSwipeRejectionReason(
                                row, endVelocity);
                    } else {
                        return "not_expandable_row";
                    }
                }

                @Override
                public int getMagneticDetachDirection(View view) {
                    if (view instanceof ExpandableNotificationRow row) {
                        return mMagneticNotificationRowManager.getDetachDirection(row);
                    } else {
                        return 0;
                    }
                }

                @Override
                public float getTotalTranslationLength(View animView) {
                    return mView.getTotalTranslationLength(animView);
                }

                @Override
                public void onDensityScaleChange(float density) {
                    mMagneticNotificationRowManager.onDensityChange(density);
                }

                @Override
                public boolean handleSwipeableViewTranslation(SwipeableView view, float translate) {
                    if (view instanceof ExpandableNotificationRow row) {
                        return mMagneticNotificationRowManager
                                .setMagneticRowTranslation(row, translate);
                    } else {
                        return false;
                    }
                }

                @Override
                public void resetMagneticStates() {
                    mMagneticNotificationRowManager.reset();
                }

                @Override
                public void onSnooze(StatusBarNotification sbn,
                        NotificationSwipeActionHelper.SnoozeOption snoozeOption) {
                    mNotificationsController.setNotificationSnoozed(sbn, snoozeOption);
                }

                @Override
                public boolean shouldDismissQuickly() {
                    return mView.isExpanded() && mView.isFullyAwake();
                }

                @Override
                public void onDragCancelled(View v) {
                }

                /**
                 * Handles cleanup after the given {@code view} has been fully swiped out (including
                 * re-invoking dismiss logic in case the notification has not made its way out yet).
                 */
                @Override
                public void onChildDismissed(View view) {
                    logOnChildDismissed(view);
                    if (!(view instanceof ActivatableNotificationView row)) {
                        return;
                    }
                    if (!row.isDismissed()) {
                        handleChildViewDismissed(view);
                    }

                    row.removeFromTransientContainer();
                    if (row instanceof ExpandableNotificationRow) {
                        ((ExpandableNotificationRow) row).removeChildrenWithKeepInParent();
                    }
                }

                /**
                 * Starts up notification dismiss and tells the notification, if any, to remove
                 * itself from the layout.
                 *
                 * @param view view (e.g. notification) to dismiss from the layout
                 */

                public void handleChildViewDismissed(View view) {
                    // The View needs to clean up the Swipe states, e.g. roundness.
                    mMagneticNotificationRowManager.resetRoundness();
                    logHandleChildViewDismissed(view);
                    mView.onSwipeEnd();
                    if (mView.getClearAllInProgress()) {
                        return;
                    }
                    if (view instanceof ExpandableNotificationRow row) {
                        if (row.isHeadsUp()) {
                            mHeadsUpManager.addSwipedOutNotification(
                                    row.getKey());
                        }
                        row.performDismiss(false /* fromAccessibility */);
                    }

                    mView.addSwipedOutView(view);
                    if (mFalsingCollector.shouldEnforceBouncer()) {
                        mActivityStarter.executeRunnableDismissingKeyguard(
                                null,
                                null /* cancelAction */,
                                false /* dismissShade */,
                                true /* afterKeyguardGone */,
                                false /* deferred */);
                    }
                }

                @Override
                public boolean isAntiFalsingNeeded() {
                    return mView.onKeyguard();
                }

                @Override
                public View getChildAtPosition(MotionEvent ev) {
                    View child = mView.getChildAtPosition(
                            ev.getX(),
                            ev.getY(),
                            true /* requireMinHeight */,
                            false /* ignoreDecors */,
                            !SceneContainerFlag.isEnabled() /* ignoreWidth */);

                    // Verify the MotionEvent x,y are actually inside the touch area of the shelf,
                    // since the shelf may be animated down to a collapsed size on keyguard.
                    if (child instanceof NotificationShelf shelf) {
                        if (!NotificationSwipeHelper.isTouchInView(ev, shelf)) {
                            return null;
                        }
                    }
                    if (child instanceof ExpandableNotificationRow row) {
                        ExpandableNotificationRow parent = row.getNotificationParent();
                        if (parent != null && parent.areChildrenExpanded()
                                && (parent.areGutsExposed()
                                || mSwipeHelper.getExposedMenuView() == parent)) {
                            // In this case the group is expanded and showing the menu for the
                            // group, further interaction should apply to the group, not any
                            // child notifications so we use the parent of the child. We also do the
                            // same if we only have a single child.
                            child = parent;
                        }
                    }
                    return child;
                }

                /**
                 * While {@code getChildAtPosition} already contains logic to change the touch
                 * interaction target to the parent based on some conditions, this method
                 * does the same but narrowed down to swipe interactions. This provides the
                 * opportunity to control the target based on the specific touch event.
                 * <p>
                 * For example: A long press may target the directly touched view but a swipe may
                 * target the containing group or bundle when it is dismissable and only has one
                 * child.
                 *
                 * @param row the ENR that has been touched
                 * @return the ENR that should actually handle the swipe event
                 */
                public ExpandableNotificationRow getSwipeTarget(ExpandableNotificationRow row) {
                    ExpandableNotificationRow parent = row.getNotificationParent();
                    if (parent != null && parent.areChildrenExpanded()
                            && parent.getAttachedChildren().size() == 1
                            && mDismissibilityProvider.isDismissable(parent.getKey())) {
                        // We run this recursively to get the parents parent for the case where
                        // you swipe a lonely child in a lonely group within a bundle
                        return getSwipeTarget(parent);
                    }
                    return row;
                }

                @Override
                public void onLongPressSent(View v) {
                    mLongPressedView = v;
                }

                @Override
                public void onBeginDrag(View v) {
                    mView.onSwipeBegin(v);
                }

                @Override
                public void onSwipeOutAnimStart(View v) {
                    logOnSwipeOutAnimationStart(v);
                }

                private void logOnSwipeOutAnimationStart(View v) {
                    if (mLogger != null && v instanceof ExpandableNotificationRow row) {
                        mLogger.logOnSwipeBegin(row.getLoggingKey(),
                                /* reason = */"onSwipeOutAnimStart",
                                mView.getClearAllInProgress());
                    }
                }

                @Override
                public void onChildNotDismissed(View v, boolean animationCancelled,
                        boolean viewWasRemoved) {
                    logOnChildNotDismissed(v, animationCancelled, viewWasRemoved);
                    if (!viewWasRemoved) {
                        mView.removeSwipedOutView(v);
                    }
                }

                private void logOnChildNotDismissed(View v, boolean animationCancelled,
                        boolean viewWasRemoved) {
                    if (mLogger != null && v instanceof ExpandableNotificationRow row) {
                        mLogger.logOnChildNotDismissed(row.getLoggingKey(),
                                animationCancelled, viewWasRemoved);
                    }
                }

                @Override
                public void onSwipeNotDismissed(View v, String reason) {
                    if (mLogger != null && v instanceof ExpandableNotificationRow row) {
                        mLogger.logOnSwipeNotDismissed(row.getLoggingKey(), reason);
                    }
                }

                @Override
                public void setMagneticAndRoundableTargets(View v) {
                    if (v instanceof ExpandableNotificationRow row) {
                        mMagneticNotificationRowManager.setMagneticAndRoundableTargets(
                                row, mView, mSectionsManager);
                    }
                }

                @Override
                public void onChildSnapBackOvershoots() {
                    mMagneticNotificationRowManager.resetRoundness();
                }

                @Override
                public void onChildSnappedBack(View animView, float targetLeft) {
                    mView.onSwipeEnd();
                    if (animView instanceof ExpandableNotificationRow row) {
                        if (canHeadsUpBeCancelled(row)) {
                            mHeadsUpManager.removeNotification(
                                    row.getKey(),
                                    /* removeImmediately= */ true,
                                    /* reason= */ "onChildSnappedBack"
                            );
                        }
                    }
                }

                private boolean canHeadsUpBeCancelled(ExpandableNotificationRow row) {
                    final boolean cannotFullScreen = !row.getEntryAdapter().isFullScreenCapable();

                    return row.isPinned()
                            && !canChildBeDismissed(row)
                            && cannotFullScreen
                            && !row.areGutsExposed();
                }

                @Override
                public boolean updateSwipeProgress(View animView, boolean dismissable,
                        float swipeProgress) {
                    // Returning true prevents alpha fading.
                    return false;
                }

                @Override
                public float getFalsingThresholdFactor() {
                    return ShadeViewController.getFalsingThresholdFactor(
                            mPowerInteractor.getDetailedWakefulness().getValue());
                }

                @Override
                public int getConstrainSwipeStartPosition() {
                    NotificationMenuRowPlugin menuRow = mSwipeHelper.getCurrentMenuRow();
                    if (menuRow != null) {
                        return Math.abs(menuRow.getMenuSnapTarget());
                    }
                    return 0;
                }

                @Override
                public boolean canChildBeDismissed(View v) {
                    return NotificationStackScrollLayout.canChildBeDismissed(v);
                }

                @Override
                public boolean canChildBeDismissedInDirection(View v, boolean isRightOrDown) {
                    // This method ignores the swipe direction parameter and behaves
                    // identically to canChildBeDismissed. See b/131242807 for context.
                    return canChildBeDismissed(v);
                }
            };

    private void logHandleChildViewDismissed(View view) {
        if (mLogger != null && view instanceof ExpandableNotificationRow row) {
            mLogger.logOnSwipeEnd(row.getLoggingKey(),
                    /* reason = */"handleChildViewDismissed", mView.getClearAllInProgress());
        }
    }

    private void logOnChildDismissed(View view) {
        if (mLogger != null && view instanceof  ExpandableNotificationRow enr) {
            mLogger.logOnChildDismissed(enr.getLoggingKey(), mView.getClearAllInProgress());
        }
    }

    private final OnHeadsUpChangedListener mOnHeadsUpChangedListener =
            new OnHeadsUpChangedListener() {
                @Override
                public void onHeadsUpPinnedModeChanged(PinnedStatus pinnedStatus) {
                    SceneContainerFlag.assertInLegacyMode();
                    mView.setInHeadsUpPinnedMode(pinnedStatus.isPinned());
                }

                @Override
                public void onHeadsUpStateChanged(@NonNull AlertModel alert,
                        boolean isHeadsUp) {
                    SceneContainerFlag.assertInLegacyMode();
                    final NotificationEntry entry = alert.getEntry();
                    final AlertModel topAlert = mHeadsUpManager.getTopEntry();
                    if (topAlert != null) {
                        final NotificationEntry topEntry = topAlert.getEntry();
                        if (topEntry != null) {
                            mView.setTopHeadsUpRow(topEntry.getRow());
                        } else {
                            mView.setTopHeadsUpRow(null);
                        }
                    }
                    if (entry != null) {
                        generateHeadsUpAnimation(entry, isHeadsUp);
                    }
                }
            };

    @Inject
    public NotificationStackScrollLayoutController(
            NotificationStackScrollLayout view,
            @Named(ALLOW_NOTIFICATION_LONG_PRESS_NAME) boolean allowLongPress,
            NotificationGutsManager notificationGutsManager,
            NotificationsController notificationsController,
            NotificationVisibilityProvider visibilityProvider,
            NotificationWakeUpCoordinator wakeUpCoordinator,
            HeadsUpManager headsUpManager,
            Provider<IStatusBarService> statusBarService,
            NotificationRoundnessManager notificationRoundnessManager,
            TunerService tunerService,
            DynamicPrivacyController dynamicPrivacyController,
            @ShadeDisplayAware ConfigurationController configurationController,
            SysuiStatusBarStateController statusBarStateController,
            KeyguardMediaController keyguardMediaController,
            KeyguardBypassController keyguardBypassController,
            PowerInteractor powerInteractor,
            NotificationLockscreenUserManager lockscreenUserManager,
            MetricsLogger metricsLogger,
            ColorUpdateLogger colorUpdateLogger,
            DumpManager dumpManager,
            FalsingCollector falsingCollector,
            FalsingManager falsingManager,
            NotificationSwipeHelper.Builder notificationSwipeHelperBuilder,
            GroupExpansionManager groupManager,
            NotifPipeline notifPipeline,
            NotifCollection notifCollection,
            LockscreenShadeTransitionController lockscreenShadeTransitionController,
            UiEventLogger uiEventLogger,
            VisibilityLocationProviderDelegator visibilityLocationProviderDelegator,
            NotificationListViewBinder viewBinder,
            ShadeController shadeController,
            Provider<WindowRootView> windowRootView,
            InteractionJankMonitor jankMonitor,
            StackStateLogger stackLogger,
            NotificationStackScrollLogger logger,
            NotificationStackSizeCalculator notificationStackSizeCalculator,
            NotificationTargetsHelper notificationTargetsHelper,
            SecureSettings secureSettings,
            NotificationDismissibilityProvider dismissibilityProvider,
            ActivityStarter activityStarter,
            SplitShadeStateController splitShadeStateController,
            SensitiveNotificationProtectionController sensitiveNotificationProtectionController,
            MagneticNotificationRowManager magneticNotificationRowManager,
            NotificationSectionsManager sectionsManager,
            HeadsUpNotificationInteractor headsUpNotificationInteractor,
            DisplayStateInteractor displayStateInteractor,
            SharedContainerTransitionAnimator sharedContainerTransitionAnimator,
            JavaAdapter javaAdapter) {
        mView = view;
        mViewBinder = viewBinder;
        mStackStateLogger = stackLogger;
        mLogger = logger;
        mAllowLongPress = allowLongPress;
        mNotificationGutsManager = notificationGutsManager;
        mNotificationsController = notificationsController;
        mVisibilityProvider = visibilityProvider;
        mWakeUpCoordinator = wakeUpCoordinator;
        mHeadsUpManager = headsUpManager;
        if (SceneContainerFlag.isEnabled()) {
            mHeadsUpTouchHelper = new HeadsUpTouchHelper(
                    mHeadsUpManager,
                    headsUpNotificationInteractor,
                    statusBarService.get(),
                    getHeadsUpCallback(),
                    getHeadsUpNotificationViewController()
            );
        }
        mNotificationRoundnessManager = notificationRoundnessManager;
        mTunerService = tunerService;
        mDynamicPrivacyController = dynamicPrivacyController;
        mConfigurationController = configurationController;
        mStatusBarStateController = statusBarStateController;
        mKeyguardMediaController = keyguardMediaController;
        mKeyguardBypassController = keyguardBypassController;
        mPowerInteractor = powerInteractor;
        mLockscreenUserManager = lockscreenUserManager;
        mMetricsLogger = metricsLogger;
        mColorUpdateLogger = colorUpdateLogger;
        mDumpManager = dumpManager;
        mLockscreenShadeTransitionController = lockscreenShadeTransitionController;
        mFalsingCollector = falsingCollector;
        mFalsingManager = falsingManager;
        mNotificationSwipeHelperBuilder = notificationSwipeHelperBuilder;
        mJankMonitor = jankMonitor;
        mNotificationStackSizeCalculator = notificationStackSizeCalculator;
        mGroupExpansionManager = groupManager;
        mNotifPipeline = notifPipeline;
        mNotifCollection = notifCollection;
        mUiEventLogger = uiEventLogger;
        mVisibilityLocationProviderDelegator = visibilityLocationProviderDelegator;
        mShadeController = shadeController;
        mWindowRootView = windowRootView;
        mNotificationTargetsHelper = notificationTargetsHelper;
        mSecureSettings = secureSettings;
        mDismissibilityProvider = dismissibilityProvider;
        mActivityStarter = activityStarter;
        mSensitiveNotificationProtectionController = sensitiveNotificationProtectionController;
        if (!SceneContainerFlag.isEnabled()) {
            mView.passSplitShadeStateController(splitShadeStateController);
        }
        mMagneticNotificationRowManager = magneticNotificationRowManager;
        mSectionsManager = sectionsManager;
        mHeadsUpNotificationInteractor = headsUpNotificationInteractor;
        mDisplayStateInteractor = displayStateInteractor;
        mSharedContainerTransitionAnimator = sharedContainerTransitionAnimator;
        mJavaAdapter = javaAdapter;
        if (SceneContainerFlag.isEnabled()) {
            mWakeUpCoordinator.setStackScroller(this);
        }
        mDumpManager.registerDumpable(this);
        updateResources();
        setUpView();
    }

    private void setUpView() {
        mView.setStackStateLogger(mStackStateLogger);
        mView.setController(this);
        mView.setLogger(mLogger);
        mTouchHandler = new TouchHandler();
        mView.setTouchHandler(mTouchHandler);
        mView.setResetUserExpandedStatesRunnable(mNotificationsController::resetUserExpandedStates);
        mView.setClearAllAnimationListener(this::onAnimationEnd);
        mView.setClearAllListener((selection) -> mUiEventLogger.log(
                NotificationPanelEvent.fromSelection(selection)));
        mView.setClearAllFinishedWhilePanelExpandedRunnable(() -> {
            final Runnable doCollapseRunnable = () ->
                    mShadeController.animateCollapseShade(CommandQueue.FLAG_EXCLUDE_NONE);
            mView.postDelayed(doCollapseRunnable, /* delayMillis = */ DELAY_BEFORE_SHADE_CLOSE);
        });
        mDumpManager.registerDumpable(mView);

        mKeyguardBypassController.registerOnBypassStateChangedListener(
                isEnabled -> mNotificationRoundnessManager.setShouldRoundPulsingViews(!isEnabled));
        mNotificationRoundnessManager.setShouldRoundPulsingViews(
                !mKeyguardBypassController.getBypassEnabled());

        mSwipeHelper = mNotificationSwipeHelperBuilder
                .setNotificationCallback(mNotificationCallback)
                .setOnMenuEventListener(mMenuEventListener)
                .build();

        mMagneticNotificationRowManager.setInfoProvider(mMagneticSwipeInfoProvider);

        mNotifPipeline.addCollectionListener(new NotifCollectionListener() {
            @Override
            public void onEntryUpdated(NotificationEntry entry) {
                mView.onEntryUpdated(entry);
            }
        });

        mView.initView(mView.getContext(), mSwipeHelper, mNotificationStackSizeCalculator);
        mView.setKeyguardBypassEnabled(mKeyguardBypassController.getBypassEnabled());
        mKeyguardBypassController
                .registerOnBypassStateChangedListener(mView::setKeyguardBypassEnabled);

        if (!SceneContainerFlag.isEnabled()) {
            mHeadsUpManager.addListener(mOnHeadsUpChangedListener);
        }
        mHeadsUpManager.setAnimationStateHandler(mView::setHeadsUpGoingAwayAnimationsAllowed);

        mLockscreenShadeTransitionController.setStackScroller(this);

        mLockscreenUserManager.addUserChangedListener(mLockscreenUserChangeListener);
        if (SceneContainerFlag.isEnabled()) {
            mLockscreenUserManager.addNotificationStateChangedListener(
                    mLockscreenModeChangedListener);
        }

        mVisibilityLocationProviderDelegator.setDelegate(this::isInVisibleLocation);

        mTunerService.addTunable(
                (key, newValue) -> {
                    switch (key) {
                        case Settings.Secure.NOTIFICATION_HISTORY_ENABLED:
                            mHistoryEnabled = null;  // invalidate
                            break;
                    }
                },
                Settings.Secure.NOTIFICATION_HISTORY_ENABLED);

        mKeyguardMediaController.setVisibilityChangedListener(visible -> {
            if (visible) {
                mView.generateAddAnimation(
                        mKeyguardMediaController.getSinglePaneContainer(),
                        false /*fromMoreCard */);
            } else {
                mView.generateRemoveAnimation(mKeyguardMediaController.getSinglePaneContainer());
            }
            mView.requestChildrenUpdate();
            return kotlin.Unit.INSTANCE;
        });

        mSensitiveNotificationProtectionController
                .registerSensitiveStateListener(mSensitiveStateChangedListener);

        if (mView.isAttachedToWindow()) {
            mOnAttachStateChangeListener.onViewAttachedToWindow(mView);
        }
        mView.addOnAttachStateChangeListener(mOnAttachStateChangeListener);

        mGroupExpansionManager.registerGroupExpansionChangeListener(
                (changedRow, expanded) -> mView.onGroupExpandChanged(changedRow, expanded));

        mViewBinder.bindWhileAttached(mView, this);
    }

    /**
     * Adds the given notification row view's Expandable to the list of currently active HUNs. If
     * the row's key is already in the list, this is a no-op.
     */
    public void addActiveHun(ExpandableNotificationRow row) {
        StatusBarHeadline.expectInNewMode();
        mHunExpandables.put(row.getKey(), row.getViewState().getExpandable());
        mHeadsUpNotificationInteractor.setHunExpandables(mHunExpandables);
    }

    /**
     * Removes the Expandable associated with the given notification key from the list of currently
     * active HUNs. If the key is not currently in the list, this is a no-op.
     */
    public void removeActiveHun(String key) {
        StatusBarHeadline.expectInNewMode();
        mHunExpandables.remove(key);
        mHeadsUpNotificationInteractor.removeVisibleHun(key);
        mHeadsUpNotificationInteractor.setHunExpandables(mHunExpandables);
    }

    /** Updates the collection of currently active chip expandables to reflect the given map. */
    public void setChipExpandables(Map<String, Expandable> expandables) {
        mChipExpandables.clear();
        mChipExpandables.putAll(expandables);
    }

    public boolean isLargeScreen() {
        return mIsLargeScreen;
    }

    /**
     * Triggers an origin appear animation for the given notification row from the matching chip.
     *
     * @param row The notification view to animate from the chip.
     * @return true if the origin animation was successfully requested, and false otherwise.
     */
    public boolean performOriginAppearAnimation(ExpandableNotificationRow row) {
        StatusBarHeadline.expectInNewMode();

        Expandable chipExpandable = mChipExpandables.get(row.getKey());
        Expandable hunExpandable = row.getViewState().getExpandable();
        if (chipExpandable == null || hunExpandable == null) {
            // The origin animation won't run, so this state needs to be reset here.
            onOriginAnimationAborted(row, /* chip= */ null, /* cuj= */ null);
            return false;
        }

        // Make sure that the HUN is marked to be invisible to avoid flickers before the animation
        // starts.
        hunExpandable.markWaitingToAnimateIn();

        int cuj = Cuj.CUJ_NOTIFICATION_HEADS_UP_EXPAND_FROM_STATUS_BAR;
        mJavaAdapter.runSuspend(
                mSharedContainerTransitionAnimator.createRunAnimationTask(
                        chipExpandable,
                        hunExpandable,
                        /* onStart= */ () -> {
                            mHeadsUpNotificationInteractor.addVisibleHun(row.getKey());
                            mJankMonitor.begin(row, cuj);
                        },
                        /* onEnd= */ () -> mJankMonitor.end(cuj)),
                unused -> Unit.INSTANCE,
                exception -> {
                    onOriginAnimationAborted(row, chipExpandable, cuj);
                    return Unit.INSTANCE;
                },
                throwable -> {
                    onOriginAnimationAborted(row, chipExpandable, cuj);
                    return Unit.INSTANCE;
                });

        return true;
    }

    /**
     * Triggers an origin disappear animation for the given notification row into the matching chip,
     * then executes the requested follow-up. If no chip is available, the follow-up is executed
     * directly.
     *
     * @param row The notification view to animate into the chip.
     * @param then The follow-up task to execute at the end of the animation, which consumes a
     *             success boolean.
     */
    public void performOriginDisappearAnimation(
            ExpandableNotificationRow row, Consumer<Boolean> then) {
        StatusBarHeadline.expectInNewMode();

        Expandable chipExpandable = mChipExpandables.get(row.getKey());
        Expandable hunExpandable = row.getViewState().getExpandable();
        if (chipExpandable == null || hunExpandable == null) {
            // The origin animation won't run, so this state needs to be reset here.
            onOriginAnimationAborted(row, /* chip= */ null, /* cuj= */ null);
            then.accept(/* success= */ false);
            return;
        }

        // Make sure that the chip expandable is present and marked to be invisible for the
        // animation start.
        chipExpandable.markWaitingToAnimateIn();
        mHeadsUpNotificationInteractor.removeVisibleHun(row.getKey());

        int cuj = Cuj.CUJ_NOTIFICATION_HEADS_UP_COLLAPSE_INTO_STATUS_BAR;
        mJavaAdapter.runSuspend(
                mSharedContainerTransitionAnimator.createRunAnimationTask(
                        hunExpandable,
                        chipExpandable,
                        /* onStart= */ () -> mJankMonitor.begin(row, cuj),
                        /* onEnd= */ () -> {
                            then.accept(/* success= */ true);
                            mJankMonitor.end(cuj);
                        }),
                unused -> Unit.INSTANCE,
                exception -> {
                    onOriginAnimationAborted(row, chipExpandable, cuj);
                    then.accept(/* success= */ false);
                    return Unit.INSTANCE;
                },
                throwable -> {
                    onOriginAnimationAborted(row, chipExpandable, cuj);
                    then.accept(/* success= */ false);
                    return Unit.INSTANCE;
                });
    }

    /** Resets a row's internal state following a failure to run or complete an origin animation. */
    public void onOriginAnimationAborted(
            ExpandableNotificationRow row, @Nullable Expandable chip, @Nullable Integer cuj) {
        row.setSharedContainerAnimationRunning(false);
        if (row.getViewState().getExpandable() != null) {
            row.getViewState().getExpandable().resetVisibilityOverrides();
        }
        if (chip != null) {
            chip.resetVisibilityOverrides();
        }
        if (cuj != null) {
            mJankMonitor.cancel(cuj);
        }
    }

    public void setApplyHunTranslation(boolean apply) {
        mView.setApplyHunTranslation(apply);
    }

    private boolean isInVisibleLocation(NotificationEntry entry) {
        ExpandableNotificationRow row = entry.getRow();
        if (row == null) {
            return false;
        }

        ExpandableViewState childViewState = row.getViewState();
        if ((childViewState.location & ExpandableViewState.VISIBLE_LOCATIONS) == 0) {
            return false;
        }

        return row.getVisibility() == View.VISIBLE;
    }

    public void addOnExpandedHeightChangedListener(BiConsumer<Float, Float> listener) {
        mView.addOnExpandedHeightChangedListener(listener);
    }

    public void removeOnExpandedHeightChangedListener(BiConsumer<Float, Float> listener) {
        mView.removeOnExpandedHeightChangedListener(listener);
    }

    public void addOnLayoutChangeListener(View.OnLayoutChangeListener listener) {
        mView.addOnLayoutChangeListener(listener);
    }

    public void removeOnLayoutChangeListener(View.OnLayoutChangeListener listener) {
        mView.removeOnLayoutChangeListener(listener);
    }

    public void setHeadsUpAppearanceController(HeadsUpAppearanceController controller) {
        mHeadsUpAppearanceController = controller;
        mView.setHeadsUpAppearanceController(controller);
    }

    public float getAppearFraction() {
        return mView.getAppearFraction();
    }

    public float getExpandedHeight() {
        return mView.getExpandedHeight();
    }

    public void requestLayout() {
        mView.requestLayout();
    }

    public void addOneShotPreDrawListener(Runnable runnable) {
        OneShotPreDrawListener.add(mView, runnable);
    }

    public Display getDisplay() {
        return mView.getDisplay();
    }

    public WindowInsets getRootWindowInsets() {
        return mView.getRootWindowInsets();
    }

    public int getRight() {
        SceneContainerFlag.assertInLegacyMode();
        return mView.getRight();
    }

    public boolean isLayoutRtl() {
        return mView.isLayoutRtl();
    }

    /**
     * @return the left of the view.
     */
    public int getLeft() {
        SceneContainerFlag.assertInLegacyMode();
        return mView.getLeft();
    }

    /**
     * @return the top of the view.
     */
    public int getTop() {
        SceneContainerFlag.assertInLegacyMode();
        return mView.getTop();
    }

    /**
     * @return the bottom of the view.
     */
    public int getBottom() {
        SceneContainerFlag.assertInLegacyMode();
        return mView.getBottom();
    }

    public float getTranslationX() {
        return mView.getTranslationX();
    }

    /** Set view y-translation */
    public void setTranslationY(float translationY) {
        mView.setTranslationY(translationY);
    }

    /** Set view x-translation */
    public void setTranslationX(float translationX) {
        mView.setTranslationX(translationX);
    }

    public int indexOfChild(View view) {
        return mView.indexOfChild(view);
    }

    public void setOnHeightChangedListener(
            ExpandableView.OnHeightChangedListener listener) {
        mView.setOnHeightChangedListener(listener);
    }

    /**
     * Invoked in addition to {@see #setOnHeightChangedListener}
     */
    public void setOnHeightChangedRunnable(Runnable r) {
        mView.setOnHeightChangedRunnable(r);
    }

    /**
     * Invoked when a top-level notification(one with NSSL as parent, not group-child) is removed
     * from the lockscreen NSSL.
     */
    public void setOnKeyguardTopLevelNotificationRemovedRunnable(Runnable r) {
        mView.setOnKeyguardTopLevelNotificationRemovedRunnable(r);
    }

    public void setOverscrollTopChangedListener(
            OnOverscrollTopChangedListener listener) {
        SceneContainerFlag.assertInLegacyMode();
        mView.setOverscrollTopChangedListener(listener);
    }

    public void setOnEmptySpaceClickListener(
            OnEmptySpaceClickListener listener) {
        SceneContainerFlag.assertInLegacyMode();
        mView.setOnEmptySpaceClickListener(listener);
    }

    public void setTrackingHeadsUp(ExpandableNotificationRow row, String caller) {
        if (HeadsUpTouchHelper.DEBUG) {
            String key = "null";
            if (row != null) {
                key = row.getKey();
            }
            Log.i(HeadsUpTouchHelper.TAG, caller + " => NSSLC.setTrackingHeadsUp: " + key);
        }
        mView.setTrackingHeadsUp(row);
    }

    public void wakeUpFromPulse() {
        mView.wakeUpFromPulse();
    }

    public boolean isPulseExpanding() {
        return mView.isPulseExpanding();
    }

    public void setOnPulseHeightChangedListener(Runnable listener) {
        mView.setOnPulseHeightChangedListener(listener);
    }

    public void setDozeAmount(float amount) {
        mView.setDozeAmount(amount);
    }

    public void setHideAmount(float linearAmount, float amount) {
        mView.setHideAmount(linearAmount, amount);
    }

    public void notifyHideAnimationStart(boolean hide) {
        mView.notifyHideAnimationStart(hide);
    }

    public float setPulseHeight(float height) {
        return mView.setPulseHeight(height);
    }

    public void getLocationOnScreen(int[] outLocation) {
        mView.getLocationOnScreen(outLocation);
    }

    public ExpandableView getChildAtRawPosition(float x, float y) {
        return mView.getChildAtRawPosition(x, y);
    }

    public ViewGroup.LayoutParams getLayoutParams() {
        return mView.getLayoutParams();
    }

    /**
     * Updates layout parameters on the root view
     */
    public void setLayoutParams(ViewGroup.LayoutParams lp) {
        mView.setLayoutParams(lp);
    }

    public void setIsFullWidth(boolean isFullWidth) {
        mView.setIsFullWidth(isFullWidth);
    }

    public boolean isAddOrRemoveAnimationPending() {
        SceneContainerFlag.assertInLegacyMode();
        return mView != null && mView.isAddOrRemoveAnimationPending();
    }

    public boolean isHistoryEnabled() {
        Boolean historyEnabled = mHistoryEnabled;
        if (historyEnabled == null) {
            if (mView == null || mView.getContext() == null) {
                Log.wtf(TAG, "isHistoryEnabled failed to initialize its value");
                return false;
            }
            mHistoryEnabled = historyEnabled = mSecureSettings.getIntForUser(
                    Settings.Secure.NOTIFICATION_HISTORY_ENABLED,
                    0,
                    UserHandle.USER_CURRENT) == 1;
        }
        return historyEnabled;
    }

    public int getIntrinsicContentHeight() {
        SceneContainerFlag.assertInLegacyMode();
        return (int) mView.getIntrinsicContentHeight();
    }

    /**
     * Dispatch a touch to the scene container framework.
     * TODO(b/316965302): Replace findViewById to avoid DFS
     */
    public void sendTouchToSceneFramework(MotionEvent ev) {
        View sceneContainer = mWindowRootView.get()
                .findViewById(R.id.scene_container_root_composable);
        if (sceneContainer != null) {
            sceneContainer.dispatchTouchEvent(ev);
        }
    }

    public void setIntrinsicPadding(int intrinsicPadding) {
        SceneContainerFlag.assertInLegacyMode();
        mView.setIntrinsicPadding(intrinsicPadding);
    }

    public int getHeight() {
        return mView.getHeight();
    }

    public int getChildCount() {
        return mView.getChildCount();
    }

    public ExpandableView getChildAt(int i) {
        return (ExpandableView) mView.getChildAt(i);
    }

    public void goToFullShade(long delay) {
        SceneContainerFlag.assertInLegacyMode();
        mView.animateGoToFullShade(delay);
    }

    public void setOverScrollAmount(float amount, boolean onTop, boolean animate,
            boolean cancelAnimators) {
        mView.setOverScrollAmount(amount, onTop, animate, cancelAnimators);
    }

    public void setOverScrollAmount(float amount, boolean onTop, boolean animate) {
        mView.setOverScrollAmount(amount, onTop, animate);
    }

    public void resetScrollPosition() {
        mView.resetScrollPosition();
    }

    public void setShouldShowShelfOnly(boolean shouldShowShelfOnly) {
        mView.setShouldShowShelfOnly(shouldShowShelfOnly);
    }

    public void cancelLongPress() {
        mView.cancelLongPress();
    }

    public float getX() {
        SceneContainerFlag.assertInLegacyMode();
        return mView.getX();
    }

    public boolean isBelowLastNotification(float x, float y) {
        SceneContainerFlag.assertInLegacyMode();
        return mView.isBelowLastNotification(x, y);
    }

    public float getWidth() {
        SceneContainerFlag.assertInLegacyMode();
        return mView.getWidth();
    }

    public float getOpeningHeight() {
        SceneContainerFlag.assertInLegacyMode();
        return mView.getOpeningHeight();
    }

    public float getBottomMostNotificationBottom() {
        SceneContainerFlag.assertInLegacyMode();
        return mView.getBottomMostNotificationBottom();
    }

    public void checkSnoozeLeavebehind() {
        if (mView.getCheckSnoozeLeaveBehind()) {
            mNotificationGutsManager.closeAndSaveGuts(true /* removeLeavebehind */,
                    false /* force */, false /* removeControls */, -1 /* x */, -1 /* y */,
                    false /* resetMenu */);
            mView.setCheckForLeaveBehind(false);
        }
    }

    public void setQsFullScreen(boolean fullScreen) {
        mView.setQsFullScreen(fullScreen);
    }

    public void setScrollingEnabled(boolean enabled) {
        SceneContainerFlag.assertInLegacyMode();
        mView.setScrollingEnabled(enabled);
    }

    public void setQsExpansionFraction(float expansionFraction) {
        SceneContainerFlag.assertInLegacyMode();
        mView.setQsExpansionFraction(expansionFraction);
    }

    public void setOnStackYChanged(Consumer<Boolean> onStackYChanged) {
        SceneContainerFlag.assertInLegacyMode();
        mView.setOnStackYChanged(onStackYChanged);
    }

    public float getNotificationSquishinessFraction() {
        SceneContainerFlag.assertInLegacyMode();
        return mView.getNotificationSquishinessFraction();
    }

    public float calculateAppearFractionBypass() {
        SceneContainerFlag.assertInLegacyMode();
        return mView.calculateAppearFractionBypass();
    }

    public void updateTopPadding(float qsHeight, boolean animate) {
        SceneContainerFlag.assertInLegacyMode();
        mView.updateTopPadding(qsHeight, animate);
    }

    public boolean isScrolledToBottom() {
        SceneContainerFlag.assertInLegacyMode();
        return mView.isScrolledToBottom();
    }

    public int getNotGoneChildCount() {
        SceneContainerFlag.assertInLegacyMode();
        return mView.getNotGoneChildCount();
    }

    public float getIntrinsicPadding() {
        SceneContainerFlag.assertInLegacyMode();
        return mView.getIntrinsicPadding();
    }

    public float getLayoutMinHeight() {
        SceneContainerFlag.assertInLegacyMode();
        return mView.getLayoutMinHeight();
    }

    public int getEmptyBottomMargin() {
        SceneContainerFlag.assertInLegacyMode();
        return mView.getEmptyBottomMargin();
    }

    public float getTopPaddingOverflow() {
        return mView.getTopPaddingOverflow();
    }

    public int getTopPadding() {
        SceneContainerFlag.assertInLegacyMode();
        return mView.getTopPadding();
    }

    public float getEmptyShadeViewHeight() {
        SceneContainerFlag.assertInLegacyMode();
        return mView.getEmptyShadeViewHeight();
    }

    /**
     * Controls fading out Notifications during animations over the LockScreen, such opening or
     * closing the shade. Note that we don't restrict Notification alpha in certain cases,
     * like when the Shade is opened from a HUN.
     */
    public void setMaxAlphaForKeyguard(float alpha, String source) {
        mMaxAlphaForKeyguard = alpha;
        mMaxAlphaForKeyguardSource = source;
        updateAlpha();
        if (DEBUG) {
            Log.d(TAG, "setMaxAlphaForKeyguard=" + alpha + " --- from: " + source);
        }
    }

    private void setMaxAlphaForUnhide(float alpha) {
        mMaxAlphaForUnhide = alpha;
        updateAlpha();
    }

    /**
     * Sets the max alpha value for notifications when idle on the glanceable hub or when
     * transitioning to/from the glanceable hub.
     */
    public void setMaxAlphaForGlanceableHub(float alpha) {
        mMaxAlphaForGlanceableHub = alpha;
        updateAlpha();
    }

    /**
     * Max alpha from the containing view. Used by brightness slider as an example.
     */
    public void setMaxAlphaFromView(float alpha) {
        mMaxAlphaFromView = alpha;
        updateAlpha();
    }

    /**
     * Max alpha for rebind.
     *
     * Used to hide notifications while rebiding is in progress (e.g. after a density change).
     */
    public void setMaxAlphaForRebind(float alpha) {
        mMaxAlphaForRebind = alpha;
        updateAlpha();
    }

    /**
     * Applies a blur effect to the view.
     *
     * @param blurRadius Radius of blur
     */
    public void setBlurRadius(float blurRadius) {
        String blurTrackName =
                "NotificationStackScrollLayoutController";
        if (blurRadius > 0.0f) {
            debugLog(() ->
                    "Setting blur RenderEffect for NotificationStackScrollLayoutController with "
                            + "radius " + blurRadius);
            mView.setRenderEffect(RenderEffect.createBlurEffect(
                    blurTrackName,
                    blurRadius,
                    blurRadius,
                    Shader.TileMode.CLAMP));
        } else {
            RenderEffect.endTracing(blurTrackName);
            debugLog(() ->
                    "Resetting blur RenderEffect for NotificationStackScrollLayoutController");
            mView.setRenderEffect(null);
        }
    }

    private void updateAlpha() {
        if (mView != null) {
            float newAlpha = mMaxAlphaFromView;
            newAlpha = Math.min(newAlpha, mMaxAlphaForUnhide);
            newAlpha = Math.min(newAlpha, mMaxAlphaForRebind);
            newAlpha = Math.min(newAlpha, mMaxAlphaForGlanceableHub);
            newAlpha = Math.min(newAlpha, mMaxAlphaForKeyguard);
            mView.setAlpha(newAlpha);
        }
    }

    public float getAlpha() {
        return mView.getAlpha();
    }

    public void setSuppressChildrenMeasureAndLayout(boolean suppressLayout) {
        mView.suppressChildrenMeasureAndLayout(suppressLayout);
    }

    public void updateNotificationsContainerVisibility(boolean visible, boolean animate) {
        if (mHideAlphaAnimator != null) {
            mHideAlphaAnimator.cancel();
        }

        final float targetAlpha = visible ? 1f : 0f;

        if (animate) {
            mHideAlphaAnimator = createAlphaAnimator(targetAlpha);
            mHideAlphaAnimator.start();
        } else {
            HIDE_ALPHA_PROPERTY.set(this, targetAlpha);
        }
    }

    /**
     * Sets whether the nssl should be visible or not. Used during notification rebinding, to hide
     * possible flickers that happen when display density changes. (e.g. as a result of the shade
     * moving to a different display.)
     */
    public void updateContainerVisibilityForRebind(boolean visible, boolean animate) {
        if (mRebindAlphaAnimator != null) {
            mRebindAlphaAnimator.cancel();
        }

        final float targetAlpha = visible ? 1f : 0f;

        if (animate) {
            mRebindAlphaAnimator = createAlphaAnimatorForRebind(targetAlpha);
            mRebindAlphaAnimator.start();
        } else {
            HIDE_DURING_REBINDING_PROPERTY.set(this, targetAlpha);
        }
    }

    private ObjectAnimator createAlphaAnimator(float targetAlpha) {
        final ObjectAnimator objectAnimator = ObjectAnimator
                .ofFloat(this, HIDE_ALPHA_PROPERTY, targetAlpha);
        objectAnimator.setInterpolator(STANDARD);
        objectAnimator.setDuration(ANIMATION_DURATION_STANDARD);
        return objectAnimator;
    }

    private ObjectAnimator createAlphaAnimatorForRebind(float targetAlpha) {
        final ObjectAnimator objectAnimator = ObjectAnimator
                .ofFloat(this, HIDE_DURING_REBINDING_PROPERTY, targetAlpha);
        objectAnimator.setInterpolator(STANDARD);
        objectAnimator.setDuration(ANIMATION_DURATION_STANDARD);
        return objectAnimator;
    }

    public float calculateAppearFraction(float height) {
        SceneContainerFlag.assertInLegacyMode();
        return mView.calculateAppearFraction(height);
    }

    public void onExpansionStarted() {
        SceneContainerFlag.assertInLegacyMode();
        mView.onExpansionStarted();
        checkSnoozeLeavebehind();
    }

    public void onExpansionStopped() {
        SceneContainerFlag.assertInLegacyMode();
        mView.setCheckForLeaveBehind(false);
        mView.onExpansionStopped();
    }

    public void onPanelTrackingStarted() {
        mView.onPanelTrackingStarted();
    }

    public void onPanelTrackingStopped() {
        mView.onPanelTrackingStopped();
    }

    public void setHeadsUpBoundaries(int height, int bottomBarHeight) {
        SceneContainerFlag.assertInLegacyMode();
        mView.setHeadsUpBoundaries(height, bottomBarHeight);
    }

    public void setPanelFlinging(boolean flinging) {
        SceneContainerFlag.assertInLegacyMode();
        mView.setPanelFlinging(flinging);
    }

    /**
     * Set the visibility of the view.
     *
     * @param visible either the view is visible or not.
     */
    public void updateVisibility(boolean visible) {
        mView.setVisibility(visible ? View.VISIBLE : View.INVISIBLE);
    }

    public boolean isShowingEmptyShadeView() {
        SceneContainerFlag.assertInLegacyMode();
        return mView.isEmptyShadeViewVisible();
    }

    public void setHeadsUpAnimatingAway(boolean headsUpAnimatingAway) {
        SceneContainerFlag.assertInLegacyMode();
        mView.setHeadsUpAnimatingAway(headsUpAnimatingAway);
    }

    public HeadsUpTouchHelper.Callback getHeadsUpCallback() {
        return mView.getHeadsUpCallback();
    }

    public void forceNoOverlappingRendering(boolean force) {
        mView.forceNoOverlappingRendering(force);
    }

    public void setExpandingVelocity(float velocity) {
        mView.setExpandingVelocity(velocity);
    }

    public void setExpandedHeight(float expandedHeight) {
        SceneContainerFlag.assertInLegacyMode();
        mView.setExpandedHeight(expandedHeight);
    }

    public void setQsHeaderBoundsProvider(QSHeaderBoundsProvider qsHeaderBoundsProvider) {
        mView.setQsHeaderBoundsProvider(qsHeaderBoundsProvider);
    }

    public void setAnimationsEnabled(boolean enabled) {
        mView.setAnimationsEnabled(enabled);
    }

    public void setDozing(boolean dozing, boolean animate) {
        SceneContainerFlag.assertInLegacyMode();
        mView.setDozing(dozing);
    }

    public void setPulsing(boolean pulsing, boolean animatePulse) {
        mView.setPulsing(pulsing, animatePulse);
    }

    /**
     * Set the maximum number of notifications that can currently be displayed
     */
    public void setMaxDisplayedNotifications(int maxNotifications) {
        SceneContainerFlag.assertInLegacyMode();
        mNotificationListContainer.setMaxDisplayedNotifications(maxNotifications);
    }

    /**
     * This is used for debugging only; it will be used to draw the otherwise invisible line which
     * NotificationPanelViewController treats as the bottom when calculating how many notifications
     * appear on the keyguard.
     * Setting a negative number will disable rendering this line.
     */
    public void setKeyguardBottomPaddingForDebug(float keyguardBottomPadding) {
        mView.setKeyguardBottomPadding(keyguardBottomPadding);
    }

    public RemoteInputController.Delegate createDelegate() {
        return new RemoteInputController.Delegate() {
            public void setRemoteInputActive(RemoteInputEntryAdapter entry,
                    boolean remoteInputActive) {
                if (SceneContainerFlag.isEnabled()) {
                    setRemoteInputActiveRow(entry, remoteInputActive);
                }
                entry.setRemoteInputActive(mHeadsUpManager, remoteInputActive);
                entry.notifyHeightChanged(true /* needsAnimation */);
            }

            public void lockScrollTo(ExpandableNotificationRow row) {
                if (!SceneContainerFlag.isEnabled()) {
                    mView.lockScrollTo(row);
                }
            }

            public void requestDisallowLongPressAndDismiss() {
                mView.requestDisallowLongPress();
                mView.requestDisallowDismiss();
            }

            private void setRemoteInputActiveRow(RemoteInputEntryAdapter entry,
                    boolean remoteInputActive) {
                ExpandableNotificationRow row = entry.getRow();
                mView.requestScrollToRemoteInput(remoteInputActive ? row : null);
            }
        };
    }

    public void onUpdateRowStates() {
        mView.onUpdateRowStates();
    }

    public void runAfterAnimationFinished(Runnable r) {
        mView.runAfterAnimationFinished(r);
    }

    public ExpandableView getFirstChildNotGone() {
        SceneContainerFlag.assertInLegacyMode();
        return mView.getFirstChildNotGone();
    }

    /** Sets the list of visible status bar notification chips. */
    public void updateVisibleStatusBarNotificationChips(Map<String, RectF> visibleStatusBarChips) {
        mVisibleStatusBarNotificationChips = visibleStatusBarChips;
    }

    public void generateHeadsUpAnimation(NotificationEntry entry, boolean isHeadsUp) {
        RectF chipBounds = mVisibleStatusBarNotificationChips.getOrDefault(entry.getKey(), null);
        mView.generateHeadsUpAnimation(entry, isHeadsUp, chipBounds);
    }

    public void setMaxTopPadding(int padding) {
        SceneContainerFlag.assertInLegacyMode();
        mView.setMaxTopPadding(padding);
    }

    public int getTransientViewCount() {
        return mView.getTransientViewCount();
    }

    public NotificationStackScrollLayout getView() {
        return mView;
    }

    NotificationRoundnessManager getNotificationRoundnessManager() {
        return mNotificationRoundnessManager;
    }

    public NotificationListContainer getNotificationListContainer() {
        return mNotificationListContainer;
    }

    public void resetCheckSnoozeLeavebehind() {
        mView.resetCheckSnoozeLeavebehind();
    }

    private DismissedByUserStats getDismissedByUserStats(NotificationEntry entry) {
        return new DismissedByUserStats(
                DISMISSAL_SHADE,
                DISMISS_SENTIMENT_NEUTRAL,
                mVisibilityProvider.obtain(entry, true));
    }

    private DismissedByUserStats getDismissedByUserStats(String entryKey) {
        return new DismissedByUserStats(
                DISMISSAL_SHADE,
                DISMISS_SENTIMENT_NEUTRAL,
                mVisibilityProvider.obtain(entryKey, true));
    }

    private View getGutsView() {
        NotificationGuts guts = mNotificationGutsManager.getExposedGuts();
        NotificationMenuRowPlugin menuRow = mSwipeHelper.getCurrentMenuRow();
        View translatingParentView = mSwipeHelper.getTranslatingParentView();
        View view = null;
        if (guts != null && !guts.getGutsContent().isLeavebehind()) {
            // Only close visible guts if they're not a leavebehind.
            view = guts;
        } else if (menuRow != null && menuRow.isMenuVisible()
                && translatingParentView != null) {
            // Checking menu
            view = translatingParentView;
        }
        return view;
    }

    public void closeControlsIfOutsideTouch(MotionEvent ev) {
        SceneContainerFlag.assertInLegacyMode();
        View view = getGutsView();
        if (view != null && !NotificationSwipeHelper.isTouchInView(ev, view)) {
            // Touch was outside visible guts / menu notification, close what's visible
            closeAndSaveGuts();
        }
    }

    void closeControlsDueToOutsideTouch() {
        if (SceneContainerFlag.isUnexpectedlyInLegacyMode()) return;
        closeAndSaveGuts();
    }

    private void closeAndSaveGuts() {
        mNotificationGutsManager.closeAndSaveGuts(false /* removeLeavebehind */,
                false /* force */, true /* removeControls */, -1 /* x */, -1 /* y */,
                false /* resetMenu */);
        mSwipeHelper.resetExposedMenuView(true /* animate */, true /* force */);
    }

    boolean isTouchInGutsView(MotionEvent event) {
        View view = getGutsView();
        return NotificationSwipeHelper.isTouchInView(event, view);
    }

    private void onAnimationEnd(List<ExpandableNotificationRow> viewsToRemove,
            @SelectedRows int selectedRows) {
        if (selectedRows == ROWS_ALL) {
            mNotifCollection.dismissAllNotifications(
                    mLockscreenUserManager.getCurrentUserId());
        } else {
            final List<EntryWithDismissStats>
                    entriesWithRowsDismissedFromShade = new ArrayList<>();
            for (ExpandableNotificationRow row : viewsToRemove) {
                EntryAdapter entryAdapter = row.getEntryAdapter();
                entriesWithRowsDismissedFromShade.add(
                        new EntryWithDismissStats(
                                getDismissedByUserStats(entryAdapter.getKey()),
                                entryAdapter.getKey(),
                                entryAdapter.getBackingHashCode()));
            }
            mNotifCollection.dismissNotifications(entriesWithRowsDismissedFromShade,
                    /* fromBundle= */ false);
        }
    }

    /**
     * @return the expand helper callback.
     */
    public ExpandHelper.Callback getExpandHelperCallback() {
        return mView.getExpandHelperCallback();
    }

    /**
     * @return If the shade is in the locked down shade.
     */
    public boolean isInLockedDownShade() {
        return mDynamicPrivacyController.isInLockedDownShade();
    }

    public boolean isLongPressInProgress() {
        SceneContainerFlag.assertInLegacyMode();
        return mLongPressedView != null;
    }

    /**
     * @return the inset during the full shade transition, that needs to be added to the position
     * of the quick settings edge. This is relevant for media, that is transitioning
     * from the keyguard host to the quick settings one.
     */
    public int getFullShadeTransitionInset() {
        SceneContainerFlag.assertInLegacyMode();
        MediaContainerView view = mKeyguardMediaController.getSinglePaneContainer();
        if (view == null || view.getHeight() == 0
                || mStatusBarStateController.getState() != KEYGUARD) {
            return 0;
        }
        return view.getHeight() + mView.getPaddingAfterMedia();
    }

    /**
     * @param fraction The fraction of lockscreen to shade transition.
     *                 0f for all other states.
     *                 <p>
     *                 Once the lockscreen to shade transition completes and the shade is 100% open,
     *                 LockscreenShadeTransitionController resets amount and fraction to 0, where
     *                 they remain until the next lockscreen-to-shade transition.
     */
    public void setTransitionToFullShadeAmount(float fraction) {
        mView.setFractionToShade(fraction);
    }

    /**
     * Sets the amount of vertical over scroll that should be performed on NSSL.
     */
    public void setOverScrollAmount(int overScrollAmount) {
        mView.setExtraTopInsetForFullShadeTransition(overScrollAmount);
    }

    /**
     *
     */
    public void setWillExpand(boolean willExpand) {
        mView.setWillExpand(willExpand);
    }

    /**
     * Set a listener to when scrolling changes.
     */
    public void setOnScrollListener(Consumer<Integer> listener) {
        SceneContainerFlag.assertInLegacyMode();
        mView.setOnScrollListener(listener);
    }

    /**
     * Set rounded rect clipping bounds on this view.
     */
    public void setRoundedClippingBounds(int left, int top, int right, int bottom, int topRadius,
            int bottomRadius) {
        SceneContainerFlag.assertInLegacyMode();
        mView.setRoundedClippingBounds(left, top, right, bottom, topRadius, bottomRadius);
    }

    /**
     * Request an animation whenever the toppadding changes next
     */
    public void animateNextTopPaddingChange() {
        mView.animateNextTopPaddingChange();
    }

    public NotificationTargetsHelper getNotificationTargetsHelper() {
        return mNotificationTargetsHelper;
    }

    public void setShelf(NotificationShelf shelf) {
        mView.setShelf(shelf);
    }

    public int getShelfHeight() {
        ExpandableView shelf = mView.getShelf();
        return shelf == null ? 0 : shelf.getIntrinsicHeight();
    }

    @VisibleForTesting
    TouchHandler getTouchHandler() {
        return mTouchHandler;
    }

    private HeadsUpNotificationViewController getHeadsUpNotificationViewController() {
        HeadsUpNotificationViewController headsUpViewController;
        if (SceneContainerFlag.isEnabled()) {
            headsUpViewController = new HeadsUpNotificationViewController() {
                @Override
                public void setHeadsUpDraggingStartingHeight(int startHeight) {
                    // do nothing
                }

                @Override
                public void setTrackedHeadsUp(ExpandableNotificationRow row, String reason) {
                    setTrackingHeadsUp(row, reason + " => HeadsUpNotificationViewController");
                }

                @Override
                public void startExpand(float newX, float newY, boolean startTracking,
                        float expandedHeight) {
                    // do nothing
                }
            };
        } else {
            headsUpViewController = new HeadsUpNotificationViewControllerEmptyImpl();
        }
        return headsUpViewController;
    }

    @Override
    public void dump(@NonNull PrintWriter pw, @NonNull String[] args) {
        pw.println("mMaxAlphaFromView=" + mMaxAlphaFromView);
        pw.println("mMaxAlphaForUnhide=" + mMaxAlphaForUnhide);
        pw.println("mMaxAlphaForRebind=" + mMaxAlphaForRebind);
        pw.println("mMaxAlphaForGlanceableHub=" + mMaxAlphaForGlanceableHub);
        pw.println("mMaxAlphaForKeyguard=" + mMaxAlphaForKeyguard);
        pw.println("mMaxAlphaForKeyguardSource=" + mMaxAlphaForKeyguardSource);
    }

    /**
     * Enum for UiEvent logged from this class
     */
    enum NotificationPanelEvent implements UiEventLogger.UiEventEnum {
        INVALID(0),
        @UiEvent(doc = "User dismissed all notifications from notification panel.")
        DISMISS_ALL_NOTIFICATIONS_PANEL(312),
        @UiEvent(doc = "User dismissed all silent notifications from notification panel.")
        DISMISS_SILENT_NOTIFICATIONS_PANEL(314);
        private final int mId;

        NotificationPanelEvent(int id) {
            mId = id;
        }

        @Override
        public int getId() {
            return mId;
        }

        public static UiEventLogger.UiEventEnum fromSelection(@SelectedRows int selection) {
            if (selection == ROWS_ALL) {
                return DISMISS_ALL_NOTIFICATIONS_PANEL;
            }
            if (selection == NotificationStackScrollLayout.ROWS_GENTLE) {
                return DISMISS_SILENT_NOTIFICATIONS_PANEL;
            }
            if (NotificationStackScrollLayoutController.DEBUG) {
                throw new IllegalArgumentException("Unexpected selection" + selection);
            }
            return INVALID;
        }
    }

    private class NotificationListContainerImpl implements NotificationListContainer,
            PipelineDumpable {

        @Override
        public void setChildTransferInProgress(boolean childTransferInProgress) {
            mView.setChildTransferInProgress(childTransferInProgress);
        }

        @Override
        public void changeViewPosition(ExpandableView child, int newIndex) {
            mView.changeViewPosition(child, newIndex);
        }

        @Override
        public void notifyGroupChildAdded(ExpandableView row) {
            mView.notifyGroupChildAdded(row);
        }

        @Override
        public void notifyGroupChildRemoved(ExpandableView row, ViewGroup childrenContainer) {
            mView.notifyGroupChildRemoved(row, childrenContainer);
        }

        @Override
        public int getContainerChildCount() {
            return mView.getContainerChildCount();
        }

        @Override
        public int getTopClippingStartLocation() {
            return mView.getTopClippingStartLocation();
        }

        @Override
        public View getContainerChildAt(int i) {
            return mView.getContainerChildAt(i);
        }

        @Override
        public void removeContainerView(View v) {
            mView.removeContainerView(v);
        }

        @Override
        public void addContainerView(View v) {
            mView.addContainerView(v);
        }

        @Override
        public void addContainerViewAt(View v, int index) {
            mView.addContainerViewAt(v, index);
        }

        @Override
        public void setMaxDisplayedNotifications(int maxNotifications) {
            mView.setMaxDisplayedNotifications(maxNotifications);
        }

        @Override
        public ViewGroup getViewParentForNotification() {
            return mView.getViewParentForNotification();
        }

        @Override
        public void resetExposedMenuView(boolean animate, boolean force) {
            mSwipeHelper.resetExposedMenuView(animate, force);
        }

        @Override
        public NotificationSwipeActionHelper getSwipeActionHelper() {
            return mSwipeHelper;
        }

        @Override
        public void cleanUpViewStateForEntry(NotificationEntry entry) {
            mView.cleanUpViewStateForEntry(entry);
        }

        public boolean hasPulsingNotifications() {
            return mView.hasPulsingNotifications();
        }

        @Override
        public boolean isInVisibleLocation(NotificationEntry entry) {
            return NotificationStackScrollLayoutController.this.isInVisibleLocation(entry);
        }

        @Override
        public void onHeightChanged(ExpandableView view, boolean needsAnimation, String caller) {
            mView.onChildHeightChanged(view, needsAnimation, "NSSLC.onHeightChanged");
        }

        @Override
        public void onReset(ExpandableView view) {
            mView.onChildHeightReset(view);
        }

        @Override
        public void bindRow(ExpandableNotificationRow row) {
            row.setHeadsUpAnimatingAwayListener(animatingAway -> {
                mHeadsUpAppearanceController.updateHeader(row);
                mHeadsUpAppearanceController.updateHeadsUpAndPulsingRoundness(row);
                mHeadsUpManager.onAlertAnimatingAwayChanged(row);
                if (!animatingAway) {
                    // invalidate list to make sure the row is sorted to the correct section
                    row.getEntryAdapter().onEntryAnimatingAwayEnded();
                }
            });
        }

        @Override
        public void applyLaunchAnimationParams(LaunchAnimationParameters params) {
            mView.applyLaunchAnimationParams(params);
        }

        @Override
        public void setExpandingNotification(ExpandableNotificationRow row) {
            mView.setExpandingNotification(row);
        }

        @Override
        public void dumpPipeline(@NonNull PipelineDumper d) {
            d.dump("NotificationStackScrollLayoutController.this",
                    NotificationStackScrollLayoutController.this);
        }
    }

    class TouchHandler implements Gefingerpoken {
        @Override
        public boolean onInterceptTouchEvent(MotionEvent ev) {
            mView.initDownStates(ev);
            mView.handleEmptySpaceClick(ev);

            boolean skipForDragging = SceneContainerFlag.isEnabled() && mView.isBeingDragged()
                    && ev.getAction() == MotionEvent.ACTION_MOVE;

            NotificationGuts guts = mNotificationGutsManager.getExposedGuts();

            final boolean longPressWantsIt = mLongPressedView != null
                    && !skipForDragging && mSwipeHelper.onInterceptTouchEvent(ev);

            final boolean expandWantsIt;
            if (NsslTouchDispatchFix.isEnabled()) {
                // Intercept the touches as soon as the swipe starts to expand a Notification,
                // otherwise this gesture might be interpreted as a click on the Notification.
                expandWantsIt = mView.isExpandingNotification();
            } else {
                expandWantsIt = mLongPressedView == null
                        && !mSwipeHelper.isSwiping()
                        && !mView.getOnlyScrollingInThisMotion()
                        && guts == null && !skipForDragging
                        && mView.getExpandHelper().onInterceptTouchEvent(ev);
            }

            final boolean lockscreenExpandWantsIt = shouldLockscreenExpandHandleTouch()
                    && getLockscreenExpandTouchHelper().onInterceptTouchEvent(ev);

            final boolean scrollWantsIt;
            if (NsslTouchDispatchFix.isEnabled()) {
                // Send this touch event to the scroller if it might be used for:
                //  - Dragging over Lockscreen (to open the Shade)
                //  - Dragging on the scrollable stack (to scroll the placeholder)
                //  - Drag down on a Notif to expand it (to avoid Scene changes in the same motion)
                scrollWantsIt = mLongPressedView == null
                        && !mSwipeHelper.isSwiping() // horizontal swipe to dismiss
                        && !lockscreenExpandWantsIt // vertical swipe to expand over lockscreen
                        && mView.onInterceptTouchEventScroll(ev);
            } else {
                scrollWantsIt = mLongPressedView == null
                        && !mSwipeHelper.isSwiping() // horizontal swipe to dismiss
                        && !mView.isExpandingNotification() // vertical swipe to expand
                        && !lockscreenExpandWantsIt // vertical swipe to expand over lockscreen
                        && !skipForDragging
                        && mView.onInterceptTouchEventScroll(ev);
            }

            final boolean hunWantsIt = shouldHeadsUpHandleTouch()
                    && mHeadsUpTouchHelper.onInterceptTouchEvent(ev);

            final boolean swipeWantsIt  = mLongPressedView == null
                    && !mView.isBeingDragged()
                    && !mView.isExpandingNotification()
                    && !mView.getExpandedInThisMotion()
                    && !lockscreenExpandWantsIt
                    && !mView.getOnlyScrollingInThisMotion()
                    && !mView.getDisallowDismissInThisMotion()
                    && !skipForDragging
                    && mSwipeHelper.onInterceptTouchEvent(ev);

            // Check if we need to clear any snooze leavebehinds
            boolean isUp = ev.getActionMasked() == MotionEvent.ACTION_UP;
            if (!NotificationSwipeHelper.isTouchInView(ev, guts) && isUp && !swipeWantsIt &&
                    !expandWantsIt && !scrollWantsIt) {
                mView.setCheckForLeaveBehind(false);
                mNotificationGutsManager.closeAndSaveGuts(true /* removeLeavebehind */,
                        false /* force */, false /* removeControls */, -1 /* x */, -1 /* y */,
                        false /* resetMenu */);
            }
            if (ev.getActionMasked() == MotionEvent.ACTION_UP) {
                mView.setCheckForLeaveBehind(true);
            }

            // When swiping directly on the NSSL, this would only get an onTouchEvent.
            // We log any touches other than down, which will be captured by onTouchEvent.
            // In the intercept we only start tracing when it's not a down (otherwise that down
            // would be duplicated when intercepted).
            if (!SceneContainerFlag.isEnabled() && mJankMonitor != null && scrollWantsIt
                    && ev.getActionMasked() != MotionEvent.ACTION_DOWN) {
                mJankMonitor.begin(mView, CUJ_NOTIFICATION_SHADE_SCROLL_FLING);
            }
            debugLog(()->
                    "onInterceptTouchEvent: " + motionEventToDebugString(ev)
                            + ", swipeWantsIt: " + swipeWantsIt
                            + ", scrollWantsIt: " + scrollWantsIt
                            + ", expandWantsIt: " + expandWantsIt
                            + ", longPressWantsIt: " + longPressWantsIt
                            + ", hunWantsIt: " + hunWantsIt
                            + ", lockscreenExpandWantsIt: " + lockscreenExpandWantsIt
            );
            return swipeWantsIt || scrollWantsIt || expandWantsIt || longPressWantsIt || hunWantsIt
                    || lockscreenExpandWantsIt;
        }

        @Override
        public boolean onTouchEvent(MotionEvent ev) {
            NotificationGuts guts = mNotificationGutsManager.getExposedGuts();
            boolean isCancelOrUp = ev.getActionMasked() == MotionEvent.ACTION_CANCEL
                    || ev.getActionMasked() == MotionEvent.ACTION_UP;
            mView.handleEmptySpaceClick(ev);

            final boolean longPressWantsIt = guts != null
                    && mLongPressedView != null
                    && mSwipeHelper.onTouchEvent(ev);

            boolean expandWantsIt = false;
            boolean onlyScrollingInThisMotion = mView.getOnlyScrollingInThisMotion();
            boolean expandingNotification = mView.isExpandingNotification();

            final boolean showTouchToExpandHelper;
            if (NsslTouchDispatchFix.isEnabled()) {
                showTouchToExpandHelper = false;
                // Handle the touch if it was used for expanding a notification.
                expandWantsIt = mView.isExpandingNotification() || mView.getExpandedInThisMotion();
            } else {
                showTouchToExpandHelper = mLongPressedView == null
                        && mView.getIsExpanded()
                        && !mSwipeHelper.isSwiping()
                        && !onlyScrollingInThisMotion
                        && guts == null;
            }
            if (showTouchToExpandHelper) {
                ExpandHelper expandHelper = mView.getExpandHelper();
                if (isCancelOrUp) {
                    expandHelper.onlyObserveMovements(false);
                }
                boolean wasExpandingBefore = expandingNotification;
                expandWantsIt = expandHelper.onTouchEvent(ev);
                expandingNotification = mView.isExpandingNotification();
                if (mView.getExpandedInThisMotion() && !expandingNotification && wasExpandingBefore
                        && !mView.getDisallowScrollingInThisMotion()) {
                    debugLog(()->"onTouchEvent: expansion finished, ev: "
                            + motionEventToDebugString(ev));
                    // Finish expansion here, as this gesture will be marked to be sent to
                    // scene container
                    if (SceneContainerFlag.isEnabled() && !isCancelOrUp) {
                        expandHelper.finishExpanding();
                    } else {
                        mView.dispatchDownEventToScroller(ev);
                    }
                }
            }

            // true when a notification is being dragged to expand over the lockscreen
            final boolean lockscreenExpandWantsIt = shouldLockscreenExpandHandleTouch()
                    && getLockscreenExpandTouchHelper().onTouchEvent(ev);
            if (lockscreenExpandWantsIt) {
                mView.startDraggingOnLockscreen();
            }
            // NOTE: the order of these is important. If reversed, onScrollTouch will reset on an
            // UP event, causing horizontalSwipeWantsIt to be set to true on vertical swipes.
            final boolean horizontalSwipeWantsIt = mLongPressedView == null
                    && !mView.isBeingDragged()
                    && !expandingNotification
                    && !lockscreenExpandWantsIt
                    && !mView.getExpandedInThisMotion()
                    && !onlyScrollingInThisMotion
                    && !mView.getDisallowDismissInThisMotion()
                    && mSwipeHelper.onTouchEvent(ev);

            final boolean scrollerWantsIt;
            if (NsslTouchDispatchFix.isEnabled()) {
                // Propose this touch event to the scroller if it might be used for:
                //  - Dragging over Lockscreen (to open the Shade)
                //  - Dragging on the scrollable stack (to scroll the placeholder)
                //  - Drag down on a Notif to expand it (to avoid Scene changes in the same motion)
                scrollerWantsIt = mLongPressedView == null
                        && mView.isExpanded()
                        && !mSwipeHelper.isSwiping()
                        && !lockscreenExpandWantsIt
                        && !mView.getDisallowScrollingInThisMotion()
                        && mView.offerScrollTouchToScroller(ev);

                // Claim this motion from the SceneContainer if it is used for:
                //  - Long press
                //  - Horizontal swipe
                boolean shouldClaimTouchFromSceneFramework = mLongPressedView != null
                        || mSwipeHelper.isSwiping()
                        || mView.getDisallowScrollingInThisMotion();

                if (shouldClaimTouchFromSceneFramework) {
                    mView.claimTouchFromSceneFramework(ev);
                }
            } else {
                scrollerWantsIt = mLongPressedView == null
                        && mView.isExpanded()
                        && !mSwipeHelper.isSwiping()
                        && !expandingNotification
                        && !lockscreenExpandWantsIt
                        && !mView.getDisallowScrollingInThisMotion()
                        && mView.onScrollTouch(ev);
            }

            // hunWantsIt means that the hun would like to keep listening to the rest of gesture
            // this is different to: the HUN claims the gesture and marks NSSL as being dragged
            // right away.
            final boolean hunWantsIt =
                    shouldHeadsUpHandleTouch()
                            && mHeadsUpTouchHelper.onTouchEvent(ev);

            // Check if we need to clear any snooze leavebehinds
            if (guts != null && !NotificationSwipeHelper.isTouchInView(ev, guts)
                    && guts.getGutsContent() instanceof NotificationSnooze ns) {
                if ((ns.isExpanded() && isCancelOrUp)
                        || (!horizontalSwipeWantsIt && scrollerWantsIt)) {
                    // If the leavebehind is expanded we clear it on the next up event, otherwise we
                    // clear it on the next non-horizontal swipe or expand event.
                    checkSnoozeLeavebehind();
                }
            }
            if (ev.getActionMasked() == MotionEvent.ACTION_UP) {
                // Ensure the falsing manager records the touch. we don't do anything with it
                // at the moment, but it may trigger a global falsing event.
                if (!horizontalSwipeWantsIt) {
                    mFalsingManager.isFalseTouch(Classifier.SHADE_DRAG);
                }
                mView.setCheckForLeaveBehind(true);
            }
            if (!SceneContainerFlag.isEnabled()) {
                traceJankOnTouchEvent(ev.getActionMasked(), scrollerWantsIt);
            }
            boolean result = horizontalSwipeWantsIt || scrollerWantsIt || expandWantsIt
                    || longPressWantsIt || hunWantsIt || lockscreenExpandWantsIt;

            // Variables passed into lambda needs to be effectively final
            final boolean finalExpandWantsIt = expandWantsIt;
            final boolean finalExpandingNotification = expandingNotification;
            final boolean finalLongPressWantsIt = longPressWantsIt;
            debugLog(()->
                    "onTouchEvent: " + motionEventToDebugString(ev)
                            + ", horizontalSwipeWantsIt: " + horizontalSwipeWantsIt
                            + ", scrollerWantsIt: " + scrollerWantsIt
                            + ", expandWantsIt: " + finalExpandWantsIt
                            + ", expandingNotification: " + finalExpandingNotification
                            + ", longPressWantsIt: " + finalLongPressWantsIt
                            + ", hunWantsIt: " + hunWantsIt
                            + ", lockscreenExpandWantsIt: " + lockscreenExpandWantsIt
            );
            return result;
        }

        private String motionEventToDebugString(MotionEvent ev) {
            StringBuilder builder = new StringBuilder("Action: ");
            builder.append(
                    switch (ev.getActionMasked()) {
                        case MotionEvent.ACTION_DOWN -> "DOWN";
                        case MotionEvent.ACTION_UP -> "UP";
                        case MotionEvent.ACTION_MOVE -> "MOVE";
                        case MotionEvent.ACTION_CANCEL -> "CANCEL";
                        case MotionEvent.ACTION_POINTER_DOWN -> "POINTER_DOWN";
                        case MotionEvent.ACTION_POINTER_UP -> "POINTER_UP";
                        default -> "OTHER: " + ev.getActionMasked();
                    }
            )
                    .append(", pointerIdx: ").append(ev.getActionIndex());
            return builder.toString();
        }

        @NonNull
        private DragDownHelper getLockscreenExpandTouchHelper() {
            return mLockscreenShadeTransitionController.getTouchHelper();
        }


        private void traceJankOnTouchEvent(int action, boolean scrollerWantsIt) {
            if (mJankMonitor == null) {
                Log.w(TAG, "traceJankOnTouchEvent, mJankMonitor is null");
                return;
            }
            // Handle interaction jank monitor cases.
            switch (action) {
                case MotionEvent.ACTION_DOWN:
                    if (scrollerWantsIt) {
                        mJankMonitor.begin(mView, CUJ_NOTIFICATION_SHADE_SCROLL_FLING);
                    }
                    break;
                case MotionEvent.ACTION_UP:
                    if (scrollerWantsIt && !mView.isFlingAfterUpEvent()) {
                        mJankMonitor.end(CUJ_NOTIFICATION_SHADE_SCROLL_FLING);
                    }
                    break;
                case MotionEvent.ACTION_CANCEL:
                    if (scrollerWantsIt) {
                        mJankMonitor.cancel(CUJ_NOTIFICATION_SHADE_SCROLL_FLING);
                    }
                    break;
            }
        }

        /**
         * @return Whether the mLockscreenShadeTransitionController should handle the touch.
         */
        private boolean shouldLockscreenExpandHandleTouch() {
            return SceneContainerFlag.isEnabled()
                    && isOnLockscreen()
                    && mLongPressedView == null
                    && !mSwipeHelper.isSwiping();
        }

        private boolean shouldHeadsUpHandleTouch() {
            return SceneContainerFlag.isEnabled() && mLongPressedView == null
                    && !mSwipeHelper.isSwiping();
        }
    }

    @VisibleForTesting
    boolean isOnLockscreen() {
        return mView.isOnLockscreen();
    }

    private void debugLog(@NonNull Supplier<String> msgSupplier) {
        if (DEBUG) {
            Log.d(TAG, msgSupplier.get());
        }
    }
}
