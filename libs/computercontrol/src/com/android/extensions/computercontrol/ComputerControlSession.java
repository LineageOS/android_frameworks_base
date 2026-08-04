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

package com.android.extensions.computercontrol;

import android.annotation.CallbackExecutor;
import android.annotation.DurationMillisLong;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.IntRange;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AppInteractionAttribution;
import android.app.Notification;
import android.app.PendingIntent;
import android.companion.virtual.computercontrol.InteractiveMirror;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentSender;
import android.media.Image;
import android.media.ImageReader;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.OutcomeReceiver;
import android.util.Size;
import android.view.accessibility.AccessibilityWindowInfo;
import android.view.inputmethod.InputConnection;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.android.internal.os.IResultReceiver;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executor;

/**
 * Computer control sessions are used to allow a computer of some sort to control applications on
 * the Android device.
 *
 * <p>Applications can be launched in the computer control session and can then be controlled by
 * injecting input events into the session using one of the session's interaction APIs, such as
 * {@link #tap}. Interactions are all generally asynchronous in nature, and should be called
 * serially, as concurrent interactions is not supported.</p>
 *
 * <p>When the session is no longer used it should be closed by calling {@link #close()} to clean up
 * resources and reduce the system-wide impact computer control sessions can have.</p>
 */
public final class ComputerControlSession implements AutoCloseable {

    /**
     * Unknown session creation error.
     */
    public static final int ERROR_UNKNOWN =
            android.companion.virtual.computercontrol.ComputerControlSession.ERROR_UNKNOWN;

    /**
     * Error code indicating that a new session cannot be created because the maximum number of
     * allowed concurrent sessions has been reached.
     *
     * <p>This is a transient error and the session creation request can be retried later.</p>
     */
    public static final int ERROR_SESSION_LIMIT_REACHED =
            android.companion.virtual.computercontrol.ComputerControlSession
                    .ERROR_SESSION_LIMIT_REACHED;

    /**
     * Error code indicating that a new session cannot be created because the device is currently
     * locked.
     *
     * <p>This is a transient error and the session creation request can be retried later.</p>
     *
     * @see android.app.KeyguardManager#isDeviceLocked()
     */
    public static final int ERROR_DEVICE_LOCKED =
            android.companion.virtual.computercontrol.ComputerControlSession.ERROR_DEVICE_LOCKED;

    /**
     * Error code indicating that the caller does not have permission to perform the operation.
     *
     * <p>This can occur if the user did not approve the creation of a new session. Starting from
     * version 5, this is also possible if the user did not approve the addition of new packages,
     * or if the caller does not have a visible non-toast window on any display or does not have a
     * valid notification channel.</p>
     */
    public static final int ERROR_PERMISSION_DENIED =
            android.companion.virtual.computercontrol.ComputerControlSession
                    .ERROR_PERMISSION_DENIED;

    @Hide
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(prefix = "ERROR_", value = {
            ERROR_UNKNOWN,
            ERROR_SESSION_LIMIT_REACHED,
            ERROR_DEVICE_LOCKED,
            ERROR_PERMISSION_DENIED})
    @Target({ElementType.TYPE_PARAMETER, ElementType.TYPE_USE})
    public @interface SessionCreationError {
    }

    /**
     * Unknown session close reason.
     */
    public static final int CLOSE_REASON_UNKNOWN =
            android.companion.virtual.computercontrol.ComputerControlSession.CLOSE_REASON_UNKNOWN;

    /**
     * Close reason indicating the session was closed by the caller.
     *
     * @see ComputerControlSession#close()
     */
    public static final int CLOSE_REASON_CALLER_INITIATED =
            android.companion.virtual.computercontrol.ComputerControlSession
                    .CLOSE_REASON_CALLER_INITIATED;

    /**
     * Close reason indicating the session was closed by the user during an auth flow or to take
     * control of the app under automation, etc.
     */
    public static final int CLOSE_REASON_USER_INITIATED =
            android.companion.virtual.computercontrol.ComputerControlSession
                    .CLOSE_REASON_USER_INITIATED;

    /**
     * Close reason indicating the session timed out.
     */
    public static final int CLOSE_REASON_SESSION_TIMED_OUT =
            android.companion.virtual.computercontrol.ComputerControlSession
                    .CLOSE_REASON_SESSION_TIMED_OUT;

    /**
     * Close reason indicating that the session became empty.
     */
    public static final int CLOSE_REASON_SESSION_EMPTY =
            android.companion.virtual.computercontrol.ComputerControlSession
                    .CLOSE_REASON_SESSION_EMPTY;

