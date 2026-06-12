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

package com.android.server.am;

import static android.os.Process.INVALID_PID;
import static android.os.Process.INVALID_UID;
import static android.os.Process.FIRST_APPLICATION_UID;
import static android.text.TextUtils.formatSimple;

import static com.android.internal.util.Preconditions.checkArgument;
import static com.android.internal.util.Preconditions.checkNotNull;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.ActivityManager;
import android.app.ActivityManager.ProcessState;
import android.app.ActivityManagerInternal;
import android.app.ApplicationExitInfo;
import android.app.UidObserver;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Message;
import android.os.Process;
import android.os.ProfilingServiceHelper;
import android.os.ProfilingTrigger;
import android.os.RemoteException;
import android.provider.DeviceConfig;
import android.util.IndentingPrintWriter;
import android.util.Slog;
import android.util.SparseArray;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.os.BackgroundThread;
import com.android.internal.util.FrameworkStatsLog;
import com.android.internal.util.MemInfoReader;
import com.android.server.LocalServices;
import com.android.server.am.memorylimiter.config.LimitSet;
import com.android.server.am.memorylimiter.config.MemoryLimiterConfig;
import com.android.server.am.memorylimiter.config.XmlParser;
import com.android.tools.r8.keepanno.annotations.UsedByNative;

import org.xmlpull.v1.XmlPullParserException;

import java.io.BufferedInputStream;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import javax.xml.datatype.DatatypeConfigurationException;

/**
 * This class monitors the amount of memory used by application processes.  Debug data is
 * collected if a process exceeds its limits, and the process may be killed.  The limits (and
 * action) vary by process category.  The java class sends process information into the native
 * layer where the limits are applied.  The native layer notifies the java layer when limits are
 * exceeded.
 *
 * An instance allocates native resources that are only released when the instance is closed.  This
 * behavior supports testing.  In production use, the instance attached to ActivityManagerService
 * lasts until the process exits, which releases all native resources back to the kernel.
 *
 * This class is not thread-safe.  Production code should call APIs while holding the AMS lock.
 * Test code may be single-threaded or must include its own lock.
 */
class MemoryLimiter implements AutoCloseable {
    // The standard logcat tag for this module.
    private static final String TAG = "MemoryLimiter";

    // The limits that this feature monitors.
    // LINT.IfChange(limitTypes)
    // A limit has been breached but which limit is unknown.
    static final int LIMIT_TYPE_UNKNOWN = 0;
    // The memory.high limit has been breached.
    static final int LIMIT_TYPE_MEMORY = 1;
    // The memory.swap.high limit has been breached.
    static final int LIMIT_TYPE_SWAP = 2;
    // The sum of anon+swap has breached its threshold.
    static final int LIMIT_TYPE_ANON_SWAP = 3;
    // LINT.ThenChange(/services/core/jni/com_android_server_am_MemoryLimiter.cpp:limitTypes)

    // Well-known memory limits.
    // LINT.IfChange(limitSpecials)
    static final long LIMIT_IS_DISABLED = -1L;         // Disable the limit (set to max in native).
    static final long LIMIT_IS_IGNORED = -2L;          // Ignore (do not apply to the native layer).
    // LINT.ThenChange(/services/core/jni/com_android_server_am_MemoryLimiter.cpp:limitSpecials)

    // A discriminated value to mean "all UIDs".  It does not overlay INVALID_UID or any legal
    // UID.
    static final int ALL_UIDS = -2;

    // The delay between receiving an anon+swap event and killing the process.  Units are
    // milliseconds.  The value is 30s.
    static final long KILL_DELAY_MS = 30 * 1000;

    // Two convenient constants.
    private static final long MB = 1024L * 1024;
    private static final long GB = 1024L * MB;

    /**
     * A convenience function that maps limit types to strings.
     */
    static String limitTypeToString(int type) {
        return switch (type) {
            case LIMIT_TYPE_UNKNOWN -> "unknown";
            case LIMIT_TYPE_MEMORY -> "memory.high";
            case LIMIT_TYPE_SWAP -> "memory.swap.high";
            case LIMIT_TYPE_ANON_SWAP -> "anon+swap";
            default -> "unexpected";
        };
    }

    /**
     * A convenience function that maps a limit type to a statsd enum.
     * TODO(495781806) Update the atom types for swap and anon+swap.
     */
    static int limitTypeToAtom(int type) {
        return switch (type) {
            case LIMIT_TYPE_UNKNOWN ->
                    FrameworkStatsLog.MEMORY_LIMITER_OVER_LIMIT_EVENT__TYPE__UNKNOWN;
            case LIMIT_TYPE_MEMORY ->
                    FrameworkStatsLog.MEMORY_LIMITER_OVER_LIMIT_EVENT__TYPE__LIMIT_TYPE_HIGH;
            case LIMIT_TYPE_SWAP ->
                    FrameworkStatsLog.MEMORY_LIMITER_OVER_LIMIT_EVENT__TYPE__LIMIT_TYPE_SWAP;
            case LIMIT_TYPE_ANON_SWAP ->
                    FrameworkStatsLog.MEMORY_LIMITER_OVER_LIMIT_EVENT__TYPE__LIMIT_TYPE_ANON_SWAP;
            default ->
                    FrameworkStatsLog.MEMORY_LIMITER_OVER_LIMIT_EVENT__TYPE__UNKNOWN;
        };
    }

    /*
     * A configuration object.  The object contains the limiter's configuration parameters:
     * memory assigned to the visible and notVisible proc states and swap assigned to visible and
     * notVisible proc states.  The values are in bytes.
      */
    @VisibleForTesting
    record Configuration(long memVisible, long memNotVisible,
            long swapVisible, long swapNotVisible) {}

    /**
     * A default configuration that can be used to test the MemoryLimiter behavior.  It can be
     * used on systems with 8G or more of RAM but should not be used in production code without
     * further review.  This sets memVisible=4G, memNotVisible=2G, swapVisible=2G, and
     * swapNotVisible=2G.
     */
    @VisibleForTesting
    static final Configuration sDefaultConfig =
            new Configuration(GB * 4, GB * 2, GB * 2, GB * 2);

    /**
     * The location of the required configuration file.
     */
    static final String CONFIG_PATH = "/vendor/etc/memory-limiter-config.xml";

    /**
     * This is a single set of limits to be applied to a process simultaneously.  memHigh is
     * applied to memory.high and swapHigh is applied to memory.swap.max.  There values have units
     * of bytes and must be non-negative, except for two distinguished values:
     *   LIMIT_IS_DISABLED indicates that the associated limit is turned off in the kernel.
     *      Technically, it means the cgroup limit is set to "max".
     *   LIMIT_IS_IGNORED indicates that the Java layer should skip programming the cgroup limit.
     *
     * Limits can be evaluated for containment.  If A contains B then any process that honors the
     * B limits implicitly honors the A limits.  For the purpose of evaluating containment,
     * LIMIT_IS_IGNORED is contained only by another LIMIT_IS_IGNORED.
     */
    @VisibleForTesting
    record Limits(long memHigh, long swapHigh) {

