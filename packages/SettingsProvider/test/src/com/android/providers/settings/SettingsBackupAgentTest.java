/*
 * Copyright (C) 2019 The Android Open Source Project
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

package com.android.providers.settings;

import static com.android.providers.settings.SettingsBackupRestoreKeys.KEY_PLATFORM_MANAGED_SIM_PINS;
import static com.android.providers.settings.SettingsBackupRestoreKeys.KEY_SIM_SPECIFIC_SETTINGS_2;
import static com.android.providers.settings.SettingsBackupRestoreKeys.KEY_SOFTAP_CONFIG;
import static com.android.providers.settings.SettingsBackupRestoreKeys.KEY_WIFI_NEW_CONFIG;
import static com.android.providers.settings.Flags.FLAG_ENABLE_RESTORING_PRESERVED_SETTINGS_IN_RESTORE_ANYTIME;
import static com.android.providers.settings.SettingsBackupRestoreKeys.KEY_WIFI_SETTINGS_BACKUP_DATA;

import static junit.framework.Assert.assertEquals;
import static junit.framework.Assert.assertFalse;
import static junit.framework.Assert.assertNotNull;
import static junit.framework.Assert.assertNull;
import static junit.framework.Assert.assertTrue;

import static org.junit.Assert.assertArrayEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

import android.app.backup.BackupAnnotations.BackupDestination;
import android.app.backup.BackupAnnotations.OperationType;
import android.app.backup.BackupDataInput;
import android.app.backup.BackupDataOutput;
import android.app.backup.BackupRestoreEventLogger.DataTypeResult;
import android.compat.testing.PlatformCompatChangeRule;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.net.wifi.SoftApConfiguration;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.os.UserHandle;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.provider.Settings;
import android.provider.settings.validators.SettingsValidators;
import android.provider.settings.validators.Validator;
import android.security.Flags;
import android.telephony.SubscriptionManager;
import android.test.mock.MockContentProvider;
import android.test.mock.MockContentResolver;
import android.text.ShowSecretsSetting;

import androidx.annotation.NonNull;
import androidx.test.runner.AndroidJUnit4;

import libcore.junit.util.compat.CoreCompatChangeRule.EnableCompatChanges;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

/**
 * Tests for the SettingsHelperTest
 * Usage: atest SettingsProviderTest:SettingsBackupAgentTest
 */
@RunWith(AndroidJUnit4.class)
public class SettingsBackupAgentTest extends BaseSettingsProviderTest {
    private static final Uri TEST_URI = Uri.EMPTY;
    private static final String TEST_DISPLAY_DENSITY_FORCED = "123";
    private static final String OVERRIDDEN_TEST_SETTING = "overridden_setting";
    private static final String PRESERVED_TEST_SETTING = "preserved_setting";
    private static final Map<String, String> DEVICE_SPECIFIC_TEST_VALUES = new HashMap<>();
    private static final Map<String, String> TEST_VALUES = new HashMap<>();
    private static final Map<String, Validator> TEST_VALUES_VALIDATORS = new HashMap<>();
    private static final String TEST_KEY = "test_key";
    private static final String TEST_VALUE = "test_value";
    private static final String ERROR_COULD_NOT_READ_ENTITY = "could_not_read_entity";
    private static final String ERROR_SKIPPED_BY_SYSTEM = "skipped_by_system";
    private static final String ERROR_SKIPPED_BY_BLOCKLIST =
        "skipped_by_dynamic_blocklist";
    private static final String ERROR_SKIPPED_PRESERVED = "skipped_preserved";
    private static final String ERROR_DID_NOT_PASS_VALIDATION = "did_not_pass_validation";
    private static final String KEY_SYSTEM = "system";
    private static final String KEY_SECURE = "secure";
    private static final String KEY_GLOBAL = "global";

    static {
        DEVICE_SPECIFIC_TEST_VALUES.put(Settings.Secure.DISPLAY_DENSITY_FORCED,
                TEST_DISPLAY_DENSITY_FORCED);

        TEST_VALUES.put(OVERRIDDEN_TEST_SETTING, "123");
        TEST_VALUES.put(PRESERVED_TEST_SETTING, "124");

        TEST_VALUES_VALIDATORS.put(OVERRIDDEN_TEST_SETTING,
                SettingsValidators.ANY_STRING_VALIDATOR);
        TEST_VALUES_VALIDATORS.put(PRESERVED_TEST_SETTING, SettingsValidators.ANY_STRING_VALIDATOR);
    }

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();
    @Rule
    public final MockitoRule mockito = MockitoJUnit.rule();

    @Rule
    public final PlatformCompatChangeRule mPlatformCompatChangeRule =
            new PlatformCompatChangeRule();

    @Mock private BackupDataInput mBackupDataInput;
    @Mock private BackupDataOutput mBackupDataOutput;
    @Mock private static WifiManager mWifiManager;
    @Mock private static SubscriptionManager mSubscriptionManager;

    private TestFriendlySettingsBackupAgent mAgentUnderTest;
    private Context mContext;

    @Override
    @Before
    public void setUp() {
        super.setUp();
        mContext = new ContextWithMockContentResolver(getContext());

        mAgentUnderTest = new TestFriendlySettingsBackupAgent();
        mAgentUnderTest.attach(mContext);
    }

    @Test
    public void testRoundTripDeviceSpecificSettings() throws IOException {
        mAgentUnderTest.onCreate(
            UserHandle.SYSTEM, BackupDestination.CLOUD, OperationType.RESTORE);
        TestSettingsHelper helper = new TestSettingsHelper(mContext);
        mAgentUnderTest.mSettingsHelper = helper;

        byte[] settingsBackup = mAgentUnderTest.getDeviceSpecificConfiguration();

        assertEquals(
                "Not all values backed up.",
                DEVICE_SPECIFIC_TEST_VALUES.keySet(),
                helper.mReadEntries);

        mAgentUnderTest.restoreDeviceSpecificConfig(
                settingsBackup,
                R.array.restore_blocked_device_specific_settings,
                Collections.emptySet(),
                Collections.emptySet());

        assertEquals(
                "Not all values were restored.",
                DEVICE_SPECIFIC_TEST_VALUES,
                helper.mWrittenValues);
    }

    @Test
    public void testRoundTripDeviceSpecificSettingsWithBlock() throws IOException {
        mAgentUnderTest.onCreate(
            UserHandle.SYSTEM, BackupDestination.CLOUD, OperationType.RESTORE);
        TestSettingsHelper helper = new TestSettingsHelper(mContext);
        mAgentUnderTest.mSettingsHelper = helper;

        byte[] settingsBackup = mAgentUnderTest.getDeviceSpecificConfiguration();

        assertEquals(
                "Not all values backed up.",
                DEVICE_SPECIFIC_TEST_VALUES.keySet(),
                helper.mReadEntries);
        mAgentUnderTest.setBlockedSettings(DEVICE_SPECIFIC_TEST_VALUES.keySet().toArray(new String[0]));

        mAgentUnderTest.restoreDeviceSpecificConfig(
                settingsBackup,
                R.array.restore_blocked_device_specific_settings,
                Collections.emptySet(),
                Collections.emptySet());

        assertTrue("Not all values were blocked.", helper.mWrittenValues.isEmpty());
    }

    @Test
    public void testGeneratedHeaderMatchesCurrentDevice() throws IOException {
        mAgentUnderTest.mSettingsHelper = new TestSettingsHelper(mContext);

        byte[] header = generateUncorruptedHeader();

        AtomicInteger pos = new AtomicInteger(0);
        assertTrue(
                "Generated header is not correct for device.",
                mAgentUnderTest.isSourceAcceptable(header, pos));
    }

    @Test
    public void testTestHeaderGeneratorIsAccurate() throws IOException {
        byte[] classGeneratedHeader = generateUncorruptedHeader();
        byte[] testGeneratedHeader = generateCorruptedHeader(false, false, false);

        assertArrayEquals(
                "Difference in header generation", classGeneratedHeader, testGeneratedHeader);
    }

    @Test
    public void testNewerHeaderVersionFailsMatch() throws IOException {
        byte[] header = generateCorruptedHeader(true, false, false);

        AtomicInteger pos = new AtomicInteger(0);
        assertFalse(
                "Newer header does not fail match",
                mAgentUnderTest.isSourceAcceptable(header, pos));
    }

    @Test
    public void testWrongManufacturerFailsMatch() throws IOException {
        byte[] header = generateCorruptedHeader(false, true, false);

        AtomicInteger pos = new AtomicInteger(0);
        assertFalse(
                "Wrong manufacturer does not fail match",
                mAgentUnderTest.isSourceAcceptable(header, pos));
    }

    @Test
    public void testWrongProductFailsMatch() throws IOException {
        byte[] header = generateCorruptedHeader(false, false, true);

        AtomicInteger pos = new AtomicInteger(0);
        assertFalse(
                "Wrong product does not fail match",
                mAgentUnderTest.isSourceAcceptable(header, pos));
    }

    @Test
    public void checkAcceptTestFailingBlockRestore() {
        mAgentUnderTest.setForcedDeviceInfoRestoreAcceptability(false);
        byte[] data = new byte[0];

        assertFalse(
                "Blocking isSourceAcceptable did not stop restore",
                mAgentUnderTest.restoreDeviceSpecificConfig(
                        data,
                        R.array.restore_blocked_device_specific_settings,
                        Collections.emptySet(),
                        Collections.emptySet()));
    }

