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

package com.android.server.locksettings;

import static com.android.internal.widget.LockPatternUtils.CREDENTIAL_TYPE_NONE;
import static com.android.internal.widget.LockPatternUtils.CREDENTIAL_TYPE_PASSWORD_OR_PIN;
import static com.android.internal.widget.LockPatternUtils.CREDENTIAL_TYPE_PIN;
import static com.android.internal.widget.LockPatternUtils.CURRENT_LSKF_BASED_PROTECTOR_ID_KEY;
import static com.android.internal.widget.LockPatternUtils.PIN_LENGTH_UNAVAILABLE;
import static com.android.internal.widget.LockPatternUtils.USER_FRP;
import static com.android.internal.widget.LockPatternUtils.USER_REPAIR_MODE;
import static com.android.internal.widget.LockPatternUtils.isSpecialUserId;
import static com.android.internal.widget.LockPatternUtils.pinOrPasswordQualityToCredentialType;
import static com.android.internal.widget.PreviousLockscreenCredentialStatus.STATUS_ACTIVE;
import static com.android.server.locksettings.UnifiedProfilePasswordCrypto.encryptProfilePassword;
import static com.android.server.locksettings.UnifiedProfilePasswordCrypto.removeKeystoreProfileKey;

import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.UserIdInt;
import android.app.admin.PasswordMetrics;
import android.content.Context;
import android.content.pm.UserInfo;
import android.hardware.weaver.WeaverReadResponse;
import android.hardware.weaver.WeaverReadStatus;
import android.os.RemoteCallbackList;
import android.os.RemoteException;
import android.os.ServiceSpecificException;
import android.os.UserManager;
import android.provider.Settings;
import android.security.GateKeeper;
import android.security.Scrypt;
import android.service.gatekeeper.GateKeeperResponse;
import android.service.gatekeeper.IGateKeeperService;
import android.text.TextUtils;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.util.Slog;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.util.ArrayUtils;
import com.android.internal.util.FrameworkStatsLog;
import com.android.internal.util.Preconditions;
import com.android.internal.widget.ICheckCredentialProgressCallback;
import com.android.internal.widget.IWeakEscrowTokenRemovedListener;
import com.android.internal.widget.LockPatternUtils;
import com.android.internal.widget.LockPatternUtils.CredentialType;
import com.android.internal.widget.LockscreenCredential;
import com.android.internal.widget.PreviousLockscreenCredentialStatus;
import com.android.internal.widget.PreviousLockscreenCredentialStatus.Status;
import com.android.internal.widget.VerifyCredentialResponse;
import com.android.server.locksettings.LockSettingsStorage.PersistentData;
import com.android.server.security.weaver.WeaverConnection;
import com.android.server.utils.Slogf;

import java.io.IOException;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.nio.ByteBuffer;
import java.security.KeyStore;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * A class that manages a user's synthetic password (SP) ({@link #SyntheticPassword}), along with a
 * set of SP protectors that are independent ways that the SP is protected.
 *
 * <p>Invariants for SPs:
 *
 * <ul>
 *   <li>A user's SP never changes, but SP protectors can be added and removed. There is always a
 *       protector that protects the SP with the user's Lock Screen Knowledge Factor (LSKF), a.k.a.
 *       LockscreenCredential. The LSKF may be empty (none). There may be escrow token-based
 *       protectors as well, only for specific use cases such as enterprise-managed users.
 *   <li>The user's credential-encrypted storage is always protected by the SP.
 *   <li>The user's Keystore superencryption keys are always protected by the SP. These in turn
 *       protect the Keystore keys that require user authentication, an unlocked device, or both.
 *   <li>A secret derived from the synthetic password is enrolled in Gatekeeper for the user, but
 *       only while the user has a (nonempty) LSKF. This enrollment has an associated ID called the
 *       Secure user ID or SID. This use of Gatekeeper, which is separate from the use of GateKeeper
 *       that may be used in the LSKF-based protector, makes it so that unlocking the synthetic
 *       password generates a HardwareAuthToken (but only when the user has LSKF). That
 *       HardwareAuthToken can be provided to KeyMint to authorize the use of the user's
 *       authentication-bound Keystore keys.
 * </ul>
 *
 * <p>Files stored on disk for each user:
 *
 * <ul>
 *   <li>For the SP itself, stored under NULL_PROTECTOR_ID:
 *       <ul>
 *         <li>SP_HANDLE_NAME: GateKeeper password handle of a password derived from the SP. Only
 *             exists while the LSKF is nonempty.
 *         <li>SP_E0_NAME, SP_P1_NAME: Information needed to create and use escrow token-based
 *             protectors. Deleted when escrow token support is disabled for the user.
 *         <li>VENDOR_AUTH_SECRET_NAME: A copy of the secret passed using the IAuthSecret interface,
 *             encrypted using a secret derived from the SP using
 *             PERSONALIZATION_AUTHSECRET_ENCRYPTION_KEY.
 *       </ul>
 *   <li>For each protector, stored under the corresponding protector ID:
 *       <ul>
 *         <li>SP_BLOB_NAME: The encrypted SP secret (the SP itself or the P0 value). Always exists.
 *         <li>PASSWORD_DATA_NAME: Data used for LSKF verification, such as the scrypt salt and
 *             parameters. Only exists for LSKF-based protectors. Doesn't exist when the LSKF is
 *             empty, except in old protectors.
 *         <li>PROFILE_PASSWORD_NAME: The LSKF for a profile with a unified password, encrypted by a
 *             key bound to the parent sid. Only exists for LSKF-based protectors tied to the
 *             parent. Doesn't exist when the LSKF is empty. Not used before Android 17. Replaces
 *             <code>/data/system/users/${userId}/gatekeeper.profile.key</code> from Android 17
 *             onward, migrating as necessary on the first unlock of the parent user if <code>
 *             gatekeeper.profile.key</code> exists.
 *         <li>PASSWORD_METRICS_NAME: Metrics about the LSKF, encrypted by a key derived from the
 *             SP. Only exists for LSKF-based protectors. Doesn't exist when the LSKF is empty,
 *             except in old protectors.
 *         <li>SECDISCARDABLE_NAME: A large number of random bytes that all need to be known in
 *             order to decrypt SP_BLOB_NAME. When the protector is deleted, this file is
 *             overwritten and deleted as a "best-effort" attempt to support secure deletion when
 *             hardware support for secure deletion is unavailable. Doesn't exist for LSKF-based
 *             protectors that use Weaver.
 *         <li>WEAVER_SLOT_NAME: Contains the Weaver slot number used by this protector. Only exists
 *             if the protector uses Weaver.
 *         <li>FAILURE_COUNTER_NAME: Contains the failure counter for the software rate-limiter.
 *             Only exists for LSKF-based protectors. Does not affect the hardware rate-limiter
 *             which operates concurrently.
 *         <li>PREVIOUS_PROTECTOR_NAME: Contains data about the previous LSKF-based protector, if
 *             one exists or has expired. Stored as a serialized {@link
 *             PreviousLskfBasedProtectorData}. Remains even after the previous protector's
 *             expiration, to track the expiration reason and credential type.
 *       </ul>
 * </ul>
 */
class SyntheticPasswordManager {
    @VisibleForTesting static final String SP_BLOB_NAME = "spblob";
    private static final String SP_E0_NAME = "e0";
    private static final String SP_P1_NAME = "p1";
    @VisibleForTesting static final String SP_HANDLE_NAME = "handle";
    @VisibleForTesting static final String SECDISCARDABLE_NAME = "secdis";
    private static final int SECDISCARDABLE_LENGTH = 16 * 1024;
    @VisibleForTesting static final String PASSWORD_DATA_NAME = "pwd";
    private static final String PROFILE_PASSWORD_NAME = "profile_pwd";
    @VisibleForTesting static final String WEAVER_SLOT_NAME = "weaver";
    @VisibleForTesting static final String PASSWORD_METRICS_NAME = "metrics";
    private static final String VENDOR_AUTH_SECRET_NAME = "vendor_auth_secret";
    @VisibleForTesting static final String FAILURE_COUNTER_NAME = "failure_counter";
    @VisibleForTesting static final int FAILURE_COUNTER_FILE_SIZE = 2 * Integer.BYTES;
    private static final String PREVIOUS_PROTECTOR_NAME = "previous";

    // used for files associated with the SP itself, not with a particular protector
    public static final long NULL_PROTECTOR_ID = 0L;

    private static final byte[] DEFAULT_PASSWORD = "default-password".getBytes();

    private static final byte WEAVER_VERSION = 1;
    private static final int INVALID_WEAVER_SLOT = -1;

    private static final byte PROTECTOR_TYPE_LSKF_BASED = 0;
    private static final byte PROTECTOR_TYPE_STRONG_TOKEN_BASED = 1;
    private static final byte PROTECTOR_TYPE_WEAK_TOKEN_BASED = 2;

    private static final String PROTECTOR_KEY_ALIAS_PREFIX = "synthetic_password_";

    /*
     * These scrypt parameters are chosen to keep the scrypt time below 50ms or so, even in the
     * worst case (e.g., a watch form-factor device with the scrypt code running on an
     * energy-efficient CPU at a reduced frequency).
     *
     * The purpose of the scrypt step is just to slow down brute-force attacks on high-entropy
     * LSKFs. In practice, LSKFs are usually low-entropy, e.g. 4 or 6-digit PINs. With that little
     * entropy, the scrypt step provides no meaningful security benefit anyway, and the real
     * security comes from the "hardware" rate-limiting done by Gatekeeper or Weaver.
     *
     * Thus, while scrypt is still done to provide some value for rare high-entropy LSKFs, it's
     * tuned to always be quick enough so that users barely feel the cost.
     */
    private static final int PASSWORD_SCRYPT_LOG_N = 9;
    private static final int PASSWORD_SCRYPT_LOG_R = 3;
    private static final int PASSWORD_SCRYPT_LOG_P = 1;

    private static final int PASSWORD_SALT_LENGTH = 16;
    private static final int STRETCHED_LSKF_LENGTH = 32;
    private static final String TAG = "SyntheticPasswordManager";

    private static final byte[] PERSONALIZATION_SECDISCARDABLE = "secdiscardable-transform".getBytes();
    private static final byte[] PERSONALIZATION_USER_GK_AUTH = "user-gk-authentication".getBytes();
    private static final byte[] PERSONALIZATION_WEAVER_PASSWORD = "weaver-pwd".getBytes();
    private static final byte[] PERSONALIZATION_WEAVER_KEY = "weaver-key".getBytes();
    private static final byte[] PERSONALIZATION_WEAVER_TOKEN = "weaver-token".getBytes();

    static class AuthenticationResult {
        // Non-null if password/token passes verification, null otherwise
        @Nullable public SyntheticPassword syntheticPassword;
        // OK:    password / token passes verification, user has a lockscreen
        // null:  user does not have a lockscreen (but password / token passes verification)
        // ERROR: password / token fails verification
        // RETRY: password / token verification is throttled at the moment.
        @Nullable public VerifyCredentialResponse response;
        // For unlockLskfBasedProtector() this is set to true if the protector uses Weaver.
        public boolean usedWeaver;
    }

    static class PasswordData {
        byte scryptLogN;
        byte scryptLogR;
        byte scryptLogP;
        public int credentialType;
        byte[] salt;
        // When Weaver is unavailable, this is the Gatekeeper password handle that resulted from
        // enrolling the stretched LSKF.
        public byte[] passwordHandle;
        /**
         * Pin length field, only stored in version 2 of the password data and when auto confirm
         * flag is enabled, otherwise this field contains PIN_LENGTH_UNAVAILABLE
         */
        public int pinLength;

        public static PasswordData create(int credentialType, int pinLength) {
            PasswordData result = new PasswordData();
            result.scryptLogN = PASSWORD_SCRYPT_LOG_N;
            result.scryptLogR = PASSWORD_SCRYPT_LOG_R;
            result.scryptLogP = PASSWORD_SCRYPT_LOG_P;
            result.credentialType = credentialType;
            result.pinLength = pinLength;
            result.salt = SecureRandomUtils.randomBytes(PASSWORD_SALT_LENGTH);
            return result;
        }

        /**
         * Returns true if the given serialized PasswordData begins with the value 2 as a short.
         * This detects the "bad" (non-forwards-compatible) PasswordData format that was temporarily
         * used during development of Android 14.  For more details, see fromBytes() below.
         */
        public static boolean isBadFormatFromAndroid14Beta(byte[] data) {
            return data != null && data.length >= 2 && data[0] == 0 && data[1] == 2;
        }

        public static PasswordData fromBytes(byte[] data) {
            PasswordData result = new PasswordData();
            ByteBuffer buffer = ByteBuffer.allocate(data.length);
            buffer.put(data, 0, data.length);
            buffer.flip();

            /*
             * The serialized PasswordData is supposed to begin with credentialType as an int.
             * However, all credentialType values fit in a short and the byte order is big endian,
             * so the first two bytes don't convey any non-redundant information.  For this reason,
             * temporarily during development of Android 14, the first two bytes were "stolen" from
             * credentialType to use for a data format version number.
             *
             * However, this change was reverted as it was a non-forwards-compatible change.  (See
             * toBytes() for why this data format needs to be forwards-compatible.)  Therefore,
             * recover from this misstep by ignoring the first two bytes.
             */
            result.credentialType = (short) buffer.getInt();
            result.scryptLogN = buffer.get();
            result.scryptLogR = buffer.get();
            result.scryptLogP = buffer.get();
            int saltLen = buffer.getInt();
            result.salt = new byte[saltLen];
            buffer.get(result.salt);
            int handleLen = buffer.getInt();
            if (handleLen > 0) {
                result.passwordHandle = new byte[handleLen];
                buffer.get(result.passwordHandle);
            } else {
                result.passwordHandle = null;
            }
            if (buffer.remaining() >= Integer.BYTES) {
                result.pinLength = buffer.getInt();
            } else {
                result.pinLength = PIN_LENGTH_UNAVAILABLE;
            }
            return result;
        }

