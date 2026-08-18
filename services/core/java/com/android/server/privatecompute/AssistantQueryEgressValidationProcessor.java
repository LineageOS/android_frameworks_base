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
import android.annotation.UserIdInt;
import android.annotation.WorkerThread;
import android.app.privatecompute.AssistantQueryRequest;
import android.app.privatecompute.AssistantQueryResponse;
import android.app.privatecompute.PccSandboxManager;
import android.app.privatecompute.flags.Flags;
import android.os.SystemClock;
import android.os.Trace;
import android.service.personalcontext.hint.ContextHint;
import android.util.Log;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

/**
 * Helper class that handles the core logic for egress validation and auditing.
 */
final class AssistantQueryEgressValidationProcessor {
    private static final String TAG = "AssistantQueryEgressValidationProcessor";
    private static final int IN_MEMORY_HINT_LIMIT = 500;
    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
    static final int ACTIVE_SESSION_LIMIT = 100;

    private final EgressValidationHelper mEgressValidationHelper;
    private final EgressAuditLogger mAuditLogger;
    private final Executor mBackgroundExecutor;

    private final Object mLock = new Object();
    @GuardedBy("mLock")
    private final Map<String, SessionInfo> mActiveSessions = new HashMap<>();
    @GuardedBy("mLock")
    private int mTotalInMemoryHints = 0;

    AssistantQueryEgressValidationProcessor(
            @NonNull final EgressValidationHelper egressValidationHelper,
            @NonNull final EgressAuditLogger auditLogger,
            @NonNull final Executor backgroundExecutor) {
        mEgressValidationHelper = egressValidationHelper;
        mAuditLogger = auditLogger;
        mBackgroundExecutor = backgroundExecutor;
    }

    private int getAuditModeStatus() {
        if (Flags.enablePccAuditabilityUpdates()) {
            return mEgressValidationHelper.mInjector.getAuditModeStatus();
        } else {
            return mEgressValidationHelper.mInjector.auditModeEnabled()
                    ? PccSandboxManager.STATUS_ALL
                    : PccSandboxManager.STATUS_LIMITED;
        }
    }

    /**
     * Handles streaming of hints and potential flush to DB.
     */
    @WorkerThread
    boolean onStreamHints(final int userId, @NonNull final String sessionId,
            @NonNull final List<ContextHint> hints) {
        final String scopedSessionId = EgressValidationUtils.getSessionIdWithUid(userId, sessionId);
        HintWriteOperation writeOperation = null;

        synchronized (mLock) {
            SessionInfo sessionInfo = mActiveSessions.get(scopedSessionId);
            if (sessionInfo == null) {
                if (mActiveSessions.size() >= ACTIVE_SESSION_LIMIT) {
                    Log.w(TAG, "Rejecting streamHints: Active session limit ("
                            + ACTIVE_SESSION_LIMIT + ") reached.");
                    return false;
                }

                sessionInfo = new SessionInfo(sessionId, SystemClock.elapsedRealtime());
                mActiveSessions.put(scopedSessionId, sessionInfo);
                Log.d(TAG, "Implicitly initiated active session for key: " + scopedSessionId);
            }

            sessionInfo.setHintCount(sessionInfo.getHintCount() + hints.size());

            if (getAuditModeStatus() == PccSandboxManager.STATUS_ALL) {
                if (sessionInfo.isFlushedToDb()) {
                    writeOperation = new HintWriteOperation(
                            scopedSessionId, new ArrayList<>(hints));
                } else {
                    if (sessionInfo.getHints() == null) {
                        sessionInfo.setHints(new ArrayList<>());
                    }
                    sessionInfo.getHints().addAll(hints);

                    int totalHints = mTotalInMemoryHints + hints.size();
                    mTotalInMemoryHints = totalHints;

                    if (totalHints > IN_MEMORY_HINT_LIMIT) {
                        Log.d(TAG, "Global in-memory hints (" + totalHints
                                + ") exceeded limit of " + IN_MEMORY_HINT_LIMIT
                                + ". Flushing session key " + scopedSessionId + " to SQLite DB.");

                        List<ContextHint> hintsToFlush = new ArrayList<>(sessionInfo.getHints());
                        int flushedCount = sessionInfo.getHints().size();
                        sessionInfo.setHints(null);
                        sessionInfo.setFlushedToDb(true);
                        mTotalInMemoryHints = totalHints - flushedCount;

                        writeOperation = new HintWriteOperation(scopedSessionId, hintsToFlush);
                    }
                }
            }
        }

        final HintWriteOperation hintWriteOperation = writeOperation;
        if (hintWriteOperation != null) {
            mBackgroundExecutor.execute(() -> {
                hintWriteOperation.execute(mEgressValidationHelper.getDatabase());
            });
        }
        return true;
    }