    @Test
    public void testOnRestore_preservedSettingsAreNotRestored() {
        SettingsBackupAgent.SettingsBackupAllowlist allowlist =
                new SettingsBackupAgent.SettingsBackupAllowlist(
                        new String[] { OVERRIDDEN_TEST_SETTING, PRESERVED_TEST_SETTING },
                        TEST_VALUES_VALIDATORS);
        mAgentUnderTest.onCreate(
                UserHandle.SYSTEM, BackupDestination.CLOUD, OperationType.RESTORE);
        mAgentUnderTest.setSettingsAllowlist(allowlist);
        mAgentUnderTest.setBlockedSettings();
        TestSettingsHelper settingsHelper = new TestSettingsHelper(mContext);
        mAgentUnderTest.mSettingsHelper = settingsHelper;

        byte[] backupData = generateBackupData(TEST_VALUES);
        mAgentUnderTest.restoreSettings(
            backupData,
            /* pos */ 0,
            backupData.length,
            TEST_URI,
            null,
            null,
            null,
            /* blockedSettingsArrayId */ 0,
            Collections.emptySet(),
            new HashSet<>(Collections
                              .singletonList(
                                  SettingsBackupAgent
                                      .getQualifiedKeyForSetting(
                                          PRESERVED_TEST_SETTING, TEST_URI))),
            TEST_KEY);

        assertTrue(settingsHelper.mWrittenValues.containsKey(OVERRIDDEN_TEST_SETTING));
        assertFalse(settingsHelper.mWrittenValues.containsKey(PRESERVED_TEST_SETTING));
    }

    @Test
    public void testOnRestore_bluetoothOnRestoredOnNonWearablesOnly() {
        TestSettingsHelper settingsHelper = new TestSettingsHelper(mContext);
        mAgentUnderTest.mSettingsHelper = settingsHelper;

        restoreGlobalSettings(generateBackupData(Map.of(Settings.Global.BLUETOOTH_ON, "0")));

        var isWatch = mContext.getPackageManager().hasSystemFeature(PackageManager.FEATURE_WATCH);
        if (isWatch) {
            assertFalse(settingsHelper.mWrittenValues.containsKey(Settings.Global.BLUETOOTH_ON));
        } else {
            assertEquals("0", settingsHelper.mWrittenValues.get(Settings.Global.BLUETOOTH_ON));
        }
    }

    @Test
    public void testFindClosestAllowedFontScale() {
        final String[] availableFontScales = new String[]{"0.5", "0.9", "1.0", "1.1", "1.5"};
        final Function<String, String> testedMethod =
                (value) -> SettingsBackupAgent.findClosestAllowedFontScale(value,
                        availableFontScales);

        // Any allowed value needs to be preserved.
        assertEquals("0.5", testedMethod.apply("0.5"));
        assertEquals("0.9", testedMethod.apply("0.9"));
        assertEquals("1.0", testedMethod.apply("1.0"));
        assertEquals("1.1", testedMethod.apply("1.1"));
        assertEquals("1.5", testedMethod.apply("1.5"));

        // When the current value is not one of the available, the first larger is returned
        assertEquals("0.5", testedMethod.apply("0.3"));
        assertEquals("0.9", testedMethod.apply("0.8"));
        assertEquals("1.1", testedMethod.apply("1.05"));
        assertEquals("1.5", testedMethod.apply("1.2"));

        // When the current value is larger than the only one available, the largest allowed
        // is returned.
        assertEquals("1.5", testedMethod.apply("1.8"));
    }

    @Test
    public void testFindEqualOrNextLargestTextCursorBlinkInterval() {
        final Function<String, String> testedMethod =
                getFindEqualOrNextLargestTextCursorBlinkInterval();

        // Any allowed value needs to be preserved.
        assertEquals("0", testedMethod.apply("0"));
        assertEquals("333", testedMethod.apply("333"));
        assertEquals("385", testedMethod.apply("385"));
        assertEquals("500", testedMethod.apply("500"));
        assertEquals("625", testedMethod.apply("625"));
        assertEquals("1000", testedMethod.apply("1000"));

        // When the current value is not one of the available, the next largest is returned.
        assertEquals("0", testedMethod.apply("-1"));
        assertEquals("333", testedMethod.apply("5"));
        assertEquals("385", testedMethod.apply("370"));
        assertEquals("500", testedMethod.apply("490"));
        assertEquals("625", testedMethod.apply("600"));
        assertEquals("1000", testedMethod.apply("900"));

        // When the current value is larger than the only one available, the largest allowed
        // is returned.
        assertEquals("1000", testedMethod.apply("1333"));
    }

    @Test
    public void testFindEqualOrNextLargestTextCursorBlinkInterval_numberFormatException() {
        final Function<String, String> testedMethod =
                getFindEqualOrNextLargestTextCursorBlinkInterval();

        // A string with no integer should return the default value.
        assertEquals("500", testedMethod.apply("test"));
    }

    @NonNull
    private Function<String, String> getFindEqualOrNextLargestTextCursorBlinkInterval() {
        Resources resources = getContext().getResources();
        return (value) -> SettingsBackupAgent.findEqualOrNextLargestTextCursorBlinkInterval(value,
                resources.getIntArray(
                        com.android.internal.R.array
                                .accessibility_text_cursor_blink_intervals),
                resources.getInteger(
                        com.android.internal.R.integer
                                .no_blink_accessibility_text_cursor_blink_interval_ms),
                resources.getInteger(
                        com.android.internal.R.integer
                                .def_accessibility_text_cursor_blink_interval_ms));
    }

    @Test
    public void testOnRestore_minContrastLevelIsRestoredToZero() {
        mAgentUnderTest = new TestFriendlySettingsBackupAgent() {
            @Override
            protected Set<String> getBlockedSettings(int blockedSettingsArrayId) {
                return new HashSet<>();
            }
        };
        mAgentUnderTest.attach(mContext);

        TestSettingsHelper settingsHelper = new TestSettingsHelper(mContext);
        mAgentUnderTest.mSettingsHelper = settingsHelper;

        String contrastLevelValue = "-1.0";
        Map<String, String> settingsToRestore = Map.of(Settings.Secure.CONTRAST_LEVEL,
                contrastLevelValue);

        byte[] backupData = generateBackupData(settingsToRestore);
        mAgentUnderTest.restoreSettings(
                backupData,
                /* pos */ 0,
                backupData.length,
                Settings.Secure.CONTENT_URI,
                null,
                null,
                null,
                /* blockedSettingsArrayId */ 0,
                Collections.emptySet(),
                Collections.emptySet(),
                KEY_SECURE);

        // Check that the contrast level has been restored.
        assertTrue(settingsHelper.mWrittenValues.containsKey(Settings.Secure.CONTRAST_LEVEL));

        String restoredContrastLevel = settingsHelper.mWrittenValues.get(
                Settings.Secure.CONTRAST_LEVEL);

        float restoredFloat = Float.parseFloat(restoredContrastLevel);
        assertEquals(0.0f, restoredFloat, 0.001f);
    }

    @Test
    public void
        writeDataForKey_numberOfSettingsPerKeyContainsKey_dataWriteSucceeds_logsSuccessMetrics()
            throws IOException {
        when(mBackupDataOutput.writeEntityHeader(anyString(), anyInt())).thenReturn(0);
        when(mBackupDataOutput.writeEntityData(any(byte[].class), anyInt())).thenReturn(0);
        mAgentUnderTest.onCreate(
            UserHandle.SYSTEM, BackupDestination.CLOUD, OperationType.BACKUP);
        mAgentUnderTest.setNumberOfSettingsPerKey(TEST_KEY, 1);

        mAgentUnderTest.writeDataForKey(
            TEST_KEY, TEST_VALUE.getBytes(), mBackupDataOutput);

        DataTypeResult loggingResult =
            getLoggingResultForDatatype(TEST_KEY, mAgentUnderTest);
        assertNotNull(loggingResult);
        assertEquals(loggingResult.getSuccessCount(), 1);
    }

    @Test
    public void
        writeDataForKey_numberOfSettingsPerKeyContainsKey_writeEntityHeaderFails_logsFailureMetrics()
            throws IOException {
        when(mBackupDataOutput.writeEntityHeader(anyString(), anyInt())).thenThrow(new IOException());
        when(mBackupDataOutput.writeEntityData(any(byte[].class), anyInt())).thenReturn(0);
        mAgentUnderTest.onCreate(
            UserHandle.SYSTEM, BackupDestination.CLOUD, OperationType.BACKUP);
        mAgentUnderTest.setNumberOfSettingsPerKey(TEST_KEY, 1);

        mAgentUnderTest.writeDataForKey(
            TEST_KEY, TEST_VALUE.getBytes(), mBackupDataOutput);

        DataTypeResult loggingResult =
            getLoggingResultForDatatype(TEST_KEY, mAgentUnderTest);
        assertNotNull(loggingResult);
        assertEquals(loggingResult.getFailCount(), 1);
    }