        /**
         * Serializes this PasswordData into a byte array.
         * <p>
         * Careful: all changes to the format of the serialized PasswordData must be forwards
         * compatible.  I.e., older versions of Android must still accept the latest PasswordData.
         * This is because a serialized PasswordData is stored in the Factory Reset Protection (FRP)
         * persistent data block.  It's possible that a device has FRP set up on a newer version of
         * Android, is factory reset, and then is set up with an older version of Android.
         */
        public byte[] toBytes() {

            ByteBuffer buffer = ByteBuffer.allocate(Integer.BYTES + 3 * Byte.BYTES
                    + Integer.BYTES + salt.length + Integer.BYTES +
                    (passwordHandle != null ? passwordHandle.length : 0) + Integer.BYTES);
            // credentialType must fit in a short.  For an explanation, see fromBytes().
            if (credentialType < Short.MIN_VALUE || credentialType > Short.MAX_VALUE) {
                throw new IllegalArgumentException("Unknown credential type: " + credentialType);
            }
            buffer.putInt(credentialType);
            buffer.put(scryptLogN);
            buffer.put(scryptLogR);
            buffer.put(scryptLogP);
            buffer.putInt(salt.length);
            buffer.put(salt);
            if (passwordHandle != null && passwordHandle.length > 0) {
                buffer.putInt(passwordHandle.length);
                buffer.put(passwordHandle);
            } else {
                buffer.putInt(0);
            }
            buffer.putInt(pinLength);
            return buffer.array();
        }
    }

    private static class SyntheticPasswordBlob {
        byte mVersion;
        byte mProtectorType;
        byte[] mContent;

        public static SyntheticPasswordBlob create(byte version, byte protectorType,
                byte[] content) {
            SyntheticPasswordBlob result = new SyntheticPasswordBlob();
            result.mVersion = version;
            result.mProtectorType = protectorType;
            result.mContent = content;
            return result;
        }

        @Nullable
        public static SyntheticPasswordBlob fromBytes(byte[] data) {
            if (data == null || data.length < 2) {
                return null;
            }
            SyntheticPasswordBlob result = new SyntheticPasswordBlob();
            result.mVersion = data[0];
            result.mProtectorType = data[1];
            result.mContent = Arrays.copyOfRange(data, 2, data.length);
            return result;
        }

        public byte[] toByte() {
            byte[] blob = new byte[mContent.length + 1 + 1];
            blob[0] = mVersion;
            blob[1] = mProtectorType;
            System.arraycopy(mContent, 0, blob, 2, mContent.length);
            return blob;
        }
    }

    @Retention(RetentionPolicy.SOURCE)
    @IntDef({TOKEN_TYPE_STRONG, TOKEN_TYPE_WEAK})
    @interface TokenType {}
    static final int TOKEN_TYPE_STRONG = 0;
    static final int TOKEN_TYPE_WEAK = 1;

    private static class TokenData {
        byte[] secdiscardableOnDisk;
        byte[] weaverSecret;
        byte[] aggregatedSecret;
        @TokenType int mType;
        EscrowTokenStateChangeCallback mCallback;
    }

    private final Context mContext;
    private LockSettingsStorage mStorage;
    private final WeaverConnection mWeaver;

    // Lock that synchronizes initializing the Weaver connection. Locking order is
    // this -> SoftwareRateLimiter -> mWeaverInitializationLock.
    // This separate lock is needed instead of just using 'this' because
    // getHardwareRateLimiterTimeout() can be called with only the SoftwareRateLimiter lock held.
    private final Object mWeaverInitializationLock = new Object();
    @GuardedBy("mWeaverInitializationLock")
    private boolean mWeaverSlotsRefreshed;

    private final KeyStore mKeyStore;

    private final UserManager mUserManager;

    private final RemoteCallbackList<IWeakEscrowTokenRemovedListener> mListeners =
            new RemoteCallbackList<>();

    private final Duration mPreviousCredentialValidityPeriod;
    private final Supplier<Instant> mSystemTime;
    private final Supplier<Duration> mTimeSinceBoot;

    SyntheticPasswordManager(
            Context context,
            LockSettingsStorage storage,
            UserManager userManager,
            WeaverConnection weaver,
            KeyStore keyStore,
            Duration previousCredentialValidityPeriod,
            Supplier<Instant> systemTime,
            Supplier<Duration> timeSinceBoot) {
        mContext = context;
        mStorage = storage;
        mUserManager = userManager;
        mWeaver = weaver;
        mKeyStore = keyStore;
        mPreviousCredentialValidityPeriod = previousCredentialValidityPeriod;
        mSystemTime = systemTime;
        mTimeSinceBoot = timeSinceBoot;
    }

    private boolean isDeviceProvisioned() {
        return Settings.Global.getInt(mContext.getContentResolver(),
                Settings.Global.DEVICE_PROVISIONED, 0) != 0;
    }

    private boolean isWeaverDisabledOnUnsecuredUsers() {
        return mContext.getResources().getBoolean(
                com.android.internal.R.bool.config_disableWeaverOnUnsecuredUsers);
    }

    /**
     * Returns an initialized Weaver connection object, or null if Weaver is unavailable. Note that
     * not all devices support Weaver.
     */
    private @Nullable WeaverConnection getWeaverService() {
        synchronized (mWeaverInitializationLock) {
            if (!mWeaver.initialize()) {
                return null;
            }
            if (!mWeaverSlotsRefreshed) {
                mWeaver.refreshActiveSlots(getUsedWeaverSlots());
                mWeaverSlotsRefreshed = true;
            }
            return mWeaver;
        }
    }

    /**
     * Enroll the given key value pair into the specified weaver slot. if the given key is null,
     * a default all-zero key is used. If the value is not specified, a fresh random secret is
     * generated as the value.
     *
     * @return the value stored in the weaver slot, or null if the operation fails
     */
    private byte[] weaverEnroll(
            WeaverConnection weaver, int slot, byte[] key, @Nullable byte[] value) {
        if (slot == INVALID_WEAVER_SLOT || slot >= weaver.getNumSlots()) {
            throw new IllegalArgumentException("Invalid slot for weaver");
        }
        if (key == null) {
            key = new byte[weaver.getKeySize()];
        } else if (key.length != weaver.getKeySize()) {
            throw new IllegalArgumentException("Invalid key size for weaver");
        }
        if (value == null) {
            value = SecureRandomUtils.randomBytes(weaver.getValueSize());
        }
        try {
            weaver.write(slot, key, value);
        } catch (RemoteException e) {
            Slog.e(TAG, "weaver write binder call failed, slot: " + slot, e);
            return null;
        } catch (ServiceSpecificException e) {
            Slog.e(TAG, "weaver write failed, slot: " + slot, e);
            return null;
        }
        return value;
    }

    /**
     * Translate a {@link WeaverReadResponse} to a {@link VerifyCredentialResponse}.
     *
     * <p>This isn't a static method in {@link VerifyCredentialResponse} because {@link
     * WeaverReadResponse} isn't visible from {@link VerifyCredentialResponse}.
     */
    private static VerifyCredentialResponse verifyCredentialResponseFromWeaverResponse(
            WeaverReadResponse weaverResponse) {
        return switch (weaverResponse.status) {
            case WeaverReadStatus.OK -> VerifyCredentialResponse.OK;
            case WeaverReadStatus.THROTTLE ->
                    // Either the credential could not be verified because a timeout is still
                    // active, or the credential was incorrect and there is a timeout before the
                    // next attempt will be allowed. INCORRECT_KEY is preferred in the latter case
                    // to avoid the ambiguity, but we still have to support implementations that use
                    // THROTTLE for both cases.
                    VerifyCredentialResponse.fromTimeout(Duration.ofMillis(weaverResponse.timeout));
            case WeaverReadStatus.INCORRECT_KEY ->
                    // The credential was incorrect. There may be a timeout until the next attempt
                    // is allowed; that occurs when the Weaver implementation returns INCORRECT_KEY
                    // in this case instead of THROTTLE.
                    VerifyCredentialResponse.credIncorrect(
                            Duration.ofMillis(weaverResponse.timeout));
            default -> VerifyCredentialResponse.OTHER_ERROR;
        };
    }

    /**
     * Tries to read from the given Weaver slot using the given key. Returns the resulting {@link
     * WeaverReadResponse}.
     */
    private WeaverReadResponse weaverVerify(WeaverConnection weaver, int slot, byte[] key) {
        if (slot == INVALID_WEAVER_SLOT || slot >= weaver.getNumSlots()) {
            throw new IllegalArgumentException("Invalid slot for weaver");
        }
        if (key == null) {
            key = new byte[weaver.getKeySize()];
        } else if (key.length != weaver.getKeySize()) {
            throw new IllegalArgumentException("Invalid key size for weaver");
        }
        WeaverReadResponse response;
        try {
            response = weaver.read(slot, key);
        } catch (RemoteException e) {
            Slog.e(TAG, "weaver read failed, slot: " + slot, e);
            response = new WeaverReadResponse();
            response.status = WeaverReadStatus.FAILED;
            return response;
        }

        switch (response.status) {
            case WeaverReadStatus.OK:
                break;
            case WeaverReadStatus.THROTTLE:
                Slog.e(TAG, "weaver read failed (THROTTLE), slot: " + slot);
                break;
            case WeaverReadStatus.INCORRECT_KEY:
                if (response.timeout == 0) {
                    Slog.e(TAG, "weaver read failed (INCORRECT_KEY), slot: " + slot);
                } else {
                    Slog.e(TAG, "weaver read failed (INCORRECT_KEY/THROTTLE), slot: " + slot);
                }
                break;
            case WeaverReadStatus.FAILED:
                Slog.e(TAG, "weaver read failed (FAILED), slot: " + slot);
                break;
            default:
                Slog.e(TAG, "weaver read unknown status " + response.status + ", slot: " + slot);
                break;
        }
        return response;
    }

    public void removeUser(IGateKeeperService gatekeeper, int userId) {
        for (long protectorId :
                mStorage.listSyntheticPasswordProtectorsForUser(SP_BLOB_NAME, userId)) {
            destroyLskfBasedProtector(protectorId, userId);
        }
        // Remove potential persistent state (in RPMB), to prevent them from accumulating and
        // causing problems.
        try {
            gatekeeper.clearSecureUserId(fakeUserId(userId));
        } catch (RemoteException ignore) {
            Slog.w(TAG, "Failed to clear SID from gatekeeper");
        }
    }

    int getPinLength(long protectorId, int userId) {
        byte[] passwordData = loadState(PASSWORD_DATA_NAME, protectorId, userId);
        if (passwordData == null) {
            return LockPatternUtils.PIN_LENGTH_UNAVAILABLE;
        }
        return PasswordData.fromBytes(passwordData).pinLength;
    }

    int getCredentialType(long protectorId, int userId) {
        byte[] passwordData = loadState(PASSWORD_DATA_NAME, protectorId, userId);
        if (passwordData == null) {
            return LockPatternUtils.CREDENTIAL_TYPE_NONE;
        }
        return PasswordData.fromBytes(passwordData).credentialType;
    }

    int getSpecialUserCredentialType(int userId) {
        final PersistentData data = getSpecialUserPersistentData(userId);
        if (data.type != PersistentData.TYPE_SP_GATEKEEPER
                && data.type != PersistentData.TYPE_SP_WEAVER) {
            return CREDENTIAL_TYPE_NONE;
        }
        if (data.payload == null) {
            return LockPatternUtils.CREDENTIAL_TYPE_NONE;
        }
        final int credentialType = PasswordData.fromBytes(data.payload).credentialType;
        if (credentialType != CREDENTIAL_TYPE_PASSWORD_OR_PIN) {
            return credentialType;
        }
        return pinOrPasswordQualityToCredentialType(data.qualityForUi);
    }

    private PersistentData getSpecialUserPersistentData(int userId) {
        if (userId == USER_FRP) {
            return mStorage.readPersistentDataBlock();
        }
        if (userId == USER_REPAIR_MODE) {
            return mStorage.readRepairModePersistentData();
        }
        throw new IllegalArgumentException("Unknown special user id " + userId);
    }

    /**
     * Creates a new synthetic password (SP) for the given user.
     *
     * <p>Any existing SID for the user is cleared.
     *
     * <p>Also saves the escrow information necessary to re-generate the synthetic password under an
     * escrow scheme. This information can be removed with {@link #destroyEscrowData} if password
     * escrow should be disabled completely on the given user.
     *
     * <p>{@link #syncState} is not called yet; the caller should create a protector afterwards,
     * which handles this. This makes it so that all the user's initial SP state files, including
     * the initial LSKF-based protector, are efficiently created with only a single {@link
     * #syncState}.
     */
    SyntheticPassword newSyntheticPassword(int userId) {
        clearSidForUser(userId);
        SyntheticPassword result = SyntheticPassword.create();
        try {
            saveEscrowData(result, userId);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to save escrow data", e);
        }
        return result;
    }

    /**
     * Enroll a new password handle and SID for the given synthetic password and persist it on disk.
     * Used when the LSKF is changed from empty to nonempty.
     *
     * @throws IllegalStateException if Gatekeeper enrollment failed or the password handle failed
     *     to be persisted to disk
     */
    public void newSidForUser(IGateKeeperService gatekeeper, SyntheticPassword sp, int userId) {
        GateKeeperResponse response;
        try {
            response = gatekeeper.enroll(userId, null, null, sp.deriveGkPassword());
        } catch (RemoteException e) {
            throw new IllegalStateException("Failed to create new SID for user", e);
        }
        if (response.getResponseCode() != GateKeeperResponse.RESPONSE_OK) {
            throw new IllegalStateException("Fail to create new SID for user " + userId
                    + " response: " + response.getResponseCode());
        }
        try {
            saveSyntheticPasswordHandle(response.getPayload(), userId);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to write synthetic password handle file", e);
        }
    }

    // Nuke the SP handle (and as a result, its SID) for the given user.
    public void clearSidForUser(int userId) {
        destroyState(SP_HANDLE_NAME, NULL_PROTECTOR_ID, userId);
    }

