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
package android.app.appfunctions;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.appfunctions.flags.Flags;
import android.os.IBinder;
import android.os.ICancellationSignal;
import android.os.RemoteException;
import android.util.Log;

import com.android.internal.annotations.GuardedBy;

import java.util.ArrayList;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * A wrapper of IExecuteAppFunctionCallback which swallows the {@link RemoteException}. This
 * callback is intended for one-time use only. Subsequent calls to onResult() or onError() will be
 * ignored.
 */
@Hide
public class SafeOneTimeExecuteAppFunctionCallback {
    private static final String TAG = "SafeOneTimeExecuteApp";
    private final AtomicBoolean mOnResultCalled = new AtomicBoolean(false);
    @NonNull private final IExecuteAppFunctionCallback mCallback;

    private final Object mLock = new Object();

    @GuardedBy("mLock")
    @NonNull private final ArrayList<CompletionCallback> mCompletionCallbacks =
            new ArrayList<>();

    @Nullable private final BeforeCompletionCallback mBeforeCompletionCallback;
    private final AtomicLong mExecutionStartTimeAfterBindMillis = new AtomicLong();
    public SafeOneTimeExecuteAppFunctionCallback(@NonNull IExecuteAppFunctionCallback callback) {
        this(callback, /* beforeCompletionCallback= */ null, /* completionCallback= */ null);
    }
    public SafeOneTimeExecuteAppFunctionCallback(
            @NonNull IExecuteAppFunctionCallback callback,
            @Nullable BeforeCompletionCallback beforeCompletionCallback,
            @Nullable CompletionCallback completionCallback) {
        mCallback = Objects.requireNonNull(callback);
        mBeforeCompletionCallback = beforeCompletionCallback;
        if (completionCallback != null) {
            synchronized (mLock) {
                mCompletionCallbacks.add(completionCallback);
            }
        }
    }
    /** Invoke wrapped callback with the result. */
    public void onResult(@NonNull ExecuteAppFunctionResponse result) {
        if (!mOnResultCalled.compareAndSet(false, true)) {
            Log.w(TAG, "Ignore subsequent calls to onResult/onError()");
            return;
        }
        try {
            if (mBeforeCompletionCallback != null) {
                mBeforeCompletionCallback.beforeOnSuccess(result);
            }
            mCallback.onSuccess(result);
            runCompletionCallbacksForSuccess(result);
        } catch (RemoteException ex) {
            Log.w(TAG, "Failed to invoke the callback", ex);
        } finally {
            if (Flags.cancelExecutionOnCallerDeath()) {
                runCleanUpCallbacks();
            }
        }
    }
    /** Invoke wrapped callback with the error. */
    public void onError(@NonNull AppFunctionException error) {
        if (!mOnResultCalled.compareAndSet(false, true)) {
            Log.w(TAG, "Ignore subsequent calls to onResult/onError()");
            return;
        }
        try {
            mCallback.onError(error);
            runCompletionCallbacksForError(error);
        } catch (RemoteException ex) {
            Log.w(TAG, "Failed to invoke the callback", ex);
        } finally {
            if (Flags.cancelExecutionOnCallerDeath()) {
                runCleanUpCallbacks();
            }
        }
    }
    private void runCompletionCallbacksForSuccess(@NonNull ExecuteAppFunctionResponse result) {
        synchronized (mLock) {
            for (CompletionCallback completionCallback : mCompletionCallbacks) {
                try {
                    completionCallback.finalizeOnSuccess(
                            result, mExecutionStartTimeAfterBindMillis.get());
                } catch (Exception e) {
                    Log.w(TAG, "Error executing finalizeOnSuccess completion callback", e);
                }
            }
        }
    }
    private void runCompletionCallbacksForError(@NonNull AppFunctionException error) {
        synchronized (mLock) {
            for (CompletionCallback completionCallback : mCompletionCallbacks) {
                try {
                    completionCallback.finalizeOnError(
                            error, mExecutionStartTimeAfterBindMillis.get());
                } catch (Exception e) {
                    Log.w(TAG, "Error executing finalizeOnError completion callback", e);
                }
            }
        }
    }
    private void runCleanUpCallbacks() {
        synchronized (mLock) {
            for (CompletionCallback completionCallback : mCompletionCallbacks) {
                try {
                    completionCallback.onCleanUp();
                } catch (Exception e) {
                    Log.w(TAG, "Error executing onCleanUp completion callback", e);
                }
            }
        }
    }
    /**
     * Disables this callback. Subsequent calls to {@link #onResult(ExecuteAppFunctionResponse)} or
     * {@link #onError(AppFunctionException)} will be ignored.
     */
    public void disable() {
        mOnResultCalled.set(true);
    }
    /**
     * Sets the execution start time of the request. Used to calculate the overhead latency of
     * requests.
     */
    public void setExecutionStartTimeAfterBindMillis(long executionStartTimeAfterBindMillis) {
        if (!mExecutionStartTimeAfterBindMillis.compareAndSet(
                0, executionStartTimeAfterBindMillis)) {
            Log.w(TAG, "Ignore subsequent calls to setExecutionStartTimeAfterBindMillis()");
        }
    }
    /**
     * Creates an {@link IExecuteAppFunctionCallback} that delegates its calls to the {@link
     * #onResult(ExecuteAppFunctionResponse)} and {@link #onError(AppFunctionException)} methods of
     * this {@code SafeOneTimeExecuteAppFunctionCallback} instance.
     *
     * @return A new {@link IExecuteAppFunctionCallback} instance that wraps this callback.
     */
    public IExecuteAppFunctionCallback wrapToExecutionCallback() {
        return new IExecuteAppFunctionCallback.Stub() {
            @Override
            public void onSuccess(ExecuteAppFunctionResponse response) throws RemoteException {
                SafeOneTimeExecuteAppFunctionCallback.this.onResult(response);
            }

            @Override
            public void onError(AppFunctionException error) throws RemoteException {
                SafeOneTimeExecuteAppFunctionCallback.this.onError(error);
            }
        };
    }

