/*
 * Copyright (C) 2018 The Android Open Source Project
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

package com.android.localtransport;

import static com.android.localtransport.LocalTransport.DEBUG;
import static com.android.localtransport.LocalTransport.TAG;

import android.content.ContentResolver;
import android.os.Handler;
import android.provider.Settings;
import android.util.KeyValueListParser;
import android.util.KeyValueSettingObserver;
import android.util.Log;

import java.util.Arrays;
import java.util.List;

public class LocalTransportParameters extends KeyValueSettingObserver {
    private static final String SETTING = Settings.Secure.BACKUP_LOCAL_TRANSPORT_PARAMETERS;
    private static final String KEY_FAKE_ENCRYPTION_FLAG = "fake_encryption_flag";
    private static final String KEY_NON_INCREMENTAL_ONLY = "non_incremental_only";
    private static final String KEY_IS_DEVICE_TRANSFER = "is_device_transfer";
    private static final String KEY_IS_ENCRYPTED = "is_encrypted";
    private static final String KEY_IS_CROSS_PLATFORM_TRANSFER_IOS =
            "is_cross_platform_transfer_ios";
    private static final String KEY_LOG_AGENT_RESULTS = "log_agent_results";
    // This needs to be a list of package names separated by semicolons. For example:
    // "com.package1;com.package2;com.package3". We can't use commas because the base class uses
    // commas to split Key/Value pairs.
    private static final String KEY_NO_RESTRICTED_MODE_PACKAGES = "no_restricted_mode_packages";
    private static final String KEY_KEY_VALUE_QUOTA = "key_value_quota_bytes";
    private static final String KEY_FULL_BACKUP_QUOTA = "full_backup_quota_bytes";

    private boolean mFakeEncryptionFlag;
    private boolean mIsNonIncrementalOnly;
    private boolean mIsDeviceTransfer;
    private boolean mIsEncrypted;
    private boolean mIsCrossPlatformTransferIos;
    private boolean mLogAgentResults;
    private String mNoRestrictedModePackages;
    private long mKeyValueQuotaBytes;
    private long mFullBackupQuotaBytes;

    public LocalTransportParameters(Handler handler, ContentResolver resolver) {
        super(handler, resolver, Settings.Secure.getUriFor(SETTING));
    }

    boolean isFakeEncryptionFlag() {
        return mFakeEncryptionFlag;
    }

    boolean isNonIncrementalOnly() {
        return mIsNonIncrementalOnly;
    }

    boolean isDeviceTransfer() {
        return mIsDeviceTransfer;
    }

    boolean isEncrypted() {
        return mIsEncrypted;
    }

    boolean isCrossPlatformTransferIos() {
        return mIsCrossPlatformTransferIos;
    }

    boolean logAgentResults() {
        return mLogAgentResults;
    }

    long getKeyValueQuotaBytes() {
        return mKeyValueQuotaBytes;
    }

    long getFullBackupQuotaBytes() {
        return mFullBackupQuotaBytes;
    }

    List<String> noRestrictedModePackages() {
        if (mNoRestrictedModePackages == null) {
            return List.of();
        }
        return Arrays.stream(mNoRestrictedModePackages.split(";")).toList();
    }

    public String getSettingValue(ContentResolver resolver) {
        String value = Settings.Secure.getString(resolver, SETTING);
        if (DEBUG) {
            Log.d(TAG, "LocalTransportParameters.getSettingValue(): returning " + value);
        }
        return value;
    }

    public void update(KeyValueListParser parser) {
        mFakeEncryptionFlag = parser.getBoolean(KEY_FAKE_ENCRYPTION_FLAG, /* def= */ false);
        mIsNonIncrementalOnly = parser.getBoolean(KEY_NON_INCREMENTAL_ONLY, /* def= */ false);
        mIsDeviceTransfer = parser.getBoolean(KEY_IS_DEVICE_TRANSFER, /* def= */ false);
        mIsEncrypted = parser.getBoolean(KEY_IS_ENCRYPTED, /* def= */ false);
        mIsCrossPlatformTransferIos =
                parser.getBoolean(KEY_IS_CROSS_PLATFORM_TRANSFER_IOS, /* def= */ false);
        mLogAgentResults = parser.getBoolean(KEY_LOG_AGENT_RESULTS, /* def= */ false);
        mNoRestrictedModePackages = parser.getString(KEY_NO_RESTRICTED_MODE_PACKAGES, /* def */ "");
        mKeyValueQuotaBytes = parser.getLong(KEY_KEY_VALUE_QUOTA, /* def= */ -1);
        mFullBackupQuotaBytes = parser.getLong(KEY_FULL_BACKUP_QUOTA, /* def= */ -1);
    }

    @Override
    public String toString() {
        return "LocalTransportParameters[mFakeEncryptionFlag="
                + mFakeEncryptionFlag
                + ", mIsNonIncrementalOnly="
                + mIsNonIncrementalOnly
                + ", mIsDeviceTransfer="
                + mIsDeviceTransfer
                + ", mIsEncrypted="
                + mIsEncrypted
                + ", mIsCrossPlatformTransferIos="
                + mIsCrossPlatformTransferIos
                + ", mLogAgentResults="
                + mLogAgentResults
                + ", noRestrictedModePackages()="
                + noRestrictedModePackages()
                + ", mKeyValueQuotaBytes="
                + mKeyValueQuotaBytes
                + ", mFullBackupQuotaBytes="
                + mFullBackupQuotaBytes
                + "]";
    }
}
