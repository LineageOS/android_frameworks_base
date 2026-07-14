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

import android.Manifest;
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
import android.content.Intent;
import android.content.IntentSender;
import android.os.Binder;
import android.os.OutcomeReceiver;
import android.os.RemoteException;
import android.util.ArrayMap;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;

/**
 * Provides access to App Interaction access control APIs.
 */
@FlaggedApi(FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED)
@SystemService(Context.APP_INTERACTION_SERVICE)
public final class AppInteractionManager {
    private static final String TAG = "AppInteractionManager";

    /**
     * Activity action: Launches a UI that shows list of all agents and provides management of App
     * Interaction access of those agents.
     *
     * <p>Input: Nothing.
     *
     * <p>Output: Nothing.
     */
    @SdkConstant(SdkConstant.SdkConstantType.ACTIVITY_INTENT_ACTION)
    public static final String ACTION_MANAGE_APP_INTERACTION_ACCESS =
            "android.app.action.MANAGE_APP_INTERACTION_ACCESS";

    /**
     * Activity action: Launches a UI that shows a list of all targets that the specified agent
     * package can access, and provides management of App Interaction access of those targets.
     *
     * <p>Input: {@link android.content.Intent#EXTRA_PACKAGE_NAME} specifies the package whose
     * access will be managed by the launched UI.
     *
     * <p>Output: Nothing.
     */
    @SdkConstant(SdkConstant.SdkConstantType.ACTIVITY_INTENT_ACTION)
    public static final String ACTION_MANAGE_AGENT_APP_INTERACTION_ACCESS =
            "android.app.action.MANAGE_AGENT_APP_INTERACTION_ACCESS";

    /**
     * Activity action: Launches a UI that shows list of all agents for a specific target and
     * provides management of App Interaction access by those agents.
     *
     * <p>Input: {@link android.content.Intent#EXTRA_PACKAGE_NAME} specifies the package whose
     * access will be managed by the launched UI.
     *
     * <p>Output: Nothing.
     */
    @SdkConstant(SdkConstant.SdkConstantType.ACTIVITY_INTENT_ACTION)
    public static final String ACTION_MANAGE_TARGET_APP_INTERACTION_ACCESS =
            "android.app.action.MANAGE_TARGET_APP_INTERACTION_ACCESS";

    /**
     * Activity action: Launches a UI for an agent to request App Interaction access of a target.
     *
     * <p>Input: {@link android.content.Intent#EXTRA_PACKAGE_NAME} specifies the package for which
     * the calling agent is requesting access of.
     *
     * <p>Output: Nothing.
     */
    @SystemApi
    @SdkConstant(SdkConstant.SdkConstantType.ACTIVITY_INTENT_ACTION)
    public static final String ACTION_REQUEST_APP_INTERACTION_ACCESS =
            "android.app.action.REQUEST_APP_INTERACTION_ACCESS";

    /**
     * App Interaction access request state indicating that the access has been granted for a
     * particular agent and target
     */
    public static final int ACCESS_REQUEST_STATE_GRANTED = 0;

    /**
     * App Interaction access request state indicating that the access has been denied for a
     * particular agent and target
     */
    public static final int ACCESS_REQUEST_STATE_DENIED = 1;

    /**
     * App Interaction access request state indicating that the access is not able to be granted for
     * a particular agent and target, due to the agent not being granted the {@link
     * Manifest.permission#EXECUTE_APP_FUNCTIONS} permission, or the target not having an
     * {@link android.app.appfunctions.AppFunctionService}, or the agent not being in the device
     * allowlist, or one or both apps not being installed.
     */
    public static final int ACCESS_REQUEST_STATE_UNREQUESTABLE = 2;

    @Hide
    @IntDef(
            prefix = {"ACCESS_REQUEST_STATE_"},
            value = {
                ACCESS_REQUEST_STATE_DENIED,
                ACCESS_REQUEST_STATE_GRANTED,
                ACCESS_REQUEST_STATE_UNREQUESTABLE
            })
    @Retention(RetentionPolicy.SOURCE)
    @interface AppInteractionAccessState {}

    /**
     * A flag indicating the app interaction access state has been pregranted by the system
     */
    // TODO(b/522801985): re-enabled once pregrant policy is finalized
    @TestApi
    public static final int ACCESS_FLAG_PREGRANTED = 1;

    /**
     * A flag indicating the app interaction access state has been granted as part of a system
     * upgrade
     */
    // TODO(b/522802210): re-enable once upgrade strategy finalized
    @TestApi
    public static final int ACCESS_FLAG_UPGRADE_GRANTED = 1 << 1;

    /**
     * A flag indicating the user granted the app interaction access state through UI
     */
    @SystemApi
    public static final int ACCESS_FLAG_USER_GRANTED = 1 << 2;

    /**
     * A flag indicating the app interaction access state has been denied by the user. If set,
     * overrides the {@link #ACCESS_FLAG_PREGRANTED} flag.
     */
    @SystemApi
    public static final int ACCESS_FLAG_USER_DENIED = 1 << 3;

