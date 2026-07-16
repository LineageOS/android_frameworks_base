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

import static android.os.PowerWhitelistManager.REASON_KEY_CHAIN;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.admin.DevicePolicyManagerInternal;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.content.pm.UserInfo;
import android.os.IBinder;
import android.os.Process;
import android.os.UserHandle;
import android.os.UserManager;
import android.platform.test.annotations.RequiresFlagsEnabled;
import android.platform.test.flag.junit.CheckFlagsRule;
import android.platform.test.flag.junit.DeviceFlagsValueProvider;
import android.platform.test.flag.junit.SetFlagsRule;
import android.security.Flags;
import android.security.GrantedKeyInfo;
import android.security.KeyChain;
import android.security.KeyChainManager;
import android.security.KeyStore2;
import android.security.keymaster.KeymasterCertificateChain;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import com.android.server.DeviceIdleInternal;
import com.android.server.LocalServices;
import com.android.server.pm.UserManagerInternal;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;

import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.KeyStoreSpi;
import java.security.Provider;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Unit tests for {@link KeyChainSystemService}.
 *
 * atest FrameworksServicesTests:com.android.server.security.keychain.KeyChainSystemServiceTest
 */
@SmallTest
@RunWith(AndroidJUnit4.class)
public class KeyChainSystemServiceTest {

    @Rule
    public final MockitoRule mockito = MockitoJUnit.rule();

    @Rule
    public final CheckFlagsRule mCheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule();

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Mock
    private Context mContext;
    @Mock
    private PackageManager mPackageManager;
    @Mock
    private DeviceIdleInternal mDeviceIdleInternal;
    private KeyChainStorage mKeyChainStorage;
    @Mock
    private UserManager mUserManager;
    @Mock
    private UserManagerInternal mUserManagerInternal;
    @Mock
    private DevicePolicyManagerInternal mDevicePolicyManagerInternal;

    @Mock
    private KeyPairGenerator mKeyPairGenerator;

    @Mock
    private KeyStoreSpi mKeyStoreSpi;
    private KeyStore mKeyStore;

    private KeyChainSystemService mService;
    private UserManagerInternal.UserLifecycleListener mUserLifecycleListener;

    @Before
    public void setUp() throws Exception {
        KeyStore2 fakeKeyStore2 = FakeKeyStore2Factory.create();

        Map<UserHandle, FakeIKeyChainService> userServices = new HashMap<>();

        Provider provider = new Provider("Dummy", 1.0, "Dummy") {};
        when(mKeyStoreSpi.engineContainsAlias(any())).thenReturn(true);
        mKeyStore = new TestKeyStore(mKeyStoreSpi, provider, "AndroidKeyStore");

        // Capture the UserLifecycleListener registered by the service
        doAnswer(invocation -> {
            mUserLifecycleListener = invocation.getArgument(0);
            return null;
        }).when(mUserManagerInternal).addUserLifecycleListener(any());

        LocalServices.addService(UserManagerInternal.class, mUserManagerInternal);
        when(mDevicePolicyManagerInternal.isUserAffiliatedWithDevice(anyInt())).thenReturn(true);
        LocalServices.addService(DevicePolicyManagerInternal.class, mDevicePolicyManagerInternal);

        // Use real KeyChainStorage with in-memory database, spied for failure testing
        mKeyChainStorage = spy(new KeyChainStorage(
                ApplicationProvider.getApplicationContext(), null));

        KeyChainSystemService.Injector injector = new KeyChainSystemService.Injector(mContext) {
            @Override
            public DeviceIdleInternal getDeviceIdleInternal() {
                return mDeviceIdleInternal;
            }

            @Override
            public PackageManager getPackageManager() {
                return mPackageManager;
            }

            @Override
            public KeyChain.KeyChainConnection bindToKeyChain(UserHandle user)
                    throws InterruptedException {
                FakeIKeyChainService service = userServices.computeIfAbsent(
                        user, u -> new FakeIKeyChainService(fakeKeyStore2, u.getIdentifier()));
                KeyChain.KeyChainConnection connection = mock(KeyChain.KeyChainConnection.class);
                when(connection.getService()).thenReturn(service);
                return connection;
            }

            @Override
            public KeyStore2 getKeyStore2() {
                return fakeKeyStore2;
            }

            @Override
            public java.security.KeyPairGenerator getKeyPairGenerator(String algorithm) {
                return mKeyPairGenerator;
            }

            @Override
            public java.security.KeyStore getKeyStore() throws java.security.KeyStoreException {
                return mKeyStore;
            }

            @Override
            public KeyChainStorage getKeyChainStorage() {
                return mKeyChainStorage;
            }

            @Override
            public UserManager getUserManager() {
                return mUserManager;
            }

            @Override
            public UserManagerInternal getUserManagerInternal() {
                return mUserManagerInternal;
            }

            @Override
            public void publishBinderService(KeyChainSystemService service, String name,
                    IBinder binder) {
                // No-op for testing
            }
        };

        mService = new KeyChainSystemService(mContext, injector);
        mService.onStart();
    }

