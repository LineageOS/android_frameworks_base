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

package com.android.server.companion.datatransfer.continuity;

import static android.Manifest.permission.MODIFY_HANDOFF_SETTINGS;
import static android.Manifest.permission.READ_HANDOFF_SETTINGS;
import static android.Manifest.permission.READ_REMOTE_TASKS;
import static android.Manifest.permission.REQUEST_TASK_HANDOFF;

import static com.android.server.companion.utils.PermissionsUtils.enforceCallerIsSystemOrCanInteractWithUserId;

import android.annotation.EnforcePermission;
import android.annotation.NonNull;
import android.companion.datatransfer.continuity.IHandoffFeatureStateListener;
import android.companion.datatransfer.continuity.IHandoffRequestCallback;
import android.companion.datatransfer.continuity.IRemoteTaskListener;
import android.companion.datatransfer.continuity.ITaskContinuityManager;
import android.content.Context;
import android.os.Binder;
import android.os.ParcelFileDescriptor;

import com.android.server.companion.datatransfer.continuity.handoff.HandoffControllerCache;
import com.android.server.companion.datatransfer.continuity.handoff.settings.HandoffSettingsManager;
import com.android.server.companion.datatransfer.continuity.shell.HandoffShellCommand;
import com.android.server.companion.datatransfer.continuity.shell.TaskContinuityShellCommand;

import java.util.Objects;

/** Implementation of {@link ITaskContinuityManager} */
class TaskContinuityManagerServiceImpl extends ITaskContinuityManager.Stub {
    private final Context mContext;
    private final HandoffControllerCache mHandoffControllerCache;
    private final HandoffSettingsManager mHandoffSettingsManager;

    TaskContinuityManagerServiceImpl(
            @NonNull Context context,
            @NonNull HandoffControllerCache handoffControllerCache,
            @NonNull HandoffSettingsManager handoffSettingsManager) {
        super(android.os.PermissionEnforcer.fromContext(Objects.requireNonNull(context)));
        mContext = context;
        mHandoffControllerCache = Objects.requireNonNull(handoffControllerCache);
        mHandoffSettingsManager = Objects.requireNonNull(handoffSettingsManager);
    }

    @Override
    public int handleShellCommand(
            @NonNull ParcelFileDescriptor in,
            @NonNull ParcelFileDescriptor out,
            @NonNull ParcelFileDescriptor err,
            @NonNull String[] args) {
        return new TaskContinuityShellCommand(new HandoffShellCommand(mHandoffControllerCache))
                .exec(
                        this,
                        Objects.requireNonNull(in).getFileDescriptor(),
                        Objects.requireNonNull(out).getFileDescriptor(),
                        Objects.requireNonNull(err).getFileDescriptor(),
                        Objects.requireNonNull(args));
    }

    @Override
    @EnforcePermission(READ_REMOTE_TASKS)
    public void registerRemoteTaskListener(int userId, @NonNull IRemoteTaskListener listener) {
        registerRemoteTaskListener_enforcePermission();
        enforceCallerIsSystemOrCanInteractWithUserId(mContext, userId);
        mHandoffControllerCache
                .getOrCreateResource(userId)
                .registerTaskListener(Objects.requireNonNull(listener));
    }

    @Override
    @EnforcePermission(READ_REMOTE_TASKS)
    public void unregisterRemoteTaskListener(int userId, @NonNull IRemoteTaskListener listener) {
        unregisterRemoteTaskListener_enforcePermission();
        enforceCallerIsSystemOrCanInteractWithUserId(mContext, userId);
        mHandoffControllerCache
                .getOrCreateResource(userId)
                .unregisterTaskListener(Objects.requireNonNull(listener));
    }

    @Override
    @EnforcePermission(REQUEST_TASK_HANDOFF)
    public void requestHandoff(
            int userId,
            int associationId,
            int remoteTaskId,
            @NonNull IHandoffRequestCallback callback) {
        requestHandoff_enforcePermission();
        enforceCallerIsSystemOrCanInteractWithUserId(mContext, userId);

        Objects.requireNonNull(callback);

        final long ident = Binder.clearCallingIdentity();
        try {
            mHandoffControllerCache
                    .getOrCreateResource(userId)
                    .requestHandoff(associationId, remoteTaskId, callback);
        } finally {
            Binder.restoreCallingIdentity(ident);
        }
    }

    @Override
    @EnforcePermission(MODIFY_HANDOFF_SETTINGS)
    public void setHandoffForDeviceEnabled(int userId, boolean enabled) {
        setHandoffForDeviceEnabled_enforcePermission();
        enforceCallerIsSystemOrCanInteractWithUserId(mContext, userId);

        final long ident = Binder.clearCallingIdentity();
        try {
            mHandoffSettingsManager.setHandoffEnabledForUser(userId, enabled);
            updateHandoffEnablementForUser(userId);
        } finally {
            Binder.restoreCallingIdentity(ident);
        }
    }

    @Override
    @EnforcePermission(READ_HANDOFF_SETTINGS)
    public void registerHandoffFeatureStateListener(
            int userId, @NonNull IHandoffFeatureStateListener listener) {
        registerHandoffFeatureStateListener_enforcePermission();
        enforceCallerIsSystemOrCanInteractWithUserId(mContext, userId);

        final long ident = Binder.clearCallingIdentity();
        try {
            mHandoffSettingsManager.registerHandoffFeatureStateListener(
                    userId, Objects.requireNonNull(listener));
        } finally {
            Binder.restoreCallingIdentity(ident);
        }
    }

    @Override
    @EnforcePermission(READ_HANDOFF_SETTINGS)
    public void unregisterHandoffFeatureStateListener(
            int userId, @NonNull IHandoffFeatureStateListener listener) {
        unregisterHandoffFeatureStateListener_enforcePermission();
        enforceCallerIsSystemOrCanInteractWithUserId(mContext, userId);

        final long ident = Binder.clearCallingIdentity();
        try {
            mHandoffSettingsManager.unregisterHandoffFeatureStateListener(
                    userId, Objects.requireNonNull(listener));
        } finally {
            Binder.restoreCallingIdentity(ident);
        }
    }

    public void updateHandoffEnablementForUser(int userId) {
        if (mHandoffSettingsManager.isHandoffActiveForUser(userId)) {
            mHandoffControllerCache.getOrCreateResource(userId).enable();
        } else {
            mHandoffControllerCache.getOrCreateResource(userId).disable();
        }
    }
}
