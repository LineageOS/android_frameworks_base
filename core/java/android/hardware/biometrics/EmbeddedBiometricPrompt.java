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
import static android.hardware.biometrics.BiometricConstants.BIOMETRIC_REQUEST_ID_UNSET;
import static android.hardware.biometrics.Flags.FLAG_EMBEDDED_BP_API;

import android.annotation.CallbackExecutor;
import android.annotation.DrawableRes;
import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.RequiresPermission;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Bitmap;
import android.os.CancellationSignal;
import android.os.IBinder;
import android.os.RemoteException;
import android.os.ServiceManager;
import android.view.View;

import com.android.internal.annotations.VisibleForTesting;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.List;
import java.util.concurrent.Executor;

/**
 * The embedded version of {@link BiometricPrompt} that allows client apps to pass in content to
 * display above the biometric prompt as a connected sheet.
 */
@FlaggedApi(FLAG_EMBEDDED_BP_API)
public final class EmbeddedBiometricPrompt implements BiometricPrompt.EmbeddedPromptDelegate {
    private static final String TAG = "EmbeddedBiometricPrompt";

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
    // TODO(b/492292269): This field is used for retrieving the executor for showing and hiding
    // the embedded content, and getting the application context to register activity lifecycle
    // callbacks
    private final Context mContext;
    // TODO(b/492293171): This field is used for retrieving the current authentication session id
    // and restoring an existing authentication session, as well as saving and restoring the
    // state of the embedded content
    private final IAuthService mService;
    private AuthenticationCallback mAuthenticationCallback;
    private EmbeddedContentFactory mEmbeddedContentFactory;

    private EmbeddedBiometricPrompt(BiometricPrompt biometricPrompt, Context context,
            IAuthService service, AuthenticationCallback callback) {
        mBiometricPrompt = biometricPrompt;
        mContext = context;
        mService = service;
        mAuthenticationCallback = callback;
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
        @RequiresPermission(anyOf = {
                android.Manifest.permission.TEST_BIOMETRIC,
                android.Manifest.permission.USE_BIOMETRIC_INTERNAL})
        public Builder setService(@NonNull IAuthService service) {
            mPromptBuilder.setService(service);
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
     * @param executor An executor to handle callback events.
     * @param callback An object to receive authentication events.
     */
    @FlaggedApi(FLAG_EMBEDDED_BP_API)
    public void startAuthenticationSession(@NonNull CancellationSignal cancel,
            @NonNull @CallbackExecutor Executor executor,
            @StartMode int startMode,
            @NonNull AuthenticationCallback callback) {
        mAuthenticationCallback = callback;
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
        // TODO (b/492290814, b/492291599): Implement showing embedded content
    }

    /**
     * Callback structure provided to {@link EmbeddedBiometricPrompt#startAuthenticationSession(
     * CancellationSignal, Executor, int, AuthenticationCallback)}. Users must provide an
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
    }
}