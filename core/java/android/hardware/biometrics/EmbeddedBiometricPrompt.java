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

package android.hardware.biometrics;

import static android.Manifest.permission.SET_BIOMETRIC_DIALOG_ADVANCED;
import static android.Manifest.permission.TEST_BIOMETRIC;
import static android.Manifest.permission.USE_BIOMETRIC_INTERNAL;
import static android.hardware.biometrics.BiometricConstants.BIOMETRIC_REQUEST_ID_UNSET;
import static android.hardware.biometrics.Flags.FLAG_EMBEDDED_BP_API;
import static android.hardware.biometrics.Flags.FLAG_PROMPT_AUTH_PURPOSE;

import android.annotation.CallbackExecutor;
import android.annotation.DrawableRes;
import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.RequiresPermission;
import android.annotation.TestApi;
import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.DialogInterface;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Outline;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.IBinder;
import android.os.Parcelable;
import android.os.RemoteException;
import android.os.ServiceManager;
import android.util.Log;
import android.util.SparseArray;
import android.util.TypedValue;
import android.view.Display;
import android.view.Gravity;
import android.view.Surface;
import android.view.SurfaceControlViewHost;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;

import com.android.internal.annotations.VisibleForTesting;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executor;

/**
 * The embedded version of {@link BiometricPrompt} that allows client apps to pass in content to
 * display above the biometric prompt as a connected sheet.
 */
@FlaggedApi(FLAG_EMBEDDED_BP_API)
public final class EmbeddedBiometricPrompt implements BiometricPrompt.EmbeddedPromptDelegate {
    private static final String TAG = "EmbeddedBiometricPrompt";
    private static final String KEY_EMBEDDED_CONTENT_VIEW_STATE = "embedded_content_view_state";
    private static final float DEFAULT_CORNER_RADIUS_DP = 28f;
    /**
     * Minimal offset in pixels used when probing dimensions with {@link View.MeasureSpec#AT_MOST}.
     * <p>
     * Using {@link View.MeasureSpec#AT_MOST} with {@code maxDimension + PROBE_OFFSET} allows
     * overflowing content to measure larger than {@code maxDimension} so occlusion can be detected,
     * while keeping constraints finite. This avoids the {@link IllegalStateException} thrown by
     * Jetpack Compose scroll containers (e.g. {@code Modifier.verticalScroll}) when measured with
     * {@link View.MeasureSpec#UNSPECIFIED} (infinite constraints).
     */
    private static final int PROBE_OFFSET = 1;

    /** Start authentication immediately with the full prompt displayed. */
    @FlaggedApi(FLAG_EMBEDDED_BP_API)
    public static final int START_MODE_IMMEDIATE = 0;

    /**
     * Start authentication immediately unless the embedded content height exceeds the maximum
     * allowed dimensions. If authentication is started and the provided embedded content exceeds
     * the maximum available space, the prompt displays in the deferred/paused state, where it shows
     * a shorter bottom sheet with a down arrow button in place of the full prompt, and biometric
     * sensors are not activated.
     *
     * Apps can listen for {@link AuthenticationCallback#onAuthenticationPaused} in this case,
     * and respond by calling {@link #resumeAuthentication()} when ready to expand the
     * bottom sheet to the full prompt and activate biometric sensors to begin authenticating.
     */
    @FlaggedApi(FLAG_EMBEDDED_BP_API)
    public static final int START_MODE_IMMEDIATE_UNLESS_OCCLUDED = 1;

    /**
     * The prompt should be collapsed and display in the deferred/paused state. A shorter bottom
     * sheet with a down arrow button is shown in place of the full prompt, and biometric sensors
     * are not activated.
     *
     * Apps can call {@link #resumeAuthentication()} when ready to expand the
     * bottom sheet to the full prompt and activate biometric sensors to begin authenticating.
     */
    @FlaggedApi(FLAG_EMBEDDED_BP_API)
    public static final int START_MODE_DEFERRED = 2;

    /**
     * The start mode for the embedded biometric prompt.
     */
    @Hide
    @IntDef(prefix = { "START_MODE_" }, value = {
            START_MODE_IMMEDIATE,
            START_MODE_IMMEDIATE_UNLESS_OCCLUDED,
            START_MODE_DEFERRED
    })
    @Retention(RetentionPolicy.SOURCE)
    public @interface StartMode {}

    private final BiometricPrompt mBiometricPrompt;
    private final Context mContext;
    private final IAuthService mService;

    private Application.ActivityLifecycleCallbacks mActivityLifecycleCallbacks;
    private AuthenticationCallback mAuthenticationCallback;
    private EmbeddedContentFactory mEmbeddedContentFactory;
    private IBinder mCurrentHostToken = null;
    private SurfaceControlViewHost mSurfaceControlViewHost;
    private View mEmbeddedContent;
    private View.OnLayoutChangeListener mEmbeddedContentLayoutChangeListener;
    private boolean mHasReportedSurfacePackage = false;
    private volatile boolean mAuthenticated = false;
    private int mCurrentRotation = -1;
    private int mEmbeddedContentWidth;
    private int mEmbeddedContentHeight;
    private int mCornerRadius = -1;
    private int mStartMode = START_MODE_IMMEDIATE;
    private boolean mHasEvaluatedOcclusion = false;
    private boolean mWaitingForPausedLayout = false;
    private int mInitialOccludedMaxHeight = 0;

    private EmbeddedBiometricPrompt(BiometricPrompt biometricPrompt, Context context,
            IAuthService service, AuthenticationCallback callback) {
        mBiometricPrompt = biometricPrompt;
        mContext = context;
        mService = service;
        mAuthenticationCallback = callback;
    }

    /**
     * For testing purposes only.
     */
    @Hide
    @VisibleForTesting
    public void setSurfaceControlViewHost(@Nullable SurfaceControlViewHost host,
            @Nullable IBinder hostToken) {
        mSurfaceControlViewHost = host;
        mCurrentHostToken = hostToken;
    }

    /**
     * A factory that produces the custom embedded content view for the biometric prompt.
     * This allows the view to be inflated with the correct display metrics.
     */
    @FlaggedApi(FLAG_EMBEDDED_BP_API)
    public interface EmbeddedContentFactory {
        /**
         * @param context The {@link Context} to use for creating or inflating the view.
         *                This context has the correct density for the host display.
         * @return The {@link View} to be shown in the biometric prompt.
         */
        @FlaggedApi(FLAG_EMBEDDED_BP_API)
        @NonNull
        View createView(@NonNull Context context);
    }

    /**
     * A builder for the embedded version of BiometricPrompt that collects arguments to be shown on
     * the system-provided biometric dialog.
     */
    @FlaggedApi(FLAG_EMBEDDED_BP_API)
    public static final class Builder {
        private final BiometricPrompt.Builder mPromptBuilder;
        private final Context mContext;

        private AuthenticationCallback mAuthenticationCallback;
        private EmbeddedContentFactory mEmbeddedContentFactory;
        private Executor mExecutor;
        private long mExistingAuthSessionId = BIOMETRIC_REQUEST_ID_UNSET;

        /**
         * Creates a builder for an embedded {@link BiometricPrompt} dialog.
         *
         * @param context The {@link Context} that will be used to build the prompt.
         */
        public Builder(@NonNull Context context) {
            mContext = context;
            mPromptBuilder = new BiometricPrompt.Builder(context);
            mPromptBuilder.mPromptInfo.setUseDefaultTitle(false);
            mPromptBuilder.mPromptInfo.setIsEmbeddedPrompt(true);
        }

        /**
         * Sets the factory that will create the content to display above the biometric prompt as a
         * connected sheet.
         *
         * @param contentFactory The factory to use to create the content view.
         * @return This builder.
         */
        @FlaggedApi(FLAG_EMBEDDED_BP_API)
        @NonNull
        public Builder setEmbeddedContentFactory(@NonNull EmbeddedContentFactory contentFactory) {
            mEmbeddedContentFactory = contentFactory;
            return this;
        }

        /**
         * Optional: Sets the drawable resource of the logo that will be shown on the device
         * credential fallback page (when the user is authenticating with PIN/pattern/password).
         *
         * <p> Note that using this method is not recommended in most scenarios because the calling
         * application's icon will be used by default. Setting the logo is intended for large
         * bundled applications that perform a wide range of functions and need to show distinct
         * icons for each function.
         *
         * @param logoRes A drawable resource of the logo that will be shown on the credential page.
         * @return This builder.
         */
        @RequiresPermission(SET_BIOMETRIC_DIALOG_ADVANCED)
        @NonNull
        public Builder setLogoRes(@DrawableRes int logoRes) {
            mPromptBuilder.setLogoRes(logoRes);
            return this;
        }

