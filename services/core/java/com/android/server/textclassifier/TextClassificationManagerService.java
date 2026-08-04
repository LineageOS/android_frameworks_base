/*
 * Copyright (C) 2018 The Android Open Source Project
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

package com.android.server.textclassifier;

import static android.app.privatecompute.flags.Flags.implementBackoffOnPccServiceCrashV2;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.UserIdInt;
import android.app.AppGlobals;
import android.app.RemoteAction;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.IPackageManager;
import android.content.pm.PackageManager;
import android.content.pm.PackageManagerInternal;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Parcelable;
import android.os.Process;
import android.os.RemoteException;
import android.os.SystemClock;
import android.os.UserHandle;
import android.provider.DeviceConfig;
import android.service.textclassifier.ITextClassifierCallback;
import android.service.textclassifier.ITextClassifierService;
import android.service.textclassifier.TextClassifierService;
import android.service.textclassifier.TextClassifierService.ConnectionState;
import android.text.TextUtils;
import android.util.LruCache;
import android.util.Slog;
import android.util.SparseArray;
import android.view.textclassifier.ConversationAction;
import android.view.textclassifier.ConversationActions;
import android.view.textclassifier.SelectionEvent;
import android.view.textclassifier.SystemTextClassifierMetadata;
import android.view.textclassifier.TextClassification;
import android.view.textclassifier.TextClassificationConstants;
import android.view.textclassifier.TextClassificationContext;
import android.view.textclassifier.TextClassificationManager;
import android.view.textclassifier.TextClassificationSessionId;
import android.view.textclassifier.TextClassifierEvent;
import android.view.textclassifier.TextLanguage;
import android.view.textclassifier.TextLinks;
import android.view.textclassifier.TextSelection;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.content.PackageMonitor;
import com.android.internal.util.DumpUtils;
import com.android.internal.util.FunctionalUtils;
import com.android.internal.util.FunctionalUtils.ThrowingConsumer;
import com.android.internal.util.FunctionalUtils.ThrowingRunnable;
import com.android.internal.util.IndentingPrintWriter;
import com.android.internal.util.Preconditions;
import com.android.server.LocalServices;
import com.android.server.SystemService;
import com.android.server.textclassifier.personalcontext.PersonalContextBridge;
import com.android.server.textclassifier.personalcontext.PersonalContextBridgeImpl;

import java.io.FileDescriptor;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * A manager for TextClassifier services.
 * Apps bind to the TextClassificationManagerService for text classification. This service
 * reroutes calls to it to a {@link TextClassifierService} that it manages.
 */
public final class TextClassificationManagerService extends ITextClassifierService.Stub {

    private static final String LOG_TAG = "TextClassificationManagerService";

    // TODO: consider using device config to control it.
    private static final boolean DEBUG = false;

    private static final ITextClassifierCallback NO_OP_CALLBACK = new ITextClassifierCallback() {
        @Override
        public void onSuccess(Bundle result) {}

        @Override
        public void onFailure() {}

        @Override
        public IBinder asBinder() {
            return null;
        }
    };

    public static final class Lifecycle extends SystemService {

        private final TextClassificationManagerService mManagerService;

        public Lifecycle(Context context) {
            super(context);
            mManagerService = new TextClassificationManagerService(context);
        }

        @Override
        public void onStart() {
            try {
                publishBinderService(Context.TEXT_CLASSIFICATION_SERVICE, mManagerService);
                publishLocalService(
                        PersonalContextBridge.class, mManagerService.mPersonalContextBridge);
                mManagerService.startListenSettings();
                mManagerService.startTrackingPackageChanges();
            } catch (Throwable t) {
                // Starting this service is not critical to the running of this device and should
                // therefore not crash the device. If it fails, log the error and continue.
                Slog.e(LOG_TAG, "Could not start the TextClassificationManagerService.", t);
            }
        }

        @Override
        public void onUserStarting(@NonNull TargetUser user) {
            updatePackageStateForUser(user.getUserIdentifier());
            processAnyPendingWork(user.getUserIdentifier());
        }

        @Override
        public void onUserUnlocking(@NonNull TargetUser user) {
            // refresh if we failed earlier due to locked encrypted user
            updatePackageStateForUser(user.getUserIdentifier());
            // Rebind if we failed earlier due to locked encrypted user
            processAnyPendingWork(user.getUserIdentifier());
        }

        private void processAnyPendingWork(int userId) {
            synchronized (mManagerService.mLock) {
                mManagerService.getUserStateLocked(userId).bindIfHasPendingRequestsLocked();
            }
        }

        private void updatePackageStateForUser(int userId) {
            synchronized (mManagerService.mLock) {
                // Update the cached disable status, the TextClassfier may not be direct boot aware,
                // we should update the disable status after user unlock
                mManagerService.getUserStateLocked(userId).updatePackageStateLocked();
            }
        }

        @Override
        public void onUserStopping(@NonNull TargetUser user) {
            int userId = user.getUserIdentifier();

            synchronized (mManagerService.mLock) {
                UserState userState = mManagerService.peekUserStateLocked(userId);
                if (userState != null) {
                    userState.cleanupServiceLocked();
                    mManagerService.mUserStates.remove(userId);
                }
            }
        }

    }

    private final TextClassifierSettingsListener mSettingsListener;
    private final Context mContext;
    private final Object mLock;
    @GuardedBy("mLock")
    final SparseArray<UserState> mUserStates = new SparseArray<>();
    private final SessionCache mSessionCache;
    private final TextClassificationConstants mSettings;
    @Nullable
    private final String mDefaultTextClassifierPackage;
    @Nullable
    private final String mSystemTextClassifierPackage;
    private final PackageManagerInternal mPmInternal;
    private final MyPackageMonitor mPackageMonitor;
    private final PersonalContextBridge mPersonalContextBridge;

    private final Supplier<Long> mElapsedRealtimeSupplier;
    private final Supplier<IPackageManager> mPackageManagerSupplier;

    private TextClassificationManagerService(Context context) {
        this(context, SystemClock::elapsedRealtime, AppGlobals::getPackageManager);
    }

