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

package com.android.server.companion.virtual.computercontrol;

import static android.Manifest.permission.ACCESS_COMPUTER_CONTROL;
import static android.Manifest.permission.MANAGE_COMPUTER_CONTROL_CONSENT;
import static android.Manifest.permission.POST_NOTIFICATIONS;
import static android.app.AppInteractionManagerInternal.ACCESS_DENIED;
import static android.app.AppInteractionManagerInternal.ACCESS_REQUESTABLE;
import static android.companion.virtual.computercontrol.ComputerControlSession.CLOSE_REASON_USER_INITIATED;
import static android.companion.virtual.computercontrol.ComputerControlSessionParams.MIN_COMPUTER_CONTROL_VERSION_FOR_ANDROID_17;
import static android.permission.flags.Flags.appInteractionAccessControlEnabled;

import static com.android.server.companion.virtual.computercontrol.ComputerControlStatsLog.COMPUTER_CONTROL_FAILED_SESSION_REPORTED__REASON__CALLER_NOT_ALLOWED;
import static com.android.server.companion.virtual.computercontrol.ComputerControlStatsLog.COMPUTER_CONTROL_FAILED_SESSION_REPORTED__REASON__INVALID_TARGET_APPLICATION;
import static com.android.server.companion.virtual.computercontrol.ComputerControlStatsLog.COMPUTER_CONTROL_FAILED_SESSION_REPORTED__REASON__MANAGED_POLICY_DISABLED;
import static com.android.server.companion.virtual.computercontrol.ComputerControlStatsLog.COMPUTER_CONTROL_FAILED_SESSION_REPORTED__REASON__NAME_NOT_UNIQUE;
import static com.android.server.companion.virtual.computercontrol.ComputerControlStatsLog.COMPUTER_CONTROL_FAILED_SESSION_REPORTED__REASON__SESSION_PENDING_NOTIFICATION_FAILED;
import static com.android.server.companion.virtual.computercontrol.utils.ComputerControlUtils.getApplicationInfo;
import static com.android.server.companion.virtual.computercontrol.utils.ComputerControlUtils.getPackageUid;
import static com.android.server.companion.virtual.computercontrol.utils.ComputerControlUtils.hasComputerControlAccessPermission;
import static com.android.server.companion.virtual.computercontrol.utils.ComputerControlUtils.isPackageTestOnly;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SuppressLint;
import android.annotation.UserIdInt;
import android.app.AppInteractionAccessServiceInterface;
import android.app.IApplicationThread;
import android.app.KeyguardManager;
import android.app.PendingIntent;
import android.app.admin.DevicePolicyManager;
import android.app.admin.DevicePolicyManagerInternal;
import android.app.role.RoleManager;
import android.companion.CompanionDeviceManager;
import android.companion.virtual.VirtualDeviceManager;
import android.companion.virtual.VirtualDeviceParams;
import android.companion.virtual.computercontrol.ComputerControlConsentManager;
import android.companion.virtual.computercontrol.ComputerControlNotificationParams;
import android.companion.virtual.computercontrol.ComputerControlSession;
import android.companion.virtual.computercontrol.ComputerControlSessionParams;
import android.companion.virtual.computercontrol.IComputerControlSession.IInteractionResultReceiver;
import android.companion.virtual.computercontrol.IComputerControlSessionCallback;
import android.companion.virtual.computercontrol.LifecycleState;
import android.companion.virtualdevice.flags.Flags;
import android.content.AttributionSource;
import android.content.Context;
import android.content.IntentSender;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.UserInfo;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.OutcomeReceiver;
import android.os.Process;
import android.os.RemoteException;
import android.os.UserHandle;
import android.os.UserManager;
import android.security.authenticationpolicy.AuthenticationPolicyManager;
import android.security.authenticationpolicy.CrossDeviceAuthenticatedMessage;
import android.security.authenticationpolicy.CrossDeviceAuthenticationException;
import android.util.ArraySet;
import android.util.IndentingPrintWriter;
import android.util.Slog;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.os.BackgroundThread;
import com.android.server.LocalServices;
import com.android.server.ServiceThread;
import com.android.server.SystemService.TargetUser;
import com.android.server.companion.CompanionDeviceManagerServiceInternal;
import com.android.server.companion.virtual.VirtualDeviceManagerInternal;
import com.android.server.companion.virtual.computercontrol.utils.ComputerControlUtils;
import com.android.server.notification.NotificationManagerInternal;
import com.android.server.pm.permission.PermissionManagerServiceInterface;
import com.android.server.wm.ActivityTaskManagerInternal;

import java.io.FileDescriptor;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Handles creation and lifecycle of {@link ComputerControlSession}s.
 *
 * <p>This class enforces session creation policies, such as limiting the number of concurrent
 * sessions and preventing creation when the device is locked.
 */
public final class ComputerControlSessionProcessor {

    private static final String TAG = ComputerControlSessionProcessor.class.getSimpleName();

    private static final int MAXIMUM_FAILED_REQUESTS = 20;

    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern(
            "MM-dd HH:mm:ss.SSS").withZone(ZoneId.systemDefault());

    // TODO(b/419548594): Make this configurable.
    @VisibleForTesting
    static final int MAXIMUM_CONCURRENT_SESSIONS = 1;

    @NonNull
    private final ComputerControlDisplayConfig mDisplayConfig;

    private final Context mContext;
    private final KeyguardManager mKeyguardManager;
    private final PackageManager mPackageManager;
    private final UserManager mUserManager;
    private final DevicePolicyManager mDevicePolicyManager;
    private final DevicePolicyManagerInternal mDevicePolicyManagerInternal;
    private final ActivityTaskManagerInternal mActivityTaskManagerInternal;
    private final VirtualDeviceManagerInternal mVirtualDeviceManagerInternal;
    private final NotificationManagerInternal mNotificationManagerInternal;
    private final VirtualDeviceFactory mVirtualDeviceFactory;
    private final ComputerControlPendingIntentFactory mPendingIntentFactory;
    private final ComputerControlConsentController mConsentController;
    private final PermissionManagerServiceInterface mPermissionManager;
    @Nullable
    private final CompanionDeviceManager mCompanionDeviceManager;

    /** The binders of all currently active sessions. */
    @GuardedBy("itself")
    private final ArraySet<ComputerControlSessionImpl> mSessions = new ArraySet<>();

    private final ComputerControlPackageManager mComputerControlPackageManager;

    @GuardedBy("itself")
    private final List<FailedRequest> mFailedRequests = new ArrayList<>();

    @GuardedBy("itself")
    private final List<SessionLifecycleListener> mSessionLifecycleListeners = new ArrayList<>();

