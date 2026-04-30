/*
 * Copyright (C) 2018 The Android Open Source Project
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

package com.android.server.appbinding;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.AppGlobals;
import android.app.supervision.flags.Flags;
import android.content.BroadcastReceiver;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.IPackageManager;
import android.content.pm.ServiceInfo;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Binder;
import android.os.Handler;
import android.os.UserHandle;
import android.provider.Settings;
import android.provider.Settings.Global;
import android.text.TextUtils;
import android.util.Slog;
import android.util.SparseBooleanArray;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.SystemServerLock;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.os.BackgroundThread;
import com.android.internal.util.DumpUtils;
import com.android.server.LockGuard;
import com.android.server.SystemService;
import com.android.server.am.PersistentConnection;
import com.android.server.appbinding.finders.AllowlistProviderServiceFinder;
import com.android.server.appbinding.finders.AppServiceFinder;
import com.android.server.appbinding.finders.CarrierMessagingClientServiceFinder;
import com.android.server.appbinding.finders.ContentSafetyAppServiceFinder;
import com.android.server.appbinding.finders.SupervisionAppServiceFinder;
import com.android.server.utils.Slogf;

import java.io.FileDescriptor;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * System server that keeps a binding to an app to keep it always running.
 *
 * <p>We only use it for the default SMS app, the Supervision App and the Content Safety App.
 *
 * Relevant tests:
 * atest CtsAppBindingHostTestCases
 *
 * TODO Maybe handle force-stop differently. Right now we just get "binder died" and re-bind
 * after a timeout. b/116813347
 */
public class AppBindingService extends Binder {
    public static final String TAG = "AppBindingService";

    public static final boolean DEBUG = false; // DO NOT SUBMIT WITH TRUE

    @SystemServerLock(LockGuard.INDEX_APP_BINDING)
    private final Object mLock = Flags.appBindingServiceRefinement()
            ? LockGuard.installNewLock(LockGuard.INDEX_APP_BINDING)
            : new Object();

    private Object getLockObject() {
        if (Flags.appBindingServiceRefinement()) {
            LockGuard.guard(LockGuard.INDEX_APP_BINDING);
        }
        return mLock;
    }

    private final Injector mInjector;
    private final Context mContext;
    private final Handler mHandler;
    private final IPackageManager mIPackageManager;

    @GuardedBy("getLockObject()")
    private AppBindingConstants mConstants;

    @GuardedBy("getLockObject()")
    private final SparseBooleanArray mRunningUsers = new SparseBooleanArray(2);

    @GuardedBy("getLockObject()")
    private final ArrayList<AppServiceFinder> mApps = new ArrayList<>();

    @GuardedBy("getLockObject()")
    private final ArrayList<AppServiceConnection> mConnections = new ArrayList<>();

    static class Injector {
        public IPackageManager getIPackageManager() {
            return AppGlobals.getPackageManager();
        }

        public String getGlobalSettingString(ContentResolver resolver, String key) {
            return Settings.Global.getString(resolver, key);
        }
    }

    /**
     * {@link SystemService} for this service.
     */
    public static class Lifecycle extends SystemService {
        final AppBindingService mService;

        public Lifecycle(Context context) {
            this(context, new Injector());
        }

        Lifecycle(Context context, Injector injector) {
            super(context);
            mService = new AppBindingService(injector, context);
        }

        @Override
        public void onStart() {
            publishBinderService(Context.APP_BINDING_SERVICE, mService);
            publishLocalService(AppBindingService.class, mService);
        }

        @Override
        public void onBootPhase(int phase) {
            mService.onBootPhase(phase);
        }

        @Override
        public void onUserStarting(@NonNull TargetUser user) {
            mService.onStartUser(user.getUserIdentifier());
        }

        @Override
        public void onUserUnlocking(@NonNull TargetUser user) {
            mService.onUnlockUser(user.getUserIdentifier());
        }

        @Override
        public void onUserStopping(@NonNull TargetUser user) {
            mService.onStopUser(user.getUserIdentifier());
        }
    }

