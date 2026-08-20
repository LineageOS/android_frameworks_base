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

package com.android.internal.app;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.when;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.hardware.biometrics.BiometricEnrollmentStatus;
import android.hardware.biometrics.BiometricManager;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.security.Flags;
import android.util.ArrayMap;

import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.espresso.intent.Intents;

import com.android.compatibility.common.util.DisableAnimationRule;
import com.android.internal.R;
import com.android.internal.widget.LockPatternUtils;

import com.google.testing.junit.testparameterinjector.TestParameter;
import com.google.testing.junit.testparameterinjector.TestParameterInjector;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

/**
 * Unit tests for {@link AppLockUserEducationActivity}.
 *
 * <p>We can't test {@link AppLockUserEducationActivity} directly since it may launch in a separate
 * process and {@link ActivityScenario} only supports testing in the main process, so we're using
 * {@link TestAppLockUserEducationActivity} that extends {@link AppLockUserEducationActivity} for
 * testing.
 */
@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(TestParameterInjector.class)
@EnableFlags({Flags.FLAG_APP_LOCK_CORE})
public class AppLockUserEducationActivityTest {
    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();
    @Rule
    public final DisableAnimationRule mDisableAnimationRule = new DisableAnimationRule();

    private static final String TEST_PACKAGE_NAME = "com.android.test";
    private static final String TEST_APP_LABEL = "Test App";

    private final Context mContext = ApplicationProvider.getApplicationContext();
    private final Intent mDefaultIntent = createTestAppLockUserEducationIntent(TEST_PACKAGE_NAME,
            TEST_APP_LABEL);

    @Mock
    private AppLockUserEducationActivity.Injector mMockInjector;
    @Mock
    private LockPatternUtils mMockLockPatternUtils;
    @Mock
    private BiometricManager mMockBiometricManager;

    private AutoCloseable mMockCloseable;

    @Before
    public void setUp() throws Exception {
        mMockCloseable = MockitoAnnotations.openMocks(this);
        Intents.init();

        when(mMockInjector.getLockPatternUtils(any())).thenReturn(mMockLockPatternUtils);
        when(mMockInjector.getBiometricManager(any())).thenReturn(mMockBiometricManager);
        when(mMockLockPatternUtils.getCredentialTypeForUser(anyInt())).thenReturn(
                LockPatternUtils.CREDENTIAL_TYPE_PIN);

        AppLockUserEducationActivity.setInjectorForTesting(mMockInjector);
    }

    @After
    public void tearDown() throws Exception {
        AppLockUserEducationActivity.setInjectorForTesting(null);
        Intents.release();
        mMockCloseable.close();
    }

    @Test
    public void launchActivity_withMissingPackageName_finishes() {
        final Intent intent = createTestAppLockUserEducationIntent(/* packageName= */ null,
                TEST_APP_LABEL);

        try (ActivityScenario<TestAppLockUserEducationActivity> scenario =
                ActivityScenario.launch(intent)) {
            assertThat(scenario.getState()).isEqualTo(Lifecycle.State.DESTROYED);
        }
    }

    @Test
    public void launchActivity_withMissingPackageLabel_finishes() {
        final Intent intent = createTestAppLockUserEducationIntent(TEST_PACKAGE_NAME,
                /* packageLabel= */ null);

        try (ActivityScenario<TestAppLockUserEducationActivity> scenario =
                ActivityScenario.launch(intent)) {
            assertThat(scenario.getState()).isEqualTo(Lifecycle.State.DESTROYED);
        }
    }

    @Test
    public void launchActivity_showsAppLockContent() {
        try (ActivityScenario<TestAppLockUserEducationActivity> scenario =
                ActivityScenario.launch(mDefaultIntent)) {
            onView(withId(R.id.app_lock_edu_dialog)).check(matches(isDisplayed()));
        }
    }

    @Test
    public void launchActivity_displaysCorrectDescription(
            @TestParameter EduDialogDescriptionTestCase testCase) {
        when(mMockLockPatternUtils.getCredentialTypeForUser(anyInt())).thenReturn(
                testCase.mCredentialType);
        setupBiometrics(testCase.mFingerprintStrength, testCase.mFingerprintCount,
                testCase.mFaceStrength, testCase.mFaceCount);

        try (ActivityScenario<TestAppLockUserEducationActivity> scenario =
                ActivityScenario.launch(mDefaultIntent)) {
            final String expectedDescription = mContext.getString(testCase.mExpectedStringResId);
            onView(withId(R.id.app_lock_edu_dialog_desc)).check(matches(withText(
                    expectedDescription)));
        }
    }

    @Test
    public void dialogTitle_displaysCorrectPackageLabel() {
        try (ActivityScenario<TestAppLockUserEducationActivity> scenario =
                ActivityScenario.launch(mDefaultIntent)) {
            final String expectedTitle = mContext.getString(
                    R.string.app_lock_edu_dialog_enable_app_lock_title, TEST_APP_LABEL);

            onView(withId(R.id.app_lock_edu_dialog_title)).check(matches(withText(expectedTitle)));
        }
    }