    /**
     * Validates whether the specified session is active and has available hints.
     *
     * @return {@code true} if the session exists and has a remaining hint count greater than zero.
     */
    boolean onValidateSession(@UserIdInt final int userId, @NonNull final String sessionId) {
        final String scopedSessionId = EgressValidationUtils.getSessionIdWithUid(userId, sessionId);
        synchronized (mLock) {
            final SessionInfo sessionInfo = mActiveSessions.get(scopedSessionId);
            if (sessionInfo == null) {
                Log.w(TAG, "validateSession: Active session not found for key: "
                        + scopedSessionId);
                return false;
            }
            return sessionInfo.getHintCount() > 0;
        }
    }

    /**
     * Handles successful egress of an Assistant query. Decrements the remaining hint count
     * for the session and writes a request event to the audit log.
     */
    void onEgressSuccess(@UserIdInt final int userId, final int callingUid, final int targetUid,
            @NonNull final String packageName, @NonNull final AssistantQueryRequest request) {
        final String sessionId = EgressValidationUtils.getSessionId(request);
        if (sessionId == null) {
            Log.w(TAG, "onEgressSuccess: sessionId is null in request");
            return;
        }

        decrementHintCount(userId, sessionId);
        writeEgressEventToAuditLog(userId, callingUid, targetUid, packageName, request, null);
    }

    /**
     * Handles receipt of an Assistant query response. Writes a response event to the audit log.
     */
    void onQueryResponseReceived(@UserIdInt final int userId, final int callingUid,
            final int targetUid, @NonNull final String packageName,
            @NonNull final AssistantQueryRequest request,
            @NonNull final AssistantQueryResponse response) {
        writeEgressEventToAuditLog(userId, callingUid, targetUid, packageName, request, response);
    }

    private void decrementHintCount(@UserIdInt final int userId, @NonNull final String sessionId) {
        final String scopedSessionId = EgressValidationUtils.getSessionIdWithUid(userId, sessionId);
        synchronized (mLock) {
            final SessionInfo sessionInfo = mActiveSessions.get(scopedSessionId);
            if (sessionInfo == null) {
                Log.w(TAG, "decrementHintCount: Active session not found for key: "
                        + scopedSessionId);
                return;
            }

            if (sessionInfo.getHintCount() > 0) {
                sessionInfo.setHintCount(sessionInfo.getHintCount() - 1);
                Log.d(TAG, "Egress success for session " + scopedSessionId
                        + ". Decremented hint count to: " + sessionInfo.getHintCount());

                if (sessionInfo.getHintCount() == 0
                        && getAuditModeStatus() != PccSandboxManager.STATUS_ALL) {
                    mActiveSessions.remove(scopedSessionId);
                    Log.d(TAG, "Session key " + scopedSessionId
                            + " exhausted (0 hints) and hint auditing is not active. "
                            + "Proactively removed from cache.");
                }
            } else {
                Log.d(TAG, "decrementHintCount: No hints available to decrement for session: "
                        + scopedSessionId);
            }
        }
    }

