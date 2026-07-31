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

package android.companion.virtual.computercontrol;

import android.annotation.CallbackExecutor;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.IntRange;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.Activity;
import android.app.Notification;
import android.app.PendingIntent;
import android.companion.virtual.computercontrol.ComputerControlSessionParams.NotificationParams;
import android.companion.virtual.computercontrol.IComputerControlSession.IInteractionResultReceiver;
import android.companion.virtualdevice.flags.Flags;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentSender;
import android.graphics.PixelFormat;
import android.media.Image;
import android.media.ImageReader;
import android.os.Binder;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.ICancellationSignal;
import android.os.OutcomeReceiver;
import android.os.RemoteException;
import android.os.Trace;
import android.util.Log;
import android.util.Size;
import android.view.SurfaceControl;
import android.view.accessibility.AccessibilityDisplayProxy;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityWindowInfo;
import android.view.inputmethod.InputConnection;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.os.IResultReceiver;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * A session for automated control of applications.
 *
 * <p>A session is associated with a single trusted virtual display, capable of hosting activities,
 * along with the input devices that allow input injection.</p>
 */
@Hide
public final class ComputerControlSession implements AutoCloseable {

    private static final String TAG = ComputerControlSession.class.getSimpleName();
    private static final int TRACE_COOKIE_REQUEST_SCREENSHOT = 0;

    /** Overall timeout for a screenshot request to complete. */
    private static final int SCREENSHOT_TIMEOUT_MS = 5000;

    @Hide
    public static final String ACTION_REQUEST_ACCESS =
            "android.companion.virtual.computercontrol.action.REQUEST_ACCESS";

    @Hide
    public static final String EXTRA_AUTOMATING_PACKAGE_NAME =
            "android.companion.virtual.computercontrol.extra.AUTOMATING_PACKAGE_NAME";

    @Hide
    public static final String EXTRA_IS_BLOCKED =
            "android.companion.virtual.computercontrol.extra.IS_BLOCKED";

    @Hide
    public static final String EXTRA_PREVIEW_INTENT =
            "android.companion.virtual.computercontrol.extra.PREVIEW_INTENT";

    @Hide
    public static final int RESULT_STOP_AUTOMATION = Activity.RESULT_FIRST_USER;

    /**
     * Unknown session creation error.
     */
    public static final int ERROR_UNKNOWN = 0;

    /**
     * Error code indicating that a new session cannot be created because the maximum number of
     * allowed concurrent sessions has been reached.
     *
     * <p>This is a transient error and the session creation request can be retried later.</p>
     */
    public static final int ERROR_SESSION_LIMIT_REACHED = 1;

    /**
     * Error code indicating that a new session cannot be created because the device is currently
     * locked.
     *
     * <p>This is a transient error and the session creation request can be retried later.</p>
     *
     * @see android.app.KeyguardManager#isDeviceLocked()
     */
    public static final int ERROR_DEVICE_LOCKED = 2;

    /**
     * Error code indicating that the caller does not have permission to perform the operation.
     *
     * <p>This can occur if the user did not approve the creation of a new session. Starting from
     * version 5, this is also possible if the user did not approve the addition of new packages,
     * or if the caller does not have a visible non-toast window on any display or does not have a
     * valid notification channel.</p>
     */
    public static final int ERROR_PERMISSION_DENIED = 3;

    @Hide
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(prefix = "ERROR_", value = {
            // Keep in sync with computercontrol_extension_atoms.proto
            ERROR_UNKNOWN,
            ERROR_SESSION_LIMIT_REACHED,
            ERROR_DEVICE_LOCKED,
            ERROR_PERMISSION_DENIED})
    @Target({ElementType.TYPE_PARAMETER, ElementType.TYPE_USE})
    public @interface SessionCreationError {
    }

    /**
     * Returns a string representation of the given session creation error.
     */
    @Hide
    @NonNull
    public static String sessionCreationErrorToString(@SessionCreationError int error) {
        return switch (error) {
            case ERROR_UNKNOWN -> "UNKNOWN";
            case ERROR_SESSION_LIMIT_REACHED -> "SESSION_LIMIT_REACHED";
            case ERROR_DEVICE_LOCKED -> "DEVICE_LOCKED";
            case ERROR_PERMISSION_DENIED -> "PERMISSION_DENIED";
            default -> "UNKNOWN_ERROR: " + error;
        };
    }

    /**
     * Unknown session close reason.
     */
    public static final int CLOSE_REASON_UNKNOWN = 0;

    /**
     * Close reason indicating the session was closed by the caller.
     *
     * @see ComputerControlSession#close()
     */
    public static final int CLOSE_REASON_CALLER_INITIATED = 1;

    /**
     * Close reason indicating the session was closed by the user during an auth flow or to take
     * control of the app under automation, etc.
     */
    public static final int CLOSE_REASON_USER_INITIATED = 2;

    /**
     * Close reason indicating the session timed out.
     */
    public static final int CLOSE_REASON_SESSION_TIMED_OUT = 3;

    /**
     * Close reason indicating that the session became empty.
     */
    public static final int CLOSE_REASON_SESSION_EMPTY = 4;

    @Hide
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(prefix = "CLOSE_REASON_", value = {
            // Keep in sync with computercontrol_extension_atoms.proto
            CLOSE_REASON_UNKNOWN,
            CLOSE_REASON_CALLER_INITIATED,
            CLOSE_REASON_USER_INITIATED,
            CLOSE_REASON_SESSION_TIMED_OUT,
            CLOSE_REASON_SESSION_EMPTY,
    })
    @Target({ElementType.TYPE_PARAMETER, ElementType.TYPE_USE})
    public @interface SessionCloseReason {
    }

    /**
     * Returns a string representation of the given session close reason.
     */
    @Hide
    @NonNull
    public static String sessionCloseReasonToString(@SessionCloseReason int reason) {
        return switch (reason) {
            case CLOSE_REASON_UNKNOWN -> "UNKNOWN";
            case CLOSE_REASON_CALLER_INITIATED -> "CALLER_INITIATED";
            case CLOSE_REASON_USER_INITIATED -> "USER_INITIATED";
            case CLOSE_REASON_SESSION_TIMED_OUT -> "SESSION_TIMED_OUT";
            case CLOSE_REASON_SESSION_EMPTY -> "SESSION_EMPTY";
            default -> "UNKNOWN_CLOSE_REASON: " + reason;
        };
    }

    /**
     * Unknown session block reason.
     */
    public static final int BLOCK_REASON_UNKNOWN = 0;

    /**
     * Reason indicating that the session was blocked due to secure content being present.
     */
    public static final int BLOCK_REASON_SECURE_CONTENT = 1;

    /**
     * Reason indicating that the session was blocked due to a disallowed activity being launched
     * in the session.
     */
    public static final int BLOCK_REASON_DISALLOWED_ACTIVITY_LAUNCH = 2;

    /**
     * Reason indicating that the session was blocked due to a {@link #notifyBlocked()} request from
     * the caller.
     */
    public static final int BLOCK_REASON_CALLER_INITIATED = 3;

    /**
     * Reason indicating that the session was blocked due to the automation requiring biometric
     * authentication.
     */
    public static final int BLOCK_REASON_AUTHENTICATION_PROMPT_REQUESTED = 4;

    /**
     * Reason indicating that the session was suspended due to a {@link #notifySuspend()} request
     * from the caller.
     *
     * <p>This is a special blocked state indicating that the caller has suspended the session.
     * While suspended, the system may change to UI so that it no longer appears as though the
     * caller is actively automating the target applications. It is intended to be used when the
     * automation task for this session is complete and the caller is waiting for additional
     * commands from the user.
     *
     * @see #notifySuspend()
     */
    public static final int BLOCK_REASON_SUSPENDED = 5;

    @Hide
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(prefix = "BLOCK_REASON_", value = {
            // Keep in sync with computercontrol_extension_atoms.proto
            BLOCK_REASON_UNKNOWN,
            BLOCK_REASON_SECURE_CONTENT,
            BLOCK_REASON_DISALLOWED_ACTIVITY_LAUNCH,
            BLOCK_REASON_CALLER_INITIATED,
            BLOCK_REASON_AUTHENTICATION_PROMPT_REQUESTED,
            BLOCK_REASON_SUSPENDED,
    })
    @Target({ElementType.TYPE_PARAMETER, ElementType.TYPE_USE})
    public @interface SessionBlockReason {
    }

