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
 * limitations under the License.
 */

package com.android.providers.settings;

import static com.google.common.truth.Truth.assertThat;

import static junit.framework.Assert.assertEquals;

import android.app.backup.BackupAnnotations.OperationType;
import android.app.backup.BackupRestoreEventLogger;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.graphics.fonts.FontStyle;
import android.net.Uri;
import android.os.Build;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.provider.Settings;
import android.provider.SettingsStringUtil;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.android.internal.util.test.BroadcastInterceptingContext;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.ExecutionException;

/**
 * Tests for {@link SettingsHelper#restoreValue(Context, ContentResolver, ContentValues, Uri,
 * String, String, int)}. Specifically verifies that we restore critical accessibility settings only
 * if the user has not already configured these in SUW.
 */
@RunWith(AndroidJUnit4.class)
public class SettingsHelperRestoreTest {
    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();
    public final BroadcastInterceptingContext mInterceptingContext =
            new BroadcastInterceptingContext(
                    InstrumentationRegistry.getInstrumentation().getContext());
    private static final float FLOAT_TOLERANCE = 0.01f;
    private ContentResolver mContentResolver;
    private SettingsHelper mSettingsHelper;
    private BackupRestoreEventLogger mBackupRestoreEventLogger;

    @Before
    public void setUp() {
        mContentResolver = mInterceptingContext.getContentResolver();
        mSettingsHelper = new SettingsHelper(mInterceptingContext);
        mBackupRestoreEventLogger = new BackupRestoreEventLogger(OperationType.RESTORE);
        mSettingsHelper.setBackupRestoreEventLogger(mBackupRestoreEventLogger);
    }

    @After
    public void cleanUp() {
        setDefaultAccessibilityDisplayMagnificationScale();
        Settings.Secure.putInt(mContentResolver,
                Settings.Secure.ACCESSIBILITY_HIGH_TEXT_CONTRAST_ENABLED, 0);
        Settings.Secure.putString(mContentResolver, Settings.Secure.ACCESSIBILITY_QS_TARGETS, null);
        Settings.Secure.putString(mContentResolver,
                Settings.Secure.ACCESSIBILITY_BUTTON_TARGETS, null);
        Settings.Secure.putString(mContentResolver,
                Settings.Secure.ACCESSIBILITY_SHORTCUT_TARGET_SERVICE, null);
        Settings.Secure.putString(mContentResolver,
                Settings.Secure.ACCESSIBILITY_COLOR_CORRECTION_PROMPT_STATUS, null);
        Settings.Secure.putInt(mContentResolver,
                Settings.Secure.ACCESSIBILITY_DISPLAY_DALTONIZER_ENABLED, 0);
        Settings.Secure.putInt(mContentResolver,
                Settings.Secure.ACCESSIBILITY_COLOR_FILTER_ENABLED, 0);
        Settings.Secure.putString(mContentResolver,
                Settings.Secure.ACCESSIBILITY_COLOR_FILTER, null);
    }

    @Test
    public void restoreHighTextContrastEnabled_currentlyEnabled_enableInRestoredFromVanilla_dontSendNotification_hctKeepsEnabled()
            throws ExecutionException, InterruptedException {
        BroadcastInterceptingContext.FutureIntent futureIntent =
                mInterceptingContext.nextBroadcastIntent(
                        SettingsHelper.HIGH_CONTRAST_TEXT_RESTORED_BROADCAST_ACTION);
        String settingName = Settings.Secure.ACCESSIBILITY_HIGH_TEXT_CONTRAST_ENABLED;
        Settings.Secure.putInt(mContentResolver, settingName, 1);

        mSettingsHelper.restoreValue(
                mInterceptingContext,
                mContentResolver,
                new ContentValues(2),
                Settings.Secure.getUriFor(settingName),
                settingName,
                String.valueOf(1),
                Build.VERSION_CODES.VANILLA_ICE_CREAM);

        futureIntent.assertNotReceived();
        assertThat(Settings.Secure.getInt(mContentResolver, settingName, 0)).isEqualTo(1);
    }