    @Test
    public void
        writeDataForKey_numberOfSettingsPerKeyContainsKey_writeEntityDataFails_logsFailureMetrics()
            throws IOException {
        when(mBackupDataOutput.writeEntityHeader(anyString(), anyInt())).thenReturn(0);
        when(mBackupDataOutput.writeEntityData(any(byte[].class), anyInt())).thenThrow(new IOException());
        mAgentUnderTest.onCreate(
            UserHandle.SYSTEM, BackupDestination.CLOUD, OperationType.BACKUP);
        mAgentUnderTest.setNumberOfSettingsPerKey(TEST_KEY, 1);

        mAgentUnderTest.writeDataForKey(
            TEST_KEY, TEST_VALUE.getBytes(), mBackupDataOutput);

        DataTypeResult loggingResult =
            getLoggingResultForDatatype(TEST_KEY, mAgentUnderTest);
        assertNotNull(loggingResult);
        assertEquals(loggingResult.getFailCount(), 1);
    }

    @Test
    public void writeDataForKey_numberOfSettingsPerKeyDoesNotContainKey_doesNotLogMetrics()
        throws IOException {
        when(mBackupDataOutput.writeEntityHeader(anyString(), anyInt())).thenReturn(0);
        when(mBackupDataOutput.writeEntityData(any(byte[].class), anyInt())).thenReturn(0);
        mAgentUnderTest.onCreate(
            UserHandle.SYSTEM, BackupDestination.CLOUD, OperationType.BACKUP);

        mAgentUnderTest.writeDataForKey(
            TEST_KEY, TEST_VALUE.getBytes(), mBackupDataOutput);

        assertNull(getLoggingResultForDatatype(TEST_KEY, mAgentUnderTest));
    }

    @Test
    public void restoreSettings_readEntityDataFails_failureIsLogged()
        throws IOException {
        when(mBackupDataInput.readEntityData(any(byte[].class), anyInt(), anyInt()))
            .thenThrow(new IOException());
        mAgentUnderTest.onCreate(
            UserHandle.SYSTEM, BackupDestination.CLOUD, OperationType.RESTORE);

        mAgentUnderTest.restoreSettings(
            mBackupDataInput,
            TEST_URI,
            /* movedToGlobal= */ null,
            /* movedToSecure= */ null,
            /* movedToSystem= */ null,
            /* blockedSettingsArrayId= */ 0,
            /* dynamicBlockList= */ Collections.emptySet(),
            /* settingsToPreserve= */ Collections.emptySet(),
            TEST_KEY);

        DataTypeResult loggingResult =
            getLoggingResultForDatatype(TEST_KEY, mAgentUnderTest);
        assertNotNull(loggingResult);
        assertEquals(loggingResult.getFailCount(), 1);
        assertTrue(loggingResult.getErrors().containsKey(ERROR_COULD_NOT_READ_ENTITY));
    }

    @Test
    public void restoreSettings_settingIsSkippedBySystem_failureIsLogged() {
        mAgentUnderTest.onCreate(
            UserHandle.SYSTEM, BackupDestination.CLOUD, OperationType.RESTORE);
        String[] settingBlockedBySystem = new String[] {OVERRIDDEN_TEST_SETTING};
        SettingsBackupAgent.SettingsBackupAllowlist allowlist =
                new SettingsBackupAgent.SettingsBackupAllowlist(
                        settingBlockedBySystem,
                        TEST_VALUES_VALIDATORS);
        mAgentUnderTest.setSettingsAllowlist(allowlist);
        mAgentUnderTest.setBlockedSettings(settingBlockedBySystem);
        TestSettingsHelper settingsHelper = new TestSettingsHelper(mContext);
        mAgentUnderTest.mSettingsHelper = settingsHelper;

        byte[] backupData = generateBackupData(TEST_VALUES);
        mAgentUnderTest
            .restoreSettings(
                backupData,
                /* pos= */ 0,
                backupData.length,
                TEST_URI,
                /* movedToGlobal= */ null,
                /* movedToSecure= */ null,
                /* movedToSystem= */ null,
                /* blockedSettingsArrayId= */ 0,
                /* dynamicBlockList= */ Collections.emptySet(),
                /* settingsToPreserve= */ Collections.emptySet(),
                TEST_KEY);

        DataTypeResult loggingResult =
            getLoggingResultForDatatype(TEST_KEY, mAgentUnderTest);
        assertNotNull(loggingResult);
        assertEquals(loggingResult.getFailCount(), 1);
        assertTrue(loggingResult.getErrors().containsKey(ERROR_SKIPPED_BY_SYSTEM));
    }

    @Test
    public void restoreSettings_settingIsSkippedByBlockList_failureIsLogged() {
        mAgentUnderTest.onCreate(
            UserHandle.SYSTEM, BackupDestination.CLOUD, OperationType.RESTORE);
        SettingsBackupAgent.SettingsBackupAllowlist allowlist =
                new SettingsBackupAgent.SettingsBackupAllowlist(
                        new String[] {OVERRIDDEN_TEST_SETTING},
                        TEST_VALUES_VALIDATORS);
        mAgentUnderTest.setSettingsAllowlist(allowlist);
        mAgentUnderTest.setBlockedSettings();
        TestSettingsHelper settingsHelper = new TestSettingsHelper(mContext);
        mAgentUnderTest.mSettingsHelper = settingsHelper;
        Set<String> dynamicBlockList =
            Set.of(Uri.withAppendedPath(TEST_URI, OVERRIDDEN_TEST_SETTING).toString());

        byte[] backupData = generateBackupData(TEST_VALUES);
        mAgentUnderTest
            .restoreSettings(
                backupData,
                /* pos= */ 0,
                backupData.length,
                TEST_URI,
                /* movedToGlobal= */ null,
                /* movedToSecure= */ null,
                /* movedToSystem= */ null,
                /* blockedSettingsArrayId= */ 0,
                dynamicBlockList,
                /* settingsToPreserve= */ Collections.emptySet(),
                TEST_KEY);

        DataTypeResult loggingResult =
            getLoggingResultForDatatype(TEST_KEY, mAgentUnderTest);
        assertNotNull(loggingResult);
        assertEquals(loggingResult.getFailCount(), 1);
        assertTrue(loggingResult.getErrors().containsKey(ERROR_SKIPPED_BY_BLOCKLIST));
    }

    @Test
    public void restoreSettings_settingIsPreserved_failureIsLogged() {
        mAgentUnderTest.onCreate(
            UserHandle.SYSTEM, BackupDestination.CLOUD, OperationType.RESTORE);
        SettingsBackupAgent.SettingsBackupAllowlist allowlist =
                new SettingsBackupAgent.SettingsBackupAllowlist(
                        new String[] {OVERRIDDEN_TEST_SETTING},
                        TEST_VALUES_VALIDATORS);
        mAgentUnderTest.setSettingsAllowlist(allowlist);
        mAgentUnderTest.setBlockedSettings();
        TestSettingsHelper settingsHelper = new TestSettingsHelper(mContext);
        mAgentUnderTest.mSettingsHelper = settingsHelper;
        Set<String> preservedSettings =
            Set.of(Uri.withAppendedPath(TEST_URI, OVERRIDDEN_TEST_SETTING).toString());

        byte[] backupData = generateBackupData(TEST_VALUES);
        mAgentUnderTest
            .restoreSettings(
                backupData,
                /* pos= */ 0,
                backupData.length,
                TEST_URI,
                /* movedToGlobal= */ null,
                /* movedToSecure= */ null,
                /* movedToSystem= */ null,
                /* blockedSettingsArrayId= */ 0,
                /* dynamicBlockList = */ Collections.emptySet(),
                preservedSettings,
                TEST_KEY);

        DataTypeResult loggingResult =
            getLoggingResultForDatatype(TEST_KEY, mAgentUnderTest);
        assertNotNull(loggingResult);
        assertEquals(loggingResult.getFailCount(), 1);
        assertTrue(loggingResult.getErrors().containsKey(ERROR_SKIPPED_PRESERVED));
    }

    @Test
    @EnableFlags(FLAG_ENABLE_RESTORING_PRESERVED_SETTINGS_IN_RESTORE_ANYTIME)
    public void restoreSettings_settingIsPreserved_restoreAnytime_settingIsRestored() {
        // Simulate a "Restore Anytime" scenario
        ((ContextWithMockContentResolver) mContext).mockContentProvider.mOverrideValues.put(
                Settings.Global.DEVICE_PROVISIONED, "1");

        mAgentUnderTest.onCreate(UserHandle.SYSTEM, BackupDestination.CLOUD, OperationType.RESTORE);
        mAgentUnderTest.mSettingsHelper = new TestSettingsHelper(mContext);

        SettingsBackupAgent.SettingsBackupAllowlist allowlist =
                new SettingsBackupAgent.SettingsBackupAllowlist(
                        new String[] { OVERRIDDEN_TEST_SETTING },
                        TEST_VALUES_VALIDATORS);
        mAgentUnderTest.setSettingsAllowlist(allowlist);
        mAgentUnderTest.setBlockedSettings();

        String preservedSettingKey =
                Uri.withAppendedPath(TEST_URI, OVERRIDDEN_TEST_SETTING).toString();
        Set<String> preservedSettings = Set.of(preservedSettingKey);
        byte[] backupData = generateBackupData(TEST_VALUES);

        mAgentUnderTest.restoreSettings(
                backupData,
                /* pos= */ 0,
                backupData.length,
                TEST_URI,
                /* movedToGlobal= */ null,
                /* movedToSecure= */ null,
                /* movedToSystem= */ null,
                /* blockedSettingsArrayId= */ 0,
                /* dynamicBlockList= */ Collections.emptySet(),
                /* settingsToPreserve= */ preservedSettings,
                TEST_KEY);

        assertNull("No failure metrics should be logged because the setting was restored.",
                getLoggingResultForDatatype(TEST_KEY, mAgentUnderTest));
        TestSettingsHelper testSettingsHelper =
                (TestSettingsHelper) mAgentUnderTest.mSettingsHelper;
        assertEquals("The overridden preserved setting should be restored during restore anytime.",
                "123", testSettingsHelper.mWrittenValues.get(OVERRIDDEN_TEST_SETTING));
        assertEquals("Only one setting should be restored since the allowlist is restricted.",
                1, testSettingsHelper.mWrittenValues.size());
    }

