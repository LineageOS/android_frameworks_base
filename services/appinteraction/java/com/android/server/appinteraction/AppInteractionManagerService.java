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

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.PermissionManuallyEnforced;
import android.annotation.RequiresNoPermission;
import android.app.AppInteractionAccessInfo;
import android.app.AppInteractionAccessServiceInterface;
import android.app.AppInteractionException;
import android.app.AppInteractionManager;
import android.app.IAppInteractionManager;
import android.app.IAppInteractionSessionCreateCallback;
import android.app.IOnAppInteractionAccessChangeListener;
import android.content.Context;
import android.content.Intent;
import android.os.Binder;
import android.os.RemoteException;
import android.os.UserHandle;
import android.os.UserManager;
import android.util.Slog;

import com.android.server.LocalServices;
import com.android.server.SystemService;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import android.os.ParcelFileDescriptor;

/** Service that manages app interactions access control. */
public class AppInteractionManagerService extends SystemService {
    private static final String TAG = "AppInteractionManagerService";

    @NonNull private final AppInteractionAccessServiceInterface mAppInteractionAccessService;

    @NonNull private final UserManager mUserManager;

    private final ServiceConfig mServiceConfig = new ServiceConfigImpl();

    public AppInteractionManagerService(Context context) {
        super(context);
        mAppInteractionAccessService =
                LocalServices.getService(AppInteractionAccessServiceInterface.class);
        mUserManager = context.getSystemService(UserManager.class);
    }

    @Override
    public void onStart() {
        publishBinderService(Context.APP_INTERACTION_SERVICE, new BinderService());
    }

    @Override
    public void onUserStarting(@NonNull TargetUser user) {
        mAppInteractionAccessService.onUserStarting(user.getUserIdentifier());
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
        @RequiresNoPermission
        @NonNull
        public Intent createRequestAccessIntent(@NonNull String targetPackageName) {
            Objects.requireNonNull(targetPackageName);
            Intent intent = new Intent(AppInteractionManager.ACTION_REQUEST_APP_INTERACTION_ACCESS);
            intent.putExtra(Intent.EXTRA_PACKAGE_NAME, targetPackageName);
            intent.setPackage(
                    getContext().getPackageManager().getPermissionControllerPackageName());
            return intent;
        }

        @Override
        @PermissionManuallyEnforced
        public int getAccessFlags(String agentPackageName, int agentUserId,
                String targetPackageName, int targetUserId) throws RemoteException {
            return mAppInteractionAccessService.getAccessFlags(
                    agentPackageName, agentUserId, targetPackageName, targetUserId);
        }

        @Override
        @PermissionManuallyEnforced
        public boolean updateAccessFlags(
                String agentPackageName,
                int agentUserId,
                String targetPackageName,
                int targetUserId,
                int flagMask,
                int flags)
                throws RemoteException {
            return mAppInteractionAccessService.updateAccessFlags(agentPackageName, agentUserId,
                    targetPackageName, targetUserId, flagMask, flags);
        }

        @Override
        @PermissionManuallyEnforced
        public int getAccessRequestState(String agentPackageName, int agentUserId,
                String targetPackageName, int targetUserId) throws RemoteException {
            return mAppInteractionAccessService.getAccessRequestState(
                    agentPackageName, agentUserId, targetPackageName, targetUserId);
        }

        @Override
        @PermissionManuallyEnforced
        public List<String> getAgentPackageNames(int userId) throws RemoteException {
            return mAppInteractionAccessService.getAgentPackageNames(userId);
        }

        @Override
        @PermissionManuallyEnforced
        public @Nullable Map<String, Integer> getAgentAccessFlags(String packageName, int userId)
                throws RemoteException {
            return mAppInteractionAccessService.getAgentAccessFlags(packageName, userId);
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
                int targetUserId, @NonNull IAppInteractionSessionCreateCallback callback) {
            try {
                enforceNoCrossUserOrSecondaryProfileInteraction(targetUserId);
            } catch (SecurityException e) {
                try {
                    callback.onError(AppInteractionException.ERROR_UNKNOWN, e.getMessage());
                } catch (RemoteException re) {
                    Slog.w(TAG, "Failed to send error callback", re);
                }
                return;
            }

            AppInteractionSessionServer session =
                    AppInteractionSessionServer.startSession(
                            targetUserId,
                            Binder.getCallingUid(),
                            callback.asBinder(),
                            mServiceConfig);
            if (session == null) {
                try {
                    callback.onError(
                            AppInteractionException.ERROR_UNKNOWN, "Failed to start session");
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
    }
}
