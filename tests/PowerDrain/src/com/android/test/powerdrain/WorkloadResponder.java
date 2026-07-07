/*
 * Copyright (C) 2026 The Android Open Source Project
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

package com.android.test.powerdrain;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.OutcomeReceiver;
import android.util.Log;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Responder that communicates between a given workload and its external controller.
 *
 * <p>After constructing an instance (giving it an object implementing the {@link Workload}
 * interface), call {@link #start}. During cleanup, call {@link #stop}.
 *
 * <p>See the {@link Workload} interface.
 */
public final class WorkloadResponder {
    private final Context mContext;
    private final Workload mWorkload;
    private final IntentFilter mFilter = new IntentFilter();
    private BroadcastReceiver mReceiver;

    private static final String LOG_TAG = "PDWorkloadResponder";

    // TODO: Move these Strings into a library that can be directly shared
    // with the host-side code.
    private static final String PKG_NAME = "com.android.test.powerdrain";
    private static final String COMMAND_PING = PKG_NAME + ".PING";
    private static final String COMMAND_INIT_WORKLOAD = PKG_NAME + ".INIT_WORKLOAD";
    private static final String COMMAND_IS_WORKLOAD_READY = PKG_NAME + ".IS_WORKLOAD_READY";
    private static final String COMMAND_START_WORKLOAD = PKG_NAME + ".START_WORKLOAD";
    private static final String COMMAND_STOP_WORKLOAD = PKG_NAME + ".STOP_WORKLOAD";
    private static final String COMMAND_GET_WORKLOAD_METRICS = PKG_NAME + ".GET_WORKLOAD_METRICS";

    private static final String RESULT_TEST_FAILURE_PREFIX = "PDWR_TEST_FAILURE:";
    private static final String RESULT_NOT_READY = "PDWR_NOT_READY";
    private static final String RESULT_ACK = "PDWR_ACK";

    public WorkloadResponder(Context context, Workload workload) {
        mContext = context;
        mWorkload = workload;
        mFilter.addAction(COMMAND_PING);
        mFilter.addAction(COMMAND_INIT_WORKLOAD);
        mFilter.addAction(COMMAND_IS_WORKLOAD_READY);
        mFilter.addAction(COMMAND_START_WORKLOAD);
        mFilter.addAction(COMMAND_STOP_WORKLOAD);
        mFilter.addAction(COMMAND_GET_WORKLOAD_METRICS);

        // Note we don't register our receiver here, because our class might
        // not be fully initialized yet.
    }

    /**
     * Starts the responder.
     *
     * <p>This should always be paired with a later call to {@link #stop}.
     */
    public void start() {
        if (mReceiver != null) {
            // Make this method idempotent.
            return;
        }
        mReceiver = new HostSideCommandReceiver();
        mContext.registerReceiver(mReceiver, mFilter, Context.RECEIVER_EXPORTED);
    }

    /**
     * Stops the responder.
     *
     * <p>It's recommended to call this from your Activity's {@link android.app.Activity.onDestroy
     * onDestroy} to prevent receiver leaks.
     */
    public void stop() {
        if (mReceiver == null) {
            // Make this method idempotent.
            return;
        }
        mContext.unregisterReceiver(mReceiver);
        mReceiver = null;
    }

    /**
     * {@link android.os.OutcomeReceiver OutcomeReceiver} used by {@link Workload} interface.
     *
     * <p>This only allows for errors with a {@link Workload#TestFailedException}.
     */
    public interface WorkloadOutcomeReceiver<R>
            extends OutcomeReceiver<R, Workload.TestFailedException> {}

    /**
     * Interface the workload needs to implement.
     *
     * <p>All of the methods in this interface are called on the UI/Main thread. As such, they need
     * to run quickly (10s of milliseconds at most), mainly just triggering actions to run in other
     * threads. Even if your app can handle long stalls on the main thread, the {@link
     * com.android.server.am.ActivityManagerService#BROADCAST_FG_TIMEOUT OS timeout} for a broadcast
     * is 10 seconds, and more things need to run during the broadcast than just this method.
     *
     * <p>Given this, we use {@link WorkloadOutcomeReceiver} objects in our API to communicate
     * results asynchronously. Note the methods on those objects may be invoked from any thread in
     * the application.
     *
     * <p>This interface is ignorant of workload specifics, but allows sending specifics via Intent
     * arguments to {@link #init}, and via the response to the {@link WorkloadOutcomeReceiver} given
     * to {@link #start}.
     *
     * <p>These methods are invoked in the order they appear, unless a {@link
     * WorkloadOutcomeReceiver} receives an error. In that case, the next call will jump straight to
     * {@link #cleanup}. Methods are called only once.
     */
    public interface Workload {
        /**
         * Exception thrown indicating something has occurred which should result in the failure of
         * the test.
         *
         * <p>The given {@code errorMessage} will be reported verbatim to the user running the test,
         * so it should be sufficient to explain the issue.
         */
        final class TestFailedException extends Exception {
            public TestFailedException(String errorMessage) {
                super(errorMessage == null ? "[NO ERROR MESSAGE PROVIDED]" : errorMessage);
            }
        }

        /**
         * Triggers asynchronous initialization of resources for the workload.
         *
         * <p>While our {@link #start} will not instantaneously start the workload, since it is
         * triggering other threads, the intention of this {@code init} is to have system resources
         * and such in place on the system so that the workload is ready to launch quickly when
         * invoked. Allocating system resources, obtaining initial data from the disk/network, and
         * other such tasks fit well for this stage.
         *
         * <p>When initialization is done, or if it encounters an error, logic needs to invoke the
         * appropriate method on the given {@code outcomeReceiver}. Unless there is no
         * initialization to be done, or things are already in an error state, the {@code
         * outcomeReceiver} methods should not be invoked directly within the implementation of this
         * method.
         *
         * <p>Note that the result of the {@code outcomeReceiver} is {@code Void}, so {@code
         * onResult(null)} will be used to indicate the end of successful initialization.
         *
         * @param intent The Intent, which may have workload-specific arguments in it provided from
         *     the host-side.
         * @param outcomeReceiver The receiver to invoke upon completion/failure of initialization.
         */
        void init(Intent intent, WorkloadOutcomeReceiver<Void> outcomeReceiver);