    @Test
    @EnableFlags(FLAG_ENABLE_RESTORING_PRESERVED_SETTINGS_IN_RESTORE_ANYTIME)
    public void restoreSettings_navigationModeIsPreserved_restoreAnytime_settingIsRestored() {
        // Simulate a "Restore Anytime" scenario
        ((ContextWithMockContentResolver) mContext).mockContentProvider.mOverrideValues.put(
                Settings.Global.DEVICE_PROVISIONED, "1");

        mAgentUnderTest.onCreate(UserHandle.SYSTEM, BackupDestination.CLOUD, OperationType.RESTORE);
        mAgentUnderTest.mSettingsHelper = new TestSettingsHelper(mContext);

        Map<String, Validator> validators = Map.of(Settings.Secure.NAVIGATION_MODE,
                SettingsValidators.ANY_STRING_VALIDATOR);
        SettingsBackupAgent.SettingsBackupAllowlist allowlist =
                new SettingsBackupAgent.SettingsBackupAllowlist(
                        new String[] { Settings.Secure.NAVIGATION_MODE },
                        validators);
        mAgentUnderTest.setSettingsAllowlist(allowlist);
        mAgentUnderTest.setBlockedSettings();

        String preservedSettingKey =
                Uri.withAppendedPath(Settings.Secure.CONTENT_URI,
                        Settings.Secure.NAVIGATION_MODE).toString();
        Set<String> preservedSettings = Set.of(preservedSettingKey);
        byte[] backupData = generateBackupData(Map.of(Settings.Secure.NAVIGATION_MODE, "123"));

        mAgentUnderTest.restoreSettings(
                backupData,
                /* pos= */ 0,
                backupData.length,
                Settings.Secure.CONTENT_URI,
                /* movedToGlobal= */ null,
                /* movedToSecure= */ null,
                /* movedToSystem= */ null,
                /* blockedSettingsArrayId= */ 0,
                /* dynamicBlockList= */ Collections.emptySet(),
                /* settingsToPreserve= */ preservedSettings,
                TEST_KEY);

        assertNull("No failure metrics should be logged because the setting was restored.",
                getLoggingResultForDatatype(TEST_KEY, mAgentUnderTest));
        TestSettingsHelper testSettingsHelper =
                (TestSettingsHelper) mAgentUnderTest.mSettingsHelper;
        assertEquals("The overridden preserved setting should be restored during restore anytime.",
                "123", testSettingsHelper.mWrittenValues.get(Settings.Secure.NAVIGATION_MODE));
        assertEquals("Only one setting should be restored since the allowlist is restricted.",
                1, testSettingsHelper.mWrittenValues.size());
        DeviceSpecificInfoMockContentProvider provider =
                ((ContextWithMockContentResolver) mContext).mockContentProvider;
        assertEquals("123", provider.mInsertedValues.get(Settings.Secure.NAVIGATION_MODE_RESTORE));
    }

    @Test
    @DisableFlags(FLAG_ENABLE_RESTORING_PRESERVED_SETTINGS_IN_RESTORE_ANYTIME)
    public void restoreSettings_settingIsPreserved_restoreAnytime_flagDisabled_skipped() {
        // Simulate a "Restore Anytime" scenario
        ((ContextWithMockContentResolver) mContext).mockContentProvider.mOverrideValues.put(
                Settings.Global.DEVICE_PROVISIONED, "1");

        mAgentUnderTest.onCreate(UserHandle.SYSTEM, BackupDestination.CLOUD, OperationType.RESTORE);
        mAgentUnderTest.mSettingsHelper = new TestSettingsHelper(mContext);

        SettingsBackupAgent.SettingsBackupAllowlist allowlist =
                new SettingsBackupAgent.SettingsBackupAllowlist(
                        new String[] { OVERRIDDEN_TEST_SETTING },
                        TEST_VALUES_VALIDATORS);
        mAgentUnderTest.setSettingsAllowlist(allowlist);
        mAgentUnderTest.setBlockedSettings();

        String preservedSettingKey =
                Uri.withAppendedPath(TEST_URI, OVERRIDDEN_TEST_SETTING).toString();
        Set<String> preservedSettings = Set.of(preservedSettingKey);
        byte[] backupData = generateBackupData(TEST_VALUES);

        mAgentUnderTest.restoreSettings(
                backupData,
                /* pos= */ 0,
                backupData.length,
                TEST_URI,
                /* movedToGlobal= */ null,
                /* movedToSecure= */ null,
                /* movedToSystem= */ null,
                /* blockedSettingsArrayId= */ 0,
                /* dynamicBlockList= */ Collections.emptySet(),
                /* settingsToPreserve= */ preservedSettings,
                TEST_KEY);

        DataTypeResult loggingResult =
                getLoggingResultForDatatype(TEST_KEY, mAgentUnderTest);
        assertNotNull(loggingResult);
        assertEquals(1, loggingResult.getFailCount());
        assertTrue(loggingResult.getErrors().containsKey(ERROR_SKIPPED_PRESERVED));
        TestSettingsHelper testSettingsHelper =
                (TestSettingsHelper) mAgentUnderTest.mSettingsHelper;
        assertFalse(testSettingsHelper.mWrittenValues.containsKey(OVERRIDDEN_TEST_SETTING));
    }

    @Test
    @DisableFlags(FLAG_ENABLE_RESTORING_PRESERVED_SETTINGS_IN_RESTORE_ANYTIME)
    public void restoreSettings_navigationModeIsPreserved_restoreAnytime_flagDisabled_skipped() {
        // Simulate a "Restore Anytime" scenario
        ((ContextWithMockContentResolver) mContext).mockContentProvider.mOverrideValues.put(
                Settings.Global.DEVICE_PROVISIONED, "1");

        mAgentUnderTest.onCreate(UserHandle.SYSTEM, BackupDestination.CLOUD, OperationType.RESTORE);
        mAgentUnderTest.mSettingsHelper = new TestSettingsHelper(mContext);

        Map<String, Validator> validators = Map.of(Settings.Secure.NAVIGATION_MODE,
                SettingsValidators.ANY_STRING_VALIDATOR);
        SettingsBackupAgent.SettingsBackupAllowlist allowlist =
                new SettingsBackupAgent.SettingsBackupAllowlist(
                        new String[] { Settings.Secure.NAVIGATION_MODE },
                        validators);
        mAgentUnderTest.setSettingsAllowlist(allowlist);
        mAgentUnderTest.setBlockedSettings();

        String preservedSettingKey =
                Uri.withAppendedPath(Settings.Secure.CONTENT_URI,
                        Settings.Secure.NAVIGATION_MODE).toString();
        Set<String> preservedSettings = Set.of(preservedSettingKey);
        byte[] backupData = generateBackupData(Map.of(Settings.Secure.NAVIGATION_MODE, "123"));

        mAgentUnderTest.restoreSettings(
                backupData,
                /* pos= */ 0,
                backupData.length,
                Settings.Secure.CONTENT_URI,
                /* movedToGlobal= */ null,
                /* movedToSecure= */ null,
                /* movedToSystem= */ null,
                /* blockedSettingsArrayId= */ 0,
                /* dynamicBlockList= */ Collections.emptySet(),
                /* settingsToPreserve= */ preservedSettings,
                TEST_KEY);

        DataTypeResult loggingResult =
                getLoggingResultForDatatype(TEST_KEY, mAgentUnderTest);
        assertNotNull(loggingResult);
        assertEquals(1, loggingResult.getFailCount());
        assertTrue(loggingResult.getErrors().containsKey(ERROR_SKIPPED_PRESERVED));
        TestSettingsHelper testSettingsHelper =
                (TestSettingsHelper) mAgentUnderTest.mSettingsHelper;
        assertFalse(testSettingsHelper.mWrittenValues.containsKey(Settings.Secure.NAVIGATION_MODE));
        DeviceSpecificInfoMockContentProvider provider =
                ((ContextWithMockContentResolver) mContext).mockContentProvider;
        assertEquals("123", provider.mInsertedValues.get(Settings.Secure.NAVIGATION_MODE_RESTORE));
    }

    private void restorePreservedSettingInSuw(
            String settingKey,
            Uri contentUri,
            Map<String, Validator> validators,
            Map<String, String> backupValues) {
        // Simulate a SUW scenario (DEVICE_PROVISIONED = 0)
        ((ContextWithMockContentResolver) mContext).mockContentProvider.mOverrideValues.put(
                Settings.Global.DEVICE_PROVISIONED, "0");

        mAgentUnderTest.onCreate(UserHandle.SYSTEM, BackupDestination.CLOUD, OperationType.RESTORE);
        mAgentUnderTest.mSettingsHelper = new TestSettingsHelper(mContext);

        SettingsBackupAgent.SettingsBackupAllowlist allowlist =
                new SettingsBackupAgent.SettingsBackupAllowlist(
                        new String[] { settingKey },
                        validators);
        mAgentUnderTest.setSettingsAllowlist(allowlist);
        mAgentUnderTest.setBlockedSettings();

        String preservedSettingKey =
                Uri.withAppendedPath(contentUri, settingKey).toString();
        Set<String> preservedSettings = Set.of(preservedSettingKey);
        byte[] backupData = generateBackupData(backupValues);

        mAgentUnderTest.restoreSettings(
                backupData,
                /* pos= */ 0,
                backupData.length,
                contentUri,
                /* movedToGlobal= */ null,
                /* movedToSecure= */ null,
                /* movedToSystem= */ null,
                /* blockedSettingsArrayId= */ 0,
                /* dynamicBlockList= */ Collections.emptySet(),
                /* settingsToPreserve= */ preservedSettings,
                TEST_KEY);
    }