        /**
         * Optional: Sets the bitmap drawable of the logo that will be shown on the device
         * credential fallback page (when the user is authenticating with PIN/pattern/password).
         *
         * <p> Note that using this method is not recommended in most scenarios because the calling
         * application's icon will be used by default. Setting the logo is intended for large
         * bundled applications that perform a wide range of functions and need to show distinct
         * icons for each function.
         *
         * @param logoBitmap A bitmap drawable of the logo that will be shown on the credential
         *                  page.
         * @return This builder.
         */
        @RequiresPermission(SET_BIOMETRIC_DIALOG_ADVANCED)
        @NonNull
        public Builder setLogoBitmap(@NonNull Bitmap logoBitmap) {
            mPromptBuilder.setLogoBitmap(logoBitmap);
            return this;
        }

        /**
         * Optional: Sets logo description text that will be shown on the device credential
         * fallback page (when the user is authenticating with PIN/pattern/password).
         *
         * <p> Note that using this method is not recommended in most scenarios because the calling
         * application's name will be used by default. Setting the logo description is intended for
         * large bundled applications that perform a wide range of functions and need to show
         * distinct description for each function.
         *
         * @param logoDescription The logo description text that will be shown on the credential
         *                       page.
         * @return This builder.
         */
        @RequiresPermission(SET_BIOMETRIC_DIALOG_ADVANCED)
        @NonNull
        public Builder setLogoDescription(@NonNull String logoDescription) {
            mPromptBuilder.setLogoDescription(logoDescription);
            return this;
        }

        /**
         * Required: Sets the title that will be shown on the device credential fallback page
         * (when the user is authenticating with PIN/pattern/password).
         *
         * @param title The title to display on the credential page.
         * @return This builder.
         */
        @NonNull
        public Builder setTitle(@NonNull CharSequence title) {
            mPromptBuilder.setTitle(title);
            return this;
        }

        /**
         * Optional: Sets a subtitle that will be shown on the device credential fallback page
         * (when the user is authenticating with PIN/pattern/password).
         *
         * @param subtitle The subtitle to display on the credential page.
         * @return This builder.
         */
        @NonNull
        public Builder setSubtitle(@NonNull CharSequence subtitle) {
            mPromptBuilder.setSubtitle(subtitle);
            return this;
        }

        /**
         * Optional: Sets a description that will be shown on the device credential fallback page
         * (when the user is authenticating with PIN/pattern/password).
         *
         * <p> Note that the description set by {@link Builder#setDescription(CharSequence)} will be
         * overridden by {@link Builder#setContentView(PromptContentView)}. The view provided to
         * {@link Builder#setContentView(PromptContentView)} will be used if both methods are
         * called.
         *
         * @param description The description to display on the credential page.
         * @return This builder.
         */
        @NonNull
        public Builder setDescription(@NonNull CharSequence description) {
            mPromptBuilder.setDescription(description);
            return this;
        }

        /**
         * Optional: Sets application customized content view that will be shown on the device
         * credential fallback page (when the user is authenticating with PIN/pattern/password).
         *
         * <p> Note that the description set by {@link Builder#setDescription(CharSequence)} will be
         * overridden by {@link Builder#setContentView(PromptContentView)}. The view provided to
         * {@link Builder#setContentView(PromptContentView)} will be used if both methods are
         * called.
         *
         * @param view The customized view information to display on the credential page.
         * @return This builder.
         */
        @NonNull
        public Builder setContentView(@NonNull PromptContentView view) {
            mPromptBuilder.setContentView(view);
            return this;
        }

        /**
         * Optional: Sets the starting layout translation offset in pixels (px) for the
         * appear (entry) animation of the biometric prompt.
         *
         * <p>When the prompt is shown, its initial position is translated by this offset
         * relative to its final resting position, and it animates to its final centered position
         * (0 translation). If not set, or set to -1, a default system vertical translation is used.
         *
         * <p>In portrait mode, the offset is applied vertically along the Y-axis.
         *
         * <p>This absolute pixel value can be used to synchronize the entry of the prompt
         * with the exit animation of a preceding screen in the client application.
         *
         * @param previousTranslationOffset The starting translation offset in pixels (px).
         * @return This builder.
         */
        @NonNull
        public Builder setPreviousTranslationOffset(int previousTranslationOffset) {
            mPromptBuilder.mPromptInfo.setPreviousTranslationOffset(previousTranslationOffset);
            return this;
        }

        /**
         * Optional: Sets the ending target layout translation offset in pixels (px) for the
         * disappear (exit) animation of the biometric prompt.
         *
         * <p>When the prompt is dismissed, it animates from its resting position to this
         * target layout offset.
         *
         * <p>In portrait mode, the offset is applied vertically along the Y-axis (vertical slide).
         *
         * <p>In landscape mode, the offset is applied horizontally along the X-axis
         * (horizontal slide), relative to the display boundaries based on the current
         * screen rotation (e.g. 90 or 270 degrees).
         *
         * <p>This absolute pixel value can be used to synchronize the exit of the prompt with
         * the entry animation of a subsequent screen in the client application.
         *
         * @param nextTranslationOffset The ending target translation offset in pixels (px).
         * @return This builder.
         */
        @NonNull
        public Builder setNextTranslationOffset(int nextTranslationOffset) {
            mPromptBuilder.mPromptInfo.setNextTranslationOffset(nextTranslationOffset);
            return this;
        }

        /**
         * Optional: Sets the text, icon, executor, and click listener for a fallback option.
         *
         * @param text     The text to display for the fallback option.
         * @param iconType The icon to display for the fallback option.
         * @param executor The executor to use for the click listener.
         * @param listener The click listener to use for the fallback option.
         * @return This builder.
         */
        @NonNull
        public Builder addFallbackOption(@NonNull CharSequence text,
                @BiometricManager.IconType int iconType,
                @NonNull @CallbackExecutor Executor executor,
                @NonNull DialogInterface.OnClickListener listener) {
            mPromptBuilder.addFallbackOption(text, iconType, executor, listener);
            return this;
        }

        /**
         * Optional: Sets the text, executor, and click listener for the negative button on the
         * prompt. This is typically a cancel button, but may be also used to show an alternative
         * method for authentication, such as a screen that asks for a backup password.
         *
         * <p> If not provided and no fallback is added through
         * {@link #addFallbackOption(CharSequence, int, Executor, DialogInterface.OnClickListener)}
         * (API 36.1 and later),
         * the option to use device credential will be
         * shown as the negative button if allowed in {@link #setAllowedAuthenticators(int)}. If
         * credential is not allowed, "Cancel" will be shown as the negative button.
         *
         * <p> In API 36 and earlier, this setting is required. Note that this setting is not
         * required, and in fact is explicitly disallowed, if
         * device credential authentication is enabled via {@link #setAllowedAuthenticators(int)}.
         * To use credential authentication and
         * provide custom behavior, use
         * {@link #addFallbackOption(CharSequence, int, Executor, DialogInterface.OnClickListener)}
         *
         * @param text     Text to be shown on the negative button for the prompt.
         * @param executor Executor that will be used to run the on click callback.
         * @param listener Listener containing a callback to be run when the button is pressed.
         * @return This builder.
         */
        @NonNull
        public Builder setNegativeButton(@NonNull CharSequence text,
                @NonNull @CallbackExecutor Executor executor,
                @NonNull DialogInterface.OnClickListener listener) {
            mPromptBuilder.setNegativeButton(text, executor, listener);
            return this;
        }

        /**
         * Optional: Sets a hint to the system for whether to require user confirmation after
         * authentication.
         *
         * @param requireConfirmation Whether to require user confirmation.
         * @return This builder.
         */
        @NonNull
        public Builder setConfirmationRequired(boolean requireConfirmation) {
            mPromptBuilder.setConfirmationRequired(requireConfirmation);
            return this;
        }

        /**
         * Optional: Specifies the type(s) of authenticators that may be invoked.
         *
         * @param authenticators A bit field representing the type(s) of authenticators that may be
         *                       invoked by the prompt.
         * @return This builder.
         */
        @NonNull
        public Builder setAllowedAuthenticators(
                @BiometricManager.Authenticators.Types int authenticators) {
            mPromptBuilder.setAllowedAuthenticators(authenticators);
            return this;
        }

