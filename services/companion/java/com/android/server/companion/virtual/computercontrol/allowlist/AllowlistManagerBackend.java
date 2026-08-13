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
import android.os.allowlist.AllowlistManager;

import java.util.concurrent.Executor;

/**
 * Backend implementation that uses AllowlistManager.
 */
final class AllowlistManagerBackend implements AllowlistBackend {

    private final SignedPackageList mSessionOwnerAllowlist;
    private final SignedPackageList mAutomatableAppAllowlist;
    private final SignedPackageList mAutomatableAppDenylist;

    AllowlistManagerBackend(@NonNull AllowlistManager allowlistManager,
            @NonNull Executor callbackExecutor, @NonNull Runnable onAllowlistChanged) {
        mSessionOwnerAllowlist = new AllowlistManagerRemoteList(allowlistManager,
                AllowlistManager.ALLOWLIST_ID_COMPUTER_CONTROL_INTERACTOR, callbackExecutor,
                onAllowlistChanged);
        mAutomatableAppAllowlist = new AllowlistManagerRemoteList(allowlistManager,
                AllowlistManager.ALLOWLIST_ID_COMPUTER_CONTROL, callbackExecutor,
                true /* skipCertificateChecks */, true /* supportWildcards */,
                onAllowlistChanged);
        mAutomatableAppDenylist = new AllowlistManagerRemoteList(allowlistManager,
                AllowlistManager.ALLOWLIST_ID_COMPUTER_CONTROL_DENIED_TARGETS,
                callbackExecutor, true /* skipCertificateChecks */, true /* supportWildcards */,
                onAllowlistChanged);
    }

    @Override
    public void initialize() {
        // AllowlistManagerRemoteList uses lazy initialization in anyMatch().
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
    public void close() {
        // No-op.
    }

    void monitor() {
        mSessionOwnerAllowlist.monitor();
        mAutomatableAppAllowlist.monitor();
        mAutomatableAppDenylist.monitor();
    }
}