    @After
    public void tearDown() {
        LocalServices.removeServiceForTest(KeyChainManagerInternal.class);
        LocalServices.removeServiceForTest(UserManagerInternal.class);
        LocalServices.removeServiceForTest(DevicePolicyManagerInternal.class);
    }

    @Test
    public void testOnStart_registersReceiver() {

        ArgumentCaptor<IntentFilter> filterCaptor = ArgumentCaptor.forClass(IntentFilter.class);
        verify(mContext).registerReceiverAsUser(
                any(BroadcastReceiver.class),
                eq(UserHandle.ALL),
                filterCaptor.capture(),
                eq(null),
                eq(null));

        IntentFilter filter = filterCaptor.getValue();
        assertThat(filter.hasAction(Intent.ACTION_PACKAGE_REMOVED)).isTrue();
        assertThat(filter.hasDataScheme("package")).isTrue();
    }

    @Test
    public void testPackageReceiver_forwardsBroadcastToKeyChain() {
        ArgumentCaptor<BroadcastReceiver> receiverCaptor =
                ArgumentCaptor.forClass(BroadcastReceiver.class);
        verify(mContext).registerReceiverAsUser(
                receiverCaptor.capture(),
                eq(UserHandle.ALL),
                any(IntentFilter.class),
                eq(null),
                eq(null));

        BroadcastReceiver receiver = receiverCaptor.getValue();

        Intent broadcastIntent = new Intent(Intent.ACTION_PACKAGE_REMOVED);

        // Mock service resolution
        ServiceInfo serviceInfo = new ServiceInfo();
        serviceInfo.packageName = "com.android.keychain";
        serviceInfo.name = "com.android.keychain.KeyChainService";
        serviceInfo.applicationInfo = new ApplicationInfo();
        serviceInfo.applicationInfo.packageName = serviceInfo.packageName;
        serviceInfo.applicationInfo.flags = ApplicationInfo.FLAG_SYSTEM;
        ResolveInfo resolveInfo = new ResolveInfo();
        resolveInfo.serviceInfo = serviceInfo;

        // Mock package manager to return KeyChain service only for IKeyChainService action
        when(mPackageManager.queryIntentServices(
                argThat(intent -> intent != null
                        && "android.security.IKeyChainService".equals(intent.getAction())),
                anyInt()))
                .thenReturn(Collections.singletonList(resolveInfo));
        when(mPackageManager.resolveService(any(), anyInt())).thenReturn(resolveInfo);

        // Set pending result to prevent NPE when getSendingUserId() is called.
        // We use a specific non-system user ID (10) to verify it is forwarded correctly.
        int userId = 10;
        BroadcastReceiver.PendingResult pendingResult = new BroadcastReceiver.PendingResult(
                0, null, null, BroadcastReceiver.PendingResult.TYPE_REGISTERED,
                false, false, null, userId, 0);
        receiver.setPendingResult(pendingResult);

        receiver.onReceive(mContext, broadcastIntent);

        // Verify that the KeyChain app was added to the temp allowlist
        verify(mDeviceIdleInternal).addPowerSaveTempWhitelistApp(
                eq(Process.myUid()),
                eq("com.android.keychain"),
                anyLong(),
                anyInt(),
                eq(false),
                eq(REASON_KEY_CHAIN),
                eq("keychain"));

        // Verify that the service was started for the correct user
        ArgumentCaptor<Intent> intentCaptor = ArgumentCaptor.forClass(Intent.class);
        verify(mContext).startServiceAsUser(intentCaptor.capture(), eq(UserHandle.of(userId)));

        Intent forwardedIntent = intentCaptor.getValue();
        assertThat(forwardedIntent.getAction()).isEqualTo(Intent.ACTION_PACKAGE_REMOVED);
        assertThat(forwardedIntent.getComponent().getPackageName())
                .isEqualTo("com.android.keychain");
    }





