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

package com.android.systemui.biometrics.prompt.ui;

import static android.hardware.biometrics.BiometricAuthenticator.TYPE_FACE;
import static android.hardware.biometrics.Flags.embeddedBpApi;
import static android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
import static android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;

import static com.android.internal.jank.InteractionJankMonitor.CUJ_BIOMETRIC_PROMPT_TRANSITION;
import static com.android.systemui.biometrics.shared.model.FaceSensorInfoKt.toFaceSensorInfo;
import static com.android.systemui.biometrics.shared.model.FingerprintSensorInfoKt.toFingerprintSensorInfo;

import android.animation.Animator;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.AlertDialog;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.PixelFormat;
import android.hardware.biometrics.BiometricAuthenticator.Modality;
import android.hardware.biometrics.BiometricConstants;
import android.hardware.biometrics.BiometricPrompt;
import android.hardware.biometrics.BiometricPromptStyleSpec;
import android.hardware.display.DisplayManager;
import android.hardware.face.FaceSensorPropertiesInternal;
import android.hardware.fingerprint.FingerprintSensorPropertiesInternal;
import android.os.Binder;
import android.os.IBinder;
import android.os.UserManager;
import android.util.Log;
import android.view.Display;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.Surface;
import android.view.SurfaceControlViewHost;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewPropertyAnimator;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.animation.Interpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import androidx.compose.ui.platform.ComposeView;
import androidx.constraintlayout.widget.ConstraintLayout;

import com.android.app.animation.Interpolators;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.jank.InteractionJankMonitor;
import com.android.internal.widget.LockPatternUtils;
import com.android.internal.widget.LockPatternView;
import com.android.systemui.biometrics.AuthPanelController;
import com.android.systemui.biometrics.Utils;
import com.android.systemui.biometrics.domain.interactor.PromptSelectorInteractor;
import com.android.systemui.biometrics.plugins.AuthContextPlugins;
import com.android.systemui.biometrics.shared.model.BiometricModalities;
import com.android.systemui.biometrics.shared.model.FaceSensorInfo;
import com.android.systemui.biometrics.shared.model.FingerprintSensorInfo;
import com.android.systemui.biometrics.shared.model.PromptKind;
import com.android.systemui.biometrics.ui.CredentialView;
import com.android.systemui.biometrics.ui.binder.BiometricViewBinder;
import com.android.systemui.biometrics.ui.binder.BiometricViewSizeBinder;
import com.android.systemui.biometrics.ui.binder.CredentialViewBinder;
import com.android.systemui.biometrics.ui.binder.EmbeddedSurfaceViewBinder;
import com.android.systemui.biometrics.ui.binder.Spaghetti;
import com.android.systemui.biometrics.ui.viewmodel.CredentialViewModel;
import com.android.systemui.biometrics.ui.viewmodel.PromptFallbackViewModel;
import com.android.systemui.biometrics.ui.viewmodel.PromptViewModel;
import com.android.systemui.compose.ComposeInitializer;
import com.android.systemui.dagger.qualifiers.Application;
import com.android.systemui.dagger.qualifiers.Background;
import com.android.systemui.keyguard.WakefulnessLifecycle;
import com.android.systemui.res.R;
import com.android.systemui.statusbar.VibratorHelper;
import com.android.systemui.util.concurrency.DelayableExecutor;
import com.android.systemui.utils.windowmanager.WindowManagerUtils;

import com.google.android.msdl.domain.MSDLPlayer;

import dagger.assisted.Assisted;
import dagger.assisted.AssistedFactory;
import dagger.assisted.AssistedInject;

import kotlinx.coroutines.CoroutineScope;

import java.io.PrintWriter;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import javax.inject.Provider;

/**
 * Top level container/controller for the BiometricPrompt UI.
 *
 * @deprecated TODO(b/287311775): remove and merge view/layouts into new prompt.
 */