    @Test
    public void restoreHighTextContrastEnabled_currentlyDisabled_enableInRestoredFromVanilla_sendNotification_hctKeepsDisabled()
            throws ExecutionException, InterruptedException {
        BroadcastInterceptingContext.FutureIntent futureIntent =
                mInterceptingContext.nextBroadcastIntent(
                        SettingsHelper.HIGH_CONTRAST_TEXT_RESTORED_BROADCAST_ACTION);
        String settingName = Settings.Secure.ACCESSIBILITY_HIGH_TEXT_CONTRAST_ENABLED;
        Settings.Secure.putInt(mContentResolver, settingName, 0);

        mSettingsHelper.restoreValue(
                mInterceptingContext,
                mContentResolver,
                new ContentValues(2),
                Settings.Secure.getUriFor(settingName),
                settingName,
                String.valueOf(1),
                Build.VERSION_CODES.VANILLA_ICE_CREAM);

        Intent intentReceived = futureIntent.get();
        assertThat(intentReceived).isNotNull();
        assertThat(intentReceived.getPackage()).isNotNull();
        assertThat(Settings.Secure.getInt(mContentResolver, settingName, 0)).isEqualTo(0);
    }

    @Test
    public void restoreHighTextContrastEnabled_currentlyDisabled_enableInRestoredFromAfterVanilla_dontSendNotification_hctShouldEnabled()
            throws ExecutionException, InterruptedException {
        BroadcastInterceptingContext.FutureIntent futureIntent =
                mInterceptingContext.nextBroadcastIntent(
                        SettingsHelper.HIGH_CONTRAST_TEXT_RESTORED_BROADCAST_ACTION);
        String settingName = Settings.Secure.ACCESSIBILITY_HIGH_TEXT_CONTRAST_ENABLED;
        Settings.Secure.putInt(mContentResolver, settingName, 0);

        mSettingsHelper.restoreValue(
                mInterceptingContext,
                mContentResolver,
                new ContentValues(2),
                Settings.Secure.getUriFor(settingName),
                settingName,
                String.valueOf(1),
                Build.VERSION_CODES.BAKLAVA);

        futureIntent.assertNotReceived();
        assertThat(Settings.Secure.getInt(mContentResolver, settingName, 0)).isEqualTo(1);
    }

    /** Tests for {@link Settings.Secure#ACCESSIBILITY_DISPLAY_MAGNIFICATION_SCALE}. */
    @Test
    public void
            testRestoreAccessibilityDisplayMagnificationScale_alreadyConfigured_doesNotRestoreValue()
                    throws Exception {
        float defaultSettingValue = setDefaultAccessibilityDisplayMagnificationScale();
        String settingName = Settings.Secure.ACCESSIBILITY_DISPLAY_MAGNIFICATION_SCALE;
        float restoreSettingValue = defaultSettingValue + 0.5f;

        // Simulate already configuring setting via SUW.
        float configuredSettingValue = defaultSettingValue + 1.0f;
        Settings.Secure.putFloat(mContentResolver, settingName, configuredSettingValue);

        mSettingsHelper.restoreValue(
                mInterceptingContext,
                mContentResolver,
                new ContentValues(2),
                Settings.Secure.getUriFor(settingName),
                settingName,
                String.valueOf(restoreSettingValue),
                Build.VERSION.SDK_INT);

        assertEquals(
                configuredSettingValue,
                Settings.Secure.getFloat(mContentResolver, settingName),
                FLOAT_TOLERANCE);
    }

    @Test
    public void
            testRestoreAccessibilityDisplayMagnificationScale_notAlreadyConfigured_restoresValue()
                    throws Exception {
        float defaultSettingValue = setDefaultAccessibilityDisplayMagnificationScale();
        String settingName = Settings.Secure.ACCESSIBILITY_DISPLAY_MAGNIFICATION_SCALE;
        float restoreSettingValue = defaultSettingValue + 0.5f;

        mSettingsHelper.restoreValue(
                mInterceptingContext,
                mContentResolver,
                new ContentValues(2),
                Settings.Secure.getUriFor(settingName),
                settingName,
                String.valueOf(restoreSettingValue),
                Build.VERSION.SDK_INT);

        assertEquals(
                restoreSettingValue,
                Settings.Secure.getFloat(mContentResolver, settingName),
                FLOAT_TOLERANCE);
    }

