/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.server.companion.virtual.computercontrol;

import static android.app.Notification.FLAG_COMPUTER_CONTROL;
import static android.companion.virtual.VirtualDeviceParams.DEVICE_POLICY_CUSTOM;
import static android.companion.virtual.VirtualDeviceParams.POLICY_TYPE_AUDIO;
import static android.companion.virtual.VirtualDeviceParams.POLICY_TYPE_BLOCKED_ACTIVITY;
import static android.companion.virtual.VirtualDeviceParams.POLICY_TYPE_DEFAULT_DEVICE_CAMERA_ACCESS;
import static android.companion.virtual.computercontrol.ComputerControlSession.CLOSE_REASON_CALLER_INITIATED;
import static android.companion.virtual.computercontrol.ComputerControlSession.UNSTABLE_REASON_CALLER_INTERACTION;
import static android.companion.virtual.computercontrol.ComputerControlSession.UNSTABLE_REASON_INSETS_CHANGE;
import static android.companion.virtual.computercontrol.ComputerControlSession.CLOSE_REASON_SESSION_EMPTY;
import static android.companion.virtual.computercontrol.ComputerControlSession.CLOSE_REASON_SESSION_TIMED_OUT;
import static android.companion.virtual.computercontrol.ComputerControlSession.CLOSE_REASON_USER_INITIATED;

import static com.android.server.companion.virtual.computercontrol.utils.ComputerControlUtils.isTestAgent;

import android.annotation.IntRange;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.RequiresNoPermission;
import android.annotation.SuppressLint;
import android.annotation.UserIdInt;
import android.app.Activity;
import android.app.ActivityManager.RunningTaskInfo;
import android.app.ActivityOptions;
import android.app.ActivityTaskManager;
import android.app.AppOpsManager;
import android.app.KeyguardManager;
import android.app.Notification;
import android.app.PendingIntent;
import android.app.TaskStackListener;
import android.companion.virtual.IVirtualDevice;
import android.companion.virtual.VirtualDeviceManager;
import android.companion.virtual.VirtualDeviceManager.VirtualDevice;
import android.companion.virtual.VirtualDeviceParams;
import android.companion.virtual.audio.VirtualAudioDevice;
import android.companion.virtual.computercontrol.ComputerControlAccessibilityProxy;
import android.companion.virtual.computercontrol.ComputerControlSession;
import android.companion.virtual.computercontrol.ComputerControlSessionParams;
import android.companion.virtual.computercontrol.ComputerControlUiSnapshot;
import android.companion.virtual.computercontrol.IComputerControlLifecycleCallback;
import android.companion.virtual.computercontrol.IComputerControlSession;
import android.companion.virtual.computercontrol.IInteractiveMirror;
import android.companion.virtual.computercontrol.IStabilityListener;
import android.companion.virtual.computercontrol.ITargetPackagesAdditionCallback;
import android.companion.virtual.computercontrol.LifecycleState;
import android.companion.virtualdevice.flags.Flags;
import android.content.AttributionSource;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentSender;
import android.content.pm.PackageManager;
import android.content.pm.PackageManager.ResolveInfoFlags;
import android.content.pm.ResolveInfo;
import android.graphics.Insets;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.DisplayManagerGlobal;
import android.hardware.display.VirtualDisplay;
import android.hardware.display.VirtualDisplayConfig;
import android.hardware.input.VirtualDpad;
import android.hardware.input.VirtualDpadConfig;
import android.hardware.input.VirtualKeyEvent;
import android.hardware.input.VirtualTouchEvent;
import android.hardware.input.VirtualTouchscreen;
import android.hardware.input.VirtualTouchscreenConfig;
import android.os.Binder;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.IBinder;
import android.os.ICancellationSignal;
import android.os.Parcel;
import android.os.PowerManager;
import android.os.RemoteException;
import android.os.ResultReceiver;
import android.os.Trace;
import android.os.UserHandle;
import android.text.TextUtils;
import android.util.ArraySet;
import android.util.Slog;
import android.util.SparseBooleanArray;
import android.view.Display;
import android.view.DisplayInfo;
import android.view.KeyEvent;
import android.view.Surface;
import android.view.SurfaceControl;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityWindowInfo;
import android.view.autofill.AutofillManagerInternal;
import android.view.inputmethod.EditorInfo;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.inputmethod.IRemoteComputerControlInputConnection;
import com.android.internal.inputmethod.InputConnectionCommandHeader;
import com.android.internal.os.IResultReceiver;
import com.android.internal.util.FunctionalUtils;
import com.android.server.FgThread;
import com.android.server.LocalServices;
import com.android.server.UiThread;
import com.android.server.appinteraction.AppInteractionService;
import com.android.server.companion.virtual.VirtualDeviceManagerInternal;
import com.android.server.companion.virtual.computercontrol.ComputerControlPowerSynchronizer.InteractionHandle;
import com.android.server.companion.virtual.computercontrol.allowlist.ComputerControlAllowlistController;
import com.android.server.input.InputManagerInternal;
import com.android.server.inputmethod.InputMethodManagerInternal;
import com.android.server.notification.NotificationManagerInternal;
import com.android.server.pm.LauncherAppsService.LauncherAppsServiceInternal;
import com.android.server.pm.UserManagerInternal;
import com.android.server.pm.permission.PermissionManagerServiceInterface;
import com.android.server.wm.ActivityTaskManagerInternal;
import com.android.server.wm.SafeActivityOptions;
import com.android.server.wm.WindowManagerInternal;

import java.io.FileDescriptor;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * A computer control session that encapsulates a {@link IVirtualDevice}.
 * The device is created and managed by the system, but it is still owned by the caller.
 *
 * NOTE: Lock ordering precedence: The hierarchy of locks defined in this file is determined by the
 * order in which the locks are declared. If two locks need to be acquired at once, the lock
 * declared earlier in the file needs to be acquired first.
 */
