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

package com.android.server.security.keychain;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.os.ServiceSpecificException;
import android.security.GrantedKeyInfo;
import android.security.KeyChainManager;
import android.security.keymaster.KeymasterCertificateChain;
import android.security.keystore.KeyGenParameterSpec;

import java.util.List;

/**
 * Implements {@link KeyChainManagerInternal} to provide APIs for other system_server components
 * like DevicePolicyManagerService. This class routes calls to the {@link KeyChainSystemService}.
 */
@Hide
public final class KeyChainLocalService extends KeyChainManagerInternal {

    private static final String TAG = "KeyChainLocalService";

    private final KeyChainSystemService mService;

    public KeyChainLocalService(@NonNull KeyChainSystemService service) {
        mService = service;
    }

    @Override
    public boolean installKeyPair(
            @NonNull byte[] pkcs8PrivateKey,
            @NonNull byte[] certificate,
            @Nullable byte[][] certificateChain,
            @NonNull KeyPairAlias keyPairAlias,
            @Nullable String installerPackage,
            int installerUserId) {
        return mService.installKeyPair(
                pkcs8PrivateKey, certificate, certificateChain, keyPairAlias,
                installerPackage, installerUserId);
    }

    @Override
    public KeymasterCertificateChain generateKeyPair(
            @NonNull String algorithm,
            @NonNull KeyGenParameterSpec keySpec,
            @NonNull KeyPairAlias keyPairAlias,
            @Nullable String installerPackage,
            int installerUserId)
            throws ServiceSpecificException {
        return mService.generateKeyPair(
                algorithm, keySpec, keyPairAlias, installerPackage, installerUserId);
    }

    @Override
    public boolean setKeyPairCertificate(
            @NonNull byte[] clientCertificate,
            @Nullable byte[] clientCertificateChain,
            @NonNull KeyPairAlias keyPairAlias) {
        return mService.setKeyPairCertificate(
                clientCertificate, clientCertificateChain, keyPairAlias);
    }

    @Override
    public boolean setGrant(int uid, @NonNull KeyPairAlias keyPairAlias, boolean granted) {
        return mService.setGrant(uid, keyPairAlias, granted);
    }

    @Override
    public int[] getGranteeUids(@NonNull KeyPairAlias keyPairAlias) {
        return mService.getGranteeUids(keyPairAlias);
    }

    @Override
    public boolean removeKeyPair(@NonNull KeyPairAlias keyPairAlias) {
        return mService.removeKeyPair(keyPairAlias);
    }

    @Override
    public boolean hasKeyPair(@NonNull KeyPairAlias keyPairAlias) {
        return mService.hasKeyPair(keyPairAlias);
    }

    @Override
    public boolean setKeyPairUserSelectable(
            @NonNull KeyPairAlias keyPairAlias, boolean isUserSelectable) {
        return mService.setKeyPairUserSelectable(keyPairAlias, isUserSelectable);
    }

    @Override
    public String getWifiKeyGrant(@NonNull KeyPairAlias keyPairAlias) {
        return mService.getWifiKeyGrant(keyPairAlias);
    }

    @Override
    public boolean hasWifiKeyGrant(@NonNull KeyPairAlias keyPairAlias) {
        return mService.hasWifiKeyGrant(keyPairAlias);
    }

    @Override
    public List<GrantedKeyInfo> getGrantedKeyPairs(
            int uid, @KeyChainManager.KeyPairScope int scope) {
        return mService.getGrantedKeyPairs(uid, scope);
    }
}