        Limits(long memHigh, long swapHigh) {
            checkArgument(memHigh >= LIMIT_IS_IGNORED, "Invalid memHigh %d", memHigh);
            checkArgument(swapHigh >= LIMIT_IS_IGNORED, "Invalid swapHigh %d", swapHigh);
            this.memHigh = memHigh;
            this.swapHigh = swapHigh;
        }

        // Return true if the limit value A contains the limit value B.  A contains B if A is
        // equal to B (this is approximately greater-than-or-equal).  Note that LIMIT_IS_DISABLED
        // is "maximum", and contains all possible values.
        static boolean contains(long a, long b) {
            if (a == LIMIT_IS_IGNORED || b == LIMIT_IS_IGNORED) {
                return a == b;
            }
            return a == LIMIT_IS_DISABLED || (b != LIMIT_IS_DISABLED && a >=  b);
        }

        // Return true if "this" contains the right hand side.  Note that this function cannot be
        // used for ordering.  It is possible for both A.contains(B) and B.contains(A) to be
        // true, as well as both A.contains(B) and B.contains(A) to both false.
        boolean contains(@NonNull Limits rhs) {
            return contains(memHigh, rhs.memHigh) && contains(swapHigh, rhs.swapHigh);
        }

        // Return a string value for a single limit.  Numeric limits are converted to MB.
        static String limStr(long limit) {
            if (limit == LIMIT_IS_DISABLED) {
                return "max";
            } else if (limit == LIMIT_IS_IGNORED) {
                return "ign";
            } else {
                return formatSimple("%dMB", limit / MB);
            }
        }

        @Override
        public String toString() {
            return formatSimple("memHigh=%s swapHigh=%s", limStr(memHigh), limStr(swapHigh));
        }
    }

    /**
     * A ProcessLimits maps limits to proc states. The object is created with the limits for
     * visible and non-visible proc states.  ProcessLimits have a contains relationship (like that
     * for Limits).  ProcessLimits A contains ProcessLimits B if every Limits in A contains the
     * corresponding element in B.
     */
    record ProcessLimits(Limits mVisible, Limits mNotVisible) {
        // Three well-known limits that are shared by all limit sets.
        static final Limits sIgnored = new Limits(LIMIT_IS_IGNORED, LIMIT_IS_IGNORED);
        static final Limits sUnlimited = new Limits(LIMIT_IS_DISABLED, LIMIT_IS_DISABLED);
        static final Limits sCached = new Limits(LIMIT_IS_IGNORED, LIMIT_IS_DISABLED);

        // A convenience declaration for "no limits at all"
        static final ProcessLimits sDisabled = new ProcessLimits(sUnlimited, sUnlimited);

        ProcessLimits(@NonNull Limits mVisible, @NonNull Limits mNotVisible) {
            checkNotNull(mVisible);
            checkNotNull(mNotVisible);
            this.mVisible = mVisible;
            this.mNotVisible = mNotVisible;
        }

        @NonNull
        Limits limitForProcState(@ProcessState int state) {
            return switch (state) {
                case ActivityManager.PROCESS_STATE_UNKNOWN -> sIgnored;
                case ActivityManager.PROCESS_STATE_PERSISTENT -> sUnlimited;
                case ActivityManager.PROCESS_STATE_PERSISTENT_UI -> sUnlimited;
                case ActivityManager.PROCESS_STATE_TOP -> mVisible;
                case ActivityManager.PROCESS_STATE_BOUND_TOP -> mVisible;
                case ActivityManager.PROCESS_STATE_FOREGROUND_SERVICE -> mNotVisible;
                case ActivityManager.PROCESS_STATE_BOUND_FOREGROUND_SERVICE -> mNotVisible;
                case ActivityManager.PROCESS_STATE_IMPORTANT_FOREGROUND -> mVisible;
                case ActivityManager.PROCESS_STATE_IMPORTANT_BACKGROUND -> mNotVisible;
                case ActivityManager.PROCESS_STATE_TRANSIENT_BACKGROUND -> mNotVisible;
                case ActivityManager.PROCESS_STATE_BACKUP -> mNotVisible;
                case ActivityManager.PROCESS_STATE_SERVICE -> mNotVisible;
                case ActivityManager.PROCESS_STATE_RECEIVER -> mNotVisible;
                case ActivityManager.PROCESS_STATE_TOP_SLEEPING -> mVisible;
                case ActivityManager.PROCESS_STATE_HEAVY_WEIGHT -> mNotVisible;
                case ActivityManager.PROCESS_STATE_HOME -> mNotVisible;
                case ActivityManager.PROCESS_STATE_LAST_ACTIVITY -> mNotVisible;
                case ActivityManager.PROCESS_STATE_CACHED_ACTIVITY -> sCached;
                case ActivityManager.PROCESS_STATE_CACHED_ACTIVITY_CLIENT -> sCached;
                case ActivityManager.PROCESS_STATE_CACHED_RECENT -> sCached;
                case ActivityManager.PROCESS_STATE_CACHED_EMPTY -> sCached;
                case ActivityManager.PROCESS_STATE_NONEXISTENT -> sIgnored;
                default -> {
                    throw new IllegalArgumentException("Process state "
                            + state + " is not covered");
                }
            };
        }

        // Return true if this object wholly contains the right hand side.  This is true if every
        // element contains the corresponding element from the right hand side.
        boolean contains(@NonNull ProcessLimits rhs) {
            return mVisible.contains(rhs.mVisible) && mNotVisible.contains(rhs.mNotVisible);
        }

        @Override
        public String toString() {
            final String b =
                    "visibleMem=%dMB visibleSwap=%dMB notVisibleMem=%dMB notVisibleSwap=%dMB";
            return formatSimple("visible=[%s] notVisible=[%s]",
                    mVisible.toString(), mNotVisible.toString());
        }
    }

    /**
     * The per-process interface to the MemoryLimiter.
     */
    interface Limiter {
        void setUid(int uid, @Nullable String pkg);
        void setPid(int pid);
        void onProcStateUpdated(@ProcessState int newState);
        void setManualLimit(long limitMb);
    }

    /**
     * A controller specializes the behavior of an individual MemoryLimiter.
     */
    @UsedByNative
    interface Controller extends AutoCloseable {
         /**
         * Returns true if this controller is enabled and actively managing memory limits.  This
         * can be overridden in test implementations to force the controller to be enabled or
         * disabled, regardless of the feature flag.
         */
        boolean isEnabled();

        // Execute boot-time initialization.
        void onSystemReady();

        // The pid or uid of the object has changed.  Push the update to the native layer.
        void setPidUid(int pid, int uid);

        // The process limit has changed.  Push the update to the native layer.
        void setLimit(int pid, int uid, Limits limit);

        // Block or unblock the limiter from monitoring/configuring the UID.
        void ignoreUid(int uid, boolean ignore);

        // The controller status, for debug and reports.
        void dump(PrintWriter pw);

        // Return a new Limiter for this controller.
        Limiter newLimiter();
    }

