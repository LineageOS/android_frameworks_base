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

package com.android.server.backup;


import android.content.ContentResolver;
import android.os.Handler;
import android.os.UserHandle;
import android.provider.Settings;
import android.util.ArrayMap;
import android.util.KeyValueListParser;
import android.util.KeyValueSettingObserver;
import android.util.Slog;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;

import java.util.Map;

/**
 * Configure backup and restore agent timeouts.
 *
 * <p>These timeout parameters are stored in Settings.Global to be configurable flags with P/H. They
 * are represented as a comma-delimited key value list.
 */
public class BackupAgentTimeoutParameters extends KeyValueSettingObserver {
    @VisibleForTesting
    public static final String SETTING = Settings.Global.BACKUP_AGENT_TIMEOUT_PARAMETERS;

    @VisibleForTesting
    public static final String SETTING_KV_BACKUP_AGENT_TIMEOUT_MILLIS =
            "kv_backup_agent_timeout_millis";

    @VisibleForTesting
    public static final String SETTING_FULL_BACKUP_AGENT_TIMEOUT_MILLIS =
            "full_backup_agent_timeout_millis";

    @VisibleForTesting
    public static final String SETTING_SHARED_BACKUP_AGENT_TIMEOUT_MILLIS =
            "shared_backup_agent_timeout_millis";

    @VisibleForTesting
    public static final String SETTING_RESTORE_AGENT_TIMEOUT_MILLIS =
            "restore_agent_timeout_millis";

    @VisibleForTesting
    public static final String SETTING_RESTORE_SYSTEM_AGENT_TIMEOUT_MILLIS =
            "restore_system_agent_timeout_millis";

    @VisibleForTesting
    public static final String SETTING_RESTORE_AGENT_FINISHED_TIMEOUT_MILLIS =
            "restore_agent_finished_timeout_millis";

    @VisibleForTesting
    public static final String SETTING_RESTORE_SESSION_TIMEOUT_MILLIS =
            "restore_session_timeout_millis";

    @VisibleForTesting
    public static final String SETTING_QUOTA_EXCEEDED_TIMEOUT_MILLIS =
            "quota_exceeded_timeout_millis";

    private static final String TAG = "BackupAgentTimeout";

    @VisibleForTesting
    public static final String SETTING_KV_CUSTOM_BACKUP_TIMEOUT_MS_MAP =
            "custom_kv_backup_timeout_ms_map";

    // Default values
    @VisibleForTesting public static final long DEFAULT_KV_BACKUP_AGENT_TIMEOUT_MILLIS = 30 * 1000;

    @VisibleForTesting
    public static final long DEFAULT_FULL_BACKUP_AGENT_TIMEOUT_MILLIS = 5 * 60 * 1000;

    @VisibleForTesting
    public static final long DEFAULT_SHARED_BACKUP_AGENT_TIMEOUT_MILLIS = 30 * 60 * 1000;

    @VisibleForTesting public static final long DEFAULT_RESTORE_AGENT_TIMEOUT_MILLIS = 60 * 1000;

    @VisibleForTesting public static final long DEFAULT_RESTORE_SYSTEM_AGENT_TIMEOUT_MILLIS =
            180 * 1000;

    @VisibleForTesting
    public static final long DEFAULT_RESTORE_AGENT_FINISHED_TIMEOUT_MILLIS = 30 * 1000;

    @VisibleForTesting public static final long DEFAULT_RESTORE_SESSION_TIMEOUT_MILLIS = 60 * 1000;

    @VisibleForTesting
    public static final long DEFAULT_QUOTA_EXCEEDED_TIMEOUT_MILLIS = 3 * 1000;

    @GuardedBy("mLock")
    private long mKvBackupAgentTimeoutMillis;

    @GuardedBy("mLock")
    private final Map<String, Long> mCustomKvTimeoutMap = new ArrayMap<>();

    @GuardedBy("mLock")
    private long mFullBackupAgentTimeoutMillis;

    @GuardedBy("mLock")
    private long mSharedBackupAgentTimeoutMillis;

    @GuardedBy("mLock")
    private long mRestoreAgentTimeoutMillis;

    @GuardedBy("mLock")
    private long mRestoreSystemAgentTimeoutMillis;

    @GuardedBy("mLock")
    private long mRestoreSessionTimeoutMillis;

    @GuardedBy("mLock")
    private long mRestoreAgentFinishedTimeoutMillis;

    @GuardedBy("mLock")
    private long mQuotaExceededTimeoutMillis;

    private final Object mLock = new Object();

    public BackupAgentTimeoutParameters(Handler handler, ContentResolver resolver) {
        super(handler, resolver, Settings.Global.getUriFor(SETTING));
    }

    public String getSettingValue(ContentResolver resolver) {
        return Settings.Global.getString(resolver, SETTING);
    }