    /**
     * Ends the session and deletes DB entries.
     */
    @WorkerThread
    void onEndSession(@UserIdInt final int userId, @NonNull final String sessionId) {
        mBackgroundExecutor.execute(() -> {
            final String scopedSessionId =
                    EgressValidationUtils.getSessionIdWithUid(userId, sessionId);
            final boolean shouldDeleteFromDb;

            synchronized (mLock) {
                final SessionInfo removedSessionInfo = mActiveSessions.remove(scopedSessionId);
                if (removedSessionInfo != null) {
                    shouldDeleteFromDb = removedSessionInfo.isFlushedToDb();
                    if (!removedSessionInfo.isFlushedToDb()
                            && removedSessionInfo.getHints() != null) {
                        mTotalInMemoryHints -= removedSessionInfo.getHints().size();
                        Log.d(TAG, "Reclaimed " + removedSessionInfo.getHints().size()
                                + " hints from global budget. New total: "
                                + mTotalInMemoryHints);
                    }
                    Log.d(TAG, "Ended session: " + sessionId + " (user: " + userId + ")");
                } else {
                    shouldDeleteFromDb = false;
                    Log.w(TAG, "endSession: Session not found for key: " + scopedSessionId);
                }
            }

            if (shouldDeleteFromDb) {
                final EgressValidationDatabase db = mEgressValidationHelper.getDatabase();
                if (db != null) {
                    db.deleteSession(scopedSessionId);
                    Log.d(TAG, "Deleted session " + sessionId + " (user " + userId
                            + ") from DB.");
                }
            }
        });
    }

    /**
     * Audits an egress event (request or response) based on the current audit mode status.
     *
     * {@link PccSandboxManager#STATUS_OFF}: No event is logged.
     * {@link PccSandboxManager#STATUS_LIMITED}: Event details (package name, request/response
     *       metadata) are logged, but associated hints are excluded.
     * {@link PccSandboxManager#STATUS_ALL}: Both event details and all associated hints are
     *       logged.
     */
    @WorkerThread
    private void writeEgressEventToAuditLog(
            @UserIdInt final int userId,
            final int callingUid,
            final int targetUid,
            @NonNull final String packageName,
            @NonNull final AssistantQueryRequest request,
            @Nullable final AssistantQueryResponse response) {
        if (packageName == null || request == null) {
            Log.w(TAG, "writeEgressEventToAuditLog: Null parameters provided");
            return;
        }

        final int auditMode = getAuditModeStatus();
        if (auditMode == PccSandboxManager.STATUS_OFF) {
            return;
        }

        mBackgroundExecutor.execute(() -> {
            Trace.traceBegin(
                    Trace.TRACE_TAG_SYSTEM_SERVER,
                    "AssistantQueryEgressValidationProcessor#writeEgressEventToAuditLog");
            try {
                writeEgressEventToAuditLogInternal(
                        userId, callingUid, targetUid, packageName, request, response, auditMode);
            } finally {
                Trace.traceEnd(Trace.TRACE_TAG_SYSTEM_SERVER);
            }
        });
    }

    private void writeEgressEventToAuditLogInternal(
            @UserIdInt final int userId,
            final int callingUid,
            final int targetUid,
            @NonNull final String packageName,
            @NonNull final AssistantQueryRequest request,
            @Nullable final AssistantQueryResponse response,
            final int auditMode) {
        final String sessionId = EgressValidationUtils.getSessionId(request);
        if (sessionId == null) {
            Log.w(TAG, "writeEgressEventToAuditLog: sessionId is null");
            return;
        }

        final String scopedSessionId =
                EgressValidationUtils.getSessionIdWithUid(userId, sessionId);
        boolean isFlushedToDb = false;
        List<ContextHint> inMemoryHints = Collections.emptyList();

        if (auditMode == PccSandboxManager.STATUS_ALL) {
            synchronized (mLock) {
                final SessionInfo sessionInfo = mActiveSessions.get(scopedSessionId);
                if (sessionInfo == null) {
                    Log.w(
                            TAG,
                            "writeEgressEventToAuditLog: Active session not found for key: "
                                    + scopedSessionId);
                    return;
                }
                isFlushedToDb = sessionInfo.isFlushedToDb();
                if (!isFlushedToDb && sessionInfo.getHints() != null) {
                    inMemoryHints = new ArrayList<>(sessionInfo.getHints());
                }
            }
        }

        List<ContextHint> hintsToAudit = null;
        if (auditMode == PccSandboxManager.STATUS_ALL) {
            if (isFlushedToDb) {
                final EgressValidationDatabase db = mEgressValidationHelper.getDatabase();
                if (db != null) {
                    hintsToAudit = db.getHintsForSession(scopedSessionId);
                } else {
                    hintsToAudit = Collections.emptyList();
                }
            } else if (!inMemoryHints.isEmpty()) {
                hintsToAudit = inMemoryHints;
            }
        }

        final EgressEvent event =
                new AssistantQueryEgressEvent(
                        userId,
                        callingUid,
                        targetUid,
                        packageName,
                        request,
                        response,
                        hintsToAudit);

        mAuditLogger.writeEgressEventToAuditLog(event);
    }