    @Test
    @EnableFlags(FLAG_ENABLE_RESTORING_PRESERVED_SETTINGS_IN_RESTORE_ANYTIME)
    public void restoreSettings_settingIsPreserved_suw_skipped() {
        restorePreservedSettingInSuw(
                OVERRIDDEN_TEST_SETTING,
                TEST_URI,
                TEST_VALUES_VALIDATORS,
                TEST_VALUES);

        DataTypeResult loggingResult =
                getLoggingResultForDatatype(TEST_KEY, mAgentUnderTest);
        assertNotNull(loggingResult);
        assertEquals(1, loggingResult.getFailCount());
        assertTrue(loggingResult.getErrors().containsKey(ERROR_SKIPPED_PRESERVED));
        TestSettingsHelper testSettingsHelper =
                (TestSettingsHelper) mAgentUnderTest.mSettingsHelper;
        assertFalse(testSettingsHelper.mWrittenValues.containsKey(OVERRIDDEN_TEST_SETTING));
    }

    @Test
    @EnableFlags(FLAG_ENABLE_RESTORING_PRESERVED_SETTINGS_IN_RESTORE_ANYTIME)
    public void restoreSettings_navigationModeIsPreserved_suw_skipped() {
        restorePreservedSettingInSuw(
                Settings.Secure.NAVIGATION_MODE,
                Settings.Secure.CONTENT_URI,
                Map.of(Settings.Secure.NAVIGATION_MODE, SettingsValidators.ANY_STRING_VALIDATOR),
                Map.of(Settings.Secure.NAVIGATION_MODE, "123"));

        DataTypeResult loggingResult =
                getLoggingResultForDatatype(TEST_KEY, mAgentUnderTest);
        assertNotNull(loggingResult);
        assertEquals(1, loggingResult.getFailCount());
        assertTrue(loggingResult.getErrors().containsKey(ERROR_SKIPPED_PRESERVED));
        TestSettingsHelper testSettingsHelper =
                (TestSettingsHelper) mAgentUnderTest.mSettingsHelper;
        assertFalse(testSettingsHelper.mWrittenValues.containsKey(Settings.Secure.NAVIGATION_MODE));
        DeviceSpecificInfoMockContentProvider provider =
                ((ContextWithMockContentResolver) mContext).mockContentProvider;
        assertEquals("123", provider.mInsertedValues.get(Settings.Secure.NAVIGATION_MODE_RESTORE));
    }

    @Test
    public void restoreSettings_settingIsNotValid_failureIsLogged() {
        mAgentUnderTest.onCreate(
            UserHandle.SYSTEM, BackupDestination.CLOUD, OperationType.RESTORE);
        SettingsBackupAgent.SettingsBackupAllowlist allowlist =
                new SettingsBackupAgent.SettingsBackupAllowlist(
                        new String[] {OVERRIDDEN_TEST_SETTING},
                        /* settingsValidators= */ null);
        mAgentUnderTest.setSettingsAllowlist(allowlist);
        mAgentUnderTest.setBlockedSettings();
        TestSettingsHelper settingsHelper = new TestSettingsHelper(mContext);
        mAgentUnderTest.mSettingsHelper = settingsHelper;

        byte[] backupData = generateBackupData(TEST_VALUES);
        mAgentUnderTest
            .restoreSettings(
                backupData,
                /* pos= */ 0,
                backupData.length,
                TEST_URI,
                /* movedToGlobal= */ null,
                /* movedToSecure= */ null,
                /* movedToSystem= */ null,
                /* blockedSettingsArrayId= */ 0,
                /* dynamicBlockList = */ Collections.emptySet(),
                /* settingsToPreserve= */ Collections.emptySet(),
                TEST_KEY);

        DataTypeResult loggingResult =
            getLoggingResultForDatatype(TEST_KEY, mAgentUnderTest);
        assertNotNull(loggingResult);
        assertEquals(loggingResult.getFailCount(), 1);
        assertTrue(loggingResult.getErrors().containsKey(ERROR_DID_NOT_PASS_VALIDATION));
    }

    @Test
    public void getSoftAPConfiguration_numberOfSettingsInKeyAreRecorded() {
        mAgentUnderTest.onCreate(
            UserHandle.SYSTEM, BackupDestination.CLOUD, OperationType.BACKUP);
        when(mWifiManager.retrieveSoftApBackupData()).thenReturn(null);

        mAgentUnderTest.getSoftAPConfiguration();

        assertEquals(mAgentUnderTest.getNumberOfSettingsPerKey(KEY_SOFTAP_CONFIG), 1);
    }

    @Test
    public void
        restoreSoftApConfiguration_restoreIsSuccessful_successMetricsAreLogged() {
        mAgentUnderTest.onCreate(
            UserHandle.SYSTEM, BackupDestination.CLOUD, OperationType.RESTORE);
        SoftApConfiguration config = new SoftApConfiguration.Builder().setSsid("test").build();
        byte[] data = config.toString().getBytes();
        when(mWifiManager.restoreSoftApBackupData(any())).thenReturn(null);

        mAgentUnderTest.restoreSoftApConfiguration(data);

        DataTypeResult loggingResult =
            getLoggingResultForDatatype(KEY_SOFTAP_CONFIG, mAgentUnderTest);
        assertNotNull(loggingResult);
        assertEquals(loggingResult.getSuccessCount(), 1);
    }

    @Test
    public void
        restoreSoftApConfiguration_restoreIsNotSuccessful_failureMetricsAreLogged() {
        mAgentUnderTest.onCreate(
            UserHandle.SYSTEM, BackupDestination.CLOUD, OperationType.RESTORE);
        SoftApConfiguration config = new SoftApConfiguration.Builder().setSsid("test").build();
        byte[] data = config.toString().getBytes();
        when(mWifiManager.restoreSoftApBackupData(any())).thenThrow(new RuntimeException());

        mAgentUnderTest.restoreSoftApConfiguration(data);

        DataTypeResult loggingResult =
            getLoggingResultForDatatype(KEY_SOFTAP_CONFIG, mAgentUnderTest);
        assertNotNull(loggingResult);
        assertEquals(loggingResult.getFailCount(), 1);
    }

    @Test
    public void getNewWifiConfigData_numberOfSettingsInKeyAreRecorded() {
        mAgentUnderTest.onCreate(
            UserHandle.SYSTEM, BackupDestination.CLOUD, OperationType.BACKUP);
        when(mWifiManager.retrieveBackupData()).thenReturn(null);

        mAgentUnderTest.getNewWifiConfigData();

        assertEquals(mAgentUnderTest.getNumberOfSettingsPerKey(KEY_WIFI_NEW_CONFIG), 1);
    }

    @Test
    public void
        restoreNewWifiConfigData_restoreIsSuccessful_successMetricsAreLogged() {
        mAgentUnderTest.onCreate(
            UserHandle.SYSTEM, BackupDestination.CLOUD, OperationType.RESTORE);
        doNothing().when(mWifiManager).restoreBackupData(any());

        mAgentUnderTest.restoreNewWifiConfigData(new byte[] {});

        DataTypeResult loggingResult =
            getLoggingResultForDatatype(KEY_WIFI_NEW_CONFIG, mAgentUnderTest);
        assertNotNull(loggingResult);
        assertEquals(loggingResult.getSuccessCount(), 1);
    }

    @Test
    public void
        restoreNewWifiConfigData_restoreIsNotSuccessful_failureMetricsAreLogged() {
        mAgentUnderTest.onCreate(
            UserHandle.SYSTEM, BackupDestination.CLOUD, OperationType.RESTORE);
        doThrow(new RuntimeException()).when(mWifiManager).restoreBackupData(any());

        mAgentUnderTest.restoreNewWifiConfigData(new byte[] {});

        DataTypeResult loggingResult =
            getLoggingResultForDatatype(KEY_WIFI_NEW_CONFIG, mAgentUnderTest);
        assertNotNull(loggingResult);
        assertEquals(loggingResult.getFailCount(), 1);
    }

    @Test
    public void
        getSimSpecificSettingsData_numberOfSettingsInKeyAreRecorded() {
        mAgentUnderTest.onCreate(
            UserHandle.SYSTEM, BackupDestination.CLOUD, OperationType.BACKUP);
        when(mSubscriptionManager.getAllSimSpecificSettingsForBackup()).thenReturn(new byte[0]);

        mAgentUnderTest.getSimSpecificSettingsData();

        assertEquals(mAgentUnderTest.getNumberOfSettingsPerKey(KEY_SIM_SPECIFIC_SETTINGS_2), 1);
    }