    @VisibleForTesting
    TextClassificationManagerService(
            Context context,
            Supplier<Long> elapsedRealtimeSupplier,
            Supplier<IPackageManager> packageManagerSupplier) {
        mContext = Objects.requireNonNull(context);
        mElapsedRealtimeSupplier = Objects.requireNonNull(elapsedRealtimeSupplier);
        mPackageManagerSupplier = Objects.requireNonNull(packageManagerSupplier);
        mLock = new Object();
        mSettings = new TextClassificationConstants();
        mSettingsListener = new TextClassifierSettingsListener(mContext);
        PackageManager packageManager = mContext.getPackageManager();
        mDefaultTextClassifierPackage = packageManager.getDefaultTextClassifierPackageName();
        mSystemTextClassifierPackage = packageManager.getSystemTextClassifierPackageName();
        mPmInternal = LocalServices.getService(PackageManagerInternal.class);
        mSessionCache = new SessionCache(mLock);
        mPackageMonitor = new MyPackageMonitor();
        mPersonalContextBridge = new PersonalContextBridgeImpl(
                new PersonalContextBridge.Config(mContext));
    }

    private void startListenSettings() {
        mSettingsListener.registerObserver();
    }

    private class MyPackageMonitor extends PackageMonitor {
        @Override
        public void onPackageAdded(String packageName, int uid) {
            notifyPackageInstallStatusChange(packageName, /* installed*/ true);
        }

        @Override
        public void onPackageRemoved(String packageName, int uid) {
            notifyPackageInstallStatusChange(packageName, /* installed= */ false);
        }

        @Override
        public void onPackageModified(String packageName) {
            final int userId = getChangingUserId();
            synchronized (mLock) {
                final UserState userState = getUserStateLocked(userId);
                final ServiceState serviceState = userState.getServiceStateLocked(packageName);
                if (serviceState != null) {
                    serviceState.onPackageModifiedLocked();
                }
            }
        }

        private void notifyPackageInstallStatusChange(String packageName, boolean installed) {
            final int userId = getChangingUserId();
            synchronized (mLock) {
                final UserState userState = getUserStateLocked(userId);
                final ServiceState serviceState = userState.getServiceStateLocked(packageName);
                if (serviceState != null) {
                    serviceState.onPackageInstallStatusChangeLocked(installed);
                }
            }
        }
    }

    void startTrackingPackageChanges() {
       mPackageMonitor.register(mContext, null,  UserHandle.ALL, true);
    }

    @Override
    public void onConnectedStateChanged(@ConnectionState int connected) {
    }

    @Override
    public void onSuggestSelection(
            @Nullable TextClassificationSessionId sessionId,
            TextSelection.Request request, ITextClassifierCallback callback)
            throws RemoteException {
        Objects.requireNonNull(request);
        Objects.requireNonNull(request.getSystemTextClassifierMetadata());

        handleRequest(
                request.getSystemTextClassifierMetadata(),
                /* verifyCallingPackage= */ true,
                /* attemptToBind= */ true,
                service -> service.onSuggestSelection(
                    sessionId, request, wrap(callback, Binder.getCallingUid())),
                "onSuggestSelection",
                callback);
    }

    @Override
    public void onClassifyText(
            @Nullable TextClassificationSessionId sessionId,
            TextClassification.Request request, ITextClassifierCallback callback)
            throws RemoteException {
        Objects.requireNonNull(request);
        Objects.requireNonNull(request.getSystemTextClassifierMetadata());

        final ITextClassifierCallback wrappedCallback =
                (sessionId != null && PersonalContextBridge.isPersonalContextEnabled(mContext))
                        ? mPersonalContextBridge.wrap(
                                mContext,
                                sessionId.getValue(),
                                request,
                                wrap(callback, Binder.getCallingUid()))
                        : wrap(callback, Binder.getCallingUid());

        handleRequest(
                request.getSystemTextClassifierMetadata(),
                /* verifyCallingPackage= */ true,
                /* attemptToBind= */ true,
                service -> service.onClassifyText(sessionId, request, wrappedCallback),
                "onClassifyText",
                callback);
        if (sessionId != null && PersonalContextBridge.isPersonalContextEnabled(mContext)) {
            // Since classifyText is called from the calling package, clear the calling identity
            // so that the context is system.
            Binder.withCleanCallingIdentity(() ->
                    mPersonalContextBridge.trigger(
                            request.getSystemTextClassifierMetadata().getUserId(),
                            sessionId.getValue(),
                            request)
            );
        }
    }

    @Override
    public void onGenerateLinks(
            @Nullable TextClassificationSessionId sessionId,
            TextLinks.Request request, ITextClassifierCallback callback)
            throws RemoteException {
        Objects.requireNonNull(request);
        Objects.requireNonNull(request.getSystemTextClassifierMetadata());

        handleRequest(
                request.getSystemTextClassifierMetadata(),
                /* verifyCallingPackage= */ true,
                /* attemptToBind= */ true,
                service -> service.onGenerateLinks(sessionId, request, callback),
                "onGenerateLinks",
                callback);
    }

    @Override
    public void onSelectionEvent(
            @Nullable TextClassificationSessionId sessionId, SelectionEvent event)
            throws RemoteException {
        Objects.requireNonNull(event);
        Objects.requireNonNull(event.getSystemTextClassifierMetadata());

        handleRequest(
                event.getSystemTextClassifierMetadata(),
                /* verifyCallingPackage= */ true,
                /* attemptToBind= */ true,
                service -> service.onSelectionEvent(sessionId, event),
                "onSelectionEvent",
                NO_OP_CALLBACK);
    }

    @Override
    public void onTextClassifierEvent(
            @Nullable TextClassificationSessionId sessionId,
            TextClassifierEvent event) throws RemoteException {
        Objects.requireNonNull(event);

        final TextClassificationContext eventContext = event.getEventContext();
        final SystemTextClassifierMetadata systemTcMetadata =
                eventContext != null ? eventContext.getSystemTextClassifierMetadata() : null;

        handleRequest(
                systemTcMetadata,
                /* verifyCallingPackage= */ true,
                /* attemptToBind= */ true,
                service -> service.onTextClassifierEvent(sessionId, event),
                "onTextClassifierEvent",
                NO_OP_CALLBACK);
    }

    @Override
    public void onDetectLanguage(
            @Nullable TextClassificationSessionId sessionId,
            TextLanguage.Request request,
            ITextClassifierCallback callback) throws RemoteException {
        Objects.requireNonNull(request);
        Objects.requireNonNull(request.getSystemTextClassifierMetadata());

        handleRequest(
                request.getSystemTextClassifierMetadata(),
                /* verifyCallingPackage= */ true,
                /* attemptToBind= */ true,
                service -> service.onDetectLanguage(sessionId, request, callback),
                "onDetectLanguage",
                callback);
    }

    @Override
    public void onSuggestConversationActions(
            @Nullable TextClassificationSessionId sessionId,
            ConversationActions.Request request,
            ITextClassifierCallback callback) throws RemoteException {
        Objects.requireNonNull(request);
        Objects.requireNonNull(request.getSystemTextClassifierMetadata());

        handleRequest(
                request.getSystemTextClassifierMetadata(),
                /* verifyCallingPackage= */ true,
                /* attemptToBind= */ true,
                service -> service.onSuggestConversationActions(
                        sessionId, request, wrap(callback, Binder.getCallingUid())),
                "onSuggestConversationActions",
                callback);
    }

