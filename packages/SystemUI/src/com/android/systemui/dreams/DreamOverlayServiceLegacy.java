/*
 * Copyright (C) 2021 The Android Open Source Project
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

package com.android.systemui.dreams;

import static android.service.dreams.Flags.dreamsSwitcherEdgeSwipeEnabled;
import static android.service.dreams.Flags.dreamsSwitcherLongPressEnabled;
import static android.service.dreams.Flags.dreamsSwitcherRightClickEnabled;
import static android.service.dreams.Flags.dreamsV2;

import static com.android.systemui.Flags.glanceableHubAllowKeyguardWhenDreaming;
import static com.android.systemui.ambient.touch.TouchSurfaceKt.SURFACE_DREAM;
import static com.android.systemui.ambient.touch.scrim.dagger.ScrimModule.BOUNCER_SCRIM_CONTROLLER;
import static com.android.systemui.dreams.dagger.DreamModule.DREAM_OVERLAY_WINDOW_TITLE;
import static com.android.systemui.dreams.dagger.DreamModule.DREAM_TOUCH_INSET_MANAGER;
import static com.android.systemui.dreams.dagger.DreamModule.HOME_CONTROL_PANEL_DREAM_COMPONENT;
import static com.android.systemui.util.kotlin.JavaAdapterKt.collectFlow;

import android.app.WindowConfiguration;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.ColorDrawable;
import android.os.PowerManager;
import android.service.dreams.utils.DreamServiceHelper;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LifecycleRegistry;
import androidx.lifecycle.LifecycleService;
import androidx.lifecycle.ServiceLifecycleDispatcher;
import androidx.lifecycle.ViewModelStore;

import com.android.compose.animation.scene.OverlayKey;
import com.android.internal.logging.UiEvent;
import com.android.internal.logging.UiEventLogger;
import com.android.internal.policy.PhoneWindow;
import com.android.keyguard.KeyguardUpdateMonitor;
import com.android.keyguard.KeyguardUpdateMonitorCallback;
import com.android.systemui.ambient.touch.TouchHandler;
import com.android.systemui.ambient.touch.TouchMonitor;
import com.android.systemui.ambient.touch.dagger.AmbientTouchComponent;
import com.android.systemui.ambient.touch.scrim.ScrimController;
import com.android.systemui.biometrics.domain.interactor.PromptCredentialInteractor;
import com.android.systemui.communal.domain.interactor.CommunalInteractor;
import com.android.systemui.communal.domain.interactor.CommunalSettingsInteractor;
import com.android.systemui.communal.shared.log.CommunalUiEvent;
import com.android.systemui.communal.shared.model.CommunalScenes;
import com.android.systemui.communal.shared.model.CommunalTransitionKeys;
import com.android.systemui.complication.dagger.ComplicationComponent;
import com.android.systemui.dagger.qualifiers.Main;
import com.android.systemui.dreams.complication.dagger.DreamComplicationComponent;
import com.android.systemui.dreams.dagger.DreamModule;
import com.android.systemui.dreams.dagger.DreamOverlayComponent;
import com.android.systemui.dreams.domain.interactor.DreamInteractor;
import com.android.systemui.dreams.domain.interactor.DreamOcclusionInteractor;
import com.android.systemui.dreams.shared.DreamOcclusionRefactor;
import com.android.systemui.dreams.shared.model.OcclusionReason;
import com.android.systemui.dreams.touch.DismissTouchHandler;
import com.android.systemui.dreams.ui.binder.DreamOverlayContainerViewBinder;
import com.android.systemui.dreams.ui.viewmodel.DreamDialogController;
import com.android.systemui.dreams.ui.viewmodel.DreamOverlayContainerViewModel;
import com.android.systemui.keyguard.domain.interactor.KeyguardInteractor;
import com.android.systemui.navigationbar.gestural.domain.GestureInteractor;
import com.android.systemui.navigationbar.gestural.domain.TaskMatcher;
import com.android.systemui.power.domain.interactor.PowerInteractor;
import com.android.systemui.scene.domain.interactor.LegacySceneInteractor;
import com.android.systemui.scene.shared.flag.SceneContainerFlag;
import com.android.systemui.scene.shared.model.Overlays;
import com.android.systemui.scene.shared.model.Scenes;
import com.android.systemui.shade.ShadeExpansionChangeEvent;
import com.android.systemui.touch.TouchInsetManager;
import com.android.systemui.util.Assert;
import com.android.systemui.util.concurrency.DelayableExecutor;
import com.android.systemui.util.kotlin.BooleanFlowOperators;

import kotlin.Unit;

import kotlinx.coroutines.Job;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.function.Consumer;

import javax.inject.Inject;
import javax.inject.Named;

/**
 * The {@link DreamOverlayServiceLegacy} is responsible for placing an overlay on top of a dream.
 * The dream reaches directly out to the service with a Window reference (via LayoutParams), which
 * the service uses to insert its own child Window into the dream's parent Window.
 */