    @GuardedBy("itself")
    private final List<TargetPackagesListener> mTargetPackagesListeners = new ArrayList<>();

    private final Object mHandlerThreadLock = new Object();
    @GuardedBy("mHandlerThreadLock")
    @Nullable
    private ServiceThread mHandlerThread;
    @SuppressWarnings("NullAway") // Session lifecycle makes this @NonNull, though hard to enforce
    private Handler mHandler;

    @Nullable
    private final AppInteractionAccessServiceInterface mAppInteractionAccessService;

    @Nullable
    private AuthenticationPolicyManager mAuthenticationPolicyManager;

    private final Object mCdmMonitorLock = new Object();
    @GuardedBy("mCdmMonitorLock")
    @Nullable
    private ComputerControlCdmMonitor mCdmMonitor;

    @Nullable
    private ComputerControlPeripheralNotificationController mPeripheralNotificationController;

    /** Listener for state updates across all running ComputerControlSessions. */
    public interface SessionLifecycleListener {
        /**
         * Called when the state of a session changes.
         *
         * @param deviceId the ID of the virtual device associated with the session.
         * @param state the new lifecycle state.
         */
        void onSessionStateChanged(int deviceId, @NonNull LifecycleState state);
    }

    /** Listener for target packages updates across all running ComputerControlSessions. */
    public interface TargetPackagesListener {
        /**
         * Called when the targeted packages of a session changes.
         *
         * @param deviceId the ID of the virtual device associated with the session.
         * @param ownerPackageName the package name of the session owner.
         * @param ownerUserId the userId on which the session owner is running.
         * @param ownerUid the UID of the session owner.
         * @param targetPackages the packages targeted in the automation session.
         */
        void onSessionTargetPackagesChanged(int deviceId, @NonNull String ownerPackageName,
                int ownerUserId, int ownerUid, @NonNull ArraySet<String> targetPackages);
    }

    public ComputerControlSessionProcessor(
            Context context, VirtualDeviceManagerInternal virtualDeviceManagerInternal,
            VirtualDeviceFactory virtualDeviceFactory) {
        this(context, virtualDeviceManagerInternal, virtualDeviceFactory,
                ComputerControlPendingIntentFactory.DEFAULT,
                new ComputerControlPackageManager(context),
                new ComputerControlConsentController(context, BackgroundThread.getExecutor()),
                LocalServices.getService(PermissionManagerServiceInterface.class));
    }

    @VisibleForTesting
    ComputerControlSessionProcessor(
            Context context, VirtualDeviceManagerInternal virtualDeviceManagerInternal,
            VirtualDeviceFactory virtualDeviceFactory,
            ComputerControlPendingIntentFactory pendingIntentFactory,
            ComputerControlPackageManager computerControlPackageManager,
            ComputerControlConsentController consentController,
            PermissionManagerServiceInterface permissionManager) {
        mContext = context;
        mVirtualDeviceManagerInternal = virtualDeviceManagerInternal;
        mVirtualDeviceFactory = virtualDeviceFactory;
        mPendingIntentFactory = pendingIntentFactory;
        mKeyguardManager = context.getSystemService(KeyguardManager.class);
        mPackageManager = context.getPackageManager();
        mUserManager = context.getSystemService(UserManager.class);
        mDevicePolicyManager = context.getSystemService(DevicePolicyManager.class);
        mDevicePolicyManagerInternal = LocalServices.getService(DevicePolicyManagerInternal.class);
        mActivityTaskManagerInternal = LocalServices.getService(ActivityTaskManagerInternal.class);
        mNotificationManagerInternal = LocalServices.getService(NotificationManagerInternal.class);
        mCompanionDeviceManager = context.getSystemService(CompanionDeviceManager.class);
        mConsentController = consentController;
        mConsentController.setConsentRevocationListener(this::onConsentRevoked);
        mPermissionManager = permissionManager;
        mAppInteractionAccessService = appInteractionAccessControlEnabled()
                ? LocalServices.getService(AppInteractionAccessServiceInterface.class)
                : null;
        mComputerControlPackageManager = computerControlPackageManager;
        mDisplayConfig = ComputerControlDisplayConfig.loadFromResources(context);
    }

    private void onConsentRevoked(int agentUid, @NonNull String agentPackageName) {
        synchronized (mSessions) {
            for (int i = mSessions.size() - 1; i >= 0; i--) {
                ComputerControlSessionImpl session = mSessions.valueAt(i);
                if (session.getOwnerPackageName().equals(agentPackageName)
                        && session.getOwnerUserId() == UserHandle.getUserId(agentUid)) {
                    for (String targetPkg : session.getAllowlistedPackages()) {
                        if (mConsentController.getUserConsent(agentUid, agentPackageName, targetPkg)
                                == ComputerControlConsentManager.NOT_ALLOWED) {
                            session.close(CLOSE_REASON_USER_INITIATED);
                            break;
                        }
                    }
                }
            }
        }
    }

    /** Perform initialization tasks (if any). */
    public void initialize() {
        final boolean isWatch =
                mContext.getPackageManager().hasSystemFeature(PackageManager.FEATURE_WATCH);
        if (!isWatch) {
            mComputerControlPackageManager.initialize();
            mConsentController.initialize();
        }

        if (mCompanionDeviceManager == null || !Flags.computerControlCrossDeviceNotifications()) {
            return;
        }

        mPeripheralNotificationController =
                new ComputerControlPeripheralNotificationController(
                        mContext, mCompanionDeviceManager);

        initializeCdmMonitorForUser(mContext.getUserId());

        if (!isWatch) {
            final ComputerControlCrossDeviceHostController hostController =
                    new ComputerControlCrossDeviceHostController(
                            (deviceId, bytes) -> {
                                final ComputerControlCdmMonitor monitor;
                                synchronized (mCdmMonitorLock) {
                                    monitor = mCdmMonitor;
                                }
                                if (monitor != null) {
                                    monitor.sendPayload(deviceId, bytes);
                                    return;
                                }
                                Slog.e(TAG, "No CDM monitor found for sending payload");
                            }, this::getCrossDeviceAuthenticatedMessage);
            addSessionStateListener(hostController);
        }
    }

    /** Perform tasks (if any) when a new user switch happens. */
    public void onUserSwitchingTo(@NonNull TargetUser to) {
        initializeCdmMonitorForUser(to.getUserIdentifier());
    }