    @Override
    public void onCreateTextClassificationSession(
            TextClassificationContext classificationContext, TextClassificationSessionId sessionId)
            throws RemoteException {
        Objects.requireNonNull(sessionId);
        Objects.requireNonNull(classificationContext);
        Objects.requireNonNull(classificationContext.getSystemTextClassifierMetadata());

        synchronized (mLock) {
            mSessionCache.put(sessionId, classificationContext);
        }
        handleRequest(
                classificationContext.getSystemTextClassifierMetadata(),
                /* verifyCallingPackage= */ true,
                /* attemptToBind= */ false,
                service -> {
                    service.onCreateTextClassificationSession(classificationContext, sessionId);
                },
                "onCreateTextClassificationSession",
                NO_OP_CALLBACK);
    }

    @Override
    public void onDestroyTextClassificationSession(TextClassificationSessionId sessionId)
            throws RemoteException {
        Objects.requireNonNull(sessionId);

        synchronized (mLock) {
            final StrippedTextClassificationContext textClassificationContext =
                    mSessionCache.get(sessionId.getToken());
            final int userId = textClassificationContext != null
                    ? textClassificationContext.userId
                    : UserHandle.getCallingUserId();
            final boolean useDefaultTextClassifier =
                    textClassificationContext == null
                            || textClassificationContext.useDefaultTextClassifier;
            final SystemTextClassifierMetadata sysTcMetadata = new SystemTextClassifierMetadata(
                    "", userId, useDefaultTextClassifier);

            handleRequest(
                    sysTcMetadata,
                    /* verifyCallingPackage= */ false,
                    /* attemptToBind= */ false,
                    service -> {
                        service.onDestroyTextClassificationSession(sessionId);
                        mSessionCache.remove(sessionId.getToken());
                    },
                    "onDestroyTextClassificationSession",
                    NO_OP_CALLBACK);
            mPersonalContextBridge.clearSession(sessionId.getValue());
        }
    }

    @GuardedBy("mLock")
    private UserState getUserStateLocked(int userId) {
        UserState result = mUserStates.get(userId);
        if (result == null) {
            result = new UserState(userId);
            mUserStates.put(userId, result);
        }
        return result;
    }

    @GuardedBy("mLock")
    UserState peekUserStateLocked(int userId) {
        return mUserStates.get(userId);
    }

    private int resolvePackageToUid(@Nullable String packageName, @UserIdInt int userId) {
        if (packageName == null) {
            return Process.INVALID_UID;
        }
        final PackageManager pm = mContext.getPackageManager();
        try {
            return pm.getPackageUidAsUser(packageName, userId);
        } catch (PackageManager.NameNotFoundException e) {
            Slog.e(LOG_TAG, "Could not get the UID for " + packageName);
        }
        return Process.INVALID_UID;
    }

    @Override
    protected void dump(FileDescriptor fd, PrintWriter fout, String[] args) {
        if (!DumpUtils.checkDumpPermission(mContext, LOG_TAG, fout)) return;
        IndentingPrintWriter pw = new IndentingPrintWriter(fout, "  ");

        // Create a TCM instance with the system server identity. TCM creates a ContentObserver
        // to listen for settings changes. It does not pass the checkContentProviderAccess check
        // if we are using the shell identity, because AMS does not track of processes spawn from
        // shell.
        Binder.withCleanCallingIdentity(
                () -> mContext.getSystemService(TextClassificationManager.class).dump(pw));

        pw.printPair("context", mContext);
        pw.println();
        pw.printPair("defaultTextClassifierPackage", mDefaultTextClassifierPackage);
        pw.println();
        pw.printPair("systemTextClassifierPackage", mSystemTextClassifierPackage);
        pw.println();
        synchronized (mLock) {
            int size = mUserStates.size();
            pw.print("Number user states: ");
            pw.println(size);
            if (size > 0) {
                for (int i = 0; i < size; i++) {
                    pw.increaseIndent();
                    UserState userState = mUserStates.valueAt(i);
                    pw.printPair("User", mUserStates.keyAt(i));
                    pw.println();
                    userState.dump(pw);
                    pw.decreaseIndent();
                }
            }
            pw.println("Number of active sessions: " + mSessionCache.size());
        }
    }

    // serviceState.shouldRejectNewRequestsLocked() is guarded by mLock
    @SuppressWarnings("GuardedBy")
    private void handleRequest(
            @Nullable SystemTextClassifierMetadata sysTcMetadata,
            boolean verifyCallingPackage,
            boolean attemptToBind,
            @NonNull ThrowingConsumer<ITextClassifierService> textClassifierServiceConsumer,
            @NonNull String methodName,
            @NonNull ITextClassifierCallback callback) throws RemoteException {
        Objects.requireNonNull(textClassifierServiceConsumer);
        Objects.requireNonNull(methodName);
        Objects.requireNonNull(callback);

        final int userId =
                sysTcMetadata == null ? UserHandle.getCallingUserId() : sysTcMetadata.getUserId();
        final String callingPackageName =
                sysTcMetadata == null ? null : sysTcMetadata.getCallingPackageName();
        final boolean useDefaultTextClassifier =
                sysTcMetadata == null ? true : sysTcMetadata.useDefaultTextClassifier();

        try {
            if (verifyCallingPackage) {
                validateCallingPackage(callingPackageName);
            }
            validateUser(userId);
        } catch (Exception e) {
            throw new RemoteException("Invalid request: " + e.getMessage(), e,
                    /* enableSuppression */ true, /* writableStackTrace */ true);
        }
        synchronized (mLock) {
            UserState userState = getUserStateLocked(userId);
            ServiceState serviceState =
                    userState.getServiceStateLocked(useDefaultTextClassifier);
            if (serviceState == null) {
                Slog.d(LOG_TAG, "No configured system TextClassifierService");
                callback.onFailure();
            } else if (!serviceState.isInstalledLocked() || !serviceState.isEnabledLocked()) {
                if (DEBUG) {
                    Slog.d(LOG_TAG,
                            serviceState.mPackageName + " is not available in user " + userId
                                    + ". Installed: " + serviceState.isInstalledLocked()
                                    + ", enabled:" + serviceState.isEnabledLocked());
                }
                callback.onFailure();
            } else if (attemptToBind
                    && (serviceState.shouldRejectNewRequestsLocked()
                            || !serviceState.bindLocked())) {
                Slog.d(LOG_TAG, "Unable to bind TextClassifierService at " + methodName);
                callback.onFailure();
            } else if (serviceState.isBoundLocked()) {
                if (!serviceState.checkRequestAcceptedLocked(Binder.getCallingUid(), methodName)) {
                    Slog.w(LOG_TAG, String.format("UID %d is not allowed to see the %s request",
                            Binder.getCallingUid(), methodName));
                    callback.onFailure();
                    return;
                }
                consumeServiceNoExceptLocked(textClassifierServiceConsumer, serviceState.mService);
            } else {
                if (!serviceState.mBinding && serviceState.mLastDisconnectTime == 0) {
                    serviceState.mLastDisconnectTime = mElapsedRealtimeSupplier.get();
                }
                if (serviceState.mLastDisconnectTime > 0
                        && (mElapsedRealtimeSupplier.get() - serviceState.mLastDisconnectTime)
                        > serviceState.PENDING_REQUEST_TIMEOUT_MS) {
                    Slog.w(
                            LOG_TAG, serviceState.mPackageName
                            + " has been disconnected for too long. Failing request.");
                    serviceState.handlePendingRequestsLocked();
                    callback.onFailure();
                    return;
                }
                serviceState.mPendingRequests.add(
                        new PendingRequest(
                                methodName,
                                () -> consumeServiceNoExceptLocked(
                                        textClassifierServiceConsumer, serviceState.mService),
                                callback::onFailure, callback.asBinder(),
                                this,
                                serviceState,
                                Binder.getCallingUid()));
            }
        }
    }

