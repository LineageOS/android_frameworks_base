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

package com.android.server.companion.association;

import static android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND;
import static com.android.internal.util.CollectionUtils.any;
import static com.android.internal.util.CollectionUtils.filter;
import static com.android.server.companion.utils.PermissionsUtils.PERM_SET_TO_PERMS;
import static com.android.server.companion.utils.RolesUtils.NLS_PROFILES;
import static com.android.server.companion.utils.RolesUtils.isRoleInUseByAssociations;
import static com.android.server.companion.utils.RolesUtils.isRolelessProfile;
import static com.android.server.companion.utils.RolesUtils.removeRoleHolderForAssociation;

import static java.util.Objects.requireNonNull;
import static java.util.concurrent.TimeUnit.DAYS;

import android.annotation.NonNull;
import android.annotation.SuppressLint;
import android.annotation.UserIdInt;
import android.app.ActivityManager;
import android.app.NotificationManager;
import android.companion.AssociationInfo;
import android.companion.Flags;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.PackageManagerInternal;
import android.content.pm.ResolveInfo;
import android.os.Binder;
import android.os.SystemProperties;
import android.os.UserHandle;
import android.service.notification.NotificationListenerService;
import android.util.Slog;

import com.android.internal.util.CollectionUtils;
import com.android.server.companion.datatransfer.SystemDataTransferRequestStore;
import com.android.server.companion.devicepresence.CompanionAppBinder;
import com.android.server.companion.devicepresence.DevicePresenceProcessor;
import com.android.server.companion.devicetrust.TrustedDeviceStore;
import com.android.server.companion.devicetrust.TrustKeyStore;
import com.android.server.companion.transport.CompanionTransportManager;
import com.android.server.companion.utils.PermissionsUtils;
import com.android.server.companion.utils.RolesUtils;

import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * This class responsible for disassociation.
 */
@SuppressLint("LongLogTag")
public class DisassociationProcessor {

    public static final String REASON_REVOKED = "revoked";
    public static final String REASON_SELF_IDLE = "self-idle";
    public static final String REASON_SHELL = "shell";
    public static final String REASON_LEGACY = "legacy";
    public static final String REASON_API = "api";
    public static final String REASON_PKG_DATA_CLEARED = "pkg-data-cleared";

    private static final String TAG = "CDM_DisassociationProcessor";

    private static final String SYS_PROP_DEBUG_REMOVAL_TIME_WINDOW =
            "debug.cdm.cdmservice.removal_time_window";
    private static final long ASSOCIATION_REMOVAL_TIME_WINDOW_DEFAULT = DAYS.toMillis(90);

    @NonNull
    private final Context mContext;
    @NonNull
    private final AssociationStore mAssociationStore;
    @NonNull
    private final PackageManagerInternal mPackageManagerInternal;
    @NonNull
    private final PackageManager mPackageManager;
    @NonNull
    private final DevicePresenceProcessor mDevicePresenceMonitor;
    @NonNull
    private final SystemDataTransferRequestStore mSystemDataTransferRequestStore;
    @NonNull
    private final CompanionAppBinder mCompanionAppController;
    @NonNull
    private final CompanionTransportManager mTransportManager;
    @NonNull
    private final TrustedDeviceStore mTrustedDeviceStore;
    @NonNull
    private final TrustKeyStore mTrustKeyStore;
    private final OnPackageVisibilityChangeListener mOnPackageVisibilityChangeListener;
    private final ActivityManager mActivityManager;
    private final NotificationManager mNotificationManager;

    public DisassociationProcessor(@NonNull Context context,
            @NonNull ActivityManager activityManager,
            @NonNull AssociationStore associationStore,
            @NonNull PackageManagerInternal packageManager,
            @NonNull DevicePresenceProcessor devicePresenceMonitor,
            @NonNull CompanionAppBinder applicationController,
            @NonNull SystemDataTransferRequestStore systemDataTransferRequestStore,
            @NonNull CompanionTransportManager companionTransportManager,
            @NonNull TrustedDeviceStore trustedDeviceStore,
            @NonNull NotificationManager notificationManager,
            @NonNull TrustKeyStore trustKeyStore) {
        mContext = context;
        mActivityManager = activityManager;
        mAssociationStore = associationStore;
        mPackageManagerInternal = packageManager;
        mOnPackageVisibilityChangeListener =
                new OnPackageVisibilityChangeListener();
        mDevicePresenceMonitor = devicePresenceMonitor;
        mCompanionAppController = applicationController;
        mSystemDataTransferRequestStore = systemDataTransferRequestStore;
        mTransportManager = companionTransportManager;
        mTrustedDeviceStore = trustedDeviceStore;
        mTrustKeyStore = trustKeyStore;
        mNotificationManager = notificationManager;
        mPackageManager = context.getPackageManager();
    }

