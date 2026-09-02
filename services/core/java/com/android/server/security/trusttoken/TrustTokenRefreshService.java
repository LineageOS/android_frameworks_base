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

package com.android.server.security.trusttoken;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.os.Build;
import android.os.CancellationSignal;
import android.os.OutcomeReceiver;
import android.util.Slog;

import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.os.Clock;
import com.android.server.LocalServices;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

// TODO(b/418280383): figure out a way to test this. It's not reliable to use a real JobScheduler.
// It's prohibited to mock SDK. Robolectric JobScheduler doesn't support JobScheduler.forNamespace,
// nor does it actually executes the job.
public class TrustTokenRefreshService extends JobService {
    private static final String TAG = "TrustTokenRefreshService";
    private static final boolean DEBUG = Build.isDebuggable();

    private static final String NAMESPACE = "trust_token";
    static final ComponentName REFRESH_SERVICE_COMPONENT =
            new ComponentName("android", TrustTokenRefreshService.class.getName());
    @VisibleForTesting static final int REGULAR_REFRESH_JOB_ID = 1;
    @VisibleForTesting static final int URGENT_REFRESH_JOB_ID = 2;
    @VisibleForTesting static final int LOW_INVENTORY_REFRESH_JOB_ID = 3;
    @VisibleForTesting static final int ADAPTIVE_REFRESH_JOB_ID = 4;

    @NonNull private ExecutorService mExecutorService;
    @NonNull private TrustTokenManagerInternal mInternal;
    @Nullable private TrustTokenProvider mProvider;
    private final HashMap<Integer, CancellationSignal> mCancellations = new HashMap<>();

    @Override
    public void onCreate() {
        var internal = LocalServices.getService(TrustTokenManagerInternal.class);
        Context context = getBaseContext();
        ComponentName providerComponent = TrustTokenProvider.getServiceProvider(context);
        TrustTokenProvider provider = null;
        if (providerComponent != null) {
            provider = new TrustTokenProvider(context, mExecutorService, providerComponent);
        } else {
            Slog.e(TAG, "no TrustTokenProvider found");
        }
        onCreate(internal, provider);
    }

    // For unit test.
    void onCreate(TrustTokenManagerInternal internal, TrustTokenProvider provider) {
        super.onCreate();
        mExecutorService = Executors.newSingleThreadExecutor(JobHelper.getThreadFactory(TAG));
        mInternal = internal;
        mProvider = provider;
    }

    @Override
    public void onDestroy() {
        mExecutorService.shutdown();
    }

    @Override
    public void onNetworkChanged(JobParameters params) {
        // It's required to override this method.
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        Slog.i(TAG, "Starting TrustToken refresh job, ID: " + params.getJobId());
        var startLogger = new MetricsLogger.RefreshTokenStarted();
        var finishLogger = new MetricsLogger.RefreshTokenFinished();
        if (params.getJobId() == URGENT_REFRESH_JOB_ID) {
            startLogger.setRefreshType(startLogger.REFRESH_TYPE_URGENT);
            finishLogger.setRefreshType(finishLogger.REFRESH_TYPE_URGENT);
        } else if (params.getJobId() == REGULAR_REFRESH_JOB_ID) {
            startLogger.setRefreshType(startLogger.REFRESH_TYPE_REGULAR);
            finishLogger.setRefreshType(finishLogger.REFRESH_TYPE_REGULAR);
        } else if (params.getJobId() == LOW_INVENTORY_REFRESH_JOB_ID) {
            startLogger.setRefreshType(startLogger.REFRESH_TYPE_LOW_INVENTORY);
            finishLogger.setRefreshType(finishLogger.REFRESH_TYPE_LOW_INVENTORY);
        }
        startLogger.log();
        if (mProvider == null) {
            Slog.e(TAG, "No TrustTokenProvider found");
            finishLogger.setOutcome(finishLogger.OUTCOME_PROVIDER_UNAVAILABLE).log();
            return false;
        }
        mExecutorService.execute(
                () -> {
                    var cancellation = new CancellationSignal();
                    synchronized (mCancellations) {
                        mCancellations.put(params.getJobId(), cancellation);
                    }
                    var callback =
                            new OutcomeReceiver<Void, Throwable>() {
                                @Override
                                public void onResult(Void unused) {
                                    finishLogger.setOutcome(finishLogger.OUTCOME_SUCCESS).log();
                                    jobFinished(params, /* wantsReschedule= */ false);
                                }

                                @Override
                                public void onError(Throwable throwable) {
                                    Slog.e(TAG, "Failed to refresh tokens: " + throwable);
                                    if (throwable instanceof TrustTokenProvider.ProviderError) {
                                        finishLogger
                                                .setOutcome(finishLogger.OUTCOME_SERVER_ERROR)
                                                .setServerErrorCode(
                                                        ((TrustTokenProvider.ProviderError)
                                                                        throwable)
                                                                .getCode())
                                                .log();
                                    } else {
                                        finishLogger
                                                .setOutcome(finishLogger.OUTCOME_SERVICE_ERROR)
                                                .log();
                                    }
                                    // Only retry the periodical refresh job. The one off refreshes
                                    // will be triggered again by the client if it's still
                                    // necessary.
                                    jobFinished(
                                            params,
                                            /* wantsReschedule= */ params.getJobId()
                                                    == REGULAR_REFRESH_JOB_ID);
                                }
                            };
                    if (android.security.Flags.talismanAdaptiveRefill()
                            && (params.getJobId() == REGULAR_REFRESH_JOB_ID
                                    || params.getJobId() == ADAPTIVE_REFRESH_JOB_ID)) {
                        mInternal.adaptiveRefillTokens(mProvider, cancellation, callback);
                    } else {
                        int num = switch (params.getJobId()) {
                            case URGENT_REFRESH_JOB_ID -> 50;
                            case REGULAR_REFRESH_JOB_ID -> 400;
                            case LOW_INVENTORY_REFRESH_JOB_ID -> 50;
                            default -> 0;
                        };
                        mInternal.refillTokens(mProvider, num, cancellation, callback);
                    }
                });
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        Slog.i(
                TAG,
                "Stopping TrustToken refresh job, job ID: "
                        + params.getJobId()
                        + ", reason: "
                        + params.getStopReason());
        synchronized (mCancellations) {
            for (CancellationSignal cancellation : mCancellations.values()) {
                try {
                    cancellation.cancel();
                } catch (Exception e) {
                    if (DEBUG) {
                        throw e;
                    }
                    Slog.e(TAG, "Error while cancelling requests: ", e);
                    // The exception is logged and swallowed here to
                    // avoid the system server crashing.
                }
            }
            mCancellations.clear();
        }
        return true;
    }