    /**
     * A flag indicating the app interaction access is granted through a mechanism not tied to any
     * other flag (e.g. ADB)
     */
    @SystemApi
    public static final int ACCESS_FLAG_OTHER_GRANTED = 1 << 4;

    /**
     * A flag indicating the app interaction access state has been denied by some other mechanism
     * not covered by another flag (e.g. ADB, self revoke)
     */
    @SystemApi
    public static final int ACCESS_FLAG_OTHER_DENIED = 1 << 5;

    /**
     * All USER flags
     */
    @TestApi
    public static final int ACCESS_FLAG_MASK_USER =
            ACCESS_FLAG_USER_GRANTED | ACCESS_FLAG_USER_DENIED;

    /**
     * All OTHER flags
     */
    @TestApi
    public static final int ACCESS_FLAG_MASK_OTHER =
            ACCESS_FLAG_OTHER_GRANTED | ACCESS_FLAG_OTHER_DENIED;

    /**
     * All access flags
     */
    @SuppressLint("OverlappingConstants")
    @TestApi
    public static final int ACCESS_FLAG_MASK_ALL =
            ACCESS_FLAG_PREGRANTED
                    | ACCESS_FLAG_UPGRADE_GRANTED
                    | ACCESS_FLAG_OTHER_GRANTED
                    | ACCESS_FLAG_OTHER_DENIED
                    | ACCESS_FLAG_USER_GRANTED
                    | ACCESS_FLAG_USER_DENIED;

    @Hide
    @IntDef(
            prefix = {"ACCESS_FLAG_"},
            flag = true,
            value = {
                ACCESS_FLAG_PREGRANTED,
                ACCESS_FLAG_UPGRADE_GRANTED,
                ACCESS_FLAG_OTHER_GRANTED,
                ACCESS_FLAG_OTHER_DENIED,
                ACCESS_FLAG_USER_GRANTED,
                ACCESS_FLAG_USER_DENIED
            })
    @Retention(RetentionPolicy.SOURCE)
    @interface AppInteractionAccessFlags {}

    private final IAppInteractionManager mService;
    private final Context mContext;

