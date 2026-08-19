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

package com.android.server.companion.association;

import static android.app.PendingIntent.FLAG_CANCEL_CURRENT;
import static android.app.PendingIntent.FLAG_IMMUTABLE;
import static android.app.PendingIntent.FLAG_ONE_SHOT;
import static android.companion.CompanionDeviceManager.RESULT_INTERNAL_ERROR;
import static android.companion.CompanionDeviceManager.RESULT_SECURITY_ERROR;
import static android.companion.CompanionResources.EXTRA_APPLICATION_CALLBACK;
import static android.companion.CompanionResources.EXTRA_ASSOCIATION;
import static android.companion.CompanionResources.EXTRA_ASSOCIATION_REQUEST;
import static android.companion.CompanionResources.EXTRA_FORCE_CANCEL_CONFIRMATION;
import static android.companion.CompanionResources.EXTRA_MAC_ADDRESS;
import static android.companion.CompanionResources.EXTRA_RESULT_RECEIVER;
import static android.companion.CompanionResources.PERMISSION_NOTIFICATIONS;
import static android.companion.CompanionResources.PERMISSION_NOTIFICATION_LISTENER_ACCESS;
import static android.companion.CompanionResources.RESULT_CODE_ASSOCIATION_APPROVED;
import static android.companion.CompanionResources.RESULT_CODE_ASSOCIATION_CREATED;
import static android.companion.CompanionResources.ALLOWED_EXTRA_PERMISSIONS;
import static android.content.ComponentName.createRelative;
import static android.content.pm.PackageManager.FEATURE_WATCH;

import static com.android.server.companion.utils.PackageUtils.enforceUsesCompanionDeviceFeature;
import static com.android.server.companion.utils.PermissionsUtils.PERM_SET_TO_PERMS;
import static com.android.server.companion.utils.PermissionsUtils.enforcePermissionForCreatingAssociation;
import static com.android.server.companion.utils.PermissionsUtils.getIndividualPermissionsFromKeys;
import static com.android.server.companion.utils.RolesUtils.addRoleHolderForAssociation;
import static com.android.server.companion.utils.RolesUtils.getPermsForProfile;
import static com.android.server.companion.utils.RolesUtils.isRoleHolder;
import static com.android.server.companion.utils.RolesUtils.isRolelessProfile;
import static com.android.server.companion.utils.Utils.prepareForIpc;

import static java.util.Objects.requireNonNull;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SuppressLint;
import android.annotation.UserIdInt;
import android.app.ActivityOptions;
import android.app.PendingIntent;
import android.companion.AssociatedDevice;
import android.companion.AssociationInfo;
import android.companion.AssociationRequest;
import android.companion.CompanionDeviceManager;
import android.companion.Flags;
import android.companion.IAssociationRequestCallback;
import android.companion.ICompanionDeviceManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentSender;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.PackageManagerInternal;
import android.graphics.drawable.Icon;
import android.net.MacAddress;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.PersistableBundle;
import android.os.RemoteException;
import android.os.ResultReceiver;
import android.os.UserHandle;
import android.util.ArraySet;
import android.util.Slog;