        /**
         * Optional: Sets the authentication purpose for the prompt.
         *
         * <p>Provides a hint to customize the {@link BiometricPrompt} appearance to clarify what
         * the user is authorizing. This is cosmetic only, can vary by device, and does not change
         * security guarantees (see {@link #setAllowedAuthenticators(int)}).
         *
         * <p>For example, this may inform the user to click or tap "to pay" instead of "to
         * authenticate".
         *
         * @param purpose The authentication purpose to set.
         * @return This builder.
         */
        @NonNull
        @FlaggedApi(FLAG_PROMPT_AUTH_PURPOSE)
        public Builder setAuthenticationPurpose(
                @BiometricManager.AuthenticationPurpose int purpose) {
            mPromptBuilder.setAuthenticationPurpose(purpose);
            return this;
        }

        /**
         * Optional: Sets the id for an existing authentication session.
         *
         * @param authSessionId The id for an existing authentication session.
         * @return This builder.
         */
        @NonNull
        public Builder setExistingAuthSessionId(long authSessionId) {
            mExistingAuthSessionId = authSessionId;
            return this;
        }

        /**
         * Optional: Sets the authentication callback and executor.
         *
         * @param executor The executor to use for the authentication callback.
         * @param callback The authentication callback.
         * @return This builder.
         */
        @NonNull
        public Builder setAuthenticationCallback(
                @NonNull @CallbackExecutor Executor executor,
                @NonNull AuthenticationCallback callback
        ) {
            mExecutor = executor;
            mAuthenticationCallback = callback;
            return this;
        }

        /**
         * For testing purposes only.
         */
        @Hide
        @NonNull
        @VisibleForTesting
        @RequiresPermission(anyOf = { TEST_BIOMETRIC, USE_BIOMETRIC_INTERNAL })
        public Builder setService(@NonNull IAuthService service) {
            mPromptBuilder.setService(service);
            return this;
        }

        /**
         * For testing purposes only.
         *
         * @param allow If true, allows authentication when the calling package is not
         *              in the foreground. This is set to false by default.
         * @return This builder
         */
        @Hide
        @NonNull
        @VisibleForTesting
        @TestApi
        @RequiresPermission(anyOf = { TEST_BIOMETRIC, USE_BIOMETRIC_INTERNAL })
        public Builder setBackgroundAuthenticationAllowed(boolean allow) {
            mPromptBuilder.setAllowBackgroundAuthentication(allow);
            return this;
        }

        /**
         * Creates an {@link EmbeddedBiometricPrompt}.
         *
         * @return The created {@link EmbeddedBiometricPrompt}.
         * @throws IllegalArgumentException if the factory to create embedded content is not
         *                                  provided.
         */
        @NonNull
        public EmbeddedBiometricPrompt build() {
            if (mEmbeddedContentFactory == null) {
                throw new IllegalArgumentException("Factory to create embedded content to display "
                        + "with BiometricPrompt must be provided.");
            }

            mPromptBuilder.mService =
                    (mPromptBuilder.mService == null) ? IAuthService.Stub.asInterface(
                            ServiceManager.getService(Context.AUTH_SERVICE)
                    ) : mPromptBuilder.mService;

            BiometricPrompt bp = new BiometricPrompt(mContext, mExistingAuthSessionId,
                    mPromptBuilder.mPromptInfo, mPromptBuilder.mNegativeButtonInfo,
                    null /* contentViewMoreOptionsButtonInfo */, mPromptBuilder.mFallbackOptions,
                    mPromptBuilder.mService, mExecutor, mAuthenticationCallback);

            EmbeddedBiometricPrompt embeddedBiometricPrompt =
                    new EmbeddedBiometricPrompt(bp, mContext, mPromptBuilder.mService,
                            mAuthenticationCallback);
            embeddedBiometricPrompt.mEmbeddedContentFactory = mEmbeddedContentFactory;
            bp.setEmbeddedPromptDelegate(embeddedBiometricPrompt);

            if (mExistingAuthSessionId != BIOMETRIC_REQUEST_ID_UNSET) {
                embeddedBiometricPrompt.restoreEmbeddedContentState(mExistingAuthSessionId);
            }
            return embeddedBiometricPrompt;
        }
    }

    /**
     * Gets the factory that will create the content to display above the biometric prompt as a
     * connected sheet.
     *
     * @return The factory used to create the content view.
     */
    @NonNull
    @FlaggedApi(FLAG_EMBEDDED_BP_API)
    public EmbeddedContentFactory getEmbeddedContentFactory() {
        return mEmbeddedContentFactory;
    }

    /**
     * Gets the authentication callback used for the prompt.
     *
     * @return The authentication callback used for the prompt, or null if not set.
     */
    @FlaggedApi(FLAG_EMBEDDED_BP_API)
    @Nullable
    public AuthenticationCallback getAuthenticationCallback() {
        return mAuthenticationCallback;
    }

    /**
     * Gets the executor used for the authentication callback.
     *
     * @return The executor used for the authentication callback, or null if not set.
     */
    @FlaggedApi(FLAG_EMBEDDED_BP_API)
    @Nullable
    public Executor getAuthenticationExecutor() {
        return mBiometricPrompt.getAuthenticationExecutorInternal();
    }

    /**
     * Gets the starting layout translation offset in pixels (px) for the appear (entry) animation.
     *
     * <p>In portrait mode, this offset is applied vertically along the Y-axis.
     *
     * @return The starting translation offset in pixels (px), or -1 if the system default is used.
     */
    @FlaggedApi(FLAG_EMBEDDED_BP_API)
    public int getPreviousTranslationOffset() {
        return mBiometricPrompt.getPreviousTranslationOffsetInternal();
    }

    /**
     * Gets the ending target layout translation offset in pixels (px) for the disappear
     * (exit) animation.
     *
     * <p>In portrait mode, this target offset is applied vertically along the Y-axis.
     *
     * <p>In landscape mode, this target offset is applied horizontally along the X-axis.
     *
     * @return The ending target translation offset in pixels (px).
     */
    @FlaggedApi(FLAG_EMBEDDED_BP_API)
    public int getNextTranslationOffset() {
        return mBiometricPrompt.getNextTranslationOffsetInternal();
    }

    /**
     * Sets the ending target layout translation offset in pixels (px) for the disappear
     * (exit) animation.
     *
     * <p>When the prompt is dismissed, it animates from its resting position to this target
     * layout offset.
     *
     * <p>In portrait mode, the target offset is applied vertically along the Y-axis.
     *
     * <p>In landscape mode, the target offset is applied horizontally along the X-axis.
     *
     * @param offset The target translation offset in pixels (px).
     */
    @FlaggedApi(FLAG_EMBEDDED_BP_API)
    public void setNextTranslationOffset(int offset) {
        mBiometricPrompt.setNextTranslationOffsetInternal(offset);
    }

    /**
     * Returns a {@link BiometricPromptStyleSpec} containing the style specifications of
     * BiometricPrompt
     *
     * @return the style specifications of BiometricPrompt
     */
    @Nullable
    @FlaggedApi(FLAG_EMBEDDED_BP_API)
    public BiometricPromptStyleSpec getStyleSpec() {
        return mBiometricPrompt.getStyleSpecInternal();
    }

    /**
     * Returns the existing auth session id for BiometricPrompt.
     *
     * @return The existing auth session id, or
     * {@link BiometricConstants#BIOMETRIC_REQUEST_ID_UNSET} if none has been set.
     */
    @FlaggedApi(FLAG_EMBEDDED_BP_API)
    public long getExistingAuthSessionId() {
        return mBiometricPrompt.getExistingAuthSessionIdInternal();
    }

