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

import static com.google.common.truth.Truth.assertThat;

import android.content.Context;
import android.os.UserHandle;
import android.security.KeyChainManager;
import android.util.LongArray;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.List;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class KeyChainStorageTest {

    private KeyChainStorage mStorage;
    private Context mContext;

    @Before
    public void setUp() {
        mContext = ApplicationProvider.getApplicationContext();
        // Use null for in-memory database
        mStorage = new KeyChainStorage(mContext, null);
    }

    @Test
    public void testSetGrant_insertAndHasGrant() {
        String alias = "test_alias";
        int userId = 10;
        int uid = 10001;
        KeyPairAlias keyPairAlias = KeyPairAlias.user(alias, userId);

        // Initially no grant
        assertThat(mStorage.hasGrant(keyPairAlias, uid)).isFalse();

        // Insert grant
        boolean result = mStorage.setGrant(keyPairAlias, uid, true);
        assertThat(result).isTrue();

        // Verify grant exists
        assertThat(mStorage.hasGrant(keyPairAlias, uid)).isTrue();
    }

    @Test
    public void testSetGrant_revokeAndHasGrant() {
        String alias = "test_alias";
        int userId = 10;
        int uid = 10001;
        KeyPairAlias keyPairAlias = KeyPairAlias.user(alias, userId);

        // Insert grant
        mStorage.setGrant(keyPairAlias, uid, true);
        assertThat(mStorage.hasGrant(keyPairAlias, uid)).isTrue();

        // Revoke grant (set false)
        boolean result = mStorage.setGrant(keyPairAlias, uid, false);
        assertThat(result).isTrue(); // Should return true even if it existed

        // Verify grant is gone
        assertThat(mStorage.hasGrant(keyPairAlias, uid)).isFalse();
    }

    @Test
    public void testSetGrant_revokeNonExistent_returnsTrue() {
        String alias = "test_alias";
        int userId = 10;
        int uid = 10001;
        KeyPairAlias keyPairAlias = KeyPairAlias.user(alias, userId);

        // Revoke non-existent grant
        boolean result = mStorage.setGrant(keyPairAlias, uid, false);
        assertThat(result).isTrue(); // Should return true
    }

    @Test
    public void testRemoveGrantsForKey_userScope() {
        String alias = "test_alias";
        int userId = 10;
        int uid1 = 10001;
        int uid2 = 10002;
        KeyPairAlias keyPairAlias = KeyPairAlias.user(alias, userId);

        mStorage.setGrant(keyPairAlias, uid1, true);
        mStorage.setGrant(keyPairAlias, uid2, true);

        assertThat(mStorage.hasGrant(keyPairAlias, uid1)).isTrue();
        assertThat(mStorage.hasGrant(keyPairAlias, uid2)).isTrue();

        // Remove grants for key
        LongArray result = mStorage.removeGrantsForKey(keyPairAlias);
        assertThat(result.size()).isEqualTo(2);

        // Both grants should be gone
        assertThat(mStorage.hasGrant(keyPairAlias, uid1)).isFalse();
        assertThat(mStorage.hasGrant(keyPairAlias, uid2)).isFalse();
    }

    @Test
    public void testRemoveGrantsForKey_deviceScope() {
        String alias = "test_device_alias";
        int uid = 10002;
        KeyPairAlias deviceAlias = KeyPairAlias.device(alias);

        mStorage.setGrant(deviceAlias, uid, true);
        assertThat(mStorage.hasGrant(deviceAlias, uid)).isTrue();

        // Remove grants for key
        LongArray result = mStorage.removeGrantsForKey(deviceAlias);
        assertThat(result.size()).isEqualTo(1);

        // Grant should be gone
        assertThat(mStorage.hasGrant(deviceAlias, uid)).isFalse();
    }

    @Test
    public void testCleanGrantsForUser() {
        String alias = "test_alias";
        int userId1 = 10;
        int userId2 = 20;
        int uid = 10001;
        KeyPairAlias alias1 = KeyPairAlias.user(alias, userId1);
        KeyPairAlias alias2 = KeyPairAlias.user(alias, userId2);

        mStorage.setGrant(alias1, uid, true);
        mStorage.setGrant(alias2, uid, true);

        // Clean grants for user 10
        LongArray result = mStorage.cleanGrantsForUser(userId1);
        assertThat(result.size()).isEqualTo(1);

        // User 10 grants should be gone, User 20 grants should remain
        assertThat(mStorage.hasGrant(alias1, uid)).isFalse();
        assertThat(mStorage.hasGrant(alias2, uid)).isTrue();
    }

    @Test
    public void testCleanGrantsForUser_doesNotRemoveDeviceGrants() {
        String alias1 = "test_user_alias";
        String alias2 = "test_device_alias";
        int uid1 = 10001;
        int uid2 = 10002;
        KeyPairAlias userAlias = KeyPairAlias.user(alias1, 10);
        KeyPairAlias deviceAlias = KeyPairAlias.device(alias2);

        mStorage.setGrant(userAlias, uid1, true);
        mStorage.setGrant(deviceAlias, uid2, true);

        // Clean grants for user 10
        LongArray result = mStorage.cleanGrantsForUser(10);
        assertThat(result.size()).isEqualTo(1);

        // User grant should be gone, Device grant should remain (because it is stored as USER_ALL)
        assertThat(mStorage.hasGrant(userAlias, uid1)).isFalse();
        assertThat(mStorage.hasGrant(deviceAlias, uid2)).isTrue();
    }

    @Test
    public void testSetGrant_idempotentDoesNotResetId() {
        String alias = "test_alias";
        int userId = 10;
        int uid = 10001;
        KeyPairAlias keyPairAlias = KeyPairAlias.user(alias, userId);

        // Insert grant
        boolean result1 = mStorage.setGrant(keyPairAlias, uid, true);
        assertThat(result1).isTrue();
        mStorage.setGrantKeyId(keyPairAlias, uid, 12345L);
        long initialId = mStorage.getGrantKeyId(keyPairAlias, uid);
        assertThat(initialId).isEqualTo(12345L);

        // Call setGrant again with same parameters
        boolean result2 = mStorage.setGrant(keyPairAlias, uid, true);
        assertThat(result2).isTrue();
        long subsequentId = mStorage.getGrantKeyId(keyPairAlias, uid);

        // ID should not be reset
        assertThat(subsequentId).isEqualTo(initialId);
    }

    @Test
    public void testSaveAndGetKeyPair_userScope() {
        KeyPairAlias alias = KeyPairAlias.user("test_alias", 10);

        // Initially null/default
        assertThat(mStorage.getInstallerPackage(alias)).isNull();
        assertThat(mStorage.getInstallerUserId(alias)).isNull();
        assertThat(mStorage.isUserSelectable(alias)).isFalse(); // Default to false

        // Save
        boolean result = mStorage.saveKeyPair(alias, "com.android.test", 10);
        assertThat(result).isTrue();

        // Verify
        assertThat(mStorage.getInstallerPackage(alias)).isEqualTo("com.android.test");
        assertThat(mStorage.getInstallerUserId(alias)).isEqualTo(10);
        assertThat(mStorage.isUserSelectable(alias)).isFalse(); // Default is false
    }

    @Test
    public void testSaveAndGetKeyPair_deviceScope() {
        KeyPairAlias alias = KeyPairAlias.device("test_device_alias");

        boolean result = mStorage.saveKeyPair(alias, "com.android.test", 0);
        assertThat(result).isTrue();

        // Verify
        assertThat(mStorage.getInstallerPackage(alias)).isEqualTo("com.android.test");
        assertThat(mStorage.getInstallerUserId(alias)).isEqualTo(0);
        assertThat(mStorage.isUserSelectable(alias)).isFalse(); // Default is false
    }

    @Test
    public void testSaveKeyPair_nullInstaller_savesNull() {
        KeyPairAlias alias = KeyPairAlias.user("test_alias", 10);

        boolean result = mStorage.saveKeyPair(alias, null, null);
        assertThat(result).isTrue();

        assertThat(mStorage.getInstallerPackage(alias)).isNull();
        assertThat(mStorage.getInstallerUserId(alias)).isNull();
    }

    @Test
    public void testSaveKeyPair_overwritesExisting() {
        KeyPairAlias alias = KeyPairAlias.user("test_alias", 10);

        mStorage.saveKeyPair(alias, "package1", 10);
        mStorage.saveKeyPair(alias, "package2", 20);

        assertThat(mStorage.getInstallerPackage(alias)).isEqualTo("package2");
        assertThat(mStorage.getInstallerUserId(alias)).isEqualTo(20);
    }

    @Test
    public void testSetUserSelectability() {
        KeyPairAlias alias = KeyPairAlias.user("test_alias", 10);
        mStorage.saveKeyPair(alias, "com.android.test", 10);
        assertThat(mStorage.isUserSelectable(alias)).isFalse();

        boolean result = mStorage.setUserSelectability(alias, true);
        assertThat(result).isTrue();
        assertThat(mStorage.isUserSelectable(alias)).isTrue();
    }

    @Test
    public void testRemoveMetadata() {
        KeyPairAlias alias = KeyPairAlias.user("test_alias", 10);

        mStorage.saveKeyPair(alias, "package", 10);
        assertThat(mStorage.getInstallerPackage(alias)).isNotNull();

        boolean result = mStorage.removeMetadata(alias);
        assertThat(result).isTrue();

        assertThat(mStorage.getInstallerPackage(alias)).isNull();
        assertThat(mStorage.isUserSelectable(alias)).isFalse(); // Reverts to default false
    }

    @Test
    public void testCleanMetadataForUser() {
        KeyPairAlias alias1 = KeyPairAlias.user("alias1", 10);
        KeyPairAlias alias2 = KeyPairAlias.user("alias2", 20);

        mStorage.saveKeyPair(alias1, "package", 10);
        mStorage.saveKeyPair(alias2, "package", 20);

        assertThat(mStorage.getInstallerPackage(alias1)).isNotNull();
        assertThat(mStorage.getInstallerPackage(alias2)).isNotNull();

        boolean result = mStorage.cleanMetadataForUser(10);
        assertThat(result).isTrue();

        assertThat(mStorage.getInstallerPackage(alias1)).isNull();
        assertThat(mStorage.getInstallerPackage(alias2)).isNotNull();
    }

    @Test
    public void testDump() {
        KeyPairAlias alias1 = KeyPairAlias.user("alias1", 10);
        KeyPairAlias alias2 = KeyPairAlias.device("alias2");
        mStorage.setGrant(alias1, 10001, true);
        mStorage.setGrant(alias2, 10002, true);
        mStorage.setGrantKeyId(alias2, 10002, 0x1234L);
        mStorage.saveKeyPair(alias1, "package1", 10);

        StringWriter sw = new StringWriter();
        PrintWriter pw = new PrintWriter(sw);
        mStorage.dump(pw);
        pw.flush();

        String dumpOutput = sw.toString();
        assertThat(dumpOutput).contains("KeyChainStorage grants:");
        assertThat(dumpOutput).contains("alias1");
        assertThat(dumpOutput).contains("alias2");
        assertThat(dumpOutput).contains("key_id=null");
        assertThat(dumpOutput).contains("key_id=0x");
        assertThat(dumpOutput).contains("KeyChainStorage metadata:");
        assertThat(dumpOutput).contains("selectable=false");
        assertThat(dumpOutput).contains("installerPkg=package1");
    }

    @Test
    public void testGetGrantedKeyPairAliases_userAndDeviceScopes() {
        KeyPairAlias alias1 = KeyPairAlias.user("alias1", 10);
        KeyPairAlias alias2 = KeyPairAlias.user("alias2", 10);
        KeyPairAlias aliasDevice = KeyPairAlias.device("deviceAlias");
        int uid = 10001;

        mStorage.setGrant(alias1, uid, true);
        mStorage.setGrant(alias2, uid, true);
        mStorage.setGrant(aliasDevice, uid, true);

        List<String> userPairs = mStorage.getGrantedKeyPairAliases(
                uid, KeyChainManager.KEYPAIR_SCOPE_USER, 10);
        assertThat(userPairs).containsExactly("alias1", "alias2");

        List<String> devicePairs = mStorage.getGrantedKeyPairAliases(
                uid, KeyChainManager.KEYPAIR_SCOPE_DEVICE, UserHandle.USER_ALL);
        assertThat(devicePairs).containsExactly("deviceAlias");
    }
}