    /**
     * Dispatches an event without a timeout (fire-and-forget).
     */
    public void dispatchAppServiceEvent(
            Class<? extends AppServiceFinder> finderClass,
            int userId,
            Consumer<AppServiceConnection> action) {
        if (Flags.enableTimeoutInDispatchAppServiceEvent()) {
            dispatchAppServiceEvent(finderClass, userId, action, 0);
            return;
        }
        List<AppServiceConnection> serviceConnections = new ArrayList<>();
        synchronized (getLockObject()) {
            for (int i = 0; i < mApps.size(); i++) {
                final AppServiceFinder app = mApps.get(i);
                if (app.getClass() != finderClass) {
                    continue;
                }
                serviceConnections.addAll(getConnectionsLocked(userId, app));
            }
        }

        if (serviceConnections.isEmpty()) {
            mHandler.post(() -> {
                action.accept(null);
            });
            return;
        }

        for (AppServiceConnection conn: serviceConnections) {
            conn.addCallback(action);
            conn.bind();
        }
    }

    /**
     * Dispatches an event when the connection is established or a timeout is reached.
     *
     * <p><b>Note:</b> Callers must verify the connection state within the {@code action}
     * callback to ensure the service is ready for use.
     *
     * @param finderClass   The class type used to filter and identify target services.
     * @param userId        The user ID for which the services should be retrieved.
     * @param action        The callback to be executed; receives {@code null} if no service
     *                      is found, or an unbound connection upon timeout.
     * @param timeoutMillis The maximum duration (in milliseconds) to wait for a
     *                      successful binding before triggering the callback regardless.
     */
    public void dispatchAppServiceEvent(
            Class<? extends AppServiceFinder> finderClass,
            int userId,
            Consumer<AppServiceConnection> action,
            long timeoutMillis) {
        if (!Flags.appBindingServiceRefinement()) {
            dispatchAppServiceEventLegacy(finderClass, userId, action, timeoutMillis);
            return;
        }

        synchronized (getLockObject()) {
            int connectionsCount = 0;
            for (AppServiceFinder finder : mApps) {
                if (finder.getClass() != finderClass) {
                    continue;
                }
                connectionsCount +=
                        bindConnectionsWithCallbackLocked(userId, finder, action, timeoutMillis);
            }

            if (connectionsCount == 0) {
                mHandler.post(() -> action.accept(null));
            }
        }
    }

    /**
     * Finds or creates all connections for a finder and binds them while registering the callback.
     * Must be called while holding {@code getLockObject()}.
     * @return the number of connections successfully initiated or retrieved.
     */
    private int bindConnectionsWithCallbackLocked(
            int userId,
            AppServiceFinder finder,
            Consumer<AppServiceConnection> callback,
            long timeoutMillis) {
        int connectionCount = 0;
        Set<String> targetPackages = finder.getTargetPackages(userId);

        for (String pkg : targetPackages) {
            AppServiceConnection conn = getOrCreateConnectionLocked(userId, finder, pkg);
            if (conn != null) {
                conn.addCallback(callback, timeoutMillis);
                conn.bind();
                connectionCount++;
            }
        }
        return connectionCount;
    }

    private void dispatchAppServiceEventLegacy(
            Class<? extends AppServiceFinder> finderClass,
            int userId,
            Consumer<AppServiceConnection> action,
            long timeoutMillis) {
        List<AppServiceConnection> serviceConnections = new ArrayList<>();
        synchronized (getLockObject()) {
            for (int i = 0; i < mApps.size(); i++) {
                final AppServiceFinder app = mApps.get(i);
                if (app.getClass() != finderClass) {
                    continue;
                }
                serviceConnections.addAll(getConnectionsLocked(userId, app));
            }
        }

        if (serviceConnections.isEmpty()) {
            mHandler.post(() -> {
                action.accept(null);
            });
            return;
        }

        for (AppServiceConnection conn: serviceConnections) {
            conn.addCallback(action, timeoutMillis);
            conn.bind();
        }
    }

    /**
     * Get the connection bound to a specific finder or create one if it does not exist.
     * TODO: remove on appBindingServiceRefinement cleanup
     */
    private List<AppServiceConnection> getConnectionsLocked(int userId,
            AppServiceFinder app) {
        Set<String> targetPackages = app.getTargetPackages(userId);
        List<AppServiceConnection> connections = new ArrayList<>();
        for (String targetPackage : targetPackages) {
            AppServiceConnection conn = getOrCreateConnectionLocked(userId, app, targetPackage);
            if (conn != null) {
                connections.add(conn);
            }
        }
        return connections;
    }