    public boolean hasSidForUser(int userId) {
        return hasState(SP_HANDLE_NAME, NULL_PROTECTOR_ID, userId);
    }

    // If this returns null, it means there is no SID associated with the user.  This happens if the
    // user has an empty LSKF, but does have an SP.
    private byte[] loadSyntheticPasswordHandle(int userId) {
        return loadState(SP_HANDLE_NAME, NULL_PROTECTOR_ID, userId);
    }

    private void saveSyntheticPasswordHandle(byte[] spHandle, int userId) throws IOException {
        saveState(SP_HANDLE_NAME, spHandle, NULL_PROTECTOR_ID, userId);
        syncState(userId);
    }

    private boolean loadEscrowData(SyntheticPassword sp, int userId) {
        byte[] e0 = loadState(SP_E0_NAME, NULL_PROTECTOR_ID, userId);
        byte[] p1 = loadState(SP_P1_NAME, NULL_PROTECTOR_ID, userId);
        sp.setEscrowData(e0,  p1);
        return e0 != null && p1 != null;
    }

    /**
     * Saves the escrow data for the synthetic password. The caller is responsible for calling
     * {@link #syncState} afterwards, once the user's other initial synthetic password state files
     * have been created.
     */
    private void saveEscrowData(SyntheticPassword sp, int userId) throws IOException {
        saveState(SP_E0_NAME, sp.getEncryptedEscrowSplit0(), NULL_PROTECTOR_ID, userId);
        saveState(SP_P1_NAME, sp.getEscrowSplit1(), NULL_PROTECTOR_ID, userId);
    }

    public boolean hasEscrowData(int userId) {
        return hasState(SP_E0_NAME, NULL_PROTECTOR_ID, userId)
                && hasState(SP_P1_NAME, NULL_PROTECTOR_ID, userId);
    }

    public boolean hasAnyEscrowData(int userId) {
        return hasState(SP_E0_NAME, NULL_PROTECTOR_ID, userId)
                || hasState(SP_P1_NAME, NULL_PROTECTOR_ID, userId);
    }

    public void destroyEscrowData(int userId) {
        destroyState(SP_E0_NAME, NULL_PROTECTOR_ID, userId);
        destroyState(SP_P1_NAME, NULL_PROTECTOR_ID, userId);
    }

    private int loadWeaverSlot(long protectorId, int userId) {
        final int LENGTH = Byte.BYTES + Integer.BYTES;
        byte[] data = loadState(WEAVER_SLOT_NAME, protectorId, userId);
        if (data == null || data.length != LENGTH) {
            return INVALID_WEAVER_SLOT;
        }
        ByteBuffer buffer = ByteBuffer.allocate(LENGTH);
        buffer.put(data, 0, data.length);
        buffer.flip();
        if (buffer.get() != WEAVER_VERSION) {
            Slog.e(TAG, "Invalid weaver slot version for protector " + protectorId);
            return INVALID_WEAVER_SLOT;
        }
        return buffer.getInt();
    }

    /**
     * Creates a file that stores the Weaver slot the protector is using. The caller is responsible
     * for calling {@link #syncState} afterwards, once all the protector's files have been created.
     */
    private void saveWeaverSlot(int slot, long protectorId, int userId) throws IOException {
        ByteBuffer buffer = ByteBuffer.allocate(Byte.BYTES + Integer.BYTES);
        buffer.put(WEAVER_VERSION);
        buffer.putInt(slot);
        saveState(WEAVER_SLOT_NAME, buffer.array(), protectorId, userId);
    }

    private void destroyWeaverSlot(long protectorId, int userId) {
        int slot = loadWeaverSlot(protectorId, userId);
        destroyState(WEAVER_SLOT_NAME, protectorId, userId);
        if (slot != INVALID_WEAVER_SLOT) {
            final WeaverConnection weaver = getWeaverService();
            if (weaver == null) {
                Slog.e(TAG, "Cannot erase Weaver slot because Weaver is unavailable");
                return;
            }
            Set<Integer> usedSlots = getUsedWeaverSlots();
            if (!usedSlots.contains(slot)) {
                Slogf.i(TAG, "Erasing Weaver slot %d", slot);
                weaverEnroll(weaver, slot, null, null);
                weaver.markSlotDeleted(slot);
            } else {
                Slogf.i(TAG, "Weaver slot %d was already reused; not erasing it", slot);
            }
        }
    }

    PreviousLockscreenCredentialStatus loadPreviousLockscreenCredentialStatus(
            long protectorId, int userId) {
        PreviousLskfBasedProtectorData prevData =
                loadPreviousLskfBasedProtectorData(protectorId, userId);
        if (prevData == null) {
            return null;
        }
        return new PreviousLockscreenCredentialStatus(
                userId,
                prevData.credentialType,
                prevData.status,
                prevData.startedAsPrev.plus(mPreviousCredentialValidityPeriod),
                // add the difference between the validity period and accumulated elapsed time to
                // the current time in order to get the elapsedRealtime expiration time were the
                // device to stay on until then.
                mTimeSinceBoot
                        .get()
                        .plus(mPreviousCredentialValidityPeriod)
                        .minus(prevData.elapsedAsPrev));
    }

    /**
     * Stores data about the previous LSKF-based protector.
     *
     * @param protectorId the ID of the previous protector.
     * @param credentialType the credential type of the previous protector.
     * @param status the current status of the previous protector.
     * @param startedAsPrev the time the previous protector started being a previous protector for
     *     any protector. This may not be the current protector.
     * @param elapsedAsPrev the accumulated time the previous protector has been a previous
     *     protector for any protector. This may not be the current protector.
     */
    record PreviousLskfBasedProtectorData(
            long protectorId,
            @CredentialType int credentialType,
            @Status int status,
            Instant startedAsPrev,
            Duration elapsedAsPrev) {
        private static final int LENGTH =
                Long.BYTES
                        + Integer.BYTES
                        + Integer.BYTES
                        + Long.BYTES
                        + Integer.BYTES
                        + Long.BYTES
                        + Integer.BYTES;

        byte[] toBytes() {
            ByteBuffer buffer = ByteBuffer.allocate(LENGTH);
            buffer.putLong(protectorId);
            buffer.putInt(credentialType);
            buffer.putInt(status);
            buffer.putLong(startedAsPrev.getEpochSecond());
            buffer.putInt(startedAsPrev.getNano());
            buffer.putLong(elapsedAsPrev.getSeconds());
            buffer.putInt(elapsedAsPrev.getNano());
            return buffer.array();
        }

        static @Nullable PreviousLskfBasedProtectorData fromBytes(byte[] data) {
            if (data == null || data.length != LENGTH) {
                return null;
            }
            ByteBuffer buffer = ByteBuffer.wrap(data);
            PreviousLskfBasedProtectorData parsedData =
                    new PreviousLskfBasedProtectorData(
                            buffer.getLong(),
                            buffer.getInt(),
                            buffer.getInt(),
                            Instant.ofEpochSecond(buffer.getLong(), buffer.getInt()),
                            Duration.ofSeconds(buffer.getLong(), buffer.getInt()));
            if (!parsedData.isValid()) {
                // Fail closed by treating invalid persisted data as a missing previous credential.
                return null;
            }
            return parsedData;
        }

        private boolean isValidCredentialType(@CredentialType int credentialType) {
            return switch (credentialType) {
                case LockPatternUtils.CREDENTIAL_TYPE_PATTERN,
                        LockPatternUtils.CREDENTIAL_TYPE_PIN,
                        LockPatternUtils.CREDENTIAL_TYPE_PASSWORD ->
                        true;
                default -> false;
            };
        }

        private boolean isValidStatus(@Status int status) {
            return switch (status) {
                case PreviousLockscreenCredentialStatus.STATUS_ACTIVE,
                        PreviousLockscreenCredentialStatus.STATUS_EXPIRED_TIME,
                        PreviousLockscreenCredentialStatus.STATUS_EXPIRED_WRONG_GUESSES ->
                        true;
                default -> false;
            };
        }

        private boolean isValid() {
            if (protectorId == NULL_PROTECTOR_ID) {
                Slogf.w(TAG, "Previous LSKF-based protector data has invalid null protector ID!");
                return false;
            }
            if (!isValidCredentialType(credentialType)) {
                Slogf.w(
                        TAG,
                        "Previous LSKF-based protector data with id [%016x] has invalid credential"
                                + " type [%s]",
                        protectorId,
                        LockPatternUtils.credentialTypeToString(credentialType));
                return false;
            }
            if (!isValidStatus(status)) {
                Slogf.w(
                        TAG,
                        "Previous LSKF-based protector data with id [%016x] has invalid status"
                                + " [%d]",
                        protectorId,
                        status);
                return false;
            }
            return true;
        }
    }

    /**
     * Retrieves data about the previous LSKF-based protector. Returns <code>null</code> if it
     * cannot be found or is invalid.
     */
    PreviousLskfBasedProtectorData loadPreviousLskfBasedProtectorData(
            long protectorId, int userId) {
        byte[] data = loadState(PREVIOUS_PROTECTOR_NAME, protectorId, userId);
        return PreviousLskfBasedProtectorData.fromBytes(data);
    }

    /**
     * Creates a file that stores data about the previous LSKF-based protector such as its ID and
     * the time it started being the previous protector. The caller is responsible for calling
     * <code>syncState()</code> afterward.
     */
    @VisibleForTesting
    void savePreviousLskfBasedProtectorData(
            PreviousLskfBasedProtectorData prevProtectorData, long protectorId, int userId)
            throws IOException {
        saveState(PREVIOUS_PROTECTOR_NAME, prevProtectorData.toBytes(), protectorId, userId);
    }

    /**
     * Return the set of weaver slots that are currently in use by all users on the device.
     * <p>
     * <em>Note:</em> Users who are in the process of being deleted are not tracked here
     * (due to them being marked as partial in UserManager so not visible from
     * {@link UserManager#getUsers}). As a result their weaver slots will not be considered
     * taken and can be reused by new users. Care should be taken when cleaning up the
     * deleted user in {@link #removeUser}, to prevent a reused slot from being erased
     * unintentionally.
     */
    private Set<Integer> getUsedWeaverSlots() {
        Map<Integer, List<Long>> protectorIds =
            mStorage.listSyntheticPasswordProtectorsForAllUsers(WEAVER_SLOT_NAME);
        HashSet<Integer> slots = new HashSet<>();
        for (Map.Entry<Integer, List<Long>> entry : protectorIds.entrySet()) {
            for (Long protectorId : entry.getValue()) {
                int slot = loadWeaverSlot(protectorId, entry.getKey());
                slots.add(slot);
            }
        }
        return slots;
    }

    private int getNextAvailableWeaverSlot(WeaverConnection weaver) {
        Set<Integer> usedSlots = getUsedWeaverSlots();
        usedSlots.addAll(weaver.getUsedSlots());
        // If the device is not yet provisioned, then the Weaver slot used by the FRP credential may
        // be still needed and must not be reused yet.  (This *should* instead check "has FRP been
        // resolved yet?", which would allow reusing the slot a bit earlier.  However, the
        // SECURE_FRP_MODE setting gets set to 1 too late for it to be used here.)
        if (!isDeviceProvisioned()) {
            PersistentData persistentData = mStorage.readPersistentDataBlock();
            if (persistentData != null && persistentData.type == PersistentData.TYPE_SP_WEAVER) {
                int slot = persistentData.userId; // Note: field name is misleading
                usedSlots.add(slot);
            }
        }
        final int numSlots = weaver.getNumSlots();
        for (int i = 0; i < numSlots; i++) {
            if (!usedSlots.contains(i)) {
                return i;
            }
        }
        throw new IllegalStateException("Run out of weaver slots.");
    }

    private long getCurrentLskfBasedProtectorId(int userId) {
        return mStorage.getLong(CURRENT_LSKF_BASED_PROTECTOR_ID_KEY, NULL_PROTECTOR_ID, userId);
    }

    /**
     * Determine the previous protector to use for a new LSKF-based protector. If one exists and is
     * active, provide it. Otherwise, return null.
     */
    private PreviousLskfBasedProtectorData getActivePrevProtectorData(
            long currentProtectorId, int userId) {
        PreviousLskfBasedProtectorData prevProtectorData =
                loadPreviousLskfBasedProtectorData(currentProtectorId, userId);
        if (prevProtectorData == null || prevProtectorData.status != STATUS_ACTIVE) {
            return null;
        }

        return prevProtectorData;
    }

    /**
     * Provides both the new and previous protector IDs for a created LSKF-based protector.
     *
     * @param newProtectorId The ID of the created protector.
     * @param previousProtectorId The ID of the created protector's previous protector. May be
     *     {@link #NULL_PROTECTOR_ID} if the new protector is not eligible for a previous protector.
     */
    record CreatedLskfBasedProtectorIds(long newProtectorId, long previousProtectorId) {}

