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
 * limitations under the License
 */

package com.android.server.locksettings;

import static android.content.pm.UserInfo.FLAG_FOR_TESTING;
import static android.content.pm.UserInfo.FLAG_FULL;
import static android.content.pm.UserInfo.FLAG_MAIN;
import static android.content.pm.UserInfo.FLAG_PRIMARY;

import static com.android.internal.widget.LockPatternUtils.CREDENTIAL_TYPE_NONE;
import static com.android.internal.widget.LockPatternUtils.CREDENTIAL_TYPE_PASSWORD;
import static com.android.internal.widget.LockPatternUtils.CREDENTIAL_TYPE_PASSWORD_OR_PIN;
import static com.android.internal.widget.LockPatternUtils.CREDENTIAL_TYPE_PIN;
import static com.android.internal.widget.LockPatternUtils.CURRENT_LSKF_BASED_PROTECTOR_ID_KEY;
import static com.android.internal.widget.LockPatternUtils.PIN_LENGTH_UNAVAILABLE;
import static com.android.internal.widget.PreviousLockscreenCredentialStatus.STATUS_ACTIVE;
import static com.android.internal.widget.PreviousLockscreenCredentialStatus.STATUS_EXPIRED_TIME;
import static com.android.internal.widget.PreviousLockscreenCredentialStatus.STATUS_UNKNOWN;
import static com.android.server.locksettings.SyntheticPasswordManager.FAILURE_COUNTER_FILE_SIZE;
import static com.android.server.locksettings.SyntheticPasswordManager.FAILURE_COUNTER_NAME;
import static com.android.server.locksettings.SyntheticPasswordManager.PASSWORD_DATA_NAME;
import static com.android.server.locksettings.SyntheticPasswordManager.PASSWORD_METRICS_NAME;
import static com.android.server.locksettings.SyntheticPasswordManager.SECDISCARDABLE_NAME;
import static com.android.server.locksettings.SyntheticPasswordManager.SP_BLOB_NAME;
import static com.android.server.locksettings.SyntheticPasswordManager.SP_HANDLE_NAME;
import static com.android.server.locksettings.SyntheticPasswordManager.WEAVER_SLOT_NAME;
import static com.android.server.locksettings.UnifiedProfilePasswordCrypto.decryptProfilePassword;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.junit.Assume.assumeFalse;
import static org.junit.Assume.assumeTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import static java.nio.charset.StandardCharsets.UTF_8;

import android.app.admin.PasswordMetrics;
import android.content.pm.UserInfo;
import android.os.RemoteException;
import android.os.UserHandle;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;
import android.util.SparseArray;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import com.android.internal.widget.LockscreenCredential;
import com.android.internal.widget.PreviousLockscreenCredentialStatus;
import com.android.internal.widget.VerifyCredentialResponse;
import com.android.server.locksettings.SyntheticPasswordManager.AuthenticationResult;
import com.android.server.locksettings.SyntheticPasswordManager.PasswordData;
import com.android.server.locksettings.SyntheticPasswordManager.PreviousLskfBasedProtectorData;
import com.android.server.security.weaver.MockWeaverService;

import libcore.util.HexEncoding;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntFunction;

/**
 * atest FrameworksServicesTests:SyntheticPasswordTests
 */
@SmallTest
@Presubmit
@RunWith(AndroidJUnit4.class)
public class SyntheticPasswordTests extends BaseLockSettingsServiceTests {

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    public static final byte[] PAYLOAD = new byte[] {1, 2, -1, -2, 55};
    public static final byte[] PAYLOAD2 = new byte[] {2, 3, -2, -3, 44, 1};

    // This is the hex of the raw synthetic password that's used by the known-answer tests for key
    // derivation and synthetic password generation. It is generated from FIXED_P0 and FIXED_P1. It
    // can be reproduced by the following Python code:
    // import hashlib
    // print(hashlib.sha512(b"sp-split" + b"\0"*120 + bytes(range(1,65))).hexdigest())
    private static final String FIXED_SP_HEX =
            "A2A9F8A7DF3332B5A520789908170721C369ACA5ADFFF6561C9C569B41A0A1D1"
                    + "A9F5D176BE657838F410244CC8301578085BDD4B77762C209AE6138BFC2E7BF2";
    private static final byte[] FIXED_SP_V3_AND_LOWER;
    private static final byte[] FIXED_SP_V4;

    private static final byte[] FIXED_P0 = new byte[32];
    private static final byte[] FIXED_P1 = new byte[32];

    static {
        // v1-v3 synthetic passwords are hex (as binary). v4 are just the original binary.
        FIXED_SP_V3_AND_LOWER = FIXED_SP_HEX.getBytes();
        FIXED_SP_V4 = HexEncoding.decode(FIXED_SP_HEX);
        for (int i = 0; i < 32; i++) {
            FIXED_P0[i] = (byte) (i + 1);
            FIXED_P1[i] = (byte) (i + 33);
        }
    }

    // These are the synthetic password versions that key derivation is tested for. The version
    // numbers are hardcoded to make the tests independent of the definitions in the non-test code.
    private static final byte[] TESTED_SP_VERSIONS = {2, 3, 4};

    // The spblob file contains a two-byte header plus two layers of AES-GCM encryption, each of
    // which has 12 + 16 == 28 bytes of metadata. The following constant is an arbitrary size that
    // is greater than the header size but shorter than the minimum file size.
    private static final int TOO_SHORT_SPBLOB_SIZE = 25;

    private static final int SPBLOB_VERSION_OFFSET = 0;
    private static final int SPBLOB_PROTECTOR_TYPE_OFFSET = 1;
    private static final int INVALID_SPBLOB_VERSION = 99;
    private static final int INVALID_PROTECTOR_TYPE = 99;

    private MockSyntheticPasswordManager createMockSyntheticPasswordManager() {
        return new MockSyntheticPasswordManager(
                mContext,
                mStorage,
                mUserManager,
                mPasswordSlotManager,
                mKeyStoreRule.getKeyStore(),
                mInjector.getPreviousCredentialValidityPeriod(),
                () -> mInjector.getSystemTime(),
                () -> mInjector.getTimeSinceBoot());
    }

    private long createLskfBasedProtector(
            SyntheticPasswordManager manager,
            LockscreenCredential credential,
            SyntheticPassword sp,
            int userId) {
        return manager.createLskfBasedProtector(
                        mGateKeeperService,
                        credential,
                        sp,
                        userId,
                        /* setupPrevCred= */ false,
                        /* preservePrevCred= */ false)
                .newProtectorId();
    }

    @Test
    public void testNoneLskfBasedProtector() throws RemoteException {
        final int USER_ID = 10;
        MockSyntheticPasswordManager manager = createMockSyntheticPasswordManager();
        SyntheticPassword sp = manager.newSyntheticPassword(USER_ID);
        assertFalse(lskfGatekeeperHandleExists(USER_ID));
        long protectorId =
                createLskfBasedProtector(manager, LockscreenCredential.createNone(), sp, USER_ID);
        assertFalse(lskfGatekeeperHandleExists(USER_ID));
        assertFalse(manager.hasPasswordData(protectorId, USER_ID));
        assertFalse(manager.hasPasswordMetrics(protectorId, USER_ID));

        AuthenticationResult result = manager.unlockLskfBasedProtector(mGateKeeperService,
                protectorId, LockscreenCredential.createNone(), USER_ID, null);
        assertArrayEquals(result.syntheticPassword.deriveKeyStorePassword(),
                sp.deriveKeyStorePassword());
    }

    @Test
    public void testNonNoneLskfBasedProtector() throws RemoteException {
        final int USER_ID = 10;
        final LockscreenCredential password = newPassword("user-password");
        final LockscreenCredential badPassword = newPassword("bad-password");
        MockSyntheticPasswordManager manager = createMockSyntheticPasswordManager();
        SyntheticPassword sp = manager.newSyntheticPassword(USER_ID);
        assertFalse(lskfGatekeeperHandleExists(USER_ID));
        long protectorId = createLskfBasedProtector(manager, password, sp, USER_ID);
        assertTrue(lskfGatekeeperHandleExists(USER_ID));
        assertTrue(manager.hasPasswordData(protectorId, USER_ID));
        assertTrue(manager.hasPasswordMetrics(protectorId, USER_ID));

        AuthenticationResult result = manager.unlockLskfBasedProtector(mGateKeeperService,
                protectorId, password, USER_ID, null);
        assertArrayEquals(result.syntheticPassword.deriveKeyStorePassword(),
                sp.deriveKeyStorePassword());

        result = manager.unlockLskfBasedProtector(mGateKeeperService, protectorId, badPassword,
                USER_ID, null);
        assertNull(result.syntheticPassword);
    }

    private long createSpAndTokenBasedProtector(int userId, byte[] token) throws Exception {
        SyntheticPassword sp = mSpManager.newSyntheticPassword(userId);
        long tokenHandle =
                mSpManager.addPendingToken(
                        token, SyntheticPasswordManager.TOKEN_TYPE_STRONG, userId, null);
        assertTrue(mSpManager.createTokenBasedProtector(tokenHandle, sp, userId));
        return tokenHandle;
    }

    @FunctionalInterface
    private interface ProtectorCorrupter {
        void corrupt(int userId, long protectorId) throws Exception;
    }

    @FunctionalInterface
    private interface SpBlobCorrupter {
        /**
         * Corrupts the spblob file.
         *
         * @return null to delete the spblob file, or a new byte array with which the contents of
         *     the spblob file will be replaced.
         */
        byte[] corrupt(byte[] spblob) throws Exception;
    }

    private ProtectorCorrupter protectorCorrupterFromSpBlobCorrupter(
            SpBlobCorrupter spBlobCorrupter) {
        return (userId, protectorId) -> {
            byte[] spblob = mStorage.readSyntheticPasswordState(userId, protectorId, SP_BLOB_NAME);
            assertNotNull(spblob);
            assertTrue(spblob.length > TOO_SHORT_SPBLOB_SIZE);
            assertNotEquals(INVALID_SPBLOB_VERSION, spblob[SPBLOB_VERSION_OFFSET]);
            assertNotEquals(INVALID_PROTECTOR_TYPE, spblob[SPBLOB_PROTECTOR_TYPE_OFFSET]);
            spblob = spBlobCorrupter.corrupt(spblob);
            if (spblob == null) {
                mStorage.deleteSyntheticPasswordState(userId, protectorId, SP_BLOB_NAME);
            } else {
                mStorage.writeSyntheticPasswordState(userId, protectorId, SP_BLOB_NAME, spblob);
            }
        };
    }

    // Creates a synthetic password and an LSKF-based protector, runs the given corrupter, and then
    // verifies that unlockLskfBasedProtector() with the correct credential fails with OTHER_ERROR
    // (and in particular doesn't just throw a RuntimeException).
    private void verifyUnlockingCorruptLskfBasedProtector(ProtectorCorrupter corrupter)
            throws Exception {
        final int userId = 10;
        final LockscreenCredential password = newPassword("password");
        SyntheticPassword sp = mSpManager.newSyntheticPassword(userId);
        long protectorId = createLskfBasedProtector(mSpManager, password, sp, userId);
        corrupter.corrupt(userId, protectorId);
        AuthenticationResult result =
                mSpManager.unlockLskfBasedProtector(
                        mGateKeeperService, protectorId, password, userId, null);
        assertNull(result.syntheticPassword);
        assertEquals(VerifyCredentialResponse.OTHER_ERROR, result.response);
    }

    // Creates a synthetic password and a token-based protector, runs the given corrupter, and then
    // verifies that unlockTokenBasedProtector() with the correct token fails with OTHER_ERROR (and
    // in particular doesn't just throw a RuntimeException).
    private void verifyUnlockingCorruptTokenBasedProtector(ProtectorCorrupter corrupter)
            throws Exception {
        final int userId = 10;
        final byte[] token = "token".getBytes();
        long protectorId = createSpAndTokenBasedProtector(userId, token);
        corrupter.corrupt(userId, protectorId);
        AuthenticationResult result =
                mSpManager.unlockTokenBasedProtector(
                        mGateKeeperService, protectorId, token, userId);
        assertNull(result.syntheticPassword);
        assertEquals(VerifyCredentialResponse.OTHER_ERROR, result.response);
    }

    private void verifyUnlockingCorruptProtector(ProtectorCorrupter corrupter) throws Exception {
        verifyUnlockingCorruptLskfBasedProtector(corrupter);
        verifyUnlockingCorruptTokenBasedProtector(corrupter);
    }

    private void verifyUnlockingCorruptProtector(SpBlobCorrupter spBlobCorrupter) throws Exception {
        verifyUnlockingCorruptProtector(protectorCorrupterFromSpBlobCorrupter(spBlobCorrupter));
    }

    @Test
    public void testUnlockingProtectorWithMissingSpBlob() throws Exception {
        SpBlobCorrupter corrupter =
                spblob -> {
                    return null;
                };
        verifyUnlockingCorruptProtector(corrupter);
    }

    @Test
    public void testUnlockingProtectorWithEmptySpBlob() throws Exception {
        SpBlobCorrupter corrupter =
                spblob -> {
                    return new byte[0];
                };
        verifyUnlockingCorruptProtector(corrupter);
    }

    @Test
    public void testUnlockingProtectorWithUnknownSpblobVersion() throws Exception {
        SpBlobCorrupter corrupter =
                spblob -> {
                    byte[] corrupted = Arrays.copyOf(spblob, spblob.length);
                    corrupted[SPBLOB_VERSION_OFFSET] = INVALID_SPBLOB_VERSION;
                    return corrupted;
                };
        verifyUnlockingCorruptProtector(corrupter);
    }

    @Test
    public void testUnlockingLskfBasedProtectorWithUnexpectedProtectorType() throws Exception {
        ProtectorCorrupter corrupter =
                protectorCorrupterFromSpBlobCorrupter(
                        spblob -> {
                            byte[] corrupted = Arrays.copyOf(spblob, spblob.length);
                            corrupted[SPBLOB_PROTECTOR_TYPE_OFFSET] = INVALID_PROTECTOR_TYPE;
                            return corrupted;
                        });
        // For now only run this test case on unlockLskfBasedProtector(), since currently
        // unlockTokenBasedProtector() doesn't validate the protector type.
        verifyUnlockingCorruptLskfBasedProtector(corrupter);
    }

