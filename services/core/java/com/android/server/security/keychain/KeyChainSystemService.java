/*
 * Copyright (C) 2017 The Android Open Source Project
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

import static android.os.PowerWhitelistManager.REASON_KEY_CHAIN;

import android.annotation.EnforcePermission;
import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.RequiresNoPermission;
import android.app.admin.DevicePolicyManager;
import android.app.admin.DevicePolicyManagerInternal;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ParceledListSlice;
import android.content.pm.UserInfo;
import android.hardware.security.keymint.ErrorCode;
import android.os.Binder;
import android.os.IBinder;
import android.os.Process;
import android.os.RemoteException;
import android.os.ServiceSpecificException;
import android.os.UserHandle;
import android.os.UserManager;
import android.security.Flags;
import android.security.GrantedKeyInfo;
import android.security.IKeyChainManager;
import android.security.IKeyChainService;
import android.security.KeyChain;
import android.security.KeyChain.KeyChainConnection;
import android.security.KeyChainException;
import android.security.KeyChainManager;
import android.security.KeyStore2;
import android.security.keymaster.KeymasterCertificateChain;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.security.keystore.ParcelableKeyGenParameterSpec;
import android.security.keystore.StrongBoxUnavailableException;
import android.security.keystore2.AndroidKeyStoreLoadStoreParameter;
import android.system.keystore2.Domain;
import android.system.keystore2.KeyDescriptor;
import android.system.keystore2.KeyPermission;
import android.text.TextUtils;
import android.util.Slog;

import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.util.Preconditions;
import com.android.server.DeviceIdleInternal;
import com.android.server.LocalServices;
import com.android.server.SystemService;
import com.android.server.pm.UserManagerInternal;
import com.android.server.pm.UserManagerInternal.UserLifecycleListener;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintWriter;
import java.security.InvalidAlgorithmParameterException;
import java.security.Key;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.security.NoSuchAlgorithmException;
import java.security.NoSuchProviderException;
import java.security.PrivateKey;
import java.security.ProviderException;
import java.security.UnrecoverableKeyException;
import java.security.cert.Certificate;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

/**
 * System service for managing KeyChain operations and certificate storage.
 * It distinguishes between device-scoped and user-scoped certificates:
 *
 * <ul>
 *   <li><b>Device-scoped certificates:</b> This service directly manages the storage,
 *       retrieval, and access control for certificates that are shared across all
 *       affiliated users on the device.
 *   <li><b>User-scoped certificates:</b> Operations on traditional user-specific
 *       certificates are delegated to the {@code com.android.keychain} app running
 *       within the respective user profile, via the {@link android.security.IKeyChainService}
 *       interface.
 * </ul>
 *
 * <p>
 * This service also publishes the {@link KeyChainLocalService} interface, allowing
 * other components within the system server to interact with it efficiently without
 * full Binder IPC overhead.
 * <p>
 * This dual responsibility marks a shift in KeyChain architecture, moving core
 * device-level logic into the system server while still leveraging the existing
 * KeyChain app for per-user credential management.
 * <p>
 * With the introduction of background check, PACKAGE_* broadcasts (_ADDED, _REMOVED, _REPLACED)
 * aren't received when the KeyChain app is in the background, which is bad as it uses those to
 * drive internal cleanup.
 * <p>
 *
 * TODO (b/35968281) The long-term goal is to potentially centralize more logic here.
 */
@Hide
public class KeyChainSystemService extends SystemService {

    private static final String TAG = "KeyChainSystemService";

    private final Context mContext;
    private final Injector mInjector;
    private final KeyChainStorage mStorage;
    private final UserManager mUserManager;

    private final UserLifecycleListener mUserLifecycleListener = new UserLifecycleListener() {
        @Override
        public void onUserRemoved(UserInfo user) {
            mStorage.cleanGrantsForUser(user.id);
            mStorage.cleanMetadataForUser(user.id);
        }
    };

    /**
     * Injector for dependency injection to enable testing.
     */
    @VisibleForTesting
    static class Injector {
        private final Context mContext;

        /**
         * Constructor.
         */
        Injector(Context context) {
            mContext = context;
        }

        /**
         * Returns the DeviceIdleInternal service.
         */
        public DeviceIdleInternal getDeviceIdleInternal() {
            return LocalServices.getService(DeviceIdleInternal.class);
        }

        /**
         * Returns the PackageManager.
         */
        public PackageManager getPackageManager() {
            return mContext.getPackageManager();
        }

        /**
         * Binds to the KeyChain service.
         */
        public KeyChainConnection bindToKeyChain(UserHandle user) throws InterruptedException {
            return KeyChain.bindAsUser(mContext, user);
        }

        /**
         * Returns the KeyStore2 instance.
         */
        public KeyStore2 getKeyStore2() {
            return KeyStore2.getInstance();
        }

        /**
         * Returns a KeyPairGenerator instance.
         */
        public KeyPairGenerator getKeyPairGenerator(String algorithm)
                throws NoSuchAlgorithmException, NoSuchProviderException {
            return KeyPairGenerator.getInstance(algorithm, "AndroidKeyStore");
        }

        /**
         * Returns a KeyStore instance.
         */
        public KeyStore getKeyStore() throws KeyStoreException {
            return KeyStore.getInstance("AndroidKeyStore");
        }

        /**
         * Returns the KeyChainStorage instance.
         */
        public KeyChainStorage getKeyChainStorage() {
            return new KeyChainStorage(mContext);
        }

        /**
         * Returns the UserManager service.
         */
        public UserManager getUserManager() {
            return mContext.getSystemService(UserManager.class);
        }

        /**
         * Returns the UserManagerInternal service.
         */
        public UserManagerInternal getUserManagerInternal() {
            return LocalServices.getService(UserManagerInternal.class);
        }

        /**
         * Publishes the binder service.
         */
        public void publishBinderService(KeyChainSystemService service, String name,
                IBinder binder) {
            service.publishBinderServiceForTest(name, binder);
        }
    }

    /**
     * Maximum time limit for the KeyChain app to deal with packages being removed.
     */
    private static final int KEYCHAIN_IDLE_ALLOWLIST_DURATION_MS = 30 * 1000;

    private final KeyChainLocalService mLocalService = new KeyChainLocalService(this);

