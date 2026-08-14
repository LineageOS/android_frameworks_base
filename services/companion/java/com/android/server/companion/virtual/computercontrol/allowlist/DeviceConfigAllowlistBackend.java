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

package com.android.server.companion.virtual.computercontrol.allowlist;

import android.annotation.NonNull;
import android.content.pm.SigningDetails;
import android.provider.DeviceConfig;
import android.util.Slog;

import com.android.internal.annotations.VisibleForTesting;

import java.io.File;
import java.util.Set;
import java.util.concurrent.Executor;

/**
 * Backend implementation that uses DeviceConfig and local files.
 */
final class DeviceConfigAllowlistBackend implements AllowlistBackend,
        DeviceConfig.OnPropertiesChangedListener {
    private static final String TAG = "DeviceConfigAllowlistBackend";

    @VisibleForTesting
    static final String COMPUTER_CONTROL_NAMESPACE = "computer_control";
    @VisibleForTesting
    static final String COMPUTER_CONTROL_SESSION_OWNER_ALLOWLIST_KEY = "allowed_session_owner_apps";
    @VisibleForTesting
    static final String COMPUTER_CONTROL_AUTOMATABLE_APP_ALLOWLIST_KEY = "allowed_automatable_apps";
    @VisibleForTesting
    static final String COMPUTER_CONTROL_AUTOMATABLE_APP_DENYLIST_KEY = "blocked_automatable_apps";

    private final Executor mBackgroundExecutor;
    private final Runnable mOnAllowlistChanged;
    private final SignedPackageList mSessionOwnerAllowlist;
    private final SignedPackageList mAutomatableAppAllowlist;
    private final SignedPackageList mAutomatableAppDenylist;

    DeviceConfigAllowlistBackend(@NonNull Executor backgroundExecutor,
            @NonNull File agentAllowlistFile, @NonNull File automatableAppsAllowlistFile,
            @NonNull File automatableAppsDenylistFile,
            @NonNull Runnable onAllowlistChanged) {
        mBackgroundExecutor = backgroundExecutor;
        mOnAllowlistChanged = onAllowlistChanged;

        mSessionOwnerAllowlist = new DeviceConfigRemoteList(agentAllowlistFile,
                COMPUTER_CONTROL_SESSION_OWNER_ALLOWLIST_KEY);
        mAutomatableAppAllowlist = new DeviceConfigRemoteList(automatableAppsAllowlistFile,
                COMPUTER_CONTROL_AUTOMATABLE_APP_ALLOWLIST_KEY);
        mAutomatableAppDenylist = new DeviceConfigRemoteList(automatableAppsDenylistFile,
                COMPUTER_CONTROL_AUTOMATABLE_APP_DENYLIST_KEY);
    }

    @Override
    public void initialize() {
        mBackgroundExecutor.execute(() -> {
            mSessionOwnerAllowlist.update();
            mAutomatableAppAllowlist.update();
            mAutomatableAppDenylist.update();
        });
        DeviceConfig.addOnPropertiesChangedListener(
                COMPUTER_CONTROL_NAMESPACE, mBackgroundExecutor, this);
    }

    @Override
    public boolean isSessionOwnerAllowlisted(@NonNull String packageName,
            @NonNull SigningDetails signingDetails) {
        return mSessionOwnerAllowlist.anyMatch(packageName, signingDetails);
    }

    @Override
    public boolean isAutomatableAppAllowlisted(@NonNull String packageName,
            @NonNull SigningDetails signingDetails, boolean preinstalled) {
        return mAutomatableAppAllowlist.anyMatch(packageName, signingDetails, preinstalled);
    }

    @Override
    public boolean isAutomatableAppDenylisted(@NonNull String packageName,
            @NonNull SigningDetails signingDetails) {
        return mAutomatableAppDenylist.anyMatch(packageName, signingDetails);
    }

    @Override
    public void onPropertiesChanged(@NonNull DeviceConfig.Properties properties) {
        final Set<String> keySet = properties.getKeyset();
        boolean changed = false;
        if (keySet.contains(COMPUTER_CONTROL_SESSION_OWNER_ALLOWLIST_KEY)) {
            Slog.v(TAG, "DeviceConfig onPropertiesChanged: Updating session owner allowlist");
            mSessionOwnerAllowlist.update();
            changed = true;
        }
        if (keySet.contains(COMPUTER_CONTROL_AUTOMATABLE_APP_ALLOWLIST_KEY)) {
            Slog.v(TAG, "DeviceConfig onPropertiesChanged: Updating automatable app allowlist");
            mAutomatableAppAllowlist.update();
            changed = true;
        }
        if (keySet.contains(COMPUTER_CONTROL_AUTOMATABLE_APP_DENYLIST_KEY)) {
            Slog.v(TAG, "DeviceConfig onPropertiesChanged: Updating automatable app denylist");
            mAutomatableAppDenylist.update();
            changed = true;
        }
        if (changed) {
            notifyListener();
        }
    }

    private void notifyListener() {
        if (mOnAllowlistChanged != null) {
            mOnAllowlistChanged.run();
        }
    }

    @Override
    public void close() {
        DeviceConfig.removeOnPropertiesChangedListener(this);
    }

    void monitor() {
        mSessionOwnerAllowlist.monitor();
        mAutomatableAppAllowlist.monitor();
        mAutomatableAppDenylist.monitor();
    }
}