    /**
     * Creates a protector that protects the user's SP with the given LSKF (which may be empty).
     *
     * <p>This method only creates a new protector that isn't referenced by anything; it doesn't
     * handle any higher-level tasks involved in changing the LSKF.
     *
     * @param gatekeeper The gatekeeper service to use if the protector cannot use Weaver, or if the
     *     user is a child profile with tied lock.
     * @param credential The LSKF to protect the SP.
     * @param sp The user's synthetic password.
     * @param userId The ID of the user.
     * @param setupPrevCred Whether to attempt to set up a previous protector for the new protector.
     * @param preservePrevCred Whether to preserve the current LSKF-based protector's previous
     *     protector for the new protector. Only has effect when setupPrevCred is true.
     * @return the ID of the new protector and the ID of the previous protector, if any. See {@link
     *     CreatedLskfBasedProtectorIds} for details.
     * @throws IllegalStateException on failure
     */
    public CreatedLskfBasedProtectorIds createLskfBasedProtector(
            IGateKeeperService gatekeeper,
            LockscreenCredential credential,
            SyntheticPassword sp,
            int userId,
            boolean setupPrevCred,
            boolean preservePrevCred) {
        long newProtectorId = generateProtectorId();
        int pinLength = derivePinLength(credential.size(), credential.isPin(), userId);
        // There's no need to store password data about an empty LSKF.
        PasswordData pwd =
                credential.isNone() ? null : PasswordData.create(credential.getType(), pinLength);
        byte[] stretchedLskf = stretchLskf(credential, pwd);
        long sid = GateKeeper.INVALID_SECURE_USER_ID;
        final byte[] protectorSecret;

        Slogf.i(TAG, "Creating LSKF-based protector %016x for user %d", newProtectorId, userId);

        final WeaverConnection weaver;
        if (credential.isNone() && isWeaverDisabledOnUnsecuredUsers()) {
            weaver = null;
            Slog.w(TAG, "Not using Weaver for unsecured user (disabled by config)");
        } else {
            weaver = getWeaverService();
        }
        boolean success = false;
        long previousProtectorId = NULL_PROTECTOR_ID;
        try {
            if (weaver != null) {
                protectorSecret =
                        setupWeaverSlotForLskf(weaver, stretchedLskf, newProtectorId, userId, pwd);
                if (!credential.isNone()
                        && !credential.isUnifiedProfilePassword()
                        && setupPrevCred) {
                    // Only support tracking previous credentials for Weaver-backed LSKF protectors.
                    // LSS does not support atomic cutovers of the current LSKF-based protector to a
                    // new Gatekeeper-backed LSKF.
                    previousProtectorId =
                            savePreviousProtectorDataIfNeeded(
                                    newProtectorId, userId, preservePrevCred);
                }
            } else {
                protectorSecret =
                        setupGatekeeperAndSecdiscardableForLskf(
                                gatekeeper, stretchedLskf, newProtectorId, userId, pwd);
                if (pwd != null) {
                    sid = sidFromPasswordHandle(pwd.passwordHandle);
                }
            }
            if (!credential.isNone()) {
                try {
                    saveState(PASSWORD_DATA_NAME, pwd.toBytes(), newProtectorId, userId);
                } catch (IOException e) {
                    throw new IllegalStateException("Failed to write password data file", e);
                }
                try {
                    savePasswordMetrics(credential, sp, newProtectorId, userId);
                } catch (IOException e) {
                    throw new IllegalStateException("Failed to write password metrics file", e);
                }
            }
            try {
                createSyntheticPasswordBlob(
                        newProtectorId,
                        PROTECTOR_TYPE_LSKF_BASED,
                        sp,
                        protectorSecret,
                        sid,
                        userId);
            } catch (IOException e) {
                throw new IllegalStateException("Failed to write spblob file", e);
            }
            if (credential.isUnifiedProfilePassword()) {
                final UserInfo parent = mUserManager.getProfileParent(userId);
                if (parent == null) {
                    throw new IllegalStateException("User has no parent user");
                }
                try {
                    tieProtectorToParent(gatekeeper, userId, newProtectorId, parent.id, credential);
                } catch (IOException e) {
                    throw new IllegalStateException("Failed to tie protector to parent user", e);
                }
            }
            try {
                syncState(userId); // ensure the new files are really saved to disk
            } catch (IOException e) {
                throw new IllegalStateException("Error syncing files to storage", e);
            }
            success = true;
        } finally {
            if (android.security.Flags.checkForWriteErrorsToLocksettingsFiles() && !success) {
                // Destroy the incomplete protector to reduce the chance of leaking a Weaver slot or
                // other resources.
                Slog.e(TAG, "Destroying incomplete LSKF-based protector!");
                destroyLskfBasedProtector(newProtectorId, userId);
            }
        }
        return new CreatedLskfBasedProtectorIds(newProtectorId, previousProtectorId);
    }

    private long savePreviousProtectorDataIfNeeded(
            long newProtectorId, int userId, boolean preservePrevCred) {
        // Child profiles are not eligible for storing previous protectors.
        UserInfo userInfo = mUserManager.getUserInfo(userId);
        if (userInfo != null && userInfo.isProfile()) {
            Slogf.i(
                    TAG,
                    "User %d is a profile user, not setting a previous protector for new "
                            + "protector %016x",
                    userId,
                    newProtectorId);
            return NULL_PROTECTOR_ID;
        }
        try {
            long currentProtectorId = getCurrentLskfBasedProtectorId(userId);
            int currentCredentialType = getCredentialType(currentProtectorId, userId);
            if (currentCredentialType == LockPatternUtils.CREDENTIAL_TYPE_NONE) {
                Slogf.i(
                        TAG,
                        "Protector %016x is a none credential, not setting previous "
                                + "protector for user %d, new protector %016x",
                        currentProtectorId,
                        userId,
                        newProtectorId);
                return NULL_PROTECTOR_ID;
            }
            PreviousLskfBasedProtectorData prevProtectorData = null;
            if (preservePrevCred) {
                prevProtectorData = getActivePrevProtectorData(currentProtectorId, userId);
            }
            if (prevProtectorData == null) {
                // Snapshot the protector's credential type so that it is tracked with the new
                // protector even after expiration of the previous credential.
                Slogf.i(
                        TAG,
                        "Setting previous LSKF-based protector %016x "
                                + "for user %d, new protector %016x",
                        currentProtectorId,
                        userId,
                        newProtectorId);
                prevProtectorData =
                        new PreviousLskfBasedProtectorData(
                                currentProtectorId,
                                currentCredentialType,
                                STATUS_ACTIVE,
                                mSystemTime.get(),
                                Duration.ZERO);
            } else {
                Slogf.i(
                        TAG,
                        "Keeping previous LSKF-based protector %016x "
                                + "for user %d, new protector %016x",
                        prevProtectorData.protectorId(),
                        userId,
                        newProtectorId);
            }
            savePreviousLskfBasedProtectorData(prevProtectorData, newProtectorId, userId);
            return prevProtectorData.protectorId();
        } catch (IOException e) {
            throw new IllegalStateException("Failed to write previous protector file", e);
        }
    }

    /**
     * Sets up a Weaver slot that maps a hash of the stretched LSKF to a randomly-generated, high
     * entropy secret value.
     *
     * <p>This is done even if the credential is None (<code>pwd == null</code>), as it allows the
     * protector to be securely deleted if/when a non-None credential is set later.
     *
     * <p>The returned <code>protectorSecret</code> is the concatenation of the stretched LSKF and a
     * hash of the Weaver secret, ensuring that both must be known to unlock the protector.
     *
     * @throws IllegalStateException on failure
     */
    private byte[] setupWeaverSlotForLskf(
            @NonNull WeaverConnection weaver,
            byte[] stretchedLskf,
            long protectorId,
            int userId,
            @Nullable PasswordData pwd) {
        int weaverSlot = getNextAvailableWeaverSlot(weaver);
        Slogf.i(TAG, "Enrolling LSKF for user %d into Weaver slot %d", userId, weaverSlot);
        byte[] weaverSecret =
                weaverEnroll(
                        weaver, weaverSlot, stretchedLskfToWeaverKey(weaver, stretchedLskf), null);
        if (weaverSecret == null) {
            throw new IllegalStateException("Fail to enroll user password under weaver " + userId);
        }
        try {
            saveWeaverSlot(weaverSlot, protectorId, userId);
        } catch (IOException e) {
            weaverEnroll(weaver, weaverSlot, null, null);
            throw new IllegalStateException("Failed to write Weaver slot file", e);
        }
        weaver.markSlotInUse(weaverSlot);
        // No need to pass in quality since the credential type already encodes sufficient info
        synchronizeWeaverFrpPassword(pwd, 0, userId, weaverSlot);

        return transformUnderWeaverSecret(stretchedLskf, weaverSecret);
    }

    /**
     * This implements the portions of LSKF-based SP protector creation that are a fallback for when
     * Weaver is unavailable.
     *
     * <p>If the credential isn't None (<code>pwd != null</code>), this mainly includes enrolling a
     * hash of the stretched LSKF into Gatekeeper under <code>100000 + userId</code>. The resulting
     * password handle is saved in <code>pwd.passwordHandle</code>.
     *
     * <p>A new SID is also generated, since an "untrusted re-enroll" is used. The caller must
     * retrieve the new SID from the password handle using {@link #sidFromPasswordHandle()}, then
     * encrypt the synthetic password using a Keystore key that is auth-bound to that SID.
     *
     * <p>Since Gatekeeper implementations might not support secure deletion, as a best-effort
     * workaround this also unconditionally creates a "secdiscardable" file containing random bytes.
     *
     * <p>The returned <code>protectorSecret</code> is the concatenation of the stretched LSKF and a
     * hash of the secdiscardable file, ensuring that both must be known to unlock the protector.
     *
     * @throws IllegalStateException on failure
     */
    private byte[] setupGatekeeperAndSecdiscardableForLskf(
            IGateKeeperService gatekeeper,
            byte[] stretchedLskf,
            long protectorId,
            int userId,
            @Nullable PasswordData pwd) {
        // Skip GK when the LSKF is empty. There are two reasons for this, one performance and one
        // correctness. The performance reason is that GK wouldn't give any benefit with an empty
        // LSKF anyway, since GK isn't expected to provide secure deletion. The correctness reason
        // is that it is unsafe to enroll a password in the 'fakeUserId' GK range on an
        // FRP-protected device that is in the setup wizard with FRP not passed yet, as that may
        // overwrite the enrollment used by the FRP credential.
        if (pwd != null) {
            // In case GK enrollment leaves persistent state around (in RPMB), this will nuke them
            // to prevent them from accumulating and causing problems.
            try {
                gatekeeper.clearSecureUserId(fakeUserId(userId));
            } catch (RemoteException ignore) {
                Slog.w(TAG, "Failed to clear SID from gatekeeper");
            }
            Slogf.i(TAG, "Enrolling LSKF for user %d into Gatekeeper", userId);
            GateKeeperResponse response;
            try {
                response =
                        gatekeeper.enroll(
                                fakeUserId(userId),
                                null,
                                null,
                                stretchedLskfToGkPassword(stretchedLskf));
            } catch (RemoteException e) {
                throw new IllegalStateException(
                        "Failed to enroll LSKF for new SP protector" + " for user " + userId, e);
            }
            if (response.getResponseCode() != GateKeeperResponse.RESPONSE_OK) {
                throw new IllegalStateException(
                        "Failed to enroll LSKF for new SP protector" + " for user " + userId);
            }
            pwd.passwordHandle = response.getPayload();
        }
        final byte[] secdiscardable;
        try {
            secdiscardable = createSecdiscardable(protectorId, userId);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to write secdiscardable file", e);
        }
        byte[] protectorSecret = transformUnderSecdiscardable(stretchedLskf, secdiscardable);
        // No need to pass in quality since the credential type already encodes sufficient info
        synchronizeGatekeeperFrpPassword(pwd, 0, userId);
        return protectorSecret;
    }

    /**
     * Creates a unified profile password for the given profileUserId encrypted by a key bound to
     * the parent sid. The caller is responsible for calling {@link
     * LockSettingsStorage#syncSyntheticPasswordState(int)} afterward.
     */
    void tieProtectorToParent(
            IGateKeeperService gatekeeper,
            int profileUserId,
            long protectorId,
            int parentUserId,
            LockscreenCredential password)
            throws IOException {
        Slogf.i(
                TAG,
                "Tying protector %016x of profile user %d to parent user %d",
                protectorId,
                profileUserId,
                parentUserId);
        final long parentSid;
        try {
            parentSid = gatekeeper.getSecureUserId(parentUserId);
        } catch (RemoteException e) {
            throw new IllegalStateException("Failed to talk to GateKeeper service", e);
        }
        encryptAndSaveProfilePassword(profileUserId, protectorId, parentSid, password);
    }

    void encryptAndSaveProfilePassword(
            int userId, long protectorId, long parentSid, LockscreenCredential password)
            throws IOException {
        byte[] encryptedPassword =
                encryptProfilePassword(mKeyStore, userId, protectorId, parentSid, password);
        saveProfilePassword(userId, protectorId, encryptedPassword);
    }

    private int derivePinLength(int sizeOfCredential, boolean isPinCredential, int userId) {
        if (!isPinCredential
                || !mStorage.isAutoPinConfirmSettingEnabled(userId)
                || sizeOfCredential < LockPatternUtils.MIN_AUTO_PIN_REQUIREMENT_LENGTH) {
            return PIN_LENGTH_UNAVAILABLE;
        }
        return sizeOfCredential;
    }

    public VerifyCredentialResponse verifySpecialUserCredential(int sourceUserId,
            IGateKeeperService gatekeeper, LockscreenCredential userCredential,
            ICheckCredentialProgressCallback progressCallback) {
        final PersistentData persistentData = getSpecialUserPersistentData(sourceUserId);
        if (persistentData.type == PersistentData.TYPE_SP_GATEKEEPER) {
            PasswordData pwd = PasswordData.fromBytes(persistentData.payload);
            byte[] stretchedLskf = stretchLskf(userCredential, pwd);

            GateKeeperResponse response;
            try {
                response = gatekeeper.verifyChallenge(fakeUserId(persistentData.userId),
                        0 /* challenge */, pwd.passwordHandle,
                        stretchedLskfToGkPassword(stretchedLskf));
            } catch (RemoteException e) {
                Slog.e(TAG, "Persistent data credential verifyChallenge failed", e);
                return VerifyCredentialResponse.OTHER_ERROR;
            }
            return VerifyCredentialResponse.fromGateKeeperResponse(response);
        } else if (persistentData.type == PersistentData.TYPE_SP_WEAVER) {
            final WeaverConnection weaver = getWeaverService();
            if (weaver == null) {
                Slog.e(TAG, "No weaver service to verify SP-based persistent data credential");
                return VerifyCredentialResponse.OTHER_ERROR;
            }
            PasswordData pwd = PasswordData.fromBytes(persistentData.payload);
            byte[] stretchedLskf = stretchLskf(userCredential, pwd);
            int weaverSlot = persistentData.userId;

            WeaverReadResponse weaverResponse =
                    weaverVerify(
                            weaver, weaverSlot, stretchedLskfToWeaverKey(weaver, stretchedLskf));
            return verifyCredentialResponseFromWeaverResponse(weaverResponse);
        } else {
            Slog.e(TAG, "persistentData.type must be TYPE_SP_GATEKEEPER or TYPE_SP_WEAVER, but is "
                    + persistentData.type);
            return VerifyCredentialResponse.OTHER_ERROR;
        }
    }