    private static void consumeServiceNoExceptLocked(
            @NonNull ThrowingConsumer<ITextClassifierService> textClassifierServiceConsumer,
            @Nullable ITextClassifierService service) {
        try {
            textClassifierServiceConsumer.accept(service);
        } catch (RuntimeException | Error e) {
            Slog.e(LOG_TAG, "Exception when consume textClassifierService: " + e);
        }
    }

    private static ITextClassifierCallback wrap(ITextClassifierCallback orig, int uid) {
        if (com.android.server.textclassifier.Flags.textclassifierSkipRedundantIconRewriting()) {
            // If the caller has full package visibility there's no need to rewrite any responses.
            try {
                if (AppGlobals.getPackageManager()
                                .checkUidPermission(
                                        android.Manifest.permission.QUERY_ALL_PACKAGES, uid)
                        == PackageManager.PERMISSION_GRANTED) {
                    return orig;
                }
            } catch (RemoteException exception) {
            }
        }
        return new CallbackWrapper(orig);
    }

    private void onTextClassifierServicePackageOverrideChanged(String overriddenPackage) {
        synchronized (mLock) {
            final int size = mUserStates.size();
            for (int i = 0; i < size; i++) {
                UserState userState = mUserStates.valueAt(i);
                userState.onTextClassifierServicePackageOverrideChangedLocked(overriddenPackage);
            }
        }
    }

    private static final class PendingRequest implements IBinder.DeathRecipient {

        private final int mUid;
        @Nullable
        private final String mName;
        @Nullable
        private final IBinder mBinder;
        @NonNull
        private final Runnable mRequest;
        @NonNull
        private final Runnable mOnServiceFailure;
        @GuardedBy("mLock")
        @NonNull
        private final ServiceState mServiceState;
        @NonNull
        private final TextClassificationManagerService mService;

        /**
         * Initializes a new pending request.
         *
         * @param request          action to perform when the service is bound
         * @param onServiceFailure action to perform when the service dies or disconnects
         * @param binder           binder to the process that made this pending request
         * @parm service           the TCMS instance.
         * @param serviceState     the service state of the service that will execute the request.
         * @param uid              the calling uid of the request.
         */
        PendingRequest(@Nullable String name,
                @NonNull ThrowingRunnable request, @NonNull ThrowingRunnable onServiceFailure,
                @Nullable IBinder binder,
                @NonNull TextClassificationManagerService service,
                @NonNull ServiceState serviceState, int uid) {
            mName = name;
            mRequest =
                    logOnFailure(Objects.requireNonNull(request), "handling pending request");
            mOnServiceFailure =
                    logOnFailure(Objects.requireNonNull(onServiceFailure),
                            "notifying callback of service failure");
            mBinder = binder;
            mService = service;
            mServiceState = Objects.requireNonNull(serviceState);
            if (mBinder != null) {
                try {
                    mBinder.linkToDeath(this, 0);
                } catch (RemoteException e) {
                    e.printStackTrace();
                }
            }
            mUid = uid;
        }

        @Override
        public void binderDied() {
            synchronized (mService.mLock) {
                // No need to handle this pending request anymore. Remove.
                removeLocked();
            }
        }

        @GuardedBy("mLock")
        private void removeLocked() {
            mServiceState.mPendingRequests.remove(this);
            if (mBinder != null) {
                mBinder.unlinkToDeath(this, 0);
            }
        }
    }

    private static Runnable logOnFailure(@Nullable ThrowingRunnable r, String opDesc) {
        if (r == null) return null;
        return FunctionalUtils.handleExceptions(r,
                e -> Slog.d(LOG_TAG, "Error " + opDesc + ": " + e.getMessage()));
    }

    private void validateCallingPackage(@Nullable String callingPackage)
            throws PackageManager.NameNotFoundException {
        if (callingPackage != null) {
            final int callingUid = Binder.getCallingUid();
            final int callingUserId = UserHandle.getCallingUserId();
            Preconditions.checkArgument(
                    mPmInternal.isSameApp(callingPackage, callingUid, callingUserId)
                            // Trust the system process:
                            || callingUid == android.os.Process.SYSTEM_UID,
                    "Invalid package name. callingPackage=%s, callingUid=%d", callingPackage,
                    callingUid);
        }
    }

    private void validateUser(@UserIdInt int userId) {
        Preconditions.checkArgument(userId != UserHandle.USER_NULL, "Null userId");
        final int callingUserId = UserHandle.getCallingUserId();
        if (callingUserId != userId) {
            mContext.enforceCallingOrSelfPermission(
                    android.Manifest.permission.INTERACT_ACROSS_USERS_FULL,
                    "Invalid userId. UserId=" + userId + ", CallingUserId=" + callingUserId);
        }
    }

    /**
     * Stores the stripped down version of {@link TextClassificationContext}s, i.e. {@link
     * StrippedTextClassificationContext},  keyed by {@link TextClassificationSessionId}. Sessions
     * are cleaned up automatically when the client process is dead.
     */
    static final class SessionCache {
        private static final int MAX_CACHE_SIZE = 100;