    private final IKeyChainManager.Stub mBinder =
            new IKeyChainManager.Stub() {
                @Override
                @RequiresNoPermission
                public String requestDevicePrivateKey(String alias) {
                    return KeyChainSystemService.this.getDevicePrivateKey(
                            alias, Binder.getCallingUid());
                }

                @Override
                @RequiresNoPermission
                public byte[] getCertificate(String alias, int scope) {
                    return KeyChainSystemService.this.getCertificate(alias, scope);
                }

                @Override
                @RequiresNoPermission
                public byte[] getCaCertificates(String alias, int scope) {
                    return KeyChainSystemService.this.getCaCertificates(alias, scope);
                }

                @Override
                @EnforcePermission(android.Manifest.permission.MANAGE_WIFI_INTERFACES)
                public String getWifiKeyGrant(String alias, int scope, int userId) {
                    getWifiKeyGrant_enforcePermission();
                    return KeyChainSystemService.this.getWifiKeyGrant(
                            new KeyPairAlias(alias, userId, scope));
                }

                @Override
                @EnforcePermission(android.Manifest.permission.MANAGE_WIFI_INTERFACES)
                public boolean hasWifiKeyGrant(String alias, int scope, int userId) {
                    hasWifiKeyGrant_enforcePermission();
                    return KeyChainSystemService.this.hasWifiKeyGrant(
                            new KeyPairAlias(alias, userId, scope));
                }

                @Override
                @RequiresNoPermission
                public ParceledListSlice<GrantedKeyInfo> getGrantedKeyPairs(int scope) {
                    final int callingUid = getCallingUid();
                    return new ParceledListSlice<>(
                            KeyChainSystemService.this.getGrantedKeyPairs(
                                    callingUid, scope));
                }
            };

    /**
     * Returns the certificate for the given alias and scope.
     *
     * @param alias The alias of the certificate.
     * @param scope The scope of the certificate (user or device).
     * @return The certificate as a byte array, or null if not found.
     */
    byte[] getCertificate(String alias, int scope) {
        int userId = UserHandle.getCallingUserId();
        int callingUid = Binder.getCallingUid();
        if (scope == KeyChainManager.KEYPAIR_SCOPE_USER) {
            return getUserCertificate(alias, userId, callingUid);
        } else if (scope == KeyChainManager.KEYPAIR_SCOPE_DEVICE) {
            return getDeviceCertificate(alias, userId, callingUid);
        }
        throw new IllegalArgumentException("Invalid scope: " + scope);
    }

    private byte[] getUserCertificate(String alias, int userId, int callingUid) {
        try {
            return withKeyChainService(userId, (service) -> {
                if (!UserHandle.isSameApp(callingUid, Process.SYSTEM_UID)
                        && !service.hasGrant(callingUid, alias)) {
                    Slog.w(TAG, "Caller UID " + callingUid
                            + " does not have grant for alias " + alias);
                    return null;
                }
                return service.getCertificate(alias);
            });
        } catch (KeyChainException e) {
            Slog.e(TAG, "Error getting user certificate for alias: " + alias, e);
            return null;
        }
    }

    private byte[] getDeviceCertificate(String alias, int userId, int callingUid) {
        if (!Flags.enableDeviceCertificates() || !isAffiliatedUser(userId)) {
            return null;
        }
        if (!mStorage.hasGrant(KeyPairAlias.device(alias), callingUid)) {
            Slog.w(TAG, "Caller UID " + callingUid
                    + " does not have grant for device alias " + alias);
            return null;
        }
        try {
            Certificate[] chain = getDeviceCertificateChainInternal(alias);
            if (chain != null && chain.length > 0) {
                return chain[0].getEncoded();
            }
        } catch (Exception e) {
            Slog.e(TAG, "Error getting device certificate for alias: " + alias, e);
        }
        return null;
    }

    /**
     * Returns the CA certificates for the given alias and scope.
     *
     * @param alias The alias of the certificate.
     * @param scope The scope of the certificate (user or device).
     * @return The CA certificates as a byte array, or null if not found.
     */
    byte[] getCaCertificates(String alias, int scope) {
        int userId = UserHandle.getCallingUserId();
        int callingUid = Binder.getCallingUid();
        if (scope == KeyChainManager.KEYPAIR_SCOPE_USER) {
            return getUserCaCertificates(alias, userId, callingUid);
        } else if (scope == KeyChainManager.KEYPAIR_SCOPE_DEVICE) {
            return getDeviceCaCertificates(alias, userId, callingUid);
        }
        throw new IllegalArgumentException("Invalid scope: " + scope);
    }

    private byte[] getUserCaCertificates(String alias, int userId, int callingUid) {
        try {
            return withKeyChainService(userId, (service) -> {
                if (!UserHandle.isSameApp(callingUid, Process.SYSTEM_UID)
                        && !service.hasGrant(callingUid, alias)) {
                    Slog.w(TAG, "Caller UID " + callingUid
                            + " does not have grant for alias " + alias);
                    return null;
                }
                return service.getCaCertificates(alias);
            });
        } catch (KeyChainException e) {
            Slog.e(TAG, "Error getting user CA certificates for alias: " + alias, e);
            return null;
        }
    }

    private byte[] getDeviceCaCertificates(String alias, int userId, int callingUid) {
        if (!Flags.enableDeviceCertificates() || !isAffiliatedUser(userId)) {
            return null;
        }
        if (!mStorage.hasGrant(KeyPairAlias.device(alias), callingUid)) {
            Slog.w(TAG, "Caller UID " + callingUid
                    + " does not have grant for device alias " + alias);
            return null;
        }
        try {
            Certificate[] chain = getDeviceCertificateChainInternal(alias);
            if (chain != null && chain.length > 1) {
                ByteArrayOutputStream stream = new ByteArrayOutputStream();
                for (int i = 1; i < chain.length; i++) {
                    stream.write(chain[i].getEncoded());
                }
                return stream.toByteArray();
            }
        } catch (Exception e) {
            Slog.e(TAG, "Error getting device CA certificates for alias: " + alias, e);
        }
        return null;
    }

    private Certificate[] getDeviceCertificateChainInternal(String alias) throws Exception {
        KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
        keyStore.load(new AndroidKeyStoreLoadStoreParameter(
                KeyProperties.NAMESPACE_KEYCHAIN));
        return keyStore.getCertificateChain(alias);
    }

    private boolean isAffiliatedUser(int userId) {
        DevicePolicyManagerInternal dpm =
                LocalServices.getService(DevicePolicyManagerInternal.class);
        return dpm != null && dpm.isUserAffiliatedWithDevice(userId);
    }

    public KeyChainSystemService(final Context context) {
        this(context, new Injector(context));
    }

