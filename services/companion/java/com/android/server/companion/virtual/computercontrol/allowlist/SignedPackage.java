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

import java.util.Objects;

/**
 * Represents a package name and a signing certificate digest.
 */
final class SignedPackage {
    private static final String MATCH_ANY_PREINSTALLED = "PREINSTALLED";
    private final String mPackageName;
    private final String mCertificateDigest;

    SignedPackage(@NonNull String packageName, @NonNull String certificateDigest) {
        mPackageName = packageName;
        mCertificateDigest = certificateDigest;
    }

    @NonNull
    String getPackageName() {
        return mPackageName;
    }

    @NonNull
    String getCertificateDigest() {
        return mCertificateDigest;
    }

    boolean matchAnyPreinstalled() {
        return Objects.equals(mCertificateDigest, MATCH_ANY_PREINSTALLED);
    }

    @Override
    public String toString() {
        return mPackageName + ":" + mCertificateDigest;
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof SignedPackage that)) {
            return false;
        }
        return Objects.equals(mPackageName, that.mPackageName)
                && Objects.equals(mCertificateDigest, that.mCertificateDigest);
    }

    @Override
    public int hashCode() {
        return Objects.hash(mPackageName, mCertificateDigest);
    }
}
