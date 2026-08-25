/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.internal.app;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withId;

import static com.google.common.truth.Truth.assertThat;

import static org.hamcrest.CoreMatchers.not;
import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.Activity;
import android.app.ActivityOptions;
import android.app.KeyguardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentSender;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.VersionedPackage;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.PorterDuffColorFilter;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricPrompt;
import android.os.BadParcelableException;
import android.os.Bundle;
import android.os.RemoteException;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.provider.Settings;
import android.security.Flags;
import android.security.applock.AppLockManager;
import android.security.applock.IAppLockManager;
import android.security.applock.IPackageLockedStateListener;
import android.util.PluralsMessageFormatter;
import android.view.ContextThemeWrapper;
import android.view.Display;
import android.view.View;
import android.view.WindowInsetsController;
import android.widget.ImageView;
import android.widget.TextView;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import androidx.annotation.NonNull;
import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.platform.app.InstrumentationRegistry;

import com.android.internal.R;
import com.android.internal.app.LockedAppActivity.ActivityMode;

import com.google.testing.junit.testparameterinjector.TestParameter;
import com.google.testing.junit.testparameterinjector.TestParameterInjector;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.Arrays;
import java.util.Collections;
import java.util.Map;

@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(TestParameterInjector.class)
public class LockedAppActivityTest {
    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private static final String SYSTEM_PACKAGE_NAME = "android";
    private static final String TEST_PACKAGE_NAME = "com.android.test";
    private static final String TEST_APP_LABEL = "Test App";
    private static final int TEST_USER_ID = 1;
    private static final String TEST_SETTINGS_PACKAGE_NAME = "com.android.settings.test";
    private static final String TEST_SETTINGS_APP_LABEL = "Settings Test";
    private static final String PLURALS_COUNT = "count";
    private static final String PLURALS_APP_1 = "app1";
    private static final String PLURALS_APP_2 = "app2";
    private static final String PLURALS_APP_3 = "app3";

    private final Context mContext = ApplicationProvider.getApplicationContext();

    private ApplicationInfo mApplicationInfo;
    private AutoCloseable mMockCloseable;
    private ArgumentCaptor<OnBackInvokedCallback> mBackInvokedCallbackCaptor;
    private TestLockedAppActivityInjector mTestInjector;

    private AppLockManager mAppLockManager;
    @Mock
    private IAppLockManager mIAppLockManager;
    @Mock
    private BiometricPrompt mBiometricPrompt;
    @Mock
    private BiometricPrompt.Builder mBiometricPromptBuilder;
    @Mock
    private Drawable mDrawable;
    @Mock
    private IntentSender mIntentSender;
    @Mock
    private OnBackInvokedDispatcher mOnBackInvokedDispatcher;
    @Mock
    private PackageManager mPackageManager;
    @Mock
    private PackageInstaller mPackageInstaller;
    @Mock
    private IntentSender mUninstallStatusReceiver;
    @Mock
    private KeyguardManager mKeyguardManager;

    @Before
    public void setUp() throws Exception {
        mMockCloseable = MockitoAnnotations.openMocks(this);
        mAppLockManager = new AppLockManager(mIAppLockManager);

        mBackInvokedCallbackCaptor = ArgumentCaptor.forClass(OnBackInvokedCallback.class);

        mApplicationInfo = spy(new ApplicationInfo());
        when(mPackageManager.getApplicationIcon(eq(TEST_PACKAGE_NAME))).thenReturn(mDrawable);
        when(mPackageManager.getApplicationInfo(eq(TEST_PACKAGE_NAME),
                anyInt())).thenReturn(mApplicationInfo);
        when(mApplicationInfo.loadLabel(mPackageManager)).thenReturn(TEST_APP_LABEL);

        // Mock PackageInstaller for uninstall tests.
        when(mPackageManager.getPackageInstaller()).thenReturn(mPackageInstaller);

        // Default to the package being locked. Tests that need a different state can override.
        when(mIAppLockManager.isPackageLocked(TEST_PACKAGE_NAME, TEST_USER_ID)).thenReturn(true);

        // Default to single visible package locked.
        when(mIAppLockManager.getPackagesWithVisibleAppLockOverlay(TEST_USER_ID))
                .thenReturn(Collections.singletonList(TEST_PACKAGE_NAME));

        // Default to keyguard not locked. Tests that need keyguard locked can override.
        when(mKeyguardManager.isKeyguardLocked()).thenReturn(false);

        // Mock Settings app icon and label for multi-app prompt.
        final ResolveInfo settingsResolveInfo = new ResolveInfo();
        settingsResolveInfo.activityInfo = new ActivityInfo();
        settingsResolveInfo.activityInfo.packageName = TEST_SETTINGS_PACKAGE_NAME;
        when(mPackageManager.resolveActivityAsUser(argThat(intent -> intent != null && Settings
                .ACTION_SETTINGS.equals(intent.getAction())), any(), eq(TEST_USER_ID))).thenReturn(
                        settingsResolveInfo);

        final ApplicationInfo settingsAppInfo = spy(new ApplicationInfo());
        when(mPackageManager.getApplicationInfo(eq(TEST_SETTINGS_PACKAGE_NAME), anyInt()))
                .thenReturn(settingsAppInfo);
        when(settingsAppInfo.loadLabel(mPackageManager)).thenReturn(TEST_SETTINGS_APP_LABEL);
        when(mPackageManager.getApplicationIcon(eq(TEST_SETTINGS_PACKAGE_NAME))).thenReturn(
                mDrawable);

        // Mock the BiometricPrompt and its builder to prevent the actual prompt from showing.
        when(mBiometricPromptBuilder.setTitle(any())).thenReturn(mBiometricPromptBuilder);
        when(mBiometricPromptBuilder.setDescription(any())).thenReturn(mBiometricPromptBuilder);
        when(mBiometricPromptBuilder.setLogoDescription(any())).thenReturn(mBiometricPromptBuilder);
        when(mBiometricPromptBuilder.setLogoBitmap(any())).thenReturn(mBiometricPromptBuilder);
        when(mBiometricPromptBuilder.setAllowedAuthenticators(anyInt())).thenReturn(
                mBiometricPromptBuilder);
        when(mBiometricPromptBuilder.build()).thenReturn(mBiometricPrompt);

        // Set up the LockedAppActivity with the test injector.
        mTestInjector = new TestLockedAppActivityInjector();
        LockedAppActivity.setInjectorForTesting(mTestInjector);
    }

    @After
    public void tearDown() throws Exception {
        LockedAppActivity.setInjectorForTesting(null);
        mMockCloseable.close();
    }