    /**
     * Starts an authentication session for embedded BiometricPrompt.
     *
     * This call warms up the biometric hardware, displays a system-provided dialog, and starts
     * scanning for a biometric. Authentication starts when
     * {@link AuthenticationCallback#onSessionStarted(long)} is called, terminates when {@link
     * AuthenticationCallback#onAuthenticationError(int, CharSequence)} is called,
     * when {@link AuthenticationCallback#onAuthenticationSucceeded(
     *BiometricPrompt.AuthenticationResult)} is called, or when the user dismisses the
     * system-provided dialog. This operation can be canceled by using the provided cancel object.
     * The application will receive authentication errors through {@link
     * AuthenticationCallback}, and button events through the corresponding
     * callback set in {@link Builder#addFallbackOption(CharSequence, int, Executor,
     * DialogInterface.OnClickListener)}.
     *
     * @param cancel   An object that can be used to cancel authentication.
     * @param startMode The mode determining when authentication starts (e.g. {@link
     * #START_MODE_IMMEDIATE}, {@link #START_MODE_IMMEDIATE_UNLESS_OCCLUDED}, or {@link
     * #START_MODE_DEFERRED}).
     * @param executor An executor to handle callback events.
     * @param callback An object to receive authentication events.
     */
    @FlaggedApi(FLAG_EMBEDDED_BP_API)
    public void startAuthenticationSession(@NonNull CancellationSignal cancel,
            @StartMode int startMode,
            @NonNull @CallbackExecutor Executor executor,
            @NonNull AuthenticationCallback callback) {
        mAuthenticated = false;
        mAuthenticationCallback = callback;
        mStartMode = startMode;
        mHasEvaluatedOcclusion = false;
        mBiometricPrompt.startAuthenticationSessionInternal(
                cancel, executor, callback, startMode);
    }

    /**
     * Activates biometric authentication and starts the biometric sensor scanning if delayed
     * authentication was configured.
     *
     * If authentication was started with {@link START_MODE_IMMEDIATE_UNLESS_OCCLUDED} and the
     * embedded content exceeds the allowed dimensions, or authentication was started with
     * {@link START_MODE_DEFERRED}, the prompt is initially hidden and in a paused state, instead
     * displaying a downward arrow button. Calling this method transitions the layout to show the
     * sensor and biometric prompt content, and activates the biometric sensor to actively start
     * authenticating.
     */
    @FlaggedApi(FLAG_EMBEDDED_BP_API)
    public void resumeAuthentication() {
        if (mBiometricPrompt.getExistingAuthSessionIdInternal() == BIOMETRIC_REQUEST_ID_UNSET) {
            throw new IllegalStateException("Authentication session has not been started.");
        } else if (mService != null) {
            try {
                mService.resumeAuthentication(mBiometricPrompt.getExistingAuthSessionIdInternal());
            } catch (RemoteException e) {
                throw e.rethrowFromSystemServer();
            }
        }
    }

    /**
     * Pauses biometric authentication and collapses the biometric prompt to the delayed state,
     * displaying a button in its place.
     */
    @FlaggedApi(FLAG_EMBEDDED_BP_API)
    public void pauseAuthentication() {
        if (mAuthenticated) {
            throw new IllegalStateException(
                    "Cannot pause authentication after user has already authenticated.");
        }
        if (mBiometricPrompt.getExistingAuthSessionIdInternal() == BIOMETRIC_REQUEST_ID_UNSET) {
            throw new IllegalStateException("Authentication session has not been started.");
        } else if (mService != null) {
            try {
                mService.pauseAuthentication(
                        mBiometricPrompt.getExistingAuthSessionIdInternal());
            } catch (RemoteException e) {
                throw e.rethrowFromSystemServer();
            }
        }
    }

    /**
     * Gets the fallback options for the prompt.
     *
     * @return The fallback options for the prompt.
     */
    @NonNull
    @FlaggedApi(FLAG_EMBEDDED_BP_API)
    public List<FallbackOption> getFallbackOptions() {
        return mBiometricPrompt.getFallbackOptions();
    }

    /**
     * Determines if explicit user confirmation is required by the prompt.
     *
     * @return true if explicit user confirmation is required, or false otherwise.
     */
    @FlaggedApi(FLAG_EMBEDDED_BP_API)
    public boolean isConfirmationRequired() {
        return mBiometricPrompt.isConfirmationRequired();
    }

    /**
     * Gets the type(s) of authenticators that may be invoked by the prompt.
     *
     * @return A bit field representing the type(s) of authenticators that may be invoked by the
     * prompt.
     */
    @FlaggedApi(FLAG_EMBEDDED_BP_API)
    public int getAllowedAuthenticators() {
        return mBiometricPrompt.getAllowedAuthenticators();
    }

    /**
     * Gets the authentication purpose for the prompt.
     *
     * @return The authentication purpose.
     */
    @BiometricManager.AuthenticationPurpose
    @FlaggedApi(FLAG_PROMPT_AUTH_PURPOSE)
    public int getAuthenticationPurpose() {
        return mBiometricPrompt.getAuthenticationPurpose();
    }

    /**
     * Gets the drawable resource of the logo, as set by {@link Builder#setLogoRes(int)}.
     * This is only applicable to the device credential fallback page (when the user is
     * authenticating with PIN/pattern/password).
     *
     * @return The drawable resource of the logo, or 0 if the prompt has no logo resource set.
     */
    @FlaggedApi(FLAG_EMBEDDED_BP_API)
    @RequiresPermission(SET_BIOMETRIC_DIALOG_ADVANCED)
    @DrawableRes
    public int getLogoRes() {
        return mBiometricPrompt.getLogoRes();
    }

    /**
     * Gets the logo bitmap, as set by {@link Builder#setLogoBitmap(Bitmap)}.
     * This is only applicable to the device credential fallback page (when the user is
     * authenticating with PIN/pattern/password).
     *
     * @return The logo bitmap of the prompt, or null if the prompt has no logo bitmap set.
     */
    @FlaggedApi(FLAG_EMBEDDED_BP_API)
    @RequiresPermission(SET_BIOMETRIC_DIALOG_ADVANCED)
    @Nullable
    public Bitmap getLogoBitmap() {
        return mBiometricPrompt.getLogoBitmap();
    }

    /**
     * Gets the logo description, as set by {@link Builder#setLogoDescription(String)}.
     * This is only applicable to the device credential fallback page (when the user is
     * authenticating with PIN/pattern/password).
     *
     * @return The logo description of the prompt, or null if the prompt has no logo description
     * set.
     */
    @RequiresPermission(SET_BIOMETRIC_DIALOG_ADVANCED)
    @FlaggedApi(FLAG_EMBEDDED_BP_API)
    @Nullable
    public String getLogoDescription() {
        return mBiometricPrompt.getLogoDescription();
    }

    /**
     * Gets the title, as set by {@link Builder#setTitle(CharSequence)}.
     * This is only applicable to the device credential fallback page (when the user is
     * authenticating with PIN/pattern/password).
     *
     * @return The title of the prompt, or null if not set.
     */
    @FlaggedApi(FLAG_EMBEDDED_BP_API)
    @Nullable
    public CharSequence getTitle() {
        return mBiometricPrompt.getTitle();
    }

    /**
     * Gets the subtitle, as set by {@link Builder#setSubtitle(CharSequence)}.
     * This is only applicable to the device credential fallback page (when the user is
     * authenticating with PIN/pattern/password).
     *
     * @return The subtitle for the prompt, or null if the prompt has no subtitle.
     */
    @FlaggedApi(FLAG_EMBEDDED_BP_API)
    @Nullable
    public CharSequence getSubtitle() {
        return mBiometricPrompt.getSubtitle();
    }

    /**
     * Gets the description, as set by {@link Builder#setDescription(CharSequence)}.
     * This is only applicable to the device credential fallback page (when the user is
     * authenticating with PIN/pattern/password).
     *
     * @return The description for the prompt, or null if the prompt has no description.
     */
    @FlaggedApi(FLAG_EMBEDDED_BP_API)
    @Nullable
    public CharSequence getDescription() {
        return mBiometricPrompt.getDescription();
    }

    /**
     * Gets the content view, as set by {@link Builder#setContentView(PromptContentView)}.
     * This is only applicable to the device credential fallback page (when the user is
     * authenticating with PIN/pattern/password).
     *
     * @return The content view for the prompt, or null if the prompt has no content view.
     */
    @FlaggedApi(FLAG_EMBEDDED_BP_API)
    @Nullable
    public PromptContentView getContentView() {
        return mBiometricPrompt.getContentView();
    }

    /**
     * Gets the negative button listener, as set by
     * {@link Builder#setNegativeButton(CharSequence, Executor, DialogInterface.OnClickListener)}.
     *
     * @return The negative button listener, or null if not set.
     */
    @FlaggedApi(FLAG_EMBEDDED_BP_API)
    @Nullable
    public DialogInterface.OnClickListener getNegativeButton() {
        if (mBiometricPrompt.getNegativeButtonInfoInternal() != null) {
            return mBiometricPrompt.getNegativeButtonInfoInternal().listener;
        } else {
            return null;
        }
    }