    public void migrateFrpPasswordLocked(
            long protectorId, UserInfo userInfo, int requestedQuality) {
        if (mStorage.getPersistentDataBlockManager() != null
                && LockPatternUtils.userOwnsFrpCredential(mContext, userInfo)
                && getCredentialType(protectorId, userInfo.id) !=
                        LockPatternUtils.CREDENTIAL_TYPE_NONE) {
            Slog.i(TAG, "Migrating FRP credential to persistent data block");
            PasswordData pwd = PasswordData.fromBytes(loadState(PASSWORD_DATA_NAME, protectorId,
                    userInfo.id));
            int weaverSlot = loadWeaverSlot(protectorId, userInfo.id);
            if (weaverSlot != INVALID_WEAVER_SLOT) {
                synchronizeWeaverFrpPassword(pwd, requestedQuality, userInfo.id, weaverSlot);
            } else {
                synchronizeGatekeeperFrpPassword(pwd, requestedQuality, userInfo.id);
            }
        }
    }

    private static boolean isNoneCredential(PasswordData pwd) {
        return pwd == null || pwd.credentialType == LockPatternUtils.CREDENTIAL_TYPE_NONE;
    }

    private boolean shouldSynchronizeFrpCredential(@Nullable PasswordData pwd, int userId) {
        if (mStorage.getPersistentDataBlockManager() == null) {
            return false;
        }
        UserInfo userInfo = mUserManager.getUserInfo(userId);
        if (!LockPatternUtils.userOwnsFrpCredential(mContext, userInfo)) {
            return false;
        }
        // When initializing the synthetic password of the user that will own the FRP credential,
        // the FRP data block must not be cleared if the device isn't provisioned yet, since in this
        // case the old value of the block may still be needed for the FRP authentication step.  The
        // FRP data block will instead be cleared later, by
        // LockSettingsService.DeviceProvisionedObserver.clearFrpCredentialIfOwnerNotSecure().
        //
        // Don't check the SECURE_FRP_MODE setting here, as it gets set to 1 too late.
        //
        // Don't delay anything for a nonempty credential.  A nonempty credential can be set before
        // the device has been provisioned, but it's guaranteed to be after FRP was resolved.
        if (isNoneCredential(pwd) && !isDeviceProvisioned()) {
            Slog.d(TAG, "Not clearing FRP credential yet because device is not yet provisioned");
            return false;
        }
        return true;
    }

    private void synchronizeGatekeeperFrpPassword(@Nullable PasswordData pwd, int requestedQuality,
            int userId) {
        if (shouldSynchronizeFrpCredential(pwd, userId)) {
            Slogf.d(TAG, "Syncing Gatekeeper-based FRP credential tied to user %d", userId);
            if (!isNoneCredential(pwd)) {
                mStorage.writePersistentDataBlock(PersistentData.TYPE_SP_GATEKEEPER, userId,
                        requestedQuality, pwd.toBytes());
            } else {
                mStorage.writePersistentDataBlock(PersistentData.TYPE_NONE, userId, 0, null);
            }
        }
    }

    private void synchronizeWeaverFrpPassword(@Nullable PasswordData pwd, int requestedQuality,
            int userId, int weaverSlot) {
        if (shouldSynchronizeFrpCredential(pwd, userId)) {
            Slogf.d(TAG, "Syncing Weaver-based FRP credential tied to user %d", userId);
            if (!isNoneCredential(pwd)) {
                mStorage.writePersistentDataBlock(PersistentData.TYPE_SP_WEAVER, weaverSlot,
                        requestedQuality, pwd.toBytes());
            } else {
                mStorage.writePersistentDataBlock(PersistentData.TYPE_NONE, 0, 0, null);
            }
        }
    }

    /**
     * Writes the user's synthetic password data to the repair mode file.
     *
     * @param protectorId current LSKF based protectorId
     * @param userId user id of the user
     */
    public boolean writeRepairModeCredentialLocked(long protectorId, int userId) {
        if (!shouldWriteRepairModeCredential(userId)) {
            return false;
        }
        final byte[] data = loadState(PASSWORD_DATA_NAME, protectorId, userId);
        if (data == null) {
            Slogf.w(TAG, "Password data not found for user %d", userId);
            return false;
        }
        final PasswordData pwd = PasswordData.fromBytes(data);
        if (isNoneCredential(pwd)) {
            Slogf.w(TAG, "User %d has NONE credential", userId);
            return false;
        }
        Slogf.d(TAG, "Writing repair mode credential tied to user %d", userId);
        final int weaverSlot = loadWeaverSlot(protectorId, userId);
        try {
            if (weaverSlot != INVALID_WEAVER_SLOT) {
                // write weaver password
                mStorage.writeRepairModePersistentData(
                        PersistentData.TYPE_SP_WEAVER, weaverSlot, pwd.toBytes());
            } else {
                // write gatekeeper password
                mStorage.writeRepairModePersistentData(
                        PersistentData.TYPE_SP_GATEKEEPER, userId, pwd.toBytes());
            }
        } catch (IOException e) {
            Slog.e(TAG, "Failed to write repair mode persistent data", e);
            return false;
        }
        return true;
    }

    private boolean shouldWriteRepairModeCredential(int userId) {
        final UserInfo userInfo = mUserManager.getUserInfo(userId);
        if (!LockPatternUtils.canUserEnterRepairMode(mContext, userInfo)) {
            Slogf.w(TAG, "User %d can't enter repair mode", userId);
            return false;
        }
        if (LockPatternUtils.isRepairModeActive(mContext)) {
            Slog.w(TAG, "Can't write repair mode credential while repair mode is already active");
            return false;
        }
        if (LockPatternUtils.isGsiRunning()) {
            Slog.w(TAG, "Can't write repair mode credential while GSI is running");
            return false;
        }
        return true;
    }

    private ArrayMap<Integer, ArrayMap<Long, TokenData>> tokenMap = new ArrayMap<>();

    /**
     * Caches a pending escrow token in memory and pre-allocates an ID for a new SP protector.  This
     * ID also serves as a handle for the pending token.
     *
     * This method doesn't persist any data, and it doesn't require access to the SP.
     * {@link #createTokenBasedProtector} can be called later to actually create the protector.
     *
     * @return the token handle
     */
    public long addPendingToken(byte[] token, @TokenType int type, int userId,
            @Nullable EscrowTokenStateChangeCallback changeCallback) {
        long tokenHandle = generateProtectorId(); // tokenHandle is reused as protectorId later
        if (!tokenMap.containsKey(userId)) {
            tokenMap.put(userId, new ArrayMap<>());
        }
        TokenData tokenData = new TokenData();
        tokenData.mType = type;
        final byte[] secdiscardable = SecureRandomUtils.randomBytes(SECDISCARDABLE_LENGTH);
        final WeaverConnection weaver = getWeaverService();
        if (weaver != null) {
            tokenData.weaverSecret = SecureRandomUtils.randomBytes(weaver.getValueSize());
            tokenData.secdiscardableOnDisk = SyntheticPasswordCrypto.encrypt(tokenData.weaverSecret,
                            PERSONALIZATION_WEAVER_TOKEN, secdiscardable);
        } else {
            tokenData.secdiscardableOnDisk = secdiscardable;
            tokenData.weaverSecret = null;
        }
        tokenData.aggregatedSecret = transformUnderSecdiscardable(token, secdiscardable);
        tokenData.mCallback = changeCallback;

        tokenMap.get(userId).put(tokenHandle, tokenData);
        return tokenHandle;
    }

    public Set<Long> getPendingTokensForUser(int userId) {
        if (!tokenMap.containsKey(userId)) {
            return Collections.emptySet();
        }
        return new ArraySet<>(tokenMap.get(userId).keySet());
    }

    /** Remove the given pending token. */
    public boolean removePendingToken(long tokenHandle, int userId) {
        if (!tokenMap.containsKey(userId)) {
            return false;
        }
        return tokenMap.get(userId).remove(tokenHandle) != null;
    }

    // TODO(b/537343745): callers of this method should check the return value.
    public boolean createTokenBasedProtector(long tokenHandle, SyntheticPassword sp, int userId) {
        if (!tokenMap.containsKey(userId)) {
            return false;
        }
        TokenData tokenData = tokenMap.get(userId).get(tokenHandle);
        if (tokenData == null) {
            return false;
        }
        if (!loadEscrowData(sp, userId)) {
            Slog.w(TAG, "User is not escrowable");
            return false;
        }
        Slogf.i(TAG, "Creating token-based protector %016x for user %d", tokenHandle, userId);
        boolean success = false;
        try {
            final WeaverConnection weaver = getWeaverService();
            if (weaver != null) {
                int slot = getNextAvailableWeaverSlot(weaver);
                Slogf.i(TAG, "Using Weaver slot %d for new token-based protector", slot);
                if (weaverEnroll(weaver, slot, null, tokenData.weaverSecret) == null) {
                    Slog.e(TAG, "Failed to enroll weaver secret when activating token");
                    return false;
                }
                try {
                    saveWeaverSlot(slot, tokenHandle, userId);
                } catch (IOException e) {
                    weaverEnroll(weaver, slot, null, null);
                    Slog.e(TAG, "Failed to write Weaver slot file", e);
                    return false;
                }
                weaver.markSlotInUse(slot);
            }
            try {
                saveSecdiscardable(tokenHandle, tokenData.secdiscardableOnDisk, userId);
            } catch (IOException e) {
                Slog.e(TAG, "Failed to write secdiscardable file", e);
                return false;
            }
            try {
                createSyntheticPasswordBlob(
                        tokenHandle,
                        getTokenBasedProtectorType(tokenData.mType),
                        sp,
                        tokenData.aggregatedSecret,
                        0L,
                        userId);
            } catch (IOException e) {
                Slog.e(TAG, "Failed to write spblob file", e);
                return false;
            }
            try {
                syncState(userId); // ensure the new files are really saved to disk
            } catch (IOException e) {
                Slog.e(TAG, "Error syncing files to storage", e);
                return false;
            }
            success = true;
        } finally {
            if (android.security.Flags.checkForWriteErrorsToLocksettingsFiles() && !success) {
                // Destroy the incomplete protector to reduce the chance of leaking a Weaver slot or
                // other resources.
                Slog.e(TAG, "Destroying incomplete token-based protector!");
                destroyTokenBasedProtector(tokenHandle, userId);
            }
        }
        tokenMap.get(userId).remove(tokenHandle);
        if (tokenData.mCallback != null) {
            tokenData.mCallback.onEscrowTokenActivated(tokenHandle, userId);
        }
        return true;
    }

    /**
     * Creates a synthetic password blob, i.e. the file that stores the encrypted synthetic password
     * (or encrypted escrow secret) for a protector. The caller is responsible for calling {@link
     * #syncState()} afterwards, once all the protector's files have been created.
     */
    private void createSyntheticPasswordBlob(
            long protectorId,
            byte protectorType,
            SyntheticPassword sp,
            byte[] protectorSecret,
            long sid,
            int userId)
            throws IOException {
        final byte[] spSecret;
        if (protectorType == PROTECTOR_TYPE_STRONG_TOKEN_BASED
                || protectorType == PROTECTOR_TYPE_WEAK_TOKEN_BASED) {
            spSecret = sp.getEscrowSecret();
        } else {
            spSecret = sp.getSyntheticPassword();
        }
        byte[] content = createSpBlob(getProtectorKeyAlias(protectorId), spSecret, protectorSecret,
                sid);
        /*
         * We can upgrade from v1 to v2 because that's just a change in the way that
         * the SP is stored. However, we can't upgrade to v3 or v4 because that is a change
         * in the way that passwords are derived from the SP.
         */
        byte version = switch (sp.getVersion()) {
            case SyntheticPassword.VERSION_3, SyntheticPassword.VERSION_4 -> sp.getVersion();
            default -> SyntheticPassword.VERSION_2;
        };

        SyntheticPasswordBlob blob = SyntheticPasswordBlob.create(version, protectorType, content);
        saveState(SP_BLOB_NAME, blob.toByte(), protectorId, userId);
    }

    /**
     * Calls Weaver's warmUp() method if the given protector uses Weaver. This warms up the secure
     * element to reduce the latency of an upcoming credential verification operation.
     */
    public void prepareToUnlockLskfBasedProtector(long protectorId, int userId) {
        if (!hasState(WEAVER_SLOT_NAME, protectorId, userId)) {
            Slogf.d(
                    TAG,
                    "No weaver slot found for protector %016x, user %d. Skipping Weaver warm-up.",
                    protectorId,
                    userId);
            return;
        }
        final WeaverConnection weaver = getWeaverService();
        if (weaver == null) {
            Slog.d(TAG, "Weaver service unavailable. Skipping Weaver warm-up.");
            return;
        }
        try {
            final int version = weaver.getInterfaceVersion();
            if (version < 3) {
                Slogf.d(TAG, "Weaver v%d does not support warm-up", version);
                return;
            }
        } catch (RemoteException e) {
            Slog.w(TAG, "Error getting Weaver version", e);
            return;
        }
        try {
            weaver.warmUp();
        } catch (RemoteException | ServiceSpecificException e) {
            // warmUp() is just a hint to start an asynchronous warm-up if one is supported and
            // needed. It should never throw an exception.
            Slog.w(TAG, "Weaver warm-up unexpectedly threw exception", e);
        }
    }