    @Test
    public void testUnlockingProtectorWithTooShortEncryptedSp() throws Exception {
        // This should cause decryption to fail because the encrypted data is shorter than the
        // minimum length.
        SpBlobCorrupter corrupter =
                spblob -> {
                    return Arrays.copyOf(spblob, TOO_SHORT_SPBLOB_SIZE);
                };
        verifyUnlockingCorruptProtector(corrupter);
    }

    @Test
    public void testUnlockingProtectorWithCorruptEncryptedSp() throws Exception {
        // This should cause decryption to fail because the encrypted data is inauthentic.
        SpBlobCorrupter corrupter =
                spblob -> {
                    byte[] corrupted = Arrays.copyOf(spblob, spblob.length);
                    corrupted[corrupted.length - 1] ^= 0xff;
                    return corrupted;
                };
        verifyUnlockingCorruptProtector(corrupter);
    }

    @Test
    public void testUnlockingProtectorWithMissingProtectorKey() throws Exception {
        ProtectorCorrupter corrupter =
                (userId, protectorId) -> {
                    SyntheticPasswordCrypto.destroyProtectorKey(
                            mKeyStoreRule.getKeyStore(),
                            mSpManager.getProtectorKeyAlias(protectorId));
                };
        verifyUnlockingCorruptProtector(corrupter);
    }

    @Test
    public void testDestroyTokenBasedProtector_doesNotThrowIfSpblobMissing() throws Exception {
        final int userId = 10;
        final byte[] token = "some-token".getBytes();
        long protectorId = createSpAndTokenBasedProtector(userId, token);
        assertTrue(protectorKeyExists(protectorId));
        mStorage.deleteSyntheticPasswordState(userId, protectorId, SP_BLOB_NAME);
        mSpManager.destroyTokenBasedProtector(protectorId, userId);
        // The keystore key should still have been deleted
        assertFalse(protectorKeyExists(protectorId));
    }

    @Test
    public void testDestroyTokenBasedProtector_doesNotThrowIfSpblobEmpty() throws Exception {
        final int userId = 10;
        final byte[] token = "some-token".getBytes();
        long protectorId = createSpAndTokenBasedProtector(userId, token);
        assertTrue(protectorKeyExists(protectorId));
        mStorage.writeSyntheticPasswordState(userId, protectorId, SP_BLOB_NAME, new byte[0]);
        mSpManager.destroyTokenBasedProtector(protectorId, userId);
        // The keystore key should still have been deleted
        assertFalse(protectorKeyExists(protectorId));
    }

    private boolean lskfGatekeeperHandleExists(int userId) throws RemoteException {
        return mGateKeeperService.getSecureUserId(SyntheticPasswordManager.fakeUserId(userId)) != 0;
    }

    private boolean protectorKeyExists(long protectorId) throws Exception {
        return mKeyStoreRule
                .getKeyStore()
                .containsAlias(mSpManager.getProtectorKeyAlias(protectorId));
    }

    private void initSpAndSetCredential(int userId, LockscreenCredential credential)
            throws RemoteException {
        mService.initializeSyntheticPassword(userId);
        List<UserInfo> profiles = mUserManager.getProfiles(userId);
        if (profiles != null) {
            // Ensure that any managed profiles have initialized SPs.
            profiles.stream()
                    .filter(userInfo -> userInfo.isManagedProfile())
                    .forEach(userInfo -> mService.initializeSyntheticPassword(userInfo.id));
        }
        assertTrue(mService.setLockCredential(credential, nonePassword(), userId));
        assertEquals(credential.getType(), mService.getCredentialType(userId));
    }

    // Tests that the FRP credential is updated when an LSKF-based protector is created for the user
    // that owns the FRP credential, if the device is already provisioned.
    @Test
    public void testFrpCredentialSyncedIfDeviceProvisioned() throws RemoteException {
        setDeviceProvisioned(true);
        mService.initializeSyntheticPassword(PRIMARY_USER_ID);
        verify(mStorage.mPersistentDataBlockManager).setFrpCredentialHandle(any());
    }

    // Tests that the FRP credential is not updated when an LSKF-based protector is created for the
    // user that owns the FRP credential, if the new credential is empty and the device is not yet
    // provisioned.
    @Test
    public void testEmptyFrpCredentialNotSyncedIfDeviceNotProvisioned() throws RemoteException {
        setDeviceProvisioned(false);
        mService.initializeSyntheticPassword(PRIMARY_USER_ID);
        verify(mStorage.mPersistentDataBlockManager, never()).setFrpCredentialHandle(any());
    }

    // Tests that the FRP credential is updated when an LSKF-based protector is created for the user
    // that owns the FRP credential, if the new credential is nonempty and the device is not yet
    // provisioned.
    @Test
    public void testNonEmptyFrpCredentialSyncedIfDeviceNotProvisioned() throws RemoteException {
        setDeviceProvisioned(false);
        mService.initializeSyntheticPassword(PRIMARY_USER_ID);
        verify(mStorage.mPersistentDataBlockManager, never()).setFrpCredentialHandle(any());
        mService.setLockCredential(newPassword("password"), nonePassword(), PRIMARY_USER_ID);
        verify(mStorage.mPersistentDataBlockManager).setFrpCredentialHandle(any());
    }

    @Test
    public void testChangeCredential() throws RemoteException {
        final LockscreenCredential password = newPassword("password");
        final LockscreenCredential newPassword = newPassword("newpassword");

        initSpAndSetCredential(PRIMARY_USER_ID, password);
        long sid = mGateKeeperService.getSecureUserId(PRIMARY_USER_ID);
        mService.setLockCredential(newPassword, password, PRIMARY_USER_ID);
        assertTrue(
                mService.verifyCredential(newPassword, PRIMARY_USER_ID, 0 /* flags */).isMatched());
        assertEquals(sid, mGateKeeperService.getSecureUserId(PRIMARY_USER_ID));
    }

    @Test
    public void testVerifyCredential() throws RemoteException {
        LockscreenCredential password = newPassword("password");
        LockscreenCredential badPassword = newPassword("badpassword");

        initSpAndSetCredential(PRIMARY_USER_ID, password);
        assertTrue(mService.verifyCredential(password, PRIMARY_USER_ID, 0 /* flags */).isMatched());
        verify(mActivityManager).unlockUser2(eq(PRIMARY_USER_ID), any());

        VerifyCredentialResponse response =
                mService.verifyCredential(badPassword, PRIMARY_USER_ID, 0 /* flags */);
        if (mSpManager.isWeaverEnabled()) {
            assertTrue(response.isCredCertainlyIncorrect());
            assertFalse(response.isCredTooShort());
            assertFalse(response.isCredAlreadyTried());
        } else {
            assertTrue(response.isOtherError());
        }
    }

    @Test
    public void testClearCredential() throws RemoteException {
        LockscreenCredential password = newPassword("password");
        LockscreenCredential badPassword = newPassword("newpassword");

        initSpAndSetCredential(PRIMARY_USER_ID, password);
        long sid = mGateKeeperService.getSecureUserId(PRIMARY_USER_ID);
        // clear password
        mService.setLockCredential(nonePassword(), password, PRIMARY_USER_ID);
        assertEquals(0 ,mGateKeeperService.getSecureUserId(PRIMARY_USER_ID));

        // set a new password
        mService.setLockCredential(badPassword, nonePassword(), PRIMARY_USER_ID);
        assertTrue(
                mService.verifyCredential(badPassword, PRIMARY_USER_ID, 0 /* flags */).isMatched());
        assertNotEquals(sid, mGateKeeperService.getSecureUserId(PRIMARY_USER_ID));
    }

    @Test
    public void testChangeCredentialKeepsAuthSecret() throws RemoteException {
        LockscreenCredential password = newPassword("password");
        LockscreenCredential newPassword = newPassword("newPassword");

        initSpAndSetCredential(PRIMARY_USER_ID, password);
        mService.setLockCredential(newPassword, password, PRIMARY_USER_ID);
        assertTrue(
                mService.verifyCredential(newPassword, PRIMARY_USER_ID, 0 /* flags */).isMatched());

        // Check the same secret was passed each time
        ArgumentCaptor<byte[]> secret = ArgumentCaptor.forClass(byte[].class);
        verify(mAuthSecretService, atLeastOnce()).setPrimaryUserCredential(secret.capture());
        for (byte[] val : secret.getAllValues()) {
          assertArrayEquals(val, secret.getAllValues().get(0));
        }
    }

    @Test
    public void testVerifyPassesPrimaryUserAuthSecret() throws RemoteException {
        LockscreenCredential password = newPassword("password");

        initSpAndSetCredential(PRIMARY_USER_ID, password);
        reset(mAuthSecretService);
        assertTrue(mService.verifyCredential(password, PRIMARY_USER_ID, 0 /* flags */).isMatched());
        verify(mAuthSecretService).setPrimaryUserCredential(any(byte[].class));
    }

    @Test
    public void testSecondaryUserDoesNotPassAuthSecret() throws RemoteException {
        LockscreenCredential password = newPassword("password");

        initSpAndSetCredential(SECONDARY_USER_ID, password);
        assertTrue(
                mService.verifyCredential(password, SECONDARY_USER_ID, 0 /* flags */).isMatched());
        verify(mAuthSecretService, never()).setPrimaryUserCredential(any(byte[].class));
    }

    @Test
    public void testUnlockUserKeyIfUnsecuredPassesPrimaryUserAuthSecret() throws RemoteException {
        initSpAndSetCredential(PRIMARY_USER_ID, newPassword(null));
        reset(mAuthSecretService);
        mService.unlockUserKeyIfUnsecured(PRIMARY_USER_ID);
        verify(mAuthSecretService).setPrimaryUserCredential(any(byte[].class));
    }

    @Test
    public void testUnlockUserKeyIfUnsecuredPassesPrimaryUserAuthSecretIfPasswordIsCleared()
            throws RemoteException {
        LockscreenCredential password = newPassword("password");
        initSpAndSetCredential(PRIMARY_USER_ID, password);
        mService.setLockCredential(nonePassword(), password, PRIMARY_USER_ID);

        reset(mAuthSecretService);
        mService.unlockUserKeyIfUnsecured(PRIMARY_USER_ID);
        verify(mAuthSecretService).setPrimaryUserCredential(any(byte[].class));
    }

    private void setupHeadlessTest() {
        mInjector.mIsHeadlessSystemUserMode = true;
        when(mInjector.getUserManagerInternal().isMainUserPermanentAdmin()).thenReturn(true);
        mPrimaryUserInfo.flags &= ~(FLAG_FULL | FLAG_PRIMARY);
        mSecondaryUserInfo.flags |= FLAG_MAIN;
        mService.initializeSyntheticPassword(PRIMARY_USER_ID);
        mService.initializeSyntheticPassword(SECONDARY_USER_ID);
        mService.initializeSyntheticPassword(TERTIARY_USER_ID);
        reset(mAuthSecretService);
    }

    @Test
    public void testHeadlessSystemUserDoesNotPassAuthSecret() throws RemoteException {
        setupHeadlessTest();
        mService.unlockUserKeyIfUnsecured(PRIMARY_USER_ID);
        verify(mAuthSecretService, never()).setPrimaryUserCredential(any(byte[].class));
    }

    @Test
    public void testHeadlessSecondaryUserPassesAuthSecret() throws RemoteException {
        setupHeadlessTest();
        mService.unlockUserKeyIfUnsecured(SECONDARY_USER_ID);
        verify(mAuthSecretService).setPrimaryUserCredential(any(byte[].class));
    }

    @Test
    public void testHeadlessTertiaryUserPassesSameAuthSecret() throws RemoteException {
        setupHeadlessTest();
        mService.unlockUserKeyIfUnsecured(SECONDARY_USER_ID);
        var captor = ArgumentCaptor.forClass(byte[].class);
        verify(mAuthSecretService).setPrimaryUserCredential(captor.capture());
        var value = captor.getValue();
        reset(mAuthSecretService);
        mService.unlockUserKeyIfUnsecured(TERTIARY_USER_ID);
        verify(mAuthSecretService).setPrimaryUserCredential(eq(value));
    }

    @Test
    public void testHeadlessTertiaryUserPassesSameAuthSecretAfterReset() throws RemoteException {
        setupHeadlessTest();
        mService.unlockUserKeyIfUnsecured(SECONDARY_USER_ID);
        var captor = ArgumentCaptor.forClass(byte[].class);
        verify(mAuthSecretService).setPrimaryUserCredential(captor.capture());
        var value = captor.getValue();
        mService.clearAuthSecret();
        reset(mAuthSecretService);
        mService.unlockUserKeyIfUnsecured(TERTIARY_USER_ID);
        verify(mAuthSecretService).setPrimaryUserCredential(eq(value));
    }

    @Test
    public void testTokenBasedResetPassword() throws RemoteException {
        LockscreenCredential password = newPassword("password");
        LockscreenCredential pattern = newPattern("123654");
        byte[] token = "some-high-entropy-secure-token".getBytes();
        initSpAndSetCredential(PRIMARY_USER_ID, password);
        // Disregard any reportPasswordChanged() invocations as part of credential setup.
        flushHandlerTasks();
        reset(mDevicePolicyManager);

        byte[] storageKey = mStorageManager.getUserUnlockToken(PRIMARY_USER_ID);

        assertFalse(mService.hasPendingEscrowToken(PRIMARY_USER_ID));
        long handle = mLocalService.addEscrowToken(token, PRIMARY_USER_ID, null);
        assertFalse(mLocalService.isEscrowTokenActive(handle, PRIMARY_USER_ID));
        assertTrue(mService.hasPendingEscrowToken(PRIMARY_USER_ID));

        assertTrue(mService.verifyCredential(password, PRIMARY_USER_ID, 0 /* flags */).isMatched());
        assertTrue(mLocalService.isEscrowTokenActive(handle, PRIMARY_USER_ID));
        assertFalse(mService.hasPendingEscrowToken(PRIMARY_USER_ID));

        mLocalService.setLockCredentialWithToken(pattern, handle, token, PRIMARY_USER_ID);

        // Verify DPM gets notified about new device lock
        flushHandlerTasks();
        final PasswordMetrics metric = PasswordMetrics.computeForCredential(pattern);
        assertEquals(metric, mService.getUserPasswordMetrics(PRIMARY_USER_ID));
        verify(mDevicePolicyManager).reportPasswordChanged(metric, PRIMARY_USER_ID);

        assertTrue(mService.verifyCredential(pattern, PRIMARY_USER_ID, 0 /* flags */).isMatched());
        assertArrayEquals(storageKey, mStorageManager.getUserUnlockToken(PRIMARY_USER_ID));
    }

