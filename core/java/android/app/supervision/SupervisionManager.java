/*
 * Copyright (C) 2024 The Android Open Source Project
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

package android.app.supervision;

import static android.Manifest.permission.BYPASS_ROLE_QUALIFICATION;
import static android.Manifest.permission.INTERACT_ACROSS_USERS;
import static android.Manifest.permission.MANAGE_ROLE_HOLDERS;
import static android.Manifest.permission.MANAGE_SUPERVISION;
import static android.Manifest.permission.MANAGE_USERS;
import static android.Manifest.permission.QUERY_USERS;
import static android.permission.flags.Flags.FLAG_ENABLE_SYSTEM_SUPERVISION_ROLE_BEHAVIOR;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.RequiresPermission;
import android.annotation.SdkConstant;
import android.annotation.SdkConstant.SdkConstantType;
import android.annotation.SystemApi;
import android.annotation.SystemService;
import android.annotation.TestApi;
import android.annotation.UserHandleAware;
import android.annotation.UserIdInt;
import android.app.supervision.flags.Flags;
import android.content.Context;
import android.content.Intent;
import android.os.IpcDataCache;
import android.os.RemoteException;

import java.util.ArrayList;
import java.util.List;

/**
 * This class provides information about and manages supervision.
 */
@SystemService(Context.SUPERVISION_SERVICE)
@SystemApi
public class SupervisionManager {

    private static final int GET_POLICIES_CACHE_SIZE = 8;
    private static final String GET_POLICIES_API = "get_supervision_policies";
    private static final String GET_POLICIES_CACHE_NAME = "SupervisionManagerPolicies";
    private static final IpcDataCache.Config sSupervisionManagerCache =
            new IpcDataCache.Config(
                    GET_POLICIES_CACHE_SIZE, IpcDataCache.MODULE_SYSTEM, GET_POLICIES_API);
    private final IpcDataCache<Integer, List<Policy>> mGetPoliciesCache;

    /**
     * Listener for supervision state changes.
     */
    @Hide
    public abstract static class SupervisionListener {
        protected final ISupervisionListener mListener =
                new ISupervisionListener.Stub() {
                    @Override
                    public void onSetSupervisionEnabled(int userId, boolean enabled) {
                        if (enabled) {
                            onSupervisionEnabled(userId);
                        } else {
                            onSupervisionDisabled(userId);
                        }
                    }

                    @Override
                    public void onPolicyChanged(Policy policy) {
                        if (Flags.enableSupervisionManagerPolicyApis()) {
                            SupervisionListener.this.onPolicyChanged(policy);
                        }
                    }
                };

        /**
         * Called after supervision has been enabled for a given user.
         *
         * @param userId Int ID of the user for whom supervision was enabled.
         */
        @Hide
        public void onSupervisionEnabled(@UserIdInt int userId) {}

        /**
         * Called after supervision has been enabled for a given user.
         *
         * @param userId Int ID of the user for whom supervision was enabled.
         */
        @Hide
        public void onSupervisionDisabled(@UserIdInt int userId) {}

        /**
         * Called after a policy has been changed.
         *
         * @param policy the policy that has changed
         */
        @Hide
        public void onPolicyChanged(Policy policy) {}
    }

    private final Context mContext;
    @Nullable private final ISupervisionManager mService;

    /**
     * Activity Action: Ask the user to confirm enabling supervision.
     *
     * <p>The intent must be invoked via {@link android.app.Activity#startActivityForResult} to
     * receive the result of whether or not the user approved the action. If approved, the result
     * will be {@link android.app.Activity#RESULT_OK}.
     *
     * <p>If supervision is already enabled, the operation will return a failure result.
     */
    @SystemApi
    @SdkConstant(SdkConstantType.ACTIVITY_INTENT_ACTION)
    public static final String ACTION_ENABLE_SUPERVISION =
            "android.app.supervision.action.ENABLE_SUPERVISION";

