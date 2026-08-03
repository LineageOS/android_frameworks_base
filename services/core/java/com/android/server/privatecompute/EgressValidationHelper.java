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

package com.android.server.privatecompute;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SuppressLint;
import android.annotation.UserIdInt;
import android.annotation.WorkerThread;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.app.privatecompute.AssistantQueryRequest;
import android.app.privatecompute.AssistantQueryResponse;
import android.app.privatecompute.EgressRequest;
import android.app.privatecompute.EgressResponse;
import android.app.privatecompute.PccSandboxManager;
import android.content.ComponentName;
import android.content.Context;
import android.service.personalcontext.hint.ContextHint;
import android.sysprop.PccProperties;
import android.util.Log;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.os.BackgroundThread;
import com.android.server.LocalServices;
import com.android.server.privatecompute.AssistantQueryEgressValidationProcessor.SessionInfo;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

/**
 * Service that tracks hint counts in-memory, manages active agent sessions,
 * and validates session integrity during data egress from the PCC sandbox.
 * It also supports auditing egress requests/responses and automatically
 * clears expired sessions (older than 24 hours).
 *
 * <p>The core validation and auditing logic is delegated to an egress validation processor,
 * while this service acts as an orchestrator managing the lifecycle, concurrency (executor),
 * and shared state.
 *
 * <p>To prevent memory bloat in system_server, if the total in-memory hint count
 * across all active sessions combined exceeds 500, the hint payloads of the session
 * triggering the limit are flushed to a local SQLite database, while the validation
 * state (the count) remains strictly in memory for maximum performance.
 *
 * <p>All operations are strictly scoped by a combined "userId:sessionId" string
 * (scopedSessionId) to enforce user isolation with maximum simplicity and performance.
 * Egress validation ('validateSession') remains a 100% pure, non-blocking in-memory
 * operation under all conditions.
 *
 * <p>To recover cleanly from any past system crashes and prevent database bloat,
 * the database is completely cleared asynchronously during service startup.
 */
public final class EgressValidationHelper implements EgressValidationHelperInternal {
    private static final String TAG = "EgressValidationHelper";
    private static final long CLEANUP_INTERVAL_HOURS = 12;
    private static final String JOB_NAMESPACE =
            "com.android.server.privatecompute.egress_validation";
    private static final int CLEANUP_JOB_ID = 1;

    private final Context mContext;
    private final Object mDbLock = new Object();

    private final Executor mBackgroundExecutor;

    final Injector mInjector;

    private final EgressAuditLogger mAuditLogger;
    private final AssistantQueryEgressValidationProcessor mEgressValidationProcessor;

    @GuardedBy("mDbLock")
    @Nullable
    private EgressValidationDatabase mDatabase;

    /**
     * Constructs a new {@link EgressValidationHelper}.
     *
     * @param context The system {@link Context}.
     */
    public EgressValidationHelper(final Context context) {
        this(context, new Injector(), BackgroundThread.getExecutor());
    }

    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
    EgressValidationHelper(final Context context, final Injector injector,
            final Executor backgroundExecutor) {
        mContext = context;
        mInjector = injector;
        mBackgroundExecutor = backgroundExecutor;
        mAuditLogger = new EgressAuditLogger(this);
        mEgressValidationProcessor = mInjector.getEgressValidationProcessor(
                this, mAuditLogger, mBackgroundExecutor);
    }

    /**
     * Publishes the {@link EgressValidationHelperInternal} local service
     * and triggers an asynchronous task to clear the local SQLite database
     * to recover from any potential past crashes.
     */
    public void start() {
        LocalServices.addService(EgressValidationHelperInternal.class, this);

        // Wipe the database on startup asynchronously to recover from any past crashes
        mBackgroundExecutor.execute(() -> {
            EgressValidationDatabase db = getDatabase();
            if (db != null) {
                db.clearAllTables();
                Log.d(TAG, "Successfully pruned all data from SQLite DB on startup.");
            }
        });
    }



    @SuppressLint("JobSchedulerService")
    @SuppressWarnings("AndroidFrameworkRequiresPermission")
    void scheduleCleanupJob() {
        final JobScheduler jobScheduler = mContext.getSystemService(JobScheduler.class);
        if (jobScheduler == null) {
            Log.w(TAG, "JobScheduler not available");
            return;
        }

        final JobScheduler namespacedScheduler = jobScheduler.forNamespace(JOB_NAMESPACE);

        if (namespacedScheduler.getPendingJob(CLEANUP_JOB_ID) != null) {
            Log.d(TAG, "Cleanup job already scheduled, skipping rescheduling.");
            return;
        }

        final ComponentName componentName = new ComponentName(mContext,
                EgressValidationCleanupJobService.class);
        final JobInfo jobInfo = new JobInfo.Builder(CLEANUP_JOB_ID, componentName)
                .setPeriodic(TimeUnit.HOURS.toMillis(CLEANUP_INTERVAL_HOURS))
                .setRequiresCharging(true)
                .setRequiresDeviceIdle(true)
                .setPersisted(true)
                .build();

        final int result = namespacedScheduler.schedule(jobInfo);
        if (result == JobScheduler.RESULT_SUCCESS) {
            Log.d(TAG, "Cleanup job scheduled successfully.");
        } else {
            Log.w(TAG, "Failed to schedule cleanup job.");
        }
    }