    @Test
    public void testGenerateUserKeyPair_returnsChain() throws Exception {
        KeyGenParameterSpec spec = new KeyGenParameterSpec.Builder(
                "alias", KeyProperties.PURPOSE_SIGN).build();
        KeymasterCertificateChain result = mService.generateUserKeyPair("RSA", spec, 0);
        assertThat(result).isNotNull();
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_DEVICE_CERTIFICATES)
    public void testGenerateDeviceKeyPair_returnsChain() throws Exception {
        KeyGenParameterSpec spec = new KeyGenParameterSpec.Builder(
                "alias", KeyProperties.PURPOSE_SIGN).build();

        X509Certificate mockCert = mock(X509Certificate.class);
        when(mockCert.getEncoded()).thenReturn(new byte[0]);

        when(mKeyStoreSpi.engineGetCertificateChain("alias"))
                .thenReturn(new Certificate[]{mockCert});

        KeymasterCertificateChain result = mService.generateDeviceKeyPair("RSA", spec);
        assertThat(result).isNotNull();
    }

    @Test
    public void testSetUserGrant_persistsToStorage() throws Exception {
        int uid = 10001;
        int userId = 10;
        String alias = "test_user_key";
        KeyPairAlias keyPairAlias = KeyPairAlias.user(alias, userId);

        boolean result = mService.setGrant(uid, keyPairAlias, true);

        assertThat(result).isTrue();
        // Verify state in real storage
        assertThat(mKeyChainStorage.hasGrant(keyPairAlias, uid))
                .isTrue();
    }

    @Test
    public void testSetUserGrant_storageFailure_returnsFalse() throws Exception {
        int uid = 10001;
        int userId = 10;
        String alias = "test_user_key";
        KeyPairAlias keyPairAlias = KeyPairAlias.user(alias, userId);

        // Mock failure using spy
        doReturn(false).when(mKeyChainStorage).setGrant(
                any(), anyInt(), anyBoolean());

        boolean result = mService.setGrant(uid, keyPairAlias, true);

        assertThat(result).isFalse();
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_DEVICE_CERTIFICATES)
    public void testSetDeviceGrant_persistsToStorage() throws Exception {
        int uid = 10002;
        String alias = "test_device_key";
        KeyPairAlias keyPairAlias = KeyPairAlias.device(alias);

        boolean result = mService.setGrant(uid, keyPairAlias, true);

        assertThat(result).isTrue();
        // Verify state in real storage.
        // Note: KeyPairAlias.device() sets userId to USER_ALL for device-scoped keys.
        assertThat(mKeyChainStorage.hasGrant(keyPairAlias, uid))
                .isTrue();
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_DEVICE_CERTIFICATES)
    public void testSetDeviceGrant_storageFailure_returnsFalse() throws Exception {
        int uid = 10002;
        String alias = "test_device_key";
        KeyPairAlias keyPairAlias = KeyPairAlias.device(alias);

        // Mock failure using spy
        doReturn(false).when(mKeyChainStorage).setGrant(
                any(), anyInt(), anyBoolean());

        boolean result = mService.setGrant(uid, keyPairAlias, true);

        assertThat(result).isFalse();
    }