    /**
     * Simulate {@link Settings.Secure#ACCESSIBILITY_DISPLAY_MAGNIFICATION_SCALE} value at boot by
     * loading the default.
     *
     * @return the default value.
     */
    private float setDefaultAccessibilityDisplayMagnificationScale() {
        float defaultSettingValue =
                mInterceptingContext.getResources()
                        .getFraction(
                                R.fraction.def_accessibility_display_magnification_scale, 1, 1);
        Settings.Secure.putFloat(
                mContentResolver,
                Settings.Secure.ACCESSIBILITY_DISPLAY_MAGNIFICATION_SCALE,
                defaultSettingValue);
        return defaultSettingValue;
    }

    /** Tests for {@link Settings.Secure#ACCESSIBILITY_DISPLAY_MAGNIFICATION_NAVBAR_ENABLED}. */
    @Test
    public void
            testRestoreAccessibilityDisplayMagnificationNavbarEnabled_alreadyConfigured_doesNotRestoreValue()
                    throws Exception {
        String settingName = Settings.Secure.ACCESSIBILITY_DISPLAY_MAGNIFICATION_NAVBAR_ENABLED;
        // Simulate already configuring setting via SUW.
        int configuredSettingValue = 1;
        Settings.Secure.putInt(mContentResolver, settingName, configuredSettingValue);

        mSettingsHelper.restoreValue(
                mInterceptingContext,
                mContentResolver,
                new ContentValues(2),
                Settings.Secure.getUriFor(settingName),
                settingName,
                String.valueOf(0),
                Build.VERSION.SDK_INT);

        assertEquals(configuredSettingValue, Settings.Secure.getInt(mContentResolver, settingName));
    }

    @Test
    public void
            testRestoreAccessibilityDisplayMagnificationNavbarEnabled_notAlreadyConfigured_restoresValue()
                    throws Exception {
        String settingName = Settings.Secure.ACCESSIBILITY_DISPLAY_MAGNIFICATION_NAVBAR_ENABLED;
        int defaultSettingValue = 0;
        // Simulate system default at boot.
        Settings.Secure.putInt(mContentResolver, settingName, defaultSettingValue);

        int restoreSettingValue = 1;
        mSettingsHelper.restoreValue(
                mInterceptingContext,
                mContentResolver,
                new ContentValues(2),
                Settings.Secure.getUriFor(settingName),
                settingName,
                String.valueOf(restoreSettingValue),
                Build.VERSION.SDK_INT);

        assertEquals(restoreSettingValue, Settings.Secure.getInt(mContentResolver, settingName));
    }

    @Test
    public void restoreAccessibilityQsTargets_broadcastSent()
            throws ExecutionException, InterruptedException {
        final String settingName = Settings.Secure.ACCESSIBILITY_QS_TARGETS;
        final String restoreSettingValue = "com.android.server.accessibility/ColorInversion"
                + SettingsStringUtil.DELIMITER
                + "com.android.server.accessibility/ColorCorrectionTile";
        BroadcastInterceptingContext.FutureIntent futureIntent =
                mInterceptingContext.nextBroadcastIntent(Intent.ACTION_SETTING_RESTORED);

        mSettingsHelper.restoreValue(
                mInterceptingContext,
                mContentResolver,
                new ContentValues(2),
                Settings.Secure.getUriFor(settingName),
                settingName,
                restoreSettingValue,
                Build.VERSION.SDK_INT);

        Intent intentReceived = futureIntent.get();
        assertThat(intentReceived.getStringExtra(Intent.EXTRA_SETTING_NEW_VALUE))
                .isEqualTo(restoreSettingValue);
        assertThat(intentReceived.getIntExtra(
                Intent.EXTRA_SETTING_RESTORED_FROM_SDK_INT, /* defaultValue= */ 0))
                .isEqualTo(Build.VERSION.SDK_INT);
    }

    @Test
    public void restoreAccessibilityShortcutTargetService_broadcastSent()
            throws ExecutionException, InterruptedException {
        final String settingName = Settings.Secure.ACCESSIBILITY_SHORTCUT_TARGET_SERVICE;
        final String restoredValue = "com.android.a11y/Service";
        BroadcastInterceptingContext.FutureIntent futureIntent =
                mInterceptingContext.nextBroadcastIntent(Intent.ACTION_SETTING_RESTORED);

        mSettingsHelper.restoreValue(
                mInterceptingContext,
                mContentResolver,
                new ContentValues(2),
                Settings.Secure.getUriFor(settingName),
                settingName,
                restoredValue,
                Build.VERSION.SDK_INT);

        Intent intentReceived = futureIntent.get();
        assertThat(intentReceived.getStringExtra(Intent.EXTRA_SETTING_NEW_VALUE))
                .isEqualTo(restoredValue);
        assertThat(intentReceived.getIntExtra(
                Intent.EXTRA_SETTING_RESTORED_FROM_SDK_INT, /* defaultValue= */ 0))
                .isEqualTo(Build.VERSION.SDK_INT);
    }

