/*
 * Copyright (C) 2019 The Android Open Source Project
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
package android.net;

import static android.content.pm.PackageManager.PERMISSION_GRANTED;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.DropBoxManager;
import android.os.Environment;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Process;
import android.os.SystemClock;
import android.os.UserHandle;
import android.provider.DeviceConfig;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.util.ArraySet;
import android.util.Log;
import android.util.Slog;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;

/**
 * Class used to communicate to the various networking mainline modules running in the network stack
 * process from {@link com.android.server.SystemServer}.
 * @hide
 */
public class ConnectivityModuleConnector {
    private static final String TAG = ConnectivityModuleConnector.class.getSimpleName();
    private static final String IN_PROCESS_SUFFIX = ".InProcess";

    private static final String PREFS_FILE = "ConnectivityModuleConnector.xml";
    private static final String PREF_KEY_LAST_CRASH_TIME = "lastcrash_time";
    private static final String CONFIG_MIN_CRASH_INTERVAL_MS = "min_crash_interval";
    private static final String CONFIG_ALWAYS_RATELIMIT_NETWORKSTACK_CRASH =
            "always_ratelimit_networkstack_crash";

    // Even if the network stack is lost, do not crash the system more often than this.
    // Connectivity would be broken, but if the user needs the device for something urgent
    // (like calling emergency services) we should not bootloop the device.
    // This is the default value: the actual value can be adjusted via device config.
    private static final long DEFAULT_MIN_CRASH_INTERVAL_MS = 6 * DateUtils.HOUR_IN_MILLIS;
    private static final long DROPBOX_SEARCH_WINDOW_MS = 5000L;
    private static final String TAG_SYSTEM_APP_CRASH = "system_app_crash";
    private static final String TAG_SYSTEM_TOMBSTONE = "SYSTEM_TOMBSTONE";
    private static final int DROPBOX_SEARCH_HORIZON = 8192;

    private static ConnectivityModuleConnector sInstance;

    private Context mContext;
    @GuardedBy("mHealthListeners")
    private final ArraySet<ConnectivityModuleHealthListener> mHealthListeners = new ArraySet<>();
    @NonNull
    private final Dependencies mDeps;

    private ConnectivityModuleConnector() {
        this(new DependenciesImpl());
    }

    @VisibleForTesting
    public ConnectivityModuleConnector(@NonNull Dependencies deps) {
        mDeps = deps;
    }

    /**
     * Get the {@link ConnectivityModuleConnector} singleton instance.
     */
    public static synchronized ConnectivityModuleConnector getInstance() {
        if (sInstance == null) {
            sInstance = new ConnectivityModuleConnector();
        }
        return sInstance;
    }

    /**
     * Initialize the network stack connector. Should be called only once on device startup, before
     * any client attempts to use the network stack.
     */
    public void init(Context context) {
        log("Network stack init");
        mContext = context;
    }

    /**
     * Callback interface for severe failures of the NetworkStack.
     *
     * <p>Useful for health monitors such as PackageWatchdog.
     */
    public interface ConnectivityModuleHealthListener {
        /**
         * Called when there is a severe failure of the network stack.
         * @param packageName Package name of the network stack.
         */
        void onNetworkStackFailure(@NonNull String packageName);
    }

    /**
     * Callback invoked by the connector once the connection to the corresponding module is
     * established.
     */
    public interface ModuleServiceCallback {
        /**
         * Invoked when the corresponding service has connected.
         *
         * @param iBinder Binder object for the service.
         */
        void onModuleServiceConnected(@NonNull IBinder iBinder);
    }

    /**
     * Interface used to determine the intent to use to bind to the module. Useful for testing.
     */
    @VisibleForTesting
    public interface Dependencies {
        /**
         * Determine the intent to use to bind to the module.
         * @return null if the intent could not be resolved, the intent otherwise.
         */
        @Nullable
        Intent getModuleServiceIntent(
                @NonNull PackageManager pm, @NonNull String serviceIntentBaseAction,
                @NonNull String servicePermissionName, boolean inSystemProcess);
        /**
         * Get current time in milliseconds.
         */
        default long currentTimeMillis() {
            return System.currentTimeMillis();
        }
    }