    @Test
    public void
        restoreSimSpecificSettings_restoreIsSuccessful_successMetricsAreLogged() {
        mAgentUnderTest.onCreate(
            UserHandle.SYSTEM, BackupDestination.CLOUD, OperationType.RESTORE);
        doNothing().when(mSubscriptionManager).restoreAllSimSpecificSettingsFromBackup(any());

        mAgentUnderTest.restoreSimSpecificSettings(new byte[0]);

        DataTypeResult loggingResult =
            getLoggingResultForDatatype(KEY_SIM_SPECIFIC_SETTINGS_2, mAgentUnderTest);
        assertNotNull(loggingResult);
        assertEquals(loggingResult.getSuccessCount(), 1);
    }

    @Test
    public void
        restoreSimSpecificSettings_restoreIsNotSuccessful_failureMetricsAreLogged() {
        mAgentUnderTest.onCreate(
            UserHandle.SYSTEM, BackupDestination.CLOUD, OperationType.RESTORE);
        doThrow(new RuntimeException())
            .when(mSubscriptionManager)
            .restoreAllSimSpecificSettingsFromBackup(any());

        mAgentUnderTest.restoreSimSpecificSettings(new byte[0]);

        DataTypeResult loggingResult =
            getLoggingResultForDatatype(KEY_SIM_SPECIFIC_SETTINGS_2, mAgentUnderTest);
        assertNotNull(loggingResult);
        assertEquals(loggingResult.getFailCount(), 1);
    }

    @Test
    public void
        restoreWifiData_restoreIsSuccessful_successMetricsAreLogged() {
        mAgentUnderTest.onCreate(
            UserHandle.SYSTEM, BackupDestination.CLOUD, OperationType.RESTORE);
        doNothing().when(mWifiManager).restoreWifiBackupData(any());

        mAgentUnderTest.restoreWifiData(new byte[0]);

        DataTypeResult loggingResult =
            getLoggingResultForDatatype(KEY_WIFI_SETTINGS_BACKUP_DATA, mAgentUnderTest);
        assertNotNull(loggingResult);
        assertEquals(loggingResult.getSuccessCount(), 1);
    }

    @Test
    public void
        restoreWifiData_restoreIsNotSuccessful_failureMetricsAreLogged() {
        mAgentUnderTest.onCreate(
            UserHandle.SYSTEM, BackupDestination.CLOUD, OperationType.RESTORE);
        doThrow(new RuntimeException()).when(mWifiManager).restoreWifiBackupData(any());

        mAgentUnderTest.restoreWifiData(new byte[0]);

        DataTypeResult loggingResult =
            getLoggingResultForDatatype(KEY_WIFI_SETTINGS_BACKUP_DATA, mAgentUnderTest);
        assertNotNull(loggingResult);
        assertEquals(loggingResult.getFailCount(), 1);
    }

    @Test
    @EnableFlags(Flags.FLAG_AUTO_SIM_PIN_MANAGEMENT)
    public void getPlatformManagedSimPinsData_numberOfSettingsInKeyAreRecordedIfBackedUp() {
        mAgentUnderTest.onCreate(
                UserHandle.SYSTEM, BackupDestination.CLOUD, OperationType.BACKUP);
        byte[] fromSubManager = new byte[]{0, 1, 2};
        when(mSubscriptionManager.getAllPlatformManagedPins()).thenReturn(fromSubManager);

        byte[] toBackUp = mAgentUnderTest.getPlatformManagedSimPinsData(true);

        assertEquals(mAgentUnderTest.getNumberOfSettingsPerKey(KEY_PLATFORM_MANAGED_SIM_PINS), 1);
        assertArrayEquals(toBackUp, fromSubManager);
    }

    @Test
    @EnableFlags(Flags.FLAG_AUTO_SIM_PIN_MANAGEMENT)
    public void getPlatformManagedSimPinsData_doesNotBackupIfNotEncrypted() {
        mAgentUnderTest.onCreate(
                UserHandle.SYSTEM, BackupDestination.DEVICE_TRANSFER, OperationType.BACKUP);
        when(mSubscriptionManager.getAllPlatformManagedPins()).thenReturn(new byte[] {0, 1, 2});

        byte[] toBackUp = mAgentUnderTest.getPlatformManagedSimPinsData(false);

        assertEquals(mAgentUnderTest.getNumberOfSettingsPerKey(KEY_PLATFORM_MANAGED_SIM_PINS), 0);
        assertEquals(toBackUp.length, 0);
    }

    @Test
    @EnableFlags(Flags.FLAG_AUTO_SIM_PIN_MANAGEMENT)
    public void restorePlatformManagedSimPins_restoreIsSuccessful_successMetricsAreLogged() {
        mAgentUnderTest.onCreate(
                UserHandle.SYSTEM, BackupDestination.CLOUD, OperationType.RESTORE);
        doNothing().when(mSubscriptionManager).restorePlatformManagedSimPinsFromBackup(any());

        mAgentUnderTest.restorePlatformManagedSimPins(new byte[0]);

        DataTypeResult loggingResult =
                getLoggingResultForDatatype(KEY_PLATFORM_MANAGED_SIM_PINS, mAgentUnderTest);
        assertNotNull(loggingResult);
        assertEquals(loggingResult.getSuccessCount(), 1);
    }

    @Test
    @EnableFlags(Flags.FLAG_AUTO_SIM_PIN_MANAGEMENT)
    public void restorePlatformManagedSimPins_restoreIsNotSuccessful_failureMetricsAreLogged() {
        mAgentUnderTest.onCreate(
                UserHandle.SYSTEM, BackupDestination.CLOUD, OperationType.RESTORE);
        doThrow(new RuntimeException())
                .when(mSubscriptionManager)
                .restorePlatformManagedSimPinsFromBackup(any());

        mAgentUnderTest.restorePlatformManagedSimPins(new byte[0]);

        DataTypeResult loggingResult =
                getLoggingResultForDatatype(KEY_PLATFORM_MANAGED_SIM_PINS, mAgentUnderTest);
        assertNotNull(loggingResult);
        assertEquals(loggingResult.getFailCount(), 1);
    }

    @Test
    @EnableFlags(com.android.text.flags.Flags.FLAG_SPLIT_SHOW_PASSWORDS_TO_TOUCH_AND_PHYSICAL)
    @EnableCompatChanges(ShowSecretsSetting.SPLIT_SHOW_PASSWORDS_TO_TOUCH_AND_PHYSICAL)
    public void testRestore_onlyLegacyPasswordSetting_migratesToTouch() {
        mAgentUnderTest.onCreate(UserHandle.SYSTEM, BackupDestination.CLOUD, OperationType.RESTORE);
        TestSettingsHelper settingsHelper = new TestSettingsHelper(mContext);
        mAgentUnderTest.mSettingsHelper = settingsHelper;

        byte[] backupData = generateBackupData(Map.of(Settings.System.TEXT_SHOW_PASSWORD, "0"));
        mAgentUnderTest.restoreSettings(
                backupData,
                0,
                backupData.length,
                Settings.System.CONTENT_URI,
                null,
                null,
                null,
                R.array.restore_blocked_system_settings,
                Collections.emptySet(),
                Collections.emptySet(),
                KEY_SYSTEM);

        assertEquals("0", settingsHelper.mWrittenValues.get(Settings.System.TEXT_SHOW_PASSWORD));
        DeviceSpecificInfoMockContentProvider provider =
                ((ContextWithMockContentResolver) mContext).mockContentProvider;
        assertEquals("0", provider.mInsertedValues.get(Settings.Secure.TEXT_SHOW_PASSWORD_TOUCH));
    }

    @Test
    @EnableFlags(com.android.text.flags.Flags.FLAG_SPLIT_SHOW_PASSWORDS_TO_TOUCH_AND_PHYSICAL)
    @EnableCompatChanges(ShowSecretsSetting.SPLIT_SHOW_PASSWORDS_TO_TOUCH_AND_PHYSICAL)
    public void testRestore_onlyTouchPasswordSetting_migratesToLegacy() {
        mAgentUnderTest.onCreate(UserHandle.SYSTEM, BackupDestination.CLOUD, OperationType.RESTORE);
        TestSettingsHelper settingsHelper = new TestSettingsHelper(mContext);
        mAgentUnderTest.mSettingsHelper = settingsHelper;

        byte[] backupData =
                generateBackupData(Map.of(Settings.Secure.TEXT_SHOW_PASSWORD_TOUCH, "1"));
        mAgentUnderTest.restoreSettings(
                backupData,
                0,
                backupData.length,
                Settings.Secure.CONTENT_URI,
                null,
                null,
                null,
                R.array.restore_blocked_secure_settings,
                Collections.emptySet(),
                Collections.emptySet(),
                KEY_SECURE);

        assertEquals(
                "1", settingsHelper.mWrittenValues.get(Settings.Secure.TEXT_SHOW_PASSWORD_TOUCH));
        DeviceSpecificInfoMockContentProvider provider =
                ((ContextWithMockContentResolver) mContext).mockContentProvider;
        assertEquals("1", provider.mInsertedValues.get(Settings.System.TEXT_SHOW_PASSWORD));
    }