        @NonNull
        private final Object mLock;

        @NonNull
        private final DeathRecipient mDeathRecipient = new DeathRecipient() {
            @Override
            public void binderDied() {
                // no-op
            }

            @Override
            public void binderDied(IBinder who) {
                if (DEBUG) {
                    Slog.d(LOG_TAG, "binderDied for " + who);
                }
                remove(who);
            }
        };
        @NonNull
        @GuardedBy("mLock")
        private final LruCache<IBinder, StrippedTextClassificationContext>
                mCache = new LruCache<>(MAX_CACHE_SIZE) {
                    @Override
                    protected void entryRemoved(boolean evicted,
                            IBinder token,
                            StrippedTextClassificationContext oldValue,
                            StrippedTextClassificationContext newValue) {
                        if (evicted) {
                            // The remove(K) or put(K, V) should be handled
                            token.unlinkToDeath(mDeathRecipient, /* flags= */ 0);
                            // TODO(b/278160706): handle app process and TCS's behavior if the
                            //  session is removed by system server
                        }
                    }
                };

        SessionCache(@NonNull Object lock) {
            mLock = Objects.requireNonNull(lock);
        }

        void put(@NonNull TextClassificationSessionId sessionId,
                @NonNull TextClassificationContext textClassificationContext) {
            synchronized (mLock) {
                mCache.put(sessionId.getToken(),
                        new StrippedTextClassificationContext(textClassificationContext));
                try {
                    sessionId.getToken().linkToDeath(mDeathRecipient, /* flags= */ 0);
                } catch (RemoteException e) {
                    Slog.w(LOG_TAG, "SessionCache: Failed to link to death", e);
                }
            }
        }

        @Nullable
        StrippedTextClassificationContext get(@NonNull IBinder token) {
            Objects.requireNonNull(token);
            synchronized (mLock) {
                return mCache.get(token);
            }
        }

        void remove(@NonNull IBinder token) {
            Objects.requireNonNull(token);
            synchronized (mLock) {
                if (DEBUG) {
                    Slog.d(LOG_TAG, "SessionCache: remove for " + token);
                }
                if (token != null) {
                    try {
                        token.unlinkToDeath(mDeathRecipient, /* flags= */ 0);
                    } catch (NoSuchElementException e) {
                        if (DEBUG) {
                            Slog.d(LOG_TAG, "SessionCache: " + token + " was already unlinked.");
                        }
                    }
                }
                mCache.remove(token);
            }
        }

        int size() {
            synchronized (mLock) {
                return mCache.size();
            }
        }
    }

    /** A stripped down version of {@link TextClassificationContext}. */
    static class StrippedTextClassificationContext {
        @UserIdInt
        public final int userId;
        public final boolean useDefaultTextClassifier;

        StrippedTextClassificationContext(TextClassificationContext textClassificationContext) {
            SystemTextClassifierMetadata sysTcMetadata =
                    textClassificationContext.getSystemTextClassifierMetadata();
            userId = sysTcMetadata.getUserId();
            useDefaultTextClassifier = sysTcMetadata.useDefaultTextClassifier();
        }
    }

    private final class UserState {
        @UserIdInt
        final int mUserId;
        @Nullable
        private final ServiceState mDefaultServiceState;
        @Nullable
        private final ServiceState mSystemServiceState;
        @GuardedBy("mLock")
        @Nullable
        private ServiceState mUntrustedServiceState;

        private UserState(int userId) {
            mUserId = userId;
            mDefaultServiceState = TextUtils.isEmpty(mDefaultTextClassifierPackage)
                    ? null
                    : new ServiceState(userId, mDefaultTextClassifierPackage, /* isTrusted= */true);
            mSystemServiceState = TextUtils.isEmpty(mSystemTextClassifierPackage)
                    ? null
                    : new ServiceState(userId, mSystemTextClassifierPackage, /* isTrusted= */ true);
        }

        @GuardedBy("mLock")
        @Nullable
        ServiceState getServiceStateLocked(boolean useDefaultTextClassifier) {
            if (useDefaultTextClassifier) {
                return mDefaultServiceState;
            }
            String textClassifierServicePackageOverride =
                    Binder.withCleanCallingIdentity(
                            mSettings::getTextClassifierServicePackageOverride);
            if (!TextUtils.isEmpty(textClassifierServicePackageOverride)) {
                if (textClassifierServicePackageOverride.equals(mDefaultTextClassifierPackage)) {
                    return mDefaultServiceState;
                }
                if (textClassifierServicePackageOverride.equals(mSystemTextClassifierPackage)
                        && mSystemServiceState != null) {
                    return mSystemServiceState;
                }
                if (mUntrustedServiceState == null) {
                    mUntrustedServiceState =
                            new ServiceState(
                                    mUserId,
                                    textClassifierServicePackageOverride,
                                    /* isTrusted= */false);
                }
                return mUntrustedServiceState;
            }
            return mSystemServiceState != null ? mSystemServiceState : mDefaultServiceState;
        }

        @GuardedBy("mLock")
        void onTextClassifierServicePackageOverrideChangedLocked(String overriddenPackageName) {
            // The override config is just used for testing, and the flag value is not expected
            // to change often. So, let's keep it simple and just unbind all the services here. The
            // right service will be bound when the next request comes.
            for (ServiceState serviceState : getAllServiceStatesLocked()) {
                serviceState.unbindIfBoundLocked();
            }
            mUntrustedServiceState = null;
        }

        @GuardedBy("mLock")
        void bindIfHasPendingRequestsLocked() {
            for (ServiceState serviceState : getAllServiceStatesLocked()) {
                serviceState.bindIfHasPendingRequestsLocked();
            }
        }

        @GuardedBy("mLock")
        @SuppressWarnings("GuardedBy")
        // ErrorProne struggles with sibling inner class lock analysis
        void cleanupServiceLocked() {
            for (ServiceState serviceState : getAllServiceStatesLocked()) {
                if (serviceState.mConnection != null) {
                    serviceState.mConnection.cleanupService();
                    if (serviceState.mIsPccService && implementBackoffOnPccServiceCrashV2()) {
                        serviceState.mLastDisconnectTime = 0; // Avoid cooldown on voluntary unbind
                        serviceState.mLastCrashTime = 0;
                    }
                }
            }
        }

        @GuardedBy("mLock")
        @NonNull
        private List<ServiceState> getAllServiceStatesLocked() {
            List<ServiceState> serviceStates = new ArrayList<>();
            if (mDefaultServiceState != null) {
                serviceStates.add(mDefaultServiceState);
            }
            if (mSystemServiceState != null) {
                serviceStates.add(mSystemServiceState);
            }
            if (mUntrustedServiceState != null) {
                serviceStates.add(mUntrustedServiceState);
            }
            return serviceStates;
        }