    /**
     * Tries to unlock a user's LSKF-based SP protector, given its ID and the claimed LSKF (which
     * may be empty).  On success, returns the user's synthetic password, and also does a Gatekeeper
     * verification to refresh the SID and HardwareAuthToken maintained by the system.
     */
    public AuthenticationResult unlockLskfBasedProtector(IGateKeeperService gatekeeper,
            long protectorId, @NonNull LockscreenCredential credential, int userId,
            ICheckCredentialProgressCallback progressCallback) {
        AuthenticationResult result = new AuthenticationResult();

        if (protectorId == SyntheticPasswordManager.NULL_PROTECTOR_ID) {
            // This should never happen, due to the migration done in LSS.onThirdPartyAppsStarted().
            Slogf.wtf(TAG, "Synthetic password not found for user %d", userId);
            result.response = VerifyCredentialResponse.OTHER_ERROR;
            return result;
        }

        // Load the PasswordData file.  If it doesn't exist, then the LSKF is empty (i.e.,
        // CREDENTIAL_TYPE_NONE), and we'll skip the scrypt and Gatekeeper steps.  If it exists,
        // then either the LSKF is nonempty, or it's an old protector that uses scrypt and
        // Gatekeeper even though the LSKF is empty.
        byte[] pwdDataBytes = loadState(PASSWORD_DATA_NAME, protectorId, userId);
        PasswordData pwd = null;
        int storedType = LockPatternUtils.CREDENTIAL_TYPE_NONE;
        if (pwdDataBytes != null) {
            pwd = PasswordData.fromBytes(pwdDataBytes);
            storedType = pwd.credentialType;
        }
        if (!credential.checkAgainstStoredType(storedType)) {
            Slogf.e(TAG, "Credential type mismatch: stored type is %s but provided type is %s",
                    LockPatternUtils.credentialTypeToString(storedType),
                    LockPatternUtils.credentialTypeToString(credential.getType()));
            result.response = VerifyCredentialResponse.OTHER_ERROR;
            return result;
        }

        byte[] stretchedLskf = null;
        byte[] weaverKey = null;
        byte[] weaverSecret = null;
        byte[] gkPassword = null;
        byte[] protectorSecret = null;
        try {
            stretchedLskf = stretchLskf(credential, pwd);
            long sid = GateKeeper.INVALID_SECURE_USER_ID;
            int weaverSlot = loadWeaverSlot(protectorId, userId);
            if (weaverSlot != INVALID_WEAVER_SLOT) {
                // Protector uses Weaver to verify the LSKF
                result.usedWeaver = true;
                final WeaverConnection weaver = getWeaverService();
                if (weaver == null) {
                    Slog.e(TAG, "Protector uses Weaver, but Weaver is unavailable");
                    result.response = VerifyCredentialResponse.OTHER_ERROR;
                    return result;
                }
                weaverKey = stretchedLskfToWeaverKey(weaver, stretchedLskf);
                WeaverReadResponse weaverResponse = weaverVerify(weaver, weaverSlot, weaverKey);
                weaverSecret = weaverResponse.value;
                if (weaverResponse.status != WeaverReadStatus.OK) {
                    result.response = verifyCredentialResponseFromWeaverResponse(weaverResponse);
                    return result;
                }
                protectorSecret = transformUnderWeaverSecret(stretchedLskf, weaverSecret);
            } else {
                // Weaver is unavailable, so the protector uses Gatekeeper to verify the LSKF,
                // unless the LSKF is empty in which case Gatekeeper might not have been used at
                // all.
                if (pwd == null || pwd.passwordHandle == null) {
                    if (!credential.isNone()) {
                        Slog.e(TAG, "Missing Gatekeeper password handle for nonempty LSKF");
                        result.response = VerifyCredentialResponse.OTHER_ERROR;
                        return result;
                    }
                } else {
                    gkPassword = stretchedLskfToGkPassword(stretchedLskf);
                    GateKeeperResponse response;
                    try {
                        response = gatekeeper.verifyChallenge(fakeUserId(userId), 0L,
                                pwd.passwordHandle, gkPassword);
                    } catch (RemoteException e) {
                        Slog.e(TAG, "gatekeeper verify failed", e);
                        result.response = VerifyCredentialResponse.OTHER_ERROR;
                        return result;
                    }
                    int responseCode = response.getResponseCode();
                    if (responseCode == GateKeeperResponse.RESPONSE_OK) {
                        result.response = VerifyCredentialResponse.OK;
                        if (response.getShouldReEnroll()) {
                            GateKeeperResponse reenrollResponse;
                            try {
                                reenrollResponse = gatekeeper.enroll(fakeUserId(userId),
                                        pwd.passwordHandle, gkPassword, gkPassword);
                            } catch (RemoteException e) {
                                Slog.w(TAG, "Fail to invoke gatekeeper.enroll", e);
                                reenrollResponse = GateKeeperResponse.ERROR;
                                // continue the flow anyway
                            }
                            if (reenrollResponse.getResponseCode()
                                    == GateKeeperResponse.RESPONSE_OK) {
                                pwd.passwordHandle = reenrollResponse.getPayload();
                                // Use the reenrollment opportunity to update credential type
                                // (getting rid of CREDENTIAL_TYPE_PASSWORD_OR_PIN)
                                pwd.credentialType = credential.getType();
                                try {
                                    saveState(
                                            PASSWORD_DATA_NAME, pwd.toBytes(), protectorId, userId);
                                    syncState(userId);
                                } catch (IOException e) {
                                    Slog.e(
                                            TAG,
                                            "Failed to write password data file (when re-enrolling"
                                                    + " Gatekeeper password)",
                                            e);
                                    // This is a bad state. We've lost track of the current
                                    // Gatekeeper password handle. Continue anyway, just in case the
                                    // Gatekeeper implementation allows the old handle to continue
                                    // to be used.
                                }
                                synchronizeGatekeeperFrpPassword(pwd, 0, userId);
                            } else {
                                Slog.w(TAG, "Fail to re-enroll user password for user " + userId);
                                // continue the flow anyway
                            }
                        }
                    } else if (responseCode == GateKeeperResponse.RESPONSE_RETRY) {
                        result.response =
                                VerifyCredentialResponse.fromTimeout(response.getTimeout());
                        return result;
                    } else  {
                        result.response = VerifyCredentialResponse.OTHER_ERROR;
                        return result;
                    }
                    sid = sidFromPasswordHandle(pwd.passwordHandle);
                }
                byte[] secdiscardable = loadSecdiscardable(protectorId, userId);
                if (secdiscardable == null) {
                    Slog.e(TAG, "secdiscardable file not found");
                    result.response = VerifyCredentialResponse.OTHER_ERROR;
                    return result;
                }
                protectorSecret = transformUnderSecdiscardable(stretchedLskf, secdiscardable);
            }
            // Supplied credential passes first stage weaver/gatekeeper check so it should be
            // correct.  Notify the callback so the keyguard UI can proceed immediately.
            if (progressCallback != null) {
                try {
                    progressCallback.onCredentialVerified();
                } catch (RemoteException e) {
                    Slog.w(TAG, "progressCallback throws exception", e);
                }
            }
            result.syntheticPassword = unwrapSyntheticPasswordBlob(protectorId,
                    PROTECTOR_TYPE_LSKF_BASED, protectorSecret, sid, userId);
            if (result.syntheticPassword == null) {
                Slog.e(TAG, "Failed to unwrap synthetic password blob");
                result.response = VerifyCredentialResponse.OTHER_ERROR;
                return result;
            }

            // Perform verifyChallenge to refresh auth tokens for GK if user password exists.
            result.response = verifyChallenge(gatekeeper, result.syntheticPassword, 0L, userId);
            if (result.response == null && !credential.isNone()) {
                Slog.e(
                        TAG,
                        "Bad state: user has screen lock but no Gatekeeper password handle."
                            + " Authentication-bound keystore keys won't work");
                result.response = VerifyCredentialResponse.OK;
            }

            // Upgrade case: store the metrics if the device did not have stored metrics before,
            // should only happen once on old protectors.
            if (result.syntheticPassword != null && !credential.isNone()
                    && !hasPasswordMetrics(protectorId, userId)) {
                try {
                    savePasswordMetrics(credential, result.syntheticPassword, protectorId, userId);
                    // Not strictly needed as the upgrade can be re-attempted, but be safe.
                    syncState(userId);
                } catch (IOException e) {
                    Slog.e(
                            TAG,
                            "Failed to write password metrics file (when upgrading old protector)",
                            e);
                    // Continue anyway, since the upgrade can be re-attempted.
                }
            }
        } finally {
            ArrayUtils.zeroize(stretchedLskf);
            ArrayUtils.zeroize(weaverKey);
            ArrayUtils.zeroize(weaverSecret);
            ArrayUtils.zeroize(gkPassword);
            ArrayUtils.zeroize(protectorSecret);
        }
        return result;
    }

    /**
     * {@link LockPatternUtils#refreshStoredPinLength(int)}
     * @param passwordMetrics passwordMetrics object containing the cached pin length
     * @param userId userId of the user whose pin length we want to store on disk
     * @param protectorId current LSKF based protectorId
     * @return true/false depending on whether PIN length has been saved on disk
     */
    public boolean refreshPinLengthOnDisk(PasswordMetrics passwordMetrics,
            long protectorId, int userId) {
        byte[] pwdDataBytes = loadState(PASSWORD_DATA_NAME, protectorId, userId);
        if (pwdDataBytes == null) {
            return false;
        }

        PasswordData pwd = PasswordData.fromBytes(pwdDataBytes);
        int pinLength = derivePinLength(passwordMetrics.length,
                passwordMetrics.credType == CREDENTIAL_TYPE_PIN, userId);
        if (pwd.pinLength != pinLength) {
            pwd.pinLength = pinLength;
            try {
                saveState(PASSWORD_DATA_NAME, pwd.toBytes(), protectorId, userId);
                syncState(userId);
            } catch (IOException e) {
                Slog.e(TAG, "Failed to write password data file", e);
                return false;
            }
        }
        return true;
    }

    /**
     * Tries to unlock a token-based SP protector (weak or strong), given its ID and the claimed
     * token.  On success, returns the user's synthetic password, and also does a Gatekeeper
     * verification to refresh the SID and HardwareAuthToken maintained by the system.
     */
    public @NonNull AuthenticationResult unlockTokenBasedProtector(
            IGateKeeperService gatekeeper, long protectorId, byte[] token, int userId) {
        byte[] data = loadState(SP_BLOB_NAME, protectorId, userId);
        if (data == null) {
            AuthenticationResult result = new AuthenticationResult();
            result.response = VerifyCredentialResponse.OTHER_ERROR;
            Slogf.w(TAG, "spblob not found for protector %016x, user %d", protectorId, userId);
            return result;
        }
        SyntheticPasswordBlob blob = SyntheticPasswordBlob.fromBytes(data);
        if (blob == null) {
            AuthenticationResult result = new AuthenticationResult();
            result.response = VerifyCredentialResponse.OTHER_ERROR;
            Slogf.e(
                    TAG,
                    "Invalid synthetic password blob for protector %016x, user %d",
                    protectorId,
                    userId);
            return result;
        }
        return unlockTokenBasedProtectorInternal(gatekeeper, protectorId, blob.mProtectorType,
                token, userId);
    }

    /**
     * Like {@link #unlockTokenBasedProtector}, but throws an exception if the protector is not for
     * a strong token specifically.
     */
    public @NonNull AuthenticationResult unlockStrongTokenBasedProtector(
            IGateKeeperService gatekeeper, long protectorId, byte[] token, int userId) {
        return unlockTokenBasedProtectorInternal(gatekeeper, protectorId,
                PROTECTOR_TYPE_STRONG_TOKEN_BASED, token, userId);
    }

    /**
     * Like {@link #unlockTokenBasedProtector}, but throws an exception if the protector is not for
     * a weak token specifically.
     */
    public @NonNull AuthenticationResult unlockWeakTokenBasedProtector(
            IGateKeeperService gatekeeper, long protectorId, byte[] token, int userId) {
        return unlockTokenBasedProtectorInternal(gatekeeper, protectorId,
                PROTECTOR_TYPE_WEAK_TOKEN_BASED, token, userId);
    }

    private @NonNull AuthenticationResult unlockTokenBasedProtectorInternal(
            IGateKeeperService gatekeeper, long protectorId, byte expectedProtectorType,
            byte[] token, int userId) {
        AuthenticationResult result = new AuthenticationResult();
        byte[] secdiscardable = loadSecdiscardable(protectorId, userId);
        if (secdiscardable == null) {
            Slog.e(TAG, "secdiscardable file not found");
            result.response = VerifyCredentialResponse.OTHER_ERROR;
            return result;
        }
        int slotId = loadWeaverSlot(protectorId, userId);
        if (slotId != INVALID_WEAVER_SLOT) {
            final WeaverConnection weaver = getWeaverService();
            if (weaver == null) {
                Slog.e(TAG, "Protector uses Weaver, but Weaver is unavailable");
                result.response = VerifyCredentialResponse.OTHER_ERROR;
                return result;
            }
            WeaverReadResponse weaverResponse = weaverVerify(weaver, slotId, null);
            byte[] secdiscardableEncryptionKey = weaverResponse.value;
            if (weaverResponse.status != WeaverReadStatus.OK
                    || secdiscardableEncryptionKey == null) {
                Slog.e(TAG,
                        "Failed to retrieve Weaver secret when unlocking token-based protector");
                result.response = VerifyCredentialResponse.OTHER_ERROR;
                return result;
            }
            secdiscardable =
                    SyntheticPasswordCrypto.decrypt(
                            secdiscardableEncryptionKey,
                            PERSONALIZATION_WEAVER_TOKEN,
                            secdiscardable);
        }
        byte[] protectorSecret = transformUnderSecdiscardable(token, secdiscardable);
        result.syntheticPassword = unwrapSyntheticPasswordBlob(protectorId, expectedProtectorType,
                protectorSecret, 0L, userId);
        if (result.syntheticPassword != null) {
            result.response = verifyChallenge(gatekeeper, result.syntheticPassword, 0L, userId);
            if (result.response == null) {
                // The user currently has no password. return OK with null payload so null
                // is propagated to unlockUser()
                result.response = VerifyCredentialResponse.OK;
            }
        } else {
            result.response = VerifyCredentialResponse.OTHER_ERROR;
        }
        return result;
    }