    /**
     * Gets the executor used for the negative button listener, as set by
     * {@link Builder#setNegativeButton(CharSequence, Executor, DialogInterface.OnClickListener)}.
     *
     * @return The executor used for the negative button listener, or null if not set.
     */
    @FlaggedApi(FLAG_EMBEDDED_BP_API)
    @Nullable
    public Executor getNegativeButtonExecutor() {
        if (mBiometricPrompt.getNegativeButtonInfoInternal() != null) {
            return mBiometricPrompt.getNegativeButtonInfoInternal().executor;
        } else {
            return null;
        }
    }

    /**
     * Gets the negative button text, as set by
     * {@link Builder#setNegativeButton(CharSequence, Executor, DialogInterface.OnClickListener)}.
     *
     * @return The negative button text, or null if not set.
     */
    @FlaggedApi(FLAG_EMBEDDED_BP_API)
    @Nullable
    public CharSequence getNegativeButtonText() {
        return mBiometricPrompt.getNegativeButtonText();
    }

    /**
     * @return The value set by
     *         {@link Builder#setAllowBackgroundAuthentication(boolean)}
     */
    @TestApi
    public boolean isBackgroundAuthenticationAllowed() {
        return mBiometricPrompt.isAllowBackgroundAuthentication();
    }

    /**
     * Called from SystemUI to notify framework that the host token is available and provide the
     * constraints for the SurfaceView dimensions.
     * @param hostDisplayId The host display id.
     * @param hostToken The host token.
     * @param maxWidth Maximum available width for the SurfaceView.
     * @param maxHeight Maximum available height for the SurfaceView.
     */
    @Hide
    @Override
    public void onHostTokenAvailable(int hostDisplayId, @NonNull IBinder hostToken, int maxWidth,
            int maxHeight) {
        showEmbeddedContent(hostDisplayId, hostToken, maxWidth, maxHeight);
    }

    /**
     * Called from {@link BiometricPrompt} when authentication is finished and the embedded content
     * should be hidden.
     */
    @Hide
    @Override
    public void onAuthenticationFinished() {
        removeEmbeddedContentIfNeeded();
    }

    /**
     * Called from {@link BiometricPrompt} when authentication is successful.
     */
    @Hide
    @Override
    public void onAuthenticationSucceeded() {
        mAuthenticated = true;
    }

    /**
     * Called from {@link BiometricPrompt} when authentication session is paused.
     */
    @Hide
    @Override
    public void onAuthenticationPaused() {
        mContext.getMainExecutor().execute(() -> {
            mWaitingForPausedLayout = false;
            if (isDesktop()) {
                reportSurfacePackageIfReady();
            }
        });
    }

    /**
     * Called from {@link BiometricPrompt} when authentication session is resumed.
     */
    @Hide
    @Override
    public void onAuthenticationResumed() {
        mContext.getMainExecutor().execute(() -> {
            mWaitingForPausedLayout = false;
            mHasReportedSurfacePackage = false;
            reportSurfacePackageIfReady();
        });
    }

    private boolean canReportSurfacePackage() {
        return (mStartMode != START_MODE_IMMEDIATE_UNLESS_OCCLUDED
                || mHasEvaluatedOcclusion)
                && !mWaitingForPausedLayout;
    }

    private void reportSurfacePackageIfReady() {
        if (mSurfaceControlViewHost != null && canReportSurfacePackage()
                && mEmbeddedContent != null) {
            int width = mEmbeddedContentWidth > 0 ? mEmbeddedContentWidth
                    : mEmbeddedContent.getMeasuredWidth();
            int height = mEmbeddedContentHeight > 0 ? mEmbeddedContentHeight
                    : mEmbeddedContent.getMeasuredHeight();
            if (width > 0 && height > 0) {
                mEmbeddedContentWidth = width;
                mEmbeddedContentHeight = height;
                long sessionId = mBiometricPrompt.getExistingAuthSessionIdInternal();
                if (sessionId != BIOMETRIC_REQUEST_ID_UNSET) {
                    try {
                        Log.d(TAG, "reportSurfacePackageIfReady: calling "
                                + "onSurfacePackageAvailable with sessionId=" + sessionId
                                + ", width=" + mEmbeddedContentWidth
                                + ", height=" + mEmbeddedContentHeight);
                        mService.onSurfacePackageAvailable(mBiometricPrompt.getTokenInternal(),
                                sessionId, mSurfaceControlViewHost.getSurfacePackage(),
                                mEmbeddedContentWidth, mEmbeddedContentHeight);
                        mHasReportedSurfacePackage = true;
                    } catch (RemoteException e) {
                        Log.e(TAG, "Exception in reportSurfacePackageIfReady: ", e);
                    }
                }
            }
        }
    }

    /**
     * Called from {@link BiometricPrompt} when authentication session is started.
     * @param sessionId The session id for this authentication operation.
     */
    @Hide
    @Override
    public void onSessionStarted(long sessionId) {
        mContext.getMainExecutor().execute(() -> {
            reportSurfacePackageIfReady();
        });
    }

    /**
     * Called from {@link BiometricPrompt} when SystemUI reports the style specifications for
     * BiometricPrompt.
     * @param spec The style specifications for BiometricPrompt.
     */
    @Hide
    @Override
    public void onStyleUpdated(@NonNull BiometricPromptStyleSpec spec) {
        mContext.getMainExecutor().execute(() -> {
            matchStyle();
        });
    }

    private void saveEmbeddedContentState() {
        if (mEmbeddedContent != null && mService != null) {
            try {
                long activeAuthSessionId = mService.getCurrentAuthenticationRequestId();
                if (activeAuthSessionId != BIOMETRIC_REQUEST_ID_UNSET) {
                    SparseArray<Parcelable> container = new SparseArray<>();
                    mEmbeddedContent.saveHierarchyState(container);
                    Bundle state = new Bundle();
                    state.putSparseParcelableArray(KEY_EMBEDDED_CONTENT_VIEW_STATE, container);
                    mService.setEmbeddedContentState(activeAuthSessionId, state);
                }
            } catch (RemoteException e) {
                Log.e(TAG, "Unable to save embedded content view state", e);
            }
        }
    }

    /**
     * Restores the embedded content state for an authentication session.
     * @param activeAuthSessionId id for the active authentication session
     */
    @Hide
    @VisibleForTesting
    public void restoreEmbeddedContentState(long activeAuthSessionId) {
        try {
            Bundle state = mService.getEmbeddedContentState(activeAuthSessionId);
            if (state != null && mEmbeddedContent != null) {
                SparseArray<Parcelable> container = state.getSparseParcelableArray(
                        KEY_EMBEDDED_CONTENT_VIEW_STATE, Parcelable.class);
                if (container != null) {
                    mEmbeddedContent.restoreHierarchyState(container);
                }
            }
        } catch (RemoteException e) {
            Log.e(TAG, "Unable to restore embedded content state", e);
        }
    }

    private void registerActivityLifecycleCallbacks() {
        if (mActivityLifecycleCallbacks != null) {
            return;
        }

        Context appContext = mContext.getApplicationContext();
        if (appContext instanceof Application application) {
            mActivityLifecycleCallbacks = new Application.ActivityLifecycleCallbacks() {
                @Override
                public void onActivityCreated(Activity activity, Bundle savedInstanceState) {}

                @Override
                public void onActivityStarted(Activity activity) {}

                @Override
                public void onActivityResumed(Activity activity) {}

                @Override
                public void onActivityPaused(Activity activity) {}

                @Override
                public void onActivityStopped(Activity activity) {}

                @Override
                public void onActivitySaveInstanceState(Activity activity, Bundle outState) {}

                @Override
                public void onActivityDestroyed(Activity activity) {
                    if (mEmbeddedContent == null) return;

                    Context viewContext = mEmbeddedContent.getContext();
                    Activity viewActivity = null;
                    Context currentContext = viewContext;
                    while (currentContext instanceof ContextWrapper) {
                        if (currentContext instanceof Activity) {
                            viewActivity = (Activity) currentContext;
                            break;
                        }
                        currentContext = ((ContextWrapper) currentContext).getBaseContext();
                    }
                    if (activity == viewActivity) {
                        saveEmbeddedContentState();
                        unregisterActivityLifecycleCallbacks();
                    }
                }
            };
            application.registerActivityLifecycleCallbacks(mActivityLifecycleCallbacks);
        }
    }