    /**
     * The controller for the disabled state is a bunch of no-ops.
     */
    static class ControllerDisabled implements Controller {
        @Override
        public boolean isEnabled() {
            return false;
        }

        @Override
        public void onSystemReady() {
        }

        @Override
        public void setPidUid(int pid, int uid) {
        }

        @Override
        public void setLimit(int pid, int uid, Limits limit) {
        }

        @Override
        public void ignoreUid(int uid, boolean ignore) {
        }

        @Override
        public void close() {
        }

        @Override
        public void dump(PrintWriter pw) {
            pw.println("disabled");
        }

        // The Limiter when the feature is disabled does nothing.
        class LimiterDisabled implements Limiter {
            @Override
            public void setUid(int uid, @Nullable String pkg) {
            }

            @Override
            public void setPid(int pid) {
            }

            @Override
            public void onProcStateUpdated(@ProcessState int newState) {
            }

            @Override
            public void setManualLimit(long limitMb) {
            }
        }

        @Override
        public Limiter newLimiter() {
            return new LimiterDisabled();
        }
    }

    /**
     * An Injector class for ControllerEnabled.  This class allows test code to override the
     * default behavior.
     */
    static class Injector {

        @Nullable
        final Context mContext;

        // Create a new Injector.  It is legal to create one with a null Context, for situations
        // where the injector is only needed to sample flags or configuration file values.
        Injector(@Nullable Context context) {
            mContext = context;
        }

        // True if running in test mode.  The default implementation assumes that test mode is
        // false if running under the system UID and true otherwise.
        boolean isTestMode() {
            return Process.myUid() != Process.SYSTEM_UID;
        }

        // The configuration file.
        @NonNull
        String configFile() {
            return CONFIG_PATH;
        }

        // True if memory limits apply at the UID level.  This may be overridden for testing.
        boolean limitUids() {
            return Flags.memoryLimiterUid();
        }

        // The ActivityManagerInternal that supplies the package name for PID.  The reference is
        // not assigned in the constructor because that may occur too early in system startup.
        private final AtomicReference<ActivityManagerInternal> mAm = new AtomicReference<>();

        ActivityManagerInternal getAmi() {
            ActivityManagerInternal result = mAm.get();
            if (result == null) {
                result = LocalServices.getService(ActivityManagerInternal.class);
                mAm.set(result);
            }
            return result;
        }

        // Fetch the package name for a PID.  The default behavior queries ActivityManager.
        @Nullable
        String getPackageNameForPid(int pid) {
            ActivityManagerInternal ami = getAmi();
            return ami != null ? ami.getPackageNameByPid(pid) : null;
        }

        // The PackageManager that supplies the package name for a UID.  The reference is
        // not assigned in the constructor because that may occur too early in system startup.
        private final AtomicReference<PackageManager> mPm = new AtomicReference<>();

        PackageManager getPm() {
            PackageManager result = mPm.get();
            if (result == null) {
                if (mContext != null) {
                    result = mContext.getPackageManager();
                    mPm.set(result);
                }
            }
            return result;
        }

        // Fetch the package name for a UID.  The default behavior queries PackageManager.
        @Nullable
        String getPackageNameForUid(int uid) {
            PackageManager pm = getPm();
            if (pm == null) {
                return null;
            }
            try {
                String[] names = pm.getPackagesForUid(uid);
                if (names == null || names.length < 1) {
                    return null;
                } else {
                    // The name is primarily for reporting and is not critical.
                    return names[0];
                }
            } catch (Exception e) {
                Slog.e(TAG, "getPackagesForUid(" + uid + ") failed: " + e);
                return null;
            }
        }

        // Kill the process, but only if the runtime disable flag is false.
        void killProcess(int pid, int uid, String reason) {
            int exitReason = android.app.Flags.memoryLimiterAppExitinfo()
                              ? ApplicationExitInfo.REASON_MEMORY_LIMITER
                              : ApplicationExitInfo.REASON_OTHER;

            ActivityManagerInternal ami = getAmi();
            if (ami != null) {
                ami.killProcess(pid, exitReason, ApplicationExitInfo.SUBREASON_KILL_PID, reason);
            }
        }

        // Register a UID observer.  The default implementation delegates to ActivityManager.
        void registerUidObserver(UidObserver observer) {
            if (!limitUids()) return;
            // Register for UID process state change and exit events.
            final int flags = ActivityManager.UID_OBSERVER_PROCSTATE
                              | ActivityManager.UID_OBSERVER_GONE;
            try {
                ActivityManager.getService().registerUidObserverForUids(observer,
                        flags, ActivityManager.PROCESS_STATE_UNKNOWN,
                        "android", null /* all uids */);
            } catch (RemoteException e) {
                Slog.e(TAG, "registerUidObserver fails: " + e);
            }
        }

        // Unregister a UID observer.  The default implementation delegates to ActivityManager.
        void unregisterUidObserver(UidObserver observer) {
            if (!limitUids()) return;
            try {
                ActivityManager.getService().unregisterUidObserver(observer);
            } catch (RemoteException e) {
                Slog.e(TAG, "unregisterUidObserver fails: " + e);
            }
        }

        // Report a state change on a UID.  This is only used in test programs, where it must be
        // overridden.  If called in production code, it throws an IllegalStateException.
        void reportStateChange(int mUid, @ProcessState int newState) {
            throw new IllegalStateException("reportStateChange called");
        }
    }

    /**
     * The controller for production use when the flag is enabled.  This uses a message queue to
     * handle process updates, which allows the updates to happen outside the AMS lock.  Since
     * everything happens in the message handler, no locks are required.
     */
    @UsedByNative
    static class ControllerEnabled implements Controller {

        // The Injector to modify behavior.
        @VisibleForTesting
        final Injector mInjector;

        // The configuration for this object.
        private final Configuration mConfiguration;

        // The message queue that distributes calls into the native layer.
        private final Handler mQueue;

        // The opcode to start a process.
        static final int MESSAGE_START = 0;

        // The opcode to configure a process.  The configuration data is in 'obj'.
        static final int MESSAGE_CONFIG = 1;

        // The opcode to ignore a UID.  Whatever is in arg2 (the uid field) is ignored.  Pass a
        // negative value to ignore nothing (since real UIDs are non-negative).
        static final int MESSAGE_IGNORE = 2;

        // The opcode to close the controller.
        static final int MESSAGE_CLOSE = 3;

        // The opcode to kill the pid.
        static final int MESSAGE_KILL = 4;

        // The opcode to complete initialization.
        static final int MESSAGE_INIT = 5;

        // This flag indicates that controller initialization has completed.
        @VisibleForTesting
        volatile boolean mInitialized = false;

        // The DeviceConfig namespace for the runtime flags.
        private static final String DC_NAMESPACE = DeviceConfig.NAMESPACE_ACTIVITY_MANAGER;

        /**
         * The DeviceConfig key to disable memory limiter limits at runtime.  The default is false
         * (limits are enabled).
         */
        @VisibleForTesting
        static final String DISABLE_LIMITS_KEY = "memory_limiter_disable_limits";

