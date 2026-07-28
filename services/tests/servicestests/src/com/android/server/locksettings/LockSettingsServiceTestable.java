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

import static org.mockito.Mockito.mock;

import android.app.IActivityManager;
import android.app.admin.DevicePolicyManagerInternal;
import android.app.supervision.SupervisionManagerInternal;
import android.content.Context;
import android.content.Intent;
import android.content.pm.UserInfo;
import android.hardware.authsecret.IAuthSecret;
import android.os.Handler;
import android.os.Process;
import android.os.UserHandle;
import android.os.storage.IStorageManager;
import android.security.KeyStoreAuthorization;
import android.service.gatekeeper.IGateKeeperService;

import com.android.server.ServiceThread;
import com.android.server.StorageManagerInternal;
import com.android.server.locksettings.recoverablekeystore.RecoverableKeyStoreManager;
import com.android.server.pm.UserManagerInternal;
import com.android.server.security.authenticationpolicy.SecureLockDeviceServiceInternal;

import java.security.KeyStore;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

public class LockSettingsServiceTestable extends LockSettingsService {

    private static class BroadcastRecord {
        public final Intent intent;
        public final UserHandle userHandle;
        public final String permission;

        BroadcastRecord(Intent intent, UserHandle userHandle, String permission) {
            this.intent = intent;
            this.userHandle = userHandle;
            this.permission = permission;
        }
    }

    private final List<BroadcastRecord> mBroadcastRecords = new ArrayList<>();

    public static class MockInjector extends LockSettingsService.Injector {

        private LockSettingsStorage mLockSettingsStorage;
        private final LockSettingsStrongAuth mStrongAuth;
        private final SynchronizedStrongAuthTracker mStrongAuthTracker;
        private IActivityManager mActivityManager;
        private IStorageManager mStorageManager;
        private StorageManagerInternal mStorageManagerInternal;
        private SyntheticPasswordManager mSpManager;
        private SupervisionManagerInternal mSupervisionManagerInternal;
        private FakeGsiService mGsiService;
        private RecoverableKeyStoreManager mRecoverableKeyStoreManager;
        private SecureLockDeviceServiceInternal mSecureLockDeviceServiceInternal;
        private UserManagerInternal mUserManagerInternal;
        private DevicePolicyManagerInternal mDevicePolicyManagerInternal;
        private Instant mSystemTime;
        private Duration mTimeSinceBoot;
        private KeyStore mKeyStore;
        private KeyStoreAuthorization mKeyStoreAuthorization;
        Runnable mInvalidateLockoutEndTimeCacheMock;
        private Duration mPrevCredValidityPeriodOverride = null;

        public boolean mIsHeadlessSystemUserMode = false;

        public MockInjector(
                Context context,
                LockSettingsStorage storage,
                LockSettingsStrongAuth strongAuth,
                SynchronizedStrongAuthTracker strongAuthTracker,
                IActivityManager activityManager,
                IStorageManager storageManager,
                StorageManagerInternal storageManagerInternal,
                SyntheticPasswordManager spManager,
                SupervisionManagerInternal supervisionManagerInternal,
                FakeGsiService gsiService,
                RecoverableKeyStoreManager recoverableKeyStoreManager,
                UserManagerInternal userManagerInternal,
                DevicePolicyManagerInternal devicePolicyManagerInternal,
                SecureLockDeviceServiceInternal secureLockDeviceServiceInternal,
                KeyStore keyStore,
                KeyStoreAuthorization keyStoreAuthorization,
                Runnable invalidateLockoutEndTimeCacheMock) {
            super(context);
            mLockSettingsStorage = storage;
            mStrongAuth = strongAuth;
            mStrongAuthTracker = strongAuthTracker;
            mActivityManager = activityManager;
            mStorageManager = storageManager;
            mStorageManagerInternal = storageManagerInternal;
            mSpManager = spManager;
            mSupervisionManagerInternal = supervisionManagerInternal;
            mGsiService = gsiService;
            mRecoverableKeyStoreManager = recoverableKeyStoreManager;
            mUserManagerInternal = userManagerInternal;
            mDevicePolicyManagerInternal = devicePolicyManagerInternal;
            mSecureLockDeviceServiceInternal = secureLockDeviceServiceInternal;
            mKeyStore = keyStore;
            mKeyStoreAuthorization = keyStoreAuthorization;
            mInvalidateLockoutEndTimeCacheMock = invalidateLockoutEndTimeCacheMock;
        }

        @Override
        public Handler getHandler(ServiceThread handlerThread) {
            return new Handler(handlerThread.getLooper());
        }

        @Override
        public LockSettingsStorage getStorage() {
            return mLockSettingsStorage;
        }

        @Override
        public LockSettingsStrongAuth getStrongAuth() {
            return mStrongAuth;
        }

        @Override
        public SynchronizedStrongAuthTracker getStrongAuthTracker() {
            return mStrongAuthTracker;
        }

        @Override
        public IActivityManager getActivityManager() {
            return mActivityManager;
        }

        @Override
        public DevicePolicyManagerInternal getDevicePolicyManagerInternal() {
            return mDevicePolicyManagerInternal;
        }

        @Override
        public IStorageManager getStorageManager() {
            return mStorageManager;
        }

        @Override
        public StorageManagerInternal getStorageManagerInternal() {
            return mStorageManagerInternal;
        }

        @Override
        public SyntheticPasswordManager getSyntheticPasswordManager(
                LockSettingsStorage storage, KeyStore keyStore) {
            return mSpManager;
        }

