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

package com.android.systemui.statusbar.policy;

import static android.companion.virtualdevice.flags.Flags.supportSingleAppMirroring;
import static android.provider.Settings.Global.DISABLE_SCREEN_SHARE_PROTECTIONS_FOR_APPS_AND_NOTIFICATIONS;

import android.annotation.MainThread;
import android.annotation.WorkerThread;
import android.app.IActivityManager;
import android.app.role.OnRoleHoldersChangedListener;
import android.app.role.RoleManager;
import android.companion.AssociationRequest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.ExecutorContentObserver;
import android.media.projection.MediaProjectionInfo;
import android.media.projection.MediaProjectionManager;
import android.os.Handler;
import android.os.RemoteException;
import android.os.Trace;
import android.os.UserHandle;
import android.service.notification.StatusBarNotification;
import android.telephony.TelephonyManager;
import android.util.ArraySet;
import android.util.Log;
import android.view.Display;
import android.view.IWindowManager;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.util.FrameworkStatsLog;
import com.android.systemui.dagger.SysUISingleton;
import com.android.systemui.dagger.qualifiers.Background;
import com.android.systemui.dagger.qualifiers.Main;
import com.android.systemui.settings.DisplayTracker;
import com.android.systemui.statusbar.notification.collection.NotificationEntry;
import com.android.systemui.util.Assert;
import com.android.systemui.util.ListenerSet;
import com.android.systemui.util.settings.GlobalSettings;

import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.concurrent.Executor;

import javax.inject.Inject;