    @Test
    @EnableFlags(com.android.text.flags.Flags.FLAG_SPLIT_SHOW_PASSWORDS_TO_TOUCH_AND_PHYSICAL)
    @EnableCompatChanges(ShowSecretsSetting.SPLIT_SHOW_PASSWORDS_TO_TOUCH_AND_PHYSICAL)
    public void testRestore_bothPasswordSettings_touchArrivesFirst_prioritizesTouch() {
        mAgentUnderTest.onCreate(UserHandle.SYSTEM, BackupDestination.CLOUD, OperationType.RESTORE);
        TestSettingsHelper settingsHelper = new TestSettingsHelper(mContext);
        mAgentUnderTest.mSettingsHelper = settingsHelper;

        byte[] secureData =
                generateBackupData(Map.of(Settings.Secure.TEXT_SHOW_PASSWORD_TOUCH, "1"));
        mAgentUnderTest.restoreSettings(
                secureData,
                0,
                secureData.length,
                Settings.Secure.CONTENT_URI,
                null,
                null,
                null,
                R.array.restore_blocked_secure_settings,
                Collections.emptySet(),
                Collections.emptySet(),
                KEY_SECURE);

        byte[] systemData = generateBackupData(Map.of(Settings.System.TEXT_SHOW_PASSWORD, "0"));
        mAgentUnderTest.restoreSettings(
                systemData,
                0,
                systemData.length,
                Settings.System.CONTENT_URI,
                null,
                null,
                null,
                R.array.restore_blocked_system_settings,
                Collections.emptySet(),
                Collections.emptySet(),
                KEY_SYSTEM);

        assertEquals(
                "1", settingsHelper.mWrittenValues.get(Settings.Secure.TEXT_SHOW_PASSWORD_TOUCH));
        assertNull(settingsHelper.mWrittenValues.get(Settings.System.TEXT_SHOW_PASSWORD));

        DeviceSpecificInfoMockContentProvider provider =
                ((ContextWithMockContentResolver) mContext).mockContentProvider;
        assertEquals("1", provider.mInsertedValues.get(Settings.System.TEXT_SHOW_PASSWORD));
    }

    @Test
    @EnableFlags(com.android.text.flags.Flags.FLAG_SPLIT_SHOW_PASSWORDS_TO_TOUCH_AND_PHYSICAL)
    @EnableCompatChanges(ShowSecretsSetting.SPLIT_SHOW_PASSWORDS_TO_TOUCH_AND_PHYSICAL)
    public void testRestore_bothPasswordSettings_legacyArrivesFirst_prioritizesTouch() {
        mAgentUnderTest.onCreate(UserHandle.SYSTEM, BackupDestination.CLOUD, OperationType.RESTORE);
        TestSettingsHelper settingsHelper = new TestSettingsHelper(mContext);
        mAgentUnderTest.mSettingsHelper = settingsHelper;

        byte[] systemData = generateBackupData(Map.of(Settings.System.TEXT_SHOW_PASSWORD, "0"));
        mAgentUnderTest.restoreSettings(
                systemData,
                0,
                systemData.length,
                Settings.System.CONTENT_URI,
                null,
                null,
                null,
                R.array.restore_blocked_system_settings,
                Collections.emptySet(),
                Collections.emptySet(),
                KEY_SYSTEM);

        byte[] secureData =
                generateBackupData(Map.of(Settings.Secure.TEXT_SHOW_PASSWORD_TOUCH, "1"));
        mAgentUnderTest.restoreSettings(
                secureData,
                0,
                secureData.length,
                Settings.Secure.CONTENT_URI,
                null,
                null,
                null,
                R.array.restore_blocked_secure_settings,
                Collections.emptySet(),
                Collections.emptySet(),
                KEY_SECURE);

        assertEquals(
                "1", settingsHelper.mWrittenValues.get(Settings.Secure.TEXT_SHOW_PASSWORD_TOUCH));
        assertEquals("0", settingsHelper.mWrittenValues.get(Settings.System.TEXT_SHOW_PASSWORD));

        DeviceSpecificInfoMockContentProvider provider =
                ((ContextWithMockContentResolver) mContext).mockContentProvider;
        assertEquals("1", provider.mInsertedValues.get(Settings.System.TEXT_SHOW_PASSWORD));
    }

    @Test
    public void testRestore_onlyKeyboardVibrationEnabled_migratesToIntensityOff() {
        mAgentUnderTest.onCreate(UserHandle.SYSTEM, BackupDestination.CLOUD, OperationType.RESTORE);
        TestSettingsHelper settingsHelper = new TestSettingsHelper(mContext);
        mAgentUnderTest.mSettingsHelper = settingsHelper;

        byte[] backupData =
                generateBackupData(Map.of(Settings.System.KEYBOARD_VIBRATION_ENABLED, "0"));
        mAgentUnderTest.restoreSettings(
                backupData,
                0,
                backupData.length,
                Settings.System.CONTENT_URI,
                null,
                null,
                null,
                R.array.restore_blocked_system_settings,
                Collections.emptySet(),
                Collections.emptySet(),
                KEY_SYSTEM);

        assertEquals(
                "0", settingsHelper.mWrittenValues.get(Settings.System.KEYBOARD_VIBRATION_ENABLED));
        DeviceSpecificInfoMockContentProvider provider =
                ((ContextWithMockContentResolver) mContext).mockContentProvider;
        assertEquals(
                "0", provider.mInsertedValues.get(Settings.System.KEYBOARD_VIBRATION_INTENSITY));
    }

    @Test
    public void testRestore_onlyKeyboardVibrationEnabled_migratesToIntensityOn() {
        mAgentUnderTest.onCreate(UserHandle.SYSTEM, BackupDestination.CLOUD, OperationType.RESTORE);
        TestSettingsHelper settingsHelper = new TestSettingsHelper(mContext);
        mAgentUnderTest.mSettingsHelper = settingsHelper;

        byte[] backupData =
                generateBackupData(Map.of(Settings.System.KEYBOARD_VIBRATION_ENABLED, "1"));
        mAgentUnderTest.restoreSettings(
                backupData,
                0,
                backupData.length,
                Settings.System.CONTENT_URI,
                null,
                null,
                null,
                R.array.restore_blocked_system_settings,
                Collections.emptySet(),
                Collections.emptySet(),
                KEY_SYSTEM);

        assertEquals(
                "1", settingsHelper.mWrittenValues.get(Settings.System.KEYBOARD_VIBRATION_ENABLED));
        DeviceSpecificInfoMockContentProvider provider =
                ((ContextWithMockContentResolver) mContext).mockContentProvider;
        int defaultIntensity =
                mContext.getResources()
                        .getInteger(
                                com.android.internal.R.integer
                                        .config_defaultKeyboardVibrationIntensity);
        assertEquals(
                String.valueOf(defaultIntensity),
                provider.mInsertedValues.get(Settings.System.KEYBOARD_VIBRATION_INTENSITY));
    }

    @Test
    public void
            testRestore_bothKeyboardVibrationSettings_intensityArrivesFirst_prioritizesIntensity() {
        mAgentUnderTest.onCreate(UserHandle.SYSTEM, BackupDestination.CLOUD, OperationType.RESTORE);
        TestSettingsHelper settingsHelper = new TestSettingsHelper(mContext);
        mAgentUnderTest.mSettingsHelper = settingsHelper;

        byte[] intensityData =
                generateBackupData(Map.of(Settings.System.KEYBOARD_VIBRATION_INTENSITY, "1"));
        mAgentUnderTest.restoreSettings(
                intensityData,
                0,
                intensityData.length,
                Settings.System.CONTENT_URI,
                null,
                null,
                null,
                R.array.restore_blocked_system_settings,
                Collections.emptySet(),
                Collections.emptySet(),
                KEY_SYSTEM);

        byte[] enabledData =
                generateBackupData(Map.of(Settings.System.KEYBOARD_VIBRATION_ENABLED, "0"));
        mAgentUnderTest.restoreSettings(
                enabledData,
                0,
                enabledData.length,
                Settings.System.CONTENT_URI,
                null,
                null,
                null,
                R.array.restore_blocked_system_settings,
                Collections.emptySet(),
                Collections.emptySet(),
                KEY_SYSTEM);

        assertEquals(
                "1",
                settingsHelper.mWrittenValues.get(Settings.System.KEYBOARD_VIBRATION_INTENSITY));
        assertEquals(
                "0", settingsHelper.mWrittenValues.get(Settings.System.KEYBOARD_VIBRATION_ENABLED));

        DeviceSpecificInfoMockContentProvider provider =
                ((ContextWithMockContentResolver) mContext).mockContentProvider;
        // Should NOT have been overwritten by derived value from toggle (which would be "0")
        assertNull(provider.mInsertedValues.get(Settings.System.KEYBOARD_VIBRATION_INTENSITY));
    }

    @Test
    public void
            testRestore_bothKeyboardVibrationSettings_legacyArrivesFirst_prioritizesIntensity() {
        mAgentUnderTest.onCreate(UserHandle.SYSTEM, BackupDestination.CLOUD, OperationType.RESTORE);
        TestSettingsHelper settingsHelper = new TestSettingsHelper(mContext);
        mAgentUnderTest.mSettingsHelper = settingsHelper;

        byte[] enabledData =
                generateBackupData(Map.of(Settings.System.KEYBOARD_VIBRATION_ENABLED, "0"));
        mAgentUnderTest.restoreSettings(
                enabledData,
                0,
                enabledData.length,
                Settings.System.CONTENT_URI,
                null,
                null,
                null,
                R.array.restore_blocked_system_settings,
                Collections.emptySet(),
                Collections.emptySet(),
                KEY_SYSTEM);

        byte[] intensityData =
                generateBackupData(Map.of(Settings.System.KEYBOARD_VIBRATION_INTENSITY, "1"));
        mAgentUnderTest.restoreSettings(
                intensityData,
                0,
                intensityData.length,
                Settings.System.CONTENT_URI,
                null,
                null,
                null,
                R.array.restore_blocked_system_settings,
                Collections.emptySet(),
                Collections.emptySet(),
                KEY_SYSTEM);

        assertEquals(
                "1",
                settingsHelper.mWrittenValues.get(Settings.System.KEYBOARD_VIBRATION_INTENSITY));
        assertEquals(
                "0", settingsHelper.mWrittenValues.get(Settings.System.KEYBOARD_VIBRATION_ENABLED));

        DeviceSpecificInfoMockContentProvider provider =
                ((ContextWithMockContentResolver) mContext).mockContentProvider;
        // Initial derivation set it to "0", but then the explicit "1" from backup arrived
        // (restored via settingsHelper.restoreValue which writes to mWrittenValues in this test)
        assertEquals(
                "0", provider.mInsertedValues.get(Settings.System.KEYBOARD_VIBRATION_INTENSITY));
    }