        @GuardedBy("mLock")
        @Nullable
        private ServiceState getServiceStateLocked(String packageName) {
            for (ServiceState serviceState : getAllServiceStatesLocked()) {
                if (serviceState.mPackageName.equals(packageName)) {
                    return serviceState;
                }
            }
            return null;
        }

        @GuardedBy("mLock")
        private void updatePackageStateLocked() {
            for (ServiceState serviceState : getAllServiceStatesLocked()) {
                serviceState.updatePackageStateLocked();
            }
        }

        void dump(IndentingPrintWriter pw) {
            synchronized (mLock) {
                pw.increaseIndent();
                dump(pw, mDefaultServiceState, "Default");
                dump(pw, mSystemServiceState, "System");
                dump(pw, mUntrustedServiceState, "Untrusted");
                pw.decreaseIndent();
            }
        }

        private void dump(
                IndentingPrintWriter pw, @Nullable ServiceState serviceState, String name) {
            synchronized (mLock) {
                if (serviceState != null) {
                    pw.print(name + ": ");
                    serviceState.dump(pw);
                    pw.println();
                }
            }
        }
    }

    private final class ServiceState {
        private static final int MAX_PENDING_REQUESTS = 20;
        private static final long PENDING_REQUEST_TIMEOUT_MS = 10000;

        @UserIdInt
        final int mUserId;
        @NonNull
        final String mPackageName;
        @NonNull
        final TextClassifierServiceConnection mConnection;
        final boolean mIsTrusted;
        @GuardedBy("mLock")
        boolean mIsPccService;
        @Context.BindServiceFlagsBits
        final int mBindServiceFlags;
        @NonNull
        @GuardedBy("mLock")
        final FixedSizeQueue<PendingRequest> mPendingRequests =
                new FixedSizeQueue<>(MAX_PENDING_REQUESTS,
                        request -> {
                            Slog.w(LOG_TAG,
                                    String.format("Pending request[%s] is dropped", request.mName));
                            request.mOnServiceFailure.run();
                        });
        @Nullable
        @GuardedBy("mLock")
        ITextClassifierService mService;
        @GuardedBy("mLock")
        boolean mBinding;
        @Nullable
        @GuardedBy("mLock")
        ComponentName mBoundComponentName = null;
        @GuardedBy("mLock")
        int mBoundServiceUid = Process.INVALID_UID;
        @GuardedBy("mLock")
        boolean mInstalled;
        @GuardedBy("mLock")
        boolean mEnabled;
        @GuardedBy("mLock")
        long mLastDisconnectTime = 0;
        @GuardedBy("mLock")
        long mLastCrashTime = 0;

        private ServiceState(
                @UserIdInt int userId, @NonNull String packageName, boolean isTrusted) {
            mUserId = userId;
            mPackageName = packageName;
            mConnection = new TextClassifierServiceConnection(mUserId);
            mIsTrusted = isTrusted;
            mBindServiceFlags = createBindServiceFlags(packageName);
            mInstalled = isPackageInstalledForUser();
            mEnabled = isServiceEnabledForUser();
            mIsPccService = isPccServiceLocked();
        }

        @Context.BindServiceFlagsBits
        private int createBindServiceFlags(@NonNull String packageName) {
            int flags = Context.BIND_AUTO_CREATE | Context.BIND_FOREGROUND_SERVICE;
            if (!packageName.equals(mDefaultTextClassifierPackage)) {
                flags |= Context.BIND_RESTRICT_ASSOCIATIONS;
            }
            return flags;
        }

        private boolean isPackageInstalledForUser() {
            try {
                PackageManager packageManager = mContext.getPackageManager();
                return packageManager.getPackageInfoAsUser(mPackageName, 0, mUserId) != null;
            } catch (PackageManager.NameNotFoundException e) {
                return false;
            }
        }

        private boolean isServiceEnabledForUser() {
            PackageManager packageManager = mContext.getPackageManager();
            Intent intent = new Intent(TextClassifierService.SERVICE_INTERFACE);
            intent.setPackage(mPackageName);
            ResolveInfo resolveInfo = packageManager.resolveServiceAsUser(intent,
                    PackageManager.GET_SERVICES, mUserId);
            ServiceInfo serviceInfo = resolveInfo == null ? null : resolveInfo.serviceInfo;
            return serviceInfo != null;
        }

        private boolean isPccServiceLocked() {
            ComponentName componentName = getTextClassifierServiceComponent();
            if (componentName == null) {
                return false;
            }
            try {
                ServiceInfo serviceInfo = mPackageManagerSupplier.get()
                        .getServiceInfo(
                                componentName,
                                mIsTrusted ? PackageManager.MATCH_SYSTEM_ONLY : 0,
                                mUserId);
                if (serviceInfo == null) {
                    return false;
                }
                return (serviceInfo.flags & ServiceInfo.FLAG_RUN_IN_PCC_SANDBOX) != 0;
            } catch (RemoteException e) {
                Slog.e(LOG_TAG, "Error getting service info for " + componentName, e);
                return false;
            }
        }

        @GuardedBy("mLock")
        @NonNull
        private void onPackageInstallStatusChangeLocked(boolean installed) {
            mInstalled = installed;
            mIsPccService = isPccServiceLocked();
        }

        @GuardedBy("mLock")
        @NonNull
        private void onPackageModifiedLocked() {
            mEnabled = isServiceEnabledForUser();
            mIsPccService = isPccServiceLocked();
        }

        @GuardedBy("mLock")
        @NonNull
        private void updatePackageStateLocked() {
            mInstalled = isPackageInstalledForUser();
            mEnabled = isServiceEnabledForUser();
            mIsPccService = isPccServiceLocked();
        }

        @GuardedBy("mLock")
        boolean isInstalledLocked() {
            return mInstalled;
        }

        @GuardedBy("mLock")
        boolean isEnabledLocked() {
            return mEnabled;
        }

        @GuardedBy("mLock")
        boolean isBoundLocked() {
            return mService != null;
        }

        @GuardedBy("mLock")
        private void handlePendingRequestsLocked() {
            PendingRequest request;
            while ((request = mPendingRequests.poll()) != null) {
                if (isBoundLocked()) {
                    if (!checkRequestAcceptedLocked(request.mUid, request.mName)) {
                        Slog.w(LOG_TAG, String.format("UID %d is not allowed to see the %s request",
                                request.mUid, request.mName));
                        request.mOnServiceFailure.run();
                    } else {
                        request.mRequest.run();
                    }
                } else {
                    Slog.d(LOG_TAG, "Unable to bind TextClassifierService for PendingRequest "
                            + request.mName);
                    request.mOnServiceFailure.run();
                }

                if (request.mBinder != null) {
                    request.mBinder.unlinkToDeath(request, 0);
                }
            }
        }

