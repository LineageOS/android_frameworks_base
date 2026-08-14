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

package com.android.server.pm;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.content.pm.PackageInstaller;
import android.content.pm.SignedPackage;

import java.util.Objects;

/**
 * Encapsulates an allowlisted registered app store record containing its signing signatures
 * and app store metadata.
 */
@Hide
public final class RegisteredAppStoreRecord {
    @NonNull
    private final SignedPackage mSignedPackage;
    @NonNull
    private final PackageInstaller.RegisteredAppStoreInfo mRegisteredAppStoreInfo;
    private final boolean mIsRestricted;

    public RegisteredAppStoreRecord(@NonNull SignedPackage signedPackage,
            @NonNull PackageInstaller.RegisteredAppStoreInfo registeredAppStoreInfo,
            boolean isRestricted) {
        mSignedPackage = Objects.requireNonNull(signedPackage);
        mRegisteredAppStoreInfo = Objects.requireNonNull(registeredAppStoreInfo);
        mIsRestricted = isRestricted;
    }

    @NonNull
    public SignedPackage getSignedPackage() {
        return mSignedPackage;
    }

    @NonNull
    public PackageInstaller.RegisteredAppStoreInfo getRegisteredAppStoreInfo() {
        return mRegisteredAppStoreInfo;
    }

    public boolean isRestricted() {
        return mIsRestricted;
    }
}
