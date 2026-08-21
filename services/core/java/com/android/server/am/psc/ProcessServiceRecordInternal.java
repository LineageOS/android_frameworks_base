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

package com.android.server.am.psc;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.Context;
import android.content.pm.ServiceInfo;
import android.os.SystemClock;
import android.ravenwood.annotation.RavenwoodKeepWholeClass;
import android.util.ArraySet;
import android.util.Slog;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.server.am.Flags;

import java.util.ArrayList;

/**
 * Base class for internal process service record state information.
 * This class provides common fields and methods for managing service-related properties
 * that influence process importance and OOM adjustment.
 */
@RavenwoodKeepWholeClass
public class ProcessServiceRecordInternal {
    public static final String TAG = "ProcessServiceRecordInternal";

    /** Controls whether argument validation checks are performed. */
    private static final boolean DEBUG_FGS_ARGS = false;

    /** Interface for observing changes in ProcessServiceRecordInternal state. */
    public interface Observer {
        /** Called when {@link #mHasClientActivities} changes. */
        void onHasClientActivitiesChanged(boolean hasClientActivities);

        /** Called when {@link #mHasForegroundServices} changes. */
        void onHasForegroundServicesChanged(boolean hasForegroundServices);
    }

    @NonNull
    private final OomAdjuster.Constants mOomConstants;
    @NonNull
    private final Observer mObserver;

    /** The ActivityManagerService object, which can only be used as a lock object. */
    @SuppressWarnings("unused")
    @NonNull
    private final Object mServiceLock;

    /** Last group set by a connection. */
    @GuardedBy("mServiceLock")
    private int mConnectionGroup;
    /** Last importance set by a connection. */
    @GuardedBy("mServiceLock")
    private int mConnectionImportance;
    /** Whether any process has bound to this process with the BIND_TREAT_LIKE_ACTIVITY flag. */
    @GuardedBy("mServiceLock")
    private boolean mTreatLikeActivity;
    /** Whether this process has bound to a service with the BIND_ABOVE_CLIENT flag. */
    @GuardedBy("mServiceLock")
    private boolean mHasAboveClient;
    /** The number of connections from this process with the BIND_ABOVE_CLIENT flag. */
    @GuardedBy("mServiceLock")
    private int mBindAboveClientCount;
    /**
     * The number of running services in this process that have been requested to start and are
     * hosted by this process.
     *
     * <p>A service is counted towards {@link #mNumStartedServices} if and only if all three
     * conditions in {@link #isCountedStartedService(ServiceRecordInternal)} are met:
     * <ol>
     *   <li>It is present in the running services set ({@link #mServices}).</li>
     *   <li>It has {@link ServiceRecordInternal#isStartRequested()} set to {@code true}.</li>
     *   <li>It is hosted by this process ({@link ServiceRecordInternal#getHostProcessInternal()}
     *       is non-{@code null} and its {@code getServices() == this}).</li>
     * </ol>
     *
     * <p>This field is used to avoid linear scanning over running services during OOM adjustment.
     */
    @GuardedBy("mServiceLock")
    private int mNumStartedServices;
    /** Whether this process has any client services with activities. */
    @GuardedBy("mServiceLock")
    private boolean mHasClientActivities;
    /** Do we need to be executing services in the foreground? */
    @GuardedBy("mServiceLock")
    private boolean mExecServicesFg;

    /** Running any services that are foreground? */
    @GuardedBy("mServiceLock")
    private boolean mHasForegroundServices;
    /**
     * The OR'ed foreground service types that are running on this process.
     * Note, because TYPE_NONE (==0) is also a valid type for pre-U apps, this field doesn't tell
     * if the process has any TYPE_NONE FGS or not, but {@link #mHasTypeNoneFgs} will be set
     * in that case.
     */
    @GuardedBy("mServiceLock")
    private int mFgServiceTypes;
    /**
     * Whether the process has any foreground services of TYPE_NONE running.
     * @see #mFgServiceTypes
     */
    @GuardedBy("mServiceLock")
    private boolean mHasTypeNoneFgs;

