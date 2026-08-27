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

package android.app;

import static android.Manifest.permission.INTERACT_ACROSS_USERS_FULL;
import static android.Manifest.permission.MANAGE_APP_INTERACTION_ACCESS;
import static android.permission.flags.Flags.FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED;

import android.annotation.CallbackExecutor;
import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.RequiresPermission;
import android.annotation.SdkConstant;
import android.annotation.SuppressLint;
import android.annotation.SystemApi;
import android.annotation.SystemService;
import android.annotation.TestApi;
import android.annotation.UserHandleAware;
import android.content.Context;
import android.content.IntentSender;
import android.os.Binder;
import android.os.OutcomeReceiver;
import android.os.RemoteException;
import android.os.UserHandle;
import android.util.ArrayMap;
import android.util.SparseArray;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Executor;

/**
 * Provides access to App Interaction access control APIs.
 */
@FlaggedApi(FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED)
@SystemService(Context.APP_INTERACTION_SERVICE)
public final class AppInteractionManager {
    private static final String TAG = "AppInteractionManager";

    /**
     * Activity action: Launches a UI that shows list of all interactors and provides management of
     * App Interaction access of those interactors.
     *
     * <p>Input: Nothing.
     *
     * <p>Output: Nothing.
     */
    @SdkConstant(SdkConstant.SdkConstantType.ACTIVITY_INTENT_ACTION)
    public static final String ACTION_MANAGE_APP_INTERACTION_ACCESS =
            "android.app.action.MANAGE_APP_INTERACTION_ACCESS";

    /**
     * Activity action: Launches a UI that shows a list of all targets that the specified interactor
     * package can access, and provides management of App Interaction access of those targets.
     *
     * <p>Input: {@link #EXTRA_INTERACTOR_PACKAGE_NAME} specifies the package whose access will be
     * managed by the launched UI.
     *
     * <p>Output: Nothing.
     */
    @SdkConstant(SdkConstant.SdkConstantType.ACTIVITY_INTENT_ACTION)
    public static final String ACTION_MANAGE_INTERACTOR_ACCESS =
            "android.app.action.MANAGE_INTERACTOR_ACCESS";

    /**
     * Activity action: Launches a UI that shows list of all interactors for a specific target and
     * provides management of App Interaction access by those interactors.
     *
     * <p>Input: {@link #EXTRA_TARGET_PACKAGE_NAME} specifies the package whose access will be
     * managed by the launched UI.
     *
     * <p>Output: Nothing.
     */
    @SdkConstant(SdkConstant.SdkConstantType.ACTIVITY_INTENT_ACTION)
    public static final String ACTION_MANAGE_TARGET_ACCESS =
            "android.app.action.MANAGE_TARGET_ACCESS";

    /**
     * Activity action: Launches a UI that provides management of App Interaction access of a
     * specific interactor to a specific target.
     *
     * <p>Input: {@link #EXTRA_INTERACTOR_PACKAGE_NAME} specifies the interactor package name.
     * <p>Input: {@link  #EXTRA_TARGET_PACKAGE_NAME} specifies the target package name.
     *
     * <p>Output: Nothing.
     */
    @SdkConstant(SdkConstant.SdkConstantType.ACTIVITY_INTENT_ACTION)
    public static final String ACTION_MANAGE_INTERACTOR_TARGET_ACCESS =
            "android.app.action.MANAGE_INTERACTOR_TARGET_ACCESS";

    /**
     * Activity action: Launches a UI for an interactor to request App Interaction automation access
     * for the specified target applications.
     *
     * <p>Input: {@link #EXTRA_INTERACTOR_PACKAGE_NAME} specifies the package name of the
     * interactor requesting access.
     * <p>Input: {@link #EXTRA_TARGET_PACKAGE_NAMES} specifies the array of target
     * package names that the interactor is requesting access to automate.
     *
     * <p>Output: {@link #EXTRA_REQUEST_APP_INTERACTION_ACCESS_RESULT} containing an {@code int[]}
     * array of results corresponding to each target package requested.
     */
    @SystemApi
    @SdkConstant(SdkConstant.SdkConstantType.ACTIVITY_INTENT_ACTION)
    public static final String ACTION_REQUEST_APP_INTERACTION_ACCESS =
            "android.app.action.REQUEST_APP_INTERACTION_ACCESS";

