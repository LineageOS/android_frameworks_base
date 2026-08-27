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

package com.android.server.appinteraction;

import static android.app.AppInteractionManager.REQUEST_ACCESS_RESULT_ALLOWED;
import static android.app.AppInteractionManager.REQUEST_ACCESS_RESULT_DENIED;
import static android.app.AppInteractionManager.REQUEST_ACCESS_RESULT_ONE_TIME;

import android.annotation.CallbackExecutor;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.PermissionManuallyEnforced;
import android.annotation.RequiresNoPermission;
import android.annotation.UserIdInt;
import android.app.AppInteractionAccessInfo;
import android.app.AppInteractionAccessServiceInterface;
import android.app.AppInteractionException;
import android.app.AppInteractionManager;
import android.app.AppInteractionManagerInternal;
import android.app.IAppInteractionManager;
import android.app.IAppInteractionSessionCreateCallback;
import android.app.IOnAppInteractionAccessChangeListener;
import android.content.Context;
import android.content.IntentSender;
import android.content.pm.PackageManager;
import android.os.Binder;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import android.os.RemoteException;
import android.os.UserHandle;
import android.os.UserManager;
import android.util.Slog;

import com.android.server.LocalServices;
import com.android.server.SystemService;

import java.io.FileDescriptor;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/** Service that manages app interactions access control. */
public class AppInteractionManagerService extends SystemService {
    private static final String TAG = "AppInteractionManagerService";

    @NonNull private final AppInteractionAccessServiceInterface mAppInteractionAccessService;

    @NonNull private final UserManager mUserManager;

    private final ServiceConfig mServiceConfig = new ServiceConfigImpl();

    private final AppInteractionManagerInternal mInternalService = new InternalService();

    public AppInteractionManagerService(Context context) {
        super(context);
        mAppInteractionAccessService =
                LocalServices.getService(AppInteractionAccessServiceInterface.class);
        mUserManager = context.getSystemService(UserManager.class);
    }

    @Override
    public void onStart() {
        LocalServices.addService(AppInteractionManagerInternal.class, mInternalService);
        publishBinderService(Context.APP_INTERACTION_SERVICE, new BinderService());
    }

    @Override
    public void onUserStarting(@NonNull TargetUser user) {
        mAppInteractionAccessService.onUserStarting(user.getUserIdentifier());
    }

    private final class InternalService implements AppInteractionManagerInternal {
        @Override
        public int checkAccess(
                @NonNull String interactorPackageName,
                @NonNull String targetPackageName,
                int userId,
                boolean allowCompatGranted
        ) {
            return mAppInteractionAccessService.checkAccess(interactorPackageName,
                    targetPackageName, userId, allowCompatGranted);
        }

        @Override
        @Nullable
        public IntentSender createRequestAccessIntentSender(@NonNull String interactorPackageName,
                @NonNull String[] targetPackageNames, @UserIdInt int userId, int displayId,
                @CallbackExecutor @NonNull Executor executor,
                @NonNull Consumer<@AppInteractionManager.RequestAccessResult int[]> callback
        ) {
            return mAppInteractionAccessService.createRequestAccessIntentSender(
                    interactorPackageName, targetPackageNames, userId, displayId, executor,
                    callback);
        }

        // This method must be in sync with
        // com.android.permissioncontroller.appinteraction.AppInteractionUtil.isAppInteractionUiEnabled
        @Override
        public boolean isAppInteractionUserControlSupported() {
            PackageManager packageManager = getContext().getPackageManager();
            if (packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
                    || packageManager.hasSystemFeature(PackageManager.FEATURE_AUTOMOTIVE)
                    || packageManager.hasSystemFeature(PackageManager.FEATURE_WATCH)) {
                return false;
            }
            return true;
        }
    }

