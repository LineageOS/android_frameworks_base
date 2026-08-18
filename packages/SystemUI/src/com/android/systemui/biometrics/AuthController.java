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

package com.android.systemui.biometrics;

import static android.hardware.biometrics.BiometricAuthenticator.TYPE_FACE;
import static android.hardware.biometrics.BiometricAuthenticator.TYPE_FINGERPRINT;
import static android.hardware.fingerprint.FingerprintSensorProperties.TYPE_REAR;
import static android.hardware.fingerprint.FingerprintSensorProperties.TYPE_UNKNOWN;
import static android.view.Display.INVALID_DISPLAY;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.ActivityTaskManager;
import android.app.KeyguardManager;
import android.app.TaskStackListener;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Point;
import android.graphics.Rect;
import android.hardware.SensorPrivacyManager;
import android.hardware.biometrics.BiometricAuthenticator.Modality;
import android.hardware.biometrics.BiometricConstants;
import android.hardware.biometrics.BiometricManager.Authenticators;
import android.hardware.biometrics.BiometricPrompt;
import android.hardware.biometrics.BiometricPromptStyleSpec;
import android.hardware.biometrics.BiometricStateListener;
import android.hardware.biometrics.IBiometricContextListener;
import android.hardware.biometrics.IBiometricService;
import android.hardware.biometrics.IBiometricSysuiCallback;
import android.hardware.biometrics.IBiometricSysuiEvents;
import android.hardware.biometrics.PromptInfo;
import android.hardware.display.DisplayManager;
import android.hardware.face.FaceManager;
import android.hardware.face.FaceSensorPropertiesInternal;
import android.hardware.face.IFaceAuthenticatorsRegisteredCallback;
import android.hardware.fingerprint.FingerprintManager;
import android.hardware.fingerprint.FingerprintSensorProperties;
import android.hardware.fingerprint.FingerprintSensorPropertiesInternal;
import android.hardware.fingerprint.IFingerprintAuthenticatorsRegisteredCallback;
import android.hardware.fingerprint.IUdfpsRefreshRateRequestCallback;
import android.os.Handler;
import android.os.IBinder;
import android.os.RemoteException;
import android.os.ServiceManager;
import android.os.UserHandle;
import android.os.UserManager;
import android.provider.Settings;
import android.util.Log;
import android.util.RotationUtils;
import android.util.SparseBooleanArray;
import android.view.Display;
import android.view.DisplayInfo;
import android.view.MotionEvent;
import android.view.SurfaceControlViewHost;
import android.view.WindowManager;
import android.widget.Toast;

import static com.android.systemui.shared.system.QuickStepContract.SYSUI_STATE_BIOMETRIC_PROMPT_SHOWING;

import com.android.internal.R;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.os.SomeArgs;
import com.android.internal.widget.LockPatternUtils;
import com.android.systemui.CoreStartable;
import com.android.systemui.biometrics.domain.interactor.LogContextInteractor;
import com.android.systemui.biometrics.plugins.AuthContextPlugins;
import com.android.systemui.biometrics.prompt.ui.AuthControllerUi;
import com.android.systemui.biometrics.prompt.ui.AuthControllerUiManager;
import com.android.systemui.biometrics.prompt.ui.AuthDialogCallback;
import com.android.systemui.biometrics.shared.model.UdfpsOverlayParams;
import com.android.systemui.auth.biometrics.fingerprint.udfps.controller.UdfpsController;
import com.android.systemui.dagger.SysUISingleton;
import com.android.systemui.dagger.qualifiers.Main;
import com.android.systemui.display.data.repository.FocusedDisplayRepository;
import com.android.systemui.doze.DozeReceiver;
import com.android.systemui.keyguard.data.repository.BiometricType;
import com.android.systemui.log.core.LogLevel;
import com.android.systemui.model.SysUiState;
import com.android.systemui.scene.shared.flag.SceneContainerFlag;
import com.android.systemui.shared.Flags;
import com.android.systemui.statusbar.CommandQueue;
import com.android.systemui.statusbar.policy.ConfigurationController;
import com.android.systemui.util.concurrency.Execution;
import com.android.systemui.utils.windowmanager.WindowManagerProvider;

import dagger.Lazy;

import kotlin.Unit;

import kotlinx.coroutines.Job;

import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import javax.inject.Inject;
import javax.inject.Provider;

/**
 * Receives messages sent from {@link com.android.server.biometrics.BiometricService} and shows the
 * appropriate biometric UI (e.g. BiometricDialogView).
 *
 * <p>Also coordinates biometric-related things, such as UDFPS, with {@link
 * com.android.keyguard.KeyguardUpdateMonitor}
 */