    /**
     * Intent extra: A {@link String} specifying the package name of the interactor when requesting
     * or managing App Interaction access.
     */
    public static final String EXTRA_INTERACTOR_PACKAGE_NAME =
            "android.app.extra.INTERACTOR_PACKAGE_NAME";

    /**
     * Intent extra: A {@code String} specifying the target package name when managing App
     * Interaction access.
     */
    public static final String EXTRA_TARGET_PACKAGE_NAME = "android.app.extra.TARGET_PACKAGE_NAME";

    /**
     * Intent extra: A {@code String[]} array specifying the target package names for which
     * the interactor is requesting App Interaction access.
     */
    @SystemApi
    public static final String EXTRA_TARGET_PACKAGE_NAMES =
            "android.app.extra.TARGET_PACKAGE_NAMES";

    /**
     * Intent extra: An {@code int[]} array containing the results of the App Interaction access
     * request for each target package in {@link #EXTRA_TARGET_PACKAGE_NAMES}.
     *
     * <p>Each element in the array is one of {@link #REQUEST_ACCESS_RESULT_ALLOWED},
     * {@link #REQUEST_ACCESS_RESULT_ONE_TIME}, or {@link #REQUEST_ACCESS_RESULT_DENIED}.
     */
    @SystemApi
    public static final String EXTRA_REQUEST_APP_INTERACTION_ACCESS_RESULT =
            "android.app.extra.REQUEST_APP_INTERACTION_ACCESS_RESULT";

    /**
     * Request access result indicating that App Interaction access was denied by the user.
     */
    @SystemApi
    public static final int REQUEST_ACCESS_RESULT_DENIED = 0;

    /**
     * Request access result indicating that App Interaction access was permanently allowed by
     * the user.
     */
    @SystemApi
    public static final int REQUEST_ACCESS_RESULT_ALLOWED = 1;

    /**
     * Request access result indicating that App Interaction access was allowed only for one
     * session.
     */
    @SystemApi
    public static final int REQUEST_ACCESS_RESULT_ONE_TIME = 2;

    @Hide
    @IntDef(
            prefix = {"REQUEST_ACCESS_RESULT_"},
            value = {
                    REQUEST_ACCESS_RESULT_ALLOWED,
                    REQUEST_ACCESS_RESULT_ONE_TIME,
                    REQUEST_ACCESS_RESULT_DENIED
            })
    @Target({ElementType.TYPE_USE, ElementType.FIELD, ElementType.METHOD, ElementType.PARAMETER})
    @Retention(RetentionPolicy.SOURCE)
    public @interface RequestAccessResult {}

    /**
     * A flag indicating the app interaction access is granted through a mechanism not tied to any
     * other flag (e.g. ADB)
     */
    @SystemApi
    public static final int ACCESS_FLAG_OTHER_GRANTED = 1;

    /**
     * A flag indicating the app interaction access state has been denied by some other mechanism
     * not covered by another flag (e.g. ADB, self revoke)
     */
    @SystemApi
    public static final int ACCESS_FLAG_OTHER_REVOKED = 1 << 1;

    /**
     * A flag indicating the app interaction access state has been granted as part of a system
     * upgrade
     */
    @SystemApi
    public static final int ACCESS_FLAG_UPGRADE_GRANTED = 1 << 2;

    /**
     * A flag indicating that the app interaction access has been granted for compatibility. For
     * example, for interactors that were using EXECUTE_APP_FUNCTION before the app function user
     * consent is supported. Use this flag to keep the app working for compatibility.
     */
    @SystemApi
    public static final int ACCESS_FLAG_COMPAT_GRANTED = 1 << 3;

    /**
     * A flag indicating the user granted the app interaction access state through UI
     */
    @SystemApi
    public static final int ACCESS_FLAG_USER_GRANTED = 1 << 4;

    /**
     * A flag indicating the app interaction access state has been revoked by the user. If set,
     * overrides the {@link #ACCESS_FLAG_PREGRANTED} flag.
     */
    @SystemApi
    public static final int ACCESS_FLAG_USER_REVOKED = 1 << 5;