    /**
     * Running any services that are almost perceptible (started with
     * {@link Context#BIND_ALMOST_PERCEPTIBLE} while the app was on TOP)?
     */
    @GuardedBy("mServiceLock")
    private boolean mHasTopStartedAlmostPerceptibleServices;
    /**
     * The latest value of
     * {@link ServiceRecordInternal#getLastTopAlmostPerceptibleBindRequestUptimeMs()} among the
     * currently running services.
     */
    @GuardedBy("mServiceLock")
    private long mLastTopStartedAlmostPerceptibleBindRequestUptimeMs;

    /** All ServiceRecord running in this process. */
    @GuardedBy("mServiceLock")
    final ArraySet<ServiceRecordInternal> mServices = new ArraySet<>();
    /** Services that are currently executing code (need to remain foreground). */
    @GuardedBy("mServiceLock")
    private final ArraySet<ServiceRecordInternal> mExecutingServices = new ArraySet<>();
    /** All outgoing connections from this process. */
    @GuardedBy("mServiceLock")
    private final ArraySet<ConnectionRecordInternal> mConnections = new ArraySet<>();
    /** All ConnectionRecord this process holds indirectly to SDK sandbox processes. */
    @GuardedBy("mServiceLock")
    @Nullable
    private ArraySet<ConnectionRecordInternal> mSdkSandboxConnections;

    protected ProcessServiceRecordInternal(@NonNull OomAdjuster.Constants oomConstants,
            @NonNull Observer observer, @NonNull Object serviceLock) {
        mOomConstants = oomConstants;
        mObserver = observer;
        mServiceLock = serviceLock;
    }

    @GuardedBy("mServiceLock")
    public int getConnectionGroup() {
        return mConnectionGroup;
    }

    @GuardedBy("mServiceLock")
    void setConnectionGroup(int connectionGroup) {
        mConnectionGroup = connectionGroup;
    }

    @GuardedBy("mServiceLock")
    public int getConnectionImportance() {
        return mConnectionImportance;
    }

    @GuardedBy("mServiceLock")
    void setConnectionImportance(int connectionImportance) {
        mConnectionImportance = connectionImportance;
    }

    @GuardedBy("mServiceLock")
    public boolean isTreatLikeActivity() {
        return mTreatLikeActivity;
    }

    @GuardedBy("mServiceLock")
    void setTreatLikeActivity(boolean treatLikeActivity) {
        mTreatLikeActivity = treatLikeActivity;
    }

    /** Returns whether this process has any connections with the BIND_ABOVE_CLIENT flag. */
    @GuardedBy("mServiceLock")
    public boolean hasBindAboveClient() {
        return mHasAboveClient;
    }

    @GuardedBy("mServiceLock")
    void setHasAboveClient(boolean hasAboveClient) {
        mHasAboveClient = hasAboveClient;
    }

    /** Resets service-related flags when the application record is being cleaned up. */
    @GuardedBy("mServiceLock")
    void onCleanupApplicationRecord() {
        setTreatLikeActivity(false);
        setHasAboveClient(false);
        mBindAboveClientCount = 0;
        setHasClientActivities(false);
    }

    /** Recalculates and updates the {@link #mHasAboveClient} flag. */
    @GuardedBy("mServiceLock")
    void updateHasAboveClient() {
        setHasAboveClient(false);
        for (int i = numberOfConnections() - 1; i >= 0; i--) {
            final ConnectionRecordInternal cr = getConnectionInternalAt(i);
            final boolean isSameProcess = cr.getService().getHostProcessInternal() != null
                    && cr.getService().getHostProcessInternal().getServices() == this;
            if (!isSameProcess && cr.hasFlag(Context.BIND_ABOVE_CLIENT)) {
                setHasAboveClient(true);
                break;
            }
        }
    }