    /**
     * Constructor for testing.
     */
    @VisibleForTesting
    KeyChainSystemService(final Context context, Injector injector) {
        super(context);
        mContext = context;
        mInjector = injector;
        mStorage = mInjector.getKeyChainStorage();
        mUserManager = mInjector.getUserManager();
        LocalServices.addService(KeyChainManagerInternal.class, mLocalService);
    }

    @VisibleForTesting
    void publishBinderServiceForTest(String name, IBinder binder) {
        publishBinderService(name, binder);
    }

    @Override
    public void onStart() {
        mInjector.publishBinderService(this, Context.KEYCHAIN_SERVICE, mBinder);
        IntentFilter packageFilter = new IntentFilter(Intent.ACTION_PACKAGE_REMOVED);
        packageFilter.addDataScheme("package");
        try {
            getContext().registerReceiverAsUser(mPackageReceiver, UserHandle.ALL,
                    packageFilter, null /*broadcastPermission*/, null /*handler*/);
        } catch (RuntimeException e) {
            Slog.w(TAG, "Unable to register for package removed broadcast", e);
        }

        mInjector.getUserManagerInternal().addUserLifecycleListener(mUserLifecycleListener);
    }


    private String getDevicePrivateKey(String alias, int uid) {
        if (!Flags.enableDeviceCertificates()) {
            return null;
        }
        if (!isAffiliatedUser(UserHandle.getUserId(uid))) {
            return null;
        }
        try {
            KeyPairAlias deviceAlias = KeyPairAlias.device(alias);
            if (!mStorage.hasGrant(deviceAlias, uid)) {
                return null;
            }
            KeyDescriptor keyDescriptor = makeDeviceKeyDescriptor(alias);
            int accessVector = KeyPermission.USE | KeyPermission.GET_INFO;
            KeyDescriptor grantDescriptor =
                    mInjector.getKeyStore2().grant(keyDescriptor, uid, accessVector);
            if (grantDescriptor != null) {
                return KeyChain.getGrantString(grantDescriptor);
            }
        } catch (android.security.KeyStoreException e) {
            if (e.getErrorCode() != android.security.KeyStoreException.ERROR_KEY_DOES_NOT_EXIST) {
                Slog.e(TAG, "KeyStore2 error for device key alias '" + alias + "': "
                        + e.getMessage(), e);
            }
        } catch (Exception e) {
            Slog.e(TAG, "Error getting device private key for alias: " + alias, e);
        }
        return null;
    }