    /**
     * A flag indicating that the app interaction access has been granted for one time or this
     * session only by the user.
     */
    @SystemApi
    public static final int ACCESS_FLAG_ONE_TIME = 1 << 6;

    /**
     * A flag indicating that the app interaction access cannot be requested from the user.
     */
    @SystemApi
    public static final int ACCESS_FLAG_UNREQUESTABLE = 1 << 7;

    /**
     * A flag indicating the app interaction access state has been pregranted by the system
     */
    // TODO(b/522801985): re-enabled once pregrant policy is finalized
    @TestApi
    public static final int ACCESS_FLAG_PREGRANTED = 1 << 8;

    /**
     * Mask for {@link #ACCESS_FLAG_USER_GRANTED} and {@link #ACCESS_FLAG_USER_REVOKED} flags
     */
    @SuppressLint("OverlappingConstants")
    @TestApi
    public static final int ACCESS_FLAG_MASK_USER =
            ACCESS_FLAG_USER_GRANTED | ACCESS_FLAG_USER_REVOKED;

    /**
     * Mask for {@link #ACCESS_FLAG_OTHER_GRANTED} and {@link #ACCESS_FLAG_OTHER_REVOKED} flags
     */
    @TestApi
    public static final int ACCESS_FLAG_MASK_OTHER =
            ACCESS_FLAG_OTHER_GRANTED | ACCESS_FLAG_OTHER_REVOKED;

    /**
     * All access flags
     */
    @SuppressLint("OverlappingConstants")
    @TestApi
    public static final int ACCESS_FLAG_MASK_ALL =
            ACCESS_FLAG_PREGRANTED
                    | ACCESS_FLAG_UPGRADE_GRANTED
                    | ACCESS_FLAG_OTHER_GRANTED
                    | ACCESS_FLAG_OTHER_REVOKED
                    | ACCESS_FLAG_USER_GRANTED
                    | ACCESS_FLAG_USER_REVOKED
                    | ACCESS_FLAG_UNREQUESTABLE
                    | ACCESS_FLAG_ONE_TIME
                    | ACCESS_FLAG_COMPAT_GRANTED;

    @Hide
    @IntDef(
            prefix = {"ACCESS_FLAG_"},
            flag = true,
            value = {
                    ACCESS_FLAG_PREGRANTED,
                    ACCESS_FLAG_UPGRADE_GRANTED,
                    ACCESS_FLAG_OTHER_GRANTED,
                    ACCESS_FLAG_OTHER_REVOKED,
                    ACCESS_FLAG_USER_GRANTED,
                    ACCESS_FLAG_USER_REVOKED,
                    ACCESS_FLAG_UNREQUESTABLE,
                    ACCESS_FLAG_ONE_TIME,
                    ACCESS_FLAG_COMPAT_GRANTED
            })
    @Retention(RetentionPolicy.SOURCE)
    @interface AppInteractionAccessFlags {}

    private final IAppInteractionManager mService;
    private final Context mContext;

    private final SparseArray<ArrayMap<OnAppInteractionAccessChangedListener,
            OnAppInteractionAccessChangeListenerDelegate>> mListeners = new SparseArray<>();

    /**
     * Creates an instance.
     *
     * @param service An interface to the backing service.
     * @param context A {@link Context}.
     */
    @Hide
    public AppInteractionManager(IAppInteractionManager service, Context context) {
        mService = service;
        mContext = context;
    }

    /**
     * Converts a single access flag to its string representation.
     *
     * @param flag The access flag.
     * @return The string representation.
     */
    @Hide
    @NonNull
    public static String flagToString(int flag) {
        return switch (flag) {
            case ACCESS_FLAG_OTHER_GRANTED -> "OTHER_GRANTED";
            case ACCESS_FLAG_OTHER_REVOKED -> "OTHER_REVOKED";
            case ACCESS_FLAG_UPGRADE_GRANTED -> "UPGRADE_GRANTED";
            case ACCESS_FLAG_COMPAT_GRANTED -> "COMPAT_GRANTED";
            case ACCESS_FLAG_USER_GRANTED -> "USER_GRANTED";
            case ACCESS_FLAG_USER_REVOKED -> "USER_REVOKED";
            case ACCESS_FLAG_ONE_TIME -> "ONE_TIME";
            case ACCESS_FLAG_UNREQUESTABLE -> "UNREQUESTABLE";
            case ACCESS_FLAG_PREGRANTED -> "PREGRANTED";
            default -> "0x" + Integer.toHexString(flag);
        };
    }