    /**
     * Activity Action: Request to disable supervision.
     *
     * <p>The intent can only be started by apps that hold the {@link
     * android.app.role.RoleManager#ROLE_SUPERVISION} role. If there are no other apps that hold the
     * role, supervision will be disabled and the role will be removed from the calling app.
     *
     * <p>If there are other apps that hold the role, then the role will still be removed from the
     * calling app, but supervision will remain enabled.
     */
    @SystemApi
    @SdkConstant(SdkConstantType.ACTIVITY_INTENT_ACTION)
    public static final String ACTION_DISABLE_SUPERVISION =
            "android.app.supervision.action.DISABLE_SUPERVISION";

    /**
     * Activity Action: Ask the user for supervision approval.
     *
     * <p>Matching activities from apps that hold the {@link
     * android.app.role.RoleManager#ROLE_SUPERVISION} role will be included as alternative approval
     * options in the activity started by the intent returned from {@link
     * #createConfirmSupervisionCredentialsIntent()}.
     *
     * <p>A result code of {@link android.app.Activity#RESULT_OK} indicates successful supervision
     * approval confirmation.
     */
    @Hide
    @SdkConstant(SdkConstantType.ACTIVITY_INTENT_ACTION)
    @SystemApi
    @FlaggedApi(Flags.FLAG_ENABLE_CONFIRM_SUPERVISION_APPROVAL_API)
    public static final String ACTION_CONFIRM_SUPERVISION_APPROVAL =
            "android.app.supervision.action.CONFIRM_SUPERVISION_APPROVAL";

    /**
     * Optional intent extra indicating whether the additional approval methods should be restricted
     * to those of the calling package.
     *
     * <p>Type: Boolean
     *
     * <p>When set to {@code true} by an app holding the {@link
     * android.app.role.RoleManager#ROLE_SUPERVISION}, the user will only be presented with
     * supervision approval methods provided by the platform and the role holder.
     */
    @SystemApi
    @FlaggedApi(Flags.FLAG_ALLOW_RESTRICTED_APPROVAL_METHODS)
    public static final String EXTRA_RESTRICT_APPROVAL_METHODS =
            "android.app.supervision.extra.RESTRICT_APPROVAL_METHODS";

    /**
     * SupervisionService's identifier for setting policies or restrictions in {@link
     * DevicePolicyManager}.
     */
    @Hide
    public static final String SUPERVISION_SYSTEM_ENTITY = SupervisionManager.class.getName();

    @Hide
    public SupervisionManager(Context context, @Nullable ISupervisionManager service) {
        mContext = context;
        mService = service;

        mGetPoliciesCache =
                new IpcDataCache<>(
                        sSupervisionManagerCache.child(GET_POLICIES_CACHE_NAME),
                        (userId) -> {
                            try {
                                if (service == null) {
                                    return new ArrayList<>();
                                }
                                return service.getPolicies((int) userId);
                            } catch (RemoteException e) {
                                throw e.rethrowFromSystemServer();
                            }
                        });
    }

    /**
     * Creates an {@link Intent} that can be used with {@link Context#startActivity(Intent)} to
     * launch the activity to verify supervision credentials.
     *
     * <p>A valid {@link Intent} is always returned if supervision is enabled at the time this API
     * is called, the launched activity still need to perform validity checks as the supervision
     * state can change when the activity is launched. A null intent is returned if supervision is
     * disabled at the time of this API call.
     *
     * <p>A result code of {@link android.app.Activity#RESULT_OK} indicates successful verification
     * of the supervision credentials.
     */
    @SystemApi
    @RequiresPermission(anyOf = {MANAGE_USERS, QUERY_USERS})
    @Nullable
    public Intent createConfirmSupervisionCredentialsIntent() {
        if (mService != null) {
            try {
                Intent result =
                        mService.createConfirmSupervisionCredentialsIntent(mContext.getUserId());
                if (result != null) {
                    result.prepareToEnterProcess(
                            Intent.LOCAL_FLAG_FROM_SYSTEM, mContext.getAttributionSource());
                }
                return result;
            } catch (RemoteException e) {
                throw e.rethrowFromSystemServer();
            }
        }
        return null;
    }

