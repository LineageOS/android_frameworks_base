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

package com.android.localtransport;

import static com.google.common.truth.Truth.assertThat;

import android.content.ContentResolver;
import android.content.Context;
import android.platform.test.flag.junit.SetFlagsRule;
import android.provider.Settings;
import android.util.KeyValueListParser;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class LocalTransportTest {
    private static final String SETTING = Settings.Secure.BACKUP_LOCAL_TRANSPORT_PARAMETERS;

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private Context mContext;
    private ContentResolver mResolver;
    private String mOriginalSettings;
    private LocalTransportParameters mParameters;
    private LocalTransport mTransport;

    @Before
    public void setUp() throws Exception {
        mContext = InstrumentationRegistry.getInstrumentation().getTargetContext();
        mResolver = mContext.getContentResolver();

        // Adopt shell permissions to modify Secure settings
        InstrumentationRegistry.getInstrumentation().getUiAutomation()
                .adoptShellPermissionIdentity();

        // Backup original settings
        mOriginalSettings = Settings.Secure.getString(mResolver, SETTING);

        // Clear settings for a clean start
        Settings.Secure.putString(mResolver, SETTING, "");

        // Enable the flag for all tests by default
        mSetFlagsRule.enableFlags(Flags.FLAG_ENABLE_LOCAL_TRANSPORT_CONFIGURABLE_QUOTA);

        mParameters = new LocalTransportParameters(
                new android.os.Handler(mContext.getMainLooper()), mResolver);
        mParameters.start();

        mTransport = new LocalTransport(mContext, mParameters);
    }

    @After
    public void tearDown() throws Exception {
        if (mParameters != null) {
            mParameters.stop();
        }

        // Restore original settings
        Settings.Secure.putString(mResolver, SETTING, mOriginalSettings);

        // Drop shell permissions
        InstrumentationRegistry.getInstrumentation().getUiAutomation()
                .dropShellPermissionIdentity();
    }

    @Test
    public void testDefaultQuotas() {
        mParameters.update(new KeyValueListParser(','));

        assertThat(mTransport.getBackupQuota("some.package", false))
                .isEqualTo(5 * 1024 * 1024); // KV default (5MB)
        assertThat(mTransport.getBackupQuota("some.package", true))
                .isEqualTo(25 * 1024 * 1024); // Full default (25MB)
    }

    @Test
    public void testD2dQuota() {
        KeyValueListParser parser = new KeyValueListParser(',');
        parser.setString("is_device_transfer=true");
        mParameters.update(parser);

        assertThat(mTransport.getBackupQuota("some.package", true))
                .isEqualTo(2L * 1024 * 1024 * 1024); // D2D 2GB
    }

    @Test
    public void testCustomKeyValueQuota() {
        KeyValueListParser parser = new KeyValueListParser(',');
        parser.setString("key_value_quota_bytes=1000");
        mParameters.update(parser);

        assertThat(mTransport.getBackupQuota("some.package", false))
                .isEqualTo(1000);
    }

    @Test
    public void testCustomFullBackupQuota() {
        KeyValueListParser parser = new KeyValueListParser(',');
        parser.setString("full_backup_quota_bytes=2000");
        mParameters.update(parser);

        assertThat(mTransport.getBackupQuota("some.package", true))
                .isEqualTo(2000);
    }

    @Test
    public void testCustomFullBackupQuotaOverridesD2d() {
        KeyValueListParser parser = new KeyValueListParser(',');
        parser.setString("is_device_transfer=true,full_backup_quota_bytes=2000");
        mParameters.update(parser);

        assertThat(mTransport.getBackupQuota("some.package", true))
                .isEqualTo(2000);
    }

    @Test
    public void testSettingsIntegration() throws Exception {
        Settings.Secure.putString(mResolver, SETTING,
                "key_value_quota_bytes=1234,"
                + "full_backup_quota_bytes=5678,"
                + "is_device_transfer=true");

        // Wait for the observer to trigger and handler to process
        Thread.sleep(500);

        assertThat(mTransport.getBackupQuota("some.package", false)).isEqualTo(1234);
        assertThat(mTransport.getBackupQuota("some.package", true)).isEqualTo(5678);

        Settings.Secure.putString(mResolver, SETTING, "is_device_transfer=true");
        Thread.sleep(500);
        assertThat(mTransport.getBackupQuota("some.package", true))
                .isEqualTo(2L * 1024 * 1024 * 1024);
    }

    @Test
    public void testQuotaWhenFlagDisabled() {
        mSetFlagsRule.disableFlags(Flags.FLAG_ENABLE_LOCAL_TRANSPORT_CONFIGURABLE_QUOTA);

        // Even if we set D2D or custom quotas, it should return defaults
        KeyValueListParser parser = new KeyValueListParser(',');
        parser.setString(
                "is_device_transfer=true,"
                + "full_backup_quota_bytes=2000,"
                + "key_value_quota_bytes=1000");
        mParameters.update(parser);

        assertThat(mTransport.getBackupQuota("some.package", false))
                .isEqualTo(5 * 1024 * 1024); // Should still be 5MB
        assertThat(mTransport.getBackupQuota("some.package", true))
                .isEqualTo(25 * 1024 * 1024); // Should still be 25MB
    }
}