    /**
     * Attaches a death recipient to the passed binder, propagates error if binder dies.
     *
     * @param binder Binder to attach listener to
     * @throws RemoteException in case passed binder already died
     */
    public void attachOnDeathListener(IBinder binder) throws RemoteException {
        IBinder.DeathRecipient listener =
                (IBinder.DeathRecipient)
                        () ->
                                onError(
                                        new AppFunctionException(
                                                AppFunctionException.ERROR_APP_UNKNOWN_ERROR,
                                                "Remote process has gone away"));
        binder.linkToDeath(listener, 0);
        if (Flags.cancelExecutionOnCallerDeath()) {
            synchronized (mLock) {
                mCompletionCallbacks.add(
                        new CompletionCallback() {
                            @Override
                            public void finalizeOnSuccess(
                                    @NonNull ExecuteAppFunctionResponse result,
                                    long executionStartTimeMillis) {}

                            @Override
                            public void finalizeOnError(
                                    @NonNull AppFunctionException error,
                                    long executionStartTimeMillis) {}

                            @Override
                            public void onCleanUp() {
                                try {
                                    binder.unlinkToDeath(listener, 0);
                                } catch (Exception e) {
                                    Log.w(TAG, "Failed to unlink death recipient", e);
                                }
                            }
                        });
            }
        } else {
            synchronized (mLock) {
                mCompletionCallbacks.add(
                        new CompletionCallback() {
                            @Override
                            public void finalizeOnSuccess(
                                    @NonNull ExecuteAppFunctionResponse result,
                                    long executionStartTimeMillis) {
                                try {
                                    binder.unlinkToDeath(listener, 0);
                                } catch (Exception e) {
                                    Log.w(TAG, "Failed to unlink death recipient", e);
                                }
                            }

                            @Override
                            public void finalizeOnError(
                                    @NonNull AppFunctionException error,
                                    long executionStartTimeMillis) {
                                try {
                                    binder.unlinkToDeath(listener, 0);
                                } catch (Exception e) {
                                    Log.w(TAG, "Failed to unlink death recipient", e);
                                }
                            }
                        });
            }
        }
    }
    /**
     * Attaches a death recipient to the caller binder to cancel execution if the caller dies.
     *
     * @param callerBinder Binder of the caller process
     * @param cancellationTransport Transport to cancel when the caller process dies
     * @throws RemoteException if callerBinder is already dead
     */
    public void attachCallerOnDeathListener(
            @NonNull IBinder callerBinder,
            @NonNull ICancellationSignal cancellationTransport) throws RemoteException {
        IBinder.DeathRecipient listener =
                () -> {
                    Log.w(TAG, "Caller process died. Cancelling AppFunction.");
                    try {
                        cancellationTransport.cancel();
                    } catch (Exception e) {
                        Log.e(TAG, "Failed to cancel AppFunction execution on caller death.", e);
                    }
                };
        callerBinder.linkToDeath(listener, 0);
        synchronized (mLock) {
            mCompletionCallbacks.add(
                    new CompletionCallback() {
                        @Override
                        public void finalizeOnSuccess(
                                @NonNull ExecuteAppFunctionResponse result,
                                long executionStartTimeMillis) {}

                        @Override
                        public void finalizeOnError(
                                @NonNull AppFunctionException error,
                                long executionStartTimeMillis) {}

                        @Override
                        public void onCleanUp() {
                            try {
                                callerBinder.unlinkToDeath(listener, 0);
                            } catch (Exception e) {
                                Log.w(TAG, "Failed to unlink death recipient", e);
                            }
                        }
                    });
        }
    }
    /**
     * Provides a hook to execute additional actions after the {@link IExecuteAppFunctionCallback}
     * has been invoked.
     */
    public interface CompletionCallback {
        /** Called after {@link IExecuteAppFunctionCallback#onSuccess}. */
        void finalizeOnSuccess(
                @NonNull ExecuteAppFunctionResponse result, long executionStartTimeMillis);

        /** Called after {@link IExecuteAppFunctionCallback#onError}. */
        void finalizeOnError(@NonNull AppFunctionException error, long executionStartTimeMillis);

        /**
         * Called after dispatching the result or error, regardless of whether the IPC
         * was successful or threw an exception.
         */
        default void onCleanUp() {}
    }

    /**
     * Provides a hook to execute additional actions before the {@link IExecuteAppFunctionCallback}
     * has been invoked.
     */
    public interface BeforeCompletionCallback {
        /**
         * Called before {@link IExecuteAppFunctionCallback#onSuccess(ExecuteAppFunctionResponse)}
         * is invoked.
         *
         * @param result The result that will be passed to the main callback.
         */
        void beforeOnSuccess(@NonNull ExecuteAppFunctionResponse result);
    }
}