        /**
         * The DeviceConfig key to disable killing when limits are exceeded.  The default is false
         * (killing is enabled).
         */
        @VisibleForTesting
        static final String DISABLE_KILL_KEY = "memory_limiter_disable_kill";

        /** The build-time default value for the memory limiter enablement. */
        private static final boolean DISABLE_LIMITS_DEFAULT = false;

        /** The build-time default value for the memory limiter kill behavior. */
        private static final boolean DISABLE_KILL_DEFAULT = false;

        /** The current runtime state of the memory limiter. */
        @VisibleForTesting
        volatile boolean mDisableLimits = DISABLE_LIMITS_DEFAULT;

        /** The current runtime state of the kill behavior. */
        @VisibleForTesting
        volatile boolean mDisableKill = DISABLE_KILL_DEFAULT;

        /** The system limits for system apps. */
        final ProcessLimits mSystemAppLimits;

        /** The system limits for user apps, as defined in the configuration file. */
        final ProcessLimits mUserAppLimits;

        // The ignore list.  The code supports exactly one ignored uid.  The invalid uid never
        // matches a uid, so that value turns off ignoring.  It is set and read by the handler
        // code and read by the dump() method.
        private final AtomicInteger mIgnoredUid = new AtomicInteger(INVALID_UID);

        // The native pointer.  It is set and read by the handler code and read by the dump()
        // method.
        private final AtomicLong mNative = new AtomicLong(0);

        // A list of exempt package names. The list is expected to be very small (0 or 1).  It is
        // written only during system start or during tests.
        @VisibleForTesting
        protected final CopyOnWriteArrayList<String> mExemptList = new CopyOnWriteArrayList<>();

        // A mutex to ensure that the native layer is not closed underneath a call to dump().
        // dump() is the only operation against the native service that is not single-threaded.
        private final Object mDumpLock = new Object();

        // Local UidObserver
        class LimiterUidObserver extends UidObserver {
            private final SparseArray<LimiterEnabled> mLimiters = new SparseArray<>();

            private final AtomicInteger mStarted = new AtomicInteger(0);
            private final AtomicInteger mCurrent = new AtomicInteger(0);

            @Override
            public void onUidGone(int uid, boolean disabled) {
                synchronized (mLimiters) {
                    if (mLimiters.removeReturnOld(uid) != null) {
                        mCurrent.decrementAndGet();
                    }
                }
            }

            private LimiterEnabled getLimiter(int uid) {
                synchronized (mLimiters) {
                    LimiterEnabled limiter = mLimiters.get(uid);
                    if (limiter == null) {
                        final String pkg = mInjector.getPackageNameForUid(uid);
                        if (mInjector.isTestMode()) {
                            Slog.i(TAG, formatSimple("uid=%d pkg=%s", uid, pkg));
                        }
                        limiter = new LimiterEnabled(0, uid, pkg, true);
                        mLimiters.put(uid, limiter);
                        mStarted.incrementAndGet();
                        mCurrent.incrementAndGet();
                    }
                    return limiter;
                }
            }

            @Override
            public void onUidStateChanged(int uid, int procState, long seqNum, int capability) {
                LimiterEnabled limiter = getLimiter(uid);
                limiter.onProcStateUpdated(procState);
            }

            // Set a manual limit on a UID.  This is reached through a PID limiter, so the UID
            // limiter should always be available.
            public void setManualLimit(int uid, long limitMb) {
                LimiterEnabled limiter = getLimiter(uid);
                limiter.setManualLimit(limitMb);
            }

            @Override
            public String toString() {
                return formatSimple("uid-started=%d uid-current=%d",
                        mStarted.get(), mCurrent.get());
            }
        }
        @VisibleForTesting
        final LimiterUidObserver mUidObserver = new LimiterUidObserver();

        /**
         * In the constructor, create the native peer and the message queue that will handle all
         * requests directed to the native layer.
         */
        ControllerEnabled(@NonNull Injector injector) {
            mInjector = injector;

            mNative.set(initLimiter(ControllerEnabled.this, mInjector.isTestMode()));

            mQueue = new Handler(BackgroundThread.getHandler().getLooper()) {
                    // Toggles to false once the Controller is closed.
                    private boolean mOpen = true;

                    @Override
                    public void handleMessage(Message msg) {
                        if (!mOpen) {
                            // Getting a message after the controller has been closed is
                            // unexpected but only happens during testing.  Silently ignore
                            // it.
                            return;
                        }
                        final long service = mNative.get();
                        final int pid = msg.arg1;
                        final int uid = msg.arg2;
                        final int op = msg.what;
                        switch (op) {
                            case MESSAGE_START -> {
                                if (!shouldIgnore(uid)) {
                                    onProcessStarted(service, pid, uid);
                                }
                            }

                            case MESSAGE_CONFIG -> {
                                if (msg.obj != null && !shouldIgnore(uid)) {
                                    Limits limit = (Limits) msg.obj;
                                    configureLimit(service, pid, uid, limit.memHigh,
                                            limit.swapHigh, true);
                                }
                            }

                            case MESSAGE_IGNORE -> {
                                // This message is only issued during testing.  The MemoryLimiter
                                // will ignore all further configuration messages to this UID.
                                // However, if the native layer is already watching the UID or
                                // any process in the UID, it will continue watching, and will
                                // respond to events.
                                String oldValue = ignoredUid();
                                Boolean ignored = (Boolean) msg.obj;
                                // Normalize the UID to INVALID if no UID is being ignored.
                                mIgnoredUid.set(ignored ? uid : INVALID_UID);
                                Slog.i(TAG, "ignoring " + ignoredUid() + " was " + oldValue);
                            }

                            case MESSAGE_CLOSE -> {
                                shutdown();
                            }

                            case MESSAGE_KILL -> {
                                if (mDisableKill) {
                                    Slog.i(TAG, "not killing process " + pid);
                                } else if (pid != 0) {
                                    Slog.w(TAG, "killing process " + pid);
                                    String reason = (String) msg.obj;
                                    mInjector.killProcess(pid, uid, reason);
                                } else {
                                    Slog.w(TAG, "killing application " + uid);
                                    // TODO (b/504140421) implement group kill.
                                }
                            }

                            case MESSAGE_INIT -> {
                                initializeExemptList();
                                updateRuntimeFlags(DeviceConfig.getProperties(DC_NAMESPACE,
                                                DISABLE_LIMITS_KEY, DISABLE_KILL_KEY));
                                mInjector.registerUidObserver(mUidObserver);
                                mInitialized = true;
                                Slog.i(TAG, "initialization complete");
                            }

                            default ->
                                    Slog.e(TAG, "invalid message: op=" + op);
                        }
                    }

                    // Close the limiter to further actions.
                    private void shutdown() {
                        synchronized (mDumpLock) {
                            long service = mNative.get();
                            mNative.set(0);
                            closeLimiter(service);
                        }
                        mInjector.unregisterUidObserver(mUidObserver);
                        unregisterForFlagUpdates();
                        mOpen = false;
                        Slog.i(TAG, "shutdown");
                    }
                };

            // Note that getConfiguration() accepts a null input.
            mConfiguration = getConfiguration(mInjector.configFile());
            Limits notVisible = new Limits(mConfiguration.memNotVisible,
                    mConfiguration.swapNotVisible);
            Limits visible = new Limits(mConfiguration.memVisible,
                    mConfiguration.swapVisible);
            mUserAppLimits = new ProcessLimits(visible, notVisible);
            mSystemAppLimits =
                    new ProcessLimits(ProcessLimits.sUnlimited, ProcessLimits.sUnlimited);
        }

