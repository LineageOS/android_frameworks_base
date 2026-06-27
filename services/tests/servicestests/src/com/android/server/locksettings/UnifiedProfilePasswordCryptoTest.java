/*
 * Copyright 2026 The Android Open Source Project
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

package com.android.server.locksettings;

import static com.google.common.truth.Truth.assertThat;

import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;
import android.security.Flags;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import com.android.internal.widget.LockscreenCredential;
import com.android.server.locksettings.FakeKeyStore.FakeKeyStoreRule;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.security.KeyStore;

import javax.crypto.SecretKey;

@SmallTest
@Presubmit
@RunWith(AndroidJUnit4.class)
public class UnifiedProfilePasswordCryptoTest {

    @Rule public final FakeKeyStoreRule mFakeKeyStoreRule = new FakeKeyStoreRule();

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private KeyStore mKeyStore;
    private FakeGateKeeperService mGateKeeperService;

    @Before
    public void setUp() {
        mKeyStore = mFakeKeyStoreRule.getKeyStore();
        mGateKeeperService = new FakeGateKeeperService();
        FakeKeyStore.setFakeGatekeeperService(mGateKeeperService);
    }

    private void testEncryptionAndDecryption(int expectedKeyBits) throws Exception {
        final int userId = 10;
        final long protectorId = 12345L;
        final long parentSid = 67890L;
        final LockscreenCredential password =
                LockscreenCredential.createUnifiedProfilePassword("profile-password".getBytes());

        // Encrypt
        byte[] encryptedData =
                UnifiedProfilePasswordCrypto.encryptProfilePassword(
                        mKeyStore, userId, protectorId, parentSid, password);
        assertThat(encryptedData).isNotNull();

        // Verify key size in KeyStore
        String decryptAlias =
                UnifiedProfilePasswordCrypto.profilePasswordDecryptAlias(userId, protectorId);
        SecretKey key = (SecretKey) mKeyStore.getKey(decryptAlias, null);
        assertThat(key).isNotNull();
        assertThat(key.getEncoded().length * 8).isEqualTo(expectedKeyBits);

        // Decrypt and verify
        LockscreenCredential decryptedPassword =
                UnifiedProfilePasswordCrypto.decryptProfilePassword(
                        mKeyStore, userId, protectorId, encryptedData);
        assertThat(decryptedPassword.isNone()).isFalse();
        assertThat(decryptedPassword.getCredential()).isEqualTo(password.getCredential());
    }

    @Test
    @EnableFlags(Flags.FLAG_PROFILE_PASSWORD_AES256)
    public void testEncryptionAndDecryptionAes256() throws Exception {
        testEncryptionAndDecryption(/* expectedKeyBits= */ 256);
    }

    @Test
    @DisableFlags(Flags.FLAG_PROFILE_PASSWORD_AES256)
    public void testEncryptionAndDecryptionAes128() throws Exception {
        testEncryptionAndDecryption(/* expectedKeyBits= */ 128);
    }

    @Test
    public void testKeyRemoval() throws Exception {
        final int userId = 10;
        final long protectorId = 12345L;
        final long parentSid = 67890L;
        final LockscreenCredential password =
                LockscreenCredential.createUnifiedProfilePassword("profile-password".getBytes());

        UnifiedProfilePasswordCrypto.encryptProfilePassword(
                mKeyStore, userId, protectorId, parentSid, password);

        String decryptAlias =
                UnifiedProfilePasswordCrypto.profilePasswordDecryptAlias(userId, protectorId);
        assertThat(mKeyStore.containsAlias(decryptAlias)).isTrue();

        UnifiedProfilePasswordCrypto.removeKeystoreProfileKey(mKeyStore, userId, protectorId);
        assertThat(mKeyStore.containsAlias(decryptAlias)).isFalse();
    }
}