    @Test
    public void testEscrowDataRetainedWhenManagedUserVerifiesCredential() throws RemoteException {
        when(mDevicePolicyManagerInternal.isUserOrganizationManaged(anyInt())).thenReturn(true);

        LockscreenCredential password = newPassword("password");
        initSpAndSetCredential(PRIMARY_USER_ID, password);

        mService.verifyCredential(password, PRIMARY_USER_ID, 0 /* flags */);

        assertTrue("Escrow data was destroyed", mSpManager.hasEscrowData(PRIMARY_USER_ID));
    }

    @Test
    public void testEscrowDataRetainedWhenIsEscrowTokenRequiredVerifiesCredential() throws
            RemoteException {

        when(mDevicePolicyManagerInternal.isUserOrganizationManaged(anyInt())).thenReturn(false);
        when(mSupervisionManagerInternal.isEscrowTokenRequired(anyInt())).thenReturn(true);

        LockscreenCredential password = newPassword("password");
        initSpAndSetCredential(PRIMARY_USER_ID, password);

        mService.verifyCredential(password, PRIMARY_USER_ID, 0 /* flags */);

        assertTrue("Escrow data was destroyed", mSpManager.hasEscrowData(PRIMARY_USER_ID));
    }

    @Test
    public void testEscrowDataRetainedWhenUnmanagedTestUserVerifiesCredential()
            throws RemoteException {
        when(mDevicePolicyManagerInternal.isUserOrganizationManaged(anyInt())).thenReturn(false);
        when(mSupervisionManagerInternal.isEscrowTokenRequired(anyInt())).thenReturn(false);

        UserInfo userInfo = mUserManagerInternal.getUserInfo(PRIMARY_USER_ID);
        userInfo.flags |= FLAG_FOR_TESTING;

        LockscreenCredential password = newPassword("password");
        initSpAndSetCredential(PRIMARY_USER_ID, password);

        mService.verifyCredential(password, PRIMARY_USER_ID, 0 /* flags */);

        assertTrue("Escrow data was destroyed", mSpManager.hasEscrowData(PRIMARY_USER_ID));
    }

    @Test
    public void testEscrowDataDeletedWhenUnmanagedUserVerifiesCredential() throws RemoteException {
        when(mDevicePolicyManagerInternal.isUserOrganizationManaged(anyInt())).thenReturn(false);
        when(mSupervisionManagerInternal.isEscrowTokenRequired(anyInt())).thenReturn(false);

        LockscreenCredential password = newPassword("password");
        initSpAndSetCredential(PRIMARY_USER_ID, password);

        mService.verifyCredential(password, PRIMARY_USER_ID, 0 /* flags */);

        assertFalse("Escrow data wasn't destroyed", mSpManager.hasAnyEscrowData(PRIMARY_USER_ID));
    }

    @Test
    public void testTokenBasedClearPassword() throws RemoteException {
        LockscreenCredential password = newPassword("password");
        LockscreenCredential pattern = newPattern("123654");
        byte[] token = "some-high-entropy-secure-token".getBytes();
        initSpAndSetCredential(PRIMARY_USER_ID, password);
        byte[] storageKey = mStorageManager.getUserUnlockToken(PRIMARY_USER_ID);

        long handle = mLocalService.addEscrowToken(token, PRIMARY_USER_ID, null);
        assertFalse(mLocalService.isEscrowTokenActive(handle, PRIMARY_USER_ID));

        assertTrue(mService.verifyCredential(password, PRIMARY_USER_ID, 0 /* flags */).isMatched());
        assertTrue(mLocalService.isEscrowTokenActive(handle, PRIMARY_USER_ID));

        mLocalService.setLockCredentialWithToken(nonePassword(), handle, token, PRIMARY_USER_ID);
        flushHandlerTasks(); // flush the unlockUser() call before changing password again
        mLocalService.setLockCredentialWithToken(pattern, handle, token,
                PRIMARY_USER_ID);

        assertTrue(mService.verifyCredential(pattern, PRIMARY_USER_ID, 0 /* flags */).isMatched());
        assertArrayEquals(storageKey, mStorageManager.getUserUnlockToken(PRIMARY_USER_ID));
    }

    @Test
    public void testTokenBasedResetPasswordAfterCredentialChanges() throws RemoteException {
        LockscreenCredential password = newPassword("password");
        LockscreenCredential pattern = newPattern("123654");
        LockscreenCredential newPassword = newPassword("password");
        byte[] token = "some-high-entropy-secure-token".getBytes();
        initSpAndSetCredential(PRIMARY_USER_ID, password);
        byte[] storageKey = mStorageManager.getUserUnlockToken(PRIMARY_USER_ID);

        long handle = mLocalService.addEscrowToken(token, PRIMARY_USER_ID, null);
        assertFalse(mLocalService.isEscrowTokenActive(handle, PRIMARY_USER_ID));

        assertTrue(mService.verifyCredential(password, PRIMARY_USER_ID, 0 /* flags */).isMatched());
        assertTrue(mLocalService.isEscrowTokenActive(handle, PRIMARY_USER_ID));

        mService.setLockCredential(pattern, password, PRIMARY_USER_ID);

        mLocalService.setLockCredentialWithToken(newPassword, handle, token, PRIMARY_USER_ID);

        assertTrue(
                mService.verifyCredential(newPassword, PRIMARY_USER_ID, 0 /* flags */).isMatched());
        assertArrayEquals(storageKey, mStorageManager.getUserUnlockToken(PRIMARY_USER_ID));
    }

    @Test
    public void testEscrowTokenActivatedImmediatelyIfNoUserPassword() throws RemoteException {
        final byte[] token = "some-high-entropy-secure-token".getBytes();
        mService.initializeSyntheticPassword(PRIMARY_USER_ID);
        long handle = mLocalService.addEscrowToken(token, PRIMARY_USER_ID, null);
        assertTrue(mLocalService.isEscrowTokenActive(handle, PRIMARY_USER_ID));
        assertEquals(0, mGateKeeperService.getSecureUserId(PRIMARY_USER_ID));
    }

    @Test
    public void testEscrowTokenActivatedLaterWithUserPassword() throws RemoteException {
        byte[] token = "some-high-entropy-secure-token".getBytes();
        LockscreenCredential password = newPassword("password");

        initSpAndSetCredential(PRIMARY_USER_ID, password);
        long handle = mLocalService.addEscrowToken(token, PRIMARY_USER_ID, null);
        // Token not activated immediately since user password exists
        assertFalse(mLocalService.isEscrowTokenActive(handle, PRIMARY_USER_ID));
        // Activate token
        assertTrue(mService.verifyCredential(password, PRIMARY_USER_ID, 0 /* flags */).isMatched());
        // Verify token is activated
        assertTrue(mLocalService.isEscrowTokenActive(handle, PRIMARY_USER_ID));
    }

    @Test
    public void testEscrowTokenCannotBeActivatedOnUnmanagedUser() {
        byte[] token = "some-high-entropy-secure-token".getBytes();
        when(mDevicePolicyManagerInternal.isUserOrganizationManaged(anyInt())).thenReturn(false);
        when(mDevicePolicyManagerInternal.isDeviceProvisioned()).thenReturn(true);
        when(mSupervisionManagerInternal.isEscrowTokenRequired(anyInt())).thenReturn(false);

        mService.initializeSyntheticPassword(PRIMARY_USER_ID);
        try {
            mLocalService.addEscrowToken(token, PRIMARY_USER_ID, null);
            fail("Escrow token should not be possible on unmanaged device");
        } catch (SecurityException expected) { }
    }

    @Test
    public void testActivateMultipleEscrowTokens() throws Exception {
        byte[] token0 = "some-high-entropy-secure-token-0".getBytes();
        byte[] token1 = "some-high-entropy-secure-token-1".getBytes();
        byte[] token2 = "some-high-entropy-secure-token-2".getBytes();

        LockscreenCredential password = newPassword("password");
        LockscreenCredential pattern = newPattern("123654");
        initSpAndSetCredential(PRIMARY_USER_ID, password);

        long handle0 = mLocalService.addEscrowToken(token0, PRIMARY_USER_ID, null);
        long handle1 = mLocalService.addEscrowToken(token1, PRIMARY_USER_ID, null);
        long handle2 = mLocalService.addEscrowToken(token2, PRIMARY_USER_ID, null);

        // Activate token
        assertTrue(mService.verifyCredential(password, PRIMARY_USER_ID, 0 /* flags */).isMatched());

        // Verify tokens work
        assertTrue(mLocalService.isEscrowTokenActive(handle0, PRIMARY_USER_ID));
        assertTrue(mLocalService.setLockCredentialWithToken(
                pattern, handle0, token0, PRIMARY_USER_ID));
        assertTrue(mLocalService.isEscrowTokenActive(handle1, PRIMARY_USER_ID));
        assertTrue(mLocalService.setLockCredentialWithToken(
                pattern, handle1, token1, PRIMARY_USER_ID));
        assertTrue(mLocalService.isEscrowTokenActive(handle2, PRIMARY_USER_ID));
        assertTrue(mLocalService.setLockCredentialWithToken(
                pattern, handle2, token2, PRIMARY_USER_ID));
    }

    @Test
    public void testSetLockCredentialWithTokenFailsWithoutLockScreen() throws Exception {
        LockscreenCredential password = newPassword("password");
        LockscreenCredential pattern = newPattern("123654");
        byte[] token = "some-high-entropy-secure-token".getBytes();

        mService.mHasSecureLockScreen = false;
        mService.initializeSyntheticPassword(PRIMARY_USER_ID);
        long handle = mLocalService.addEscrowToken(token, PRIMARY_USER_ID, null);
        assertTrue(mLocalService.isEscrowTokenActive(handle, PRIMARY_USER_ID));

        try {
            mLocalService.setLockCredentialWithToken(password, handle, token, PRIMARY_USER_ID);
            fail("An exception should have been thrown.");
        } catch (UnsupportedOperationException e) {
            // Success - the exception was expected.
        }
        assertEquals(CREDENTIAL_TYPE_NONE, mService.getCredentialType(PRIMARY_USER_ID));

        try {
            mLocalService.setLockCredentialWithToken(pattern, handle, token, PRIMARY_USER_ID);
            fail("An exception should have been thrown.");
        } catch (UnsupportedOperationException e) {
            // Success - the exception was expected.
        }
        assertEquals(CREDENTIAL_TYPE_NONE, mService.getCredentialType(PRIMARY_USER_ID));
    }

    @Test
    public void testUnlockUserWithTokenWithBadHandleReturnsFalse() {
        final long badTokenHandle = 123456789;
        final byte[] token = "some-high-entropy-secure-token".getBytes();
        mService.initializeSyntheticPassword(PRIMARY_USER_ID);
        assertFalse(mLocalService.unlockUserWithToken(badTokenHandle, token, PRIMARY_USER_ID));
    }

    @Test
    public void testGetHashFactorPrimaryUser() throws RemoteException {
        LockscreenCredential password = newPassword("password");
        initSpAndSetCredential(PRIMARY_USER_ID, password);
        byte[] hashFactor = mService.getHashFactor(password, PRIMARY_USER_ID);
        assertNotNull(hashFactor);

        mService.setLockCredential(nonePassword(), password, PRIMARY_USER_ID);
        byte[] newHashFactor = mService.getHashFactor(nonePassword(), PRIMARY_USER_ID);
        assertNotNull(newHashFactor);
        // Hash factor should never change after password change/removal
        assertArrayEquals(hashFactor, newHashFactor);
    }

    @Test
    public void testGetHashFactorManagedProfileUnifiedChallenge() throws RemoteException {
        mService.initializeSyntheticPassword(PRIMARY_USER_ID);
        mService.initializeSyntheticPassword(MANAGED_PROFILE_USER_ID);

        LockscreenCredential pattern = newPattern("1236");
        mService.setLockCredential(pattern, nonePassword(), PRIMARY_USER_ID);
        mService.setSeparateProfileChallengeEnabled(MANAGED_PROFILE_USER_ID, false, null);
        assertNotNull(mService.getHashFactor(null, MANAGED_PROFILE_USER_ID));
    }

    @Test
    public void testGetHashFactorManagedProfileSeparateChallenge() throws RemoteException {
        mService.initializeSyntheticPassword(PRIMARY_USER_ID);
        mService.initializeSyntheticPassword(MANAGED_PROFILE_USER_ID);

        LockscreenCredential primaryPassword = newPassword("primary");
        LockscreenCredential profilePassword = newPassword("profile");
        mService.setLockCredential(primaryPassword, nonePassword(), PRIMARY_USER_ID);
        mService.setLockCredential(profilePassword, nonePassword(), MANAGED_PROFILE_USER_ID);
        assertNotNull(
                mService.getHashFactor(profilePassword, MANAGED_PROFILE_USER_ID));
    }

    // Tests stretching of a nonempty LSKF.
    @Test
    public void testStretchLskf_enabled() {
        byte[] actual = mSpManager.stretchLskf(newPin("12345"), createTestPasswordData());
        String expected = "467986710DE8F0D4F4A3668DFF58C9B7E5DB96A79B7CCF415BBD4D7767F8CFFA";
        assertEquals(expected, HexEncoding.encodeToString(actual));
    }

    // Tests the case where stretching is disabled for an empty LSKF.
    @Test
    public void testStretchLskf_disabled() {
        byte[] actual = mSpManager.stretchLskf(nonePassword(), null);
        // "default-password", zero padded
        String expected = "64656661756C742D70617373776F726400000000000000000000000000000000";
        assertEquals(expected, HexEncoding.encodeToString(actual));
    }