    /**
     * Unwraps the spblob file of the specified protector to recover the synthetic password.
     *
     * @return the decrypted synthetic password, or null on failure. Callers don't gracefully handle
     *     exceptions, so avoid throwing exceptions from within this; instead, log and return null.
     */
    @Nullable
    private SyntheticPassword unwrapSyntheticPasswordBlob(
            long protectorId,
            byte expectedProtectorType,
            byte[] protectorSecret,
            long sid,
            int userId) {
        byte[] data = loadState(SP_BLOB_NAME, protectorId, userId);
        if (data == null) {
            Slogf.e(
                    TAG,
                    "spblob file is missing for protector %016x, user %d",
                    protectorId,
                    userId);
            return null;
        }
        SyntheticPasswordBlob blob = SyntheticPasswordBlob.fromBytes(data);
        if (blob == null) {
            Slogf.e(
                    TAG,
                    "Invalid synthetic password blob for protector %016x, user %d",
                    protectorId,
                    userId);
            return null;
        }
        if (blob.mVersion != SyntheticPassword.VERSION_4
                && blob.mVersion != SyntheticPassword.VERSION_3
                && blob.mVersion != SyntheticPassword.VERSION_2
                && blob.mVersion != SyntheticPassword.VERSION_1) {
            Slogf.e(TAG, "Unknown synthetic password blob version: %d", blob.mVersion);
            return null;
        }
        if (blob.mProtectorType != expectedProtectorType) {
            Slogf.e(
                    TAG,
                    "Unexpected synthetic password protector type: %d (expected %d)",
                    blob.mProtectorType,
                    expectedProtectorType);
            return null;
        }
        SyntheticPassword result = new SyntheticPassword(blob.mVersion);
        final byte[] spSecret;
        if (blob.mVersion == SyntheticPassword.VERSION_1) {
            spSecret =
                    SyntheticPasswordCrypto.decryptBlobV1(
                            mKeyStore,
                            getProtectorKeyAlias(protectorId),
                            blob.mContent,
                            protectorSecret);
        } else {
            spSecret = decryptSpBlob(getProtectorKeyAlias(protectorId), blob.mContent,
                    protectorSecret);
        }
        try {
            if (spSecret == null) {
                Slogf.e(
                        TAG,
                        "Failed to decrypt synthetic password for protector %016x, user %d, version"
                                + " %d, type %d",
                        protectorId,
                        userId,
                        blob.mVersion,
                        blob.mProtectorType);
                return null;
            }
            if (blob.mProtectorType == PROTECTOR_TYPE_STRONG_TOKEN_BASED
                    || blob.mProtectorType == PROTECTOR_TYPE_WEAK_TOKEN_BASED) {
                if (!loadEscrowData(result, userId)) {
                    Slog.e(TAG, "User is not escrowable: " + userId);
                    return null;
                }
                result.recreateFromEscrow(spSecret);
            } else {
                result.recreateDirectly(spSecret);
            }
        } finally {
            ArrayUtils.zeroize(spSecret);
        }
        if (blob.mVersion == SyntheticPassword.VERSION_1) {
            Slog.i(TAG, "Upgrading v1 SP blob for user " + userId + ", protectorType = "
                    + blob.mProtectorType);
            try {
                createSyntheticPasswordBlob(
                        protectorId, blob.mProtectorType, result, protectorSecret, sid, userId);
                // Since the Keystore key was changed, the new spblob file *must* be persisted.
                syncState(userId);
            } catch (IOException e) {
                Slog.e(TAG, "Failed to upgrade spblob file", e);
                // This is a bad state. We've replaced the original Keystore key, then failed to
                // update the spblob file. Continue anyway just in case, but probably the spblob
                // file won't be able to be decrypted anymore.
            }
        }
        return result;
    }

    /**
     * performs GK verifyChallenge and returns auth token, re-enrolling SP password handle
     * if required.
     *
     * Normally performing verifyChallenge with an SP should always return RESPONSE_OK, since user
     * authentication failures are detected earlier when trying to decrypt the SP.
     */
    public @Nullable VerifyCredentialResponse verifyChallenge(IGateKeeperService gatekeeper,
            @NonNull SyntheticPassword sp, long challenge, int userId) {
        return verifyChallengeInternal(gatekeeper, sp.deriveGkPassword(), challenge, userId);
    }

    protected @Nullable VerifyCredentialResponse verifyChallengeInternal(
            IGateKeeperService gatekeeper, @NonNull byte[] gatekeeperPassword, long challenge,
            int userId) {
        byte[] spHandle = loadSyntheticPasswordHandle(userId);
        if (spHandle == null) {
            // There is no password handle associated with the given user, i.e. the user is not
            // secured by lockscreen and has no SID, so just return here;
            return null;
        }
        GateKeeperResponse response;
        try {
            response = gatekeeper.verifyChallenge(userId, challenge,
                    spHandle, gatekeeperPassword);
        } catch (RemoteException e) {
            Slog.e(TAG, "Fail to verify with gatekeeper " + userId, e);
            return VerifyCredentialResponse.OTHER_ERROR;
        }
        int responseCode = response.getResponseCode();
        if (responseCode == GateKeeperResponse.RESPONSE_OK) {
            VerifyCredentialResponse result = new VerifyCredentialResponse.Builder()
                    .setGatekeeperHAT(response.getPayload()).build();
            if (response.getShouldReEnroll()) {
                try {
                    response = gatekeeper.enroll(userId, spHandle, gatekeeperPassword,
                            gatekeeperPassword);
                } catch (RemoteException e) {
                    Slog.e(TAG, "Failed to invoke gatekeeper.enroll", e);
                    response = GateKeeperResponse.ERROR;
                }
                if (response.getResponseCode() == GateKeeperResponse.RESPONSE_OK) {
                    spHandle = response.getPayload();
                    try {
                        saveSyntheticPasswordHandle(spHandle, userId);
                    } catch (IOException e) {
                        Slog.e(TAG, "Failed to write synthetic password handle file", e);
                        // This is a bad state. We've lost track of the current Gatekeeper password
                        // handle. Continue anyway just in case the Gatekeeper implementation allows
                        // the old handle to continue to be used.
                    }
                    // Call self again to re-verify with updated handle
                    return verifyChallengeInternal(gatekeeper, gatekeeperPassword, challenge,
                            userId);
                } else {
                    // Fall through, return result from the previous verification attempt.
                    Slog.w(TAG, "Fail to re-enroll SP handle for user " + userId);
                }
            }
            return result;
        } else if (responseCode == GateKeeperResponse.RESPONSE_RETRY) {
            Slog.e(TAG, "Gatekeeper verification of synthetic password failed with RESPONSE_RETRY");
            return VerifyCredentialResponse.fromTimeout(response.getTimeout());
        } else {
            Slog.e(TAG, "Gatekeeper verification of synthetic password failed with RESPONSE_ERROR");
            return VerifyCredentialResponse.OTHER_ERROR;
        }
    }

    public boolean protectorExists(long protectorId, int userId) {
        return hasState(SP_BLOB_NAME, protectorId, userId);
    }

    /** Destroy a token-based SP protector. */
    public void destroyTokenBasedProtector(long protectorId, int userId) {
        Slogf.i(TAG, "Destroying token-based protector %016x for user %d", protectorId, userId);
        SyntheticPasswordBlob blob = SyntheticPasswordBlob.fromBytes(loadState(SP_BLOB_NAME,
                    protectorId, userId));

        // Always try to clean up associated resources even if the blob itself is corrupt/missing
        destroyProtectorCommon(protectorId, userId);

        if (blob == null) {
            Slogf.e(
                    TAG,
                    "Invalid or missing spblob file for protector %016x, user %d",
                    protectorId,
                    userId);
        } else if (blob.mProtectorType == PROTECTOR_TYPE_WEAK_TOKEN_BASED) {
            notifyWeakEscrowTokenRemovedListeners(protectorId, userId);
        }
    }

    /** Destroy all weak token-based SP protectors for the given user. */
    public void destroyAllWeakTokenBasedProtectors(int userId) {
        List<Long> protectorIds =
            mStorage.listSyntheticPasswordProtectorsForUser(SP_BLOB_NAME, userId);
        for (long protectorId : protectorIds) {
            SyntheticPasswordBlob blob = SyntheticPasswordBlob.fromBytes(loadState(SP_BLOB_NAME,
                    protectorId, userId));
            if (blob == null) {
                Slogf.e(
                        TAG,
                        "Invalid or missing spblob file for protector %016x, user %d",
                        protectorId,
                        userId);
                continue;
            }
            if (blob.mProtectorType == PROTECTOR_TYPE_WEAK_TOKEN_BASED) {
                destroyTokenBasedProtector(protectorId, userId);
            }
        }
    }

    /**
     * Destroy an LSKF-based SP protector.  This is used when the user's LSKF is changed.
     */
    public void destroyLskfBasedProtector(long protectorId, int userId) {
        Slogf.i(TAG, "Destroying LSKF-based protector %016x for user %d", protectorId, userId);
        destroyProtectorCommon(protectorId, userId);
        destroyState(PASSWORD_DATA_NAME, protectorId, userId);
        destroyState(PASSWORD_METRICS_NAME, protectorId, userId);
        destroyState(FAILURE_COUNTER_NAME, protectorId, userId);
        if (hasProfilePassword(userId, protectorId)) {
            destroyState(PROFILE_PASSWORD_NAME, protectorId, userId);
            removeKeystoreProfileKey(mKeyStore, userId, protectorId);
        }
    }

    private void destroyProtectorCommon(long protectorId, int userId) {
        destroyState(SP_BLOB_NAME, protectorId, userId);
        destroyProtectorKey(getProtectorKeyAlias(protectorId));
        destroyState(SECDISCARDABLE_NAME, protectorId, userId);
        if (hasState(WEAVER_SLOT_NAME, protectorId, userId)) {
            destroyWeaverSlot(protectorId, userId);
        }
    }

    /** Concatenates two arrays into a new non-movable array. */
    private byte[] secureConcat(byte[] array1, byte[] array2) {
        byte[] result = ArrayUtils.newNonMovableByteArray(array1.length + array2.length);
        System.arraycopy(array1, 0, result, 0, array1.length);
        System.arraycopy(array2, 0, result, array1.length, array2.length);
        return result;
    }

    private byte[] transformUnderWeaverSecret(byte[] data, byte[] weaverSecret) {
        final byte[] hashedWeaverSecret =
                SyntheticPasswordCrypto.personalizedHash(
                        PERSONALIZATION_WEAVER_PASSWORD, weaverSecret);
        try {
            return secureConcat(data, hashedWeaverSecret);
        } finally {
            ArrayUtils.zeroize(hashedWeaverSecret);
        }
    }

    private byte[] transformUnderSecdiscardable(byte[] data, byte[] rawSecdiscardable) {
        byte[] secdiscardable = SyntheticPasswordCrypto.personalizedHash(
                PERSONALIZATION_SECDISCARDABLE, rawSecdiscardable);
        return secureConcat(data, secdiscardable);
    }

    /**
     * Generates and writes the secdiscardable file for the given protector. The caller is
     * responsible for calling {@link #syncState} afterwards, once all the protector's files have
     * been created.
     */
    private byte[] createSecdiscardable(long protectorId, int userId) throws IOException {
        byte[] data = SecureRandomUtils.randomBytes(SECDISCARDABLE_LENGTH);
        saveSecdiscardable(protectorId, data, userId);
        return data;
    }

    /**
     * Writes the secdiscardable file for the given protector. The caller is responsible for calling
     * {@link #syncState} afterwards, once all the protector's files have been created.
     */
    private void saveSecdiscardable(long protectorId, byte[] secdiscardable, int userId)
            throws IOException {
        saveState(SECDISCARDABLE_NAME, secdiscardable, protectorId, userId);
    }

    private byte[] loadSecdiscardable(long protectorId, int userId) {
        return loadState(SECDISCARDABLE_NAME, protectorId, userId);
    }

    private byte getTokenBasedProtectorType(@TokenType int type) {
        switch (type) {
            case TOKEN_TYPE_WEAK:
                return PROTECTOR_TYPE_WEAK_TOKEN_BASED;
            case TOKEN_TYPE_STRONG:
            default:
                return PROTECTOR_TYPE_STRONG_TOKEN_BASED;
        }
    }

    @VisibleForTesting
    boolean hasPasswordData(long protectorId, int userId) {
        return hasState(PASSWORD_DATA_NAME, protectorId, userId);
    }

    /**
     * Retrieves a user's saved password metrics from their LSKF-based SP protector.  The
     * SyntheticPassword itself is needed to decrypt the file containing the password metrics.
     */
    public @Nullable PasswordMetrics getPasswordMetrics(SyntheticPassword sp, long protectorId,
            int userId) {
        final byte[] encrypted = loadState(PASSWORD_METRICS_NAME, protectorId, userId);
        if (encrypted == null) {
            Slogf.e(TAG, "Failed to read password metrics file for user %d", userId);
            return null;
        }
        final byte[] metricsKey = sp.deriveMetricsKey();
        try {
            final byte[] decrypted = SyntheticPasswordCrypto.decrypt(metricsKey,
                    /* personalization= */ new byte[0], encrypted);
            if (decrypted == null) {
                Slogf.e(TAG, "Failed to decrypt password metrics file for user %d", userId);
                return null;
            }
            return VersionedPasswordMetrics.deserialize(decrypted).getMetrics();
        } finally {
            ArrayUtils.zeroize(metricsKey);
        }
    }

    /**
     * Creates the password metrics file: the file associated with the LSKF-based protector that
     * contains the encrypted metrics about the LSKF. The caller is responsible for calling {@link
     * #syncState()} afterwards if needed.
     */
    private void savePasswordMetrics(
            LockscreenCredential credential, SyntheticPassword sp, long protectorId, int userId)
            throws IOException {
        final byte[] metricsKey = sp.deriveMetricsKey();
        try {
            final byte[] encrypted = SyntheticPasswordCrypto.encrypt(metricsKey,
                    /* personalization= */ new byte[0],
                    new VersionedPasswordMetrics(credential).serialize());
            saveState(PASSWORD_METRICS_NAME, encrypted, protectorId, userId);
        } finally {
            ArrayUtils.zeroize(metricsKey);
        }
    }