    @Test
    public void aiDisclaimer_displaysCorrectText() {
        try (ActivityScenario<TestAppLockUserEducationActivity> scenario =
                ActivityScenario.launch(mDefaultIntent)) {
            final String expectedDisclaimer = mContext.getString(
                    R.string.app_lock_edu_dialog_info_ai_disclaimer, TEST_APP_LABEL);

            onView(withId(R.id.app_lock_edu_dialog_info_ai_text))
                    .check(matches(isDisplayed()))
                    .check(matches(withText(expectedDisclaimer)));
        }
    }

    @Test
    public void clickLockAppButton_returnsResultOk() {
        try (ActivityScenario<TestAppLockUserEducationActivity> scenario =
                ActivityScenario.launchActivityForResult(mDefaultIntent)) {
            onView(withId(R.id.app_lock_edu_dialog_btn_lock_app)).perform(click());

            assertThat(scenario.getResult().getResultCode()).isEqualTo(Activity.RESULT_OK);
        }
    }

    @Test
    public void clickCancelButton_onUserEducationScreen_finishesActivity() {
        try (ActivityScenario<TestAppLockUserEducationActivity> scenario =
                ActivityScenario.launch(mDefaultIntent)) {
            onView(withId(R.id.app_lock_edu_dialog_btn_cancel)).perform(click());

            assertThat(scenario.getState()).isEqualTo(Lifecycle.State.DESTROYED);
        }
    }

    private Intent createTestAppLockUserEducationIntent(String packageName,
            CharSequence packageLabel) {
        final Intent intent = new Intent(mContext, TestAppLockUserEducationActivity.class);
        intent.putExtra(Intent.EXTRA_PACKAGE_NAME, packageName);
        intent.putExtra(Intent.EXTRA_TITLE, packageLabel);
        return intent;
    }

    private void setupBiometrics(int fingerprintStrength, int fingerprintEnrollmentCount,
            int faceStrength, int faceEnrollmentCount) {
        final ArrayMap<Integer, BiometricEnrollmentStatus> enrollmentStatus = new ArrayMap<>();
        if (fingerprintEnrollmentCount > 0) {
            enrollmentStatus.put(BiometricManager.TYPE_FINGERPRINT, new BiometricEnrollmentStatus(
                    fingerprintStrength, fingerprintEnrollmentCount));
        }
        if (faceEnrollmentCount > 0) {
            enrollmentStatus.put(BiometricManager.TYPE_FACE, new BiometricEnrollmentStatus(
                    faceStrength, faceEnrollmentCount));
        }
        when(mMockBiometricManager.getEnrollmentStatus()).thenReturn(enrollmentStatus);
    }

    private enum EduDialogDescriptionTestCase {
        // Group 1: Biometrics None
        PIN_ONLY(
                /* fingerprintCount= */ 0,
                /* faceCount= */ 0,
                LockPatternUtils.CREDENTIAL_TYPE_PIN,
                R.string.app_lock_edu_dialog_description_pin
        ),
        PATTERN_ONLY(
                /* fingerprintCount= */ 0,
                /* faceCount= */ 0,
                LockPatternUtils.CREDENTIAL_TYPE_PATTERN,
                R.string.app_lock_edu_dialog_description_pattern
        ),
        PASSWORD_ONLY(
                /* fingerprintCount= */ 0,
                /* faceCount= */ 0,
                LockPatternUtils.CREDENTIAL_TYPE_PASSWORD,
                R.string.app_lock_edu_dialog_description_password
        ),

        // Group 2: Biometrics FP (Single)
        FP_PIN(
                /* fingerprintCount= */ 1,
                /* faceCount= */ 0,
                LockPatternUtils.CREDENTIAL_TYPE_PIN,
                R.string.app_lock_edu_dialog_description_fp_pin
        ),
        FP_PATTERN(
                /* fingerprintCount= */ 1,
                /* faceCount= */ 0,
                LockPatternUtils.CREDENTIAL_TYPE_PATTERN,
                R.string.app_lock_edu_dialog_description_fp_pattern
        ),
        FP_PASSWORD(
                /* fingerprintCount= */ 1,
                /* faceCount= */ 0,
                LockPatternUtils.CREDENTIAL_TYPE_PASSWORD,
                R.string.app_lock_edu_dialog_description_fp_password
        ),

        // Group 3: Biometrics Face (Single)
        FACE_PIN(
                /* fingerprintCount= */ 0,
                /* faceCount= */ 1,
                LockPatternUtils.CREDENTIAL_TYPE_PIN,
                R.string.app_lock_edu_dialog_description_face_pin
        ),
        FACE_PATTERN(
                /* fingerprintCount= */ 0,
                /* faceCount= */ 1,
                LockPatternUtils.CREDENTIAL_TYPE_PATTERN,
                R.string.app_lock_edu_dialog_description_face_pattern
        ),
        FACE_PASSWORD(
                /* fingerprintCount= */ 0,
                /* faceCount= */ 1,
                LockPatternUtils.CREDENTIAL_TYPE_PASSWORD,
                R.string.app_lock_edu_dialog_description_face_password
        ),