    // Tests the legacy case where stretching is enabled for an empty LSKF.
    @Test
    public void testStretchLskf_emptyButEnabled() {
        byte[] actual = mSpManager.stretchLskf(nonePassword(), createTestPasswordData());
        String expected = "9E6DDCC1EC388BB1E1CD54097AF924CA80BCB90993196FA8F6122FF58EB333DE";
        assertEquals(expected, HexEncoding.encodeToString(actual));
    }

    // Tests the forbidden case where stretching is disabled for a nonempty LSKF.
    @Test
    public void testStretchLskf_nonEmptyButDisabled() {
        assertThrows(IllegalArgumentException.class,
                () -> mSpManager.stretchLskf(newPin("12345"), null));
    }

    private PasswordData createTestPasswordData() {
        PasswordData data = new PasswordData();
        // For the unit test, the scrypt parameters have to be constant; the salt can't be random.
        data.scryptLogN = 11;
        data.scryptLogR = 3;
        data.scryptLogP = 1;
        data.pinLength = 5;
        data.salt = "abcdefghijklmnop".getBytes();
        return data;
    }

    @Test
    public void testPasswordDataLatestVersion_serializeDeserialize() {
        PasswordData data = new PasswordData();
        data.scryptLogN = 11;
        data.scryptLogR = 22;
        data.scryptLogP = 33;
        data.credentialType = CREDENTIAL_TYPE_PASSWORD;
        data.salt = PAYLOAD;
        data.passwordHandle = PAYLOAD2;
        data.pinLength = 5;

        PasswordData deserialized = PasswordData.fromBytes(data.toBytes());
        assertEquals(11, deserialized.scryptLogN);
        assertEquals(22, deserialized.scryptLogR);
        assertEquals(33, deserialized.scryptLogP);
        assertEquals(5, deserialized.pinLength);
        assertEquals(CREDENTIAL_TYPE_PASSWORD, deserialized.credentialType);
        assertArrayEquals(PAYLOAD, deserialized.salt);
        assertArrayEquals(PAYLOAD2, deserialized.passwordHandle);
    }

    @Test
    public void testStorePinLengthOnDisk() {
        int userId = 1;
        LockscreenCredential lockscreenCredentialPin = LockscreenCredential.createPin("123456");
        MockSyntheticPasswordManager manager = createMockSyntheticPasswordManager();
        SyntheticPassword sp = manager.newSyntheticPassword(userId);
        long protectorId = createLskfBasedProtector(manager, lockscreenCredentialPin, sp, userId);
        PasswordMetrics passwordMetrics =
                PasswordMetrics.computeForCredential(lockscreenCredentialPin);
        boolean result = manager.refreshPinLengthOnDisk(passwordMetrics, protectorId, userId);

        assertEquals(manager.getPinLength(protectorId, userId), lockscreenCredentialPin.size());
        assertTrue(result);
    }

    @Test
    public void testDeserializePasswordData_forPinWithLengthAvailable() {
        byte[] serialized = new byte[] {
                0, 0, 0, 3, /* CREDENTIAL_TYPE_PIN */
                11, /* scryptLogN */
                22, /* scryptLogR */
                33, /* scryptLogP */
                0, 0, 0, 5, /* salt.length */
                1, 2, -1, -2, 55, /* salt */
                0, 0, 0, 6, /* passwordHandle.length */
                2, 3, -2, -3, 44, 1, /* passwordHandle */
                0, 0, 0, 6, /* pinLength */
        };
        assertFalse(PasswordData.isBadFormatFromAndroid14Beta(serialized));
        PasswordData deserialized = PasswordData.fromBytes(serialized);

        assertEquals(11, deserialized.scryptLogN);
        assertEquals(22, deserialized.scryptLogR);
        assertEquals(33, deserialized.scryptLogP);
        assertEquals(CREDENTIAL_TYPE_PIN, deserialized.credentialType);
        assertArrayEquals(PAYLOAD, deserialized.salt);
        assertArrayEquals(PAYLOAD2, deserialized.passwordHandle);
        assertEquals(6, deserialized.pinLength);
    }

    @Test
    public void testDeserializePasswordData_forPinWithLengthExplicitlyUnavailable() {
        byte[] serialized = new byte[] {
                0, 0, 0, 3, /* CREDENTIAL_TYPE_PIN */
                11, /* scryptLogN */
                22, /* scryptLogR */
                33, /* scryptLogP */
                0, 0, 0, 5, /* salt.length */
                1, 2, -1, -2, 55, /* salt */
                0, 0, 0, 6, /* passwordHandle.length */
                2, 3, -2, -3, 44, 1, /* passwordHandle */
                -1, -1, -1, -1, /* pinLength */
        };
        PasswordData deserialized = PasswordData.fromBytes(serialized);

        assertEquals(11, deserialized.scryptLogN);
        assertEquals(22, deserialized.scryptLogR);
        assertEquals(33, deserialized.scryptLogP);
        assertEquals(CREDENTIAL_TYPE_PIN, deserialized.credentialType);
        assertArrayEquals(PAYLOAD, deserialized.salt);
        assertArrayEquals(PAYLOAD2, deserialized.passwordHandle);
        assertEquals(PIN_LENGTH_UNAVAILABLE, deserialized.pinLength);
    }

    @Test
    public void testDeserializePasswordData_forPinWithVersionNumber() {
        // Test deserializing a PasswordData that has a version number in the first two bytes.
        // Files like this were created by some Android 14 beta versions.  This version number was a
        // mistake and should be ignored by the deserializer.
        byte[] serialized = new byte[] {
                0, 2, /* version 2 */
                0, 3, /* CREDENTIAL_TYPE_PIN */
                11, /* scryptLogN */
                22, /* scryptLogR */
                33, /* scryptLogP */
                0, 0, 0, 5, /* salt.length */
                1, 2, -1, -2, 55, /* salt */
                0, 0, 0, 6, /* passwordHandle.length */
                2, 3, -2, -3, 44, 1, /* passwordHandle */
                0, 0, 0, 6, /* pinLength */
        };
        assertTrue(PasswordData.isBadFormatFromAndroid14Beta(serialized));
        PasswordData deserialized = PasswordData.fromBytes(serialized);

        assertEquals(11, deserialized.scryptLogN);
        assertEquals(22, deserialized.scryptLogR);
        assertEquals(33, deserialized.scryptLogP);
        assertEquals(CREDENTIAL_TYPE_PIN, deserialized.credentialType);
        assertArrayEquals(PAYLOAD, deserialized.salt);
        assertArrayEquals(PAYLOAD2, deserialized.passwordHandle);
        assertEquals(6, deserialized.pinLength);
    }

    @Test
    public void testDeserializePasswordData_forNoneCred() {
        // Test that a PasswordData that uses CREDENTIAL_TYPE_NONE and lacks the PIN length field
        // can be deserialized.  Files like this were created by Android 13 and earlier.  Android 14
        // and later no longer create PasswordData for CREDENTIAL_TYPE_NONE.
        byte[] serialized = new byte[] {
                -1, -1, -1, -1, /* CREDENTIAL_TYPE_NONE */
                11, /* scryptLogN */
                22, /* scryptLogR */
                33, /* scryptLogP */
                0, 0, 0, 5, /* salt.length */
                1, 2, -1, -2, 55, /* salt */
                0, 0, 0, 6, /* passwordHandle.length */
                2, 3, -2, -3, 44, 1, /* passwordHandle */
        };
        PasswordData deserialized = PasswordData.fromBytes(serialized);

        assertEquals(11, deserialized.scryptLogN);
        assertEquals(22, deserialized.scryptLogR);
        assertEquals(33, deserialized.scryptLogP);
        assertEquals(CREDENTIAL_TYPE_NONE, deserialized.credentialType);
        assertArrayEquals(PAYLOAD, deserialized.salt);
        assertArrayEquals(PAYLOAD2, deserialized.passwordHandle);
        assertEquals(PIN_LENGTH_UNAVAILABLE, deserialized.pinLength);
    }

    @Test
    public void testDeserializePasswordData_forPasswordOrPin() {
        // Test that a PasswordData that uses CREDENTIAL_TYPE_PASSWORD_OR_PIN and lacks the PIN
        // length field can be deserialized.  Files like this were created by Android 10 and
        // earlier.  Android 11 eliminated CREDENTIAL_TYPE_PASSWORD_OR_PIN.
        byte[] serialized = new byte[] {
                0, 0, 0, 2, /* CREDENTIAL_TYPE_PASSWORD_OR_PIN */
                11, /* scryptLogN */
                22, /* scryptLogR */
                33, /* scryptLogP */
                0, 0, 0, 5, /* salt.length */
                1, 2, -1, -2, 55, /* salt */
                0, 0, 0, 6, /* passwordHandle.length */
                2, 3, -2, -3, 44, 1, /* passwordHandle */
        };
        PasswordData deserialized = PasswordData.fromBytes(serialized);

        assertEquals(11, deserialized.scryptLogN);
        assertEquals(22, deserialized.scryptLogR);
        assertEquals(33, deserialized.scryptLogP);
        assertEquals(CREDENTIAL_TYPE_PASSWORD_OR_PIN, deserialized.credentialType);
        assertArrayEquals(PAYLOAD, deserialized.salt);
        assertArrayEquals(PAYLOAD2, deserialized.passwordHandle);
        assertEquals(PIN_LENGTH_UNAVAILABLE, deserialized.pinLength);
    }

    @Test
    public void testGsiDisablesAuthSecret() throws RemoteException {
        mGsiService.setIsGsiRunning(true);

        LockscreenCredential password = newPassword("testGsiDisablesAuthSecret-password");

        initSpAndSetCredential(PRIMARY_USER_ID, password);
        assertTrue(mService.verifyCredential(password, PRIMARY_USER_ID, 0 /* flags */).isMatched());
        verify(mAuthSecretService, never()).setPrimaryUserCredential(any(byte[].class));
    }

    @Test
    public void testUnlockUserWithToken() throws Exception {
        LockscreenCredential password = newPassword("password");
        byte[] token = "some-high-entropy-secure-token".getBytes();
        initSpAndSetCredential(PRIMARY_USER_ID, password);
        // Disregard any reportPasswordChanged() invocations as part of credential setup.
        flushHandlerTasks();
        reset(mDevicePolicyManager);

        long handle = mLocalService.addEscrowToken(token, PRIMARY_USER_ID, null);
        assertTrue(mService.verifyCredential(password, PRIMARY_USER_ID, 0 /* flags */).isMatched());
        assertTrue(mLocalService.isEscrowTokenActive(handle, PRIMARY_USER_ID));

        mLocalService.lockUser(PRIMARY_USER_ID);
        assertNull(mLocalService.getUserPasswordMetrics(PRIMARY_USER_ID));

        assertTrue(mLocalService.unlockUserWithToken(handle, token, PRIMARY_USER_ID));
        assertEquals(PasswordMetrics.computeForCredential(password),
                mLocalService.getUserPasswordMetrics(PRIMARY_USER_ID));
    }

    @Test
    public void testPasswordChange_NoOrphanedFilesLeft() throws Exception {
        LockscreenCredential password = newPassword("password");
        initSpAndSetCredential(PRIMARY_USER_ID, password);
        assertTrue(mService.setLockCredential(password, password, PRIMARY_USER_ID));
        assertNoOrphanedFilesLeft(PRIMARY_USER_ID);
    }

    @Test
    public void testAddingEscrowToken_NoOrphanedFilesLeft() throws Exception {
        final byte[] token = "some-high-entropy-secure-token".getBytes();
        mService.initializeSyntheticPassword(PRIMARY_USER_ID);
        for (int i = 0; i < 16; i++) {
            long handle = mLocalService.addEscrowToken(token, PRIMARY_USER_ID, null);
            assertTrue(mLocalService.isEscrowTokenActive(handle, PRIMARY_USER_ID));
            mLocalService.removeEscrowToken(handle, PRIMARY_USER_ID);
        }
        assertNoOrphanedFilesLeft(PRIMARY_USER_ID);
    }

    private void assertNoOrphanedFilesLeft(int userId) {
        String lskfProtectorPrefix = String.format("%016x",
                mService.getCurrentLskfBasedProtectorId(userId));
        File directory = mStorage.getSyntheticPasswordDirectoryForUser(userId);
        for (File file : directory.listFiles()) {
            String[] parts = file.getName().split("\\.");
            if (!parts[0].equals(lskfProtectorPrefix) && !parts[0].equals("0000000000000000")) {
                fail("Orphaned state left: " + file.getName());
            }
        }
    }

    @Test
    public void testHexEncodingIsUppercase() {
        final byte[] raw = new byte[] { (byte)0xAB, (byte)0xCD, (byte)0xEF };
        final byte[] expected = new byte[] { 'A', 'B', 'C', 'D', 'E', 'F' };
        assertArrayEquals(expected, SyntheticPassword.bytesToHex(raw));
    }

    @Test
    public void testFailureCounter_initialStateIsAbsent() throws Exception {
        final int userId = PRIMARY_USER_ID;
        final LockscreenCredential pin = newPin("1234");
        initSpAndSetCredential(userId, pin);
        final long protectorId = mService.getCurrentLskfBasedProtectorId(userId);
        final LskfIdentifier lskfId = new LskfIdentifier(userId, protectorId);

        // Initially the counter file does not exist, and a missing counter file reads as 0.
        assertEquals(0, mSpManager.readFailureCounter(lskfId));
        assertNull(mStorage.readSyntheticPasswordState(userId, protectorId, FAILURE_COUNTER_NAME));
    }

    @Test
    public void testFailureCounter_canBeWrittenAndRead() throws Exception {
        final int userId = PRIMARY_USER_ID;
        final LockscreenCredential pin = newPin("1234");
        initSpAndSetCredential(userId, pin);
        final long protectorId = mService.getCurrentLskfBasedProtectorId(userId);
        final LskfIdentifier lskfId = new LskfIdentifier(userId, protectorId);

        for (int count = 0; count < 20; count++) {
            mSpManager.writeFailureCounter(lskfId, count);
            assertEquals(count, mSpManager.readFailureCounter(lskfId));
        }
    }