    private void unregisterActivityLifecycleCallbacks() {
        Context appContext = mContext.getApplicationContext();
        if (mActivityLifecycleCallbacks != null
                && (appContext instanceof Application application)) {
            application.unregisterActivityLifecycleCallbacks(mActivityLifecycleCallbacks);
        }
    }

    private void matchStyle() {
        BiometricPromptStyleSpec spec = mBiometricPrompt.getStyleSpecInternal();
        if (spec == null || mEmbeddedContent == null) {
            Log.w(TAG, "Failed to match style, style spec or embedded content is null");
            return;
        }

        if (spec.getCornerRadius() > 0) {
            mCornerRadius = spec.getCornerRadius();
            mEmbeddedContent.invalidateOutline();
        }
    }

    private boolean isTwoPaneLandscape(int rotation) {
        boolean isLargeScreen = mContext.getResources().getConfiguration()
                .smallestScreenWidthDp >= 600;
        return !isLargeScreen
                && (rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_270);
    }

    private void showEmbeddedContent(int hostDisplayId, IBinder hostToken, int maxWidth,
            int maxHeight) {
        mContext.getMainExecutor().execute(() -> {
            DisplayManager dm = mContext.getSystemService(DisplayManager.class);
            Display targetDisplay = dm != null ? dm.getDisplay(hostDisplayId) : null;
            int rotation = targetDisplay != null ? targetDisplay.getRotation() : -1;
            boolean rotationChanged = mCurrentRotation != -1 && mCurrentRotation != rotation;

            Log.d(TAG, "showEmbeddedContent: hostDisplayId=" + hostDisplayId + ", maxWidth="
                    + maxWidth + ", maxHeight=" + maxHeight + ", rotation=" + rotation);

            boolean hostChanged = false;
            // If the hostToken or rotation has changed, release the previous host and reset the
            // content view.
            if (mSurfaceControlViewHost != null
                    && (!Objects.equals(mCurrentHostToken, hostToken) || rotationChanged)) {
                Log.d(TAG, "Releasing previous SurfaceControlViewHost due to host token or"
                        + " rotation change");
                mSurfaceControlViewHost.release();
                mSurfaceControlViewHost = null;
                mEmbeddedContent = null;
                mEmbeddedContentWidth = 0;
                mEmbeddedContentHeight = 0;
                mHasReportedSurfacePackage = false;
                hostChanged = true;
            }

            mCurrentHostToken = hostToken;
            mCurrentRotation = rotation;

            if (mWaitingForPausedLayout && maxHeight > mInitialOccludedMaxHeight) {
                mWaitingForPausedLayout = false;
                mInitialOccludedMaxHeight = 0;
            }

            if (mEmbeddedContent == null && mEmbeddedContentFactory != null) {
                if (targetDisplay == null) {
                    Log.e(TAG, "Target display is null, cannot create display context for "
                            + "embedded content.");
                    return;
                }
                Context windowContext = mContext.createDisplayContext(targetDisplay)
                        .createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION, null);

                mEmbeddedContent = mEmbeddedContentFactory.createView(windowContext);
                if (mBiometricPrompt.getExistingAuthSessionIdInternal()
                        != BIOMETRIC_REQUEST_ID_UNSET) {
                    restoreEmbeddedContentState(
                            mBiometricPrompt.getExistingAuthSessionIdInternal());
                }
            }

            if (mEmbeddedContent == null) {
                Log.e(TAG, "Failed to create embedded content view from provided "
                        + "EmbeddedContentFactory.");
                return;
            }

            if (mEmbeddedContentLayoutChangeListener != null && mEmbeddedContent != null) {
                mEmbeddedContent.removeOnLayoutChangeListener(mEmbeddedContentLayoutChangeListener);
                if (mEmbeddedContent instanceof ViewGroup) {
                    ViewGroup group = (ViewGroup) mEmbeddedContent;
                    for (int i = 0; i < group.getChildCount(); i++) {
                        group.getChildAt(i).removeOnLayoutChangeListener(
                                mEmbeddedContentLayoutChangeListener);
                    }
                }
            }

            mEmbeddedContentLayoutChangeListener =
                    (v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
                        boolean isTwoPane = isTwoPaneLandscape(rotation);
                        int widthMeasureSpec = View.MeasureSpec.makeMeasureSpec(maxWidth,
                                isTwoPane ? View.MeasureSpec.AT_MOST : View.MeasureSpec.EXACTLY);
                        int heightMeasureSpec = View.MeasureSpec.makeMeasureSpec(maxHeight,
                                isTwoPane ? View.MeasureSpec.EXACTLY : View.MeasureSpec.AT_MOST);
                        mEmbeddedContent.measure(widthMeasureSpec, heightMeasureSpec);
                        int measuredWidth = mEmbeddedContent.getMeasuredWidth();
                        int measuredHeight = mEmbeddedContent.getMeasuredHeight();

                        if (mEmbeddedContent instanceof ViewGroup) {
                            ViewGroup group = (ViewGroup) mEmbeddedContent;
                            for (int i = 0; i < group.getChildCount(); i++) {
                                View child = group.getChildAt(i);
                                child.measure(widthMeasureSpec, heightMeasureSpec);
                                if (child.getMeasuredHeight() > 0) {
                                    measuredHeight = Math.max(
                                            measuredHeight, child.getMeasuredHeight());
                                }
                                if (child.getMeasuredWidth() > 0) {
                                    measuredWidth = Math.max(
                                            measuredWidth, child.getMeasuredWidth());
                                }
                            }
                        }

                        int targetWidth = isTwoPane
                                ? (measuredWidth > 0
                                        ? Math.min(measuredWidth, maxWidth) : (right - left))
                                : maxWidth;
                        int targetHeight = isTwoPane
                                ? maxHeight
                                : (measuredHeight > 0
                                        ? Math.min(measuredHeight, maxHeight) : (bottom - top));

                        if (mStartMode == START_MODE_IMMEDIATE_UNLESS_OCCLUDED
                                && !mHasEvaluatedOcclusion) {
                            boolean isOccluded = checkContentOccluded(mEmbeddedContent, maxWidth,
                                    maxHeight, rotation);
                            checkOcclusionAndPauseIfNeeded(isOccluded, targetWidth, targetHeight);
                        }

                        boolean isMeasured = targetWidth > 0 && targetHeight > 0;
                        boolean widthChanged = mEmbeddedContentWidth != targetWidth;
                        boolean heightChanged = mEmbeddedContentHeight != targetHeight;
                        if (mWaitingForPausedLayout && maxHeight > mInitialOccludedMaxHeight) {
                            mWaitingForPausedLayout = false;
                            mInitialOccludedMaxHeight = 0;
                        }
                        if (isMeasured && canReportSurfacePackage()
                                && (widthChanged || heightChanged || !mHasReportedSurfacePackage)) {
                            mEmbeddedContentWidth = targetWidth;
                            mEmbeddedContentHeight = targetHeight;
                            if (mSurfaceControlViewHost != null) {
                                mSurfaceControlViewHost.relayout(mEmbeddedContentWidth,
                                        mEmbeddedContentHeight);
                                mEmbeddedContent.invalidateOutline();
                                mEmbeddedContent.sendAccessibilityEvent(
                                        AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED);
                                try {
                                    long activeSessionId =
                                            mBiometricPrompt.getExistingAuthSessionIdInternal();
                                    if (activeSessionId != BIOMETRIC_REQUEST_ID_UNSET) {
                                        mService.onSurfacePackageAvailable(
                                                mBiometricPrompt.getTokenInternal(),
                                                activeSessionId,
                                                mSurfaceControlViewHost.getSurfacePackage(),
                                                mEmbeddedContentWidth,
                                                mEmbeddedContentHeight
                                        );
                                        mHasReportedSurfacePackage = true;
                                    }
                                } catch (RemoteException e) {
                                    Log.e(TAG, "RemoteException in onSurfacePackageAvailable: ", e);
                                }
                            } else {
                                Log.w(TAG, "SurfaceControlViewHost is null, cannot "
                                        + "relayout/report surface package");
                            }
                        }
                    };
            if (mEmbeddedContent != null) {
                mEmbeddedContent.addOnLayoutChangeListener(mEmbeddedContentLayoutChangeListener);
                if (mEmbeddedContent instanceof ViewGroup) {
                    ViewGroup group = (ViewGroup) mEmbeddedContent;
                    for (int i = 0; i < group.getChildCount(); i++) {
                        group.getChildAt(i).addOnLayoutChangeListener(
                                mEmbeddedContentLayoutChangeListener);
                    }
                }
            }

            if (mSurfaceControlViewHost == null) {
                Log.d(TAG, "Creating new SurfaceControlViewHost with initial maxWidth="
                        + maxWidth + ", maxHeight=" + maxHeight);
                mSurfaceControlViewHost = new SurfaceControlViewHost(mEmbeddedContent.getContext(),
                        targetDisplay, hostToken);
                hostChanged = true;

                boolean isTwoPane = isTwoPaneLandscape(rotation);
                int initialWidth = isTwoPane
                        ? WindowManager.LayoutParams.WRAP_CONTENT : maxWidth;
                int initialHeight = isTwoPane
                        ? maxHeight : WindowManager.LayoutParams.WRAP_CONTENT;

                WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                        initialWidth, initialHeight,
                        WindowManager.LayoutParams.TYPE_APPLICATION,
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                                | WindowManager.LayoutParams.FLAG_LAYOUT_INSET_DECOR,
                        PixelFormat.TRANSPARENT);

                if (isTwoPane && rotation == Surface.ROTATION_90) {
                    lp.gravity = Gravity.RIGHT | Gravity.CENTER_VERTICAL;
                } else if (isTwoPane && rotation == Surface.ROTATION_270) {
                    lp.gravity = Gravity.LEFT | Gravity.CENTER_VERTICAL;
                } else {
                    lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
                }

                BiometricPromptStyleSpec spec = mBiometricPrompt.getStyleSpecInternal();
                if (spec != null && spec.getCornerRadius() > 0) {
                    mCornerRadius = spec.getCornerRadius();
                } else if (mCornerRadius <= 0) {
                    mCornerRadius = (int) TypedValue.applyDimension(
                            TypedValue.COMPLEX_UNIT_DIP, DEFAULT_CORNER_RADIUS_DP,
                                    mContext.getResources().getDisplayMetrics());
                }

                mEmbeddedContent.setOutlineProvider(new ViewOutlineProvider() {
                    @Override
                    public void getOutline(View view, Outline outline) {
                        int rotation = mCurrentRotation;
                        if (rotation == -1 && view.getContext().getDisplay() != null) {
                            rotation = view.getContext().getDisplay().getRotation();
                        }
                        if (rotation == -1) {
                            rotation = Surface.ROTATION_0;
                        }

                        boolean isTwoPane = isTwoPaneLandscape(rotation);
                        if (isTwoPane && rotation == Surface.ROTATION_90) {
                            outline.setRoundRect(0, 0, view.getWidth() + mCornerRadius,
                                    view.getHeight(), mCornerRadius);
                        } else if (isTwoPane && rotation == Surface.ROTATION_270) {
                            outline.setRoundRect(-mCornerRadius, 0, view.getWidth(),
                                    view.getHeight(), mCornerRadius);
                        } else {
                            outline.setRoundRect(0, 0, view.getWidth(),
                                    view.getHeight() + mCornerRadius, mCornerRadius);
                        }
                    }
                });
                mEmbeddedContent.setClipToOutline(true);
                mSurfaceControlViewHost.setView(mEmbeddedContent, lp);
            }

            boolean isTwoPane = isTwoPaneLandscape(rotation);

            int widthMeasureSpec = View.MeasureSpec.makeMeasureSpec(maxWidth,
                    isTwoPane ? View.MeasureSpec.AT_MOST : View.MeasureSpec.EXACTLY);
            int heightMeasureSpec = View.MeasureSpec.makeMeasureSpec(maxHeight,
                    isTwoPane ? View.MeasureSpec.EXACTLY : View.MeasureSpec.AT_MOST);

            mEmbeddedContent.measure(widthMeasureSpec, heightMeasureSpec);
            int measuredWidth = mEmbeddedContent.getMeasuredWidth();
            int measuredHeight = mEmbeddedContent.getMeasuredHeight();

            if (mEmbeddedContent instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) mEmbeddedContent;
                for (int i = 0; i < group.getChildCount(); i++) {
                    View child = group.getChildAt(i);
                    child.measure(widthMeasureSpec, heightMeasureSpec);
                    if (child.getMeasuredHeight() > 0) {
                        measuredHeight = Math.max(measuredHeight, child.getMeasuredHeight());
                    }
                    if (child.getMeasuredWidth() > 0) {
                        measuredWidth = Math.max(measuredWidth, child.getMeasuredWidth());
                    }
                }
            }