    /**
     * Sets whether this process has any client services with activities.
     * This method also notifies the registered observer of the change.
     */
    @GuardedBy("mServiceLock")
    void setHasClientActivities(boolean hasClientActivities) {
        mHasClientActivities = hasClientActivities;
        mObserver.onHasClientActivitiesChanged(hasClientActivities);
    }

    /** Returns whether this process has any client services with activities. */
    @GuardedBy("mServiceLock")
    public boolean hasClientActivities() {
        return mHasClientActivities;
    }

    @GuardedBy("mServiceLock")
    public boolean isExecServicesFg() {
        return mExecServicesFg;
    }

    @GuardedBy("mServiceLock")
    void setExecServicesFg(boolean execServicesFg) {
        mExecServicesFg = execServicesFg;
    }

    /** Checks if this process has any foreground services (even timed-out short-FGS) */
    @GuardedBy("mServiceLock")
    public boolean hasForegroundServices() {
        return mHasForegroundServices;
    }

    /**
     * Returns the FGS types, but it doesn't tell if the types include "NONE" or not, use
     * {@link #hasForegroundServices()}
     */
    @GuardedBy("mServiceLock")
    public int getForegroundServiceTypes() {
        return mHasForegroundServices ? mFgServiceTypes : 0;
    }

    @GuardedBy("mServiceLock")
    public boolean getHasTypeNoneFgs() {
        return mHasTypeNoneFgs;
    }

    /** Returns whether the process has any FGS that are NOT a "short" FGS. */
    @GuardedBy("mServiceLock")
    public boolean hasNonShortForegroundServices() {
        if (!mHasForegroundServices) {
            return false; // Process has no FGS running.
        }
        // Does the process has any FGS of TYPE_NONE?
        if (mHasTypeNoneFgs) {
            return true;
        }
        // If not, we can just check mFgServiceTypes.
        return mFgServiceTypes != ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE;
    }

    /**
     * Sets the foreground service status and types for this process.
     * This method also notifies the registered observer of the change.
     */
    @GuardedBy("mServiceLock")
    void setHasForegroundServices(boolean hasForegroundServices, int fgServiceTypes,
            boolean hasTypeNoneFgs) {
        // hasForegroundServices should be the same as "either it has any FGS types, or none types".
        // We still take this as a parameter because it's used in the call site...
        if (DEBUG_FGS_ARGS && hasForegroundServices != ((fgServiceTypes != 0) || hasTypeNoneFgs)) {
            throw new IllegalStateException("Argument mismatch: "
                    + "hasForegroundServices=" + hasForegroundServices
                    + ", fgServiceTypes=" + fgServiceTypes
                    + ", hasTypeNoneFgs=" + hasTypeNoneFgs);
        }

        mHasForegroundServices = hasForegroundServices;
        mFgServiceTypes = fgServiceTypes;
        mHasTypeNoneFgs = hasTypeNoneFgs;
        mObserver.onHasForegroundServicesChanged(mHasForegroundServices);
    }

    @GuardedBy("mServiceLock")
    public boolean getHasTopStartedAlmostPerceptibleServices() {
        return mHasTopStartedAlmostPerceptibleServices;
    }

    @GuardedBy("mServiceLock")
    void setHasTopStartedAlmostPerceptibleServices(boolean value) {
        mHasTopStartedAlmostPerceptibleServices = value;
    }

    @GuardedBy("mServiceLock")
    public long getLastTopStartedAlmostPerceptibleBindRequestUptimeMs() {
        return mLastTopStartedAlmostPerceptibleBindRequestUptimeMs;
    }

    @GuardedBy("mServiceLock")
    void setLastTopStartedAlmostPerceptibleBindRequestUptimeMs(long value) {
        mLastTopStartedAlmostPerceptibleBindRequestUptimeMs = value;
    }