    @Test
    public void testDeletedFailureCounter_readsAsZero() throws Exception {
        final int userId = PRIMARY_USER_ID;
        final LockscreenCredential pin = newPin("1234");
        initSpAndSetCredential(userId, pin);
        final long protectorId = mService.getCurrentLskfBasedProtectorId(userId);
        final LskfIdentifier lskfId = new LskfIdentifier(userId, protectorId);

        mSpManager.writeFailureCounter(lskfId, 1);
        assertEquals(1, mSpManager.readFailureCounter(lskfId));
        assertNotNull(
                mStorage.readSyntheticPasswordState(userId, protectorId, FAILURE_COUNTER_NAME));

        mStorage.deleteSyntheticPasswordState(userId, protectorId, FAILURE_COUNTER_NAME);
        assertEquals(0, mSpManager.readFailureCounter(lskfId));
        assertNull(mStorage.readSyntheticPasswordState(userId, protectorId, FAILURE_COUNTER_NAME));
    }

    @Test
    public void testCorruptedFailureCounter_readsAsZero() throws Exception {
        final int userId = PRIMARY_USER_ID;
        final LockscreenCredential pin = newPin("1234");
        initSpAndSetCredential(userId, pin);
        final long protectorId = mService.getCurrentLskfBasedProtectorId(userId);
        final LskfIdentifier lskfId = new LskfIdentifier(userId, protectorId);

        // Test files both shorter and longer than the expected length.
        for (int len = 0; len <= 2 * FAILURE_COUNTER_FILE_SIZE; len++) {
            mSpManager.writeFailureCounter(lskfId, 1);
            assertEquals(1, mSpManager.readFailureCounter(lskfId));

            // Fill the file with all 1 bits, making it obviously corrupt. This assumes that the
            // checksum field doesn't just happen to be valid in this case, and indeed it isn't.
            final byte[] corruptedData = new byte[len];
            Arrays.fill(corruptedData, (byte) 0xff);
            mStorage.writeSyntheticPasswordState(
                    userId, protectorId, FAILURE_COUNTER_NAME, corruptedData);
            assertEquals(0, mSpManager.readFailureCounter(lskfId));
        }
    }

    @Test
    public void testFailureCounterDeletedOnLskfChanged() throws Exception {
        final int userId = PRIMARY_USER_ID;
        final LockscreenCredential pin = newPin("1234");
        initSpAndSetCredential(userId, pin);
        final long oldProtectorId = mService.getCurrentLskfBasedProtectorId(userId);
        final LskfIdentifier oldLskfId = new LskfIdentifier(userId, oldProtectorId);

        mSpManager.writeFailureCounter(oldLskfId, 1);
        assertEquals(1, mSpManager.readFailureCounter(oldLskfId));
        assertTrue(mService.setLockCredential(nonePassword(), pin, userId));

        final long newProtectorId = mService.getCurrentLskfBasedProtectorId(userId);
        assertNotEquals(oldProtectorId, newProtectorId);
        assertEquals(0, mSpManager.readFailureCounter(oldLskfId));
    }

    @Test
    public void testTieProtectorToParent() throws Exception {
        mService.initializeSyntheticPassword(PRIMARY_USER_ID);
        mService.initializeSyntheticPassword(MANAGED_PROFILE_USER_ID);

        LockscreenCredential password = newPassword("password");
        LockscreenCredential profilePassword = LockscreenCredential.createUnifiedProfilePassword(
                "profilePassword".getBytes(UTF_8));
        mService.setLockCredential(password, nonePassword(), PRIMARY_USER_ID);

        long profileProtectorId = mService.getCurrentLskfBasedProtectorId(MANAGED_PROFILE_USER_ID);

        mSpManager.tieProtectorToParent(mGateKeeperService, MANAGED_PROFILE_USER_ID,
                profileProtectorId, PRIMARY_USER_ID,
                profilePassword);

        assertTrue(mSpManager.hasProfilePassword(MANAGED_PROFILE_USER_ID, profileProtectorId));
        byte[] encryptedBytes = mSpManager.loadProfilePassword(MANAGED_PROFILE_USER_ID,
                profileProtectorId);
        byte[] decryptedBytes = decryptProfilePassword(
                mKeyStoreRule.getKeyStore(),
                MANAGED_PROFILE_USER_ID,
                profileProtectorId,
                encryptedBytes).getCredential();
        String decryptedPassword = UTF_8.decode(ByteBuffer.wrap(decryptedBytes)).toString();
        assertEquals("profilePassword", decryptedPassword);
    }

    @Test
    public void testTieProtectorToParent_gatekeeperFailure() throws Exception {
        mService.initializeSyntheticPassword(PRIMARY_USER_ID);
        mService.initializeSyntheticPassword(MANAGED_PROFILE_USER_ID);

        LockscreenCredential password = newPassword("password");
        LockscreenCredential profilePassword = newPassword("profilePassword");
        mService.setLockCredential(password, nonePassword(), PRIMARY_USER_ID);

        long profileProtectorId = mService.getCurrentLskfBasedProtectorId(MANAGED_PROFILE_USER_ID);
        mGateKeeperService.setFailOnNextGetSecureUserId();

        assertThrows(IllegalStateException.class, () -> {
            mSpManager.tieProtectorToParent(mGateKeeperService, MANAGED_PROFILE_USER_ID,
                    profileProtectorId, PRIMARY_USER_ID,
                    profilePassword);
        });
    }

    @Test
    public void testDestroyLskfBasedProtector() throws Exception {
        mService.initializeSyntheticPassword(PRIMARY_USER_ID);
        mService.initializeSyntheticPassword(MANAGED_PROFILE_USER_ID);

        LockscreenCredential password = newPassword("password");
        LockscreenCredential profilePassword = newPassword("profilePassword");
        mService.setLockCredential(password, nonePassword(), PRIMARY_USER_ID);

        long profileProtectorId = mService.getCurrentLskfBasedProtectorId(MANAGED_PROFILE_USER_ID);

        mSpManager.tieProtectorToParent(mGateKeeperService, MANAGED_PROFILE_USER_ID,
                profileProtectorId, PRIMARY_USER_ID,
                profilePassword);

        assertTrue(mSpManager.hasProfilePassword(MANAGED_PROFILE_USER_ID, profileProtectorId));

        mSpManager.destroyLskfBasedProtector(profileProtectorId, MANAGED_PROFILE_USER_ID);

        assertFalse(mSpManager.hasProfilePassword(MANAGED_PROFILE_USER_ID, profileProtectorId));
        assertNull(mSpManager.loadProfilePassword(MANAGED_PROFILE_USER_ID, profileProtectorId));
    }

    @Test
    public void testPrepareToVerifyCredential_succeedsWithNonNoneCredential() throws Exception {
        final int userId = PRIMARY_USER_ID;
        initSpAndSetCredential(userId, newPin("1234"));
        mService.prepareToVerifyCredential(userId);
    }

    @Test
    public void testPrepareToVerifyCredential_succeedsWithNoneCredential() {
        final int userId = PRIMARY_USER_ID;
        mService.initializeSyntheticPassword(userId);
        // Warm-up with a NONE credential is supported, though this is not the primary use case.
        mService.prepareToVerifyCredential(userId);
    }

    @Test
    public void testPrepareToVerifyCredential_succeedsWithInvalidUserId() {
        final int userId = UserHandle.USER_NULL;
        // This should log a warning, but it should not throw an exception.
        mService.prepareToVerifyCredential(userId);
    }

    /** Creates a SyntheticPassword with a fixed value for testing purposes. */
    private SyntheticPassword createFixedSyntheticPassword(byte version) {
        SyntheticPassword sp = new SyntheticPassword(version);
        sp.recreateDirectly(version >= 4 ? FIXED_SP_V4 : FIXED_SP_V3_AND_LOWER);
        return sp;
    }

    // Verifies that random generation of a synthetic password produces reasonable results. The
    // actual contents of the generated synthetic password aren't verified, as they are random.
    private void testCreateSyntheticPasswordRandomly(boolean v4Enabled) {
        SyntheticPassword sp1 = SyntheticPassword.create();
        assertEquals(v4Enabled ? (byte) 4 : (byte) 3, sp1.getVersion());
        assertNotNull(sp1.getSyntheticPassword());
        assertEquals(v4Enabled ? 64 : 128, sp1.getSyntheticPassword().length);
        assertNotNull(sp1.getEscrowSecret());
        assertEquals(32, sp1.getEscrowSecret().length);

        SyntheticPassword sp2 = SyntheticPassword.create();
        assertArrayNotEquals(sp1.getSyntheticPassword(), sp2.getSyntheticPassword());
        assertArrayNotEquals(sp1.getEscrowSecret(), sp2.getEscrowSecret());
    }

    @Test
    @DisableFlags(android.security.Flags.FLAG_SYNTHETIC_PASSWORD_V4)
    public void testCreateSyntheticPasswordRandomly_flagDisabled() {
        testCreateSyntheticPasswordRandomly(false);
    }

    @Test
    @EnableFlags(android.security.Flags.FLAG_SYNTHETIC_PASSWORD_V4)
    public void testCreateSyntheticPasswordRandomly_flagEnabled() {
        testCreateSyntheticPasswordRandomly(true);
    }

    // Verifies that deterministic generation of a synthetic password produces the expected results.
    // This includes verifying the actual contents of the generated synthetic password.
    private void testCreateSyntheticPasswordDeterministically(boolean v4Enabled) {
        IntFunction<byte[]> seedSource = mock(IntFunction.class);
        when(seedSource.apply(anyInt())).thenReturn(FIXED_P0.clone(), FIXED_P1.clone());
        SyntheticPassword sp = SyntheticPassword.create(seedSource);

        InOrder inOrder = inOrder(seedSource);
        assertEquals(FIXED_P0.length, FIXED_P1.length);
        inOrder.verify(seedSource, times(2)).apply(FIXED_P0.length);
        verifyNoMoreInteractions(seedSource);

        assertEquals(v4Enabled ? (byte) 4 : (byte) 3, sp.getVersion());
        assertArrayEquals(
                v4Enabled ? FIXED_SP_V4 : FIXED_SP_V3_AND_LOWER, sp.getSyntheticPassword());
    }

    @Test
    @DisableFlags(android.security.Flags.FLAG_SYNTHETIC_PASSWORD_V4)
    public void testCreateSyntheticPasswordDeterministically_flagDisabled() {
        testCreateSyntheticPasswordDeterministically(false);
    }

    @Test
    @EnableFlags(android.security.Flags.FLAG_SYNTHETIC_PASSWORD_V4)
    public void testCreateSyntheticPasswordDeterministically_flagEnabled() {
        testCreateSyntheticPasswordDeterministically(true);
    }

    // Verifies that the derivation of the escrow split 0 encryption key hasn't been accidentally
    // changed. The expected value was generated by: 'derive_keys.py e0-encryption'
    @Test
    public void testDeriveEscrowSplit0EncryptionKey() {
        // deriveEscrowSplit0EncryptionKey() is used only with synthetic password v4.
        final byte version = 4;
        SyntheticPassword sp = createFixedSyntheticPassword(version);
        byte[] expected =
                HexEncoding.decode(
                        "27468F20A59BCC85CED2D662A93E862C8C879D875ACB757EB4F009BFA1AD3003");
        assertArrayEquals(expected, sp.deriveEscrowSplit0EncryptionKey());
    }

    // Verifies that the derivation of the keystore password hasn't been accidentally changed.
    // The expected values were generated by: 'derive_keys.py keystore-password'
    @Test
    public void testDeriveKeyStorePassword() {
        SparseArray<byte[]> expected = new SparseArray<>();
        // Unlike the other derived keys, for this one the hex value is used in v2 and v3. In v4 it
        // was changed to use the bytes directly.
        expected.put(
                2,
                ("290CB2EDEEB1741A412D6BC580EE94AB94E9E4E3BA0EAFA37047423889E57AE4E5233C6CEEA148F2"
                                + "60CAE3D98D3359FAD384D632CA2BA0AC1A08B34D0853E1C5")
                        .getBytes());
        expected.put(
                3, "035F243695BF74D07E0E59B923625BDE61634FF24C95957D702E5227A10520D2".getBytes());
        expected.put(
                4,
                HexEncoding.decode(
                        "6FF11602EC49B9C30E11001FFDD1B0B89B71D041BC0CCFC545EE9F3BEF92B1F2"));

        for (byte version : TESTED_SP_VERSIONS) {
            SyntheticPassword sp = createFixedSyntheticPassword(version);
            assertArrayEquals(expected.get(version), sp.deriveKeyStorePassword());
        }
    }

    // Verifies that the derivation of the gatekeeper password hasn't been accidentally changed.
    // The expected values were generated by: 'derive_keys.py sp-gk-authentication'
    @Test
    public void testDeriveGkPassword() {
        SparseArray<byte[]> expected = new SparseArray<>();
        expected.put(
                2,
                HexEncoding.decode(
                        "EF618F9D03F74A4543F1EED6714E6C7DDA6FC6B16DBC549F30892B83F94B4BE9"
                            + "68996F0D87F07AE113F00F9C115D81249EE914DB168DE5DE11D30D4F00473327"));
        expected.put(
                3,
                HexEncoding.decode(
                        "C95365246147A571B79BD0D6310C5A140681DF4CEA746BDE64CF480E295E44D3"));
        expected.put(
                4,
                HexEncoding.decode(
                        "88F8E32C028D245546FCA3EE2CDD6B42E943880B2819686CEC94F189BA3CFF84"));

        for (byte version : TESTED_SP_VERSIONS) {
            SyntheticPassword sp = createFixedSyntheticPassword(version);
            assertArrayEquals(expected.get(version), sp.deriveGkPassword());
        }
    }

