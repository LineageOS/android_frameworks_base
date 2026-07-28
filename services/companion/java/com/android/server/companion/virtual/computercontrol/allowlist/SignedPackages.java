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
import android.util.Slog;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Represents a list of signed packages that are allowlisted or denylisted.
 */
final class SignedPackages {
    private static final String TAG = "SignedPackages";
    static final String INCLUDE_EVERYTHING_WILDCARD = "*";

    private final List<SignedPackage> mSignedPackages;
    private final boolean mIncludeEverything;

    SignedPackages(@NonNull List<SignedPackage> signedPackages) {
        this(signedPackages, false /* includeEverything */);
    }

    SignedPackages(boolean includeEverything) {
        this(Collections.emptyList(), includeEverything);
    }

    SignedPackages() {
        this(Collections.emptyList(), false /* includeEverything */);
    }

    private SignedPackages(@NonNull List<SignedPackage> signedPackages,
            boolean includeEverything) {
        mSignedPackages = signedPackages;
        mIncludeEverything = includeEverything;
    }

    boolean anyMatch(@NonNull String packageName, @NonNull SigningDetails signingDetails,
            boolean preinstalled) {
        if (mIncludeEverything) {
            Slog.i(TAG, "Allowlist match for package " + packageName
                    + " as it includes everything");
            return true;
        }

        for (int i = 0; i < mSignedPackages.size(); i++) {
            final SignedPackage allowlistedPackage = mSignedPackages.get(i);
            if (packageSignatureMatches(packageName, signingDetails, allowlistedPackage,
                    preinstalled)) {
                return true;
            }
        }
        return false;
    }

    private static boolean packageSignatureMatches(@NonNull String packageName,
            @NonNull SigningDetails signingDetails, @NonNull SignedPackage signedPackage,
            boolean preinstalled) {
        if (!Objects.equals(packageName, signedPackage.getPackageName())) {
            return false;
        }

        if (signedPackage.skipCertificateCheck()) {
            return true;
        }

        if (preinstalled && signedPackage.matchAnyPreinstalled()) {
            return true;
        }

        String certificateDigest = signedPackage.getCertificateDigest();
        if (certificateDigest == null) {
            return false;
        }

        return signingDetails.hasAncestorOrSelfWithDigest(Set.of(certificateDigest));
    }

    @NonNull
    List<String> getPackageNames() {
        if (mSignedPackages.isEmpty()) {
            return Collections.emptyList();
        }
        final List<String> packageNames = new ArrayList<>(mSignedPackages.size());
        for (int i = 0; i < mSignedPackages.size(); i++) {
            packageNames.add(mSignedPackages.get(i).getPackageName());
        }
        return packageNames;
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof SignedPackages that)) {
            return false;
        }
        return mIncludeEverything == that.mIncludeEverything && Objects.equals(
                mSignedPackages, that.mSignedPackages);
    }

    @Override
    public int hashCode() {
        return Objects.hash(mSignedPackages, mIncludeEverything);
    }

    @Override
    public String toString() {
        return "SignedPackages{" + "mSignedPackages=" + mSignedPackages
                + ", mIncludeEverything=" + mIncludeEverything + '}';
    }
}
