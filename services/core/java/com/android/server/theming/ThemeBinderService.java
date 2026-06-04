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

package com.android.server.theming;

import android.annotation.EnforcePermission;
import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.NonNull;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.theming.IThemeChangedCallback;
import android.content.theming.IThemeManager;
import android.content.theming.IThemeSettingsCallback;
import android.content.theming.ThemeInfo;
import android.content.theming.ThemeSettings;
import android.os.Binder;
import android.os.FabricatedOverlayInternal;
import android.os.Process;
import android.os.RemoteException;
import android.os.ResultReceiver;
import android.os.ShellCallback;
import android.os.UserHandle;

import java.io.FileDescriptor;
import java.io.PrintWriter;

/**
 * Public implementation of {@link IThemeManager}.
 *
 * <p>This class provides the public API for interacting with the theming service.
 * It handles incoming requests from other system services and applications,
 * delegating the actual theming operations to the {@link ThemeManagerInternal} class.
 */
@Hide
@FlaggedApi(android.server.Flags.FLAG_ENABLE_THEME_SERVICE)
public class ThemeBinderService extends IThemeManager.Stub {
    private final Context mContext;
    private final ThemeManagerInternal mLocalService;

    ThemeBinderService(Context context, ThemeManagerInternal localService) {
        mContext = context;
        mLocalService = localService;
    }

    @Override
    public FabricatedOverlayInternal generateDynamicColorOverlay(ThemeInfo options) {
        return executeWithClearCallingIdentity(
                userId -> mLocalService.generateDynamicColorOverlay(userId, options));
    }

    @Override
    public ThemeInfo getUserThemeInfo() throws RemoteException {
        return executeWithClearCallingIdentity(
                userId -> mLocalService.getUserThemeInfo(userId));
    }

    @Override
    public boolean registerThemeSettingsCallback(@NonNull IThemeSettingsCallback callback) {
        return executeWithClearCallingIdentity(
                userId -> mLocalService.registerThemeSettingsCallback(userId, callback));
    }

    @Override
    public boolean unregisterThemeSettingsCallback(@NonNull IThemeSettingsCallback callback) {
        return executeWithClearCallingIdentity(
                userId -> mLocalService.unregisterThemeSettingsCallback(userId, callback));
    }

    @Override
    public boolean registerThemeChangedCallback(@NonNull IThemeChangedCallback callback) {
        return executeWithClearCallingIdentity(
                userId -> mLocalService.registerThemeChangedCallback(userId, callback));
    }

    @Override
    public boolean unregisterThemeChangedCallback(@NonNull IThemeChangedCallback callback) {
        return executeWithClearCallingIdentity(
                userId -> mLocalService.unregisterThemeChangedCallback(userId, callback));
    }

    @Override
    @EnforcePermission(android.Manifest.permission.UPDATE_THEME_SETTINGS)
    public boolean updateThemeSettings(@NonNull ThemeSettings newSettings) {
        updateThemeSettings_enforcePermission();
        return executeWithClearCallingIdentity(
                userId -> mLocalService.updateThemeSettings(userId, newSettings));
    }

    @Override
    public ThemeSettings getThemeSettings() {
        return executeWithClearCallingIdentity(
                userId -> mLocalService.getThemeSettings(userId));
    }

    @Override
    public ThemeSettings getThemeSettingsOrDefault() {
        return executeWithClearCallingIdentity(
                userId -> mLocalService.getThemeSettingsOrDefault(userId));
    }

    @Override
    public void onShellCommand(FileDescriptor in, FileDescriptor out,
            FileDescriptor err, String[] args, ShellCallback callback,
            ResultReceiver resultReceiver) {
        final int callingUid = Binder.getCallingUid();
        if (callingUid != Process.SHELL_UID && callingUid != Process.ROOT_UID) {
            if (resultReceiver != null) {
                resultReceiver.send(-1, null);
            }
            return;
        }

        final long identity = Binder.clearCallingIdentity();
        try {
            new ThemeShellCommand(mContext, mLocalService)
                    .exec(this, in, out, err, args, callback, resultReceiver);
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }

    @Override
    public void dump(@NonNull FileDescriptor fd, @NonNull PrintWriter pw, String[] args) {
        if (mContext.checkCallingOrSelfPermission(android.Manifest.permission.DUMP)
                != PackageManager.PERMISSION_GRANTED) {
            pw.println(
                    "Permission Denial: can't dump theme service from pid=" + Binder.getCallingPid()
                            + ", uid=" + Binder.getCallingUid() + " without permission "
                            + android.Manifest.permission.DUMP);
            return;
        }
        super.dump(fd, pw, args);
        mLocalService.dump(pw);
    }

    @FunctionalInterface
    private interface ThemeBinderCall<T> {
        T run(int userId);
    }

    private <T> T executeWithClearCallingIdentity(@NonNull ThemeBinderCall<T> call) {
        final int userId = UserHandle.getUserId(Binder.getCallingUid());
        final long identity = Binder.clearCallingIdentity();
        try {
            return call.run(userId);
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }
}