public class DreamOverlayServiceLegacy extends android.service.dreams.DreamOverlayService implements
        LifecycleOwner {
    private static final String TAG = "DreamOverlayServiceLegacy";
    private static final boolean DEBUG = Log.isLoggable(TAG, Log.DEBUG);
    private static final TaskMatcher DREAM_TYPE_MATCHER =
            new TaskMatcher.TopActivityType(WindowConfiguration.ACTIVITY_TYPE_DREAM);

    // The Context is used to construct the hosting constraint layout and child overlay views.
    private final Context mContext;
    // The Executor ensures actions and ui updates happen on the same thread.
    private final DelayableExecutor mExecutor;
    private final PowerInteractor mPowerInteractor;
    private final DreamOverlayContainerViewModel.Factory mDreamOverlayContainerViewModelFactory;
    // A controller for the dream overlay container view (which contains both the status bar and the
    // content area).
    private DreamOverlayContainerViewController mDreamOverlayContainerViewController;
    private final DreamOverlayCallbackController mDreamOverlayCallbackController;
    private final KeyguardUpdateMonitor mKeyguardUpdateMonitor;
    private final ScrimController mBouncerScrimController;
    @Nullable
    private final ComponentName mLowLightDreamComponent;
    @Nullable
    private final ComponentName mHomeControlPanelDreamComponent;
    private final UiEventLogger mUiEventLogger;
    private final WindowManager mWindowManager;
    private final String mWindowTitle;

    // A reference to the {@link Window} used to hold the dream overlay.
    private Window mWindow;
    private DreamDialogController mDialogController;

    /**
     * True if a dream has bound to the service and dream overlay service has started. Does not
     * immediately flip to false in {@link #onEndDream()}, waits until the overlay service state is
     * reset.
     */
    private boolean mStarted = false;

    /**
     * True if the connected dream has been ended from {@link #onEndDream()} and has not fully
     * started yet.
     */
    private boolean mEnded = false;

    // True if the service has been destroyed.
    private boolean mDestroyed = false;

    /**
     * True if the notification shade is open.
     */
    private boolean mShadeExpanded = false;

    /**
     * True if any part of the glanceable hub is visible.
     */
    private boolean mCommunalVisible = false;

    /**
     * True if either the primary bouncer or alternate bouncer is visible.
     */
    private boolean mBouncerShowing = false;

    /**
     * True if the biometric prompt is showing.
     *
     * The biometric prompt is a window that shows up on top of an activity that can be used to
     * request authentication for a sensitive action.
     */
    private boolean mBiometricPromptShowing = false;

    /**
     * Whether the dream is occluded by other SystemUI components, such as the bouncer or dialogs.
     */
    private boolean mIsOccluded = false;

    private final DreamComplicationComponent.Factory mDreamComplicationComponentFactory;
    private final ComplicationComponent.Factory mComplicationComponentFactory;
    private final DreamOverlayComponent.Factory mDreamOverlayComponentFactory;
    private final AmbientTouchComponent.Factory mAmbientTouchComponentFactory;

    private final TouchInsetManager mTouchInsetManager;
    private final LifecycleOwner mLifecycleOwner;

    private final ArrayList<Job> mFlows = new ArrayList<>();

    /**
     * This {@link LifecycleRegistry} controls when dream overlay functionality, like touch
     * handling, should be active. It will automatically be paused when the dream overlay is hidden
     * while dreaming, such as when the notification shade, bouncer, or glanceable hub are visible.
     */
    private final LifecycleRegistry mLifecycleRegistry;

    /**
     * Drives the lifecycle exposed by this service's {@link #getLifecycle()}.
     * <p>
     * Used to mimic a {@link LifecycleService}, though we do not update the lifecycle in
     * {@link #onBind(Intent)} since it's final in the base class.
     */
    private final ServiceLifecycleDispatcher mDispatcher = new ServiceLifecycleDispatcher(this);

    private TouchMonitor mTouchMonitor;

    private final LegacySceneInteractor mLegacySceneInteractor;
    private final CommunalInteractor mCommunalInteractor;
    private final CommunalSettingsInteractor mCommunalSettingsInteractor;

    private boolean mCommunalAvailable;

    final Consumer<Boolean> mIsCommunalAvailableCallback =
            isAvailable -> {
                mCommunalAvailable = isAvailable;
                updateRedirectWakeup();
            };

    private final SystemDialogsCloser mSystemDialogsCloser;

    private final KeyguardUpdateMonitorCallback mKeyguardCallback =
            new KeyguardUpdateMonitorCallback() {
                @Override
                public void onShadeExpandedChanged(boolean expanded) {
                    dreamScopedExecute(() -> {
                        if (mShadeExpanded == expanded) {
                            return;
                        }
                        mShadeExpanded = expanded;

                        updateLifecycleStateLocked();
                        updateGestureBlockingLocked();
                    }, "shade expanded changed");
                }
            };

    private final Consumer<Boolean> mCommunalVisibleConsumer = new Consumer<>() {
        @Override
        public void accept(Boolean communalVisible) {
            mExecutor.execute(() -> {
                if (mCommunalVisible == communalVisible) {
                    return;
                }

                mCommunalVisible = communalVisible;

                updateLifecycleStateLocked();
            });
        }
    };

    private final Consumer<Boolean> mBouncerShowingConsumer = bouncerShowing ->
            dreamScopedExecute(() -> updateBouncerShowingLocked(bouncerShowing),
            "bouncer showing changed");

    private final Consumer<Set<OverlayKey>> mCurrentOverlaysConsumer =
            currentOverlays -> dreamScopedExecute(() ->
                    updateBouncerShowingLocked(currentOverlays.contains(Overlays.Bouncer)),
                    "overlays changed");

    private final Consumer<Unit> mPickupConsumer = new Consumer<>() {
        @Override
        public void accept(Unit unit) {
            mExecutor.execute(() ->
                    mPowerInteractor.wakeUpIfDreaming("pickupGesture",
                            PowerManager.WAKE_REASON_LIFT));
        }
    };

    private final Consumer<Boolean> mBiometricPromptShowingConsumer =
            showing -> dreamScopedExecute(() -> updateBiometricPromptShowingLocked(showing),
            "update biometric prompt showing");

    private boolean mDreamSwitcherDialogShowing;

    /**
     * {@link ResetHandler} protects resetting {@link DreamOverlayService} by making sure reset
     * requests are processed before subsequent actions proceed. Requests themselves are also
     * ordered between each other as well to ensure actions are correctly sequenced.
     */
    private final class ResetHandler {
        @FunctionalInterface
        interface Callback {
            void onComplete();
        }

        private record Info(Callback callback, String source) {}

        private final ArrayList<Info> mPendingCallbacks = new ArrayList<>();

        DreamOverlayStateController.Callback mStateCallback =
                new DreamOverlayStateController.Callback() {
                    @Override
                    public void onStateChanged() {
                        process(true);
                    }
                };

        /**
         * Called from places where there is no need to wait for the reset to complete. This still
         * will defer the reset until it is okay to reset and also sequences the request with
         * others.
         */
        public void reset(String source) {
            reset(() -> {}, source);
        }

        /**
         * Invoked to request a reset with a callback that will fire after reset if it is deferred.
         *
         * @return {@code true} if the reset happened immediately, {@code false} if it was deferred
         * and will fire later, invoking the callback.
         */
        public boolean reset(Callback callback, String source) {
            // Always add listener pre-emptively
            if (mPendingCallbacks.isEmpty()) {
                mStateController.addCallback(mStateCallback);
            }

            final Info info = new Info(callback, source);
            mPendingCallbacks.add(info);
            process(false);

            boolean processed = !mPendingCallbacks.contains(info);

            if (!processed) {
                Log.d(TAG, "delayed resetting from: " + source);
            }

            return processed;
        }

        private void resetInternal() {
            // This ensures the container view of the current dream is removed before
            // the controller is potentially reset.
            removeContainerViewFromParentLocked();

            if (mStarted && mWindow != null) {
                try {
                    mWindow.clearContentView();
                    mWindowManager.removeView(mWindow.getDecorView());
                } catch (IllegalArgumentException e) {
                    Log.e(TAG, "Error removing decor view when resetting overlay", e);
                }
            }

            mStateController.setOverlayActive(false);
            mStateController.setLowLightActive(false);
            mStateController.setEntryAnimationsFinished(false);

            mDreamOverlayCallbackController.onWakeUp();

            if (mDreamOverlayContainerViewController != null) {
                mDreamOverlayContainerViewController.destroy();
                mDreamOverlayContainerViewController = null;
            }

            if (mTouchMonitor != null) {
                mTouchMonitor.destroy();
                mTouchMonitor = null;
            }

            mWindow = null;
            mDialogController = null;

            // Always unregister the any set DreamActivity from being blocked from gestures.
            mGestureInteractor.removeGestureBlockedMatcher(DREAM_TYPE_MATCHER,
                    GestureInteractor.Scope.Global);

            mKeyguardUpdateMonitor.removeCallback(mKeyguardCallback);

            mStarted = false;
        }

        private boolean canReset() {
            return !mStateController.areExitAnimationsRunning();
        }

        private void process(boolean fromDelayedCallback) {
            while (canReset() && !mPendingCallbacks.isEmpty()) {
                final Info callbackInfo = mPendingCallbacks.removeFirst();
                resetInternal();
                callbackInfo.callback.onComplete();

                if (fromDelayedCallback) {
                    Log.d(TAG, "reset overlay (delayed) for " + callbackInfo.source);
                }
            }

            if (mPendingCallbacks.isEmpty()) {
                mStateController.removeCallback(mStateCallback);
            }
        }
    }

    private final ResetHandler mResetHandler = new ResetHandler();

    private final DreamOverlayStateController mStateController;

    private final GestureInteractor mGestureInteractor;
    private final DreamInteractor mDreamInteractor;
    private final DreamOcclusionInteractor mDreamOcclusionInteractor;

    @VisibleForTesting
    public enum DreamOverlayEvent implements UiEventLogger.UiEventEnum {
        @UiEvent(doc = "The dream overlay has entered start.")
        DREAM_OVERLAY_ENTER_START(989),
        @UiEvent(doc = "The dream overlay has completed start.")
        DREAM_OVERLAY_COMPLETE_START(990);

        private final int mId;

        DreamOverlayEvent(int id) {
            mId = id;
        }

        @Override
        public int getId() {
            return mId;
        }
    }

    @Inject
    public DreamOverlayServiceLegacy(
            Context context,
            DreamOverlayLifecycleOwner lifecycleOwner,
            @Main DelayableExecutor executor,
            WindowManager windowManager,
            ComplicationComponent.Factory complicationComponentFactory,
            DreamComplicationComponent.Factory dreamComplicationComponentFactory,
            DreamOverlayComponent.Factory dreamOverlayComponentFactory,
            AmbientTouchComponent.Factory ambientTouchComponentFactory,
            DreamOverlayStateController stateController,
            KeyguardUpdateMonitor keyguardUpdateMonitor,
            @Named(BOUNCER_SCRIM_CONTROLLER) ScrimController bouncerScrimController,
            CommunalInteractor communalInteractor,
            PromptCredentialInteractor promptCredentialInteractor,
            CommunalSettingsInteractor communalSettingsInteractor,
            LegacySceneInteractor sceneInteractor,
            SystemDialogsCloser systemDialogsCloser,
            UiEventLogger uiEventLogger,
            @Named(DREAM_TOUCH_INSET_MANAGER) TouchInsetManager touchInsetManager,
            @Nullable @Named(DreamModule.LOW_LIGHT_DREAM_SERVICE)
                    ComponentName lowLightDreamComponent,
            @Nullable @Named(HOME_CONTROL_PANEL_DREAM_COMPONENT)
                    ComponentName homeControlPanelDreamComponent,
            DreamOverlayCallbackController dreamOverlayCallbackController,
            KeyguardInteractor keyguardInteractor,
            GestureInteractor gestureInteractor,
            DreamInteractor dreamInteractor,
            WakeGestureMonitor wakeGestureMonitor,
            PowerInteractor powerInteractor,
            @Named(DREAM_OVERLAY_WINDOW_TITLE) String windowTitle,
            DreamOverlayContainerViewModel.Factory dreamOverlayContainerViewModelFactory,
            DreamOcclusionInteractor dreamOcclusionInteractor) {
        super(executor);
        mContext = context;
        mExecutor = executor;
        mWindowManager = windowManager;
        mKeyguardUpdateMonitor = keyguardUpdateMonitor;
        mBouncerScrimController = bouncerScrimController;
        mLowLightDreamComponent = lowLightDreamComponent;
        mHomeControlPanelDreamComponent = homeControlPanelDreamComponent;
        mStateController = stateController;
        mUiEventLogger = uiEventLogger;
        mComplicationComponentFactory = complicationComponentFactory;
        mDreamComplicationComponentFactory = dreamComplicationComponentFactory;
        mDreamOverlayCallbackController = dreamOverlayCallbackController;
        mWindowTitle = windowTitle;
        mCommunalInteractor = communalInteractor;
        mCommunalSettingsInteractor = communalSettingsInteractor;
        mLegacySceneInteractor = sceneInteractor;
        mSystemDialogsCloser = systemDialogsCloser;
        mGestureInteractor = gestureInteractor;
        mDreamInteractor = dreamInteractor;
        mDreamOverlayComponentFactory = dreamOverlayComponentFactory;
        mDreamOcclusionInteractor = dreamOcclusionInteractor;
        mAmbientTouchComponentFactory = ambientTouchComponentFactory;
        mTouchInsetManager = touchInsetManager;
        mLifecycleOwner = lifecycleOwner;
        mLifecycleRegistry = lifecycleOwner.getRegistry();
        mPowerInteractor = powerInteractor;
        mDreamOverlayContainerViewModelFactory = dreamOverlayContainerViewModelFactory;

        setLifecycleStateLocked(Lifecycle.State.CREATED);

        mFlows.add(collectFlow(getLifecycle(), mCommunalInteractor.isCommunalAvailable(),
                mIsCommunalAvailableCallback));

        if (!DreamOcclusionRefactor.isEnabled()) {
            mFlows.add(
                    collectFlow(
                            getLifecycle(),
                            communalInteractor.isCommunalVisible(),
                            mCommunalVisibleConsumer));
            if (SceneContainerFlag.isEnabled()) {
                mFlows.add(
                        collectFlow(
                                getLifecycle(),
                                sceneInteractor.getCurrentOverlays(),
                                mCurrentOverlaysConsumer));
            } else {
                mFlows.add(
                        collectFlow(
                                getLifecycle(),
                                BooleanFlowOperators.anyOf(
                                        keyguardInteractor.primaryBouncerShowing,
                                        keyguardInteractor.getAlternateBouncerShowing()),
                                mBouncerShowingConsumer));
            }

            mFlows.add(
                    collectFlow(
                            getLifecycle(),
                            promptCredentialInteractor.isShowing(),
                            mBiometricPromptShowingConsumer));
        }

        if (dreamsV2()) {
            mFlows.add(
                    collectFlow(
                            getLifecycle(),
                            wakeGestureMonitor.getWakeUpDetected(),
                            mPickupConsumer));
        }
    }

    @NonNull
    @Override
    public Lifecycle getLifecycle() {
        return mDispatcher.getLifecycle();
    }

    @Override
    public void onCreate() {
        mDispatcher.onServicePreSuperOnCreate();
        super.onCreate();
    }

    @Override
    public void onStart(Intent intent, int startId) {
        mDispatcher.onServicePreSuperOnStart();
        super.onStart(intent, startId);
    }

    @Override
    public void onDestroy() {
        for (Job job : mFlows) {
            job.cancel(new CancellationException());
        }
        mFlows.clear();

        // onDestroy will run on the main thread so this call is safe.
        Assert.isMainThread();
        setLifecycleStateLocked(Lifecycle.State.DESTROYED);
        mDestroyed = true;
        mResetHandler.reset("destroying");

        mDispatcher.onServicePreSuperOnDestroy();
        super.onDestroy();
    }

    @Override
    public void onStartDream(@NonNull WindowManager.LayoutParams layoutParams) {
        if (mDestroyed) {
            Log.e(TAG, "Tried to start dream in destroyed state");
            return;
        }

        final ComplicationComponent complicationComponent =
                mComplicationComponentFactory.create(
                        mLifecycleOwner,
                        () ->
                                dreamScopedExecute(
                                        DreamOverlayServiceLegacy.this::requestExit,
                                        "exiting dream from complications"),
                        new ViewModelStore(),
                        mTouchInsetManager);
        final DreamComplicationComponent dreamComplicationComponent =
                mDreamComplicationComponentFactory.create(
                        complicationComponent.getVisibilityController(), mTouchInsetManager);

        final DreamOverlayContainerViewModel viewModel =
                mDreamOverlayContainerViewModelFactory.create();

        final DreamOverlayComponent dreamOverlayComponent = mDreamOverlayComponentFactory.create(
                mLifecycleOwner, complicationComponent.getComplicationHostViewController(),
                mTouchInsetManager, viewModel, viewModel.getSwipeDelegate());

        final ArrayList<TouchHandler> touchHandlers = new ArrayList<>(
                List.of(dreamComplicationComponent.getHideComplicationTouchHandler()));
        if (!mCommunalSettingsInteractor.isV2FlagEnabled()) {
            // Do not add the communal touch handler for glanceable hub v2 since there is no dream
            // to hub swipe gesture.
            touchHandlers.add(dreamOverlayComponent.getCommunalTouchHandler());
        }
        if (isDreamInPreviewMode()) {
            touchHandlers.add(new DismissTouchHandler(new DismissTouchHandler.DismissCallback() {
                @Override
                public void onDismissed() {
                    dreamScopedExecute(DreamOverlayServiceLegacy.this::requestExit,
                            "exiting dream from dismiss touch on preview");
                }
            }));
        }

        final ComponentName dreamComponent = getDreamComponent();

        if (shouldSupportDreamSwitcher(dreamComponent)) {
            if (dreamsSwitcherLongPressEnabled()) {
                touchHandlers.add(dreamOverlayComponent.getLongPressTouchHandler());
            }
            if (dreamsSwitcherRightClickEnabled()) {
                touchHandlers.add(dreamOverlayComponent.getMouseRightClickTouchHandler());
            }
            if (dreamsSwitcherEdgeSwipeEnabled()) {
                touchHandlers.add(dreamOverlayComponent.getEdgeSwipeTouchHandler());
            }
        }

        final AmbientTouchComponent ambientTouchComponent = mAmbientTouchComponentFactory.create(
                mLifecycleOwner, new HashSet<>(touchHandlers), TAG, SURFACE_DREAM);

        setLifecycleStateLocked(Lifecycle.State.STARTED);

        mUiEventLogger.log(DreamOverlayEvent.DREAM_OVERLAY_ENTER_START);

        if (mStarted) {
            // Reset the current dream overlay before starting a new one. This can happen
            // when two dreams overlap (briefly, for a smoother dream transition) and both
            // dreams are bound to the dream overlay service.
            if (!mResetHandler.reset(() -> onStartDream(layoutParams),
                    "starting with dream already started")) {
                return;
            }
        }

        mDreamOverlayContainerViewController =
                dreamOverlayComponent.getDreamOverlayContainerViewController();
        mDialogController = viewModel;

        final boolean shouldSupportDreamSwitcher = shouldSupportDreamSwitcher(dreamComponent);
        if (shouldSupportDreamSwitcher || DreamOcclusionRefactor.isEnabled()) {
            DreamOverlayContainerViewBinder.INSTANCE.bind(
                    mDreamOverlayContainerViewController.getContainerView(),
                    viewModel,
                    shouldSupportDreamSwitcher);

            if (DreamOcclusionRefactor.isEnabled()) {
                mFlows.add(
                        collectFlow(
                                getLifecycle(),
                                mDreamOcclusionInteractor.getOcclusionReasons(),
                                reasons ->
                                        dreamScopedExecute(
                                                () -> onOccludedChangedLocked(reasons),
                                                "occluded state changed")));
            } else {
                mFlows.add(
                        collectFlow(
                                getLifecycle(),
                                mDreamOcclusionInteractor.getDreamSwitcherDialogShowing(),
                                dialogShowing ->
                                        dreamScopedExecute(
                                                () ->
                                                        updateDreamSwitcherDialogShowingLocked(
                                                                dialogShowing),
                                                "dialog showing changed")));
            }
        }
        // Touch monitor are also used with SceneContainer. See individual touch handlers for
        // handling of SceneContainer.
        mTouchMonitor = ambientTouchComponent.getTouchMonitor();
        mTouchMonitor.init();

        mStateController.setShouldShowComplications(shouldShowComplications());

        // If we are not able to add the overlay window, reset the overlay.
        if (!addOverlayWindowLocked(layoutParams)) {
            mResetHandler.reset("couldn't add window while starting");
            return;
        }

        mStateController.setOverlayActive(true);

        mStateController.setLowLightActive(
                dreamComponent != null && dreamComponent.equals(mLowLightDreamComponent));

        mStateController.setHomeControlPanelActive(
                dreamComponent != null && dreamComponent.equals(mHomeControlPanelDreamComponent));

        mUiEventLogger.log(DreamOverlayEvent.DREAM_OVERLAY_COMPLETE_START);

        mDreamOverlayCallbackController.onStartDream();
        mStarted = true;
        mEnded = false;

        // Set lifecycle to resumed only if there's nothing covering the dream, ex. shade, bouncer,
        // or hub. These updates can come in before onStartDream runs.
        updateLifecycleStateLocked();

        mKeyguardUpdateMonitor.registerCallback(mKeyguardCallback);

        updateRedirectWakeup();
        updateGestureBlockingLocked();
    }

    private void onOccludedChangedLocked(Set<OcclusionReason> reasons) {
        if (DreamOcclusionRefactor.isUnexpectedlyInLegacyMode()) {
            return;
        }

        final boolean isOccluded = !reasons.isEmpty();

        if (mIsOccluded == isOccluded) {
            return;
        }
        mIsOccluded = isOccluded;
        updateLifecycleStateLocked();
        updateGestureBlockingLocked();
    }

    private void updateRedirectWakeup() {
        if (!mStarted) {
            return;
        }

        if (mCommunalSettingsInteractor.isV2FlagEnabled()) {
            // Dream wake redirect is not needed in V2 as we do not need to keep the dream awake
            // underneath the hub anymore as there is no more swipe between the dream and hub. SysUI
            // will automatically transition to the hub when the dream wakes.
            return;
        }

        redirectWake(mCommunalAvailable && !glanceableHubAllowKeyguardWhenDreaming());
    }

    @Override
    public void onEndDream() {
        mEnded = true;
        updateLifecycleStateLocked();
        mResetHandler.reset("ending dream");
    }

    @Override
    public void onWakeRequested() {
        mUiEventLogger.log(CommunalUiEvent.DREAM_TO_COMMUNAL_HUB_DREAM_AWAKE_START);
        if (SceneContainerFlag.isEnabled()) {
            // Scene interactor can only be modified on main thread.
            mExecutor.execute(
                    () ->
                            mLegacySceneInteractor.changeScene(
                                    Scenes.Communal, "dream wake redirect to communal"));
        } else {
            mCommunalInteractor.changeScene(CommunalScenes.Communal,
                    "dream wake requested",
                    mCommunalSettingsInteractor.isV2FlagEnabled()
                            ? CommunalTransitionKeys.INSTANCE.getSimpleFade() : null);
        }
    }

    /**
     * Update the back gesture blocking state. Should only be called from
     * {@link #dreamScopedExecute(Runnable, String)}.
     */
    private void updateGestureBlockingLocked() {
        final boolean shouldBlock;
        if (DreamOcclusionRefactor.isEnabled()) {
            shouldBlock =
                    getLifecycleStateLocked() == Lifecycle.State.RESUMED
                            && !mIsOccluded
                            && !isDreamInPreviewMode();
        } else {
            shouldBlock =
                    getLifecycleStateLocked() == Lifecycle.State.RESUMED
                            && !mShadeExpanded
                            && !mBouncerShowing
                            && !isDreamInPreviewMode()
                            && !mBiometricPromptShowing
                            && !mDreamSwitcherDialogShowing;
        }

        if (shouldBlock) {
            mGestureInteractor.addGestureBlockedMatcher(DREAM_TYPE_MATCHER,
                    GestureInteractor.Scope.Global);
        } else {
            mGestureInteractor.removeGestureBlockedMatcher(DREAM_TYPE_MATCHER,
                    GestureInteractor.Scope.Global);
        }
    }

    private Lifecycle.State getLifecycleStateLocked() {
        return mLifecycleRegistry.getCurrentState();
    }

    private void setLifecycleStateLocked(Lifecycle.State state) {
        mLifecycleRegistry.setCurrentState(state);
    }

    private void updateLifecycleStateLocked() {
        if (getLifecycleStateLocked() != Lifecycle.State.RESUMED
                && getLifecycleStateLocked() != Lifecycle.State.STARTED) {
            return;
        }

        // If anything is on top of the dream, we should stop touch handling.
        boolean shouldPause =
                DreamOcclusionRefactor.isEnabled()
                        ? mIsOccluded || mEnded
                        : mShadeExpanded
                                || mCommunalVisible
                                || mBouncerShowing
                                || mBiometricPromptShowing
                                || mEnded
                                || mDreamSwitcherDialogShowing;

        setLifecycleStateLocked(
                shouldPause ? Lifecycle.State.STARTED : Lifecycle.State.RESUMED);
    }

    @Override
    public void onWakeUp() {
        if (mDreamOverlayContainerViewController != null) {
            mDreamOverlayCallbackController.onWakeUp();
            mDreamOverlayContainerViewController.onWakeUp();
        }
    }

    @Override
    public void onComeToFront() {
        if (DreamOcclusionRefactor.isEnabled()) {
            mExecutor.execute(
                    () -> mDreamOcclusionInteractor.unocclude("dream requested come to front"));
        } else {
            // Make sure the bouncer is closed. Expanding the shade effectively contracts the
            // bouncer an equal amount.
            if (mDreamOverlayContainerViewController != null
                    && mDreamOverlayContainerViewController.isBouncerShowing()) {
                mBouncerScrimController.expand(
                        new ShadeExpansionChangeEvent(
                                /* fraction= */ 1.f, /* expanded= */ false, /* tracking= */ true));
            }

            // closeSystemDialogs takes care of closing anything that responds to the
            // {@link Intent.ACTION_CLOSE_SYSTEM_DIALOGS} broadcast (which includes the notification
            // shade).
            mSystemDialogsCloser.closeSystemDialogs();

            // Hide glanceable hub (this is a nop if glanceable hub is not open).
            if (SceneContainerFlag.isEnabled()) {
                // Scene interactor can only be modified on main thread.
                mExecutor.execute(
                        () ->
                                mLegacySceneInteractor.changeScene(
                                        Scenes.Dream, "closing hub to go to dream"));
            } else {
                mCommunalInteractor.changeScene(CommunalScenes.Blank, "dream come to front", null);
            }
        }
    }

    /**
     * Inserts {@link Window} to host the dream overlay into the dream's parent window. Must be
     * called from the main executing thread. The window attributes closely mirror those that are
     * set by the {@link android.service.dreams.DreamService} on the dream Window.
     *
     * @param layoutParams The {@link android.view.WindowManager.LayoutParams} which allow inserting
     *                     into the dream window.
     */
    private boolean addOverlayWindowLocked(WindowManager.LayoutParams layoutParams) {
        mWindow = new PhoneWindow(mContext);
        // Default to SystemUI name for TalkBack.
        mWindow.setTitle(mWindowTitle);

        WindowManager.LayoutParams safeParams = sanitizeLayoutParams(layoutParams);
        mWindow.setAttributes(safeParams);
        mWindow.setWindowManager(null, safeParams.token, "DreamOverlay", true);

        mWindow.setBackgroundDrawable(new ColorDrawable(0));

        mWindow.clearFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        mWindow.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
        mWindow.addPrivateFlags(WindowManager.LayoutParams.SYSTEM_FLAG_SHOW_FOR_ALL_USERS);
        mWindow.requestFeature(Window.FEATURE_NO_TITLE);
        // Hide all insets when the dream is showing
        mWindow.getDecorView().getWindowInsetsController().hide(WindowInsets.Type.systemBars());
        mWindow.setDecorFitsSystemWindows(false);

        if (DEBUG) {
            Log.d(TAG, "adding overlay window to dream");
        }

        mDreamOverlayContainerViewController.init();
        // Make extra sure the container view has been removed from its old parent (otherwise we
        // risk an IllegalStateException in some cases when setting the container view as the
        // window's content view and the container view hasn't been properly removed previously).
        removeContainerViewFromParentLocked();

        mWindow.setContentView(mDreamOverlayContainerViewController.getContainerView());

        // It is possible that a dream's window (and the dream as a whole) is no longer valid by
        // the time the overlay service processes the dream. This can happen for example if
        // another dream is started immediately after the existing dream begins. In this case, the
        // overlay service should identify the situation through the thrown exception and tear down
        // the overlay.
        try {
            mWindowManager.addView(mWindow.getDecorView(), mWindow.getAttributes());
            return true;
        } catch (WindowManager.BadTokenException exception) {
            Log.e(TAG, "Dream activity window invalid: " + safeParams.packageName,
                    exception);
            return false;
        }
    }

    /**
     * Creates safe allowlisted layout parameters to prevent untrusted apps from injecting
     * arbitrary flags, private flags, or system window types.
     */
    @VisibleForTesting
    WindowManager.LayoutParams sanitizeLayoutParams(
            WindowManager.LayoutParams layoutParams) {
        WindowManager.LayoutParams safeParams = new WindowManager.LayoutParams();
        if (layoutParams != null) {
            safeParams.width = layoutParams.width;
            safeParams.height = layoutParams.height;
            safeParams.format = layoutParams.format;
            safeParams.token = layoutParams.token;
            safeParams.packageName = layoutParams.packageName;
            safeParams.type = WindowManager.LayoutParams.TYPE_BASE_APPLICATION;
        }

        return safeParams;
    }

    private void removeContainerViewFromParentLocked() {
        if (mDreamOverlayContainerViewController == null) {
            return;
        }

        View containerView = mDreamOverlayContainerViewController.getContainerView();
        if (containerView == null) {
            return;
        }
        ViewGroup parentView = (ViewGroup) containerView.getParent();
        if (parentView == null) {
            return;
        }
        Log.w(TAG, "Removing dream overlay container view parent!");
        parentView.removeView(containerView);
    }

    private void updateBouncerShowingLocked(boolean bouncerShowing) {
        if (mBouncerShowing == bouncerShowing) {
            return;
        }

        mBouncerShowing = bouncerShowing;

        updateLifecycleStateLocked();
        updateGestureBlockingLocked();
    }

    private void updateBiometricPromptShowingLocked(boolean biometricPromptShowing) {
        if (mBiometricPromptShowing == biometricPromptShowing) {
            return;
        }

        mBiometricPromptShowing = biometricPromptShowing;

        updateLifecycleStateLocked();
        updateGestureBlockingLocked();
    }

    private void updateDreamSwitcherDialogShowingLocked(boolean dialogShowing) {
        if (mDreamSwitcherDialogShowing == dialogShowing) {
            return;
        }

        mDreamSwitcherDialogShowing = dialogShowing;
        updateLifecycleStateLocked();
        updateGestureBlockingLocked();
    }

    private void dreamScopedExecute(Runnable runnable, String description) {
        mExecutor.execute(() -> {
            if (!mStarted || mEnded) {
                Log.d(TAG, "could not execute when not dreaming:" + description);
                return;
            }

            runnable.run();
        });
    }

    /**
     * Checks if the Dream Switcher feature should be supported. Dream Switcher should be supported
     * if the current dream is not the low-light dream, it is not in preview mode, and it is
     * enabled based on DreamInteractor.
     *
     * @param dreamComponent The current dream component.
     */
    private boolean shouldSupportDreamSwitcher(ComponentName dreamComponent) {
        return mDreamInteractor.isDreamSwitcherEnabled()
                && !isDreamInPreviewMode()
                && dreamComponent != null
                && !dreamComponent.equals(mLowLightDreamComponent);
    }

    /** Requests the dream switcher dialog be triggered. */
    @Override
    public void triggerDreamSwitcherDialog() {
        if (DreamServiceHelper.dreamSwitcherKeyboardEventsEnabled(mContext.getResources())
                && shouldSupportDreamSwitcher(getDreamComponent())) {
            dreamScopedExecute(
                    () -> {
                        if (mDialogController != null) {
                            mDialogController.showDialog();
                        }
                    },
                    "triggering dream switcher from key event");
        }
    }
}