        @GuardedBy("mLock")
        private boolean shouldRejectNewRequestsLocked() {
            // This cooldown works in harmony with ActivityManager's automatic
            // service restart backoff (triggered by BIND_AUTO_CREATE).
            //
            // 1. While the service is dead, we fail-fast/reject all incoming
            //    requests during the cooldown window. This protects AMS's
            //    scheduled restart delay, preventing client requests from
            //    forcing immediate expedited binds.
            // 2. Once AMS's restart delay expires and it reconnects the
            //    service, isBoundLocked() becomes true, bypassing the cooldown
            //    and resuming normal request processing.
            // 3. Thus, the actual quarantine duration is the minimum of
            //    AMS's backoff delay and this cooldown (which acts as a cap).
            if (isBoundLocked() || mBinding) {
                return false;
            }
            if (mLastCrashTime > 0 && mIsPccService && implementBackoffOnPccServiceCrashV2()) {
                long timeSinceDisconnect = mElapsedRealtimeSupplier.get() - mLastCrashTime;
                if (timeSinceDisconnect < mSettings.getStabilityCooldownDurationMs()) {
                    return true;
                }
            }
            return false;
        }

        @GuardedBy("mLock")
        private boolean bindIfHasPendingRequestsLocked() {
            return !mPendingRequests.isEmpty() && !shouldRejectNewRequestsLocked() && bindLocked();
        }

        @GuardedBy("mLock")
        void unbindIfBoundLocked() {
            if (isBoundLocked()) {
                Slog.v(LOG_TAG, "Unbinding " + mBoundComponentName + " for " + mUserId);
                mContext.unbindService(mConnection);
                mConnection.cleanupService();
                if (mIsPccService && implementBackoffOnPccServiceCrashV2()) {
                    mLastDisconnectTime = 0; // Avoid cooldown on voluntary unbind
                    mLastCrashTime = 0;
                }
            }
        }

        /**
         * @return true if the service is bound or in the process of being bound.
         *      Returns false otherwise.
         */
        @GuardedBy("mLock")
        private boolean bindLocked() {
            if (isBoundLocked() || mBinding) {
                return true;
            }

            if (mIsPccService && implementBackoffOnPccServiceCrashV2()) {
                // The stability cooldown has expired, so we are
                // initiating a new bind. However, because more than PENDING_REQUEST_TIMEOUT_MS
                // have passed since the crash, the framework's pending request timeout check
                // would immediately fail this incoming request.
                // To prevent this, we reset mLastDisconnectTime to now. This allows the triggering
                // request to be safely queued, while starting a fresh 10s safety window for the
                // active bind attempt.
                mLastDisconnectTime = mElapsedRealtimeSupplier.get();
                mLastCrashTime = 0;
            }

            // TODO: Handle bind timeout.
            final boolean willBind;
            final long identity = Binder.clearCallingIdentity();
            try {
                final ComponentName componentName = getTextClassifierServiceComponent();
                if (componentName == null) {
                    // Might happen if the storage is encrypted and the user is not unlocked
                    return false;
                }
                Intent serviceIntent = new Intent(TextClassifierService.SERVICE_INTERFACE)
                        .setComponent(componentName);
                Slog.d(LOG_TAG, "Binding to " + serviceIntent.getComponent());
                willBind = mContext.bindServiceAsUser(
                        serviceIntent, mConnection, mBindServiceFlags, UserHandle.of(mUserId));
                if (!willBind) {
                    Slog.e(LOG_TAG, "Could not bind to " + componentName);
                }
                mBinding = willBind;
            } finally {
                Binder.restoreCallingIdentity(identity);
            }
            return willBind;
        }

        @Nullable
        private ComponentName getTextClassifierServiceComponent() {
            return TextClassifierService.getServiceComponentName(
                    mContext,
                    mPackageName,
                    mIsTrusted ? PackageManager.MATCH_SYSTEM_ONLY : 0);
        }

        private void dump(IndentingPrintWriter pw) {
            pw.printPair("context", mContext);
            pw.printPair("userId", mUserId);
            synchronized (mLock) {
                pw.printPair("packageName", mPackageName);
                pw.printPair("installed", mInstalled);
                pw.printPair("enabled", mEnabled);
                pw.printPair("boundComponentName", mBoundComponentName);
                pw.printPair("isTrusted", mIsTrusted);
                pw.printPair("bindServiceFlags", mBindServiceFlags);
                pw.printPair("boundServiceUid", mBoundServiceUid);
                pw.printPair("binding", mBinding);
                pw.printPair("numOfPendingRequests", mPendingRequests.size());
            }
        }

        @GuardedBy("mLock")
        private boolean checkRequestAcceptedLocked(int requestUid, @NonNull String methodName) {
            if (mIsTrusted || mPmInternal.isSameApp(mPackageName, requestUid, mUserId)) {
                return true;
            }
            Slog.w(LOG_TAG, String.format(
                    "[%s] Non-default TextClassifierServices may only see text from the same uid.",
                    methodName));
            return false;
        }

        @GuardedBy("mLock")
        private void updateServiceInfoLocked(int userId, @Nullable ComponentName componentName) {
            mBoundComponentName = componentName;
            mBoundServiceUid =
                    mBoundComponentName == null
                            ? Process.INVALID_UID
                            : resolvePackageToUid(mBoundComponentName.getPackageName(), userId);
        }

        private final class TextClassifierServiceConnection implements ServiceConnection {

            @UserIdInt
            private final int mUserId;

            TextClassifierServiceConnection(int userId) {
                mUserId = userId;
            }

            @Override
            public void onServiceConnected(ComponentName name, IBinder service) {
                final ITextClassifierService tcService = ITextClassifierService.Stub.asInterface(
                        service);
                try {
                    tcService.onConnectedStateChanged(TextClassifierService.CONNECTED);
                } catch (RemoteException e) {
                    Slog.e(LOG_TAG, "error in onConnectedStateChanged");
                }
                init(tcService, name);
            }

            @Override
            public void onServiceDisconnected(ComponentName name) {
                Slog.i(LOG_TAG, "onServiceDisconnected called with " + name);
                cleanupService();
            }

            @Override
            public void onBindingDied(ComponentName name) {
                Slog.i(LOG_TAG, "onBindingDied called with " + name);
                cleanupService();
            }