    private final BroadcastReceiver mPackageReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(final Context context, final Intent broadcastIntent) {
            if (broadcastIntent.getPackage() != null) {
                return;
            }

            try {
                final Intent intent = new Intent(IKeyChainService.class.getName());
                ComponentName service =
                        intent.resolveSystemService(mInjector.getPackageManager(), 0 /*flags*/);
                if (service == null) {
                    return;
                }
                intent.setComponent(service);
                intent.setAction(broadcastIntent.getAction());
                startServiceInBackgroundAsUser(intent, UserHandle.of(getSendingUserId()));
            } catch (RuntimeException e) {
                Slog.e(TAG, "Unable to forward package removed broadcast to KeyChain", e);
            }
        }
    };

    private void startServiceInBackgroundAsUser(final Intent intent, final UserHandle user) {
        if (intent.getComponent() == null) {
            return;
        }

        final String packageName = intent.getComponent().getPackageName();
        final DeviceIdleInternal idleController = mInjector.getDeviceIdleInternal();
        idleController.addPowerSaveTempWhitelistApp(Process.myUid(), packageName,
                KEYCHAIN_IDLE_ALLOWLIST_DURATION_MS, user.getIdentifier(), false,
                REASON_KEY_CHAIN, "keychain");

        getContext().startServiceAsUser(intent, user);
    }

    /**
     * Installs a key pair into the keychain for the specified scope.
     *
     * @return {@code true} on success.
     */
    public boolean installKeyPair(
            @NonNull byte[] pkcs8PrivateKey,
            @NonNull byte[] certificate,
            @Nullable byte[][] certificateChain,
            @NonNull KeyPairAlias keyPairAlias,
            @Nullable String installerPackage,
            int installerUserId) {
        boolean success;
        if (keyPairAlias.scope == KeyChainManager.KEYPAIR_SCOPE_DEVICE) {
            success = installDeviceKeyPair(
                    pkcs8PrivateKey, certificate, certificateChain, keyPairAlias.alias);
        } else {
            success = installUserKeyPair(
                    pkcs8PrivateKey,
                    certificate,
                    certificateChain,
                    keyPairAlias.alias,
                    keyPairAlias.userId);
        }
        if (success) {
            mStorage.saveKeyPair(keyPairAlias, installerPackage, installerUserId);
        }
        return success;
    }

    /** Delegates key pair installation to the per-user KeyChain app. */
    private boolean installUserKeyPair(
            @NonNull byte[] pkcs8PrivateKey,
            @NonNull byte[] certificate,
            @Nullable byte[][] certificateChain,
            @NonNull String alias,
            int userId) {
        // TODO(b/475733339): Implement user-scoped delegation to IKeyChainService
        Slog.i(TAG, "User-scoped installKeyPair not yet implemented.");
        return false;
    }

    /** Installs a key pair into the device-wide keychain. */
    private boolean installDeviceKeyPair(
            @NonNull byte[] pkcs8PrivateKey,
            @NonNull byte[] certificate,
            @Nullable byte[][] certificateChain,
            @NonNull String alias) {
        if (!Flags.enableDeviceCertificates()) {
            Slog.w(
                    TAG,
                    "Device-scoped certificate installation requires "
                            + "enable_device_certificates flag.");
            return false;
        }
        // TODO(b/476375280): Implement device-scoped install
        Slog.i(TAG, "Device-scoped installKeyPair not yet implemented.");
        return false;
    }

    /**
     * Generates a key pair within KeyChain for the specified scope.
     *
     * @return The {@link KeymasterCertificateChain} for the generated key pair, or {@code null} if
     *     generation failed.
     */
    public KeymasterCertificateChain generateKeyPair(
            @NonNull String algorithm,
            @NonNull KeyGenParameterSpec keySpec,
            @NonNull KeyPairAlias keyPairAlias,
            @Nullable String installerPackage,
            int installerUserId)
            throws ServiceSpecificException {
        KeymasterCertificateChain chain;
        if (keyPairAlias.scope == KeyChainManager.KEYPAIR_SCOPE_DEVICE) {
            chain = generateDeviceKeyPair(algorithm, keySpec);
        } else {
            chain = generateUserKeyPair(algorithm, keySpec, keyPairAlias.userId);
        }
        if (chain != null) {
            mStorage.saveKeyPair(keyPairAlias, installerPackage, installerUserId);
        }
        return chain;
    }

    /**
     * Delegates key pair generation to the per-user KeyChain app.
     */
    @VisibleForTesting
    KeymasterCertificateChain generateUserKeyPair(
            @NonNull String algorithm, @NonNull KeyGenParameterSpec keySpec, int userId)
            throws ServiceSpecificException {
        try {
            return withKeyChainService(
                    userId,
                    (keyChainService) -> {
                        String alias = keySpec.getKeystoreAlias();

                        final int generationResult =
                                keyChainService.generateKeyPair(
                                        algorithm, new ParcelableKeyGenParameterSpec(keySpec));
                        if (generationResult != KeyChain.KEY_GEN_SUCCESS) {
                            switch (generationResult) {
                                case KeyChain.KEY_GEN_CANNOT_ATTEST_IDS:
                                    throw new UnsupportedOperationException(
                                            "Device does not support Device ID attestation.");
                                case KeyChain.KEY_GEN_NO_SUCH_ALGORITHM:
                                    throw new IllegalArgumentException(
                                            "Invalid algorithm: " + algorithm);
                                case KeyChain.KEY_GEN_INVALID_ALGORITHM_PARAMETERS:
                                    throw new IllegalArgumentException(
                                            "Invalid KeyGenParameterSpec for alias: " + alias);
                                case KeyChain.KEY_GEN_STRONGBOX_UNAVAILABLE:
                                    throw new ServiceSpecificException(
                                            DevicePolicyManager.KEY_GEN_STRONGBOX_UNAVAILABLE,
                                            "StrongBox is not available for key pair generation "
                                                    + " for: "
                                                    + alias);
                                case KeyChain.KEY_GEN_NO_KEYSTORE_PROVIDER:
                                    Slog.e(TAG, "Keystore provider not found for alias: " + alias);
                                    throw new ServiceSpecificException(
                                            DevicePolicyManager.KEY_GEN_FAILURE,
                                            "Internal error: Keystore provider not found.");
                                case KeyChain.KEY_GEN_FAILURE:
                                default:
                                    Slog.e(
                                            TAG,
                                            "Key generation failed for alias: "
                                                    + alias
                                                    + " with code: "
                                                    + generationResult);
                                    throw new ServiceSpecificException(
                                            DevicePolicyManager.KEY_GEN_FAILURE,
                                            "Internal key generation error in KeyChain service.");
                            }
                        }
                        return getCertificateChain(keyChainService, alias);
                    });
        } catch (KeyChainException e) {
            Slog.e(TAG, "Error generating user key pair: " + e.getMessage(), e);
            throw new ServiceSpecificException(DevicePolicyManager.KEY_GEN_FAILURE, e.getMessage());
        }
    }

    /**
     * Generates a key pair directly in the device-wide keychain.
     */
    @VisibleForTesting
    KeymasterCertificateChain generateDeviceKeyPair(
            @NonNull String algorithm, @NonNull KeyGenParameterSpec keySpec)
            throws ServiceSpecificException {
        if (!Flags.enableDeviceCertificates()) {
            Slog.w(
                    TAG,
                    "Device-scoped certificate generation requires "
                            + "enable_device_certificates flag.");
            return null;
        }

        final String alias = keySpec.getKeystoreAlias();

        if (TextUtils.isEmpty(alias)) {
            throw new IllegalArgumentException("Key alias cannot be empty.");
        }
        if (KeyChain.KEY_ALIAS_SELECTION_DENIED.equals(alias)) {
            throw new IllegalArgumentException(
                    "The alias specified for the key denotes "
                            + "a reserved value and cannot be used to name a key: "
                            + alias);
        }

        Slog.i(
                TAG,
                String.format(
                        "Generating device key with alias %s, algorithm %s", alias, algorithm));

        try {
            KeyGenParameterSpec.Builder specBuilder = new KeyGenParameterSpec.Builder(keySpec);
            specBuilder.setNamespace(KeyProperties.NAMESPACE_KEYCHAIN);
            KeyPairGenerator kpg = mInjector.getKeyPairGenerator(algorithm);
            kpg.initialize(specBuilder.build());
            kpg.generateKeyPair();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalArgumentException("Invalid algorithm: " + algorithm, e);
        } catch (NoSuchProviderException e) {
            Slog.e(TAG, "AndroidKeyStore provider not found for alias: " + alias, e);
            throw new ServiceSpecificException(
                    DevicePolicyManager.KEY_GEN_FAILURE,
                    "Internal error: Keystore provider not found.");
        } catch (InvalidAlgorithmParameterException e) {
            throw new IllegalArgumentException(
                    "Invalid KeyGenParameterSpec for alias: " + alias, e);
        } catch (StrongBoxUnavailableException e) {
            // This exception is a subclass of ProviderException, so it should be caught first.
            throw new ServiceSpecificException(
                    DevicePolicyManager.KEY_GEN_STRONGBOX_UNAVAILABLE,
                    "StrongBox is not available for key pair generation for: " + alias);
        } catch (ProviderException e) {
            Throwable t = e.getCause();
            if (t instanceof KeyStoreException) {
                if (((android.security.KeyStoreException) t).getErrorCode()
                        == ErrorCode.CANNOT_ATTEST_IDS) {
                    throw new UnsupportedOperationException(
                            "Device does not support Device ID attestation.");
                }
            }
            Slog.e(TAG, "Key generation failed in Keystore for alias: " + alias, e);
            throw new ServiceSpecificException(
                    DevicePolicyManager.KEY_GEN_FAILURE, "Internal key generation error.");
        }

        // Retrieve the certificate chain so it can be returned to the caller.
        try {
            KeyStore keyStore = mInjector.getKeyStore();
            keyStore.load(new AndroidKeyStoreLoadStoreParameter(KeyProperties.NAMESPACE_KEYCHAIN));
            Certificate[] chain = keyStore.getCertificateChain(alias);
            if (chain == null || chain.length == 0) {
                throw new ServiceSpecificException(
                        DevicePolicyManager.KEY_GEN_FAILURE,
                        "Failed to retrieve certificate chain for alias: " + alias);
            }

            List<byte[]> encodedCerts = new ArrayList<>(chain.length);
            for (Certificate cert : chain) {
                encodedCerts.add(cert.getEncoded());
            }
            return new KeymasterCertificateChain(encodedCerts);
        } catch (KeyStoreException
                | NoSuchAlgorithmException
                | CertificateException
                | IOException e) {
            Slog.e(
                    TAG,
                    "Failed to load Keystore or retrieve certificate chain for alias: " + alias,
                    e);
            throw new ServiceSpecificException(
                    DevicePolicyManager.KEY_GEN_FAILURE, "Failed to retrieve certificate chain.");
        }
    }

    /**
     * Sets the certificate for a key pair in the keychain for the specified scope.
     *
     * @return {@code true} on success.
     */
    public boolean setKeyPairCertificate(
            @NonNull byte[] clientCertificate,
            @Nullable byte[] clientCertificateChain,
            @NonNull KeyPairAlias keyPairAlias) {
        if (keyPairAlias.scope == KeyChainManager.KEYPAIR_SCOPE_DEVICE) {
            return setDeviceKeyPairCertificate(
                    keyPairAlias.alias, clientCertificate, clientCertificateChain);
        } else {
            return setUserKeyPairCertificate(
                    keyPairAlias.alias,
                    clientCertificate,
                    clientCertificateChain,
                    keyPairAlias.userId);
        }
    }

    /** Delegates setting the key pair certificate to the per-user KeyChain app. */
    private boolean setUserKeyPairCertificate(
            @NonNull String alias,
            @NonNull byte[] clientCertificate,
            @Nullable byte[] clientCertificateChain,
            int userId) {
        try {
            return withKeyChainService(
                    userId,
                    (keyChainService) -> {
                        try {
                            return keyChainService.setKeyPairCertificate(
                                    alias, clientCertificate, clientCertificateChain);
                        } catch (RemoteException | AssertionError e) {
                            Slog.e(TAG, "Error setting user keypair certificate " + alias, e);
                            return false;
                        }
                    });
        } catch (KeyChainException e) {
            if (e.getCause() instanceof InterruptedException) {
                Slog.w(TAG, "Interrupted while setting user keypair certificate " + alias, e);
                Thread.currentThread().interrupt();
            } else {
                Slog.e(TAG, "Error setting user keypair certificate for alias: " + alias, e);
            }
            return false;
        }
    }

    /**
     * Sets the certificate for a key pair in the device-wide keychain.
     */
    private boolean setDeviceKeyPairCertificate(
            @NonNull String alias,
            @NonNull byte[] clientCertificate,
            @Nullable byte[] clientCertificateChain) {
        Preconditions.checkNotNull(clientCertificate,
                "Client certificate cannot be null for setDeviceKeyPairCertificate.");
        if (!Flags.enableDeviceCertificates()) {
            Slog.w(TAG, "Device-scoped certificate setting requires "
                    + "enable_device_certificates flag.");
            return false;
        }
        if (alias.isEmpty()) {
            throw new IllegalArgumentException(
                    "Alias cannot be null or empty for setDeviceKeyPairCertificate.");
        }

        try {
            KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
            keyStore.load(new AndroidKeyStoreLoadStoreParameter(KeyProperties.NAMESPACE_KEYCHAIN));

            final Key key = keyStore.getKey(alias, null);
            if (!(key instanceof PrivateKey)) {
                Slog.e(TAG, "Failed to get private key entry for alias: " + alias);
                return false;
            }
            final PrivateKey privateKey = (PrivateKey) key;

            final ArrayList<Certificate> certs = new ArrayList<>();
            final CertificateFactory certFactory = CertificateFactory.getInstance("X.509");
            certs.add(certFactory.generateCertificate(new ByteArrayInputStream(clientCertificate)));
            if (clientCertificateChain != null) {
                certs.addAll(certFactory.generateCertificates(
                    new ByteArrayInputStream(clientCertificateChain)));
            }

            final Certificate[] certsArray = certs.toArray(new Certificate[0]);

            // setKeyEntry with a private key loaded from AndroidKeyStore replaces
            // the certificate components without touching the private key if
            // the alias is the same as that of the private key.
            keyStore.setKeyEntry(alias, privateKey, null, certsArray);
            return true;
        } catch (KeyStoreException
                | NoSuchAlgorithmException
                | UnrecoverableKeyException
                | CertificateException
                | IOException e) {
            Slog.e(TAG, "Failed update device key certificates for alias: " + alias, e);
            return false;
        }
    }

    /**
     * Set a grant for the specified UID for an existing key pair for the specified scope.
     *
     * @return {@code true} on success.
     */
    public boolean setGrant(
            int uid,
            @NonNull KeyPairAlias keyPairAlias,
            boolean granted) {
        if (keyPairAlias.scope == KeyChainManager.KEYPAIR_SCOPE_DEVICE) {
            return setDeviceGrant(uid, keyPairAlias.alias, granted);
        } else {
            return setUserGrant(uid, keyPairAlias.alias, keyPairAlias.userId, granted);
        }
    }

    /**
     * Returns the UIDs that have been granted access to the key pair for the specified scope.
     *
     * @param keyPairAlias The identity and scope of the key pair.
     * @return An array of UIDs that have access to the key pair.
     */
    public int[] getGranteeUids(@NonNull KeyPairAlias keyPairAlias) {
        if (keyPairAlias.scope == KeyChainManager.KEYPAIR_SCOPE_DEVICE) {
            return mStorage.getGranteeUids(keyPairAlias);
        } else {
            try {
                return withKeyChainService(
                        keyPairAlias.userId,
                        (service) -> service.getGrants(keyPairAlias.alias));
            } catch (KeyChainException e) {
                Slog.e(TAG, "Error getting user grants for alias: " + keyPairAlias.alias, e);
                return new int[0];
            }
        }
    }

    /**
     * Removes a key pair from KeyChain for the specified scope.
     *
     * @return {@code true} on success.
     */
    public boolean removeKeyPair(
            @NonNull KeyPairAlias keyPairAlias) {
        boolean success;
        if (keyPairAlias.scope == KeyChainManager.KEYPAIR_SCOPE_DEVICE) {
            success = removeDeviceKeyPair(keyPairAlias.alias);
        } else {
            success = removeUserKeyPair(keyPairAlias.alias, keyPairAlias.userId);
        }
        if (success) {
            mStorage.removeMetadata(keyPairAlias);
            mStorage.removeGrantsForKey(keyPairAlias);
        }
        return success;
    }

    /** Delegates key pair removal to the per-user KeyChain app. */
    private boolean removeUserKeyPair(@NonNull String alias, int userId) {
        boolean success = false;
        try {
            success = withKeyChainService(
                    userId,
                    (keyChainService) -> {
                        try {
                            return keyChainService.removeKeyPair(alias);
                        } catch (RemoteException | AssertionError e) {
                            Slog.e(TAG, "Error removing user keypair " + alias, e);
                            return false;
                        }
                    });
        } catch (KeyChainException e) {
            if (e.getCause() instanceof InterruptedException) {
                Slog.w(TAG, "Interrupted while removing user keypair " + alias, e);
                Thread.currentThread().interrupt();
            } else {
                Slog.e(TAG, "Error removing user key pair for alias: " + alias, e);
            }
            return false;
        }
        return success;
    }

    /** Removes a key pair from the device-wide keychain.
     * Note: This implementation returns true when removing a non-existing device-wide key to keep
     * consistent with the per-user KeyChain implementation. While directly removing a non-existing
     * key on keystore2 throws a KeyStoreException with ResponseCode.KEY_NOT_FOUND, the
     * AndroidKeyStoreSpi implementation will silently catch this specific error, making the
     * operation complete successfully.
     */
    private boolean removeDeviceKeyPair(@NonNull String alias) {
        if (!Flags.enableDeviceCertificates()) {
            Slog.w(
                    TAG,
                    "Device-scoped certificate removal requires "
                            + "enable_device_certificates flag.");
            return false;
        }
        if (alias.isEmpty()) {
            throw new IllegalArgumentException(
                    "Alias cannot be null for removeDeviceKeyPair.");
        }

        try {
            KeyStore keyStore = mInjector.getKeyStore();
            keyStore.load(new AndroidKeyStoreLoadStoreParameter(KeyProperties.NAMESPACE_KEYCHAIN));
            keyStore.deleteEntry(alias);
            return true;
        } catch (KeyStoreException
                | NoSuchAlgorithmException
                | CertificateException
                | IOException e) {
            Slog.e(TAG, "Error removing device keypair " + alias, e);
            return false;
        }
    }

    /**
     * Set a grant for the specified UID for an existing user-scoped key pair.
     */
    private boolean setUserGrant(int uid, @NonNull String alias, int userId, boolean granted) {
        boolean success = false;
        try {
            success = withKeyChainService(
                    userId,
                    (keyChainService) -> {
                        return keyChainService.setGrant(uid, alias, granted);
                    });
        } catch (KeyChainException e) {
            Slog.e(TAG, "Error setting user grant for alias: " + alias, e);
            return false;
        }

        if (success) {
            if (!mStorage.setGrant(KeyPairAlias.user(alias, userId), uid, granted)) {
                Slog.e(TAG, "Failed to write user grant to storage for alias: " + alias
                        + ", userId: " + userId + ", uid: " + uid);
                return false;
            }
        }
        return success;
    }

    /**
     * Creates a KeyDescriptor for a device-scoped KeyChain key.
     * These keys are not app-specific and reside in the dedicated KeyChain namespace.
     * The domain is set to SELINUX, as access is controlled by the system, not app UIDs.
     *
     * @param alias The alias of the key.
     * @return A KeyDescriptor instance for the device-scoped key.
     */
    private KeyDescriptor makeDeviceKeyDescriptor(@NonNull String alias) {
        KeyDescriptor key = new KeyDescriptor();
        key.domain = Domain.SELINUX;
        key.nspace = KeyProperties.NAMESPACE_KEYCHAIN;
        key.alias = alias;
        key.blob = null;
        return key;
    }

    /** Set a grant for the specified UID for an existing device-wide key pair. */
    private boolean setDeviceGrant(int uid, @NonNull String alias, boolean granted) {
        if (!Flags.enableDeviceCertificates()) {
            Slog.w(TAG, "Device-scoped grant setting requires enable_device_certificates flag.");
            return false;
        }
        if (alias.isEmpty()) {
            throw new IllegalArgumentException("Alias cannot be null for setDeviceGrant.");
        }

        KeyPairAlias deviceAlias = KeyPairAlias.device(alias);

        try {
            KeyStore keyStore = mInjector.getKeyStore();
            keyStore.load(new AndroidKeyStoreLoadStoreParameter(KeyProperties.NAMESPACE_KEYCHAIN));
            if (!keyStore.containsAlias(alias)) {
                throw new IllegalArgumentException("Alias not associated with a key.");
            }

            KeyDescriptor keyDescriptor = makeDeviceKeyDescriptor(alias);

            KeyStore2 keyStore2 = mInjector.getKeyStore2();
            if (granted) {
                long existingKeyId = mStorage.getGrantKeyId(deviceAlias, uid);
                if (existingKeyId != 0) {
                    return true;
                }
                int accessVector = KeyPermission.USE | KeyPermission.GET_INFO;
                KeyDescriptor grantDescriptor = keyStore2.grant(keyDescriptor, uid, accessVector);
                if (grantDescriptor != null) {
                    Slog.i(
                            TAG,
                            "Successfully granted UID "
                                    + uid
                                    + " access to device key '"
                                    + alias
                                    + "'. Grant ID: "
                                    + grantDescriptor.nspace);
                    if (!mStorage.setGrant(deviceAlias, uid, true)) {
                        Slog.e(TAG, "Failed to write device grant to storage for alias: " + alias
                                + ", userId: " + deviceAlias.userId + ", uid: " + uid);
                        return false;
                    }
                    mStorage.setGrantKeyId(deviceAlias, uid, grantDescriptor.nspace);
                } else {
                    Slog.e(
                            TAG,
                            "Failed to grant UID "
                                    + uid
                                    + " access to device key '"
                                    + alias
                                    + "'. grant() returned null.");
                    return false;
                }
            } else {
                keyStore2.ungrant(keyDescriptor, uid);
                Slog.i(TAG, "Revoked access for UID " + uid + " to device key '" + alias + "'.");
                if (!mStorage.setGrant(deviceAlias, uid, false)) {
                    Slog.e(TAG, "Failed to write device grant to storage for alias: " + alias
                            + ", userId: " + deviceAlias.userId + ", uid: " + uid);
                    return false;
                }
            }

            return true;
        } catch (android.security.KeyStoreException e) {
            Slog.e(
                    TAG,
                    "KeyStore2 service error for device key alias '"
                            + alias
                            + "' UID "
                            + uid
                            + ": "
                            + e.getMessage()
                            + " (Error code: "
                            + e.getErrorCode()
                            + ")",
                    e);
            return false;
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            Slog.e(
                    TAG,
                    "Error while managing device grant for alias '"
                            + alias
                            + "': "
                            + e.getMessage(),
                    e);
            return false;
        }
    }

    @FunctionalInterface
    private interface KeyChainAction<T> {
        T run(IKeyChainService service) throws RemoteException, KeyChainException;
    }

    private <T> T withKeyChainService(int userId, KeyChainAction<T> action)
            throws KeyChainException {
        UserHandle userHandle = UserHandle.of(userId);
        final long token = Binder.clearCallingIdentity();
        try (KeyChainConnection keyChainConnection = mInjector.bindToKeyChain(userHandle)) {
            IKeyChainService keyChain = keyChainConnection.getService();
            if (keyChain == null) {
                Slog.e(TAG, "IKeyChainService interface is null for user " + userId);
                throw new KeyChainException(
                        "KeyChainService interface is unexpectedly null for user " + userId);
            }
            return action.run(keyChain);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new KeyChainException("Interrupted during KeyChain service operation.", e);
        } catch (RemoteException e) {
            throw new KeyChainException("Remote exception from KeyChain service.", e);
        } catch (AssertionError e) {
            // Under heavy load (e.g. during CTS), binding to KeyChainService can time out
            // (default timeout is 30s). We catch this to prevent system_server crash.
            // Long term, this will be mitigated by migrating all user key operations
            // from the KeyChain app to the system server.
            Slog.wtf(TAG, "Timeout binding to KeyChainService for user " + userId, e);
            throw new IllegalStateException("Timeout binding to KeyChainService", e);
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    private KeymasterCertificateChain getCertificateChain(IKeyChainService keyChain, String alias)
            throws KeyChainException {
        try {
            final List<byte[]> encodedCerts = new ArrayList<>();
            final CertificateFactory certFactory = CertificateFactory.getInstance("X.509");
            final byte[] certChainBytes = keyChain.getCaCertificates(alias);
            encodedCerts.add(keyChain.getCertificate(alias));
            if (certChainBytes != null) {
                final Collection<X509Certificate> certs =
                        (Collection<X509Certificate>) certFactory.generateCertificates(
                                new ByteArrayInputStream(certChainBytes));
                for (X509Certificate cert : certs) {
                    encodedCerts.add(cert.getEncoded());
                }
            }

            return new KeymasterCertificateChain(encodedCerts);
        } catch (RemoteException | CertificateException e) {
            Slog.e(TAG, "While retrieving certificate chain.", e);
            throw new KeyChainException("While retrieving certificate chain.", e);
        }
    }

    /**
     * Checks whether a key pair exists in the keychain for the specified scope.
     *
     * @return {@code true} if the key pair exists.
     */
    public boolean hasKeyPair(@NonNull KeyPairAlias keyPairAlias) {
        if (keyPairAlias.scope == KeyChainManager.KEYPAIR_SCOPE_DEVICE) {
            return hasDeviceKeyPair(keyPairAlias.alias);
        } else {
            return hasUserKeyPair(keyPairAlias.alias, keyPairAlias.userId);
        }
    }

    private boolean hasUserKeyPair(@NonNull String alias, int userId) {
        try {
            return withKeyChainService(
                    userId,
                    (keyChainService) -> {
                        return keyChainService.containsKeyPair(alias);
                    });
        } catch (KeyChainException e) {
            if (e.getCause() instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            } else if (e.getCause() instanceof RemoteException) {
                Slog.e(TAG, "Remote exception while querying keypair for alias:" + alias, e);
            } else if (e.getCause() instanceof AssertionError) {
                Slog.e(TAG, "Assertion error while querying keypair", e);
            } else {
                Slog.e(TAG, "Error checking user key pair existence for alias: " + alias, e);
            }
            return false;
        }
    }

    // TODO(b/502226099): This implementation only checks if the key exists in the device scope.
    // It doesn't verify if the WiFi UID actually has a grant to access it.
    private boolean hasDeviceKeyPair(@NonNull String alias) {
        if (!Flags.enableDeviceCertificates()) {
            Slog.w(TAG, "Device-scoped certificate checks require "
                    + "enable_device_certificates flag.");
            return false;
        }
        try {
            KeyStore keyStore = mInjector.getKeyStore();
            keyStore.load(new AndroidKeyStoreLoadStoreParameter(KeyProperties.NAMESPACE_KEYCHAIN));
            return keyStore.containsAlias(alias);
        } catch (Exception e) {
            Slog.e(TAG, "Error checking device key pair existence for alias: " + alias, e);
            return false;
        }
    }

    /**
     * Sets whether a key pair is user-selectable for the specified scope.
     *
     * @return {@code true} on success.
     */
    public boolean setKeyPairUserSelectable(
            @NonNull KeyPairAlias keyPairAlias,
            boolean isUserSelectable) {
        if (keyPairAlias.scope == KeyChainManager.KEYPAIR_SCOPE_DEVICE) {
            return setDeviceKeyPairUserSelectable(keyPairAlias.alias, isUserSelectable);
        } else {
            return setUserKeyPairUserSelectable(
                    keyPairAlias.alias, keyPairAlias.userId, isUserSelectable);
        }
    }

    private boolean setDeviceKeyPairUserSelectable(
            @NonNull String alias, boolean isUserSelectable) {
        if (!Flags.enableDeviceCertificates()) {
            Slog.w(TAG, "Device-scoped certificate user selectable requires "
                    + "enable_device_certificates flag");
            return false;
        }
        return mStorage.setUserSelectability(KeyPairAlias.device(alias), isUserSelectable);
    }

    private boolean setUserKeyPairUserSelectable(
            @NonNull String alias, int userId, boolean isUserSelectable) {
        try {
            boolean success = withKeyChainService(
                    userId,
                    (keyChainService) -> {
                        try {
                            keyChainService.setUserSelectable(alias, isUserSelectable);
                            return true;
                        } catch (RemoteException | AssertionError e) {
                            Slog.e(TAG, "Error setting user keypair selectable " + alias, e);
                            return false;
                        }
                    });
            if (success) {
                mStorage.setUserSelectability(KeyPairAlias.user(alias, userId), isUserSelectable);
            }
            return success;
        } catch (KeyChainException e) {
            if (e.getCause() instanceof InterruptedException) {
                Slog.w(TAG, "Interrupted while setting user keypair selectable " + alias, e);
                Thread.currentThread().interrupt();
            } else {
                Slog.e(TAG, "Error setting user keypair selectable for alias: " + alias, e);
            }
            return false;
        }
    }

    /** Returns the WiFi key grant string for the specified key alias, scope, and user. */
    public String getWifiKeyGrant(@NonNull KeyPairAlias keyPairAlias) {
        if (keyPairAlias.scope == KeyChainManager.KEYPAIR_SCOPE_DEVICE) {
            return getDeviceWifiKeyGrant(keyPairAlias.alias);
        } else {
            return getUserWifiKeyGrant(keyPairAlias.alias, keyPairAlias.userId);
        }
    }

    private String getDeviceWifiKeyGrant(@NonNull String alias) {
        if (!Flags.enableDeviceCertificates()) {
            return null;
        }
        KeyPairAlias keyPairAlias = KeyPairAlias.device(alias);
        if (!mStorage.hasGrant(keyPairAlias, Process.WIFI_UID)) {
            Slog.w(TAG,
                    "Attempt to retrieve unauthorized device wifi key grant for alias: "
                            + alias);
            return null;
        }
        long existingKeyId = mStorage.getGrantKeyId(keyPairAlias, Process.WIFI_UID);
        if (existingKeyId != 0) {
            return KeyStore2.makeKeystoreEngineGrantString(existingKeyId);
        }
        try {
            KeyDescriptor keyDescriptor = makeDeviceKeyDescriptor(alias);
            KeyStore2 keyStore2 = KeyStore2.getInstance();
            KeyDescriptor grant = keyStore2.grant(keyDescriptor, Process.WIFI_UID,
                    KeyPermission.USE | KeyPermission.GET_INFO);
            mStorage.setGrantKeyId(keyPairAlias, Process.WIFI_UID, grant.nspace);
            return KeyStore2.makeKeystoreEngineGrantString(grant.nspace);
        } catch (Exception e) {
            Slog.e(TAG, "Failed to get device-scoped grant for wifi", e);
            return null;
        }
    }

    private String getUserWifiKeyGrant(@NonNull String alias, int userId) {
        try {
            return withKeyChainService(
                    userId,
                    (keyChainService) -> {
                        return keyChainService.getWifiKeyGrantAsUser(alias);
                    });
        } catch (KeyChainException e) {
            Slog.e(TAG, "Error getting user wifi grant for alias: " + alias, e);
            return null;
        }
    }

    /** Returns whether the WiFi key grant exists for the specified key alias, scope, and user. */
    public boolean hasWifiKeyGrant(@NonNull KeyPairAlias keyPairAlias) {
        return (keyPairAlias.scope == KeyChainManager.KEYPAIR_SCOPE_DEVICE)
                ? hasDeviceKeyPair(keyPairAlias.alias)
                        && mStorage.hasGrant(keyPairAlias, Process.WIFI_UID)
                : hasUserWifiKeyGrant(keyPairAlias.alias, keyPairAlias.userId);
    }

    private boolean hasUserWifiKeyGrant(@NonNull String alias, int userId) {
        try {
            return withKeyChainService(
                    userId,
                    (keyChainService) -> {
                        return keyChainService.hasGrant(Process.WIFI_UID, alias);
                    });
        } catch (KeyChainException e) {
            Slog.e(TAG, "Error querying user wifi grant for alias: " + alias, e);
            return false;
        }
    }

    /**
     * Retrieves the list of key pairs (alias and leaf certificate) granted to the specified UID
     * within the given scope.
     */
    public List<GrantedKeyInfo> getGrantedKeyPairs(
            int uid, @KeyChainManager.KeyPairScope int scope) {
        if (scope == KeyChainManager.KEYPAIR_SCOPE_DEVICE) {
            return getGrantedDeviceKeyPairs(uid);
        } else if (scope == KeyChainManager.KEYPAIR_SCOPE_USER) {
            return getGrantedUserKeyPairs(uid);
        } else {
            throw new IllegalArgumentException("Unsupported key pair scope: " + scope);
        }
    }

    private List<GrantedKeyInfo> getGrantedDeviceKeyPairs(int uid) {
        if (!Flags.enableDeviceCertificates()) {
            Slog.w(TAG, "Device-scoped certificate checks require "
                    + "enable_device_certificates flag.");
            return Collections.emptyList();
        }
        int userId = UserHandle.getUserId(uid);
        if (!isAffiliatedUser(userId)) {
            Slog.w(TAG, "User " + userId + " is not affiliated with the device.");
            return Collections.emptyList();
        }
        List<String> aliases = mStorage.getGrantedKeyPairAliases(
                uid, KeyChainManager.KEYPAIR_SCOPE_DEVICE, UserHandle.USER_ALL);
        List<GrantedKeyInfo> entries = new ArrayList<>();
        if (aliases != null) {
            for (String alias : aliases) {
                X509Certificate leafCert = null;
                try {
                    Certificate[] chain = getDeviceCertificateChainInternal(alias);
                    if (chain != null && chain.length > 0 && chain[0] instanceof X509Certificate) {
                        leafCert = (X509Certificate) chain[0];
                    }
                } catch (Exception e) {
                    Slog.e(TAG, "Error getting leaf cert for device alias: " + alias, e);
                }
                entries.add(new GrantedKeyInfo(alias, leafCert));
            }
        }
        return entries;
    }

    private List<GrantedKeyInfo> getGrantedUserKeyPairs(int uid) {
        int userId = UserHandle.getUserId(uid);
        try {
            List<GrantedKeyInfo> entries = withKeyChainService(
                    userId,
                    (keyChainService) -> {
                        ParceledListSlice<GrantedKeyInfo> slice =
                                keyChainService.getGrantedKeyPairs(uid);
                        return slice != null ? slice.getList() : Collections.emptyList();
                    });
            return entries != null ? entries : Collections.emptyList();
        } catch (KeyChainException e) {
            if (e.getCause() instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            } else if (e.getCause() instanceof RemoteException) {
                Slog.e(TAG, "Remote exception while querying user granted key pairs for UID "
                        + uid, e);
            } else {
                Slog.e(TAG, "Error querying user granted key pairs for UID: " + uid, e);
            }
            return Collections.emptyList();
        }
    }

    /**
     * Dumps the state of the service.
     */
    public void dump(PrintWriter pw) {
        pw.println("KeyChainSystemService state:");
        mStorage.dump(pw);
    }
}