        // Group 4: Biometrics Both (Combined)
        FP_FACE_PIN(
                /* fingerprintCount= */ 1,
                /* faceCount= */ 1,
                LockPatternUtils.CREDENTIAL_TYPE_PIN,
                R.string.app_lock_edu_dialog_description_fp_face_pin
        ),
        FP_FACE_PATTERN(
                /* fingerprintCount= */ 1,
                /* faceCount= */ 1,
                LockPatternUtils.CREDENTIAL_TYPE_PATTERN,
                R.string.app_lock_edu_dialog_description_fp_face_pattern
        ),
        FP_FACE_PASSWORD(
                /* fingerprintCount= */ 1,
                /* faceCount= */ 1,
                LockPatternUtils.CREDENTIAL_TYPE_PASSWORD,
                R.string.app_lock_edu_dialog_description_fp_face_password
        ),

        // Group 5: Biometrics Multiple
        FP_MULTIPLE_PIN(
                /* fingerprintCount= */ 2,
                /* faceCount= */ 0,
                LockPatternUtils.CREDENTIAL_TYPE_PIN,
                R.string.app_lock_edu_dialog_description_fp_pin
        ),
        FACE_MULTIPLE_PIN(
                /* fingerprintCount= */ 0,
                /* faceCount= */ 2,
                LockPatternUtils.CREDENTIAL_TYPE_PIN,
                R.string.app_lock_edu_dialog_description_face_pin
        ),
        FP_MULTIPLE_FACE_MULTIPLE_PIN(
                /* fingerprintCount= */ 2,
                /* faceCount= */ 2,
                LockPatternUtils.CREDENTIAL_TYPE_PIN,
                R.string.app_lock_edu_dialog_description_fp_face_pin
        ),

        // Group 6: Weak / Convenience Biometrics (Ignored)
        FP_WEAK_PIN(
                /* fingerprintCount= */ 1,
                /* faceCount= */ 0,
                LockPatternUtils.CREDENTIAL_TYPE_PIN,
                R.string.app_lock_edu_dialog_description_pin,
                /* fingerprintStrength= */ BiometricManager.Authenticators.BIOMETRIC_WEAK,
                /* faceStrength= */ BiometricManager.Authenticators.BIOMETRIC_STRONG
        ),
        FACE_CONVENIENCE_PIN(
                /* fingerprintCount= */ 0,
                /* faceCount= */ 1,
                LockPatternUtils.CREDENTIAL_TYPE_PIN,
                R.string.app_lock_edu_dialog_description_pin,
                /* fingerprintStrength= */ BiometricManager.Authenticators.BIOMETRIC_STRONG,
                /* faceStrength= */ BiometricManager.Authenticators.BIOMETRIC_CONVENIENCE
        ),
        FP_WEAK_FACE_STRONG_PIN(
                /* fingerprintCount= */ 1,
                /* faceCount= */ 1,
                LockPatternUtils.CREDENTIAL_TYPE_PIN,
                R.string.app_lock_edu_dialog_description_face_pin,
                /* fingerprintStrength= */ BiometricManager.Authenticators.BIOMETRIC_WEAK,
                /* faceStrength= */ BiometricManager.Authenticators.BIOMETRIC_STRONG
        );

        final int mFingerprintCount;
        final int mFaceCount;
        final int mCredentialType;
        final int mExpectedStringResId;
        final int mFingerprintStrength;
        final int mFaceStrength;

        EduDialogDescriptionTestCase(int fingerprintCount, int faceCount, int credentialType,
                int expectedStringResId) {
            this(fingerprintCount, faceCount, credentialType, expectedStringResId,
                    BiometricManager.Authenticators.BIOMETRIC_STRONG,
                    BiometricManager.Authenticators.BIOMETRIC_STRONG);
        }

        EduDialogDescriptionTestCase(int fingerprintCount, int faceCount, int credentialType,
                int expectedStringResId, int fingerprintStrength, int faceStrength) {
            mFingerprintCount = fingerprintCount;
            mFaceCount = faceCount;
            mCredentialType = credentialType;
            mExpectedStringResId = expectedStringResId;
            mFingerprintStrength = fingerprintStrength;
            mFaceStrength = faceStrength;
        }
    }

    /**
     * A test-specific subclass of {@link AppLockUserEducationActivity}.
     *
     * <p><b>Visibility:</b> This class must be declared {@code public} so that the Android testing
     * framework can instantiate it.
     */
    public static class TestAppLockUserEducationActivity extends AppLockUserEducationActivity {
    }
}