    /**
     * Recalculates and updates the {@link #mHasTopStartedAlmostPerceptibleServices} flag
     * and {@link #mLastTopStartedAlmostPerceptibleBindRequestUptimeMs} based on the
     * currently running services in this process.
     *
     * It iterates through all running services to determine if any are considered
     * "almost perceptible" and updates the latest bind request uptime.
     */
    @GuardedBy("mServiceLock")
    void updateHasTopStartedAlmostPerceptibleServices() {
        mHasTopStartedAlmostPerceptibleServices = false;
        mLastTopStartedAlmostPerceptibleBindRequestUptimeMs = 0;
        for (int s = numberOfRunningServices() - 1; s >= 0; --s) {
            final ServiceRecordInternal sr = getRunningServiceInternalAt(s);
            mLastTopStartedAlmostPerceptibleBindRequestUptimeMs = Math.max(
                    mLastTopStartedAlmostPerceptibleBindRequestUptimeMs,
                    sr.getLastTopAlmostPerceptibleBindRequestUptimeMs());
            if (!mHasTopStartedAlmostPerceptibleServices && isAlmostPerceptible(sr)) {
                mHasTopStartedAlmostPerceptibleServices = true;
            }
        }
    }

    /**
     * Checks if this process currently has or recently had a service that was started as
     * "almost perceptible" (via {@link Context#BIND_ALMOST_PERCEPTIBLE}) while the app was in
     * the TOP state.
     */
    @GuardedBy("mServiceLock")
    public boolean hasTopStartedAlmostPerceptibleServices() {
        return mHasTopStartedAlmostPerceptibleServices
                || (mLastTopStartedAlmostPerceptibleBindRequestUptimeMs > 0
                && SystemClock.uptimeMillis() - mLastTopStartedAlmostPerceptibleBindRequestUptimeMs
                < mOomConstants.mServiceBindAlmostPerceptibleTimeoutMs);
    }

    /**
     * @return if this process:
     * - has at least one short-FGS
     * - has no other types of FGS
     * - and all the short-FGSes are procstate-timed out.
     */
    @GuardedBy("mServiceLock")
    public boolean areAllShortForegroundServicesProcstateTimedOut(long nowUptime) {
        if (!hasForegroundServices()) { // Process has no FGS?
            return false;
        }
        if (hasNonShortForegroundServices()) {  // Any non-short FGS running?
            return false;
        }
        // Now we need to look at all short-FGS within the process and see if all of them are
        // procstate-timed-out or not.
        return !hasUndemotedShortForegroundService(nowUptime);
    }

    @GuardedBy("mServiceLock")
    private boolean hasUndemotedShortForegroundService(long nowUptime) {
        for (int i = numberOfRunningServices() - 1; i >= 0; i--) {
            final ServiceRecordInternal sr = getRunningServiceInternalAt(i);
            if (!sr.isShortFgs() || !sr.hasShortFgsStartTime()) {
                continue;
            }
            if (sr.getShortFgsDemoteTime() >= nowUptime) {
                // This short fgs has not timed out yet.
                return true;
            }
        }
        return false;
    }

    /** Returns the number of services currently running in this process. */
    @GuardedBy("mServiceLock")
    public int numberOfRunningServices() {
        return mServices.size();
    }

    /** Returns whether the specified service is currently running in this process. */
    @VisibleForTesting
    @GuardedBy("mServiceLock")
    boolean hasRunningService(@NonNull ServiceRecordInternal service) {
        return mServices.contains(service);
    }

    /** Retrieves the {@link ServiceRecordInternal} for a running service at the specified index. */
    @GuardedBy("mServiceLock")
    @NonNull
    public ServiceRecordInternal getRunningServiceInternalAt(int index) {
        return mServices.valueAt(index);
    }

    /** Adds the specified service to the set of running services for this process. */
    @GuardedBy("mServiceLock")
    boolean addRunningService(@NonNull ServiceRecordInternal service) {
        final boolean added = mServices.add(service);
        if (added && isCountedStartedService(service)) {
            incrementNumStartedServices();
        }
        return added;
    }