            boolean isContentMeasured = measuredWidth > 0 && measuredHeight > 0;
            int layoutWidth;
            int layoutHeight;

            if (isTwoPane) {
                layoutWidth = measuredWidth > 0 ? Math.min(measuredWidth, maxWidth) : maxWidth;
                layoutHeight = maxHeight;
            } else {
                layoutWidth = maxWidth;
                layoutHeight = measuredHeight > 0 ? Math.min(measuredHeight, maxHeight) : maxHeight;
            }

            if (mStartMode == START_MODE_IMMEDIATE_UNLESS_OCCLUDED
                    && !mHasEvaluatedOcclusion) {
                boolean isOccluded = checkContentOccluded(mEmbeddedContent, maxWidth, maxHeight,
                        rotation);
                checkOcclusionAndPauseIfNeeded(isOccluded, layoutWidth, layoutHeight);
            }

            boolean dimensionsChanged =
                    mEmbeddedContentWidth != layoutWidth || mEmbeddedContentHeight != layoutHeight;

            if (dimensionsChanged) {
                mEmbeddedContentWidth = layoutWidth;
                mEmbeddedContentHeight = layoutHeight;
            }

            if (dimensionsChanged || hostChanged) {
                Log.d(TAG, "Relayouting SurfaceControlViewHost with mEmbeddedContentWidth="
                        + mEmbeddedContentWidth + ", mEmbeddedContentHeight="
                        + mEmbeddedContentHeight);
                mSurfaceControlViewHost.relayout(mEmbeddedContentWidth, mEmbeddedContentHeight);
                mEmbeddedContent.forceLayout();
                mEmbeddedContent.invalidate();
                mEmbeddedContent.sendAccessibilityEvent(
                        AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED);
            } else {
                mEmbeddedContent.forceLayout();
                mEmbeddedContent.invalidate();
                mEmbeddedContent.requestLayout();
            }