    /**
     * Returns whether there is a computer control peripheral notification set by an agent with
     * the given {@code packageName} running on the given {@code userId} with a connected device
     * having the given {@code associationId}.
     */
    public boolean hasComputerControlPeripheralNotification(@NonNull String packageName,
            int userId, int associationId) {
        if (mPeripheralNotificationController == null) {
            Slog.w(TAG,
                    "hasComputerControlPeripheralNotification: peripheral controller not present");
            return false;
        }
        return mPeripheralNotificationController.hasComputerControlPeripheralNotification(
                packageName, userId, associationId);
    }

    /**
     * Returns whether the given {@code channelId} is a notification channel owned by a computer
     * control peripheral agent with the given {@code packageName} running on the given
     * {@code userId}.
     */
    public boolean hasComputerControlPeripheralNotificationChannel(@NonNull String packageName,
            int userId, @NonNull String channelId) {
        if (mPeripheralNotificationController == null) {
            Slog.w(TAG, "hasComputerControlPeripheralNotificationChannel: peripheral controller"
                    + " not present");
            return false;
        }
        return mPeripheralNotificationController.hasComputerControlPeripheralNotificationChannel(
                packageName, userId, channelId);
    }

    /** Listen to state changes for all ComputerControlSessions. */
    public void addSessionStateListener(@NonNull SessionLifecycleListener listener) {
        synchronized (mSessionLifecycleListeners) {
            mSessionLifecycleListeners.add(listener);
        }
    }

    /** Listen to target packages updates for all ComputerControlSessions. */
    public void addTargetPackagesListener(@NonNull TargetPackagesListener listener) {
        synchronized (mTargetPackagesListeners) {
            mTargetPackagesListeners.add(listener);
        }
    }

    /**
     * Sets the {@link ComputerControlNotificationParams} for a peripheral agent with the given
     * x-device token.
     */
    public void setComputerControlPeripheralNotification(@NonNull UUID token,
            @NonNull ComputerControlNotificationParams params,
            @NonNull AttributionSource attributionSource,
            @NonNull IBinder clientToken) {
        if (mPeripheralNotificationController == null) {
            Slog.w(TAG,
                    "setComputerControlPeripheralNotification: Computer control peripheral "
                            + "notification controller unavailable");
            return;
        }
        mPeripheralNotificationController.setComputerControlPeripheralNotification(
                token, params, attributionSource, clientToken);
    }

    private void initializeCdmMonitorForUser(int userId) {
        if (mCompanionDeviceManager == null || !Flags.computerControlCrossDeviceNotifications()) {
            return;
        }

        synchronized (mCdmMonitorLock) {
            if (mCdmMonitor != null) {
                // Nothing to do if we're already monitoring CDM associations for this user.
                if (userId == mCdmMonitor.getUserId()) {
                    return;
                }

                // Stop monitoring CDM associations for the previous user.
                mCdmMonitor.stop();
            }

            mCdmMonitor = new ComputerControlCdmMonitor(
                    BackgroundThread.getHandler(), mCompanionDeviceManager,
                    LocalServices.getService(CompanionDeviceManagerServiceInternal.class), userId);
            if (mPeripheralNotificationController != null) {
                mCdmMonitor.addListener(mPeripheralNotificationController);
            }
            mCdmMonitor.start();
        }
    }

    @Nullable
    private CrossDeviceAuthenticatedMessage getCrossDeviceAuthenticatedMessage(
            int virtualDeviceId) {
        ComputerControlSessionImpl session = findSession(virtualDeviceId);
        return session != null ? session.getCrossDeviceAuthenticatedMessage() : null;
    }

    private void notifySessionStateChanged(int deviceId, @NonNull LifecycleState state) {
        final List<SessionLifecycleListener> listeners;
        synchronized (mSessionLifecycleListeners) {
            listeners = new ArrayList<>(mSessionLifecycleListeners);
        }
        for (int i = 0; i < listeners.size(); i++) {
            listeners.get(i).onSessionStateChanged(deviceId, state);
        }
    }

    private void notifySessionTargetPackagesChanged(int deviceId, @NonNull String ownerPackageName,
            int ownerUserId, int ownerUid, @NonNull ArraySet<String> targetPackages) {
        final List<TargetPackagesListener> listeners;
        synchronized (mTargetPackagesListeners) {
            listeners = new ArrayList<>(mTargetPackagesListeners);
        }
        for (int i = 0; i < listeners.size(); i++) {
            listeners.get(i).onSessionTargetPackagesChanged(deviceId, ownerPackageName, ownerUserId,
                    ownerUid, targetPackages);
        }
    }

    @VisibleForTesting
    void processNewSessionRequest(@NonNull IApplicationThread appThread,
            @NonNull AttributionSource attributionSource,
            @NonNull ComputerControlSessionParams params,
            @NonNull IComputerControlSessionCallback callback) {
        processNewSessionRequest(
                ComputerControlSessionRequest.create(
                        mContext, appThread, attributionSource, params, callback));
    }

    /**
     * Process a new session creation request.
     *
     * <p>A new session will be created. In case of failure, the
     * {@link IComputerControlSessionCallback#onSessionCreationFailed} method on the provided
     * {@code callback} will be invoked.
     */
    @SuppressLint("AndroidFrameworkRequiresPermission")
    public void processNewSessionRequest(@NonNull ComputerControlSessionRequest request) {
        if (Flags.computerControlSupportV5()
                && Flags.computerControlRequireV5()
                && request.params().getTargetComputerControlVersion() < 5) {
            Slog.w(TAG, "Target ComputerControl version must be at least 5");
            dispatchSessionCreationFailed(request,
                    ComputerControlSession.ERROR_UNKNOWN);
            return;
        }
        validateRequest(request);
        startHandlerThreadIfNeeded();

        if (!request.containsRemoteDeviceAuthToken()) {
            processNewSessionRequestInternal(request);
            return;
        }

        if (request.params().getTargetComputerControlVersion() < 6) {
            Slog.w(TAG, "Target ComputerControl version must be at least 6 to use cross-device"
                    + " authentication");
            dispatchSessionCreationFailed(request,
                    ComputerControlSession.ERROR_UNKNOWN);
            return;
        }

        final AuthenticationPolicyManager authenticationPolicyManager =
                getAuthenticationPolicyManager();
        if (authenticationPolicyManager == null) {
            Slog.e(TAG, "AuthenticationPolicyManager not available");
            dispatchSessionCreationFailed(request, ComputerControlSession.ERROR_UNKNOWN);
            return;
        }

        Binder.withCleanCallingIdentity(() ->
                authenticationPolicyManager.parseCrossDeviceAuthenticationRequest(
                        request.params().getRemoteDeviceAuthToken(),
                        request.ownerPackageName(),
                        mHandler::post,
                        new OutcomeReceiver<>() {
                            @Override
                            public void onResult(CrossDeviceAuthenticatedMessage message) {
                                ComputerControlSessionRequest authenticatedRequest =
                                        request.withCrossDeviceAuthenticatedMessage(message);
                                processNewSessionRequestInternal(authenticatedRequest);
                            }

                            @Override
                            public void onError(CrossDeviceAuthenticationException e) {
                                Slog.e(TAG, "Cross-device authentication failed", e);
                                dispatchSessionCreationFailed(request,
                                        ComputerControlSession.ERROR_PERMISSION_DENIED);
                            }
                        }));
    }