        // Initialize the allow-list
        @VisibleForTesting
        void initializeExemptList() {
            Context context = mInjector.mContext;
            if (context == null) return;

            String serviceStr = context.getString(com.android.internal.R.string
                    .config_defaultOnDeviceSandboxedInferenceService);
            if (serviceStr != null && !serviceStr.isEmpty()) {
                ComponentName componentName = ComponentName.unflattenFromString(serviceStr);
                if (componentName != null && componentName.getPackageName() != null) {
                    String pkg = componentName.getPackageName();
                    Slog.i(TAG, "adding " + pkg + " to the exempt list");
                    mExemptList.add(pkg);
                }
            }
        }

        @Override
        public boolean isEnabled() {
            return true;
        }

        /**
         * Send a command.
         */
        private void sendCommand(int command, int pid, int uid, Object obj) {
            mQueue.sendMessage(mQueue.obtainMessage(command, pid, uid, obj));
        }

        @Override
        public void onSystemReady() {
            registerForFlagUpdates();
            sendCommand(MESSAGE_INIT, 0, 0, null);
        }

        // The flag update listener.
        private final DeviceConfig.OnPropertiesChangedListener mFlagListener =
                this::updateRuntimeFlags;
        /**
         * Register for DeviceConfig updates.
         */
        private void registerForFlagUpdates() {
            DeviceConfig.addOnPropertiesChangedListener(DC_NAMESPACE,
                    BackgroundThread.getExecutor(), mFlagListener);
        }

        /**
         * Unregister for DeviceConfig updates.
         */
        private void unregisterForFlagUpdates() {
            DeviceConfig.removeOnPropertiesChangedListener(mFlagListener);
        }

        /**
         * Fetch the current values of the runtime-disable flags.  This is called during system
         * initialization and whenever the flags may have changed.
         */
        @VisibleForTesting
        void updateRuntimeFlags(DeviceConfig.Properties properties) {
            if (!properties.getNamespace().equals(DC_NAMESPACE)) {
                return;
            }
            for (String key : properties.getKeyset()) {
                if (key == null) {
                    continue;
                }
                switch (key) {
                    case DISABLE_LIMITS_KEY:
                        final boolean oldEnable = mDisableLimits;
                        mDisableLimits = properties.getBoolean(key, DISABLE_LIMITS_DEFAULT);
                        if (oldEnable != mDisableLimits) {
                            Slog.i(TAG, "Flag " + key + " changed from " + oldEnable
                                    + " to " + mDisableLimits);
                        }
                        break;
                    case DISABLE_KILL_KEY:
                        final boolean oldKill = mDisableKill;
                        mDisableKill = properties.getBoolean(key, DISABLE_KILL_DEFAULT);
                        if (oldKill != mDisableKill) {
                            Slog.i(TAG, "Flag " + key + " changed from " + oldKill
                                    + " to " + mDisableKill);
                        }
                        break;
                }
            }
        }

        private boolean isExempt(@Nullable String pkg) {
            if (mInjector.isTestMode()) Slog.i(TAG, "test exempt " + pkg);
            return pkg != null && mExemptList.contains(pkg);
        }

        @Override
        public void setPidUid(int pid, int uid) {
            sendCommand(MESSAGE_START, pid, uid, null);
        }

        @Override
        public void setLimit(int pid, int uid, Limits limit) {
            sendCommand(MESSAGE_CONFIG, pid, uid, limit);
        }

        // Allow burst of up to MAX_TOKENS reports in any period.
        static final int MAX_TOKENS = 4;

        // A period is one hour.
        static final long TOKEN_PERIOD_MS = Duration.ofHours(1).toMillis();

        // A lock that ensures the token bucket is updated atomically.
        private final Object mBucketLock = new Object();

        // The last time the token bucket was updated.
        @GuardedBy("mBucketLock")
        private long mLastBucketUpdate = 0;

        // The tokens available.
        @GuardedBy("mBucketLock")
        private int mAvailableTokens = MAX_TOKENS;

        // The token bucket rate limiter with a supplied current-time, for testing.
        @VisibleForTesting
        final boolean shouldLogAtom(long now) {
            synchronized (mBucketLock) {
                // 1. Compute the number of available tokens, as of the last period.
                now = (now / TOKEN_PERIOD_MS) * TOKEN_PERIOD_MS;
                long accumulated = (now - mLastBucketUpdate) / TOKEN_PERIOD_MS;
                mLastBucketUpdate = now;
                // Just in case the clocks glitch, never accept a negative accumulated value.
                accumulated = Math.max(0, accumulated);
                mAvailableTokens += accumulated;
                mAvailableTokens = Math.min(mAvailableTokens, MAX_TOKENS);
                if (mAvailableTokens > 0) {
                    mAvailableTokens--;
                    return true;
                } else {
                    return false;
                }
            }
        }

        // The token bucket rate limiter that uses the system clock.
        final boolean shouldLogAtom() {
            return shouldLogAtom(System.currentTimeMillis());
        }


        /**
         * The callback from the native code when a limit is exceeded.  The type is one of the
         * LIMIT_TYPE_* constants.  memHigh and swapHigh are the currently-provisioned limits.  The
         * native layer is not holding any locks when this function is called, so it is safe to
         * call back.  If the pid is zero then this is an over-limit event for the uid group.
         */
        @UsedByNative
        private void onLimitExceeded(int pid, int uid, int type, long memHigh, long swapHigh) {
            final String pkg = (pid != 0) ? mInjector.getPackageNameForPid(pid)
                               : mInjector.getPackageNameForUid(uid);

            Slog.i(TAG, formatSimple("onLimitExceeded: pid=%d uid=%d type=%s memHigh=%d"
                            + " swapHigh=%d pkg=%s",
                            pid, uid, limitTypeToString(type), memHigh, swapHigh, pkg));

            // TODO (491137082) The limit is no longer a percentage of available memory and a new
            // definition must be found.  For the moment, the percentage is set to zero.
            final int percent = 0;

            // statsd logging is throttled to at most 28 events per day.
            if (shouldLogAtom()) {
                // TODO: handle LIMIT_IS_DISABLED more gracefully that -1 in the atom.
                long limit = switch (type) {
                    case LIMIT_TYPE_MEMORY -> memHigh;
                    case LIMIT_TYPE_SWAP -> swapHigh;
                    case LIMIT_TYPE_ANON_SWAP -> memHigh + swapHigh;
                    default -> 0;
                };

                // Only one atom is generated even if multiple processes are affected.
                FrameworkStatsLog.write(FrameworkStatsLog.MEMORY_LIMITER_OVER_LIMIT_EVENT,
                        uid, limitTypeToAtom(type), percent, limit);
            }

            if (type == LIMIT_TYPE_ANON_SWAP) {
                // Release all limits.  This call is safe because the native layer is not
                // holding  any locks.
                configureLimit(mNative.get(), pid, uid, LIMIT_IS_DISABLED, LIMIT_IS_DISABLED,
                               false);
            }

            onLimitExceeded(pid, uid, type, memHigh, swapHigh, pkg);
        }