    /**
     * Returns whether supervision is enabled for the current user.
     */
    @SystemApi
    @RequiresPermission(anyOf = {MANAGE_USERS, QUERY_USERS})
    @UserHandleAware(requiresPermissionIfNotCaller = INTERACT_ACROSS_USERS)
    public boolean isSupervisionEnabled() {
        return isSupervisionEnabledForUser(mContext.getUserId());
    }

    /**
     * Returns whether supervision is enabled for the given user.
     */
    @Hide
    @RequiresPermission(anyOf = {MANAGE_USERS, QUERY_USERS})
    @UserHandleAware(requiresPermissionIfNotCaller = INTERACT_ACROSS_USERS)
    public boolean isSupervisionEnabledForUser(@UserIdInt int userId) {
        if (mService != null) {
            try {
                return mService.isSupervisionEnabledForUser(userId);
            } catch (RemoteException e) {
                throw e.rethrowFromSystemServer();
            }
        }
        return false;
    }

    /**
     * Sets whether the supervision is enabled for the current user.
     */
    @TestApi
    @UserHandleAware(requiresPermissionIfNotCaller = INTERACT_ACROSS_USERS)
    public void setSupervisionEnabled(boolean enabled) {
        setSupervisionEnabledForUser(mContext.getUserId(), enabled);
    }

    /**
     * Sets whether the supervision is enabled for the given user.
     */
    @Hide
    @UserHandleAware(requiresPermissionIfNotCaller = INTERACT_ACROSS_USERS)
    public void setSupervisionEnabledForUser(@UserIdInt int userId, boolean enabled) {
        if (mService != null) {
            try {
                mService.setSupervisionEnabledForUser(userId, enabled);
            } catch (RemoteException e) {
                throw e.rethrowFromSystemServer();
            }
        }
    }

    /**
     * Returns the package name of the app that is acting as the active supervision app or null if
     * supervision is disabled.
     * @deprecated Multiple applications can now hold the {@link
     * android.app.role.RoleManager#ROLE_SUPERVISION} role. To find all apps with this role,
     * please use {@link android.app.role.RoleManager#getRoleHolders(String)}.
     */
    @Hide
    @UserHandleAware
    @Nullable
    @Deprecated
    public String getActiveSupervisionAppPackage() {
        if (mService != null) {
            try {
                return mService.getActiveSupervisionAppPackage(mContext.getUserId());
            } catch (RemoteException e) {
                throw e.rethrowFromSystemServer();
            }
        }
        return null;
    }

    /**
     * @return {@code true} if bypassing the qualification is allowed for the specified role based
     *     on the current state of the device.
     */
    @SystemApi
    @FlaggedApi(FLAG_ENABLE_SYSTEM_SUPERVISION_ROLE_BEHAVIOR)
    @RequiresPermission(MANAGE_ROLE_HOLDERS)
    public boolean shouldAllowBypassingSupervisionRoleQualification() {
        if (mService != null) {
            try {
                return mService.shouldAllowBypassingSupervisionRoleQualification();
            } catch (RemoteException e) {
                throw e.rethrowFromSystemServer();
            }
        }
        return false;
    }

    /**
     * Sets whether bypassing role qualification is allowed for the supervision role.
     *
     * @param allowBypassing {@code true} if bypassing role qualification is allowed, {@code false}
     *     otherwise.
     */
    @TestApi
    @FlaggedApi(Flags.FLAG_ENABLE_SUPERVISION_MANAGER_POLICY_APIS)
    @RequiresPermission(BYPASS_ROLE_QUALIFICATION)
    public void setShouldAllowBypassingSupervisionRoleQualification(boolean allowBypassing) {
        if (mService != null) {
            try {
                mService.setShouldAllowBypassingSupervisionRoleQualification(allowBypassing);
            } catch (RemoteException e) {
                throw e.rethrowFromSystemServer();
            }
        }
    }

    /**
     * Sets the supervision recovery information.
     */
    @Hide
    public void setSupervisionRecoveryInfo(SupervisionRecoveryInfo recoveryInfo) {
        if (mService != null) {
            try {
                mService.setSupervisionRecoveryInfo(recoveryInfo);
            } catch (RemoteException e) {
                throw e.rethrowFromSystemServer();
            }
        }
    }

