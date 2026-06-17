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
import android.annotation.PermissionManuallyEnforced;
import android.annotation.RequiresNoPermission;
import android.app.AppInteractionAccessServiceInterface;
import android.app.AppInteractionManager;
import android.app.IAppInteractionManager;
import android.app.IOnAppInteractionAccessChangeListener;
import android.content.Context;
import android.content.Intent;
import android.os.RemoteException;
import android.util.ArraySet;

import com.android.server.LocalServices;
import com.android.server.SystemService;

import java.util.List;
import java.util.Objects;

/** Service that manages app interactions access control. */
public class AppInteractionManagerService extends SystemService {
    @NonNull
    private final AppInteractionAccessServiceInterface mAppInteractionAccessService;

    public AppInteractionManagerService(Context context) {
        super(context);
        mAppInteractionAccessService =
                LocalServices.getService(AppInteractionAccessServiceInterface.class);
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
        @RequiresNoPermission
        public void revokeSelfAccess(String targetPackageName) throws RemoteException {
            mAppInteractionAccessService.revokeSelfAccess(targetPackageName);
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
        public List<String> getValidAgents(int userId) throws RemoteException {
            return mAppInteractionAccessService.getValidAgents(userId);
        }

        @Override
        @PermissionManuallyEnforced
        public List<String> getValidTargets(int userId) throws RemoteException {
            final List<String> validTargets = mAppInteractionAccessService.getValidTargets(userId);
            final ArraySet<String> validPermissionOwnerTargets = new ArraySet<>();

            final int validTargetSize = validTargets.size();
            for (int i = 0; i < validTargetSize; i++) {
                final String target = validTargets.get(i);
                validPermissionOwnerTargets.add(target);
            }

            return List.copyOf(validPermissionOwnerTargets);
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
    }
}