    /** Removes the specified service from the set of running services for this process. */
    @GuardedBy("mServiceLock")
    boolean removeRunningService(@NonNull ServiceRecordInternal service) {
        final boolean wasCounted = isCountedStartedService(service);
        final boolean removed = mServices.remove(service);
        if (removed && wasCounted) {
            decrementNumStartedServices();
        }
        return removed;
    }

    /** Stops all services running in this process. */
    @GuardedBy("mServiceLock")
    void stopAllServices() {
        mServices.clear();
        resetNumStartedServices();
        updateHasTopStartedAlmostPerceptibleServices();
    }

    /**
     * Updates the started services counter when a service's startRequested state changes.
     *
     * @param service The service whose startRequested state changed.
     * @param startRequested The new startRequested state.
     */
    @GuardedBy("mServiceLock")
    void updateStartedServiceCount(@NonNull ServiceRecordInternal service,
            boolean startRequested) {
        if (!mServices.contains(service) || !isHostedByThisProcess(service)) {
            return;
        }
        if (startRequested) {
            incrementNumStartedServices();
        } else {
            decrementNumStartedServices();
        }
    }

    /**
     * Updates the started services counter when a service's host process changes.
     *
     * @param service The service whose host process changed.
     */
    @GuardedBy("mServiceLock")
    void onServiceHostProcessChanged(@NonNull ServiceRecordInternal service) {
        if (!mServices.contains(service) || !service.isStartRequested()) {
            return;
        }
        if (isHostedByThisProcess(service)) {
            incrementNumStartedServices();
        } else {
            decrementNumStartedServices();
        }
    }

    @GuardedBy("mServiceLock")
    int getNumStartedServices() {
        return mNumStartedServices;
    }

    /** Increments the started services counter. */
    @GuardedBy("mServiceLock")
    private void incrementNumStartedServices() {
        mNumStartedServices++;
        recalculateNumStartedServicesWhenNeeded();
    }

    /** Decrements the started services counter. */
    @GuardedBy("mServiceLock")
    private void decrementNumStartedServices() {
        mNumStartedServices--;
        recalculateNumStartedServicesWhenNeeded();
    }

    /** Resets the started services counter to zero. */
    @GuardedBy("mServiceLock")
    private void resetNumStartedServices() {
        mNumStartedServices = 0;
    }

    /**
     * Validates the started services counter bounds and self-heals by scanning running services
     * to recalculate the exact count if the counter is detected to be out of bounds
     * (i.e. strictly less than 0 or greater than the total number of running services).
     */
    @GuardedBy("mServiceLock")
    private void recalculateNumStartedServicesWhenNeeded() {
        if (mNumStartedServices < 0 || mNumStartedServices > mServices.size()) {
            Slog.wtf(TAG, "mNumStartedServices (" + mNumStartedServices
                    + ") out of bounds [0, " + mServices.size() + "] for " + this);
            mNumStartedServices = 0;
            for (int i = mServices.size() - 1; i >= 0; i--) {
                final ServiceRecordInternal sr = mServices.valueAt(i);
                if (isCountedStartedService(sr)) {
                    mNumStartedServices++;
                }
            }
        }
    }

    /**
     * Checks whether the specified service satisfies all three conditions to be counted towards
     * {@link #mNumStartedServices}:
     * <ol>
     *   <li>It is present in this process's running services set ({@link #mServices}).</li>
     *   <li>It has {@link ServiceRecordInternal#isStartRequested()} set to {@code true}.</li>
     *   <li>It is hosted by this process ({@link ServiceRecordInternal#getHostProcessInternal()}
     *       is non-{@code null} and its {@code getServices() == this}).</li>
     * </ol>
     */
    @GuardedBy("mServiceLock")
    private boolean isCountedStartedService(@NonNull ServiceRecordInternal service) {
        return mServices.contains(service)
                && service.isStartRequested()
                && isHostedByThisProcess(service);
    }

