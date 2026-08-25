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

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.Activity;
import android.app.ActivityOptions;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentSender;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.VersionedPackage;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.hardware.biometrics.BiometricManager.Authenticators;
import android.hardware.biometrics.BiometricPrompt;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.UserHandle;
import android.provider.Settings;
import android.security.applock.AppLockManager;
import android.security.applock.AppLockManager.PackageLockedStateListener;
import android.util.Log;
import android.util.PluralsMessageFormatter;
import android.util.Slog;
import android.view.ContextThemeWrapper;
import android.view.Display;
import android.view.View;
import android.view.WindowInsetsController;
import android.view.WindowInsetsController.Appearance;
import android.widget.ImageView;
import android.widget.TextView;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import com.android.internal.R;
import com.android.internal.annotations.VisibleForTesting;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * An activity that presents a {@link BiometricPrompt} to the user for authenticating actions
 * related to a package locked by App Lock.
 *
 * <p>This activity is launched when the user attempts to interact with a package locked by App Lock
 * , such as launching a locked app or attempting to uninstall it. It handles the full
 * authentication lifecycle, including requiring the Keyguard to be dismissed if active, showing the
 * {@link BiometricPrompt}, processing the result, and performing the requested action upon success.
 *
 * <p>The activity operates in three primary modes, determined by the launching intent:
 * <ul>
 *     <li><b>Intercept Mode (target exists):</b> The activity acts as a transparent overlay that
 *         intercepts the launch of a locked app. It immediately shows a {@link BiometricPrompt},
 *         and upon successful authentication, it launches the original target intent. This mode is
 *         identified by {@link Intent#EXTRA_INTENT} being non {@code null} and
 *         {@link #EXTRA_ACTIVITY_MODE} being set to {@code null}.
 *     <li><b>Locked Task Mode (target is {@code null}):</b> The activity provides a default UI that
 *         acts as a locked task overlay. It automatically shows a {@link BiometricPrompt} on
 *         creation and when resumed, and allows the user to re-trigger the prompt by tapping the
 *         background. The back button is disabled in this mode. This mode is identified by
 *         {@link Intent#EXTRA_INTENT} and {@link #EXTRA_ACTIVITY_MODE} being set to {@code null}.
 *     <li><b>Uninstall Mode:</b> The activity acts as a transparent overlay that intercepts the
 *         uninstallation of an App Lock enabled app. It immediately shows a {@link BiometricPrompt}
 *         and upon successful authentication, it initiates the uninstallation. This mode is
 *         identified by {@link #EXTRA_ACTIVITY_MODE} being set to {@link ActivityMode#UNINSTALL}.
 *     <li><b>Clear Storage Mode:</b> The activity acts as a transparent overlay that intercepts the
 *         clear storage attempt of an App Lock enabled app. It immediately shows a
 *         {@link BiometricPrompt} and upon successful authentication, it sets the result to
 *         {@link android.app.Activity#RESULT_OK} and finishes, allowing the caller to proceed with
 *         clearing the app storage. This mode is identified by {@link #EXTRA_ACTIVITY_MODE}
 *         being set to {@link ActivityMode#CLEAR_STORAGE}.
 * </ul>
 *
 * <p>The activity is designed to be transient and will finish itself under several conditions:
 * <ul>
 *     <li>If the App Lock feature is disabled.</li>
 *     <li>If the initiating intent is missing required data (package name or user ID).</li>
 *     <li>If the target package is already unlocked when the activity starts or becomes unlocked
 *         while the activity is visible (this does not apply to uninstall and clear storage modes,
 *         which always requires user confirmation).</li>
 *     <li>If critical UI components cannot be initialized.</li>
 *     <li>After a successful authentication.</li>
 * </ul>
 *
 * <p>This activity should only be started by the system.
 *
 * @hide
 */
public final class LockedAppActivity extends Activity {

    private static final String TAG = "LockedAppActivity";
    private static final boolean DEBUG = Build.IS_DEBUGGABLE && Log.isLoggable(TAG, Log.DEBUG);
    private static final String SYSTEM_PACKAGE_NAME = "android";
    private static final String DEFAULT_SETTINGS_PACKAGE = "com.android.settings";
    private static final String PLURALS_COUNT = "count";
    private static final String PLURALS_APP_1 = "app1";
    private static final String PLURALS_APP_2 = "app2";
    private static final String PLURALS_APP_3 = "app3";
    /** W3C luminance threshold below which a background color is considered dark. */
    private static final float DARK_BACKGROUND_LUMINANCE_THRESHOLD = 0.5f;

    public static final int DEFAULT_TARGET_APP_BACKGROUND_COLOR = Color.TRANSPARENT;
    public static final int DEFAULT_TARGET_APP_APPEARANCE = 0;

    public static final String EXTRA_ACTIVITY_MODE = "com.android.internal.app.extra.ACTIVITY_MODE";
    public static final String EXTRA_TARGET_APP_BACKGROUND_COLOR =
            "com.android.internal.app.extra.TARGET_APP_BACKGROUND_COLOR";
    public static final String EXTRA_TARGET_APP_SYSTEM_BARS_APPEARANCE =
            "com.android.internal.app.extra.TARGET_APP_SYSTEM_BARS_APPEARANCE";
    public static final String EXTRA_VERSIONED_PACKAGE =
            "com.android.internal.app.extra.VERSIONED_PACKAGE";
    public static final String EXTRA_UNINSTALL_FLAGS =
            "com.android.internal.app.extra.UNINSTALL_FLAGS";
    public static final String EXTRA_STATUS_RECEIVER =
            "com.android.internal.app.extra.STATUS_RECEIVER";
    public static final String EXTRA_IN_TARGET_TASK =
            "com.android.internal.app.extra.IN_TARGET_TASK";
    public static final String EXTRA_EXPECTS_RESULT =
            "com.android.internal.app.extra.EXPECTS_RESULT";

    protected enum ActivityMode {
        INTERCEPT,
        LOCKED_TASK,
        UNINSTALL,
        CLEAR_STORAGE;

        private static final ActivityMode[] VALUES = values();

        @Nullable
        static ActivityMode fromInt(int value) {
            if (value >= 0 && value < VALUES.length) {
                return VALUES[value];
            }
            return null;
        }
    }
    private ActivityMode mActivityMode;

    @Nullable
    private static Injector sInjector;

    private final Injector mInjector = sInjector == null ? new Injector() : sInjector;

    private AppLockManager mAppLockManager;
    private final OnBackInvokedCallback mOnBackInvokedCallback = () -> {
        if (DEBUG) {
            Slog.d(TAG, "Back invoked in locked task mode, requesting to show biometric prompt if"
                    + " needed");
        }
        requestShowBiometricPromptForLockedTask();
    };
    private final BiometricPrompt.AuthenticationCallback mAuthenticationCallback =
            new BiometricPrompt.AuthenticationCallback() {
                @Override
                public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                    super.onAuthenticationSucceeded(result);
                    if (DEBUG) {
                        Slog.d(TAG, "Authentication succeeded");
                    }
                    mIsAuthFlowActive = false;
                    if (isClearStorageMode()) {
                        setResult(RESULT_OK);
                        finish();
                        return;
                    }
                    if (isUninstallMode()) {
                        mInjector.getPackageManager(LockedAppActivity.this).getPackageInstaller()
                                .uninstall(mUninstallVersionedPackage, mUninstallFlags,
                                mUninstallStatusReceiver);
                        finish();
                        return;
                    }
                    mAppLockManager.setAppLockEnabledPackageSuccessfullyAuthenticated(
                            mPackageName, mUserId);
                    completeUnlockAndFinish();
                }

                @Override
                public void onAuthenticationError(int errorCode, CharSequence errString) {
                    super.onAuthenticationError(errorCode, errString);
                    Slog.w(TAG, "Authentication error: " + errorCode + " " + errString);
                    mIsAuthFlowActive = false;
                    // In uninstall mode, send uninstall aborted status and finish.
                    if (isUninstallMode()) {
                        sendUninstallFailure(PackageInstaller.STATUS_FAILURE_ABORTED,
                                "App lock user authentication failed");
                        finish();
                        return;
                    }

                    // In intercept and clear storage mode, finish the activity to unblock the UI.
                    if (isInterceptMode()) {
                        // Note: ActivityStartInterceptor configures interception with
                        // setTaskOverlay, which means LockedAppActivity runs as a task overlay.
                        // The caveat here is that this mode is controlled in two places. If
                        // injected into the target locked task (such as an empty task restored
                        // from Recents or a task with existing activities), we must push the
                        // entire task to the background to ensure any underlying activities are
                        // not revealed when the overlay finishes. If we are in the caller's task
                        // (e.g. Launcher), we just finish to return.
                        if (getIntent().getBooleanExtra(EXTRA_IN_TARGET_TASK, false)) {
                            mInjector.moveTaskToBack(LockedAppActivity.this, /* nonRoot= */ true);
                        }
                        finish();
                    } else if (isOneShotAuthMode()) {
                        // In clear storage mode, simply finish the activity to unblock the UI.
                        finish();
                    }
                }
            };

    private CancellationSignal mCancellationSignal;
    private AppLockLockedStateListener mPackageLockedStateListener;

    private boolean mIsPackageUnlocked;
    /**
     * Tracks whether an authentication flow is currently active. This covers the entire
     * authentication sequence, including the Keyguard dismissal bouncer (if active) and the
     * {@link BiometricPrompt}.
     */
    private boolean mIsAuthFlowActive;
    /**
     * Tracks whether a request to show the biometric prompt is waiting for window focus. This flag
     * is set by lifecycle events (e.g., onResume) or user interaction (e.g., clicking the
     * background) and is cleared once the window gains focus and the prompt is shown.
     */
    private boolean mIsPromptPending;
    private int mTargetAppBackgroundColor;
    @Appearance
    private int mTargetAppAppearance;
    /**
     * Tracks whether the target intent has already been sent in intercept mode to avoid duplicate
     * launches.
     */
    private final AtomicBoolean mTargetIntentSent = new AtomicBoolean(false);

    // Member variables initialized in onCreate for performance.
    private String mPackageName;
    private int mUserId;
    private CharSequence mPackageLabel;
    private String mSettingsPackageName;
    @Nullable
    private IntentSender mTarget;
    @Nullable
    private Bitmap mPackageLogo;
    private VersionedPackage mUninstallVersionedPackage;
    private int mUninstallFlags;
    private IntentSender mUninstallStatusReceiver;

    /**
     * Creates an {@link Intent} to launch {@link LockedAppActivity}.
     *
     * <p>This activity operates in two modes, determined by the {@code target} parameter:
     * <ul>
     *     <li><b>Intercept Mode:</b> If a non-null {@code target} is provided, the activity acts as
     *         a transparent overlay to intercept the launch of a locked app. Upon successful
     *         authentication, it sends the {@code target} intent.
     *     <li><b>Locked Task Mode:</b> If {@code target} is {@code null}, the activity provides a
     *         default UI and is intended for use as a locked task overlay.
     * </ul>
     *
     * @param packageName the name of the package to unlock.
     * @param userId      the user ID for which the package is locked.
     * @param target      the {@link IntentSender} to be triggered after successful authentication.
     *                    If non-null, the activity runs in intercept mode. If null, it runs in
     *                    locked task mode.
     * @return a configured {@link Intent} to start {@link LockedAppActivity}.
     */
    public static Intent createLockedAppActivityIntent(@NonNull String packageName,
            int userId, @Nullable IntentSender target) {
        Objects.requireNonNull(packageName);

        return new Intent()
                .setClassName(SYSTEM_PACKAGE_NAME, LockedAppActivity.class.getName())
                .putExtra(Intent.EXTRA_PACKAGE_NAME, packageName)
                .putExtra(Intent.EXTRA_USER_ID, userId)
                .putExtra(Intent.EXTRA_INTENT, target)
                .setFlags(Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
    }

    /**
     * Creates an {@link Intent} to launch {@link LockedAppActivity} in locked task mode with target
     * app background color and system bar appearance configuration parameters.
     */
    public static Intent createLockedAppActivityIntent(@NonNull String packageName,
            int userId, int targetAppBackgroundColor, int targetAppAppearance,
            @Nullable IntentSender target) {
        return createLockedAppActivityIntent(packageName, userId, target)
                .putExtra(EXTRA_TARGET_APP_BACKGROUND_COLOR, targetAppBackgroundColor)
                .putExtra(EXTRA_TARGET_APP_SYSTEM_BARS_APPEARANCE, targetAppAppearance);
    }

    /**
     * Creates an {@link Intent} to launch {@link LockedAppActivity} for the purpose of
     * authenticating an uninstall request.
     *
     * Upon successful authentication, the activity will trigger the uninstallation using the
     * provided flags and status receiver.
     *
     * @param versionedPackage The package to be uninstalled.
     * @param userId           The user ID for which the package is installed.
     * @param uninstallFlags   The flags to be used for the uninstallation.
     * @param statusReceiver   The {@link IntentSender} to receive the uninstallation status.
     * @return a configured {@link Intent} to start {@link LockedAppActivity}.
     */
    public static Intent createLockedAppActivityUninstallIntent(
            @NonNull VersionedPackage versionedPackage, int userId, int uninstallFlags,
            @NonNull IntentSender statusReceiver) {
        Objects.requireNonNull(versionedPackage);
        Objects.requireNonNull(statusReceiver);

        return createLockedAppActivityIntent(
                versionedPackage.getPackageName(), userId, /* target= */ null)
                .putExtra(EXTRA_ACTIVITY_MODE, ActivityMode.UNINSTALL.ordinal())
                .putExtra(EXTRA_VERSIONED_PACKAGE, versionedPackage)
                .putExtra(EXTRA_UNINSTALL_FLAGS, uninstallFlags)
                .putExtra(EXTRA_STATUS_RECEIVER, statusReceiver);
    }

    /**
     * Creates an {@link Intent} to launch {@link LockedAppActivity} for the purpose of
     * authenticating a clear app storage request.
     *
     * <p>Upon successful authentication, the activity will set the result to
     * {@link android.app.Activity#RESULT_OK} and finish, allowing the caller to proceed with
     * clearing the app storage.
     *
     * @param packageName the name of the package to unlock.
     * @param userId      the user ID for which the package is locked.
     * @return a configured {@link Intent} to start {@link LockedAppActivity}.
     */
    public static Intent createClearStorageAuthIntent(String packageName, int userId) {
        return createLockedAppActivityIntent(packageName, userId, /* target= */ null)
                .putExtra(EXTRA_ACTIVITY_MODE, ActivityMode.CLEAR_STORAGE.ordinal());
    }

    /**
     * Sets the {@link Injector} for testing purposes.
     *
     * <p>This method allows replacing the default injector with a mock implementation to facilitate
     * testing of this activity. This should only be used in debuggable builds.
     *
     * @param injector the {@link Injector} to use for testing, or {@code null} to reset to the
     *                 default.
     * @throws SecurityException if called in a non-debuggable build.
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
        // Initialize member variables from the intent first.
        initStateFromIntent();

        // The theme must be applied before super.onCreate() to ensure the window is created with
        // the correct style.
        applyTheme();

        super.onCreate(savedInstanceState);

        // Set up the UI based on the activity's mode.
        if (!setupUi()) {
            return;
        }

        // Precondition: Check App Lock feature flags.
        if (!android.security.Flags.appLockApis() || !android.security.Flags.appLockCore()) {
            Slog.w(TAG, "App Lock implementation is not enabled, finishing");
            finish();
            return;
        }

        mAppLockManager = mInjector.getAppLockManager(this);
        if (mAppLockManager == null) {
            Slog.wtf(TAG, "AppLockManager not available, finishing");
            finish();
            return;
        }

        // Check for valid Intent.
        if (mPackageName == null) {
            Slog.w(TAG, "Package name is null, finishing");
            finish();
            return;
        }
        if (mUserId == UserHandle.USER_NULL) {
            Slog.w(TAG, "No userId, finishing");
            finish();
            return;
        }

        // In uninstall and clear storage mode, we always want to confirm with the user.
        if (!isOneShotAuthMode() && finishIfUnlocked(mPackageName, mUserId)) {
            return;
        }

        mPackageLabel = getPackageLabel(mPackageName);
        if (mPackageLabel == null) {
            Slog.e(TAG, "Package label for " + mPackageName + " is null, finishing");
            finish();
            return;
        }
        mPackageLogo = convertDrawableToBitmap(getPackageLogo(mPackageName));
        mSettingsPackageName = resolveSettingsPackageName();

        if (!isOneShotAuthMode()) {
            // Register locked state listener. This is unnecessary for uninstall and clear storage
            // modes because we do not unlock the package upon successful authentication.
            mPackageLockedStateListener = new AppLockLockedStateListener(this, mPackageName,
                    mUserId, mTarget);
            mAppLockManager.registerPackageLockedStateListener(
                    getMainExecutor(), mPackageLockedStateListener);
        }

        if (isInterceptMode() || isOneShotAuthMode()) {
            // In intercept, uninstall, and clear storage mode, show the BiometricPrompt
            // immediately.
            showBiometricPrompt();
        } else {
            // In locked task mode, handle the back button to re-trigger the BiometricPrompt
            // instead of finishing the activity. The BiometricPrompt will also appear when the
            // activity resumes in onResume().
            mInjector.getOnBackInvokedDispatcher(this).registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, mOnBackInvokedCallback);
        }
    }

    /**
     * Initializes member variables by parsing the launching intent. This method must be called at
     * the beginning of {@link #onCreate(Bundle)} before {@code super.onCreate(Bundle)} and resource
     * initialization.
     */
    private void initStateFromIntent() {
        final Intent intent = getIntent();
        mPackageName = intent.getStringExtra(Intent.EXTRA_PACKAGE_NAME);
        mUserId = intent.getIntExtra(Intent.EXTRA_USER_ID, UserHandle.USER_NULL);
        mTarget = mInjector.getIntentSender(intent);
        mTargetAppBackgroundColor = intent.getIntExtra(EXTRA_TARGET_APP_BACKGROUND_COLOR,
                DEFAULT_TARGET_APP_BACKGROUND_COLOR);
        mTargetAppAppearance = intent.getIntExtra(EXTRA_TARGET_APP_SYSTEM_BARS_APPEARANCE,
                DEFAULT_TARGET_APP_APPEARANCE);

        final ActivityMode implicitMode = mTarget != null ? ActivityMode.INTERCEPT
                : ActivityMode.LOCKED_TASK;
        // TODO(b/535612551): Avoid calling Enum.ordinal() here.
        final int modeInt = intent.getIntExtra(EXTRA_ACTIVITY_MODE, implicitMode.ordinal());
        mActivityMode = ActivityMode.fromInt(modeInt);

        if (mActivityMode == null) {
            Slog.e(TAG, "Invalid activity mode provided: " + modeInt + ", finishing.");
            finish();
            return;
        }

        if (isUninstallMode()) {
            mUninstallVersionedPackage = intent.getParcelableExtra(EXTRA_VERSIONED_PACKAGE,
                    VersionedPackage.class);
            mUninstallFlags = intent.getIntExtra(EXTRA_UNINSTALL_FLAGS, /* default= */ 0);
            mUninstallStatusReceiver = mInjector.getUninstallStatusReceiver(intent);

            if (mUninstallVersionedPackage == null || mUninstallStatusReceiver == null) {
                Slog.e(TAG, "Missing extras for uninstall: EXTRA_VERSIONED_PACKAGE or"
                        + " EXTRA_STATUS_RECEIVER, finishing");
                finish();
                return;
            }
        }

        if (DEBUG) {
            Slog.d(TAG, "In " + mActivityMode.name() + " mode");
        }
    }

    /**
     * Determines and applies the appropriate theme for the activity based on its mode. This must be
     * called before {@code super.onCreate()}.
     * <ul>
     *     <li>In intercept, uninstall and clear storage mode, a transparent panel theme is used to
     *         overlay the locked app.</li>
     *     <li>In locked task mode, a standard theme with no action bar is used.</li>
     * </ul>
     */
    private void applyTheme() {
        mInjector.setTheme(this, (isInterceptMode() || isOneShotAuthMode())
                ? android.R.style.Theme_DeviceDefault_Panel
                : android.R.style.Theme_DeviceDefault_NoActionBar);
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        // The UI must be re-initialized on configuration changes, such as when moving to a
        // different display.
        setupUi(newConfig);
    }

    /**
     * Configures the user interface based on the current mode (intercept, uninstall, clear storage,
     * or locked task). This must be called after {@code super.onCreate()} and in
     * {@code super.onConfigurationChanged()}.
     *
     * @return {@code true} if the UI was successfully configured, {@code false} otherwise.
     */
    private boolean setupUi() {
        return setupUi(getResources().getConfiguration());
    }

    /**
     * Configures the user interface for the given {@link Configuration}.
     *
     * @param config the configuration to set up the UI for.
     * @return {@code true} if the UI was successfully configured, {@code false} otherwise.
     */
    private boolean setupUi(@NonNull Configuration config) {
        if (isInterceptMode() || isOneShotAuthMode()) {
            // In intercept, uninstall, and clear storage modes, ensure the activity is translucent.
            mInjector.setTranslucent(this, true);
            return true;
        }
        return setupLockedTaskModeUi(config);
    }

    private boolean setupLockedTaskModeUi(@NonNull Configuration config) {
        // Show a default UI.
        mInjector.setContentView(this, R.layout.locked_app_activity_layout);

        // Set up the root view click listener for the BiometricPrompt.
        final View rootView = mInjector.findViewById(this, android.R.id.content);
        if (rootView == null) {
            Slog.e(TAG, "Root view not found in locked task mode, finishing");
            finish();
            return false;
        }
        rootView.setOnClickListener(v -> {
            if (DEBUG) {
                Slog.d(TAG, "Root view clicked in locked task mode, requesting to show biometric"
                        + " prompt if needed");
            }
            requestShowBiometricPromptForLockedTask();
        });

        final Context themedContext = getThemedContext(config);
        final View containerView = mInjector.findViewById(this, R.id.locked_app_activity_root_id);
        if (containerView != null) {
            containerView.setBackgroundColor(
                    themedContext.getColor(R.color.materialColorSurfaceContainer));
        }

        final ImageView iconView = (ImageView) mInjector.findViewById(this, R.id.icon);
        if (iconView != null) {
            iconView.setColorFilter(themedContext.getColor(R.color.materialColorPrimary));
        }

        setupExternalDisplayMessage(themedContext);
        return true;
    }

    private Context getThemedContext(@NonNull Configuration currentConfig) {
        final int targetNightMode = resolveTargetNightMode(currentConfig);
        final int baseNightMode = getBaseContext() != null
                ? getBaseContext().getResources().getConfiguration().uiMode
                        & Configuration.UI_MODE_NIGHT_MASK
                : currentConfig.uiMode & Configuration.UI_MODE_NIGHT_MASK;
        if (targetNightMode != baseNightMode) {
            final Configuration config = new Configuration(currentConfig);
            config.uiMode = (config.uiMode & ~Configuration.UI_MODE_NIGHT_MASK) | targetNightMode;
            return new ContextThemeWrapper(createConfigurationContext(config), getThemeResId());
        }
        return this;
    }

    /**
     * Resolves the appropriate night mode for the activity.
     *
     * <p>Custom theme adaptation only applies in {@code LOCKED_TASK} mode, where the overlay
     * replaces the target app's task surface in Overview and must match its visual theme.
     * Theme resolution proceeds in order:
     * <ol>
     *   <li>Target app's light system bar appearance flags (if present).
     *   <li>Target app's background color luminance threshold (if non-zero).
     *   <li>Fallback to current device night mode.
     * </ol>
     * For all other activity modes (e.g., authentication dialogs), the system device night mode is
     * retained.
     */
    private int resolveTargetNightMode(@NonNull Configuration config) {
        final int currentNightMode = config.uiMode & Configuration.UI_MODE_NIGHT_MASK;
        if (!isLockedTaskMode()) {
            return currentNightMode;
        }

        final boolean hasLightSystemBars = (mTargetAppAppearance & (
                WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                        | WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS)) != 0;
        if (hasLightSystemBars) {
            return Configuration.UI_MODE_NIGHT_NO;
        }
        if (mTargetAppBackgroundColor != 0) {
            return Color.luminance(mTargetAppBackgroundColor) < DARK_BACKGROUND_LUMINANCE_THRESHOLD
                    ? Configuration.UI_MODE_NIGHT_YES
                    : Configuration.UI_MODE_NIGHT_NO;
        }

        return currentNightMode;
    }

    private void setupExternalDisplayMessage(@NonNull Context themedContext) {
        final int displayId = mInjector.getDisplayId(this);
        // An external display is any valid display that is not the primary one.
        final boolean isDisplayedOnExternalDisplay = displayId != Display.INVALID_DISPLAY
                && displayId != Display.DEFAULT_DISPLAY;
        final TextView externalDisplayMessage = (TextView) mInjector.findViewById(this,
                R.id.locked_app_activity_external_display_message_id);
        if (externalDisplayMessage != null) {
            externalDisplayMessage.setTextColor(
                    themedContext.getColor(R.color.materialColorOnSurface));
            externalDisplayMessage.setVisibility(isDisplayedOnExternalDisplay
                    ? View.VISIBLE : View.GONE);
        }
    }

    private boolean isInterceptMode() {
        return mActivityMode == ActivityMode.INTERCEPT;
    }

    private boolean isLockedTaskMode() {
        return mActivityMode == ActivityMode.LOCKED_TASK;
    }

    private boolean isUninstallMode() {
        return mActivityMode == ActivityMode.UNINSTALL;
    }

    private boolean isClearStorageMode() {
        return mActivityMode == ActivityMode.CLEAR_STORAGE;
    }

    private boolean isOneShotAuthMode() {
        return isUninstallMode() || isClearStorageMode();
    }

    /**
     * Shows the biometric prompt when the activity resumes in Locked Task Mode, ensuring it's
     * presented when the user returns to this overlay.
     */
    @Override
    public void onResume() {
        super.onResume();
        if (DEBUG) {
            Slog.d(TAG, "onResume: " + mActivityMode.name() + " mode");
        }

        if (isLockedTaskMode()) {
            if (DEBUG) {
                Slog.d(TAG, "onResume: requesting to show biometric prompt in locked task mode");
            }
            requestShowBiometricPromptForLockedTask();
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);

        // In uninstall and clear storage modes, always require user confirmation. Otherwise, finish
        // if the package is no longer locked upon focus change. For other modes, the
        // BiometricPrompt should only be shown if the package is locked and the activity has window
        // focus.
        if (mPackageName == null) {
            Slog.w(TAG, "Package name is null in onWindowFocusChanged, finishing");
            finish();
            return;
        }

        if (!isOneShotAuthMode() && finishIfUnlocked(mPackageName, mUserId)) {
            return;
        }

        if (hasFocus) {
            maybeShowBiometricPromptForLockedTask();
        }
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        // Clean up listeners to prevent memory leaks.
        if (mPackageLockedStateListener != null && mAppLockManager != null) {
            mAppLockManager.unregisterPackageLockedStateListener(mPackageLockedStateListener);
        }
        // In locked task mode, unregister the back button listener.
        if (!isInterceptMode()) {
            mInjector.getOnBackInvokedDispatcher(this).unregisterOnBackInvokedCallback(
                    mOnBackInvokedCallback);
        }
    }

    /**
     * Checks if the package is currently locked. If the package is not locked, or if the package
     * is invalid (e.g. not found), this method will call {@link #completeUnlockAndFinish()} to
     * complete the unlock and finish the activity.
     *
     * @return {@code true} if the activity is finishing, {@code false} otherwise.
     */
    private boolean finishIfUnlocked(String packageName, int userId) {
        if (mIsPackageUnlocked || !mAppLockManager.isPackageLocked(packageName, userId)) {
            if (DEBUG) {
                Slog.d(TAG, "Package is unlocked, finishing");
            }
            mIsPackageUnlocked = true;
            completeUnlockAndFinish();
            return true;
        }

        return false;
    }

    /**
     * Sets a pending request to show the biometric prompt for the locked task mode and then
     * attempts to show it.
     *
     * <p>This method is called from lifecycle events (e.g., {@link #onResume()}) or user
     * interactions (e.g., clicking the background) that should trigger the biometric prompt. It
     * marks that a prompt is pending and then calls
     * {@link #maybeShowBiometricPromptForLockedTask()} to check if the conditions are currently met
     * to show it.
     */
    private void requestShowBiometricPromptForLockedTask() {
        mIsPromptPending = true;
        maybeShowBiometricPromptForLockedTask();
    }

    /**
     * Attempts to show the biometric prompt for the locked task mode if a request is pending and
     * the activity is in a state where it can reliably interact with the user (resumed and
     * focused).
     *
     * <p>This method acts as a gatekeeper to ensure that the prompt is only presented when the
     * activity is fully visible and ready for interaction, preventing it from appearing during
     * transient states like device sleep transitions.
     */
    private void maybeShowBiometricPromptForLockedTask() {
        if (!isLockedTaskMode()) {
            if (DEBUG) {
                Slog.d(TAG, "maybeShowBiometricPromptForLockedTask: " + mActivityMode.name()
                        + " mode, returning");
            }
            return;
        }

        if (!mIsPromptPending || !isResumed() || !mInjector.hasWindowFocus(this)) {
            if (DEBUG) {
                Slog.d(TAG, "maybeShowBiometricPromptForLockedTask: not ready for prompt,"
                        + " returning");
            }
            return;
        }

        mIsPromptPending = false;
        if (mIsAuthFlowActive) {
            if (DEBUG) {
                Slog.d(TAG, "maybeShowBiometricPromptForLockedTask: auth flow is already active,"
                        + " returning");
            }
            return;
        }

        if (DEBUG) {
            Slog.d(TAG, "maybeShowBiometricPromptForLockedTask: showing biometric prompt");
        }
        showBiometricPrompt();
    }

    /**
     * Builds and displays the {@link BiometricPrompt} to the user.
     *
     * <p>For a single app, the {@link BiometricPrompt} is configured with that specific
     * application's label and icon. In multi-window or split-screen scenarios where multiple locked
     * apps with visible App Lock overlays are present on the screen, the description is formatted
     * to show labels of all such apps, and the prompt uses the Settings app icon as logo and
     * "App lock" as logo description.
     */
    private void showBiometricPrompt() {
        final KeyguardManager km = mInjector.getKeyguardManager(this);
        if (km != null && km.isKeyguardLocked()) {
            mIsAuthFlowActive = true;
            km.requestDismissKeyguard(this, new AppLockKeyguardDismissCallback());
            return;
        }

        final List<String> appLabels = getPackagesWithVisibleAppLockOverlayLabels();
        final boolean areMultipleAppLockOverlaysVisible = appLabels.size() > 1;

        final BiometricPrompt.Builder biometricPromptBuilder = mInjector.getBiometricPromptBuilder(
                        this)
                .setTitle(getString(R.string.biometric_dialog_default_title))
                .setDescription(getBiometricPromptDescription(appLabels))
                .setAllowedAuthenticators(
                        Authenticators.BIOMETRIC_STRONG | Authenticators.DEVICE_CREDENTIAL);

        if (!areMultipleAppLockOverlaysVisible) {
            biometricPromptBuilder.setLogoDescription(mPackageLabel.toString());
            if (mPackageLogo != null) {
                biometricPromptBuilder.setLogoBitmap(mPackageLogo);
            }
        } else {
            biometricPromptBuilder.setLogoDescription(getString(R.string.app_lock_feature_label));
            final Drawable settingsLogoDrawable = getPackageLogo(mSettingsPackageName);
            if (settingsLogoDrawable != null) {
                final Bitmap settingsLogo = convertDrawableToBitmap(settingsLogoDrawable);
                if (settingsLogo != null) {
                    biometricPromptBuilder.setLogoBitmap(settingsLogo);
                }
            }
        }

        final BiometricPrompt biometricPrompt = biometricPromptBuilder.build();
        mCancellationSignal = new CancellationSignal();

        biometricPrompt.authenticateUser(mCancellationSignal, getMainExecutor(),
                mAuthenticationCallback, mUserId);
        mIsAuthFlowActive = true;
    }

    private String resolveSettingsPackageName() {
        final Intent intent = new Intent(Settings.ACTION_SETTINGS);
        final PackageManager pm = mInjector.getPackageManager(this);
        if (pm != null) {
            final ResolveInfo resolveInfo = pm.resolveActivityAsUser(intent,
                    PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY), mUserId);
            if (resolveInfo != null && resolveInfo.activityInfo != null) {
                return resolveInfo.activityInfo.packageName;
            }
        }
        return DEFAULT_SETTINGS_PACKAGE;
    }

    /**
     * Returns a list of user-facing application labels for all package names that currently have a
     * visible App Lock overlay. The current application's label is guaranteed to be the first
     * element in the returned list.
     */
    private List<String> getPackagesWithVisibleAppLockOverlayLabels() {
        final List<String> appLabels = new ArrayList<>();

        // Keep the current package as the first element in the list.
        appLabels.add(mPackageLabel.toString());

        if (mAppLockManager == null) {
            Slog.e(TAG, "mAppLockManager is null when querying visible app lock overlays");
            return appLabels;
        }
        final Set<String> packages = mAppLockManager.getPackagesWithVisibleAppLockOverlay(
                mUserId);

        for (String pkg : packages) {
            if (!pkg.equals(mPackageName)) {
                final CharSequence label = getPackageLabel(pkg);
                appLabels.add(label != null ? label.toString() : pkg);
            }
        }
        return appLabels;
    }

    /**
     * Resolves the appropriate description text to display on the {@link BiometricPrompt}. If
     * {@code appLabels} size is less than or equal to 1, it shows the standard single-app
     * description. Otherwise, it formats the description containing the app names (2, 3, or more
     * apps).
     */
    private String getBiometricPromptDescription(List<String> appLabels) {
        if (appLabels.size() <= 1) {
            return getString(R.string.locked_app_biometric_prompt_desc_one_app);
        }
        if (appLabels.size() == 2) {
            return getString(R.string.locked_app_biometric_prompt_desc_two_apps,
                    appLabels.get(0), appLabels.get(1));
        }
        if (appLabels.size() == 3) {
            return getString(R.string.locked_app_biometric_prompt_desc_three_apps,
                    appLabels.get(0), appLabels.get(1), appLabels.get(2));
        }
        final int otherAppsCount = appLabels.size() - 3;
        final Map<String, Object> pluralsMap = Map.of(PLURALS_COUNT, otherAppsCount, PLURALS_APP_1,
                appLabels.get(0), PLURALS_APP_2, appLabels.get(1), PLURALS_APP_3, appLabels.get(2));
        return PluralsMessageFormatter.format(getResources(), pluralsMap,
                R.string.locked_app_biometric_prompt_desc_four_or_more_apps);
    }

    private void onKeyguardDismissFailed(String errorMsg) {
        if (DEBUG) {
            Slog.d(TAG, "Keyguard dismiss failed: " + errorMsg);
        }
        mIsAuthFlowActive = false;
        if (isUninstallMode()) {
            sendUninstallFailure(PackageInstaller.STATUS_FAILURE_ABORTED, errorMsg);
            finish();
            return;
        }
        // In intercept and clear storage mode, finish the activity to unblock the UI.
        // In locked task mode, we do not finish so that the activity remains active as an overlay
        // blocking access to the task.
        if (isOneShotAuthMode() || isInterceptMode()) {
            finish();
        }
    }

    /**
     * Retrieves the user-facing label for the given package.
     *
     * @return the application label, or {@code null} if the package is not found.
     */
    private CharSequence getPackageLabel(String packageName) {
        try {
            final PackageManager packageManager = mInjector.getPackageManager(this);
            return packageManager.getApplicationInfo(packageName, /* flags= */ 0)
                    .loadLabel(packageManager);
        } catch (PackageManager.NameNotFoundException e) {
            Slog.e(TAG, "Package " + packageName + " not found", e);
            return null;
        }
    }

    /**
     * Retrieves the icon for the provided application.
     *
     * @return the application icon, or {@code null} if it cannot be found.
     */
    private Drawable getPackageLogo(String packageName) {
        try {
            final PackageManager packageManager = mInjector.getPackageManager(this);
            return packageManager.getApplicationIcon(packageName);
        } catch (PackageManager.NameNotFoundException e) {
            Slog.e(TAG, "Package " + packageName + " not found", e);
            return null;
        }
    }

    private void sendUninstallFailure(int status, String message) {
        if (mUninstallStatusReceiver == null) {
            return;
        }
        try {
            final Intent fillIn = new Intent();
            fillIn.putExtra(PackageInstaller.EXTRA_STATUS, status);
            fillIn.putExtra(PackageInstaller.EXTRA_STATUS_MESSAGE, message);
            mUninstallStatusReceiver.sendIntent(this, /* code= */ 0, fillIn,
                    /* onFinished= */ null, /* handler= */ null);
        } catch (IntentSender.SendIntentException e) {
            Slog.e(TAG, "Unable to send uninstall failure status", e);
        }
    }

    /**
     * A {@link PackageLockedStateListener} that finishes the {@link LockedAppActivity} if the
     * target package becomes unlocked while the activity is active.
     */
    private static class AppLockLockedStateListener implements PackageLockedStateListener {
        private final LockedAppActivity mActivity;
        private final String mPackageName;
        private final int mUserId;
        private final IntentSender mTarget;

        AppLockLockedStateListener(LockedAppActivity activity, String packageName, int userId,
                IntentSender target) {
            mActivity = activity;
            mPackageName = packageName;
            mUserId = userId;
            mTarget = target;
        }

        @Override
        public void onPackageLockedStateChanged(@NonNull String packageName, int userId,
                boolean locked) {
            if (!locked && mPackageName.equals(packageName) && mUserId == userId) {
                if (DEBUG) {
                    Slog.d(TAG, "onPackageLockedStateChanged: package was unlocked, so finishing");
                }
                if (mActivity.mCancellationSignal != null) {
                    mActivity.mCancellationSignal.cancel();
                }
                mActivity.completeUnlockAndFinish();
            }
        }
    }

    /**
     * Finishes the activity and, if in intercept mode, sends the original target intent.
     * This method ensures that the target intent is sent only once, even if called multiple times
     * (e.g., from both authentication success and a locked state listener).
     */
    private void completeUnlockAndFinish() {
        if (isInterceptMode()) {
            // compareAndSet atomically checks if the value is currently 'false' (expected) and, if
            // so, updates it to 'true' (update). It returns 'true' if the update was successful,
            // ensuring the intent is sent only once.
            if (mTargetIntentSent.compareAndSet(/* expectedValue= */ false, /* newValue= */ true)) {
                if (getIntent().getBooleanExtra(EXTRA_EXPECTS_RESULT, false)) {
                    // When a result is expected via startActivityForResult, sendTargetIntent must
                    // be called before finish() so that the result channel and
                    // FLAG_ACTIVITY_FORWARD_RESULT can attach to the target activity before
                    // LockedAppActivity finishes. Calling finish() first would prematurely deliver
                    // RESULT_CANCELED to the caller.
                    mInjector.sendTargetIntent(this, mTarget);
                    finish();
                } else {
                    // In 'persistRootOnly' mode (the default), only the task's base intent is
                    // persisted across reboots. When launched from Overview, the restored task is
                    // initially empty and restarted from scratch. When ActivityStartInterceptor
                    // injects LockedAppActivity directly into this empty task, it becomes the root
                    // activity. finish() must be called before sending the target intent to ensure
                    // the WindowManager resolves the transition gracefully. Finishing the root
                    // activity after launching a new activity in the exact same empty task causes a
                    // race condition where the target app intermittently fails to launch after
                    // authentication.
                    finish();
                    mInjector.sendTargetIntent(this, mTarget);
                }
                return;
            }
        }
        finish();
    }

    /**
     * Converts a {@link Drawable} to a {@link Bitmap}.
     *
     * <p>This method handles both {@link BitmapDrawable} and other {@link Drawable} types. If the
     * provided {@link Drawable} is null, this method returns null.
     *
     * <p>Copied from {@link BiometricPrompt#convertDrawableToBitmap(Drawable)}.
     *
     * @param drawable the {@link Drawable} to convert.
     * @return the converted {@link Bitmap}, or {@code null} if the input was null.
     */
    @VisibleForTesting
    public static Bitmap convertDrawableToBitmap(@Nullable Drawable drawable) {
        if (drawable == null) {
            return null;
        }

        if (drawable instanceof BitmapDrawable) {
            return ((BitmapDrawable) drawable).getBitmap();
        }

        Bitmap bitmap;
        if (drawable.getIntrinsicWidth() <= 0 || drawable.getIntrinsicHeight() <= 0) {
            bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
            // Single color bitmap will be created of 1x1 pixel
        } else {
            bitmap = Bitmap.createBitmap(drawable.getIntrinsicWidth(),
                    drawable.getIntrinsicHeight(), Bitmap.Config.ARGB_8888);
        }

        final Canvas canvas = new Canvas(bitmap);
        drawable.setBounds(0, 0, canvas.getWidth(), canvas.getHeight());
        drawable.draw(canvas);
        return bitmap;
    }

    private class AppLockKeyguardDismissCallback extends KeyguardManager.KeyguardDismissCallback {
        @Override
        public void onDismissSucceeded() {
            if (isFinishing() || isDestroyed()) {
                if (DEBUG) {
                    Slog.d(TAG, "Keyguard dismiss succeeded, but the activity is finishing or "
                            + "destroyed, returning");
                }
                return;
            }
            if (DEBUG) {
                Slog.d(TAG, "Keyguard dismiss succeeded, showing biometric prompt");
            }
            // Reset mIsAuthFlowActive so that showBiometricPrompt() can proceed to
            // authenticate and correctly track the active auth flow state.
            mIsAuthFlowActive = false;
            showBiometricPrompt();
        }

        @Override
        public void onDismissCancelled() {
            onKeyguardDismissFailed("Keyguard dismiss cancelled");
        }

        @Override
        public void onDismissError() {
            onKeyguardDismissFailed("Keyguard dismiss error");
        }
    }

    /**
     * An injector class for dependency injection, allowing for easier testing of LockedAppActivity.
     */
    @VisibleForTesting
    public static class Injector {
        /**
         * Default constructor for the injector.
         */
        @VisibleForTesting
        public Injector() {
            // For testing only.
        }

        /**
         * Sets the theme for the given activity.
         *
         * @param activity the activity to set the theme for.
         * @param resId    the resource ID of the theme to set.
         */
        public void setTheme(Activity activity, int resId) {
            activity.setTheme(resId);
        }

        /**
         * Sets the translucent property for the given activity.
         *
         * @param activity    the activity to set the translucent property for.
         * @param translucent whether the activity should be translucent.
         */
        public void setTranslucent(Activity activity, boolean translucent) {
            activity.setTranslucent(translucent);
        }

        /**
         * Sets the content view for the given activity.
         *
         * @param activity    the activity to set the content view for.
         * @param layoutResId the resource ID of the layout to set.
         */
        public void setContentView(Activity activity, int layoutResId) {
            activity.setContentView(layoutResId);
        }

        /**
         * Returns whether the activity's window currently has focus.
         *
         * @param activity the activity to check for window focus.
         * @return {@code true} if the window has focus, {@code false} otherwise.
         */
        public boolean hasWindowFocus(Activity activity) {
            return activity.hasWindowFocus();
        }

        /**
         * Returns the view with the given ID for the given activity.
         *
         * @param activity the activity to get the view from.
         * @param id       the ID of the view to find.
         * @return the view, or {@code null} if it cannot be found.
         */
        @Nullable
        public View findViewById(Activity activity, int id) {
            return activity.findViewById(id);
        }

        /**
         * Returns the ID of the {@link Display} for the given activity.
         *
         * @param activity the activity to get the display from.
         * @return the display ID, or {@link Display#INVALID_DISPLAY} if there is no display.
         */
        public int getDisplayId(Activity activity) {
            final Display display = activity.getDisplay();
            return display != null ? display.getDisplayId() : Display.INVALID_DISPLAY;
        }

        /**
         * Returns the {@link PackageManager} for the given activity.
         *
         * @param activity the activity to get the package manager from.
         * @return the package manager.
         */
        public PackageManager getPackageManager(Activity activity) {
            return activity.getPackageManager();
        }

        /**
         * Returns the {@link KeyguardManager} for the given activity.
         *
         * @param activity the activity to get the keyguard manager from.
         * @return the keyguard manager, or {@code null} if not available.
         */
        @Nullable
        public KeyguardManager getKeyguardManager(Activity activity) {
            return activity.getSystemService(KeyguardManager.class);
        }

        /**
         * Returns the {@link OnBackInvokedDispatcher} for the given activity.
         *
         * @param activity the activity to get the dispatcher from.
         * @return the on-back-invoked dispatcher.
         */
        public OnBackInvokedDispatcher getOnBackInvokedDispatcher(Activity activity) {
            return activity.getOnBackInvokedDispatcher();
        }

        /**
         * Returns the {@link AppLockManager} for the given activity.
         */
        public AppLockManager getAppLockManager(Activity activity) {
            return activity.getSystemService(AppLockManager.class);
        }

        /**
         * Returns a new {@link BiometricPrompt.Builder} for the given activity.
         *
         * @param activity the activity to create the builder for.
         * @return a new biometric prompt builder.
         */
        public BiometricPrompt.Builder getBiometricPromptBuilder(Activity activity) {
            return new BiometricPrompt.Builder(activity);
        }

        /**
         * Retrieves the {@link IntentSender} from the given intent.
         *
         * @param intent the intent to extract the sender from.
         * @return the intent sender, or {@code null} if not present.
         */
        public IntentSender getIntentSender(Intent intent) {
            return intent.getParcelableExtra(Intent.EXTRA_INTENT, IntentSender.class);
        }

        /**
         * Retrieves the {@link IntentSender} from the given Intent to send uninstall status.
         *
         * @param intent the intent to extract the sender from.
         * @return the intent sender, or {@code null} if not present.
         */
        public IntentSender getUninstallStatusReceiver(Intent intent) {
            return intent.getParcelableExtra(EXTRA_STATUS_RECEIVER, IntentSender.class);
        }

        /**
         * Sends the target intent after successful authentication.
         *
         * @param activity the activity from which to send the intent.
         * @param target   the {@link IntentSender} to trigger.
         */
        public void sendTargetIntent(Activity activity, @NonNull IntentSender target) {
            Objects.requireNonNull(target);

            if (DEBUG) {
                Slog.d(TAG, "Sending target intent: " + target);
            }
            try {
                // Use MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS to allow PendingIntents to
                // be launched even if the creator app is in the background. DO NOT use
                // MODE_BACKGROUND_ACTIVITY_START_ALLOW_IF_VISIBLE because finish() is called
                // right before sending, causing LockedAppActivity to evaluate as invisible.
                // MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS is safe because this is a
                // privileged system component authorizing the launch after explicit user
                // authentication.
                final ActivityOptions activityOptions = ActivityOptions.makeBasic()
                        .setPendingIntentBackgroundActivityStartMode(
                                ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS);
                activity.startIntentSenderForResult(target, /* requestCode= */ -1,
                        /* fillInIntent= */ null, /* flagsMask= */ 0, /* flagsValues= */ 0,
                        /* extraFlags= */ 0, activityOptions.toBundle());
            } catch (IntentSender.SendIntentException e) {
                Slog.w(TAG, "Unable to send intent", e);
            }
        }

        /**
         * Moves the activity's task to the back of the activity stack.
         *
         * @param activity the activity whose task is to be moved.
         * @param nonRoot if false then this only works if the activity is the root of a task;
         *                if true it will work for any activity in a task.
         */
        public void moveTaskToBack(Activity activity, boolean nonRoot) {
            activity.moveTaskToBack(nonRoot);
        }
    }
}