    @Test
    public void restoreAccessibilityShortcutTargets_broadcastSent()
            throws ExecutionException, InterruptedException {
        final String settingName = Settings.Secure.ACCESSIBILITY_BUTTON_TARGETS;
        final String restoreSettingValue = "com.android.server.accessibility/ColorInversion"
                + SettingsStringUtil.DELIMITER
                + "com.android.server.accessibility/ColorCorrectionTile";
        BroadcastInterceptingContext.FutureIntent futureIntent =
                mInterceptingContext.nextBroadcastIntent(Intent.ACTION_SETTING_RESTORED);

        mSettingsHelper.restoreValue(
                mInterceptingContext,
                mContentResolver,
                new ContentValues(2),
                Settings.Secure.getUriFor(settingName),
                settingName,
                restoreSettingValue,
                Build.VERSION.SDK_INT);

        Intent intentReceived = futureIntent.get();
        assertThat(intentReceived.getStringExtra(Intent.EXTRA_SETTING_NEW_VALUE))
                .isEqualTo(restoreSettingValue);
        assertThat(intentReceived.getIntExtra(
                Intent.EXTRA_SETTING_RESTORED_FROM_SDK_INT, /* defaultValue= */ 0))
                .isEqualTo(Build.VERSION.SDK_INT);
    }

    @Test
    @EnableFlags(com.android.server.accessibility.Flags
            .FLAG_BOLD_TEXT_RETAINED_FROM_SUW_AFTER_RESTORE)
    public void restoreFontWeight_alreadyConfigured_doesNotRestore() throws Exception {
        int configuredValue = FontStyle.FONT_WEIGHT_BOLD - FontStyle.FONT_WEIGHT_NORMAL;
        String settingName = Settings.Secure.FONT_WEIGHT_ADJUSTMENT;
        Settings.Secure.putInt(mContentResolver, settingName, configuredValue);

        mSettingsHelper.restoreValue(
                mInterceptingContext,
                mContentResolver,
                new ContentValues(2),
                Settings.Secure.getUriFor(settingName),
                settingName,
                String.valueOf(0),
                Build.VERSION.SDK_INT);

        assertEquals(
                configuredValue,
                Settings.Secure.getInt(mContentResolver, settingName));
    }

    @Test
    @EnableFlags(com.android.graphics.surfaceflinger.flags.Flags
            .FLAG_IMPROVE_COLOR_CORRECTION_NON_DESKTOP)
    public void restoreColorCorrection_enabledToEnabled_noBroadcastAndUpdatesPromptStatus()
            throws ExecutionException, InterruptedException {
        // No need the migration prompt anymore, since users are already using color correction with
        // the new algorithm.
        verifyRestoreColorCorrection(
                /* currentEnabled= */ 1,
                /* restoredValue= */ "1",
                /* restoredPromptStatus= */ null,
                /* restoredFromSdk= */ Build.VERSION_CODES.BAKLAVA,
                /* expectedEnabled= */ 1,
                /* expectedBroadcast= */ false,
                /* expectedPromptStatus= */
                Settings.Secure.ACCESSIBILITY_COLOR_CORRECTION_PROMPT_STATUS_UNNECESSARY);
    }

    @Test
    @EnableFlags(com.android.graphics.surfaceflinger.flags.Flags
            .FLAG_IMPROVE_COLOR_CORRECTION_NON_DESKTOP)
    public void restoreColorCorrection_disabledToEnabled_beforeCinnamonBun_sendsBroadcast()
            throws ExecutionException, InterruptedException {
        // It's expected that we send the broadcast and keep the prompt status UNKNOWN, so that the
        // receiver could get the UNKNOWN to show the notification and update the status to SHOWN.
        verifyRestoreColorCorrection(
                /* currentEnabled= */ 0,
                /* restoredValue= */ "1",
                /* restoredPromptStatus= */ null,
                /* restoredFromSdk= */ Build.VERSION_CODES.BAKLAVA,
                /* expectedEnabled= */ 1,
                /* expectedBroadcast= */ true,
                /* expectedPromptStatus= */
                Settings.Secure.ACCESSIBILITY_COLOR_CORRECTION_PROMPT_STATUS_UNKNOWN);
    }