        // Send a message to kill a single pid.  The only known reason is
        // "MemoryLimiter:AnonSwap".
        private void killOnePid(int pid, int uid, String reason) {
            Message msg = mQueue.obtainMessage(MESSAGE_KILL, pid, uid, reason);
            mQueue.sendMessageDelayed(msg, KILL_DELAY_MS);
        }

        // This method can be overridden by test clients to capture the full over-limit event
        // without profiling or killing the target.
        public void onLimitExceeded(int pid, int uid, int type, long memHigh, long swapHigh,
                String pkg) {
            if (type != LIMIT_TYPE_ANON_SWAP) {
                return;
            }

            try {
                if (android.os.profiling.Flags.systemTriggeredProfilingNew()
                        && android.os.profiling.anomaly.flags.Flags.anomalyDetectorCoreC()
                        && pkg != null) {

                    ProfilingServiceHelper helper = ProfilingServiceHelper.getInstance();
                    helper.onProfilingTriggerOccurred(uid, pkg,
                            ProfilingTrigger.TRIGGER_TYPE_ANOMALY);
                }
            } catch (IllegalStateException e) {
                // Log the exception but otherwise discard it.  A failure to generate a
                // profile is not fatal.
                Slog.w(TAG, e.getMessage());
            }

            // Request that the target be killed.  The delay allows the profiler, if
            // configured, to complete.
            final String reason = "MemoryLimiter:AnonSwap";
            if (pid == 0) {
                for (int p : getUidPids(uid)) {
                    killOnePid(p, uid, reason);
                }
            } else {
                killOnePid(pid, uid, reason);
            }
        }

        @Override
        public void ignoreUid(int uid, boolean ignore) {
            sendCommand(MESSAGE_IGNORE, INVALID_PID, uid, Boolean.valueOf(ignore));
        }

        @Override
        public void close() {
            sendCommand(MESSAGE_CLOSE, INVALID_PID, INVALID_UID, null);
        }

        // A simple function to string-ify the ignored UID.
        private String ignoredUid() {
            final int ignored = mIgnoredUid.get();
            return switch (ignored) {
                case INVALID_UID -> "none";
                case ALL_UIDS -> "all";
                default -> Integer.toString(ignored);
            };
        }

        // Return true if the input UID is being ignored.
        private boolean shouldIgnore(int uid) {
            final int ignored = mIgnoredUid.get();
            return switch (ignored) {
                case INVALID_UID -> false;
                case ALL_UIDS -> true;
                default -> uid == ignored;
            };
        }

        // Print a set of white-space-delimited fields in columns.
        private void dumpLine(PrintWriter pw, String line) {
            StringBuilder out = new StringBuilder();
            for (String field : line.trim().split("\\s+")) {
                if (out.length() > 0) {
                    // Force a space between columns, just in case one of the fields is longer
                    // than the column width.
                    out.append(" ");
                }
                // String.format() is used instead of formatSimple() because the latter does not
                // support negative field widths for left justification.
                out.append(String.format("%-24s", field));
            }
            pw.println(out.toString().stripTrailing());
        }

        @Override
        public void dump(PrintWriter pw) {
            final String stats;
            synchronized (mDumpLock) {
                final long service = mNative.get();
                stats = (service != 0) ? getStatistics(service) : "closed";
            }

            final String a = "enabled limits=%s killing=%s ignored=%s";
            dumpLine(pw, formatSimple(a, !mDisableLimits, !mDisableKill, ignoredUid()));
            dumpLine(pw, mUserAppLimits.toString());
            dumpLine(pw, mUidObserver.toString());

            if (stats != null) {
                // Format the output.  Use the line splits provided by the native layer but put
                // the key/value pairs into columns.
                for (String line : stats.split("\n")) {
                    dumpLine(pw, line);
                }
            }
        }

        // The object that tracks the state of an individual process.  It is not static.  Methods
        // in this class are not thread-safe.  Normally, these are called inside the AMS lock.
        class LimiterEnabled implements Limiter {

            // The pid that this instance controls.
            private int mPid = INVALID_PID;
            // The uid that this instance controls.
            private int mUid = INVALID_UID;
            // The package name as known at the time the UID was set.
            @Nullable
            private String mPkg = null;
            // True if this is limiting UIDs, not PIDs.
            private boolean mIsUidLimiter = false;

            // The last limit assigned to the process or UID;
            private Limits mLimit = null;
            // The past proc state reported for this process.  This is only used when the process
            // limits are refresehed asynchronously.
            private @ProcessState int mProcState;

            // No limits are applied until this flag goes true.
            private boolean mIsReady = false;

            // The baseline limits.  This may not be null.  The baseline limits are the manifest
            // limits, if defined, or the system limits.  To ensure the value is not null, it is
            // initialized to system app limits, but it will be updated when the UID is set.
            @NonNull
            private ProcessLimits mBaseline = mSystemAppLimits;

            // Override the system limits, if not null.
            @Nullable
            private ProcessLimits mDynamic;

            // The default constructor for cases when the pid and uid are not yet known.
            LimiterEnabled() {
            }

            // A constructor that sets all identification fields.
            LimiterEnabled(int pid, int uid, @Nullable String pkg, boolean uidLimiter) {
                mPid = pid;
                mUid = uid;
                mPkg = pkg;
                mIsUidLimiter = uidLimiter;
                maybeStart();
            }

            /**
             * Update the "ready" state of the Limiter.  This is called whenever the pid or uid
             * changes, whenever the manual limits change, and whenever the manifest or dynamic
             * budgets change.  Return the final state of the flag.
             */
            private boolean updateIsReady() {
                if (mPid == INVALID_PID || mUid == INVALID_UID) {
                    // The Limiter has not been fully configured.
                    mIsReady = false;
                } else if (!mInjector.limitUids()) {
                    // The UID limit feature is disabled.  This is legacy behavior.
                    mIsReady = true;
                } else if (mIsUidLimiter) {
                    // The Limiter is for a UID.  These are always ready.
                    mIsReady = true;
                } else if (mDynamic != null) {
                    // The Limiter is for a PID.  Under UID limits, the mBaseline limits are do
                    // not apply to PIDs.  Only manifest or dynamic budgets matter; if either is
                    // non-null then the Limiter is ready.
                    mIsReady = true;
                } else {
                    mIsReady = false;
                }
                return mIsReady;
            }