    private byte[] generateBackupData(Map<String, String> keyValueData) {
        int totalBytes = 0;
        for (String key : keyValueData.keySet()) {
            totalBytes += 2 * Integer.BYTES + key.getBytes().length
                    + keyValueData.get(key).getBytes().length;
        }

        ByteBuffer buffer = ByteBuffer.allocate(totalBytes);
        for (String key : keyValueData.keySet()) {
            byte[] keyBytes = key.getBytes();
            byte[] valueBytes = keyValueData.get(key).getBytes();
            buffer.putInt(keyBytes.length);
            buffer.put(keyBytes);
            buffer.putInt(valueBytes.length);
            buffer.put(valueBytes);
        }

        return buffer.array();
    }

    private void restoreGlobalSettings(byte[] backupData) {
        mAgentUnderTest.restoreSettings(
                backupData,
                /* pos= */ 0,
                backupData.length,
                Settings.Global.CONTENT_URI,
                null,
                null,
                null,
                R.array.restore_blocked_global_settings,
                /* dynamicBlockList= */ Collections.emptySet(),
                /* settingsToPreserve= */ Collections.emptySet(),
                TEST_KEY);
    }

    private byte[] generateUncorruptedHeader() throws IOException {
        try (ByteArrayOutputStream os = new ByteArrayOutputStream()) {
            mAgentUnderTest.writeHeader(os);
            return os.toByteArray();
        }
    }

    private byte[] generateCorruptedHeader(
            boolean corruptVersion, boolean corruptManufacturer, boolean corruptProduct)
            throws IOException {
        try (ByteArrayOutputStream os = new ByteArrayOutputStream()) {
            int version = SettingsBackupAgent.DEVICE_SPECIFIC_VERSION;
            if (corruptVersion) {
                version++;
            }
            os.write(SettingsBackupAgent.toByteArray(version));

            String manufacturer = Build.MANUFACTURER;
            if (corruptManufacturer) {
                manufacturer = manufacturer == null ? "X" : manufacturer + "X";
            }
            os.write(SettingsBackupAgent.toByteArray(manufacturer));

            String product = Build.PRODUCT;
            if (corruptProduct) {
                product = product == null ? "X" : product + "X";
            }
            os.write(SettingsBackupAgent.toByteArray(product));

            return os.toByteArray();
        }
    }

    private DataTypeResult getLoggingResultForDatatype(
        String dataType, SettingsBackupAgent agent) {
        if (agent.getBackupRestoreEventLogger() == null) {
            return null;
        }
        List<DataTypeResult> loggingResults =
            agent.getBackupRestoreEventLogger().getLoggingResults();
        for (DataTypeResult result : loggingResults) {
            if (result.getDataType().equals(dataType)) {
                return result;
            }
        }
        return null;
    }

    private byte[] generateSingleKeyTestBackupData(String key, String value) throws IOException {
        try (ByteArrayOutputStream os = new ByteArrayOutputStream()) {
            os.write(SettingsBackupAgent.toByteArray(key));
            os.write(SettingsBackupAgent.toByteArray(value));
            return os.toByteArray();
        }
    }

    private static class TestFriendlySettingsBackupAgent extends SettingsBackupAgent {
        private Boolean mForcedDeviceInfoRestoreAcceptability = null;
        private String[] mBlockedSettings = null;
        private SettingsBackupAllowlist mSettingsAllowlist = null;

        void setForcedDeviceInfoRestoreAcceptability(boolean value) {
            mForcedDeviceInfoRestoreAcceptability = value;
        }

        void setBlockedSettings(String... blockedSettings) {
            mBlockedSettings = blockedSettings;
        }

        void setSettingsAllowlist(SettingsBackupAllowlist settingsAllowlist) {
            mSettingsAllowlist = settingsAllowlist;
        }

        @Override
        protected Set<String> getBlockedSettings(int blockedSettingsArrayId) {
            return mBlockedSettings == null
                    ? super.getBlockedSettings(blockedSettingsArrayId)
                    : new HashSet<>(Arrays.asList(mBlockedSettings));
        }

        @Override
        boolean isSourceAcceptable(byte[] data, AtomicInteger pos) {
            return mForcedDeviceInfoRestoreAcceptability == null
                    ? super.isSourceAcceptable(data, pos)
                    : mForcedDeviceInfoRestoreAcceptability;
        }

        @Override
        SettingsBackupAllowlist getBackupAllowlist(Uri contentUri) {
            if (mSettingsAllowlist == null) {
                return super.getBackupAllowlist(contentUri);
            }

            return mSettingsAllowlist;
        }

        void setNumberOfSettingsPerKey(String key, int numberOfSettings) {
            if (numberOfSettingsPerKey != null) {
                this.numberOfSettingsPerKey.put(key, numberOfSettings);
            }
        }

        int getNumberOfSettingsPerKey(String key) {
            if (numberOfSettingsPerKey == null || !numberOfSettingsPerKey.containsKey(key)) {
                return 0;
            }
            return numberOfSettingsPerKey.get(key);
        }
    }

    /** The TestSettingsHelper tracks which values have been backed up and/or restored. */
    private static class TestSettingsHelper extends SettingsHelper {
        private Set<String> mReadEntries;
        private Map<String, String> mWrittenValues;

        TestSettingsHelper(Context context) {
            super(context);
            mReadEntries = new HashSet<>();
            mWrittenValues = new HashMap<>();
        }

        @Override
        public String onBackupValue(String key, String value) {
            mReadEntries.add(key);
            String readValue = DEVICE_SPECIFIC_TEST_VALUES.get(key);
            assert readValue != null;
            return readValue;
        }

        @Override
        public void restoreValue(
                Context context,
                ContentResolver cr,
                ContentValues contentValues,
                Uri destination,
                String name,
                String value,
                int restoredFromSdkInt) {
            mWrittenValues.put(name, value);
        }
    }

    /**
     * ContextWrapper which allows us to return a MockContentResolver to code which uses it to
     * access settings. This allows us to override the ContentProvider for the Settings URIs to
     * return known values.
     */
    private static class ContextWithMockContentResolver extends ContextWrapper {
        private MockContentResolver mContentResolver;

        public final DeviceSpecificInfoMockContentProvider mockContentProvider;

        ContextWithMockContentResolver(Context targetContext) {
            super(targetContext);

            mContentResolver = new MockContentResolver();
            mockContentProvider = new DeviceSpecificInfoMockContentProvider();
            mContentResolver.addProvider(Settings.AUTHORITY, mockContentProvider);
        }

        @Override
        public ContentResolver getContentResolver() {
            return mContentResolver;
        }

        @Override
        public Object getSystemService(String name) {
            switch (name) {
                case Context.WIFI_SERVICE:
                    return mWifiManager;
                case Context.TELEPHONY_SUBSCRIPTION_SERVICE:
                    return mSubscriptionManager;
                default:
                    return super.getSystemService(name);
            }
        }
    }

    /** ContentProvider which returns a set of known test values. */
    private static class DeviceSpecificInfoMockContentProvider extends MockContentProvider {
        private static final Object[][] RESULT_ROWS = {
            {Settings.Secure.DISPLAY_DENSITY_FORCED, TEST_DISPLAY_DENSITY_FORCED},
        };

        public final Map<String, String> mInsertedValues = new HashMap<>();
        final Map<String, String> mOverrideValues = new HashMap<>();

        @Override
        public Uri insert(Uri uri, ContentValues values) {
            String name = values.getAsString(Settings.NameValueTable.NAME);
            String value = values.getAsString(Settings.NameValueTable.VALUE);
            mInsertedValues.put(name, value);
            return uri;
        }

        @Override
        public Cursor query(
                Uri uri,
                String[] projection,
                String selection,
                String[] selectionArgs,
                String sortOrder) {
            MatrixCursor result = new MatrixCursor(SettingsBackupAgent.PROJECTION);
            for (Object[] resultRow : RESULT_ROWS) {
                result.addRow(resultRow);
            }
            return result;
        }

        @Override
        public Bundle call(String method, String request, Bundle args) {
            if (mOverrideValues.containsKey(request)) {
                final Bundle res = new Bundle();
                res.putString("value", mOverrideValues.get(request));
                return res;
            }
            for (Object[] resultRow : RESULT_ROWS) {
                if (Objects.equals(request, resultRow[0])) {
                    final Bundle res = new Bundle();
                    res.putString("value", String.valueOf(resultRow[1]));
                    return res;
                }
            }
            return Bundle.EMPTY;
        }
    }
}
