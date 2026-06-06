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
package com.android.server.am.psc;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.ActivityManagerInternal.OomAdjReason;
import android.ravenwood.annotation.RavenwoodKeepWholeClass;
import android.util.Slog;

import com.android.server.am.Flags;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * The object responsible for updating service related state changes.
 *
 * <p>NOTE: {@link ServiceStateUpdate} is an {@link AutoCloseable} and should be used with a
 * try-with-resources block. i.e.:
 * {@snippet :
 *     try (ServiceStateUpdate update = mPsc.startServiceStateUpdate(reason)) {
 *       // ...
 *       update.setStartRequested(service, true);
 *       // ...
 *     }
 *}
 *
 * Once the {@link ServiceStateUpdate} is closed, a {@link ProcessStateController} update may be
 * triggered to evaluate any change in process importance the updated service states may have
 * caused.
 */
@RavenwoodKeepWholeClass
public final class ServiceStateUpdate implements AutoCloseable {
    private static final String TAG = "ServiceStateUpdate";

    /**
     * The BatchSession that will control when an update is triggered.
     * Note: This will always be null when {@link Flags#pscBatchServiceUpdates()} is false and
     * non-null when {@link Flags#pscBatchServiceUpdates()} is true.
     */
    @Nullable
    private final SyncBatchSession mBatchSession;
    // Log once every thousand or so active batch session expectation failures.
    private static final int ACTIVE_BATCH_SESSION_SPARSE_WTF_RATE = 1024;
    private static final AtomicInteger sActiveBatchSessionWtfCount = new AtomicInteger();

    /**
     * Start an update session for service related state.
     *
     * @param batchSession the {@link SyncBatchSession} object to manage the update triggering.
     *                     This must be null when {@link Flags#pscBatchServiceUpdates()} is false
     *                     and non-null when {@link Flags#pscBatchServiceUpdates()} is true.
     * @param reason the OomAdjuster reason for this update.
     */
    ServiceStateUpdate(@Nullable SyncBatchSession batchSession, @OomAdjReason int reason) {
        mBatchSession = batchSession;
        if (mBatchSession != null) {
            mBatchSession.start(reason);
        }
    }

    /**
     * Note that a process has started hosting a service.
     */
    public boolean addRunningService(@NonNull ProcessServiceRecordInternal psr,
            @NonNull ServiceRecordInternal sr) {
        validateActiveBatchSession();
        return psr.addRunningService(sr);
    }

    /**
     * Note that a process has stopped hosting a service.
     */
    public boolean removeRunningService(@NonNull ProcessServiceRecordInternal psr,
            @NonNull ServiceRecordInternal sr) {
        validateActiveBatchSession();
        return psr.removeRunningService(sr);
    }

    /**
     * Remove all services that the process is hosting.
     */
    public void stopAllServices(@NonNull ProcessServiceRecordInternal psr) {
        validateActiveBatchSession();
        psr.stopAllServices();
    }

    /**
     * Note that a process's service has started executing.
     */
    public void startExecutingService(@NonNull ProcessServiceRecordInternal psr,
            @NonNull ServiceRecordInternal sr) {
        validateActiveBatchSession();
        psr.startExecutingService(sr);
    }

    /**
     * Note that a process's service has stopped executing.
     */
    public void stopExecutingService(@NonNull ProcessServiceRecordInternal psr,
            @NonNull ServiceRecordInternal sr) {
        validateActiveBatchSession();
        psr.stopExecutingService(sr);
    }

    /**
     * Note all executing services a process has has stopped.
     */
    public void stopAllExecutingServices(@NonNull ProcessServiceRecordInternal psr) {
        validateActiveBatchSession();
        psr.stopAllExecutingServices();
    }

    /**
     * Note that process has bound to a service.
     */
    public void addConnection(@NonNull ProcessServiceRecordInternal psr,
            @NonNull ConnectionRecordInternal cr) {
        validateActiveBatchSession();
        psr.addConnection(cr);
    }

    /**
     * Note that process has unbound from a service.
     */
    public void removeConnection(@NonNull ProcessServiceRecordInternal psr,
            @NonNull ConnectionRecordInternal cr) {
        validateActiveBatchSession();
        psr.removeConnection(cr);
    }

    /**
     * Remove all bindings a process has to services.
     */
    public void removeAllConnections(@NonNull ProcessServiceRecordInternal psr) {
        validateActiveBatchSession();
        psr.removeAllConnections();
        psr.removeAllSdkSandboxConnections();
    }

    /**
     * Set the connection group for the process.
     */
    public void setConnectionGroup(@NonNull ProcessServiceRecordInternal psr, int connectionGroup) {
        validateActiveBatchSession();
        psr.setConnectionGroup(connectionGroup);
    }

    /**
     * Set the connection importance for the process.
     */
    public void setConnectionImportance(@NonNull ProcessServiceRecordInternal psr,
            int connectionImportance) {
        validateActiveBatchSession();
        psr.setConnectionImportance(connectionImportance);
    }

    /**
     * Note that connection flags for a service has changed.
     */
    public boolean updateConnectionFlags(@NonNull ConnectionRecordInternal cr, long flags) {
        validateActiveBatchSession();
        return cr.updateFlags(flags);
    }

    /**
     * Sets whether this process is background restricted or not.
     */
    public void setBackgroundRestricted(@NonNull ProcessRecordInternal app,
            boolean backgroundRestricted) {
        validateActiveBatchSession();
        app.setBackgroundRestricted(backgroundRestricted);
    }