    static class Scheduler {
        private static final Duration URGENT_REFILL_MINIMUM_INTERVAL = Duration.ofMinutes(5);
        private static final Duration LOW_INVENTORY_REFILL_MINIMUM_INTERVAL =
                Duration.ofMinutes(30);
        private static final Duration ADAPTIVE_REFILL_MINIMUM_INTERVAL = Duration.ofMinutes(30);

        private final JobScheduler mJobScheduler;
        private final Clock mClock;

        private final AtomicReference<Instant> mLastUrgentRefill =
                new AtomicReference(Instant.EPOCH);
        private final AtomicReference<Instant> mLastLowInventoryRefill =
                new AtomicReference(Instant.EPOCH);
        private final AtomicReference<Instant> mLastAdaptiveRefill =
                new AtomicReference(Instant.EPOCH);
        private final boolean mThrottleRefill = android.security.Flags.talismanThrottleRefill();

        Scheduler(Context context, Clock clock) {
            mJobScheduler = context.getSystemService(JobScheduler.class).forNamespace(NAMESPACE);
            mClock = clock;
        }

        void scheduleRegularRefresh() {
            if (mJobScheduler.getPendingJob(REGULAR_REFRESH_JOB_ID) != null) {
                Slog.i(TAG, "A regular refresh job already exists. Do nothing.");
                return;
            }
            JobInfo.Builder jobInfo =
                    new JobInfo.Builder(REGULAR_REFRESH_JOB_ID, REFRESH_SERVICE_COMPONENT)
                            .setPeriodic(
                                    Duration.ofDays(1).toMillis(), Duration.ofHours(4).toMillis())
                            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                            .setRequiresDeviceIdle(true)
                            .setRequiresCharging(true)
                            .setPersisted(true);
            if (mJobScheduler.schedule(jobInfo.build()) == JobScheduler.RESULT_SUCCESS) {
                Slog.i(TAG, "Regular trust token refresh scheduled.");
            } else {
                Slog.e(TAG, "Regular trust token refresh failed to schedule.");
            }
        }

