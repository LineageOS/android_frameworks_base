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
import android.annotation.Nullable;
import android.content.pm.SigningDetails;

import com.android.internal.annotations.GuardedBy;

import java.util.Collections;
import java.util.List;
import java.util.Objects;

/** Represents an allowlist/denylist of package names and signatures. */
class SignedPackageList {
    private final Object mLock = new Object();
    @GuardedBy("mLock")
    @Nullable
    private SignedPackages mSignedPackages = null;

    void monitor() {
        synchronized (mLock) { /* no-op */ }
    }

    boolean anyMatch(@NonNull String packageName,
            @NonNull SigningDetails signingDetails) {
        return anyMatch(packageName, signingDetails, false);
    }

    boolean anyMatch(@NonNull String packageName,
            @NonNull SigningDetails signingDetails, boolean preinstalled) {
        synchronized (mLock) {
            return mSignedPackages != null
                    && mSignedPackages.anyMatch(packageName, signingDetails, preinstalled);
        }
    }

    void setSignedPackages(SignedPackages signedPackages) {
        synchronized (mLock) {
            mSignedPackages = signedPackages;
        }
    }

    @NonNull
    List<String> getPackageNames() {
        synchronized (mLock) {
            return mSignedPackages != null ? mSignedPackages.getPackageNames()
                    : Collections.emptyList();
        }
    }

    boolean isSameSignedPackagesObject(@NonNull SignedPackages signedPackages) {
        synchronized (mLock) {
            return Objects.equals(signedPackages, mSignedPackages);
        }
    }

    /**
     * Triggers an update of the list.
     */
    void update() {
    }
}