    /**
     * Disassociate an association by id.
     */
    public void disassociate(int id, String reason) {
        Slog.i(TAG, "Disassociating id=[" + id + "]...");

        final AssociationInfo association;
        try {
            // Attempt to get the association.
            association = mAssociationStore.getAssociationWithCallerChecks(id);
        } catch (IllegalArgumentException e) {
            // The association does not exist. This is NOT an error for disassociation.
            // It means our job is already done. Log it and return successfully.
            Slog.w(TAG, "Association id=" + id + " is already disassociated.");
            return;
        }

        final int userId = association.getUserId();
        final String packageName = association.getPackageName();
        final String deviceProfile = association.getDeviceProfile();

        final List<AssociationInfo> otherActiveAssociations = filter(
                mAssociationStore.getActiveAssociationsByPackage(userId, packageName),
                it -> id != it.getId()
        );
        final boolean isRoleInUseByOtherAssociations =
                isRoleInUseByAssociations(otherActiveAssociations, deviceProfile);

        final int packageProcessImportance = getPackageProcessImportance(userId, packageName);
        if (packageProcessImportance <= IMPORTANCE_FOREGROUND
                && ((deviceProfile != null && !isRoleInUseByOtherAssociations)
                        || (deviceProfile == null
                            && !CollectionUtils.isEmpty(association.getExtraPermissions())))) {
            // Need to remove the app from the list of role holders, but the process is visible
            // to the user at the moment, so we'll need to do it later.
            Slog.i(TAG, "Cannot disassociate id=[" + id + "] now - process is visible. "
                    + "Start listening to package importance...");

            mAssociationStore.updateAssociation(id, a -> (new AssociationInfo.Builder(a))
                    .setRevoked(true)
                    .build());
            startListening();
            return;
        }

        // Detach transports and listeners if exists
        mTransportManager.removeListeners(id);
        mTransportManager.detachSystemDataTransport(id);

        // Association cleanup.
        mSystemDataTransferRequestStore.removeRequestsByAssociationId(userId, id);
        mAssociationStore.removeAssociation(association.getId(), reason);
        mTrustedDeviceStore.removeSessionKey(userId, id);
        mTrustKeyStore.removeSessionUnique(userId, id);

        // Revoke NLS if the last association has been removed for the package
        Binder.withCleanCallingIdentity(() -> {
            if (mAssociationStore.getAssociationsByPackage(userId, packageName).isEmpty()) {
                if (association.getDeviceProfile() != null
                        && NLS_PROFILES.contains(association.getDeviceProfile())) {
                    Intent nlsIntent = new Intent(
                            NotificationListenerService.SERVICE_INTERFACE);
                    List<ResolveInfo> matchedServiceList = mContext.getPackageManager()
                            .queryIntentServicesAsUser(nlsIntent, /* flags */ 0, userId);
                    for (ResolveInfo service : matchedServiceList) {
                        if (service.getComponentInfo().getComponentName().getPackageName()
                                .equals(packageName)) {
                            mNotificationManager.setNotificationListenerAccessGranted(
                                    service.getComponentInfo().getComponentName(), false, false);
                        }
                    }
                }
            }
        });

        // If the device profile is null and extraPermission is not empty,
        // revoke the granted extra permissions.
        if (deviceProfile == null && !CollectionUtils.isEmpty(association.getExtraPermissions())) {
            revokeExtraPermissionsForNonProfile(association.getPackageName(),
                    association.getExtraPermissions(), association.getUserId());
        }

        // If role is not in use by other associations, revoke the role.
        // Do not need to remove the system role since it was pre-granted by the system.
        if (!isRoleInUseByOtherAssociations && deviceProfile != null
                && !isRolelessProfile(deviceProfile)) {
            removeRoleHolderForAssociation(mContext, association.getUserId(),
                    association.getPackageName(), association.getDeviceProfile(), (success) -> {
                        if (success) {
                            // If the permission is used by other non-profile devices, reconcile it.
                            reconcileNonProfileDevicesPermissions(association.getPackageName(),
                                    association.getUserId());
                        }
                    });
        }
        // Handle unbind in DevicePresenceProcessor instead.
        if (!Flags.notifyAssociationRemoved()) {
            // Unbind the app if needed.
            final boolean hasPackageAssociations = !mAssociationStore
                    .getActiveAssociationsByPackage(userId, packageName).isEmpty();
            if (!hasPackageAssociations) {
                mCompanionAppController.unbindCompanionApp(userId, packageName);
                return;
            }
            final boolean wasPresent = mDevicePresenceMonitor.isDevicePresent(id);
            if (!wasPresent || !association.isNotifyOnDeviceNearby()) {
                return;
            }
            final boolean shouldStayBound = any(
                    mAssociationStore.getActiveAssociationsByPackage(userId, packageName),
                    it -> it.isNotifyOnDeviceNearby()
                            && mDevicePresenceMonitor.isDevicePresent(it.getId()));
            if (!shouldStayBound) {
                mCompanionAppController.unbindCompanionApp(userId, packageName);
            }
        }
    }

