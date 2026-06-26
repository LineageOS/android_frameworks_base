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

package com.android.server.appfunctions;

import android.annotation.NonNull;
import android.content.Context;
import android.content.pm.PackageManagerInternal;
import android.content.pm.SigningDetails;
import android.util.ArraySet;

import com.android.server.LocalServices;
import com.android.server.pm.pkg.PackageStateInternal;

import java.util.Locale;
import java.util.Set;

public class PackageUtilsImpl implements PackageUtils {
    private static final String TAG = "PackageUtilsImpl";

    private final Context mContext;
    private final PackageManagerInternal mPmInternal;

    public PackageUtilsImpl(@NonNull Context context) {
        mContext = context;
        mPmInternal = LocalServices.getService(PackageManagerInternal.class);
    }

    @Override
    public boolean isPrivilegedOrKnownSigner(@NonNull String packageName) {
        if (mPmInternal == null) {
            return false;
        }
        PackageStateInternal pkgState = mPmInternal.getPackageStateInternal(packageName);
        if (pkgState == null) {
            return false;
        }
        return pkgState.isPrivileged() || isKnownSigner(pkgState);
    }

    private boolean isKnownSigner(@NonNull PackageStateInternal pkgState) {
        String[] knownSigners =
                mContext.getResources()
                        .getStringArray(
                                com.android.internal.R.array
                                        .config_executeAppFunctionsKnownSigners);
        if (knownSigners == null || knownSigners.length == 0) {
            return false;
        }

        Set<String> knownSignerSet = new ArraySet<>(knownSigners.length);
        for (String signer : knownSigners) {
            knownSignerSet.add(signer.toUpperCase(Locale.US));
        }

        SigningDetails signingDetails = pkgState.getSigningDetails();
        if (signingDetails == null) {
            return false;
        }

        return signingDetails.hasAncestorOrSelfWithDigest(knownSignerSet);
    }
}