    /**
     * Prunes stale data from cache and DB.
     */
    @WorkerThread
    void pruneStaleData() {
        final List<String> sessionsToEvictFromDb = new ArrayList<>();
        synchronized (mLock) {
            final long now = SystemClock.elapsedRealtime();
            final long cutoff = now - TimeUnit.DAYS.toMillis(1); // 24 hours

            final List<String> expiredKeys = new ArrayList<>();
            for (Map.Entry<String, SessionInfo> entry : mActiveSessions.entrySet()) {
                if (entry.getValue().getCreationTimestamp() < cutoff) {
                    expiredKeys.add(entry.getKey());
                }
            }

            for (String key : expiredKeys) {
                final SessionInfo sessionInfo = mActiveSessions.remove(key);
                if (sessionInfo != null) {
                    if (sessionInfo.isFlushedToDb()) {
                        sessionsToEvictFromDb.add(key);
                    } else if (sessionInfo.getHints() != null) {
                        mTotalInMemoryHints -= sessionInfo.getHints().size();
                    }
                }
            }

            if (!expiredKeys.isEmpty()) {
                Log.d(TAG, "Evicted " + expiredKeys.size() + " expired active sessions. "
                        + "New global in-memory hints: " + mTotalInMemoryHints);
            }
        }

        if (!sessionsToEvictFromDb.isEmpty()) {
            final EgressValidationDatabase db = mEgressValidationHelper.getDatabase();
            if (db == null) {
                Log.w(TAG, "evictExpiredSessions: Database not available.");
                return;
            }
            for (String scopedSessionId : sessionsToEvictFromDb) {
                db.deleteSession(scopedSessionId);
            }
            Log.d(TAG, "Evicted " + sessionsToEvictFromDb.size()
                    + " expired sessions from DB.");
        }
    }

    /**
     * Encapsulates a pending DB write to be executed outside the lock.
     */
    private static final class HintWriteOperation {
        final String mScopedSessionId;
        final List<ContextHint> mHints;

        HintWriteOperation(@NonNull final String scopedSessionId,
                @NonNull final List<ContextHint> hints) {
            mScopedSessionId = scopedSessionId;
            mHints = hints;
        }

        /**
         * Executes the DB write. Call without holding {@code mLock}.
         *
         * @param db The {@link EgressValidationDatabase} instance.
         */
        void execute(@Nullable final EgressValidationDatabase db) {
            if (db == null) return;
            db.insertHints(mScopedSessionId, mHints);
        }
    }

    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
    Map<String, SessionInfo> getActiveSessionsForTesting() {
        synchronized (mLock) {
            return new HashMap<>(mActiveSessions);
        }
    }

    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
    int getTotalInMemoryHintsForTesting() {
        synchronized (mLock) {
            return mTotalInMemoryHints;
        }
    }

    static final class SessionInfo {
        @NonNull private final String mSessionId;
        private long mCreationTimestamp;
        private int mHintCount;

        @Nullable private List<ContextHint> mHints;
        private boolean mIsFlushedToDb = false;

        SessionInfo(@NonNull String sessionId, long creationTimestamp) {
            mSessionId = Objects.requireNonNull(sessionId, "sessionId must not be null");
            mCreationTimestamp = creationTimestamp;
            mHintCount = 0;
        }

        @NonNull
        String getSessionId() {
            return mSessionId;
        }

        long getCreationTimestamp() {
            return mCreationTimestamp;
        }

        void setCreationTimestamp(long creationTimestamp) {
            mCreationTimestamp = creationTimestamp;
        }

        int getHintCount() {
            return mHintCount;
        }

        void setHintCount(int hintCount) {
            mHintCount = hintCount;
        }

        @Nullable
        List<ContextHint> getHints() {
            return mHints;
        }

        void setHints(@Nullable List<ContextHint> hints) {
            mHints = hints;
        }

        boolean isFlushedToDb() {
            return mIsFlushedToDb;
        }

        void setFlushedToDb(boolean flushedToDb) {
            mIsFlushedToDb = flushedToDb;
        }
    }
}