    // Verifies that the derivation of the FBE key hasn't been accidentally changed.
    // The expected values were generated by: 'derive_keys.py fbe-key'
    @Test
    public void testDeriveFileBasedEncryptionKey() {
        SparseArray<byte[]> expected = new SparseArray<>();
        expected.put(
                2,
                HexEncoding.decode(
                        "801128CAD10800C73E4351472323FF502BD1D6EBA5B2EFABB609263AF6278975"
                            + "FB35012476B41DDBE873F9D937A69BBA31E13FF2329417BF46509E6C45A1FCD3"));
        expected.put(
                3,
                HexEncoding.decode(
                        "C3F1D5361F13D2B223E320371D09AAFCE3845882E4CB296C035804B19A5B78ED"));
        expected.put(
                4,
                HexEncoding.decode(
                        "0D1DD5330719AD141B74232F620D66EF9249F17703F91BC644AD1DA9C12AC6D8"));

        for (byte version : TESTED_SP_VERSIONS) {
            SyntheticPassword sp = createFixedSyntheticPassword(version);
            assertArrayEquals(expected.get(version), sp.deriveFileBasedEncryptionKey());
        }
    }

    // Verifies that the derivation of the vendor auth secret hasn't been accidentally changed.
    // The expected values were generated by: 'derive_keys.py authsecret-hal'
    @Test
    public void testDeriveVendorAuthSecret() {
        SparseArray<byte[]> expected = new SparseArray<>();
        expected.put(
                2,
                HexEncoding.decode(
                        "623D929B178DE3BA72311F34176B444CAA89EB156BDE31C1B4C915E60309ABFE"
                            + "4751E199328943FC43CD29F6A4AF3BEE16EA60908907FEAB3C5ABF0A2AB5637A"));
        expected.put(
                3,
                HexEncoding.decode(
                        "E0DA5DC080F427AFB847602FF2F19207271869B8B3E55067A350BE4605D378F5"));
        expected.put(
                4,
                HexEncoding.decode(
                        "29A2932BE3FC72AF22C79209A8C059D61D7E1AD06849BB161F41E50BDD93B80D"));

        for (byte version : TESTED_SP_VERSIONS) {
            SyntheticPassword sp = createFixedSyntheticPassword(version);
            assertArrayEquals(expected.get(version), sp.deriveVendorAuthSecret());
        }
    }

    // Verifies that the derivation of the password hash factor hasn't been accidentally changed.
    // The expected values were generated by: 'derive_keys.py pw-hash'
    @Test
    public void testDerivePasswordHashFactor() {
        SparseArray<byte[]> expected = new SparseArray<>();
        expected.put(
                2,
                HexEncoding.decode(
                        "89C4EF8683C6793F90D385138DA9E74BC391A9BF03E628AA47F42A24CDE880B6"
                            + "CF483431BC17673F52552DCA4D58A48874FBFA26A08E79472BEC365285459A99"));
        expected.put(
                3,
                HexEncoding.decode(
                        "5B1C5694CFB934595B4D1E92CF56165F32EE43FA5AA224EA3A1F98D29F4799DF"));
        expected.put(
                4,
                HexEncoding.decode(
                        "BB825A6B0F9E5B6D5B573E8AD98091EA660213139DA3064BDE3978712C293E5A"));

        for (byte version : TESTED_SP_VERSIONS) {
            SyntheticPassword sp = createFixedSyntheticPassword(version);
            assertArrayEquals(expected.get(version), sp.derivePasswordHashFactor());
        }
    }

    // Verifies that the derivation of the password metrics key hasn't been accidentally changed.
    // The expected values were generated by: 'derive_keys.py password-metrics'
    @Test
    public void testDeriveMetricsKey() {
        SparseArray<byte[]> expected = new SparseArray<>();
        expected.put(
                2,
                HexEncoding.decode(
                        "A8BAEE1F93AFDB5F3EC87ECCC3992DCF0D5BE42E08B45086C603552B1D74349F"
                            + "CDE0618E28EBBFAA3F74E6E115A3E815BB6C3C5C80942487EC45BB95653E1D1E"));
        expected.put(
                3,
                HexEncoding.decode(
                        "CC7A9590A4FE8CB06763885ABE2C751D010D19C694E355647EAEAB57B97F9E68"));
        expected.put(
                4,
                HexEncoding.decode(
                        "F56DBAD40F04ADED68E1CFC35A452E5F254AB315DFB2783EEFF119CB0FECB694"));

        for (byte version : TESTED_SP_VERSIONS) {
            SyntheticPassword sp = createFixedSyntheticPassword(version);
            assertArrayEquals(expected.get(version), sp.deriveMetricsKey());
        }
    }

    // Verifies that the derivation of the vendor auth secret encryption key hasn't been
    // accidentally changed. The expected values were generated by:
    // 'derive_keys.py vendor-authsecret-encryption-key'
    @Test
    public void testDeriveVendorAuthSecretEncryptionKey() {
        SparseArray<byte[]> expected = new SparseArray<>();
        expected.put(
                2,
                HexEncoding.decode(
                        "0426D95AFE85377865A6EFF64B61464BB98667759405EF7D57506C7A37352143"
                            + "78A4B64118E61DD451F874BA23CD91DAB6E85F2F292471C868AB077B2328797D"));
        expected.put(
                3,
                HexEncoding.decode(
                        "B2288C336B54F88FBDD91ED6F5FB3511CA35B3F4A665FC529B18F69D5D426162"));
        expected.put(
                4,
                HexEncoding.decode(
                        "9F853615DF68FDECE4C44CC538182BD6A0C9B93779DDABC0E8574FC4181FC1CF"));

        for (byte version : TESTED_SP_VERSIONS) {
            SyntheticPassword sp = createFixedSyntheticPassword(version);
            assertArrayEquals(expected.get(version), sp.deriveVendorAuthSecretEncryptionKey());
        }
    }

    // Verifies that the value returned by getEscrowSecret() can be used with recreateFromEscrow()
    // to re-create the same synthetic password.
    @Test
    public void testRecreateFromEscrow() {
        SyntheticPassword sp = SyntheticPassword.create();
        byte[] escrowSplit0 = sp.getEscrowSecret();
        assertNotNull(escrowSplit0);

        SyntheticPassword recreatedSp = new SyntheticPassword(sp.getVersion());
        recreatedSp.setEscrowData(sp.getEncryptedEscrowSplit0(), sp.getEscrowSplit1());
        recreatedSp.recreateFromEscrow(escrowSplit0);

        assertArrayEquals(sp.getSyntheticPassword(), recreatedSp.getSyntheticPassword());
    }

    // Verifies that the decryption algorithm used by getEscrowSecret() hasn't been accidentally
    // changed. To do this, this uses createFixedSyntheticPassword() to regenerate a fixed synthetic
    // password, then sets a known-good E0 value (overwriting the generated one), then retrieves the
    // P0 value by calling getEscrowSecret() (which should decrypt the E0 value set by the test).
    // The known-good E0 values were dumped from testCreateSyntheticPasswordDeterministically().
    @Test
    public void testGetEscrowSecret() {
        byte[] e0ForV3AndLower =
                HexEncoding.decode(
                        "C7C44BB8B2CC6B475C7E7CE06535A6F043C131B0A4A3F722BC55071922034C9B"
                                + "F80BBA1EDAAE3282373ADAC76E4443D711E6CAAE6C13B7F9B2EC8245");
        SparseArray<byte[]> e0Values = new SparseArray<>();
        e0Values.put(2, e0ForV3AndLower);
        e0Values.put(3, e0ForV3AndLower);
        e0Values.put(
                4,
                HexEncoding.decode(
                        "1CF0FDD7075840456BBB96C640C425E8B97A4260E19F2920ACA0E758852B"
                                + "3D9BBA98227D442A2F35D93574BE7CA4EB475DC4367CA4B6BE2647B43DCD"));
        for (byte version : TESTED_SP_VERSIONS) {
            SyntheticPassword sp = createFixedSyntheticPassword(version);
            byte[] e0 = e0Values.get(version);
            sp.setEscrowData(e0, null);
            assertArrayEquals(FIXED_P0, sp.getEscrowSecret());
        }
    }

    // Verifies that for every synthetic password version, the spblob file is written with the
    // expected version. That is v1 is upgraded to v2, while v2 through v4 stay the same. This tests
    // the corresponding logic in createSyntheticPasswordBlob().
    @Test
    public void testSpBlobFileWrittenWithCorrectVersion() throws Exception {
        final int userId = PRIMARY_USER_ID;
        final Map<Byte, Byte> spVersionToSpBlobVersion =
                Map.of(
                        (byte) 1, (byte) 2, // v1 is upgraded to v2
                        (byte) 2, (byte) 2, // v2 stays the same
                        (byte) 3, (byte) 3, // v3 stays the same
                        (byte) 4, (byte) 4 // v4 stays the same
                        );
        spVersionToSpBlobVersion.forEach(
                (spVersion, spBlobVersion) -> {
                    // Directly re-create an SP with version spVersion.
                    SyntheticPassword sp = createFixedSyntheticPassword(spVersion);

                    // Create protector (this calls createSyntheticPasswordBlob)
                    long protectorId =
                            createLskfBasedProtector(
                                    mSpManager, LockscreenCredential.createNone(), sp, userId);

                    // Verify the blob has the correct version number stored in its first byte
                    byte[] data =
                            mStorage.readSyntheticPasswordState(userId, protectorId, "spblob");
                    assertNotNull(data);
                    assertEquals((byte) spBlobVersion, data[0]);
                });
    }

    private int getWeaverSlotId(int userId, long protectorId) {
        byte[] array = mStorage.readSyntheticPasswordState(userId, protectorId, WEAVER_SLOT_NAME);
        return ByteBuffer.wrap(array).getInt(1);
    }

    private static boolean isAllZeroes(byte[] array) {
        for (byte b : array) {
            if (b != 0) {
                return false;
            }
        }
        return true;
    }

    private void verifyCredentialNotChangedAndStateClean(
            int userId, long lskfProtectorId, LockscreenCredential cred) throws Exception {

        assertEquals(
                "The credential type should not have changed",
                cred.getType(),
                mService.getCredentialType(userId));

        if (cred.isNone()) {
            assertFalse(
                    "The user should (still) not have a Gatekeeper password handle file",
                    mSpManager.hasSidForUser(userId));
        } else {
            assertTrue(
                    "The user should (still) have a Gatekeeper password handle file",
                    mSpManager.hasSidForUser(userId));
        }

        assertEquals(
                "The current LSKF-based protector ID should not have changed",
                lskfProtectorId,
                mService.getCurrentLskfBasedProtectorId(userId));

        if (!cred.isNone()) {
            assertTrue(
                    "A non-None credential should (still) verify successfully",
                    mService.verifyCredential(cred, userId, /* flags= */ 0).isMatched());
        }
        AuthenticationResult result =
                mSpManager.unlockLskfBasedProtector(
                        mGateKeeperService, lskfProtectorId, cred, userId, null);
        assertNotNull(
                "The LSKF-based protector should (still) be unlockable", result.syntheticPassword);

        // The spblob directory should not contain any files other than the ones associated with the
        // current LSKF-based protector and the synthetic password itself.
        assertNoOrphanedFilesLeft(userId);

        // If a new protector had been created or partially created, then its Keystore key should
        // have been cleaned up (or never created at all).
        long lastWrittenProtectorId = mStorage.getLastWrittenProtectorId();
        if (lastWrittenProtectorId != lskfProtectorId) {
            assertFalse("Leaked Keystore key found", protectorKeyExists(lastWrittenProtectorId));
        }

        // If Weaver is enabled, then the current LSKF-based protector's Weaver slot should have a
        // nonzero key and value, and every other Weaver slot should have a zero key.
        if (mSpManager.isWeaverEnabled()) {
            int lskfSlotId = getWeaverSlotId(userId, lskfProtectorId);
            MockWeaverService.WeaverSlot[] slots = mSpManager.getWeaverSlots();
            assertTrue("There should be multiple Weaver slots", slots.length >= 2);
            assertTrue(
                    "Weaver slot ID for the LSKF-based protector should be in-bounds",
                    lskfSlotId >= 0 && lskfSlotId < slots.length);
            for (int i = 0; i < slots.length; i++) {
                if (i == lskfSlotId) {
                    assertFalse("In-use weaver key should not be zero", isAllZeroes(slots[i].key));
                    assertFalse(
                            "In-use weaver value should not be zero", isAllZeroes(slots[i].value));
                } else {
                    assertTrue("Other weaver keys should be zero", isAllZeroes(slots[i].key));
                    // Don't verify that the value is zero, since the slot erasing code writes a
                    // random value.
                }
            }
            assertEquals(
                    "Only the weaver slot for the LSKF-based protector should be marked as in-use",
                    Set.of(lskfSlotId),
                    mPasswordSlotManager.getUsedSlots());
        }
    }

    private record SpAndProtectorId(SyntheticPassword sp, long protectorId) {}

    private SpAndProtectorId initSpAndOptionallySetCred(int userId, LockscreenCredential cred)
            throws Exception {
        // Create a new synthetic password with the default "None" LSKF-based protector.
        SyntheticPassword sp = mService.initializeSyntheticPassword(userId);

        // If 'cred' isn't a None credential, set it. This replaces the LSKF-based protector.
        if (!cred.isNone()) {
            assertTrue(mService.setLockCredential(cred, nonePassword(), userId));
        }

        // Get the current LSKF-based protector ID.
        long protectorId = mService.getCurrentLskfBasedProtectorId(userId);

        // Before continuing to the actual test, verify that the initial state passes the state
        // validator. This way any later failure can be attributed to code run after here.
        verifyCredentialNotChangedAndStateClean(userId, protectorId, cred);

        // Return the SyntheticPassword and the current LSKF-based protector ID.
        return new SpAndProtectorId(sp, protectorId);
    }

    private void verifySetLockCredential_cleansUpAfterWriteFailure(
            LockscreenCredential oldCred, LockscreenCredential newCred, String spStateName)
            throws Exception {
        final int userId = PRIMARY_USER_ID;
        final SpAndProtectorId spAndProtectorId = initSpAndOptionallySetCred(userId, oldCred);
        final long protectorId = spAndProtectorId.protectorId();

        // Arrange for writes to the spStateName state to throw an IOException.
        IOException ioException = new IOException("injected exception");
        mStorage.injectWriteSpStateException(ioException, spStateName);

        // Try to change the credential to newCred. It should fail with an IllegalStateException
        // whose cause is the IOException injected above.
        try {
            mService.setLockCredential(newCred, oldCred, userId);
            fail("Expected setLockCredential to throw an exception");
        } catch (IllegalStateException e) {
            // The cause should be the identical (not merely equal) exception.
            assertTrue(e.getCause() == ioException);
        }

        // Verify that all state is still as expected. Any new persistent state such as spblob files
        // or Weaver slots that were created or written to during the setLockCredential() operation
        // should have been rolled back when the failure occurred.
        verifyCredentialNotChangedAndStateClean(userId, protectorId, oldCred);
    }