    @Nullable
    EgressValidationDatabase getDatabase() {
        synchronized (mDbLock) {
            if (mDatabase == null) {
                mDatabase = mInjector.getDatabase(mContext);
            }
            return mDatabase;
        }
    }

    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
    @WorkerThread
    void onPruneStaleData() {
        mEgressValidationProcessor.pruneStaleData();
    }

    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PRIVATE)
    Map<String, SessionInfo> getActiveSessionsForTesting() {
        return mEgressValidationProcessor.getActiveSessionsForTesting();
    }

    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PRIVATE)
    int getTotalInMemoryHintsForTesting() {
        return mEgressValidationProcessor.getTotalInMemoryHintsForTesting();
    }

    /**
     * Starts a new egress session by generating a random UUID.
     * Does not store the session ID locally.
     */
    @NonNull
    @Override
    public String startSession() {
        String sessionId = UUID.randomUUID().toString();
        Log.d(TAG, "Generated new session ID: " + sessionId);
        return sessionId;
    }

    // Delegates streaming logic to the processor.
    @Override
    public boolean streamHints(
            @UserIdInt final int userId,
            @NonNull final String sessionId,
            @NonNull final List<ContextHint> hints) {
        if (sessionId == null || hints == null) {
            Log.w(TAG, "streamHints: Null parameters provided");
            return false;
        }

        return mEgressValidationProcessor.onStreamHints(userId, sessionId, hints);
    }

    @Override
    public void onEgressSuccess(
            @UserIdInt final int userId,
            final int callingUid,
            final int targetUid,
            @NonNull final String packageName,
            @NonNull final EgressRequest<?> request) {
        if (request == null) {
            Log.w(TAG, "onEgressSuccess: request is null");
            return;
        }
        if (request instanceof AssistantQueryRequest) {
            mEgressValidationProcessor.onEgressSuccess(
                    userId, callingUid, targetUid, packageName, (AssistantQueryRequest) request);
        } else {
            Log.w(TAG, "onEgressSuccess: Unsupported request type: "
                    + request.getClass().getName());
        }
    }

    @Override
    public void onQueryResponseReceived(
            @UserIdInt final int userId,
            final int callingUid,
            final int targetUid,
            @NonNull final String packageName,
            @NonNull final EgressRequest<?> request,
            @NonNull final EgressResponse response) {
        if (request == null || response == null) {
            Log.w(TAG, "onQueryResponseReceived: Null parameters provided");
            return;
        }
        if (request instanceof AssistantQueryRequest
                && response instanceof AssistantQueryResponse) {
            mEgressValidationProcessor.onQueryResponseReceived(
                    userId, callingUid, targetUid, packageName,
                    (AssistantQueryRequest) request,
                    (AssistantQueryResponse) response);
        } else {
            Log.w(TAG, "onQueryResponseReceived: Unsupported request/response types: "
                    + request.getClass().getName() + ", " + response.getClass().getName());
        }
    }

    @Override
    public void endSession(@UserIdInt final int userId, @NonNull final String sessionId) {
        if (sessionId == null) {
            Log.w(TAG, "endSession: Null parameters provided");
            return;
        }
        mEgressValidationProcessor.onEndSession(userId, sessionId);
    }

    @Override
    public boolean validateSession(
            @UserIdInt final int userId,
            @NonNull final String sessionId) {
        if (sessionId == null) {
            Log.w(TAG, "validateSession: sessionId is null");
            return false;
        }
        return mEgressValidationProcessor.onValidateSession(userId, sessionId);
    }

    /**
     * Injector class for dependency injection, allowing mocking of internal
     * components (like database and processors) in unit tests.
     */
    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
    public static class Injector {
        PccSandboxManagerInternal getPccSandboxManagerInternal() {
            return LocalServices.getService(PccSandboxManagerInternal.class);
        }

        boolean auditModeEnabled() {
            return PccProperties.audit_mode_enabled().orElse(false);
        }

        int getAuditModeStatus() {
            return PccProperties.audit_mode_status()
                    .map(status -> switch (status) {
                        case OFF -> PccSandboxManager.STATUS_OFF;
                        case LIMITED -> PccSandboxManager.STATUS_LIMITED;
                        case ALL -> PccSandboxManager.STATUS_ALL;
                        default -> PccSandboxManager.STATUS_LIMITED;
                    })
                    .orElse(PccSandboxManager.STATUS_LIMITED);
        }

        EgressValidationDatabase getDatabase(Context context) {
            return new EgressValidationDatabase(context);
        }

        AssistantQueryEgressValidationProcessor getEgressValidationProcessor(
                EgressValidationHelper egressValidationHelper,
                EgressAuditLogger auditLogger,
                Executor executor) {
            return new AssistantQueryEgressValidationProcessor(
                    egressValidationHelper, auditLogger, executor);
        }
    }

    /**
     * JobService to perform periodic cleanup of stale egress validation data.
     */
    public static final class EgressValidationCleanupJobService extends JobService {
        @Override
        public boolean onStartJob(JobParameters params) {
            Log.d(TAG, "Periodic cleanup job started.");
            final EgressValidationHelperInternal localService =
                    LocalServices.getService(EgressValidationHelperInternal.class);
            if (localService instanceof EgressValidationHelper) {
                final EgressValidationHelper helper =
                        (EgressValidationHelper) localService;
                BackgroundThread.getExecutor().execute(() -> {
                    helper.onPruneStaleData();
                    jobFinished(params, false);
                    Log.d(TAG, "Periodic cleanup job finished.");
                });
                return true;
            }
            Log.w(TAG, "EgressValidationHelper instance not found via LocalServices.");
            return false;
        }

        @Override
        public boolean onStopJob(JobParameters params) {
            return false;
        }
    }

}