    private void processNewSessionRequestInternal(@NonNull ComputerControlSessionRequest request) {
        final boolean useAppInteractionService = appInteractionAccessControlEnabled()
                && Flags.computerControlConsentMigration();

        final List<String> targetPackagesForConsentRequest = new ArrayList<>();
        final int userId = request.ownerUserId();
        if (useAppInteractionService) {
            final AppInteractionAccessServiceInterface service =
                    Objects.requireNonNull(mAppInteractionAccessService);
            for (int i = 0; i < request.params().getTargetPackageNames().size(); i++) {
                final String packageName = request.params().getTargetPackageNames().get(i);
                int accessState = Binder.withCleanCallingIdentity(() ->
                        service.checkAccess(
                                request.ownerPackageName(), packageName, userId));
                if (accessState == ACCESS_DENIED) {
                    dispatchSessionCreationFailed(request,
                            ComputerControlSession.ERROR_PERMISSION_DENIED);
                    return;
                } else if (accessState == ACCESS_REQUESTABLE) {
                    targetPackagesForConsentRequest.add(packageName);
                }
            }
        } else {
            for (int i = 0; i < request.params().getTargetPackageNames().size(); i++) {
                final String packageName = request.params().getTargetPackageNames().get(i);
                int consentState = mConsentController.getUserConsent(
                        request.ownerUid(), request.ownerPackageName(), packageName);
                if (consentState == ComputerControlConsentManager.NOT_ALLOWED) {
                    Slog.w(TAG, "Target app " + packageName + " is in NOT_ALLOWED state for "
                            + request.ownerPackageName());
                    dispatchSessionCreationFailed(request,
                            ComputerControlSession.ERROR_PERMISSION_DENIED);
                    return;
                } else if (consentState == ComputerControlConsentManager.DEFAULT) {
                    targetPackagesForConsentRequest.add(packageName);
                }
            }
        }
        if (targetPackagesForConsentRequest.isEmpty()) {
            // Start session if no additional consent required
            mHandler.post(() -> createSession(request));
            return;
        }

        synchronized (mSessions) {
            if (!checkSessionCreationPreconditionsLocked(request)) {
                return;
            }
        }

        final IntentSender intentSender = mPendingIntentFactory.createConsentIntentSender(
                mAppInteractionAccessService, request.ownerContext(), request.ownerUid(),
                request.ownerPackageName(), targetPackagesForConsentRequest, request.ownerUserId(),
                request.crossDeviceAuthenticatedMessage() != null, mHandler::post,
                granted -> {
                    if (granted) {
                        Slog.i(TAG, "All target packages approved by user, creating session");
                        mHandler.post(() -> createSession(request));
                    } else {
                        Slog.w(TAG, "Target package consent denied by user");
                        dispatchSessionCreationFailed(request,
                                ComputerControlSession.ERROR_PERMISSION_DENIED);
                    }
                });

        if (intentSender == null) {
            Slog.e(TAG, "Failed to create IntentSender for session consent request "
                    + "(intentSender is null)");
            dispatchSessionCreationFailed(request,
                    ComputerControlSession.ERROR_PERMISSION_DENIED);
            return;
        }

        try {
            request.callback().onSessionPending(intentSender);
        } catch (RemoteException e) {
            Slog.e(TAG, "Failed to notify ComputerControlSession " + request.name()
                    + " about pending session");
            ComputerControlStatsController.writeFailedSessionWithStatsReason(
                    mPackageManager, request.attributionSource(), request.params(),
                    COMPUTER_CONTROL_FAILED_SESSION_REPORTED__REASON__SESSION_PENDING_NOTIFICATION_FAILED
            );
        }
    }

    private void validateRequest(@NonNull ComputerControlSessionRequest request) {
        // TODO: b/445856399 - Support managed profiles.
        if (!isComputerControlAvailableForUser(request.ownerUserId())) {
            ComputerControlStatsController.writeFailedSessionWithStatsReason(
                    mPackageManager, request.attributionSource(), request.params(),
                    COMPUTER_CONTROL_FAILED_SESSION_REPORTED__REASON__MANAGED_POLICY_DISABLED);
            throw new SecurityException(
                    "Managed profiles are not allowed to use Computer Control.");
        }

        if (!isPackageAllowedToCreateSession(
                request.ownerPackageName(), request.ownerUid(), request.ownerPackageManager())) {
            ComputerControlStatsController.writeFailedSessionWithStatsReason(
                    mPackageManager, request.attributionSource(), request.params(),
                    COMPUTER_CONTROL_FAILED_SESSION_REPORTED__REASON__CALLER_NOT_ALLOWED);
            throw new SecurityException("Caller " + request.ownerPackageName()
                    + " is not allowed to create a session");
        }

        synchronized (mSessions) {
            for (int i = 0; i < mSessions.size(); i++) {
                ComputerControlSessionImpl session = mSessions.valueAt(i);
                if (Objects.equals(request.ownerPackageName(), session.getOwnerPackageName())
                        && Objects.equals(request.name(), session.getName())) {
                    ComputerControlStatsController.writeFailedSessionWithStatsReason(
                            mPackageManager, request.attributionSource(), request.params(),
                            COMPUTER_CONTROL_FAILED_SESSION_REPORTED__REASON__NAME_NOT_UNIQUE);
                    throw new IllegalArgumentException("Session name must be unique");
                }
            }
        }

        for (int i = 0; i < request.params().getTargetPackageNames().size(); i++) {
            final String packageName = request.params().getTargetPackageNames().get(i);

            if (!mComputerControlPackageManager.isPackageTargetableForInteractor(
                    packageName, request.ownerPackageName(), request.ownerUserId())) {
                ComputerControlStatsController.writeFailedSessionWithStatsReason(
                        mPackageManager, request.attributionSource(), request.params(),
                        COMPUTER_CONTROL_FAILED_SESSION_REPORTED__REASON__INVALID_TARGET_APPLICATION
                );
                throw new IllegalArgumentException(
                        "Invalid target package for ComputerControl: " + packageName);
            }
        }
    }