    @Test
    @EnableFlags(android.security.Flags.FLAG_CHECK_FOR_WRITE_ERRORS_TO_LOCKSETTINGS_FILES)
    public void testSetLockCredentialNoneToPin_cleansUpAfterSpHandleFileWriteFailure()
            throws Exception {
        verifySetLockCredential_cleansUpAfterWriteFailure(
                nonePassword(), newPin("1234"), SP_HANDLE_NAME);
    }

    @Test
    @EnableFlags(android.security.Flags.FLAG_CHECK_FOR_WRITE_ERRORS_TO_LOCKSETTINGS_FILES)
    public void testSetLockCredentialNoneToPin_cleansUpAfterSpBlobFileWriteFailure()
            throws Exception {
        verifySetLockCredential_cleansUpAfterWriteFailure(
                nonePassword(), newPin("1234"), SP_BLOB_NAME);
    }

    @Test
    @EnableFlags(android.security.Flags.FLAG_CHECK_FOR_WRITE_ERRORS_TO_LOCKSETTINGS_FILES)
    public void testSetLockCredentialPinToPassword_cleansUpAfterSpBlobFileWriteFailure()
            throws Exception {
        // This test fails with the Gatekeeper based code path due to the known issue where there's
        // only one Gatekeeper enrollment per user for the LSKF, not one per protector.
        assumeTrue(mSpManager.isWeaverEnabled());
        verifySetLockCredential_cleansUpAfterWriteFailure(
                newPin("1234"), newPassword("password"), SP_BLOB_NAME);
    }

    @Test
    @EnableFlags(android.security.Flags.FLAG_CHECK_FOR_WRITE_ERRORS_TO_LOCKSETTINGS_FILES)
    public void testSetLockCredentialPinToNone_cleansUpAfterSpBlobFileWriteFailure()
            throws Exception {
        verifySetLockCredential_cleansUpAfterWriteFailure(
                newPin("1234"), nonePassword(), SP_BLOB_NAME);
    }

    @Test
    @EnableFlags(android.security.Flags.FLAG_CHECK_FOR_WRITE_ERRORS_TO_LOCKSETTINGS_FILES)
    public void testSetLockCredentialNoneToPin_cleansUpAfterPwdFileWriteFailure() throws Exception {
        verifySetLockCredential_cleansUpAfterWriteFailure(
                nonePassword(), newPin("1234"), PASSWORD_DATA_NAME);
    }

    @Test
    @EnableFlags(android.security.Flags.FLAG_CHECK_FOR_WRITE_ERRORS_TO_LOCKSETTINGS_FILES)
    public void testSetLockCredentialNoneToPin_cleansUpAfterMetricsFileWriteFailure()
            throws Exception {
        verifySetLockCredential_cleansUpAfterWriteFailure(
                nonePassword(), newPin("1234"), PASSWORD_METRICS_NAME);
    }

    @Test
    @EnableFlags(android.security.Flags.FLAG_CHECK_FOR_WRITE_ERRORS_TO_LOCKSETTINGS_FILES)
    public void testSetLockCredentialNoneToPin_cleansUpAfterSecdiscardableFileWriteFailure()
            throws Exception {
        // The secdiscardable file is written only when Weaver is not enabled.
        assumeFalse(mSpManager.isWeaverEnabled());
        verifySetLockCredential_cleansUpAfterWriteFailure(
                nonePassword(), newPin("1234"), SECDISCARDABLE_NAME);
    }

    @Test
    @EnableFlags(android.security.Flags.FLAG_CHECK_FOR_WRITE_ERRORS_TO_LOCKSETTINGS_FILES)
    public void testSetLockCredentialNoneToPin_cleansUpAfterWeaverSlotFileWriteFailure()
            throws Exception {
        // The Weaver slot file is written only when Weaver is enabled.
        assumeTrue(mSpManager.isWeaverEnabled());
        verifySetLockCredential_cleansUpAfterWriteFailure(
                nonePassword(), newPin("1234"), WEAVER_SLOT_NAME);
    }

    private void verifyCreateTokenBasedProtector_cleansUpAfterWriteFailure(
            LockscreenCredential cred, String spStateName) throws Exception {
        final int userId = PRIMARY_USER_ID;
        final byte[] token = "some-token".getBytes();
        final SpAndProtectorId spAndProtectorId = initSpAndOptionallySetCred(userId, cred);
        final SyntheticPassword sp = spAndProtectorId.sp();
        final long lskfProtectorId = spAndProtectorId.protectorId();

        // Add a pending token.
        long tokenHandle =
                mSpManager.addPendingToken(
                        token, SyntheticPasswordManager.TOKEN_TYPE_STRONG, userId, null);

        // Arrange for writes to the spStateName state to throw an IOException.
        IOException ioException = new IOException("injected exception");
        mStorage.injectWriteSpStateException(ioException, spStateName);

        // Try to create a token-based protector. It should return false due to the failure.
        assertFalse(mSpManager.createTokenBasedProtector(tokenHandle, sp, userId));

        // Verify that the exception actually got thrown, to rule out 'false' being returned for
        // some other reason before the exception actually happened.
        assertFalse(
                "The injected exception should have been thrown",
                mStorage.isInjectedExceptionPending());

        // Since creating the protector failed, the token should still be pending.
        assertEquals(Set.of(tokenHandle), mSpManager.getPendingTokensForUser(userId));

        // Remove the pending token so that it won't be activated when the state validator verifies
        // the credential, which would interfere with the validation done.
        assertTrue(mSpManager.removePendingToken(tokenHandle, userId));

        // Verify that all state is still as expected. Any new persistent state such as spblob files
        // or Weaver slots that were created or written to during the createTokenBasedProtector()
        // operation should have been rolled back when the failure occurred.
        verifyCredentialNotChangedAndStateClean(userId, lskfProtectorId, cred);
    }

    @Test
    @EnableFlags(android.security.Flags.FLAG_CHECK_FOR_WRITE_ERRORS_TO_LOCKSETTINGS_FILES)
    public void testCreateTokenBasedProtector_cleansUpAfterSpBlobFileWriteFailure()
            throws Exception {
        verifyCreateTokenBasedProtector_cleansUpAfterWriteFailure(nonePassword(), SP_BLOB_NAME);
    }

    @Test
    @EnableFlags(android.security.Flags.FLAG_CHECK_FOR_WRITE_ERRORS_TO_LOCKSETTINGS_FILES)
    public void testCreateTokenBasedProtectorAfterSettingPin_cleansUpAfterSpBlobFileWriteFailure()
            throws Exception {
        verifyCreateTokenBasedProtector_cleansUpAfterWriteFailure(newPin("1234"), SP_BLOB_NAME);
    }

    @Test
    @EnableFlags(android.security.Flags.FLAG_CHECK_FOR_WRITE_ERRORS_TO_LOCKSETTINGS_FILES)
    public void testCreateTokenBasedProtector_cleansUpAfterSecdiscardableFileWriteFailure()
            throws Exception {
        verifyCreateTokenBasedProtector_cleansUpAfterWriteFailure(
                nonePassword(), SECDISCARDABLE_NAME);
    }

    @Test
    @EnableFlags(android.security.Flags.FLAG_CHECK_FOR_WRITE_ERRORS_TO_LOCKSETTINGS_FILES)
    public void testCreateTokenBasedProtector_cleansUpAfterWeaverSlotFileWriteFailure()
            throws Exception {
        // The Weaver slot file is written only when Weaver is enabled.
        assumeTrue(mSpManager.isWeaverEnabled());
        verifyCreateTokenBasedProtector_cleansUpAfterWriteFailure(nonePassword(), WEAVER_SLOT_NAME);
    }

    @Test
    public void testLoadPreviousLockscreenCredentialStatus_noPreviousProtectorData() {
        mInjector.setSystemTime(Instant.EPOCH);
        mInjector.setTimeSinceBoot(Duration.ZERO);
        final long protectorId = 12345L;
        final int userId = PRIMARY_USER_ID;
        assertNull(mSpManager.loadPreviousLockscreenCredentialStatus(protectorId, userId));
    }

    @Test
    public void testLoadPreviousLockscreenCredentialStatus_success() throws Exception {
        Instant nowCurrentTime = Instant.EPOCH.plus(10, ChronoUnit.HOURS);
        Duration nowElapsedRealtime = Duration.ofHours(5);
        mInjector.setSystemTime(nowCurrentTime);
        mInjector.setTimeSinceBoot(nowElapsedRealtime);
        final int userId = PRIMARY_USER_ID;
        SyntheticPassword sp = mSpManager.newSyntheticPassword(userId);
        long prevProtectorId = createLskfBasedProtector(mSpManager, newPin("1234"), sp, userId);
        long protectorId = createLskfBasedProtector(mSpManager, newPin("5678"), sp, userId);

        Instant startedAsPrev = Instant.EPOCH.plus(1, ChronoUnit.HOURS);
        Duration elapsedAsPrev = Duration.ofMinutes(30);
        PreviousLskfBasedProtectorData prevData =
                new PreviousLskfBasedProtectorData(
                        prevProtectorId,
                        CREDENTIAL_TYPE_PIN,
                        STATUS_EXPIRED_TIME,
                        startedAsPrev,
                        elapsedAsPrev);

        mSpManager.savePreviousLskfBasedProtectorData(prevData, protectorId, userId);

        PreviousLockscreenCredentialStatus status =
                mSpManager.loadPreviousLockscreenCredentialStatus(protectorId, userId);

        assertNotNull(status);
        assertEquals(userId, status.userId);
        assertEquals(CREDENTIAL_TYPE_PIN, status.type);
        assertEquals(STATUS_EXPIRED_TIME, status.status);

        Duration remaining =
                status.validityRemaining(() -> nowCurrentTime, () -> nowElapsedRealtime);
        assertEquals(Duration.ofHours(63), remaining);
    }

    @Test
    public void testLoadPreviousLockscreenCredentialStatus_nullProtectorId() throws Exception {
        mInjector.setSystemTime(Instant.EPOCH);
        mInjector.setTimeSinceBoot(Duration.ZERO);
        final int userId = PRIMARY_USER_ID;
        SyntheticPassword sp = mSpManager.newSyntheticPassword(userId);
        createLskfBasedProtector(mSpManager, LockscreenCredential.createNone(), sp, userId);
        long protectorId = createLskfBasedProtector(mSpManager, newPin("5678"), sp, userId);

        Instant startedAsPrev = Instant.EPOCH.plus(1, ChronoUnit.HOURS);
        Duration elapsedAsPrev = Duration.ofMinutes(30);
        PreviousLskfBasedProtectorData prevData =
                new PreviousLskfBasedProtectorData(
                        SyntheticPasswordManager.NULL_PROTECTOR_ID,
                        CREDENTIAL_TYPE_PIN,
                        STATUS_ACTIVE,
                        startedAsPrev,
                        elapsedAsPrev);

        mSpManager.savePreviousLskfBasedProtectorData(prevData, protectorId, userId);

        assertNull(mSpManager.loadPreviousLockscreenCredentialStatus(protectorId, userId));
    }

    @Test
    public void testLoadPreviousLockscreenCredentialStatus_typeNone() throws Exception {
        mInjector.setSystemTime(Instant.EPOCH);
        mInjector.setTimeSinceBoot(Duration.ZERO);
        final int userId = PRIMARY_USER_ID;
        SyntheticPassword sp = mSpManager.newSyntheticPassword(userId);
        long prevProtectorId =
                createLskfBasedProtector(mSpManager, LockscreenCredential.createNone(), sp, userId);
        long protectorId = createLskfBasedProtector(mSpManager, newPin("5678"), sp, userId);

        Instant startedAsPrev = Instant.EPOCH.plus(1, ChronoUnit.HOURS);
        Duration elapsedAsPrev = Duration.ofMinutes(30);
        PreviousLskfBasedProtectorData prevData =
                new PreviousLskfBasedProtectorData(
                        prevProtectorId,
                        CREDENTIAL_TYPE_NONE,
                        STATUS_ACTIVE,
                        startedAsPrev,
                        elapsedAsPrev);

        mSpManager.savePreviousLskfBasedProtectorData(prevData, protectorId, userId);

        assertNull(mSpManager.loadPreviousLockscreenCredentialStatus(protectorId, userId));
    }

    @Test
    public void testLoadPreviousLockscreenCredentialStatus_statusUnknown() throws Exception {
        mInjector.setSystemTime(Instant.EPOCH);
        mInjector.setTimeSinceBoot(Duration.ZERO);
        final int userId = PRIMARY_USER_ID;
        SyntheticPassword sp = mSpManager.newSyntheticPassword(userId);
        long prevProtectorId =
                createLskfBasedProtector(mSpManager, LockscreenCredential.createNone(), sp, userId);
        long protectorId = createLskfBasedProtector(mSpManager, newPin("5678"), sp, userId);

        Instant startedAsPrev = Instant.EPOCH.plus(1, ChronoUnit.HOURS);
        Duration elapsedAsPrev = Duration.ofMinutes(30);
        PreviousLskfBasedProtectorData prevData =
                new PreviousLskfBasedProtectorData(
                        prevProtectorId,
                        CREDENTIAL_TYPE_PIN,
                        STATUS_UNKNOWN,
                        startedAsPrev,
                        elapsedAsPrev);

        mSpManager.savePreviousLskfBasedProtectorData(prevData, protectorId, userId);

        assertNull(mSpManager.loadPreviousLockscreenCredentialStatus(protectorId, userId));
    }