    private static class DependenciesImpl implements Dependencies {
        @Nullable
        @Override
        public Intent getModuleServiceIntent(
                @NonNull PackageManager pm, @NonNull String serviceIntentBaseAction,
                @NonNull String servicePermissionName, boolean inSystemProcess) {
            final Intent intent =
                    new Intent(inSystemProcess
                            ? serviceIntentBaseAction + IN_PROCESS_SUFFIX
                            : serviceIntentBaseAction);
            final ComponentName comp = intent.resolveSystemService(pm, 0);
            if (comp == null) {
                return null;
            }
            intent.setComponent(comp);

            final int uid;
            try {
                uid = pm.getPackageUidAsUser(comp.getPackageName(), UserHandle.USER_SYSTEM);
            } catch (PackageManager.NameNotFoundException e) {
                throw new SecurityException(
                        "Could not check network stack UID; package not found.", e);
            }

            final int expectedUid =
                    inSystemProcess ? Process.SYSTEM_UID : Process.NETWORK_STACK_UID;
            if (uid != expectedUid) {
                throw new SecurityException("Invalid network stack UID: " + uid);
            }

            if (!inSystemProcess) {
                checkModuleServicePermission(pm, comp, servicePermissionName);
            }

            return intent;
        }
    }


    /**
     * Add a {@link ConnectivityModuleHealthListener} to listen to network stack health events.
     */
    public void registerHealthListener(@NonNull ConnectivityModuleHealthListener listener) {
        synchronized (mHealthListeners) {
            mHealthListeners.add(listener);
        }
    }

    /**
     * Start a module running in the network stack or system_server process. Should be called only
     * once for each module per device startup.
     *
     * <p>This method will start a networking module either in the network stack
     * process, or inside the system server on devices that do not support the corresponding
     * mainline network . The corresponding networking module service's binder
     * object will then be delivered asynchronously via the provided {@link ModuleServiceCallback}.
     *
     * @param serviceIntentBaseAction Base action to use for constructing the intent needed to
     *                                bind to the corresponding module.
     * @param servicePermissionName Permission to be held by the corresponding module.
     */
    public void startModuleService(
            @NonNull String serviceIntentBaseAction,
            @NonNull String servicePermissionName,
            @NonNull ModuleServiceCallback callback) {
        log("Starting networking module " + serviceIntentBaseAction);

        final PackageManager pm = mContext.getPackageManager();

        // Try to bind in-process if the device was shipped with an in-process version
        Intent intent = mDeps.getModuleServiceIntent(pm, serviceIntentBaseAction,
                servicePermissionName, true /* inSystemProcess */);

        // Otherwise use the updatable module version
        if (intent == null) {
            intent = mDeps.getModuleServiceIntent(pm, serviceIntentBaseAction,
                    servicePermissionName, false /* inSystemProcess */);
            log("Starting networking module in network_stack process");
        } else {
            log("Starting networking module in system_server process");
        }

        if (intent == null) {
            maybeCrashWithTerribleFailure("Could not resolve the networking module", null);
            return;
        }

        final String packageName = intent.getComponent().getPackageName();

        // Start the network stack. The service will be added to the service manager by the
        // corresponding client in ModuleServiceCallback.onModuleServiceConnected().
        if (!mContext.bindServiceAsUser(
                intent, new ModuleServiceConnection(packageName, callback),
                Context.BIND_AUTO_CREATE | Context.BIND_IMPORTANT, UserHandle.SYSTEM)) {
            maybeCrashWithTerribleFailure(
                    "Could not bind to networking module in-process, or in app with "
                            + intent, packageName);
            return;
        }

        log("Networking module service start requested");
    }

    private class ModuleServiceConnection implements ServiceConnection {
        @NonNull
        private final String mPackageName;
        @NonNull
        private final ModuleServiceCallback mModuleServiceCallback;
        private long mConnectedElapsedRealtime = -1L;