    @SuppressLint("AndroidFrameworkRequiresPermission")
    private boolean isPackageAllowedToCreateSession(@Nullable String packageName, int uid,
            @NonNull PackageManager packageManager) {
        if (packageName == null) {
            return false;
        }

        final UserHandle callingUser = UserHandle.getUserHandleForUid(uid);
        final int callingUserId = callingUser.getIdentifier();
        final int packageUid = getPackageUid(packageName, packageManager, callingUserId);
        // Check if the caller actually has this packageName.
        if (packageUid != uid) {
            Slog.w(TAG, "Package with name " + packageName + " is not owned by calling uid "
                    + uid);
            return false;
        }

        if (mComputerControlPackageManager.isSuperAgent(packageName, callingUserId)) {
            Slog.i(TAG, "isPackageAllowedToCreateSession: Found super agent " + packageName);
            return true;
        }

        // Manually enforce the computer control session creation permission for non-super-agents.
        mContext.enforceCallingOrSelfPermission(
                ACCESS_COMPUTER_CONTROL, "Requires ACCESS_COMPUTER_CONTROL permission");
        mContext.enforceCallingOrSelfPermission(
                POST_NOTIFICATIONS, "Requires POST_NOTIFICATIONS permission");

        final long token = Binder.clearCallingIdentity();
        try {
            RoleManager roleManager = mContext.getSystemService(RoleManager.class);
            UserManager userManager = mContext.getSystemService(UserManager.class);
            UserHandle userToCheck = callingUser;
            if (roleManager != null && userManager != null) {
                // If the calling user is a profile (Work Profile, Clone Profile, Private
                // Space), check the Assistant role holder on the parent user instead.
                UserInfo parentInfo = userManager.getProfileParent(callingUserId);
                if (parentInfo != null) {
                    userToCheck = UserHandle.of(parentInfo.id);
                }
                if (!roleManager
                        .getRoleHoldersAsUser(RoleManager.ROLE_ASSISTANT, userToCheck)
                        .contains(packageName)) {
                    Slog.i(
                            TAG,
                            "isPackageAllowedToCreateSession: Calling application "
                                    + packageName
                                    + " is not the ASSISTANT role holder for user "
                                    + userToCheck.getIdentifier());
                    return false;
                }
            }
        } finally {
            Binder.restoreCallingIdentity(token);
        }

        if (!hasComputerControlAccessPermission(packageUid, mPermissionManager)
                || packageUid == Process.SHELL_UID) {
            final ApplicationInfo appInfo = getApplicationInfo(packageName, packageManager);
            if (appInfo == null) {
                return false;
            }

            // Being here means that the permission was obtained via shell permission identity.
            if (isPackageTestOnly(appInfo)) {
                Slog.i(TAG, "isPackageAllowedToCreateSession: Found test agent " + packageName);
                return true;
            } else {
                Slog.e(TAG, "isPackageAllowedToCreateSession: Test agent " + packageName
                        + " is not testOnly app");
                return false;
            }
        }
        return mComputerControlPackageManager.isPackageApprovedToRunAutomation(
                packageName, callingUserId);
    }

    @Nullable
    private AuthenticationPolicyManager getAuthenticationPolicyManager() {
        if (mAuthenticationPolicyManager == null) {
            mAuthenticationPolicyManager = mContext.getSystemService(
                    AuthenticationPolicyManager.class);
        }
        return mAuthenticationPolicyManager;
    }

    /**
     * Returns whether the computer control functionality is available for the caller.
     */
    public boolean isComputerControlAvailable(@NonNull AttributionSource attributionSource) {
        final UserHandle ownerUser = UserHandle.getUserHandleForUid(attributionSource.getUid());
        if (!isComputerControlAvailableForUser(ownerUser.getIdentifier())) {
            return false;
        }
        final Context ownerContext;
        final long token = Binder.clearCallingIdentity();
        try {
            ownerContext = mContext.createContextAsUser(ownerUser, /* flags = */ 0);
        } finally {
            Binder.restoreCallingIdentity(token);
        }
        final PackageManager ownerPackageManager = ownerContext.getPackageManager();
        final String ownerPackageName = attributionSource.getPackageName();
        try {
            return isPackageAllowedToCreateSession(ownerPackageName,
                    attributionSource.getUid(), ownerPackageManager);
        } catch (SecurityException e) {
            Slog.e(TAG, "Exception in isPackageAllowedToCreateSession", e);
            return false;
        }
    }

    private boolean isComputerControlAvailableForUser(@UserIdInt int userId) {
        return ComputerControlUtils.isComputerControlAvailableForUser(userId,
                mDevicePolicyManagerInternal, mDevicePolicyManager, mUserManager);
    }

    /**
     * Returns whether the virtual device with the given ID represents a computer control session.
     */
    public boolean isComputerControlSession(int deviceId) {
        return findSession(deviceId) != null;
    }

    /**
     * Sets the consent state for the agent to automate the target app.
     */
    public void setUserConsent(int agentUid, @NonNull String agentPackageName,
            @NonNull String targetPackageName, int consentState) {
        mConsentController.setUserConsent(agentUid, agentPackageName, targetPackageName,
                consentState);
        if (consentState != ComputerControlConsentManager.ALLOWED) {
            // Close any ongoing automation session for the agent where the agent is automating the
            // removed/denied automatable app.
            synchronized (mSessions) {
                for (int i = 0; i < mSessions.size(); i++) {
                    ComputerControlSessionImpl session = mSessions.valueAt(i);
                    if (session.getOwnerPackageName().equals(agentPackageName)
                            && session.isAutomatingPackage(targetPackageName)) {
                        session.close(CLOSE_REASON_USER_INITIATED);
                    }
                }
            }
        }
    }

    /**
     * Returns the consent state for the agent to automate the target app.
     */
    public int getUserConsent(int agentUid, @NonNull String agentPackageName,
            @NonNull String targetPackageName) {
        // Allow Settings or other internal components to query targetable packages for any user
        if (mContext.checkCallingPermission(MANAGE_COMPUTER_CONTROL_CONSENT)
                == PackageManager.PERMISSION_GRANTED) {
            return mConsentController.getUserConsent(agentUid, agentPackageName, targetPackageName);
        }
        if (mComputerControlPackageManager.isSuperAgent(agentPackageName,
                UserHandle.getUserId(agentUid))) {
            return mConsentController.getUserConsent(agentUid, agentPackageName, targetPackageName);
        }
        if (!hasComputerControlAccessPermission(agentUid, mPermissionManager)) {
            throw new SecurityException(
                    "Caller doesn't have the required ACCESS_COMPUTER_CONTROL permission");
        }
        if (!isPackageApprovedToRunAutomation(agentPackageName, UserHandle.getUserId(agentUid))) {
            throw new SecurityException("Caller is not approved to run automation");
        }
        return mConsentController.getUserConsent(agentUid, agentPackageName, targetPackageName);
    }