        @Override
        public SecureLockDeviceServiceInternal getSecureLockDeviceServiceInternal() {
            return mSecureLockDeviceServiceInternal;
        }

        @Override
        public UserManagerInternal getUserManagerInternal() {
            return mUserManagerInternal;
        }

        @Override
        public int binderGetCallingUid() {
            return Process.SYSTEM_UID;
        }

        @Override
        public boolean isGsiRunning() {
            return mGsiService.isGsiRunning();
        }

        @Override
        public RecoverableKeyStoreManager getRecoverableKeyStoreManager() {
            return mRecoverableKeyStoreManager;
        }

        @Override
        public KeyStoreAuthorization getKeyStoreAuthorization() {
            return mKeyStoreAuthorization;
        }

        @Override
        public UnifiedProfilePasswordCache getUnifiedProfilePasswordCache(KeyStore ks) {
            return mock(UnifiedProfilePasswordCache.class);
        }

        @Override
        public boolean isHeadlessSystemUserMode() {
            return mIsHeadlessSystemUserMode;
        }

        @Override
        public KeyStore getKeyStore() {
            return mKeyStore;
        }

        void setSystemTime(Instant systemTime) {
            mSystemTime = systemTime;
        }

        @Override
        public Instant getSystemTime() {
            if (mSystemTime != null) {
                return mSystemTime;
            }
            return super.getSystemTime();
        }

        void setTimeSinceBoot(Duration time) {
            mTimeSinceBoot = time;
        }

        @Override
        public Duration getTimeSinceBoot() {
            if (mTimeSinceBoot != null) {
                return mTimeSinceBoot;
            }
            return super.getTimeSinceBoot();
        }

        @Override
        public void invalidateLockoutEndTimeCache() {
            mInvalidateLockoutEndTimeCacheMock.run();
        }

        @Override
        public SupervisionManagerInternal getSupervisionManagerInternal() {
            return mSupervisionManagerInternal;
        }

        public void setPreviousCredentialValidityPeriod(Duration prevCredValidityPeriod) {
            mPrevCredValidityPeriodOverride = prevCredValidityPeriod;
        }

        @Override
        public Duration getPreviousCredentialValidityPeriod() {
            if (mPrevCredValidityPeriodOverride != null) {
                return mPrevCredValidityPeriodOverride;
            }
            return super.getPreviousCredentialValidityPeriod();
        }
    }

    protected LockSettingsServiceTestable(
            LockSettingsService.Injector injector,
            IGateKeeperService gatekeeper,
            IAuthSecret authSecretService) {
        super(injector);
        mGateKeeperService = gatekeeper;
        mAuthSecretService = authSecretService;
    }

    @Override
    void initKeystoreSuperKeys(int userId, SyntheticPassword sp, boolean allowExisting) {
    }

    @Override
    protected boolean isCredentialShareableWithParent(int userId) {
        UserInfo userInfo = mUserManager.getUserInfo(userId);
        return userInfo.isCloneProfile() || userInfo.isManagedProfile();
    }

    void clearAuthSecret() {
        synchronized (mHeadlessAuthSecretLock) {
            mAuthSecret = null;
        }
    }

    @Override
    void sendBroadcast(Intent intent, UserHandle userHandle, String permission) {
        mBroadcastRecords.add(new BroadcastRecord(intent, userHandle, permission));
    }

    private BroadcastRecord getLastBroadcast(String action) {
        for (int i = mBroadcastRecords.size() - 1; i >= 0; i--) {
            BroadcastRecord record = mBroadcastRecords.get(i);
            if (action.equals(record.intent.getAction())) {
                return record;
            }
        }
        return null;
    }


    String getSavedFrpNotificationPermission() {
        BroadcastRecord record = getLastBroadcast(
                Intent.ACTION_MAIN_USER_LOCKSCREEN_KNOWLEDGE_FACTOR_CHANGED);
        return record != null ? record.permission : null;
    }

    UserHandle getSavedFrpNotificationUserHandle() {
        BroadcastRecord record = getLastBroadcast(
                Intent.ACTION_MAIN_USER_LOCKSCREEN_KNOWLEDGE_FACTOR_CHANGED);
        return record != null ? record.userHandle : null;
    }

    Intent getSavedFrpNotificationIntent() {
        BroadcastRecord record = getLastBroadcast(
                Intent.ACTION_MAIN_USER_LOCKSCREEN_KNOWLEDGE_FACTOR_CHANGED);
        return record != null ? record.intent : null;
    }

    void clearRecordedFrpNotificationData() {
        // Clear all broadcasts for simplicity in testing.
        mBroadcastRecords.clear();
    }

    String getSavedUserLockscreenKnowledgeFactorChangedPermission() {
        BroadcastRecord record = getLastBroadcast(
                Intent.ACTION_USER_LOCKSCREEN_KNOWLEDGE_FACTOR_CHANGED);
        return record != null ? record.permission : null;
    }

    UserHandle getSavedUserLockscreenKnowledgeFactorChangedUserHandle() {
        BroadcastRecord record = getLastBroadcast(
                Intent.ACTION_USER_LOCKSCREEN_KNOWLEDGE_FACTOR_CHANGED);
        return record != null ? record.userHandle : null;
    }

    Intent getSavedUserLockscreenKnowledgeFactorChangedIntent() {
        BroadcastRecord record = getLastBroadcast(
                Intent.ACTION_USER_LOCKSCREEN_KNOWLEDGE_FACTOR_CHANGED);
        return record != null ? record.intent : null;
    }

    void clearRecordedLockCredentialChangedData() {
        // Clear all broadcasts for simplicity in testing.
        mBroadcastRecords.clear();
    }
}