final class ComputerControlSessionImpl extends IComputerControlSession.Stub
        implements IBinder.DeathRecipient, AppOpsManager.OnOpChangedListener {

    private static final String TAG = "ComputerControlSession";
    private static final int TRACE_COOKIE_SESSION = 0;
    private static final int TRACE_COOKIE_WINDOW_DRAW = 1;

    private static final long DEFAULT_GLOBAL_SESSION_TIMEOUT_DURATION_MS =
            TimeUnit.MILLISECONDS.convert(60, TimeUnit.MINUTES);

    private static final Duration SCREEN_OFF_TIMEOUT = Duration.ofSeconds(30);

    // Timeout for waiting for all windows on the display to be drawn before taking a screenshot.
    private static final int WINDOW_DRAW_TIMEOUT_MS = 1000;

    // Input device names are limited to 80 bytes, so keep the prefix shorter than that.
    private static final int MAX_INPUT_DEVICE_NAME_PREFIX_BYTES = 70;

    // Throttle swipe events to avoid misinterpreting them as a fling. Each swipe will
    // consist of a DOWN event, 10 MOVE events spread over 500ms, and an UP event.
    @VisibleForTesting
    static final int SWIPE_STEPS = 10;
    // Delay between consecutive touch events sent during a swipe or a long press gesture.
    @VisibleForTesting
    static final long TOUCH_EVENT_DELAY_MS = 50L;
    // Multiplier for the long press timeout to ensure it's registered as a long press,
    // as some applications might have slightly different thresholds.
    @VisibleForTesting
    static final float LONG_PRESS_TIMEOUT_MULTIPLIER = 1.5f;
    @VisibleForTesting
    static final long KEY_EVENT_DELAY_MS = 50L;
    // The session will be closed whenever the display remains empty for this timeout period.
    // This timeout is used to avoid closing the session immediately upon the display being empty
    // to allow for transient cases of emptiness, like when an Activity is launched in a new task
    // while the current task is finished.
    @VisibleForTesting
    static final long CLOSE_ON_DISPLAY_EMPTY_TIMEOUT_MS = 100L;

    // Vendor and Product IDs for Computer Control virtual input devices.
    // These values are likely unique within the VIRTUAL bus type, but they are not
    // guaranteed to be globally unique forever.
    // TODO: b/443001754 - Remove setVendorId and setProductId in all input devices below,
    //   in favor of reporting dedicated Computer Control metrics.
    private static final int VENDOR_ID = 0x0000;
    @VisibleForTesting
    static final int PRODUCT_ID_DPAD = 0xCC01;
    @VisibleForTesting
    static final int PRODUCT_ID_TOUCHSCREEN = 0xCC03;

    @VisibleForTesting
    static final int[] PRIVACY_RESTRICTED_APP_OPS = {
            AppOpsManager.OP_RECORD_AUDIO,
            AppOpsManager.OP_PLAY_AUDIO,
            AppOpsManager.OP_RECEIVE_SANDBOX_TRIGGER_AUDIO,
            AppOpsManager.OP_PHONE_CALL_MICROPHONE,
            AppOpsManager.OP_RECEIVE_AMBIENT_TRIGGER_AUDIO,
            AppOpsManager.OP_RECEIVE_EXPLICIT_USER_INTERACTION_AUDIO
    };

    private final String mTraceTrack = "ComputerControlSessionImpl#"
            + System.identityHashCode(this);

    private final ComputerControlSessionRequest mRequest;
    private final BinderDelegate mBinderDelegate;

    private final Consumer<ComputerControlSessionImpl> mOnClosedListener;
    private final VirtualDevice mVirtualDevice;
    // The VirtualDisplay is owned by the system and its token must not be leaked to the client.
    private final VirtualDisplay mVirtualDisplay;
    private final int mVirtualDisplayId;
    private final int mVirtualDisplayWidth;
    private final int mVirtualDisplayHeight;
    private final int mVirtualDeviceId;
    private final int mMainDisplayId;
    @Nullable
    private final String mReferenceDisplayAddress;
    private final VirtualTouchscreen mVirtualTouchscreen;
    private final VirtualDpad mVirtualDpad;
    @Nullable
    private final ComputerControlAudioCapture mAudioCapture;
    @Nullable
    private final ComputerControlAudioInjector mAudioInjector;

    private boolean mPrivacyStateRestricted = false;

    @Nullable
    private final ComputerControlAccessibilityProxy mA11yProxy;
    private final AccessibilityManager mAccessibilityManager;

    private final Object mStabilityListenerLock = new Object();
    @GuardedBy("mStabilityListenerLock")
    @Nullable
    private IStabilityListener mStabilityListener;
    @GuardedBy("mStabilityListenerLock")
    @Nullable
    private DeathRecipient mStabilityListenerDeathRecipient;

    @Override
    protected void dump(@NonNull FileDescriptor fd, @NonNull PrintWriter fout,
            @Nullable String[] args) {
        String indent = "        ";
        fout.print(indent);

        fout.print("ComputerControlSession {");
        fout.print(" mDeviceId=" + mVirtualDeviceId);
        fout.print(" mName=" + getName());
        fout.print(" mTargetComputerControlVersion="
                + mRequest.params().getTargetComputerControlVersion());
        fout.print(" mOwnerPackageName=" + mRequest.ownerPackageName());
        fout.print(" mTargetPackageNames=" + mRequest.params().getTargetPackageNames());
        fout.print(" mAppInteractionAttribution="
                + mRequest.params().getAppInteractionAttribution());
        fout.print("}");
        fout.print("\n");
    }

    private final ScheduledExecutorService mScheduler;

    /** Executor for the shared FgThread. */
    private final Executor mFgThreadExecutor;
    private final AppOpsManager mOwnerAppOpsManager;
    private final AutofillManagerInternal mAutofillManagerInternal;
    private final WindowManagerInternal mWindowManagerInternal;
    private final InputMethodManagerInternal mInputMethodManagerInternal;
    private final UserManagerInternal mUserManagerInternal;
    private final ActivityTaskManagerInternal mActivityTaskManagerInternal;
    private final InputManagerInternal mInputManagerInternal;
    private final VirtualDeviceManagerInternal mVirtualDeviceManagerInternal;
    private final LauncherAppsServiceInternal mLauncherAppsServiceInternal;
    private final DisplayManagerGlobal mDisplayManagerGlobal;
    private final ViewConfiguration mViewConfiguration;
    private final Supplier<SurfaceControl.Transaction> mTransactionSupplier;
    private final ComputerControlAllowlistController mAllowlistController;
    private final ComputerControlPendingIntentFactory mPendingIntentFactory;
    private final ComputerControlStatsController mStatsController;
    private final ActivityTaskManager mActivityTaskManager;
    @Nullable private final AppInteractionService mAppInteractionService;

    @GuardedBy("mAllowlistedPackages")
    @VisibleForTesting
    final Set<String> mAllowlistedPackages = new ArraySet<>();

    private final Consumer<ArraySet<String>> mTargetPackagesConsumer;

    /** Cache representing whether screenshot is authorized for each Task ID. */
    @GuardedBy("mScreenshotAllowedTaskIds")
    private final SparseBooleanArray mScreenshotAllowedTaskIds = new SparseBooleanArray();

    /**
     * Whether screenshot is allowed for the client.
     */
    @GuardedBy("mScreenshotAllowedTaskIds")
    @IInteractionResultReceiver.Result
    private int mScreenshotAllowedResult = IInteractionResultReceiver.Result.FAILED;

    @Nullable
    @GuardedBy("mScreenshotAllowedTaskIds")
    private Boolean mIsCurrentTopActivityAllowed = null;

    @GuardedBy("mScreenshotAllowedTaskIds")
    private int mCurrentTopTaskId = -1;

    private static final BiConsumer<ComputerControlInteractionPolicy,
            ComputerControlInteractionPolicy.Callback> BYPASS_POLICY_CHECK =
                    (policy, cb) -> cb.onResult(IInteractionResultReceiver.Result.SUCCESS);

    private final ComputerControlInteractionPolicy mSessionPolicy =
            new ComputerControlInteractionPolicy() {
                @Override
                public void checkInteractionFallback(@NonNull String interactionName,
                        @NonNull Callback callback) {
                    if (!isSessionActive()) {
                        Slog.w(TAG,
                                "Computer control interaction blocked since session is not active: "
                                        + interactionName);
                        callback.onResult(IInteractionResultReceiver.Result.NOT_PERMITTED);
                        return;
                    }
                    callback.onResult(IInteractionResultReceiver.Result.SUCCESS);
                }

                @Override
                public void checkStartActivity(@NonNull Intent intent, @Nullable Bundle options,
                        @NonNull Callback callback) {
                    String packageName =
                            intent.getComponent() != null ? intent.getComponent().getPackageName()
                                    : intent.getPackage();
                    if (packageName == null || !checkLaunchAllowed(packageName,
                            "launch application")) {
                        callback.onResult(IInteractionResultReceiver.Result.NOT_PERMITTED);
                        return;
                    }
                    callback.onResult(IInteractionResultReceiver.Result.SUCCESS);
                }

                @Override
                public void checkStartShortcut(@NonNull String packageName,
                        @NonNull String shortcutId, @Nullable Bundle options,
                        @NonNull Callback callback) {
                    if (!checkLaunchAllowed(packageName, "launch shortcut")) {
                        callback.onResult(IInteractionResultReceiver.Result.NOT_PERMITTED);
                        return;
                    }
                    callback.onResult(IInteractionResultReceiver.Result.SUCCESS);
                }
            };

    // Handle state transitions for the session lifecycle.
    private final ComputerControlSession.LifecycleCallback mStateTransitions =
            new ComputerControlSession.LifecycleCallback() {
                @Override
                public void onActive() {
                    mHasBecomeTopFocusedSinceLastActive.set(false);
                    handleStateTransition();
                    mPowerSync.setShouldTurnOffWhenInactive(false);
                    mStatsController.onSessionActive();
                    setAutofillRestriction(/*restricted= */ true);
                    mSessionTimeoutTimer.resume();
                    if (mA11yProxy != null) {
                        mAccessibilityManager.registerDisplayProxy(mA11yProxy);
                    }
                }

                @Override
                public void onBlocked(@ComputerControlSession.SessionBlockReason int reason,
                        @Nullable String blockingPackage) {
                    cancelOngoingInputInteraction();
                    handleStateTransition();
                    mPowerSync.setShouldTurnOffWhenInactive(true);
                    mStatsController.onSessionBlocked(reason);
                    setAutofillRestriction(/*restricted= */ false);
                    mSessionTimeoutTimer.pause();
                    if (mA11yProxy != null) {
                        mAccessibilityManager.unregisterDisplayProxy(mA11yProxy);
                    }
                }

                // Shared configuration updates when transitioning between non-closed states.
                private void handleStateTransition() {
                    updateMirrorInteractivity();
                    final boolean hasInteractiveMirrors;
                    synchronized (mInteractiveMirrors) {
                        hasInteractiveMirrors =
                                getFirstMirrorThatIsInteractiveLocked() != null;
                    }
                    updatePrivacyState(hasInteractiveMirrors);
                    synchronized (mScreenshotAllowedTaskIds) {
                        updateSurfaceLocked();
                    }
                }

                @Override
                public void onClosed(@ComputerControlSession.SessionCloseReason int reason) {
                    releaseResources();
                    setAutofillRestriction(/*restricted= */ false);
                    mStatsController.onSessionClosed(reason);
                    Trace.asyncTraceForTrackEnd(mTraceTrack, TRACE_COOKIE_SESSION);
                }
            };

    // Keeps track of the current lifecycle state. Thread safe.
    private final SessionLifecycle mLifecycle;

    private final Object mNotificationLock = new Object();
    @GuardedBy("mNotificationLock")
    @Nullable
    private NotificationInfo mNotificationInfo = null;
    @Nullable
    private volatile PendingIntent mPreviewIntent = null;

    @GuardedBy("mInteractiveMirrors")
    // A list of active interactive mirrors. The presence of mirrors indicates foreground
    // automation, which enables touch visualization.
    private final List<InteractiveMirrorImpl> mInteractiveMirrors = new ArrayList<>();
    @GuardedBy("mInteractiveMirrors")
    @Nullable
    private InteractionHandle mInteractiveMirrorInteractionHandle = null;

    // Tracks if the current activity has become top focused since the last active state.
    // Since we allow the virtual display to steal top-focused state only while blocked, we are
    // using this as a proxy for user interaction with the session (through any of its mirrors).
    // Any interaction by the user (touch, keys, IME) with a mirror is expected to
    // result in the virtual display stealing top-focused state.
    private final AtomicBoolean mHasBecomeTopFocusedSinceLastActive = new AtomicBoolean(false);

    private final Object mInputInteractionLock = new Object();
    @GuardedBy("mInputInteractionLock")
    @Nullable
    private AsyncInteraction mInputInteraction = null;

    @Nullable
    private ScheduledFuture<?> mDisplayEmptyScheduledAction;

    // Surface-related members. To ensure thread safety, these should only be read
    // from the mScheduler executor.
    @Nullable
    private volatile Surface mClientSurface;
    @Nullable
    private Surface mCurrentSurface;
    private final SurfaceControl mHolderSurfaceControl = new SurfaceControl.Builder()
            .setName("ComputerControlHolderSurface")
            .setBufferSize(1, 1)
            .build();
    private final Surface mHolderSurface = new Surface(mHolderSurfaceControl);
    private final Function<Surface, Surface> mSurfaceCloner;

    private final TaskStackListener mTaskStackListener = new TaskStackListener() {
        @Override
        public void onTaskMovedToFront(RunningTaskInfo taskInfo) {
            if (taskInfo.displayId != mVirtualDisplayId) {
                return;
            }
            ComponentName baseActivity = taskInfo.baseActivity;
            Boolean isBaseAllowed = null;
            if (baseActivity != null) {
                isBaseAllowed = isActivityLaunchAllowed(baseActivity, mRequest.ownerUserId());
            }
            synchronized (mScreenshotAllowedTaskIds) {
                mCurrentTopTaskId = taskInfo.taskId;
                if (isBaseAllowed != null) {
                    mScreenshotAllowedTaskIds.put(taskInfo.taskId, isBaseAllowed);
                }
                updateSurfaceLocked();
            }
        }

        @Override
        public void onTaskRemoved(int taskId) {
            synchronized (mScreenshotAllowedTaskIds) {
                mScreenshotAllowedTaskIds.delete(taskId);
                if (mCurrentTopTaskId == taskId) {
                    mCurrentTopTaskId = -1;
                }
                updateSurfaceLocked();
            }
        }
    };

    private final PausableTimer mSessionTimeoutTimer;

    // Whether this is a session only intended for testing ComputerControl functionality.
    private final boolean mIsTestSession;

    private final Object mWindowDrawLock = new Object();
    // Whether a window draw as a result of a screenshot request is in progress.
    @GuardedBy("mWindowDrawLock")
    private boolean mIsWaitingForWindowDraw = false;
    @GuardedBy("mWindowDrawLock")
    private boolean mIsWaitingForScreenshotResult = false;
    @GuardedBy("mWindowDrawLock")
    @Nullable
    private InteractionHandle mScreenshotInteractionHandle;

    private final ComputerControlPowerSynchronizer mPowerSync;
    private final ComputerControlPowerSynchronizer.Callback mPowerSyncCallback =
            new ComputerControlPowerSynchronizer.Callback() {
                @Override
                public void forceWindowDraw(Consumer<Boolean> callback) {
                    requestScreenshotInternal(callback, /* waitForClientResult= */false);
                }

                @Override
                public void turnDisplayOn() {
                    mVirtualDevice.wakeUp();
                }

                @Override
                public void turnDisplayOff() {
                    mVirtualDevice.goToSleep();
                }
            };

    private final Context mDisplayUiContext;
    // Access on the UI thread only.
    @Nullable
    private View mInsetsProviderView;
    // Access on the UI thread only.
    @NonNull
    private Insets mAppliedInsets = Insets.NONE;
    private final WindowManager.LayoutParams mInsetsProviderLayoutParams =
            createInsetsProviderLayoutParams();

    private final InteractiveMirrorImpl.InteractiveMirrorImplCallback mInteractiveMirrorCallback =
            new InteractiveMirrorImpl.InteractiveMirrorImplCallback() {
                @Override
                public void onInteractiveChanged(boolean isInteractive) {
                    final boolean hasInteractiveMirrors;
                    synchronized (mInteractiveMirrors) {
                        var firstMirror = getFirstMirrorThatIsInteractiveLocked();
                        hasInteractiveMirrors = firstMirror != null;
                        if (firstMirror != null) {
                            // If any mirror is interactive, allow it to steal top focus to allow
                            // key event and IME interactions from the user.
                            mWindowManagerInternal.setCanStealTopFocusForDisplay(
                                    mVirtualDisplayId, /* canStealTopFocus= */ true);
                            mWindowManagerInternal
                                    .setFocusedA11yEmbeddedConnectionReceiverOnDisplay(
                                            mVirtualDisplayId,
                                            firstMirror.getA11yEmbeddedConnectionReceiver());
                            mVirtualDevice.setDisplayImePolicy(mVirtualDisplayId,
                                    WindowManager.DISPLAY_IME_POLICY_FALLBACK_DISPLAY);
                            mWindowManagerInternal.setFallbackDisplayForImeOnDisplay(
                                    mVirtualDisplayId, firstMirror.getHostDisplayId());
                        } else {
                            // If all mirrors are non-interactive, disable top focus stealing for
                            // the virtual display by clearing the override.
                            mWindowManagerInternal.setCanStealTopFocusForDisplay(
                                    mVirtualDisplayId, /* canStealTopFocus= */ false);
                            mWindowManagerInternal
                                    .setFocusedA11yEmbeddedConnectionReceiverOnDisplay(
                                            mVirtualDisplayId, null);
                            mVirtualDevice.setDisplayImePolicy(mVirtualDisplayId,
                                    WindowManager.DISPLAY_IME_POLICY_HIDE);
                        }
                    }
                    updatePrivacyState(hasInteractiveMirrors);
                    mStatsController.onMirrorViewInteractive(isInteractive);
                }

                @Override
                public void onHostDisplayIdChanged(int displayId) {
                    synchronized (mInteractiveMirrors) {
                        var firstMirror = getFirstMirrorThatIsInteractiveLocked();
                        if (firstMirror == null) {
                            return;
                        }
                        mWindowManagerInternal.setFallbackDisplayForImeOnDisplay(
                                mVirtualDisplayId, firstMirror.getHostDisplayId());
                    }
                }

                @Override
                public void onRequestedInsetsChanged() {
                    updateInsets();
                }

                @Override
                public void onClose(InteractiveMirrorImpl mirror) {
                    removeInteractiveMirror(mirror);
                }
            };

    ComputerControlSessionImpl(Context context,
            ComputerControlAllowlistController allowlistController,
            ComputerControlSessionRequest request,
            ComputerControlSessionProcessor.VirtualDeviceFactory virtualDeviceFactory,
            Consumer<ComputerControlSessionImpl> onClosedListener,
            @Nullable String referenceDisplayAddress,
            @NonNull BiConsumer<ComputerControlSessionImpl, ArraySet<String>>
                    targetPackagesConsumer) {
        this(context, DisplayManagerGlobal.getInstance(), allowlistController,
                ViewConfiguration.get(context), DEFAULT_GLOBAL_SESSION_TIMEOUT_DURATION_MS,
                SurfaceControl.Transaction::new, request,
                virtualDeviceFactory, ComputerControlPendingIntentFactory.DEFAULT,
                onClosedListener, FgThread.getExecutor(),
                referenceDisplayAddress, Executors.newSingleThreadScheduledExecutor(),
                DEFAULT_BINDER_DELEGATE, targetPackagesConsumer,
                ComputerControlSessionImpl::cloneSurface);
    }

    @VisibleForTesting
    ComputerControlSessionImpl(Context context, DisplayManagerGlobal displayManagerGlobal,
            ComputerControlAllowlistController allowlistController,
            ViewConfiguration viewConfiguration, long globalSessionTimeoutDurationMs,
            Supplier<SurfaceControl.Transaction> transactionSupplier,
            ComputerControlSessionRequest request,
            ComputerControlSessionProcessor.VirtualDeviceFactory virtualDeviceFactory,
            ComputerControlPendingIntentFactory pendingIntentFactory,
            Consumer<ComputerControlSessionImpl> onClosedListener, Executor fgThreadExecutor,
            @Nullable String referenceDisplayAddress, ScheduledExecutorService scheduler,
            @NonNull BinderDelegate binderDelegate,
            @NonNull BiConsumer<ComputerControlSessionImpl, ArraySet<String>>
                    targetPackagesConsumer,
            @NonNull Function<Surface, Surface> surfaceCloner) {
        Trace.asyncTraceForTrackBegin(mTraceTrack, "Session", TRACE_COOKIE_SESSION);
        mBinderDelegate = binderDelegate;
        mSurfaceCloner = surfaceCloner;
        mFgThreadExecutor = fgThreadExecutor;
        mViewConfiguration = viewConfiguration;
        mTransactionSupplier = transactionSupplier;
        mAllowlistController = allowlistController;
        PermissionManagerServiceInterface permissionManager = LocalServices.getService(
                PermissionManagerServiceInterface.class);
        mRequest = request;
        mPendingIntentFactory = pendingIntentFactory;
        mPreviewIntent = request.params().getPreviewIntent();
        mReferenceDisplayAddress = referenceDisplayAddress;
        mScheduler = scheduler;
        mLifecycle = new SessionLifecycle(mScheduler, mStateTransitions);

        mTargetPackagesConsumer = (targetPackages) ->
                targetPackagesConsumer.accept(this, targetPackages);

        mIsTestSession = isTestAgent(request.ownerUid(),
                request.ownerPackageName(), request.ownerPackageManager(), permissionManager);

        mOnClosedListener = onClosedListener;
        mAutofillManagerInternal = LocalServices.getService(AutofillManagerInternal.class);
        mWindowManagerInternal = LocalServices.getService(WindowManagerInternal.class);
        mInputMethodManagerInternal = LocalServices.getService(
                InputMethodManagerInternal.class);
        mUserManagerInternal = LocalServices.getService(UserManagerInternal.class);
        mActivityTaskManagerInternal = LocalServices.getService(
                ActivityTaskManagerInternal.class);
        mInputManagerInternal = LocalServices.getService(InputManagerInternal.class);
        mVirtualDeviceManagerInternal = LocalServices.getService(
                VirtualDeviceManagerInternal.class);
        mLauncherAppsServiceInternal = LocalServices.getService(
                LauncherAppsServiceInternal.class);
        mDisplayManagerGlobal = displayManagerGlobal;
        mActivityTaskManager = context.getSystemService(ActivityTaskManager.class);
        mStatsController = new ComputerControlStatsController(
                context.getPackageManager(), request.attributionSource(), request.params());
        if (android.app.appfunctions.flags.Flags.enableAppInteractionApi()) {
            mAppInteractionService = LocalServices.getService(AppInteractionService.class);
        } else {
            mAppInteractionService = null;
        }

        // TODO(b/469400179): Consider using the display from the app's context instead.
        mMainDisplayId = mUserManagerInternal.getMainDisplayAssignedToUser(request.ownerUserId());

        // This assumes that {@link ComputerControlSessionParams#getTargetPackageNames()}
        // never contains any packageNames that the session owner should never be able to
        // launch. This is validated in {@link ComputerControlSessionProcessor} prior to
        // creating the session.
        mAllowlistedPackages.addAll(request.params().getTargetPackageNames());

        final VirtualDeviceParams.Builder virtualDeviceParamsBuilder =
                new VirtualDeviceParams.Builder()
                        .setName(getName())
                        .setLocalDeviceOnly(true)
                        .setDevicePolicy(POLICY_TYPE_BLOCKED_ACTIVITY, DEVICE_POLICY_CUSTOM)
                        .setDevicePolicy(POLICY_TYPE_DEFAULT_DEVICE_CAMERA_ACCESS,
                                DEVICE_POLICY_CUSTOM)
                        .setScreenOffTimeout(SCREEN_OFF_TIMEOUT)
                        .setClientAttributionSource(request.attributionSource());
        if (!Flags.vdmAppOps()) {
            virtualDeviceParamsBuilder.setDevicePolicy(POLICY_TYPE_AUDIO, DEVICE_POLICY_CUSTOM);
        }
        final VirtualDeviceParams virtualDeviceParams = virtualDeviceParamsBuilder.build();

        final VirtualDisplayConfig virtualDisplayConfig = createSessionDisplayConfig(
                UUID.randomUUID().toString(), getTargetDisplayInfo());
        final int displayWidth = virtualDisplayConfig.getWidth();
        final int displayHeight = virtualDisplayConfig.getHeight();
        mVirtualDisplayWidth = displayWidth;
        mVirtualDisplayHeight = displayHeight;

        VirtualDevice virtualDevice = null;
        try {
            final AttributionSource attributionSource = Flags.computerControlSystemOwnedA11yProxy()
                    ? AttributionSource.myAttributionSource()
                    : request.attributionSource();
            virtualDevice = virtualDeviceFactory.createVirtualDevice(
                    request.appToken(), attributionSource, virtualDeviceParams);
            mVirtualDevice = virtualDevice;
            mVirtualDeviceId = mVirtualDevice.getDeviceId();
            mVirtualDevice.addActivityListener(mScheduler, new ComputerControlActivityListener());

            // Create the display with a clean identity so it can be trusted. The virtual display's
            // token must not be leaked to the client.
            mVirtualDisplay = mVirtualDevice.createVirtualDisplay(
                    virtualDisplayConfig, mScheduler, new VirtualDisplay.Callback() {
                        @Override
                        public void onPaused() {
                            if (mPowerSync != null) mPowerSync.notifyDisplayState(false);
                        }

                        @Override
                        public void onResumed() {
                            if (mPowerSync != null) mPowerSync.notifyDisplayState(true);
                        }

                        @Override
                        public void onStopped() {
                            if (mPowerSync != null) mPowerSync.notifyDisplayState(false);
                        }
                    });
            mVirtualDisplayId = mVirtualDisplay.getDisplay().getDisplayId();
            mDisplayUiContext = context.createDisplayContext(mVirtualDisplay.getDisplay());
            mWindowManagerInternal.setAnimationsDisabledForDisplay(mVirtualDisplayId, true);
            mWindowManagerInternal.enablePowerOptimizations(mVirtualDisplayId, /* enable = */ true);
            mWindowManagerInternal.enableClientRenderingLimitationsOnDisplay(
                    mVirtualDisplayId, /* enable = */true);
            mWindowManagerInternal.setCanStealTopFocusForDisplay(
                    mVirtualDisplayId, /* canStealTopFocus= */ false);

            PowerManager powerManager = context.getSystemService(PowerManager.class);
            PowerManager.WakeLock wakeLock = powerManager.newWakeLock(
                    PowerManager.FULL_WAKE_LOCK | PowerManager.ON_AFTER_RELEASE
                            | PowerManager.ACQUIRE_CAUSES_WAKEUP,
                    TAG + ":powerSynchronizer", mVirtualDisplayId);
            mPowerSync = new ComputerControlPowerSynchronizer(wakeLock, mPowerSyncCallback,
                    mScheduler);

            mVirtualDevice.setDisplayImePolicy(
                    mVirtualDisplayId, WindowManager.DISPLAY_IME_POLICY_HIDE);

            final String inputDeviceNamePrefix =
                    createInputDeviceNamePrefix(request.ownerPackageName());

            final String dpadName = inputDeviceNamePrefix + "-dpad";
            final VirtualDpadConfig virtualDpadConfig =
                    new VirtualDpadConfig.Builder()
                            .setAssociatedDisplayId(mVirtualDisplayId)
                            .setInputDeviceName(dpadName)
                            .setVendorId(VENDOR_ID)
                            .setProductId(PRODUCT_ID_DPAD)
                            .build();
            mVirtualDpad = mVirtualDevice.createVirtualDpad(virtualDpadConfig);

            final String touchscreenName = inputDeviceNamePrefix + "-tscr";
            final VirtualTouchscreenConfig virtualTouchscreenConfig =
                    new VirtualTouchscreenConfig.Builder(displayWidth, displayHeight)
                            .setAssociatedDisplayId(mVirtualDisplayId)
                            .setInputDeviceName(touchscreenName)
                            .setVendorId(VENDOR_ID)
                            .setProductId(PRODUCT_ID_TOUCHSCREEN)
                            .build();
            mVirtualTouchscreen = mVirtualDevice.createVirtualTouchscreen(virtualTouchscreenConfig);

            if (Flags.vdmAppOps()) {
                mAudioInjector = null;
                mAudioCapture = null;
                updatePrivacyState(/* hasInteractiveMirrors= */ false);
            } else {
                // Take control of the audio streams
                VirtualAudioDevice virtualAudioDevice = mVirtualDevice.createVirtualAudioDevice(
                        mVirtualDisplay, null, null);
                mAudioInjector = new ComputerControlAudioInjector(virtualAudioDevice);
                mAudioInjector.startAudioInjection();
                mAudioCapture = new ComputerControlAudioCapture(virtualAudioDevice);
                mAudioCapture.startAudioCapture();
            }

            request.appToken().linkToDeath(this, 0);
            mSessionTimeoutTimer = new PausableTimer(mScheduler, globalSessionTimeoutDurationMs,
                    () -> close(CLOSE_REASON_SESSION_TIMED_OUT));

            mAccessibilityManager = context.getSystemService(AccessibilityManager.class);
            if (Flags.computerControlSystemOwnedA11yProxy()) {
                mA11yProxy = new ComputerControlAccessibilityProxy(mVirtualDisplayId,
                        new Handler(FgThread.get().getLooper()));
            } else {
                mA11yProxy = null;
            }
        } catch (RemoteException e) {
            if (virtualDevice != null) {
                virtualDevice.close();
            }
            throw e.rethrowFromSystemServer();
        }

        postSessionNotification();
        mTargetPackagesConsumer.accept(new ArraySet<>(mAllowlistedPackages));

        mOwnerAppOpsManager = request.ownerContext().getSystemService(AppOpsManager.class);
        mOwnerAppOpsManager.startWatchingMode(AppOpsManager.OP_COMPUTER_CONTROL,
                request.ownerPackageName(), this);
        mActivityTaskManagerInternal.registerTaskStackListener(mTaskStackListener);
    }

    private boolean isUserDisplay() {
        // The agent never operates on the physical default display
        if (mVirtualDisplayId == Display.DEFAULT_DISPLAY) {
            return true;
        }
        // Check the Main display for this user
        // This handles MUMD and foldable states where display 0 might not be the primary one.
        if (mVirtualDisplayId == mMainDisplayId) {
            return true;
        }

        return false;
    }

    private DisplayInfo getTargetDisplayInfo() {
        if (TextUtils.isEmpty(mReferenceDisplayAddress)) {
            Slog.i(TAG, "No configured reference display, using main display " + mMainDisplayId
                    + " for Computer Control virtual display dimensions");
            return mDisplayManagerGlobal.getDisplayInfo(mMainDisplayId);
        }
        long configAddress = Long.parseLong(mReferenceDisplayAddress);
        int[] displayIds = mDisplayManagerGlobal.getDisplayIds(/* includeDisabled= */ true);
        for (int i = 0; i < displayIds.length; i++) {
            DisplayInfo info = mDisplayManagerGlobal.getDisplayInfo(displayIds[i]);
            if (info != null && info.address != null) {
                long physicalId = info.address.getPhysicalDisplayId();
                if (physicalId == configAddress) {
                    Slog.i(TAG,
                            "Using configured reference display " + displayIds[i]
                                    + " (physical address: " + mReferenceDisplayAddress
                                    + ") for Computer Control virtual display dimensions");
                    return info;
                }
            }
        }
        return mDisplayManagerGlobal.getDisplayInfo(mMainDisplayId);
    }

    private void setAutofillRestriction(boolean restricted) {
        if (mAutofillManagerInternal != null && !isUserDisplay()) {
            mAutofillManagerInternal.onDisplayRestrictionChanged(mVirtualDisplayId, restricted);
        }
    }

    /**
     * Create the session's display to have the same size and density as that of the
     * {@code refDisplayInfo} when it is in its natural orientation.
     */
    private static VirtualDisplayConfig createSessionDisplayConfig(String name,
            DisplayInfo refDisplayInfo) {
        final int displayFlags = DisplayManager.VIRTUAL_DISPLAY_FLAG_TRUSTED
                | DisplayManager.VIRTUAL_DISPLAY_FLAG_ALWAYS_UNLOCKED;

        final int displayWidth;
        final int displayHeight;
        if (refDisplayInfo.rotation == Surface.ROTATION_90
                || refDisplayInfo.rotation == Surface.ROTATION_270) {
            displayWidth = refDisplayInfo.logicalHeight;
            displayHeight = refDisplayInfo.logicalWidth;
        } else {
            displayWidth = refDisplayInfo.logicalWidth;
            displayHeight = refDisplayInfo.logicalHeight;
        }

        return new VirtualDisplayConfig.Builder(
                name, displayWidth, displayHeight,
                refDisplayInfo.logicalDensityDpi)
                .setFlags(displayFlags)
                .setIgnoreActivitySizeRestrictions(true)
                .build();
    }

    int getVirtualDisplayId() {
        return mVirtualDisplayId;
    }

    int getVirtualDisplayWidth() {
        return mVirtualDisplayWidth;
    }

    int getVirtualDisplayHeight() {
        return mVirtualDisplayHeight;
    }

    int getDeviceId() {
        return mVirtualDeviceId;
    }

    @Nullable
    PendingIntent getPreviewIntent() {
        return mPreviewIntent;
    }

    /** Adds a consumer that should be notified for state changes. */
    public void addLifecycleStateConsumer(@NonNull Consumer<LifecycleState> stateConsumer) {
        mLifecycle.addStateConsumer(stateConsumer);
    }

    @NonNull
    String getName() {
        return mRequest.name();
    }

    @NonNull
    String getOwnerPackageName() {
        return mRequest.ownerPackageName();
    }

    int getOwnerUid() {
        return mRequest.ownerUid();
    }

    boolean isAutomatingPackage(@NonNull String packageName) {
        synchronized (mAllowlistedPackages) {
            return mAllowlistedPackages.contains(packageName);
        }
    }

    @Nullable
    NotificationInfo getNotificationInfo() {
        synchronized (mNotificationLock) {
            return mNotificationInfo;
        }
    }

    @NonNull
    Set<String> getAllowlistedPackages() {
        synchronized (mAllowlistedPackages) {
            return new ArraySet<>(mAllowlistedPackages);
        }
    }

    @Nullable
    ComputerControlSessionParams.NotificationParams getNotificationParams() {
        return mRequest.params().getNotificationParams();
    }

    int getOwnerUserId() {
        return mRequest.ownerUserId();
    }

    @NonNull
    PackageManager getPackageManager() {
        return mRequest.ownerPackageManager();
    }

    @Nullable
    KeyguardManager getKeyguardManager() {
        return mRequest.ownerContext().getSystemService(KeyguardManager.class);
    }

    boolean isTestSession() {
        return mIsTestSession;
    }

    void monitor() {
        synchronized (mAllowlistedPackages) { /* no-op */ }
        synchronized (mScreenshotAllowedTaskIds) { /* no-op */ }
        synchronized (mNotificationLock) { /* no-op */ }
        synchronized (mWindowDrawLock) { /* no-op */ }
        synchronized (mInputInteractionLock) { /* no-op */ }
        synchronized (mInteractiveMirrors) {
            for (int i = 0; i < mInteractiveMirrors.size(); i++) {
                mInteractiveMirrors.get(i).monitor();
            }
        }
        mLifecycle.monitor();
        mStatsController.monitor();
        mSessionTimeoutTimer.monitor();
    }

    @Override
    public void initialize(IComputerControlLifecycleCallback callback, Surface clientSurface) {
        if (mClientSurface != null) {
            throw new IllegalStateException("Client surface is already initialized");
        }
        mClientSurface = clientSurface;

        synchronized (mScreenshotAllowedTaskIds) {
            updateSurfaceLocked();
        }

        mLifecycle.initializeWithRemoteCallback(callback);
    }

    @Override
    @SuppressLint("AndroidFrameworkRequiresPermission")
    public void launchApplication(@NonNull String packageName, @Nullable String className)
            throws RemoteException {
        final Intent intent = getLaunchIntent(packageName, className);
        if (intent == null) {
            throw new IllegalArgumentException(
                    "Could not find launcher activity for " + packageName);
        }

        launchApplicationWithIntent(intent, /* options */ null, packageName,
                /* resultSender= */ null);
    }

    @Override
    @SuppressLint("AndroidFrameworkRequiresPermission")
    @Nullable
    public ICancellationSignal startActivity(@NonNull Intent intent, @Nullable Bundle options,
            IInteractionResultReceiver receiver) throws RemoteException {
        if (!Flags.fixComputerControlStartActivityIdentity()) {
            throw new UnsupportedOperationException("startActivity is not supported");
        }
        // The supplied intent has to be an explicit intent
        String packageName = intent.getComponent() != null
                ? intent.getComponent().getPackageName() : intent.getPackage();
        if (packageName == null) {
            throw new IllegalArgumentException("Intent must have a package name or component set");
        }

        Intent launchIntent = getLaunchIntent(intent);
        if (launchIntent == null) {
            throw new IllegalArgumentException(
                    "Could not find launcher activity for " + packageName);
        }

        final var unstablePeriod = mA11yProxy != null
                ? mA11yProxy.newUnstablePeriod(UNSTABLE_REASON_CALLER_INTERACTION)
                : null;

        return performAsyncInteraction(receiver,
                (policy, cb) -> policy.checkStartActivity(intent, options, cb),
                result -> () -> launchApplicationWithIntent(launchIntent, options, packageName,
                        result), unstablePeriod);
    }

    @Override
    @SuppressLint("AndroidFrameworkRequiresPermission")
    @Nullable
    public ICancellationSignal startShortcut(@NonNull String packageName,
            @NonNull String shortcutId, @Nullable Bundle options,
            IInteractionResultReceiver receiver) throws RemoteException {
        if (!Flags.computerControlStartShortcut()) {
            throw new UnsupportedOperationException("startShortcut is not enabled");
        }

        Bundle startActivityOptions = populateLaunchOptions(options);
        final var unstablePeriod = mA11yProxy != null
                ? mA11yProxy.newUnstablePeriod(UNSTABLE_REASON_CALLER_INTERACTION)
                : null;

        return performAsyncInteraction(receiver,
                (policy, cb) -> policy.checkStartShortcut(packageName, shortcutId, options, cb),
                result -> () -> {
                    // The AI Agent (which is the default assistant on the device and is expected
                    // to be registered with the active VoiceInteractionService) has the necessary
                    // privileges to launch shortcuts. Android's ShortcutService explicitly allows
                    // access to applications registered with the VoiceInteractionService.
                    boolean success = mLauncherAppsServiceInternal.startShortcut(
                            mRequest.ownerUid(),
                            mRequest.attributionSource().getPid(),
                            mRequest.ownerPackageName(),
                            packageName,
                            mRequest.attributionSource().getAttributionTag(),
                            shortcutId,
                            /* sourceBounds= */ null,
                            startActivityOptions,
                            mRequest.ownerUserId());
                    if (!success) {
                        Slog.e(TAG,
                                "Failed to start shortcut: " + shortcutId + " for " + packageName);
                        result.send(IInteractionResultReceiver.Result.FAILED);
                        return;
                    }
                    // TODO(b/518627748): Also add support for noting the shortcuts usage in
                    // ComputerControlStats
                    mStatsController.onApplicationLaunched(packageName);
                    result.send(IInteractionResultReceiver.Result.SUCCESS);
                }, unstablePeriod);
    }

    @Override
    @Nullable
    public ICancellationSignal handOverApplications(IInteractionResultReceiver receiver) {
        final int callingPid = Binder.getCallingPid();
        final int callingUid = Binder.getCallingUid();

        final var unstablePeriod = mA11yProxy != null
                ? mA11yProxy.newUnstablePeriod(UNSTABLE_REASON_CALLER_INTERACTION)
                : null;

        return performAsyncInteraction(receiver,
                BYPASS_POLICY_CHECK,
                result -> () -> {
                    mBinderDelegate.withCleanCallingIdentity(() -> moveAllTasks(
                            mVirtualDisplayId, mMainDisplayId, callingPid, callingUid));
                    close(CLOSE_REASON_CALLER_INITIATED);
                    result.send(IInteractionResultReceiver.Result.SUCCESS);
                }, unstablePeriod);
    }

    @Override
    @Nullable
    public ICancellationSignal tap(@IntRange(from = 0) int x, @IntRange(from = 0) int y,
            IInteractionResultReceiver receiver) throws RemoteException {
        final var unstablePeriod = mA11yProxy != null
                ? mA11yProxy.newUnstablePeriod(UNSTABLE_REASON_CALLER_INTERACTION)
                : null;
        mStatsController.onTap();
        return performAsyncInteraction(receiver,
                (policy, cb) -> policy.checkTap(x, y, cb),
                result -> () -> {
                    mVirtualTouchscreen.sendTouchEvent(
                            createTouchEvent(x, y, VirtualTouchEvent.ACTION_DOWN));
                    mVirtualTouchscreen.sendTouchEvent(
                            createTouchEvent(x, y, VirtualTouchEvent.ACTION_UP));
                    result.send(IInteractionResultReceiver.Result.SUCCESS);
                }, unstablePeriod);
    }

    @Override
    @Nullable
    public ICancellationSignal swipe(
            @IntRange(from = 0) int fromX, @IntRange(from = 0) int fromY,
            @IntRange(from = 0) int toX, @IntRange(from = 0) int toY,
            IInteractionResultReceiver receiver) throws RemoteException {
        final var unstablePeriod = mA11yProxy != null
                ? mA11yProxy.newUnstablePeriod(UNSTABLE_REASON_CALLER_INTERACTION)
                : null;
        mStatsController.onSwipe();
        return performAsyncInteraction(receiver,
                (policy, cb) -> policy.checkSwipe(fromX, fromY, toX, toY, cb),
                result -> createSwipeInteraction(result, fromX, fromY, toX, toY, SWIPE_STEPS),
                unstablePeriod);
    }

    @Override
    @Nullable
    public ICancellationSignal longPress(@IntRange(from = 0) int x, @IntRange(from = 0) int y,
            IInteractionResultReceiver receiver) throws RemoteException {
        final var unstablePeriod = mA11yProxy != null
                ? mA11yProxy.newUnstablePeriod(UNSTABLE_REASON_CALLER_INTERACTION)
                : null;
        int longPressStepCount =
                (int) Math.ceil(
                        (double) mViewConfiguration.getLongPressTimeoutMillis()
                                * LONG_PRESS_TIMEOUT_MULTIPLIER / TOUCH_EVENT_DELAY_MS);
        mStatsController.onLongPress();
        return performAsyncInteraction(receiver,
                (policy, cb) -> policy.checkLongPress(x, y, cb),
                result -> createSwipeInteraction(result, x, y, x, y, longPressStepCount),
                unstablePeriod);
    }

    @Override
    @Nullable
    public ICancellationSignal performAction(@ComputerControlSession.Action int actionCode,
            IInteractionResultReceiver receiver) throws RemoteException {
        final var unstablePeriod = mA11yProxy != null
                ? mA11yProxy.newUnstablePeriod(UNSTABLE_REASON_CALLER_INTERACTION)
                : null;
        mStatsController.onPerformAction(actionCode);
        return performAsyncInteraction(receiver,
                (policy, cb) -> policy.checkPerformAction(actionCode, cb),
                result -> () -> {
                    if (actionCode == ComputerControlSession.ACTION_GO_BACK) {
                        mVirtualDpad.sendKeyEvent(
                                createKeyEvent(KeyEvent.KEYCODE_BACK, VirtualKeyEvent.ACTION_DOWN));
                        mVirtualDpad.sendKeyEvent(
                                createKeyEvent(KeyEvent.KEYCODE_BACK, VirtualKeyEvent.ACTION_UP));
                        result.send(IInteractionResultReceiver.Result.SUCCESS);
                    } else {
                        Slog.e(TAG, "Invalid action code for performAction: "
                                + ComputerControlSession.actionToString(actionCode));
                        result.send(IInteractionResultReceiver.Result.FAILED);
                    }
                }, unstablePeriod);
    }

    @Override
    @Nullable
    public IInteractiveMirror createInteractiveMirror(
            IResultReceiver a11yEmbeddedConnectionReceiver, SurfaceControl outMirrorSurface) {
        final var mirror = createInteractiveMirrorImpl(a11yEmbeddedConnectionReceiver);
        if (mirror == null) {
            return null;
        }
        final boolean foregroundMirroringStarted;
        synchronized (mInteractiveMirrors) {
            foregroundMirroringStarted = mInteractiveMirrors.isEmpty();
            mInteractiveMirrors.add(mirror);
            if (foregroundMirroringStarted) {
                if (mInteractiveMirrorInteractionHandle != null) {
                    throw new IllegalStateException(
                            "Interaction handle already held when entering foreground mirroring");
                }
                mInteractiveMirrorInteractionHandle = mPowerSync.obtainInteractionHandle();
                // Automation is no longer running in the background. Show touches.
                mInputManagerInternal.setForceShowTouchesOnDisplay(mVirtualDisplayId,
                        true /* enabled */);
                // Automation is happening in the foreground, so enable rendering.
                mWindowManagerInternal.enableClientRenderingLimitationsOnDisplay(
                        mVirtualDisplayId, /* enable = */false);
                mWindowManagerInternal.enablePowerOptimizations(
                        mVirtualDisplayId, /* enable = */false);
                mWindowManagerInternal.requestHardwareRendererOutputEnabled(mVirtualDisplayId,
                        0 /* timeoutMs */, (success) -> {
                        }, mScheduler);
            }
        }
        outMirrorSurface.copyFrom(mirror.getMirrorLeash(),
                "ComputerControlSessionImpl#createInteractiveMirrorDisplay");
        if (foregroundMirroringStarted) {
            mStatsController.onMirroringStarted();
        }
        mStatsController.onMirrorViewCreated();
        return mirror;
    }

    @Override
    public void onOpChanged(String op, String packageName) {}

    @Override
    public void onOpChanged(@NonNull String op, @NonNull String packageName, int userId) {
        if (!AppOpsManager.OPSTR_COMPUTER_CONTROL.equals(op)
                || !Objects.equals(packageName, mRequest.ownerPackageName())
                || userId != mRequest.ownerUserId()) {
            return;
        }

        try {
            final int uid =
                    mRequest.ownerPackageManager().getPackageUidAsUser(packageName, userId);
            final int mode = mOwnerAppOpsManager.checkOpNoThrow(op, uid, packageName);
            Slog.i(TAG, "onOpChanged: Found new mode " + mode + " for package " + packageName
                    + " for user id " + userId);
            if (mode == AppOpsManager.MODE_IGNORED) {
                close(CLOSE_REASON_USER_INITIATED);
            }
        } catch (PackageManager.NameNotFoundException e) {
            Slog.e(TAG, "onOpChanged: Failed to get uid for package " + packageName
                    + " for user id " + userId);
        }
    }

    private boolean checkLaunchAllowed(@NonNull String packageName,
            @NonNull String actionDescription) {
        synchronized (mAllowlistedPackages) {
            if (!mAllowlistedPackages.contains(packageName)) {
                throw new IllegalArgumentException(
                        "Trying to "
                                + actionDescription
                                + " "
                                + packageName
                                + " which is not a target package for the current session");
            }
        }

        // TODO(b/444600407): Remove this once the consent model is per-target app. While the
        // consent is general, the caller can extend the list of target packages dynamically.
        if (!isSessionActive()) {
            Slog.e(TAG, "Cannot " + actionDescription + ": Agent interaction is not available");
            return false;
        }
        cancelOngoingInputInteraction();
        return true;
    }

    private @NonNull Bundle populateLaunchOptions(@Nullable Bundle options) {
        // If we block input and screenshots in the blocked state, we simply allow all
        // activities to launch. We detect blocked state automatically when an activity
        // launch request comes in for a package that's not allowed to launch.
        Bundle finalOptions = options != null ? options : new Bundle();
        ActivityOptions activityOptions = ActivityOptions.fromBundle(finalOptions);
        if (activityOptions == null) {
            activityOptions = ActivityOptions.makeBasic();
        }
        activityOptions.setLaunchDisplayId(mVirtualDisplayId);
        activityOptions.setPendingIntentBackgroundActivityStartMode(
                ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS);
        activityOptions.setPendingIntentCreatorBackgroundActivityStartMode(
                ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS);
        return activityOptions.toBundle();
    }

    private void launchApplicationWithIntent(@NonNull Intent launchIntent,
            @Nullable Bundle options, @NonNull String packageName,
            @Nullable AsyncInteractionResultSender resultSender) {
        if (mA11yProxy != null) {
            mA11yProxy.resetStabilityState(UNSTABLE_REASON_CALLER_INTERACTION);
        }
        if (!checkLaunchAllowed(packageName, "launch application")) {
            if (resultSender != null) {
                resultSender.send(IInteractionResultReceiver.Result.NOT_PERMITTED);
            }
            return;
        }

        Bundle startActivityOptions = populateLaunchOptions(options);
        if (Flags.fixComputerControlStartActivityIdentity()) {
            // To allow the activity launch to happen from the system caller identity while
            // preserving the session owner's UID, PID, and package name, we call
            // startActivitiesInPackage explicitly. This ensures ActivityTaskManager validates
            // activity export status and permissions against the client's identity.
            SafeActivityOptions safeOptions = new SafeActivityOptions(
                    ActivityOptions.fromBundle(startActivityOptions),
                    mRequest.attributionSource().getPid(),
                    mRequest.ownerUid());
            mActivityTaskManagerInternal.startActivitiesInPackage(
                    /* uid= */ mRequest.ownerUid(),
                    /* realCallingPid= */ mRequest.attributionSource().getPid(),
                    /* realCallingUid= */ mRequest.ownerUid(),
                    /* callingPackage= */ mRequest.ownerPackageName(),
                    /* callingFeatureId= */ mRequest.attributionSource().getAttributionTag(),
                    /* intents= */ new Intent[] { launchIntent },
                    /* resolvedTypes= */ new String[1],
                    /* resultTo= */ null,
                    /* options= */ safeOptions,
                    /* userId= */ mRequest.ownerUserId(),
                    /* validateIncomingUser= */ false,
                    /* originatingPendingIntent= */ null,
                    /* allowBalExemptionForSystemProcess= */ false);
        } else {
            mBinderDelegate.withCleanCallingIdentity(() -> {
                mActivityTaskManagerInternal.startActivityAsUser(
                        mRequest.appThread(), mRequest.ownerPackageName(),
                        mRequest.attributionSource().getAttributionTag(), launchIntent, null,
                        Intent.FLAG_ACTIVITY_NEW_TASK, startActivityOptions,
                        mRequest.ownerUserId());
            });
        }
        mStatsController.onApplicationLaunched(packageName);
        if (resultSender != null) {
            resultSender.send(IInteractionResultReceiver.Result.SUCCESS);
        }
    }

    @Nullable
    private InteractiveMirrorImpl createInteractiveMirrorImpl(
            IResultReceiver a11yEmbeddedConnectionReceiver) {
        final var mirror =
                mWindowManagerInternal.createMirrorForDisplayContent(mVirtualDisplayId);
        if (mirror == null) {
            Slog.w(TAG, "Failed to create DisplayMirror from WM for display: " + mVirtualDisplayId);
            return null;
        }
        return new InteractiveMirrorImpl(mirror, a11yEmbeddedConnectionReceiver,
                mTransactionSupplier, mDisplayManagerGlobal.getDisplayInfo(mVirtualDisplayId),
                mInputManagerInternal, isMirrorInteractionAllowed(), mInteractiveMirrorCallback);
    }

    private void removeInteractiveMirror(InteractiveMirrorImpl interactiveMirror) {
        final boolean foregroundMirroringStopped;
        synchronized (mInteractiveMirrors) {
            if (!mInteractiveMirrors.remove(interactiveMirror)) {
                return;
            }
            foregroundMirroringStopped = mInteractiveMirrors.isEmpty();
            if (foregroundMirroringStopped) {
                try (InteractionHandle handle = mInteractiveMirrorInteractionHandle) {
                    Objects.requireNonNull(handle,
                            "Interaction handle not held when exiting foreground mirroring");
                    mInteractiveMirrorInteractionHandle = null;
                    // Automation is fully running in the background. No need to show touches.
                    mInputManagerInternal.setForceShowTouchesOnDisplay(mVirtualDisplayId,
                            false /* enabled */);
                    // Disable rendering during background automation, where windows will only draw
                    // when the client requests a screenshot.
                    mWindowManagerInternal.enableClientRenderingLimitationsOnDisplay(
                            mVirtualDisplayId, /* enable = */true);
                    mWindowManagerInternal.enablePowerOptimizations(
                            mVirtualDisplayId, /* enable = */true);
                    synchronized (mWindowDrawLock) {
                        if (!mIsWaitingForWindowDraw) {
                            mWindowManagerInternal.requestHardwareRendererOutputDisabled(
                                    mVirtualDisplayId);
                        }
                    }
                }
            }
        }
        try (var transaction = mTransactionSupplier.get()) {
            interactiveMirror.closeWithTransaction(transaction);
            transaction.apply();
        }
        updateInsets();
        if (foregroundMirroringStopped) {
            mStatsController.onMirroringStopped();
        }
    }

    private void removeAllInteractiveMirrorsOnSessionClose() {
        synchronized (mInteractiveMirrors) {
            if (mInteractiveMirrors.isEmpty()) {
                return;
            }
            try (var transaction = mTransactionSupplier.get()) {
                for (int i = 0; i < mInteractiveMirrors.size(); i++) {
                    mInteractiveMirrors.get(i).closeWithTransaction(transaction);
                }
                transaction.apply();
            }
            mInteractiveMirrors.clear();

            // Automation is fully running in the background. No need to show touches.
            mInputManagerInternal.setForceShowTouchesOnDisplay(mVirtualDisplayId,
                    false /* enabled */);
        }
    }

    private void updateMirrorInteractivity() {
        try (var transaction = mTransactionSupplier.get()) {
            synchronized (mInteractiveMirrors) {
                for (int i = 0; i < mInteractiveMirrors.size(); i++) {
                    mInteractiveMirrors.get(i).updateInteractivity(isMirrorInteractionAllowed(),
                            transaction);
                }
            }
            transaction.apply();
        }
    }

    // Policy method for when any mirror is allowed to be interacted with by the user. The user
    // currently must only interact when the client is blocked, to avoid interfering with client
    // interactions.
    private boolean isMirrorInteractionAllowed() {
        return mLifecycle.getCurrentState() instanceof LifecycleState.Blocked;
    }

    /**
     * Returns {@code true} if the agent is actively automating the session.
     * This is the basis for various policies, such as whether autofill or
     * camera, audio etc. is enabled for a session.
     */
    public boolean isSessionActive() {
        return mLifecycle.getCurrentState() instanceof LifecycleState.Active;
    }

    private void updatePrivacyState(boolean hasInteractiveMirrors) {
        boolean shouldAllowPhysicalDeviceAudioPlayback =
                mLifecycle.getCurrentState() instanceof LifecycleState.Blocked
                        && hasInteractiveMirrors;

        if (Flags.vdmAppOps()) {
            boolean shouldBeRestricted = !shouldAllowPhysicalDeviceAudioPlayback;
            if (mPrivacyStateRestricted != shouldBeRestricted) {
                Slog.d(TAG, "updatePrivacyState: changing restriction from "
                        + mPrivacyStateRestricted + " to " + shouldBeRestricted);
                mPrivacyStateRestricted = shouldBeRestricted;
                mVirtualDeviceManagerInternal.setAppOpsRestricted(
                        mVirtualDeviceId,
                        PRIVACY_RESTRICTED_APP_OPS,
                        shouldBeRestricted);
            }
        } else {
            if (shouldAllowPhysicalDeviceAudioPlayback) {
                if (mAudioCapture != null) {
                    mAudioCapture.stopAudioCapture();
                }
                if (mAudioInjector != null) {
                    mAudioInjector.stopAudioInjection();
                }
            } else {
                if (mAudioCapture != null) {
                    mAudioCapture.startAudioCapture();
                }
                if (mAudioInjector != null) {
                    mAudioInjector.startAudioInjection();
                }
            }
        }
    }

    @GuardedBy("mInteractiveMirrors")
    @Nullable
    private InteractiveMirrorImpl getFirstMirrorThatIsInteractiveLocked() {
        for (int i = 0; i < mInteractiveMirrors.size(); i++) {
            var mirror = mInteractiveMirrors.get(i);
            if (mirror.isInteractive()) {
                return mirror;
            }
        }
        return null;
    }

    @SuppressLint("WrongConstant")
    @Override
    @Nullable
    public ICancellationSignal insertText(@NonNull String text, boolean replaceExisting,
            boolean commit, IInteractionResultReceiver receiver) {
        final var unstablePeriod = mA11yProxy != null
                ? mA11yProxy.newUnstablePeriod(UNSTABLE_REASON_CALLER_INTERACTION)
                : null;
        return performAsyncInteraction(receiver,
                (policy, cb) -> policy.checkInsertText(text, replaceExisting, commit, cb),
                result -> createInsertTextInteraction(result, text, replaceExisting, commit),
                unstablePeriod);
    }

    @Nullable
    private AsyncInteraction createInsertTextInteraction(AsyncInteractionResultSender result,
            String text, boolean replaceExisting, boolean commit) {
        final InputMethodManagerInternal.ComputerControlInputConnectionData data =
                getInputConnectionData(mVirtualDisplayId);
        if (data == null) {
            Slog.e(TAG, "Unable to insert text: No input connection data found!");
            result.send(IInteractionResultReceiver.Result.FAILED);
            return null;
        }
        final var ic  = data.inputConnection();
        if (ic == null) {
            Slog.e(TAG, "Unable to insert text: No input connection found!");
            result.send(IInteractionResultReceiver.Result.FAILED);
            return null;
        }
        mStatsController.onInsertText();

        return new AsyncInteraction() {

            // Null indicates that the commit task is not scheduled or already completed.
            private final AtomicReference<ScheduledFuture<?>> mCommitFuture =
                    new AtomicReference<>();

            @Override
            public void run() {
                // TODO(b/422134565): Implement client invoker logic to pass the correct session
                // id when "client text view" invalidates input while view remains focused.
                // Currently, if we set text using A11y nodes or the application sets text into
                // the text field outside of input connection (while text view is focused), CC
                // session will no longer be able to insert text until the text view restarts
                // the input connection.
                try {
                    if (replaceExisting) {
                        ic.replaceText(new InputConnectionCommandHeader(0), 0 /* start */,
                                Integer.MAX_VALUE /* end */, text, 1 /* newCursorPosition */);
                    } else {
                        ic.commitText(new InputConnectionCommandHeader(0), text,
                                1 /* newCursorPosition */);
                    }

                    if (!commit) {
                        result.send(IInteractionResultReceiver.Result.SUCCESS);
                        return;
                    }

                    mCommitFuture.set(
                            mScheduler.schedule(this::performCommit, KEY_EVENT_DELAY_MS,
                                     TimeUnit.MILLISECONDS));
                } catch (RemoteException e) {
                    Slog.e(TAG, "Unable to insert text through InputConnection", e);
                    result.send(IInteractionResultReceiver.Result.FAILED);
                }
            }

            // Use the saved editor info of the current client on CC display to perform the
            // default editor action (if any). Otherwise fallback to pressing enter key.
            // Introduced a delay for performing editor action/pressing enter key to let the
            // text be committed to text field first. Some apps might be processing input
            // connection actions differently causing race conditions between "insertion of
            // text" and "committing the text" actions. Introducing a small delay (50 ms),
            // would ensure things happen in order.
            private void performCommit() {
                ScheduledFuture<?> future = mCommitFuture.getAndSet(null);
                if (future == null) {
                    // Already cancelled or complete.
                    return;
                }

                try {
                    if (!performDefaultEditorAction(data.editorInfo(), ic)) {
                        Slog.w(TAG,
                                "Unable to perform editor action to commit text: defaulting "
                                        + "to pressing enter key");
                        ic.sendKeyEvent(new InputConnectionCommandHeader(0),
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER));
                        ic.sendKeyEvent(new InputConnectionCommandHeader(0),
                                new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER));
                    }
                } catch (RemoteException e) {
                    Slog.e(TAG, "Unable to commit text through InputConnection", e);
                    result.send(IInteractionResultReceiver.Result.FAILED);
                    return;
                }
                result.send(IInteractionResultReceiver.Result.SUCCESS);
            }

            @Override
            public void cancel(boolean isRemoteCancelRequest) {
                ScheduledFuture<?> future = mCommitFuture.getAndSet(null);
                if (future == null) {
                    // Already cancelled or complete.
                    return;
                }
                future.cancel(false);
                result.send(isRemoteCancelRequest
                        ? IInteractionResultReceiver.Result.CANCELLED
                        : IInteractionResultReceiver.Result.FAILED);
            }
        };
    }

    @Override
    public void attachNotificationInfo(int notificationId, String notificationTag) {
        if (mRequest.params().getTargetComputerControlVersion()
                >= ComputerControlSessionParams.MIN_COMPUTER_CONTROL_VERSION_FOR_ANDROID_17) {
            Slog.d(TAG, "Target computer control version is greater than or equal to v5, skipping"
                        + " notification info attachment");
            return;
        }

        synchronized (mNotificationLock) {
            if (mNotificationInfo != null) {
                throw new IllegalStateException("Notification info already set");
            }
            mNotificationInfo = new NotificationInfo(notificationId, notificationTag);
        }
    }

    /** Notifies that the top focused display ID has changed. */
    public void onTopFocusedDisplayChanged(int displayId) {
        if (displayId == mVirtualDisplayId) {
            mHasBecomeTopFocusedSinceLastActive.set(true);
            synchronized (mScreenshotAllowedTaskIds) {
                updateSurfaceLocked();
            }
        }
    }

    @Override
    public void setPreviewIntent(@Nullable PendingIntent previewIntent) {
        if (mRequest.params().getTargetComputerControlVersion()
                >= ComputerControlSessionParams.MIN_COMPUTER_CONTROL_VERSION_FOR_ANDROID_17
                && previewIntent == null) {
            throw new IllegalArgumentException("Preview intent must not be null");
        }
        mPreviewIntent = previewIntent;
    }

    @Override
    public void requestScreenshot(IInteractionResultReceiver receiver) {
        Objects.requireNonNull(receiver);
        final LifecycleState state = mLifecycle.getCurrentState();
        if (state instanceof LifecycleState.Closed) {
            Slog.e(TAG, "Cannot request screenshot: Session is closed");
            deliverResult(receiver, IInteractionResultReceiver.Result.FAILED);
            return;
        }
        {
            int result = getScreenshotAllowedResult();
            if (result != IInteractionResultReceiver.Result.SUCCESS) {
                Slog.w(TAG, "Screenshot blocked with reason: " + resultToString(result));
                deliverResult(receiver, result);
                return;
            }
        }

        mPowerSync.ensureDisplayOn(null, (success) -> {
            if (!success) {
                deliverResult(receiver, IInteractionResultReceiver.Result.FAILED);
                return;
            }

            int result = getScreenshotAllowedResult();
            if (result != IInteractionResultReceiver.Result.SUCCESS) {
                Slog.w(TAG, "Screenshot blocked with reason: " + resultToString(result));
                deliverResult(receiver, result);
                return;
            }

            requestScreenshotInternal((screenshotSuccess) -> {
                deliverResult(receiver,
                        screenshotSuccess
                                ? IInteractionResultReceiver.Result.SUCCESS
                                : IInteractionResultReceiver.Result.FAILED);
            }, /* waitForClientResult= */true);
        });
    }

    private void requestScreenshotInternal(@NonNull Consumer<Boolean> callback,
            boolean waitForClientResult) {
        synchronized (mWindowDrawLock) {
            if (mIsWaitingForWindowDraw) {
                Slog.w(TAG, "Cannot request screenshot: Window draw is already in progress");
                callback.accept(false);
                return;
            }
            if (mIsWaitingForScreenshotResult) {
                Slog.w(TAG, "Cannot request screenshot: Awaiting result for previous request");
                callback.accept(false);
                return;
            }
            if (mScreenshotInteractionHandle != null) {
                throw new IllegalStateException(
                        "Screenshot interaction handle already held when requesting screenshot");
            }

            final boolean success = mWindowManagerInternal.requestHardwareRendererOutputEnabled(
                    mVirtualDisplayId, WINDOW_DRAW_TIMEOUT_MS,
                    (drawSuccess) -> onWindowsDrawnCallback(drawSuccess, callback), mScheduler);
            if (!success) {
                callback.accept(false);
                return;
            }
            mIsWaitingForWindowDraw = true;
            mIsWaitingForScreenshotResult = waitForClientResult;
            mScreenshotInteractionHandle = mPowerSync.obtainInteractionHandle();
            Trace.asyncTraceForTrackBegin(mTraceTrack, "isWaitingForWindowDraw",
                    TRACE_COOKIE_WINDOW_DRAW);
        }
    }

    @Override
    public void notifyScreenshotResult() {
        synchronized (mInteractiveMirrors) {
            synchronized (mWindowDrawLock) {
                if (!mIsWaitingForScreenshotResult) {
                    return;
                }
                mIsWaitingForScreenshotResult = false;
                trackWindowDrawFinishLocked();
            }
        }
    }


    @Nullable
    @GuardedBy("mScreenshotAllowedTaskIds")
    private boolean isTaskScreenshotAllowedLocked(int taskId) {
        if (taskId == -1) {
            Slog.w(TAG, "Failed to get top task ID in isTaskScreenshotAllowedLocked");
            return false;
        }

        int index = mScreenshotAllowedTaskIds.indexOfKey(taskId);
        if (index >= 0) {
            return mScreenshotAllowedTaskIds.valueAt(index);
        }

        Slog.w(TAG, "Task " + taskId
                + " not found in screenshot allowance cache, defaulting to disallowed");
        return false;
    }

    private void onWindowsDrawnCallback(boolean success,
            @NonNull Consumer<Boolean> callback) {
        if (!success) {
            Slog.w(TAG, "Timed out waiting for windows to be drawn!");
        }
        synchronized (mInteractiveMirrors) {
            synchronized (mWindowDrawLock) {
                mIsWaitingForWindowDraw = false;
                trackWindowDrawFinishLocked();
            }
        }
        callback.accept(success);
    }

    @GuardedBy({"mInteractiveMirrors", "mWindowDrawLock"})
    private void trackWindowDrawFinishLocked() {
        if (mIsWaitingForWindowDraw || mIsWaitingForScreenshotResult) {
            return;
        }
        try (InteractionHandle handle = mScreenshotInteractionHandle) {
            Objects.requireNonNull(handle,
                    "Screenshot interaction handle is null for screenshot request");
            mScreenshotInteractionHandle = null;

            if (mInteractiveMirrors.isEmpty()) {
                mWindowManagerInternal.requestHardwareRendererOutputDisabled(
                        mVirtualDisplayId);
            }
            Trace.asyncTraceForTrackEnd(mTraceTrack, TRACE_COOKIE_WINDOW_DRAW);
        }
    }

    @Override
    public void notifyBlocked() {
        mLifecycle.updateLifecycleState((config) -> {
            config.mCallerInitiatedBlock = true;
        });
    }

    @Override
    public void notifySuspend() {
        mLifecycle.updateLifecycleState((config) -> {
            config.mCallerInitiatedSuspend = true;
        });
    }

    @Override
    public boolean requestResume() {
        return mLifecycle.exitBlockedState();
    }

    @Override
    public void addPackagesForAutomation(@NonNull List<String> packageNames,
            @NonNull ITargetPackagesAdditionCallback callback) {
        if (packageNames.isEmpty()) {
            throw new IllegalArgumentException("Package list can't be empty");
        }

        ArraySet<String> packagesToRequest = new ArraySet<>();
        synchronized (mAllowlistedPackages) {
            for (int i = 0; i < packageNames.size(); i++) {
                String packageName = packageNames.get(i);
                if (!mAllowlistedPackages.contains(packageName)) {
                    packagesToRequest.add(packageName);
                }
            }

            if (packagesToRequest.isEmpty()) {
                try {
                    callback.onTargetPackagesAdditionSuccess();
                } catch (RemoteException e) {
                    Slog.e(TAG, "Failed to notify target packages addition success", e);
                }
                return;
            }

            if (mAllowlistedPackages.size() + packagesToRequest.size()
                    > ComputerControlSessionParams.MAX_TARGET_PACKAGES) {
                throw new IllegalArgumentException(
                        "Total number of target package names must not exceed "
                                + ComputerControlSessionParams.MAX_TARGET_PACKAGES);
            }
        }

        for (int i = 0; i < packagesToRequest.size(); i++) {
            String packageName = packagesToRequest.valueAt(i);
            if (!mAllowlistController.isPackageAutomatable(packageName, getOwnerUserId(),
                    mIsTestSession, getOwnerPackageName(), getPackageManager(),
                    getKeyguardManager())) {
                Slog.e(TAG, "Cannot add package non-automatable " + packageName);
                throw new IllegalArgumentException(
                        "Invalid target package for ComputerControl: " + packageName);
            }
        }

        if (mIsTestSession) {
            addTargetPackages(packagesToRequest, callback);
            return;
        }

        final ResultReceiver resultReceiver =
                new ConsentResultReceiver(new ArrayList<>(packagesToRequest),
                        callback).prepareForIpc();
        try {
            callback.onTargetPackagesAdditionPending(
                    mPendingIntentFactory.createConsentPendingIntent(
                            mRequest.ownerContext(), mRequest.ownerUid(), getOwnerPackageName(),
                            new ArrayList<>(packagesToRequest), resultReceiver));
        } catch (RemoteException e) {
            Slog.e(TAG, "Failed to notify add packages pending", e);
        }
    }

    @Override
    public void close() throws RemoteException {
        close(CLOSE_REASON_CALLER_INITIATED);
    }

    @Override
    public void addStabilityListener(long timeoutMillis, IStabilityListener listener)
            throws RemoteException {
        if (listener == null) {
            return;
        }
        if (mA11yProxy == null) {
            return;
        }
        synchronized (mStabilityListenerLock) {
            if (mStabilityListener != null) {
                throw new IllegalStateException("A stability listener is already set.");
            }
            DeathRecipient deathRecipient = () -> removeStabilityListener(listener);
            listener.asBinder().linkToDeath(deathRecipient, 0);

            mStabilityListener = listener;
            mStabilityListenerDeathRecipient = deathRecipient;

            mA11yProxy.setStabilityListener(timeoutMillis, Runnable::run,
                    new ComputerControlSession.StabilityListener() {
                        @Override
                        public void onSessionStable() {
                            synchronized (mStabilityListenerLock) {
                                if (mStabilityListener == listener) {
                                    try {
                                        listener.onSessionStable();
                                    } catch (RemoteException e) {
                                        Slog.e(TAG, "Failed to call onSessionStable", e);
                                    }
                                }
                            }
                        }

                        @Override
                        public void onSessionUnstable(int reason) {
                            synchronized (mStabilityListenerLock) {
                                if (mStabilityListener == listener) {
                                    try {
                                        listener.onSessionUnstable(reason);
                                    } catch (RemoteException e) {
                                        Slog.e(TAG, "Failed to call onSessionUnstable", e);
                                    }
                                }
                            }
                        }
                    });
        }
    }

    @Override
    public void removeStabilityListener(IStabilityListener listener) {
        if (listener == null) {
            return;
        }
        if (mA11yProxy == null) {
            return;
        }
        synchronized (mStabilityListenerLock) {
            if (mStabilityListener == null
                    || !mStabilityListener.asBinder().equals(listener.asBinder())) {
                return;
            }
            try {
                mStabilityListener.asBinder().unlinkToDeath(mStabilityListenerDeathRecipient, 0);
            } catch (NoSuchElementException e) {
                // Ignore, binder already died
            }
            mStabilityListener = null;
            mStabilityListenerDeathRecipient = null;
            mA11yProxy.clearStabilityListener();
        }
    }

    @Override
    public void requestUiSnapshot(IUiSnapshotResultReceiver receiver) throws RemoteException {
        if (receiver == null) {
            return;
        }
        if (mA11yProxy == null) {
            receiver.onUiSnapshotResult(null, IInteractionResultReceiver.Result.FAILED);
            return;
        }
        int result = getScreenshotAllowedResult();
        if (result != IInteractionResultReceiver.Result.SUCCESS) {
            Slog.w(TAG, "UI Snapshot blocked with reason: " + resultToString(result));
            receiver.onUiSnapshotResult(null, result);
            return;
        }

        Binder.withCleanCallingIdentity(() -> {
            List<AccessibilityWindowInfo> windows = mA11yProxy.getWindows();
            ComputerControlUiSnapshot snapshot =
                    ComputerControlUiSnapshot.fromAccessibilityWindowInfos(windows);
            try {
                receiver.onUiSnapshotResult(snapshot, IInteractionResultReceiver.Result.SUCCESS);
            } catch (RemoteException e) {
                Slog.e(TAG, "Failed to call onUiSnapshotResult", e);
            }
        });
    }

    @Override
    public void notifyFirstFrameReceived() {
        if (mA11yProxy != null) {
            mA11yProxy.onImageAvailable();
        }
    }

    void close(@ComputerControlSession.SessionCloseReason int closeReason) {
        mLifecycle.updateLifecycleState((config) -> {
            if (config.mClosed != null) {
                return;
            }
            config.mClosed = new LifecycleState.Closed(closeReason);
        });
    }

    @Override
    public void binderDied() {
        try {
            close();
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    private void addTargetPackages(@NonNull Collection<String> packages,
            @NonNull ITargetPackagesAdditionCallback callback) {
        final ArraySet<String> targetPackages;
        synchronized (mAllowlistedPackages) {
            mAllowlistedPackages.addAll(packages);
            targetPackages = new ArraySet<>(mAllowlistedPackages);
        }
        mTargetPackagesConsumer.accept(targetPackages);
        try {
            callback.onTargetPackagesAdditionSuccess();
        } catch (RemoteException e) {
            Slog.e(TAG, "Failed to notify target packages change success", e);
        }
    }

    private void releaseResources() {
        cancelOngoingInputInteraction();
        mSessionTimeoutTimer.close();
        mPowerSync.close();
        if (mAudioInjector != null) {
            mAudioInjector.close();
        }
        if (mAudioCapture != null) {
            mAudioCapture.close();
        }
        if (mA11yProxy != null) {
            try {
                mAccessibilityManager.unregisterDisplayProxy(mA11yProxy);
            } catch (RuntimeException e) {
                Slog.e(TAG, "Failed to unregister accessibility display proxy", e);
            }
            mA11yProxy.close();
        }
        mVirtualDevice.close(); // closes also the VirtualAudioDevice
        mRequest.appToken().unlinkToDeath(this, 0);
        makeSessionNotificationCancellable();
        removeAllInteractiveMirrorsOnSessionClose();
        mOwnerAppOpsManager.stopWatchingMode(this);
        mActivityTaskManagerInternal.unregisterTaskStackListener(mTaskStackListener);
        mHolderSurface.release();
        mHolderSurfaceControl.release();
        if (mClientSurface != null) {
            mClientSurface.release();
        }
        mOnClosedListener.accept(this);
    }

    private void postSessionNotification() {
        ComputerControlSessionParams.NotificationParams notificationParams =
                mRequest.params().getNotificationParams();
        if (notificationParams != null) {
            Notification notification = notificationParams.getNotification();
            notification.flags |= FLAG_COMPUTER_CONTROL;
            mRequest.ownerNotificationManager().notifyAsPackage(mRequest.ownerPackageName(),
                    notificationParams.getNotificationTag(),
                    notificationParams.getNotificationId(),
                    notification);
        }
    }

    private void makeSessionNotificationCancellable() {
        ComputerControlSessionParams.NotificationParams notificationParams =
                mRequest.params().getNotificationParams();
        if (notificationParams != null) {
            LocalServices.getService(NotificationManagerInternal.class)
                    .removeComputerControlFlagFromNotification(mRequest.ownerPackageName(),
                            notificationParams.getNotificationId(), mRequest.ownerUserId());
        }
    }

    private AsyncInteraction createSwipeInteraction(AsyncInteractionResultSender result, int fromX,
            int fromY, int toX, int toY, int stepCount) {
        return new AsyncInteraction() {

            @GuardedBy("this")
            @Nullable
            private ScheduledFuture<?> mSwipeFuture;
            @GuardedBy("this")
            private boolean mCompletedOrCancelled = false;

            @Override
            public void run() {
                mVirtualTouchscreen.sendTouchEvent(
                        createTouchEvent(fromX, fromY, VirtualTouchEvent.ACTION_DOWN));

                performSwipeStepInternal(/* step= */0);
            }

            private void performSwipeStepInternal(int step) {
                boolean isFinished = false;
                synchronized (this) {
                    if (mCompletedOrCancelled) {
                        // The swipe was already cancelled or completed.
                        return;
                    }

                    final double fraction = ((double) step) / stepCount;
                    // This makes the movement distance smaller towards the end.
                    final double easedFraction = Math.sin(fraction * Math.PI / 2);
                    final int currentX = (int) (fromX + (toX - fromX) * easedFraction);
                    final int currentY = (int) (fromY + (toY - fromY) * easedFraction);
                    final int nextStep = step + 1;

                    mVirtualTouchscreen.sendTouchEvent(
                            createTouchEvent(currentX, currentY, VirtualTouchEvent.ACTION_MOVE));

                    if (nextStep > stepCount) {
                        mVirtualTouchscreen.sendTouchEvent(
                                createTouchEvent(toX, toY, VirtualTouchEvent.ACTION_UP));
                        mCompletedOrCancelled = true;
                        mSwipeFuture = null;
                        isFinished = true;
                    } else {
                        mSwipeFuture = mScheduler.schedule(
                                () -> performSwipeStepInternal(nextStep),
                                TOUCH_EVENT_DELAY_MS, TimeUnit.MILLISECONDS);
                    }
                }
                if (isFinished) {
                    result.send(IInteractionResultReceiver.Result.SUCCESS);
                }
            }

            @Override
            public void cancel(boolean isRemoteCancelRequest) {
                boolean shouldSendResult = false;
                synchronized (this) {
                    if (mCompletedOrCancelled) {
                        // The swipe is already complete.
                        return;
                    }
                    if (mSwipeFuture != null) {
                        mSwipeFuture.cancel(false);
                    }
                    mVirtualTouchscreen.sendTouchEvent(
                            createTouchEvent(toX, toY, VirtualTouchEvent.ACTION_CANCEL));
                    mCompletedOrCancelled = true;
                    mSwipeFuture = null;
                    shouldSendResult = true;
                }
                if (shouldSendResult) {
                    result.send(isRemoteCancelRequest
                            ? IInteractionResultReceiver.Result.CANCELLED
                            : IInteractionResultReceiver.Result.FAILED);
                }
            }
        };
    }

    private static boolean performDefaultEditorAction(@Nullable EditorInfo editorInfo,
            @NonNull IRemoteComputerControlInputConnection ic) throws RemoteException {
        // Check if currently active input connection on CC display has a valid editor action
        // provided by the client view
        if (editorInfo != null && editorInfo.imeOptions != EditorInfo.IME_ACTION_UNSPECIFIED
                && (editorInfo.imeOptions & EditorInfo.IME_MASK_ACTION)
                != EditorInfo.IME_ACTION_NONE) {
            ic.performEditorAction(new InputConnectionCommandHeader(0),
                    editorInfo.imeOptions & EditorInfo.IME_MASK_ACTION);
            return true;
        }
        return false;
    }

    private void cancelOngoingInputInteraction() {
        synchronized (mInputInteractionLock) {
            AsyncInteraction interaction = mInputInteraction;
            mInputInteraction = null;
            if (interaction != null) {
                Slog.d(TAG, "Canceling input interaction: cancelOngoingInputInteraction");
                interaction.cancel(/* isRemoteCancelRequest= */false);
            }
        }
    }

    private String createInputDeviceNamePrefix(String packageName) {
        final String prefix = packageName + ":" + getName();

        byte[] bytes = prefix.getBytes(StandardCharsets.UTF_8);
        if (bytes.length <= MAX_INPUT_DEVICE_NAME_PREFIX_BYTES) {
            return prefix;
        }

        int startIndex = bytes.length - MAX_INPUT_DEVICE_NAME_PREFIX_BYTES;
        while (startIndex < bytes.length) {
            byte currentByte = bytes[startIndex];
            // Check if the byte is a continuation byte (0x80 <= byte <= 0xBF)
            // In Java, bytes are signed, so the range check is: (currentByte & 0xC0) == 0x80
            if ((currentByte & 0xC0) == 0x80) {
                // This is a continuation byte, so we must advance the start index
                startIndex++;
            } else {
                // This is a start byte (or an ASCII byte), which is a safe cut-off point.
                break;
            }
        }
        byte[] truncatedBytes = Arrays.copyOfRange(bytes, startIndex, bytes.length);
        return new String(truncatedBytes, StandardCharsets.UTF_8);
    }

    private boolean isActivityLaunchAllowed(@NonNull ComponentName componentName,
            @UserIdInt int userId) {
        synchronized (mAllowlistedPackages) {
            if (!mAllowlistedPackages.contains(componentName.getPackageName())) {
                return false;
            }
        }

        // TODO: b/451568055 - Support cross-user sessions.
        return userId == UserHandle.USER_SYSTEM || userId == mRequest.ownerUserId();
    }

    @Nullable
    private Intent getLaunchIntent(@NonNull String packageName, @Nullable String className) {
        if (className == null) {
            return mRequest.ownerPackageManager().getLaunchIntentForPackage(packageName);
        }
        final Intent intent = new Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setClassName(packageName, className);
        return getLaunchIntent(intent);
    }

    @Nullable
    private Intent getLaunchIntent(Intent intent) {
        final ResolveInfo resolveInfo = mRequest.ownerPackageManager()
                .resolveActivity(intent, ResolveInfoFlags.of(PackageManager.MATCH_ALL));
        if (resolveInfo == null) {
            return null;
        }
        return intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    private InputMethodManagerInternal.ComputerControlInputConnectionData getInputConnectionData(
            int displayId) {
        // getUserAssignedToDisplay returns the main userId, if we want to support cross
        // profile CC interactions and typing on CC display, we need to find the right user
        // profile here for the CC input connection
        return mInputMethodManagerInternal.getComputerControlInputConnectionData(
                mUserManagerInternal.getUserAssignedToDisplay(displayId), displayId);
    }

    private void moveAllTasks(int fromDisplayId, int toDisplayId, int callingPid, int callingUid) {
        mActivityTaskManagerInternal.moveAllTasks(
                fromDisplayId, toDisplayId, callingPid, callingUid);
    }

    private boolean shouldDisallowInteractions(String callSite) {
        // TODO: b/452428736 - Find a long term solution for blocking agent interactions.
        if (!isSessionActive()) {
            Slog.w(TAG, "Computer control interaction blocked since session is not active: "
                    + callSite);
            return true;
        }
        return false;
    }

    private static VirtualTouchEvent createTouchEvent(int x, int y,
            @VirtualTouchEvent.Action int action) {
        return new VirtualTouchEvent.Builder()
                .setX(x)
                .setY(y)
                .setAction(action)
                .setPointerId(4)
                .setToolType(
                        action == VirtualTouchEvent.ACTION_CANCEL
                                ? VirtualTouchEvent.TOOL_TYPE_PALM
                                : VirtualTouchEvent.TOOL_TYPE_FINGER)
                .setPressure(255)
                .setMajorAxisSize(1)
                .build();
    }

    private static VirtualKeyEvent createKeyEvent(int keyCode, @VirtualKeyEvent.Action int action) {
        return new VirtualKeyEvent.Builder()
                .setAction(action)
                .setKeyCode(keyCode)
                .build();
    }

    private void cancelDisplayEmptyScheduledAction() {
        final var action = mDisplayEmptyScheduledAction;
        if (action != null) {
            action.cancel(false);
        }
    }

    private void updateInsets() {
        synchronized (mInteractiveMirrors) {
            var insets = Insets.NONE;
            for (int i = 0; i < mInteractiveMirrors.size(); i++) {
                insets = Insets.max(insets, mInteractiveMirrors.get(i).getRequestedInsets());
            }
            final var finalInsets = insets;
            UiThread.getHandler().post(() -> handleInsetsUpdate(finalInsets));
        }
    }

    // Propagates the insets provided by the interactive mirrors to the virtual display.
    // Currently, MirrorView will only send its systemBars() and ime() insets, and we propagate it
    // to the virtual display as systemOverlays().
    @android.annotation.UiThread
    private void handleInsetsUpdate(@NonNull Insets insets) {
        if (Objects.equals(mAppliedInsets, insets)) {
            return;
        }

        Slog.d(TAG,
                "handleInsetsUpdate: Updating insets from old: " + mAppliedInsets + ", to new: "
                        + insets);
        mAppliedInsets = insets;

        final var wm = mDisplayUiContext.getSystemService(WindowManager.class);
        if (Insets.NONE.equals(mAppliedInsets)) {
            if (mInsetsProviderView != null) {
                wm.removeViewImmediate(mInsetsProviderView);
                mInsetsProviderView = null;
            }
            return;
        }

        mInsetsProviderLayoutParams.setInsetsParams(
                List.of(new WindowManager.InsetsParams(
                                WindowInsets.Type.systemOverlays())
                                .setInsetsSize(Insets.of(insets.left, 0, 0, 0)),
                        new WindowManager.InsetsParams(
                                WindowInsets.Type.systemOverlays())
                                .setInsetsSize(Insets.of(0, insets.top, 0, 0)),
                        new WindowManager.InsetsParams(
                                WindowInsets.Type.systemOverlays())
                                .setInsetsSize(Insets.of(0, 0, insets.right, 0)),
                        new WindowManager.InsetsParams(
                                WindowInsets.Type.systemOverlays())
                                .setInsetsSize(Insets.of(0, 0, 0, insets.bottom))
                ));
        if (mInsetsProviderView == null) {
            mInsetsProviderView = new View(mDisplayUiContext);
            wm.addView(mInsetsProviderView, mInsetsProviderLayoutParams);
        } else {
            wm.updateViewLayout(mInsetsProviderView, mInsetsProviderLayoutParams);
        }
        if (mA11yProxy != null) {
            mA11yProxy.resetStabilityState(UNSTABLE_REASON_INSETS_CHANGE);
        }
    }

    private static WindowManager.LayoutParams createInsetsProviderLayoutParams() {
        final var lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_STATUS_BAR,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS,
                PixelFormat.TRANSPARENT);
        lp.setTitle("InsetsProviderView");
        lp.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        return lp;
    }

    private class ComputerControlActivityListener implements VirtualDeviceManager.ActivityListener {
        @Override
        public void onTopActivityChanged(int displayId, @NonNull ComponentName topActivity) {}

        @Override
        public void onTopActivityChanged(int displayId, @NonNull ComponentName topActivity,
                @UserIdInt int userId) {
            Slog.v(TAG, "Top activity changed to " + topActivity + " for user " + userId);
            cancelDisplayEmptyScheduledAction();

            final boolean isTopActivityLaunchAllowed = isActivityLaunchAllowed(topActivity, userId);

            synchronized (mScreenshotAllowedTaskIds) {
                mIsCurrentTopActivityAllowed = isTopActivityLaunchAllowed;
                updateSurfaceLocked();
            }

            // If we have a new top activity which is allowed, then attempt a transition to the
            // active state.
            if (isTopActivityLaunchAllowed) {
                mLifecycle.updateLifecycleState((config) -> {
                    config.mBlockingActivityPackage = null;
                });
            }
        }

        @Override
        public void onDisplayEmpty(int displayId) {
            Slog.v(TAG, "Display empty");
            mLifecycle.updateLifecycleState((config) -> {
                config.mBlockingActivityPackage = null;
                config.mSecureWindowPackage = null;
            });
            cancelDisplayEmptyScheduledAction();
            // Close the session if the display remains empty after the timeout.
            mDisplayEmptyScheduledAction = mScheduler.schedule(
                    () -> close(CLOSE_REASON_SESSION_EMPTY),
                    CLOSE_ON_DISPLAY_EMPTY_TIMEOUT_MS,
                    TimeUnit.MILLISECONDS);
            synchronized (mScreenshotAllowedTaskIds) {
                mIsCurrentTopActivityAllowed = null;
                mCurrentTopTaskId = -1;
                mScreenshotAllowedTaskIds.clear();
                updateSurfaceLocked();
            }
        }

        @Override
        @SuppressLint("AndroidFrameworkRequiresPermission")
        public void onActivityLaunchBlocked(int displayId, @NonNull ComponentName componentName,
                @NonNull UserHandle user, IntentSender intentSender) {
            Slog.w(TAG, "Unexpectedly blocked activity launch for " + componentName
                    + " on session " + getName());
        }

        @Override
        public void onSecureWindowShown(int displayId, @NonNull ComponentName componentName,
                @NonNull UserHandle user) {
            Slog.v(TAG, "Secure window shown for " + componentName);
            mLifecycle.updateLifecycleState((config) -> config.mSecureWindowPackage =
                    Objects.requireNonNull(componentName.getPackageName()));
        }

        @Override
        public void onSecureWindowHidden(int displayId) {
            Slog.v(TAG, "Secure window hidden");
            mLifecycle.updateLifecycleState((config) -> config.mSecureWindowPackage = null);
        }

        @Override
        public void onActivityLaunchRequested(int displayId, @NonNull ComponentName componentName,
                @NonNull UserHandle user) {
            Slog.v(TAG, "Activity launch requested for " + componentName + " for user "
                    + user);
            // If we have an activity launch request which is not allowed, then transition to
            // blocked state.
            if (!isActivityLaunchAllowed(componentName, user.getIdentifier())) {
                mLifecycle.updateLifecycleState(
                        (config) -> config.mBlockingActivityPackage =
                                Objects.requireNonNull(componentName.getPackageName()));
                return;
            }
            if (mAppInteractionService != null) {
                long now = System.currentTimeMillis();
                mFgThreadExecutor.execute(
                        () -> {
                            mAppInteractionService.noteAppInteraction(
                                    mRequest.ownerPackageName(),
                                    componentName.getPackageName(),
                                    mRequest.params().getAppInteractionAttribution(),
                                    now,
                                    user.getIdentifier());
                        });
            }
        }

        @Override
        public void onAuthenticationPrompt(int displayId, String packageName) {
            mLifecycle.updateLifecycleState(
                    (config) -> {
                        config.mAuthenticationPromptPackage = packageName;
                    });
        }
    }

    /**
     * Executes the given {@link AsyncInteraction} while ensuring that at most one
     * asynchronous input interaction is active at any given time.
     *
     * <p>If a previous interaction is still ongoing when this method is called,
     * it will be cancelled before the new interaction is started.
     *
     * @param clientReceiver The receiver provided by the client to get the result of the
     *                       interaction.
     * @param interactionBuilder A function that creates the new input interaction to schedule
     *                           and run. It receives a wrapper receiver that handles cleaning up
     *                           internal state before delivering the result to the client's
     *                           receiver. This wrapper MUST be used by the interaction instead
     *                           of the client's receiver.
     * @return An {@link ICancellationSignal} that can be used by the client to cancel the
     * new interaction.
     */
    private ICancellationSignal performAsyncInteraction(
            IInteractionResultReceiver clientReceiver,
            BiConsumer<ComputerControlInteractionPolicy, ComputerControlInteractionPolicy.Callback>
                    policyCheck,
            Function<AsyncInteractionResultSender, AsyncInteraction> interactionBuilder,
            @Nullable ComputerControlAccessibilityProxy.UnstablePeriod unstablePeriod) {
        final var displayOnCanceller = new CancellationSignal();
        final var currentInteractionRef = new AtomicReference<AsyncInteraction>();
        final var unstablePeriodRef = new AtomicReference<>(unstablePeriod);
        final var isCompleted = new AtomicBoolean(false);

        final AsyncInteractionResultSender sender = (result) -> {
            if (!isCompleted.compareAndSet(false, true)) {
                return;
            }
            final var openUnstablePeriod = unstablePeriodRef.getAndSet(null);
            if (openUnstablePeriod != null) {
                openUnstablePeriod.close();
            }

            final AsyncInteraction interaction = currentInteractionRef.getAndSet(null);
            if (interaction != null) {
                // Clean up the ongoing interaction, since it is now complete.
                synchronized (mInputInteractionLock) {
                    if (mInputInteraction == interaction) {
                        mInputInteraction = null;
                    }
                }
            }

            deliverResult(clientReceiver, result);
        };

        // Stage 1: Check local session policy.
        policyCheck.accept(mSessionPolicy, (policyResult) -> {
            if (policyResult != IInteractionResultReceiver.Result.SUCCESS) {
                Slog.w(TAG,
                        "Interaction disallowed by ComputerControlInteractionPolicy with result: "
                                + resultToString(policyResult));
                sender.send(policyResult);
                return;
            }

            // Stage 2: Ensure display is on.
            mPowerSync.ensureDisplayOn(displayOnCanceller, (displayOnSuccess) -> {
                if (!displayOnSuccess) {
                    Slog.w(TAG, "Failed to ensure display is on for input interaction");
                    sender.send(IInteractionResultReceiver.Result.FAILED);
                    return;
                }

                // Stage 3: Commit the interaction.
                try {
                    AsyncInteraction interaction =
                            Objects.requireNonNull(interactionBuilder.apply(sender));
                    currentInteractionRef.set(interaction);

                    synchronized (mInputInteractionLock) {
                        var ongoingInteraction = mInputInteraction;
                        mInputInteraction = interaction;
                        if (ongoingInteraction != null) {
                            Slog.d(TAG, "Canceling input interaction: performAsyncInteraction");
                            ongoingInteraction.cancel(/* isRemoteCancelRequest= */false);
                        }
                        interaction.run();
                    }
                } catch (RuntimeException e) {
                    Slog.e(TAG, "Failed to execute async interaction", e);
                    sender.send(IInteractionResultReceiver.Result.FAILED);
                }
            });
        });

        return new ICancellationSignal.Stub() {
            @Override
            @RequiresNoPermission
            public void cancel() {
                displayOnCanceller.cancel();
                final var interaction = currentInteractionRef.get();
                if (interaction != null) {
                    Slog.d(TAG, "Canceling input interaction: remote cancel request");
                    interaction.cancel(/* isRemoteCancelRequest= */true);
                } else {
                    sender.send(IInteractionResultReceiver.Result.CANCELLED);
                }
            }
        };
    }

    /**
     * Interface for sending the result of an asynchronous interaction.
     *
     * <p>Implementations should NOT invoke {@link #send(int)} while holding any object locks,
     * to avoid deadlocks due to lock inversion with internal locks such as
     * {@code mInputInteractionLock}.
     */
    private interface AsyncInteractionResultSender {
        /**
         * Sends the result of the interaction to the client.
         *
         * @param result The result of the interaction, one of the values defined in
         *               {@link IInteractionResultReceiver.Result}.
         */
        void send(@IInteractionResultReceiver.Result int result);
    }

    /**
     * Interface for managing the lifecycle of asynchronous operations running on the session.
     *
     * <p>This class encapsulates the logic for starting ({@link #run()}) and
     * aborting ({@link #cancel(boolean)}) an operation. Cancel is guaranteed to only
     * be called after run() has been called. Cancelling MUST be an idempotent operation.
     *
     * <p>Implementations MUST use {@link AsyncInteractionResultSender} to send the result of the
     * interaction exactly once throughout the lifecycle of the interaction.
     *
     * <p>Methods on this interface (or calls to {@link AsyncInteractionResultSender#send(int)})
     * MUST NOT be called while holding any internal locks to prevent lock inversion
     * deadlocks.
     */
    private interface AsyncInteraction {

        void run();

        default void cancel(boolean isRemoteCancelRequest) {}
    }

    private static void deliverResult(@Nullable IInteractionResultReceiver receiver,
            @IInteractionResultReceiver.Result int result) {
        if (receiver == null) {
            return;
        }
        try {
            receiver.onInteractionResult(result);
        } catch (RemoteException e) {
            Slog.e(TAG, "Failed to deliver interaction result", e);
        }
    }

    static final class NotificationInfo {
        private final int mNotificationId;
        @Nullable
        private final String mNotificationTag;

        NotificationInfo(int notificationId, @Nullable String notificationTag) {
            this.mNotificationId = notificationId;
            this.mNotificationTag = notificationTag;
        }

        @Override
        public boolean equals(Object o) {
            if (o == null || getClass() != o.getClass()) {
                return false;
            }
            NotificationInfo that = (NotificationInfo) o;
            return mNotificationId == that.mNotificationId
                    && Objects.equals(mNotificationTag, that.mNotificationTag);
        }

        @Override
        public int hashCode() {
            return Objects.hash(mNotificationId, mNotificationTag);
        }
    }

    private final class ConsentResultReceiver extends ResultReceiver {

        private final List<String> mPackageNames;
        private final ITargetPackagesAdditionCallback mCallback;

        ConsentResultReceiver(@NonNull List<String> packageNames,
                @NonNull ITargetPackagesAdditionCallback callback) {
            super(null);
            mPackageNames = packageNames;
            mCallback = callback;
        }

        @Override
        protected void onReceiveResult(int resultCode, Bundle data) {
            if (resultCode == Activity.RESULT_OK) {
                addTargetPackages(mPackageNames, mCallback);
            } else {
                try {
                    mCallback.onTargetPackagesAdditionFailure(
                            ComputerControlSession.ERROR_PERMISSION_DENIED);
                } catch (RemoteException e) {
                    Slog.e(TAG, "Failed to notify target packages change failure", e);
                }
            }
        }

        /**
         * Convert this instance of a "locally-defined" ResultReceiver to an instance of
         * {@link ResultReceiver} itself, which the receiving process will be able to
         * unmarshall.
         */
        private ResultReceiver prepareForIpc() {
            final Parcel parcel = Parcel.obtain();
            writeToParcel(parcel, 0);
            parcel.setDataPosition(0);

            final ResultReceiver ipcFriendly = ResultReceiver.CREATOR.createFromParcel(parcel);
            parcel.recycle();

            return ipcFriendly;
        }
    }

    interface BinderDelegate {
        void withCleanCallingIdentity(FunctionalUtils.ThrowingRunnable action);
        <T> T withCleanCallingIdentity(FunctionalUtils.ThrowingSupplier<T> action);
    }

    static final BinderDelegate DEFAULT_BINDER_DELEGATE = new BinderDelegate() {
        @Override
        public void withCleanCallingIdentity(FunctionalUtils.ThrowingRunnable action) {
            Binder.withCleanCallingIdentity(action);
        }

        @Override
        public <T> T withCleanCallingIdentity(FunctionalUtils.ThrowingSupplier<T> action) {
            return Binder.withCleanCallingIdentity(action);
        }
    };

    @GuardedBy("mScreenshotAllowedTaskIds")
    private void updateSurfaceLocked() {
        if (mClientSurface == null) {
            return;
        }
        mScreenshotAllowedResult = recomputeScreenshotAllowedLocked();

        final boolean isScreenshotAllowed =
                mScreenshotAllowedResult == IInteractionResultReceiver.Result.SUCCESS;
        mScheduler.execute(() -> applySurfaceUpdate(isScreenshotAllowed));
    }

    // MUST be called on mScheduler thread to ensure thread safety and serialization.
    private void applySurfaceUpdate(boolean isScreenshotAllowed) {
        if (mLifecycle.getCurrentState() instanceof LifecycleState.Closed) {
            return;
        }
        if (mClientSurface == null) {
            return;
        }
        Surface targetSurface = isScreenshotAllowed ? mClientSurface : mHolderSurface;
        if (mCurrentSurface != targetSurface) {
            Slog.i(TAG, "applySurfaceUpdate: changing surface from " + mCurrentSurface
                    + " to " + targetSurface);
            mCurrentSurface = targetSurface;
            mVirtualDisplay.setSurface(mSurfaceCloner.apply(targetSurface));
        }
    }

    @Nullable
    private static Surface cloneSurface(@Nullable Surface surface) {
        if (surface == null) {
            return null;
        }
        Parcel parcel = Parcel.obtain();
        try {
            surface.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);
            return Surface.CREATOR.createFromParcel(parcel);
        } finally {
            parcel.recycle();
        }
    }

    @IInteractionResultReceiver.Result
    @GuardedBy("mScreenshotAllowedTaskIds")
    private int recomputeScreenshotAllowedLocked() {
        switch (mLifecycle.getCurrentState()) {
            case null -> {
                return IInteractionResultReceiver.Result.FAILED;
            }
            case LifecycleState.Closed ignored -> {
                return IInteractionResultReceiver.Result.FAILED;
            }
            case LifecycleState.Blocked blocked -> {
                if (blocked.reason == ComputerControlSession.BLOCK_REASON_SECURE_CONTENT) {
                    Slog.d(TAG, "recomputeScreenshotAllowedLocked: "
                            + "secure content is visible");
                    return IInteractionResultReceiver.Result.NOT_PERMITTED;
                }
                if (mHasBecomeTopFocusedSinceLastActive.get()) {
                    Slog.d(TAG, "recomputeScreenshotAllowedLocked: "
                            + "user has interacted with the blocked session");
                    return IInteractionResultReceiver.Result.NOT_PERMITTED;
                }
            }
            case LifecycleState.Active ignored -> { }
        }

        if (mIsCurrentTopActivityAllowed == null) {
            Slog.d(TAG, "recomputeScreenshotAllowedLocked: no top activity");
            return IInteractionResultReceiver.Result.FAILED;
        }

        if (!mIsCurrentTopActivityAllowed) {
            if (mCurrentTopTaskId == -1) {
                Slog.d(TAG, "recomputeScreenshotAllowedLocked: " + "no top task ID for task check");
                return IInteractionResultReceiver.Result.FAILED;
            }
            if (!isTaskScreenshotAllowedLocked(mCurrentTopTaskId)) {
                Slog.d(TAG,
                        "recomputeScreenshotAllowedLocked: "
                                + "current top task's screenshot is not allowed");
                return IInteractionResultReceiver.Result.NOT_PERMITTED;
            }
        }

        Slog.d(TAG, "recomputeScreenshotAllowedLocked: screenshot allowed");
        return IInteractionResultReceiver.Result.SUCCESS;
    }

    @IInteractionResultReceiver.Result
    private int getScreenshotAllowedResult() {
        synchronized (mScreenshotAllowedTaskIds) {
            return mScreenshotAllowedResult;
        }
    }

    @NonNull
    static String resultToString(@IInteractionResultReceiver.Result int result) {
        return switch (result) {
            case IInteractionResultReceiver.Result.SUCCESS -> "SUCCESS";
            case IInteractionResultReceiver.Result.CANCELLED -> "CANCELLED";
            case IInteractionResultReceiver.Result.FAILED -> "FAILED";
            case IInteractionResultReceiver.Result.NOT_PERMITTED -> "NOT_PERMITTED";
            default -> "UNKNOWN_RESULT: " + result;
        };
    }
}