    /**
     * Clears all user consents for the specified agent.
     */
    public void clearAllUserConsents(int agentUid, @NonNull String agentPackageName) {
        mConsentController.clearAllUserConsents(agentUid, agentPackageName);
        // Close any ongoing automation session for the agent
        synchronized (mSessions) {
            for (int i = 0; i < mSessions.size(); i++) {
                ComputerControlSessionImpl session = mSessions.valueAt(i);
                if (session.getOwnerPackageName().equals(agentPackageName)) {
                    session.close(CLOSE_REASON_USER_INITIATED);
                }
            }
        }
    }

    /**
     * Returns the user consents for the specified agent.
     */
    public Map<String, Integer> getUserConsents(int agentUid, @NonNull String agentPackageName) {
        return mConsentController.getUserConsents(agentUid, agentPackageName);
    }

    /**
     * Returns whether the given package is a valid computer control agent and can run automation on
     * the provided user.
     */
    public boolean isPackageApprovedToRunAutomation(@NonNull String packageName, int userId) {
        return mComputerControlPackageManager.isPackageApprovedToRunAutomation(packageName, userId);
    }

    /**
     * Returns whether the given {@code targetPackage} is a valid computer control session
     * target. This method checks whether the target package is a launchable app, is not
     * denylisted and is part of device allowlist of automatable apps.
     *
     * @param targetPackage package name of the package that is being automated
     * @param userId user id of the target package
     * @param callingUid of the caller
     * @param callingPackageName of the caller
     *
     * @throws SecurityException if the calling package doesn't have the required permission or
     * is not a valid computer control agent as defined in the computer control agent allowlist.
     */
    public boolean isPackageTargetableForAutomation(@NonNull String targetPackage,
            int userId, int callingUid, @NonNull String callingPackageName) {
        // Allow Settings or other internal components to query targetable packages for any user
        if (mContext.checkCallingPermission(MANAGE_COMPUTER_CONTROL_CONSENT)
                == PackageManager.PERMISSION_GRANTED) {
            return mComputerControlPackageManager.isPackageTargetableForAutomation(
                    targetPackage, userId);
        }
        if (UserHandle.getUserId(callingUid) != userId) {
            throw new SecurityException("Provided UserId does not match calling UserId");
        }
        if (mComputerControlPackageManager.isSuperAgent(callingPackageName, userId)) {
            return mComputerControlPackageManager.isPackageTargetableForInteractor(
                    targetPackage, callingPackageName, userId);
        }
        mContext.enforceCallingOrSelfPermission(
                ACCESS_COMPUTER_CONTROL, "Requires ACCESS_COMPUTER_CONTROL permission");
        if (mComputerControlPackageManager.isTestAgent(callingPackageName, userId)) {
            return mComputerControlPackageManager.isPackageTargetableForInteractor(
                    targetPackage, callingPackageName, userId);
        }
        if (!hasComputerControlAccessPermission(callingUid, mPermissionManager)) {
            throw new SecurityException(
                    "Caller doesn't have the required ACCESS_COMPUTER_CONTROL permission");
        }
        if (!mComputerControlPackageManager.isPackageApprovedToRunAutomation(
                callingPackageName, userId)) {
            throw new SecurityException("Caller is not approved to run automation");
        }
        return mComputerControlPackageManager.isPackageTargetableForInteractor(
                targetPackage, callingPackageName, userId);
    }

    /** Returns the {@link ComputerControlPackageManager} instance. */
    @NonNull
    public ComputerControlPackageManager getComputerControlPackageManager() {
        return mComputerControlPackageManager;
    }