    private final ArrayMap<
                    OnAppInteractionAccessChangedListener,
                    OnAppInteractionAccessChangeListenerDelegate>
            mListeners = new ArrayMap<>();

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
     * Creates an intent which can be used to request App Interaction access for the given target
     * app.
     *
     * <p>The intent MUST be used with {@link android.app.Activity#startActivityForResult}. The
     * result code of the activity will be {@link android.app.Activity#RESULT_OK} if the request was
     * granted, {@link android.app.Activity#RESULT_CANCELED} if not.</p>
     *
     * @param targetPackageName The app access is being requested for.
     * @return The created intent.
     */
    public @NonNull Intent createRequestAccessIntent(@NonNull String targetPackageName) {
        try {
            return mService.createRequestAccessIntent(targetPackageName);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Checks whether the given agent has access to app functions of the given target app, or if the
     * access is not {@link #getAccessRequestState(String) valid}. Requires the {@link
     * Manifest.permission#MANAGE_APP_INTERACTION_ACCESS} permission if the
     * {@code agentPackageName} is not the calling app.
     *
     * @param agentPackageName The package name of the agent
     * @param targetPackageName The package name of the target
     * @return The state of the access, one of {@link #ACCESS_REQUEST_STATE_GRANTED}, {@link
     *     #ACCESS_REQUEST_STATE_DENIED}, or {@link #ACCESS_REQUEST_STATE_UNREQUESTABLE}
     */
    @SystemApi
    @RequiresPermission(value = MANAGE_APP_INTERACTION_ACCESS, conditional = true)
    @AppInteractionAccessState
    public int getAccessRequestState(
            @NonNull String agentPackageName, @NonNull String targetPackageName) {
        try {
            return mService.getAccessRequestState(
                    agentPackageName,
                    mContext.getUserId(),
                    targetPackageName,
                    mContext.getUserId());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Checks whether the calling app has access to app interactions of the given target app or
     * if the access is invalid (not able to be requested). An access is valid if:
     * 1. The agent (calling app) and target apps are both installed, and the agent has visibility
     * of the target.
     * 2. The agent has the {@link Manifest.permission#EXECUTE_APP_FUNCTIONS} permission granted.
     * 3. The agent is allowlisted by the system.
     * 4. The target has an {@link android.app.appfunctions.AppFunctionService}.
     *
     * @param targetPackageName The package name of the target
     * @return The state of the access, one of {@link #ACCESS_REQUEST_STATE_GRANTED}, {@link
     *     #ACCESS_REQUEST_STATE_DENIED}, or {@link #ACCESS_REQUEST_STATE_UNREQUESTABLE}
     */
    @AppInteractionAccessState
    public int getAccessRequestState(@NonNull String targetPackageName) {
        return getAccessRequestState(mContext.getOpPackageName(), targetPackageName);
    }

    /**
     * Get the access flags for a given agent and target. These flags include extra information
     * about the access state (whether it is pregranted, if the user has set state, etc.). Returns 0
     * if the access is not {@link #getAccessRequestState(String) valid}.
     *
     * @param agentPackageName The package name of the agent
     * @param targetPackageName The package name of the target
     * @return The flags for the given agent and target app, or 0 if the combination is not valid
     */
    @SystemApi
    @RequiresPermission(MANAGE_APP_INTERACTION_ACCESS)
    @AppInteractionAccessFlags
    public int getAccessFlags(@NonNull String agentPackageName, @NonNull String targetPackageName) {
        try {
            return mService.getAccessFlags(
                    agentPackageName,
                    mContext.getUserId(),
                    targetPackageName,
                    mContext.getUserId());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Updates the access flags for the given agent and target. If the access is not {@link
     * #getAccessRequestState(String) valid}, this method is a no-op.
     *
     * @param agentPackageName The package name of the agent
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
            @NonNull String agentPackageName,
            @NonNull String targetPackageName,
            @AppInteractionAccessFlags int flagMask,
            @AppInteractionAccessFlags int flags) {
        try {
            mService.updateAccessFlags(
                    agentPackageName,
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
     * Gets all {@link #getAccessRequestState(String) valid} agent package names.
     *
     * @return A list of all agent package names
     */
    @SystemApi
    @RequiresPermission(MANAGE_APP_INTERACTION_ACCESS)
    public @NonNull List<String> getAgentPackageNames() {
        try {
            return mService.getAgentPackageNames(mContext.getUserId());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Get the package names and access flags for targets of a given agent.
     *
     * @param packageName agent package name
     * @return A map of target package names to their {@link AppInteractionAccessFlags}, or {@code
     *     null} if the provided {@code packageName} is not a valid agent.
     */
    @SystemApi
    @RequiresPermission(value = MANAGE_APP_INTERACTION_ACCESS)
    // NullableCollection suppressed to differentiate empty state from absence of value following
    // API guidelines
    @SuppressLint("NullableCollection")
    public @Nullable Map<String, Integer> getAgentAccessFlags(@NonNull String packageName) {
        try {
            return mService.getAgentAccessFlags(packageName, mContext.getUserId());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Get the package names and access flags for agents of a given target.
     *
     * @param packageName target package name
     * @return A map of agent package names to their {@link AppInteractionAccessFlags}, or {@code
     *     null} if the provided {@code packageName} is not a valid target.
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
    public void addAccessChangedListener(
            @NonNull Executor executor, @NonNull OnAppInteractionAccessChangedListener listener) {
        synchronized (mListeners) {
            if (mListeners.containsKey(listener)) {
                return;
            }
            final OnAppInteractionAccessChangeListenerDelegate delegate =
                    new OnAppInteractionAccessChangeListenerDelegate(
                            listener, executor, mContext.getUserId());
            try {
                mService.addOnAccessChangedListener(delegate, mContext.getUserId());
            } catch (RemoteException e) {
                throw e.rethrowFromSystemServer();
            }
            mListeners.put(listener, delegate);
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
        synchronized (mListeners) {
            if (!mListeners.containsKey(listener)) {
                return;
            }
            try {
                final OnAppInteractionAccessChangeListenerDelegate delegate =
                        mListeners.get(listener);
                mService.removeOnAccessChangedListener(delegate, delegate.mUserId);
            } catch (RemoteException e) {
                throw e.rethrowFromSystemServer();
            }
            mListeners.remove(listener);
        }
    }

    /**
     * Creates an app interaction session for the given params.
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
                    mContext.getUserId(),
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
                                    () -> callback.onResult(new AppInteractionSession(session)));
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

    /**
     * Listener for changes to app interaction access for an agent.
     */
    @SystemApi
    public interface OnAppInteractionAccessChangedListener {
        /**
         * Called when the app interaction access for an agent UID changes.
         *
         * @param agentUid The agent UID
         */
        void onAppInteractionAccessChanged(int agentUid);
    }

    private static final class OnAppInteractionAccessChangeListenerDelegate
            extends IOnAppInteractionAccessChangeListener.Stub {

        private final OnAppInteractionAccessChangedListener mListener;
        private final Executor mExecutor;
        private final int mUserId;

        private OnAppInteractionAccessChangeListenerDelegate(
                OnAppInteractionAccessChangedListener listener, Executor executor, int userId) {
            mListener = listener;
            mExecutor = executor;
            mUserId = userId;
        }

        @Override
        public void onAppInteractionAccessChanged(int agentUid) {
            final long token = Binder.clearCallingIdentity();
            try {
                mExecutor.execute(() -> mListener.onAppInteractionAccessChanged(agentUid));
            } finally {
                Binder.restoreCallingIdentity(token);
            }
        }
    }
}