    @Test
    @EnableFlags(com.android.graphics.surfaceflinger.flags.Flags
            .FLAG_IMPROVE_COLOR_CORRECTION_NON_DESKTOP)
    public void restoreColorCorrection_disabledToEnabled_cinnamonBun_noBroadcast()
            throws ExecutionException, InterruptedException {
        // No need the migration prompt anymore, since users already used color correction with the
        // new algorithm.
        verifyRestoreColorCorrection(
                /* currentEnabled= */ 0,
                /* restoredValue= */ "1",
                /* restoredPromptStatus= */ null,
                /* restoredFromSdk= */ Build.VERSION_CODES.CINNAMON_BUN,
                /* expectedEnabled= */ 1,
                /* expectedBroadcast= */ false,
                /* expectedPromptStatus= */
                Settings.Secure.ACCESSIBILITY_COLOR_CORRECTION_PROMPT_STATUS_UNNECESSARY);
    }

    @Test
    @EnableFlags(com.android.graphics.surfaceflinger.flags.Flags
            .FLAG_IMPROVE_COLOR_CORRECTION_NON_DESKTOP)
    public void restoreColorCorrection_disabledToEnabled_afterCinnamonBun_noBroadcast()
            throws ExecutionException, InterruptedException {
        // No need the migration prompt anymore, since users already used color correction with the
        // new algorithm.
        verifyRestoreColorCorrection(
                /* currentEnabled= */ 0,
                /* restoredValue= */ "1",
                /* restoredPromptStatus= */ null,
                /* restoredFromSdk= */ (Build.VERSION_CODES.CINNAMON_BUN + 1),
                /* expectedEnabled= */ 1,
                /* expectedBroadcast= */ false,
                /* expectedPromptStatus= */
                Settings.Secure.ACCESSIBILITY_COLOR_CORRECTION_PROMPT_STATUS_UNNECESSARY);
    }

    @Test
    @EnableFlags(com.android.graphics.surfaceflinger.flags.Flags
            .FLAG_IMPROVE_COLOR_CORRECTION_NON_DESKTOP)
    public void restoreColorCorrection_disabledToEnabled_alreadyPrompted_noBroadcast()
            throws ExecutionException, InterruptedException {
        final int shown = Settings.Secure.ACCESSIBILITY_COLOR_CORRECTION_PROMPT_STATUS_SHOWN;
        verifyRestoreColorCorrection(
                /* currentEnabled= */ 0,
                /* restoredValue= */ "1",
                /* restoredPromptStatus= */ shown,
                /* restoredFromSdk= */ Build.VERSION_CODES.BAKLAVA,
                /* expectedEnabled= */ 1,
                /* expectedBroadcast= */ false,
                /* expectedPromptStatus= */ shown);
    }

    @Test
    @EnableFlags(com.android.graphics.surfaceflinger.flags.Flags
            .FLAG_IMPROVE_COLOR_CORRECTION_NON_DESKTOP)
    public void restoreColorCorrection_disabledToDisabled_noBroadcastAndKeepsPromptStatus()
            throws ExecutionException, InterruptedException {
        final int unknown = Settings.Secure.ACCESSIBILITY_COLOR_CORRECTION_PROMPT_STATUS_UNKNOWN;
        verifyRestoreColorCorrection(
                /* currentEnabled= */ 0,
                /* restoredValue= */ "0",
                /* restoredPromptStatus= */ unknown,
                /* restoredFromSdk= */ Build.VERSION_CODES.BAKLAVA,
                /* expectedEnabled= */ 0,
                /* expectedBroadcast= */ false,
                /* expectedPromptStatus= */ unknown);
    }