    private PackageManager getPackageManagerForUser(int userId) {
        final UserHandle user = UserHandle.of(userId);
        final long token = Binder.clearCallingIdentity();
        try {
            return mContext.createContextAsUser(user, /* flags = */ 0).getPackageManager();
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    private void startHandlerThreadIfNeeded() {
        synchronized (mHandlerThreadLock) {
            if (mHandlerThread != null) {
                return;
            }
            mHandlerThread =
                    new ServiceThread(TAG, Process.THREAD_PRIORITY_FOREGROUND, /* allowTo= */false);
            mHandlerThread.start();
            mHandler = new Handler(mHandlerThread.getLooper());
        }
    }

    private void createSession(@NonNull ComputerControlSessionRequest request) {
        if (!request.appToken().pingBinder()) {
            Slog.w(TAG, "Binder is dead for ComputerControlSession " + request.name()
                    + ", aborting session creation");
            // Don't bother creating the session if the requester is not around anymore.
            return;
        }

        synchronized (mSessions) {
            if (!checkSessionCreationPreconditionsLocked(request)) {
                return;
            }
        }

        Slog.d(TAG, "Creating ComputerControlSession " + request.name());
        final ComputerControlSessionImpl session;
        final long token = Binder.clearCallingIdentity();
        try {
            session = new ComputerControlSessionImpl(
                    mContext, mComputerControlPackageManager, request, mVirtualDeviceFactory,
                    (closedSession) -> {
                        synchronized (mSessions) {
                            mSessions.remove(closedSession);
                        }
                    }, mDisplayConfig,
                    (ccSession, targetPackages) ->
                            notifySessionTargetPackagesChanged(ccSession.getDeviceId(),
                                    ccSession.getOwnerPackageName(), ccSession.getOwnerUserId(),
                                    ccSession.getOwnerUid(), targetPackages),
                    new ComputerControlInteractionPolicy() {
                        @Override
                        public void checkInteractionFallback(
                                @NonNull String interactionName, @NonNull Callback callback) {
                            callback.onResult(IInteractionResultReceiver.Result.SUCCESS);
                        }
                    });

            session.addLifecycleStateConsumer(
                    (state) -> notifySessionStateChanged(session.getDeviceId(), state));

            synchronized (mSessions) {
                mSessions.add(session);
            }
        } catch (RuntimeException e) {
            // The virtual device for a ComputerControlSession lives in the system server.
            // The app requesting the session may die anytime, invalidating the device.
            // If this happens during the initialization of the session it will produce
            // an Exception when trying to access the virtual device.
            Slog.e(TAG, "Exception creating ComputerControlSession " + request.name(), e);
            dispatchSessionCreationFailed(request, ComputerControlSession.ERROR_UNKNOWN);
            return;
        } finally {
            Binder.restoreCallingIdentity(token);
        }

        try {
            request.callback().onSessionCreated(session.getVirtualDisplayId(),
                    session.getVirtualDisplayWidth(), session.getVirtualDisplayHeight(), session);
        } catch (RemoteException e) {
            Slog.e(TAG, "Failed to notify ComputerControlSession " + request.name()
                    + " about session creation success");
        }
    }

    /** Closes the session with the given ID. */
    public void closeSessionByUserIntent(int deviceId) {
        final var session = findSession(deviceId);
        if (session == null) {
            Slog.w(TAG, "Failed to close ComputerControlSession for unknown deviceId " + deviceId);
            return;
        }
        session.close(CLOSE_REASON_USER_INITIATED);
    }

    @Nullable
    private ComputerControlSessionImpl findSession(int deviceId) {
        synchronized (mSessions) {
            for (int i = 0; i < mSessions.size(); i++) {
                final var session = mSessions.valueAt(i);
                if (session.getDeviceId() == deviceId) {
                    return session;
                }
            }
        }
        return null;
    }

    /** Returns the intent for launching the preview screen for the session with the given ID. */
    @Nullable
    public PendingIntent getPreviewIntent(int deviceId) {
        final var session = findSession(deviceId);
        if (session == null) {
            return null;
        }
        PendingIntent pi = session.getPreviewIntent();
        if (pi == null) {
            return null;
        }
        return mPendingIntentFactory.create(mContext, session.getOwnerUid(), pi.getIntent());
    }

    @GuardedBy("mSessions")
    private boolean checkSessionCreationPreconditionsLocked(
            @NonNull ComputerControlSessionRequest request) {
        final boolean isSuperAgent = mComputerControlPackageManager.isSuperAgent(
                request.ownerPackageName(), request.ownerUserId());
        if (mSessions.size() >= MAXIMUM_CONCURRENT_SESSIONS && !isSuperAgent) {
            dispatchSessionCreationFailed(request,
                    ComputerControlSession.ERROR_SESSION_LIMIT_REACHED);
            return false;
        }

        // If the caller claims to be running on a virtual device, make sure that this is actually
        // the case and this is not just an explicitly created device context. If the uid is not
        // seen on the device they claim to be running on, fallback to default.
        final int deviceId;
        final int requestedDeviceId = request.attributionSource().getDeviceId();
        if (requestedDeviceId != Context.DEVICE_ID_DEFAULT) {
            if (mVirtualDeviceManagerInternal.isDeviceIdAssociationValid(
                    request.ownerUid(), requestedDeviceId)) {
                if (!Flags.computerControlFromVirtualDevices()) {
                    Slog.e(TAG, "Caller from a virtual device is not allowed.");
                    dispatchSessionCreationFailed(
                            request, ComputerControlSession.ERROR_PERMISSION_DENIED);
                    return false;
                }
                deviceId = requestedDeviceId;
            } else {
                Slog.w(TAG, "Device association is not valid for device " + requestedDeviceId);
                deviceId = Context.DEVICE_ID_DEFAULT;
            }
        } else {
            deviceId = Context.DEVICE_ID_DEFAULT;
        }

        if (isDeviceLocked(request, deviceId)) {
            Slog.w(TAG, "Device " + deviceId + " is locked.");
            dispatchSessionCreationFailed(request, ComputerControlSession.ERROR_DEVICE_LOCKED);
            return false;
        }

        if (request.params().getTargetComputerControlVersion()
                >= MIN_COMPUTER_CONTROL_VERSION_FOR_ANDROID_17) {
            // Enforce that the caller is in foreground on the device.
            if (!isAgentForeground(request, deviceId)) {
                Slog.e(TAG, "Agent app " + request.ownerPackageName()
                        + " does not have a non-toast visible window on device " + deviceId);
                dispatchSessionCreationFailed(request,
                        ComputerControlSession.ERROR_PERMISSION_DENIED);
                return false;
            }

            final ComputerControlNotificationParams notificationParams =
                    request.params().getNotificationParams();
            if (notificationParams != null) {
                if (!ComputerControlUtils.callerHasNotificationChannel(
                        request.ownerPackageName(), request.ownerUid(), notificationParams,
                        mNotificationManagerInternal)) {
                    final String channelId = notificationParams.getNotification().getChannelId();
                    Slog.e(TAG, "Notification channel " + channelId + " does not exist for "
                            + request.ownerPackageName());
                    dispatchSessionCreationFailed(request,
                            ComputerControlSession.ERROR_PERMISSION_DENIED);
                    return false;
                }
            }
        }
        return true;
    }

    private boolean isUidForeground(int ownerUid, int deviceId) {
        // If the caller is associated with a non-default device, then the caller is already in
        // foreground for the device or has other privileges such as being the device owner or
        // having a service binding with a device owner (checked as part of the deviceId
        // association validation). Otherwise, check if the caller is in foreground for the default
        // device.
        return deviceId != Context.DEVICE_ID_DEFAULT
                || mActivityTaskManagerInternal.isUidForegroundForDevice(
                        ownerUid, Context.DEVICE_ID_DEFAULT);
    }

    private boolean isDeviceLocked(@NonNull ComputerControlSessionRequest request, int deviceId) {
        if (request.crossDeviceAuthenticatedMessage() != null) {
            return request.crossDeviceAuthenticatedMessage().isDeviceLocked();
        }
        return Binder.withCleanCallingIdentity(
                () -> mKeyguardManager.isDeviceLocked(request.ownerUserId(), deviceId));
    }

    private boolean isAgentForeground(
            @NonNull ComputerControlSessionRequest request, int deviceId) {
        if (request.crossDeviceAuthenticatedMessage() != null) {
            return request.crossDeviceAuthenticatedMessage().isCallingPackageInForeground();
        }
        return isUidForeground(request.ownerUid(), deviceId);
    }

    /** Notifies the client that session creation failed. */
    private void dispatchSessionCreationFailed(
            @NonNull ComputerControlSessionRequest request, int reason) {
        synchronized (mFailedRequests) {
            if (mFailedRequests.size() >= MAXIMUM_FAILED_REQUESTS) {
                mFailedRequests.remove(0);
            }
            final var failedRequest = new FailedRequest(request, reason);
            mFailedRequests.add(failedRequest);
            Slog.d(TAG, "dispatchSessionCreationFailed: " + failedRequest);
        }
        try {
            request.callback().onSessionCreationFailed(reason);
        } catch (RemoteException e) {
            Slog.e(TAG, "Failed to notify ComputerControlSession " + request.name()
                    + " about session creation failure");
        }
        ComputerControlStatsController.writeFailedSessionWithSessionCreationError(
                mPackageManager, request.attributionSource(), request.params(), reason);
    }

    /**
     * Dump debug information about the state of ComputerControl sessions.
     */
    public void dump(@NonNull FileDescriptor fd, @NonNull IndentingPrintWriter ipw,
            @Nullable String[] args) {
        ipw.increaseIndent();
        ipw.println("Computer Control Version: "
                + VirtualDeviceManager.COMPUTER_CONTROL_VERSION);
        ipw.println("Maximum Concurrent Sessions: " + MAXIMUM_CONCURRENT_SESSIONS);
        ipw.println("Active computer control sessions: ");
        synchronized (mSessions) {
            for (int i = 0; i < mSessions.size(); i++) {
                mSessions.valueAt(i).dump(fd, ipw, args);
            }
        }
        ipw.println("Failed computer control session requests: ");
        ipw.increaseIndent();
        synchronized (mFailedRequests) {
            for (int i = 0; i < mFailedRequests.size(); i++) {
                ipw.println(mFailedRequests.get(i));
            }
        }
        ipw.decreaseIndent();
        mComputerControlPackageManager.dump(ipw);
        ipw.decreaseIndent();
    }

    public void monitor() {
        synchronized (mSessions) {
            for (int i = 0; i < mSessions.size(); i++) {
                mSessions.valueAt(i).monitor();
            }
        }
        synchronized (mSessionLifecycleListeners) { /* no-op */ }
        synchronized (mHandlerThreadLock) { /* no-op */ }
        synchronized (mCdmMonitorLock) { /* no-op */ }
        mComputerControlPackageManager.monitor();
    }

    /**
     * Returns the session associated with the provided displayId, or {@code null} if not found.
     */
    @GuardedBy("mSessions")
    @Nullable
    private ComputerControlSessionImpl findSessionByDisplayIdLocked(int displayId) {
        for (int i = 0; i < mSessions.size(); i++) {
            ComputerControlSessionImpl session = mSessions.valueAt(i);
            if (session.getVirtualDisplayId() == displayId) {
                return session;
            }
        }
        return null;
    }

    /**
     * Returns {@code true}, if any of the ongoing computer control sessions are running on the
     * provided virtual display ID, {@code false} otherwise.
     */
    public boolean isComputerControlDisplay(int displayId) {
        synchronized (mSessions) {
            return findSessionByDisplayIdLocked(displayId) != null;
        }
    }

    /**
     * Returns the owner UID of the Computer Control session associated with the given display ID,
     * or Process.INVALID_UID if not found.
     */
    public int getComputerControlSessionOwnerForDisplay(int displayId) {
        synchronized (mSessions) {
            final var session = findSessionByDisplayIdLocked(displayId);
            return session != null ? session.getOwnerUid() : Process.INVALID_UID;
        }
    }

    /**
     * Check if the specified virtual display is currently being actively automated by an agent.
     *
     * <p>This is used to enforce security and privacy policies (such as Autofill
     * restrictions or camera blocking) that apply when an automated agent is in
     * control, but should be relaxed when a user is interacting with the session via
     * an interactive mirror.
     *
     * <p>Note that this should only be used in cases where the policy will be applied
     * *immediately*, and should NOT be precomputed or cached, as the "active" status of the
     * computer controlled display may change at any time.
     *
     * @param displayId The ID of the virtual display to check.
     * @return {@code true} if the display is associated with an active computer control
     *         automation session; {@code false} otherwise.
     */
    public boolean isActiveComputerControlDisplay(int displayId) {
        synchronized (mSessions) {
            ComputerControlSessionImpl session = findSessionByDisplayIdLocked(displayId);
            return session != null && session.isSessionActive();
        }
    }

    /**
     * Returns if the provided notification id and tag are used for a computer control session by
     * the given package.
     */
    public boolean isComputerControlNotification(int notificationId,
            @Nullable String notificationTag, @NonNull String packageName) {
        final ComputerControlSessionImpl.NotificationInfo notificationInfo =
                new ComputerControlSessionImpl.NotificationInfo(notificationId, notificationTag);
        synchronized (mSessions) {
            for (int i = 0; i < mSessions.size(); i++) {
                ComputerControlSessionImpl session = mSessions.valueAt(i);
                if (Objects.equals(session.getOwnerPackageName(), packageName)
                        && Objects.equals(session.getNotificationInfo(), notificationInfo)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Returns whether the given notification channel is associated with any active computer
     * control session.
     */
    public boolean isNotificationChannelAssociatedWithAnyComputerControlSession(
            @NonNull String packageName, @UserIdInt int userId, @NonNull String channelId) {
        synchronized (mSessions) {
            for (int i = 0; i < mSessions.size(); i++) {
                ComputerControlSessionImpl session = mSessions.valueAt(i);
                if (session.getOwnerUserId() == userId
                        && Objects.equals(session.getOwnerPackageName(), packageName)) {
                    final ComputerControlNotificationParams notificationParams =
                            session.getNotificationParams();
                    if (notificationParams != null && Objects.equals(
                            notificationParams.getNotification().getChannelId(), channelId)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** Notifies that the top focused display ID has changed. */
    public void onTopFocusedDisplayChanged(int displayId) {
        synchronized (mSessions) {
            for (int i = 0; i < mSessions.size(); i++) {
                mSessions.valueAt(i).onTopFocusedDisplayChanged(displayId);
            }
        }
    }

    /**
     * Interface for creating a virtual device for a computer control session.
     */
    public interface VirtualDeviceFactory {
        /**
         * Creates a new virtual device.
         */
        VirtualDeviceManager.VirtualDevice createVirtualDevice(
                IBinder token,
                AttributionSource attributionSource,
                VirtualDeviceParams params);
    }

    private static record FailedRequest(
            @NonNull String name,
            @NonNull String ownerPackageName,
            @UserIdInt int ownerUserId,
            int ownerUid,
            int deviceId,
            @NonNull ComputerControlSessionParams params,
            int failureReason,
            long timestamp) {

        FailedRequest(ComputerControlSessionRequest request, int failureReason) {
            this(request.name(), request.ownerPackageName(), request.ownerUserId(),
                    request.ownerUid(), request.attributionSource().getDeviceId(),
                    request.params(), failureReason, System.currentTimeMillis());
        }

        @Override
        public String toString() {
            return DATE_FORMAT.format(Instant.ofEpochMilli(timestamp))
                    + " FailedRequest{"
                    + "name='" + name + '\''
                    + ", ownerPackageName='" + ownerPackageName + '\''
                    + ", ownerUserId=" + ownerUserId
                    + ", ownerUid=" + ownerUid
                    + ", deviceId=" + deviceId
                    + ", params=" + params
                    + "} - reason: "
                    + ComputerControlSession.sessionCreationErrorToString(failureReason);
        }
    }
}