    /** Checks whether the specified service is currently hosted by this process. */
    @GuardedBy("mServiceLock")
    private boolean isHostedByThisProcess(@NonNull ServiceRecordInternal service) {
        final ProcessRecordInternal host = service.getHostProcessInternal();
        return host != null && host.getServices() == this;
    }

    /** Checks if there are any services currently executing in this process. */
    @GuardedBy("mServiceLock")
    public boolean hasExecutingServices() {
        return !mExecutingServices.isEmpty();
    }

    /** Returns the number of services that are currently executing code in this process. */
    @GuardedBy("mServiceLock")
    public int numberOfExecutingServices() {
        return mExecutingServices.size();
    }

    /** Retrieves the executing service at the specified index. */
    @GuardedBy("mServiceLock")
    @NonNull
    protected ServiceRecordInternal getExecutingServiceInternalAt(int index) {
        return mExecutingServices.valueAt(index);
    }

    /** Adds a service to the set of services that are currently executing code. */
    @GuardedBy("mServiceLock")
    void startExecutingService(@NonNull ServiceRecordInternal service) {
        mExecutingServices.add(service);
    }

    /** Removes a service from the set of services that are currently executing code. */
    @GuardedBy("mServiceLock")
    void stopExecutingService(@NonNull ServiceRecordInternal service) {
        mExecutingServices.remove(service);
    }

    /** Clears the set of all executing services. */
    @GuardedBy("mServiceLock")
    void stopAllExecutingServices() {
        mExecutingServices.clear();
    }

    /** Returns the number of active connections to services in this process. */
    @GuardedBy("mServiceLock")
    public int numberOfConnections() {
        return mConnections.size();
    }

    /** Retrieves the {@link ConnectionRecordInternal} at the specified index. */
    @GuardedBy("mServiceLock")
    @NonNull
    public ConnectionRecordInternal getConnectionInternalAt(int index) {
        return mConnections.valueAt(index);
    }

    /**
     * Adds an outgoing connection from this process to a service.
     * This also handles the special logic for connections to services running in an SDK sandbox.
     */
    @GuardedBy("mServiceLock")
    void addConnection(@NonNull ConnectionRecordInternal connection) {
        if (mConnections.add(connection)) {
            addSdkSandboxConnectionIfNecessary(connection);

            // Update internal state for connections with the BIND_ABOVE_CLIENT flag set.
            if (connection.hasFlag(Context.BIND_ABOVE_CLIENT) && !connection.isBindingToSelf()) {
                setHasAboveClient(true);
                // Shadow verification for incremental reference counting.
                if (Flags.incrementalHasAboveClient()) {
                    mBindAboveClientCount++;
                    verifyBindAboveClient("addConnection", connection.getAttributedClient());
                }
            }
        }
    }

    /**
     * Removes an outgoing connection from this process.
     * This also handles the necessary cleanup for connections to services in an SDK sandbox.
     */
    @GuardedBy("mServiceLock")
    void removeConnection(@NonNull ConnectionRecordInternal connection) {
        if (mConnections.remove(connection)) {
            removeSdkSandboxConnectionIfNecessary(connection);

            // Update internal state for connections with the BIND_ABOVE_CLIENT flag set.
            if (connection.hasFlag(Context.BIND_ABOVE_CLIENT) && !connection.isBindingToSelf()) {
                updateHasAboveClient();
                // Shadow verification for incremental reference counting.
                if (Flags.incrementalHasAboveClient()) {
                    mBindAboveClientCount--;
                    if (mBindAboveClientCount < 0) { // Defensive check.
                        Slog.wtf(TAG, "mBindAboveClientCount went below 0 for "
                                + connection.getAttributedClient());
                        mBindAboveClientCount = 0;
                    }
                    verifyBindAboveClient("removeConnection", connection.getAttributedClient());
                }
            }
        }
    }

