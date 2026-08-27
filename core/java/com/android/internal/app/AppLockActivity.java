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

import static android.view.WindowManager.LayoutParams.SYSTEM_FLAG_HIDE_NON_SYSTEM_OVERLAY_WINDOWS;

import static com.android.internal.app.LockedAppActivity.convertDrawableToBitmap;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.app.KeyguardManager;
import android.app.admin.DevicePolicyManager;
import android.app.role.RoleManager;
import android.content.ActivityNotFoundException;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.PackageManager.ApplicationInfoFlags;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.hardware.biometrics.BiometricManager.Authenticators;
import android.hardware.biometrics.BiometricPrompt;
import android.os.Binder;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Process;
import android.os.UserHandle;
import android.provider.Settings;
import android.transition.Slide;
import android.transition.TransitionManager;
import android.util.Log;
import android.util.Slog;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.Button;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.android.internal.R;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.widget.ResolverDrawerLayout;

import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Activity that allows the user to enable or disable App Lock for a specific application.
 *
 * <p>This activity is launched by an {@link Intent} with action
 * {@link PackageManager#ACTION_SET_APP_LOCK}. The intent must include
 * {@link Intent#EXTRA_PACKAGE_NAME} and {@link PackageManager#EXTRA_APP_LOCK_NEW_STATE}.
 *
 * <h3>Enabling App Lock</h3>
 * When enabling App Lock ({@link PackageManager#EXTRA_APP_LOCK_NEW_STATE} is {@code true}):
 * <ol>
 *     <li>If a screen lock is not set, a dialog prompts the user to set one. This launches the
 *         system's screen lock setup activity with the
 *         {@link android.provider.Settings#ACTION_BIOMETRIC_ENROLL} action, setting the
 *         {@link android.provider.Settings#EXTRA_BIOMETRIC_AUTHENTICATORS_ALLOWED} extra to
 *         {@link android.hardware.biometrics.BiometricManager.Authenticators#DEVICE_CREDENTIAL},
 *         and the request code {@code REQUEST_CODE_SET_SCREEN_LOCK}.</li>
 *     <li>After a screen lock is set (or if one already exists), a user education dialog activity
 *         with the request code {@code REQUEST_CODE_USER_EDUCATION_DIALOG} is shown.</li>
 *     <li>If the target app is a Photos, Files, or Messages app, a permission review dialog
 *         activity with the request code {@code REQUEST_CODE_APP_PERMISSION_REVIEW_DIALOG} will be
 *         shown.
 *         <ul>
 *             <li><b>Photos App:</b> Identified by holding the
 *                 {@code android.app.role.SYSTEM_GALLERY} role, or being a pre-installed system
 *                 app that declares the {@link android.content.Intent#CATEGORY_APP_GALLERY}
 *                 category.</li>
 *             <li><b>Files App:</b> Identified by being a pre-installed system app that declares
 *                 the {@link android.content.Intent#CATEGORY_APP_FILES} category.</li>
 *             <li><b>Messages App:</b> Identified by holding the
 *                 {@link android.app.role.RoleManager#ROLE_SMS} role, or being a pre-installed
 *                 system app that declares the
 *                 {@link android.content.Intent#CATEGORY_APP_MESSAGING} category.</li>
 *         </ul>
 *     </li>
 *     <li>Finally, a biometric prompt is displayed to authenticate the user before enabling App
 *         Lock.</li>
 * </ol>
 *
 * <h3>Disabling App Lock</h3>
 * When disabling App Lock ({@link PackageManager#EXTRA_APP_LOCK_NEW_STATE} is {@code false}):
 * <ol>
 *     <li>A biometric prompt is displayed to authenticate the user before disabling App Lock.</li>
 * </ol>
 *
 * <p>Note: This activity runs in a separate process. To accommodate testing with
 * {@link androidx.test.core.app.ActivityScenario}, which does not support testing activities in a
 * separate process, this class is not declared {@code final}. This allows
 * {@link AppLockActivityTest} to use a test-specific subclass.
 *
 * <p>Note: Sub-activities launched from this activity should use
 * {@link android.app.Activity#finishAffinity()} when the user cancels or navigates back. This
 * ensures the entire task stack is dismissed simultaneously, preventing a visible UI flash that
 * occurs if the parent activity is briefly re-displayed before it can finish itself.
 */
// TODO(b/469727319): Revisit custom XML drawables, 'app_lock_btn_pill_backaground.xml' and
// 'app_lock_btn_pill_outline.xml'
@Hide
public class AppLockActivity extends Activity {

    private static final String TAG = "AppLockActivity";
    private static final boolean DEBUG = Build.IS_DEBUGGABLE && Log.isLoggable(TAG, Log.DEBUG);

    private static final String SYSTEM_PACKAGE_NAME = "android";
    private static final String ROLE_SYSTEM_GALLERY = "android.app.role.SYSTEM_GALLERY";
    private static final int APP_LOCK_STATE_CHANGE_RESULT_TOAST_DURATION = Toast.LENGTH_SHORT;

    // Request codes used to identify the originating request.
    private static final int REQUEST_CODE_SET_SCREEN_LOCK = 1;
    private static final int REQUEST_CODE_USER_EDUCATION_DIALOG = 2;
    private static final int REQUEST_CODE_APP_PERMISSION_REVIEW_DIALOG = 3;

    private static final Injector DEFAULT_INJECTOR = new Injector();
    @Nullable
    private static Injector sInjector;

    private static Injector getInjector() {
        return sInjector != null ? sInjector : DEFAULT_INJECTOR;
    }

    private final Injector mInjector = getInjector();

    private KeyguardManager mKeyguardManager;

    private AlertDialog mScreenLockDialog;

    private CharSequence mPackageLabel;
    private Drawable mPackageLogo;

    private ViewTreeObserver.OnGlobalLayoutListener mGlobalLayoutListener;
    private ScrollView mScrollView;

    /**
     * Creates an {@link Intent} to launch {@link AppLockActivity} to enable or disable App Lock on
     * the provided package.
     */
    public static Intent createAppLockActivityIntent(@NonNull String packageName,
            boolean newAppLockState) {
        Objects.requireNonNull(packageName);

        return new Intent(PackageManager.ACTION_SET_APP_LOCK)
                .setClassName(SYSTEM_PACKAGE_NAME, AppLockActivity.class.getName())
                .putExtra(Intent.EXTRA_PACKAGE_NAME, packageName)
                .putExtra(PackageManager.EXTRA_APP_LOCK_NEW_STATE, newAppLockState)
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
    }

    /**
     * Sets the {@link Injector} for testing purposes.
     *
     * <p>This method allows replacing the default injector with a mock implementation to facilitate
     * testing of this activity. This should only be used in debuggable builds.
     */
    @VisibleForTesting
    public static void setInjectorForTesting(@Nullable Injector injector) {
        if (!Build.IS_DEBUGGABLE) {
            throw new SecurityException("Injector should only be set in debuggable builds.");
        }
        sInjector = injector;
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addSystemFlags(SYSTEM_FLAG_HIDE_NON_SYSTEM_OVERLAY_WINDOWS);

        // Precondition: Check App Lock feature flags.
        if (!android.security.Flags.appLockApis() || !android.security.Flags.appLockCore()) {
            Slog.w(TAG, "App Lock implementation is not enabled, finishing");
            finish();
            return;
        }

        if (savedInstanceState != null) {
            return;
        }

        // Check for valid Intent.
        final Intent intent = getIntent();
        final String packageName = intent.getStringExtra(Intent.EXTRA_PACKAGE_NAME);
        if (packageName == null) {
            Slog.w(TAG, "Package name is null, finishing");
            finish();
            return;
        }
        if (!intent.hasExtra(PackageManager.EXTRA_APP_LOCK_NEW_STATE)) {
            Slog.w(TAG, "No new App Lock state, finishing");
            finish();
            return;
        }
        final boolean newAppLockEnabled = intent.getBooleanExtra(
                PackageManager.EXTRA_APP_LOCK_NEW_STATE, false);

        // Retrieve the provided package's ApplicationInfo with App Lock information.
        final PackageManager packageManager = getPackageManager();
        final ApplicationInfo applicationInfo;
        try {
            applicationInfo = packageManager.getApplicationInfo(packageName,
                    ApplicationInfoFlags.of(PackageManager.GET_APP_LOCK_INFO));
        } catch (PackageManager.NameNotFoundException e) {
            Slog.e(TAG, "Package " + packageName + " not found", e);
            finish();
            return;
        }

        // Check that the provided package supports App Lock.
        if (!applicationInfo.isAppLockSupported) {
            Slog.w(TAG, packageName + " does not support App Lock, finishing");
            finish();
            return;
        }

        // Check that the new App Lock state is different from the current state.
        if (applicationInfo.isAppLockEnabled == newAppLockEnabled) {
            Slog.w(TAG, "The App Lock state for " + packageName + " is already "
                    + newAppLockEnabled + ", finishing");
            finish();
            return;
        }

        // Retrieve the package label.
        final CharSequence packageLabel = applicationInfo.loadLabel(packageManager);

        mKeyguardManager = getSystemService(KeyguardManager.class);
        final boolean isDeviceSecure = mKeyguardManager != null && mKeyguardManager.isDeviceSecure(
                UserHandle.myUserId());
        if (applicationInfo.isAppLockEnabled) {
            // Disable App Lock.
            if (isDeviceSecure) {
                showBiometricPrompt(packageName, packageLabel, newAppLockEnabled);
            } else {
                // This is an unexpected state. When the device becomes insecure, App Lock's
                // implementation in the system is responsible for disabling App Lock for all apps.
                Slog.e(TAG, "Device is not secure, cannot disable App Lock for " + packageName);
                finish();
            }
        } else {
            // Enable App Lock.
            if (!isDeviceSecure) {
                showSetupScreenLockDialog(packageName);
            } else {
                showUserEducationDialog(packageName, packageLabel);
            }
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (mScreenLockDialog != null && mScreenLockDialog.isShowing()) {
            mScreenLockDialog.dismiss();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (mScreenLockDialog != null && mScreenLockDialog.isShowing()) {
            mScreenLockDialog.dismiss();
        }
        if (mScrollView != null && mGlobalLayoutListener != null) {
            final ViewTreeObserver observer = mScrollView.getViewTreeObserver();
            if (observer.isAlive()) {
                observer.removeOnGlobalLayoutListener(mGlobalLayoutListener);
            }
            mGlobalLayoutListener = null;
        }
    }

    /**
     * Enforces that the caller has either the system or root UID.
     *
     * @throws SecurityException If the caller does not have system or root UID.
     */
    static void enforceSystemOrRootUid() {
        final int callingUid = getCallingUid();
        if (!UserHandle.isSameApp(callingUid, Process.SYSTEM_UID)
                && !UserHandle.isSameApp(callingUid, Process.ROOT_UID)) {
            throw new SecurityException("AppLockActivity APIs can only be called by the system");
        }
    }

    static int getCallingUid() {
        return getInjector().getCallingUid();
    }

    /** Displays a dialog prompting the user to set up a secure screen lock. */
    private void showSetupScreenLockDialog(String packageName) {
        if (DEBUG) {
            Slog.d(TAG, "showSetupScreenLockDialog called for " + packageName);
        }
        final View dialogView = (View) LayoutInflater.from(this)
                .inflate(R.layout.app_lock_add_screen_lock_dialog, null);
        final AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setView(dialogView);
        mScreenLockDialog = builder.create();

        // Show the divider only when content is scrollable.
        mScrollView = dialogView.findViewById(R.id.app_lock_add_screen_lock_scroll_view);
        if (mScrollView != null) {
            mGlobalLayoutListener = () -> {
                final boolean canScroll = mScrollView.canScrollVertically(/* direction= */ 1);
                dialogView.findViewById(R.id.app_lock_add_screen_lock_bottom_sheet_divider)
                        .setVisibility(canScroll ? View.VISIBLE : View.GONE);
            };
            mScrollView.getViewTreeObserver().addOnGlobalLayoutListener(mGlobalLayoutListener);
        } else {
            Slog.w(TAG, "mScrollView for add screen lock dialog is null, cannot toggle"
                    + " divider visibility.");
        }

        final View.OnClickListener addScreenLockClickListener = v -> {
            final Intent setLockIntent = new Intent(Settings.ACTION_BIOMETRIC_ENROLL);
            setLockIntent.putExtra(
                    Settings.EXTRA_BIOMETRIC_AUTHENTICATORS_ALLOWED,
                    Authenticators.DEVICE_CREDENTIAL);
            try {
                startActivityForResult(setLockIntent, REQUEST_CODE_SET_SCREEN_LOCK);
            } catch (ActivityNotFoundException e) {
                Slog.w(TAG, "ACTION_BIOMETRIC_ENROLL not found, falling back to"
                        + " ACTION_SET_NEW_PASSWORD", e);
                final Intent fallbackIntent = new Intent(
                        DevicePolicyManager.ACTION_SET_NEW_PASSWORD);
                startActivityForResult(fallbackIntent, REQUEST_CODE_SET_SCREEN_LOCK);
            }
        };
        final Button addScreenLockButton = dialogView.findViewById(
                R.id.app_lock_dialog_add_screen_lock_button);
        addScreenLockButton.setOnClickListener(addScreenLockClickListener);

        final View.OnClickListener cancelButtonClickListener = v -> {
            if (mScreenLockDialog != null) {
                mScreenLockDialog.dismiss();
            }
            finish();
        };
        final Button cancelButton = dialogView.findViewById(R.id.app_lock_dialog_cancel_button);
        cancelButton.setOnClickListener(cancelButtonClickListener);

        mScreenLockDialog.setOnCancelListener(dialog -> {
            finish();
        });
        mScreenLockDialog.show();
    }

    /** Displays the biometric authentication prompt to the user to confirm App Lock state change.*/
    @SuppressLint("AndroidFrameworkRequiresPermission")
    protected void showBiometricPrompt(String packageName, CharSequence packageLabel,
            boolean newAppLockEnabled) {
        if (DEBUG) {
            Slog.d(TAG, "showBiometricPrompt called for " + packageName);
        }
        final BiometricPrompt.AuthenticationCallback authenticationCallback =
                new BiometricPrompt.AuthenticationCallback() {
                    @Override
                    public void onAuthenticationSucceeded(
                            BiometricPrompt.AuthenticationResult result) {
                        super.onAuthenticationSucceeded(result);
                        if (DEBUG) {
                            Slog.d(TAG, "Authentication succeeded");
                        }
                        final boolean success = getPackageManager()
                                .setPackageAppLockEnabled(packageName, newAppLockEnabled);
                        if (!showSettingsPromoIfNeeded(success, newAppLockEnabled, packageLabel)) {
                            showResultToast(success, packageName, packageLabel, newAppLockEnabled);
                            if (DEBUG) {
                                Slog.d(TAG, "Finishing, promo was not shown");
                            }
                            finish();
                        }
                    }

                    @Override
                    public void onAuthenticationError(int errorCode, CharSequence errString) {
                        super.onAuthenticationError(errorCode, errString);
                        Slog.w(TAG, "Authentication error: " + errorCode + " " + errString);
                        showResultToast(/* success= */ false, packageName, packageLabel,
                                newAppLockEnabled);
                        finish();
                    }
                };

        final String biometricPromptDescription = newAppLockEnabled
                ? getString(R.string.enable_app_lock_biometric_prompt_subtitle, packageLabel)
                : getString(R.string.disable_app_lock_biometric_prompt_subtitle, packageLabel);
        final BiometricPrompt.Builder biometricPromptBuilder =
                mInjector.getBiometricPromptBuilder(this)
                .setTitle(getString(R.string.biometric_dialog_default_title))
                .setDescription(biometricPromptDescription)
                .setLogoDescription(packageLabel.toString())
                .setAllowedAuthenticators(Authenticators.BIOMETRIC_STRONG
                       | Authenticators.DEVICE_CREDENTIAL);

        // Retrieve package logo and set it as biometric prompt's logo.
        final Bitmap packageLogo = convertDrawableToBitmap(getPackageLogoAsDrawable(packageName));
        if (packageLogo != null) {
            biometricPromptBuilder.setLogoBitmap(packageLogo);
        }

        final BiometricPrompt biometricPrompt = biometricPromptBuilder.build();
        biometricPrompt.authenticate(new CancellationSignal(), getMainExecutor(),
                authenticationCallback);
    }

    /** Displays a user education dialog to the user which informs about the App Lock feature. */
    private void showUserEducationDialog(String packageName, CharSequence packageLabel) {
        if (DEBUG) {
            Slog.d(TAG, "showUserEducationDialog called for " + packageName);
        }
        final Intent userEducationIntent = AppLockUserEducationActivity.createIntent(this,
                packageName, packageLabel);
        startActivityForResult(userEducationIntent, REQUEST_CODE_USER_EDUCATION_DIALOG);
    }

    /** Displays a permission review dialog while adding App Lock. */
    private void showPermissionReviewDialog(String packageName,
            @AppLockPermissionReviewActivity.ReviewType int reviewType) {
        if (DEBUG) {
            Slog.d(TAG, "showPermissionReviewDialog called for " + packageName);
        }

        final Intent appLockPermissionReviewActivityIntent =
                AppLockPermissionReviewActivity.createIntent(packageName, reviewType);

        startActivityForResult(appLockPermissionReviewActivityIntent,
                REQUEST_CODE_APP_PERMISSION_REVIEW_DIALOG);
    }

    /**
     * Verifies that {@link Settings#ACTION_APP_LOCK_SETTINGS} resolves to a system activity,
     * checks the current discovery state, and displays the promotion dialog if the App Lock
     * settings activity is available on the device and the user has enabled App Lock for enough
     * apps to meet the {@link Settings.Secure#APP_LOCK_SETTINGS_DISCOVERED_STATE_THRESHOLD}.
     *
     * @return {@code true} if the settings promotion dialog was shown, {@code false} otherwise. If
     *         {@code true}, the caller must not finish the activity to allow user interaction with
     *         the dialog.
     */
    private boolean showSettingsPromoIfNeeded(boolean success, boolean newAppLockEnabled,
            CharSequence packageLabel) {
        if (DEBUG) {
            Slog.d(TAG, "showSettingsPromoIfNeeded() called with success=" + success
                    + ", newAppLockEnabled=" + newAppLockEnabled);
        }
        // Only proceed if the App Lock enablement was successful
        if (!newAppLockEnabled || !success) {
            return false;
        }

        // Verify that Settings.ACTION_APP_LOCK_SETTINGS intent resolves to a system activity
        // before proceeding
        final Intent appLockSettingsIntent = new Intent(Settings.ACTION_APP_LOCK_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        final ResolveInfo resolveInfo = getPackageManager().resolveActivity(appLockSettingsIntent,
                PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY
                        | PackageManager.MATCH_SYSTEM_ONLY));
        if (resolveInfo == null || resolveInfo.activityInfo == null) {
            if (DEBUG) {
                Slog.d(TAG, "App Lock settings activity not found or is not a system activity. Not"
                        + " showing promo dialog.");
            }
            return false;
        }
        appLockSettingsIntent.setPackage(resolveInfo.activityInfo.packageName);

        final int userId = UserHandle.myUserId();
        final ContentResolver contentResolver = getContentResolver();
        final int discoveredState = Settings.Secure.getIntForUser(contentResolver,
                Settings.Secure.APP_LOCK_SETTINGS_DISCOVERED,
                Settings.Secure.APP_LOCK_SETTINGS_DISCOVERED_STATE_INITIAL, userId);

        // Stop if the user is already aware of the Settings page
        if (discoveredState == Settings.Secure.APP_LOCK_SETTINGS_DISCOVERED_STATE_DISCOVERED) {
            if (DEBUG) {
                Slog.d(TAG, "App Lock settings already discovered. Not showing promo dialog.");
            }
            return false;
        }

        final int nextState = discoveredState + 1;
        if (nextState >= Settings.Secure.APP_LOCK_SETTINGS_DISCOVERED_STATE_THRESHOLD) {
            if (DEBUG) {
                Slog.d(TAG, "Enablement count threshold reached, showing settings promo dialog.");
            }
            Settings.Secure.putIntForUser(contentResolver,
                    Settings.Secure.APP_LOCK_SETTINGS_DISCOVERED,
                    Settings.Secure.APP_LOCK_SETTINGS_DISCOVERED_STATE_DISCOVERED, userId);
            showSettingsPromoDialog(appLockSettingsIntent, packageLabel);
            return true;
        } else {
            // Increment enablement count
            if (DEBUG) {
                Slog.d(TAG, "Incrementing APP_LOCK_SETTINGS_DISCOVERED state to "
                        + (nextState));
            }
            Settings.Secure.putIntForUser(contentResolver,
                    Settings.Secure.APP_LOCK_SETTINGS_DISCOVERED, nextState, userId);
            return false;
        }
    }

    /**
     * Inflates the bottom-sheet promotion dialog UI into the current activity.
     */
    private void showSettingsPromoDialog(Intent appLockSettingsIntent, CharSequence packageLabel) {
        // Apply a slide-up transition for the promotion dialog to ensure a smooth visual transition
        // after the biometric authentication prompt is dismissed.
        // Disable the transition in test environment.
        if (!ActivityManager.isRunningInTestHarness()) {
            final ViewGroup root = (ViewGroup) getWindow().getDecorView();
            TransitionManager.beginDelayedTransition(root, new Slide(Gravity.BOTTOM));
        }

        setContentView(R.layout.app_lock_settings_promo_dialog);
        final TextView descriptionView = findViewById(R.id.app_lock_promo_description);
        descriptionView.setText(getString(
                R.string.app_lock_settings_promo_dialog_description, packageLabel));

        // Dismiss App Lock settings promotion dialog when the transparent background is tapped.
        final View rootLayout = findViewById(R.id.app_lock_promo_activity_layout);
        if (rootLayout instanceof ResolverDrawerLayout) {
            ((ResolverDrawerLayout) rootLayout).setOnDismissListener(this::onBackPressed);
        } else {
            rootLayout.setOnClickListener(view -> onBackPressed());
        }

        // Show the divider only when content is scrollable.
        mScrollView = findViewById(R.id.app_lock_promo_dialog_scroll_view);
        if (mScrollView != null) {
            mGlobalLayoutListener = () -> {
                final boolean canScroll = mScrollView.canScrollVertically(/* direction= */ 1);
                findViewById(R.id.app_lock_promo_dialog_bottom_sheet_divider)
                        .setVisibility(canScroll ? View.VISIBLE : View.GONE);
            };
            mScrollView.getViewTreeObserver().addOnGlobalLayoutListener(mGlobalLayoutListener);
        } else {
            Slog.w(TAG, "mScrollView for promo dialog is null, cannot toggle divider visibility.");
        }

        findViewById(R.id.app_lock_settings_promo_dialog_negative_button)
                .setOnClickListener(view -> {
                    finish();
                });
        findViewById(R.id.app_lock_settings_promo_dialog_positive_button)
                .setOnClickListener(view -> {
                    if (DEBUG) {
                        Slog.d(TAG, "Launching App Lock settings page.");
                    }
                    startActivity(appLockSettingsIntent);
                    finish();
                });
    }

    @SuppressLint("AndroidFrameworkRequiresPermission")
    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);

        // The following fails fast on non-OK results, except for REQUEST_CODE_SET_SCREEN_LOCK,
        // because the biometric enroll activity (launched via ACTION_BIOMETRIC_ENROLL) doesn't
        // reliably return a result code. REQUEST_CODE_SET_SCREEN_LOCK is handled in the switch
        // statement.
        if (requestCode != REQUEST_CODE_SET_SCREEN_LOCK && resultCode != Activity.RESULT_OK) {
            Slog.e(TAG, "onActivityResult failed for request code: " + requestCode
                    + ", result code: " + resultCode);
            finish();
            return;
        }

        // The original validation of the intent and its extras happened in onCreate().
        final Intent originalIntent = getIntent();
        final String packageName = originalIntent.getStringExtra(Intent.EXTRA_PACKAGE_NAME);
        final boolean newAppLockEnabled = originalIntent.getBooleanExtra(
                PackageManager.EXTRA_APP_LOCK_NEW_STATE, false);
        if (packageName == null) {
            finish();
            return;
        }
        final CharSequence packageLabel = getPackageLabel(packageName);
        switch (requestCode) {
            case REQUEST_CODE_SET_SCREEN_LOCK -> {
                if (mScreenLockDialog != null && mScreenLockDialog.isShowing()) {
                    mScreenLockDialog.dismiss();
                }
                if (mKeyguardManager != null
                        && mKeyguardManager.isDeviceSecure(UserHandle.myUserId())) {
                    showUserEducationDialog(packageName, packageLabel);
                } else {
                    if (DEBUG) {
                        Slog.d(TAG, "Screen lock not set after setup attempt, finishing.");
                    }
                    finish();
                }
            }
            case REQUEST_CODE_USER_EDUCATION_DIALOG -> {
                final int reviewType = getPermissionReviewType(this, packageName);
                if (reviewType != AppLockPermissionReviewActivity.REVIEW_TYPE_INVALID) {
                    showPermissionReviewDialog(packageName, reviewType);
                } else {
                    showBiometricPrompt(packageName, packageLabel, newAppLockEnabled);
                }
            }
            case REQUEST_CODE_APP_PERMISSION_REVIEW_DIALOG -> {
                showBiometricPrompt(packageName, packageLabel, newAppLockEnabled);
            }
            default -> {
                Slog.w(TAG, "Received unknown request code: " + requestCode);
            }
        }
    }

    /** Returns the package label for the provided application. */
    private CharSequence getPackageLabel(String packageName) {
        try {
            if (mPackageLabel == null) {
                mPackageLabel = getPackageManager().getApplicationInfo(packageName,
                        ApplicationInfoFlags.of(0)).loadLabel(getPackageManager());
            }
            return mPackageLabel;
        } catch (PackageManager.NameNotFoundException e) {
            Slog.e(TAG, "Package " + packageName + " not found", e);
            return null;
        }
    }

    /** Returns the application icon for the provided application. */
    private Drawable getPackageLogoAsDrawable(String packageName) {
        try {
            if (mPackageLogo == null) {
                mPackageLogo = getPackageManager().getApplicationIcon(packageName);
            }
            return mPackageLogo;
        } catch (PackageManager.NameNotFoundException e) {
            Slog.e(TAG, "Package " + packageName + " not found", e);
            return null;
        }
    }

    /**
     * Determines the permission review type required for App Lock on the provided package.
     */
    public static int getPermissionReviewType(Context context, @NonNull String packageName) {
        enforceSystemOrRootUid();
        Objects.requireNonNull(packageName, "packageName cannot be null");

        final boolean isSystemApp = isSystemApp(context, packageName);
        if (isPhotoApp(context, packageName, isSystemApp)) {
            return AppLockPermissionReviewActivity.REVIEW_TYPE_PHOTOS;
        } else if (isFilesApp(context, packageName, isSystemApp)) {
            return AppLockPermissionReviewActivity.REVIEW_TYPE_FILES;
        } else if (isMessagesApp(context, packageName, isSystemApp)) {
            return AppLockPermissionReviewActivity.REVIEW_TYPE_MESSAGES;
        }

        return AppLockPermissionReviewActivity.REVIEW_TYPE_INVALID;
    }

    /**
     * Determines if an app is a "Files app" by checking if it is a pre-installed system app
     * declaring the {@link Intent#CATEGORY_APP_FILES} category.
     *
     * <p>Note: Using canonical explicit intent categories with {@link Intent#ACTION_MAIN} is
     * preferred over implicit intent sniffing (e.g., checking for download viewing intents).
     * This prevents third-party apps from hijacking generic broad broadcast/receiver intents
     * and triggering false classifications.
     */
    private static boolean isFilesApp(Context context, String packageName, boolean isSystemApp) {
        return isSystemApp && declaresCategory(context, packageName, Intent.CATEGORY_APP_FILES);
    }

    /**
     * Determines if an app is a "Messages app" by checking if it holds the
     * {@link RoleManager#ROLE_SMS} role, or is a pre-installed system app declaring the
     * {@link Intent#CATEGORY_APP_MESSAGING} category.
     *
     * <p>Note: Using canonical system roles and explicit intent categories with
     * {@link Intent#ACTION_MAIN} is preferred over implicit intent sniffing (e.g., checking for
     * {@link Intent#ACTION_SENDTO} with {@code smsto:}). This prevents third-party apps from
     * hijacking generic broad broadcast/receiver intents and triggering false classifications.
     */
    private static boolean isMessagesApp(Context context, String packageName, boolean isSystemApp) {
        if (isRoleHolder(context, RoleManager.ROLE_SMS, packageName)) {
            return true;
        }
        return isSystemApp && declaresCategory(context, packageName, Intent.CATEGORY_APP_MESSAGING);
    }

    /**
     * Determines if an app is a "Photos app" by checking if it holds the
     * {@code android.app.role.SYSTEM_GALLERY} role, or is a pre-installed system app declaring the
     * {@link Intent#CATEGORY_APP_GALLERY} category.
     *
     * <p>Note: Using canonical system roles and explicit intent categories with
     * {@link Intent#ACTION_MAIN} is preferred over implicit intent sniffing (e.g., checking for
     * {@link Intent#ACTION_VIEW} with {@code image/*} or {@code video/*}). This prevents
     * third-party apps from hijacking generic broad broadcast/receiver intents and triggering false
     * classifications.
     */
    private static boolean isPhotoApp(Context context, String packageName, boolean isSystemApp) {
        if (isRoleHolder(context, ROLE_SYSTEM_GALLERY, packageName)) {
            return true;
        }
        return isSystemApp && declaresCategory(context, packageName, Intent.CATEGORY_APP_GALLERY);
    }

    private static boolean isRoleHolder(Context context, String roleName, String packageName) {
        return getInjector().getRoleHolders(context, roleName).contains(packageName);
    }

    private static boolean isSystemApp(Context context, String packageName) {
        try {
            final ApplicationInfo info = context.getPackageManager().getApplicationInfo(packageName,
                    ApplicationInfoFlags.of(/* flags= */ 0));
            final int systemFlags =
                    ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP;
            return info != null && (info.flags & systemFlags) != 0;
        } catch (PackageManager.NameNotFoundException e) {
            Slog.w(TAG, "Package " + packageName + " not found when checking system app", e);
        }
        return false;
    }

    private static boolean declaresCategory(Context context, String packageName, String category) {
        final Intent intent = new Intent(Intent.ACTION_MAIN);
        intent.addCategory(category);
        intent.setPackage(packageName);

        return context.getPackageManager().resolveActivity(intent,
                PackageManager.ResolveInfoFlags.of(/* flags= */ 0)) != null;
    }

    /* Informs the user via a toast whether the App Lock state was changed successfully. */
    private void showResultToast(boolean success, String packageName, CharSequence packageLabel,
            boolean newAppLockEnabled) {
        if (DEBUG) {
            Slog.d(TAG, "showResultToast called for " + packageName + ", success: " + success);
        }

        // A failed disablement of App Lock is not reported, as this state is considered
        // impossible and indicates an implementation error.
        if (!newAppLockEnabled && !success) {
            Slog.w(TAG, "Failed to disable App Lock for " + packageName
                    + ", which should not be possible.");
            return;
        }
        final int toastTextResId;
        if (newAppLockEnabled) {
            toastTextResId = success ? R.string.enable_app_lock_success_toast_message
                    : R.string.enable_app_lock_failure_toast_message;
        } else {
            toastTextResId = R.string.disable_app_lock_success_toast_message;
        }
        final CharSequence toastText = getString(toastTextResId, packageLabel);
        showToast(toastText, APP_LOCK_STATE_CHANGE_RESULT_TOAST_DURATION);
    }

    @VisibleForTesting
    protected void showToast(CharSequence toastText, int duration) {
        if (DEBUG) {
            Slog.d(TAG, "showToast called with text: " + toastText);
        }
        Toast.makeText(this, toastText, duration).show();
    }

    /**
     * An injector class for dependency injection, allowing for easier testing of AppLockActivity.
     */
    @VisibleForTesting
    public static class Injector {
        /** Returns a new {@link BiometricPrompt.Builder} for the given activity. */
        public BiometricPrompt.Builder getBiometricPromptBuilder(Activity activity) {
            return new BiometricPrompt.Builder(activity);
        }

        /** Returns the calling UID. */
        public int getCallingUid() {
            return Binder.getCallingUid();
        }

        /** Returns the list of role holders for the given role. */
        public List<String> getRoleHolders(Context context, String roleName) {
            final RoleManager roleManager = context.getSystemService(RoleManager.class);
            return roleManager != null ? roleManager.getRoleHolders(roleName)
                    : Collections.emptyList();
        }
    }
}