    public void update(KeyValueListParser parser) {
        synchronized (mLock) {
            mKvBackupAgentTimeoutMillis =
                    parser.getLong(
                            SETTING_KV_BACKUP_AGENT_TIMEOUT_MILLIS,
                            DEFAULT_KV_BACKUP_AGENT_TIMEOUT_MILLIS);
            mFullBackupAgentTimeoutMillis =
                    parser.getLong(
                            SETTING_FULL_BACKUP_AGENT_TIMEOUT_MILLIS,
                            DEFAULT_FULL_BACKUP_AGENT_TIMEOUT_MILLIS);
            mSharedBackupAgentTimeoutMillis =
                    parser.getLong(
                            SETTING_SHARED_BACKUP_AGENT_TIMEOUT_MILLIS,
                            DEFAULT_SHARED_BACKUP_AGENT_TIMEOUT_MILLIS);
            mRestoreAgentTimeoutMillis =
                    parser.getLong(
                            SETTING_RESTORE_AGENT_TIMEOUT_MILLIS,
                            DEFAULT_RESTORE_AGENT_TIMEOUT_MILLIS);
            mRestoreSystemAgentTimeoutMillis =
                    parser.getLong(
                            SETTING_RESTORE_SYSTEM_AGENT_TIMEOUT_MILLIS,
                            DEFAULT_RESTORE_SYSTEM_AGENT_TIMEOUT_MILLIS);
            mRestoreAgentFinishedTimeoutMillis =
                    parser.getLong(
                            SETTING_RESTORE_AGENT_FINISHED_TIMEOUT_MILLIS,
                            DEFAULT_RESTORE_AGENT_FINISHED_TIMEOUT_MILLIS);
            mRestoreSessionTimeoutMillis =
                    parser.getLong(
                            SETTING_RESTORE_SESSION_TIMEOUT_MILLIS,
                            DEFAULT_RESTORE_SESSION_TIMEOUT_MILLIS);
            mQuotaExceededTimeoutMillis =
                    parser.getLong(
                            SETTING_QUOTA_EXCEEDED_TIMEOUT_MILLIS,
                            DEFAULT_QUOTA_EXCEEDED_TIMEOUT_MILLIS);

            if (Flags.enableCustomKvBackupAgentTimeouts()) {
                String rawMap = parser.getString(SETTING_KV_CUSTOM_BACKUP_TIMEOUT_MS_MAP, "");
                parseCustomKvBackupTimeouts(rawMap);
            } else {
                mCustomKvTimeoutMap.clear();
            }
        }
    }

    @GuardedBy("mLock")
    private void parseCustomKvBackupTimeouts(String rawMap) {
        mCustomKvTimeoutMap.clear();
        // Expected format: com.android.pkg1=60000;com.android.pkg2=120000
        // We use ';' as a delimiter because the outer KeyValueSettingObserver uses ',' as a
        // delimiter to parse the main string.
        KeyValueListParser mapParser = new KeyValueListParser(';');
        try {
            mapParser.setString(rawMap);
            for (int i = 0; i < mapParser.size(); i++) {
                String key = mapParser.keyAt(i);
                long value = mapParser.getLong(key, DEFAULT_KV_BACKUP_AGENT_TIMEOUT_MILLIS);
                mCustomKvTimeoutMap.put(key, value);
            }
        } catch (IllegalArgumentException e) {
            Slog.e(TAG, "Invalid syntax for " + SETTING_KV_CUSTOM_BACKUP_TIMEOUT_MS_MAP, e);
            // Clear map if parsing failed to avoid partial updates.
            mCustomKvTimeoutMap.clear();
        }
    }

    /**
     * Returns the key-value backup agent timeout in milliseconds for the given package.
     *
     * @param packageName Name of the package to get the timeout for.
     * @return key-value backup agent timeout in milliseconds.
     */
    public long getKvBackupAgentTimeoutMillis(String packageName) {
        synchronized (mLock) {
            if (Flags.enableCustomKvBackupAgentTimeouts() && packageName != null) {
                Long customTimeout = mCustomKvTimeoutMap.get(packageName);
                if (customTimeout != null) {
                    Slog.i(TAG, "Using custom KV timeout for " + packageName + ": "
                            + customTimeout);
                    return customTimeout;
                }
            }
            return mKvBackupAgentTimeoutMillis;
        }
    }

    public long getFullBackupAgentTimeoutMillis() {
        synchronized (mLock) {
            return mFullBackupAgentTimeoutMillis;
        }
    }

    public long getSharedBackupAgentTimeoutMillis() {
        synchronized (mLock) {
            return mSharedBackupAgentTimeoutMillis;
        }
    }

    /**
     * @param applicationUid UID of the application for which to get restore timeout
     * @return restore timeout in milliseconds
     */
    public long getRestoreAgentTimeoutMillis(int applicationUid) {
        synchronized (mLock) {
            return UserHandle.isCore(applicationUid) ? mRestoreSystemAgentTimeoutMillis :
                    mRestoreAgentTimeoutMillis;
        }
    }

    public long getRestoreSessionTimeoutMillis() {
        synchronized (mLock) {
            return mRestoreSessionTimeoutMillis;
        }
    }

    public long getRestoreAgentFinishedTimeoutMillis() {
        synchronized (mLock) {
            return mRestoreAgentFinishedTimeoutMillis;
        }
    }

    public long getQuotaExceededTimeoutMillis() {
        synchronized (mLock) {
            return mQuotaExceededTimeoutMillis;
        }
    }
}