        /**
         * Triggers asynchronous start of the workload.
         *
         * <p>This method will not be called until some time after {@link #init} has communicated
         * that initialization has successfully completed.
         *
         * <p>The given {@code outcomeReceiver} should not be given a result until after the logic
         * for {@link #stop} has successfully been completed. It is provided with this method,
         * though, because an error could occur at any point, and should be reported via this
         * object.
         *
         * @param outcomeReceiver The receiver to store for logic to signal workload failure or
         *     eventual workload success.
         */
        void start(WorkloadOutcomeReceiver<String> outcomeReceiver);

        /**
         * Triggers asynchronous stop of the workload and reporting of metrics.
         *
         * <p>After the other threads stop the workload, they should report back metrics (if any)
         * via the result of the {@code outcomeReceiver} given to {@link #start}.
         *
         * <p>This result String is workload-specific result information which the host-side can
         * evaluate. Some workloads have specific information which is useful for assuring the
         * workload did the expected amount/type of work. For example, a workload which displays
         * streaming video may return how much time was spent stalled on the network connection.
         *
         * <p>For workloads with nothing relevant to report, just pass null. It is necessary to
         * invoke {@code onResult()} either way when we're ready to communicate that the workload
         * has successfully stopped.
         *
         * <p>If this information is plentiful and/or structured, it is recommended to store it in a
         * local file, and return the filename from this function, instead of packing all the info
         * into this single string.
         */
        void stop();

        /**
         * Triggers asynchronous clean up.
         *
         * <p>Note that if there's an error, we don't necessarily call all other methods prior to
         * this one. So it is possible for the workload to still be running, or be in some other
         * non-clean state.
         *
         * <p>Like all methods in this interface, this implementation needs to run quickly. Note
         * there is no way to indicate failure at this stage.
         */
        void cleanup();
    }

    private final class HostSideCommandReceiver extends BroadcastReceiver {
        AtomicBoolean mIsInitialized = new AtomicBoolean(false);
        AtomicReference<Workload.TestFailedException> mOutcomeException =
                new AtomicReference<>(null);
        AtomicReference<String> mWorkloadMetrics = new AtomicReference<String>(null);

        WorkloadOutcomeReceiver<Void> mInitOutcomeReceiver =
                new WorkloadOutcomeReceiver<Void>() {
                    @Override
                    public void onResult(Void result) {
                        mIsInitialized.set(true);
                    }

                    @Override
                    public void onError(Workload.TestFailedException exception) {
                        mOutcomeException.set(exception);
                    }
                };

        WorkloadOutcomeReceiver<String> mMetricsOutcomeReceiver =
                new WorkloadOutcomeReceiver<String>() {
                    @Override
                    public void onResult(String result) {
                        if (result == null) {
                            result = "";
                        }
                        mWorkloadMetrics.set(result);
                    }

                    @Override
                    public void onError(Workload.TestFailedException exception) {
                        mOutcomeException.set(exception);
                    }
                };

        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (action == null) {
                Log.w(LOG_TAG, "Got host-side intent with null action");
                return;
            }
            if (!isOrderedBroadcast()) {
                Log.e(LOG_TAG, "Rejecting unordered broadcast action " + action);
                return;
            }
            Log.d(LOG_TAG, "Got host-side action " + action);
            String data = RESULT_ACK;
            boolean needsCleanup = false;
            try {
                if (mOutcomeException.get() != null) {
                    data = RESULT_TEST_FAILURE_PREFIX + mOutcomeException.get().getMessage();
                    needsCleanup = true;
                    mOutcomeException.set(null);
                    return; // skip to 'finally'
                }
                switch (action) {
                    case COMMAND_PING -> { } // Just send back our ACK
                    case COMMAND_INIT_WORKLOAD -> mWorkload.init(intent, mInitOutcomeReceiver);
                    case COMMAND_IS_WORKLOAD_READY -> {
                        if (!mIsInitialized.get()) {
                            data = RESULT_NOT_READY;
                        }
                    }
                    case COMMAND_START_WORKLOAD -> mWorkload.start(mMetricsOutcomeReceiver);
                    case COMMAND_STOP_WORKLOAD -> mWorkload.stop();
                    case COMMAND_GET_WORKLOAD_METRICS -> {
                        String metrics = mWorkloadMetrics.get();
                        if (metrics != null) {
                            data = metrics;
                            needsCleanup = true;
                        } else {
                            data = RESULT_NOT_READY;
                        }
                    }
                    default -> data = RESULT_TEST_FAILURE_PREFIX
                                        + "INTERNAL ERROR: Unexpected action "
                                        + action;
                }
            } catch (Exception e) {
                data = RESULT_TEST_FAILURE_PREFIX + "Unexpected exception: " + e.toString();
                Log.e(LOG_TAG, "Unexpected exception processing " + action, e);
                needsCleanup = true;
            } finally {
                if (needsCleanup) {
                    try {
                        mWorkload.cleanup();
                    } catch (Exception e) {
                        Log.e(LOG_TAG, "Exception trying to cleanup", e);
                    }
                }
                setResultCode(Activity.RESULT_OK);
                setResultData(data);
                Log.i(LOG_TAG, "Responding to " + action + " with " + data);
            }
        }
    }
}