            @Override
            public void onNullBinding(ComponentName name) {
                Slog.i(LOG_TAG, "onNullBinding called with " + name);
                cleanupService();
            }

            void cleanupService() {
                init(/* service */ null, /* name */ null);
            }

            private void init(@Nullable ITextClassifierService service,
                    @Nullable ComponentName name) {
                synchronized (mLock) {
                    mLastDisconnectTime = (service != null) ? 0 : mElapsedRealtimeSupplier.get();
                    mLastCrashTime = (service != null) ? 0 : mElapsedRealtimeSupplier.get();
                    mService = service;
                    mBinding = false;
                    updateServiceInfoLocked(mUserId, name);
                    handlePendingRequestsLocked();
                }
            }
        }
    }

    private final class TextClassifierSettingsListener implements
            DeviceConfig.OnPropertiesChangedListener {
        @NonNull
        private final Context mContext;
        @Nullable
        private String mServicePackageOverride;


        TextClassifierSettingsListener(Context context) {
            mContext = context;
            mServicePackageOverride = mSettings.getTextClassifierServicePackageOverride();
        }

        void registerObserver() {
            DeviceConfig.addOnPropertiesChangedListener(
                    DeviceConfig.NAMESPACE_TEXTCLASSIFIER,
                    mContext.getMainExecutor(),
                    this);
        }

        @Override
        public void onPropertiesChanged(DeviceConfig.Properties properties) {
            final String currentServicePackageOverride =
                    mSettings.getTextClassifierServicePackageOverride();
            if (TextUtils.equals(currentServicePackageOverride, mServicePackageOverride)) {
                return;
            }
            mServicePackageOverride = currentServicePackageOverride;
            onTextClassifierServicePackageOverrideChanged(currentServicePackageOverride);
        }
    }

    /**
     * Wraps an ITextClassifierCallback and modifies the response to it where necessary.
     */
    private static final class CallbackWrapper extends ITextClassifierCallback.Stub {

        private final ITextClassifierCallback mWrapped;

        CallbackWrapper(ITextClassifierCallback wrapped) {
            mWrapped = Objects.requireNonNull(wrapped);
        }

        @Override
        public void onSuccess(Bundle result) {
            final Parcelable parcelled = TextClassifierService.getResponse(result);
            if (parcelled instanceof TextClassification) {
                rewriteTextClassificationIcons(result);
            } else if (parcelled instanceof ConversationActions) {
                rewriteConversationActionsIcons(result);
            } else if (parcelled instanceof TextSelection) {
                rewriteTextSelectionIcons(result);
            } else {
                // do nothing.
            }
            try {
                mWrapped.onSuccess(result);
            } catch (RemoteException e) {
                Slog.e(LOG_TAG, "Callback error", e);
            }
        }

        private static void rewriteTextSelectionIcons(Bundle result) {
            final TextSelection textSelection = TextClassifierService.getResponse(result);
            if (textSelection.getTextClassification() == null) {
                return;
            }
            TextClassification newTextClassification =
                    rewriteTextClassificationIcons(textSelection.getTextClassification());
            if (newTextClassification == null) {
                return;
            }
            TextClassifierService.putResponse(
                    result,
                    textSelection.toBuilder()
                            .setTextClassification(newTextClassification)
                            .build());
        }

        /**
         * Returns a new {@link TextClassification} if any modification is made, {@code null}
         * otherwise.
         */
        @Nullable
        private static TextClassification rewriteTextClassificationIcons(
                TextClassification textClassification) {
            boolean rewrite = false;
            final List<RemoteAction> actions = textClassification.getActions();
            final int size = actions.size();
            final List<RemoteAction> validActions = new ArrayList<>(size);
            for (int i = 0; i < size; i++) {
                final RemoteAction action = actions.get(i);
                final RemoteAction validAction;
                if (shouldRewriteIcon(action)) {
                    rewrite = true;
                    validAction = validAction(action);
                } else {
                    validAction = action;
                }
                validActions.add(validAction);
            }
            return rewrite
                    ? textClassification
                            .toBuilder()
                            .clearActions()
                            .addActions(validActions)
                            .build()
                    : null;
        }

        private static void rewriteTextClassificationIcons(Bundle result) {
            final TextClassification classification = TextClassifierService.getResponse(result);
            TextClassification newTextClassification = rewriteTextClassificationIcons(
                    classification);
            if (newTextClassification != null) {
                TextClassifierService.putResponse(result, newTextClassification);
            }
        }

        private static void rewriteConversationActionsIcons(Bundle result) {
            final ConversationActions convActions = TextClassifierService.getResponse(result);
            boolean rewrite = false;
            final List<ConversationAction> origConvActions = convActions.getConversationActions();
            final int size = origConvActions.size();
            final List<ConversationAction> validConvActions = new ArrayList<>(size);
            for (int i = 0; i < size; i++) {
                final ConversationAction convAction = origConvActions.get(i);
                final ConversationAction validConvAction;
                if (shouldRewriteIcon(convAction.getAction())) {
                    rewrite = true;
                    validConvAction = convAction.toBuilder()
                            .setAction(validAction(convAction.getAction()))
                            .build();
                } else {
                    validConvAction = convAction;
                }
                validConvActions.add(validConvAction);
            }
            if (rewrite) {
                TextClassifierService.putResponse(
                        result,
                        new ConversationActions(validConvActions, convActions.getId()));
            }
        }

        private static RemoteAction validAction(RemoteAction action) {
            final RemoteAction newAction = new RemoteAction(
                    changeIcon(action.getIcon()),
                    action.getTitle(),
                    action.getContentDescription(),
                    action.getActionIntent());
            newAction.setEnabled(action.isEnabled());
            newAction.setShouldShowIcon(action.shouldShowIcon());
            return newAction;
        }

        private static boolean shouldRewriteIcon(@Nullable RemoteAction action) {
            // Check whether to rewrite the icon.
            // Rewrite icons to ensure that the icons do not:
            // 1. Leak package names
            // 2. are renderable in the client process.
            return action != null && action.getIcon().getType() == Icon.TYPE_RESOURCE;
        }

        /** Changes icon of type=RESOURCES to icon of type=URI. */
        private static Icon changeIcon(Icon icon) {
            final Uri uri = IconsUriHelper.getInstance()
                    .getContentUri(icon.getResPackage(), icon.getResId());
            return Icon.createWithContentUri(uri);
        }

        @Override
        public void onFailure() {
            try {
                mWrapped.onFailure();
            } catch (RemoteException e) {
                Slog.e(LOG_TAG, "Callback error", e);
            }
        }
    }
}