    private AppBindingService(Injector injector, Context context) {
        mInjector = injector;
        mContext = context;

        mIPackageManager = injector.getIPackageManager();

        mHandler = BackgroundThread.getHandler();
        mApps.add(new CarrierMessagingClientServiceFinder(context, this::onAppChanged, mHandler));
        mApps.add(new SupervisionAppServiceFinder(context, this::onAppChanged, mHandler));
        if (android.app.contentsafety.flags.Flags.contentRestrictionApi()) {
            mApps.add(new ContentSafetyAppServiceFinder(
                    context, this::onAppChanged, mHandler));
        }
        if (android.app.appfunctions.flags.Flags.enableAppFunctionPermissionV2()) {
            mApps.add(new AllowlistProviderServiceFinder(context, this::onAppChanged, mHandler));
        }

        // Initialize with the default value to make it non-null.
        mConstants = AppBindingConstants.initializeFromString("");
    }

    private void forAllAppsLocked(Consumer<AppServiceFinder> consumer) {
        for (int i = 0; i < mApps.size(); i++) {
            consumer.accept(mApps.get(i));
        }
    }

    private void onBootPhase(int phase) {
        if (DEBUG) {
            Slog.d(TAG, "onBootPhase: " + phase);
        }
        switch (phase) {
            case SystemService.PHASE_ACTIVITY_MANAGER_READY:
                onPhaseActivityManagerReady();
                break;
            case SystemService.PHASE_THIRD_PARTY_APPS_CAN_START:
                onPhaseThirdPartyAppsCanStart();
                break;
        }
    }

    /**
     * Handle boot phase PHASE_ACTIVITY_MANAGER_READY.
     */
    private void onPhaseActivityManagerReady() {
        // RoleManager doesn't tell us about upgrade, so we still need to listen for app upgrades.
        // (app uninstall/disable will be notified by RoleManager.)
        final IntentFilter packageFilter = new IntentFilter();
        packageFilter.addAction(Intent.ACTION_PACKAGE_ADDED);
        packageFilter.addAction(Intent.ACTION_PACKAGE_CHANGED);
        packageFilter.addAction(Intent.ACTION_PACKAGE_REMOVED);
        packageFilter.addAction(Intent.ACTION_PACKAGE_FULLY_REMOVED);
        packageFilter.addDataScheme("package");

        mContext.registerReceiverAsUser(mPackageUserMonitor, UserHandle.ALL,
                packageFilter, null, mHandler);

        final IntentFilter userFilter = new IntentFilter();
        userFilter.addAction(Intent.ACTION_USER_REMOVED);
        mContext.registerReceiverAsUser(mPackageUserMonitor, UserHandle.ALL,
                userFilter, null, mHandler);

        mContext.getContentResolver().registerContentObserver(Settings.Global.getUriFor(
                Settings.Global.APP_BINDING_CONSTANTS), false, mSettingsObserver);

        refreshConstants();
    }

    private final ContentObserver mSettingsObserver = new ContentObserver(null) {
        @Override
        public void onChange(boolean selfChange) {
            refreshConstants();
        }
    };

    private void refreshConstants() {
        final String newSetting = mInjector.getGlobalSettingString(
                mContext.getContentResolver(), Global.APP_BINDING_CONSTANTS);

        synchronized (getLockObject()) {
            if (TextUtils.equals(mConstants.sourceSettings, newSetting)) {
                return;
            }
            Slog.i(TAG, "Updating constants with: " + newSetting);
            mConstants = AppBindingConstants.initializeFromString(newSetting);

            rebindAllLocked("settings update");
        }
    }

    @VisibleForTesting
    final BroadcastReceiver mPackageUserMonitor = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (DEBUG) {
                Slog.d(TAG, "Broadcast received: " + intent);
            }
            final int userId  = intent.getIntExtra(Intent.EXTRA_USER_HANDLE, UserHandle.USER_NULL);
            if (userId == UserHandle.USER_NULL) {
                Slog.w(TAG, "Intent broadcast does not contain user handle: " + intent);
                return;
            }