            /**
             * Start managing the process if the object is ready.  This method is called whenever
             * the pid or uid changes.
             */
            private void maybeStart() {
                if (!updateIsReady()) return;
                mLimit = null;
                // Select the baseline limits.  Null limits means "do nothing".
                if (mUid < FIRST_APPLICATION_UID || isExempt(mPkg)) {
                    mBaseline = mSystemAppLimits;
                } else if (mIsUidLimiter && !mInjector.limitUids()) {
                    // This is a UID limiter but we are not limiting UIDs.  This condition can
                    // only in test code, since if the flag is disabled, the feature does not even
                    // create UID limiters.
                    mBaseline = mSystemAppLimits;
                } else if (!mIsUidLimiter && mInjector.limitUids()) {
                    // This is a PID limiter and we are limiting UIDs.
                    mBaseline = mSystemAppLimits;
                } else {
                    // This is the right flavor of limiter (UID or PID).
                    mBaseline = mUserAppLimits;
                }
                ControllerEnabled.this.setPidUid(mPid, mUid);
            }

            /**
             * Set the uid and package name of this instance.  If this call makes both the pid and
             * uid known, then the limiter begins managing the process.
             */
            @Override
            public void setUid(int uid, @Nullable String pkg) {
                synchronized (this) {
                    if (mUid == uid && Objects.equals(mPkg, pkg)) {
                        return;
                    }
                    mUid = uid;
                    mPkg = pkg;
                    maybeStart();
                }
            }

            /**
             * Set the pid of the instance.  If this call makes both the pid and uid known, then
             * the limiter begins managing the process.
             */
            @Override
            public void setPid(int pid) {
                synchronized (this) {
                    if (pid == 0) {
                        // The upper layers tend to use 0 as "invalid".  Convert the pid now.
                        pid = INVALID_PID;
                    }
                    if (pid == mPid) {
                        return;
                    }
                    mPid = pid;
                    maybeStart();
                }
            }

            @GuardedBy("this")
            @Nullable
            private Limits getStateLimitLocked(@ProcessState int newState) {
                // If the feature is enabled at runtime then return the limit set appropriate to
                // the proc state.  If the feature is disabled at runtime, return the wide-open
                // limit set.  Every process that is currently under the feature's control will
                // have its limits set to "max" on the next proc state change.
                if (mDisableLimits) {
                    return ProcessLimits.sUnlimited;
                } else if (mDynamic != null) {
                    return mDynamic.limitForProcState(newState);
                } else if (mBaseline != null) {
                    return mBaseline.limitForProcState(newState);
                } else {
                    return null;
                }
            }

            /**
             * This API exists only for testing.  It ensures the lock is taken when calling the
             * internal method.
             */
            @VisibleForTesting
            @Nullable
            Limits getStateLimit(@ProcessState int newState) {
                synchronized (this) {
                    return getStateLimitLocked(newState);
                }
            }

            /**
             * React to a new procstate.  If the new procstate requires a profile change, notify
             * the controller.
             */
            @Override
            public void onProcStateUpdated(@ProcessState int newState) {
                synchronized (this) {
                    // Remember the process state in case the object needs to be refreshed.
                    // Because the state is used during refresh, never check the incoming state
                    // against the saved state.
                    mProcState = newState;

                    // Do not assign limits if the process is not ready.
                    if (!mIsReady) return;

                    final Limits newLimit = getStateLimitLocked(newState);
                    if (newLimit != null && !Objects.equals(mLimit, newLimit)) {
                        mLimit = newLimit;
                        setLimit(mPid, mUid, mLimit);
                    }
                }
            }

            // Set new limits for the process.  This will throw an IllegalArgumentException if the
            // new limits exceed the system limits or the manifest limits (if any).
            // TODO: check the validity of the new limits.
            @VisibleForTesting
            void setOverrideLimits(@Nullable ProcessLimits proposed) {
                synchronized (this) {
                    if (proposed != null && !mBaseline.contains(proposed)) {
                        throw new IllegalArgumentException("limit out of bounds");
                    }
                    if (mBaseline.equals(proposed)) {
                        // Do not treat this as an override if the new limits are the same as the
                        // baseline.
                        proposed = null;
                    }
                    mDynamic = proposed;
                }
            }

            /**
             * Override the existing limits with the new value. Use LIMIT_IS_DISABLED to set the
             * process limits to "unlimited".  Use LIMIT_IS_IGNORED to clear the override.  If
             * this is not a UID limiter, forward the call to the UID limiter.
             */
            @Override
            public void setManualLimit(long limitMb) {
                if (mInjector.limitUids() && !mIsUidLimiter) {
                    if (mUid != INVALID_UID) {
                        // This is a PID limiter - forward the override to the UID limiter.
                        mUidObserver.setManualLimit(mUid, limitMb);
                    } else {
                        Slog.i(TAG, formatSimple("uid override failed: flag=%s uid=%s valid=%s",
                                    mInjector.limitUids(), !mIsUidLimiter, mUid != INVALID_UID));
                    }
                } else {
                    synchronized (this) {
                        if (limitMb == LIMIT_IS_IGNORED) {
                            // Clear the manual override.
                            setOverrideLimits(null);
                        } else if (limitMb == LIMIT_IS_DISABLED) {
                            setOverrideLimits(ProcessLimits.sDisabled);
                        } else {
                            Limits manual = new Limits(limitMb * MB, limitMb * MB);
                            setOverrideLimits(new ProcessLimits(manual, manual));
                        }
                        onProcStateUpdated(mProcState);
                    }
                }
            }

            @Override
            public String toString() {
                return formatSimple("pid=%d uid=%d", mPid, mUid);
            }
        }

        @Override
        public Limiter newLimiter() {
            return new LimiterEnabled();
        }
    }

    /**
     * Find a Configuration constructed from the best matching configuration LimitSet.  The best
     * match is the one with the largest "minimumRequiredMemTotal" value that is still below
     * memTotal.  This returns null if there is no matching LimitSet.  This throws a
     * NumberFormatException if any required attribute is not present or is invalid.
     */
    @Nullable
    private static Configuration getConfiguration(List<LimitSet> sets, long memTotal) {
        long minRequiredMem = 0;
        Configuration result = null;
        for (int i = 0; i < sets.size(); i++) {
            LimitSet cfg = sets.get(i);
            long minMemTotal = cfg.getMinimumRequiredMemTotal().longValue() * MB;
            if (minMemTotal > memTotal || minMemTotal < minRequiredMem) {
                continue;
            }
            minRequiredMem = minMemTotal;
            result = new Configuration(
                cfg.getMemVisible().longValue() * MB,
                cfg.getMemNotVisible().longValue() * MB,
                cfg.getSwapVisible().longValue() * MB,
                cfg.getSwapNotVisible().longValue() * MB);
        }
        return result;
    }