    @Test
    public void createIntent_returnsCorrectLockedAppActivityIntent() {
        Intent intent = LockedAppActivity.createLockedAppActivityIntent(TEST_PACKAGE_NAME,
                TEST_USER_ID, mIntentSender);
        ComponentName expectedComponentName = new ComponentName(SYSTEM_PACKAGE_NAME,
                LockedAppActivity.class.getName());

        assertThat(intent).isNotNull();
        assertThat(intent.getComponent()).isEqualTo(expectedComponentName);
        assertThat(intent.getStringExtra(Intent.EXTRA_PACKAGE_NAME)).isEqualTo(TEST_PACKAGE_NAME);
        assertThat(intent.hasExtra(Intent.EXTRA_USER_ID)).isTrue();
        assertThat(intent.getIntExtra(Intent.EXTRA_USER_ID, -1)).isEqualTo(TEST_USER_ID);
        assertThat(intent.getParcelableExtra(Intent.EXTRA_INTENT,
                IntentSender.class)).isEqualTo(mIntentSender);
        assertThat(intent.getFlags()).isEqualTo(Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
    }

    @Test
    public void createIntent_withNullPackageName_throws() {
        assertThrows(NullPointerException.class, () ->
                LockedAppActivity.createLockedAppActivityIntent(null, TEST_USER_ID, mIntentSender));
    }

    @Test
    public void createIntent_withNullIntentSender_returnsCorrectLockedAppActivityIntent() {
        Intent intent = LockedAppActivity.createLockedAppActivityIntent(TEST_PACKAGE_NAME,
                TEST_USER_ID, /* target= */ null);
        ComponentName expectedComponentName = new ComponentName(SYSTEM_PACKAGE_NAME,
                LockedAppActivity.class.getName());

        assertThat(intent).isNotNull();
        assertThat(intent.getComponent()).isEqualTo(expectedComponentName);
        assertThat(intent.getStringExtra(Intent.EXTRA_PACKAGE_NAME)).isEqualTo(TEST_PACKAGE_NAME);
        assertThat(intent.hasExtra(Intent.EXTRA_USER_ID)).isTrue();
        assertThat(intent.getIntExtra(Intent.EXTRA_USER_ID, -1)).isEqualTo(TEST_USER_ID);
        assertThat(intent.getParcelableExtra(Intent.EXTRA_INTENT, IntentSender.class)).isNull();
        assertThat(intent.getFlags()).isEqualTo(Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void launchActivity_withKeyguardLocked_requestsDismissKeyguard(
            @TestParameter ActivityMode activityMode) {
        when(mKeyguardManager.isKeyguardLocked()).thenReturn(true);
        Intent intent = createTestLockedAppActivityIntent(activityMode);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            verify(mKeyguardManager).requestDismissKeyguard(any(), any());
            verify(mBiometricPrompt, never()).authenticateUser(any(), any(), any(), anyInt());
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void keyguardDismissSucceeded_showsBiometricPrompt(
            @TestParameter ActivityMode activityMode) {
        when(mKeyguardManager.isKeyguardLocked()).thenReturn(true);
        Intent intent = createTestLockedAppActivityIntent(activityMode);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            ArgumentCaptor<KeyguardManager.KeyguardDismissCallback> captor =
                    ArgumentCaptor.forClass(KeyguardManager.KeyguardDismissCallback.class);
            verify(mKeyguardManager).requestDismissKeyguard(any(), captor.capture());

            when(mKeyguardManager.isKeyguardLocked()).thenReturn(false);
            captor.getValue().onDismissSucceeded();

            verify(mBiometricPrompt).authenticateUser(any(), any(), any(), eq(TEST_USER_ID));
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void keyguardDismissSucceeded_whenActivityFinishing_doesNotShowBiometricPrompt(
            @TestParameter ActivityMode activityMode) {
        when(mKeyguardManager.isKeyguardLocked()).thenReturn(true);
        Intent intent = createTestLockedAppActivityIntent(activityMode);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            ArgumentCaptor<KeyguardManager.KeyguardDismissCallback> captor =
                    ArgumentCaptor.forClass(KeyguardManager.KeyguardDismissCallback.class);
            verify(mKeyguardManager).requestDismissKeyguard(any(), captor.capture());

            when(mKeyguardManager.isKeyguardLocked()).thenReturn(false);
            scenario.onActivity(activity -> activity.finish());
            captor.getValue().onDismissSucceeded();

            verify(mBiometricPrompt, never()).authenticateUser(any(), any(), any(), anyInt());
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void keyguardDismissSucceeded_whenActivityDestroyed_doesNotShowBiometricPrompt(
            @TestParameter ActivityMode activityMode) {
        when(mKeyguardManager.isKeyguardLocked()).thenReturn(true);
        Intent intent = createTestLockedAppActivityIntent(activityMode);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            ArgumentCaptor<KeyguardManager.KeyguardDismissCallback> captor =
                    ArgumentCaptor.forClass(KeyguardManager.KeyguardDismissCallback.class);
            verify(mKeyguardManager).requestDismissKeyguard(any(), captor.capture());

            when(mKeyguardManager.isKeyguardLocked()).thenReturn(false);
            scenario.moveToState(Lifecycle.State.DESTROYED);
            captor.getValue().onDismissSucceeded();

            verify(mBiometricPrompt, never()).authenticateUser(any(), any(), any(), anyInt());
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void keyguardDismissFailed_inInterceptAndClearStorageModes_finishesWithoutShowingPrompt(
            @TestParameter(value = {"INTERCEPT", "CLEAR_STORAGE"}) ActivityMode activityMode,
            @TestParameter KeyguardDismissFailureMode failureMode) {
        when(mKeyguardManager.isKeyguardLocked()).thenReturn(true);
        Intent intent = createTestLockedAppActivityIntent(activityMode);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            ArgumentCaptor<KeyguardManager.KeyguardDismissCallback> captor =
                    ArgumentCaptor.forClass(KeyguardManager.KeyguardDismissCallback.class);
            verify(mKeyguardManager).requestDismissKeyguard(any(), captor.capture());

            triggerKeyguardDismissFailure(captor.getValue(), failureMode);

            verify(mBiometricPrompt, never()).authenticateUser(any(), any(), any(), anyInt());
            scenario.onActivity(activity -> assertThat(activity.isFinishing()).isTrue());
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void keyguardDismissFailed_inUninstallMode_sendsAbortAndFinishes(
            @TestParameter KeyguardDismissFailureMode failureMode) throws Exception {
        when(mKeyguardManager.isKeyguardLocked()).thenReturn(true);
        Intent intent = createTestLockedAppActivityIntent(ActivityMode.UNINSTALL);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            ArgumentCaptor<KeyguardManager.KeyguardDismissCallback> captor =
                    ArgumentCaptor.forClass(KeyguardManager.KeyguardDismissCallback.class);
            verify(mKeyguardManager).requestDismissKeyguard(any(), captor.capture());

            triggerKeyguardDismissFailure(captor.getValue(), failureMode);

            verify(mUninstallStatusReceiver).sendIntent(
                    /* context= */ any(),
                    /* code= */ eq(0),
                    argThat(result -> result.getIntExtra(PackageInstaller.EXTRA_STATUS, 0)
                            == PackageInstaller.STATUS_FAILURE_ABORTED),
                    /* onFinished= */ any(),
                    /* handler= */ any());
            scenario.onActivity(activity -> assertThat(activity.isFinishing()).isTrue());
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void keyguardDismissFailed_inLockedTaskMode_doesNotFinish(
            @TestParameter KeyguardDismissFailureMode failureMode) {
        when(mKeyguardManager.isKeyguardLocked()).thenReturn(true);
        Intent intent = createTestLockedAppActivityIntent(ActivityMode.LOCKED_TASK);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            ArgumentCaptor<KeyguardManager.KeyguardDismissCallback> captor =
                    ArgumentCaptor.forClass(KeyguardManager.KeyguardDismissCallback.class);
            verify(mKeyguardManager).requestDismissKeyguard(any(), captor.capture());

            triggerKeyguardDismissFailure(captor.getValue(), failureMode);

            verify(mBiometricPrompt, never()).authenticateUser(any(), any(), any(), anyInt());
            scenario.onActivity(activity -> assertThat(activity.isFinishing()).isFalse());
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void launchActivity_withoutIntentExtraPackageName_finishes(
            @TestParameter ActivityMode activityMode) {
        Intent intent = createBaseTestLockedAppActivityIntent();
        intent.putExtra(Intent.EXTRA_USER_ID, TEST_USER_ID);
        if (activityMode == ActivityMode.INTERCEPT) {
            intent.putExtra(Intent.EXTRA_INTENT, mIntentSender);
        }

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            assertThat(scenario.getState()).isEqualTo(Lifecycle.State.DESTROYED);
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void launchActivity_withoutIntentExtraUserId_finishes(
            @TestParameter ActivityMode activityMode) {
        Intent intent = createBaseTestLockedAppActivityIntent();
        intent.putExtra(Intent.EXTRA_PACKAGE_NAME, TEST_PACKAGE_NAME);
        if (activityMode == ActivityMode.INTERCEPT) {
            intent.putExtra(Intent.EXTRA_INTENT, mIntentSender);
        }

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            assertThat(scenario.getState()).isEqualTo(Lifecycle.State.DESTROYED);
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void launchActivity_inUninstallMode_withoutRequiredExtras_finishes() {
        Intent intent = createTestLockedAppActivityIntent(ActivityMode.UNINSTALL);
        intent.removeExtra(LockedAppActivity.EXTRA_VERSIONED_PACKAGE);
        intent.removeExtra(LockedAppActivity.EXTRA_STATUS_RECEIVER);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            assertThat(scenario.getState()).isEqualTo(Lifecycle.State.DESTROYED);
            verify(mPackageInstaller, never()).uninstall(any(VersionedPackage.class), anyInt(),
                    any());
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void launchActivity_inTranslucentModes_setsCorrectThemeAndIsTranslucent(
            @TestParameter(value = {"INTERCEPT", "UNINSTALL", "CLEAR_STORAGE"}) ActivityMode
                    activityMode) {
        Intent intent = createTestLockedAppActivityIntent(activityMode);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            assertThat(mTestInjector.getThemeResId()).isEqualTo(
                    android.R.style.Theme_DeviceDefault_Panel);
            assertThat(mTestInjector.isTranslucent()).isTrue();
            assertThat(mTestInjector.getContentViewId()).isEqualTo(0);
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void onConfigurationChanged_inTranslucentModes_retainsThemeAndTranslucency(
            @TestParameter(value = {"INTERCEPT", "UNINSTALL", "CLEAR_STORAGE"}) ActivityMode
                    activityMode) {
        Intent intent = createTestLockedAppActivityIntent(activityMode);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            scenario.onActivity(activity -> {
                activity.onConfigurationChanged(new Configuration());

                assertThat(mTestInjector.getThemeResId()).isEqualTo(
                        android.R.style.Theme_DeviceDefault_Panel);
                assertThat(mTestInjector.isTranslucent()).isTrue();
                assertThat(mTestInjector.getContentViewId()).isEqualTo(0);
            });
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void launchActivity_inLockedTaskMode_setsCorrectThemeAndContentView() {
        Intent intent = createTestLockedAppActivityIntent(ActivityMode.LOCKED_TASK);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            assertThat(mTestInjector.getThemeResId()).isEqualTo(
                    android.R.style.Theme_DeviceDefault_NoActionBar);
            assertThat(mTestInjector.getContentViewId()).isEqualTo(
                    R.layout.locked_app_activity_layout);
            assertThat(mTestInjector.isTranslucent()).isFalse();
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void launchActivity_inLockedTaskMode_singleThemeLightApp_appliesLightAppearance() {
        final int targetAppearance = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS;
        final Intent intent = createTestLockedAppActivityIntent(ActivityMode.LOCKED_TASK)
                .putExtra(LockedAppActivity.EXTRA_TARGET_APP_SYSTEM_BARS_APPEARANCE,
                        targetAppearance);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            scenario.onActivity(activity -> verifyThemedColors(activity,
                    Configuration.UI_MODE_NIGHT_NO));
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void launchActivity_inLockedTaskMode_singleThemeLightApp_inDarkMode_lightAppearance() {
        final Intent intent = createTestLockedAppActivityIntent(
                ActivityMode.LOCKED_TASK, LockedAppActivity.DEFAULT_TARGET_APP_BACKGROUND_COLOR,
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS);
        verifyResolvedNightModeOnDarkDevice(intent, Configuration.UI_MODE_NIGHT_NO);
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void
            launchActivity_inLockedTaskMode_singleThemeLightNavBarApp_inDarkMode_lightAppearance() {
        final Intent intent = createTestLockedAppActivityIntent(
                ActivityMode.LOCKED_TASK, LockedAppActivity.DEFAULT_TARGET_APP_BACKGROUND_COLOR,
                WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
        verifyResolvedNightModeOnDarkDevice(intent, Configuration.UI_MODE_NIGHT_NO);
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void launchActivity_inLockedTaskMode_opaqueBarsApp_inLightMode_retainsLightAppearance() {
        final Intent intent = createTestLockedAppActivityIntent(
                ActivityMode.LOCKED_TASK, LockedAppActivity.DEFAULT_TARGET_APP_BACKGROUND_COLOR,
                WindowInsetsController.APPEARANCE_OPAQUE_STATUS_BARS);
        verifyResolvedNightModeOnLightDevice(intent, Configuration.UI_MODE_NIGHT_NO);
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void launchActivity_inLockedTaskMode_darkBackgroundColor_inLightMode_darkAppearance() {
        final Intent intent = createTestLockedAppActivityIntent(
                ActivityMode.LOCKED_TASK, Color.DKGRAY,
                LockedAppActivity.DEFAULT_TARGET_APP_APPEARANCE);
        verifyResolvedNightModeOnLightDevice(intent, Configuration.UI_MODE_NIGHT_YES);
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void launchActivity_inLockedTaskMode_lightBackgroundColor_inLightMode_lightAppearance() {
        final Intent intent = createTestLockedAppActivityIntent(
                ActivityMode.LOCKED_TASK, Color.LTGRAY,
                LockedAppActivity.DEFAULT_TARGET_APP_APPEARANCE);
        verifyResolvedNightModeOnLightDevice(intent, Configuration.UI_MODE_NIGHT_NO);
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void launchActivity_inLockedTaskMode_singleThemeDarkApp_inLightMode_darkAppearance() {
        final Intent intent = createTestLockedAppActivityIntent(
                ActivityMode.LOCKED_TASK, Color.BLACK,
                WindowInsetsController.APPEARANCE_OPAQUE_STATUS_BARS);
        verifyResolvedNightModeOnLightDevice(intent, Configuration.UI_MODE_NIGHT_YES);
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void
            launchActivity_inLockedTaskMode_appearancePrecedesBackgroundColor_lightAppearance() {
        final Intent intent = createTestLockedAppActivityIntent(
                ActivityMode.LOCKED_TASK, Color.DKGRAY,
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS);
        verifyResolvedNightModeOnDarkDevice(intent, Configuration.UI_MODE_NIGHT_NO);
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void launchActivity_inLockedTaskMode_multiThemeApp_inDarkMode_retainsDarkAppearance() {
        final Intent intent = createTestLockedAppActivityIntent(
                ActivityMode.LOCKED_TASK, LockedAppActivity.DEFAULT_TARGET_APP_BACKGROUND_COLOR,
                LockedAppActivity.DEFAULT_TARGET_APP_APPEARANCE);
        verifyResolvedNightModeOnDarkDevice(intent, Configuration.UI_MODE_NIGHT_YES);
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void launchActivity_inLockedTaskMode_multiThemeApp_inLightMode_retainsLightAppearance() {
        final Intent intent = createTestLockedAppActivityIntent(
                ActivityMode.LOCKED_TASK, LockedAppActivity.DEFAULT_TARGET_APP_BACKGROUND_COLOR,
                LockedAppActivity.DEFAULT_TARGET_APP_APPEARANCE);
        verifyResolvedNightModeOnLightDevice(intent, Configuration.UI_MODE_NIGHT_NO);
    }

    private void verifyResolvedNightModeOnLightDevice(Intent intent, int expectedOverlayNightMode) {
        verifyResolvedNightMode(intent, Configuration.UI_MODE_NIGHT_NO, expectedOverlayNightMode);
    }

    private void verifyResolvedNightModeOnDarkDevice(Intent intent, int expectedOverlayNightMode) {
        verifyResolvedNightMode(intent, Configuration.UI_MODE_NIGHT_YES, expectedOverlayNightMode);
    }

    private void verifyResolvedNightMode(Intent intent, int initialNightMode,
            int expectedNightMode) {
        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            scenario.onActivity(activity -> {
                setNightModeConfiguration(activity, initialNightMode);
                verifyThemedColors(activity, expectedNightMode);
            });
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void onConfigurationChanged_inLockedTaskMode_reEvaluatesThemeAndUpdatesColors() {
        final int targetAppearance = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS;
        final Intent intent = createTestLockedAppActivityIntent(ActivityMode.LOCKED_TASK)
                .putExtra(LockedAppActivity.EXTRA_TARGET_APP_SYSTEM_BARS_APPEARANCE,
                        targetAppearance);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            scenario.onActivity(activity -> {
                final Configuration newConfig = new Configuration(
                        activity.getResources().getConfiguration());
                newConfig.uiMode = (newConfig.uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                        | Configuration.UI_MODE_NIGHT_YES;
                activity.onConfigurationChanged(newConfig);
                verifyThemedColors(activity, Configuration.UI_MODE_NIGHT_NO);
            });
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void onConfigurationChanged_inLockedTaskMode_retainsThemeAndContentView() {
        Intent intent = createTestLockedAppActivityIntent(ActivityMode.LOCKED_TASK);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            scenario.onActivity(activity -> {
                mTestInjector.resetSetContentViewCount();

                activity.onConfigurationChanged(new Configuration());

                assertThat(mTestInjector.getThemeResId()).isEqualTo(
                        android.R.style.Theme_DeviceDefault_NoActionBar);
                assertThat(mTestInjector.getContentViewId()).isEqualTo(
                        R.layout.locked_app_activity_layout);
                assertThat(mTestInjector.isTranslucent()).isFalse();
                assertThat(mTestInjector.getSetContentViewCount()).isEqualTo(1);
            });
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void launchActivity_inLockedTaskMode_onExternalDisplay_showsExternalDisplayMessage() {
        mTestInjector.setDisplayId(Display.DEFAULT_DISPLAY + 1);
        Intent intent = createTestLockedAppActivityIntent(ActivityMode.LOCKED_TASK);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            onView(withId(R.id.locked_app_activity_external_display_message_id))
                    .check(matches(isDisplayed()));
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void launchActivity_inLockedTaskMode_onDefaultDisplay_hidesExternalDisplayMessage() {
        mTestInjector.setDisplayId(Display.DEFAULT_DISPLAY);
        Intent intent = createTestLockedAppActivityIntent(ActivityMode.LOCKED_TASK);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            onView(withId(R.id.locked_app_activity_external_display_message_id))
                    .check(matches(not(isDisplayed())));
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void onConfigurationChanged_inLockedTaskMode_updatesExternalDisplayMessageVisibility() {
        mTestInjector.setDisplayId(Display.DEFAULT_DISPLAY);
        Intent intent = createTestLockedAppActivityIntent(ActivityMode.LOCKED_TASK);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            onView(withId(R.id.locked_app_activity_external_display_message_id))
                    .check(matches(not(isDisplayed())));

            mTestInjector.setDisplayId(Display.DEFAULT_DISPLAY + 1);

            scenario.onActivity(activity -> activity.onConfigurationChanged(new Configuration()));

            onView(withId(R.id.locked_app_activity_external_display_message_id))
                    .check(matches(isDisplayed()));
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void launchActivity_withPackageUnlocked_finishes(
            @TestParameter(value = {"INTERCEPT", "LOCKED_TASK"}) ActivityMode activityMode)
            throws RemoteException {
        Intent intent = createTestLockedAppActivityIntent(activityMode);
        when(mIAppLockManager.isPackageLocked(TEST_PACKAGE_NAME, TEST_USER_ID)).thenReturn(false);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            assertThat(scenario.getState()).isEqualTo(Lifecycle.State.DESTROYED);
            if (activityMode == ActivityMode.INTERCEPT) {
                assertThat(mTestInjector.wasTargetIntentSent()).isTrue();
                assertThat(mTestInjector.wasFinishingWhenIntentSent()).isTrue();
            } else {
                assertThat(mTestInjector.wasTargetIntentSent()).isFalse();
            }
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void launchActivity_inTargetTask_withPackageUnlocked_finishesBeforeSendingIntent()
            throws RemoteException {
        Intent intent = createTestLockedAppActivityIntent(ActivityMode.INTERCEPT)
                .putExtra(LockedAppActivity.EXTRA_IN_TARGET_TASK, true);
        when(mIAppLockManager.isPackageLocked(TEST_PACKAGE_NAME, TEST_USER_ID)).thenReturn(false);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            assertThat(scenario.getState()).isEqualTo(Lifecycle.State.DESTROYED);
            assertThat(mTestInjector.wasTargetIntentSent()).isTrue();
            assertThat(mTestInjector.wasFinishingWhenIntentSent()).isTrue();
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void launchActivity_inTargetTask_withExpectsResult_sendsIntentBeforeFinishing()
            throws RemoteException {
        Intent intent = createTestLockedAppActivityIntent(ActivityMode.INTERCEPT)
                .putExtra(LockedAppActivity.EXTRA_IN_TARGET_TASK, true)
                .putExtra(LockedAppActivity.EXTRA_EXPECTS_RESULT, true);
        when(mIAppLockManager.isPackageLocked(TEST_PACKAGE_NAME, TEST_USER_ID)).thenReturn(false);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            assertThat(scenario.getState()).isEqualTo(Lifecycle.State.DESTROYED);
            assertThat(mTestInjector.wasTargetIntentSent()).isTrue();
            assertThat(mTestInjector.wasFinishingWhenIntentSent()).isFalse();
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void launchActivity_inOneShotAuthModes_withPackageUnlocked_doesNotFinish(
            @TestParameter(value = {"UNINSTALL", "CLEAR_STORAGE"}) ActivityMode activityMode)
            throws RemoteException {
        Intent intent = createTestLockedAppActivityIntent(activityMode);

        when(mIAppLockManager.isPackageLocked(TEST_PACKAGE_NAME, TEST_USER_ID)).thenReturn(false);
        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            assertThat(scenario.getState()).isNotEqualTo(Lifecycle.State.DESTROYED);
            verify(mBiometricPrompt).authenticateUser(any(), any(), any(), eq(TEST_USER_ID));
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void launchActivity_withValidIntent_setsCorrectBiometricPromptContent(
            @TestParameter ActivityMode activityMode) {
        final Intent intent = createTestLockedAppActivityIntent(activityMode);
        final String expectedDescription = mContext.getString(
                R.string.locked_app_biometric_prompt_desc_one_app);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            verifyBiometricPromptDisplayedWithAppLogo(expectedDescription,
                    /* expectedLogoDescription= */ TEST_APP_LABEL);
            assertThat(scenario.getState()).isNotEqualTo(Lifecycle.State.DESTROYED);
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void launchActivity_withTwoVisibleAppLockOverlays_setsCorrectPromptDescription(
            @TestParameter ActivityMode activityMode) throws Exception {
        final Intent intent = createTestLockedAppActivityIntent(activityMode);
        mockPackageLabel("com.android.test2", "App 2");
        when(mIAppLockManager.getPackagesWithVisibleAppLockOverlay(TEST_USER_ID))
                .thenReturn(Arrays.asList(TEST_PACKAGE_NAME, "com.android.test2"));
        final String expectedDescription = mContext.getString(
                R.string.locked_app_biometric_prompt_desc_two_apps,
                TEST_APP_LABEL, "App 2");

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            verifyBiometricPromptDisplayedWithSettingsLogo(expectedDescription);
            assertThat(scenario.getState()).isNotEqualTo(Lifecycle.State.DESTROYED);
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void launchActivity_withThreeVisibleAppLockOverlays_setsCorrectPromptDescription(
            @TestParameter ActivityMode activityMode) throws Exception {
        final Intent intent = createTestLockedAppActivityIntent(activityMode);
        mockPackageLabel("com.android.test2", "App 2");
        mockPackageLabel("com.android.test3", "App 3");
        when(mIAppLockManager.getPackagesWithVisibleAppLockOverlay(TEST_USER_ID))
                .thenReturn(Arrays.asList(TEST_PACKAGE_NAME, "com.android.test2",
                        "com.android.test3"));
        final String expectedDescription = mContext.getString(
                R.string.locked_app_biometric_prompt_desc_three_apps,
                TEST_APP_LABEL, "App 2", "App 3");

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            verifyBiometricPromptDisplayedWithSettingsLogo(expectedDescription);
            assertThat(scenario.getState()).isNotEqualTo(Lifecycle.State.DESTROYED);
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void launchActivity_withFourVisibleAppLockOverlays_setsCorrectPromptDescription(
            @TestParameter ActivityMode activityMode) throws Exception {
        final Intent intent = createTestLockedAppActivityIntent(activityMode);
        mockPackageLabel("com.android.test2", "App 2");
        mockPackageLabel("com.android.test3", "App 3");
        mockPackageLabel("com.android.test4", "App 4");
        when(mIAppLockManager.getPackagesWithVisibleAppLockOverlay(TEST_USER_ID))
                .thenReturn(Arrays.asList(TEST_PACKAGE_NAME, "com.android.test2",
                        "com.android.test3", "com.android.test4"));
        final Map<String, Object> pluralsMap = Map.of(PLURALS_COUNT, /* count= */ 1, PLURALS_APP_1,
                TEST_APP_LABEL, PLURALS_APP_2, "App 2", PLURALS_APP_3, "App 3");
        final String expectedDescription = PluralsMessageFormatter.format(mContext.getResources(),
                pluralsMap, R.string.locked_app_biometric_prompt_desc_four_or_more_apps);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            verifyBiometricPromptDisplayedWithSettingsLogo(expectedDescription);
            assertThat(scenario.getState()).isNotEqualTo(Lifecycle.State.DESTROYED);
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void launchActivity_withFiveVisibleAppLockOverlays_setsCorrectPromptDescription(
            @TestParameter ActivityMode activityMode) throws Exception {
        final Intent intent = createTestLockedAppActivityIntent(activityMode);
        mockPackageLabel("com.android.test2", "App 2");
        mockPackageLabel("com.android.test3", "App 3");
        mockPackageLabel("com.android.test4", "App 4");
        mockPackageLabel("com.android.test5", "App 5");
        when(mIAppLockManager.getPackagesWithVisibleAppLockOverlay(TEST_USER_ID))
                .thenReturn(Arrays.asList(TEST_PACKAGE_NAME, "com.android.test2",
                        "com.android.test3", "com.android.test4", "com.android.test5"));
        final Map<String, Object> pluralsMap = Map.of(PLURALS_COUNT, /* count= */ 2, PLURALS_APP_1,
                TEST_APP_LABEL, PLURALS_APP_2, "App 2", PLURALS_APP_3, "App 3");
        final String expectedDescription = PluralsMessageFormatter.format(mContext.getResources(),
                pluralsMap, R.string.locked_app_biometric_prompt_desc_four_or_more_apps);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            verifyBiometricPromptDisplayedWithSettingsLogo(expectedDescription);
            assertThat(scenario.getState()).isNotEqualTo(Lifecycle.State.DESTROYED);
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void launchActivity_whenPackageLabelIsPackageName_setsBiometricPromptWithPackageName(
            @TestParameter ActivityMode activityMode) {
        final Intent intent = createTestLockedAppActivityIntent(activityMode);
        when(mApplicationInfo.loadLabel(mPackageManager)).thenReturn(TEST_PACKAGE_NAME);
        final String expectedDescription = mContext.getString(
                R.string.locked_app_biometric_prompt_desc_one_app);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            verifyBiometricPromptDisplayedWithAppLogo(expectedDescription,
                    /* expectedLogoDescription= */ TEST_PACKAGE_NAME);
            assertThat(scenario.getState()).isNotEqualTo(Lifecycle.State.DESTROYED);
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void launchActivity_withAppLogo_setsBiometricPromptLogo(
            @TestParameter ActivityMode activityMode) {
        Intent intent = createTestLockedAppActivityIntent(activityMode);
        final Bitmap expectedBitmap = LockedAppActivity.convertDrawableToBitmap(mDrawable);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            ArgumentCaptor<Bitmap> bitmapCaptor = ArgumentCaptor.forClass(Bitmap.class);
            verify(mBiometricPromptBuilder).setLogoBitmap(bitmapCaptor.capture());
            final Bitmap capturedBitmap = bitmapCaptor.getValue();
            assertThat(capturedBitmap.sameAs(expectedBitmap)).isTrue();
            verify(mBiometricPrompt).authenticateUser(any(), any(), any(), eq(TEST_USER_ID));
            assertThat(scenario.getState()).isNotEqualTo(Lifecycle.State.DESTROYED);
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void launchActivity_withoutAppLogo_doesNotSetBiometricPromptLogo(
            @TestParameter ActivityMode activityMode)
            throws PackageManager.NameNotFoundException {
        when(mPackageManager.getApplicationIcon(TEST_PACKAGE_NAME)).thenReturn(null);
        Intent intent = createTestLockedAppActivityIntent(activityMode);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            verify(mBiometricPromptBuilder, never()).setLogoBitmap(any());
            verify(mBiometricPrompt).authenticateUser(any(), any(), any(), eq(TEST_USER_ID));
            assertThat(scenario.getState()).isNotEqualTo(Lifecycle.State.DESTROYED);
        }
    }

    @DisableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void launchActivity_withValidIntentAndAppLockFlagsDisabled_finishes(
            @TestParameter ActivityMode activityMode) {
        Intent intent = createTestLockedAppActivityIntent(activityMode);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            assertThat(scenario.getState()).isEqualTo(Lifecycle.State.DESTROYED);
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void authSucceeded_inInterceptMode_unlocksPackageSendsTargetIntentAndFinishes()
            throws RemoteException {
        Intent intent = createTestLockedAppActivityIntent(ActivityMode.INTERCEPT);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            // Mock successful authentication.
            captureAuthenticationCallback().onAuthenticationSucceeded(
                    mock(BiometricPrompt.AuthenticationResult.class));

            verify(mIAppLockManager).setAppLockEnabledPackageSuccessfullyAuthenticated(
                    TEST_PACKAGE_NAME, TEST_USER_ID);
            assertThat(mTestInjector.wasTargetIntentSent()).isTrue();
            assertThat(mTestInjector.wasFinishingWhenIntentSent()).isTrue();
            scenario.onActivity(activity -> assertThat(activity.isFinishing()).isTrue());
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void authSucceeded_inInterceptMode_inTargetTask_finishesBeforeSendingTargetIntent()
            throws RemoteException {
        Intent intent = createTestLockedAppActivityIntent(ActivityMode.INTERCEPT)
                .putExtra(LockedAppActivity.EXTRA_IN_TARGET_TASK, true);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            // Mock successful authentication.
            captureAuthenticationCallback().onAuthenticationSucceeded(
                    mock(BiometricPrompt.AuthenticationResult.class));

            verify(mIAppLockManager).setAppLockEnabledPackageSuccessfullyAuthenticated(
                    TEST_PACKAGE_NAME, TEST_USER_ID);
            assertThat(mTestInjector.wasTargetIntentSent()).isTrue();
            assertThat(mTestInjector.wasFinishingWhenIntentSent()).isTrue();
            scenario.onActivity(activity -> assertThat(activity.isFinishing()).isTrue());
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void authSucceeded_inInterceptMode_expectsResult_sendsTargetIntentBeforeFinishing()
            throws RemoteException {
        Intent intent = createTestLockedAppActivityIntent(ActivityMode.INTERCEPT)
                .putExtra(LockedAppActivity.EXTRA_EXPECTS_RESULT, true);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            // Mock successful authentication.
            captureAuthenticationCallback().onAuthenticationSucceeded(
                    mock(BiometricPrompt.AuthenticationResult.class));

            verify(mIAppLockManager).setAppLockEnabledPackageSuccessfullyAuthenticated(
                    TEST_PACKAGE_NAME, TEST_USER_ID);
            assertThat(mTestInjector.wasTargetIntentSent()).isTrue();
            assertThat(mTestInjector.wasFinishingWhenIntentSent()).isFalse();
            scenario.onActivity(activity -> assertThat(activity.isFinishing()).isTrue());
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void authSucceeded_inTargetTask_expectsResult_sendsIntentBeforeFinishing()
            throws RemoteException {
        Intent intent = createTestLockedAppActivityIntent(ActivityMode.INTERCEPT)
                .putExtra(LockedAppActivity.EXTRA_IN_TARGET_TASK, true)
                .putExtra(LockedAppActivity.EXTRA_EXPECTS_RESULT, true);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            // Mock successful authentication.
            captureAuthenticationCallback().onAuthenticationSucceeded(
                    mock(BiometricPrompt.AuthenticationResult.class));

            verify(mIAppLockManager).setAppLockEnabledPackageSuccessfullyAuthenticated(
                    TEST_PACKAGE_NAME, TEST_USER_ID);
            assertThat(mTestInjector.wasTargetIntentSent()).isTrue();
            assertThat(mTestInjector.wasFinishingWhenIntentSent()).isFalse();
            scenario.onActivity(activity -> assertThat(activity.isFinishing()).isTrue());
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void authSucceeded_inLockedTaskMode_finishesWithUnlockingWithoutSendingIntent()
            throws RemoteException {
        Intent intent = createTestLockedAppActivityIntent(ActivityMode.LOCKED_TASK);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            // Mock successful authentication.
            captureAuthenticationCallback().onAuthenticationSucceeded(
                    mock(BiometricPrompt.AuthenticationResult.class));

            verify(mIAppLockManager).setAppLockEnabledPackageSuccessfullyAuthenticated(
                    TEST_PACKAGE_NAME, TEST_USER_ID);
            assertThat(mTestInjector.wasTargetIntentSent()).isFalse();
            scenario.onActivity(activity -> assertThat(activity.isFinishing()).isTrue());
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void authSucceeded_inUninstallMode_triggersUninstallAndFinishes()
            throws RemoteException {
        Intent intent = createTestLockedAppActivityIntent(ActivityMode.UNINSTALL);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            captureAuthenticationCallback().onAuthenticationSucceeded(
                    mock(BiometricPrompt.AuthenticationResult.class));

            verify(mPackageInstaller).uninstall(
                    eq(new VersionedPackage(TEST_PACKAGE_NAME, /* versionCode= */ 1)),
                    /* flags= */ eq(0),
                    eq(mUninstallStatusReceiver)
            );
            verify(mIAppLockManager, never()).setAppLockEnabledPackageSuccessfullyAuthenticated(
                    anyString(), anyInt());
            scenario.onActivity(activity -> assertThat(activity.isFinishing()).isTrue());
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void authSucceeded_inClearStorageMode_setsResultOkAndFinishes() {
        Intent intent = createTestLockedAppActivityIntent(ActivityMode.CLEAR_STORAGE);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario
                .launchActivityForResult(intent)) {
            // Mock successful authentication
            captureAuthenticationCallback().onAuthenticationSucceeded(
                    mock(BiometricPrompt.AuthenticationResult.class));

            // Verify it sets RESULT_OK and finishes
            assertThat(scenario.getResult().getResultCode()).isEqualTo(Activity.RESULT_OK);
            scenario.onActivity(activity -> assertThat(activity.isFinishing()).isTrue());
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void completeUnlockAndFinish_calledMultipleTimes_sendsTargetIntentOnlyOnce()
            throws RemoteException {
        Intent intent = createTestLockedAppActivityIntent(ActivityMode.INTERCEPT);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            // Trigger authentication success.
            captureAuthenticationCallback().onAuthenticationSucceeded(
                    mock(BiometricPrompt.AuthenticationResult.class));

            // Manually trigger the package locked state listener to simulate a race condition
            // or another event that calls completeUnlockAndFinish().
            capturePackageLockedStateListener().onPackageLockedStateChanged(TEST_PACKAGE_NAME,
                    TEST_USER_ID, false);

            InstrumentationRegistry.getInstrumentation().waitForIdleSync();

            assertThat(mTestInjector.getTargetIntentSentCount()).isEqualTo(1);
            scenario.onActivity(activity -> assertThat(activity.isFinishing()).isTrue());
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void authError_inInterceptMode_finishesWithoutUnlockingAndSendingIntent()
            throws RemoteException {
        Intent intent = createTestLockedAppActivityIntent(ActivityMode.INTERCEPT);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            // Mock an authentication error.
            captureAuthenticationCallback().onAuthenticationError(
                    BiometricPrompt.BIOMETRIC_ERROR_CANCELED, "User canceled");

            verifyPackageNotUnlockedAndDoesNotSendTargetIntent();
            scenario.onActivity(activity -> assertThat(activity.isFinishing()).isTrue());
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void authError_inInterceptMode_withInTargetTaskExtra_movesTaskToBackAndFinishes()
            throws RemoteException {
        Intent intent = createTestLockedAppActivityIntent(ActivityMode.INTERCEPT);
        intent.putExtra(LockedAppActivity.EXTRA_IN_TARGET_TASK, true);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            // Mock an authentication error.
            captureAuthenticationCallback().onAuthenticationError(
                    BiometricPrompt.BIOMETRIC_ERROR_CANCELED, "User canceled");

            verifyPackageNotUnlockedAndDoesNotSendTargetIntent();
            assertThat(mTestInjector.wasTaskMovedToBack()).isTrue();
            scenario.onActivity(activity -> assertThat(activity.isFinishing()).isTrue());
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void authError_inLockedTaskMode_doesNotFinishDoesNotUnlockAndDoesNotReTriggerPrompt()
            throws RemoteException {
        Intent intent = createTestLockedAppActivityIntent(ActivityMode.LOCKED_TASK);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            // Mock an authentication error.
            captureAuthenticationCallback().onAuthenticationError(
                    BiometricPrompt.BIOMETRIC_ERROR_CANCELED, "User canceled");

            // Verify that authenticate was only called once (during initial launch).
            verify(mBiometricPrompt, times(1)).authenticateUser(any(), any(), any(),
                    eq(TEST_USER_ID));
            verifyPackageNotUnlockedAndDoesNotSendTargetIntent();
            scenario.onActivity(activity -> assertThat(activity.isFinishing()).isFalse());
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void authError_inUninstallMode_sendsAbortAndFinishes() throws
            IntentSender.SendIntentException {
        Intent intent = createTestLockedAppActivityIntent(ActivityMode.UNINSTALL);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            captureAuthenticationCallback().onAuthenticationError(
                    BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED, "User canceled");
            verify(mUninstallStatusReceiver).sendIntent(
                    /* context= */ any(),
                    /* code= */ eq(0),
                    argThat(result -> result.getIntExtra(PackageInstaller.EXTRA_STATUS, 0)
                            == PackageInstaller.STATUS_FAILURE_ABORTED),
                    /* onFinished= */ any(),
                    /* handler= */ any());
            scenario.onActivity(activity -> assertThat(activity.isFinishing()).isTrue());
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void injector_sendTargetIntent_setsCorrectActivityOptions() throws Exception {
        final LockedAppActivity.Injector injector = new LockedAppActivity.Injector();
        final Activity mockActivity = mock(Activity.class);
        final IntentSender mockIntentSender = mock(IntentSender.class);

        injector.sendTargetIntent(mockActivity, mockIntentSender);

        ArgumentCaptor<Bundle> bundleCaptor = ArgumentCaptor.forClass(Bundle.class);
        verify(mockActivity).startIntentSenderForResult(
                eq(mockIntentSender),
                /* requestCode= */ eq(-1),
                /* fillInIntent= */ eq(null),
                /* flagsMask= */ eq(0),
                /* flagsValues= */ eq(0),
                /* extraFlags= */ eq(0),
                bundleCaptor.capture());

        final ActivityOptions options = ActivityOptions.fromBundle(bundleCaptor.getValue());
        assertThat(options.getPendingIntentBackgroundActivityStartMode())
                .isEqualTo(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS);
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void launchActivity_withNullPackageLabel_finishes(
            @TestParameter ActivityMode activityMode) {
        Intent intent = createTestLockedAppActivityIntent(activityMode);
        when(mApplicationInfo.loadLabel(mPackageManager)).thenReturn(null);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            assertThat(scenario.getState()).isEqualTo(Lifecycle.State.DESTROYED);
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void launchActivity_withInvalidMode_finishes() {
        final Intent intent = createBaseTestLockedAppActivityIntent()
                .putExtra(Intent.EXTRA_PACKAGE_NAME, TEST_PACKAGE_NAME)
                .putExtra(Intent.EXTRA_USER_ID, TEST_USER_ID)
                .putExtra(LockedAppActivity.EXTRA_ACTIVITY_MODE, 100) // Invalid ActivityMode
                .setFlags(Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            assertThat(scenario.getState()).isEqualTo(Lifecycle.State.DESTROYED);
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void clickBackground_inLockedTaskMode_showsPrompt() {
        Intent intent = createTestLockedAppActivityIntent(ActivityMode.LOCKED_TASK);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            // Mock an authentication error to clear the first prompt.
            captureAuthenticationCallback().onAuthenticationError(
                    BiometricPrompt.BIOMETRIC_ERROR_CANCELED, "User canceled");

            // Click the background.
            onView(withId(android.R.id.content)).perform(click());

            // Verify that authenticate was called a second time.
            verify(mBiometricPrompt, times(2)).authenticateUser(any(), any(), any(),
                    eq(TEST_USER_ID));
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void onResume_inLockedTaskMode_reShowsPromptAfterDismissal() {
        Intent intent = createTestLockedAppActivityIntent(ActivityMode.LOCKED_TASK);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            // Mock an authentication error to clear the first prompt.
            captureAuthenticationCallback().onAuthenticationError(
                    BiometricPrompt.BIOMETRIC_ERROR_CANCELED, "User canceled");

            // Simulate leaving and returning to the activity.
            scenario.moveToState(Lifecycle.State.STARTED);
            scenario.moveToState(Lifecycle.State.RESUMED);

            // Verify that authenticate was called a second time.
            verify(mBiometricPrompt, times(2)).authenticateUser(any(), any(), any(),
                    eq(TEST_USER_ID));
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void onResume_inLockedTaskMode_withoutWindowFocus_doesNotShowPrompt() {
        mTestInjector.setHasWindowFocus(false);
        Intent intent = createTestLockedAppActivityIntent(ActivityMode.LOCKED_TASK);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            // Initial launch triggers onResume, but focus is false.
            verify(mBiometricPrompt, never()).authenticateUser(any(), any(), any(), anyInt());
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void onResume_whenNotLockedTaskMode_doesNotRequestBiometricPrompt(
            @TestParameter(value = {"INTERCEPT", "UNINSTALL", "CLEAR_STORAGE"}) ActivityMode
                    activityMode) {
        Intent intent = createTestLockedAppActivityIntent(activityMode);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            clearInvocations(mBiometricPrompt);

            // Simulate the activity pausing and resuming
            scenario.moveToState(Lifecycle.State.STARTED);
            scenario.moveToState(Lifecycle.State.RESUMED);

            // Verify that onResume() did NOT call authenticate() again
            verify(mBiometricPrompt, never()).authenticateUser(any(), any(), any(), anyInt());
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void onWindowFocusChanged_whenNotLockedTaskMode_doesNotShowBiometricPrompt(
            @TestParameter(value = {"INTERCEPT", "UNINSTALL", "CLEAR_STORAGE"}) ActivityMode
                    activityMode) {
        Intent intent = createTestLockedAppActivityIntent(activityMode);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            clearInvocations(mBiometricPrompt);

            // Simulate the activity gaining window focus
            scenario.onActivity(activity -> activity.onWindowFocusChanged(true));

            // Verify that maybeShowBiometricPromptForLockedTask() did not call authenticate()
            verify(mBiometricPrompt, never()).authenticateUser(any(), any(), any(), anyInt());
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void onWindowFocusChanged_inLockedTaskMode_afterResumeWithoutFocus_showsPrompt() {
        mTestInjector.setHasWindowFocus(false);
        Intent intent = createTestLockedAppActivityIntent(ActivityMode.LOCKED_TASK);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            // Verify it hasn't shown yet.
            verify(mBiometricPrompt, never()).authenticateUser(any(), any(), any(), anyInt());

            // Simulate gaining focus.
            mTestInjector.setHasWindowFocus(true);
            scenario.onActivity(activity -> activity.onWindowFocusChanged(true));

            // Now it should show.
            verify(mBiometricPrompt, times(1)).authenticateUser(any(), any(), any(),
                    eq(TEST_USER_ID));
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void onWindowFocusChanged_inLockedTaskMode_withoutRecentResume_doesNotShowPrompt() {
        Intent intent = createTestLockedAppActivityIntent(ActivityMode.LOCKED_TASK);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            // Initial show during launch.
            verify(mBiometricPrompt, times(1)).authenticateUser(any(), any(), any(),
                    eq(TEST_USER_ID));

            // Clear the first prompt.
            captureAuthenticationCallback().onAuthenticationError(
                    BiometricPrompt.BIOMETRIC_ERROR_CANCELED, "User canceled");

            // Simulate losing and gaining focus (like a notification shade).
            // onResume is NOT called during this.
            scenario.onActivity(activity -> {
                activity.onWindowFocusChanged(false);
                activity.onWindowFocusChanged(true);
            });

            // Should still only have been called once (the initial one).
            verify(mBiometricPrompt, times(1)).authenticateUser(any(), any(), any(),
                    eq(TEST_USER_ID));
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void onConfigurationChanged_inLockedTaskMode_retainsClickListener() {
        Intent intent = createTestLockedAppActivityIntent(ActivityMode.LOCKED_TASK);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            // Mock an authentication error to clear the first prompt.
            captureAuthenticationCallback().onAuthenticationError(
                    BiometricPrompt.BIOMETRIC_ERROR_CANCELED, "User canceled");

            scenario.onActivity(activity -> activity.onConfigurationChanged(new Configuration()));

            // Click the background.
            onView(withId(android.R.id.content)).perform(click());

            // Verify that authenticate was called a second time.
            verify(mBiometricPrompt, times(2)).authenticateUser(any(), any(), any(),
                    eq(TEST_USER_ID));
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void launchActivity_inLockedTaskMode_withMissingRootView_finishes() {
        Intent intent = createTestLockedAppActivityIntent(ActivityMode.LOCKED_TASK);
        mTestInjector.setReturnNullForRootView(true);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            assertThat(scenario.getState()).isEqualTo(Lifecycle.State.DESTROYED);
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void onWindowFocusChanged_whenPackageUnlockedWhileNotFocused_finishes(
            @TestParameter(value = {"INTERCEPT", "LOCKED_TASK"}) ActivityMode activityMode)
            throws Exception {
        Intent intent = createTestLockedAppActivityIntent(activityMode);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            // Simulate losing focus.
            scenario.onActivity(activity -> activity.onWindowFocusChanged(false));

            // Mock that the package is now unlocked.
            when(mIAppLockManager.isPackageLocked(TEST_PACKAGE_NAME, TEST_USER_ID)).thenReturn(
                    false);

            // Simulate regaining focus.
            scenario.onActivity(activity -> activity.onWindowFocusChanged(true));

            scenario.onActivity(activity -> {
                assertThat(activity.isFinishing()).isTrue();
                if (activityMode == ActivityMode.INTERCEPT) {
                    assertThat(mTestInjector.wasTargetIntentSent()).isTrue();
                } else {
                    assertThat(mTestInjector.wasTargetIntentSent()).isFalse();
                }
            });
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void onWindowFocusChanged_afterAuthError_doesNotReTriggerPrompt() {
        Intent intent = createTestLockedAppActivityIntent(ActivityMode.LOCKED_TASK);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            // Mock an authentication error.
            captureAuthenticationCallback().onAuthenticationError(
                    BiometricPrompt.BIOMETRIC_ERROR_CANCELED, "User canceled");

            // Simulate losing focus.
            scenario.onActivity(activity -> activity.onWindowFocusChanged(false));

            // Simulate gaining focus (e.g., after the prompt dialog disappears).
            scenario.onActivity(activity -> activity.onWindowFocusChanged(true));

            // Verify that authenticate was still only called once.
            verify(mBiometricPrompt, times(1)).authenticateUser(any(), any(), any(),
                    eq(TEST_USER_ID));
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void onWindowFocusChanged_inOneShotAuthModes_whenPackageUnlocked_doesNotFinish(
            @TestParameter(value = {"UNINSTALL", "CLEAR_STORAGE"}) ActivityMode activityMode)
            throws RemoteException {
        Intent intent = createTestLockedAppActivityIntent(activityMode);

        when(mIAppLockManager.isPackageLocked(TEST_PACKAGE_NAME, TEST_USER_ID)).thenReturn(true);
        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            // Simulate losing focus.
            scenario.onActivity(activity -> activity.onWindowFocusChanged(false));

            // Mock that the package is now unlocked.
            when(mIAppLockManager.isPackageLocked(TEST_PACKAGE_NAME, TEST_USER_ID)).thenReturn(
                    false);

            // Simulate regaining focus.
            scenario.onActivity(activity -> activity.onWindowFocusChanged(true));

            scenario.onActivity(activity -> assertThat(activity.isFinishing()).isFalse());
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void
            packageUnlockedViaListener_inInterceptMode_finishesWithoutUnlockingWithSendingIntent()
            throws RemoteException {
        Intent intent = createTestLockedAppActivityIntent(ActivityMode.INTERCEPT);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            // Capture the locked state listener and mock the package being unlocked.
            capturePackageLockedStateListener().onPackageLockedStateChanged(TEST_PACKAGE_NAME,
                    TEST_USER_ID, false);

            InstrumentationRegistry.getInstrumentation().waitForIdleSync();

            verify(mIAppLockManager, never()).setAppLockEnabledPackageSuccessfullyAuthenticated(
                    TEST_PACKAGE_NAME, TEST_USER_ID);
            assertThat(mTestInjector.wasTargetIntentSent()).isTrue();
            assertThat(mTestInjector.wasFinishingWhenIntentSent()).isTrue();
            scenario.onActivity(activity -> assertThat(activity.isFinishing()).isTrue());
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void
            packageUnlockedViaListener_inInterceptMode_inTargetTask_finishesBeforeSendingIntent()
            throws RemoteException {
        Intent intent = createTestLockedAppActivityIntent(ActivityMode.INTERCEPT)
                .putExtra(LockedAppActivity.EXTRA_IN_TARGET_TASK, true);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            // Capture the locked state listener and mock the package being unlocked.
            capturePackageLockedStateListener().onPackageLockedStateChanged(TEST_PACKAGE_NAME,
                    TEST_USER_ID, false);

            InstrumentationRegistry.getInstrumentation().waitForIdleSync();

            verify(mIAppLockManager, never()).setAppLockEnabledPackageSuccessfullyAuthenticated(
                    TEST_PACKAGE_NAME, TEST_USER_ID);
            assertThat(mTestInjector.wasTargetIntentSent()).isTrue();
            assertThat(mTestInjector.wasFinishingWhenIntentSent()).isTrue();
            scenario.onActivity(activity -> assertThat(activity.isFinishing()).isTrue());
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void packageUnlockedViaListener_inTargetTask_expectsResult_sendsIntentFirst()
            throws RemoteException {
        Intent intent = createTestLockedAppActivityIntent(ActivityMode.INTERCEPT)
                .putExtra(LockedAppActivity.EXTRA_IN_TARGET_TASK, true)
                .putExtra(LockedAppActivity.EXTRA_EXPECTS_RESULT, true);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            // Capture the locked state listener and mock the package being unlocked.
            capturePackageLockedStateListener().onPackageLockedStateChanged(TEST_PACKAGE_NAME,
                    TEST_USER_ID, false);

            InstrumentationRegistry.getInstrumentation().waitForIdleSync();

            verify(mIAppLockManager, never()).setAppLockEnabledPackageSuccessfullyAuthenticated(
                    TEST_PACKAGE_NAME, TEST_USER_ID);
            assertThat(mTestInjector.wasTargetIntentSent()).isTrue();
            assertThat(mTestInjector.wasFinishingWhenIntentSent()).isFalse();
            scenario.onActivity(activity -> assertThat(activity.isFinishing()).isTrue());
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void
            packageUnlockedViaListener_inLockedTaskMode_finishesWithoutUnlockingAndSendingIntent()
            throws RemoteException {
        Intent intent = createTestLockedAppActivityIntent(ActivityMode.LOCKED_TASK);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            // Capture the locked state listener and mock the package being unlocked.
            capturePackageLockedStateListener().onPackageLockedStateChanged(TEST_PACKAGE_NAME,
                    TEST_USER_ID, false);

            InstrumentationRegistry.getInstrumentation().waitForIdleSync();

            verifyPackageNotUnlockedAndDoesNotSendTargetIntent();
            scenario.onActivity(activity -> assertThat(activity.isFinishing()).isTrue());
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void differentPackageUnlockedViaListener_doesNotFinish(
            @TestParameter(value = {"INTERCEPT", "LOCKED_TASK"}) ActivityMode activityMode)
            throws RemoteException {
        final Intent intent = createTestLockedAppActivityIntent(activityMode);
        final String otherPackage = TEST_PACKAGE_NAME + "other";

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            // Capture the locked state listener and mock a different package being unlocked.
            capturePackageLockedStateListener().onPackageLockedStateChanged(otherPackage,
                    TEST_USER_ID, false);

            InstrumentationRegistry.getInstrumentation().waitForIdleSync();

            verifyPackageNotUnlockedAndDoesNotSendTargetIntent();
            scenario.onActivity(activity -> assertThat(activity.isFinishing()).isFalse());
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void onBackInvoked_inLockedTaskMode_showsPromptAndDoesNotFinishActivity() {
        Intent intent = createTestLockedAppActivityIntent(ActivityMode.LOCKED_TASK);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            verify(mOnBackInvokedDispatcher).registerOnBackInvokedCallback(
                    eq(OnBackInvokedDispatcher.PRIORITY_DEFAULT),
                    mBackInvokedCallbackCaptor.capture());

            // Mock an authentication error to clear the first prompt.
            captureAuthenticationCallback().onAuthenticationError(
                    BiometricPrompt.BIOMETRIC_ERROR_CANCELED, "User canceled");

            // Manually trigger the onBackInvoked callback.
            mBackInvokedCallbackCaptor.getValue().onBackInvoked();

            // Verify that authenticate was called a second time.
            verify(mBiometricPrompt, times(2)).authenticateUser(any(), any(), any(),
                    eq(TEST_USER_ID));
            scenario.onActivity(activity -> assertThat(activity.isFinishing()).isFalse());
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void onBackInvoked_inTranslucentModes_callbackNotRegistered(
            @TestParameter(value = {"INTERCEPT", "UNINSTALL", "CLEAR_STORAGE"}) ActivityMode
                    activityMode) {
        Intent intent = createTestLockedAppActivityIntent(activityMode);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            verify(mOnBackInvokedDispatcher, never()).registerOnBackInvokedCallback(
                    eq(OnBackInvokedDispatcher.PRIORITY_DEFAULT),
                    mBackInvokedCallbackCaptor.capture());
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void activityDestroyed_inLockedTaskMode_unregistersAllListeners()
            throws RemoteException {
        Intent intent = createTestLockedAppActivityIntent(ActivityMode.LOCKED_TASK);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            ArgumentCaptor<IPackageLockedStateListener> ipcListenerCaptor =
                    ArgumentCaptor.forClass(IPackageLockedStateListener.class);
            verify(mIAppLockManager).registerPackageLockedStateListener(
                    ipcListenerCaptor.capture());
            verify(mOnBackInvokedDispatcher).registerOnBackInvokedCallback(
                    eq(OnBackInvokedDispatcher.PRIORITY_DEFAULT),
                    mBackInvokedCallbackCaptor.capture());

            // Destroy the activity.
            scenario.moveToState(Lifecycle.State.DESTROYED);

            verify(mIAppLockManager).unregisterPackageLockedStateListener(
                    ipcListenerCaptor.getValue());
            verify(mOnBackInvokedDispatcher).unregisterOnBackInvokedCallback(
                    mBackInvokedCallbackCaptor.getValue());
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void activityDestroyed_inInterceptMode_unregistersPackageListener()
            throws RemoteException {
        Intent intent = createTestLockedAppActivityIntent(ActivityMode.INTERCEPT);

        try (ActivityScenario<LockedAppActivity> scenario = ActivityScenario.launch(intent)) {
            ArgumentCaptor<IPackageLockedStateListener> ipcListenerCaptor =
                    ArgumentCaptor.forClass(IPackageLockedStateListener.class);
            verify(mIAppLockManager).registerPackageLockedStateListener(
                    ipcListenerCaptor.capture());
            verify(mOnBackInvokedDispatcher, never()).registerOnBackInvokedCallback(
                    eq(OnBackInvokedDispatcher.PRIORITY_DEFAULT),
                    mBackInvokedCallbackCaptor.capture());

            // Destroy the activity.
            scenario.moveToState(Lifecycle.State.DESTROYED);

            verify(mIAppLockManager).unregisterPackageLockedStateListener(
                    ipcListenerCaptor.getValue());
            // Activity#onDestroy unregisters two OnBackInvokedCallback instances.
            verify(mOnBackInvokedDispatcher, never()).unregisterOnBackInvokedCallback(
                    mBackInvokedCallbackCaptor.capture());
        }
    }

    private void verifyPackageNotUnlockedAndDoesNotSendTargetIntent() throws RemoteException {
        verify(mIAppLockManager, never()).setAppLockEnabledPackageSuccessfullyAuthenticated(
                eq(TEST_PACKAGE_NAME), eq(TEST_USER_ID));
        assertThat(mTestInjector.wasTargetIntentSent()).isFalse();
    }

    private BiometricPrompt.AuthenticationCallback captureAuthenticationCallback() {
        ArgumentCaptor<BiometricPrompt.AuthenticationCallback> callbackCaptor =
                ArgumentCaptor.forClass(BiometricPrompt.AuthenticationCallback.class);
        verify(mBiometricPrompt).authenticateUser(any(), any(), callbackCaptor.capture(),
                eq(TEST_USER_ID));
        return callbackCaptor.getValue();
    }

    private IPackageLockedStateListener capturePackageLockedStateListener() throws RemoteException {
        ArgumentCaptor<IPackageLockedStateListener> listenerCaptor =
                ArgumentCaptor.forClass(IPackageLockedStateListener.class);
        verify(mIAppLockManager).registerPackageLockedStateListener(listenerCaptor.capture());
        return listenerCaptor.getValue();
    }

    private void verifyBiometricPromptDisplayedWithAppLogo(String expectedDescription,
            String expectedLogoDescription) {
        final String expectedTitle = mContext.getString(R.string.biometric_dialog_default_title);

        verify(mBiometricPromptBuilder).setTitle(expectedTitle);
        verify(mBiometricPromptBuilder).setDescription(expectedDescription);
        verify(mBiometricPromptBuilder).setLogoDescription(expectedLogoDescription);
        verify(mBiometricPromptBuilder).setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG
                        | BiometricManager.Authenticators.DEVICE_CREDENTIAL);
        verify(mBiometricPromptBuilder).build();
        verify(mBiometricPrompt).authenticateUser(any(), any(), any(), anyInt());
    }

    private void verifyBiometricPromptDisplayedWithSettingsLogo(String expectedDescription) {
        final String expectedTitle = mContext.getString(R.string.biometric_dialog_default_title);

        verify(mBiometricPromptBuilder).setTitle(expectedTitle);
        verify(mBiometricPromptBuilder).setDescription(expectedDescription);
        verify(mBiometricPromptBuilder).setLogoDescription(mContext.getString(
                R.string.app_lock_feature_label));
        verify(mBiometricPromptBuilder).setLogoBitmap(any());
        verify(mBiometricPromptBuilder).setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG
                        | BiometricManager.Authenticators.DEVICE_CREDENTIAL);
        verify(mBiometricPromptBuilder).build();
        verify(mBiometricPrompt).authenticateUser(any(), any(), any(), anyInt());
    }

    private void mockPackageLabel(String packageName, String label)
            throws PackageManager.NameNotFoundException {
        final ApplicationInfo appInfo = spy(new ApplicationInfo());
        when(mPackageManager.getApplicationInfo(eq(packageName), anyInt())).thenReturn(appInfo);
        when(appInfo.loadLabel(mPackageManager)).thenReturn(label);
    }

    private Intent createBaseTestLockedAppActivityIntent() {
        return new Intent(mContext, LockedAppActivity.class);
    }

    private Intent createTestLockedAppActivityIntent(ActivityMode activityMode) {
        final Intent intent = createBaseTestLockedAppActivityIntent()
                .putExtra(Intent.EXTRA_PACKAGE_NAME, TEST_PACKAGE_NAME)
                .putExtra(Intent.EXTRA_USER_ID, TEST_USER_ID)
                .setFlags(Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);

        if (activityMode == ActivityMode.UNINSTALL) {
            intent.putExtra(LockedAppActivity.EXTRA_ACTIVITY_MODE, ActivityMode.UNINSTALL.ordinal())
                    .putExtra(LockedAppActivity.EXTRA_VERSIONED_PACKAGE,
                            new VersionedPackage(TEST_PACKAGE_NAME, /* versionCode= */ 1))
                    .putExtra(LockedAppActivity.EXTRA_UNINSTALL_FLAGS, 0)
                    .putExtra(LockedAppActivity.EXTRA_STATUS_RECEIVER, mUninstallStatusReceiver);
        } else if (activityMode == ActivityMode.CLEAR_STORAGE) {
            intent.putExtra(LockedAppActivity.EXTRA_ACTIVITY_MODE,
                    ActivityMode.CLEAR_STORAGE.ordinal());
        } else {
            IntentSender intentSender = (activityMode == ActivityMode.INTERCEPT) ? mIntentSender :
                    null;
            intent.putExtra(Intent.EXTRA_INTENT, intentSender);
        }
        return intent;
    }

    private Intent createTestLockedAppActivityIntent(ActivityMode activityMode,
            int targetAppBackgroundColor, int targetAppAppearance) {
        return createTestLockedAppActivityIntent(activityMode)
                .putExtra(LockedAppActivity.EXTRA_TARGET_APP_BACKGROUND_COLOR,
                        targetAppBackgroundColor)
                .putExtra(LockedAppActivity.EXTRA_TARGET_APP_SYSTEM_BARS_APPEARANCE,
                        targetAppAppearance);
    }

    private void setNightModeConfiguration(@NonNull Activity activity, int nightMode) {
        final Configuration config = new Configuration(activity.getResources().getConfiguration());
        config.uiMode = (config.uiMode & ~Configuration.UI_MODE_NIGHT_MASK) | nightMode;
        activity.onConfigurationChanged(config);
    }

    private void verifyThemedColors(@NonNull Activity activity, int expectedNightMode) {
        final View containerView = activity.findViewById(R.id.locked_app_activity_root_id);
        assertThat(containerView).isNotNull();
        assertThat(containerView.getBackground()).isInstanceOf(ColorDrawable.class);

        final Configuration config = new Configuration(activity.getResources().getConfiguration());
        config.uiMode = (config.uiMode & ~Configuration.UI_MODE_NIGHT_MASK) | expectedNightMode;
        final Context baseContext = activity.getApplicationContext() != null
                ? activity.getApplicationContext() : activity;
        final int themeResId = activity.getThemeResId() != 0
                ? activity.getThemeResId()
                : android.R.style.Theme_DeviceDefault_NoActionBar;
        final Context expectedContext = new ContextThemeWrapper(
                baseContext.createConfigurationContext(config), themeResId);

        final int expectedSurfaceColor = expectedContext.getColor(
                R.color.materialColorSurfaceContainer);
        assertThat(((ColorDrawable) containerView.getBackground()).getColor())
                .isEqualTo(expectedSurfaceColor);

        final ImageView iconView = activity.findViewById(R.id.icon);
        assertThat(iconView).isNotNull();
        assertThat(iconView.getColorFilter()).isInstanceOf(PorterDuffColorFilter.class);
        final int expectedPrimaryColor = expectedContext.getColor(R.color.materialColorPrimary);
        assertThat(((PorterDuffColorFilter) iconView.getColorFilter()).getColor())
                .isEqualTo(expectedPrimaryColor);

        final TextView externalDisplayMessage = activity.findViewById(
                R.id.locked_app_activity_external_display_message_id);
        assertThat(externalDisplayMessage).isNotNull();
        final int expectedOnSurfaceColor = expectedContext.getColor(
                R.color.materialColorOnSurface);
        assertThat(externalDisplayMessage.getCurrentTextColor())
                .isEqualTo(expectedOnSurfaceColor);
    }

    private void triggerKeyguardDismissFailure(KeyguardManager.KeyguardDismissCallback callback,
            KeyguardDismissFailureMode failureMode) {
        switch (failureMode) {
            case CANCELLED -> callback.onDismissCancelled();
            case ERROR -> callback.onDismissError();
            default -> throw new IllegalArgumentException("Unknown failure mode: " + failureMode);
        }
    }

    private enum KeyguardDismissFailureMode {
        CANCELLED,
        ERROR
    }

    private class TestLockedAppActivityInjector extends LockedAppActivity.Injector {
        private int mTargetIntentSentCount = 0;
        private boolean mWasFinishingWhenIntentSent = false;
        private int mThemeResId = 0;
        private boolean mIsTranslucent = false;
        private int mSetContentViewCount = 0;
        private int mContentViewId = 0;
        private int mDisplayId = Display.INVALID_DISPLAY;
        private IntentSender mOriginalIntentSender;
        private boolean mReturnNullForRootView = false;
        private boolean mHasWindowFocus = true;
        private boolean mWasTaskMovedToBack = false;

        @Override
        public void setTheme(Activity activity, int resId) {
            mThemeResId = resId;
        }

        @Override
        public void setTranslucent(Activity activity, boolean translucent) {
            mIsTranslucent = translucent;
        }

        @Override
        public void setContentView(Activity activity, int layoutResID) {
            mContentViewId = layoutResID;
            mSetContentViewCount++;
            activity.setContentView(layoutResID);
        }

        @Override
        public boolean hasWindowFocus(Activity activity) {
            return mHasWindowFocus;
        }

        @Override
        public View findViewById(Activity activity, int id) {
            if (mReturnNullForRootView && id == android.R.id.content) {
                return null;
            }
            return activity.findViewById(id);
        }

        @Override
        public int getDisplayId(Activity activity) {
            return mDisplayId;
        }

        @Override
        public PackageManager getPackageManager(Activity activity) {
            return mPackageManager;
        }

        @Override
        public OnBackInvokedDispatcher getOnBackInvokedDispatcher(Activity activity) {
            return mOnBackInvokedDispatcher;
        }

        @Override
        public KeyguardManager getKeyguardManager(Activity activity) {
            return mKeyguardManager;
        }

        @Override
        public AppLockManager getAppLockManager(Activity activity) {
            return mAppLockManager;
        }

        @Override
        public BiometricPrompt.Builder getBiometricPromptBuilder(Activity activity) {
            return mBiometricPromptBuilder;
        }

        @Override
        public IntentSender getIntentSender(Intent intent) {
            try {
                mOriginalIntentSender = intent.getParcelableExtra(Intent.EXTRA_INTENT,
                        IntentSender.class);
            } catch (BadParcelableException e) {
                // If unparceling fails, it means the IntentSender was mocked.
                mOriginalIntentSender = mIntentSender;
            }
            return mOriginalIntentSender;
        }

        @Override
        public IntentSender getUninstallStatusReceiver(Intent intent) {
            return mUninstallStatusReceiver;
        }

        @Override
        public void sendTargetIntent(Activity activity, @NonNull IntentSender target) {
            if (target.equals(mOriginalIntentSender)) {
                mTargetIntentSentCount++;
                mWasFinishingWhenIntentSent = activity.isFinishing();
            }
        }

        boolean wasTargetIntentSent() {
            return mTargetIntentSentCount > 0;
        }

        boolean wasFinishingWhenIntentSent() {
            return mWasFinishingWhenIntentSent;
        }

        int getTargetIntentSentCount() {
            return mTargetIntentSentCount;
        }

        int getThemeResId() {
            return mThemeResId;
        }

        boolean isTranslucent() {
            return mIsTranslucent;
        }

        int getContentViewId() {
            return mContentViewId;
        }

        int getSetContentViewCount() {
            return mSetContentViewCount;
        }

        void resetSetContentViewCount() {
            mSetContentViewCount = 0;
        }

        void setDisplayId(int displayId) {
            mDisplayId = displayId;
        }

        void setReturnNullForRootView(boolean returnNull) {
            mReturnNullForRootView = returnNull;
        }

        void setHasWindowFocus(boolean hasFocus) {
            mHasWindowFocus = hasFocus;
        }

        @Override
        public void moveTaskToBack(Activity activity, boolean nonRoot) {
            mWasTaskMovedToBack = true;
        }

        boolean wasTaskMovedToBack() {
            return mWasTaskMovedToBack;
        }
    }
}