        void scheduleUrgentRefresh() {
            // TODO(b/418280383): verify this can be scheduled quick enough.
            if (mJobScheduler.getPendingJob(URGENT_REFRESH_JOB_ID) != null) {
                // Do nothing if an one off refresh job already exists.
                Slog.i(TAG, "An urgent trust token refresh is already enqueued. Do nothing.");
                return;
            }
            if (mThrottleRefill) {
                Instant now = Instant.ofEpochMilli(mClock.currentTimeMillis());
                Instant lastRefill = mLastUrgentRefill.get();
                if (lastRefill.isBefore(now)
                        && lastRefill.plus(URGENT_REFILL_MINIMUM_INTERVAL).isAfter(now)) {
                    Slog.w(
                            TAG,
                            "Urgent refill throttled, last refill at "
                                    + lastRefill
                                    + ", now is "
                                    + now);
                    return;
                }
            }
            JobInfo.Builder jobInfo =
                    new JobInfo.Builder(URGENT_REFRESH_JOB_ID, REFRESH_SERVICE_COMPONENT)
                            .setExpedited(true)
                            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                            // Refresh even when the phone is on battery
                            .setRequiresCharging(false);
            if (mJobScheduler.schedule(jobInfo.build()) == JobScheduler.RESULT_SUCCESS) {
                if (mThrottleRefill) {
                    mLastUrgentRefill.set(Instant.ofEpochMilli(mClock.currentTimeMillis()));
                }
                Slog.i(TAG, "Urgent trust token refresh scheduled.");
            } else {
                Slog.e(TAG, "Urgent trust token refresh failed to schedule.");
            }
        }

        @VisibleForTesting
        void setLastUrgentRefill(Instant instant) {
            mLastUrgentRefill.set(instant);
        }

        void scheduleLowInventoryRefresh() {
            if (mJobScheduler.getPendingJob(LOW_INVENTORY_REFRESH_JOB_ID) != null) {
                // Do nothing if a low inventory refresh job already exists.
                Slog.i(
                        TAG,
                        "An low inventory trust token refresh is already enqueued. Do nothing.");
                return;
            }
            if (mThrottleRefill) {
                Instant now = Instant.ofEpochMilli(mClock.currentTimeMillis());
                Instant lastRefill = mLastLowInventoryRefill.get();
                if (lastRefill.isBefore(now)
                        && lastRefill.plus(LOW_INVENTORY_REFILL_MINIMUM_INTERVAL).isAfter(now)) {
                    Slog.w(
                            TAG,
                            "Urgent refill throttled, last refill at "
                                    + lastRefill
                                    + ", now is "
                                    + now);
                    return;
                }
            }
            JobInfo.Builder jobInfo =
                    new JobInfo.Builder(LOW_INVENTORY_REFRESH_JOB_ID, REFRESH_SERVICE_COMPONENT)
                            .setRequiresDeviceIdle(true)
                            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                            // The low inventory refresh should run on battery to avoid the need for
                            // an urgent refresh.
                            .setRequiresCharging(false);
            if (!mThrottleRefill) {
                // Sets a minimum latency as a way of throttling.
                jobInfo.setMinimumLatency(Duration.ofMinutes(5).toMillis());
            }
            if (mJobScheduler.schedule(jobInfo.build()) == JobScheduler.RESULT_SUCCESS) {
                if (mThrottleRefill) {
                    mLastLowInventoryRefill.set(Instant.ofEpochMilli(mClock.currentTimeMillis()));
                }
                Slog.i(TAG, "Low inventory trust token refresh scheduled.");
            } else {
                Slog.e(TAG, "Low inventory trust token refresh failed to schedule.");
            }
        }

        @VisibleForTesting
        void setLastLowInventoryRefill(Instant instant) {
            mLastLowInventoryRefill.set(instant);
        }

        @VisibleForTesting
        void setLastAdaptiveRefill(Instant instant) {
            mLastAdaptiveRefill.set(instant);
        }

        void scheduleAdaptiveRefresh() {
            if (mJobScheduler.getPendingJob(ADAPTIVE_REFRESH_JOB_ID) != null) {
                Slog.i(TAG, "A regular refresh job already exists. Do nothing.");
                return;
            }
            Instant now = Instant.ofEpochMilli(mClock.currentTimeMillis());
            Instant lastRefill = mLastAdaptiveRefill.get();
            if (lastRefill.isBefore(now)
                    && lastRefill.plus(ADAPTIVE_REFILL_MINIMUM_INTERVAL).isAfter(now)) {
                Slog.w(
                        TAG,
                        "Adaptive refill throttled, last refill at "
                                + lastRefill
                                + ", now is "
                                + now);
                return;
            }
            JobInfo.Builder jobInfo =
                    new JobInfo.Builder(ADAPTIVE_REFRESH_JOB_ID, REFRESH_SERVICE_COMPONENT)
                            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                            .setRequiresDeviceIdle(true)
                            .setRequiresCharging(true)
                            .setPersisted(true);
            if (mJobScheduler.schedule(jobInfo.build()) == JobScheduler.RESULT_SUCCESS) {
                mLastAdaptiveRefill.set(Instant.ofEpochMilli(mClock.currentTimeMillis()));
                Slog.i(TAG, "Adaptive trust token refresh scheduled.");
            } else {
                Slog.e(TAG, "Adaptive trust token refresh failed to schedule.");
            }
        }
    }
}