/** Implementation of SensitiveNotificationProtectionController. **/
@SysUISingleton
public class SensitiveNotificationProtectionControllerImpl
        implements SensitiveNotificationProtectionController {
    private static final String LOG_TAG = "SNPC";
    private final SensitiveNotificationProtectionControllerLogger mLogger;
    private final PackageManager mPackageManager;
    private final RoleManager mRoleManager;
    private final DisplayTracker mDisplayTracker;
    private final IWindowManager mIWindowManager;
    private final Handler mMainHandler;
    // Packages exempt from projection session protections (if they start a projection session)
    private final ArraySet<String> mSessionProtectionExemptPackages = new ArraySet<>();
    // Packages exempt from individual notification protections (if they post a notification)
    private final ArraySet<String> mNotificationProtectionExemptPackages = new ArraySet<>();
    private final ListenerSet<Runnable> mListeners = new ListenerSet<>();
    private final ArraySet<Integer> mProtectedDisplays = new ArraySet<>();
    private final ArraySet<String> mProtectedDisplayOwnerPackages = new ArraySet<>();
    private volatile MediaProjectionInfo mProjection;
    private ArraySet<RoleHolder> mNotificationProtectionExemptByRolePackages = new ArraySet<>();
    private SensitiveNotificatioMediaProjectionSession mActiveMediaProjectionSession;
    boolean mDisableScreenShareProtections = false;

    private static class SensitiveNotificatioMediaProjectionSession {
        final long mSessionId;
        final int mProjectionAppUid;
        final boolean mExempt;

        SensitiveNotificatioMediaProjectionSession(
                long sessionId,
                int projectionAppUid,
                boolean exempt) {
            this.mSessionId = sessionId;
            this.mProjectionAppUid = projectionAppUid;
            this.mExempt = exempt;
        }
    }

    @VisibleForTesting
    final MediaProjectionManager.Callback mMediaProjectionCallback =
            new MediaProjectionManager.Callback() {
                @Override
                public void onStart(MediaProjectionInfo info) {
                    Trace.beginSection("SNPC.onProjectionStart");
                    try {
                        updateProjectionStateAndNotifyListeners(info);
                        mLogger.logProjectionStart(isSensitiveStateActive(), info.getPackageName());

                        int packageUid;
                        try {
                            packageUid = mPackageManager.getPackageUidAsUser(info.getPackageName(),
                                    info.getUserHandle().getIdentifier());
                        } catch (PackageManager.NameNotFoundException e) {
                            Log.w(LOG_TAG, "Package " + info.getPackageName() + " not found");
                            packageUid = -1;
                        }
                        // TODO(b/329665707): MediaProjectionSessionIdGenerator instead of random
                        //  long
                        logSensitiveContentProtectionSessionStart(
                                new Random().nextLong(), packageUid, !isSensitiveStateActive());
                    } finally {
                        Trace.endSection();
                    }
                }

                @Override
                public void onStop(MediaProjectionInfo info) {
                    Trace.beginSection("SNPC.onProjectionStop");
                    try {
                        mLogger.logProjectionStop();
                        logSensitiveContentProtectionSessionStop();
                        updateProjectionStateAndNotifyListeners(null);
                    } finally {
                        Trace.endSection();
                    }
                }
            };

    @VisibleForTesting
    final OnRoleHoldersChangedListener mRoleHoldersChangedListener =
            new OnRoleHoldersChangedListener() {
                @Override
                public void onRoleHoldersChanged(@NonNull String roleName,
                        @NonNull UserHandle user) {
                    if (!roleName.equals(AssociationRequest.DEVICE_PROFILE_APP_STREAMING)) {
                        return;
                    }

                    List<String> appStreamingRoleHolders = mRoleManager.getRoleHoldersAsUser(
                            roleName, user);
                    ArraySet<RoleHolder> roleHolders = new ArraySet<>();
                    for (String appStreamingRoleHolder : appStreamingRoleHolders) {
                        RoleHolder roleHolder = new RoleHolder(appStreamingRoleHolder, user);
                        roleHolders.add(roleHolder);
                    }
                    mNotificationProtectionExemptByRolePackages = roleHolders;
                }
            };

    @VisibleForTesting
    final DisplayTracker.Callback mDisplayTrackerCallback =
            new DisplayTracker.Callback() {
                @Override
                public void onDisplayAdded(int displayId) {
                    updateProtectedDisplaysFromBackground();
                }

                @Override
                public void onDisplayRemoved(int displayId) {
                    updateProtectedDisplaysFromBackground();
                }

                @Override
                public void onDisplayChanged(int displayId) {
                    updateProtectedDisplaysFromBackground();
                }
            };

    private void logSensitiveContentProtectionSessionStart(
        long sessionId, int projectionAppUid, boolean exempt) {
        mActiveMediaProjectionSession =
                new SensitiveNotificatioMediaProjectionSession(sessionId, projectionAppUid, exempt);
        logSensitiveContentProtectionSession(
                mActiveMediaProjectionSession,
                FrameworkStatsLog.SENSITIVE_CONTENT_MEDIA_PROJECTION_SESSION__STATE__START);
    }

    private void logSensitiveContentProtectionSessionStop() {
        if (mActiveMediaProjectionSession == null) {
            return;
        }
        logSensitiveContentProtectionSession(
                mActiveMediaProjectionSession,
                FrameworkStatsLog.SENSITIVE_CONTENT_MEDIA_PROJECTION_SESSION__STATE__STOP);
        mActiveMediaProjectionSession = null;
    }

    private void logSensitiveContentProtectionSession(
            SensitiveNotificatioMediaProjectionSession session, int state) {
        FrameworkStatsLog.write(
                FrameworkStatsLog.SENSITIVE_CONTENT_MEDIA_PROJECTION_SESSION,
                session.mSessionId,
                session.mProjectionAppUid,
                session.mExempt,
                state,
                FrameworkStatsLog.SENSITIVE_CONTENT_MEDIA_PROJECTION_SESSION__SOURCE__SYS_UI);
    }

    @Inject
    public SensitiveNotificationProtectionControllerImpl(
            Context context,
            GlobalSettings settings,
            MediaProjectionManager mediaProjectionManager,
            IActivityManager activityManager,
            PackageManager packageManager,
            TelephonyManager telephonyManager,
            RoleManager roleManager,
            DisplayTracker displayTracker,
            IWindowManager iWindowManager,
            @Main Handler mainHandler,
            @Background Executor bgExecutor,
            SensitiveNotificationProtectionControllerLogger logger) {
        mLogger = logger;
        mPackageManager = packageManager;
        mRoleManager = roleManager;
        mDisplayTracker = displayTracker;
        mIWindowManager = iWindowManager;
        mMainHandler = mainHandler;

        if (supportSingleAppMirroring()) {
            mDisplayTracker.addDisplayChangeCallback(mDisplayTrackerCallback, bgExecutor);
            // DisplayTracker only dispatches subsequent display changes and does not replay
            // callbacks for displays that already exist. Initialize protected displays on startup.
            bgExecutor.execute(this::updateProtectedDisplaysFromBackground);
        }

        ExecutorContentObserver developerOptionsObserver = new ExecutorContentObserver(bgExecutor) {
            @Override
            public void onChange(boolean selfChange) {
                super.onChange(selfChange);
                boolean disableScreenShareProtections = settings.getInt(
                        DISABLE_SCREEN_SHARE_PROTECTIONS_FOR_APPS_AND_NOTIFICATIONS,
                        0) != 0;
                mainHandler.post(() -> {
                    mDisableScreenShareProtections = disableScreenShareProtections;
                });
            }
        };
        settings.registerContentObserverSync(
                DISABLE_SCREEN_SHARE_PROTECTIONS_FOR_APPS_AND_NOTIFICATIONS,
                developerOptionsObserver);

        // Get current setting value
        bgExecutor.execute(() -> developerOptionsObserver.onChange(true));

        bgExecutor.execute(() -> {
            ArraySet<String> sessionProtectionExemptPackages =
                    getSessionProtectionExemptPackages(context, activityManager);

            ArraySet<String> notificationProtectionExemptPackages =
                    getNotificationProtectionExemptPackages(telephonyManager);

            // if currently projecting, notify listeners of exemption changes
            mainHandler.post(() -> {
                Trace.beginSection("SNPC.exemptPackagesUpdated");
                try {
                    updateExemptPackagesAndNotifyListeners(sessionProtectionExemptPackages,
                            notificationProtectionExemptPackages);
                } finally {
                    Trace.endSection();
                }
            });
        });

        mediaProjectionManager.addCallback(mMediaProjectionCallback, mainHandler);
        roleManager.addOnRoleHoldersChangedListenerAsUser(bgExecutor, mRoleHoldersChangedListener,
                UserHandle.ALL);
    }

    @NonNull
    private static ArraySet<String> getSessionProtectionExemptPackages(Context context,
            IActivityManager activityManager) {
        ArraySet<String> sessionProtectionExemptPackages = new ArraySet<>();
        // Exempt SystemUI
        sessionProtectionExemptPackages.add(context.getPackageName());

        // Exempt approved bug report handlers
        try {
            sessionProtectionExemptPackages.addAll(
                    activityManager.getBugreportWhitelistedPackages());
        } catch (RemoteException e) {
            Log.w(
                    LOG_TAG,
                    "Error adding bug report handlers to exemption, continuing without",
                    e);
            // silent failure, skip adding packages to exemption
        }
        return sessionProtectionExemptPackages;
    }

    @NonNull
    private static ArraySet<String> getNotificationProtectionExemptPackages(
            TelephonyManager telephonyManager) {
        ArraySet<String> notificationProtectionExemptPackages = new ArraySet<>();

        // Get Emergency Assistance Package, all notifications from this package should not be
        // hidden/redacted.
        try {
            String emergencyAssistancePackageName =
                    telephonyManager.getEmergencyAssistancePackageName();
            if (emergencyAssistancePackageName != null) {
                notificationProtectionExemptPackages.add(emergencyAssistancePackageName);
            }
        } catch (IllegalStateException e) {
            Log.w(
                    LOG_TAG,
                    "Error adding emergency assistance package to exemption",
                    e);
            // silent failure, skip adding packages to exemption
        }
        return notificationProtectionExemptPackages;
    }

    /**
     * Notify listeners of possible ProjectionState change regardless of current
     * isSensitiveStateActive value. Method used to ensure updates occur after mExemptPackages gets
     * updated, which directly changes the outcome of isSensitiveStateActive
     */
    @MainThread
    private void updateExemptPackagesAndNotifyListeners(
            ArraySet<String> sessionProtectionExemptPackages,
            ArraySet<String> notificationProtectionExemptPackages) {
        Assert.isMainThread();
        mSessionProtectionExemptPackages.addAll(sessionProtectionExemptPackages);
        mNotificationProtectionExemptPackages.addAll(notificationProtectionExemptPackages);

        if (mProjection != null) {
            updateProjectionStateAndNotifyListeners(mProjection);
        }
    }

    /**
     * Update ProjectionState respecting current isSensitiveStateActive value. Only notifies
     * listeners
     */
    @MainThread
    private void updateProjectionStateAndNotifyListeners(@Nullable MediaProjectionInfo info) {
        Assert.isMainThread();
        // capture previous state
        boolean wasSensitive = isSensitiveStateActive();

        // update internal state
        mProjection = getNonExemptProjectionInfo(info);

        // if either previous or new state is sensitive, notify listeners.
        if (wasSensitive || isSensitiveStateActive()) {
            mListeners.forEach(Runnable::run);
        }
    }

    private MediaProjectionInfo getNonExemptProjectionInfo(@Nullable MediaProjectionInfo info) {
        if (mDisableScreenShareProtections) {
            Log.w(LOG_TAG, "Screen share protections disabled");
            return null;
        } else if (info != null
                && mSessionProtectionExemptPackages.contains(info.getPackageName())) {
            Log.w(LOG_TAG, "Screen share protections exempt for package " + info.getPackageName());
            return null;
        } else if (info != null && canRecordSensitiveContent(info.getPackageName())) {
            Log.w(LOG_TAG, "Screen share protections exempt for package " + info.getPackageName()
                    + " via permission");
            return null;
        } else if (info != null && isAppStreamingRoleHolder(info)) {
            Log.w(LOG_TAG, "Screen share protections exempt for package " + info.getPackageName()
                    + " via role(s) held");
            return null;
        } else if (info != null && info.getLaunchCookie() != null) {
            // Only enable sensitive content protection if sharing full screen
            // Launch cookie only set (non-null) if sharing single app/task
            Log.w(LOG_TAG, "Screen share protections exempt for single app screenshare");
            return null;
        }
        return info;
    }

    private boolean isAppStreamingRoleHolder(@NonNull MediaProjectionInfo info) {
        return mNotificationProtectionExemptByRolePackages.contains(
                new RoleHolder(info.getPackageName(), info.getUserHandle()));
    }

    private boolean canRecordSensitiveContent(@NonNull String packageName) {
        return mPackageManager.checkPermission(
                android.Manifest.permission.RECORD_SENSITIVE_CONTENT, packageName)
                == PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public void registerSensitiveStateListener(Runnable onSensitiveStateChanged) {
        mListeners.addIfAbsent(onSensitiveStateChanged);
    }

    @Override
    public void unregisterSensitiveStateListener(Runnable onSensitiveStateChanged) {
        mListeners.remove(onSensitiveStateChanged);
    }

    @WorkerThread
    private void updateProtectedDisplaysFromBackground() {
        ArraySet<Integer> protectedDisplays = new ArraySet<>();
        ArraySet<String> protectedOwnerPackages = new ArraySet<>();
        Display[] displays = mDisplayTracker.getAllDisplays();
        if (displays != null) {
            for (Display display : displays) {
                try {
                    if (mIWindowManager.isSensitiveContentProtectionEnabled(
                            display.getDisplayId())) {
                        protectedDisplays.add(display.getDisplayId());
                        if (display.getOwnerPackageName() != null) {
                            protectedOwnerPackages.add(display.getOwnerPackageName());
                        }
                    }
                } catch (RemoteException e) {
                    Log.w(LOG_TAG, "Error checking sensitive content protection for display "
                            + display.getDisplayId(), e);
                }
            }
        }

        mMainHandler.post(() -> {
            Assert.isMainThread();
            boolean wasSensitive = isSensitiveStateActive();
            mProtectedDisplays.clear();
            mProtectedDisplays.addAll(protectedDisplays);
            mProtectedDisplayOwnerPackages.clear();
            mProtectedDisplayOwnerPackages.addAll(protectedOwnerPackages);

            if (wasSensitive != isSensitiveStateActive()) {
                mListeners.forEach(Runnable::run);
            }
        });
    }

    @Override
    public boolean isSensitiveStateActive() {
        if (!supportSingleAppMirroring()) {
            return mProjection != null;
        }

        if (mDisableScreenShareProtections) {
            return false;
        }
        return mProjection != null || !mProtectedDisplays.isEmpty();
    }

    @Override
    public boolean shouldProtectNotification(NotificationEntry entry) {
        if (!isSensitiveStateActive()) {
            return false;
        }

        MediaProjectionInfo projection = mProjection;
        StatusBarNotification sbn = entry.getSbn();

        // Exempt foreground service notifications from protection in effort to keep screen share
        // stop actions easily accessible
        if (supportSingleAppMirroring()) {
            boolean isMediaProjectionFgs = projection != null
                    && sbn.getPackageName().equals(projection.getPackageName());
            boolean isVirtualDisplayOwnerFgs =
                    mProtectedDisplayOwnerPackages.contains(sbn.getPackageName());

            if (sbn.getNotification().isFgsOrUij()
                    && (isMediaProjectionFgs || isVirtualDisplayOwnerFgs)) {
                return false;
            }
        } else {
            if (projection == null) {
                return false;
            }

            if (sbn.getNotification().isFgsOrUij()
                    && sbn.getPackageName().equals(projection.getPackageName())) {
                return false;
            }
        }

        if (UserHandle.isCore(sbn.getUid())) {
            return false; // do not hide/redact notifications from system uid
        }

        if (mNotificationProtectionExemptPackages.contains(sbn.getPackageName())) {
            return false; // do not hide/redact notifications from emergency app
        }

        // Only protect/redact notifications if the developer has not explicitly set notification
        // visibility as public and users has not adjusted default channel visibility to private
        boolean notificationRequestsRedaction = entry.isNotificationVisibilityPrivate();
        boolean userForcesRedaction = entry.isChannelVisibilityPrivate();
        return notificationRequestsRedaction || userForcesRedaction;
    }

    private static final class RoleHolder {
        private final String mPackageName;
        private final UserHandle mUserHandle;

        RoleHolder(String packageName, UserHandle userHandle) {
            mPackageName = packageName;
            mUserHandle = userHandle;
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof RoleHolder that)) return false;
            return Objects.equals(mPackageName, that.mPackageName) && Objects.equals(
                    mUserHandle, that.mUserHandle);
        }

        @Override
        public int hashCode() {
            return Objects.hash(mPackageName, mUserHandle);
        }
    }
}