    @Hide
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(prefix = "CLOSE_REASON_", value = {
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
     * Unknown session block reason.
     */
    public static final int BLOCK_REASON_UNKNOWN =
            android.companion.virtual.computercontrol.ComputerControlSession.BLOCK_REASON_UNKNOWN;

    /**
     * Reason indicating that the session was blocked due to secure content being present.
     */
    public static final int BLOCK_REASON_SECURE_CONTENT =
            android.companion.virtual.computercontrol.ComputerControlSession
                    .BLOCK_REASON_SECURE_CONTENT;

    /**
     * Reason indicating that the session was blocked due to a disallowed activity being launched
     * in the session.
     */
    public static final int BLOCK_REASON_DISALLOWED_ACTIVITY_LAUNCH =
            android.companion.virtual.computercontrol.ComputerControlSession
                    .BLOCK_REASON_DISALLOWED_ACTIVITY_LAUNCH;

    /**
     * Reason indicating that the session was blocked due to a {@link #notifyBlocked()} request from
     * the caller.
     */
    public static final int BLOCK_REASON_CALLER_INITIATED =
            android.companion.virtual.computercontrol.ComputerControlSession
                    .BLOCK_REASON_CALLER_INITIATED;

    /**
     * Reason indicating that the session was blocked due to the automation requiring biometric
     * authentication.
     */
    public static final int BLOCK_REASON_AUTHENTICATION_PROMPT_REQUESTED =
            android.companion.virtual.computercontrol.ComputerControlSession
                    .BLOCK_REASON_AUTHENTICATION_PROMPT_REQUESTED;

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
    public static final int BLOCK_REASON_SUSPENDED =
            android.companion.virtual.computercontrol.ComputerControlSession
                    .BLOCK_REASON_SUSPENDED;

    @Hide
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(prefix = "BLOCK_REASON_", value = {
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
     * Computer control action that performs back navigation.
     */
    public static final int ACTION_GO_BACK =
            android.companion.virtual.computercontrol.ComputerControlSession.ACTION_GO_BACK;

    @Hide
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(prefix = "ACTION_", value = {
            ACTION_GO_BACK,
    })
    @Target({ElementType.TYPE_PARAMETER, ElementType.TYPE_USE})
    public @interface Action {
    }

    /**
     * Unknown unstable reason.
     */
    public static final int UNSTABLE_REASON_UNKNOWN = 0;

    /**
     * Reason indicating that the session became unstable due to an interaction performed by the
     * caller, such as {@link #tap(int, int)}.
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

    private static final long DEFAULT_STABILITY_TIMEOUT_MS = 500L;

    private final android.companion.virtual.computercontrol.ComputerControlSession mSession;

    @VisibleForTesting(otherwise = VisibleForTesting.PACKAGE_PRIVATE)
    ComputerControlSession(
            @NonNull android.companion.virtual.computercontrol.ComputerControlSession session) {
        mSession = session;
    }

    /**
     * Launches an application's launcher activity in the computer control session.
     *
     * @throws IllegalArgumentException if the package does not have a launcher activity.
     * @see Params#getTargetPackageNames()
     * @deprecated Use {@link #startActivity(Intent, Bundle)} instead.
     */
    @Hide
    @Deprecated
    public void launchApplication(@NonNull String packageName) {
        mSession.launchApplication(packageName);
    }

    /**
     * Launches an application's launcher activity in the computer control session.
     *
     * @throws IllegalArgumentException if the component is not a launcher activity.
     * @see Params#getTargetPackageNames()
     * @deprecated Use {@link #startActivity(Intent, Bundle)} instead.
     */
    @Hide
    @Deprecated
    public void launchApplication(@NonNull ComponentName component) {
        mSession.launchApplication(component);
    }

    /**
     * Starts an activity using the provided intent in the computer control
     * session.
     *
     * @param intent the intent to launch. Must have a package or component set.
     * @param options additional options for launching the activity, typically constructed
     *                using {@link android.app.ActivityOptions} (e.g., via
     *                {@link android.app.ActivityOptions#toBundle()}). Note that the launch
     *                display will be overridden by the session.
     *
     * @throws IllegalArgumentException if the intent does not have a package or component set.
     * @deprecated Instead, use
     * {@link #startActivity(Intent, Bundle, CancellationSignal, Executor, OutcomeReceiver)}
     */
    @Deprecated
    public void startActivity(@NonNull Intent intent, @Nullable Bundle options) {
        mSession.startActivity(intent, options, null, null, null);
    }

    /**
     * Starts an activity using the provided intent in the computer control
     * session.
     *
     * @param intent             the intent to launch. Must have a package or component set.
     * @param options            additional options for launching the activity,
     *                           typically constructed using {@link android.app.ActivityOptions}
     *                           (e.g., via {@link android.app.ActivityOptions#toBundle()}).
     *                           Note that the launch display will be overridden by the session.
     * @param cancellationSignal a {@link CancellationSignal} to cancel the ongoing interaction.
     * @param executor           the {@link Executor} to run the receiver on.
     * @param receiver           the {@link OutcomeReceiver} to receive the result of the
     *                           interaction.
     *
     * @throws IllegalArgumentException if the intent does not have a package or component set.
     */
    public void startActivity(@NonNull Intent intent, @Nullable Bundle options,
            @Nullable CancellationSignal cancellationSignal,
            @NonNull @CallbackExecutor Executor executor,
            @NonNull OutcomeReceiver<Void, InteractionException> receiver) {
        Objects.requireNonNull(executor);
        Objects.requireNonNull(receiver);
        mSession.startActivity(intent, options, cancellationSignal, executor,
                wrapOutcomeReceiver(receiver));
    }

    /**
     * Starts a shortcut in the computer control session.
     *
     * @param packageName the package name of the shortcut publisher.
     * @param shortcutId the ID of the shortcut to launch.
     * @param options additional options for launching the activity, typically constructed
     *                using {@link android.app.ActivityOptions} (e.g., via
     *                {@link android.app.ActivityOptions#toBundle()}). Note that the launch
     *                display will be overridden by the session.
     * @deprecated Instead, use
     * {@link #startShortcut(String, String, Bundle, CancellationSignal, Executor, OutcomeReceiver)}
     */
    @Deprecated
    public void startShortcut(@NonNull String packageName, @NonNull String shortcutId,
            @Nullable Bundle options) {
        mSession.startShortcut(packageName, shortcutId, options, null, null, null);
    }

    /**
     * Starts a shortcut in the computer control session.
     *
     * @param packageName        the package name of the shortcut publisher.
     * @param shortcutId         the ID of the shortcut to launch.
     * @param options            additional options for launching the activity,
     *                           typically constructed using {@link android.app.ActivityOptions}
     *                           (e.g., via {@link android.app.ActivityOptions#toBundle()}).
     *                           Note that the launch display will be overridden by the session.
     * @param cancellationSignal a {@link CancellationSignal} to cancel the ongoing interaction.
     * @param executor           the {@link Executor} to run the receiver on.
     * @param receiver           the {@link OutcomeReceiver} to receive the result of the
     *                           interaction.
     */
    public void startShortcut(@NonNull String packageName, @NonNull String shortcutId,
            @Nullable Bundle options,
            @Nullable CancellationSignal cancellationSignal,
            @NonNull @CallbackExecutor Executor executor,
            @NonNull OutcomeReceiver<Void, InteractionException> receiver) {
        Objects.requireNonNull(executor);
        Objects.requireNonNull(receiver);
        mSession.startShortcut(packageName, shortcutId, options, cancellationSignal, executor,
                wrapOutcomeReceiver(receiver));
    }

    /**
     * Hand over full control of the automation session to the user.
     *
     * <p>All of the applications currently automated in the session are moved from the session's
     * display to the user's default display. No further automation is possible on these tasks,
     * although the session remains active and new applications may be launched via
     * {@link #startActivity(Intent, Bundle)}</p>
     * @deprecated Instead, use
     * {@link #handOverApplications(CancellationSignal, Executor, OutcomeReceiver)}
     */
    @Deprecated
    public void handOverApplications() {
        mSession.handOverApplications(null, null, null);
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
            @NonNull @CallbackExecutor Executor executor,
            @NonNull OutcomeReceiver<Void, InteractionException> receiver) {
        Objects.requireNonNull(executor);
        Objects.requireNonNull(receiver);
        mSession.handOverApplications(cancellationSignal, executor,
                wrapOutcomeReceiver(receiver));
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
    @Hide
    @Deprecated
    @Nullable
    public Image getScreenshot() {
        return mSession.getScreenshot();
    }

    /**
     * Exception used to indicate how a screenshot request failed.
     */
    public static class ScreenshotException extends Exception {

        /** An unknown error occurred when processing this screenshot request. */
        public static final int ERROR_UNKNOWN =
                android.companion.virtual.computercontrol.ComputerControlSession
                        .ScreenshotException.ERROR_UNKNOWN;

        /** The request to receive a screenshot timed out. */
        public static final int ERROR_TIMEOUT =
                android.companion.virtual.computercontrol.ComputerControlSession
                        .ScreenshotException.ERROR_TIMEOUT;

        /** The request to receive a screenshot was cancelled. */
        public static final int ERROR_CANCELED =
                android.companion.virtual.computercontrol.ComputerControlSession
                        .ScreenshotException.ERROR_CANCELED;

        /** The session is in a state where taking screenshots is prohibited. */
        public static final int ERROR_PROHIBITED =
                android.companion.virtual.computercontrol.ComputerControlSession
                        .ScreenshotException.ERROR_PROHIBITED;

        /** The session encountered an internal error, and the client may try again later. */
        public static final int ERROR_INTERNAL =
                android.companion.virtual.computercontrol.ComputerControlSession
                        .ScreenshotException.ERROR_INTERNAL;

        /** The session encountered a remote error. */
        public static final int ERROR_REMOTE =
                android.companion.virtual.computercontrol.ComputerControlSession
                        .ScreenshotException.ERROR_REMOTE;

        /** A previous request to receive a screenshot is still active. */
        public static final int ERROR_DUPLICATE_REQUEST =
                android.companion.virtual.computercontrol.ComputerControlSession
                        .ScreenshotException.ERROR_DUPLICATE_REQUEST;

        /** The screenshot request was successful, but the screenshot is unchanged. */
        public static final int ERROR_SCREEN_UNCHANGED =
                android.companion.virtual.computercontrol.ComputerControlSession
                        .ScreenshotException.ERROR_SCREEN_UNCHANGED;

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

        @Hide
        public ScreenshotException(@ErrorCode int errorCode) {
            super("errorCode=" + errorCode);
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
     *                or encounters any issues.
     *
     * @see ScreenshotException
     */
    @SuppressLint("SamShouldBeLast")
    public void requestScreenshot(@NonNull @CallbackExecutor Executor executor,
            @NonNull OutcomeReceiver<Image, ScreenshotException> receiver,
            @Nullable CancellationSignal cancellationSignal) {
        mSession.requestScreenshot(executor, new OutcomeReceiver<>() {
                    @Override
                    public void onResult(Image result) {
                        receiver.onResult(result);
                    }

            @Override
            public void onError(
                    @NonNull android.companion.virtual.computercontrol.ComputerControlSession
                            .ScreenshotException error) {
                receiver.onError(new ScreenshotException(error.getErrorCode()));
            }
        }, cancellationSignal);
    }

    /**
     * Requests a snapshot of the current UI structure of the screen asynchronously.
     *
     * @param executor The executor on which the callback will be invoked.
     * @param receiver The outcome receiver callback to be invoked when the snapshot is available
     *                 or encounters any issues.
     * @param cancellationSignal Optional cancellation signal to cancel the request.
     */
    @SuppressLint("SamShouldBeLast")
    public void requestUiSnapshot(@NonNull @CallbackExecutor Executor executor,
            @NonNull OutcomeReceiver<ComputerControlUiSnapshot, ScreenshotException> receiver,
            @Nullable CancellationSignal cancellationSignal) {
        mSession.requestUiSnapshot(executor, new OutcomeReceiver<>() {
            @Override
            public void onResult(android.companion.virtual.computercontrol
                    .ComputerControlUiSnapshot result) {
                receiver.onResult(new ComputerControlUiSnapshot(result));
            }

            @Override
            public void onError(@NonNull android.companion.virtual.computercontrol
                    .ComputerControlSession.ScreenshotException error) {
                receiver.onError(new ScreenshotException(error.getErrorCode()));
            }
        }, cancellationSignal);
    }

    /**
     * Exception used to indicate how an interaction request failed.
     */
    public static class InteractionException extends Exception {

        /** An unknown error occurred when processing this interaction request. */
        public static final int ERROR_UNKNOWN =
                android.companion.virtual.computercontrol.ComputerControlSession
                        .InteractionException.ERROR_UNKNOWN;

        /** The interaction was canceled, as requested by the caller. */
        public static final int ERROR_CANCELED =
                android.companion.virtual.computercontrol.ComputerControlSession
                        .InteractionException.ERROR_CANCELED;

        /** The interaction failed. */
        public static final int ERROR_FAILED =
                android.companion.virtual.computercontrol.ComputerControlSession
                        .InteractionException.ERROR_FAILED;

        /** The interaction was not permitted in the current session state. */
        public static final int ERROR_NOT_PERMITTED =
                android.companion.virtual.computercontrol.ComputerControlSession
                        .InteractionException.ERROR_NOT_PERMITTED;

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

        @Hide
        public InteractionException(@ErrorCode int errorCode) {
            super("errorCode=" + errorCode);
            mErrorCode = errorCode;
        }
    }

    @Nullable
    private OutcomeReceiver<Void, android.companion.virtual.computercontrol
            .ComputerControlSession.InteractionException> wrapOutcomeReceiver(
            @Nullable OutcomeReceiver<Void, InteractionException> receiver) {
        if (receiver == null) {
            return null;
        }
        return new OutcomeReceiver<>() {
            @Override
            public void onResult(Void result) {
                receiver.onResult(null);
            }

            @Override
            public void onError(
                    @NonNull android.companion.virtual.computercontrol.ComputerControlSession
                            .InteractionException error) {
                receiver.onError(new InteractionException(error.getErrorCode()));
            }
        };
    }

    /**
     * Sends a tap event to the computer control session for the given coordinates.
     *
     * @deprecated Instead, use
     * {@link #tap(int, int, CancellationSignal, Executor, OutcomeReceiver)}
     */
    @Hide
    @Deprecated
    public void tap(@IntRange(from = 0) int x, @IntRange(from = 0) int y) {
        mSession.tap(x, y, null, null, null);
    }

    /**
     * Sends a tap event to the computer control session for the given coordinates.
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
            @NonNull @CallbackExecutor Executor executor,
            @NonNull OutcomeReceiver<Void, InteractionException> receiver) {
        mSession.tap(x, y, cancellationSignal, executor, wrapOutcomeReceiver(receiver));
    }

    /**
     * Sends a swipe event to the computer control session for the given coordinates.
     *
     * <p>To avoid misinterpreting the swipe as a fling, the individual touches are throttled, so
     * the entire action will take ~500ms. However, this is done in the background and this method
     * returns immediately.</p>
     *
     * @deprecated Instead, use
     * {@link #swipe(int, int, int, int, CancellationSignal, Executor, OutcomeReceiver)}
     */
    @Hide
    @Deprecated
    public void swipe(
            @IntRange(from = 0) int fromX, @IntRange(from = 0) int fromY,
            @IntRange(from = 0) int toX, @IntRange(from = 0) int toY) {
        mSession.swipe(fromX, fromY, toX, toY, null, null, null);
    }

    /**
     * Sends a swipe event to the computer control session for the given coordinates.
     *
     * <p>To avoid misinterpreting the swipe as a fling, the individual touches are throttled, so
     * the entire action will take ~500ms. However, this is done in the background and this method
     * returns immediately. Any ongoing swipe will be canceled if a new swipe is requested.</p>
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
            @NonNull @CallbackExecutor Executor executor,
            @NonNull OutcomeReceiver<Void, InteractionException> receiver) {
        Objects.requireNonNull(executor);
        Objects.requireNonNull(receiver);
        mSession.swipe(fromX, fromY, toX, toY, cancellationSignal, executor,
                wrapOutcomeReceiver(receiver));
    }

    /**
     * Sends a long press event to the computer control session for the given coordinates.
     *
     * @deprecated Instead, use
     * {@link #longPress(int, int, CancellationSignal, Executor, OutcomeReceiver)}
     */
    @Hide
    @Deprecated
    public void longPress(@IntRange(from = 0) int x, @IntRange(from = 0) int y) {
        mSession.longPress(x, y, null, null, null);
    }

    /**
     * Sends a long press event to the computer control session for the given coordinates.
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
            @NonNull @CallbackExecutor Executor executor,
            @NonNull OutcomeReceiver<Void, InteractionException> receiver) {
        Objects.requireNonNull(executor);
        Objects.requireNonNull(receiver);
        mSession.longPress(x, y, cancellationSignal, executor, wrapOutcomeReceiver(receiver));
    }

    /**
     * Inserts provided text into the currently active text field on the display associated with
     * the {@link ComputerControlSession}.
     *
     * <p> This method expects a text field to be in focus with an active {@link InputConnection}.
     * It inserts text at the current cursor position in the text field and moves the cursor to
     * the end of inserted text. </p>
     *
     * @param text to be inserted
     * @param replaceExisting whether the current text in the text field needs to be overwritten
     * @param commit whether the text should be submitted after insertion
     *
     * @deprecated Instead, use
     * {@link #insertText(String, boolean, boolean, CancellationSignal, Executor, OutcomeReceiver)}
     */
    @Hide
    @Deprecated
    public void insertText(@NonNull String text, boolean replaceExisting, boolean commit) {
        mSession.insertText(text, replaceExisting, commit, null, null, null);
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
            @NonNull @CallbackExecutor Executor executor,
            @NonNull OutcomeReceiver<Void, InteractionException> receiver) {
        Objects.requireNonNull(executor);
        Objects.requireNonNull(receiver);
        mSession.insertText(text, replaceExisting, commit, cancellationSignal, executor,
                wrapOutcomeReceiver(receiver));
    }

    /**
     * Perform provided action on the display associated with the {@link ComputerControlSession}.
     *
     * @deprecated Instead, use
     * {@link #performAction(int, CancellationSignal, Executor, OutcomeReceiver)}
     */
    @Hide
    @Deprecated
    public void performAction(@Action int actionCode) {
        mSession.performAction(actionCode, null, null, null);
    }

    /**
     * Perform provided action on the display associated with the {@link ComputerControlSession}.
     *
     * @param actionCode         the code of the action to perform
     * @param cancellationSignal a {@link CancellationSignal} to cancel the ongoing interaction.
     * @param executor           the {@link Executor} to run the receiver on.
     * @param receiver           the {@link OutcomeReceiver} to receive the result of the
     *                           interaction.
     */
    public void performAction(@Action int actionCode,
            @Nullable CancellationSignal cancellationSignal,
            @NonNull @CallbackExecutor Executor executor,
            @NonNull OutcomeReceiver<Void, InteractionException> receiver) {
        mSession.performAction(actionCode, cancellationSignal, executor,
                wrapOutcomeReceiver(receiver));
    }

    /**
     * Returns A11y information for all windows on the display associated with the
     * {@link ComputerControlSession}, or an empty list if no information is currently available.
     *
     * @deprecated Use {@link #requestUiSnapshot(Executor, OutcomeReceiver, CancellationSignal)}
     *             instead.
     */
    @Hide
    @NonNull
    @Deprecated
    public List<AccessibilityWindowInfo> getAccessibilityWindows() {
        return mSession.getAccessibilityWindows();
    }

    /**
     * Returns an {@link InteractiveMirror} which mirrors this {@link ComputerControlSession}.
     */
    @Hide
    public InteractiveMirror createInteractiveMirror(
            IResultReceiver a11yEmbeddedConnectionReceiver) {
        return mSession.createInteractiveMirror(a11yEmbeddedConnectionReceiver);
    }

    /**
     * Get the size of the session's display.
     */
    @NonNull
    public Size getDisplaySize() {
        return mSession.getDisplaySize();
    }

    /**
     * Sets a {@link StabilityListener} to be notified when the computer control session is
     * potentially stable.
     *
     * @throws IllegalStateException if a listener was previously set.
     */
    public void setStabilityListener(@NonNull @CallbackExecutor Executor executor,
            @NonNull StabilityListener listener) {
        setStabilityListener(Duration.ofMillis(DEFAULT_STABILITY_TIMEOUT_MS), executor, listener);
    }

    /**
     * Sets a {@link StabilityListener} to be notified when the computer control session is
     * potentially stable.
     *
     * @param timeoutMillis timeout (in millis) after which the session would be considered stable,
     *                      upon any action or any framework event
     * @param executor {@link Executor} on which this listener would be invoked
     * @param listener {@link StabilityListener} which would be invoked
     *
     * @throws IllegalStateException if a listener was previously set.
     */
    public void setStabilityListener(@DurationMillisLong long timeoutMillis,
            @NonNull @CallbackExecutor Executor executor, @NonNull StabilityListener listener) {
        setStabilityListener(Duration.ofMillis(timeoutMillis), executor, listener);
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
        mSession.setStabilityListener(duration, executor,
                new android.companion.virtual.computercontrol.ComputerControlSession
                        .StabilityListener() {
                    @Override
                    public void onSessionStable() {
                        listener.onSessionStable();
                    }

                    @Override
                    public void onSessionUnstable(int reason) {
                        listener.onSessionUnstable(reason);
                    }
                });
    }

    /**
     * Clears any {@link StabilityListener} that was previously set using
     * {@link #setStabilityListener(Duration, Executor, StabilityListener)}.
     */
    public void clearStabilityListener() {
        mSession.clearStabilityListener();
    }

    /**
     * Sets a {@link LifecycleCallback} to be notified about the computer control session lifecycle
     * changes.
     *
     * @throws IllegalStateException if a callback was previously set.
     */
    public void setLifecycleCallback(@NonNull @CallbackExecutor Executor executor,
            @NonNull LifecycleCallback callback) {
        Objects.requireNonNull(callback);
        mSession.setLifecycleCallback(executor,
                new android.companion.virtual.computercontrol.ComputerControlSession
                        .LifecycleCallback() {
                    @Override
                    public void onActive() {
                        callback.onActive();
                    }

                    @Override
                    public void onBlocked(@SessionBlockReason int reason,
                            @Nullable String blockingPackage) {
                        callback.onBlocked(reason, blockingPackage);
                    }

                    @Override
                    public void onClosed(@SessionCloseReason int reason) {
                        callback.onClosed(reason);
                    }
                });
    }

    /**
     * Clears any {@link LifecycleCallback} that was previously set using
     * {@link #setLifecycleCallback(Executor, LifecycleCallback)}.
     *
     * @throws IllegalStateException if a callback was not previously set.
     */
    public void clearLifecycleCallback() {
        mSession.clearLifecycleCallback();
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
     * {@link ComputerControlSession.Params.Builder#setNotificationParams(NotificationParams)}
     * instead.
     */
    @Hide
    @Deprecated
    public void attachNotificationInfo(int notificationId, @Nullable String notificationTag) {
        mSession.attachNotificationInfo(notificationId, notificationTag);
    }

    /**
     * Sets the intent launched when the user wants to preview the automation, or null if none.
     *
     * <p>This overrides the intent set in {@link Params.Builder#setPreviewIntent}.
     */
    public void setPreviewIntent(@Nullable PendingIntent previewIntent) {
        mSession.setPreviewIntent(previewIntent);
    }

    /**
     * Notifies the system that the caller is blocked and unable to perform any further
     * interactions in the session, and needs user intervention to unblock the session. If the
     * request is successful, the session will enter the blocked lifecycle state
     * ({@link LifecycleCallback#onBlocked(int, String)}), with
     * {@link #BLOCK_REASON_CALLER_INITIATED}.
     */
    public void notifyBlocked() {
        mSession.notifyBlocked();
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
        mSession.notifySuspend();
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
        return mSession.requestResume();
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
    public void addPackagesForAutomation(@NonNull List<String> packageNames,
            @NonNull @CallbackExecutor Executor executor,
            @NonNull TargetPackagesAdditionCallback callback) {
        Objects.requireNonNull(packageNames);
        Objects.requireNonNull(executor);
        Objects.requireNonNull(callback);
        mSession.addPackagesForAutomation(packageNames, executor,
                new android.companion.virtual.computercontrol.ComputerControlSession
                        .TargetPackagesAdditionCallback() {
                    @Override
                    public void onTargetPackagesAdditionPending(
                            @NonNull IntentSender intentSender) {
                        callback.onTargetPackagesAdditionPending(intentSender);
                    }

                    @Override
                    public void onTargetPackagesAdditionSuccess() {
                        callback.onTargetPackagesAdditionSuccess();
                    }

                    @Override
                    public void onTargetPackagesAdditionFailure(
                            @TargetPackagesAdditionCallback.TargetPackagesAdditionError
                                    int errorCode) {
                        callback.onTargetPackagesAdditionFailure(errorCode);
                    }
                });
    }

    /**
     * Callback for target packages addition operation
     * (e.g. {@link #addPackagesForAutomation(List, Executor, TargetPackagesAdditionCallback)})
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
         * Unknown target packages addition error.
         */
        int ERROR_UNKNOWN =
                android.companion.virtual.computercontrol.ComputerControlSession.ERROR_UNKNOWN;

        /**
         * Error code indicating that the caller does not have permission to perform the operation.
         *
         * <p>This can occur if the user did not approve the addition of new packages, or if the
         * caller does not have a visible non-toast window on any display.</p>
         */
        int ERROR_PERMISSION_DENIED =
                android.companion.virtual.computercontrol.ComputerControlSession
                        .ERROR_PERMISSION_DENIED;

        /**
         * Called when the target packages addition request needs to be approved by the user.
         *
         * @param intentSender an {@link IntentSender} which applications should use to launch
         *   the UI for the user to allow the change.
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

    /**
     * Closes the ComputerControl session and release resources. The session can no longer be used
     * after calling this method.
     */
    @Override
    public void close() {
        mSession.close();
    }

    @Hide
    public void onMirrorInsetsChanged() {
        mSession.onMirrorInsetsChanged();
    }

    /**
     * Parameters for requesting a {@link ComputerControlSession}, using
     * {@link ComputerControlExtensions#requestSession}.
     */
    public static class Params {

        @NonNull private final Context mContext;
        @NonNull private final String mName;
        @NonNull private final List<String> mTargetPackageNames;
        @Nullable private final PendingIntent mPreviewIntent;
        @Nullable private final AppInteractionAttribution mAppInteractionAttribution;
        @Nullable private final byte[] mRemoteDeviceAuthToken;
        @Nullable private final NotificationParams mNotificationParams;

        private Params(
                @NonNull Context context,
                @NonNull String name,
                @NonNull List<String> targetPackageNames,
                @Nullable PendingIntent previewIntent,
                @Nullable AppInteractionAttribution appInteractionAttribution,
                @Nullable byte[] remoteDeviceAuthToken,
                @Nullable NotificationParams notificationParams) {
            mContext = context;
            mName = name;
            mTargetPackageNames = targetPackageNames;
            mPreviewIntent = previewIntent;
            mAppInteractionAttribution = appInteractionAttribution;
            mRemoteDeviceAuthToken = remoteDeviceAuthToken;
            mNotificationParams = notificationParams;
        }

        /**
         * Returns the context used to construct the ComputerControlSession.
         */
        @NonNull
        public Context getContext() {
            return mContext;
        }

        /**
         * Returns the name of the computer control session, only used internally and not shown to
         * the user.
         */
        @NonNull
        public String getName() {
            return mName;
        }

        /**
         * Returns the package names of the applications that may be automated during this session.
         *
         * @see Builder#setTargetPackageNames(List)
         */
        @NonNull
        public List<String> getTargetPackageNames() {
            return mTargetPackageNames;
        }

        /**
         * Returns the intent launched when the user wants to preview the automation, or null if
         * none is set.
         *
         * @see Builder#setPreviewIntent(PendingIntent)
         */
        @Hide
        @Nullable
        public PendingIntent getPreviewIntent() {
            return mPreviewIntent;
        }

        /**
         * Returns the attribution for the app interaction that triggered the creation of this
         * session.
         *
         * @see Builder#setAppInteractionAttribution(AppInteractionAttribution)
         */
        @Nullable
        public AppInteractionAttribution getAppInteractionAttribution() {
            return mAppInteractionAttribution;
        }

        /**
         * Returns the remote device authentication token, or null if none is set.
         *
         * @see Builder#setRemoteDeviceAuthToken(byte[])
         */
        @Nullable
        public byte[] getRemoteDeviceAuthToken() {
            return mRemoteDeviceAuthToken == null ? null : mRemoteDeviceAuthToken.clone();
        }

        /*
         * Returns the notification parameters for this session.
         */
        @Nullable
        public NotificationParams getNotificationParams() {
            return mNotificationParams;
        }

        /**
         * Builder for {@link Params}.
         */
        public static class Builder {
            @NonNull private final Context mContext;
            private String mName;
            private List<String> mTargetPackageNames = Collections.emptyList();
            private PendingIntent mPreviewIntent;
            private AppInteractionAttribution mAppInteractionAttribution;
            private byte[] mRemoteDeviceAuthToken;
            private NotificationParams mNotificationParams;

            /**
             * Create a new Builder.
             */
            public Builder(@NonNull Context context) {
                mContext = context;
            }

            /**
             * Set the name of the session. Only used internally and not shown to users.
             */
            @NonNull
            public Builder setName(@NonNull String name) {
                mName = name;
                return this;
            }

            /**
             * Set the package names of all applications that may be automated during this session.
             *
             * <p>All package names specified in the list must meet the following requirements:
             * <ol>
             *     <li>The package name has a valid launcher Intent.</li>
             *     <li>The package name is not the device permission controller.</li>
             * </ol>
             */
            @NonNull
            public Builder setTargetPackageNames(@NonNull List<String> targetPackageNames) {
                mTargetPackageNames = targetPackageNames;
                return this;
            }

            /**
             * Set an intent launched when the user wants to preview the automation, or null if
             * none.
             */
            @NonNull
            public Builder setPreviewIntent(@Nullable PendingIntent pendingIntent) {
                mPreviewIntent = pendingIntent;
                return this;
            }

            /**
             * Sets the attribution for the app interaction that triggered the creation of this
             * session.
             */
            @NonNull
            public Builder setAppInteractionAttribution(
                    @Nullable AppInteractionAttribution appInteractionAttribution) {
                mAppInteractionAttribution = appInteractionAttribution;
                return this;
            }

            /**
             * Sets the remote device authentication token, obtained via
             * {@link android.security.authenticationpolicy.AuthenticationPolicyManager#createCrossDeviceAuthenticationRequest}
             * on a remote device.
             */
            @NonNull
            public Builder setRemoteDeviceAuthToken(
                    @Nullable byte[] remoteDeviceAuthToken) {
                mRemoteDeviceAuthToken =
                        remoteDeviceAuthToken == null ? null : remoteDeviceAuthToken.clone();
                return this;
            }

            /**
             * Sets the notification parameters for this session.
             *
             * <p>The notification gets posted by the system on behalf of the caller when the
             * session is created. It cannot be dismissed by the user, or canceled by the caller as
             * long as the computer control session isn't closed.
             * However, the caller can update the contents of the notification at any time,
             * by using {@link android.app.NotificationManager#notify}. In fact, callers should
             * re-use the same notification for their own foreground service (if any), to avoid any
             * duplicate notifications.
             *
             * <p>{@link Notification#hasPromotableCharacteristics()} must return {@code true} for
             * the notification that is passed, otherwise {@link IllegalArgumentException} is
             * thrown.
             *
             * @param notificationParams The notification parameters.
             * @return This builder.
             */
            @NonNull
            public Builder setNotificationParams(@Nullable NotificationParams notificationParams) {
                mNotificationParams = notificationParams;
                return this;
            }

            /** Build a computer control session. */
            @NonNull
            public Params build() {
                return new Params(
                        mContext,
                        mName,
                        mTargetPackageNames,
                        mPreviewIntent,
                        mAppInteractionAttribution,
                        mRemoteDeviceAuthToken,
                        mNotificationParams);
            }
        }
    }

    /**
     * Parameters for the notification associated with this session.
     */
    public static final class NotificationParams {
        @NonNull private final Notification mNotification;
        private final int mNotificationId;
        @Nullable private final String mNotificationTag;

        private NotificationParams(@NonNull Notification notification, int notificationId,
                @Nullable String notificationTag) {
            mNotification = notification;
            mNotificationId = notificationId;
            mNotificationTag = notificationTag;
        }

        /**
         * Returns the notification to be posted.
         */
        @NonNull
        public Notification getNotification() {
            return mNotification;
        }

        /**
         * Returns the id of the notification.
         */
        public int getNotificationId() {
            return mNotificationId;
        }

        /**
         * Returns the tag of the notification.
         */
        @Nullable
        public String getNotificationTag() {
            return mNotificationTag;
        }

        /** Builder for {@link NotificationParams}. */
        public static final class Builder {
            @NonNull private final Notification mNotification;
            private final int mNotificationId;
            @Nullable private String mNotificationTag;

            /**
             * @param notification the {@link Notification} associated with this session
             * @param notificationId the identifier for the notification, as per
             * {@link android.app.NotificationManager#notify(String, int, Notification)}
             */
            public Builder(@NonNull Notification notification, int notificationId) {
                mNotification = notification;
                mNotificationId = notificationId;
            }

            /**
             * Sets the optional tag for the notification.
             *
             * @param notificationTag the tag for the notification, as per
             * {@link android.app.NotificationManager#notify(String, int, Notification)}
             */
            @NonNull
            public Builder setNotificationTag(@Nullable String notificationTag) {
                mNotificationTag = notificationTag;
                return this;
            }

            /** Builds the {@link NotificationParams} instance. */
            @NonNull
            public NotificationParams build() {
                return new NotificationParams(mNotification, mNotificationId, mNotificationTag);
            }
        }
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

        /** Called when the session failed to be created. */
        void onSessionCreationFailed(@SessionCreationError int errorCode);

        /**
         * Called when the session has been closed.
         *
         * @deprecated use {@link LifecycleCallback} instead
         * @see ComputerControlSession#setLifecycleCallback(Executor, LifecycleCallback)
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
        default void onSessionUnstable(@UnstableReason int reason) {}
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
         *   <li>Interactions with the session (e.g. {@link #tap(int, int)} are allowed.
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
         *   <li>Interactions with the session (e.g. {@link #tap(int, int)} are NOT allowed.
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
}