    @Test
    public void testRemoveUserKeyPair_clearsGrants() throws Exception {
        int userId = 10;
        int uid = 10001;
        String alias = "test_user_key";
        KeyPairAlias keyPairAlias = KeyPairAlias.user(alias, userId);

        // Pre-populate grant in real storage
        mKeyChainStorage.setGrant(keyPairAlias, uid, true);
        assertThat(mKeyChainStorage.hasGrant(keyPairAlias, uid))
                .isTrue();

        boolean result = mService.removeKeyPair(keyPairAlias);

        assertThat(result).isTrue();
        // Verify grant is cleared
        assertThat(mKeyChainStorage.hasGrant(keyPairAlias, uid))
                .isFalse();
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_DEVICE_CERTIFICATES)
    public void testRemoveDeviceKeyPair_clearsGrants() throws Exception {
        int uid = 10002;
        String alias = "test_device_key";
        KeyPairAlias keyPairAlias = KeyPairAlias.device(alias);

        // Pre-populate grant in real storage (will be normalised to USER_ALL)
        mKeyChainStorage.setGrant(keyPairAlias, uid, true);
        assertThat(mKeyChainStorage.hasGrant(keyPairAlias, uid))
                .isTrue();

        when(mKeyStoreSpi.engineContainsAlias(alias)).thenReturn(true);

        boolean result = mService.removeKeyPair(keyPairAlias);

        assertThat(result).isTrue();
        // Verify grant is cleared
        assertThat(mKeyChainStorage.hasGrant(keyPairAlias, uid))
                .isFalse();
    }

    @Test
    public void testUserRemoved_clearsGrants() {
        int userId = 10;
        int otherUserId = 20;
        int uid1 = 10001;
        int uid2 = 20001;
        String alias = "test_key";

        KeyPairAlias targetAlias = KeyPairAlias.user(alias, userId);
        KeyPairAlias otherAlias = KeyPairAlias.user(alias, otherUserId);

        // Pre-populate grants for target user and another user
        mKeyChainStorage.setGrant(targetAlias, uid1, true);
        mKeyChainStorage.setGrant(otherAlias, uid2, true);

        assertThat(mKeyChainStorage.hasGrant(targetAlias, uid1))
                .isTrue();
        assertThat(mKeyChainStorage.hasGrant(otherAlias, uid2))
                .isTrue();

        UserInfo userInfo = new UserInfo(userId, "TestUser", 0);

        assertThat(mUserLifecycleListener).isNotNull();
        mUserLifecycleListener.onUserRemoved(userInfo);

        // Verify target user's grants are cleared, but other user's grants remain
        assertThat(mKeyChainStorage.hasGrant(targetAlias, uid1))
                .isFalse();
        assertThat(mKeyChainStorage.hasGrant(otherAlias, uid2))
                .isTrue();
    }

    @Test
    public void testGenerateUserKeyPair_persistsMetadata() throws Exception {
        int userId = 10;
        String alias = "test_user_key";
        KeyPairAlias keyPairAlias = KeyPairAlias.user(alias, userId);
        KeyGenParameterSpec spec = new KeyGenParameterSpec.Builder(
                alias, KeyProperties.PURPOSE_SIGN).build();

        KeymasterCertificateChain result = mService.generateKeyPair(
                "RSA", spec, keyPairAlias, "com.android.test", 10);

        assertThat(result).isNotNull();
        // Verify metadata in storage
        assertThat(mKeyChainStorage.getInstallerPackage(keyPairAlias))
                .isEqualTo("com.android.test");
        assertThat(mKeyChainStorage.getInstallerUserId(keyPairAlias)).isEqualTo(10);
        assertThat(mKeyChainStorage.isUserSelectable(keyPairAlias)).isFalse(); // Default is false
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_DEVICE_CERTIFICATES)
    public void testGenerateDeviceKeyPair_persistsMetadata() throws Exception {
        String alias = "test_device_key";
        KeyPairAlias keyPairAlias = KeyPairAlias.device(alias);
        KeyGenParameterSpec spec = new KeyGenParameterSpec.Builder(
                alias, KeyProperties.PURPOSE_SIGN).build();

        X509Certificate mockCert = mock(X509Certificate.class);
        when(mockCert.getEncoded()).thenReturn(new byte[0]);
        when(mKeyStoreSpi.engineGetCertificateChain(alias))
                .thenReturn(new Certificate[]{mockCert});

        KeymasterCertificateChain result = mService.generateKeyPair(
                "RSA", spec, keyPairAlias, "com.android.test", 10);

        assertThat(result).isNotNull();
        // Verify metadata in storage
        assertThat(mKeyChainStorage.getInstallerPackage(keyPairAlias))
                .isEqualTo("com.android.test");
        assertThat(mKeyChainStorage.getInstallerUserId(keyPairAlias)).isEqualTo(10);
        assertThat(mKeyChainStorage.isUserSelectable(keyPairAlias)).isFalse(); // Default is false
    }

