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
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.Activity;
import android.app.KeyguardManager;
import android.app.admin.DevicePolicyManager;
import android.app.role.RoleManager;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.PackageManager.ApplicationInfoFlags;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricPrompt;
import android.os.Process;
import android.os.UserHandle;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.provider.Settings;
import android.security.Flags;
import android.testing.TestableContext;
import android.widget.Toast;

import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.platform.app.InstrumentationRegistry;

import com.android.internal.R;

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

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Unit tests for {@link AppLockActivity}.
 *
 * <p>We can't test {@link AppLockActivity} directly since it launches in a separate process and
 * {@link ActivityScenario} only supports testing in the main process, so we're using
 * {@link TestAppLockActivity} that extends {@link AppLockActivity} for testing.
 */
@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(TestParameterInjector.class)
public class AppLockActivityTest {
    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private static final String APP_LOCK_SETTINGS_AUTH_ACTIVITY_NAME =
            ".safetycenter.ui.applock.AppLockAuthenticationActivity";
    private static final String SETTINGS_PACKAGE_NAME = "com.android.settings";
    private static final String ROLE_SYSTEM_GALLERY = "android.app.role.SYSTEM_GALLERY";
    private static final String SYSTEM_PACKAGE_NAME = "android";
    private static final String TEST_PACKAGE_NAME = "com.android.test";
    private static final String TEST_APP_LABEL = "Test App";
    private static final int APP_UID = 12345;
    private static final int TEST_USER_ID = 10;
    private static final int ADD_SCREEN_LOCK_BUTTON_RES_ID =
            R.id.app_lock_dialog_add_screen_lock_button;
    private static final int CANCEL_BUTTON_RES_ID = R.id.app_lock_dialog_cancel_button;
    private static final int APP_LOCK_SETTINGS_PROMO_DIALOG_POSITIVE_BUTTON_RES_ID =
            R.id.app_lock_settings_promo_dialog_positive_button;
    private static final int APP_LOCK_SETTINGS_PROMO_DIALOG_NEGATIVE_BUTTON_RES_ID =
            R.id.app_lock_settings_promo_dialog_negative_button;
    private static final int EXPECTED_RESULT_TOAST_DURATION = Toast.LENGTH_SHORT;
    private static final int INVALID_TOAST_DURATION = -1;
    private static final int REQUEST_CODE_SET_SCREEN_LOCK = 1;
    private static final int REQUEST_CODE_USER_EDUCATION_DIALOG = 2;
    private static final int REQUEST_CODE_APP_PERMISSION_REVIEW_DIALOG = 3;

    @Rule
    public final TestableContext mContext = new TestableContext(
            ApplicationProvider.getApplicationContext());

    private final Map<String, List<String>> mRoleHolders = new HashMap<>();
    private ApplicationInfo mApplicationInfo;
    @Mock
    private PackageManager mPackageManager;
    @Mock
    private KeyguardManager mKeyguardManager;
    @Mock
    private AppLockActivity.Injector mInjector;
    @Mock
    private BiometricPrompt.Builder mBiometricPromptBuilder;
    @Mock
    private BiometricPrompt mBiometricPrompt;

    private AutoCloseable mMockCloseable;

    @Before
    public void setUp() throws Exception {
        mMockCloseable = MockitoAnnotations.openMocks(this);

        mRoleHolders.clear();

        mApplicationInfo = spy(new ApplicationInfo());

        when(mPackageManager.getApplicationInfo(eq(TEST_PACKAGE_NAME), argThat(flags ->
                flags.getValue() == PackageManager.GET_APP_LOCK_INFO || flags.getValue() == 0)))
                .thenReturn(mApplicationInfo);
        when(mApplicationInfo.loadLabel(mPackageManager)).thenReturn(TEST_APP_LABEL);

        AppLockActivity.setInjectorForTesting(mInjector);

        when(mInjector.getRoleHolders(any(), anyString())).thenAnswer(invocation -> {
            String roleName = invocation.getArgument(1);
            return mRoleHolders.getOrDefault(roleName, Collections.emptyList());
        });
        when(mInjector.getCallingUid()).thenReturn(Process.SYSTEM_UID);
        when(mInjector.getBiometricPromptBuilder(any())).thenReturn(mBiometricPromptBuilder);
        when(mBiometricPromptBuilder.setTitle(any())).thenReturn(mBiometricPromptBuilder);
        when(mBiometricPromptBuilder.setDescription(any())).thenReturn(mBiometricPromptBuilder);
        when(mBiometricPromptBuilder.setLogoDescription(any())).thenReturn(mBiometricPromptBuilder);
        when(mBiometricPromptBuilder.setAllowedAuthenticators(anyInt())).thenReturn(
                mBiometricPromptBuilder);
        when(mBiometricPromptBuilder.setLogoBitmap(any())).thenReturn(mBiometricPromptBuilder);
        when(mBiometricPromptBuilder.build()).thenReturn(mBiometricPrompt);

        Settings.Secure.putIntForUser(mContext.getContentResolver(),
                Settings.Secure.APP_LOCK_SETTINGS_DISCOVERED,
                Settings.Secure.APP_LOCK_SETTINGS_DISCOVERED_STATE_INITIAL,
                UserHandle.myUserId());

        final ResolveInfo appLockSettingsResolveInfo = new ResolveInfo();
        appLockSettingsResolveInfo.activityInfo = new ActivityInfo();
        appLockSettingsResolveInfo.activityInfo.packageName = SETTINGS_PACKAGE_NAME;
        appLockSettingsResolveInfo.activityInfo.applicationInfo = new ApplicationInfo();
        appLockSettingsResolveInfo.activityInfo.applicationInfo.flags |=
                ApplicationInfo.FLAG_SYSTEM;
        appLockSettingsResolveInfo.activityInfo.applicationInfo.packageName =
                SETTINGS_PACKAGE_NAME;
        appLockSettingsResolveInfo.activityInfo.name = APP_LOCK_SETTINGS_AUTH_ACTIVITY_NAME;
        when(mPackageManager.resolveActivity(argThat(argIntent -> argIntent != null
                && Settings.ACTION_APP_LOCK_SETTINGS.equals(argIntent.getAction())),
                any(PackageManager.ResolveInfoFlags.class)))
                .thenReturn(appLockSettingsResolveInfo);

        TestAppLockActivity.sPackageManager = mPackageManager;
        mContext.setMockPackageManager(mPackageManager);
        TestAppLockActivity.sKeyguardManager = mKeyguardManager;
        TestAppLockActivity.sShownToastText = null;
        TestAppLockActivity.sShownToastDuration = INVALID_TOAST_DURATION;
        TestAppLockActivity.sThrowOnBiometricEnroll = false;
    }

