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

package android.app.privatecompute;

import android.annotation.CallbackExecutor;
import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.RequiresNoPermission;
import android.annotation.RequiresPermission;
import android.annotation.SuppressLint;
import android.annotation.SystemApi;
import android.annotation.SystemService;
import android.app.privatecompute.flags.Flags;
import android.content.Context;
import android.content.pm.ParceledListSlice;
import android.os.Binder;
import android.os.OutcomeReceiver;
import android.os.ParcelFileDescriptor;
import android.os.ParcelableException;
import android.os.PersistableBundle;
import android.os.RemoteException;
import android.os.SystemClock;
import android.sysprop.PccProperties;
import android.util.ArrayMap;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;

import java.io.IOException;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/** Manager for interacting with the Private Compute Core (PCC) sandbox. */
@SystemService(Context.PCC_SANDBOX_SERVICE)
public final class PccSandboxManager {
    @Hide
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(
            prefix = {"STATUS_"},
            value = {
                STATUS_OFF,
                STATUS_LIMITED,
                STATUS_ALL,
            })
    public @interface AuditStatus {}

    /** Audit status OFF (no event is captured). */
    @SystemApi
    @FlaggedApi(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public static final int STATUS_OFF = 0;

    /** Audit status LIMITED (only default-on events are captured). */
    @SystemApi
    @FlaggedApi(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public static final int STATUS_LIMITED = 1;

    /** Audit status ALL (all events are captured). */
    @SystemApi
    @FlaggedApi(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public static final int STATUS_ALL = 2;

    private static final int DEFAULT_MAX_BATCH_SIZE = 100;
    private static final int DEFAULT_FLUSH_AGE_MS = 10000;
    // 1000000 nanoseconds in a millisecond.
    private static final long MS_TO_NS = 1000000L;
    // Audit logs have a system_server-provided timestamp. When batching is enabled, logs also have
    // a client-provided timestamp. This allows for ordering of logs when batching is enabled.
    private static final String CLIENT_PROVIDED_TIMESTAMP_KEY = "client_timestamp";

    private final IPccSandboxManager mService;
    private final Context mContext;
    private final Injector mInjector;
    private final Object mLock = new Object();

    @GuardedBy("mListeners")
    private final Map<Consumer<Integer>, IAuditModeStatusListener> mListeners = new ArrayMap<>();

    // Lazily initialized.
    private @Nullable List<PersistableBundle> mAuditLogBatch;

    /**
     * Creates an instance.
     *
     * @param service An interface to the backing service.
     * @param context A {@link Context}.
     */
    @Hide
    public PccSandboxManager(IPccSandboxManager service, Context context) {
        mService = service;
        mContext = context;
        mInjector = new Injector();
    }

    /**
     * Creates an instance with an injector.
     *
     * @param service An interface to the backing service.
     * @param context A {@link Context}.
     * @param injector An injector for testing.
     */
    @Hide
    @VisibleForTesting
    public PccSandboxManager(IPccSandboxManager service, Context context, Injector injector) {
        mService = service;
        mContext = context;
        mInjector = injector;
    }

    /**
     * Injector for testing.
     */
    @Hide
    @VisibleForTesting
    public static class Injector {
        /** Returns current client timestamp in nanoseconds. */
        public long clientTimestampNanos() {
            return SystemClock.elapsedRealtimeNanos();
        }

        /** Returns whether audit mode batching is enabled. */
        public boolean auditModeBatchingEnabled() {
            return PccProperties.audit_mode_batching_enabled().orElse(false);
        }

        /** Returns the max batch size for audit mode. */
        public int auditModeMaxBatchSize() {
            return PccProperties.audit_mode_max_batch_size().orElse(DEFAULT_MAX_BATCH_SIZE);
        }

        /** Returns the flush age in nanoseconds for audit mode. */
        public long auditModeFlushAgeNanos() {
            return PccProperties.audit_mode_flush_time_ms().orElse(DEFAULT_FLUSH_AGE_MS) * MS_TO_NS;
        }
    }

    /**
     * Returns whether the given UID belongs to a Private Compute Services (PCS) package. These are
     * packages that hold the {@link android.Manifest.permission#PROVIDE_PRIVATE_COMPUTE_SERVICES}.
     *
     * @param uid The UID to check.
     * @return {@code true} if the UID belongs to a PCS package, {@code false} otherwise.
     */
    @SuppressLint("RequiresPermission") // Method call doesn't require permission.
    public boolean isPrivateComputeServicesUid(int uid) {
        try {
            return mService.isPrivateComputeServicesUid(uid);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Returns whether the given package is considered a "Trusted System Component" by the
     * framework. This also includes Private Compute Services apps, which are an extension to the
     * framework's trust boundary. Trusted System components are allowed two-way communication with
     * the PCC components.
     *
     * @param uid The UID of the application.
     * @param packageName The package name of the application. This can be null when a single
     *     packagename isn't available, e.g. for SYSTEM_UID. If non-null, this API checks whether
     *     {@code uid} corresponds to {@code packageName}, and returns {@code false} if it doesn't.
     * @return {@code true} if the app is a trusted system component, {@code false} otherwise.
     */
    @RequiresNoPermission
    public boolean isPccTrustedSystemComponent(int uid, @Nullable String packageName) {
        try {
            return mService.isPccTrustedSystemComponent(uid, packageName);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Writes data to the audit log, if audit mode is enabled. Otherwise, does nothing.
     *
     * <p>Nested Bundles are supported up to a depth of 100.
     *
     * @param data The data to write to the audit log.
     */
    @RequiresNoPermission // Not gating sensitive functionality, and audit log is size-capped.
    public void writeToAuditLog(@NonNull PersistableBundle data) {
        if (mInjector.auditModeBatchingEnabled()) {
            addAuditEntryToBatchAndFlushIfNeeded(data);
            return;
        }
        try {
            mService.writeToAuditLog(data, mContext.getPackageName());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Requests the framework to start the non-PCC migration service of the calling application.
     *
     * <p>This is intended for PCC components to trigger a process outside the PCC sandbox to
     * perform tasks like data migration. The system will look for a service extending {@link
     * DataMigrationToPccService} in the application's manifest that is <b>not</b> marked as a PCC
     * component. If found, the non-PCC process is started and the service is invoked.
     *
     * <p>If the non-PCC process is already running, this ensures the migration service is
     * triggered. System unbinds from the service either when the service indicates it has
     * accepted/rejected the request, or failing that, after a timeout of {@link
     * DataMigrationToPccService#MIGRATION_TIMEOUT_MS}.
     *
     * @param executor The executor on which the callback will be invoked.
     * @param callback The callback to receive the result of the migration request.
     */
    @SuppressLint("RequiresPermission")
    public void startNonPccProcessForDataMigration(
            @NonNull @CallbackExecutor Executor executor,
            @NonNull OutcomeReceiver<MigrationRequestResult, MigrationException> callback) {
        try {
            mService.startNonPccProcessForDataMigration(
                    new IMigrationRequestResultReceiver.Stub() {
                        @Override
                        public void onResult(MigrationRequestResult result) {
                            executor.execute(() -> callback.onResult(result));
                        }

                        @Override
                        public void onError(int errorCode, String errorMessage) {
                            executor.execute(
                                    () ->
                                            callback.onError(
                                                    new MigrationException(
                                                            errorCode, errorMessage)));
                        }
                    });
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Adds the data to the local buffer, and flushes the buffer to system_server if necessary.
     * Returns true if the data was flushed. Thread-safe.
     */
    @VisibleForTesting
    boolean addAuditEntryToBatchAndFlushIfNeeded(@NonNull PersistableBundle data) {
        long time = mInjector.clientTimestampNanos();
        data.putLong(CLIENT_PROVIDED_TIMESTAMP_KEY, time);
        ArrayList<PersistableBundle> batchToSend = null;
        synchronized (mLock) {
            if (mAuditLogBatch == null) {
                mAuditLogBatch = new ArrayList<>(mInjector.auditModeMaxBatchSize());
            }
            mAuditLogBatch.add(data);

            boolean shouldFlush = false;
            if (mAuditLogBatch.size() >= mInjector.auditModeMaxBatchSize()) {
                shouldFlush = true;
            } else {
                // items are added in sequence, the first timestamp is the oldest.
                long firstTimestamp = mAuditLogBatch.get(0).getLong(CLIENT_PROVIDED_TIMESTAMP_KEY);
                if (time - firstTimestamp > mInjector.auditModeFlushAgeNanos()) {
                    shouldFlush = true;
                }
            }

            if (shouldFlush) {
                batchToSend = new ArrayList<>(mAuditLogBatch);
                mAuditLogBatch.clear();
            }
        }

        if (batchToSend != null) {
            try {
                mService.batchWriteToAuditLog(batchToSend, mContext.getPackageName());
                return true;
            } catch (RemoteException e) {
                throw e.rethrowFromSystemServer();
            }
        }
        return false;
    }

    /**
     * Initiates an egress request from a PCC process.
     *
     * <p>These requests may be subject to rate limits or user consent defined by the OS.
     * For exact details refer to the exact sub-class of the EgressRequest.
     *
     * @param request The base EgressRequest containing the payload and use-case.
     * @param executor The Executor on which the callback should be invoked.
     * @param callback The callback to receive the EgressResponse containing the status.
     * @throws SecurityException If the calling UID is not running in a valid Private
     *     Compute Core sandbox or the underlying feature (such as Proactive Assistance) is disabled.
     * @throws IllegalArgumentException If the {@code request} is invalid.
     * @throws IllegalStateException If the request cannot be processed due to the current state
     *     of the system (e.g. rate limit exceeded).
     * @throws NullPointerException If {@code request}, {@code executor}, or {@code callback} is
     *     {@code null}.
     */
    @FlaggedApi(android.app.privatecompute.flags.Flags.FLAG_ENABLE_PCC_ASSISTANT_EGRESS)
    public <T extends EgressResponse> void egressData(
            @NonNull EgressRequest<T> request,
            @NonNull @CallbackExecutor Executor executor,
            @NonNull OutcomeReceiver<T, PccEgressException> callback) {
        Objects.requireNonNull(request, "request must not be null");
        Objects.requireNonNull(executor, "executor must not be null");
        Objects.requireNonNull(callback, "callback must not be null");
        try {
            mService.egressData(
                    request,
                    new IEgressCallback.Stub() {
                        @Override
                        public void onResult(EgressResponse response) {
                            final T responseCast = (T) response;
                            final long token = Binder.clearCallingIdentity();
                            try {
                                executor.execute(
                                        () -> {
                                            if (responseCast != null) {
                                                callback.onResult(responseCast);
                                            } else {
                                                callback.onError(
                                                        new PccEgressException(
                                                                PccEgressException
                                                                        .ERROR_UNKNOWN));
                                            }
                                        });
                            } finally {
                                Binder.restoreCallingIdentity(token);
                            }
                        }

                        @Override
                        public void onError(PccEgressException error) {
                            final long token = Binder.clearCallingIdentity();
                            try {
                                executor.execute(
                                        () -> {
                                            callback.onError(error);
                                        });
                            } finally {
                                Binder.restoreCallingIdentity(token);
                            }
                        }
                    });
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Retrieves the audit log data entries based on the given query.
     *
     * <p>Exposed to trusted components holding the {@link
     * android.Manifest.permission#ACCESS_PRIVATE_COMPUTE_AUDIT_DATA} permission without payload
     * bundles.
     *
     * @param query The query parameters.
     * @param executor The Executor on which the callback should be invoked.
     * @param callback The callback to receive the resulting entries, sorted in chronological order
     *     (oldest first), or a {@link PccAuditException} on failure.
     * @throws SecurityException if the device is locked (Keyguard is active).
     */
    @SystemApi
    @RequiresPermission(
            value = android.Manifest.permission.ACCESS_PRIVATE_COMPUTE_AUDIT_DATA,
            conditional = true)
    @FlaggedApi(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void getAuditLogData(
            @NonNull AuditLogDataQuery query,
            @NonNull @CallbackExecutor Executor executor,
            @NonNull OutcomeReceiver<List<AuditLogDataEntry>, PccAuditException> callback) {
        Objects.requireNonNull(query, "query must not be null");
        Objects.requireNonNull(executor, "executor must not be null");
        Objects.requireNonNull(callback, "callback must not be null");
        try {
            mService.getAuditLogData(
                    query,
                    new IAuditLogDataCallback.Stub() {
                        @Override
                        public void onResult(ParceledListSlice<AuditLogDataEntry> results) {
                            final long identity = Binder.clearCallingIdentity();
                            try {
                                executor.execute(() -> callback.onResult(results.getList()));
                            } finally {
                                Binder.restoreCallingIdentity(identity);
                            }
                        }

                        @Override
                        public void onFailure(ParcelableException e) {
                            handleFailure(e, executor, callback);
                        }
                    });
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Clears the audit logs.
     *
     * <p>This is only intended for trusted components.
     *
     * @param executor The executor to run the callback on.
     * @param callback The callback to receive the outcome of the operation. Receives Void on
     *     success, or an {@link PccAuditException} on failure.
     * @throws SecurityException if the device is locked (Keyguard is active).
     */
    @SystemApi
    @RequiresPermission(
            value = android.Manifest.permission.MODIFY_PRIVATE_COMPUTE_AUDIT_STATE,
            conditional = true)
    @FlaggedApi(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void clearAuditLogs(
            @NonNull @CallbackExecutor Executor executor,
            @NonNull OutcomeReceiver<Void, PccAuditException> callback) {
        Objects.requireNonNull(executor, "executor must not be null");
        Objects.requireNonNull(callback, "callback must not be null");
        try {
            mService.clearAuditLogs(
                    new IResultCallback.Stub() {
                        @Override
                        public void onSuccess() {
                            final long identity = Binder.clearCallingIdentity();
                            try {
                                executor.execute(() -> callback.onResult(null));
                            } finally {
                                Binder.restoreCallingIdentity(identity);
                            }
                        }

                        @Override
                        public void onFailure(ParcelableException e) {
                            handleFailure(e, executor, callback);
                        }
                    });
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Returns the current audit mode status.
     *
     * @return The current audit mode status.
     */
    @SystemApi
    @RequiresPermission(android.Manifest.permission.ACCESS_PRIVATE_COMPUTE_AUDIT_DATA)
    @FlaggedApi(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public @AuditStatus int getAuditModeStatus() {
        try {
            return mService.getAuditModeStatus();
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Sets the audit mode status.
     *
     * @param status The audit status to set (OFF, LIMITED, or EXTENSIVE).
     * @param executor The executor to run the callback on.
     * @param callback The callback to receive the outcome of the operation. Receives Void on
     *     success, or an {@link PccAuditException} on failure.
     * @throws SecurityException if the device is locked (Keyguard is active).
     */
    @SystemApi
    @RequiresPermission(
            value = android.Manifest.permission.MODIFY_PRIVATE_COMPUTE_AUDIT_STATE,
            conditional = true)
    @FlaggedApi(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void setAuditModeStatus(
            @AuditStatus int status,
            @NonNull @CallbackExecutor Executor executor,
            @NonNull OutcomeReceiver<Void, PccAuditException> callback) {
        Objects.requireNonNull(executor, "executor must not be null");
        Objects.requireNonNull(callback, "callback must not be null");
        try {
            mService.setAuditModeStatus(
                    status,
                    new IResultCallback.Stub() {
                        @Override
                        public void onSuccess() {
                            final long identity = Binder.clearCallingIdentity();
                            try {
                                executor.execute(() -> callback.onResult(null));
                            } finally {
                                Binder.restoreCallingIdentity(identity);
                            }
                        }

                        @Override
                        public void onFailure(ParcelableException e) {
                            handleFailure(e, executor, callback);
                        }
                    });
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Registers a listener to be notified when the audit mode status changes.
     *
     * @param executor The executor on which to invoke the listener.
     * @param listener The listener to receive audit mode status updates.
     */
    @SystemApi
    @RequiresPermission(android.Manifest.permission.ACCESS_PRIVATE_COMPUTE_AUDIT_DATA)
    @FlaggedApi(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void registerAuditModeStatusListener(
            @NonNull @CallbackExecutor Executor executor, @NonNull Consumer<Integer> listener) {
        Objects.requireNonNull(executor, "executor must not be null");
        Objects.requireNonNull(listener, "listener must not be null");
        synchronized (mListeners) {
            if (mListeners.containsKey(listener)) {
                return;
            }
            IAuditModeStatusListener aidlListener =
                    new IAuditModeStatusListener.Stub() {
                        @Override
                        public void onAuditModeStatusChanged(int status) {
                            final long identity = Binder.clearCallingIdentity();
                            try {
                                executor.execute(() -> listener.accept(status));
                            } finally {
                                Binder.restoreCallingIdentity(identity);
                            }
                        }
                    };
            try {
                mService.registerAuditModeStatusListener(aidlListener);
                mListeners.put(listener, aidlListener);
            } catch (RemoteException e) {
                throw e.rethrowFromSystemServer();
            }
        }
    }

    /**
     * Unregisters a previously registered audit mode status listener.
     *
     * @param listener The listener to unregister.
     */
    @SystemApi
    @RequiresPermission(android.Manifest.permission.ACCESS_PRIVATE_COMPUTE_AUDIT_DATA)
    @FlaggedApi(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void unregisterAuditModeStatusListener(@NonNull Consumer<Integer> listener) {
        Objects.requireNonNull(listener, "listener must not be null");
        synchronized (mListeners) {
            IAuditModeStatusListener aidlListener = mListeners.remove(listener);
            if (aidlListener == null) {
                return;
            }
            try {
                mService.unregisterAuditModeStatusListener(aidlListener);
            } catch (RemoteException e) {
                throw e.rethrowFromSystemServer();
            }
        }
    }

    /**
     * Exports audit log data for the current user to the given ParcelFileDescriptor. The system
     * service will take ownership of the ParcelFileDescriptor and is responsible for closing it,
     * whether the operation succeeds or fails.
     *
     * @param targetPfd The ParcelFileDescriptor (opened in write mode, e.g., using "w" mode) where
     *     the log data will be written.
     * @param executor The Executor on which the callback should be invoked.
     * @param callback The callback to receive the outcome of the operation. Receives Void on
     *     success (the export has finished) or an {@link PccAuditException} on failure.
     */
    @SystemApi
    @RequiresPermission(android.Manifest.permission.ACCESS_PRIVATE_COMPUTE_AUDIT_DATA)
    @FlaggedApi(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void exportAuditLogData(
            @NonNull ParcelFileDescriptor targetPfd,
            @NonNull @CallbackExecutor Executor executor,
            @NonNull OutcomeReceiver<Void, PccAuditException> callback) {
        Objects.requireNonNull(targetPfd, "targetPfd must not be null");
        Objects.requireNonNull(executor, "executor must not be null");
        Objects.requireNonNull(callback, "callback must not be null");
        try {
            mService.exportAuditLogData(
                    targetPfd,
                    new IResultCallback.Stub() {
                        @Override
                        public void onSuccess() {
                            final long identity = Binder.clearCallingIdentity();
                            try {
                                executor.execute(() -> callback.onResult(null));
                            } finally {
                                Binder.restoreCallingIdentity(identity);
                            }
                        }

                        @Override
                        public void onFailure(ParcelableException e) {
                            handleFailure(e, executor, callback);
                        }
                    });
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        } finally {
            try {
                targetPfd.close();
            } catch (IOException e) {
                // Ignore
            }
        }
    }

    /**
     * Returns metadata about the audit log database.
     *
     * @param executor The executor to run the callback on.
     * @param callback The callback to receive the metadata. Receives {@link AuditLogMetadata} on
     *     success, or {@link PccAuditException} on failure.
     * @throws SecurityException if the caller does not hold the {@link
     *     android.Manifest.permission#ACCESS_PRIVATE_COMPUTE_AUDIT_DATA} permission, or if the
     *     device is locked (Keyguard is active).
     */
    @SystemApi
    @RequiresPermission(
            value = android.Manifest.permission.ACCESS_PRIVATE_COMPUTE_AUDIT_DATA,
            conditional = true)
    @FlaggedApi(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void getAuditLogMetadata(
            @NonNull @CallbackExecutor Executor executor,
            @NonNull OutcomeReceiver<AuditLogMetadata, PccAuditException> callback) {
        Objects.requireNonNull(executor, "executor must not be null");
        Objects.requireNonNull(callback, "callback must not be null");
        try {
            mService.getAuditLogMetadata(
                    new IAuditLogMetadataCallback.Stub() {
                        @Override
                        public void onResult(AuditLogMetadata metadata) {
                            final long identity = Binder.clearCallingIdentity();
                            try {
                                executor.execute(() -> callback.onResult(metadata));
                            } finally {
                                Binder.restoreCallingIdentity(identity);
                            }
                        }

                        @Override
                        public void onFailure(ParcelableException e) {
                            handleFailure(e, executor, callback);
                        }
                    });
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    private void handleFailure(
            @Nullable ParcelableException e,
            @NonNull Executor executor,
            @NonNull OutcomeReceiver<?, PccAuditException> callback) {
        final long identity = Binder.clearCallingIdentity();
        try {
            executor.execute(
                    () -> {
                        Throwable cause = e != null ? e.getCause() : null;
                        if (cause instanceof PccAuditException) {
                            callback.onError((PccAuditException) cause);
                        } else {
                            String msg = cause != null ? cause.getMessage() : null;
                            callback.onError(
                                    new PccAuditException(
                                            PccAuditException.ERROR_UNKNOWN, msg, cause));
                        }
                    });
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }
}