    @VisibleForTesting
    boolean hasPasswordMetrics(long protectorId, int userId) {
        return hasState(PASSWORD_METRICS_NAME, protectorId, userId);
    }

    private boolean hasState(String stateName, long protectorId, int userId) {
        return !ArrayUtils.isEmpty(loadState(stateName, protectorId, userId));
    }

    private byte[] loadState(String stateName, long protectorId, int userId) {
        return mStorage.readSyntheticPasswordState(userId, protectorId, stateName);
    }

    /**
     * Persists the given synthetic password state for the given user ID and protector ID.
     *
     * <p>For performance reasons, this doesn't sync the user's synthetic password state directory.
     * As a result, it doesn't guarantee the file will really be present after a crash. If that is
     * needed, call {@link #syncState} afterwards, preferably after batching up related updates.
     */
    private void saveState(String stateName, byte[] data, long protectorId, int userId)
            throws IOException {
        mStorage.writeSyntheticPasswordState(userId, protectorId, stateName, data);
    }

    private void syncState(int userId) throws IOException {
        mStorage.syncSyntheticPasswordState(userId);
    }

    private void destroyState(String stateName, long protectorId, int userId) {
        mStorage.deleteSyntheticPasswordState(userId, protectorId, stateName);
    }

    @Nullable
    private byte[] decryptSpBlob(String protectorKeyAlias, byte[] blob, byte[] protectorSecret) {
        return SyntheticPasswordCrypto.decryptBlob(
                mKeyStore, protectorKeyAlias, blob, protectorSecret);
    }

    private byte[] createSpBlob(
            String protectorKeyAlias, byte[] data, byte[] protectorSecret, long sid) {
        return SyntheticPasswordCrypto.createBlob(
                mKeyStore, protectorKeyAlias, data, protectorSecret, sid);
    }

    private void destroyProtectorKey(String keyAlias) {
        SyntheticPasswordCrypto.destroyProtectorKey(mKeyStore, keyAlias);
    }

    private static long generateProtectorId() {
        while (true) {
            final long result = SecureRandomUtils.randomLong();
            if (result != NULL_PROTECTOR_ID) {
                return result;
            }
        }
    }

    @VisibleForTesting
    static int fakeUserId(int userId) {
        return 100000 + userId;
    }

    @VisibleForTesting
    String getProtectorKeyAlias(long protectorId) {
        // Note, this arguably has a bug: %x should be %016x so that the protector ID is left-padded
        // with zeroes, like how the synthetic password state files are named.  It's too late to fix
        // this, though, and it doesn't actually matter.
        return TextUtils.formatSimple("%s%x", PROTECTOR_KEY_ALIAS_PREFIX, protectorId);
    }

    /**
     * Stretches <code>credential</code>, if needed, using the parameters from <code>data</code>.
     * <p>
     * When the credential is empty, stetching provides no security benefit.  Thus, new protectors
     * for an empty credential use <code>null</code> {@link PasswordData} and skip the stretching.
     * <p>
     * However, old protectors always stored {@link PasswordData} and did the stretching, regardless
     * of whether the credential was empty or not.  For this reason, this method also continues to
     * support stretching of empty credentials so that old protectors can still be unlocked.
     */
    @VisibleForTesting
    byte[] stretchLskf(LockscreenCredential credential, @Nullable PasswordData data) {
        final byte[] password = credential.isNone() ? DEFAULT_PASSWORD : credential.getCredential();
        if (data == null) {
            Preconditions.checkArgument(credential.isNone());
            return Arrays.copyOf(password, STRETCHED_LSKF_LENGTH);
        }
        return scrypt(password, data.salt, 1 << data.scryptLogN, 1 << data.scryptLogR,
                1 << data.scryptLogP, STRETCHED_LSKF_LENGTH);
    }

    private byte[] stretchedLskfToGkPassword(byte[] stretchedLskf) {
        return SyntheticPasswordCrypto.personalizedHash(PERSONALIZATION_USER_GK_AUTH,
                stretchedLskf);
    }

    private byte[] stretchedLskfToWeaverKey(WeaverConnection weaver, byte[] stretchedLskf) {
        final int keySize = weaver.getKeySize();
        final byte[] key = SyntheticPasswordCrypto.personalizedHash(PERSONALIZATION_WEAVER_KEY,
                stretchedLskf);
        try {
            if (key.length < keySize) {
                throw new IllegalArgumentException("weaver key length too small");
            }
            return ArrayUtils.copyOfArrayNonMovable(key, keySize);
        } finally {
            ArrayUtils.zeroize(key);
        }
    }

    @VisibleForTesting
    protected long sidFromPasswordHandle(byte[] handle) {
        return nativeSidFromPasswordHandle(handle);
    }

    @VisibleForTesting
    protected byte[] scrypt(byte[] password, byte[] salt, int n, int r, int p, int outLen) {
        return new Scrypt().scrypt(password, salt, n, r, p, outLen);
    }

    private native long nativeSidFromPasswordHandle(byte[] handle);

    /**
     * Migrates all existing SP protector keys from uid 1000 app domain to LSS selinux domain.
     */
    public boolean migrateKeyNamespace() {
        boolean success = true;
        final Map<Integer, List<Long>> allProtectors =
            mStorage.listSyntheticPasswordProtectorsForAllUsers(SP_BLOB_NAME);
        for (List<Long> userProtectors : allProtectors.values()) {
            for (long protectorId : userProtectors) {
                success &= SyntheticPasswordCrypto.migrateLockSettingsKey(
                        getProtectorKeyAlias(protectorId));
            }
        }
        return success;
    }

    /** Register the given IWeakEscrowTokenRemovedListener. */
    public boolean registerWeakEscrowTokenRemovedListener(
            IWeakEscrowTokenRemovedListener listener) {
        return mListeners.register(listener);
    }

    /** Unregister the given IWeakEscrowTokenRemovedListener. */
    public boolean unregisterWeakEscrowTokenRemovedListener(
            IWeakEscrowTokenRemovedListener listener) {
        return mListeners.unregister(listener);
    }

    private void notifyWeakEscrowTokenRemovedListeners(long protectorId, int userId) {
        int i = mListeners.beginBroadcast();
        try {
            while (i > 0) {
                i--;
                try {
                    mListeners.getBroadcastItem(i).onWeakEscrowTokenRemoved(protectorId, userId);
                } catch (RemoteException e) {
                    Slog.e(TAG, "Exception while notifying WeakEscrowTokenRemovedListener.",
                            e);
                }
            }
        } finally {
            mListeners.finishBroadcast();
        }
    }

    public void writeVendorAuthSecret(
            @NonNull final byte[] vendorAuthSecret,
            @NonNull final SyntheticPassword sp,
            @UserIdInt final int userId)
            throws IOException {
        final byte[] key = sp.deriveVendorAuthSecretEncryptionKey();
        try {
            final byte[] encrypted = SyntheticPasswordCrypto.encrypt(key, new byte[0],
                    vendorAuthSecret);
            saveState(VENDOR_AUTH_SECRET_NAME, encrypted, NULL_PROTECTOR_ID, userId);
            syncState(userId);
        } finally {
            ArrayUtils.zeroize(key);
        }
    }

    public @Nullable byte[] readVendorAuthSecret(
            @NonNull final SyntheticPassword sp, @UserIdInt final int userId) {
        final byte[] encrypted = loadState(VENDOR_AUTH_SECRET_NAME, NULL_PROTECTOR_ID, userId);
        if (encrypted == null) {
            return null;
        }
        final byte[] key = sp.deriveVendorAuthSecretEncryptionKey();
        try {
            return SyntheticPasswordCrypto.decrypt(key, new byte[0], encrypted);
        } finally {
            ArrayUtils.zeroize(key);
        }
    }

    private static int hashInt(int n) {
        // A simple and fast multiplicative hash that tries to evenly distribute the bits from the
        // integer.
        return (int) (n * 0x1E35A7BD);
    }

    /** Reads a failure counter. */
    public int readFailureCounter(LskfIdentifier id) {
        byte[] bytes = loadState(FAILURE_COUNTER_NAME, id.protectorId, id.userId);
        if (bytes == null || bytes.length != FAILURE_COUNTER_FILE_SIZE) {
            // For a new protector, the counter is initially zero. Handle that by just returning
            // zero when the counter file does not exist. Of course, attackers who can delete the
            // file can reset the counter, but that is out of scope of the threat model of the
            // software rate-limiter. The hardware rate-limiter provides a higher security level.
            return 0;
        }
        ByteBuffer buffer = ByteBuffer.allocate(bytes.length);
        buffer.put(bytes, 0, bytes.length);
        buffer.flip();
        int counter = buffer.getInt();
        int hash = buffer.getInt();
        if (hash != hashInt(counter)) {
            Slogf.e(
                    TAG,
                    "%s file is corrupted! counter=%d, hash=0x%x",
                    FAILURE_COUNTER_NAME,
                    counter,
                    hash);
            // Gracefully recover from a corrupted counter file by returning zero. This means that
            // attackers who can corrupt the counter file can reset the counter to zero, but that is
            // out of scope of the threat model of the software rate-limiter.
            return 0;
        }
        return counter;
    }

    /** Synchronously writes a failure counter. */
    public void writeFailureCounter(LskfIdentifier id, int count) throws IOException {
        ByteBuffer buffer = ByteBuffer.allocate(FAILURE_COUNTER_FILE_SIZE);
        buffer.putInt(count);
        // Add redundancy by also storing a hash of the counter. This makes it possible to
        // gracefully recover from file corruption such as bitflips, which otherwise could cause a
        // device lockout by making it seem like a lot of guesses have been made.
        buffer.putInt(hashInt(count));
        saveState(FAILURE_COUNTER_NAME, buffer.array(), id.protectorId, id.userId);
        syncState(id.userId);
    }

    /** Retrieves the type of hardware rate-limiter used by a particular LSKF. */
    public int getHardwareRateLimiter(LskfIdentifier id) {
        if (id.isSpecialCredential()) {
            return switch (getSpecialUserPersistentData(id.userId).type) {
                case PersistentData.TYPE_SP_GATEKEEPER -> FrameworkStatsLog
                    .LSKF_AUTHENTICATION_ATTEMPTED__HARDWARE_RATE_LIMITER__GATEKEEPER;
                case PersistentData.TYPE_SP_WEAVER -> FrameworkStatsLog
                    .LSKF_AUTHENTICATION_ATTEMPTED__HARDWARE_RATE_LIMITER__WEAVER;
                default -> FrameworkStatsLog
                    .LSKF_AUTHENTICATION_ATTEMPTED__HARDWARE_RATE_LIMITER__UNSPECIFIED_RATELIMITER;
            };
        }
        if (hasState(WEAVER_SLOT_NAME, id.protectorId, id.userId)) {
            return FrameworkStatsLog.LSKF_AUTHENTICATION_ATTEMPTED__HARDWARE_RATE_LIMITER__WEAVER;
        }
        return FrameworkStatsLog.LSKF_AUTHENTICATION_ATTEMPTED__HARDWARE_RATE_LIMITER__GATEKEEPER;
    }

    /**
     * Queries the hardware rate-limiter for the remaining timeout for the given LSKF. Returns
     * {@link Duration.ZERO} if there is no timeout or if the timeout is unknown.
     *
     * <p>The return value is appropriate to use only to compare to the timeout the system currently
     * has cached, update it to the greater of the two, and update the UI accordingly. This is
     * useful when the system has "forgotten" the timeout, such as after a reboot, to make the UI
     * correctly reflect the timeout. Since this is best-effort only and falls back to zero when the
     * timeout is unknown, this must not be relied on for any hard security boundary.
     *
     * <p>This must not synchronize on the {@link SyntheticPasswordManager}, since it is called
     * under the {@link SoftwareRateLimiter} lock which is the inner lock.
     */
    public Duration getHardwareRateLimiterTimeout(LskfIdentifier id) {
        int slot;
        if (id.isSpecialCredential()) {
            if (!android.security.Flags.enableGetLockoutEndTimeForSpecialUserIds()
                    // Prepare to fail-open to a zero response since this response is informative,
                    // instead of throwing an IllegalArgumentException on the next line.
                    || !isSpecialUserId(id.userId)) {
                return Duration.ZERO;
            }
            PersistentData persistentData = getSpecialUserPersistentData(id.userId);
            if (persistentData.type != PersistentData.TYPE_SP_WEAVER) {
                return Duration.ZERO;
            }
            slot = persistentData.userId;
        } else {
            slot = loadWeaverSlot(id.protectorId, id.userId);
        }
        if (slot == INVALID_WEAVER_SLOT) {
            return Duration.ZERO;
        }
        WeaverConnection weaver = getWeaverService();
        if (weaver == null) {
            return Duration.ZERO;
        }
        try {
            long timeout = weaver.getTimeout(slot);
            return Duration.ofMillis(timeout);
        } catch (Exception e) {
            Slogf.w(
                    TAG,
                    "Unable to get timeout of Weaver slot %d: %s. Continuing with zero timeout. UI"
                        + " might show timeout smaller than actual one.",
                    slot,
                    e.getMessage());
            return Duration.ZERO;
        }
    }

    public byte[] loadProfilePassword(int profileUserId, long protectorId) {
        return loadState(PROFILE_PASSWORD_NAME, protectorId, profileUserId);
    }

    /**
     * Writes the profile_pwd file for the given protector. {@link #syncState(int)} must be called
     * afterward.
     */
    private void saveProfilePassword(int profileUserId, long protectorId, byte[] encryptedPassword)
            throws IOException {
        saveState(PROFILE_PASSWORD_NAME, encryptedPassword, protectorId, profileUserId);
    }

    @VisibleForTesting
    void removeProfilePassword(int profileUserId, long protectorId) {
        destroyState(PROFILE_PASSWORD_NAME, protectorId, profileUserId);
    }

    public boolean hasProfilePassword(int profileUserId, long protectorId) {
        byte[] profilePassword = loadProfilePassword(profileUserId, protectorId);
        return profilePassword != null;
    }
}