        private ModuleServiceConnection(
                @NonNull String packageName,
                @NonNull ModuleServiceCallback moduleCallback) {
            mPackageName = packageName;
            mModuleServiceCallback = moduleCallback;
        }

        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            logi("Networking module service connected");
            mConnectedElapsedRealtime = SystemClock.elapsedRealtime();
            mModuleServiceCallback.onModuleServiceConnected(service);
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            // onServiceDisconnected is not being called on device shutdown, so this method being
            // called always indicates a bad state for the system server.
            // This code path is only run by the system server: only the system server binds
            // to the NetworkStack as a service. Other processes get the NetworkStack from
            // the ServiceManager.
            final Looper looper = Looper.myLooper();
            if (looper == null) {
                maybeCrashWithTerribleFailure(/* crashDetails= */"", mPackageName);
                return;
            }

            final CrashHandler handler = new CrashHandler(looper, mPackageName,
                    mConnectedElapsedRealtime);
            handler.sendMessage(handler.obtainMessage(CrashHandler.MSG_HANDLE_CRASH));
        }
    }

    private static void checkModuleServicePermission(
            @NonNull PackageManager pm, @NonNull ComponentName comp,
            @NonNull String servicePermissionName) {
        final int hasPermission =
                pm.checkPermission(servicePermissionName, comp.getPackageName());
        if (hasPermission != PERMISSION_GRANTED) {
            throw new SecurityException(
                    "Networking module does not have permission " + servicePermissionName);
        }
    }

    /**
     * A handler to collect crash details from ActivityManager and DropboxManager, implementing
     * retries over time as it may take some time for crash details to be available.
     */
    private class CrashHandler extends Handler {
        // ActivityManager may not have crash info immediately, especially if collecting a tombstone
        // Wait for at most 2s for crash info to be available.
        // Testing on cuttlefish showed that Java crashes are generally available in the first loop,
        // possibly because they are written to DropBox immediately by the Java crash handler. But
        // native tombstones take ~100-150ms to be available. A 2s wait (20 polls every 100ms)
        // should be enough and catch most native crashes after 1-2 loops with minimal overhead.
        private static final int GET_EXIT_INFO_RETRIES = 20;
        private static final long GET_EXIT_INFO_RETRY_DELAY_MS = 100L;

        static final int MSG_HANDLE_CRASH = 1;
        private final String mPackageName;
        private final long mConnectedElapsedRealtime;
        private int mNumRemainingRetries = GET_EXIT_INFO_RETRIES;

        CrashHandler(Looper looper, String packageName, long connectedElapsedRealtime) {
            super(looper);
            mPackageName = packageName;
            mConnectedElapsedRealtime = connectedElapsedRealtime;
        }

        @Override
        public void handleMessage(Message msg) {
            final boolean requireDetails = mNumRemainingRetries > 0;
            String exitInfo = getExitInfoSummary(
                    mPackageName, mConnectedElapsedRealtime, requireDetails);

            if (exitInfo == null && mNumRemainingRetries > 0) {
                mNumRemainingRetries--;
                sendMessageDelayed(obtainMessage(MSG_HANDLE_CRASH),
                        GET_EXIT_INFO_RETRY_DELAY_MS);
                return;
            }
            maybeCrashWithTerribleFailure(exitInfo != null ? exitInfo : "", mPackageName);
        }
    }

    private synchronized void maybeCrashWithTerribleFailure(@NonNull String crashDetails,
            @Nullable String packageName) {
        final String message = "Lost network stack. This is not the root cause of "
                + "any issue, it is a side effect of a crash that happened earlier. "
                + (TextUtils.isEmpty(crashDetails) ? "" : crashDetails + "; ")
                + "Earlier logs should point to the actual issue.";
        logWtf(message, null);
        final long now = mDeps.currentTimeMillis();
        final long minCrashIntervalMs = DeviceConfig.getLong(DeviceConfig.NAMESPACE_CONNECTIVITY,
                CONFIG_MIN_CRASH_INTERVAL_MS, DEFAULT_MIN_CRASH_INTERVAL_MS);
        final boolean alwaysRatelimit = DeviceConfig.getBoolean(DeviceConfig.NAMESPACE_CONNECTIVITY,
                CONFIG_ALWAYS_RATELIMIT_NETWORKSTACK_CRASH, false);

        final SharedPreferences prefs = getSharedPreferences();
        final long lastCrashTime = tryGetLastCrashTime(prefs);

        // Only crash if (if known) enough time passed since the last crash.
        // time and lastCrashTime may be unreliable if devices have incorrect clock time, but they
        // are only used as a best-effort to avoid crashloops. When crashing the last crash time is
        // overwritten, so unless the clock is consistently jumping back-and-forth the next boot
        // will not crash again. If the clock is consistently at the same time during boot, we may
        // always skip crashing, which is not a big problem either, although it leaves the device in
        // a bad state until another component crashes or the user reboots.
        // - If lastCrashTime is incorrectly more or much less than the current time, crash.
        // - If current time is during the next few hours after last crash time, don't crash.
        //   Considering that this only matters if last boot was some time ago, it's likely that
        //   time will be set correctly. Otherwise, not crashing is not a big problem anyway. Being
        //   in this last state would also not last for long since the window is only a few hours.
        //
        // In practice when the system does not crash here, other components that depend on the
        // network stack process often end up crashing anyway, as they do not support re-syncing
        // state with a restarted network stack process.
        final boolean alwaysCrash = Build.IS_DEBUGGABLE && !alwaysRatelimit;
        final boolean haveLastCrashTime = (lastCrashTime != 0) && (lastCrashTime < now);
        final boolean haveKnownRecentCrash =
                haveLastCrashTime && (now < lastCrashTime + minCrashIntervalMs);
        if (alwaysCrash || !haveKnownRecentCrash) {
            // The system is not bound to its network stack (for example due to a crash in the
            // network stack process): better crash rather than stay in a bad state where all
            // networking is broken.
            // Using device-encrypted SharedPreferences as DeviceConfig does not have a synchronous
            // API to persist settings before a crash.
            tryWriteLastCrashTime(prefs, now);
            throw new IllegalStateException(message);
        }

        // Here the system crashed recently already. Inform listeners that something is
        // definitely wrong.
        if (packageName != null) {
            final ArraySet<ConnectivityModuleHealthListener> listeners;
            synchronized (mHealthListeners) {
                listeners = new ArraySet<>(mHealthListeners);
            }
            for (ConnectivityModuleHealthListener listener : listeners) {
                listener.onNetworkStackFailure(packageName);
            }
        }
    }

    @Nullable
    private SharedPreferences getSharedPreferences() {
        try {
            final File prefsFile = new File(
                    Environment.getDataSystemDeDirectory(UserHandle.USER_SYSTEM), PREFS_FILE);
            return mContext.createDeviceProtectedStorageContext()
                    .getSharedPreferences(prefsFile, Context.MODE_PRIVATE);
        } catch (Throwable e) {
            logWtf("Error loading shared preferences", e);
            return null;
        }
    }

    private long tryGetLastCrashTime(@Nullable SharedPreferences prefs) {
        if (prefs == null) return 0L;
        try {
            return prefs.getLong(PREF_KEY_LAST_CRASH_TIME, 0L);
        } catch (Throwable e) {
            logWtf("Error getting last crash time", e);
            return 0L;
        }
    }

    private void tryWriteLastCrashTime(@Nullable SharedPreferences prefs, long value) {
        if (prefs == null) return;
        try {
            prefs.edit().putLong(PREF_KEY_LAST_CRASH_TIME, value).commit();
        } catch (Throwable e) {
            logWtf("Error writing last crash time", e);
        }
    }

    private void log(@NonNull String message) {
        Log.d(TAG, message);
    }

    private void logWtf(@NonNull String message, @Nullable Throwable e) {
        Slog.wtf(TAG, message, e);
        Log.e(TAG, message, e);
    }

    private void loge(@NonNull String message, @Nullable Throwable e) {
        Log.e(TAG, message, e);
    }

    private void logi(@NonNull String message) {
        Log.i(TAG, message);
    }

    @Nullable
    private String getExitInfoSummary(@NonNull String packageName, long connectedElapsedRealtime,
            boolean requireDetails) {
        final ActivityManager am = mContext.getSystemService(ActivityManager.class);
        if (am == null) {
            return "AM_NULL";
        }

        final long connectedDuration = SystemClock.elapsedRealtime() - connectedElapsedRealtime;
        final long connectedTimestamp = mDeps.currentTimeMillis() - connectedDuration;
        final List<ApplicationExitInfo> exitInfos =
                am.getHistoricalProcessExitReasons(packageName, 0 /* pid */, 1 /* maxNum */);
        if (exitInfos == null || exitInfos.isEmpty()
                || exitInfos.get(0).getTimestamp() < connectedTimestamp) {
            // No exit info yet, keep polling
            return null;
        }

        final ApplicationExitInfo exitInfo = exitInfos.get(0);
        if (!requireDetails) {
            return formatExitInfoSummary(exitInfo, packageName, null /* details */);
        }

        final int reason = exitInfo.getReason();
        final String tag;
        switch (reason) {
            case ApplicationExitInfo.REASON_CRASH -> {
                tag = TAG_SYSTEM_APP_CRASH;
            }
            case ApplicationExitInfo.REASON_CRASH_NATIVE,
                    ApplicationExitInfo.REASON_SIGNALED -> {
                tag = TAG_SYSTEM_TOMBSTONE;
            }
            case ApplicationExitInfo.REASON_UNKNOWN -> {
                // Reason might transition to CRASH or SIGNALED later. Keep polling.
                return null;
            }
            default -> {
                return formatExitInfoSummary(exitInfo, packageName, null /* details */);
            }
        }

        final String details = getCrashDetailsFromDropBox(
                exitInfo.getTimestamp(), tag, exitInfo.getPid());
        if (details == null) {
            // Dropbox entry is not ready yet. Return null to keep polling.
            return null;
        }
        return formatExitInfoSummary(exitInfo, packageName, details);
    }

    @NonNull
    private String formatExitInfoSummary(@NonNull ApplicationExitInfo targetInfo,
            @NonNull String packageName, @Nullable String details) {
        final StringBuilder sb = new StringBuilder();
        sb.append(packageName).append(" crashed with reason ")
                .append(ApplicationExitInfo.reasonCodeToString(targetInfo.getReason()));
        if (!TextUtils.isEmpty(targetInfo.getDescription())) {
            sb.append(", Description: ").append(targetInfo.getDescription());
        }
        if (targetInfo.getReason() == ApplicationExitInfo.REASON_ANR) {
            final ApplicationExitInfo.AnrInfo anrInfo = targetInfo.getAnrInfo();
            if (anrInfo != null) {
                sb.append(", ANR Type: ").append(anrInfo.getAnrType());
            }
        }
        if (!TextUtils.isEmpty(details)) {
            sb.append(", Details: ").append(details);
        }
        return sb.toString();
    }

    @Nullable
    private String getCrashDetailsFromDropBox(long timestamp, @NonNull String tag, int pid) {
        final DropBoxManager dbox = mContext.getSystemService(DropBoxManager.class);
        if (dbox == null) {
            return null;
        }

        final boolean isTombstone = TAG_SYSTEM_TOMBSTONE.equals(tag);
        final String strPid = Integer.toString(pid);
        long searchStart = timestamp - DROPBOX_SEARCH_WINDOW_MS;
        while (true) {
            DropBoxManager.Entry entry = getNextDropboxEntry(dbox, tag, searchStart);
            if (entry == null) {
                break;
            }
            searchStart = entry.getTimeMillis();
            try {
                final InputStream is = entry.getInputStream();
                if (is == null) {
                    continue;
                }
                final Scanner scanner = new Scanner(is);
                // Java crashes have "PID: 15667", native tombstones have "pid: 15667"
                // Use a multiline case-insensitive regex (?mi) to find the PID line
                final String pidMatch = scanner.findWithinHorizon("(?mi)^pid: *(\\d+)\\b",
                        DROPBOX_SEARCH_HORIZON);
                if (pidMatch == null) {
                    continue;
                }
                if (!strPid.equals(scanner.match().group(1))) {
                    continue;
                }
                if (isTombstone) {
                    return parseNativeCrash(scanner);
                } else {
                    return parseJavaCrash(scanner);
                }
            } catch (IOException | NumberFormatException e) {
                Log.e(TAG, "Error reading dropbox entry", e);
            } finally {
                entry.close();
            }
        }
        return null;
    }

    @SuppressWarnings("AndroidFrameworkRequiresPermission") // system_server has all permissions
    @NonNull
    private DropBoxManager.Entry getNextDropboxEntry(
            @NonNull DropBoxManager dbox, @NonNull String tag, long searchStart) {
        return dbox.getNextEntry(tag, searchStart);
    }

    @Nullable
    private String parseJavaCrash(@NonNull Scanner scanner) {
        /*
         * Example crash:
         * 2026-06-24 05:41:19 system_app_crash (text, 989 bytes)
         * SystemUptimeMs: 4307246
         * Process: com.android.networkstack.process
         * PID: 15667
         * UID: 1073
         * [...]
         * Crash-Handler: com.android.internal.os.RuntimeInit$KillApplicationHandler
         * Loading-Progress: 1.0
         * Dropped-Count: 0
         *
         * java.lang.RuntimeException: Intentional NetworkStack crash
         *     at com.android.server.NetworkStackServiceNetworkStackConnectorShellCmd...
         *     at com.android.server.NetworkStackServiceNetworkStackConnectorShellCmd...
         */
        // Skip remaining headers (advance past the first double newline)
        if (scanner.findWithinHorizon("\n\n", DROPBOX_SEARCH_HORIZON) == null) {
            return null;
        }

        // Read exception + up to 3 frames
        final int stacktraceLength = 4;
        final List<String> crashLines = new ArrayList<>(stacktraceLength);
        while (scanner.hasNextLine() && crashLines.size() < stacktraceLength) {
            crashLines.add(scanner.nextLine().trim());
        }
        return crashLines.isEmpty() ? "Stacktrace not found" : TextUtils.join("; ", crashLines);
    }

    @Nullable
    private String parseNativeCrash(@NonNull Scanner scanner) {
        /*
         * Example crash:
         * *** *** *** *** *** *** *** *** *** *** *** *** *** *** *** ***
         * Build fingerprint: [...]
         * [...]
         * Cmdline: com.android.networkstack.process
         * pid: 21805, ppid: 21350, tid: 22526, name: Thread-2
         *   >>> com.android.networkstack.process <<<
         * uid: 1073
         * signal 11 (SIGSEGV), code 1 (SEGV_MAPERR), fault addr 0x0000000000000000 (write)
         * Cause: null pointer dereference
         *
         * [...]
         *
         * 13 total frames
         * backtrace:
         *     #00 pc 0000000000005190  /system/priv-app/NetworkStack/NetworkStack.apk!lib[...]
         * [...]
         */
        final String signalMatch = scanner.findWithinHorizon("(?m)^signal[^\n]*",
                DROPBOX_SEARCH_HORIZON);
        final String abortMatch = scanner.findWithinHorizon("(?m)^Abort message:[^\n]*",
                DROPBOX_SEARCH_HORIZON);

        final StringBuilder sb = new StringBuilder();
        if (signalMatch != null) {
            sb.append(signalMatch.trim()).append("; ");
        }
        if (abortMatch != null) {
            sb.append(abortMatch.trim());
        }
        return sb.length() == 0 ? "Signal / abort message not found" : sb.toString();
    }
}