    /**
     * Get the access flags for a given interactor and target. These flags include extra information
     * about the access state (whether it is pregranted, if the user has set state, etc.).
     *
     * @param interactorPackageName The package name of the interactor
     * @param targetPackageName The package name of the target
     * @return The flags for the given interactor and target app, or 0 if the combination is not
     * valid
     */
    @SystemApi
    @RequiresPermission(MANAGE_APP_INTERACTION_ACCESS)
    @AppInteractionAccessFlags
    public int getAccessFlags(@NonNull String interactorPackageName,
            @NonNull String targetPackageName) {
        try {
            return mService.getAccessFlags(
                    interactorPackageName,
                    mContext.getUserId(),
                    targetPackageName,
                    mContext.getUserId());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Updates the access flags for the given interactor and target.
     *
     * @param interactorPackageName The package name of the interactor
     * @param targetPackageName The package name of the target
     * @param flagMask The mask determining which flag values will be changed
     * @param flags The flag values to be changed
     * @throws IllegalArgumentException if an invalid flag is specified, opposing flags (e.g.
     *     USER_GRANTED and USER_DENIED) are set together, or a flag with an opposite is set,
     *     without its opposite being explicitly cleared (via being included in the flag mask, but
     *     not the flag set).
     */
    @SystemApi
    @RequiresPermission(MANAGE_APP_INTERACTION_ACCESS)
    public void updateAccessFlags(
            @NonNull String interactorPackageName,
            @NonNull String targetPackageName,
            @AppInteractionAccessFlags int flagMask,
            @AppInteractionAccessFlags int flags) {
        try {
            mService.updateAccessFlags(
                    interactorPackageName,
                    mContext.getUserId(),
                    targetPackageName,
                    mContext.getUserId(),
                    flagMask,
                    flags);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Gets all interactor apps that are in the allowlist.
     *
     * @return A list of all interactor package names
     */
    @SystemApi
    @RequiresPermission(MANAGE_APP_INTERACTION_ACCESS)
    public @NonNull List<String> getInteractorPackageNames() {
        try {
            return mService.getInteractorPackageNames(mContext.getUserId());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Get the package names and access flags for targets of a given interactor.
     *
     * @param packageName interactor package name
     * @return A map of target package names to their {@link AppInteractionAccessFlags}, or {@code
     *     null} if the provided {@code packageName} is not a valid interactor.
     */
    @SystemApi
    @RequiresPermission(value = MANAGE_APP_INTERACTION_ACCESS)
    // NullableCollection suppressed to differentiate empty state from absence of value following
    // API guidelines
    @SuppressLint("NullableCollection")
    public @Nullable Map<String, Integer> getInteractorAccessFlags(@NonNull String packageName) {
        try {
            return mService.getInteractorAccessFlags(packageName, mContext.getUserId());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Get the package names and access flags for interactors of a given target.
     *
     * @param packageName target package name
     * @return A map of interactor package names to their {@link AppInteractionAccessFlags}, or
     *     {@code null} if the provided {@code packageName} is not a valid target.
     */
    @SystemApi
    @RequiresPermission(value = MANAGE_APP_INTERACTION_ACCESS)
    // NullableCollection suppressed to differentiate empty state from absence of value following
    // API guidelines
    @SuppressLint("NullableCollection")
    public @Nullable Map<String, Integer> getTargetAccessFlags(@NonNull String packageName) {
        try {
            return mService.getTargetAccessFlags(packageName, mContext.getUserId());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Get the app interaction access information for an interactor-target app pair, about how and
     * what access the interactor has for the target app.
     *
     * @param interactorPackageName interactor package name
     * @param targetPackageName target package name
     * @return {@link AppInteractionAccessInfo}, or {@code null} if provided packages aren't valid
     * interactors or target apps
     */
    @SystemApi
    @RequiresPermission(value = MANAGE_APP_INTERACTION_ACCESS)
    public @Nullable AppInteractionAccessInfo getAccessInfo(
            @NonNull String interactorPackageName,
            @NonNull String targetPackageName) {
        try {
            return mService.getAccessInfo(interactorPackageName, targetPackageName,
                    mContext.getUserId());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Register an {@link OnAppInteractionAccessChangedListener} for changes to app interaction
     * access. If the listener is already registered, this method is a no-op. If the Context user is
     * different from the calling user, this method requires the {@link INTERACT_ACROSS_USERS_FULL}
     * permission.
     *
     * @param executor The executor to run the listener callbacks on
     * @param listener The listener to add
     */
    @SystemApi
    @UserHandleAware
    @RequiresPermission(
            allOf = {MANAGE_APP_INTERACTION_ACCESS, INTERACT_ACROSS_USERS_FULL},
            conditional = true)
    public void addAccessChangedListener(@CallbackExecutor @NonNull Executor executor,
            @NonNull OnAppInteractionAccessChangedListener listener) {
        addAccessChangedListenerAsUser(executor, listener, mContext.getUser());
    }

    /**
     * Register an {@link OnAppInteractionAccessChangedListener} for changes to app interaction
     * access for a user. If the listener is already registered for this user, this method is a
     * no-op. If the target user is different from the calling user, this method requires the
     * {@link INTERACT_ACROSS_USERS_FULL} permission.
     *
     * @param executor The executor to run the listener callbacks on
     * @param listener The listener to add
     * @param user The user to add the listener for, or {@link UserHandle.ALL} for all users
     */
    @Hide
    @RequiresPermission(
            allOf = {MANAGE_APP_INTERACTION_ACCESS, INTERACT_ACROSS_USERS_FULL},
            conditional = true)
    public void addAccessChangedListenerAsUser(@CallbackExecutor @NonNull Executor executor,
            @NonNull OnAppInteractionAccessChangedListener listener, @NonNull UserHandle user) {
        Objects.requireNonNull(executor, "executor cannot be null");
        Objects.requireNonNull(listener, "listener cannot be null");
        Objects.requireNonNull(user, "user cannot be null");
        int userId = user.getIdentifier();
        synchronized (mListeners) {
            ArrayMap<OnAppInteractionAccessChangedListener,
                    OnAppInteractionAccessChangeListenerDelegate> listeners =
                            mListeners.get(userId);
            if (listeners == null) {
                listeners = new ArrayMap<>();
                mListeners.put(userId, listeners);
            } else {
                if (listeners.containsKey(listener)) {
                    return;
                }
            }
            OnAppInteractionAccessChangeListenerDelegate listenerDelegate =
                    new OnAppInteractionAccessChangeListenerDelegate(listener, executor);
            try {
                mService.addOnAccessChangedListener(listenerDelegate, userId);
            } catch (RemoteException e) {
                throw e.rethrowFromSystemServer();
            }
            listeners.put(listener, listenerDelegate);
        }
    }

    /**
     * Remove an {@link OnAppInteractionAccessChangedListener}. If the Context user is different
     * from the calling user, this method requires the {@link INTERACT_ACROSS_USERS_FULL}
     * permission.
     *
     * @param listener The listener to remove
     */
    @SystemApi
    @UserHandleAware
    @RequiresPermission(
            allOf = {MANAGE_APP_INTERACTION_ACCESS, INTERACT_ACROSS_USERS_FULL},
            conditional = true)
    public void removeAccessChangedListener(
            @NonNull OnAppInteractionAccessChangedListener listener) {
        removeAccessChangedListenerAsUser(listener, mContext.getUser());
    }

    /**
     * Remove an {@link OnAppInteractionAccessChangedListener} for a user. If the target user is
     * different from the calling user, this method requires the {@link INTERACT_ACROSS_USERS_FULL}
     * permission.
     *
     * @param listener The listener to remove
     * @param user The user to remove the listener for, or {@link UserHandle.ALL} for all users
     */
    @Hide
    @RequiresPermission(
            allOf = {MANAGE_APP_INTERACTION_ACCESS, INTERACT_ACROSS_USERS_FULL},
            conditional = true)
    public void removeAccessChangedListenerAsUser(
            @NonNull OnAppInteractionAccessChangedListener listener, @NonNull UserHandle user) {
        Objects.requireNonNull(listener, "listener cannot be null");
        Objects.requireNonNull(user, "user cannot be null");
        int userId = user.getIdentifier();
        synchronized (mListeners) {
            ArrayMap<OnAppInteractionAccessChangedListener,
                    OnAppInteractionAccessChangeListenerDelegate> listeners =
                            mListeners.get(userId);
            if (listeners == null) {
                return;
            }
            OnAppInteractionAccessChangeListenerDelegate listenerDelegate =
                    listeners.get(listener);
            if (listenerDelegate == null) {
                return;
            }
            try {
                mService.removeOnAccessChangedListener(listenerDelegate, userId);
            } catch (RemoteException e) {
                throw e.rethrowFromSystemServer();
            }
            listeners.remove(listener);
            if (listeners.isEmpty()) {
                mListeners.remove(userId);
            }
        }
    }

    /**
     * Creates an app interaction session for the given params.
     *
     * <p>Example usage:
     * <pre>
     * {@code
     * AppInteractionSession.CreateParams createSessionParams =
     *     new AppInteractionSession.CreateParams.Builder()
     *         .setOnStartIntentSenderCallback(
     *             executor,
     *             intentSender -> {
     *                 // The callback will be invoked if the session creation requires user consent
     *                 try {
     *                     context.startIntentSender(intentSender, null, 0, 0, 0);
     *                 } catch (IntentSender.SendIntentException e) {
     *                     // Handle exception
     *                 }
     *             }
     *         )
     *         .setTargetPackages(Arrays.asList("com.example.target1"))
     *         .build();
     *
     * appInteractionManager.createSession(createSessionParams, executor, callback);
     * }
     * </pre>
     *
     * @param params The params to create the session.
     * @param executor The executor to run the callback on.
     * @param callback The callback to be called when the session is created or an error occurs.
     */
    @UserHandleAware
    public void createSession(
            @NonNull AppInteractionSession.CreateParams params,
            @NonNull @CallbackExecutor Executor executor,
            @NonNull OutcomeReceiver<AppInteractionSession, AppInteractionException> callback) {
        try {
            mService.createSession(
                    mContext.getDisplayId(),
                    mContext.getPackageName(),
                    params.getTargetPackages().toArray(new String[0]),
                    mContext.getUserId(),
                    params.getExtras(),
                    new IAppInteractionSessionCreateCallback.Stub() {
                        @Override
                        public void onSessionPending(IntentSender intentSender) {
                            params.getOnStartIntentSenderCallbackExecutor()
                                    .execute(
                                            () ->
                                                    params.getOnStartIntentSenderCallback()
                                                            .accept(intentSender));
                        }

                        @Override
                        public void onSessionCreated(IAppInteractionSession session) {
                            executor.execute(
                                    () ->
                                            callback.onResult(
                                                    new AppInteractionSession(session)));
                        }

                        @Override
                        public void onError(int errorCode, String message) {
                            executor.execute(
                                    () ->
                                            callback.onError(
                                                    AppInteractionException.create(
                                                            errorCode, message)));
                        }
                    });
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    private static final class OnAppInteractionAccessChangeListenerDelegate
            extends IOnAppInteractionAccessChangeListener.Stub {

        private final OnAppInteractionAccessChangedListener mListener;
        private final Executor mExecutor;

        private OnAppInteractionAccessChangeListenerDelegate(
                OnAppInteractionAccessChangedListener listener, Executor executor) {
            mListener = listener;
            mExecutor = executor;
        }

        @Override
        public void onAppInteractionAccessChanged(int interactorUid) {
            final long token = Binder.clearCallingIdentity();
            try {
                mExecutor.execute(() -> mListener.onAppInteractionAccessChanged(interactorUid));
            } finally {
                Binder.restoreCallingIdentity(token);
            }
        }
    }
}