    private final class BinderService extends IAppInteractionManager.Stub {
        @Override
        @PermissionManuallyEnforced
        public int handleShellCommand(
                @NonNull ParcelFileDescriptor in,
                @NonNull ParcelFileDescriptor out,
                @NonNull ParcelFileDescriptor err,
                @NonNull String[] args) {
            return new AppInteractionManagerServiceShellCommand()
                    .exec(
                            this,
                            in.getFileDescriptor(),
                            out.getFileDescriptor(),
                            err.getFileDescriptor(),
                            args);
        }

        @Override
        @PermissionManuallyEnforced
        public int getAccessFlags(String interactorPackageName, int interactorUserId,
                String targetPackageName, int targetUserId) throws RemoteException {
            return mAppInteractionAccessService.getAccessFlags(
                    interactorPackageName, interactorUserId, targetPackageName, targetUserId);
        }

        @Override
        @PermissionManuallyEnforced
        public boolean updateAccessFlags(
                String interactorPackageName,
                int interactorUserId,
                String targetPackageName,
                int targetUserId,
                int flagMask,
                int flags)
                throws RemoteException {
            return mAppInteractionAccessService.updateAccessFlags(interactorPackageName,
                    interactorUserId, targetPackageName, targetUserId, flagMask, flags);
        }

        @Override
        @PermissionManuallyEnforced
        public List<String> getInteractorPackageNames(int userId) throws RemoteException {
            return mAppInteractionAccessService.getInteractorPackageNames(userId);
        }

        @Override
        @PermissionManuallyEnforced
        public @Nullable Map<String, Integer> getInteractorAccessFlags(String packageName,
                int userId) throws RemoteException {
            return mAppInteractionAccessService.getInteractorAccessFlags(packageName, userId);
        }

        @Override
        @PermissionManuallyEnforced
        public @Nullable Map<String, Integer> getTargetAccessFlags(String packageName, int userId)
                throws RemoteException {
            return mAppInteractionAccessService.getTargetAccessFlags(packageName, userId);
        }

        @Override
        @PermissionManuallyEnforced
        @Nullable
        public AppInteractionAccessInfo getAccessInfo(String interactorPackageName,
                String targetPackageName, int userId) throws RemoteException {
            return mAppInteractionAccessService.getAccessInfo(interactorPackageName,
                    targetPackageName, userId);
        }

        @Override
        @PermissionManuallyEnforced
        public void addOnAccessChangedListener(
                @NonNull IOnAppInteractionAccessChangeListener listener, int userId) {
            mAppInteractionAccessService.addOnAccessChangedListener(listener, userId);
        }

        @Override
        @PermissionManuallyEnforced
        public void removeOnAccessChangedListener(
                @NonNull IOnAppInteractionAccessChangeListener listener, int userId) {
            mAppInteractionAccessService.removeOnAccessChangedListener(listener, userId);
        }