@Deprecated
public class AuthContainerView extends LinearLayout
        implements WakefulnessLifecycle.Observer, CredentialView.Host, AuthControllerUi {

    private static final String TAG = "AuthContainerView";

    private static final int ANIMATION_DURATION_SHOW_MS = 250;
    private static final int ANIMATION_DURATION_AWAY_MS = 350;
    private static final int ANIMATION_DURATION_EMBEDDED_AWAY_MS = 150;
    private static final long SURFACE_PACKAGE_WAIT_TIMEOUT_MS = 150L;
    private static final long SURFACE_PACKAGE_WAIT_TIMEOUT_DESKTOP_MS = 500L;

    private static final int STATE_UNKNOWN = 0;
    private static final int STATE_ANIMATING_IN = 1;
    private static final int STATE_PENDING_DISMISS = 2;
    private static final int STATE_SHOWING = 3;
    private static final int STATE_ANIMATING_OUT = 4;
    private static final int STATE_GONE = 5;

    private static final float BACKGROUND_DIM_AMOUNT = 0.5f;

    /** Shows biometric prompt dialog animation. */
    private static final String SHOW = "show";
    /** Dismiss biometric prompt dialog animation.  */
    private static final String DISMISS = "dismiss";
    /** Transit biometric prompt dialog to pin, password, pattern credential panel. */
    private static final String TRANSIT = "transit";

    @Retention(RetentionPolicy.SOURCE)
    @IntDef({STATE_UNKNOWN, STATE_ANIMATING_IN, STATE_PENDING_DISMISS, STATE_SHOWING,
            STATE_ANIMATING_OUT, STATE_GONE})
    private @interface ContainerState {}

    private final Config mConfig;
    private final int mEffectiveUserId;
    private final IBinder mWindowToken = new Binder();
    private final WindowManager mWindowManager;
    @Nullable private final AuthContextPlugins mAuthContextPlugins;
    private final Interpolator mLinearOutSlowIn;
    private final LockPatternUtils mLockPatternUtils;
    private final WakefulnessLifecycle mWakefulnessLifecycle;
    private final InteractionJankMonitor mInteractionJankMonitor;
    private final CoroutineScope mApplicationCoroutineScope;

    // TODO(b/287311775): these should be migrated out once ready
    private final @NonNull Provider<PromptSelectorInteractor> mPromptSelectorInteractorProvider;
    // TODO(b/287311775): these should be migrated out of the view
    private final CredentialViewModel.Factory mCredentialViewModelFactory;
    private final PromptViewModel mPromptViewModel;

    @VisibleForTesting final BiometricCallback mBiometricCallback;

    @Nullable private Spaghetti mBiometricView;
    @Nullable private View mCredentialView;
    private final SurfaceView mSurfaceView;
    private final AuthPanelController mPanelController;
    private final ViewGroup mLayout;
    private final ImageView mBackgroundView;
    private final View mPanelView;
    private final float mTranslationY;
    @VisibleForTesting @ContainerState int mContainerState = STATE_UNKNOWN;
    private final Set<Integer> mFailedModalities = new HashSet<Integer>();
    private final OnBackInvokedCallback mBackCallback = this::onBackInvoked;
    private final PromptFallbackViewModel.Factory mFallbackViewModelFactory;

    private final MSDLPlayer mMSDLPlayer;

    // Non-null only if the dialog is in the act of dismissing and has not sent the reason yet.
    @Nullable @BiometricPrompt.DismissedReason private Integer mPendingCallbackReason;
    // HAT received from LockSettingsService when credential is verified.
    @Nullable private byte[] mCredentialAttestation;
    private int mLastReportedWidth = -1;
    private int mLastReportedHeight = -1;
    private boolean mEnterAnimationStarted = false;

    @VisibleForTesting
    final class BiometricCallback implements Spaghetti.Callback {
        @Override
        public void onAuthenticated() {
            animateAway(BiometricPrompt.DISMISSED_REASON_BIOMETRIC_CONFIRM_NOT_REQUIRED);
        }

        @Override
        public void onUserCanceled() {
            sendEarlyUserCanceled();
            animateAway(BiometricPrompt.DISMISSED_REASON_USER_CANCEL);
        }

        @Override
        public void onButtonNegative() {
            animateAway(BiometricPrompt.DISMISSED_REASON_NEGATIVE);
        }

        @Override
        public void onButtonTryAgain() {
            mFailedModalities.clear();
            mConfig.mCallback.onTryAgainPressed(getRequestId());
        }

        @Override
        public void onContentViewMoreOptionsButtonPressed() {
            animateAway(BiometricPrompt.DISMISSED_REASON_CONTENT_VIEW_MORE_OPTIONS);
        }

        @Override
        public void onError() {
            animateAway(BiometricPrompt.DISMISSED_REASON_ERROR);
        }

        @Override
        public void onUseDeviceCredential() {
            mConfig.mCallback.onDeviceCredentialPressed(getRequestId());
        }

        @Override
        public void onPauseAuthentication() {
            mConfig.mCallback.onPauseAuthentication(getRequestId());
        }

        @Override
        public void onResumeAuthentication() {
            mConfig.mCallback.onResumeAuthentication(getRequestId());
        }

        @Override
        public void onStartDelayedFingerprintSensor() {
            mConfig.mCallback.onStartFingerprintNow(getRequestId());
        }

        @Override
        public void onAuthenticatedAndConfirmed() {
            animateAway(BiometricPrompt.DISMISSED_REASON_BIOMETRIC_CONFIRMED);
        }

        @Override
        public void onFallbackOptionPressed(int optionIndex) {
            animateAway(BiometricPrompt.DISMISSED_REASON_FALLBACK_OPTION_BASE + optionIndex);
        }

        @Override
        public void onTappedOutside() {
            if (embeddedBpApi() && mConfig.mPromptInfo.isEmbeddedPrompt()) {
                mConfig.mCallback.onSystemEvent(
                        BiometricConstants.BIOMETRIC_SYSTEM_EVENT_TAPOUT, getRequestId());
            }
        }
    }

    @Override
    public void onCredentialMatched(@NonNull byte[] attestation, boolean isCredentialAllowed) {
        mCredentialAttestation = attestation;
        if (isCredentialAllowed) {
            animateAway(BiometricPrompt.DISMISSED_REASON_CREDENTIAL_CONFIRMED);
        } else {
            mPromptSelectorInteractorProvider.get().onSwitchToAuth();
            mConfig.mCallback.onResumeAuthentication(getRequestId());
        }
    }

    @Override
    public void onCredentialAborted() {
        sendEarlyUserCanceled();
        animateAway(BiometricPrompt.DISMISSED_REASON_USER_CANCEL);
    }

    @Override
    public void onCredentialAttemptsRemaining(int remaining, @NonNull String messageBody) {
        // Only show dialog if <=1 attempts are left before wiping.
        if (remaining == 1) {
            showLastAttemptBeforeWipeDialog(messageBody);
        } else if (remaining <= 0) {
            showNowWipingDialog(messageBody);
        }
    }

    private void showLastAttemptBeforeWipeDialog(@NonNull String messageBody) {
        final AlertDialog alertDialog = new AlertDialog.Builder(mContext)
                .setTitle(R.string.biometric_dialog_last_attempt_before_wipe_dialog_title)
                .setMessage(messageBody)
                .setPositiveButton(android.R.string.ok, null)
                .create();
        alertDialog.getWindow().setType(WindowManager.LayoutParams.TYPE_KEYGUARD_DIALOG);
        alertDialog.show();
    }

    private void showNowWipingDialog(@NonNull String messageBody) {
        final AlertDialog alertDialog = new AlertDialog.Builder(mContext)
                .setMessage(messageBody)
                .setPositiveButton(
                        com.android.settingslib.R.string.failed_attempts_now_wiping_dialog_dismiss,
                        null /* OnClickListener */)
                .setOnDismissListener(
                        dialog -> animateAway(BiometricPrompt.DISMISSED_REASON_ERROR))
                .create();
        alertDialog.getWindow().setType(WindowManager.LayoutParams.TYPE_KEYGUARD_DIALOG);
        alertDialog.show();
    }

    // TODO(b/251476085): remove Config and further decompose these properties out of view classes
    @AssistedInject
    AuthContainerView(
            @Assisted @NonNull Config config,
            @Application @NonNull CoroutineScope applicationCoroutineScope,
            @Assisted("fpProps") @Nullable List<FingerprintSensorPropertiesInternal> fpProps,
            @Assisted("faceProps") @Nullable List<FaceSensorPropertiesInternal> faceProps,
            @NonNull WakefulnessLifecycle wakefulnessLifecycle,
            @NonNull UserManager userManager,
            @NonNull Optional<AuthContextPlugins> authContextPlugins,
            @NonNull LockPatternUtils lockPatternUtils,
            @NonNull InteractionJankMonitor jankMonitor,
            @NonNull Provider<PromptSelectorInteractor> promptSelectorInteractorProvider,
            @Assisted @NonNull PromptViewModel promptViewModel,
            @NonNull CredentialViewModel.Factory credentialViewModelFactory,
            @NonNull @Background DelayableExecutor bgExecutor,
            @NonNull VibratorHelper vibratorHelper,
            @NonNull MSDLPlayer msdlPlayer,
            @NonNull PromptFallbackViewModel.Factory fallbackViewModelFactory) {
        super(config.mContext);

        mConfig = config;
        mLockPatternUtils = lockPatternUtils;
        mEffectiveUserId = userManager.getCredentialOwnerProfile(mConfig.mUserId);
        mWindowManager = WindowManagerUtils.getWindowManager(getContext());
        mAuthContextPlugins = authContextPlugins.orElse(null);
        mWakefulnessLifecycle = wakefulnessLifecycle;
        mApplicationCoroutineScope = applicationCoroutineScope;

        mPromptViewModel = promptViewModel;
        mFallbackViewModelFactory = fallbackViewModelFactory;
        mTranslationY = getResources()
                .getDimension(R.dimen.biometric_dialog_animation_translation_offset);
        mLinearOutSlowIn = Interpolators.LINEAR_OUT_SLOW_IN;
        mBiometricCallback = new BiometricCallback();
        mMSDLPlayer = msdlPlayer;

        final FingerprintSensorPropertiesInternal fingerprintSensorProperties =
                Utils.findFirstSensorProperties(fpProps, mConfig.mSensorIds);
        final FingerprintSensorInfo fingerprintSensorInfo = fingerprintSensorProperties != null
                ? toFingerprintSensorInfo(fingerprintSensorProperties) : null;

        final FaceSensorPropertiesInternal faceSensorProperties =
                Utils.findFirstSensorProperties(faceProps, mConfig.mSensorIds);
        final FaceSensorInfo faceSensorInfo = faceSensorProperties != null
                ? toFaceSensorInfo(faceSensorProperties) : null;

        final BiometricModalities biometricModalities = new BiometricModalities(
                fingerprintSensorInfo, faceSensorInfo);

        final boolean isLandscape = mContext.getResources().getConfiguration().orientation
                == Configuration.ORIENTATION_LANDSCAPE;
        mPromptSelectorInteractorProvider = promptSelectorInteractorProvider;
        // If the intro (animation) is being skipped, don't reset the prompt
        mPromptSelectorInteractorProvider.get().setPrompt(mConfig.mPromptInfo, mConfig.mUserId,
                getRequestId(), biometricModalities, mConfig.mOperationId, mConfig.mOpPackageName,
                false /*onSwitchToCredential*/, isLandscape, !mConfig.mSkipIntro);

        final LayoutInflater layoutInflater = LayoutInflater.from(mContext);
        final PromptKind kind = mPromptViewModel.getPromptKind().getValue();
        if (kind.isTwoPaneLandscapeBiometric()) {
            mLayout = (ConstraintLayout) layoutInflater.inflate(
                    R.layout.biometric_prompt_two_pane_layout, this, false /* attachToRoot */);
        } else {
            mLayout = (ConstraintLayout) layoutInflater.inflate(
                    R.layout.biometric_prompt_one_pane_layout, this, false /* attachToRoot */);
        }

        // Setting visibility here to avoid unflagged layout changes
        mLayout.findViewById(R.id.auth_screen).setVisibility(View.GONE);
        if (embeddedBpApi() && mConfig.mPromptInfo.isDelayedAuthEnabled()) {
            mLayout.findViewById(R.id.scrollView).setVisibility(View.GONE);
        }
        mLayout.setVisibility(View.INVISIBLE);

        addView(mLayout);
        mBackgroundView = mLayout.findViewById(R.id.background);

        mPanelView = mLayout.findViewById(R.id.panel);
        mSurfaceView = mLayout.findViewById(R.id.surface_view);
        mSurfaceView.setVisibility(View.GONE);

        mPanelController = new AuthPanelController(mContext, mPanelView);

        mInteractionJankMonitor = jankMonitor;
        mCredentialViewModelFactory = credentialViewModelFactory;

        showPrompt(promptViewModel, vibratorHelper);

        // TODO: De-dupe the logic with AuthCredentialPasswordView
        setOnKeyListener((v, keyCode, event) -> {
            if (keyCode != KeyEvent.KEYCODE_BACK) {
                return false;
            }
            if (event.getAction() == KeyEvent.ACTION_UP) {
                onBackInvoked();
            }
            return true;
        });

        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setFilterTouchesWhenObscured(true);
        setAccessibilityDataSensitive(View.ACCESSIBILITY_DATA_SENSITIVE_YES);
        requestFocus();
    }

    private void showPrompt(@NonNull PromptViewModel viewModel,
            @NonNull VibratorHelper vibratorHelper) {
        addBiometricView(viewModel, vibratorHelper);
        addCredentialView(false, false);
    }

    private void addBiometricView(@NonNull PromptViewModel viewModel,
            @NonNull VibratorHelper vibratorHelper) {
        mBiometricView = BiometricViewBinder.bind(mLayout, viewModel,
                // TODO(b/201510778): This uses the wrong timeout in some cases
                getJankListener(mLayout, TRANSIT,
                        BiometricViewSizeBinder.ANIMATE_MEDIUM_TO_LARGE_DURATION_MS),
                mBackgroundView, mBiometricCallback, mApplicationCoroutineScope,
                vibratorHelper, mMSDLPlayer, mFallbackViewModelFactory);
    }

    @VisibleForTesting
    public void onBackInvoked() {
        if (embeddedBpApi() && mConfig.mPromptInfo.isEmbeddedPrompt()) {
            mConfig.mCallback.onSystemEvent(
                    BiometricConstants.BIOMETRIC_SYSTEM_EVENT_BACK_PRESSED, getRequestId());
            animateAway(BiometricPrompt.DISMISSED_REASON_ON_BACK_INVOKED);
        } else {
            sendEarlyUserCanceled();
            animateAway(BiometricPrompt.DISMISSED_REASON_USER_CANCEL);
        }
    }

    void sendEarlyUserCanceled() {
        mConfig.mCallback.onSystemEvent(
                BiometricConstants.BIOMETRIC_SYSTEM_EVENT_EARLY_USER_CANCEL, getRequestId());
    }

    @Override
    public boolean isAllowDeviceCredentials() {
        return Utils.isDeviceCredentialAllowed(mConfig.mPromptInfo);
    }

    /**
     * Adds the credential view. When going from biometric to credential view, the biometric
     * view starts the panel expansion animation. If the credential view is being shown first,
     * it should own the panel expansion.
     * @param animatePanel if the credential view needs to own the panel expansion animation
     */
    private void addCredentialView(boolean animatePanel, boolean animateContents) {
        // Ensure we don't use the large screen compose path on Wear or Automotive OS devices
        final PackageManager pm = mContext.getPackageManager();
        final boolean isWatchOrCar = pm.hasSystemFeature(PackageManager.FEATURE_WATCH)
                || pm.hasSystemFeature(PackageManager.FEATURE_AUTOMOTIVE);
        if (!isWatchOrCar) {
            ComposeView credentialView = mLayout.findViewById(R.id.compose_credential_view);
            mCredentialView = credentialView;
            CredentialViewBinder.bindCompose(credentialView, mCredentialViewModelFactory,
                    this, mBiometricCallback);
        } else {
            final LayoutInflater factory = LayoutInflater.from(mContext);

            PromptKind credentialType = Utils.getCredentialType(mLockPatternUtils,
                    mEffectiveUserId);
            final int layoutResourceId;
            if (credentialType instanceof PromptKind.Pattern) {
                layoutResourceId = R.layout.auth_credential_pattern_view;
            } else if (credentialType instanceof PromptKind.Pin) {
                layoutResourceId = R.layout.auth_credential_pin_view;
            } else if (credentialType instanceof PromptKind.Password) {
                layoutResourceId = R.layout.auth_credential_password_view;
            } else {
                throw new IllegalStateException("Unknown credential type: " + credentialType);
            }
            // TODO(b/288175645): Once AuthContainerView is removed, set 0dp in credential view xml
            //  files with the corresponding left/right or top/bottom constraints being set to
            //  "parent".
            final FrameLayout credentialView = mLayout.findViewById(R.id.credential_view);
            mCredentialView = factory.inflate(layoutResourceId, credentialView, false);
            final CredentialViewModel vm = mCredentialViewModelFactory.create();
            ((CredentialView) mCredentialView).init(vm, this, mPanelController, false,
                    mBiometricCallback, mAuthContextPlugins);
            if (credentialType instanceof PromptKind.Pattern) {
                LockPatternView lockPatternView = mCredentialView.findViewById(R.id.lockPattern);
                lockPatternView.setLockPatternSize(
                        mLockPatternUtils.getLockPatternSize(mConfig.mUserId));
            }
            credentialView.addView(mCredentialView);
        }
    }

    /** Removes the credential view from the biometric prompt */
    private void removeCredentialView() {
        mLayout.removeView(mCredentialView);
        mCredentialView = null;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        mPanelController.setContainerDimensions(getMeasuredWidth(), getMeasuredHeight());

        int width = getMeasuredWidth();
        int height = getMeasuredHeight();
        if (width != mLastReportedWidth || height != mLastReportedHeight) {
            mLastReportedWidth = width;
            mLastReportedHeight = height;

            mPromptViewModel.setMeasuredDimensions(width, height);
            reportStyle(mPromptViewModel.getStyleSpec());
        }
    }

    public void onOrientationChanged() {
    }

    /**
     * Transitions the prompt from the active authentication to state to the collapsed prompt in
     * the paused authentication state.
     */
    public void pauseAuthentication() {
        mContext.getMainExecutor().execute(() -> {
            mPromptViewModel.pauseAuthentication();
            mSurfaceView.setAlpha(getAlpha());
            if (embeddedBpApi() && !mConfig.mPromptInfo.isEmbeddedPrompt()) {
                View scrollView = mLayout.findViewById(R.id.scrollView);
                if (scrollView != null) {
                    scrollView.setVisibility(View.GONE);
                }
            }
            if (embeddedBpApi() && mConfig.mPromptInfo.isEmbeddedPrompt()) {
                final boolean isDesktop = mContext.getPackageManager()
                        .hasSystemFeature(PackageManager.FEATURE_PC);
                if (isDesktop && mContainerState == STATE_ANIMATING_IN && !mEnterAnimationStarted) {
                    startEnterAnimation();
                }
            }
        });
    }

    /**
     * Transitions the prompt from the paused authentication state to the active authentication
     * state.
     */
    public void resumeAuthentication() {
        mContext.getMainExecutor().execute(() -> {
            mPromptViewModel.resumeAuthentication();
            mSurfaceView.setAlpha(getAlpha());
            if (embeddedBpApi() && !mConfig.mPromptInfo.isEmbeddedPrompt()) {
                View scrollView = mLayout.findViewById(R.id.scrollView);
                if (scrollView != null) {
                    scrollView.setVisibility(View.VISIBLE);
                }
            }
        });
    }

    /**
     * Sets whether the prompt should delay authentication when initially launched.
     * @param isDelayed whether the prompt should delay authentication when initially launched
     */
    public void setIsAuthenticationDelayed(boolean isDelayed) {
        mContext.getMainExecutor().execute(() -> {
            mPromptViewModel.setIsAuthenticationDelayed(isDelayed);
            mSurfaceView.setAlpha(getAlpha());
            if (embeddedBpApi() && isDelayed && !mConfig.mPromptInfo.isEmbeddedPrompt()) {
                View scrollView = mLayout.findViewById(R.id.scrollView);
                if (scrollView != null) {
                    scrollView.setVisibility(View.GONE);
                }
            }
        });
    }

    /**
     * Called when the surface package is available.
     * @param surfacePackage surface package provided by the client
     * @param width width of the surface view
     * @param height height of the surface view
     */
    public void onSurfacePackageAvailable(@Nullable SurfaceControlViewHost.SurfacePackage surfacePackage,
            int width, int height) {
        mPromptViewModel.onSurfacePackageAvailable(surfacePackage, width, height);
        if (mContainerState == STATE_ANIMATING_IN && !mEnterAnimationStarted) {
            startEnterAnimation();
        }
    }

    /**
     * Called when the next translation offset is updated.
     * @param offset the new next translation offset
     */
    public void onNextTranslationOffsetUpdated(int offset) {
        mConfig.mPromptInfo.setNextTranslationOffset(offset);
    }

    @Override
    public void onAttachedToWindow() {
        ComposeInitializer.INSTANCE.onAttachedToWindow(this);

        super.onAttachedToWindow();

        boolean isEmbedded = mConfig.mPromptInfo.isEmbeddedPrompt();
        mPanelController.setIsEmbedded(isEmbedded);

        if (embeddedBpApi() && isEmbedded) {
            // Reserve layout bounds for the SurfaceView, but keep invisible until the
            // SurfacePackage arrives
            mSurfaceView.setVisibility(View.INVISIBLE);
            mSurfaceView.setAlpha(0f);
            EmbeddedSurfaceViewBinder.bind(
                    mLayout,
                    mSurfaceView,
                    mPromptViewModel,
                    (hostToken, width, height) -> {
                        mConfig.mCallback.onHostTokenAvailable(
                                getRequestId(),
                                mContext.getDisplayId(),
                                hostToken,
                                width,
                                height
                        );
                    }
            );
        }

        final WindowInsetsController insetsController = getWindowInsetsController();
        if (insetsController != null) {
            if ((getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                    != Configuration.UI_MODE_NIGHT_YES) {
                insetsController.setSystemBarsAppearance(
                        APPEARANCE_LIGHT_NAVIGATION_BARS, APPEARANCE_LIGHT_NAVIGATION_BARS);
            }
        }

        if (mContainerState == STATE_ANIMATING_OUT) {
            return;
        }

        mWakefulnessLifecycle.addObserver(this);
        if (mConfig.mSkipIntro) {
            mContainerState = STATE_SHOWING;
            onDialogAnimatedIn();
        } else {
            mContainerState = STATE_ANIMATING_IN;
            setAlpha(0f);
            if (mSurfaceView != null) {
                mSurfaceView.setAlpha(0f);
            }
            if (embeddedBpApi() && isEmbedded) {
                // Wait for onSurfacePackageAvailable before starting entrance animation,
                // or fallback after a timeout if the package is not available.
                final boolean isDesktop = mContext.getPackageManager()
                        .hasSystemFeature(PackageManager.FEATURE_PC);
                final long timeout = isDesktop
                        ? SURFACE_PACKAGE_WAIT_TIMEOUT_DESKTOP_MS
                        : SURFACE_PACKAGE_WAIT_TIMEOUT_MS;
                postDelayed(() -> {
                    if (mContainerState == STATE_ANIMATING_IN && !mEnterAnimationStarted) {
                        startEnterAnimation();
                    }
                }, timeout);
            } else {
                startEnterAnimation();
            }
        }
        OnBackInvokedDispatcher dispatcher = findOnBackInvokedDispatcher();
        if (dispatcher != null) {
            dispatcher.registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, mBackCallback);
        }
    }

    private void startEnterAnimation() {
        if (mEnterAnimationStarted || mContainerState != STATE_ANIMATING_IN) {
            return;
        }
        mEnterAnimationStarted = true;
        float previousTranslationOffset =
                mConfig.mPromptInfo.getPreviousTranslationOffset();
        final boolean isLandscape = mContext.getResources().getConfiguration().orientation
                == Configuration.ORIENTATION_LANDSCAPE;
        float translationOffset =
                (previousTranslationOffset != -1 && !isLandscape)
                        ? previousTranslationOffset
                        : mTranslationY;
        setY(translationOffset);
        setAlpha(0f);
        if (mSurfaceView != null) {
            mSurfaceView.setAlpha(0f);
        }
        final long animateDuration =
                mConfig.mSkipAnimation ? 0 : ANIMATION_DURATION_SHOW_MS;
        postOnAnimation(() -> {
            animate()
                    .alpha(1f)
                    .translationY(0)
                    .setDuration(animateDuration)
                    .setInterpolator(mLinearOutSlowIn)
                    .setListener(getJankListener(this, SHOW, animateDuration))
                    .setUpdateListener(animation -> {
                        if (mSurfaceView != null) {
                            mSurfaceView.setAlpha(getAlpha());
                        }
                        final boolean isDesktop = mContext.getPackageManager()
                                .hasSystemFeature(PackageManager.FEATURE_PC);
                        final boolean shouldDim = !(embeddedBpApi()
                                && mConfig.mPromptInfo.isEmbeddedPrompt()
                                && !isDesktop);
                        if (shouldDim && mWindowManager != null && getViewRootImpl() != null) {
                            final WindowManager.LayoutParams lp =
                                    getViewRootImpl().mWindowAttributes;
                            lp.dimAmount = getAlpha() * BACKGROUND_DIM_AMOUNT;
                            mWindowManager.updateViewLayout(this, lp);
                        }
                    })
                    .withEndAction(this::onDialogAnimatedIn)
                    .start();
        });
    }

    private Animator.AnimatorListener getJankListener(View v, String type, long timeout) {
        return new Animator.AnimatorListener() {
            @Override
            public void onAnimationStart(@androidx.annotation.NonNull Animator animation) {
                if (!v.isAttachedToWindow()) {
                    Log.w(TAG, "Un-attached view should not begin Jank trace.");
                    return;
                }
                mInteractionJankMonitor.begin(InteractionJankMonitor.Configuration.Builder.withView(
                        CUJ_BIOMETRIC_PROMPT_TRANSITION, v).setTag(type).setTimeout(timeout));
            }

            @Override
            public void onAnimationEnd(@androidx.annotation.NonNull Animator animation) {
                if (!v.isAttachedToWindow()) {
                    Log.w(TAG, "Un-attached view should not end Jank trace.");
                    return;
                }
                mInteractionJankMonitor.end(CUJ_BIOMETRIC_PROMPT_TRANSITION);
            }

            @Override
            public void onAnimationCancel(@androidx.annotation.NonNull Animator animation) {
                if (!v.isAttachedToWindow()) {
                    Log.w(TAG, "Un-attached view should not cancel Jank trace.");
                    return;
                }
                mInteractionJankMonitor.cancel(CUJ_BIOMETRIC_PROMPT_TRANSITION);
            }

            @Override
            public void onAnimationRepeat(@androidx.annotation.NonNull Animator animation) {
                // no-op
            }
        };
    }

    @Override
    public void onDetachedFromWindow() {
        OnBackInvokedDispatcher dispatcher = findOnBackInvokedDispatcher();
        if (dispatcher != null) {
            findOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(mBackCallback);
        }
        super.onDetachedFromWindow();
        ComposeInitializer.INSTANCE.onDetachedFromWindow(this);
        mWakefulnessLifecycle.removeObserver(this);
    }

    @Override
    public void onStartedGoingToSleep() {
        animateAway(BiometricPrompt.DISMISSED_REASON_USER_CANCEL);
    }

    @Override
    public void show(WindowManager wm) {
        final boolean isDesktop =
                mContext.getPackageManager().hasSystemFeature(PackageManager.FEATURE_PC);
        wm.addView(this, getLayoutParams(mWindowToken, mConfig.mPromptInfo.getTitle(),
                mPromptViewModel.getPromptKind().getValue().isCredential(),
                mConfig.mPromptInfo.isEmbeddedPrompt(), isDesktop));
    }

    private void forceExecuteAnimatedIn() {
        if (mContainerState == STATE_ANIMATING_IN) {
            //clear all animators
            if (mCredentialView != null && mCredentialView.isAttachedToWindow()) {
                mCredentialView.animate().cancel();
            }
            mPanelView.animate().cancel();
            mBiometricView.cancelAnimation();
            animate().cancel();
            onDialogAnimatedIn();
        }
    }

    @Override
    public void dismiss(boolean animate) {
        if (animate) {
            animateAway(false /* sendReason */, 0 /* reason */);
        } else {
            forceExecuteAnimatedIn();
            removeWindowIfAttached();
        }
    }

    @Override
    public void onAuthenticationSucceeded(@Modality int modality) {
        if (mBiometricView != null) {
            mBiometricView.onAuthenticationSucceeded(modality);
        } else {
            Log.e(TAG, "onAuthenticationSucceeded(): mBiometricView is null");
        }
    }

    @Override
    public void onAuthenticationFailed(@Modality int modality, String failureReason) {
        if (mBiometricView != null) {
            mFailedModalities.add(modality);
            mBiometricView.onAuthenticationFailed(modality, failureReason);
        } else {
            Log.e(TAG, "onAuthenticationFailed(): mBiometricView is null");
        }
    }

    @Override
    public void onHelp(@Modality int modality, String help) {
        if (mBiometricView != null) {
            mBiometricView.onHelp(modality, help);
        } else {
            Log.e(TAG, "onHelp(): mBiometricView is null");
        }
    }

    @Override
    public void onError(@Modality int modality, String error) {
        if (mBiometricView != null) {
            mBiometricView.onError(modality, error);
        } else {
            Log.e(TAG, "onError(): mBiometricView is null");
        }
    }

    @Override
    public void onPointerDown() {
        if (mBiometricView != null) {
            if (mFailedModalities.contains(TYPE_FACE)) {
                Log.d(TAG, "retrying failed modalities (pointer down)");
                mFailedModalities.remove(TYPE_FACE);
                mBiometricCallback.onButtonTryAgain();
            }
        } else {
            Log.e(TAG, "onPointerDown(): mBiometricView is null");
        }
    }

    @Override
    public String getOpPackageName() {
        return mConfig.mOpPackageName;
    }

    @Override
    public String getClassNameIfItIsConfirmDeviceCredentialActivity() {
        return  mConfig.mPromptInfo.getClassNameIfItIsConfirmDeviceCredentialActivity();
    }

    @Override
    public long getRequestId() {
        return mConfig.mRequestId;
    }

    @Override
    public void animateToCredentialUI(boolean isError) {
        if (mBiometricView != null) {
            mBiometricView.startTransitionToCredentialUI(isError);
        } else {
            Log.e(TAG, "animateToCredentialUI(): mBiometricView is null");
        }
    }

    void animateAway(@BiometricPrompt.DismissedReason int reason) {
        animateAway(true /* sendReason */, reason);
    }

    private void animateAway(boolean sendReason, @BiometricPrompt.DismissedReason int reason) {
        if (mContainerState == STATE_ANIMATING_IN) {
            Log.w(TAG, "startDismiss(): waiting for onDialogAnimatedIn");
            mContainerState = STATE_PENDING_DISMISS;
            return;
        }

        if (mContainerState == STATE_ANIMATING_OUT) {
            Log.w(TAG, "Already dismissing, sendReason: " + sendReason + " reason: " + reason);
            return;
        }
        mContainerState = STATE_ANIMATING_OUT;

        // Request hiding soft-keyboard before animating away credential UI, in case IME insets
        // animation get delayed by dismissing animation.
        if (isAttachedToWindow() && getRootWindowInsets().isVisible(WindowInsets.Type.ime())) {
            getWindowInsetsController().hide(WindowInsets.Type.ime());
        }

        if (sendReason) {
            mPendingCallbackReason = reason;
        } else {
            mPendingCallbackReason = null;
        }

        final Runnable endActionRunnable = () -> {
            setVisibility(View.INVISIBLE);
                // TODO(b/288175645): resetPrompt calls should be lifecycle aware
                mPromptSelectorInteractorProvider.get().resetPrompt(getRequestId());
            removeWindowIfAttached();
        };

        boolean isEmbeddedPrompt = embeddedBpApi() && mConfig.mPromptInfo.isEmbeddedPrompt();

        final long animateDuration;
        if (mConfig.mSkipAnimation) {
            animateDuration = 0;
        } else if (isEmbeddedPrompt) {
            animateDuration = ANIMATION_DURATION_EMBEDDED_AWAY_MS;
        } else {
            animateDuration = ANIMATION_DURATION_AWAY_MS;
        }

        float nextTranslationOffset = mConfig.mPromptInfo.getNextTranslationOffset();
        postOnAnimation(() -> {
            final ViewPropertyAnimator animator = animate().alpha(0f);
            final boolean isLandscape = mContext.getResources().getConfiguration().orientation
                    == Configuration.ORIENTATION_LANDSCAPE;
            final boolean isLargeScreen = mContext.getResources().getConfiguration()
                    .smallestScreenWidthDp >= 600;
            final boolean isTwoPaneLandscape = !isLargeScreen && isLandscape;
            if (embeddedBpApi() && isEmbeddedPrompt && nextTranslationOffset != -1) {
                if (isTwoPaneLandscape) {
                    float promptWidth = mSurfaceView.getWidth();
                    if (promptWidth > nextTranslationOffset) {
                        int screenWidthPx = mContext.getResources().getDisplayMetrics().widthPixels;
                        int displayId = mConfig.mPromptInfo.getDisplayId();
                        DisplayManager dm = mContext.getSystemService(DisplayManager.class);
                        Display display = dm != null ? dm.getDisplay(displayId) : null;
                        int rotation = display != null ? display.getRotation() : Surface.ROTATION_0;

                        float targetX = 0f;
                        if (rotation == Surface.ROTATION_90) {
                            targetX = screenWidthPx - nextTranslationOffset;
                        } else if (rotation == Surface.ROTATION_270) {
                            targetX = nextTranslationOffset - promptWidth;
                        }
                        animator.translationX(targetX - mSurfaceView.getX());
                    }
                } else {
                    animator.translationY(nextTranslationOffset - mSurfaceView.getY());
                }
            } else {
                animator.translationY(mTranslationY);
            }

            animator.setDuration(animateDuration)
                    .setInterpolator(mLinearOutSlowIn)
                    .setListener(getJankListener(this, DISMISS, animateDuration))
                    .setUpdateListener(animation -> {
                        if (mSurfaceView != null) {
                            mSurfaceView.setAlpha(getAlpha());
                        }
                        final boolean isDesktop = mContext.getPackageManager()
                                .hasSystemFeature(PackageManager.FEATURE_PC);
                        final boolean shouldDim = !(embeddedBpApi()
                                && mConfig.mPromptInfo.isEmbeddedPrompt()
                                && !isDesktop);
                        if (shouldDim && mWindowManager != null && getViewRootImpl() != null) {
                            final WindowManager.LayoutParams lp =
                                    getViewRootImpl().mWindowAttributes;
                            lp.dimAmount = getAlpha() * BACKGROUND_DIM_AMOUNT;
                            mWindowManager.updateViewLayout(this, lp);
                        }
                    })
                    .withLayer();

            if (animateDuration > 0) {
                animator.withEndAction(endActionRunnable);
            }

            animator.start();
            if (animateDuration == 0) {
                endActionRunnable.run();
            }
        });
    }

    private void removeWindowIfAttached() {
        if (mPendingCallbackReason != null) {
            mConfig.mCallback.onDismissed(mPendingCallbackReason,
                    mCredentialAttestation, getRequestId());
            mPendingCallbackReason = null;
        }

        if (mContainerState == STATE_GONE) {
            return;
        }
        mContainerState = STATE_GONE;
        if (isAttachedToWindow()) {
            mWindowManager.removeViewImmediate(this);
        }
    }

    private void onDialogAnimatedIn() {
        if (mContainerState == STATE_PENDING_DISMISS) {
            Log.d(TAG, "onDialogAnimatedIn(): mPendingDismissDialog=true, dismissing now");
            animateAway(BiometricPrompt.DISMISSED_REASON_USER_CANCEL);
            return;
        }
        if (mContainerState == STATE_ANIMATING_OUT || mContainerState == STATE_GONE) {
            Log.d(TAG, "onDialogAnimatedIn(): ignore, already animating out or gone - state: "
                    + mContainerState);
            return;
        }
        mContainerState = STATE_SHOWING;
        if (mSurfaceView != null) {
            mSurfaceView.setAlpha(1.0f);
            mSurfaceView.setTranslationY(0f);
            mSurfaceView.setTranslationX(0f);
            mSurfaceView.setLayerType(View.LAYER_TYPE_NONE, null);
        }
        if (mBiometricView != null) {
            final boolean delayFingerprint = mBiometricView.isCoex()
                    && !mConfig.mRequireConfirmation && mBiometricView.isFingerprintPending();
            mConfig.mCallback.onDialogAnimatedIn(getRequestId(), !delayFingerprint);
            mBiometricView.onDialogAnimatedIn(!delayFingerprint);
        }
    }

    @VisibleForTesting
    static WindowManager.LayoutParams getLayoutParams(IBinder windowToken, CharSequence title,
            boolean isCredentialView, boolean isEmbeddedPrompt) {
        return getLayoutParams(windowToken, title, isCredentialView, isEmbeddedPrompt, false);
    }

    @VisibleForTesting
    static WindowManager.LayoutParams getLayoutParams(IBinder windowToken, CharSequence title,
            boolean isCredentialView, boolean isEmbeddedPrompt, boolean isDesktop) {
        final int windowFlags;
        if (embeddedBpApi() && isEmbeddedPrompt && !isDesktop) {
            windowFlags = WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
                    | WindowManager.LayoutParams.FLAG_SECURE
                    | WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED;
        } else {
            windowFlags = WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
                    | WindowManager.LayoutParams.FLAG_SECURE
                    | WindowManager.LayoutParams.FLAG_DIM_BEHIND
                    | WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED;
        }

        final WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_KEYGUARD_DIALOG,
                windowFlags,
                PixelFormat.TRANSLUCENT);

        lp.privateFlags |= WindowManager.LayoutParams.SYSTEM_FLAG_SHOW_FOR_ALL_USERS;
        if (embeddedBpApi() && isEmbeddedPrompt) {
            lp.privateFlags |= WindowManager.LayoutParams.PRIVATE_FLAG_TRUSTED_OVERLAY;
        }

        lp.setFitInsetsTypes(lp.getFitInsetsTypes() & ~WindowInsets.Type.ime()
                & ~WindowInsets.Type.systemBars());
        lp.layoutInDisplayCutoutMode = LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        lp.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE;
        lp.setTitle("BiometricPrompt");
        lp.accessibilityTitle = isCredentialView ? " " : title;

        if (embeddedBpApi() && isEmbeddedPrompt && !isDesktop) {
            // Dimming usually blocks touch-through in Keyguard layers on mobile
            lp.dimAmount = 0.0f;
        } else {
            lp.dimAmount = BACKGROUND_DIM_AMOUNT;
        }

        lp.token = windowToken;
        return lp;
    }

    private void reportStyle(BiometricPromptStyleSpec spec) {
        mConfig.mCallback.onStyleUpdated(getRequestId(), spec);
    }

    @Override
    public void dump(@NonNull PrintWriter pw, @NonNull String[] args) {
        pw.println("    isAttachedToWindow=" + isAttachedToWindow());
        pw.println("    containerState=" + mContainerState);
        pw.println("    pendingCallbackReason=" + mPendingCallbackReason);
        pw.println("    config exist=" + (mConfig != null));
        if (mConfig != null) {
            pw.println("    config.sensorIds exist=" + (mConfig.mSensorIds != null));
        }
    }

    /** Factory to create {@link AuthContainerView} instances. */
    @AssistedFactory
    public interface Factory {
        AuthContainerView create(
                @Assisted AuthControllerUi.Config config,
                @Assisted("fpProps") @Nullable List<FingerprintSensorPropertiesInternal> fpProps,
                @Assisted("faceProps") @Nullable List<FaceSensorPropertiesInternal> faceProps,
                @Assisted PromptViewModel promptViewModel
        );
    }
}