    /**
     * Returns a string representation of the given session block reason.
     */
    @Hide
    @NonNull
    public static String sessionBlockReasonToString(@SessionBlockReason int reason) {
        return switch (reason) {
            case BLOCK_REASON_UNKNOWN -> "UNKNOWN";
            case BLOCK_REASON_SECURE_CONTENT -> "SECURE_CONTENT";
            case BLOCK_REASON_DISALLOWED_ACTIVITY_LAUNCH -> "DISALLOWED_ACTIVITY_LAUNCH";
            case BLOCK_REASON_CALLER_INITIATED -> "CALLER_INITIATED";
            case BLOCK_REASON_AUTHENTICATION_PROMPT_REQUESTED -> "AUTHENTICATION_PROMPT_REQUESTED";
            case BLOCK_REASON_SUSPENDED -> "SUSPENDED";
            default -> "UNKNOWN_BLOCK_REASON: " + reason;
        };
    }

    /**
     * Computer control action that performs back navigation.
     */
    public static final int ACTION_GO_BACK = 1;

    @Hide
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(prefix = "ACTION_", value = {
            // Keep in sync with computercontrol_extension_atoms.proto
            ACTION_GO_BACK,
    })
    @Target({ElementType.TYPE_PARAMETER, ElementType.TYPE_USE})
    public @interface Action {
    }

    /**
     * Returns a string representation of the given computer control action.
     */
    @Hide
    @NonNull
    public static String actionToString(@Action int action) {
        return switch (action) {
            case ACTION_GO_BACK -> "GO_BACK";
            default -> "UNKNOWN_ACTION: " + action;
        };
    }

    /**
     * Unknown unstable reason.
     */
    public static final int UNSTABLE_REASON_UNKNOWN = 0;

    /**
     * Reason indicating that the session became unstable due to an interaction performed by the
     * caller, such as {@link #tap}.
     */
    public static final int UNSTABLE_REASON_CALLER_INTERACTION = 1;

    /**
     * Reason indicating that there was a change in the session's insets.
     *
     * <p>Insets changes may cause the app's content to be resized and its layout to change in
     * either subtle or significant ways, depending on both the inset changes and also on how
     * the app handles insets.
     *
     * <p>The session may encounter insets changes when the session is being displayed through
     * the {@link com.android.extensions.computercontrol.view.MirrorView}. The MirrorView will
     * adjust the session's insets to optimize the app's layout for the viewing by the user.
     */
    public static final int UNSTABLE_REASON_INSETS_CHANGE = 2;

    @Hide
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(prefix = "UNSTABLE_REASON_", value = {
            UNSTABLE_REASON_UNKNOWN,
            UNSTABLE_REASON_CALLER_INTERACTION,
            UNSTABLE_REASON_INSETS_CHANGE,
    })
    @Target({ElementType.TYPE_PARAMETER, ElementType.TYPE_USE})
    public @interface UnstableReason {
    }

    /**
     * Returns a string representation of the given unstable reason.
     */
    @Hide
    @NonNull
    public static String unstableReasonToString(@UnstableReason int reason) {
        return switch (reason) {
            case UNSTABLE_REASON_UNKNOWN -> "UNKNOWN";
            case UNSTABLE_REASON_CALLER_INTERACTION -> "CALLER_INTERACTION";
            case UNSTABLE_REASON_INSETS_CHANGE -> "INSETS_CHANGE";
            default -> "UNKNOWN_UNSTABLE_REASON: " + reason;
        };
    }

    private final String mTraceTrack = "ComputerControlSession#" + System.identityHashCode(this);

    /** Auxiliary thread for any client-side work related to the computer control session. */
    private final HandlerThread mHandlerThread;
    private final Handler mHandler;
    @NonNull
    private final IComputerControlSession mSession;
    @NonNull
    private final Size mDisplaySize;

    private final Object mImageReaderLock = new Object();
    @GuardedBy("mImageReaderLock")
    @Nullable
    private ImageReader mImageReader;
    @GuardedBy("mImageReaderLock")
    @Nullable
    private ScreenshotCallbackRecord mOneShotPendingScreenshotCallback;
    @GuardedBy("mImageReaderLock")
    @Nullable
    private Runnable mScreenshotTimeoutRunnable;

    @GuardedBy("mLifecycle")
    private final LifecycleStateTracker mLifecycle = new LifecycleStateTracker();
    @GuardedBy("mLifecycle")
    private LifecycleCallback mRegisteredLifecycleCallback = null;

    // TODO(b/419460558): Added to temporarily link {@link LifecycleCallback#onClosed(int)} with the
    //  existing {@link Callback#onSessionClosed()}. Remove once its migrated.
    @NonNull
    private final Runnable mOnClosedRunnable;

    private final InjectedA11yManager mA11yManager;
    private final ComputerControlAccessibilityProxy mAccessibilityProxy;

    private final Object mStabilityListenerLock = new Object();
    @GuardedBy("mStabilityListenerLock")
    private StabilityListener mStabilityListener = null;
    @GuardedBy("mStabilityListenerLock")
    private IStabilityListener mRemoteStabilityListener = null;
    private final AtomicBoolean mIsFirstFrameReceived = new AtomicBoolean(false);

    private final IComputerControlLifecycleCallback mRemoteLifecycleCallback =
            new IComputerControlLifecycleCallback.Stub() {
                @Override
                public void onActive() {
                    synchronized (mLifecycle) {
                        mLifecycle.onActive();
                        if (mAccessibilityProxy != null) {
                            mA11yManager.registerDisplayProxy(mAccessibilityProxy);
                        }
                    }
                }

                @Override
                public void onBlocked(@SessionBlockReason int reason,
                        @Nullable String blockingPackage) {
                    synchronized (mLifecycle) {
                        mLifecycle.onBlocked(reason, blockingPackage);
                        if (mAccessibilityProxy != null) {
                            mA11yManager.unregisterDisplayProxy(mAccessibilityProxy);
                        }
                    }
                }

                @Override
                public void onClosed(@SessionCloseReason int closeReason) {
                    // We don't unregister the accessibility proxy here because we rely on the
                    // display removal to automatically unregister it.
                    releaseResources();
                    synchronized (mLifecycle) {
                        mLifecycle.onClosed(closeReason);
                    }
                    mOnClosedRunnable.run();
                    mHandlerThread.quitSafely();
                }
            };

    @Hide
    public ComputerControlSession(int displayId, int width, int height,
            @NonNull IComputerControlSession session,
            @NonNull InjectedA11yManager a11yManager,
            @NonNull Runnable onClosedRunnable) {
        mHandlerThread = new HandlerThread("ComputerControl-ComputerControlSession");
        mHandlerThread.start();
        mHandler = new Handler(mHandlerThread.getLooper());
        mSession = Objects.requireNonNull(session);
        mOnClosedRunnable = onClosedRunnable;
        mA11yManager = a11yManager;

        mDisplaySize = new Size(width, height);

        mAccessibilityProxy = Flags.computerControlSystemOwnedA11yProxy()
                ? null
                : new ComputerControlAccessibilityProxy(displayId, mHandler);

        // ImageReader requires maxImages to be at least 2 for acquireLatestImage() to work.
        mImageReader = ImageReader.newInstance(width, height,
                PixelFormat.RGBA_8888, /* maxImages= */ 2);
        mImageReader.setOnImageAvailableListener(reader -> onImageAvailable(), mHandler);
        try {
            mSession.initialize(mRemoteLifecycleCallback, mImageReader.getSurface());
        } catch (RemoteException e) {
            e.rethrowFromSystemServer();
        }
    }

    /**
     * Launches an application's launcher activity in the computer control session.
     *
     * @throws IllegalArgumentException if the package does not have a launcher activity.
     * @see ComputerControlSessionParams#getTargetPackageNames()
     * @deprecated Use {@link #startActivity(Intent, Bundle)} instead.
     */
    @Deprecated
    public void launchApplication(@NonNull String packageName) {
        launchApplication(packageName, /* className= */ null);
        if (mAccessibilityProxy != null) {
            mAccessibilityProxy.resetStabilityState(UNSTABLE_REASON_CALLER_INTERACTION);
        }
    }