            final String action = intent.getAction();
            if (action == null) {
                return;
            }

            if (Intent.ACTION_USER_REMOVED.equals(action)) {
                onUserRemoved(userId);
                return;
            }

            final Uri intentUri = intent.getData();
            final String packageName = (intentUri != null) ? intentUri.getSchemeSpecificPart()
                    : null;
            if (packageName == null) {
                Slog.w(TAG, "Intent broadcast does not contain package name: " + intent);
                return;
            }

            final boolean replacing = intent.getBooleanExtra(Intent.EXTRA_REPLACING, false);

            switch (action) {
                case Intent.ACTION_PACKAGE_ADDED:
                    if (replacing) {
                        onPackageUpdated(packageName, userId);
                    }
                    break;
                case Intent.ACTION_PACKAGE_CHANGED:
                    if (Flags.appBindingServiceRefinement()) {
                        onPackageChanged(packageName, userId);
                    } else {
                        onPackageUpdated(packageName, userId);
                    }
                    break;
                case Intent.ACTION_PACKAGE_REMOVED:
                case Intent.ACTION_PACKAGE_FULLY_REMOVED:
                    if (!replacing) {
                        onPackageRemoved(userId, packageName);
                    }
                    break;
            }
        }
    };

    /**
     * Handle boot phase PHASE_THIRD_PARTY_APPS_CAN_START.
     */
    private void onPhaseThirdPartyAppsCanStart() {
        synchronized (getLockObject()) {
            forAllAppsLocked(AppServiceFinder::startMonitoring);
        }
    }

    /** User lifecycle callback. */
    private void onStartUser(int userId) {
        if (DEBUG) {
            Slog.d(TAG, "onStartUser: u" + userId);
        }
        synchronized (getLockObject()) {
            mRunningUsers.append(userId, true);
            bindAllServicesLocked(userId, "user start");
        }
    }

    /** User lifecycle callback. */
    private void onUnlockUser(int userId) {
        if (DEBUG) {
            Slog.d(TAG, "onUnlockUser: u" + userId);
        }
        synchronized (getLockObject()) {
            bindAllServicesLocked(userId, "user start");
        }
    }

    /** User lifecycle callback. */
    private void onStopUser(int userId) {
        if (DEBUG) {
            Slog.d(TAG, "onStopUser: u" + userId);
        }
        synchronized (getLockObject()) {
            unbindAndRemoveConnectionsLocked(userId, "user stop");
            mRunningUsers.delete(userId);
        }
    }

    private void onUserRemoved(int userId) {
        if (DEBUG) {
            Slog.d(TAG, "onUserRemoved: u" + userId);
        }
        synchronized (getLockObject()) {
            forAllAppsLocked((app) -> app.onUserRemoved(userId));
            mRunningUsers.delete(userId);
        }
    }

    private void onPackageRemoved(int userId, String packageName) {
        if (DEBUG) {
            Slogf.d(TAG, "onPackageRemoved: u%s package=%s", userId, packageName);
        }
        synchronized (getLockObject()) {
            unbindAndRemoveConnectionsLocked(userId, packageName, "package removed");
        }
    }

    /**
     * Called when a target package changes; e.g. when the user changes the default SMS app.
     */
    private void onAppChanged(AppServiceFinder finder, int userId) {
        if (DEBUG) {
            Slog.d(TAG, "onAppChanged: u" + userId + " " + finder.getAppDescription());
        }

        synchronized (getLockObject()) {
            final String reason = finder.getAppDescription() + " changed";
            unbindAndRemoveInvalidConnectionsLocked(userId, finder, reason);
            bindServicesForFinderLocked(userId, finder, reason);
        }
    }

    @Nullable
    private AppServiceConnection getOrCreateConnectionLocked(
            int userId, @NonNull AppServiceFinder target, String targetPackage) {
        for (int i = 0; i < mConnections.size(); i++) {
            final AppServiceConnection conn = mConnections.get(i);
            if ((conn.getUserId() == userId)
                    && (conn.getFinder() == target)
                    && conn.getPackageName().equals(targetPackage)) {
                logConnection(conn, "RETURNING", "get or create");
                return conn;
            }
        }

        final ServiceInfo service =
                target.findService(userId, mIPackageManager, mConstants, targetPackage);
        if (service != null) {
            final AppServiceConnection conn  =
                    new AppServiceConnection(
                            mContext,
                            userId,
                            mConstants,
                            mHandler,
                            target,
                            targetPackage,
                            service.getComponentName());
            mConnections.add(conn);
            logConnection(conn, "CREATING", "get or create");
            return conn;
        }
        return null;
    }

    private void onPackageUpdated(String packageName, int userId) {
        if (DEBUG) {
            Slogf.d(TAG, "onPackageUpdated: u%s package=%s", userId, packageName);
        }
        synchronized (getLockObject()) {
            unbindAndRemoveInvalidConnectionsLocked(userId, packageName, "package update");
            bindServicesForPackageLocked(userId, packageName, "package update");
        }
    }

    private void onPackageChanged(String packageName, int userId) {
        if (DEBUG) {
            Slogf.d(TAG, "onPackageChanged: u%s package=%s", userId, packageName);
        }
        synchronized (getLockObject()) {
            removeInvalidConnectionsLocked(userId, packageName, "package update");
            bindServicesForPackageLocked(userId, packageName, "package update");
        }
    }

    private void rebindAllLocked(String reason) {
        for (int i = 0; i < mRunningUsers.size(); i++) {
            if (!mRunningUsers.valueAt(i)) {
                continue;
            }
            final int userId = mRunningUsers.keyAt(i);
            unbindAndRemoveConnectionsLocked(userId, reason);
            bindAllServicesLocked(userId, reason);
        }
    }

    private void bindAllServicesLocked(int userId, @NonNull String reasonForLog) {
        for (AppServiceFinder finder: mApps) {
            bindServicesForFinderLocked(userId, finder, reasonForLog);
        }
    }

    private void bindServicesForPackageLocked(int userId, @NonNull String targetPackage,
            @NonNull String reasonForLog) {
        for (AppServiceFinder finder: mApps) {
            final AppServiceConnection conn = getOrCreateConnectionLocked(userId, finder,
                    targetPackage);
            if (isConnectionValid(conn)) {
                conn.bind();
                logConnection(conn, "BINDING", reasonForLog);
            }
        }
    }

    private void bindServicesForFinderLocked(int userId, @NonNull AppServiceFinder finder,
            @NonNull String reasonForLog) {
        final Set<String> packages = finder.getTargetPackages(userId);
        for (String targetPackage : packages) {
            final AppServiceConnection conn = getOrCreateConnectionLocked(userId, finder,
                    targetPackage);
            if (isConnectionValid(conn)) {
                conn.bind();
                logConnection(conn, "BINDING", reasonForLog);
            }
        }
    }

    private void unbindAndRemoveConnectionsLocked(int userId, @NonNull String reasonForLog) {
        mConnections.removeIf(conn -> {
            if (conn.getUserId() == userId) {
                logConnection(conn, "REMOVING", reasonForLog);
                conn.unbind();
                return true;
            }
            return false;
        });
    }

    private void unbindAndRemoveConnectionsLocked(int userId, @NonNull String targetPackage,
            @NonNull String reasonForLog) {
        mConnections.removeIf(conn -> {
             if (conn.getUserId() == userId
                     && (conn.getPackageName().equals(targetPackage))) {
                 logConnection(conn, "REMOVING", reasonForLog);
                conn.unbind();
                return true;
            }
            return false;
        });
    }

    public void unbindAndRemoveInvalidConnections(int userId,
            Class<? extends AppServiceFinder<?, ?>> finderClass) {
        synchronized (getLockObject()) {
            mConnections.removeIf(conn -> {
                if (conn.getUserId() == userId
                        && finderClass.equals(conn.getFinder().getClass())
                        && !isConnectionValid(conn)) {
                    logConnection(conn, "REMOVING", "external call");
                    conn.addCallback(PersistentConnection::unbind);
                    return true;
                }
                return false;
            });
        }
    }

    private void unbindAndRemoveInvalidConnectionsLocked(int userId, @NonNull String packageName,
            @NonNull String reasonForLog) {
        mConnections.removeIf(conn -> {
            if (conn.getUserId() == userId
                    && packageName.equals(conn.getPackageName())
                    && !isConnectionValid(conn)) {
                logConnection(conn, "REMOVING", reasonForLog);
                conn.unbind();
                return true;
            }
            return false;
        });
    }

    private void unbindAndRemoveInvalidConnectionsLocked(int userId,
            @NonNull AppServiceFinder target, @NonNull String reasonForLog) {
        mConnections.removeIf(conn -> {
            if (conn.getUserId() == userId
                    && conn.getFinder() == target
                    && !isConnectionValid(conn)) {
                logConnection(conn, "REMOVING", reasonForLog);
                conn.addCallback(PersistentConnection::unbind);
                return true;
            }
            return false;
        });
    }

    private void removeInvalidConnectionsLocked(int userId, @NonNull String packageName,
            @NonNull String reasonForLog) {
        mConnections.removeIf(conn -> {
            if (conn.getUserId() == userId
                    && packageName.equals(conn.getPackageName())
                    && !conn.isConnected()
                    && !isConnectionValid(conn)) {
                logConnection(conn, "REMOVING", reasonForLog);
                conn.unbind();
                return true;
            }
            return false;
        });
    }

    private static void logConnection(AppServiceConnection conn, String action,
            String reasonForLog) {
        if (DEBUG) {
            Slogf.d(TAG, "%s: u%d %s %s connection %s for %s",
                    conn.getFinder().getAppDescription(),
                    conn.getUserId(),
                    conn.getPackageName(),
                    action,
                    conn.getComponentName(),
                    reasonForLog);
        }
    }

    private boolean isConnectionValid(@Nullable AppServiceConnection connection) {
        if (connection == null) {
            return false;
        }
        final ServiceInfo service =
                connection.getFinder().findService(connection.getUserId(), mIPackageManager,
                        mConstants, connection.getPackageName());
        return service != null &&
                connection.getComponentName().equals(service.getComponentName());
    }

    @Override
    public void dump(FileDescriptor fd, PrintWriter pw, String[] args) {
        if (!DumpUtils.checkDumpPermission(mContext, TAG, pw)) return;

        if (args.length > 0 && "-s".equals(args[0])) {
            dumpSimple(pw);
            return;
        }

        synchronized (getLockObject()) {
            mConstants.dump("  ", pw);

            pw.println();
            pw.print("  Running users:");
            for (int i = 0; i < mRunningUsers.size(); i++) {
                if (mRunningUsers.valueAt(i)) {
                    pw.print(" ");
                    pw.print(mRunningUsers.keyAt(i));
                }
            }

            pw.println();
            pw.println("  Connections:");
            for (int i = 0; i < mConnections.size(); i++) {
                final AppServiceConnection conn = mConnections.get(i);
                pw.print("    App type: ");
                pw.print(conn.getFinder().getAppDescription());
                pw.println();

                conn.dump("      ", pw);
            }
            if (mConnections.size() == 0) {
                pw.println("    None:");
            }

            pw.println();
            pw.println("  Finders:");
            forAllAppsLocked((app) -> app.dump("    ", pw));
        }
    }

    /**
     * Print simple output for CTS.
     */
    private void dumpSimple(PrintWriter pw) {
        synchronized (getLockObject()) {
            for (int i = 0; i < mConnections.size(); i++) {
                final AppServiceConnection conn = mConnections.get(i);

                pw.print("conn,");
                pw.print(conn.getFinder().getAppDescription());
                pw.print(",");
                pw.print(conn.getUserId());
                pw.print(",");
                pw.print(conn.getComponentName().getPackageName());
                pw.print(",");
                pw.print(conn.getComponentName().getClassName());
                pw.print(",");
                pw.print(conn.isBound() ? "bound" : "not-bound");
                pw.print(",");
                pw.print(conn.isConnected() ? "connected" : "not-connected");
                pw.print(",#con=");
                pw.print(conn.getNumConnected());
                pw.print(",#dis=");
                pw.print(conn.getNumDisconnected());
                pw.print(",#died=");
                pw.print(conn.getNumBindingDied());
                pw.print(",backoff=");
                pw.print(conn.getNextBackoffMs());
                pw.println();
            }
            forAllAppsLocked((app) -> app.dumpSimple(pw));
        }
    }
}
