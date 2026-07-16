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

import android.content.pm.ParceledListSlice;
import android.content.pm.StringParceledListSlice;
import android.net.Uri;
import android.security.AppUriAuthenticationPolicy;
import android.security.GrantedKeyInfo;
import android.security.IKeyChainService;
import android.security.KeyChain;
import android.security.KeyStore2;
import android.security.keystore.ParcelableKeyGenParameterSpec;
import android.system.keystore2.Domain;
import android.system.keystore2.KeyDescriptor;

import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;


public class FakeIKeyChainService extends IKeyChainService.Stub {

    private final Map<String, byte[]> mCertificates = new HashMap<>();
    private final Map<String, byte[]> mCaCertificates = new HashMap<>();
    private final Map<String, Boolean> mGrantsDb = new HashMap<>();
    private final Map<String, Boolean> mSelectableMap = new HashMap<>();
    private final KeyStore2 mKeyStore2;
    private int mCallerUid = 1000; // Default dummy caller UID
    private final int mUserId;

    public FakeIKeyChainService(KeyStore2 keyStore2, int userId) {
        mKeyStore2 = keyStore2;
        mUserId = userId;
    }

    public void setCallerUid(int uid) {
        mCallerUid = uid;
    }

    @Override
    public int generateKeyPair(String algorithm, ParcelableKeyGenParameterSpec spec) {
        // Simulate success
        return KeyChain.KEY_GEN_SUCCESS;
    }

    @Override
    public byte[] getCertificate(String alias) {
        return mCertificates.get(alias);
    }

    @Override
    public byte[] getCaCertificates(String alias) {
        return mCaCertificates.get(alias);
    }

    @Override
    public boolean setGrant(int uid, String alias, boolean value) {
        mGrantsDb.put(uid + ":" + alias, value);
        if (!value) {
            try {
                KeyDescriptor descriptor = new KeyDescriptor();
                descriptor.domain = Domain.APP;
                // Add the userId as a prefix to simulate per-user Keychain keys.
                descriptor.alias = mUserId + "_" + alias;
                mKeyStore2.ungrant(descriptor, uid);
            } catch (Exception e) {
                // ignore in fake
            }
        }
        return true;
    }

    @Override
    public boolean hasGrant(int uid, String alias) {
        return mGrantsDb.getOrDefault(uid + ":" + alias, false);
    }

    @Override
    public ParceledListSlice<GrantedKeyInfo> getGrantedKeyPairs(int uid) {
        List<GrantedKeyInfo> result = new ArrayList<>();
        for (Map.Entry<String, Boolean> entry : mGrantsDb.entrySet()) {
            if (Boolean.TRUE.equals(entry.getValue()) && entry.getKey().startsWith(uid + ":")) {
                String alias = entry.getKey().substring((uid + ":").length());
                byte[] certBytes = getCertificate(alias);
                X509Certificate cert = certBytes != null ? KeyChain.toCertificate(certBytes) : null;
                result.add(new GrantedKeyInfo(alias, cert));
            }
        }
        return new ParceledListSlice<>(result);
    }


    @Override
    public String requestPrivateKey(String alias) {
        if (!hasGrant(mCallerUid, alias)) {
            return null;
        }
        try {
            KeyDescriptor descriptor = new KeyDescriptor();
            descriptor.domain = Domain.APP;
            // Add the userId as a prefix to simulate per-user Keychain keys.
            descriptor.alias = mUserId + "_" + alias;

            KeyDescriptor grant = mKeyStore2.grant(descriptor, mCallerUid, 1); // 1 for USE

            return "ks2_keychain_grant_id:" + String.format("%016X", grant.nspace);
        } catch (Exception e) {
            return null;
        }
    }

    // Helper methods for test setup
    /**
     * Helper method for test setup to put a certificate.
     */
    public void putCertificate(String alias, byte[] cert) {
        mCertificates.put(alias, cert);
    }

    /**
     * Helper method for test setup to put CA certificates.
     */
    public void putCaCertificates(String alias, byte[] certs) {
        mCaCertificates.put(alias, certs);
    }

    // Dummy implementations for the rest


    @Override
    public boolean isUserSelectable(String alias) {
        return mSelectableMap.getOrDefault(alias, false);
    }
    @Override
    public void setUserSelectable(String alias, boolean isUserSelectable) {
        mSelectableMap.put(alias, isUserSelectable);
    }
    @Override
    public boolean setKeyPairCertificate(String alias, byte[] userCert, byte[] certChain) {
        throw new UnsupportedOperationException();
    }
    @Override
    public String installCaCertificate(byte[] caCertificate) {
        throw new UnsupportedOperationException();
    }
    @Override
    public boolean installKeyPair(
            byte[] privateKey, byte[] userCert, byte[] certChain, String alias, int uid) {
        throw new UnsupportedOperationException();
    }
    @Override
    public boolean removeKeyPair(String alias) {
        mCertificates.remove(alias);
        return true;
    }
    @Override
    public boolean containsKeyPair(String alias) {
        throw new UnsupportedOperationException();
    }
    @Override
    public int[] getGrants(String alias) {
        throw new UnsupportedOperationException();
    }
    @Override
    public boolean deleteCaCertificate(String alias) {
        throw new UnsupportedOperationException();
    }
    @Override
    public boolean reset() {
        throw new UnsupportedOperationException();
    }
    @Override
    public StringParceledListSlice getUserCaAliases() {
        throw new UnsupportedOperationException();
    }
    @Override
    public StringParceledListSlice getSystemCaAliases() {
        throw new UnsupportedOperationException();
    }
    @Override
    public boolean containsCaAlias(String alias) {
        throw new UnsupportedOperationException();
    }
    @Override
    public byte[] getEncodedCaCertificate(String alias, boolean includeDeletedSystem) {
        throw new UnsupportedOperationException();
    }
    @Override
    public List<String> getCaCertificateChainAliases(
            String rootAlias, boolean includeDeletedSystem) {
        throw new UnsupportedOperationException();
    }
    @Override
    public void setCredentialManagementApp(
            String packageName, AppUriAuthenticationPolicy policy) {
        throw new UnsupportedOperationException();
    }
    @Override
    public boolean hasCredentialManagementApp() {
        throw new UnsupportedOperationException();
    }
    @Override
    public String getCredentialManagementAppPackageName() {
        throw new UnsupportedOperationException();
    }
    @Override
    public AppUriAuthenticationPolicy getCredentialManagementAppPolicy() {
        throw new UnsupportedOperationException();
    }
    @Override
    public String getPredefinedAliasForPackageAndUri(
            String packageName, Uri uri) {
        throw new UnsupportedOperationException();
    }
    @Override
    public void removeCredentialManagementApp() {
        throw new UnsupportedOperationException();
    }
    @Override
    public boolean isCredentialManagementApp(String packageName) {
        throw new UnsupportedOperationException();
    }
    @Override
    public String getWifiKeyGrantAsUser(String alias) {
        throw new UnsupportedOperationException();
    }
}