    /**
     * Fetch the configuration that is suitable, given the available memory parameter.  If the
     * file is null, return the default.  Otherwise try to parse the file.  The function returns
     * null if no LimitSet in the configuration file is suitable for the available memory.  All
     * errors are converted to an IllegalArgumentException.
     */
    @VisibleForTesting
    static Configuration getConfiguration(@Nullable String file, long memTotal) {
        if (file == null) {
            // A null file is a special case that is only used for testing.
            return sDefaultConfig;
        }
        try (InputStream str = new BufferedInputStream(new FileInputStream(file))) {
            MemoryLimiterConfig cfg = XmlParser.read(str);
            if (cfg == null) {
                throw new IllegalArgumentException("bad config: no MemoryLimiterConfig");
            }

            // An invalid configuration file can throw an NPE or NumberFormatException during the
            // following code.
            if (cfg.getVersion().intValue() != 1) {
                throw new IllegalArgumentException("bad config: invalid version");
            }
            List<LimitSet> clist = cfg.getConfigList().getLimitSet();
            if (clist.size() < 1) {
                throw new IllegalArgumentException("bad config: empty limit set");
            }
            // Return the best match configuration.  A null return means the XML was valid but
            // there was no matching limit set.
            return getConfiguration(clist, memTotal);

        } catch (IOException e) {
            Slog.e(TAG, "config file: " + e);
            throw new IllegalArgumentException("bad config: " + file, e);
        } catch (XmlPullParserException | DatatypeConfigurationException e) {
            Slog.e(TAG, "XML error: " + e);
            throw new IllegalArgumentException("bad config: " + file, e);
        } catch (NullPointerException e) {
            Slog.e(TAG, "XML error: " + e);
            throw new IllegalArgumentException("bad config: " + file, e);
        }
    }

    // Return the available memory in the system.  This is memTotal from /proc/meminfo.
    private static long memTotal() {
        MemInfoReader memInfo = new MemInfoReader();
        memInfo.readMemInfo();
        return memInfo.getTotalSize();
    }

    /**
     * Return the configuration that is suitable for the memory in the current system.
     */
    @Nullable
    private static Configuration getConfiguration(@Nullable String file) {
        return getConfiguration(file, memTotal());
    }

    /**
     * The controller for this processes created from this limiter.
     */
    private final Controller mController;

    /**
     * Initialize the native layer and any maps.  This eventually makes a native call and
     * therefore cannot be invoked before the native libraries are loaded.  Unit tests call this
     * directly to supply specialized controllers.
     */
    @VisibleForTesting
    MemoryLimiter(@NonNull Controller controller) {
        mController = controller;
    }

    /**
     * Complete initialization.
     */
    void onSystemReady() {
        mController.onSystemReady();
    }

    /**
     * Return true if the system supports MemoryLimiting.  A system supports memory limiting if
     * the default configuration exists and if the available memory is greater than or equal to
     * the minimum available memory required by the configuration file.
     */
    @VisibleForTesting
    static boolean isMemoryLimiterSupported(String configFile) {
        if (!Files.exists(Paths.get(configFile))) {
            Slog.i(TAG, "no config file: " + configFile);
            return false;
        }

        Configuration cfg = getConfiguration(configFile);
        if (cfg == null) {
            Slog.i(TAG, "no configuration for " + memTotal() + " RAM");
            return false;
        } else {
            return true;
        }
    }

    /**
     * Verify that the memory limiter can run with the default config file.  This is visible for
     * testing so that tests can know if the memory limiter is currently running in the system.
     */
    @VisibleForTesting
    static boolean isMemoryLimiterSupported() {
        return isMemoryLimiterSupported(new Injector(null).configFile());
    }

    /**
     * Construct the default memory limiter.
     */
    private static Controller getDefaultController(Context context) {
        if (Process.myUid() != Process.SYSTEM_UID) {
            // The feature is not running in a system process, which means this is a test.  The
            // feature must be enabled explicitly by the test method using the constructor that
            // takes a Controller.
            return new ControllerDisabled();
        } else if (!isMemoryLimiterSupported()) {
            // No configuration file or insufficient ram.  Also, the developer bypass flag is off.
            return new ControllerDisabled();
        } else {
            // The feature is enabled, this is system_server, a configuration file is
            // present, and there is sufficient ram.
            return new ControllerEnabled(new Injector(context));
        }
    }

    /**
     * Create the default MemoryLimiter, based on the feature flag and the enclosing process.
     */
    static MemoryLimiter getDefaultMemoryLimiter(Context context) {
        return new MemoryLimiter(getDefaultController(context));
    }

    /**
     * Return a new Process-helper object bound to this instance.
     */
    Limiter newLimiter() {
        return mController.newLimiter();
    }

    /**
     * Close the instance.  This is idempotent.
     */
    @Override
    public void close() throws Exception {
        mController.close();
    }

    /**
     * Return the operational status of the controller.
     */
    boolean isEnabled() {
        return mController.isEnabled();
    }

    /**
     * Display the status of the limiter.
     */
    void dump(PrintWriter pw) {
        pw.println("Memory limiter");
        final IndentingPrintWriter ipw = new IndentingPrintWriter(pw).increaseIndent();
        mController.dump(ipw);
    }

    /**
     * Block or unblock a UID.  This is used in feature testing, when it is important that the
     * limits are controlled by the test process and not by system_server.
     */
    @VisibleForTesting
    void ignoreUid(int uid, boolean ignore) {
        mController.ignoreUid(uid, ignore);
    }

    /**
     * Native methods.
     */

    /**
     * Initialize the native layer and return a pointer to the native handler.  The controller
     * receives any over-limit events.  The method will throw an exception if initialization
     * fails.
     *
     * @param controller is the Controller that receives over-limit events.
     * @param testMode is true if running in test mode.
     * @return the native service.
     */
    private static native long initLimiter(Controller controller, boolean testMode);

    /**
     * Release the native handler.
     */
    private static native void closeLimiter(long service);

    /**
     * Inform the native layer that a process has started.  No profile is assigned to the process
     * but the native service prepares to monitor the process, if monitoring was enabled when the
     * native service was initialized.
     */
    private static native void onProcessStarted(long service, int pid, int uid);

    /**
     * Request that a process's memory.high and memory.swap.high be configured to the respective
     * limits.  Negative values for the limit mean "maximum memory".  If watch is true then the
     * process's memory events are monitored as well.  If watch is false, the native stops
     * monitoring memory events.
     * Note that the pid can be zero, in which case the object being configured is the UID cgroup.
     */
    private static native void configureLimit(long service, int pid, int uid, long memHigh,
            long swapHigh, boolean watch);

    /**
     * Fetch the native statistics.  This returns an null pointer if the service pointer is
     * invalid.  The returned string is a list of key/value pairs with the format "key=value",
     * separated by whitespace.
     */
    private static native @Nullable String getStatistics(long service);

    /**
     * Return the PIDs managed under the UID.  A service is not required for this method.
     */
    private static native @NonNull int[] getUidPids(int uid);

    /**
     * This is a test interface to the native code.  The function takes a string that is the name
     * of a supported cgroup file and a string that is the content of that file.  The function
     * parses the data into an array of longs; the order is the order of the fields in the cgroup
     * file.  There are no side-effects and the function does not read any cgroup files.
     *
     * Supported files are "memory.events", "memory.swap.events", and "memory.stat".  Note that
     * "memory.stat" is not fully parsed.
     *
     * @param file The name of the cgroup file.
     * @param data The contents of the cgroup file.
     * @return An array of longs representing the parsed data.
     */
    @VisibleForTesting
    static native @Nullable long[] testParseCgroup(String file, String data);
}