    /**
     * Launches an application's launcher activity in the computer control session.
     *
     * @throws IllegalArgumentException if the component is not a launcher activity.
     * @see ComputerControlSessionParams#getTargetPackageNames()
     * @deprecated Use {@link #startActivity(Intent, Bundle)} instead.
     */
    @Deprecated
    public void launchApplication(@NonNull ComponentName component) {
        launchApplication(component.getPackageName(), component.getClassName());
        if (mAccessibilityProxy != null) {
            mAccessibilityProxy.resetStabilityState(UNSTABLE_REASON_CALLER_INTERACTION);
        }
    }

    /**
     * Starts an activity using the provided intent in the computer control
     * session.
     *
     * @param intent             the intent to launch. Must have a package or component set.
     * @param options            additional options for launching the activity, typically
     *                           constructed using {@link android.app.ActivityOptions} (e.g., via
     *                           {@link android.app.ActivityOptions#toBundle()}). Note that the
     *                           launch display will be overridden by the session.
     * @param cancellationSignal a {@link CancellationSignal} to cancel the ongoing interaction.
     * @param executor           the {@link Executor} to run the receiver on.
     * @param receiver           the {@link OutcomeReceiver} to receive the result of the
     *                           interaction.
     * @throws IllegalArgumentException if the intent does not have a package or component set.
     */
    public void startActivity(@NonNull Intent intent, @Nullable Bundle options,
            @Nullable CancellationSignal cancellationSignal,
            @Nullable @CallbackExecutor Executor executor,
            @Nullable OutcomeReceiver<Void, InteractionException> receiver) {
        ICancellationSignal syncSignal;
        try {
            syncSignal = mSession.startActivity(intent, options,
                    createInteractionResultReceiver(executor, receiver));
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
        if (cancellationSignal != null) {
            cancellationSignal.setRemote(syncSignal);
        }
    }

    /**
     * Starts a shortcut in the computer control session.
     *
     * @param packageName        the package name of the shortcut publisher.
     * @param shortcutId         the ID of the shortcut to launch.
     * @param options            additional options for launching the activity, typically
     *                           constructed using {@link android.app.ActivityOptions} (e.g., via
     *                           {@link android.app.ActivityOptions#toBundle()}). Note that the
     *                           launch display will be overridden by the session.
     * @param cancellationSignal a {@link CancellationSignal} to cancel the ongoing interaction.
     * @param executor           the {@link Executor} to run the receiver on.
     * @param receiver           the {@link OutcomeReceiver} to receive the result of the
     *                           interaction.
     */
    public void startShortcut(@NonNull String packageName, @NonNull String shortcutId,
            @Nullable Bundle options,
            @Nullable CancellationSignal cancellationSignal,
            @Nullable @CallbackExecutor Executor executor,
            @Nullable OutcomeReceiver<Void, InteractionException> receiver) {
        ICancellationSignal syncSignal;
        try {
            syncSignal = mSession.startShortcut(packageName, shortcutId, options,
                    createInteractionResultReceiver(executor, receiver));
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
        if (cancellationSignal != null) {
            cancellationSignal.setRemote(syncSignal);
        }
    }

    /**
     * Hand over full control of the automation session to the user.
     *
     * <p>All of the applications currently automated in the session are moved from the session's
     * display to the user's default display. No further automation is possible on these tasks,
     * although the session remains active and new applications may be launched via
     * {@link #startActivity(Intent, Bundle, CancellationSignal, Executor, OutcomeReceiver)}</p>
     *
     * @param cancellationSignal a {@link CancellationSignal} to cancel the ongoing interaction.
     * @param executor           the {@link Executor} to run the receiver on.
     * @param receiver           the {@link OutcomeReceiver} to receive the result of the
     *                           interaction.
     */
    public void handOverApplications(
            @Nullable CancellationSignal cancellationSignal,
            @Nullable @CallbackExecutor Executor executor,
            @Nullable OutcomeReceiver<Void, InteractionException> receiver) {
        ICancellationSignal syncSignal;
        try {
            syncSignal = mSession.handOverApplications(
                    createInteractionResultReceiver(executor, receiver));
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
        if (cancellationSignal != null) {
            cancellationSignal.setRemote(syncSignal);
        }
    }

    /**
     * Screenshot the current display content synchronously.
     *
     * <p>The behavior is similar to {@link ImageReader#acquireLatestImage}, meaning that any
     * previously acquired images should be released before attempting to acquire new ones.</p>
     *
     * NOTE: This is a blocking call! If a screenshot is not immediately available, this method
     * will block until the next frame is produced, or until the method times out. A successful
     * screenshot acquisition could take in the order of 10s of milliseconds if one is not
     * immediately available.
     *
     * @return A screenshot of the current display content, or {@code null} if no screenshot is
     *   currently available.
     * @deprecated Use {@link #requestScreenshot(Executor, OutcomeReceiver, CancellationSignal)}
     *   instead.
     */
    @Nullable
    public Image getScreenshot() {
        return requestScreenshotSync();
    }

    /**
     * Exception used to indicate how an interaction request failed.
     */
    public static class InteractionException extends Exception {

        /** An unknown error occurred when processing this interaction request. */
        public static final int ERROR_UNKNOWN = 0;

        /** The interaction was canceled, as requested by the caller. */
        public static final int ERROR_CANCELED = 1;

        /** The interaction failed. */
        public static final int ERROR_FAILED = 2;

        /** The interaction was not permitted. */
        public static final int ERROR_NOT_PERMITTED = 3;

        @ErrorCode
        private final int mErrorCode;

        /**
         * Get the error code that describes the failure mode.
         */
        @ErrorCode
        public int getErrorCode() {
            return mErrorCode;
        }

        @Hide
        @IntDef({ERROR_UNKNOWN, ERROR_CANCELED, ERROR_FAILED, ERROR_NOT_PERMITTED})
        @Retention(RetentionPolicy.SOURCE)
        public @interface ErrorCode {
        }

        /**
         * Returns a string representation of the given interaction error code.
         */
        @Hide
        @NonNull
        public static String errorCodeToString(@ErrorCode int errorCode) {
            return switch (errorCode) {
                case ERROR_UNKNOWN -> "UNKNOWN";
                case ERROR_CANCELED -> "CANCELED";
                case ERROR_FAILED -> "FAILED";
                case ERROR_NOT_PERMITTED -> "NOT_PERMITTED";
                default -> "UNKNOWN_ERROR: " + errorCode;
            };
        }

        @Hide
        public InteractionException(@ErrorCode int errorCode) {
            super("errorCode=" + errorCodeToString(errorCode));
            mErrorCode = errorCode;
        }
    }

    /**
     * Exception used to indicate how a screenshot request failed.
     */
    public static class ScreenshotException extends Exception {

        /** An unknown error occurred when processing this screenshot request. */
        public static final int ERROR_UNKNOWN = 0;

        /** The request to receive a screenshot timed out. */
        public static final int ERROR_TIMEOUT = 1;

        /** The request to receive a screenshot was cancelled. */
        public static final int ERROR_CANCELED = 2;

        /** The session is in a state where taking screenshots is prohibited. */
        public static final int ERROR_PROHIBITED = 3;

        /** The session encountered an internal error, and the client may try again later. */
        public static final int ERROR_INTERNAL = 4;

        /** The session encountered a remote error. */
        public static final int ERROR_REMOTE = 5;

        /** A previous request to receive a screenshot is still active. */
        public static final int ERROR_DUPLICATE_REQUEST = 6;

        /** The screenshot request was successful, but the screenshot is unchanged. */
        public static final int ERROR_SCREEN_UNCHANGED = 7;

        @ErrorCode
        private final int mErrorCode;

        /**
         * Get the error code that describes the failure mode.
         */
        @ErrorCode
        public int getErrorCode() {
            return mErrorCode;
        }

        @Hide
        @IntDef(value = {
                ERROR_UNKNOWN,
                ERROR_TIMEOUT,
                ERROR_CANCELED,
                ERROR_PROHIBITED,
                ERROR_INTERNAL,
                ERROR_REMOTE,
                ERROR_DUPLICATE_REQUEST,
        })
        @Retention(RetentionPolicy.SOURCE)
        public @interface ErrorCode {
        }

        /**
         * Returns a string representation of the given screenshot error code.
         */
        @Hide
        @NonNull
        public static String errorCodeToString(@ErrorCode int errorCode) {
            return switch (errorCode) {
                case ERROR_UNKNOWN -> "UNKNOWN";
                case ERROR_TIMEOUT -> "TIMEOUT";
                case ERROR_CANCELED -> "CANCELED";
                case ERROR_PROHIBITED -> "PROHIBITED";
                case ERROR_INTERNAL -> "INTERNAL";
                case ERROR_REMOTE -> "REMOTE";
                case ERROR_DUPLICATE_REQUEST -> "DUPLICATE_REQUEST";
                case ERROR_SCREEN_UNCHANGED -> "SCREEN_UNCHANGED";
                default -> "UNKNOWN_ERROR: " + errorCode;
            };
        }

        @Hide
        public ScreenshotException(@ErrorCode int errorCode) {
            super("errorCode=" + errorCodeToString(errorCode));
            mErrorCode = errorCode;
        }
    }

    /**
     * Requests a screenshot of the current display content asynchronously.
     *
     * <p>This is a one-shot operation. A new screenshot request must be made for each screenshot.
     *
     * <p>The behavior is similar to {@link ImageReader#acquireLatestImage}, meaning that any
     * previously acquired images should be released before attempting to acquire new ones.
     *
     * <p>Only one screenshot request can be active at a time. If a new screenshot is requested
     * while a previous one is still pending, the new request will be rejected.
     *
     * @param executor The executor on which the callback will be invoked.
     * @param receiver The outcome receiver callback to be invoked when the screenshot is available
     *                 or encounters any issues.
     * @see ScreenshotException
     */
    @SuppressWarnings("EmptyTryBlock")
    public void requestScreenshot(@NonNull @CallbackExecutor Executor executor,
            @NonNull OutcomeReceiver<Image, ScreenshotException> receiver,
            @Nullable CancellationSignal cancellationSignal) {
        Objects.requireNonNull(executor, "Executor must not be null");
        Objects.requireNonNull(receiver, "OutcomeReceiver must not be null");
        final var callback =
                new ScreenshotCallbackRecord(mTraceTrack, executor, receiver, cancellationSignal);

        synchronized (mLifecycle) {
            if (mLifecycle.getCurrentState() instanceof LifecycleState.Closed) {
                Log.e(TAG, "Cannot request screenshot: Session is closed");
                callback.fire(it -> it.onError(
                        new ScreenshotException(ScreenshotException.ERROR_PROHIBITED)));
                return;
            }
        }
        synchronized (mImageReaderLock) {
            if (mImageReader == null) {
                Log.w(TAG, "Cannot request screenshot: Image reader resources are closed");
                callback.fire(it -> it.onError(
                        new ScreenshotException(ScreenshotException.ERROR_PROHIBITED)));
                return;
            }
            if (mOneShotPendingScreenshotCallback != null) {
                // The screenshot pipeline cannot be fully synchronized as we don't know the exact
                // vsync ID of the frame rendered by this request when consuming from the
                // ImageReader, so we assume it's the first consumed frame. To avoid overlapping
                // requests, prefer older requests and deny duplicate ones, unless the request is
                // manually cancelled by the client.
                Log.w(TAG, "Cannot request screenshot: Existing screenshot request still pending");
                callback.fire(it -> it.onError(
                        new ScreenshotException(ScreenshotException.ERROR_DUPLICATE_REQUEST)));
                return;
            }

            // Install the callback.
            mOneShotPendingScreenshotCallback = callback;
            mScreenshotTimeoutRunnable = () -> onScreenshotError(
                    callback, ScreenshotException.ERROR_TIMEOUT, "Timeout");
            mHandler.postDelayed(mScreenshotTimeoutRunnable, SCREENSHOT_TIMEOUT_MS);
            if (cancellationSignal != null) {
                cancellationSignal.setOnCancelListener(
                        () -> mHandler.post(() -> onScreenshotError(
                                callback, ScreenshotException.ERROR_CANCELED, "Cancelled")));
            }
            try (var image = mImageReader.acquireLatestImage()) {
                // Flush the image queue.
            }
        }

        try {
            // This remote call will trigger a new frame to be drawn, which will in turn trigger
            // onImageAvailable(). We assume that the next image that becomes available was the
            // result of this request.
            mSession.requestScreenshot(new IInteractionResultReceiver.Stub() {
                @Override
                public void onInteractionResult(int result) {
                    if (result == IInteractionResultReceiver.Result.SUCCESS) {
                        synchronized (mImageReaderLock) {
                            callback.isRequestSuccess.set(true);
                            fireScreenshotCallbackIfReady(callback);
                        }
                    } else {
                        onScreenshotError(callback, translateResultToScreenshotError(result),
                                "Server error: " + result);
                    }
                }
            });
        } catch (RemoteException e) {
            onScreenshotError(callback, ScreenshotException.ERROR_REMOTE, "Remote exception");
            return;
        }
    }

    private static int translateResultToScreenshotError(int result) {
        return switch (result) {
            case IInteractionResultReceiver.Result.NOT_PERMITTED ->
                    ScreenshotException.ERROR_PROHIBITED;
            case IInteractionResultReceiver.Result.CANCELLED -> ScreenshotException.ERROR_CANCELED;
            default -> ScreenshotException.ERROR_INTERNAL;
        };
    }

    /**
     * Requests a snapshot of the current UI structure of the screen asynchronously.
     *
     * @param executor The executor on which the callback will be invoked.
     * @param receiver The outcome receiver callback to be invoked when the snapshot is available
     *                 or encounters any issues.
     * @param cancellationSignal Optional cancellation signal to cancel the request.
     */
    public void requestUiSnapshot(@NonNull @CallbackExecutor Executor executor,
            @NonNull OutcomeReceiver<ComputerControlUiSnapshot, ScreenshotException> receiver,
            @Nullable CancellationSignal cancellationSignal) {
        Objects.requireNonNull(executor, "Executor must not be null");
        Objects.requireNonNull(receiver, "OutcomeReceiver must not be null");

        synchronized (mLifecycle) {
            if (!(mLifecycle.getCurrentState() instanceof LifecycleState.Active)) {
                executor.execute(() -> receiver.onError(
                        new ScreenshotException(ScreenshotException.ERROR_PROHIBITED)));
                return;
            }
        }

        if (mAccessibilityProxy != null) {
            final List<AccessibilityWindowInfo> windows = getAccessibilityWindows();
            executor.execute(() -> {
                if (cancellationSignal != null && cancellationSignal.isCanceled()) {
                    receiver.onError(new ScreenshotException(ScreenshotException.ERROR_CANCELED));
                } else {
                    receiver.onResult(
                            ComputerControlUiSnapshot.fromAccessibilityWindowInfos(windows));
                }
            });
            return;
        }

        try {
            mSession.requestUiSnapshot(
                    new IComputerControlSession.IUiSnapshotResultReceiver.Stub() {
                        @Override
                        public void onUiSnapshotResult(ComputerControlUiSnapshot snapshot,
                                int result) {
                            Binder.withCleanCallingIdentity(() -> {
                                if (cancellationSignal != null && cancellationSignal.isCanceled()) {
                                    executor.execute(() -> receiver.onError(new ScreenshotException(
                                            ScreenshotException.ERROR_CANCELED)));
                                    return;
                                }
                                if (result == IInteractionResultReceiver.Result.SUCCESS) {
                                    executor.execute(() -> receiver.onResult(snapshot));
                                } else {
                                    executor.execute(() -> receiver.onError(new ScreenshotException(
                                            translateResultToScreenshotError(result))));
                                }
                            });
                        }
                    });
        } catch (RemoteException e) {
            e.rethrowFromSystemServer();
        }
    }

    /** Local adapter for making screenshot requests synchronous. */
    private Image requestScreenshotSync() {
        if (Thread.currentThread().threadId() == mHandlerThread.getThreadId()) {
            throw new IllegalStateException("getScreenshot must be called from a different thread");
        }

        final var future = new CompletableFuture<Image>();
        requestScreenshot(Runnable::run, new OutcomeReceiver<>() {
                    @Override
                    public void onResult(Image result) {
                        future.complete(result);
                    }

                    @Override
                    public void onError(@NonNull ScreenshotException error) {
                        future.complete(null);
                    }
                },
                /* cancellationSignal= */ null);

        try {
            return future.get();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * Sends a tap event to the computer control session at the given location.
     *
     * <p>The coordinates are in relative display space, e.g. (0.5, 0.5) is the center of the
     * display.</p>
     *
     * @param x                  the x coordinate for the tap
     * @param y                  the y coordinate for the tap
     * @param cancellationSignal a {@link CancellationSignal} to cancel the ongoing interaction.
     * @param executor           the {@link Executor} to run the receiver on.
     * @param receiver           the {@link OutcomeReceiver} to receive the result of the
     *                           interaction.
     */
    public void tap(@IntRange(from = 0) int x, @IntRange(from = 0) int y,
            @Nullable CancellationSignal cancellationSignal,
            @Nullable @CallbackExecutor Executor executor,
            @Nullable OutcomeReceiver<Void, InteractionException> receiver) {
        validateTouchCoordinates(x, y);
        ICancellationSignal syncSignal;
        try {
            syncSignal = mSession.tap(x, y, createInteractionResultReceiver(executor, receiver));
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
        if (cancellationSignal != null) {
            cancellationSignal.setRemote(syncSignal);
        }
    }

    /**
     * Sends a swipe event to the computer control session for the given coordinates.
     *
     * <p>To avoid misinterpreting the swipe as a fling, the individual touches are throttled, so
     * the entire action will take ~500ms. However, this is done in the background and this method
     * returns immediately.</p>
     *
     * <p>The coordinates are in relative display space, e.g. (0.5, 0.5) is the center of the
     * display.</p>
     *
     * @param fromX              x-coordinate of the start position
     * @param fromY              y-coordinate of the start position
     * @param toX                x-coordinate of the end position
     * @param toY                y-coordinate of the end position
     * @param cancellationSignal a {@link CancellationSignal} to cancel the ongoing interaction.
     * @param executor           the {@link Executor} to run the receiver on.
     * @param receiver           the {@link OutcomeReceiver} to receive the result of the
     *                           interaction.
     */
    public void swipe(@IntRange(from = 0) int fromX, @IntRange(from = 0) int fromY,
            @IntRange(from = 0) int toX, @IntRange(from = 0) int toY,
            @Nullable CancellationSignal cancellationSignal,
            @Nullable @CallbackExecutor Executor executor,
            @Nullable OutcomeReceiver<Void, InteractionException> receiver) {
        validateTouchCoordinates(fromX, fromY);
        validateTouchCoordinates(toX, toY);
        ICancellationSignal syncSignal;
        try {
            syncSignal = mSession.swipe(fromX, fromY, toX, toY,
                    createInteractionResultReceiver(executor, receiver));
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
        if (cancellationSignal != null) {
            cancellationSignal.setRemote(syncSignal);
        }
    }

    /**
     * Sends a long press event to the computer control session for the given coordinates.
     *
     * <p>The coordinates are in relative display space, e.g. (0.5, 0.5) is the center of the
     * display.</p>
     *
     * @param x                  the x coordinate for the long press
     * @param y                  the y coordinate for the long press
     * @param cancellationSignal a {@link CancellationSignal} to cancel the ongoing interaction.
     * @param executor           the {@link Executor} to run the receiver on.
     * @param receiver           the {@link OutcomeReceiver} to receive the result of the
     *                           interaction.
     */
    public void longPress(@IntRange(from = 0) int x, @IntRange(from = 0) int y,
            @Nullable CancellationSignal cancellationSignal,
            @Nullable @CallbackExecutor Executor executor,
            @Nullable OutcomeReceiver<Void, InteractionException> receiver) {
        validateTouchCoordinates(x, y);
        ICancellationSignal syncSignal;
        try {
            syncSignal = mSession.longPress(x, y,
                    createInteractionResultReceiver(executor, receiver));
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
        if (cancellationSignal != null) {
            cancellationSignal.setRemote(syncSignal);
        }
    }

    /**
     * Inserts provided text into the currently active text field on the display associated with
     * the {@link ComputerControlSession}.
     *
     * <p> This method expects a text field to be in focus with an active {@link InputConnection}.
     * It inserts text at the current cursor position in the text field and moves the cursor to
     * the end of inserted text. </p>
     *
     * @param text               to be inserted
     * @param replaceExisting    whether the current text in the text field needs to be overwritten
     * @param commit             whether the text should be submitted after insertion
     * @param cancellationSignal a {@link CancellationSignal} to cancel the ongoing interaction.
     * @param executor           the {@link Executor} to run the receiver on.
     * @param receiver           the {@link OutcomeReceiver} to receive the result of the
     *                           interaction.
     */
    public void insertText(@NonNull String text, boolean replaceExisting, boolean commit,
            @Nullable CancellationSignal cancellationSignal,
            @Nullable @CallbackExecutor Executor executor,
            @Nullable OutcomeReceiver<Void, InteractionException> receiver) {
        ICancellationSignal syncSignal;
        try {
            syncSignal = mSession.insertText(text, replaceExisting, commit,
                    createInteractionResultReceiver(executor, receiver));
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
        if (cancellationSignal != null) {
            cancellationSignal.setRemote(syncSignal);
        }
    }

    /**
     * Perform provided action on the trusted virtual display.
     *
     * @param actionCode         the code of the action to perform
     * @param cancellationSignal a {@link CancellationSignal} to cancel the ongoing interaction.
     * @param executor           the {@link Executor} to run the receiver on.
     * @param receiver           the {@link OutcomeReceiver} to receive the result of the
     *                           interaction.
     */
    public void performAction(@Action int actionCode,
            @Nullable CancellationSignal cancellationSignal,
            @Nullable @CallbackExecutor Executor executor,
            @Nullable OutcomeReceiver<Void, InteractionException> receiver) {
        ICancellationSignal syncSignal;
        try {
            syncSignal = mSession.performAction(actionCode,
                    createInteractionResultReceiver(executor, receiver));
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
        if (cancellationSignal != null) {
            cancellationSignal.setRemote(syncSignal);
        }
    }

    /** Creates an interactive virtual display, mirroring the trusted one. */
    @Nullable
    public InteractiveMirror createInteractiveMirror(
            IResultReceiver a11yEmbeddedConnectionReceiver) {
        try {
            SurfaceControl mirrorSurface = new SurfaceControl();
            IInteractiveMirror mirror = mSession.createInteractiveMirror(
                    a11yEmbeddedConnectionReceiver, mirrorSurface);
            if (mirror == null) {
                return null;
            }
            return new InteractiveMirror(mirror, mirrorSurface);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /** Get the size of the session's display. */
    @NonNull
    public Size getDisplaySize() {
        return mDisplaySize;
    }

    /**
     * Sets a {@link StabilityListener} to be notified when the computer control session is
     * potentially stable.
     *
     * @param duration {@link Duration} after which the session would be considered stable, upon any
     *                                 action or any framework event
     * @param executor {@link Executor} on which this listener would be invoked
     * @param listener {@link StabilityListener} which would be invoked
     *
     * @throws IllegalStateException if a listener was previously set.
     */
    public void setStabilityListener(@NonNull Duration duration,
            @NonNull @CallbackExecutor Executor executor, @NonNull StabilityListener listener) {
        Objects.requireNonNull(duration);
        Objects.requireNonNull(executor);
        Objects.requireNonNull(listener);
        synchronized (mLifecycle) {
            if (mLifecycle.getCurrentState() instanceof LifecycleState.Closed) {
                Log.w(TAG, "Cannot set stability listener: Session is closed");
                return;
            }
        }
        if (mAccessibilityProxy != null) {
            mAccessibilityProxy.setStabilityListener(duration.toMillis(), executor, listener);
            return;
        }

        final IStabilityListener listenerToAdd;
        synchronized (mStabilityListenerLock) {
            if (mStabilityListener != null) {
                throw new IllegalStateException("A stability listener is already set.");
            }
            mStabilityListener = listener;
            mRemoteStabilityListener = new IStabilityListener.Stub() {
                @Override
                public void onSessionStable() {
                    synchronized (mStabilityListenerLock) {
                        if (mStabilityListener != listener) {
                            return;
                        }
                    }
                    Binder.withCleanCallingIdentity(
                            () -> executor.execute(listener::onSessionStable));
                }

                @Override
                public void onSessionUnstable(int reason) {
                    synchronized (mStabilityListenerLock) {
                        if (mStabilityListener != listener) {
                            return;
                        }
                    }
                    Binder.withCleanCallingIdentity(
                            () -> executor.execute(() -> listener.onSessionUnstable(reason)));
                }
            };
            listenerToAdd = mRemoteStabilityListener;
        }
        try {
            mSession.addStabilityListener(duration.toMillis(), listenerToAdd);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Clears any {@link StabilityListener} that was previously set using
     * {@link #setStabilityListener(Duration, Executor, StabilityListener)}.
     *
     * @throws IllegalStateException if a listener was not previously set.
     */
    public void clearStabilityListener() {
        synchronized (mLifecycle) {
            if (mLifecycle.getCurrentState() instanceof LifecycleState.Closed) {
                Log.w(TAG, "Cannot clear stability listener: Session is closed");
                return;
            }
        }
        if (mAccessibilityProxy == null) {
            final IStabilityListener listenerToRemove;
            synchronized (mStabilityListenerLock) {
                if (mStabilityListener == null) {
                    throw new IllegalStateException("A stability listener is not set.");
                }
                listenerToRemove = mRemoteStabilityListener;
                mStabilityListener = null;
                mRemoteStabilityListener = null;
            }
            try {
                mSession.removeStabilityListener(listenerToRemove);
            } catch (RemoteException e) {
                throw e.rethrowFromSystemServer();
            }
        } else {
            mAccessibilityProxy.clearStabilityListener();
        }
    }

    /**
     * Sets a {@link LifecycleCallback} to be notified about the computer control session lifecycle
     * changes.
     *
     * @throws IllegalStateException if a callback was previously set.
     */
    public void setLifecycleCallback(@NonNull @CallbackExecutor Executor executor,
            @NonNull LifecycleCallback callback) {
        Objects.requireNonNull(executor);
        Objects.requireNonNull(callback);
        synchronized (mLifecycle) {
            if (mRegisteredLifecycleCallback != null) {
                throw new IllegalStateException("Lifecycle callback was already registered!");
            }
            mRegisteredLifecycleCallback = callback;
            mLifecycle.addCallback(
                    (cmd) -> Binder.withCleanCallingIdentity(() -> executor.execute(cmd)),
                    mRegisteredLifecycleCallback);
        }
    }

    /**
     * Clears any {@link LifecycleCallback} that was previously set using
     * {@link #setLifecycleCallback(Executor, LifecycleCallback)}.
     *
     * @throws IllegalStateException if a callback was not previously set.
     */
    public void clearLifecycleCallback() {
        synchronized (mLifecycle) {
            if (mRegisteredLifecycleCallback == null) {
                throw new IllegalStateException("Lifecycle callback was never registered!");
            }
            mLifecycle.removeCallback(mRegisteredLifecycleCallback);
            mRegisteredLifecycleCallback = null;
        }
    }

    /**
     * Returns A11y information for all windows on the display associated with the
     * {@link ComputerControlSession}, or an empty list if no information is currently available.
     *
     * @deprecated Use {@link #requestUiSnapshot(Executor, OutcomeReceiver, CancellationSignal)}
     *             instead.
     */
    @NonNull
    @Deprecated
    public List<AccessibilityWindowInfo> getAccessibilityWindows() {
        if (mAccessibilityProxy == null) {
            Log.w(TAG, "getAccessibilityWindows() is deprecated and not supported when "
                    + "computer_control_system_owned_a11y_proxy is enabled.");
            return Collections.emptyList();
        }
        // TODO: b/452703212: Implement this inside system_server instead of the client.
        synchronized (mLifecycle) {
            if (!(mLifecycle.getCurrentState() instanceof LifecycleState.Active)) {
                return Collections.emptyList();
            }
        }
        return mAccessibilityProxy.getWindows();
    }

    /**
     * Attaches notification information to the session, to make the notification non-dismissible.
     *
     * <p>This must be called before posting the notification.</p>
     *
     * <p>The caller must still call {@link Notification.Builder#setOngoing(boolean)}
     * with {@code true}, to make the notification non-dismissible.</p>
     *
     * @param notificationId id of the notification, as per
     * {@link android.app.NotificationManager#notify(String, int, Notification)}
     * @param notificationTag tag of the notification, as per
     * {@link android.app.NotificationManager#notify(String, int, Notification)}
     *
     * @throws IllegalStateException if a notification was already attached.
     *
     * @deprecated with ComputerControl v5, use
     * {@link ComputerControlSessionParams.Builder#setNotificationParams(NotificationParams)}
     * instead.
     */
    @Deprecated
    public void attachNotificationInfo(int notificationId, @Nullable String notificationTag) {
        try {
            mSession.attachNotificationInfo(notificationId, notificationTag);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Sets the intent launched when the user wants to preview the automation, or null if none.
     *
     * <p>This overrides the intent set in {@link
     * ComputerControlSessionParams.Builder#setPreviewIntent}.
     */
    public void setPreviewIntent(@Nullable PendingIntent previewIntent) {
        try {
            mSession.setPreviewIntent(previewIntent);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Notifies the system that the caller is blocked and unable to perform any further
     * interactions in the session, and needs user intervention to unblock the session. If the
     * request is successful, the session will enter the blocked lifecycle state
     * ({@link LifecycleCallback#onBlocked(int, String)}), with
     * {@link #BLOCK_REASON_CALLER_INITIATED}.
     */
    public void notifyBlocked() {
        try {
            mSession.notifyBlocked();
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Notifies the system that the caller has completed the task successfully and is waiting for
     * additional commands from the user, so the caller is suspending the session. If the
     * request is successful, the session will enter the blocked lifecycle state
     * ({@link LifecycleCallback#onBlocked(int, String)}), with
     * {@link #BLOCK_REASON_SUSPENDED}.
     *
     * <p>When the session is blocked due to this suspend request, the system will treat the target
     * applications for this session as no longer being automated. For example, the user will be
     * allowed to launch the target applications from the launcher without any warnings
     * about the app being actively used by the caller.
     */
    public void notifySuspend() {
        try {
            mSession.notifySuspend();
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Attempts to resume the session when it is blocked or suspended.
     *
     * <p>If the user is interacting with the session through the interactive mirror view to
     * resolve the blockage for session, this should be called when the user explicitly chooses
     * to end their control of the session.
     *
     * <p>This should also be called to regain control of the session when needed if the session
     * was previously suspended using {@link #notifySuspend()}.
     *
     * @return {@code true} if the session successfully resumed or changed its block reason;
     *         {@code false} if the session was not blocked or if the blockage could not be
     *         resolved and the session remained in the exact same blocked state.
     */
    public boolean requestResume() {
        try {
            return mSession.requestResume();
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Adds the package names of the applications that may be automated during this session.
     *
     * <p>Adding new packages to an ongoing session always requires user consent, irrespective of
     * previous consent from the user for the same package.</p>
     *
     * <p>Any package names specified in the list that are already allowed in the session will be
     * ignored. If all package names specified in the list are already allowed, the callback will
     * be notified with success immediately.</p>
     *
     * <p>The caller app can use this before calling {@link #startActivity(Intent, Bundle)} API to
     * launch a new application mid-way through the session or to unblock itself from unexpected
     * app launches on the CC display. We send the package name of the blocking package in
     * {@link LifecycleCallback#onBlocked(int, String)}, which the caller can add to target package
     * list and subsequently call {@link #requestResume()} to resume automation of the newly opened
     * application.</p>
     *
     * <p>If the user approves the request, all the specified package names will be added to the
     * session. If the user denies the request for any of the packages, none of the package names
     * will be added, and the session remains in its previous state.</p>
     *
     * @param packageNames list of package names to be added as target packages.
     * @param executor executor to run the callback on.
     * @param callback callback to be notified about the result of the operation.
     * @throws Exception if any of the provided package names are invalid or if adding them would
     *         exceed the maximum number of target packages.
     */
    @Hide
    public void addPackagesForAutomation(@NonNull List<String> packageNames,
            @NonNull @CallbackExecutor Executor executor,
            @NonNull TargetPackagesAdditionCallback callback) {
        Objects.requireNonNull(packageNames);
        Objects.requireNonNull(executor);
        Objects.requireNonNull(callback);

        try {
            mSession.addPackagesForAutomation(packageNames,
                    new ITargetPackagesAdditionCallback.Stub() {
                        @Override
                        public void onTargetPackagesAdditionPending(
                                @NonNull PendingIntent pendingIntent) {
                            Binder.withCleanCallingIdentity(() ->
                                    executor.execute(() ->
                                            callback.onTargetPackagesAdditionPending(
                                                    pendingIntent.getIntentSender())));
                        }

                        @Override
                        public void onTargetPackagesAdditionSuccess() {
                            Binder.withCleanCallingIdentity(() ->
                                    executor.execute(callback::onTargetPackagesAdditionSuccess));
                        }

                        @Override
                        public void onTargetPackagesAdditionFailure(
                                @TargetPackagesAdditionCallback.TargetPackagesAdditionError
                                        int errorCode) {
                            Binder.withCleanCallingIdentity(() ->
                                    executor.execute(() ->
                                            callback.onTargetPackagesAdditionFailure(errorCode)));
                        }
                    });
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    @Override
    public void close() {
        try {
            mSession.close();
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    private void launchApplication(@NonNull String packageName,
            @Nullable String className) {
        try {
            mSession.launchApplication(packageName, className);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    private void releaseResources() {
        synchronized (mImageReaderLock) {
            if (mImageReader != null) {
                mImageReader.close();
                mImageReader = null;
            }
        }
        if (mAccessibilityProxy != null) {
            mAccessibilityProxy.close();
        }
        synchronized (mStabilityListenerLock) {
            mStabilityListener = null;
            mRemoteStabilityListener = null;
        }
    }

    @Hide
    public void onMirrorInsetsChanged() {
        if (mAccessibilityProxy != null) {
            mAccessibilityProxy.resetStabilityState(UNSTABLE_REASON_INSETS_CHANGE);
        }
    }

    /** Record of a single screenshot request callback. */
    private record ScreenshotCallbackRecord(
            String traceTrack,
            @CallbackExecutor Executor executor,
            OutcomeReceiver<Image, ScreenshotException> receiver,
            @Nullable CancellationSignal cancellationSignal,
            AtomicBoolean isRequestSuccess,
            AtomicReference<Image> pendingImage) {

        ScreenshotCallbackRecord(
                String traceTrack,
                @CallbackExecutor Executor executor,
                OutcomeReceiver<Image, ScreenshotException> receiver,
                @Nullable CancellationSignal cancellationSignal) {
            this(traceTrack, executor, receiver, cancellationSignal, new AtomicBoolean(),
                    new AtomicReference<>());
        }

        ScreenshotCallbackRecord {
            Trace.asyncTraceForTrackBegin(traceTrack, "ScreenshotCallbackRecord",
                    TRACE_COOKIE_REQUEST_SCREENSHOT);
        }

        /** Convenience method used to fire the callback on its executor. */
        void fire(Consumer<OutcomeReceiver<Image, ScreenshotException>> consumer) {
            executor.execute(() -> consumer.accept(receiver));
            Trace.asyncTraceForTrackEnd(traceTrack, TRACE_COOKIE_REQUEST_SCREENSHOT);
        }
    }

    private void onImageAvailable() {
        if (mAccessibilityProxy == null) {
            if (mIsFirstFrameReceived.compareAndSet(false, true)) {
                try {
                    mSession.notifyFirstFrameReceived();
                } catch (RemoteException e) {
                    throw e.rethrowFromSystemServer();
                }
            }
        } else {
            mAccessibilityProxy.onImageAvailable();
        }

        synchronized (mImageReaderLock) {
            if (mImageReader == null) {
                return;
            }
            if (mOneShotPendingScreenshotCallback == null) {
                return;
            }
            final var image = mImageReader.acquireLatestImage();
            if (image == null) {
                // The image was already consumed by an earlier callback.
                return;
            }
            final var oldImage = mOneShotPendingScreenshotCallback.pendingImage.getAndSet(image);
            if (oldImage != null) {
                Log.d(TAG, "Replacing old image with new one for screenshot callback");
                oldImage.close();
            }
            fireScreenshotCallbackIfReady(mOneShotPendingScreenshotCallback);
        }
    }

    private void onScreenshotError(ScreenshotCallbackRecord callback,
            @ScreenshotException.ErrorCode int error, String message) {
        synchronized (mImageReaderLock) {
            if (mOneShotPendingScreenshotCallback != callback) {
                return;
            }
            // Always discard any image that arrived if the server reports a failure
            final var pendingImage = callback.pendingImage.getAndSet(null);
            if (pendingImage != null) {
                pendingImage.close();
            }

            Log.d(TAG, "onScreenshotError: code=" + ScreenshotException.errorCodeToString(error)
                    + ": " + message);
            fireScreenshotCallback(it -> it.onError(new ScreenshotException(error)));
        }
    }

    private void validateTouchCoordinates(int x, int y) {
        if (x < 0 || y < 0) {
            throw new IllegalArgumentException("Touch coordinates must be non-negative");
        }
        if (x >= mDisplaySize.getWidth() || y >= mDisplaySize.getHeight()) {
            throw new IllegalArgumentException(
                    "Touch coordinates must be within the display bounds");
        }
    }

    @GuardedBy("mImageReaderLock")
    private void fireScreenshotCallbackIfReady(ScreenshotCallbackRecord callback) {
        if (mOneShotPendingScreenshotCallback != callback) {
            return;
        }
        if (!callback.isRequestSuccess.get()) {
            return;
        }
        if (callback.pendingImage.get() == null) {
            return;
        }
        fireScreenshotCallback(it -> it.onResult(callback.pendingImage.get()));
    }

    @GuardedBy("mImageReaderLock")
    private void fireScreenshotCallback(
            Consumer<OutcomeReceiver<Image, ScreenshotException>> consumer) {
        if (mOneShotPendingScreenshotCallback != null) {
            mOneShotPendingScreenshotCallback.fire(consumer);
            mHandler.removeCallbacks(Objects.requireNonNull(mScreenshotTimeoutRunnable));
            if (mOneShotPendingScreenshotCallback.cancellationSignal != null) {
                mOneShotPendingScreenshotCallback.cancellationSignal.setOnCancelListener(null);
            }
            if (mOneShotPendingScreenshotCallback.isRequestSuccess.get()) {
                try {
                    mSession.notifyScreenshotResult();
                } catch (RemoteException e) {
                    e.rethrowFromSystemServer();
                }
            }
        }
        mOneShotPendingScreenshotCallback = null;
        mScreenshotTimeoutRunnable = null;
    }

    /** Callback for computer control session events. */
    public interface Callback {

        /**
         * Called when the session request needs to approved by the user.
         *
         * <p>Applications should launch the {@link Activity} "encapsulated" in {@code intentSender}
         * {@link IntentSender} object by calling
         * {@link Activity#startIntentSenderForResult(IntentSender, int, Intent, int, int, int)} or
         * {@link Context#startIntentSender(IntentSender, Intent, int, int, int)}
         *
         * @param intentSender an {@link IntentSender} which applications should use to launch
         *   the UI for the user to allow the creation of the session.
         */
        void onSessionPending(@NonNull IntentSender intentSender);

        /** Called when the session has been successfully created. */
        void onSessionCreated(@NonNull ComputerControlSession session);

        /**
         * Called when the session failed to be created.
         *
         * @param errorCode The reason for failure.
         */
        void onSessionCreationFailed(@SessionCreationError int errorCode);

        /**
         * Called when the session has been closed, either via an explicit call to {@link #close()},
         * or due to an automatic closure event, triggered by the framework.
         *
         * @deprecated use {@link LifecycleCallback}
         * @see LifecycleCallback#setLifecycleCallback(Executor, LifecycleCallback)
         */
        @Deprecated
        void onSessionClosed();
    }

    /**
     * Listener to be notified of signals indicating that the computer control session is
     * potentially stable.
     *
     * <p>These signals indicate that the session's display content is currently stable, such as the
     * app under automation being idle and no UI animations being under progress. These are useful
     * for tasks that should only run on a static UI, such as taking screenshots to determine the
     * next step.
     *
     * When a stability listener is first added, the caller can assume the session is in a stable
     * state, and it will be notified otherwise.
     */
    public interface StabilityListener {
        /** Called when the computer control session is considered stable. */
        void onSessionStable();

        /** Called when the computer control session is considered unstable. */
        default void onSessionUnstable(@UnstableReason int reason) {
        }
    }

    @NonNull
    private IInteractionResultReceiver createInteractionResultReceiver(@Nullable Executor executor,
            @Nullable OutcomeReceiver<Void, InteractionException> receiver) {
        if (receiver != null && executor == null) {
            throw new IllegalArgumentException(
                    "executor must not be null when receiver is provided");
        }
        final var unstablePeriod = mAccessibilityProxy != null
                ? mAccessibilityProxy.newUnstablePeriod(UNSTABLE_REASON_CALLER_INTERACTION)
                : null;

        return new IInteractionResultReceiver.Stub() {
            @Override
            public void onInteractionResult(int result) {
                if (unstablePeriod != null) {
                    unstablePeriod.close();
                }

                // Notify the callback
                if (executor == null || receiver == null) {
                    return;
                }
                executor.execute(() ->
                        Binder.withCleanCallingIdentity(() -> {
                            switch (result) {
                                case IInteractionResultReceiver.Result.SUCCESS -> receiver.onResult(
                                        null);
                                case IInteractionResultReceiver.Result.CANCELLED ->
                                        receiver.onError(
                                                new InteractionException(
                                                        InteractionException.ERROR_CANCELED));
                                case IInteractionResultReceiver.Result.NOT_PERMITTED ->
                                        receiver.onError(
                                                new InteractionException(
                                                        InteractionException.ERROR_NOT_PERMITTED));
                                default -> receiver.onError(
                                        new InteractionException(
                                                InteractionException.ERROR_FAILED));
                            }
                        }));
            }
        };
    }

    /**
     * Callback to be notified about the computer control session lifecycle changes.
     *
     * <p>When the callback is first added, implementers of the callback should not make any
     * assumptions about the starting state of the session. The callback will be notified of the
     * starting state after being added.
     *
     * @see #setLifecycleCallback(Executor, LifecycleCallback)
     */
    public interface LifecycleCallback {

        /**
         * Called when the computer control session enters the active state.
         *
         * <p>When the session is active, the following will apply:
         *
         * <ul>
         *   <li>Interactions with the session (e.g. {@link #tap}) are allowed.
         *   <li>Taking screenshots of the content using {@link #getScreenshot()} is allowed.
         *   <li>Getting Accessibility windows for the session using
         *     {@link #getAccessibilityWindows()} is allowed.
         * </ul>
         */
        void onActive();

        /**
         * Called when the computer control session enters the blocked state.
         *
         * <p>When the session is blocked, the application will generally not be able to interact
         * with or access the content of the session:
         *
         * <ul>
         *   <li>Interactions with the session (e.g. {@link #tap(int, int)}) are NOT allowed.
         *   <li>Taking screenshots of the content using {@link #getScreenshot()} is NOT allowed.
         *   <li>Getting Accessibility windows for the session using
         *     {@link #getAccessibilityWindows()} is NOT allowed.
         * </ul>
         *
         * <p>However, users can still interact with the contents of the session using the
         * interactive mirror. The application may choose to guide users to take over the session
         * using either the {@link #handOverApplications()} API or the interactive mirror.
         *
         * @param reason the reason that the session initially entered the blocked
         *               state.
         * @param blockingPackage the package name of the application that blocked the session,
         *                        or null if the blocking package is not known.
         */
        void onBlocked(@SessionBlockReason int reason, @Nullable String blockingPackage);

        /**
         * Called when the computer control session is closed. This marks the end of the session's
         * lifecycle, and no further lifecycle updates will take place.
         */
        void onClosed(@SessionCloseReason int reason);
    }

    /**
     * Callback for target packages addition operation (e.g. {@link
     * #addPackagesForAutomation(List, Executor, TargetPackagesAdditionCallback)})
     */
    public interface TargetPackagesAdditionCallback {

        @Hide
        @Retention(RetentionPolicy.SOURCE)
        @IntDef(prefix = "ERROR_", value = {
                ERROR_UNKNOWN,
                ERROR_PERMISSION_DENIED})
        @Target({ElementType.TYPE_PARAMETER, ElementType.TYPE_USE})
        @interface TargetPackagesAdditionError {
        }

        /**
         * Returns a string representation of the given target packages addition error.
         */
        @Hide
        @NonNull
        static String targetPackagesAdditionErrorToString(@TargetPackagesAdditionError int error) {
            return switch (error) {
                case ERROR_UNKNOWN -> "UNKNOWN";
                case ERROR_PERMISSION_DENIED -> "PERMISSION_DENIED";
                default -> "UNKNOWN_ERROR: " + error;
            };
        }

        /**
         * Unknown target packages addition error.
         */
        int ERROR_UNKNOWN = ComputerControlSession.ERROR_UNKNOWN;

        /**
         * Error code indicating that the caller does not have permission to perform the operation.
         *
         * <p>This can occur if the user did not approve the addition of new packages, or if the
         * caller does not have a visible non-toast window on any display.</p>
         */
        int ERROR_PERMISSION_DENIED = ComputerControlSession.ERROR_PERMISSION_DENIED;

        /**
         * Called when the target packages addition request needs to be approved by the user.
         *
         * @param intentSender an {@link IntentSender} which applications should use to launch
         *   the UI for the user to allow the addition.
         */
        void onTargetPackagesAdditionPending(@NonNull IntentSender intentSender);

        /** Called when the target packages have been successfully added. */
        void onTargetPackagesAdditionSuccess();

        /**
         * Called when the target packages addition failed.
         *
         * @param errorCode the reason for failure.
         */
        void onTargetPackagesAdditionFailure(@TargetPackagesAdditionError int errorCode);
    }

    @Hide
    public static class CallbackProxy extends IComputerControlSessionCallback.Stub {

        private final Context mContext;
        private final Callback mCallback;
        private final Executor mExecutor;
        private ComputerControlSession mSession;

        public CallbackProxy(
                @NonNull Context context, @NonNull Executor executor, @NonNull Callback callback) {
            mContext = context;
            mExecutor = executor;
            mCallback = callback;
        }

        @Override
        public void onSessionPending(@NonNull PendingIntent pendingIntent) {
            Binder.withCleanCallingIdentity(() ->
                    mExecutor.execute(() ->
                            mCallback.onSessionPending(pendingIntent.getIntentSender())));
        }

        @Override
        public void onSessionCreated(
                int displayId, int width, int height, IComputerControlSession session) {
            final var a11yManager = Objects.requireNonNull(
                    mContext.getSystemService(AccessibilityManager.class));
            mSession = new ComputerControlSession(displayId, width, height, session,
                    new InjectedA11yManager() {
                        @Override
                        public void registerDisplayProxy(AccessibilityDisplayProxy proxy) {
                            try {
                                a11yManager.registerDisplayProxy(proxy);
                            } catch (RuntimeException e) {
                                Log.e(TAG, "Failed to register accessibility display proxy", e);
                            }
                        }

                        @Override
                        public void unregisterDisplayProxy(AccessibilityDisplayProxy proxy) {
                            try {
                                a11yManager.unregisterDisplayProxy(proxy);
                            } catch (RuntimeException e) {
                                Log.e(TAG, "Failed to unregister accessibility display proxy", e);
                            }
                        }
                    }, this::onSessionClosed);
            Binder.withCleanCallingIdentity(() ->
                    mExecutor.execute(() -> mCallback.onSessionCreated(mSession)));
        }

        @Override
        public void onSessionCreationFailed(@SessionCreationError int errorCode) {
            Binder.withCleanCallingIdentity(() ->
                    mExecutor.execute(() -> mCallback.onSessionCreationFailed(errorCode)));
        }

        private void onSessionClosed() {
            Binder.withCleanCallingIdentity(() ->
                    mExecutor.execute(mCallback::onSessionClosed));
        }
    }

    @Hide
    @VisibleForTesting
    public interface InjectedA11yManager {
        /** Register a proxy with the accessibility manager. */
        void registerDisplayProxy(AccessibilityDisplayProxy proxy);

        /** Unregister a proxy with the accessibility manager. */
        void unregisterDisplayProxy(AccessibilityDisplayProxy proxy);
    }
}