        @Override
        @RequiresNoPermission
        public void createSession(
                int displayId,
                @NonNull String callingPackageName,
                @NonNull String[] targetPackageNames,
                int targetUserId,
                @NonNull IAppInteractionSessionCreateCallback callback) {
            Objects.requireNonNull(callingPackageName);
            Objects.requireNonNull(targetPackageNames);
            Objects.requireNonNull(callback);

            int callingUid = Binder.getCallingUid();
            try {
                enforceNoCrossUserOrSecondaryProfileInteraction(targetUserId);
                validateCallingPackage(callingPackageName, callingUid);
            } catch (SecurityException e) {
                try {
                    callback.onError(AppInteractionException.ERROR_UNKNOWN, e.getMessage());
                } catch (RemoteException re) {
                    Slog.w(TAG, "Failed to send error callback", re);
                }
                return;
            }

            final long token = Binder.clearCallingIdentity();
            try {
                AppInteractionAccessRequestHelper.checkAccessAndRequestIfNeeded(
                        mInternalService,
                        callingPackageName,
                        Arrays.asList(targetPackageNames),
                        targetUserId,
                        displayId,
                        AppInteractionExecutors.THREAD_POOL_EXECUTOR,
                        new AppInteractionAccessRequestHelper.AccessRequestCallback() {
                            @Override
                            public void onSuccess(
                                    @NonNull List<String> allowThisTimePackageNames) {
                                AppInteractionSessionServer session =
                                        AppInteractionSessionServer.startSession(
                                                getContext(),
                                                targetUserId,
                                                callingUid,
                                                callingPackageName,
                                                displayId,
                                                new ArrayList<>(allowThisTimePackageNames),
                                                callback.asBinder(),
                                                mServiceConfig,
                                                mInternalService);
                                if (session == null) {
                                    try {
                                        callback.onError(
                                                AppInteractionException.ERROR_UNKNOWN,
                                                "Failed to start session");
                                    } catch (RemoteException re) {
                                        Slog.w(TAG, "Failed to send error callback", re);
                                    }
                                    return;
                                }
                                try {
                                    callback.onSessionCreated(session);
                                } catch (RemoteException e) {
                                    Slog.w(TAG, "Failed to send session callback", e);
                                }
                            }

                            @Override
                            public void onPending(@NonNull IntentSender intentSender) {
                                try {
                                    callback.onSessionPending(intentSender);
                                } catch (RemoteException e) {
                                    Slog.w(TAG, "Failed to send pending callback", e);
                                }
                            }

                            @Override
                            public void onError(int errorCode, @NonNull String errorMessage) {
                                try {
                                    callback.onError(errorCode, errorMessage);
                                } catch (RemoteException e) {
                                    Slog.w(TAG, "Failed to send error callback", e);
                                }
                            }
                        });
            } finally {
                Binder.restoreCallingIdentity(token);
            }
        }

        private void enforceNoCrossUserOrSecondaryProfileInteraction(int targetUserId) {
            int callingUid = Binder.getCallingUid();
            final long callingToken = Binder.clearCallingIdentity();
            try {
                UserHandle targetUserHandle = UserHandle.of(targetUserId);
                UserHandle callingUserHandle = UserHandle.getUserHandleForUid(callingUid);
                if (!callingUserHandle.equals(targetUserHandle)) {
                    throw new SecurityException(
                            "Permission denied while calling from uid "
                                    + callingUid
                                    + " with "
                                    + targetUserHandle
                                    + "; Cross user interaction is not allowed");
                }

                if (mUserManager.isProfile(targetUserHandle.getIdentifier())) {
                    throw new SecurityException(
                            "Permission denied while calling from secondary profile");
                }
            } finally {
                Binder.restoreCallingIdentity(callingToken);
            }
        }

        private void validateCallingPackage(@NonNull String callingPackage, int callingUid) {
            final long token = Binder.clearCallingIdentity();
            try {
                UserHandle callingUserHandle = UserHandle.getUserHandleForUid(callingUid);
                Context callingContext =
                    getContext().createContextAsUser(callingUserHandle, /* flags= */ 0);
                int claimedUid = getPackageUid(callingContext, callingPackage);
                if (claimedUid != callingUid) {
                    throw new SecurityException(
                            "Specified calling package ["
                                    + callingPackage
                                    + "] does not match the calling uid "
                                    + callingUid);
                }
            } finally {
                Binder.restoreCallingIdentity(token);
            }
        }

        private int getPackageUid(@NonNull Context context, @NonNull String packageName) {
            try {
                return context.getPackageManager().getPackageUid(packageName, /* flags= */ 0);
            } catch (PackageManager.NameNotFoundException e) {
                return Process.INVALID_UID;
            }
        }

        @Override
        @PermissionManuallyEnforced
        protected void dump(@NonNull FileDescriptor fd, @NonNull PrintWriter fout,
                @Nullable String[] args) {
            mAppInteractionAccessService.dump(fd, fout, args);
        }
    }
}