    @After
    public void tearDown() throws Exception {
        AppLockActivity.setInjectorForTesting(null);
        mMockCloseable.close();
    }

    @Test
    public void createIntent_withNullPackageName_throws(@TestParameter boolean newAppLockEnabled) {
        assertThrows(NullPointerException.class,
                () -> AppLockActivity.createAppLockActivityIntent(null, newAppLockEnabled));
    }

    @Test
    public void createIntent_withAppLockState_returnsCorrectlyConfiguredAppLockActivityIntent(
            @TestParameter boolean newAppLockEnabled) {
        Intent intent = AppLockActivity.createAppLockActivityIntent(TEST_PACKAGE_NAME,
                newAppLockEnabled);
        ComponentName expectedComponentName = new ComponentName(SYSTEM_PACKAGE_NAME,
                AppLockActivity.class.getName());

        assertThat(intent).isNotNull();
        assertThat(intent.getComponent()).isEqualTo(expectedComponentName);
        assertThat(intent.getAction()).isEqualTo(PackageManager.ACTION_SET_APP_LOCK);
        assertThat(intent.getStringExtra(Intent.EXTRA_PACKAGE_NAME)).isEqualTo(TEST_PACKAGE_NAME);
        assertThat(intent.hasExtra(PackageManager.EXTRA_APP_LOCK_NEW_STATE)).isTrue();
        assertThat(intent.getBooleanExtra(PackageManager.EXTRA_APP_LOCK_NEW_STATE, false))
                .isEqualTo(newAppLockEnabled);
        assertThat(intent.getFlags()).isEqualTo(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
    }

    @Test
    public void getPermissionReviewType_roleHolderApp_returnsMatchingReviewType(
            @TestParameter({ROLE_SYSTEM_GALLERY, RoleManager.ROLE_SMS}) String role) {
        mRoleHolders.put(role, List.of(TEST_PACKAGE_NAME));

        final int expectedReviewType = ROLE_SYSTEM_GALLERY.equals(role)
                ? AppLockPermissionReviewActivity.REVIEW_TYPE_PHOTOS
                : AppLockPermissionReviewActivity.REVIEW_TYPE_MESSAGES;
        assertPermissionReviewType(expectedReviewType);
    }

    @Test
    public void getPermissionReviewType_systemAppWithCategory_returnsMatchingReviewType(
            @TestParameter boolean isUpdatedSystemApp,
            @TestParameter({
                Intent.CATEGORY_APP_GALLERY,
                Intent.CATEGORY_APP_FILES,
                Intent.CATEGORY_APP_MESSAGING
            }) String category) {
        if (isUpdatedSystemApp) {
            setupUpdatedSystemApp();
        } else {
            setupSystemApp();
        }
        setupCategoryActivity(TEST_PACKAGE_NAME, category);

        final int expectedReviewType = switch (category) {
            case Intent.CATEGORY_APP_GALLERY -> AppLockPermissionReviewActivity.REVIEW_TYPE_PHOTOS;
            case Intent.CATEGORY_APP_FILES -> AppLockPermissionReviewActivity.REVIEW_TYPE_FILES;
            case Intent.CATEGORY_APP_MESSAGING ->
                    AppLockPermissionReviewActivity.REVIEW_TYPE_MESSAGES;
            default -> AppLockPermissionReviewActivity.REVIEW_TYPE_INVALID;
        };

        assertPermissionReviewType(expectedReviewType);
    }

    @Test
    public void getPermissionReviewType_notReviewableApp_returnsInvalidReviewType() {
        assertPermissionReviewType(AppLockPermissionReviewActivity.REVIEW_TYPE_INVALID);
    }

    @Test
    public void getPermissionReviewType_systemAppWithoutCategory_returnsInvalidReviewType(
            @TestParameter boolean isUpdatedSystemApp) {
        if (isUpdatedSystemApp) {
            setupUpdatedSystemApp();
        } else {
            setupSystemApp();
        }

        assertPermissionReviewType(AppLockPermissionReviewActivity.REVIEW_TYPE_INVALID);
    }

    @Test
    public void getPermissionReviewType_nonSystemAppWithCategory_returnsInvalidReviewType(
            @TestParameter({
                Intent.CATEGORY_APP_GALLERY,
                Intent.CATEGORY_APP_MESSAGING,
                Intent.CATEGORY_APP_FILES
            }) String category) {
        setupCategoryActivity(TEST_PACKAGE_NAME, category);

        assertPermissionReviewType(AppLockPermissionReviewActivity.REVIEW_TYPE_INVALID);
    }

    @Test
    public void getPermissionReviewType_packageNotFound_returnsInvalidReviewType()
            throws Exception {
        setupCategoryActivity(TEST_PACKAGE_NAME, Intent.CATEGORY_APP_FILES);
        when(mPackageManager.getApplicationInfo(eq(TEST_PACKAGE_NAME),
                any(PackageManager.ApplicationInfoFlags.class)))
                .thenThrow(new PackageManager.NameNotFoundException());

        assertPermissionReviewType(AppLockPermissionReviewActivity.REVIEW_TYPE_INVALID);
    }

    @Test
    public void getPermissionReviewType_calledByUnauthorizedUid_throwsSecurityException(
            @TestParameter(valuesProvider = UnauthorizedUidProvider.class) int callingUid) {
        when(mInjector.getCallingUid()).thenReturn(callingUid);

        assertThrows(SecurityException.class, () -> AppLockActivity.getPermissionReviewType(
                mContext, TEST_PACKAGE_NAME));
    }

    @Test
    public void getPermissionReviewType_calledByAuthorizedUid_doesNotThrowSecurityException(
            @TestParameter(valuesProvider = AuthorizedUidProvider.class) int callingUid) {
        when(mInjector.getCallingUid()).thenReturn(callingUid);
        when(mPackageManager.queryIntentActivities(any(Intent.class), anyInt()))
                .thenReturn(Collections.emptyList());

        AppLockActivity.getPermissionReviewType(mContext, TEST_PACKAGE_NAME);
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void launchActivity_withoutIntentExtraPackageName_finishes() {
        Intent intent = createTestAppLockActivityIntentWithoutExtras();
        intent.putExtra(PackageManager.EXTRA_APP_LOCK_NEW_STATE, true);

        try (ActivityScenario<TestAppLockActivity> scenario = ActivityScenario.launch(intent)) {
            assertThat(scenario.getState()).isEqualTo(Lifecycle.State.DESTROYED);
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void launchActivity_withoutIntentExtraAppLockNewState_finishes() {
        Intent intent = createTestAppLockActivityIntentWithoutExtras();
        intent.putExtra(Intent.EXTRA_PACKAGE_NAME, TEST_PACKAGE_NAME);

        try (ActivityScenario<TestAppLockActivity> scenario = ActivityScenario.launch(intent)) {
            assertThat(scenario.getState()).isEqualTo(Lifecycle.State.DESTROYED);
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void launchActivity_whenPackageManagerThrowsNameNotFound_finishes(
            @TestParameter boolean newAppLockEnabled) throws PackageManager.NameNotFoundException {
        Intent intent = createTestAppLockActivityIntent(newAppLockEnabled);
        doThrow(new PackageManager.NameNotFoundException()).when(mPackageManager)
                .getApplicationInfo(anyString(), any(ApplicationInfoFlags.class));

        try (ActivityScenario<TestAppLockActivity> scenario = ActivityScenario.launch(intent)) {
            assertThat(scenario.getState()).isEqualTo(Lifecycle.State.DESTROYED);
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void launchActivity_whenAppLockIsNotSupported_finishes(
            @TestParameter boolean newAppLockEnabled) {
        Intent intent = createTestAppLockActivityIntent(newAppLockEnabled);
        mApplicationInfo.isAppLockSupported = false;
        mApplicationInfo.isAppLockEnabled = !newAppLockEnabled;

        try (ActivityScenario<TestAppLockActivity> scenario = ActivityScenario.launch(intent)) {
            assertThat(scenario.getState()).isEqualTo(Lifecycle.State.DESTROYED);
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void launchActivity_whenAppLockStateIsUnchanged_finishes(
            @TestParameter boolean newAppLockEnabled) {
        Intent intent = createTestAppLockActivityIntent(newAppLockEnabled);
        mApplicationInfo.isAppLockSupported = true;
        mApplicationInfo.isAppLockEnabled = newAppLockEnabled;

        try (ActivityScenario<TestAppLockActivity> scenario = ActivityScenario.launch(intent)) {
            assertThat(scenario.getState()).isEqualTo(Lifecycle.State.DESTROYED);
        }
    }

    @DisableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void launchActivity_withValidIntent_appLockFlagsDisabled_finishes(
            @TestParameter boolean newAppLockEnabled) {
        Intent intent = createTestAppLockActivityIntent(newAppLockEnabled);
        mApplicationInfo.isAppLockSupported = true;
        mApplicationInfo.isAppLockEnabled = !newAppLockEnabled;

        try (ActivityScenario<TestAppLockActivity> scenario = ActivityScenario.launch(intent)) {
            assertThat(scenario.getState()).isEqualTo(Lifecycle.State.DESTROYED);
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void launchActivity_changingAppLockState_deviceSecure_showsBiometricPrompt(
            @TestParameter boolean newAppLockEnabled) {
        final Intent intent = createTestAppLockActivityIntent(newAppLockEnabled);
        mApplicationInfo.isAppLockSupported = true;
        mApplicationInfo.isAppLockEnabled = !newAppLockEnabled;
        when(mKeyguardManager.isDeviceSecure(anyInt())).thenReturn(true);

        try (ActivityScenario<TestAppLockActivity> scenario = ActivityScenario.launch(intent)) {
            scenario.onActivity(activity -> {
                if (newAppLockEnabled) {
                    activity.onActivityResult(REQUEST_CODE_USER_EDUCATION_DIALOG,
                            Activity.RESULT_OK, null);
                }
                assertThat(activity.mBiometricPromptShown).isTrue();
                verifyBiometricPromptDisplayed(newAppLockEnabled);
            });
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void launchActivity_disablingAppLock_deviceInsecure_finishes() {
        final Intent intent = createTestAppLockActivityIntent(/* newAppLockEnabled= */ false);
        mApplicationInfo.isAppLockSupported = true;
        mApplicationInfo.isAppLockEnabled = true;
        when(mKeyguardManager.isDeviceSecure(anyInt())).thenReturn(false);

        try (ActivityScenario<TestAppLockActivity> scenario = ActivityScenario.launch(intent)) {
            assertThat(scenario.getState()).isEqualTo(Lifecycle.State.DESTROYED);
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void launchActivity_enablingAppLock_deviceInsecure_showsAddScreenLockDialog() {
        final Intent intent = createTestAppLockActivityIntent(/* newAppLockEnabled= */ true);
        mApplicationInfo.isAppLockSupported = true;
        mApplicationInfo.isAppLockEnabled = false;
        when(mKeyguardManager.isDeviceSecure(anyInt())).thenReturn(false);

        final String expectedDialogTitle = mContext.getString(
                R.string.app_lock_add_screen_lock_title, TEST_APP_LABEL);
        final String expectedDialogMessage = mContext.getString(
                R.string.app_lock_add_screen_lock_message, TEST_APP_LABEL);

        try (ActivityScenario<TestAppLockActivity> scenario = ActivityScenario.launch(intent)) {
            onView(withText(expectedDialogTitle)).inRoot(isDialog()).check(matches(isDisplayed()));
            onView(withText(expectedDialogMessage)).inRoot(isDialog())
                    .check(matches(isDisplayed()));
            onView(withId(ADD_SCREEN_LOCK_BUTTON_RES_ID)).inRoot(isDialog())
                    .check(matches(isDisplayed()));
            onView(withId(CANCEL_BUTTON_RES_ID)).inRoot(isDialog()).check(matches(isDisplayed()));
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void clickAddScreenLockButtonOnAddScreenLockDialog_startsBiometricEnrollIntent() {
        final Intent intent = createTestAppLockActivityIntent(/* newAppLockEnabled= */ true);
        mApplicationInfo.isAppLockSupported = true;
        mApplicationInfo.isAppLockEnabled = false;
        when(mKeyguardManager.isDeviceSecure(anyInt())).thenReturn(false);

        try (ActivityScenario<TestAppLockActivity> scenario = ActivityScenario.launch(intent)) {
            onView(withId(ADD_SCREEN_LOCK_BUTTON_RES_ID)).inRoot(isDialog()).perform(click());

            scenario.onActivity(activity -> {
                assertThat(activity.mStartedIntentForResult).isNotNull();
                assertThat(activity.mStartedIntentForResult.getAction()).isEqualTo(
                        Settings.ACTION_BIOMETRIC_ENROLL);
                assertThat(activity.mStartedIntentForResult.getIntExtra(
                        Settings.EXTRA_BIOMETRIC_AUTHENTICATORS_ALLOWED, 0))
                        .isEqualTo(BiometricManager.Authenticators.DEVICE_CREDENTIAL);
            });
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void clickAddScreenLockButton_whenBiometricEnrollThrows_fallsBackToSetNewPassword() {
        final Intent intent = createTestAppLockActivityIntent(/* newAppLockEnabled= */ true);
        mApplicationInfo.isAppLockSupported = true;
        mApplicationInfo.isAppLockEnabled = false;
        when(mKeyguardManager.isDeviceSecure(anyInt())).thenReturn(false);
        TestAppLockActivity.sThrowOnBiometricEnroll = true;

        try (ActivityScenario<TestAppLockActivity> scenario = ActivityScenario.launch(intent)) {
            onView(withId(ADD_SCREEN_LOCK_BUTTON_RES_ID)).inRoot(isDialog()).perform(click());

            scenario.onActivity(activity -> {
                assertThat(activity.mStartedIntentForResult).isNotNull();
                assertThat(activity.mStartedIntentForResult.getAction()).isEqualTo(
                        DevicePolicyManager.ACTION_SET_NEW_PASSWORD);
            });
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void clickCancelButtonOnAddScreenLockDialog_finishesActivity() {
        final Intent intent = createTestAppLockActivityIntent(/* newAppLockEnabled= */ true);
        mApplicationInfo.isAppLockSupported = true;
        mApplicationInfo.isAppLockEnabled = false;
        when(mKeyguardManager.isDeviceSecure(anyInt())).thenReturn(false);

        try (ActivityScenario<TestAppLockActivity> scenario = ActivityScenario.launch(intent)) {
            onView(withId(CANCEL_BUTTON_RES_ID)).inRoot(isDialog()).perform(click());

            scenario.onActivity(activity -> assertThat(activity.isFinishing()).isTrue());
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void launchActivity_screenLockSetupFailed_deviceStillInsecure_finishesActivity() {
        final Intent intent = createTestAppLockActivityIntent(/* newAppLockEnabled= */ true);
        mApplicationInfo.isAppLockSupported = true;
        mApplicationInfo.isAppLockEnabled = false;
        when(mKeyguardManager.isDeviceSecure(anyInt())).thenReturn(false);

        try (ActivityScenario<TestAppLockActivity> scenario = ActivityScenario.launch(intent)) {
            scenario.onActivity(activity -> {
                activity.onActivityResult(REQUEST_CODE_SET_SCREEN_LOCK, Activity.RESULT_CANCELED,
                        null);

                assertThat(activity.isFinishing()).isTrue();
                assertThat(activity.mBiometricPromptShown).isFalse();
            });
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void launchActivity_screenLockSetupSuccessful_startsUserEducation() {
        final Intent intent = createTestAppLockActivityIntent(/* newAppLockEnabled= */ true);
        mApplicationInfo.isAppLockSupported = true;
        mApplicationInfo.isAppLockEnabled = false;
        when(mKeyguardManager.isDeviceSecure(anyInt())).thenReturn(false);

        try (ActivityScenario<TestAppLockActivity> scenario = ActivityScenario.launch(intent)) {
            scenario.onActivity(activity -> {
                when(mKeyguardManager.isDeviceSecure(anyInt())).thenReturn(true);
                activity.onActivityResult(REQUEST_CODE_SET_SCREEN_LOCK, Activity.RESULT_OK, null);

                assertThat(activity.mLastRequestCode).isEqualTo(REQUEST_CODE_USER_EDUCATION_DIALOG);
                assertThat(activity.mStartedIntentForResult.getComponent().getClassName())
                        .isEqualTo(AppLockUserEducationActivity.class.getName());
            });
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void testBiometricPrompt_hasAppSpecificLogo() throws Exception {
        final Intent intent = createTestAppLockActivityIntent(/* newAppLockEnabled= */ false);
        mApplicationInfo.isAppLockSupported = true;
        mApplicationInfo.isAppLockEnabled = true;
        final Drawable mockIcon = mock(Drawable.class);
        when(mPackageManager.getApplicationIcon(TEST_PACKAGE_NAME)).thenReturn(mockIcon);
        when(mKeyguardManager.isDeviceSecure(anyInt())).thenReturn(true);

        try (ActivityScenario<TestAppLockActivity> scenario = ActivityScenario.launch(intent)) {
            scenario.onActivity(activity -> {
                assertThat(activity.mBiometricPromptShown).isTrue();
                final ArgumentCaptor<Bitmap> bitmapCaptor = ArgumentCaptor.forClass(Bitmap.class);
                verify(mBiometricPromptBuilder).setLogoBitmap(bitmapCaptor.capture());
                final Bitmap capturedBitmap = bitmapCaptor.getValue();
                final Bitmap expectedBitmap = LockedAppActivity.convertDrawableToBitmap(mockIcon);
                assertThat(capturedBitmap.sameAs(expectedBitmap)).isTrue();
            });
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void testAuthenticationSuccess_changesAppLockState_showsSuccessToastAndFinishes(
            @TestParameter boolean newAppLockEnabled) {
        final Intent intent = createTestAppLockActivityIntent(newAppLockEnabled);
        prepareForAppLockStateChange(newAppLockEnabled, /* success= */ true);
        final int expectedToastResId = newAppLockEnabled
                ? R.string.enable_app_lock_success_toast_message
                : R.string.disable_app_lock_success_toast_message;
        final String expectedSuccessToastText = mContext.getString(expectedToastResId,
                TEST_APP_LABEL);

        try (ActivityScenario<TestAppLockActivity> scenario = ActivityScenario.launch(intent)) {
            scenario.onActivity(activity -> {
                if (newAppLockEnabled) {
                    when(mKeyguardManager.isDeviceSecure(anyInt())).thenReturn(true);
                    activity.onActivityResult(REQUEST_CODE_SET_SCREEN_LOCK, Activity.RESULT_OK,
                            null);
                    activity.onActivityResult(REQUEST_CODE_USER_EDUCATION_DIALOG,
                            Activity.RESULT_OK, null);
                }
                captureAuthenticationCallback().onAuthenticationSucceeded(mock(
                        BiometricPrompt.AuthenticationResult.class));

                verify(mPackageManager).setPackageAppLockEnabled(TEST_PACKAGE_NAME,
                        newAppLockEnabled);
                assertThat(TestAppLockActivity.sShownToastText.toString()).isEqualTo(
                        expectedSuccessToastText);
                assertThat(TestAppLockActivity.sShownToastDuration).isEqualTo(
                        EXPECTED_RESULT_TOAST_DURATION);
                assertThat(activity.isFinishing()).isTrue();
            });
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void testAuthenticationError_enablingAppLock_showsFailureToastAndFinishes() {
        final Intent intent = createTestAppLockActivityIntent(/* newAppLockEnabled= */ true);
        mApplicationInfo.isAppLockSupported = true;
        mApplicationInfo.isAppLockEnabled = false;
        when(mKeyguardManager.isDeviceSecure(anyInt())).thenReturn(false);
        final String expectedFailureToastText = mContext.getString(
                R.string.enable_app_lock_failure_toast_message, TEST_APP_LABEL);

        try (ActivityScenario<TestAppLockActivity> scenario = ActivityScenario.launch(intent)) {
            scenario.onActivity(activity -> {
                when(mKeyguardManager.isDeviceSecure(anyInt())).thenReturn(true);
                activity.onActivityResult(REQUEST_CODE_SET_SCREEN_LOCK, Activity.RESULT_OK, null);
                activity.onActivityResult(REQUEST_CODE_USER_EDUCATION_DIALOG, Activity.RESULT_OK,
                        null);
                captureAuthenticationCallback().onAuthenticationError(
                        BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED, "User canceled");

                verify(mPackageManager, never()).setPackageAppLockEnabled(
                        anyString(), anyBoolean());
                assertThat(TestAppLockActivity.sShownToastText.toString()).isEqualTo(
                        expectedFailureToastText);
                assertThat(TestAppLockActivity.sShownToastDuration).isEqualTo(
                        EXPECTED_RESULT_TOAST_DURATION);
                assertThat(activity.isFinishing()).isTrue();
            });
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void testAuthenticationError_disablingAppLock_finishes() {
        final Intent intent = createTestAppLockActivityIntent(/* newAppLockEnabled= */ false);
        mApplicationInfo.isAppLockSupported = true;
        mApplicationInfo.isAppLockEnabled = true;
        when(mKeyguardManager.isDeviceSecure(anyInt())).thenReturn(true);

        try (ActivityScenario<TestAppLockActivity> scenario = ActivityScenario.launch(intent)) {
            scenario.onActivity(activity -> {
                captureAuthenticationCallback().onAuthenticationError(
                        BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED, "User canceled");

                verify(mPackageManager, never()).setPackageAppLockEnabled(
                        anyString(), anyBoolean());
                assertThat(activity.isFinishing()).isTrue();
            });
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void testLaunchesUserEducation_enablingAppLock_whenDeviceIsSecure() {
        mApplicationInfo.isAppLockSupported = true;
        mApplicationInfo.isAppLockEnabled = false;
        when(mKeyguardManager.isDeviceSecure(anyInt())).thenReturn(true);
        Intent intent = createTestAppLockActivityIntent(true);

        try (ActivityScenario<TestAppLockActivity> scenario = ActivityScenario.launch(intent)) {
            scenario.onActivity(activity -> {
                assertThat(activity.mLastRequestCode).isEqualTo(
                        REQUEST_CODE_USER_EDUCATION_DIALOG);
                assertThat(activity.mStartedIntentForResult.getComponent().getClassName())
                        .isEqualTo(AppLockUserEducationActivity.class.getName());
            });
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void onActivityResult_userEducationOk_isPhotoApp_startsPermissionReview() {
        final Intent intent = createTestAppLockActivityIntent(/* newAppLockEnabled= */ true);
        mApplicationInfo.isAppLockSupported = true;
        mApplicationInfo.isAppLockEnabled = false;

        mRoleHolders.put(ROLE_SYSTEM_GALLERY, List.of(TEST_PACKAGE_NAME));

        try (ActivityScenario<TestAppLockActivity> scenario = ActivityScenario.launch(intent)) {
            scenario.onActivity(activity -> {
                activity.onActivityResult(REQUEST_CODE_USER_EDUCATION_DIALOG, Activity.RESULT_OK,
                        /* data= */ null);

                assertThat(activity.mLastRequestCode).isEqualTo(
                        REQUEST_CODE_APP_PERMISSION_REVIEW_DIALOG);
                assertThat(activity.mStartedIntentForResult).isNotNull();
                assertThat(activity.mStartedIntentForResult.getComponent().getClassName())
                        .contains("AppLockPermissionReviewActivity");
            });
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void onActivityResult_userEducationOk_isFilesApp_startsPermissionReview() {
        final Intent intent = createTestAppLockActivityIntent(/* newAppLockEnabled= */ true);
        mApplicationInfo.isAppLockSupported = true;
        mApplicationInfo.isAppLockEnabled = false;

        setupFilesApp(TEST_PACKAGE_NAME);

        try (ActivityScenario<TestAppLockActivity> scenario = ActivityScenario.launch(intent)) {
            scenario.onActivity(activity -> {
                activity.onActivityResult(REQUEST_CODE_USER_EDUCATION_DIALOG, Activity.RESULT_OK,
                        /* data= */ null);

                assertThat(activity.mLastRequestCode).isEqualTo(
                        REQUEST_CODE_APP_PERMISSION_REVIEW_DIALOG);
                assertThat(activity.mStartedIntentForResult).isNotNull();
                assertThat(activity.mStartedIntentForResult.getComponent().getClassName())
                        .contains("AppLockPermissionReviewActivity");
            });
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void onActivityResult_userEducationOk_isMessagesApp_startsPermissionReview() {
        final Intent intent = createTestAppLockActivityIntent(/* newAppLockEnabled= */ true);
        mApplicationInfo.isAppLockSupported = true;
        mApplicationInfo.isAppLockEnabled = false;

        mRoleHolders.put(RoleManager.ROLE_SMS, List.of(TEST_PACKAGE_NAME));

        try (ActivityScenario<TestAppLockActivity> scenario = ActivityScenario.launch(intent)) {
            scenario.onActivity(activity -> {
                activity.onActivityResult(REQUEST_CODE_USER_EDUCATION_DIALOG, Activity.RESULT_OK,
                        /* data= */ null);

                assertThat(activity.mLastRequestCode).isEqualTo(
                        REQUEST_CODE_APP_PERMISSION_REVIEW_DIALOG);
                assertThat(activity.mStartedIntentForResult).isNotNull();
                assertThat(activity.mStartedIntentForResult.getComponent().getClassName())
                        .contains("AppLockPermissionReviewActivity");
            });
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void onActivityResult_userEducationOk_notReviewableApp_doesNotStartPermissionReview() {
        final Intent intent = createTestAppLockActivityIntent(true);
        mApplicationInfo.isAppLockSupported = true;
        mApplicationInfo.isAppLockEnabled = false;
        when(mPackageManager.queryIntentActivities(any(Intent.class), anyInt())).thenReturn(
                Collections.emptyList());

        try (ActivityScenario<TestAppLockActivity> scenario = ActivityScenario.launch(intent)) {
            scenario.onActivity(activity -> {
                activity.onActivityResult(REQUEST_CODE_USER_EDUCATION_DIALOG, Activity.RESULT_OK,
                        /* data= */ null);

                assertThat(activity.mLastRequestCode).isNotEqualTo(
                        REQUEST_CODE_APP_PERMISSION_REVIEW_DIALOG);
            });
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void testAppLockSettingsDiscoveredStatesAreValid() {
        assertThat(Settings.Secure.APP_LOCK_SETTINGS_DISCOVERED_STATE_THRESHOLD)
                .isAtLeast(Settings.Secure.APP_LOCK_SETTINGS_DISCOVERED_STATE_INITIAL);
        assertThat(Settings.Secure.APP_LOCK_SETTINGS_DISCOVERED_STATE_INITIAL)
                .isGreaterThan(Settings.Secure.APP_LOCK_SETTINGS_DISCOVERED_STATE_DISCOVERED);
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void
            testSettingsPageNotDiscovered_enablAppAtThresholdMinusOne_onAuthSuccess_launchPromo() {
        final Intent intent = createTestAppLockActivityIntent(/* newAppLockEnabled= */ true);
        prepareForAppLockStateChange(/* newAppLockEnabled= */ true, /* success= */ true);
        Settings.Secure.putIntForUser(mContext.getContentResolver(),
                Settings.Secure.APP_LOCK_SETTINGS_DISCOVERED,
                Settings.Secure.APP_LOCK_SETTINGS_DISCOVERED_STATE_THRESHOLD - 1,
                UserHandle.myUserId());

        final String expectedPromoDialogTitle = mContext.getString(
                R.string.app_lock_settings_promo_dialog_title);
        final String expectedPromoDialogMessage = mContext.getString(
                R.string.app_lock_settings_promo_dialog_description, TEST_APP_LABEL);

        try (ActivityScenario<TestAppLockActivity> scenario = ActivityScenario.launch(intent)) {
            scenario.onActivity(activity -> {
                activity.onActivityResult(REQUEST_CODE_USER_EDUCATION_DIALOG,
                        Activity.RESULT_OK, null);
                captureAuthenticationCallback().onAuthenticationSucceeded(mock(
                        BiometricPrompt.AuthenticationResult.class));
                assertThat(TestAppLockActivity.sShownToastText).isNull();
            });

            onView(withText(expectedPromoDialogTitle)).check(matches(isDisplayed()));
            onView(withText(expectedPromoDialogMessage)).check(matches(isDisplayed()));
            onView(withId(APP_LOCK_SETTINGS_PROMO_DIALOG_POSITIVE_BUTTON_RES_ID))
                    .check(matches(isDisplayed()));
            onView(withId(APP_LOCK_SETTINGS_PROMO_DIALOG_NEGATIVE_BUTTON_RES_ID))
                    .check(matches(isDisplayed()));
            int discoveredState = Settings.Secure.getIntForUser(mContext.getContentResolver(),
                    Settings.Secure.APP_LOCK_SETTINGS_DISCOVERED,
                    Settings.Secure.APP_LOCK_SETTINGS_DISCOVERED_STATE_INITIAL,
                    UserHandle.myUserId());
            assertThat(discoveredState).isEqualTo(
                    Settings.Secure.APP_LOCK_SETTINGS_DISCOVERED_STATE_DISCOVERED);
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void testSettingsPageNotDiscovered_enableAppLockAtInitialState_onAuthSuccess_finishes() {
        final Intent intent = createTestAppLockActivityIntent(/* newAppLockEnabled= */ true);
        prepareForAppLockStateChange(/* newAppLockEnabled= */ true, /* success= */ true);

        try (ActivityScenario<TestAppLockActivity> scenario = ActivityScenario.launch(intent)) {
            scenario.onActivity(activity -> {
                activity.onActivityResult(REQUEST_CODE_USER_EDUCATION_DIALOG,
                        Activity.RESULT_OK, null);
                captureAuthenticationCallback().onAuthenticationSucceeded(mock(
                        BiometricPrompt.AuthenticationResult.class));
                assertThat(activity.isFinishing()).isTrue();
            });

            int discoveredState = Settings.Secure.getIntForUser(mContext.getContentResolver(),
                    Settings.Secure.APP_LOCK_SETTINGS_DISCOVERED,
                    Settings.Secure.APP_LOCK_SETTINGS_DISCOVERED_STATE_INITIAL,
                    UserHandle.myUserId());
            assertThat(discoveredState).isEqualTo(
                    Settings.Secure.APP_LOCK_SETTINGS_DISCOVERED_STATE_INITIAL + 1);
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void testAppLockSettingsDiscovered_enablingAppLock_onAuthenticationSuccess_finishes() {
        final Intent intent = createTestAppLockActivityIntent(/* newAppLockEnabled= */ true);
        prepareForAppLockStateChange(/* newAppLockEnabled= */ true, /* success= */ true);
        Settings.Secure.putIntForUser(mContext.getContentResolver(),
                Settings.Secure.APP_LOCK_SETTINGS_DISCOVERED,
                Settings.Secure.APP_LOCK_SETTINGS_DISCOVERED_STATE_DISCOVERED,
                UserHandle.myUserId());

        try (ActivityScenario<TestAppLockActivity> scenario = ActivityScenario.launch(intent)) {
            scenario.onActivity(activity -> {
                activity.onActivityResult(REQUEST_CODE_USER_EDUCATION_DIALOG,
                        Activity.RESULT_OK, null);
                captureAuthenticationCallback().onAuthenticationSucceeded(mock(
                        BiometricPrompt.AuthenticationResult.class));
                assertThat(activity.isFinishing()).isTrue();
            });

            int discoveredState = Settings.Secure.getIntForUser(mContext.getContentResolver(),
                    Settings.Secure.APP_LOCK_SETTINGS_DISCOVERED,
                    Settings.Secure.APP_LOCK_SETTINGS_DISCOVERED_STATE_INITIAL,
                    UserHandle.myUserId());
            assertThat(discoveredState).isEqualTo(
                    Settings.Secure.APP_LOCK_SETTINGS_DISCOVERED_STATE_DISCOVERED);
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void testAppLockSettingsNotAvailable_doesNotLaunchAppLockSettingsPromoAndFinishes() {
        final Intent intent = createTestAppLockActivityIntent(/* newAppLockEnabled= */ true);
        prepareForAppLockStateChange(/* newAppLockEnabled= */ true, /* success= */ true);
        Settings.Secure.putIntForUser(mContext.getContentResolver(),
                Settings.Secure.APP_LOCK_SETTINGS_DISCOVERED,
                Settings.Secure.APP_LOCK_SETTINGS_DISCOVERED_STATE_THRESHOLD - 1,
                UserHandle.myUserId());

        when(mPackageManager.resolveActivity(argThat(argIntent -> argIntent != null
                && Settings.ACTION_APP_LOCK_SETTINGS.equals(argIntent.getAction())),
                any(PackageManager.ResolveInfoFlags.class)))
                .thenReturn(null);

        try (ActivityScenario<TestAppLockActivity> scenario = ActivityScenario.launch(intent)) {
            scenario.onActivity(activity -> {
                activity.onActivityResult(REQUEST_CODE_USER_EDUCATION_DIALOG,
                        Activity.RESULT_OK, null);
                captureAuthenticationCallback().onAuthenticationSucceeded(mock(
                        BiometricPrompt.AuthenticationResult.class));
                assertThat(activity.isFinishing()).isTrue();
            });
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void clickSettingButtonOnAppLockSettingsPromoDialog_startsAppLockSettingsActivity() {
        final Intent intent = createTestAppLockActivityIntent(/* newAppLockEnabled= */ true);
        prepareForAppLockStateChange(/* newAppLockEnabled= */ true, /* success= */ true);
        Settings.Secure.putIntForUser(mContext.getContentResolver(),
                Settings.Secure.APP_LOCK_SETTINGS_DISCOVERED,
                Settings.Secure.APP_LOCK_SETTINGS_DISCOVERED_STATE_THRESHOLD - 1,
                UserHandle.myUserId());

        try (ActivityScenario<TestAppLockActivity> scenario = ActivityScenario.launch(intent)) {
            scenario.onActivity(activity -> {
                activity.onActivityResult(REQUEST_CODE_USER_EDUCATION_DIALOG,
                        Activity.RESULT_OK, null);
                captureAuthenticationCallback().onAuthenticationSucceeded(mock(
                        BiometricPrompt.AuthenticationResult.class));
            });

            onView(withId(APP_LOCK_SETTINGS_PROMO_DIALOG_POSITIVE_BUTTON_RES_ID)).perform(click());

            scenario.onActivity(activity -> {
                assertThat(activity.mStartedIntent).isNotNull();
                assertThat(activity.mStartedIntent.getAction()).isEqualTo(
                        Settings.ACTION_APP_LOCK_SETTINGS);
                assertThat(activity.mStartedIntent.getPackage()).isEqualTo(
                        SETTINGS_PACKAGE_NAME);
                assertThat(activity.mStartedIntent.getFlags()).isEqualTo(
                        Intent.FLAG_ACTIVITY_NEW_TASK);
                assertThat(activity.isFinishing()).isTrue();
            });
            int discoveredState = Settings.Secure.getIntForUser(mContext.getContentResolver(),
                    Settings.Secure.APP_LOCK_SETTINGS_DISCOVERED,
                    Settings.Secure.APP_LOCK_SETTINGS_DISCOVERED_STATE_INITIAL,
                    UserHandle.myUserId());
            assertThat(discoveredState).isEqualTo(
                    Settings.Secure.APP_LOCK_SETTINGS_DISCOVERED_STATE_DISCOVERED);
        }
    }

    @EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void clickCloseButtonOnAppLockSettingsPromoDialog_finishesActivity() {
        final Intent intent = createTestAppLockActivityIntent(/* newAppLockEnabled= */ true);
        prepareForAppLockStateChange(/* newAppLockEnabled= */ true, /* success= */ true);
        Settings.Secure.putIntForUser(mContext.getContentResolver(),
                Settings.Secure.APP_LOCK_SETTINGS_DISCOVERED,
                Settings.Secure.APP_LOCK_SETTINGS_DISCOVERED_STATE_THRESHOLD - 1,
                UserHandle.myUserId());

        try (ActivityScenario<TestAppLockActivity> scenario = ActivityScenario.launch(intent)) {
            scenario.onActivity(activity -> {
                activity.onActivityResult(REQUEST_CODE_USER_EDUCATION_DIALOG,
                        Activity.RESULT_OK, null);
                captureAuthenticationCallback().onAuthenticationSucceeded(mock(
                        BiometricPrompt.AuthenticationResult.class));
            });

            onView(withId(APP_LOCK_SETTINGS_PROMO_DIALOG_NEGATIVE_BUTTON_RES_ID)).perform(click());

            scenario.onActivity(activity -> assertThat(activity.isFinishing()).isTrue());
            int discoveredState = Settings.Secure.getIntForUser(mContext.getContentResolver(),
                    Settings.Secure.APP_LOCK_SETTINGS_DISCOVERED,
                    Settings.Secure.APP_LOCK_SETTINGS_DISCOVERED_STATE_INITIAL,
                    UserHandle.myUserId());
            assertThat(discoveredState).isEqualTo(
                    Settings.Secure.APP_LOCK_SETTINGS_DISCOVERED_STATE_DISCOVERED);
        }
    }

    @Test
    public void testInjector_defaultMethods() {
        final AppLockActivity.Injector injector = new AppLockActivity.Injector();
        assertThat(injector.getCallingUid()).isEqualTo(Process.myUid());
        InstrumentationRegistry.getInstrumentation().getUiAutomation()
                .adoptShellPermissionIdentity();
        try {
            assertThat(injector.getRoleHolders(mContext, RoleManager.ROLE_SMS)).isNotNull();
        } finally {
            InstrumentationRegistry.getInstrumentation().getUiAutomation()
                    .dropShellPermissionIdentity();
        }
    }

    private Intent createTestAppLockActivityIntentWithoutExtras() {
        return new Intent(mContext, TestAppLockActivity.class).setFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
    }

    private Intent createTestAppLockActivityIntent(boolean newAppLockEnabled) {
        return createTestAppLockActivityIntentWithoutExtras()
                .putExtra(Intent.EXTRA_PACKAGE_NAME, TEST_PACKAGE_NAME)
                .putExtra(PackageManager.EXTRA_APP_LOCK_NEW_STATE, newAppLockEnabled);
    }

    private void prepareForAppLockStateChange(boolean newAppLockEnabled, boolean success) {
        mApplicationInfo.isAppLockSupported = true;
        mApplicationInfo.isAppLockEnabled = !newAppLockEnabled;
        when(mKeyguardManager.isDeviceSecure(anyInt())).thenReturn(true);
        when(mPackageManager.setPackageAppLockEnabled(TEST_PACKAGE_NAME, newAppLockEnabled))
                .thenReturn(success);
    }

    private void verifyBiometricPromptDisplayed(boolean newAppLockEnabled) {
        final String expectedTitle = mContext.getString(R.string.biometric_dialog_default_title);
        final String expectedDescription = newAppLockEnabled
                ? mContext.getString(R.string.enable_app_lock_biometric_prompt_subtitle,
                        TEST_APP_LABEL)
                : mContext.getString(R.string.disable_app_lock_biometric_prompt_subtitle,
                        TEST_APP_LABEL);

        verify(mBiometricPromptBuilder).setTitle(expectedTitle);
        verify(mBiometricPromptBuilder).setDescription(expectedDescription);
        verify(mBiometricPromptBuilder).setLogoDescription(TEST_APP_LABEL);
        verify(mBiometricPromptBuilder).setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG
                        | BiometricManager.Authenticators.DEVICE_CREDENTIAL);
        verify(mBiometricPromptBuilder).build();
        verify(mBiometricPrompt).authenticate(any(), any(), any());
    }

    private BiometricPrompt.AuthenticationCallback captureAuthenticationCallback() {
        ArgumentCaptor<BiometricPrompt.AuthenticationCallback> callbackCaptor =
                ArgumentCaptor.forClass(BiometricPrompt.AuthenticationCallback.class);
        verify(mBiometricPrompt).authenticate(any(), any(), callbackCaptor.capture());
        return callbackCaptor.getValue();
    }

    private void setupSystemApp() {
        mApplicationInfo.flags |= ApplicationInfo.FLAG_SYSTEM;
    }

    private void setupUpdatedSystemApp() {
        mApplicationInfo.flags |= ApplicationInfo.FLAG_UPDATED_SYSTEM_APP;
    }

    private void setupCategoryActivity(final String packageName, final String category) {
        final ResolveInfo resolveInfo = new ResolveInfo();
        when(mPackageManager.resolveActivity(argThat((Intent argIntent) ->
                argIntent != null && Intent.ACTION_MAIN.equals(argIntent.getAction())
                && argIntent.hasCategory(category) && packageName.equals(argIntent.getPackage())),
                any(PackageManager.ResolveInfoFlags.class))).thenReturn(resolveInfo);
    }

    private void setupFilesApp(final String packageName) {
        setupSystemApp();
        setupCategoryActivity(packageName, Intent.CATEGORY_APP_FILES);
    }

    private void assertPermissionReviewType(final int expectedReviewType) {
        final int reviewType = AppLockActivity.getPermissionReviewType(mContext, TEST_PACKAGE_NAME);
        assertThat(reviewType).isEqualTo(expectedReviewType);
    }

    /**
     * A test-specific subclass of {@link AppLockActivity}.
     *
     * <p><b>Visibility:</b> This class must be declared {@code public} so that the Android testing
     * framework can instantiate it.
     */
    public static class TestAppLockActivity extends AppLockActivity {
        // These variables are defined in the setUp() method.
        static KeyguardManager sKeyguardManager;
        static PackageManager sPackageManager;
        static CharSequence sShownToastText;
        static int sShownToastDuration;
        static boolean sThrowOnBiometricEnroll = false;

        int mLastRequestCode = -1;
        boolean mBiometricPromptShown = false;
        Intent mStartedIntent;
        Intent mStartedIntentForResult;

        @Override
        public PackageManager getPackageManager() {
            return sPackageManager;
        }

        @Override
        public Object getSystemService(String name) {
            if (Context.KEYGUARD_SERVICE.equals(name)) {
                return sKeyguardManager;
            }
            return super.getSystemService(name);
        }

        @Override
        protected void showToast(CharSequence toastText, int duration) {
            sShownToastText = toastText;
            sShownToastDuration = duration;
        }

        @Override
        public void startActivityForResult(Intent intent, int requestCode) {
            if (sThrowOnBiometricEnroll
                    && Settings.ACTION_BIOMETRIC_ENROLL.equals(intent.getAction())) {
                throw new ActivityNotFoundException("Biometric enroll not found");
            }
            mStartedIntentForResult = intent;
            mLastRequestCode = requestCode;
        }

        @Override
        public void startActivity(Intent intent) {
            mStartedIntent = intent;
        }

        @Override
        public void onActivityResult(int requestCode, int resultCode, Intent data) {
            super.onActivityResult(requestCode, resultCode, data);
        }

        @Override
        protected void showBiometricPrompt(String packageName, CharSequence packageLabel,
                boolean newAppLockEnabled) {
            mBiometricPromptShown = true;
            super.showBiometricPrompt(packageName, packageLabel, newAppLockEnabled);
        }
    }

    static final class UnauthorizedUidProvider implements
            TestParameter.TestParameterValuesProvider {
        @Override
        public List<Integer> provideValues() {
            return List.of(Process.INVALID_UID, APP_UID, UserHandle.getUid(TEST_USER_ID, APP_UID));
        }
    }

    static final class AuthorizedUidProvider implements
            TestParameter.TestParameterValuesProvider {
        @Override
        public List<Integer> provideValues() {
            return List.of(
                    Process.SYSTEM_UID,
                    Process.ROOT_UID,
                    UserHandle.getUid(TEST_USER_ID, Process.SYSTEM_UID),
                    UserHandle.getUid(TEST_USER_ID, Process.ROOT_UID)
            );
        }
    }
}
