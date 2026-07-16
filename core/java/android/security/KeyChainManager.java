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

package android.security;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.RequiresPermission;
import android.annotation.SystemApi;
import android.annotation.SystemService;
import android.annotation.UserHandleAware;
import android.annotation.WorkerThread;
import android.content.Context;
import android.content.pm.ParceledListSlice;
import android.os.RemoteException;
import android.security.keystore.KeyPermanentlyInvalidatedException;
import android.util.Log;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.security.PrivateKey;
import java.security.UnrecoverableKeyException;
import java.security.cert.X509Certificate;
import java.util.Collections;
import java.util.List;

/**
 * Manages KeyChain certificates and grants.
 */
@SystemService(Context.KEYCHAIN_SERVICE)
@FlaggedApi(android.security.Flags.FLAG_ENABLE_DEVICE_CERTIFICATES)
public final class KeyChainManager {
    private static final String TAG = "KeyChainManager";

    private final Context mContext;
    private final IKeyChainManager mService;

    /**
     * Annotation for Key Pair scope.
     */
    @Hide
    @IntDef(prefix = {"KEYPAIR_SCOPE_"}, value = {
            KEYPAIR_SCOPE_USER,
            KEYPAIR_SCOPE_DEVICE
    })
    @Retention(RetentionPolicy.SOURCE)
    public @interface KeyPairScope {
    }

    /**
     * Scope indicating the key pair is installed device-wide and is visible
     * to all affiliated users on the device.
     */
    @FlaggedApi(android.security.Flags.FLAG_ENABLE_DEVICE_CERTIFICATES)
    public static final int KEYPAIR_SCOPE_DEVICE = 1;

    /**
     * Scope indicating the key pair is installed for the current user only.
     * This is the default scope for existing KeyChain credentials.
     */
    @FlaggedApi(android.security.Flags.FLAG_ENABLE_DEVICE_CERTIFICATES)
    public static final int KEYPAIR_SCOPE_USER = 2;

    @Hide
    public KeyChainManager(Context context, IKeyChainManager service) {
        mContext = context;
        mService = service;
    }