    @Test
    public void testPreviousLskfBasedProtectorData_saveAndLoad() throws Exception {
        final int userId = PRIMARY_USER_ID;
        long protectorId = 12345L;
        long prevProtectorId = 67890L;
        Instant startedAsPrev = Instant.EPOCH.plus(1, ChronoUnit.HOURS);
        Duration elapsedAsPrev = Duration.ofMinutes(30);
        PreviousLskfBasedProtectorData data =
                new PreviousLskfBasedProtectorData(
                        prevProtectorId,
                        CREDENTIAL_TYPE_PIN,
                        STATUS_ACTIVE,
                        startedAsPrev,
                        elapsedAsPrev);

        mSpManager.savePreviousLskfBasedProtectorData(data, protectorId, userId);
        PreviousLskfBasedProtectorData loadedData =
                mSpManager.loadPreviousLskfBasedProtectorData(protectorId, userId);

        assertNotNull(loadedData);
        assertEquals(prevProtectorId, loadedData.protectorId());
        assertEquals(CREDENTIAL_TYPE_PIN, loadedData.credentialType());
        assertEquals(startedAsPrev, loadedData.startedAsPrev());
        assertEquals(elapsedAsPrev, loadedData.elapsedAsPrev());
    }

    @Test
    public void testPreviousLskfBasedProtectorData_loadNull() {
        final int userId = PRIMARY_USER_ID;
        long protectorId = 12345L;

        PreviousLskfBasedProtectorData loadedData =
                mSpManager.loadPreviousLskfBasedProtectorData(protectorId, userId);

        assertNull(loadedData);
    }

    @Test
    public void testPreviousLskfBasedProtectorData_loadInvalidLength() throws Exception {
        final int userId = PRIMARY_USER_ID;
        long protectorId = 12345L;

        mStorage.writeSyntheticPasswordState(userId, protectorId, "previous", new byte[8]);

        PreviousLskfBasedProtectorData loadedData =
                mSpManager.loadPreviousLskfBasedProtectorData(protectorId, userId);

        assertNull(loadedData);
    }

    private long setNewLskfBasedProtectorWithPrevCred(
            LockscreenCredential credential, SyntheticPassword sp, int userId) {
        long protectorId =
                mSpManager
                        .createLskfBasedProtector(
                                mGateKeeperService,
                                credential,
                                sp,
                                userId,
                                /* setupPrevCred= */ true,
                                /* preservePrevCred= */ true)
                        .newProtectorId();
        mService.setLong(CURRENT_LSKF_BASED_PROTECTOR_ID_KEY, protectorId, userId);
        return protectorId;
    }

    private long setNewLskfBasedProtectorWithPrevCredNoPreserve(
            LockscreenCredential credential, SyntheticPassword sp, int userId) {
        long protectorId =
                mSpManager
                        .createLskfBasedProtector(
                                mGateKeeperService,
                                credential,
                                sp,
                                userId,
                                /* setupPrevCred= */ true,
                                /* preservePrevCred= */ false)
                        .newProtectorId();
        mService.setLong(CURRENT_LSKF_BASED_PROTECTOR_ID_KEY, protectorId, userId);
        return protectorId;
    }

    private long setNewLskfBasedProtectorWithoutPrevCred(
            LockscreenCredential credential, SyntheticPassword sp, int userId) {
        long protectorId = createLskfBasedProtector(mSpManager, credential, sp, userId);
        mService.setLong(CURRENT_LSKF_BASED_PROTECTOR_ID_KEY, protectorId, userId);
        return protectorId;
    }

    @Test
    public void testCreateLskfBasedProtector_setsPreviousProtector() throws Exception {
        assumeTrue(mSpManager.isWeaverEnabled());
        final int userId = PRIMARY_USER_ID;
        SyntheticPassword sp = mSpManager.newSyntheticPassword(userId);

        long protectorId1 = setNewLskfBasedProtectorWithPrevCred(newPin("1234"), sp, userId);
        assertNoPreviousProtector(protectorId1, userId);
        long protectorId2 = setNewLskfBasedProtectorWithPrevCred(newPin("1234"), sp, userId);

        assertNoPreviousProtector(protectorId1, userId);
        assertPreviousProtector(protectorId2, userId, protectorId1);
    }

    @Test
    public void testCreateLskfBasedProtector_noPreviousProtectorForNoneCredential()
            throws Exception {
        assumeTrue(mSpManager.isWeaverEnabled());
        final int userId = PRIMARY_USER_ID;
        SyntheticPassword sp = mSpManager.newSyntheticPassword(userId);

        long protectorId1 = setNewLskfBasedProtectorWithPrevCred(newPin("1234"), sp, userId);
        assertNoPreviousProtector(protectorId1, userId);
        long protectorId2 = setNewLskfBasedProtectorWithPrevCred(nonePassword(), sp, userId);

        assertNoPreviousProtector(protectorId1, userId);
        assertNoPreviousProtector(protectorId2, userId);
    }

    @Test
    public void testCreateLskfBasedProtector_noPreviousProtectorForProfilePassword()
            throws Exception {
        assumeTrue(mSpManager.isWeaverEnabled());
        final int userId = PRIMARY_USER_ID;
        final int profileId = MANAGED_PROFILE_USER_ID;

        initSpAndSetCredential(userId, newPin("1234"));
        LockscreenCredential profilePwd1 = newUnifiedProfilePassword("profile-pwd");
        mService.setLockCredential(profilePwd1, nonePassword(), profileId);
        long profileProtectorId1 = mService.getCurrentLskfBasedProtectorId(profileId);

        assertNoPreviousProtector(profileProtectorId1, profileId);
    }

    private void assertPreviousProtector(long protectorId, int userId, long prevProtectorId) {
        PreviousLskfBasedProtectorData prevData =
                mSpManager.loadPreviousLskfBasedProtectorData(protectorId, userId);
        assertNotNull(prevData);
        assertEquals(prevProtectorId, prevData.protectorId());
        assertEquals(CREDENTIAL_TYPE_PIN, prevData.credentialType());
    }

    private void assertNoPreviousProtector(long protectorId, int userId) {
        PreviousLskfBasedProtectorData prevData =
                mSpManager.loadPreviousLskfBasedProtectorData(protectorId, userId);
        assertNull(prevData);
    }

    private void testCreateLskfBasedProtector_noPreviousProtector(int userId) {
        SyntheticPassword sp = mSpManager.newSyntheticPassword(userId);
        setNewLskfBasedProtectorWithPrevCred(newPin("1234"), sp, userId);
        long protectorId2 = setNewLskfBasedProtectorWithPrevCred(newPin("5678"), sp, userId);

        assertNoPreviousProtector(protectorId2, userId);
    }

    @Test
    public void testCreateLskfBasedProtector_noPreviousProtector_gatekeeper() throws Exception {
        assumeFalse(mSpManager.isWeaverEnabled());
        testCreateLskfBasedProtector_noPreviousProtector(PRIMARY_USER_ID);
    }

    @Test
    public void testCreateLskfBasedProtector_setsNewPreviousProtector() throws Exception {
        assumeTrue(mSpManager.isWeaverEnabled());
        final int userId = PRIMARY_USER_ID;
        SyntheticPassword sp = mSpManager.newSyntheticPassword(userId);
        long protectorId1 = setNewLskfBasedProtectorWithPrevCred(newPin("1234"), sp, userId);
        long protectorId2 = setNewLskfBasedProtectorWithPrevCred(newPin("5678"), sp, userId);

        assertPreviousProtector(protectorId2, userId, protectorId1);

        long protectorId3 = setNewLskfBasedProtectorWithPrevCred(newPin("9012"), sp, userId);

        assertPreviousProtector(protectorId3, userId, protectorId1);

        long protectorId4 =
                setNewLskfBasedProtectorWithPrevCredNoPreserve(newPin("3456"), sp, userId);

        assertPreviousProtector(protectorId4, userId, protectorId3);
    }

    @Test
    public void testCreateLskfBasedProtector_noPreviousProtector() throws Exception {
        assumeTrue(mSpManager.isWeaverEnabled());
        final int userId = PRIMARY_USER_ID;
        SyntheticPassword sp = mSpManager.newSyntheticPassword(userId);
        setNewLskfBasedProtectorWithoutPrevCred(newPin("1234"), sp, userId);

        long protectorId2 = setNewLskfBasedProtectorWithoutPrevCred(newPin("5678"), sp, userId);

        assertNoPreviousProtector(protectorId2, userId);

        long protectorId3 = setNewLskfBasedProtectorWithoutPrevCred(newPin("9012"), sp, userId);

        assertNoPreviousProtector(protectorId3, userId);
    }

    @Test
    public void testCreateLskfBasedProtector_replacesExpiredPreviousProtector() throws Exception {
        assumeTrue(mSpManager.isWeaverEnabled());
        final int userId = PRIMARY_USER_ID;
        SyntheticPassword sp = mSpManager.newSyntheticPassword(userId);
        setNewLskfBasedProtectorWithPrevCred(newPin("1234"), sp, userId);

        long protectorId2 = setNewLskfBasedProtectorWithPrevCred(newPin("5678"), sp, userId);

        PreviousLskfBasedProtectorData prevData =
                mSpManager.loadPreviousLskfBasedProtectorData(protectorId2, userId);
        mSpManager.savePreviousLskfBasedProtectorData(
                new PreviousLskfBasedProtectorData(
                        prevData.protectorId(),
                        prevData.credentialType(),
                        STATUS_EXPIRED_TIME,
                        prevData.startedAsPrev(),
                        prevData.elapsedAsPrev()),
                protectorId2,
                userId);

        long protectorId3 = setNewLskfBasedProtectorWithPrevCred(newPin("9012"), sp, userId);

        assertPreviousProtector(protectorId3, userId, protectorId2);
    }

    @Test
    @EnableFlags(android.security.Flags.FLAG_ENABLE_PREVIOUS_CREDENTIAL)
    public void testSetLockCredential_keepsOnlyPreviousProtector() throws Exception {
        assumeTrue(mSpManager.isWeaverEnabled());
        final int userId = PRIMARY_USER_ID;
        LockscreenCredential pin1 = newPin("1234");
        initSpAndSetCredential(userId, pin1);
        long protectorId1 = mService.getCurrentLskfBasedProtectorId(userId);

        LockscreenCredential pin2 = newPin("5678");
        assertTrue(mService.setLockCredential(pin2, pin1, userId));
        long protectorId2 = mService.getCurrentLskfBasedProtectorId(userId);

        assertNotEquals(protectorId1, protectorId2);
        assertTrue(mSpManager.protectorExists(protectorId1, userId));

        LockscreenCredential pin3 = newPin("9012");
        assertTrue(mService.setLockCredential(pin3, pin2, userId));
        long protectorId3 = mService.getCurrentLskfBasedProtectorId(userId);

        assertNotEquals(protectorId2, protectorId3);
        assertFalse(mSpManager.protectorExists(protectorId1, userId));
        assertTrue(mSpManager.protectorExists(protectorId2, userId));
    }

    @Test
    @EnableFlags(android.security.Flags.FLAG_ENABLE_PREVIOUS_CREDENTIAL)
    public void testSetLockCredentialNone_destroysOldAndPreviousProtector() throws Exception {
        assumeTrue(mSpManager.isWeaverEnabled());
        final int userId = PRIMARY_USER_ID;
        LockscreenCredential pin1 = newPin("1234");
        initSpAndSetCredential(userId, pin1);
        long protectorId1 = mService.getCurrentLskfBasedProtectorId(userId);

        LockscreenCredential pin2 = newPin("5678");
        assertTrue(mService.setLockCredential(pin2, pin1, userId));
        long protectorId2 = mService.getCurrentLskfBasedProtectorId(userId);

        assertNotEquals(protectorId1, protectorId2);
        assertTrue(mSpManager.protectorExists(protectorId1, userId));

        assertTrue(mService.setLockCredential(nonePassword(), pin2, userId));
        long protectorId3 = mService.getCurrentLskfBasedProtectorId(userId);

        assertNotEquals(protectorId2, protectorId3);
        assertFalse(mSpManager.protectorExists(protectorId1, userId));
        assertFalse(mSpManager.protectorExists(protectorId2, userId));
    }

    @Test
    @DisableFlags(android.security.Flags.FLAG_ENABLE_PREVIOUS_CREDENTIAL)
    public void testSetLockCredential_noPreviousProtector_flagOff() throws Exception {
        final int userId = PRIMARY_USER_ID;
        initSpAndSetCredential(userId, newPin("1234"));
        long protectorId1 = mService.getCurrentLskfBasedProtectorId(userId);

        assertTrue(mService.setLockCredential(newPin("5678"), newPin("1234"), userId));
        long protectorId2 = mService.getCurrentLskfBasedProtectorId(userId);

        assertNotEquals(protectorId1, protectorId2);
        assertFalse(mSpManager.protectorExists(protectorId1, userId));
    }

    @Test
    @EnableFlags(android.security.Flags.FLAG_ENABLE_PREVIOUS_CREDENTIAL)
    public void testSetLockCredentialWithToken_noPreviousProtector() throws Exception {
        assumeTrue(mSpManager.isWeaverEnabled());
        final int userId = PRIMARY_USER_ID;
        LockscreenCredential pin1 = newPin("1234");
        initSpAndSetCredential(userId, pin1);
        long protectorId1 = mService.getCurrentLskfBasedProtectorId(userId);
        byte[] token = "some-high-entropy-secure-token".getBytes();

        long handle = mLocalService.addEscrowToken(token, userId, null);
        assertFalse(mLocalService.isEscrowTokenActive(handle, userId));

        assertTrue(mService.verifyCredential(pin1, userId, /* flags= */ 0).isMatched());
        assertTrue(mLocalService.isEscrowTokenActive(handle, userId));

        LockscreenCredential pin2 = newPin("5678");
        assertTrue(mLocalService.setLockCredentialWithToken(pin2, handle, token, userId));
        assertTrue(mService.verifyCredential(pin2, userId, /* flags= */ 0).isMatched());
        long protectorId2 = mService.getCurrentLskfBasedProtectorId(userId);

        assertNotEquals(protectorId1, protectorId2);
        assertFalse(mSpManager.protectorExists(protectorId1, userId));
    }

    // b/62213311
    // TODO: add non-migration work profile case, and unify/un-unify transition.
    // TODO: test token after user resets password
    // TODO: test token based reset after unified work challenge
    // TODO: test clear password after unified work challenge
}