    @Test
    public void testRemoveKeyPair_clearsMetadata() throws Exception {
        int userId = 10;
        String alias = "test_user_key";
        KeyPairAlias keyPairAlias = KeyPairAlias.user(alias, userId);

        // Pre-populate metadata
        mKeyChainStorage.saveKeyPair(keyPairAlias, "com.android.test", 10);
        assertThat(mKeyChainStorage.getInstallerPackage(keyPairAlias)).isNotNull();

        boolean result = mService.removeKeyPair(keyPairAlias);

        assertThat(result).isTrue();
        // Verify metadata is cleared
        assertThat(mKeyChainStorage.getInstallerPackage(keyPairAlias)).isNull();
    }

    @Test
    public void testUserRemoved_clearsMetadata() {
        int userId = 10;
        int otherUserId = 20;
        String alias = "test_key";
        KeyPairAlias targetAlias = KeyPairAlias.user(alias, userId);
        KeyPairAlias otherAlias = KeyPairAlias.user(alias, otherUserId);

        // Pre-populate metadata
        mKeyChainStorage.saveKeyPair(targetAlias, "com.android.test", 10);
        mKeyChainStorage.saveKeyPair(otherAlias, "com.android.test", 20);

        assertThat(mKeyChainStorage.getInstallerPackage(targetAlias)).isNotNull();
        assertThat(mKeyChainStorage.getInstallerPackage(otherAlias)).isNotNull();

        UserInfo userInfo = new UserInfo(userId, "TestUser", 0);
        mUserLifecycleListener.onUserRemoved(userInfo);

        // Verify target user's metadata is cleared, but other user's remains
        assertThat(mKeyChainStorage.getInstallerPackage(targetAlias)).isNull();
        assertThat(mKeyChainStorage.getInstallerPackage(otherAlias)).isNotNull();
    }

    @Test
    public void testSetKeyPairUserSelectable_persistsToStorage() throws Exception {
        KeyPairAlias keyPairAlias = KeyPairAlias.user("test_alias", 10);
        mKeyChainStorage.saveKeyPair(keyPairAlias, "pkg", 10);

        boolean result = mService.setKeyPairUserSelectable(keyPairAlias, true);
        assertThat(result).isTrue();
        assertThat(mKeyChainStorage.isUserSelectable(keyPairAlias)).isTrue();
    }

    @Test
    public void testGetGrantedKeyPairs_userScope() throws Exception {
        KeyPairAlias keyPairAlias = KeyPairAlias.user("test_alias", 10);
        int uid = UserHandle.getUid(10, 10001);

        mService.setGrant(uid, keyPairAlias, true);

        List<GrantedKeyInfo> granted = mService.getGrantedKeyPairs(
                uid, KeyChainManager.KEYPAIR_SCOPE_USER);
        List<String> aliases = granted.stream()
                .map(e -> e.getAlias())
                .toList();
        assertThat(aliases).containsExactly("test_alias");
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_DEVICE_CERTIFICATES)
    public void testGetGrantedKeyPairs_deviceScope() throws Exception {
        KeyPairAlias keyPairAlias = KeyPairAlias.device("device_alias");
        int uid = 10002;

        mService.setGrant(uid, keyPairAlias, true);

        List<GrantedKeyInfo> granted = mService.getGrantedKeyPairs(
                uid, KeyChainManager.KEYPAIR_SCOPE_DEVICE);
        List<String> aliases = granted.stream()
                .map(e -> e.getAlias())
                .toList();
        assertThat(aliases).containsExactly("device_alias");
    }
    private static class TestKeyStore extends KeyStore {

        protected TestKeyStore(KeyStoreSpi keyStoreSpi, Provider provider, String type) {
            super(keyStoreSpi, provider, type);
        }
    }
}