    /**
     * Removes all outgoing connections from this process.
     * This clears the connection set and performs necessary cleanup for any SDK sandbox
     * connections.
     */
    @GuardedBy("mServiceLock")
    void removeAllConnections() {
        for (int i = 0, size = mConnections.size(); i < size; i++) {
            removeSdkSandboxConnectionIfNecessary(mConnections.valueAt(i));
        }
        mConnections.clear();
        setHasAboveClient(false);
        mBindAboveClientCount = 0;
    }

    @GuardedBy("mServiceLock")
    private void addSdkSandboxConnectionIfNecessary(@NonNull ConnectionRecordInternal connection) {
        final ProcessRecordInternal attributedClient = connection.getAttributedClient();
        if (attributedClient != null && connection.getService().isSdkSandbox) {
            attributedClient.getServices().addSdkSandboxConnection(connection);
        }
    }

    @GuardedBy("mServiceLock")
    private void removeSdkSandboxConnectionIfNecessary(
            @NonNull ConnectionRecordInternal connection) {
        final ProcessRecordInternal attributedClient = connection.getAttributedClient();
        if (attributedClient != null && connection.getService().isSdkSandbox) {
            attributedClient.getServices().removeSdkSandboxConnection(connection);
        }
    }

    /** Returns the number of active connections to services within SDK sandbox processes. */
    @GuardedBy("mServiceLock")
    public int numberOfSdkSandboxConnections() {
        return mSdkSandboxConnections != null ? mSdkSandboxConnections.size() : 0;
    }

    /**
     * Retrieves the {@link ConnectionRecordInternal} for an SDK sandbox process at the
     * specified index.
     */
    @GuardedBy("mServiceLock")
    @NonNull
    public ConnectionRecordInternal getSdkSandboxConnectionInternalAt(int index) {
        if (index < 0 || index >= numberOfSdkSandboxConnections()) {
            throw new ArrayIndexOutOfBoundsException(index);
        }
        return mSdkSandboxConnections.valueAt(index);
    }

    /** Adds a connection record that this process holds indirectly to an SDK sandbox process. */
    @GuardedBy("mServiceLock")
    void addSdkSandboxConnection(@NonNull ConnectionRecordInternal connection) {
        if (mSdkSandboxConnections == null) {
            mSdkSandboxConnections = new ArraySet<>();
        }
        mSdkSandboxConnections.add(connection);
    }

    /** Removes a connection record to a service running in an SDK sandbox. */
    @GuardedBy("mServiceLock")
    void removeSdkSandboxConnection(@NonNull ConnectionRecordInternal connection) {
        if (mSdkSandboxConnections != null) {
            mSdkSandboxConnections.remove(connection);
        }
    }

    /** Removes all tracked connection records to services running in SDK sandboxes. */
    @GuardedBy("mServiceLock")
    void removeAllSdkSandboxConnections() {
        if (mSdkSandboxConnections != null) {
            mSdkSandboxConnections.clear();
        }
    }

    @GuardedBy("record.mServiceLock")
    protected static boolean isAlmostPerceptible(@NonNull ServiceRecordInternal record) {
        if (record.getLastTopAlmostPerceptibleBindRequestUptimeMs() <= 0) {
            return false;
        }
        for (int i = record.getConnectionsSize() - 1; i >= 0; --i) {
            final ArrayList<? extends ConnectionRecordInternal> clist = record.getConnectionAt(i);
            for (int j = clist.size() - 1; j >= 0; --j) {
                final ConnectionRecordInternal cr = clist.get(j);
                if (cr.hasFlag(Context.BIND_ALMOST_PERCEPTIBLE)) {
                    return true;
                }
            }
        }
        return false;
    }

    @GuardedBy("mServiceLock")
    private void verifyBindAboveClient(@NonNull String op,
            @Nullable ProcessRecordInternal processRecordInternal) {
        if ((mBindAboveClientCount > 0) != mHasAboveClient) {
            Slog.wtf(TAG, "hasAboveClient inconsistency during " + op
                    + "! NewCount=" + mBindAboveClientCount
                    + " LegacyBoolean=" + mHasAboveClient + " for " + processRecordInternal);
        }
    }
}