    /**
     * Note whether an executing service should be considered in the foreground or not.
     */
    public void setExecServicesFg(@NonNull ProcessServiceRecordInternal psr,
            boolean execServicesFg) {
        validateActiveBatchSession();
        psr.setExecServicesFg(execServicesFg);
    }

    /**
     * Note whether a service has a client activity or not.
     */
    public void setHasClientActivities(@NonNull ProcessServiceRecordInternal psr,
            boolean hasClientActivities) {
        validateActiveBatchSession();
        psr.setHasClientActivities(hasClientActivities);
    }

    /**
     * Note whether a service should be treated like an activity or not.
     */
    public void setTreatLikeActivity(@NonNull ProcessServiceRecordInternal psr,
            boolean treatLikeActivity) {
        validateActiveBatchSession();
        psr.setTreatLikeActivity(treatLikeActivity);
    }

    /**
     * Note the foreground service type.
     */
    public void setForegroundServiceType(@NonNull ServiceRecordInternal sr,
            int fgsType) {
        validateActiveBatchSession();
        sr.setForegroundServiceType(fgsType);
    }

    /**
     * Note the last time a service was active.
     */
    public void setServiceLastActivityTime(@NonNull ServiceRecordInternal sr,
            long lastActivityUpdateMs) {
        validateActiveBatchSession();
        sr.setLastActivity(lastActivityUpdateMs);
    }

    /**
     * Note that a service start was requested.
     */
    public void setStartRequested(@NonNull ServiceRecordInternal sr, boolean startRequested) {
        validateActiveBatchSession();
        sr.setStartRequested(startRequested);
    }

    /**
     * Note the last time the service was bound by a Top process with
     * {@link android.content.Context.BIND_ALMOST_PERCEPTIBLE}
     */
    public void setLastTopAlmostPerceptibleBindRequestUptimeMs(@NonNull ServiceRecordInternal sr,
            long lastTopAlmostPerceptibleBindRequestUptimeMs) {
        validateActiveBatchSession();
        sr.setLastTopAlmostPerceptibleBindRequestUptimeMs(
                lastTopAlmostPerceptibleBindRequestUptimeMs);
    }

    /**
     * Recompute whether a process has bound to a service with
     * {@link android.content.Context.BIND_ALMOST_PERCEPTIBLE} or not.
     */
    public void updateHasTopStartedAlmostPerceptibleServices(
            @NonNull ProcessServiceRecordInternal psr) {
        validateActiveBatchSession();
        psr.updateHasTopStartedAlmostPerceptibleServices();
    }

    /**
     * Sets whether this process has services that were started while it was in the TOP state
     * and are considered almost perceptible to the user.
     */
    public void setHasTopStartedAlmostPerceptibleServices(
            @NonNull ProcessServiceRecordInternal psr, boolean value) {
        validateActiveBatchSession();
        psr.setHasTopStartedAlmostPerceptibleServices(value);
    }

    /**
     * Sets the uptime in milliseconds when the last request to bind to an almost perceptible
     * service was made while this process was in the TOP state.
     */
    public void setLastTopStartedAlmostPerceptibleBindRequestUptimeMs(
            @NonNull ProcessServiceRecordInternal psr, long value) {
        validateActiveBatchSession();
        psr.setLastTopStartedAlmostPerceptibleBindRequestUptimeMs(value);
    }

    /**
     * Note that a process should not be included for an OomAdjuster update for the rest of the
     * current BatchSession. For nested BatchSessions, the skipping will only apply to the
     * current nest level. If the proc needs to be skipped in other levels, this method will need
     * to be called again in the relevant level.
     * TODO: b/448464452 - Migrate the update skipping policy into ProcessStateController.
     *   ProcessStateController should have enough information to make the same evaluation as
     *   ServiceBindPolicy.
     */
    public void skipProcDueToServiceBindPolicy(@NonNull ProcessRecordInternal app) {
        if (mBatchSession == null) {
            // Batching feature unavailable, skip notifying the BatchSession of the skip due to bind
            // policy.
            return;
        }
        validateActiveBatchSession();
        mBatchSession.skipProcDueToServiceBindPolicy(app);
    }

    /**
     * Calling will trigger an update mid batch session, if necessary.
     * TODO: b/468431644 - This method defeats the purpose of having a batch session and usages
     *  of it should be removed when ActiveService is restructured to better utilize batch sessions.
     */
    public void triggerUpdate(@OomAdjReason int reason) {
        if (mBatchSession == null) {
            // Batching feature unavailable, skip the BatchSession update trigger.
            return;
        }
        validateActiveBatchSession();
        mBatchSession.triggerUpdate(reason);
    }

    @Override
    public void close() {
        if (mBatchSession == null) {
            // Batching feature unavailable, skip the BatchSession close.
            return;
        }
        if (!mBatchSession.isActive()) {
            // Batch session is already closed!
            // Log with validateActiveBatchSession and return.
            validateActiveBatchSession();
            return;
        }
        mBatchSession.close();
    }

    private void validateActiveBatchSession() {
        if (mBatchSession == null) {
            // Batching feature disabled, skip the active BatchSession check.
            return;
        }

        if (mBatchSession.isActive()) {
            // BatchSession is appropriately active, move on.
            return;
        }

        // Log the unexpected inactive BatchSession, but with a rate limit to avoid flooding the
        // system with WTFs.
        final int count = sActiveBatchSessionWtfCount.accumulateAndGet(1,
                (x, y) -> ((x + y) % ACTIVE_BATCH_SESSION_SPARSE_WTF_RATE));
        if (count == 1) {
            Slog.wtfStack(TAG,
                    "Method requiring an enclosing BatchSession called outside of a "
                            + "BatchSession!");
        }
    }
}