    /**
     * Returns the device-wide private key grant for the given alias.
     *
     * @param alias The alias of the key pair.
     * @return The grant string, or null if not granted or not a device key.
     * @hide
     */
    @Hide
    @Nullable
    public String requestDevicePrivateKey(@NonNull String alias) {
        try {
            return mService.requestDevicePrivateKey(alias);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Returns the private key for the given alias and scope.
     *
     * @param alias The alias of the desired key pair.
     * @param scope The scope to search ({@link #KEYPAIR_SCOPE_USER} or
     *              {@link #KEYPAIR_SCOPE_DEVICE}).
     * @return The {@link PrivateKey}, or {@code null} if no key exists for the given alias/scope
     *         or if access to the key is not granted.
     * @throws IllegalArgumentException if {@code scope} is invalid.
     */
    @Nullable
    @WorkerThread
    @FlaggedApi(android.security.Flags.FLAG_ENABLE_DEVICE_CERTIFICATES)
    public PrivateKey getPrivateKey(@NonNull String alias,
            @KeyPairScope int scope) {
        if (scope != KEYPAIR_SCOPE_USER && scope != KEYPAIR_SCOPE_DEVICE) {
            throw new IllegalArgumentException("Invalid scope: " + scope);
        }

        String grantString;
        if (scope == KEYPAIR_SCOPE_USER) {
            // For USER scope, bind directly to the KeyChain service from the client process.
            // This ensures the binder calling UID is the app's actual UID, allowing the
            // KeyChain app to correctly verify and apply the key grant in Keystore.
            // Going through the system server (KeyChainSystemService) would clear the calling
            // identity, making the caller SYSTEM_UID (1000) and causing Keystore to reject
            // the grant for the app.
            try (KeyChain.KeyChainConnection keyChainConnection =
                    KeyChain.bind(mContext.getApplicationContext())) {
                IKeyChainService keyChainService = keyChainConnection.getService();
                if (keyChainService == null) {
                    return null;
                }
                grantString = keyChainService.requestPrivateKey(alias);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                Log.w(TAG, "Interrupted while binding to KeyChainService", e);
                return null;
            } catch (RemoteException e) {
                Log.e(TAG, "RemoteException while requesting private key for alias: " + alias, e);
                return null;
            }
        } else {
            // DEVICE scope keys are managed by the system server.
            grantString = requestDevicePrivateKey(alias);
        }

        if (grantString == null) {
            return null;
        }
        try {
            return android.security.keystore2.AndroidKeyStoreProvider
                    .loadAndroidKeyStoreKeyPairFromKeystore(
                            KeyStore2.getInstance(),
                            KeyChain.getGrantDescriptor(grantString))
                    .getPrivate();
        } catch (UnrecoverableKeyException | KeyPermanentlyInvalidatedException e) {
            Log.e(TAG, "Failed to load key pair from Keystore for alias: " + alias, e);
            return null;
        }
    }

    /**
     * Returns the certificate chain of the given scoped certificate. Callable by the application
     * that installed the certificate, any app that has been granted access to the given alias,
     * as well as DPCs and their delegates.
     *
     * @param alias The alias of the desired certificate chain.
     * @param scope The scope to search ({@link #KEYPAIR_SCOPE_USER} or
     *              {@link #KEYPAIR_SCOPE_DEVICE}).
     * @return The list of {@link X509Certificate}s representing the chain, or an empty list if
     *         no certificate exists for the given alias/scope or if access to the key is not
     *         granted.
     * @throws IllegalArgumentException if {@code scope} is invalid.
     */
    @NonNull
    @FlaggedApi(android.security.Flags.FLAG_ENABLE_DEVICE_CERTIFICATES)
    public List<X509Certificate> getCertificateChain(
            @NonNull String alias,
            @KeyPairScope int scope) {
        if (scope != KEYPAIR_SCOPE_USER && scope != KEYPAIR_SCOPE_DEVICE) {
            throw new IllegalArgumentException("Invalid scope: " + scope);
        }

        byte[] certificateBytes = null;
        byte[] certChainBytes = null;
        try {
            certificateBytes = mService.getCertificate(alias, scope);
            if (certificateBytes == null) {
                return Collections.emptyList();
            }
            certChainBytes = mService.getCaCertificates(alias, scope);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }

        try {
            return KeyChain.parseCertificateChain(certificateBytes, certChainBytes);
        } catch (KeyChainException e) {
            Log.w(TAG, "Failed to parse certificate chain for alias: " + alias, e);
            return Collections.emptyList();
        }
    }

    /**
     * Returns a persistable grant string that allows WiFi stack to access the key in the specified
     * scope.
     *
     * @return grant string or null if key is not granted or doesn't exist.
     */
    @SystemApi
    @Nullable
    @RequiresPermission(android.Manifest.permission.MANAGE_WIFI_INTERFACES)
    @UserHandleAware
    @FlaggedApi(android.security.Flags.FLAG_ENABLE_DEVICE_CERTIFICATES)
    public String getWifiKeyGrant(
            @NonNull String alias, @KeyPairScope int scope) {
        try {
            return mService.getWifiKeyGrant(alias, scope, mContext.getUserId());
        } catch (RemoteException e) {
            Log.w(TAG, "Failed to get wifi key grant: connection error", e);
        }
        return null;
    }

    /**
     * Returns whether the key is granted to WiFi stack in the specified scope.
     */
    @SystemApi
    @RequiresPermission(android.Manifest.permission.MANAGE_WIFI_INTERFACES)
    @UserHandleAware
    @FlaggedApi(android.security.Flags.FLAG_ENABLE_DEVICE_CERTIFICATES)
    public boolean hasWifiKeyGrant(
            @NonNull String alias, @KeyPairScope int scope) {
        try {
            return mService.hasWifiKeyGrant(alias, scope, mContext.getUserId());
        } catch (RemoteException e) {
            Log.w(TAG, "Failed to query wifi key grant: connection error", e);
        }
        return false;
    }

    /**
     * Returns a list of granted keys that the calling app has access to for the specified scope.
     *
     * @param scope The scope of the key pair: {@link #KEYPAIR_SCOPE_USER} or
     *              {@link #KEYPAIR_SCOPE_DEVICE}.
     * @return A non-null list of {@link GrantedKeyInfo} objects.
     * @throws IllegalArgumentException if {@code scope} is invalid.
     */
    @FlaggedApi(android.security.Flags.FLAG_ENABLE_DEVICE_CERTIFICATES)
    @NonNull
    public List<GrantedKeyInfo> getGrantedKeyPairs(@KeyPairScope int scope) {
        try {
            ParceledListSlice<GrantedKeyInfo> slice = mService.getGrantedKeyPairs(scope);
            if (slice == null || slice.getList() == null) {
                return Collections.emptyList();
            }
            return slice.getList();
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }
}

