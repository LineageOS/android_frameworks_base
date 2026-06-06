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

import java.util.Objects;

/**
 * Represents a package name and a signing certificate digest.
 */
final class SignedPackage {
    private static final String MATCH_ANY_PREINSTALLED = "PREINSTALLED";
    private final String mPackageName;
    @Nullable
    private final String mCertificateDigest;
    private final boolean mSkipCertificateCheck;

    SignedPackage(@NonNull String packageName, @NonNull String certificateDigest) {
        this(packageName, certificateDigest, false /* skipCertificateCheck */);
    }

    SignedPackage(@NonNull String packageName, @Nullable String certificateDigest,
            boolean skipCertificateCheck) {
        mPackageName = packageName;
        mCertificateDigest = certificateDigest;
        mSkipCertificateCheck = skipCertificateCheck;
    }

    @NonNull
    String getPackageName() {
        return mPackageName;
    }

    @Nullable
    String getCertificateDigest() {
        return mCertificateDigest;
    }

    boolean skipCertificateCheck() {
        return mSkipCertificateCheck;
    }

    boolean matchAnyPreinstalled() {
        return Objects.equals(mCertificateDigest, MATCH_ANY_PREINSTALLED);
    }

    @Override
    public String toString() {
        return mPackageName + ":" + mCertificateDigest + ":" + mSkipCertificateCheck;
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof SignedPackage that)) {
            return false;
        }
        return mSkipCertificateCheck == that.mSkipCertificateCheck
                && Objects.equals(mPackageName, that.mPackageName)
                && Objects.equals(mCertificateDigest, that.mCertificateDigest);
    }

    @Override
    public int hashCode() {
        return Objects.hash(mPackageName, mCertificateDigest, mSkipCertificateCheck);
    }
}
