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

package android.service.personalcontext;

import static java.util.Objects.requireNonNull;

import android.Manifest;
import android.annotation.BroadcastBehavior;
import android.annotation.CallbackExecutor;
import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.RequiresNoPermission;
import android.annotation.RequiresPermission;
import android.annotation.SdkConstant;
import android.annotation.SystemApi;
import android.annotation.SystemService;
import android.annotation.TestApi;
import android.annotation.UserHandleAware;
import android.app.assist.ActivityId;
import android.app.personalcontext.understander.FeedbackRequest;
import android.app.personalcontext.understander.RegistrationResponse;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelUuid;
import android.os.RemoteException;
import android.os.ResultReceiver;
import android.provider.Settings;
import android.service.personalcontext.embedded.InsightSurfaceClientInfo;
import android.service.personalcontext.embedded.InsightVisualizerSession;
import android.service.personalcontext.hint.ContextHint;
import android.service.personalcontext.hint.ContextHintWrapper;
import android.service.personalcontext.hint.HintConversionUtils;
import android.service.personalcontext.hint.PublishedContextHint;
import android.service.personalcontext.insight.ContextInsight;
import android.service.personalcontext.insight.ContextInsightWrapper;
import android.service.personalcontext.insight.InsightConversionUtils;
import android.service.personalcontext.insight.PromptRequest;
import android.service.personalcontext.insight.PromptResponse;
import android.service.personalcontext.insight.PublishedContextInsight;
import android.service.personalcontext.insight.interaction.InsightEvent;
import android.service.personalcontext.insight.interaction.ReturnHintReport;
import android.util.Log;
import android.view.autofill.AutofillId;

import com.android.internal.annotations.VisibleForTesting;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executor;

/**
 * Client facing access to the PersonalContext service.
 *
 * <p>The PersonalContext service is a framework for securely gathering device context (such as
 * screen context and device state changes) and delivering it to a set of system configured
 * components to combine and infer personalized information and actions. The personalized contextual
 * information used by the PersonalContext service is implementation specific to the participating
 * component. The resulting output is shown in contextually relevant environment, such as
 * notification replies or auto-fill suggestions.
 *
 * <p>The service accepts a flow of contextual details from activity on the device, such as
 * notifications and screen content. This data is used by a set of components to determine relevant
 * information and suggestions for the user. The incoming data takes the form of various
 * {@link ContextHint} subclasses, each tailored to a particular captured data type. Entities
 * both inside and outside the PersonalContext service through
 * {@link #publishTriggeringHint(List, List)} and its variants.
 *
 * <p>Often times, the publisher might know that the results should be delivered to a particular
 * surface to render. For example, {@link android.service.personalcontext.hint.NotificationHint} can
 * lead to actions or suggestions within the notification shade. In these cases, the surface can
 * be targeted by the publisher to receiving the results by specifying the
 * {@link RenderToken} associated with the surface's renderer.
 *
 * <p>Core PersonalContext entities and roles:
 * <ul>
 *     <li><strong>{@link ContextHint}</strong> implementations are the input into the
 *     PersonalContext service. Each subclass captures domain specific information about a
 *     particular device activity, such as {@link android.service.personalcontext.hint.CallHint}.
 *     </li>
 *     <li><strong>@link {@link ContextInsight}</strong> represents information and actions derived
 *     from {@link ContextHint}s. This information is domain agnostic, allowing for display in
 *     different environments.</li>
 *     <li><strong>{@link android.service.personalcontext.refiner.HintRefinerService}</strong>
 *     receive {@link ContextHint}s and have the opportunity to generate {@link ContextHint}s based
 *     on the input data.</li>
 *     <li><strong>{@link android.service.personalcontext.understander.ContextUnderstanderService}
 *     </strong>
 *     is downstream from {@link android.service.personalcontext.refiner.HintRefinerService}s
 *     receiving all generated {@link ContextHint}s based on its specified
 *     {@link android.service.personalcontext.hint.HintFilter}. An understander service is not
 *     required to produce {@link ContextInsight}s from the inbound {@link ContextHint}s and
 *     may produce {@link ContextInsight}s by calling {@link #publishInsight(List)} at any
 *     time.</li>
 *     <li><strong>{@link android.service.personalcontext.renderer.InsightRendererService}
 *     </strong>
 *     handle showing resulting {@link ContextInsight}s. Renderers integrate with their given
 *     surfaces, such as notifications and auto-fill suggestions.</li>
 *     <li><strong>{@link RenderToken}</strong> allow for {@link ContextHint} publishers to
 *     specify the {@link android.service.personalcontext.renderer.InsightRendererService} that
 *     should any {@link ContextInsight} generated from the hint.</li>
 *  </ul>
 */
@FlaggedApi(Flags.FLAG_ENABLE_PERSONAL_CONTEXT_SERVICE)
@SystemService(Context.PERSONAL_CONTEXT_SERVICE)
@SystemApi
public final class PersonalContextManager {
    /** The name of the Personal Context service. */
    // TODO(b/492278434): deprecate then remove this redundant constant
    public static final String PERSONAL_CONTEXT_SERVICE = "personal_context";

    private static final String TAG = "PersonalContextManager";

    /**
     * Intent that is broadcast when the state of {@link #isEnabled()} changes.
     * This broadcast is only sent to registered receivers.
     */
    @SdkConstant(SdkConstant.SdkConstantType.BROADCAST_INTENT_ACTION)
    @BroadcastBehavior(protectedBroadcast = true)
    @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
    public static final String ACTION_PERSONAL_CONTEXT_ENABLED_CHANGED =
            "android.service.personalcontext.action.PERSONAL_CONTEXT_ENABLED_CHANGED";