    /**
     * Returns the supervision recovery information or null if recovery is not setup.
     */
    @Hide
    @Nullable
    public SupervisionRecoveryInfo getSupervisionRecoveryInfo() {
        if (mService != null) {
            try {
                return mService.getSupervisionRecoveryInfo();
            } catch (RemoteException e) {
                throw e.rethrowFromSystemServer();
            }
        }
        return null;
    }

    /** Returns whether supervision credentials are set up. */
    @SystemApi
    @FlaggedApi(Flags.FLAG_ALLOW_RESTRICTED_APPROVAL_METHODS)
    @RequiresPermission(anyOf = {MANAGE_USERS, QUERY_USERS})
    public boolean hasSupervisionCredentials() {
        if (mService != null) {
            try {
                return mService.hasSupervisionCredentials();
            } catch (RemoteException e) {
                throw e.rethrowFromSystemServer();
            }
        }
        return false;
    }

    /**
     * Registers a listener to be notified on supervision state changes for the current user .
     *
     * @param listener Listener to be registered. Can't be null.
     */
    @Hide
    public void registerSupervisionListener(@NonNull SupervisionListener listener) {
        registerSupervisionListenerForUser(mContext.getUserId(), listener);
    }

    /**
     * Registers a listener to be notified on supervision state changes for a given user.
     *
     * <p>The listener will only be notified on supervision state changes for the specified user.
     *
     * @param userId the int ID of the user to register the listener for.
     * @param listener Listener to be registered. Can't be null.
     */
    @Hide
    public void registerSupervisionListenerForUser(
            @UserIdInt int userId, @NonNull SupervisionListener listener) {
        if (mService != null) {
            try {
                mService.registerSupervisionListener(userId, listener.mListener);
            } catch (RemoteException e) {
                throw e.rethrowFromSystemServer();
            }
        }
    }

    /**
     * Unregisters a listener that was previously registered.
     *
     * @param listener Listener to be unregistered. Can't be null.
     */
    @Hide
    public void unregisterSupervisionListener(@NonNull SupervisionListener listener) {
        if (mService != null) {
            try {
                mService.unregisterSupervisionListener(listener.mListener);
            } catch (RemoteException e) {
                throw e.rethrowFromSystemServer();
            }
        }
    }

    /**
     * Returns a list of all policies that have been set.
     *
     * @return the list of policies
     * @see Policy
     * @throws SecurityException if the caller does not hold the required permissions
     */
    @SystemApi
    @FlaggedApi(Flags.FLAG_ENABLE_SUPERVISION_MANAGER_POLICY_APIS)
    @RequiresPermission(MANAGE_SUPERVISION)
    @NonNull
    public List<Policy> getPolicies() {
        List<Policy> policies = mGetPoliciesCache.query(mContext.getUserId());
        if (policies != null) {
            return policies;
        }
        return new ArrayList<>();
    }

    @Hide
    public static void invalidateGetPoliciesCache() {
        sSupervisionManagerCache.invalidateCache();
    }

    /**
     * Sets a supervision policy.
     *
     * @param policy the supervision policy to set
     * @see Policy
     * @throws IllegalStateException if the policy is invalid, or if supervision is disabled for the
     *     calling user
     * @throws SecurityException if the caller does not hold the required permissions
     */
    @SystemApi
    @FlaggedApi(Flags.FLAG_ENABLE_SUPERVISION_MANAGER_POLICY_APIS)
    @RequiresPermission(MANAGE_SUPERVISION)
    public void setPolicy(@NonNull Policy policy) {
        if (mService != null) {
            try {
                mService.setPolicy(mContext.getUserId(), policy);
            } catch (RemoteException e) {
                throw e.rethrowFromSystemServer();
            }
        }
    }

    /**
     * Sets a user restriction for the given user.
     */
    @Hide
    @RequiresPermission(MANAGE_USERS)
    public void setUserRestrictionForUser(@UserIdInt int userId, @NonNull String restriction,
            boolean enabled) {
        if (mService != null) {
            try {
                mService.setUserRestrictionForUser(userId, restriction, enabled);
            } catch (RemoteException e) {
                throw e.rethrowFromSystemServer();
            }
        }
    }
}