            boolean canReportSurfacePackage =
                    (mStartMode != START_MODE_IMMEDIATE_UNLESS_OCCLUDED
                            || mHasEvaluatedOcclusion)
                    && !mWaitingForPausedLayout;
            long sessionId = mBiometricPrompt.getExistingAuthSessionIdInternal();
            if (isContentMeasured && canReportSurfacePackage && layoutWidth > 0 && layoutHeight > 0
                    && sessionId != BIOMETRIC_REQUEST_ID_UNSET
                    && (dimensionsChanged || hostChanged || !mHasReportedSurfacePackage)) {
                try {
                    Log.d(TAG, "Calling onSurfacePackageAvailable with sessionId=" + sessionId
                            + ", width=" + layoutWidth + ", height=" + layoutHeight);
                    mService.onSurfacePackageAvailable(mBiometricPrompt.getTokenInternal(),
                            sessionId, mSurfaceControlViewHost.getSurfacePackage(), layoutWidth,
                            layoutHeight);
                    mHasReportedSurfacePackage = true;
                } catch (RemoteException e) {
                    Log.e(TAG, "Exception in onSurfacePackageAvailable: ", e);
                }
            }
            registerActivityLifecycleCallbacks();
            matchStyle();
        });
    }

    private static boolean canScroll(View view, int direction, boolean isVertical) {
        if (isVertical ? view.canScrollVertically(direction)
                : view.canScrollHorizontally(direction)) {
            return true;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                if (canScroll(group.getChildAt(i), direction, isVertical)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static int getUnconstrainedHeight(View view, int exactWidthSpec, int maxHeight) {
        int probeHeightSpec = View.MeasureSpec.makeMeasureSpec(maxHeight + PROBE_OFFSET,
                View.MeasureSpec.AT_MOST);
        int height = 0;
        try {
            view.measure(exactWidthSpec, probeHeightSpec);
            height = view.getMeasuredHeight();
            if (view instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) view;
                for (int i = 0; i < group.getChildCount(); i++) {
                    View child = group.getChildAt(i);
                    child.measure(exactWidthSpec, probeHeightSpec);
                    if (child.getMeasuredHeight() > 0) {
                        height = Math.max(height, child.getMeasuredHeight());
                    }
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "Exception during getUnconstrainedHeight measure probe", t);
        }
        return height;
    }

    private static int getUnconstrainedWidth(View view, int exactHeightSpec, int maxWidth) {
        int probeWidthSpec = View.MeasureSpec.makeMeasureSpec(maxWidth + PROBE_OFFSET,
                View.MeasureSpec.AT_MOST);
        int width = 0;
        try {
            view.measure(probeWidthSpec, exactHeightSpec);
            width = view.getMeasuredWidth();
            if (view instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) view;
                for (int i = 0; i < group.getChildCount(); i++) {
                    View child = group.getChildAt(i);
                    child.measure(probeWidthSpec, exactHeightSpec);
                    if (child.getMeasuredWidth() > 0) {
                        width = Math.max(width, child.getMeasuredWidth());
                    }
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "Exception during getUnconstrainedWidth measure probe", t);
        }
        return width;
    }

    private static void restoreMeasurement(View view, int widthMeasureSpec, int heightMeasureSpec) {
        if (view == null) return;
        try {
            view.measure(widthMeasureSpec, heightMeasureSpec);
            if (view instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) view;
                for (int i = 0; i < group.getChildCount(); i++) {
                    group.getChildAt(i).measure(widthMeasureSpec, heightMeasureSpec);
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "Exception during restoreMeasurement", t);
        }
    }

    private boolean checkContentOccluded(View content, int maxWidth, int maxHeight, int rotation) {
        if (maxWidth <= 0 || maxHeight <= 0 || content == null) {
            return false;
        }
        if (mHasEvaluatedOcclusion || mStartMode != START_MODE_IMMEDIATE_UNLESS_OCCLUDED) {
            return false;
        }
        boolean isTwoPane = isTwoPaneLandscape(rotation);
        boolean isOccluded;

        if (isTwoPane) {
            boolean scrollable = canScroll(content, 1, false /* isVertical */);
            int exactHeightSpec = View.MeasureSpec.makeMeasureSpec(
                    maxHeight, View.MeasureSpec.EXACTLY);
            int unconstrainedWidth = getUnconstrainedWidth(content, exactHeightSpec, maxWidth);
            isOccluded = unconstrainedWidth > maxWidth || scrollable;
        } else {
            boolean scrollable = canScroll(content, 1, true /* isVertical */);
            int exactWidthSpec = View.MeasureSpec.makeMeasureSpec(
                    maxWidth, View.MeasureSpec.EXACTLY);
            int unconstrainedHeight = getUnconstrainedHeight(content, exactWidthSpec, maxHeight);
            isOccluded = unconstrainedHeight > maxHeight || scrollable;
        }

        // Restore normal measurements on content and its direct children
        int normalWidthSpec = View.MeasureSpec.makeMeasureSpec(maxWidth,
                isTwoPane ? View.MeasureSpec.AT_MOST : View.MeasureSpec.EXACTLY);
        int normalHeightSpec = View.MeasureSpec.makeMeasureSpec(maxHeight,
                isTwoPane ? View.MeasureSpec.EXACTLY : View.MeasureSpec.AT_MOST);
        restoreMeasurement(content, normalWidthSpec, normalHeightSpec);

        return isOccluded;
    }

    private void checkOcclusionAndPauseIfNeeded(boolean isOccluded, int targetWidth,
            int targetHeight) {
        if (mHasEvaluatedOcclusion || mStartMode != START_MODE_IMMEDIATE_UNLESS_OCCLUDED) {
            return;
        }

        if (isOccluded) {
            mHasEvaluatedOcclusion = true;
            mWaitingForPausedLayout = true;
            mInitialOccludedMaxHeight = targetHeight;
            Log.d(TAG, "Content is occluded for START_MODE_IMMEDIATE_UNLESS_OCCLUDED, "
                    + "pausing auth");
            try {
                if (mBiometricPrompt.getExistingAuthSessionIdInternal()
                        != BIOMETRIC_REQUEST_ID_UNSET) {
                    pauseAuthentication();
                }
            } catch (Exception e) {
                Log.e(TAG, "Failed to pause authentication upon occlusion detection", e);
            }
        } else if (targetWidth > 0 && targetHeight > 0 && mEmbeddedContent != null
                && mEmbeddedContent.isLaidOut()) {
            mHasEvaluatedOcclusion = true;
            mWaitingForPausedLayout = false;
        }
    }

    private boolean isDesktop() {
        return mContext.getPackageManager().hasSystemFeature(PackageManager.FEATURE_PC);
    }

    private void removeEmbeddedContentIfNeeded() {
        mContext.getMainExecutor().execute(() -> {
            unregisterActivityLifecycleCallbacks();
            mHasEvaluatedOcclusion = false;
            mWaitingForPausedLayout = false;
            mInitialOccludedMaxHeight = 0;
            if (mEmbeddedContent != null && mEmbeddedContentLayoutChangeListener != null) {
                mEmbeddedContent.removeOnLayoutChangeListener(mEmbeddedContentLayoutChangeListener);
                mEmbeddedContentLayoutChangeListener = null;
                mEmbeddedContent = null;
            }

            if (mSurfaceControlViewHost != null) {
                mSurfaceControlViewHost.release();
                mSurfaceControlViewHost = null;
                mHasReportedSurfacePackage = false;
            }
        });
    }

    /**
     * Callback structure provided to {@link EmbeddedBiometricPrompt#startAuthenticationSession(
     * CancellationSignal, int, Executor, AuthenticationCallback)}. Users must provide an
     * implementation of this for listening to authentication events.
     */
    @FlaggedApi(FLAG_EMBEDDED_BP_API)
    public abstract static class AuthenticationCallback {
        /**
         * Called when the authentication session has started.
         * @param sessionId The session id for this authentication operation.
         */
        public void onSessionStarted(long sessionId) {}

        /**
         * Called when an unrecoverable error has been encountered and the operation is complete.
         * No further actions will be made on this object.
         *
         * <p>Note that when the user triggers a back gesture, {@link #onBackPressed()} is called
         * instead of this method.
         *
         * @param errorCode An integer from {@link BiometricConstants.Errors} identifying the error
         *                  message
         * @param errString A human-readable error string that can be shown on an UI
         */
        public void onAuthenticationError(int errorCode, @NonNull CharSequence errString) {}

        /**
         * Called when a recoverable error has been encountered during authentication. The help
         * string is provided to give the user guidance for what went wrong, such as "Sensor dirty,
         * please clean it."
         * @param helpCode An integer from {@link BiometricFaceConstants.FaceAcquired} or
         * {@link BiometricFingerprintConstants.FingerprintAcquired} corresponding to
         * a known error message.
         * @param helpString A human-readable string that can be shown on an UI
         */
        public void onAuthenticationHelp(int helpCode, @NonNull CharSequence helpString) {}

        /**
         * Called when a biometric is recognized.
         * @param result An object containing authentication-related data
         */
        public void onAuthenticationSucceeded(
                @NonNull BiometricPrompt.AuthenticationResult result) {}

        /**
         * Called when a biometric is valid but not recognized.
         */
        public void onAuthenticationFailed() {}

        /**
         * Called when the authentication session has been paused.
         */
        public void onAuthenticationPaused() {}

        /**
         * Called when the authentication session has been resumed.
         */
        public void onAuthenticationResumed() {}

        /**
         * Called when the user taps outside the bounds of the prompt.
         *
         * <p>Note that calling this method does not automatically dismiss the prompt or terminate
         * the authentication session. If you wish to terminate authentication, you must explicitly
         * cancel using the {@link android.os.CancellationSignal} provided when starting the
         * session.
         */
        public void onTappedOutside() {}

        /**
         * Called when the user triggers a back gesture or back key press.
         *
         * <p>Note that when a back gesture is triggered, the prompt is automatically dismissed
         * and the authentication session is terminated. Unlike standard {@link BiometricPrompt},
         * this callback is invoked directly instead of
         * {@link #onAuthenticationError(int, CharSequence)} with
         * {@link BiometricPrompt#BIOMETRIC_ERROR_USER_CANCELED}.
         */
        public void onBackPressed() {}
    }
}