    /**
     * @deprecated Use {@link #disassociate(int, String)} instead.
     */
    @Deprecated
    public void disassociate(int userId, String packageName, String macAddress) {
        AssociationInfo association = mAssociationStore.getFirstAssociationByAddress(userId,
                packageName, macAddress);

        if (association == null) {
            throw new IllegalArgumentException(
                    "Association for mac address=[" + macAddress + "] doesn't exist");
        }

        mAssociationStore.getAssociationWithCallerChecks(association.getId());

        disassociate(association.getId(), REASON_LEGACY);
    }

    @SuppressLint("MissingPermission")
    private int getPackageProcessImportance(@UserIdInt int userId, @NonNull String packageName) {
        return Binder.withCleanCallingIdentity(() -> {
            final int uid =
                    mPackageManagerInternal.getPackageUid(packageName, /* flags */0, userId);
            return mActivityManager.getUidImportance(uid);
        });
    }

    private void startListening() {
        Slog.i(TAG, "Start listening to uid importance changes...");
        try {
            Binder.withCleanCallingIdentity(
                    () -> mActivityManager.addOnUidImportanceListener(
                            mOnPackageVisibilityChangeListener,
                            ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE));
        } catch (IllegalArgumentException e) {
            Slog.e(TAG, "Failed to start listening to uid importance changes.");
        }
    }

    private void stopListening() {
        Slog.i(TAG, "Stop listening to uid importance changes.");
        try {
            Binder.withCleanCallingIdentity(() -> mActivityManager.removeOnUidImportanceListener(
                    mOnPackageVisibilityChangeListener));
        } catch (IllegalArgumentException e) {
            Slog.e(TAG, "Failed to stop listening to uid importance changes.");
        }
    }

    /**
     * Remove idle self-managed associations.
     */
    public void removeIdleSelfManagedAssociations() {
        Slog.i(TAG, "Removing idle self-managed associations.");

        final long currentTime = System.currentTimeMillis();
        long removalWindow = SystemProperties.getLong(SYS_PROP_DEBUG_REMOVAL_TIME_WINDOW, -1);
        if (removalWindow <= 0) {
            // 0 or negative values indicate that the sysprop was never set or should be ignored.
            removalWindow = ASSOCIATION_REMOVAL_TIME_WINDOW_DEFAULT;
        }

        for (AssociationInfo association : mAssociationStore.getAssociations()) {
            if (!association.isSelfManaged()) continue;

            final long delta = currentTime - association.getLastTimeConnectedMs();
            final boolean isInactive = delta >= 0 && delta >= removalWindow;
            if (!isInactive) continue;

            final int id = association.getId();

            Slog.i(TAG, "Removing inactive self-managed association=[" + association.toShortString()
                    + "].");
            disassociate(id, REASON_SELF_IDLE);
        }
    }