    /**
     * Activity Action: Prompt the user to approve enabling a Personal Context Understander.
     *
     * <p>Input: The Intent must contain {@link #EXTRA_PERSONAL_CONTEXT_UNDERSTANDER_COMPONENT} as a
     * {@link ComponentName} extra specifying the understander to enable. It may also optionally
     * contain {@link #EXTRA_PERSONAL_CONTEXT_UNDERSTANDER_TYPE} as an integer extra.
     */
    @SdkConstant(SdkConstant.SdkConstantType.ACTIVITY_INTENT_ACTION)
    @FlaggedApi(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    public static final String ACTION_REQUEST_ENABLE_PERSONAL_CONTEXT_UNDERSTANDER =
            "android.service.personalcontext.action.REQUEST_ENABLE_PERSONAL_CONTEXT_UNDERSTANDER";

    /**
     * Intent Extra: The {@link ComponentName} of the Personal Context Understander to enable.
     *
     * <p>This is a {@link ComponentName} extra.
     */
    @FlaggedApi(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    public static final String EXTRA_PERSONAL_CONTEXT_UNDERSTANDER_COMPONENT =
            "android.service.personalcontext.extra.PERSONAL_CONTEXT_UNDERSTANDER_COMPONENT";

    /**
     * Intent Extra: The integer type of the Personal Context Understander.
     *
     * <p>This is an integer extra.
     */
    @FlaggedApi(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    public static final String EXTRA_PERSONAL_CONTEXT_UNDERSTANDER_TYPE =
            "android.service.personalcontext.extra.PERSONAL_CONTEXT_UNDERSTANDER_TYPE";

    /**
     * Intent Extra: The name of the extra storing the {@link FeedbackRequest} in the bundle
     * that the understander's feedback activity is started with.
     */
    @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
    public static final String EXTRA_FEEDBACK_REQUEST =
            "android.service.personalcontext.extra.FEEDBACK_REQUEST";

    /**
     * Intent Extra: The chosen {@link ContextInsight} from a prompt.
     *
     * <p>This is a {@link ContextInsight} extra.
     */
    @Hide
    public static final String EXTRA_PROMPT_CHOSEN_INSIGHT =
            "android.service.personalcontext.extra.PROMPT_CHOSEN_INSIGHT";

    /**
     * Intent Extra: The {@link PromptRequest} associated with a prompt.
     *
     * <p>This is a {@link PromptRequest} extra.
     */
    @SystemApi
    @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
    public static final String EXTRA_PROMPT_REQUEST =
            "android.service.personalcontext.extra.PROMPT_REQUEST";

    /**
     * Activity Action: Start an activity that prompts the user with understander-specific
     * consent information.
     *
     * <p>This action is handled by an activity in the package of the understander component.
     * If no activity is specified, this consent introduction is skipped and the user is directly
     * prompted with system consent dialog for the understander.
     *
     * <p>The result of this activity should be passed back through the
     * {@link android.os.ResultReceiver} stored in
     * {@link #EXTRA_PERSONAL_CONTEXT_UNDERSTANDER_CONSENT_INTRO_RESULT_RECEIVER} extra.
     */
    @SystemApi
    @FlaggedApi(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    @SdkConstant(SdkConstant.SdkConstantType.ACTIVITY_INTENT_ACTION)
    public static final String ACTION_LAUNCH_PERSONAL_CONTEXT_UNDERSTANDER_CONSENT_INTRO =
            "android.service.personalcontext.action"
                    + ".LAUNCH_PERSONAL_CONTEXT_UNDERSTANDER_CONSENT_INTRO";

    /**
     * The name of the extra passed to an activity that contains a
     * {@link android.app.personalcontext.understander.RegistrationRequest} to reference
     * in responding the registration intro step.
     */
    @SystemApi
    @FlaggedApi(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    public static final String EXTRA_PERSONAL_CONTEXT_UNDERSTANDER_CONSENT_INTRO_REQUEST =
            "android.service.personalcontext.extra"
                    + ".PERSONAL_CONTEXT_UNDERSTANDER_CONSENT_INTRO_REQUEST";

    private final Context mContext;
    private final IPersonalContextManager mService;
    private final PersonalContextManagerMetadata mMetadata;
    private final ArrayList<UnderstanderCallbackWrapper> mUnderstanderCallbacks =
            new ArrayList<>();
    private ContentObserver mUnderstanderObserver;
    private final List<PersonalContextEnabledChangedListenerWrapper>
            mEnabledChangedListeners = new ArrayList<>();
    private ContentObserver mEnabledChangedObserver;
    private final List<PersonalContextModeChangedListenerWrapper>
            mModeChangedListeners = new ArrayList<>();
    private BroadcastReceiver mModeChangedReceiver;
    private final SettingsProvider mDefaultSettingsProvider = new SettingsProvider() {
        @Override
        public String getString(String name) {
            return Settings.Secure.getStringForUser(
                    mContext.getContentResolver(), name, mContext.getUserId());
        }

        @Override
        public void registerContentObserver(Uri uri, ContentObserver observer) {
            mContext.getContentResolver().registerContentObserver(
                    uri, false, observer, mContext.getUserId());
        }

        @Override
        public void unregisterContentObserver(ContentObserver observer) {
            mContext.getContentResolver().unregisterContentObserver(observer);
        }
    };
    private SettingsProvider mSettingsProvider = mDefaultSettingsProvider;

    @Hide
    @VisibleForTesting
    public interface SettingsProvider {
        /**
         * Returns the string value for the given setting.
         */
        String getString(String name);

        /**
         * Registers a content observer for the given URI.
         */
        void registerContentObserver(Uri uri, ContentObserver observer);

        /**
         * Unregisters a content observer.
         */
        void unregisterContentObserver(ContentObserver observer);
    }

    /**
     * Sets the SettingsProvider for testing.
     */
    @Hide
    @VisibleForTesting
    public void setSettingsProviderForTesting(@Nullable SettingsProvider settingsProvider) {
        if (settingsProvider == null) {
            mSettingsProvider = mDefaultSettingsProvider;
        } else {
            mSettingsProvider = settingsProvider;
        }
    }

    @Hide
    public PersonalContextManager(
            @NonNull Context context, @NonNull IPersonalContextManager service) {
        mContext = context;
        mService = service;
        mMetadata = new PersonalContextManagerMetadata(context);
        if (Log.isLoggable(TAG, Log.DEBUG)) {
            Log.d(TAG, "Set up service: " + mService);
        }
    }

    /**
     * Returns whether the Personal Context service is enabled system-wide.
     */
    @UserHandleAware(
            requiresPermissionIfNotCaller = android.Manifest.permission.INTERACT_ACROSS_USERS)
    @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
    @RequiresNoPermission
    public boolean isEnabled() {
        try {
            return mService.isEnabled(mMetadata);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Set whether the Personal Context service is enabled system-wide.
     * @param enabled whether to enable or disable the service
     */
    @UserHandleAware(
            requiresPermissionIfNotCaller = android.Manifest.permission.INTERACT_ACROSS_USERS)
    @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
    @RequiresPermission(Manifest.permission.PERSONAL_CONTEXT_WRITE_SETTINGS)
    public void setEnabled(boolean enabled) {
        try {
            mService.setEnabled(mMetadata, enabled);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Callback interface to receive updates when personal context mode for an
     * application changes.
     */
    @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
    public interface OnPersonalContextModeChangedListener {
        /**
         * Called when the personal context mode for the target application changes.
         *
         * @param packageName package name of the application whose setting changed
         */
        void onPersonalContextModeChanged(@NonNull String packageName);
    }

    private static final class PersonalContextEnabledChangedListenerWrapper {
        final Executor mExecutor;
        final Runnable mListener;

        PersonalContextEnabledChangedListenerWrapper(
                Executor executor, Runnable listener) {
            mExecutor = executor;
            mListener = listener;
        }
    }

    private static final class PersonalContextModeChangedListenerWrapper {
        final Executor mExecutor;
        final String mPackageName;
        final OnPersonalContextModeChangedListener mListener;

        PersonalContextModeChangedListenerWrapper(
                String packageName,
                Executor executor,
                OnPersonalContextModeChangedListener listener) {
            mPackageName = packageName;
            mExecutor = executor;
            mListener = listener;
        }
    }



    /**
     * Registers a listener to be notified when the overall personal context service
     * enabled state changes.
     *
     * @param executor the executor on which the listener will be called
     * @param listener the listener to register
     */
    @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
    public void registerOnPersonalContextEnabledChangedListener(
            @NonNull @CallbackExecutor Executor executor,
            @NonNull Runnable listener) {
        requireNonNull(executor, "executor cannot be null");
        requireNonNull(listener, "listener cannot be null");

        synchronized (mEnabledChangedListeners) {
            for (PersonalContextEnabledChangedListenerWrapper wrapper : mEnabledChangedListeners) {
                if (wrapper.mListener == listener) {
                    return;
                }
            }

            mEnabledChangedListeners.add(
                    new PersonalContextEnabledChangedListenerWrapper(executor, listener));

            if (mEnabledChangedObserver == null) {
                mEnabledChangedObserver = new ContentObserver(null) {
                    @Override
                    public void onChange(boolean selfChange, Uri uri) {
                        handlePersonalContextEnabledChanged();
                    }
                };
                mContext.getContentResolver().registerContentObserver(
                        Settings.Secure.getUriFor(Settings.Secure.PERSONAL_CONTEXT_ENABLED),
                        /* notifyForDescendants= */ false,
                        mEnabledChangedObserver,
                        mContext.getUserId());
            }
        }
    }

    /**
     * Unregisters a listener previously registered with
     * {@link #registerOnPersonalContextEnabledChangedListener}.
     *
     * @param listener the listener to unregister
     */
    @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
    public void unregisterOnPersonalContextEnabledChangedListener(
            @NonNull Runnable listener) {
        requireNonNull(listener, "listener cannot be null");

        synchronized (mEnabledChangedListeners) {
            PersonalContextEnabledChangedListenerWrapper toRemove = null;
            for (PersonalContextEnabledChangedListenerWrapper wrapper : mEnabledChangedListeners) {
                if (wrapper.mListener == listener) {
                    toRemove = wrapper;
                    break;
                }
            }

            if (toRemove != null) {
                mEnabledChangedListeners.remove(toRemove);
            }

            if (mEnabledChangedListeners.isEmpty() && mEnabledChangedObserver != null) {
                mContext.getContentResolver().unregisterContentObserver(mEnabledChangedObserver);
                mEnabledChangedObserver = null;
            }
        }
    }

    private void handlePersonalContextEnabledChanged() {
        final List<PersonalContextEnabledChangedListenerWrapper> copy;
        synchronized (mEnabledChangedListeners) {
            copy = new ArrayList<>(mEnabledChangedListeners);
        }
        for (PersonalContextEnabledChangedListenerWrapper wrapper : copy) {
            wrapper.mExecutor.execute(wrapper.mListener);
        }
    }


    /**
     * Registers a listener to be notified when the personal context mode setting for the
     * calling application changes.
     *
     * @param executor the executor on which the listener will be called
     * @param listener the listener to register
     */
    @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
    @RequiresNoPermission
    public void registerOnPersonalContextModeChangedListener(
            @NonNull @CallbackExecutor Executor executor,
            @NonNull OnPersonalContextModeChangedListener listener) {
        registerOnPersonalContextModeChangedListener(mContext.getPackageName(), executor, listener);
    }

    /**
     * Registers a listener to be notified when the personal context mode setting for a
     * specific package changes.
     *
     * <p>Querying information about a package other than the caller's package requires
     * package visibility (e.g. via {@code QUERY_ALL_PACKAGES} or {@code <queries>} in the
     * manifest).
     *
     * @param packageName package name of the application to listen for setting changes
     * @param executor the executor on which the listener will be called
     * @param listener the listener to register
     * @throws SecurityException if the caller cannot query the personal context mode for the
     *         specified package
     */
    @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
    @RequiresPermission(value = Manifest.permission.QUERY_ALL_PACKAGES, conditional = true)
    public void registerOnPersonalContextModeChangedListener(
            @NonNull String packageName,
            @NonNull @CallbackExecutor Executor executor,
            @NonNull OnPersonalContextModeChangedListener listener) {
        requireNonNull(packageName, "packageName cannot be null");
        requireNonNull(executor, "executor cannot be null");
        requireNonNull(listener, "listener cannot be null");
        // Verify caller has permission / visibility to query the personal context mode for
        // the given package before registering a listener for mode changes.
        // This getter will throw a `SecurityException` if the caller does not have permission.
        isPersonalContextModeEnabled(packageName);

        synchronized (mModeChangedListeners) {
            for (PersonalContextModeChangedListenerWrapper wrapper : mModeChangedListeners) {
                if (wrapper.mListener == listener) {
                    return;
                }
            }

            mModeChangedListeners.add(
                    new PersonalContextModeChangedListenerWrapper(
                            packageName, executor, listener));

            if (mModeChangedReceiver == null) {
                mModeChangedReceiver = new BroadcastReceiver() {
                    @Override
                    public void onReceive(Context context, Intent intent) {
                        if (Intent.ACTION_PERSONAL_CONTEXT_MODE_CHANGED.equals(
                                intent.getAction())) {
                            String targetPackage =
                                    intent.getStringExtra(Intent.EXTRA_PACKAGE_NAME);
                            handlePersonalContextModeChanged(targetPackage);
                        }
                    }
                };
                IntentFilter filter =
                        new IntentFilter(Intent.ACTION_PERSONAL_CONTEXT_MODE_CHANGED);
                mContext.registerReceiver(
                        mModeChangedReceiver, filter, Context.RECEIVER_EXPORTED);
            }
        }
    }

    /**
     * Unregisters a listener previously registered with
     * {@link #registerOnPersonalContextModeChangedListener}.
     *
     * @param listener the listener to unregister
     */
    @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
    public void unregisterOnPersonalContextModeChangedListener(
            @NonNull OnPersonalContextModeChangedListener listener) {
        requireNonNull(listener, "listener cannot be null");

        synchronized (mModeChangedListeners) {
            PersonalContextModeChangedListenerWrapper toRemove = null;
            for (PersonalContextModeChangedListenerWrapper wrapper : mModeChangedListeners) {
                if (wrapper.mListener == listener) {
                    toRemove = wrapper;
                    break;
                }
            }

            if (toRemove != null) {
                mModeChangedListeners.remove(toRemove);
            }

            if (mModeChangedListeners.isEmpty() && mModeChangedReceiver != null) {
                mContext.unregisterReceiver(mModeChangedReceiver);
                mModeChangedReceiver = null;
            }
        }
    }

    private void handlePersonalContextModeChanged(String targetPackageName) {
        final List<PersonalContextModeChangedListenerWrapper> copy;
        synchronized (mModeChangedListeners) {
            copy = new ArrayList<>(mModeChangedListeners);
        }
        for (PersonalContextModeChangedListenerWrapper wrapper : copy) {
            if (targetPackageName == null || targetPackageName.equals(wrapper.mPackageName)) {
                wrapper.mExecutor.execute(
                        () -> wrapper.mListener.onPersonalContextModeChanged(
                                wrapper.mPackageName));
            }
        }
    }

    /**
     * Returns {@code true} if personal context data collection is enabled for the calling package.
     *
     * <p>When disabled, this setting stops all data collection sources of personal context for a
     * particular application, such as from the Content Capture API and notifications content. As
     * a result, contextual information from this application will not participate in the data
     * capture and processing within the PersonalContext service, excluding this information from
     * being seen by participating components and thus restricting any PersonalContext experience
     * from including this application.
     */
    @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
    @RequiresNoPermission
    public boolean isPersonalContextModeEnabled() {
        return isPersonalContextModeEnabled(mContext.getPackageName());
    }

    /**
     * Returns {@code true} if personal context data collection is enabled for the given package.
     *
     * <p>When disabled, this setting stops all data collection sources of personal context for a
     * particular application, such as from the Content Capture API and notifications content. As
     * a result, contextual information from this application will not participate in the data
     * capture and processing within the PersonalContext service, excluding this information from
     * being seen by participating components and thus restricting any PersonalContext experience
     * from including this application.
     *
     * <p>Querying information about a package other than the caller's package requires
     * {@link android.Manifest.permission#QUERY_ALL_PACKAGES}.
     *
     * @param packageName package name of the application to read the setting for
     */
    @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
    @RequiresPermission(value = Manifest.permission.QUERY_ALL_PACKAGES, conditional = true)
    public boolean isPersonalContextModeEnabled(@NonNull String packageName) {
        try {
            return mService.isPersonalContextModeEnabled(mMetadata, packageName);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Sets whether personal context data collection is enabled for the given application.
     *
     * @param packageName package name of the application to change the setting for
     * @param enabled value for whether data collection is enabled
     * @see #isPersonalContextModeEnabled(String)
     */
    @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
    @RequiresPermission(Manifest.permission.CHANGE_PERSONAL_CONTEXT_MODE)
    public void setPersonalContextModeEnabled(@NonNull String packageName, boolean enabled) {
        try {
            mService.setPersonalContextModeEnabled(mMetadata, packageName, enabled);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Default operating mode (normal operation - allowlist/permissions enforced).
     */
    @Hide
    public static final int OPERATING_MODE_DEFAULT = 0;

    /**
     * Test operating mode (test operation - test only components, no allowlist/permissions).
     */
    @Hide
    public static final int OPERATING_MODE_TEST = 1;

    @Hide
    @IntDef({OPERATING_MODE_DEFAULT, OPERATING_MODE_TEST})
    @Target(ElementType.TYPE_USE)
    @Retention(RetentionPolicy.SOURCE)
    public @interface OperatingMode { }

    /** Destination types where personal context insights or hints can be routed. */
    @Hide
    @IntDef(
            flag = true,
            prefix = {"DESTINATION_"},
            value = {
                DESTINATION_UNKNOWN,
                DESTINATION_UNIVERSAL,
                DESTINATION_NOTIFICATION,
                DESTINATION_SCREEN_WHISPER,
                DESTINATION_REMOTE_AUTOFILL,
                DESTINATION_AUGMENTED_AUTOFILL,
                DESTINATION_EMBEDDED,
                DESTINATION_LEGACY_RENDER_TOKEN,
                DESTINATION_LEGACY_CATCH_ALL,
            })
    @Retention(RetentionPolicy.SOURCE)
    @Target(ElementType.TYPE_USE)
    public @interface Destination {}

    /**
     * Unknown destination type. The framework will never deliberately send this type. No response
     * is expected, and any response will be ignored.
     */
    @SystemApi
    @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
    public static final int DESTINATION_UNKNOWN = 0;

    /**
     * Destination for a general-purpose surface for displaying insights that is provided by the
     * device manufacturer.
     *
     * <p>This destination will only be provided to OEM understanders registered with {@link
     * UnderstanderType#UNDERSTANDER_TYPE_OEM}.
     */
    @SystemApi
    @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
    public static final int DESTINATION_UNIVERSAL = 1 << 0;

    /**
     * Destination for suggestion chips in notifications. This destination only accepts a {@link
     * android.service.personalcontext.insight.NotificationInsight}.
     */
    @SystemApi
    @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
    public static final int DESTINATION_NOTIFICATION = 1 << 1;

    /**
     * Destination for screen whispers in the status bar. This destination only accepts a {@link
     * android.service.personalcontext.insight.ScreenWhisperInsight}.
     */
    @SystemApi
    @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
    public static final int DESTINATION_SCREEN_WHISPER = 1 << 2;

    /**
     * Destination for screen whispers in the status bar that fill in text in an app's text input on
     * activation. This destination only accepts a {@link
     * android.service.personalcontext.insight.ScreenWhisperAutofillInsight}.
     */
    @SystemApi
    @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
    public static final int DESTINATION_REMOTE_AUTOFILL = 1 << 3;

    /**
     * Destination for augmented autofill responses that show inline in the IME's suggestion bar.
     * This destination only accepts a {@link
     * android.service.personalcontext.insight.AugmentedAutofillInsight}.
     */
    @SystemApi
    @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
    public static final int DESTINATION_AUGMENTED_AUTOFILL = 1 << 4;

    /**
     * Destination for an embedded visualization.
     *
     * <p>The presence of this destination indicates that the hint was sent in by a client app
     * requesting a visualization. The understander should set an {@link InsightVisualizerSession}
     * via {@link
     * android.service.personalcontext.understander.UnderstandResult.Builder#setVisualizerSession}
     * to indicate that it wants to generate a visualization for the client. The initial hint, and
     * all additional hints from the client for this session, will be provided directly to {@link
     * InsightVisualizerSession#createRemoteViewsForHints}. If an {@link InsightVisualizerSession}
     * is not provided for this destination, the visualization session will be closed.
     *
     * <p>No insight should be provided for this destination, it will be ignored.
     *
     * <p>This destination will only be provided to agent understanders registered with {@link
     * UnderstanderType#UNDERSTANDER_TYPE_AGENT}.
     */
    @SystemApi
    @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
    public static final int DESTINATION_EMBEDDED = 1 << 5;

    /** Destination type for legacy render token. */
    @Hide
    public static final int DESTINATION_LEGACY_RENDER_TOKEN = 1 << 30;

    /** Destination type for legacy catch-all routing. */
    @Hide
    public static final int DESTINATION_LEGACY_CATCH_ALL = 1 << 31;

    /**
     * Unknown understander type.
     */
    @SystemApi
    @FlaggedApi(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    public static final int UNDERSTANDER_TYPE_UNKNOWN = 0;

    /**
     * Understander type for a personal context understander that is provided by the
     * user-selected digital assistant on the device, implementing
     * {@link android.service.personalcontext.understander.ContextUnderstanderService}.
     *
     * <p>The user must consent before the understander can participate in the personal
     * context flow.
     */
    @SystemApi
    @FlaggedApi(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    public static final int UNDERSTANDER_TYPE_AGENT = 1;

    /**
     * Understander type for a personal context understander that is provided by the device
     * manufacturer, implementing
     * {@link android.service.personalcontext.understander.ContextUnderstanderService}.
     *
     * <p>Like {@link #UNDERSTANDER_TYPE_AGENT}, the user must consent before the
     * understander can participate in the personal context flow.
     *
     * <p>Data egress will be more limited for an OEM understander. For instance,
     * {@link android.service.personalcontext.understander.UnderstandRequest#getSessionId}
     * will return null.
     */
    @SystemApi
    @FlaggedApi(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    public static final int UNDERSTANDER_TYPE_OEM = 2;

    /**
     * Types of understanders that can be registered with the
     * {@link com.android.server.personalcontext.PersonalContextManagerService}.
     */
    @Hide
    @IntDef(prefix = {"UNDERSTANDER_TYPE_"}, value = {
            UNDERSTANDER_TYPE_UNKNOWN,
            UNDERSTANDER_TYPE_AGENT,
            UNDERSTANDER_TYPE_OEM,
    })
    @Target(ElementType.TYPE_USE)
    @Retention(RetentionPolicy.SOURCE)
    public @interface UnderstanderType { }

    /**
     * Sets the current operating mode
     */
    @Hide
    @RequiresPermission(Manifest.permission.CHANGE_PERSONAL_CONTEXT_OPERATING_MODE)
    public void setOperatingMode(@OperatingMode int mode) {
        try {
            mService.setOperatingMode(mMetadata, mode);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Triggers a Personal Context service flow with raw data in the form of hints.
     *
     * @param hints raw data to be injected into the context flow
     * @param renderTokens optional tokens indicating which renderers should be used to render
     *                     results of this flow to the user; if empty, then this flow can be
     *                     rendered by any Personal Context renderer
     */
    @UserHandleAware(
            requiresPermissionIfNotCaller = android.Manifest.permission.INTERACT_ACROSS_USERS)
    public void publishTriggeringHint(
            @NonNull List<ContextHint> hints, @Nullable List<RenderToken> renderTokens) {
        publishTriggeringHint(hints, renderTokens, null);
    }

    /**
     * Triggers a Personal Context service flow with raw data in the form of hints.
     *
     * <p>Publishing hints is a one-way action. The publisher does not receive any confirmation
     * about the arrival or usage of the hint once it's published. There is no guarantee that the
     * hint will be used at all.
     *
     * <p>Each hint in {@code hints} will be attributed to each hint in {@code attributionHints}.
     *
     * @param hints raw data to be injected into the context flow
     * @param renderTokens optional tokens indicating which renderers should be used to render
     *     results of this flow to the user; if {@code null} or empty, then this flow can be
     *     rendered by any Personal Context renderer
     * @param attributionHints optional hints to use as attribution for {@code hints}
     */
    @UserHandleAware(
            requiresPermissionIfNotCaller = android.Manifest.permission.INTERACT_ACROSS_USERS)
    public void publishTriggeringHint(
            @NonNull List<ContextHint> hints,
            @Nullable List<RenderToken> renderTokens,
            @Nullable List<ContextHint> attributionHints) {
        List<android.app.personalcontext.RenderToken> appRenderTokens = null;
        if (renderTokens != null) {
            appRenderTokens = new ArrayList<>();
            for (RenderToken token : renderTokens) {
                appRenderTokens.add(RenderToken.toApp(token));
            }
        }
        try {
            mService.publishTriggeringHint(
                    mMetadata,
                    HintConversionUtils.toAppList(ContextHintWrapper.wrapList(hints)),
                    appRenderTokens,
                    HintConversionUtils.toAppList(ContextHintWrapper.wrapList(attributionHints)));
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Triggers a Personal Context service flow with a remote autofill hint.
     *
     * <p>A hint published via this method will allow an understander to send an insight to
     * the {@link #DESTINATION_REMOTE_AUTOFILL} destination.
     *
     * <p>Insights sent to this destination will trigger a Screen Whisper. Users may interact
     * with this Whisper to fill the target autofill field (identified by {@code autofillId} and
     * {@code activityId}) with the corresponding insight's suggestion.
     *
     * @param hint the hint to publish
     * @param autofillId the autofill ID of the input box
     * @param activityId the activity ID of the activity containing the input box
     */
    @SystemApi
    @FlaggedApi(Flags.FLAG_SURFACE_BASED_WORKFLOWS)
    @RequiresPermission(Manifest.permission.PERSONAL_CONTEXT_PUBLISH_HINTS)
    @UserHandleAware(
            requiresPermissionIfNotCaller = android.Manifest.permission.INTERACT_ACROSS_USERS)
    public void publishRemoteAutofillHint(
            @NonNull ContextHint hint,
            @NonNull AutofillId autofillId,
            @NonNull ActivityId activityId) {
        requireNonNull(hint, "hint must not be null");
        requireNonNull(autofillId, "autofillId must not be null");
        requireNonNull(activityId, "activityId must not be null");
        try {
            mService.publishRemoteAutofillHint(
                    mMetadata,
                    HintConversionUtils.toApp(new ContextHintWrapper(hint)),
                    autofillId,
                    activityId.getToken(),
                    activityId.getTaskId());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Triggers a Personal Context service flow with raw data in the form of hints.
     *
     * @throws IllegalArgumentException if the hints collection is null or empty
     *
     * @param returnHintReport Routing information from an insight that these hints are related to
     * @param hints raw data to be injected into the context flow
     */
    @RequiresPermission(Manifest.permission.PERSONAL_CONTEXT_PUBLISH_HINTS)
    @UserHandleAware(
            requiresPermissionIfNotCaller = android.Manifest.permission.INTERACT_ACROSS_USERS)
    public void publishTriggeringHint(
            @NonNull ReturnHintReport returnHintReport, @NonNull List<ContextHint> hints) {
        requireNonNull(returnHintReport, "returnHintReport must not be null");

        if (hints == null || hints.isEmpty()) {
            throw new IllegalArgumentException("hints collection must not be null or empty");
        }

        final List<ContextHint> allHints = new ArrayList<>();
        allHints.add(returnHintReport.getInsightReferenceHint());
        allHints.addAll(hints);

        publishTriggeringHint(allHints, returnHintReport.getRenderTokens(), null);
    }

    /**
     * Triggers a PersonalContext service flow with data that has been understood in the form of
     * insights.
     *
     * <p>{@link android.service.personalcontext.understander.ContextUnderstanderService} typically
     * calls this method to publish the derived information and actions, captured in
     * {@link ContextInsight} implementations. All published insights must only be attributed
     * to hints previously published to the PersonalContext service. Additionally, all specified
     * insights should be targeting the same rendering surfaces by having matching
     * {@link RenderToken}s or not specifying any particular renderer. Any non-conforming insights
     * will be ignored.
     *
     * @param insights new insights to be injected into the context flow
     * @param componentId the publisher's unique identifier as issued by the
     * {@link com.android.server.personalcontext.PersonalContextManagerService}. This value is used
     *                    to route any resulting events and information stemming from this
     *                    {@link ContextInsight} back to the publisher.
     */
    @Hide
    @RequiresPermission(Manifest.permission.PERSONAL_CONTEXT_PUBLISH_INSIGHTS)
    @UserHandleAware(
            requiresPermissionIfNotCaller = android.Manifest.permission.INTERACT_ACROSS_USERS)
    public void publishInsight(@NonNull List<ContextInsight> insights, @NonNull UUID componentId) {
        try {
            mService.publishInsight(
                    mMetadata,
                    ContextInsightWrapper.wrapList(insights),
                    new ParcelUuid(componentId));
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Responds to a prompt with the chosen insight.
     *
     * @param promptResponse the response containing the chosen insight
     */
    @SystemApi
    @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
    public void respondToPrompt(@NonNull PromptResponse promptResponse) {
        requireNonNull(promptResponse);
        final ResultReceiver receiver = promptResponse.getPromptRequest().getResultReceiver();
        final Bundle bundle = new Bundle();
        if (promptResponse.getContextInsight() != null) {
            final android.app.personalcontext.insight.ContextInsight appInsight =
                    InsightConversionUtils.toApp(promptResponse.getContextInsight());
            if (appInsight != null) {
                bundle.putParcelable(
                        android.app.personalcontext.PersonalContextManager
                                .EXTRA_PROMPT_CHOSEN_INSIGHT,
                        new android.app.personalcontext.insight.ContextInsightWrapper(
                                appInsight));
            }
        }
        receiver.send(0, bundle);
    }

    /**
     * Takes a {@link ContextHint} and converts it to a {@link PublishedContextHint} without
     * actually publishing it.
     *
     * <p>This can be used to attach a new hint to a {@link ContextInsight} without having to
     * trigger a workflow.
     *
     * @param hint raw data to be signed
     * @param attributionHints optional hints to use as attribution for {@code hint}
     * @return prepared version of hint annotated with caller's package
     */
    @NonNull
    public PublishedContextHint preparePublishedHint(
            @NonNull ContextHint hint, @Nullable List<ContextHint> attributionHints) {
        try {
            android.app.personalcontext.hint.PublishedContextHintWrapper signed =
                    mService.signHint(
                            mMetadata,
                            HintConversionUtils.toApp(new ContextHintWrapper(hint)),
                            HintConversionUtils.toAppList(
                                    ContextHintWrapper.wrapList(attributionHints)));
            return HintConversionUtils.toService(signed.getPublishedContextHint());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Registers a client to receive embedded surfaces.
     *
     * @param clientInfo the {@link InsightSurfaceClientInfo} object for the client
     */
    @Hide
    @UserHandleAware(
            requiresPermissionIfNotCaller = android.Manifest.permission.INTERACT_ACROSS_USERS)
    @RequiresPermission(Manifest.permission.PERSONAL_CONTEXT_HOST_INSIGHT_SURFACE)
    @Nullable
    public void registerInsightSurfaceClient(@NonNull InsightSurfaceClientInfo clientInfo) {
        try {
            mService.registerInsightSurfaceClient(mMetadata, clientInfo);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Unregisters an embedded insight surface client.
     *
     * @param clientInfo of the client to be unregistered
     */
    @Hide
    @UserHandleAware(
            requiresPermissionIfNotCaller = android.Manifest.permission.INTERACT_ACROSS_USERS)
    public void unregisterInsightSurfaceClient(@NonNull InsightSurfaceClientInfo clientInfo) {
        try {
            mService.unregisterInsightSurfaceClient(
                    mMetadata,
                    new ParcelUuid(clientInfo.getId()));
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Mints a {@link Token} that can be attached to {@link ContextHint}, {@link ContextInsight}, or
     * used in filters to filter for hints and insights.
     */
    @NonNull
    public Token mintToken() {
        try {
            return Token.toService(mService.mintToken());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Publish hints from an embedded insight surface.
     *
     * @param clientInfo of the client to be unregistered
     */
    @Hide
    @UserHandleAware(
            requiresPermissionIfNotCaller = android.Manifest.permission.INTERACT_ACROSS_USERS)
    public void publishInsightSurfaceHints(
            @NonNull Set<ContextHint> hints, @NonNull InsightSurfaceClientInfo clientInfo) {
        try {
            mService.publishInsightSurfaceHints(
                    mMetadata,
                    HintConversionUtils.toAppList(ContextHintWrapper.wrapList(hints)),
                    clientInfo);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Instructs the understander to show attribution for the provided insight. If the insight does
     * not have attribution, nothing will happen. This can be checked ahead of the call via
     * {@link ContextInsight#hasAttribution}.
     *
     * @param insight Insight with attribution information that should be shown to the user.
     */
    @RequiresNoPermission
    public void showAttribution(@NonNull ContextInsight insight) {
        try {
            mService.showAttribution(mMetadata, new ContextInsightWrapper(insight));
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Update the client info of an embedded client.
     *
     * @param oldClientInfo the old {@link InsightSurfaceClientInfo} that needs to be updated
     * @param newClientInfo the new {@link InsightSurfaceClientInfo} that has the updated info
     */
    @Hide
    @UserHandleAware(
            requiresPermissionIfNotCaller = android.Manifest.permission.INTERACT_ACROSS_USERS)
    public void updateEmbeddedClientInfo(
            @NonNull InsightSurfaceClientInfo oldClientInfo,
            @NonNull InsightSurfaceClientInfo newClientInfo) {
        try {
            mService.updateEmbeddedClientInfo(mMetadata, oldClientInfo, newClientInfo);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Reports an event that occurred on this insight from a Renderer back to the Understander that
     * published it.
     *
     * <p>The reported event will be surfaced to the understander in {@link
     * android.service.personalcontext.understander.ContextUnderstanderService#onHandleEvent}.
     *
     * @param insight Insight the event occurred on
     * @param eventType Type of event that occurred (see {@code InsightEvent.EVENT_*})
     * @param renderToken RenderToken supplied to the Renderer
     */
    @SystemApi
    public void reportInsightEvent(
            @NonNull PublishedContextInsight insight,
            @InsightEvent.EventType int eventType,
            @NonNull RenderToken renderToken) {
        // TODO(b/516534291): Make this deprecated.
        reportInsightEvent(insight.getInsight(), eventType);
    }

    /**
     * Reports an event that occurred on this insight from a Renderer back to the Understander that
     * published it.
     *
     * <p>The reported event will be surfaced to the understander in {@link
     * android.service.personalcontext.understander.ContextUnderstanderService#onHandleEvent}.
     *
     * @param insight Insight the event occurred on
     * @param eventType Type of event that occurred (see {@code InsightEvent.EVENT_*})
     */
    @Hide
    public void reportInsightEvent(
            @NonNull ContextInsight insight,
            @InsightEvent.EventType int eventType) {
        // TODO(b/516534291): Make this SystemApi.
        try {
            mService.reportEvent(
                    mMetadata,
                    /* parentInsight= */ null,
                    new InsightEvent(
                            eventType,
                            insight,
                            System.currentTimeMillis()));
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Reports an event that occurred on a child insight from a renderer back to the Understander
     * that published the parent insight.
     *
     * <p>The reported event will be surfaced to the understander in {@link
     * android.service.personalcontext.understander.ContextUnderstanderService#onHandleEvent}.
     *
     * @param parentInsight Parent insight that contains the publisher info
     * @param childInsight Child insight the event occurred on
     * @param eventType Type of event that occurred (see {@code InsightEvent.EVENT_*})
     */
    @Hide
    public void reportInsightEvent(
            @NonNull ContextInsight parentInsight,
            @NonNull ContextInsight childInsight,
            @InsightEvent.EventType int eventType) {
        try {
            mService.reportEvent(
                    mMetadata,
                    new ContextInsightWrapper(parentInsight),
                    new InsightEvent(
                            eventType,
                            childInsight,
                            System.currentTimeMillis()));
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }
    /**
     * Sets whether an Understander component of the specified type is enabled.
     *
     * <p>This method actually changes the setting once the onboarding flow completes.
     * {@link #requestUnderstanderEnabled(ComponentName, int)} must be called before this function
     * to trigger the onboarding flow.
     *
     * @param componentName The component name of the understander to enable or disable.
     * @param type The type of the understander.
     * @param enabled {@code true} to enable, {@code false} to disable.
     */
    @SystemApi
    @FlaggedApi(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    @RequiresPermission(Manifest.permission.PERSONAL_CONTEXT_WRITE_SETTINGS)
    @UserHandleAware(
            requiresPermissionIfNotCaller = android.Manifest.permission.INTERACT_ACROSS_USERS)
    public void setUnderstanderEnabled(
            @NonNull ComponentName componentName, @UnderstanderType int type, boolean enabled) {
        requireNonNull(componentName, "componentName must not be null");
        try {
            mService.setUnderstanderEnabled(mMetadata, componentName, type, enabled);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Requests enabling an Understander component of the specified type.
     *
     * <p>This method should be called first to trigger the onboarding flow for the understander.
     * If a custom intro activity is provided by the understander, that custom onboarding step
     * will precede the system onboarding. Once the onboarding flow completes,
     * {@link #setUnderstanderEnabled(ComponentName, int, boolean)} is called to update the setting.
     *
     * <p>Callers can listen to resulting changes in the set of enabled understanders by
     * registering a callback with {@link #registerUnderstanderCallback(Executor, Runnable)}.
     *
     * @param componentName The component name of the understander to enable.
     * @param type The type of the understander.
     */
    @FlaggedApi(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    @RequiresPermission(Manifest.permission.PERSONAL_CONTEXT_WRITE_SETTINGS)
    @UserHandleAware(
            requiresPermissionIfNotCaller = android.Manifest.permission.INTERACT_ACROSS_USERS)
    @SystemApi
    public void requestUnderstanderEnabled(
            @NonNull ComponentName componentName, @UnderstanderType int type) {
        requireNonNull(componentName, "componentName must not be null");
        try {
            mService.requestUnderstanderEnabled(mMetadata, componentName, type);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Responds to an understander registration request.
     *
     * @param response The response to return.
     */
    @SystemApi
    @FlaggedApi(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    public void respondToUnderstanderRegistrationRequest(@NonNull RegistrationResponse response) {
        Objects.requireNonNull(response, "response must not be null");
        response.getRequest().getResultReceiver().send(response.getResponse(), null);
    }

    /**
     * Returns an {@link android.content.Intent} suitable for passing to {@link
     * android.app.Activity#startActivityForResult(android.content.Intent, int)} which prompts the
     * user to approve enabling an understander.
     *
     * <p>This method can be used by agent understanders to request enabling themselves.
     *
     * @param componentName The component name of the understander to enable.
     * @param understanderType The integer type of the understander.
     * @return An intent to launch the consent request flow.
     */
    @NonNull
    @FlaggedApi(android.service.personalcontext.Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    public static Intent createRequestEnableUnderstanderIntent(
            @NonNull ComponentName componentName, @UnderstanderType int understanderType) {
        Objects.requireNonNull(componentName, "componentName cannot be null");
        Intent intent = new Intent(ACTION_REQUEST_ENABLE_PERSONAL_CONTEXT_UNDERSTANDER);
        intent.putExtra(EXTRA_PERSONAL_CONTEXT_UNDERSTANDER_COMPONENT, componentName);
        intent.putExtra(EXTRA_PERSONAL_CONTEXT_UNDERSTANDER_TYPE, understanderType);
        return intent;
    }

    /**
     * Returns the personal context mode enabled default setting value.
     *
     * <p>This default is used to determine if personal context is enabled for an app when the
     * app's personal context mode is unset (i.e. neither explicitly enabled nor disabled by the
     * user).
     *
     * <p>This method is used by CTS tests to verify the current default value.
     *
     * @return 0 if disabled by default, 1 if enabled by default, or -1 if the default is unset.
     */
    @TestApi
    public int getPersonalContextModeEnabledDefault() {
        try {
            return mService.getPersonalContextModeEnabledDefault(mMetadata);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Sets the personal context mode enabled default setting value.
     *
     * <p>This default is used to determine if personal context is enabled for an app when the
     * app's personal context mode is unset (i.e. neither explicitly enabled nor disabled by the
     * user).
     *
     * <p>CTS tests can use this method to override the default value to verify system behavior
     * when personal context is enabled, disabled, or not set by default.
     *
     * @param value 0 to disable by default, 1 to enable by default, or -1 to unset the default.
     */
    @TestApi
    @RequiresPermission(Manifest.permission.PERSONAL_CONTEXT_WRITE_SETTINGS)
    public void setPersonalContextModeEnabledDefault(int value) {
        try {
            mService.setPersonalContextModeEnabledDefault(mMetadata, value);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    private static final class UnderstanderCallbackWrapper {
        final Executor mExecutor;
        final Runnable mCallback;

        UnderstanderCallbackWrapper(Executor executor, Runnable callback) {
            mExecutor = executor;
            mCallback = callback;
        }
    }

    /**
     * Registers a callback to be notified when the list of enabled personal context understanders
     * changes.
     *
     * <p>This callback registration does not require any permissions. When notified of a change,
     * clients can poll the relevant settings (e.g. calling {@link #getEnabledUnderstanders()})
     * to obtain updated state.
     *
     * @param executor The executor on which to run the callback.
     * @param callback The callback to register.
     */
    @FlaggedApi(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    @RequiresNoPermission
    public void registerUnderstanderCallback(
            @NonNull @CallbackExecutor Executor executor,
            @NonNull Runnable callback) {
        Objects.requireNonNull(executor, "executor cannot be null");
        Objects.requireNonNull(callback, "callback cannot be null");

        synchronized (mUnderstanderCallbacks) {
            for (UnderstanderCallbackWrapper wrapper : mUnderstanderCallbacks) {
                if (wrapper.mCallback == callback) {
                    return;
                }
            }

            mUnderstanderCallbacks.add(new UnderstanderCallbackWrapper(executor, callback));

            if (mUnderstanderObserver == null) {
                mUnderstanderObserver = new ContentObserver(null) {
                    @Override
                    public void onChange(boolean selfChange, Uri uri) {
                        handleUnderstanderCallbacksChanged();
                    }
                };
                mSettingsProvider.registerContentObserver(
                        Settings.Secure.getUriFor(
                                Settings.Secure.PERSONAL_CONTEXT_ENABLED_UNDERSTANDER_COMPONENTS),
                        mUnderstanderObserver);
            }
        }
    }

    /**
     * Unregisters a previously registered callback.
     *
     * @param callback The callback to unregister.
     */
    @FlaggedApi(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    @RequiresNoPermission
    public void unregisterUnderstanderCallback(@NonNull Runnable callback) {
        Objects.requireNonNull(callback, "callback cannot be null");

        synchronized (mUnderstanderCallbacks) {
            UnderstanderCallbackWrapper toRemove = null;
            for (UnderstanderCallbackWrapper wrapper : mUnderstanderCallbacks) {
                if (wrapper.mCallback == callback) {
                    toRemove = wrapper;
                    break;
                }
            }

            if (toRemove != null) {
                mUnderstanderCallbacks.remove(toRemove);
            }

            if (mUnderstanderCallbacks.isEmpty() && mUnderstanderObserver != null) {
                mSettingsProvider.unregisterContentObserver(mUnderstanderObserver);
                mUnderstanderObserver = null;
            }
        }
    }

    private void handleUnderstanderCallbacksChanged() {
        final List<UnderstanderCallbackWrapper> callbacksCopy;
        synchronized (mUnderstanderCallbacks) {
            callbacksCopy = new ArrayList<>(mUnderstanderCallbacks);
        }
        for (UnderstanderCallbackWrapper wrapper : callbacksCopy) {
            wrapper.mExecutor.execute(wrapper.mCallback);
        }
    }

    /**
     * Returns the list of enabled personal context understanders.
     *
     * @return The list of currently enabled understanders.
     */
    @NonNull
    @FlaggedApi(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    public List<ComponentName> getEnabledUnderstanders() {
        try {
            return mService.getEnabledUnderstanders(mMetadata);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }
}