    @Test
    @EnableFlags(com.android.graphics.surfaceflinger.flags.Flags
            .FLAG_IMPROVE_COLOR_CORRECTION_NON_DESKTOP)
    public void restoreColorCorrection_invalidRestoredValue_noBroadcast()
            throws ExecutionException, InterruptedException {
        // We expect the prompt status to be UNKNOWN because Settings.Secure.getInt returns the
        // fallback value UNKNOWN when null settings.
        verifyRestoreColorCorrection(
                /* currentEnabled= */ 0,
                /* restoredValue= */ "invalid_value",
                /* restoredPromptStatus= */ null,
                /* restoredFromSdk= */ Build.VERSION_CODES.BAKLAVA,
                /* expectedEnabled= */ 0,
                /* expectedBroadcast= */ false,
                /* expectedPromptStatus= */
                Settings.Secure.ACCESSIBILITY_COLOR_CORRECTION_PROMPT_STATUS_UNKNOWN);
    }

    private void verifyRestoreColorCorrection(
            int currentEnabled,
            String restoredValue,
            Integer restoredPromptStatus,
            int restoredFromSdk,
            int expectedEnabled,
            boolean expectedBroadcast,
            int expectedPromptStatus)
            throws ExecutionException, InterruptedException {
        BroadcastInterceptingContext.FutureIntent futureIntent =
                mInterceptingContext.nextBroadcastIntent(
                        SettingsHelper.COLOR_CORRECTION_RESTORED_BROADCAST_ACTION);
        String settingName = Settings.Secure.ACCESSIBILITY_DISPLAY_DALTONIZER_ENABLED;
        Settings.Secure.putInt(mContentResolver, settingName, currentEnabled);

        if (restoredPromptStatus == null) {
            Settings.Secure.putString(mContentResolver,
                    Settings.Secure.ACCESSIBILITY_COLOR_CORRECTION_PROMPT_STATUS,
                    null);
        } else {
            Settings.Secure.putInt(mContentResolver,
                    Settings.Secure.ACCESSIBILITY_COLOR_CORRECTION_PROMPT_STATUS,
                    restoredPromptStatus);
        }

        mSettingsHelper.restoreValue(
                mInterceptingContext,
                mContentResolver,
                new ContentValues(2),
                Settings.Secure.getUriFor(settingName),
                settingName,
                restoredValue,
                restoredFromSdk);

        if (expectedBroadcast) {
            Intent intentReceived = futureIntent.get();
            assertThat(intentReceived).isNotNull();
            assertThat(intentReceived.getPackage()).isNotNull();
        } else {
            futureIntent.assertNotReceived();
        }
        assertThat(Settings.Secure.getInt(mContentResolver, settingName, 0))
                .isEqualTo(expectedEnabled);
        assertThat(Settings.Secure.getInt(mContentResolver,
                Settings.Secure.ACCESSIBILITY_COLOR_CORRECTION_PROMPT_STATUS,
                Settings.Secure.ACCESSIBILITY_COLOR_CORRECTION_PROMPT_STATUS_UNKNOWN))
                .isEqualTo(expectedPromptStatus);
    }

    @Test
    @EnableFlags(android.view.accessibility.Flags.FLAG_ENABLE_COLOR_FILTER)
    public void restoreAccessibilityColorFilterEnabled() {
        String settingName = Settings.Secure.ACCESSIBILITY_COLOR_FILTER_ENABLED;
        mSettingsHelper.restoreValue(
                mInterceptingContext,
                mContentResolver,
                new ContentValues(2),
                Settings.Secure.getUriFor(settingName),
                settingName,
                String.valueOf(1),
                Build.VERSION_CODES.CUR_DEVELOPMENT);
        assertThat(Settings.Secure.getInt(mContentResolver, settingName, 0)).isEqualTo(1);
    }

    @Test
    @EnableFlags(android.view.accessibility.Flags.FLAG_ENABLE_COLOR_FILTER)
    public void restoreAccessibilityColorFilter() {
        String settingName = Settings.Secure.ACCESSIBILITY_COLOR_FILTER;
        mSettingsHelper.restoreValue(
                mInterceptingContext,
                mContentResolver,
                new ContentValues(2),
                Settings.Secure.getUriFor(settingName),
                settingName,
                String.valueOf(111111),
                Build.VERSION_CODES.CUR_DEVELOPMENT);
        assertThat(Settings.Secure.getString(mContentResolver, settingName))
                .isEqualTo(String.valueOf(111111));
    }
}