import com.android.internal.R;
import com.android.internal.util.CollectionUtils;
import com.android.server.companion.CompanionDeviceManagerService;
import com.android.server.companion.transport.Transport;
import com.android.server.companion.utils.PackageUtils;
import com.android.server.companion.utils.PermissionsUtils;
import com.android.server.pm.pkg.AndroidPackage;
import android.content.pm.Signature;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Class responsible for handling incoming {@link AssociationRequest}s.
 * The main responsibilities of an {@link AssociationRequestsProcessor} are:
 * <ul>
 * <li> Requests validation and checking if the package that would own the association holds all
 * necessary permissions.
 * <li> Communication with the requester via a provided
 * {@link CompanionDeviceManager.Callback}.
 * <li> Constructing an {@link Intent} for collecting user's approval (if needed), and handling the
 * approval.
 * <li> Calling to {@link CompanionDeviceManagerService} to create an association when/if the
 * request was found valid and was approved by user.
 * </ul>
 *
 * The class supports two variants of the "Association Flow": the full variant, and the shortened
 * (a.k.a. No-UI) variant.
 * Both flows start similarly: in
 * {@link #processNewAssociationRequest(AssociationRequest, String, int, IAssociationRequestCallback)}
 * invoked from
 * {@link CompanionDeviceManagerService.CompanionDeviceManagerImpl#associate(AssociationRequest, IAssociationRequestCallback, String, int)}
 * method call.
 * Then an {@link AssociationRequestsProcessor} makes a decision whether user's confirmation is
 * required.
 *
 * If the user's approval is NOT required: an {@link AssociationRequestsProcessor} invokes
 * {@link #createAssociationAndNotifyApplication(AssociationRequest, String, int, MacAddress, IAssociationRequestCallback, ResultReceiver)}
 * which after calling to  {@link CompanionDeviceManagerService} to create an association, notifies
 * the requester via
 * {@link CompanionDeviceManager.Callback#onAssociationCreated(AssociationInfo)}.
 *
 * If the user's approval is required: an {@link AssociationRequestsProcessor} constructs a
 * {@link PendingIntent} for the approval UI and sends it back to the requester via
 * {@link CompanionDeviceManager.Callback#onAssociationPending(IntentSender)}.
 * When/if user approves the request,  {@link AssociationRequestsProcessor} receives a "callback"
 * from the Approval UI in via {@link #mOnRequestConfirmationReceiver} and invokes
 * {@link #processAssociationRequestApproval(AssociationRequest, IAssociationRequestCallback, ResultReceiver, MacAddress)}
 * which one more time checks that the packages holds all necessary permissions before proceeding to
 * {@link #createAssociationAndNotifyApplication(AssociationRequest, String, int, MacAddress, IAssociationRequestCallback, ResultReceiver)}.
 *
 * @see #processNewAssociationRequest(AssociationRequest, String, int, IAssociationRequestCallback)
 * @see #processAssociationRequestApproval(AssociationRequest, IAssociationRequestCallback,
 * ResultReceiver, MacAddress)
 */
@SuppressLint("LongLogTag")
public class AssociationRequestsProcessor {
    private static final String TAG = "CDM_AssociationRequestsProcessor";

    private static final int ASSOCIATE_WITHOUT_PROMPT_MAX_PER_TIME_WINDOW = 5;
    private static final long ASSOCIATE_WITHOUT_PROMPT_WINDOW_MS = 60 * 60 * 1000; // 60 min;

    // Set of profiles for which the association dialog cannot be skipped.
    private static final Set<String> DEVICE_PROFILES_WITH_REQUIRED_CONFIRMATION = new ArraySet<>(
            Arrays.asList(
                    AssociationRequest.DEVICE_PROFILE_APP_STREAMING,
                    AssociationRequest.DEVICE_PROFILE_NEARBY_DEVICE_STREAMING));

    private final @NonNull Context mContext;
    private final @NonNull PackageManagerInternal mPackageManagerInternal;
    private final @NonNull AssociationStore mAssociationStore;
    @NonNull
    private final ComponentName mCompanionAssociationActivity;

    public AssociationRequestsProcessor(@NonNull Context context,
            @NonNull PackageManagerInternal packageManagerInternal,
            @NonNull AssociationStore associationStore) {
        mContext = context;
        mPackageManagerInternal = packageManagerInternal;
        mAssociationStore = associationStore;
        mCompanionAssociationActivity = createRelative(
                mContext.getString(R.string.config_companionDeviceManagerPackage),
                ".CompanionAssociationActivity");
    }

    /**
     * Handle incoming {@link AssociationRequest}s, sent via
     * {@link ICompanionDeviceManager#associate(AssociationRequest,
     * IAssociationRequestCallback, String, int)}
     */
    public void processNewAssociationRequest(@NonNull AssociationRequest request,
            @NonNull String packageName, @UserIdInt int userId,
            @NonNull IAssociationRequestCallback callback) {
        requireNonNull(request, "Request MUST NOT be null");
        if (request.isSelfManaged()) {
            requireNonNull(request.getDisplayName(), "AssociationRequest.displayName "
                    + "MUST NOT be null.");
        }
        requireNonNull(packageName, "Package name MUST NOT be null");
        requireNonNull(callback, "Callback MUST NOT be null");

        if (!request.getExtraPermissions().isEmpty()
                && !ALLOWED_EXTRA_PERMISSIONS.containsAll(request.getExtraPermissions())) {
            throw new IllegalArgumentException("Unsupported extra permissions.");
        }

        final int packageUid = mPackageManagerInternal.getPackageUid(packageName, 0, userId);
        Slog.d(TAG, "processNewAssociationRequest() " + "request=" + request + ", " + "package=u"
                + userId + "/" + packageName + " (uid=" + packageUid + ")");

        // 1. Enforce permissions and other requirements.
        enforcePermissionForCreatingAssociation(mContext, request, packageUid);
        enforceUsesCompanionDeviceFeature(mContext, userId, packageName);

        // 2a. Check if association can be created without launching UI (i.e. CDM needs NEITHER
        // to perform discovery NOR to collect user consent).
        if (request.isSelfManaged() && !request.isForceConfirmation()
                && !DEVICE_PROFILES_WITH_REQUIRED_CONFIRMATION.contains(request.getDeviceProfile())
                && !willAddRoleHolder(request, packageName, userId)) {
            // 2a.1. Create association right away.
            createAssociationAndNotifyApplication(request, packageName, userId,
                    /* macAddress */ null, callback, /* resultReceiver */ null);
            return;
        }

        // 2a.2. Report an error if a 3p app tries to create a non-self-managed association and
        //       launch UI on watch.
        if (mContext.getPackageManager().hasSystemFeature(FEATURE_WATCH)) {
            String errorMessage = "3p apps are not allowed to create associations on watch.";
            Slog.e(TAG, errorMessage);
            try {
                if (Flags.associationFailureCode()) {
                    callback.onFailure(RESULT_SECURITY_ERROR, errorMessage);
                } else {
                    callback.onFailure(RESULT_INTERNAL_ERROR, errorMessage);
                }
            } catch (RemoteException e) {
                // ignored
            }
            return;
        }

        // 2b. Build a PendingIntent for launching the confirmation UI, and send it back to the app:

        // 2b.1. Populate the request with required info.
        request.setPackageName(packageName);
        request.setUserId(userId);
        request.setSkipPrompt(mayAssociateWithoutPrompt(packageName, userId));
        if (request.getDeviceProfile() == null) {
            request.setRequestedPerms(new ArrayList<>(
                    PermissionsUtils.extraPermissionsToIds(request.getExtraPermissions())));
        } else {
            request.setRequestedPerms(getPermsForProfile(request.getDeviceProfile()));
        }

        // 2b.2. Prepare extras and create an Intent.
        final Bundle extras = new Bundle();
        extras.putParcelable(EXTRA_ASSOCIATION_REQUEST, request);
        extras.putBinder(EXTRA_APPLICATION_CALLBACK, callback.asBinder());
        extras.putParcelable(EXTRA_RESULT_RECEIVER, prepareForIpc(mOnRequestConfirmationReceiver));

        final Intent intent = new Intent();
        intent.setComponent(mCompanionAssociationActivity);
        intent.putExtras(extras);

        // 2b.3. Create a PendingIntent.
        final PendingIntent pendingIntent = createPendingIntent(packageUid, intent);

        // 2b.4. Send the PendingIntent back to the app.
        try {
            callback.onAssociationPending(pendingIntent);
        } catch (RemoteException ignore) {
        }
    }

    /**
     * Process another AssociationRequest in CompanionDeviceActivity to cancel current dialog.
     */
    public PendingIntent buildAssociationCancellationIntent(@NonNull String packageName,
            @UserIdInt int userId) {
        requireNonNull(packageName, "Package name MUST NOT be null");

        enforceUsesCompanionDeviceFeature(mContext, userId, packageName);

        final int packageUid = mPackageManagerInternal.getPackageUid(packageName, 0, userId);

        final Bundle extras = new Bundle();
        extras.putBoolean(EXTRA_FORCE_CANCEL_CONFIRMATION, true);

        final Intent intent = new Intent();
        intent.setComponent(mCompanionAssociationActivity);
        intent.putExtras(extras);

        return createPendingIntent(packageUid, intent);
    }

    private void processAssociationRequestApproval(@NonNull AssociationRequest request,
            @NonNull IAssociationRequestCallback callback,
            @NonNull ResultReceiver resultReceiver, @Nullable MacAddress macAddress) {
        final String packageName = request.getPackageName();
        final int userId = request.getUserId();
        final int packageUid = mPackageManagerInternal.getPackageUid(packageName, 0, userId);

        // 1. Need to check permissions again in case something changed, since we first received
        // this request.
        try {
            enforcePermissionForCreatingAssociation(mContext, request, packageUid);
        } catch (SecurityException e) {
            // Since, at this point the caller is our own UI, we need to catch the exception on
            // forward it back to the application via the callback.
            try {
                if (Flags.associationFailureCode()) {
                    callback.onFailure(RESULT_SECURITY_ERROR, e.getMessage());
                } else {
                    callback.onFailure(RESULT_INTERNAL_ERROR, e.getMessage());
                }
            } catch (RemoteException ignore) {
            }
            return;
        }

        // 2. Create association and notify the application.
        createAssociationAndNotifyApplication(request, packageName, userId, macAddress, callback,
                resultReceiver);
    }

    private void createAssociationAndNotifyApplication(
            @NonNull AssociationRequest request, @NonNull String packageName, @UserIdInt int userId,
            @Nullable MacAddress macAddress, @NonNull IAssociationRequestCallback callback,
            @NonNull ResultReceiver resultReceiver) {
        Binder.withCleanCallingIdentity(() -> {
            createAssociation(userId, packageName, macAddress, request.getDisplayName(),
                    request.getDeviceProfile(), request.getAssociatedDevice(),
                    request.isSelfManaged(), callback, resultReceiver, request.getDeviceIcon(),
                    /* skipRoleGrant= */ false, request.getExtraPermissions(),
                    request.isRemoteAiAgentSupported());
        });
    }

    /**
     * Create an association.
     */
    public void createAssociation(@UserIdInt int userId, @NonNull String packageName,
            @Nullable MacAddress macAddress, @Nullable CharSequence displayName,
            @Nullable String deviceProfile, @Nullable AssociatedDevice associatedDevice,
            boolean selfManaged, @Nullable IAssociationRequestCallback callback,
            @Nullable ResultReceiver resultReceiver, @Nullable Icon deviceIcon,
            boolean skipRoleGrant, @NonNull Set<String> extraPermissions,
            boolean isRemoteAiAgentSupported) {
        final int id = mAssociationStore.getNextId();
        final long timestamp = System.currentTimeMillis();

        // Automatically set transport flags based on device profile.
        int transportFlags = 0;
        if (AssociationRequest.DEVICE_PROFILE_WEARABLE_SENSING.equals(deviceProfile)) {
            // Wearable sensing devices are always granted extended patch diff.
            transportFlags |= Transport.FLAG_EXTEND_PATCH_DIFF;
        }

        final AndroidPackage pkg = mPackageManagerInternal.getPackage(packageName);
        final Signature[] signatures = pkg != null ? pkg.getSigningDetails().getSignatures() : null;
        final String certDigest = signatures != null
                ? android.util.PackageUtils.computeSignaturesSha256Digest(signatures)
                : null;

        final AssociationInfo association =
                new AssociationInfo.Builder(id, userId, packageName)
                        .setDeviceMacAddress(macAddress)
                        .setDisplayName(displayName)
                        .setDeviceProfile(deviceProfile)
                        .setAssociatedDevice(associatedDevice)
                        .setSelfManaged(selfManaged)
                        .setNotifyOnDeviceNearby(false)
                        .setRevoked(false)
                        .setPending(false)
                        .setTimeApproved(timestamp)
                        .setLastTimeConnected(Long.MAX_VALUE)
                        .setSystemDataSyncFlags(0)
                        .setTransportFlags(transportFlags)
                        .setDeviceIcon(deviceIcon)
                        .setDeviceId(null)
                        .setAssociationToken(UUID.randomUUID())
                        .setPackagesToNotify(null)
                        .setMetadata(new PersistableBundle())
                        .setExtraPermissions(extraPermissions)
                        .setRemoteAiAgentSupported(isRemoteAiAgentSupported)
                        .setPackageCertificateDigest(certDigest)
                        .build();

        if (skipRoleGrant) {
            Slog.i(TAG, "Created association for " + association.getDeviceProfile() + " and userId="
                    + association.getUserId() + ", packageName="
                    + association.getPackageName() + " without granting role");
            mAssociationStore.addAssociation(association);
            sendCallbackAndFinish(association, callback, resultReceiver);
        } else {
            // Add role holder for association (if specified) and add new association to store.
            maybeGrantRoleAndStoreAssociation(association, callback, resultReceiver);
        }
    }

    /**
     * Grant a role if specified and add an association to store.
     */
    public void maybeGrantRoleAndStoreAssociation(@NonNull AssociationInfo association,
            @Nullable IAssociationRequestCallback callback,
            @Nullable ResultReceiver resultReceiver) {
        final String deviceProfile = association.getDeviceProfile();

        // If device profile is not specified or role-less, skip role grant and store association.
        if (deviceProfile == null || isRolelessProfile(deviceProfile)) {
            mAssociationStore.addAssociation(association);
            // Grant extra permissions that were requested for this association.
            if (!CollectionUtils.isEmpty(association.getExtraPermissions())) {
                grantExtraPermissionsForNonProfile(association);
            }
            sendCallbackAndFinish(association, callback, resultReceiver);
            return;
        }

        // If the "Device Profile" is specified and it is associated with a role, then make the
        // companion application a holder of the corresponding role.
        addRoleHolderForAssociation(mContext, association, success -> {
            if (success) {
                Slog.i(TAG, "Added " + deviceProfile + " role to userId="
                        + association.getUserId() + ", packageName="
                        + association.getPackageName());
                mAssociationStore.addAssociation(association);
                sendCallbackAndFinish(association, callback, resultReceiver);
            } else {
                Slog.e(TAG, "Failed to add u" + association.getUserId()
                        + "\\" + association.getPackageName()
                        + " to the list of " + deviceProfile + " holders.");
                sendCallbackAndFinish(null, callback, resultReceiver);
            }
        });
    }

    /**
     * Grants requested extra runtime permissions to the specified package for the given user.
     */
    public void grantExtraPermissionsForNonProfile(@NonNull AssociationInfo association) {
        Set<String> permissionSetKeys = association.getExtraPermissions();
        if (CollectionUtils.isEmpty(permissionSetKeys)) {
            return;
        }
        String packageName = association.getPackageName();
        int userId = association.getUserId();
        Set<String> individualPermissionsToGrant =
                getIndividualPermissionsFromKeys(permissionSetKeys);

        // Create a Context for the target user
        Context userContext = mContext.createContextAsUser(UserHandle.of(userId), 0);
        // Get PackageManager for the target user's context
        PackageManager userPackageManager = userContext.getPackageManager();
        for (String permissionToGrant : individualPermissionsToGrant) {
            if (userPackageManager.checkPermission(permissionToGrant, packageName)
                    != PackageManager.PERMISSION_GRANTED) {
                mContext.getPackageManager().grantRuntimePermission(packageName, permissionToGrant,
                        UserHandle.of(userId));
                Slog.i(TAG, "Granted permission " + permissionToGrant + " to package "
                        + packageName);
            }
        }
    }

    private void sendCallbackAndFinish(@Nullable AssociationInfo association,
            @Nullable IAssociationRequestCallback callback,
            @Nullable ResultReceiver resultReceiver) {
        if (association != null) {
            // Send the association back via the app's callback
            if (callback != null) {
                try {
                    callback.onAssociationCreated(association);
                } catch (RemoteException ignore) {
                }
            }

            // Send the association back to CompanionDeviceActivity, so that it can report
            // back to the app via Activity.setResult().
            if (resultReceiver != null) {
                final Bundle data = new Bundle();
                data.putParcelable(EXTRA_ASSOCIATION, association);
                resultReceiver.send(RESULT_CODE_ASSOCIATION_CREATED, data);
            }
        } else {
            // Send the association back via the app's callback
            if (callback != null) {
                try {
                    callback.onFailure(RESULT_INTERNAL_ERROR, "Association doesn't exist.");
                } catch (RemoteException ignore) {
                }
            }

            // Send the association back to CompanionDeviceActivity, so that it can report
            // back to the app via Activity.setResult().
            if (resultReceiver != null) {
                final Bundle data = new Bundle();
                resultReceiver.send(RESULT_INTERNAL_ERROR, data);
            }
        }
    }

    private boolean willAddRoleHolder(@NonNull AssociationRequest request,
            @NonNull String packageName, @UserIdInt int userId) {
        final String deviceProfile = request.getDeviceProfile();
        if (deviceProfile == null || isRolelessProfile(deviceProfile)) return false;

        final boolean isRoleHolder = Binder.withCleanCallingIdentity(
                () -> isRoleHolder(mContext, userId, packageName, deviceProfile));

        // Don't need to "grant" the role, if the package already holds the role.
        return !isRoleHolder;
    }

    private PendingIntent createPendingIntent(int packageUid, Intent intent) {
        final PendingIntent pendingIntent;

        // Using uid of the application that will own the association (usually the same
        // application that sent the request) allows us to have multiple "pending" association
        // requests at the same time.
        // If the application already has a pending association request, that PendingIntent
        // will be cancelled except application wants to cancel the request by the system.
        return Binder.withCleanCallingIdentity(() ->
                PendingIntent.getActivityAsUser(
                        mContext, /*requestCode */ packageUid, intent,
                        FLAG_ONE_SHOT | FLAG_CANCEL_CURRENT | FLAG_IMMUTABLE,
                        ActivityOptions.makeBasic()
                                .setPendingIntentCreatorBackgroundActivityStartMode(
                                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                                .toBundle(),
                        UserHandle.CURRENT)
        );
    }

    private final ResultReceiver mOnRequestConfirmationReceiver =
            new ResultReceiver(Handler.getMain()) {
                @Override
                protected void onReceiveResult(int resultCode, Bundle data) {
                    if (resultCode != RESULT_CODE_ASSOCIATION_APPROVED) {
                        Slog.w(TAG, "Unknown result code:" + resultCode);
                        return;
                    }

                    final AssociationRequest request = data.getParcelable(EXTRA_ASSOCIATION_REQUEST,
                            AssociationRequest.class);
                    final IAssociationRequestCallback callback = IAssociationRequestCallback.Stub
                            .asInterface(data.getBinder(EXTRA_APPLICATION_CALLBACK));
                    final ResultReceiver resultReceiver = data.getParcelable(EXTRA_RESULT_RECEIVER,
                            ResultReceiver.class);

                    requireNonNull(request);
                    requireNonNull(callback);
                    requireNonNull(resultReceiver);

                    final MacAddress macAddress;
                    if (request.isSelfManaged()) {
                        macAddress = null;
                    } else {
                        macAddress = data.getParcelable(EXTRA_MAC_ADDRESS,
                                MacAddress.class);
                        requireNonNull(macAddress);
                    }

                    processAssociationRequestApproval(request, callback, resultReceiver,
                            macAddress);
                }
            };

    private boolean mayAssociateWithoutPrompt(@NonNull String packageName, @UserIdInt int userId) {
        // Throttle frequent associations
        final long now = System.currentTimeMillis();
        final List<AssociationInfo> associationForPackage =
                mAssociationStore.getActiveAssociationsByPackage(userId, packageName);
        // Number of "recent" associations.
        int recent = 0;
        for (AssociationInfo association : associationForPackage) {
            final boolean isRecent =
                    now - association.getTimeApprovedMs() < ASSOCIATE_WITHOUT_PROMPT_WINDOW_MS;
            if (isRecent) {
                if (++recent >= ASSOCIATE_WITHOUT_PROMPT_MAX_PER_TIME_WINDOW) {
                    Slog.w(TAG, "Too many associations: " + packageName + " already "
                            + "associated " + recent + " devices within the last "
                            + ASSOCIATE_WITHOUT_PROMPT_WINDOW_MS + "ms");
                    return false;
                }
            }
        }

        return PackageUtils.isPackageAllowlisted(mContext, mPackageManagerInternal, packageName);
    }

    /**
     * Get app requested permissions for the profile.
     */
    private ArrayList<Integer> getRequestedPermsForProfile(int userId, String packageName,
                                                           String profile) {
        ArrayList<Integer> requestedPermsForProfile = new ArrayList<>(getPermsForProfile(profile));
        if (requestedPermsForProfile.isEmpty()) {
            return null;
        }
        PackageInfo packageInfo = PackageUtils.getPackageInfo(mContext, userId, packageName);
        if (packageInfo != null) {
            List<String> requestedPermissions = Arrays.asList(packageInfo.requestedPermissions);
            // Loop thru profile perm sets and check if the app requested one of the perms per set.
            for (Integer permSet : getPermsForProfile(profile)) {
                if (!PERM_SET_TO_PERMS.containsKey(permSet)) {
                    continue;
                }
                boolean atLeastOnePermInSetRequested = false;
                for (String perm : PERM_SET_TO_PERMS.get(permSet)) {
                    if (requestedPermissions.contains(perm)) {
                        atLeastOnePermInSetRequested = true;
                        break;
                    }
                }
                if (!atLeastOnePermInSetRequested) {
                    requestedPermsForProfile.remove(permSet);
                }
            }

            // Special logic: If the profile contains both NLA and NOTIFICATIONS, just leave
            // the NOTIFICATIONS because the desc contains both perms already.
            if (requestedPermsForProfile.contains(PERMISSION_NOTIFICATION_LISTENER_ACCESS)
                    && requestedPermsForProfile.contains(PERMISSION_NOTIFICATIONS)) {
                requestedPermsForProfile.remove(PERMISSION_NOTIFICATION_LISTENER_ACCESS);
            }
        }
        return requestedPermsForProfile;
    }
}