@SysUISingleton
public class AuthController
        implements CoreStartable,
                ConfigurationController.ConfigurationListener,
                CommandQueue.Callbacks,
                AuthDialogCallback,
                DozeReceiver {

    private static final String TAG = "AuthController";
    private static final boolean DEBUG = false;
    private static final int SENSOR_PRIVACY_DELAY = 500;

    private final Handler mHandler;
    private final Context mContext;
    private final Execution mExecution;
    private final CommandQueue mCommandQueue;
    private final ActivityTaskManager mActivityTaskManager;
    @Nullable private final FingerprintManager mFingerprintManager;
    @Nullable private final FaceManager mFaceManager;
    @Nullable private final AuthContextPlugins mContextPlugins;
    private final Provider<UdfpsController> mUdfpsControllerFactory;
    private Job mBiometricContextListenerJob = null;

    @NonNull private final Lazy<LogContextInteractor> mLogContextInteractor;

    private final Display mDisplay;
    private float mScaleFactor = 1f;
    @Nullable private Point mFingerprintSensorLocation;
    @Nullable private Rect mUdfpsBounds;
    private final Set<Callback> mCallbacks = new HashSet<>();

    // TODO: These should just be saved from onSaveState
    private SomeArgs mCurrentDialogArgs;

    private final IBiometricSysuiEvents.Stub mSysUiEventsStub =
            new IBiometricSysuiEvents.Stub() {
                @Override
                public void showAuthenticationDialog(PromptInfo promptInfo,
                        IBiometricSysuiCallback callback, int[] sensorIds,
                        boolean credentialAllowed, boolean requireConfirmation, int userId,
                        long operationId, String opPackageName, long requestId) {
                    mHandler.post(
                            () -> AuthController.this.showAuthenticationDialog(promptInfo, callback,
                                    sensorIds, credentialAllowed, requireConfirmation, userId,
                                    operationId, opPackageName, requestId));
                }

                @Override
                public void onBiometricAuthenticated(int modality) {
                    mHandler.post(() -> AuthController.this.onBiometricAuthenticated(modality));
                }

                @Override
                public void onBiometricHelp(int modality, String message) {
                    mHandler.post(() -> AuthController.this.onBiometricHelp(modality, message));
                }

                @Override
                public void onBiometricError(int modality, int error, int vendorCode) {
                    mHandler.post(() -> AuthController.this.onBiometricError(modality, error,
                            vendorCode));
                }

                @Override
                public void hideAuthenticationDialog(long requestId) {
                    mHandler.post(() -> AuthController.this.hideAuthenticationDialog(requestId));
                }

                @Override
                public void onSurfacePackageAvailable(long requestId,
                        SurfaceControlViewHost.SurfacePackage surfacePackage, int width,
                        int height) {
                    mHandler.post(() -> AuthController.this.onSurfacePackageAvailable(requestId,
                            surfacePackage, width, height));
                }

                @Override
                public void resumeAuthentication(long sessionId) {
                    mHandler.post(() -> AuthController.this.resumeAuthentication(sessionId));
                }

                @Override
                public void pauseAuthentication(long sessionId) {
                    mHandler.post(() -> AuthController.this.pauseAuthentication(sessionId));
                }

                @Override
                public void setIsAuthenticationDelayed(long sessionId, boolean isDelayed) {
                    mHandler.post(
                            () -> AuthController.this.setIsAuthenticationDelayed(sessionId,
                                    isDelayed));
                }

                @Override
                public void onNextTranslationOffsetUpdated(long requestId, int offset) {
                    mHandler.post(
                            () -> AuthController.this.onNextTranslationOffsetUpdated(requestId,
                                    offset));
                }
            };

    @NonNull private final WindowManager mWindowManager;
    @NonNull private final DisplayManager mDisplayManager;
    @Nullable private UdfpsController mUdfpsController;
    @Nullable private UdfpsOverlayParams mUdfpsOverlayParams;
    @Nullable private IUdfpsRefreshRateRequestCallback mUdfpsRefreshRateRequestCallback;
    @NonNull private Lazy<UdfpsLogger> mUdfpsLogger;
    @VisibleForTesting IBiometricSysuiCallback mReceiver;
    @VisibleForTesting @NonNull final BiometricDisplayListener mOrientationListener;
    @Nullable private List<FaceSensorPropertiesInternal> mFaceProps;
    @Nullable private List<FingerprintSensorPropertiesInternal> mFpProps;
    @Nullable private List<FingerprintSensorPropertiesInternal> mUdfpsProps;
    @Nullable private List<FingerprintSensorPropertiesInternal> mSidefpsProps;

    @NonNull private final Map<Integer, Boolean> mFpEnrolledForUser = new HashMap<>();
    @NonNull private final SparseBooleanArray mUdfpsEnrolledForUser;
    @NonNull private final SparseBooleanArray mFaceEnrolledForUser;
    @NonNull private final SparseBooleanArray mSfpsEnrolledForUser;
    @NonNull private final SensorPrivacyManager mSensorPrivacyManager;
    private boolean mAllFingerprintAuthenticatorsRegistered;
    @NonNull private final UserManager mUserManager;
    @NonNull private final LockPatternUtils mLockPatternUtils;
    @NonNull private final UdfpsUtils mUdfpsUtils;
    private final DisplayInfo mCachedDisplayInfo = new DisplayInfo();

    private final WindowManagerProvider mWindowManagerProvider;
    private final FocusedDisplayRepository mFocusedDisplayRepository;
    private final AuthControllerUiManager mAuthControllerUiManager;
    private final SysUiState mSysUiState;

    private Toast mSecondaryDisplayToast;

    @VisibleForTesting
    final TaskStackListener mTaskStackListener = new TaskStackListener() {
        @Override
        public void onTaskStackChanged() {
            if (isOwnerInBackground()) {
                mHandler.post(AuthController.this::cancelIfOwnerIsNotInForeground);
            }
        }

        // Add listener to handle spatial/multi-resume environments.
        @Override
        public void onTaskFocusChanged(int taskId, boolean focused) {
            if (isOwnerInBackground()) {
                mHandler.post(AuthController.this::cancelIfOwnerIsNotInForeground);
            }
        }
    };

    @VisibleForTesting
    final BroadcastReceiver mBroadcastReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_CLOSE_SYSTEM_DIALOGS.equals(intent.getAction())) {
                String reason = intent.getStringExtra("reason");
                reason = (reason != null) ? reason : "unknown";
                closeDialog(reason);
            }
        }
    };

    private void closeDialog(String reasonString) {
        closeDialog(BiometricPrompt.DISMISSED_REASON_USER_CANCEL, reasonString);
    }

    private void closeDialog(@BiometricPrompt.DismissedReason int reason, String reasonString) {
        if (isShowing()) {
            Log.i(TAG, "Close BP, reason :" + reasonString);
            mAuthControllerUiManager.dismiss(true /* animate */);
            mAuthControllerUiManager.reset();

            for (Callback cb : mCallbacks) {
                cb.onBiometricPromptDismissed(reason,
                        getCredentialType());
            }

            updateSysUiStateShowingFlags(false);

            try {
                if (mReceiver != null) {
                    mReceiver.onDialogDismissed(reason, null /* credentialAttestation */);
                    mReceiver = null;
                }
            } catch (RemoteException e) {
                Log.e(TAG, "Remote exception", e);
            }

            cancelSecondaryDisplayToast();
        }
    }

    private boolean isOwnerInBackground() {
        final AuthControllerUi authControllerUi = getCurrentDialog();
        if (authControllerUi != null) {
            // Retrieve the package name of the application that requested authentication.
            final String clientPackage = authControllerUi.getOpPackageName();
            final String clientClassNameIfItIsConfirmDeviceCredentialActivity =
                    authControllerUi.getClassNameIfItIsConfirmDeviceCredentialActivity();

            // Spatial/Multi-resume environment check.
            try {
                // Query the system for the root task that currently holds spatial/window focus.
                // This is critical for devices with multiple visible, resumed activities.
                final ActivityTaskManager.RootTaskInfo focusedTask =
                        ActivityTaskManager.getService().getFocusedRootTaskInfo();

                // Fetch the current top activity.
                if (focusedTask != null && focusedTask.topActivity != null) {
                    final ComponentName topActivity = focusedTask.topActivity;

                    // If 'ConfirmDeviceCredentialActivity' was requested but the active top class
                    // is NOT the credential confirmation UI (e.g., the user switched to Settings
                    // Homepage), we flag a package-level class mismatch.
                    final boolean isClientCDCA =
                            clientClassNameIfItIsConfirmDeviceCredentialActivity != null;
                    final boolean isCDCAWithWrongTopClass =
                            isClientCDCA
                                    && !clientClassNameIfItIsConfirmDeviceCredentialActivity.equals(
                                            topActivity.getClassName());

                    // If the focused task shifted to Settings (wrong class) in multi-resume,
                    // evict immediately.
                    if (isCDCAWithWrongTopClass) {
                        Log.w(
                                TAG,
                                "Evicting client due to spatial focus shift away from CDCA: "
                                        + clientPackage);
                        return true;
                    }
                }
            } catch (RemoteException e) {
                Log.w(TAG, "Failed to get focused task info", e);
            }

            // Fallback for non-spatial environments or missing focus info.
            final boolean isInBackground =
                    Utils.isSystemAppOrInBackground(
                            mActivityTaskManager,
                            mContext,
                            clientPackage,
                            clientClassNameIfItIsConfirmDeviceCredentialActivity);
            if (isInBackground) {
                Log.w(TAG, "Evicting client due to top activity is not : " + clientPackage);
            }
            return isInBackground;
        }
        return false;
    }

    private void cancelIfOwnerIsNotInForeground() {
        mExecution.assertIsMainThread();
        closeDialog("owner not in foreground");
    }

    /**
     * Whether all fingerprint authentictors have been registered.
     */
    public boolean areAllFingerprintAuthenticatorsRegistered() {
        return mAllFingerprintAuthenticatorsRegistered;
    }

    private void handleAllFingerprintAuthenticatorsRegistered(
            List<FingerprintSensorPropertiesInternal> sensors) {
        mExecution.assertIsMainThread();
        if (DEBUG) {
            Log.d(TAG, "handleAllFingerprintAuthenticatorsRegistered | sensors: "
                    + Arrays.toString(sensors.toArray()));
        }
        mAllFingerprintAuthenticatorsRegistered = true;
        mFpProps = sensors;

        List<FingerprintSensorPropertiesInternal> udfpsProps = new ArrayList<>();
        List<FingerprintSensorPropertiesInternal> sidefpsProps = new ArrayList<>();
        for (FingerprintSensorPropertiesInternal props : mFpProps) {
            if (props.isAnyUdfpsType()) {
                udfpsProps.add(props);
            }
            if (props.isAnySidefpsType()) {
                sidefpsProps.add(props);
            }
        }

        mUdfpsProps = !udfpsProps.isEmpty() ? udfpsProps : null;
        if (mUdfpsProps != null) {
            mUdfpsController = mUdfpsControllerFactory.get();
            mUdfpsController.addCallback(new UdfpsController.Callback() {
                @Override
                public void onFingerUp() {
                }

                @Override
                public void onFingerDown() {
                    AuthControllerUi authControllerUi = getCurrentDialog();
                    if (authControllerUi != null) {
                        authControllerUi.onPointerDown();
                    }
                }
            });
            mUdfpsController.setAuthControllerUpdateUdfpsLocation(this::updateUdfpsLocation);
            mUdfpsController.setUdfpsDisplayMode(new UdfpsDisplayMode(mContext, mExecution,
                    this, mUdfpsLogger.get()));
            mUdfpsBounds = mUdfpsProps.get(0).getLocation().getRect();
        }
        mSidefpsProps = !sidefpsProps.isEmpty() ? sidefpsProps : null;
        mFingerprintManager.registerBiometricStateListener(new BiometricStateListener() {
            @Override
            public void onEnrollmentsChanged(int userId, int sensorId, boolean hasEnrollments) {
                mHandler.post(() -> handleEnrollmentsChanged(
                        TYPE_FINGERPRINT, userId, sensorId, hasEnrollments));
            }
        });
        updateSensorLocations();

        for (Callback cb : mCallbacks) {
            cb.onAllAuthenticatorsRegistered(TYPE_FINGERPRINT);
        }
    }

    private void handleAllFaceAuthenticatorsRegistered(List<FaceSensorPropertiesInternal> sensors) {
        mExecution.assertIsMainThread();
        if (DEBUG) {
            Log.d(TAG, "handleAllFaceAuthenticatorsRegistered | sensors: " + Arrays.toString(
                    sensors.toArray()));
        }
        mFaceProps = sensors;

        mFaceManager.registerBiometricStateListener(new BiometricStateListener() {
            @Override
            public void onEnrollmentsChanged(int userId, int sensorId, boolean hasEnrollments) {
                mHandler.post(() -> handleEnrollmentsChanged(
                        TYPE_FACE, userId, sensorId, hasEnrollments));
            }
        });

        for (Callback cb : mCallbacks) {
            cb.onAllAuthenticatorsRegistered(TYPE_FACE);
        }
    }

    private void handleEnrollmentsChanged(@Modality int modality, int userId, int sensorId,
            boolean hasEnrollments) {
        mExecution.assertIsMainThread();
        Log.d(TAG, "handleEnrollmentsChanged, userId: " + userId + ", sensorId: " + sensorId
                + ", hasEnrollments: " + hasEnrollments);
        BiometricType sensorBiometricType = BiometricType.UNKNOWN;
        if (mFpProps != null) {
            for (FingerprintSensorPropertiesInternal prop: mFpProps) {
                if (prop.sensorId == sensorId) {
                    mFpEnrolledForUser.put(userId, hasEnrollments);
                    if (prop.isAnyUdfpsType()) {
                        sensorBiometricType = BiometricType.UNDER_DISPLAY_FINGERPRINT;
                        mUdfpsEnrolledForUser.put(userId, hasEnrollments);
                    } else if (prop.isAnySidefpsType()) {
                        sensorBiometricType = BiometricType.SIDE_FINGERPRINT;
                        mSfpsEnrolledForUser.put(userId, hasEnrollments);
                    } else if (prop.sensorType == TYPE_REAR) {
                        sensorBiometricType = BiometricType.REAR_FINGERPRINT;
                    } else {
                        sensorBiometricType = BiometricType.OTHER_FINGERPRINT;
                    }
                    break;
                }
            }
        }
        if (mFaceProps == null) {
            Log.d(TAG, "handleEnrollmentsChanged, mFaceProps is null");
        } else {
            for (FaceSensorPropertiesInternal prop : mFaceProps) {
                if (prop.sensorId == sensorId) {
                    mFaceEnrolledForUser.put(userId, hasEnrollments);
                    sensorBiometricType = BiometricType.FACE;
                    break;
                }
            }
        }
        for (Callback cb : mCallbacks) {
            cb.onEnrollmentsChanged(modality);
            cb.onEnrollmentsChanged(sensorBiometricType, userId, hasEnrollments);
        }
    }

    /**
     * Adds a callback. See {@link Callback}.
     */
    public void addCallback(@NonNull Callback callback) {
        mCallbacks.add(callback);
    }

    /**
     * Removes a callback. See {@link Callback}.
     */
    public void removeCallback(@NonNull Callback callback) {
        mCallbacks.remove(callback);
    }

    @Override
    public void dozeTimeTick() {
        if (mUdfpsController != null) {
            mUdfpsController.dozeTimeTick();
        }
    }

    @Override
    public void onTryAgainPressed(long requestId) {
        final IBiometricSysuiCallback receiver = getCurrentReceiver(requestId);
        if (receiver == null) {
            Log.w(TAG, "Skip onTryAgainPressed");
            return;
        }

        try {
            receiver.onTryAgainPressed();
        } catch (RemoteException e) {
            Log.e(TAG, "RemoteException when handling try again", e);
        }
    }

    @Override
    public void onStyleUpdated(long requestId, BiometricPromptStyleSpec spec) {
        final IBiometricSysuiCallback receiver = getCurrentReceiver(requestId);
        if (receiver == null) {
            Log.w(TAG, "Skip onStyleUpdated");
            return;
        }

        try {
            receiver.onStyleUpdated(spec);
        } catch (RemoteException e) {
            Log.e(TAG, "RemoteException when handling onStyleUpdated", e);
        }
    }

    @Override
    public void onDeviceCredentialPressed(long requestId) {
        final IBiometricSysuiCallback receiver = getCurrentReceiver(requestId);
        if (receiver == null) {
            Log.w(TAG, "Skip onDeviceCredentialPressed");
            return;
        }

        try {
            receiver.onDeviceCredentialPressed();
        } catch (RemoteException e) {
            Log.e(TAG, "RemoteException when handling credential button", e);
        }
    }

    @Override
    public void onSystemEvent(int event, long requestId) {
        final IBiometricSysuiCallback receiver = getCurrentReceiver(requestId);
        if (receiver == null) {
            Log.w(TAG, "Skip onSystemEvent");
            return;
        }

        try {
            receiver.onSystemEvent(event);
        } catch (RemoteException e) {
            Log.e(TAG, "RemoteException when sending system event", e);
        }
    }

    @Override
    public void onDialogAnimatedIn(long requestId, boolean startFingerprintNow) {
        final IBiometricSysuiCallback receiver = getCurrentReceiver(requestId);
        if (receiver == null) {
            Log.w(TAG, "Skip onDialogAnimatedIn");
            return;
        }

        try {
            receiver.onDialogAnimatedIn(startFingerprintNow);
        } catch (RemoteException e) {
            Log.e(TAG, "RemoteException when sending onDialogAnimatedIn", e);
        }
    }

    @Override
    public void onStartFingerprintNow(long requestId) {
        final IBiometricSysuiCallback receiver = getCurrentReceiver(requestId);
        if (receiver == null) {
            Log.e(TAG, "onStartUdfpsNow: Receiver is null");
            return;
        }

        try {
            receiver.onStartFingerprintNow();
        } catch (RemoteException e) {
            Log.e(TAG, "RemoteException when sending onStartFingerprintNow", e);
        }
    }

    @Override
    public void onPauseAuthentication(long requestId) {
        final IBiometricSysuiCallback receiver = getCurrentReceiver(requestId);
        if (receiver == null) {
            Log.e(TAG, "onPauseAuthentication: Receiver is null");
            return;
        }

        try {
            receiver.onPauseAuthentication();
        } catch (RemoteException e) {
            Log.e(TAG, "RemoteException when sending onPauseAuthentication", e);
        }
    }

    @Override
    public void onResumeAuthentication(long requestId) {
        final IBiometricSysuiCallback receiver = getCurrentReceiver(requestId);
        if (receiver == null) {
            Log.e(TAG, "onResumeAuthentication: Receiver is null");
            return;
        }

        try {
            receiver.onResumeAuthentication();
        } catch (RemoteException e) {
            Log.e(TAG, "RemoteException when sending onResumeAuthentication", e);
        }
    }

    @Nullable
    private IBiometricSysuiCallback getCurrentReceiver(long requestId) {
        if (!isRequestIdValid(requestId)) {
            return null;
        }

        if (mReceiver == null) {
            Log.w(TAG, "getCurrentReceiver: Receiver is null");
        }

        return mReceiver;
    }

    private boolean isRequestIdValid(long requestId) {
        final AuthControllerUi authControllerUi = getCurrentDialog();
        if (authControllerUi == null) {
            Log.w(TAG, "shouldNotifyReceiver: dialog already gone");
            return false;
        }

        if (requestId != authControllerUi.getRequestId()) {
            Log.w(TAG, "shouldNotifyReceiver: requestId doesn't match");
            return false;
        }

        return true;
    }

    @Override
    public void onDismissed(@BiometricPrompt.DismissedReason int reason,
            @Nullable byte[] credentialAttestation, long requestId) {
        cancelSecondaryDisplayToast();
        final AuthControllerUi authControllerUi = getCurrentDialog();
        if (authControllerUi != null && requestId != authControllerUi.getRequestId()) {
            Log.w(TAG, "requestId doesn't match, skip onDismissed");
            return;
        }

        sendResultAndCleanUp(reason, credentialAttestation);
    }

    @Override
    public void handleShowOrHideGlobalActionsMenu() {
        closeDialog("PowerMenu shown");
    }

    /**
     * @return where the UDFPS exists on the screen in pixels in portrait mode.
     */
    @Nullable public Point getUdfpsLocation() {
        if (mUdfpsController == null || mUdfpsBounds == null) {
            return null;
        }
        return new Point(mUdfpsBounds.centerX(), mUdfpsBounds.centerY());
    }

    /**
     * @return the radius of UDFPS on the screen in pixels
     */
    public float getUdfpsRadius() {
        if (mUdfpsController == null || mUdfpsBounds == null) {
            return -1;
        }
        return mUdfpsBounds.height() / 2f;
    }

    /**
     * Gets the cached scale factor representing the user's current resolution / the stable
     * (default) resolution.
     */
    public float getScaleFactor() {
        return mScaleFactor;
    }

    /**
     * Gets the current dialog from the UI manager.
     *
     * @return the current dialog.
     */
    private AuthControllerUi getCurrentDialog() {
        return mAuthControllerUiManager.getAuthControllerUi();
    }

    /**
     * Updates the current display info and cached scale factor & sensor locations.
     * Getting the display info is a relatively expensive call, so avoid superfluous calls.
     */
    private void updateSensorLocations() {
        mDisplay.getDisplayInfo(mCachedDisplayInfo);
        mScaleFactor = mUdfpsUtils.getScaleFactor(mCachedDisplayInfo);
        updateUdfpsLocation();
        updateFingerprintLocation();
    }
    /**
     * @return where the fingerprint sensor exists in pixels in its natural orientation.
     * Devices without location configs will use the default value even if they don't have a
     * fingerprint sensor.
     *
     * May return null if the fingerprint sensor isn't available yet.
     */
    @Nullable private Point getFingerprintSensorLocationInNaturalOrientation() {
        if (getUdfpsLocation() != null) {
            return getUdfpsLocation();
        } else {
            int xFpLocation = mCachedDisplayInfo.getNaturalWidth() / 2;
            try {
                xFpLocation = mContext.getResources().getDimensionPixelSize(
                        com.android.systemui.res.R.dimen
                                .physical_fingerprint_sensor_center_screen_location_x);
            } catch (Resources.NotFoundException e) {
            }

            return new Point(
                    (int) (xFpLocation * mScaleFactor),
                    (int) (mContext.getResources().getDimensionPixelSize(
                            com.android.systemui.res.R.dimen
                                    .physical_fingerprint_sensor_center_screen_location_y)
                            * mScaleFactor)
            );
        }
    }

    /**
     * @return where the fingerprint sensor exists in pixels exists the current device orientation.
     * Devices without location configs will use the default value even if they don't have a
     * fingerprint sensor.
     */
    @Nullable public Point getFingerprintSensorLocation() {
        return mFingerprintSensorLocation;
    }

    private void updateFingerprintLocation() {
        if (mFpProps == null) {
            mFingerprintSensorLocation = null;
        } else {
            mFingerprintSensorLocation = rotateToCurrentOrientation(
                    getFingerprintSensorLocationInNaturalOrientation(),
                    mCachedDisplayInfo);
        }

        for (final Callback cb : mCallbacks) {
            cb.onFingerprintLocationChanged();
        }
    }

    /** Get FP sensor properties */
    public @Nullable List<FingerprintSensorPropertiesInternal> getFingerprintProperties() {
        return mFpProps;
    }

    /**
     * @param inOutPoint point on the display in pixels. Going in, represents the point
     *                   in the device's natural orientation. Going out, represents
     *                   the point in the display's current orientation.
     * @param displayInfo currently display information to use to rotate the point
     */
    @VisibleForTesting
    protected Point rotateToCurrentOrientation(Point inOutPoint, DisplayInfo displayInfo) {
        RotationUtils.rotatePoint(
                inOutPoint,
                displayInfo.rotation,
                displayInfo.getNaturalWidth(),
                displayInfo.getNaturalHeight()
        );
        return inOutPoint;
    }

    /**
     * Requests fingerprint scan.
     *
     * @param screenX X position of long press
     * @param screenY Y position of long press
     * @param major length of the major axis. See {@link MotionEvent#AXIS_TOOL_MAJOR}.
     * @param minor length of the minor axis. See {@link MotionEvent#AXIS_TOOL_MINOR}.
     */
    public void onAodInterrupt(int screenX, int screenY, float major, float minor) {
        if (mUdfpsController == null) {
            return;
        }
        mUdfpsController.onAodInterrupt(screenX, screenY, major, minor);
    }

    private void sendResultAndCleanUp(@BiometricPrompt.DismissedReason int reason,
            @Nullable byte[] credentialAttestation) {
        if (mReceiver == null) {
            Log.e(TAG, "sendResultAndCleanUp: Receiver is null");
            return;
        }

        try {
            mReceiver.onDialogDismissed(reason, credentialAttestation);
        } catch (RemoteException e) {
            Log.w(TAG, "Remote exception", e);
        }
        onDialogDismissed(reason);
    }

    @Inject
    public AuthController(@Main Context context,
            Execution execution,
            CommandQueue commandQueue,
            ActivityTaskManager activityTaskManager,
            @NonNull @Main WindowManager windowManager,
            @Nullable FingerprintManager fingerprintManager,
            @Nullable FaceManager faceManager,
            Optional<AuthContextPlugins> contextPlugins,
            Provider<UdfpsController> udfpsControllerFactory,
            @NonNull DisplayManager displayManager,
            @NonNull UserManager userManager,
            @NonNull LockPatternUtils lockPatternUtils,
            @NonNull Lazy<UdfpsLogger> udfpsLogger,
            @NonNull Lazy<LogContextInteractor> logContextInteractor,
            @Main Handler handler,
            @NonNull UdfpsUtils udfpsUtils,
            @NonNull KeyguardManager keyguardManager,
            WindowManagerProvider windowManagerProvider,
            @NonNull FocusedDisplayRepository focusedDisplayRepository,
            @NonNull AuthControllerUiManager authControllerUiManager,
            SysUiState sysUiState) {
        mAuthControllerUiManager = authControllerUiManager;
        mContext = context;
        mExecution = execution;
        mUserManager = userManager;
        mLockPatternUtils = lockPatternUtils;
        mHandler = handler;
        mCommandQueue = commandQueue;
        mActivityTaskManager = activityTaskManager;
        mFingerprintManager = fingerprintManager;
        mFaceManager = faceManager;
        mContextPlugins = contextPlugins.orElse(null);
        mUdfpsControllerFactory = udfpsControllerFactory;
        mUdfpsLogger = udfpsLogger;
        mDisplayManager = displayManager;
        mWindowManager = windowManager;
        mSysUiState = sysUiState;
        mUdfpsEnrolledForUser = new SparseBooleanArray();
        mSfpsEnrolledForUser = new SparseBooleanArray();
        mFaceEnrolledForUser = new SparseBooleanArray();
        mUdfpsUtils = udfpsUtils;

        mLogContextInteractor = logContextInteractor;

        keyguardManager.addKeyguardLockedStateListener(
                context.getMainExecutor(),
                isKeyguardLocked -> {
                    if (isKeyguardLocked) {
                        closeDialog("Device lock");
                    }
                }
        );

        mOrientationListener = new BiometricDisplayListener(
                context,
                mDisplayManager,
                mHandler,
                BiometricDisplayListener.SensorType.Generic.INSTANCE,
                () -> {
                    onOrientationChanged();
                    return Unit.INSTANCE;
                });

        mDisplay = mContext.getDisplay();
        updateSensorLocations();

        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_CLOSE_SYSTEM_DIALOGS);
        context.registerReceiver(mBroadcastReceiver, filter, Context.RECEIVER_EXPORTED_UNAUDITED);
        mSensorPrivacyManager = context.getSystemService(SensorPrivacyManager.class);

        mWindowManagerProvider = windowManagerProvider;
        mFocusedDisplayRepository = focusedDisplayRepository;
    }

    // TODO(b/229290039): UDFPS controller should manage its dimensions on its own. Remove this.
    // This is not combined with updateFingerprintLocation because this is invoked directly from
    // UdfpsController, only when it cares about a rotation change. The implications of calling
    // updateFingerprintLocation in such a case are unclear.
    private void updateUdfpsLocation() {
        if (mUdfpsController != null) {
            final FingerprintSensorPropertiesInternal udfpsProp = mUdfpsProps.get(0);

            final Rect previousUdfpsBounds = mUdfpsBounds;
            final UdfpsOverlayParams previousUdfpsOverlayParams = mUdfpsOverlayParams;

            mUdfpsBounds = udfpsProp.getLocation().getRect();
            mUdfpsBounds.scale(mScaleFactor);

            final Rect overlayBounds = new Rect(
                    0, /* left */
                    mCachedDisplayInfo.getNaturalHeight() / 2, /* top */
                    mCachedDisplayInfo.getNaturalWidth(), /* right */
                    mCachedDisplayInfo.getNaturalHeight() /* bottom */);

            mUdfpsOverlayParams = new UdfpsOverlayParams(
                    mUdfpsBounds,
                    overlayBounds,
                    mCachedDisplayInfo.getNaturalWidth(),
                    mCachedDisplayInfo.getNaturalHeight(),
                    mScaleFactor,
                    mCachedDisplayInfo.rotation,
                    udfpsProp.sensorType);

            mUdfpsController.updateOverlayParams(udfpsProp, mUdfpsOverlayParams);
            if (!Objects.equals(previousUdfpsBounds, mUdfpsBounds) || !Objects.equals(
                    previousUdfpsOverlayParams, mUdfpsOverlayParams)) {
                for (Callback cb : mCallbacks) {
                    cb.onUdfpsLocationChanged(mUdfpsOverlayParams);
                }
            }
        }
    }

    @SuppressWarnings("deprecation")
    @Override
    public void start() {
        mCommandQueue.addCallback(this);

        IBiometricService biometricService =
                IBiometricService.Stub.asInterface(
                        ServiceManager.waitForService(Context.BIOMETRIC_SERVICE));
        if (biometricService != null) {
            try {
                biometricService.registerSysuiEvents(mSysUiEventsStub);
                Log.d(TAG, "Successfully registered SysUI events with BiometricService");
            } catch (RemoteException e) {
                Log.e(TAG, "Failed to register SysUI with BiometricService", e);
            }
        } else {
            Log.e(TAG, "IBiometricService was null during start()");
        }

        if (mFingerprintManager != null) {
            mFingerprintManager.addAuthenticatorsRegisteredCallback(
                    new IFingerprintAuthenticatorsRegisteredCallback.Stub() {
                        @Override
                        public void onAllAuthenticatorsRegistered(
                                List<FingerprintSensorPropertiesInternal> sensors) {
                            mHandler.post(() ->
                                    handleAllFingerprintAuthenticatorsRegistered(sensors));
                        }
                    });
        }
        if (mFaceManager != null) {
            mFaceManager.addAuthenticatorsRegisteredCallback(
                    new IFaceAuthenticatorsRegisteredCallback.Stub() {
                        @Override
                        public void onAllAuthenticatorsRegistered(
                                List<FaceSensorPropertiesInternal> sensors) {
                            mHandler.post(() ->
                                    handleAllFaceAuthenticatorsRegistered(sensors));
                        }
                    }
            );
        }

        mActivityTaskManager.registerTaskStackListener(mTaskStackListener);
        mOrientationListener.enable();
        updateSensorLocations();

        if (mContextPlugins != null) {
            mContextPlugins.activate();
        }

        Settings.Global.putInt(mContext.getContentResolver(),
                Settings.Global.SCENE_CONTAINER_ENABLED,
                SceneContainerFlag.isEnabled() ? 1 : 0);
    }

    @Override
    public void setBiometricContextListener(IBiometricContextListener listener) {
        if (mBiometricContextListenerJob != null) {
            mBiometricContextListenerJob.cancel(null);
        }
        mBiometricContextListenerJob =
                mLogContextInteractor.get().addBiometricContextListener(listener);
    }

    /**
     * Stores the callback received from
     * {@link com.android.server.display.mode.DisplayModeDirector}.
     *
     * DisplayModeDirector implements {@link IUdfpsRefreshRateRequestCallback}
     * and registers it with this class by calling
     * {@link CommandQueue#setUdfpsRefreshRateCallback(IUdfpsRefreshRateRequestCallback)}.
     */
    @Override
    public void setUdfpsRefreshRateCallback(IUdfpsRefreshRateRequestCallback callback) {
        mUdfpsRefreshRateRequestCallback = callback;
    }

    /**
     * @return IUdfpsRefreshRateRequestCallback that can be set by DisplayModeDirector.
     */
    @Nullable public IUdfpsRefreshRateRequestCallback getUdfpsRefreshRateCallback() {
        return mUdfpsRefreshRateRequestCallback;
    }

    /**
     * Requests (or stops requesting) the max refresh rate. This can override user settings
     * for the max refresh rate.
     */
    public void requestMaxRefreshRate(boolean request) throws RemoteException {
        if (mUdfpsRefreshRateRequestCallback == null) {
            mUdfpsLogger.get().log(
                    "PreAuthRefreshRate",
                    "skip request - refreshRateCallback is null",
                    LogLevel.DEBUG
            );
            return;
        }
        mUdfpsLogger.get().requestMaxRefreshRate(request);
        mUdfpsRefreshRateRequestCallback.onAuthenticationPossible(mContext.getDisplayId(), request);
    }

    /** Shows the biometric prompt. */
    public void showAuthenticationDialog(
            PromptInfo promptInfo,
            IBiometricSysuiCallback receiver,
            int[] sensorIds,
            boolean credentialAllowed,
            boolean requireConfirmation,
            int userId,
            long operationId,
            String opPackageName,
            long requestId) {
        @Authenticators.Types final int authenticators = promptInfo.getAuthenticators();

        if (DEBUG) {
            StringBuilder ids = new StringBuilder();
            for (int sensorId : sensorIds) {
                ids.append(sensorId).append(" ");
            }
            Log.d(
                    TAG,
                    "showAuthenticationDialog, authenticators: "
                            + authenticators
                            + ", sensorIds: "
                            + ids.toString()
                            + ", credentialAllowed: "
                            + credentialAllowed
                            + ", requireConfirmation: "
                            + requireConfirmation
                            + ", operationId: "
                            + operationId
                            + ", requestId: "
                            + requestId);
        }
        SomeArgs args = SomeArgs.obtain();
        args.arg1 = promptInfo;
        args.arg2 = receiver;
        args.arg3 = sensorIds;
        args.arg4 = credentialAllowed;
        args.arg5 = requireConfirmation;
        args.argi1 = userId;
        args.argi2 = mLockPatternUtils.getCredentialTypeForUser(userId);
        args.arg6 = opPackageName;
        args.argl1 = operationId;
        args.argl2 = requestId;

        boolean skipAnimation = false;
        AuthControllerUi authControllerUi = getCurrentDialog();
        if (authControllerUi != null) {
            Log.w(TAG, "current dialog is not null: " + authControllerUi);
            skipAnimation = true;
        }

        showDialog(args, skipAnimation, false /* isRecreation */);
    }

    /**
     * Only called via BiometricService for the biometric prompt. Will not be called for
     * authentication directly requested through FingerprintManager. For
     * example, KeyguardUpdateMonitor has its own {@link FingerprintManager.AuthenticationCallback}.
     */
    public void onBiometricAuthenticated(@Modality int modality) {
        if (DEBUG) Log.d(TAG, "onBiometricAuthenticated: ");

        AuthControllerUi authControllerUi = getCurrentDialog();
        if (authControllerUi != null) {
            authControllerUi.onAuthenticationSucceeded(modality);
        } else {
            Log.w(TAG, "onBiometricAuthenticated callback but dialog gone");
        }
    }

    public void onBiometricHelp(@Modality int modality, String message) {
        if (DEBUG) Log.d(TAG, "onBiometricHelp: " + message);

        AuthControllerUi authControllerUi = getCurrentDialog();
        if (authControllerUi != null) {
            authControllerUi.onHelp(modality, message);
        } else {
            Log.w(TAG, "onBiometricHelp callback but dialog gone");
        }
    }

    @Nullable
    public List<FingerprintSensorPropertiesInternal> getUdfpsProps() {
        return mUdfpsProps;
    }

    @Nullable
    public List<FingerprintSensorPropertiesInternal> getSfpsProps() {
        return mSidefpsProps;
    }

    /**
     * @return true if udfps HW is supported on this device. Can return true even if the user has
     * not enrolled udfps. This may be false if called before onAllAuthenticatorsRegistered.
     */
    public boolean isUdfpsSupported() {
        return getUdfpsProps() != null && !getUdfpsProps().isEmpty();
    }

    /**
     * @return true if optical udfps HW is supported on this device. Can return true even if
     * the user has not enrolled udfps. This may be false if called before
     * onAllAuthenticatorsRegistered.
     */
    public boolean isOpticalUdfpsSupported() {
        return getUdfpsProps() != null && !getUdfpsProps().isEmpty() && getUdfpsProps()
                .get(0).isOpticalUdfps();
    }

    /**
     * @return true if ultrasonic udfps HW is supported on this device. Can return true even if
     * the user has not enrolled udfps. This may be false if called before
     * onAllAuthenticatorsRegistered.
     */
    public boolean isUltrasonicUdfpsSupported() {
        return getUdfpsProps() != null && !getUdfpsProps().isEmpty() && getUdfpsProps()
                .get(0).isUltrasonicUdfps();
    }

    /**
     * @return true if sfps HW is supported on this device. Can return true even if the user has
     * not enrolled sfps. This may be false if called before onAllAuthenticatorsRegistered.
     */
    public boolean isSfpsSupported() {
        return getSfpsProps() != null && !getSfpsProps().isEmpty();
    }

    /**
     * @return true if rear fps HW is supported on this device. Can return true even if the user has
     * not enrolled sfps. This may be false if called before onAllAuthenticatorsRegistered.
     */
    public boolean isRearFpsSupported() {
        if (mFpProps != null) {
            for (FingerprintSensorPropertiesInternal prop: mFpProps) {
                if (prop.sensorType == TYPE_REAR) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * @return true if fps HW is supported on this device, but location is unknown. Can return
     * true even if the user has not enrolled fps. This may be false if called before
     * onAllAuthenticatorsRegistered.
     */
    public boolean isUnknownFpsSupported() {
        if (mFpProps != null) {
            for (FingerprintSensorPropertiesInternal prop: mFpProps) {
                if (prop.sensorType == TYPE_UNKNOWN) {
                    return true;
                }
            }
        }
        return false;
    }

    private String getNotRecognizedString(@Modality int modality) {
        final int messageRes;
        final int userId = mCurrentDialogArgs.argi1;
        if (isFaceAuthEnrolled(userId) && isFingerprintEnrolled(userId)) {
            messageRes = modality == TYPE_FACE
                    ? R.string.fingerprint_dialog_use_fingerprint_instead
                    : R.string.fingerprint_error_not_match;
        } else {
            messageRes = R.string.biometric_not_recognized;
        }
        return mContext.getString(messageRes);
    }

    private String getErrorString(@Modality int modality, int error, int vendorCode) {
        switch (modality) {
            case TYPE_FACE:
                return FaceManager.getErrorString(mContext, error, vendorCode);

            case TYPE_FINGERPRINT:
                return FingerprintManager.getErrorString(mContext, error, vendorCode);

            default:
                return "";
        }
    }

    /**
     * Only called via BiometricService for the biometric prompt. Will not be called for
     * authentication directly requested through FingerprintManager. For
     * example, KeyguardUpdateMonitor has its own {@link FingerprintManager.AuthenticationCallback}.
     */
    public void onBiometricError(@Modality int modality, int error, int vendorCode) {
        if (DEBUG) {
            Log.d(TAG, String.format("onBiometricError(%d, %d, %d)", modality, error, vendorCode));
        }

        final boolean isLockout =
                (error == BiometricConstants.BIOMETRIC_ERROR_LOCKOUT)
                        || (error == BiometricConstants.BIOMETRIC_ERROR_LOCKOUT_PERMANENT);

        boolean isCameraPrivacyEnabled = false;
        if (error == BiometricConstants.BIOMETRIC_ERROR_HW_UNAVAILABLE
                && mSensorPrivacyManager.isSensorPrivacyEnabled(
                        SensorPrivacyManager.TOGGLE_TYPE_SOFTWARE,
                        SensorPrivacyManager.Sensors.CAMERA)) {
            isCameraPrivacyEnabled = true;
        }

        final boolean isSoftError =
                (error == BiometricConstants.BIOMETRIC_PAUSED_REJECTED
                        || error == BiometricConstants.BIOMETRIC_ERROR_TIMEOUT
                        || error == BiometricConstants.BIOMETRIC_ERROR_RE_ENROLL
                        || error == BiometricConstants.BIOMETRIC_ERROR_UNABLE_TO_PROCESS
                        || isCameraPrivacyEnabled);
        final AuthControllerUi authControllerUi = getCurrentDialog();
        if (authControllerUi != null) {
            if (isLockout) {
                if (DEBUG) Log.d(TAG, "onBiometricError, lockout");
                authControllerUi.animateToCredentialUI(true /* isError */);
            } else if (isSoftError) {
                final boolean isHelpError =
                        error == BiometricConstants.BIOMETRIC_PAUSED_REJECTED
                                || error == BiometricConstants.BIOMETRIC_ERROR_TIMEOUT
                                || error == BiometricConstants.BIOMETRIC_ERROR_UNABLE_TO_PROCESS;
                final String errorMessage =
                        isHelpError
                                ? getNotRecognizedString(modality)
                                : getErrorString(modality, error, vendorCode);
                if (DEBUG) Log.d(TAG, "onBiometricError, soft error: " + errorMessage);
                // The camera privacy error can return before the prompt initializes its
                // state,
                // causing the prompt to appear to endlessly authenticate. Add a small
                // delay
                // to stop this.
                if (isCameraPrivacyEnabled) {
                    mHandler.postDelayed(
                            () -> {
                                authControllerUi.onAuthenticationFailed(
                                        modality,
                                        mContext.getString(R.string.face_sensor_privacy_enabled));
                            },
                            SENSOR_PRIVACY_DELAY);
                } else {
                    authControllerUi.onAuthenticationFailed(modality, errorMessage);
                }
            } else {
                final String errorMessage = getErrorString(modality, error, vendorCode);
                if (DEBUG) Log.d(TAG, "onBiometricError, hard error: " + errorMessage);
                authControllerUi.onError(modality, errorMessage);
            }
        } else {
            Log.w(TAG, "onBiometricError callback but dialog is gone");
        }
    }

    public void hideAuthenticationDialog(long requestId) {
        final AuthControllerUi authControllerUi = getCurrentDialog();
        if (DEBUG) Log.d(TAG, "hideAuthenticationDialog: " + authControllerUi);

        cancelSecondaryDisplayToast();

        if (authControllerUi == null) {
            // Could be possible if the caller canceled authentication after credential
            // success
            // but before the client was notified.
            if (DEBUG) Log.d(TAG, "dialog already gone");
            return;
        }
        if (requestId != authControllerUi.getRequestId()) {
            Log.w(
                    TAG,
                    "ignore - ids do not match: "
                            + requestId
                            + " current: "
                            + authControllerUi.getRequestId());
            return;
        }

        mAuthControllerUiManager.dismiss(true /* animate */);

        for (Callback cb : mCallbacks) {
            cb.onBiometricPromptDismissed(
                    BiometricPrompt.DISMISSED_REASON_SERVER_REQUESTED, getCredentialType());
        }

        updateSysUiStateShowingFlags(false);

        // BiometricService will have already sent the callback to the client in this case.
        // This avoids a round trip to SystemUI. So, just dismiss the dialog and we're done.
        mAuthControllerUiManager.reset();
    }

    public void resumeAuthentication(long sessionId) {
        final AuthControllerUi authControllerUi = getCurrentDialog();
        if (authControllerUi != null && authControllerUi.getRequestId() == sessionId) {
            authControllerUi.resumeAuthentication();
        }
    }

    public void pauseAuthentication(long sessionId) {
        final AuthControllerUi authControllerUi = getCurrentDialog();
        if (authControllerUi != null && authControllerUi.getRequestId() == sessionId) {
            authControllerUi.pauseAuthentication();
        }
    }

    public void setIsAuthenticationDelayed(long sessionId, boolean isDelayed) {
        final AuthControllerUi authControllerUi = getCurrentDialog();
        if (authControllerUi != null && authControllerUi.getRequestId() == sessionId) {
            authControllerUi.setIsAuthenticationDelayed(isDelayed);
        }
    }

    public void onSurfacePackageAvailable(long requestId,
            @Nullable SurfaceControlViewHost.SurfacePackage surfacePackage, int width, int height) {
        final AuthControllerUi authControllerUi = getCurrentDialog();
        if (authControllerUi != null && authControllerUi.getRequestId() == requestId) {
            authControllerUi.onSurfacePackageAvailable(surfacePackage, width, height);
        }
    }

    public void onNextTranslationOffsetUpdated(long requestId, int offset) {
        final AuthControllerUi authControllerUi = getCurrentDialog();
        if (authControllerUi != null && authControllerUi.getRequestId() == requestId) {
            authControllerUi.onNextTranslationOffsetUpdated(offset);
        }
    }

    @Override
    public void onHostTokenAvailable(long requestId, int hostDisplayId, IBinder hostToken,
            int maxWidth, int maxHeight) {
        if (mReceiver != null) {
            try {
                mReceiver.onHostTokenAvailable(hostDisplayId, hostToken, maxWidth, maxHeight);
            } catch (RemoteException e) {
                Log.e(TAG, "RemoteException onHostTokenAvailable", e);
            }
        }
    }

    /**
     * Whether the user's finger is currently on udfps attempting to authenticate.
     */
    public boolean isUdfpsFingerDown() {
        if (mUdfpsController == null)  {
            return false;
        }

        return mUdfpsController.isFingerDown();
    }

    /**
     * Whether the passed userId has enrolled face auth.
     */
    public boolean isFaceAuthEnrolled(int userId) {
        if (mFaceProps == null) {
            return false;
        }

        return mFaceEnrolledForUser.get(userId);
    }

    /**
     * Does the provided user have at least one optical udfps fingerprint enrolled?
     */
    public boolean isOpticalUdfpsEnrolled(int userId) {
        return isUdfpsEnrolled(userId)
                && mUdfpsProps != null
                && mUdfpsProps.get(0).sensorType == FingerprintSensorProperties.TYPE_UDFPS_OPTICAL;
    }

    /**
     * Whether the passed userId has enrolled UDFPS.
     */
    public boolean isUdfpsEnrolled(int userId) {
        if (mUdfpsController == null) {
            return false;
        }

        return mUdfpsEnrolledForUser.get(userId);
    }

    /**
     * Whether the passed userId has enrolled SFPS.
     */
    public boolean isSfpsEnrolled(int userId) {
        if (mSidefpsProps == null) {
            return false;
        }

        return mSfpsEnrolledForUser.get(userId);
    }

    /** If BiometricPrompt is currently being shown to the user. */
    public boolean isShowing() {
        return getCurrentDialog() != null;
    }

    /**
     * Whether the passed userId has enrolled at least one fingerprint.
     */
    public boolean isFingerprintEnrolled(int userId) {
        return mFpEnrolledForUser.getOrDefault(userId, false);
    }

    private void showDialog(SomeArgs args, boolean skipAnimation, boolean isRecreation) {
        mExecution.assertIsMainThread();

        mCurrentDialogArgs = args;

        final PromptInfo promptInfo = (PromptInfo) args.arg1;
        final int[] sensorIds = (int[]) args.arg3;

        // TODO(b/251476085): remove these unused parameters (replaced with SSOT elsewhere)
        final boolean credentialAllowed = (boolean) args.arg4;
        final boolean requireConfirmation = (boolean) args.arg5;

        final int userId = args.argi1;
        final String opPackageName = (String) args.arg6;
        final long operationId = args.argl1;
        final long requestId = args.argl2;

        cancelSecondaryDisplayToast();

        // Save the old dialog if it exists
        final AuthControllerUi oldDialog = getCurrentDialog();

        buildDialog(
                promptInfo,
                requireConfirmation,
                userId,
                sensorIds,
                opPackageName,
                skipAnimation,
                operationId,
                requestId,
                isRecreation);

        final AuthControllerUi newDialog = getCurrentDialog();
        if (newDialog == null) {
            Log.e(TAG, "Unsupported type configuration");
            return;
        }

        if (DEBUG) {
            Log.d(TAG, "userId: " + userId
                    + " oldDialog: " + oldDialog
                    + " newDialog: " + newDialog);
        }

        if (oldDialog != null) {
            // If somehow we're asked to show a dialog, the old one doesn't need to be animated
            // away. This can happen if the app cancels and re-starts auth during configuration
            // change. This is ugly because we also have to do things on onConfigurationChanged
            // here.
            oldDialog.dismiss(false /* animate */);
        }

        mReceiver = (IBiometricSysuiCallback) args.arg2;
        for (Callback cb : mCallbacks) {
            cb.onBiometricPromptShown(promptInfo);
        }

        updateSysUiStateShowingFlags(true);

        // TODO(b/353597496): We should check whether |allowBackgroundAuthentication| should be
        //  removed.
        if (!promptInfo.isAllowBackgroundAuthentication() && isOwnerInBackground()) {
            cancelIfOwnerIsNotInForeground();
        } else {
            WindowManager wm = getWindowManagerForUser(userId);
            if (wm != null) {
                mAuthControllerUiManager.show(wm);
                maybeShowSecondaryDisplayToast();
            } else {
                closeDialog(BiometricPrompt.DISMISSED_REASON_ERROR_NO_WM,
                        "unable to get WM instance for user");
            }
        }
    }

    private void updateSysUiStateShowingFlags(boolean showing) {
        if (!Flags.disableCtsOnBiometricPrompt()) {
            return;
        }
        if (mSysUiState != null) {
            mSysUiState
                    .setFlag(SYSUI_STATE_BIOMETRIC_PROMPT_SHOWING, showing)
                    .commitUpdate();
        }
    }

    private void maybeShowSecondaryDisplayToast() {
        // Don't show toast for external monitors
        if (shouldUseExternalDisplay()) {
            return;
        }

        int focusedDisplayId = mFocusedDisplayRepository.getFocusedDisplayId().getValue();
        if (focusedDisplayId != Display.DEFAULT_DISPLAY) {
            Display focusedDisplay = mDisplayManager.getDisplay(focusedDisplayId);
            if (focusedDisplay != null) {
                mSecondaryDisplayToast = Toast.makeText(
                        mContext.createDisplayContext(focusedDisplay),
                        R.string.biometric_dialog_secondary_display_toast,
                        Toast.LENGTH_LONG);
                mSecondaryDisplayToast.show();
            }
        }
    }

    private void cancelSecondaryDisplayToast() {
        mExecution.assertIsMainThread();

        if (mSecondaryDisplayToast != null) {
            mSecondaryDisplayToast.cancel();
            mSecondaryDisplayToast = null;
        }
    }

    @Nullable
    private WindowManager getWindowManagerForUser(int userId) {
        // When using a laptop, grab the current focused display
        if (shouldUseExternalDisplay()) {
            int focusedDisplayId = mFocusedDisplayRepository.getFocusedDisplayId().getValue();
            Display display = mDisplayManager.getDisplay(focusedDisplayId);
            if (display == null) {
                return mWindowManager;
            }
            return mWindowManagerProvider.getWindowManager(mContext.createDisplayContext(display));
        }

        if (!mUserManager.isVisibleBackgroundUsersSupported()) {
            return mWindowManager;
        }
        UserManager um = mContext.createContextAsUser(UserHandle.of(userId),
                0 /* flags */).getSystemService(UserManager.class);
        if (um == null) {
            Log.e(TAG, "unable to get UserManager for user=" + userId);
            return null;
        }
        if (!um.isUserVisible()) {
            // not visible user - use default window manager
            return mWindowManager;
        }
        int displayId = um.getMainDisplayIdAssignedToUser();
        if (displayId == INVALID_DISPLAY) {
            Log.e(TAG, "unable to get display assigned to user=" + userId);
            return null;
        }
        Display display = mDisplayManager.getDisplay(displayId);
        if (display == null) {
            Log.e(TAG, "unable to get Display for user=" + userId);
            return null;
        }
        return mWindowManagerProvider.getWindowManager(mContext.createDisplayContext(display));
    }

    private boolean shouldUseExternalDisplay() {
        return mContext.getPackageManager().hasSystemFeature(
                PackageManager.FEATURE_PC);
    }

    private int getCredentialType() {
        if (mCurrentDialogArgs == null) {
            return LockPatternUtils.CREDENTIAL_TYPE_NONE;
        }

        return mCurrentDialogArgs.argi2;
    }

    private void onDialogDismissed(@BiometricPrompt.DismissedReason int reason) {
        if (DEBUG) Log.d(TAG, "onDialogDismissed: " + reason);
        if (getCurrentDialog() == null) {
            Log.w(TAG, "Dialog already dismissed");
        }

        for (Callback cb : mCallbacks) {
            cb.onBiometricPromptDismissed(reason,
                    getCredentialType());
        }

        updateSysUiStateShowingFlags(false);

        mReceiver = null;
        mAuthControllerUiManager.reset();
    }

    @Override
    public void onConfigChanged(Configuration newConfig) {
        updateSensorLocations();

        // TODO(b/287311775): consider removing this to retain the UI cleanly vs re-creating
        if (getCurrentDialog() != null) {
            if (mCurrentDialogArgs != null) {
                showDialog(mCurrentDialogArgs, true /* skipAnimation */, true /* isRecreation */);
            }
        }
    }

    private void onOrientationChanged() {
        updateSensorLocations();
        mAuthControllerUiManager.onOrientationChanged();
    }

    protected void buildDialog(
            PromptInfo promptInfo,
            boolean requireConfirmation,
            int userId,
            int[] sensorIds,
            String opPackageName,
            boolean skipIntro,
            long operationId,
            long requestId,
            boolean isRecreation) {
        final AuthControllerUi.Config config = new AuthControllerUi.Config();
        config.mContext = mContext;
        config.mCallback = this;
        config.mPromptInfo = promptInfo;
        config.mRequireConfirmation = requireConfirmation;
        config.mUserId = userId;
        config.mOpPackageName = opPackageName;
        config.mSkipIntro = skipIntro;
        config.mOperationId = operationId;
        config.mRequestId = requestId;
        config.mSensorIds = sensorIds;
        config.mScaleProvider = this::getScaleFactor;
        if (isRecreation) {
            mAuthControllerUiManager.onConfigurationChanged(config, mFpProps, mFaceProps);
        } else {
            mAuthControllerUiManager.createAuthControllerUi(config, mFpProps, mFaceProps);
        }
    }

    @Override
    public void dump(@NonNull PrintWriter pw, @NonNull String[] args) {
        final AuthControllerUi dialog = getCurrentDialog();
        pw.println("  mCachedDisplayInfo=" + mCachedDisplayInfo);
        pw.println("  mScaleFactor=" + mScaleFactor);
        pw.println("  fingerprintSensorLocationInNaturalOrientation="
                + getFingerprintSensorLocationInNaturalOrientation());
        pw.println("  fingerprintSensorLocation=" + getFingerprintSensorLocation());
        pw.println("  udfpsBounds=" + mUdfpsBounds);
        pw.println("  allFingerprintAuthenticatorsRegistered="
                + mAllFingerprintAuthenticatorsRegistered);
        pw.println("  currentDialog=" + dialog);
        if (dialog != null) {
            dialog.dump(pw, args);
        }
    }

    /**
     * AuthController callback used to receive signal for when biometric authenticators are
     * registered.
     */
    public interface Callback {
        /**
         * Called when authenticators are registered. If authenticators are already
         * registered before this call, this callback will never be triggered.
         */
        default void onAllAuthenticatorsRegistered(@Modality int modality) {}

        /**
         * Called when enrollments have changed. This is called after boot and on changes to
         * enrollment.
         */
        default void onEnrollmentsChanged(@Modality int modality) {}

        /**
         * Called when enrollments have changed. This is called after boot and on changes to
         * enrollment.
         */
        default void onEnrollmentsChanged(
                @NonNull BiometricType biometricType,
                int userId,
                boolean hasEnrollments
        ) {}

        /**
         * Called when the biometric prompt starts showing.
         */
        default void onBiometricPromptShown() {}

        /**
         * Called when the biometric prompt starts showing.
         */
        default void onBiometricPromptShown(PromptInfo promptInfo) {
            onBiometricPromptShown();
        }

        /**
         * Called when the biometric prompt is no longer showing.
         */
        default void onBiometricPromptDismissed() {}

        /**
         * Called when the biometric prompt is no longer showing.
         */
        default void onBiometricPromptDismissed(@BiometricPrompt.DismissedReason int reason,
                int credentialType) {
            onBiometricPromptDismissed();
        }

        /**
         * Called when the location of the fingerprint sensor changes. The location in pixels can
         * change due to resolution changes.
         */
        default void onFingerprintLocationChanged() {}

        /**
         * Called when the location of the under display fingerprint sensor changes. The location in
         * pixels can change due to resolution changes.
         *
         * On devices with UDFPS, this is always called alongside
         * {@link #onFingerprintLocationChanged}.
         */
        default void onUdfpsLocationChanged(UdfpsOverlayParams udfpsOverlayParams) {}
    }
}
