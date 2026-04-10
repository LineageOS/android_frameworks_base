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
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.os.IBinder;
import android.os.Process;
import android.os.UserHandle;
import android.platform.test.annotations.RequiresFlagsEnabled;
import android.platform.test.flag.junit.CheckFlagsRule;
import android.platform.test.flag.junit.DeviceFlagsValueProvider;
import android.platform.test.flag.junit.SetFlagsRule;
import android.security.Flags;
import android.security.KeyChain;
import android.security.KeyStore2;
import android.security.keymaster.KeymasterCertificateChain;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import com.android.server.DeviceIdleInternal;
import com.android.server.LocalServices;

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

    @Mock
    private KeyPairGenerator mKeyPairGenerator;

    @Mock
    private KeyStoreSpi mKeyStoreSpi;
    private KeyStore mKeyStore;

    private KeyChainSystemService mService;

    @Before
    public void setUp() throws Exception {
        KeyStore2 fakeKeyStore2 = FakeKeyStore2Factory.create();

        Map<UserHandle, FakeIKeyChainService> userServices = new HashMap<>();

        Provider provider = new Provider("Dummy", 1.0, "Dummy") {};
        mKeyStore = new TestKeyStore(mKeyStoreSpi, provider, "AndroidKeyStore");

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
            public void publishBinderService(KeyChainSystemService service, String name,
                    IBinder binder) {
                // No-op for testing
            }
        };

        mService = new KeyChainSystemService(mContext, injector);
    }

    @After
    public void tearDown() {
        LocalServices.removeServiceForTest(KeyChainManagerInternal.class);
    }

    @Test
    public void testOnStart_registersReceiver() {
        mService.onStart();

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
        mService.onStart();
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


    private static class TestKeyStore extends KeyStore {
        protected TestKeyStore(KeyStoreSpi keyStoreSpi, Provider provider, String type) {
            super(keyStoreSpi, provider, type);
        }
    }
}