    /**
     * An OnUidImportanceListener class which watches the importance of the packages.
     * In this class, we ONLY interested in the importance of the running process is greater than
     * {@link ActivityManager.RunningAppProcessInfo#IMPORTANCE_VISIBLE}.
     *
     * Lastly remove the role holder for the revoked associations for the same packages.
     *
     * @see #disassociate(int, String)
     */
    private class OnPackageVisibilityChangeListener implements
            ActivityManager.OnUidImportanceListener {
        // This method is called when the importance of a uid (app) changes.
        // We only care about changes where the app is moving to the background.
        // (e.g., the app currently is not at the top of the screen that the user
        // is interacting with.)
        @Override
        public void onUidImportance(int uid, int importance) {
            // Higher importance values indicate the app is less important.
            // We are only interested when the process importance level
            // is greater than IMPORTANCE_FOREGROUND.
            if (importance <= IMPORTANCE_FOREGROUND) {
                return;
            }

            // A UID can be shared by multiple packages if android:sharedUserId is used.
            // We must get all packages for the UID to ensure we find the correct one.
            final String[] packageNames = mPackageManager.getPackagesForUid(uid);
            if (packageNames == null || packageNames.length == 0) {
                // Not interested in this uid.
                return;
            }

            int userId = UserHandle.getUserId(uid);
            for (String packageName : packageNames) {
                for (AssociationInfo association : mAssociationStore.getRevokedAssociations(userId,
                        packageName)) {
                    disassociate(association.getId(), REASON_REVOKED);
                }
            }

            if (mAssociationStore.getRevokedAssociations().isEmpty()) {
                stopListening();
            }
        }
    }

    private void revokeExtraPermissionsForNonProfile(String packageName,
            Set<String> permissionSetKeys,
            int userId
    ) {
        if (permissionSetKeys == null || permissionSetKeys.isEmpty()) {
            return;
        }
        requireNonNull(packageName);

        Binder.withCleanCallingIdentity(() -> {
            final UserHandle user = UserHandle.of(userId);
            final PackageManager userPackageManager = mContext.createContextAsUser(
                user, 0).getPackageManager();
            final PackageManager packageManager = mContext.getPackageManager();

            PermissionsUtils.getIndividualPermissionsFromKeys(permissionSetKeys).stream()
                    .filter(permission ->
                            userPackageManager.checkPermission(permission, packageName)
                                == PackageManager.PERMISSION_GRANTED
                            && !checkIfOtherAssociationsNeedPermission(
                                    packageName, userId, permission))
                    .forEach(permission ->
                            packageManager.revokeRuntimePermission(packageName, permission, user));
        });
    }

    private boolean checkIfOtherAssociationsNeedPermission(String packageName, int userId,
            String permission) {
        return mAssociationStore.getAssociationsByPackage(userId, packageName)
                .stream()
                .anyMatch(
                        associationInfo -> {
                            Collection<Integer> permissionIds;
                            String deviceProfile = associationInfo.getDeviceProfile();
                            // Get the initial stream of permission IDs
                            // based on whether a profile exists.
                            if (deviceProfile == null) {
                                // No device profile. Use the "extra permissions".
                                permissionIds = PermissionsUtils.extraPermissionsToIds(
                                        associationInfo.getExtraPermissions());
                            } else {
                                // A device profile exists. Get permission IDs from the profile.
                                permissionIds = RolesUtils.getPermsForProfile(deviceProfile);
                            }

                            // Convert the stream of IDs into a stream of actual permission strings.
                            return permissionIds.stream()
                                    .map(PERM_SET_TO_PERMS::get)
                                    .filter(Objects::nonNull)
                                    .flatMap(Collection::stream)
                                    .anyMatch(permission::equals);
                        });
    }

    private void reconcileNonProfileDevicesPermissions(String packageName, int userId) {
        Binder.withCleanCallingIdentity(() -> {
            final UserHandle user = UserHandle.of(userId);
            final PackageManager userPackageManager = mContext.createContextAsUser(user, 0).getPackageManager();
            final PackageManager packageManager = mContext.getPackageManager();

            PermissionsUtils.getIndividualPermissionsFromKeys(
                    mAssociationStore.getAssociationsByPackage(userId, packageName).stream()
                            .filter(associationInfo ->
                                    associationInfo.getDeviceProfile() == null
                            )
                            .flatMap(associationInfo ->
                                    associationInfo.getExtraPermissions().stream()
                            )
                            .collect(Collectors.toSet())
                    ).stream()
                    .filter(permission ->
                            userPackageManager.checkPermission(permission, packageName)
                                    != PackageManager.PERMISSION_GRANTED
                    )
                    .forEach(permission ->
                            packageManager.grantRuntimePermission(packageName, permission, user));
        });
    }
}
