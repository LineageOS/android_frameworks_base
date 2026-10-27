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

import static android.os.Process.FIRST_APPLICATION_UID;
import static android.os.Process.INVALID_PID;
import static android.os.Process.INVALID_UID;
import static android.text.TextUtils.formatSimple;

import static com.android.internal.util.Preconditions.checkArgument;
import static com.android.internal.util.Preconditions.checkNotNull;

import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.ActivityManager;
import android.app.ActivityManager.ProcessState;
import android.app.ActivityManager.RunningAppProcessInfo;
import android.app.ActivityManagerInternal;
import android.app.ApplicationExitInfo;
import android.app.UidObserver;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.MemoryBudgetInfo;
import android.content.pm.PackageManager;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Message;
import android.os.Process;
import android.os.ProfilingServiceHelper;
import android.os.ProfilingTrigger;
import android.os.ShellCommand;
import android.os.SystemClock;
import android.provider.DeviceConfig;
import android.util.DisplayMetrics;
import android.util.IndentingPrintWriter;
import android.util.Slog;
import android.util.SparseArray;
import android.view.Display;
import android.view.DisplayInfo;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.WindowMetrics;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.os.BackgroundThread;
import com.android.internal.os.MemcgProcMemoryUtil;
import com.android.internal.util.FrameworkStatsLog;
import com.android.internal.util.MemInfoReader;
import com.android.server.LocalServices;
import com.android.server.am.memorylimiter.config.LimitSet;
import com.android.server.am.memorylimiter.config.MemoryLimiterConfig;
import com.android.server.am.memorylimiter.config.XmlParser;
import com.android.server.privatecompute.PccSandboxManagerInternal;
import com.android.tools.r8.keepanno.annotations.UsedByNative;

import org.xmlpull.v1.XmlPullParserException;

import java.io.BufferedInputStream;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.ref.Cleaner;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.WeakHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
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

    // The original release of MemoryLimiter supported the shell command "manual" that accepted a
    // limit in units of MB.  The command has been updated to use a format that takes a limit in
    // units of bytes, with an optional "MB" or "GB" suffix.  To support the sole known use of the
    // legacy format, any manual limit less than LEGACY_MANUAL_LIMIT is still interpreted as being
    // in units of MB.
    // TODO(b/532899535): remove this when all clients have been updated.
    @VisibleForTesting
    static final long LEGACY_MANUAL_LIMIT = 20;

    /**
     * Every limit has a source, which is important when evaluating over-limit events.
     */

    /**
     * The source of the limits is unknown.  This value is for error handling.  There is no way it
     * can occur in normal operation.
     */
    private static final int LIMIT_SOURCE_UNKNOWN = 0;

    /**
     * The source of the limits is the vendor-supplied configuration file.
     */
    private static final int LIMIT_SOURCE_SYSTEM = 1;

    /**
     * The source of the limits is the application manifest;
     */
    private static final int LIMIT_SOURCE_MANIFEST = 2;

    /**
     * The source of the limits is one of setPackageBudget() or setProcessBudget().
     */
    private static final int LIMIT_SOURCE_DYNAMIC = 3;

    /**
     * The source of the limits is a manual override. This should only appear during testing.
     */
    private static final int LIMIT_SOURCE_OVERRIDE = 4;

    @IntDef(prefix = "LIMIT_SOURCE_", value = {
        LIMIT_SOURCE_UNKNOWN,
        LIMIT_SOURCE_SYSTEM,
        LIMIT_SOURCE_MANIFEST,
        LIMIT_SOURCE_DYNAMIC,
        LIMIT_SOURCE_OVERRIDE,
    })
    @Retention(RetentionPolicy.SOURCE)
    @interface LimitSource {
    }

    /**
     * The exception that is thrown when an outside client attempts to provision dynamic limits
     * that exceed system ceilings or manifest budgets.
     */
    static class InvalidLimitsException extends IllegalArgumentException {
        InvalidLimitsException(String message) {
            super(message);
        }
    }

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

    /**
     * Map limit source to the atom enumeration
     */
    static int limitSourceToAtom(@LimitSource int source) {
        return switch (source) {
            case LIMIT_SOURCE_UNKNOWN ->
                    FrameworkStatsLog
                        .MEMORY_LIMITER_OVER_LIMIT_EVENT__SOURCE__SOURCE_UNKNOWN;
            case LIMIT_SOURCE_SYSTEM ->
                    FrameworkStatsLog
                        .MEMORY_LIMITER_OVER_LIMIT_EVENT__SOURCE__MEMORY_LIMITER_CONFIG;
            case LIMIT_SOURCE_MANIFEST ->
                    FrameworkStatsLog
                        .MEMORY_LIMITER_OVER_LIMIT_EVENT__SOURCE__MANIFEST_MEMORY_BUDGET;
            case LIMIT_SOURCE_DYNAMIC ->
                    FrameworkStatsLog
                        .MEMORY_LIMITER_OVER_LIMIT_EVENT__SOURCE__MEMORY_BUDGET_MANAGER;
            case LIMIT_SOURCE_OVERRIDE ->
                    FrameworkStatsLog
                        .MEMORY_LIMITER_OVER_LIMIT_EVENT__SOURCE__MANUAL_OVERRIDE;
            default ->
                    FrameworkStatsLog
                        .MEMORY_LIMITER_OVER_LIMIT_EVENT__SOURCE__SOURCE_UNKNOWN;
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
     * The location of the configuration file.
     */
    static final String CONFIG_PATH = "/system/etc/memory-limiter-config.xml";

    /**
     * Every target (process or group) managed by the MemoryLimiter is assigned to a bucket; the
     * bucket determines the target's limits.  Buckets have no intrinsic order.  Buckets are not
     * public but the association between buckets, limits, and process states is publicly
     * documented, so care should be taken if they are changed.
     */
    /**
     * MemoryLimiter ignores processes in the IGNORED bucket.  Whatever limits may have been set
     * remain unchanged while the target is this bucket.
     */
    static final int BUCKET_IGNORED = 0;

    /**
     * A FOREGROUND process is hosting an Activity, or another form of visible UI.  Processes in
     * this bucket is expected to have the highest memory footprint due to graphics, complex view
     * hierarchies, and animations.
     */
    static final int BUCKET_FOREGROUND = 1;

    /**
     * A PERCEPTIBLE process is perceptible to the user, for instance due to hosting a Foreground
     * Service, such as Media Playback, turn-by-turn navigation, or an ongoing phone call.  It
     * requires a generous and stable budget to prevent user-facing disruptions, but does not
     * require the overhead of full UI rendering.
     */
    static final int BUCKET_PERCEPTIBLE = 2;

    /**
     * A BACKGROUND process is handling background work that may be brief or lightweight, such as
     * running a BroadcastReceiver, a JobService, SyncAdapter, or backup.  The app is expected to
     * maintain a minimal memory working set and aggressively trim caches.
     */
    static final int BUCKET_BACKGROUND = 3;

    /**
     * A CACHED process is cached and should not be actively performing work.
     */
    static final int BUCKET_CACHED = 4;

    /**
     * An UNLIMITED process is one that has no memory limits, by policy.
     */
    static final int BUCKET_UNLIMITED = 5;

    @IntDef(prefix = "BUCKET_", value = {
        BUCKET_IGNORED,
        BUCKET_FOREGROUND,
        BUCKET_PERCEPTIBLE,
        BUCKET_BACKGROUND,
        BUCKET_CACHED,
        BUCKET_UNLIMITED,
    })
    @Retention(RetentionPolicy.SOURCE)
    @interface TargetBucket {
    }

    // Nice names for the buckets, for debug and log messages.
    static String bucketName(@TargetBucket int bucket) {
        return switch(bucket) {
            case BUCKET_IGNORED -> "ignored";
            case BUCKET_FOREGROUND -> "foreground";
            case BUCKET_PERCEPTIBLE -> "perceptible";
            case BUCKET_BACKGROUND -> "background";
            case BUCKET_CACHED -> "cached";
            case BUCKET_UNLIMITED -> "unlimited";
            default -> "unknown";
        };
    }

    // The translation from process state to target bucket for system memory limits.
    //
    // Note that system vendor configuration only defines visible (foreground) and notVisible
    // (background) limits. BUCKET_PERCEPTIBLE is intentionally unused here (all perceptible states
    // map to BUCKET_BACKGROUND or BUCKET_FOREGROUND) and is reserved for memory budgets (see
    // bucketForBudget). Persistent processes map to BUCKET_UNLIMITED.
    @VisibleForTesting
    static @TargetBucket int bucketForLimit(@ProcessState int state) {
        return switch (state) {
            // IGNORED
            case ActivityManager.PROCESS_STATE_UNKNOWN -> BUCKET_IGNORED;
            case ActivityManager.PROCESS_STATE_NONEXISTENT -> BUCKET_IGNORED;

            // FOREGROUND
            case ActivityManager.PROCESS_STATE_TOP -> BUCKET_FOREGROUND;
            case ActivityManager.PROCESS_STATE_BOUND_TOP -> BUCKET_FOREGROUND;
            case ActivityManager.PROCESS_STATE_IMPORTANT_FOREGROUND -> BUCKET_FOREGROUND;
            case ActivityManager.PROCESS_STATE_TOP_SLEEPING -> BUCKET_FOREGROUND;

            // PERCEPTIBLE is empty.

            // BACKGROUND
            case ActivityManager.PROCESS_STATE_FOREGROUND_SERVICE -> BUCKET_BACKGROUND;
            case ActivityManager.PROCESS_STATE_BOUND_FOREGROUND_SERVICE -> BUCKET_BACKGROUND;
            case ActivityManager.PROCESS_STATE_IMPORTANT_BACKGROUND -> BUCKET_BACKGROUND;
            case ActivityManager.PROCESS_STATE_TRANSIENT_BACKGROUND -> BUCKET_BACKGROUND;
            case ActivityManager.PROCESS_STATE_BACKUP -> BUCKET_BACKGROUND;
            case ActivityManager.PROCESS_STATE_SERVICE -> BUCKET_BACKGROUND;
            case ActivityManager.PROCESS_STATE_RECEIVER -> BUCKET_BACKGROUND;
            case ActivityManager.PROCESS_STATE_HEAVY_WEIGHT -> BUCKET_BACKGROUND;
            case ActivityManager.PROCESS_STATE_HOME -> BUCKET_BACKGROUND;
            case ActivityManager.PROCESS_STATE_LAST_ACTIVITY -> BUCKET_BACKGROUND;

            // CACHED
            case ActivityManager.PROCESS_STATE_CACHED_ACTIVITY -> BUCKET_CACHED;
            case ActivityManager.PROCESS_STATE_CACHED_ACTIVITY_CLIENT -> BUCKET_CACHED;
            case ActivityManager.PROCESS_STATE_CACHED_RECENT -> BUCKET_CACHED;
            case ActivityManager.PROCESS_STATE_CACHED_EMPTY -> BUCKET_CACHED;

            // UNLIMITED
            case ActivityManager.PROCESS_STATE_PERSISTENT -> BUCKET_UNLIMITED;
            case ActivityManager.PROCESS_STATE_PERSISTENT_UI -> BUCKET_UNLIMITED;

            // Hitting this condition is a programming issue.  All process states must be mapped.
            default -> {
                throw new IllegalArgumentException("Process state "
                        + state + " is not covered");
            }
        };
    }

    // The translation from process state to target bucket.  The translation is used for budgets.
    @VisibleForTesting
    static @TargetBucket int bucketForBudget(@ProcessState int state) {
        if (state == ActivityManager.PROCESS_STATE_UNKNOWN
                || state == ActivityManager.PROCESS_STATE_NONEXISTENT) {
            return BUCKET_IGNORED;
        }
        return switch (RunningAppProcessInfo.procStateToImportance(state)) {
            case RunningAppProcessInfo.IMPORTANCE_FOREGROUND -> BUCKET_FOREGROUND;
            case RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE -> BUCKET_PERCEPTIBLE;
            case RunningAppProcessInfo.IMPORTANCE_TOP_SLEEPING -> BUCKET_FOREGROUND;
            case RunningAppProcessInfo.IMPORTANCE_VISIBLE -> BUCKET_PERCEPTIBLE;
            case RunningAppProcessInfo.IMPORTANCE_PERCEPTIBLE -> BUCKET_BACKGROUND;
            case RunningAppProcessInfo.IMPORTANCE_CANT_SAVE_STATE -> BUCKET_BACKGROUND;
            case RunningAppProcessInfo.IMPORTANCE_SERVICE -> BUCKET_BACKGROUND;
            case RunningAppProcessInfo.IMPORTANCE_CACHED -> BUCKET_CACHED;
            case RunningAppProcessInfo.IMPORTANCE_GONE -> BUCKET_IGNORED;
            // Hitting this condition is a programming issue.  All importance states must be mapped.
            default -> {
                throw new IllegalArgumentException("Importance "
                        + RunningAppProcessInfo.procStateToImportance(state) + " is not covered");
            }
        };
    }

    // A convenience wrapper to fetch the current time in milliseconds.
    private static long now() {
        return SystemClock.uptimeMillis();
    }

    /**
     * This is a single set of limits to be applied to a target simultaneously.  memHigh limits
     * memory use and swapHigh limits swap use. Their values have units of bytes and must be
     * non-negative, except for two distinguished values:
     *   LIMIT_IS_DISABLED indicates that the associated limit is turned off in the kernel.
     *     Technically, it means the cgroup limit is set to "max".
     *   LIMIT_IS_IGNORED indicates that the Java layer should skip programming the
     *     cgroup limit.
     *
     * Limits can be evaluated for containment.  If A contains B then any process that honors the
     * B limits implicitly honors the A limits.
     *
     * A Limit has an associated bucket.  The bucket is part of the information passed down to the
     * native layer.
     */
    @VisibleForTesting
    record Limits(long memHigh, long swapHigh, long anonSwap) {

        Limits(long memHigh, long swapHigh, long anonSwap) {
            checkArgument(memHigh >= LIMIT_IS_IGNORED, "Invalid memHigh %d", memHigh);
            checkArgument(swapHigh >= LIMIT_IS_IGNORED, "Invalid swapHigh %d", swapHigh);
            checkArgument(anonSwap >= LIMIT_IS_IGNORED, "Invalid anonSwap %d", anonSwap);
            this.memHigh = memHigh;
            this.swapHigh = swapHigh;
            this.anonSwap = anonSwap;
        }

        // A convenience constructor that sets anonSwap to the sum of memHigh and swapHigh.
        Limits(long memHigh, long swapHigh) {
            this(memHigh, swapHigh, sum(memHigh, swapHigh));
        }

        // Return a Limits object as a budget.  The memHigh is replaced by the input parameter.
        // Other fields remain the same.
        final Limits asBudget(long memHigh) {
            checkArgument(memHigh >= 0, "Invalid memHigh %d", memHigh);
            return !contains(this.memHigh, memHigh) ? this
                    : new Limits(memHigh, this.swapHigh, this.anonSwap);
        }

        final Limits withBudget(long memHigh) {
            checkArgument(memHigh >= 0, "Invalid memHigh %d", memHigh);
            return new Limits(min(this.memHigh, memHigh), this.swapHigh, this.anonSwap);
        }

        // Return true if the single limit value A contains the limit value B.  A contains B if A
        // is greater than or equal to B.  For containment purposes, LIMIT_IS_IGNORED and
        // LIMIT_IS_DISABLED are treated as containing everything.
        static boolean contains(long a, long b) {
            if (a == LIMIT_IS_IGNORED || a == LIMIT_IS_DISABLED) {
                // A contains everything.
                return true;
            } else if (b == LIMIT_IS_IGNORED || b == LIMIT_IS_DISABLED) {
                // A does not contain everything but B wants to remove all limits.
                return false;
            } else {
                // Both limits are numeric.
                return a >= b;
            }
        }

        // Return the minimum of two values, accounting for the special limit values.
        static long min(long a, long b) {
            return contains(a, b) ? b : a;
        }

        // Return true if the right hand side is contained within this.memHigh.  This predicate
        // allows the caller to compare a new memHigh value when swap will be ignored, without
        // creating a new Limits object.
        final boolean contains(long rhs) {
            return contains(memHigh, rhs);
        }

        // Return true if "this" contains the right hand side.
        final boolean contains(@NonNull Limits rhs) {
            return contains(memHigh, rhs.memHigh)
                && contains(swapHigh, rhs.swapHigh)
                && contains(anonSwap, rhs.anonSwap);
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

        // Return the sum of two limits.  This is complicated by the special values.  If either
        // limit is "max", then the result is max.  If either limit is ignored then the result is
        // the other limit.  Otherwise, return the numeric sum of the values.
        static long sum(long a, long b) {
            if (a == LIMIT_IS_IGNORED) {
                return b;
            } else if (b == LIMIT_IS_IGNORED) {
                return a;
            } else if (a == LIMIT_IS_DISABLED || b == LIMIT_IS_DISABLED) {
                return LIMIT_IS_DISABLED;
            } else {
                return a + b;
            }
        }

        @Override
        public String toString() {
            return formatSimple("mem=%s swap=%s anonSwap=%s",
                    limStr(memHigh), limStr(swapHigh), limStr(anonSwap));
        }
    }

    /**
     * A ProcessLimits maps buckets to limits. The object is created with the limits each of the
     * known buckets.  ProcessLimits have a "contains" relationship (like that for Limits).
     * ProcessLimits A contains ProcessLimits B if every Limits in A contains the corresponding
     * element in B.
     */
    record ProcessLimits(Limits foreground, Limits perceptible, Limits background) {
        // Shorthand just to make the next three declarations shorter.
        private static final long DIS = LIMIT_IS_DISABLED;
        private static final long IGN = LIMIT_IS_IGNORED;

        // Three well-known Limits that are shared by all ProcessLimits. The bucket information is
        // correct.  Cached and Unlimited limits have the same limits but different buckets.
        static final Limits sCachedLimits = new Limits(DIS, DIS, DIS);
        static final Limits sUnlimitedLimits = sCachedLimits;
        static final Limits sIgnoredLimits = new Limits(IGN, IGN, IGN);

        // A convenience declaration for "don't set any limits at all".
        static final ProcessLimits sIgnored =
                new ProcessLimits(sIgnoredLimits, sIgnoredLimits, sIgnoredLimits);

        // A convenience declaration for "set everything to max".
        static final ProcessLimits sDisabled =
                new ProcessLimits(sUnlimitedLimits, sUnlimitedLimits, sUnlimitedLimits);

        // Baseline limits for restricted PCC UIDs (100MB memory limit, 100MB swap limit,
        // 200MB anon+swap limit).
        static final Limits sRestrictedPccLimits = new Limits(100 * MB, 100 * MB, 200 * MB);
        static final ProcessLimits sRestrictedPccProcessLimits =
                new ProcessLimits(sRestrictedPccLimits, sRestrictedPccLimits, sRestrictedPccLimits);

        // Create the object from the three Limits.  The incoming bucket information is ignored.
        ProcessLimits(@NonNull Limits foreground, @NonNull Limits perceptible,
                @NonNull Limits background) {
            checkNotNull(foreground);
            checkNotNull(perceptible);
            checkNotNull(background);
            this.foreground = foreground;
            this.perceptible = perceptible;
            this.background = background;
        }


        final ProcessLimits withBudget(long memHigh) {
            Limits fg = foreground.withBudget(memHigh);
            Limits pe = perceptible.withBudget(memHigh);
            Limits bg = background.withBudget(memHigh);
            return new ProcessLimits(fg, pe, bg);
        }

        @NonNull
        final Limits limitForBucket(@TargetBucket int bucket) {
            return switch (bucket) {
                case BUCKET_IGNORED -> sIgnoredLimits;
                case BUCKET_FOREGROUND -> foreground;
                case BUCKET_PERCEPTIBLE -> perceptible;
                case BUCKET_BACKGROUND -> background;
                case BUCKET_CACHED -> sCachedLimits;
                case BUCKET_UNLIMITED -> sUnlimitedLimits;
                default -> {
                    throw new IllegalArgumentException("Invalid bucket: " + bucket);
                }
            };
        }

        // Return true if this object wholly contains the right hand side.  This is true if every
        // element contains the corresponding element from the right hand side.
        final boolean contains(@NonNull ProcessLimits rhs) {
            return foreground.contains(rhs.foreground)
                && perceptible.contains(rhs.perceptible)
                && background.contains(rhs.background);
        }

        // Return true if the proposed memory limit is within the limits of all buckets in this
        // object.
        final boolean contains(long proposed) {
            return foreground.contains(proposed)
                    && perceptible.contains(proposed)
                    && background.contains(proposed);
        }

        @Override
        public String toString() {
            if (perceptible.equals(sUnlimitedLimits)) {
                return formatSimple("foreground=[%s] background=[%s]",
                        foreground.toString(), background.toString());
            }
            return formatSimple("foreground=[%s] perceptible=[%s] background=[%s]",
                    foreground.toString(), perceptible.toString(), background.toString());
        }
    }

    /**
     * A KillRequest: the reason for the kill and whether the limit was breached by the group or
     * the process.
     */
    @VisibleForTesting
    record KillRequest(String reason, boolean isGroupKill) {}

    /**
     * The per-process interface to the MemoryLimiter.
     */
    interface Limiter {
        void setPid(int pid);
        void onProcStateUpdated(@ProcessState int newState);
        void setManualLimit(long limit);
        void setBudget(long limit);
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

        // Set a manual limit on a target (PID or UID).
        void setManualLimit(int pid, int uid, long limit);

        // Set or clear the budget for a target.
        void setBudget(int pid, int uid, long budget);

        // Block or unblock the limiter from monitoring/configuring the UID.
        void ignoreUid(int uid, boolean ignore);

        // The controller status, for debug and reports.
        void dump(PrintWriter pw);

        // Return a new Limiter for this controller.
        @NonNull
        Limiter newLimiter(int uid, @Nullable String pkg, @Nullable String name,
                @Nullable ManifestMemoryBudgets budgets);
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
        public void setManualLimit(int pid, int uid, long limit) {
        }

        @Override
        public void setBudget(int pid, int uid, long budget) {
        }

        @Override
        public void close() {
        }

        @Override
        public void dump(PrintWriter pw) {
            pw.println("disabled");
        }

        // The Limiter when the feature is disabled does nothing.
        static class LimiterDisabled implements Limiter {
            @Override
            public void setPid(int pid) {
            }

            @Override
            public void onProcStateUpdated(@ProcessState int newState) {
            }

            @Override
            public void setManualLimit(long limit) {
            }

            @Override
            public void setBudget(long limit) {
            }
        }

        @Override
        @NonNull
        public Limiter newLimiter(int uid, @Nullable String pkg, @Nullable String name,
                @Nullable ManifestMemoryBudgets budgets) {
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

        @Nullable
        final ActivityManagerService mService;

        @Nullable
        ActivityManagerInternal mInternal;

        @Nullable
        private PccSandboxManagerInternal mPccSandboxManagerInternal;

        // Create a new Injector.  It is legal to create one with a null Context, for situations
        // where the injector is only needed to sample flags or configuration file values.
        Injector(@Nullable Context context, @Nullable ActivityManagerService service,
                 @Nullable ActivityManagerInternal internal) {
            mContext = context;
            mService = service;
            mInternal = internal;
        }

        // Create a new Injector.  It is legal to create one with a null Context, for situations
        // where the injector is only needed to sample flags or configuration file values.
        Injector(@Nullable Context context, @Nullable ActivityManagerService service) {
            this(context, service, (service != null) ? service.mInternal : null);
        }

        // Call this when the system is ready.  ActivityManagerService.mInternal may not be
        // initialized when the Injector is constructed, but the field will certainly be
        // initialized when onSystemReady() fires.  The code only re-initializes mInternal if it
        // is still null, and initializes mPccSandboxManagerInternal if the
        // enablePccAssistantEgress flag is enabled.
        void onSystemReady() {
            if (mInternal == null && mService != null) {
                mInternal = mService.mInternal;
            }
            if (android.app.privatecompute.flags.Flags.enablePccAssistantEgress()) {
                mPccSandboxManagerInternal =
                        LocalServices.getService(PccSandboxManagerInternal.class);
            }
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

        // Return the total memory in the system.
        long memTotal() {
            return MemoryLimiter.memTotal();
        }

        @NonNull
        List<PmgdConfigReader.WatchedProcess> readPmgdProcesses() {
            return PmgdConfigReader.readPmgdProcesses();
        }

        // True if memory limits apply at the UID level.  This may be overridden for testing.
        boolean limitUids() {
            return Flags.memoryLimiterUid();
        }

        // Fetch the package name for a PID.  The default behavior queries ActivityManager.
        @Nullable
        String getPackageNameForPid(int pid) {
            return mInternal.getPackageNameByPid(pid);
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
        void killProcess(int pid, int uid, KillRequest request) {
            int exitReason = android.app.Flags.memoryLimiterAppExitinfo()
                              ? ApplicationExitInfo.REASON_MEMORY_LIMITER
                              : ApplicationExitInfo.REASON_OTHER;
            int subReason = request.isGroupKill
                              ? ApplicationExitInfo.SUBREASON_KILL_UID
                              : ApplicationExitInfo.SUBREASON_KILL_PID;
            mInternal.killProcess(pid, exitReason, subReason, request.reason);
        }

        // Register a UID observer.  This implementation delegates to ActivityManagerService and
        // will throw an NPE if the service is null.  The implementation must be overridden in
        // test code if the test calls into this method.
        //
        // Registering a UID observer requires android.permission.PACKAGE_USAGE_STATS but this
        // call is entirely private to ActivityManagerService, which implicitly has the necessary
        // permissions.
        @SuppressWarnings("AndroidFrameworkRequiresPermission")
        void registerUidObserver(UidObserver observer) {
            // Register for UID process state change and exit events.
            final int flags = ActivityManager.UID_OBSERVER_PROCSTATE
                              | ActivityManager.UID_OBSERVER_GONE;
            mService.registerUidObserverForUids(observer,
                    flags, ActivityManager.PROCESS_STATE_UNKNOWN,
                    "android", null /* all uids */);
        }

        // Unregister a UID observer.  The default implementation delegates to
        // ActivityManagerService and will throw an NPE if the service is null.
        void unregisterUidObserver(UidObserver observer) {
            mService.unregisterUidObserver(observer);
        }

        // Report a state change on a UID.  This is only used in test programs, where it must be
        // overridden.  Without an override, it throws an IllegalStateException.
        void reportStateChange(int mUid, @ProcessState int newState) {
            throw new IllegalStateException("reportStateChange called");
        }

        // Return the Limiter for a pid.  This returns null if the pid cannot be found.  The pid
        // will not be found if the process has exited by the time this method is called.
        @Nullable
        Limiter limiterForPid(int pid) {
            synchronized (mService.mPidsSelfLocked) {
                final ProcessRecord app = mService.mPidsSelfLocked.get(pid);
                return (app != null) ? app.mMemoryLimiter : null;
            }
        }

        boolean isRestrictedPccUid(int uid, @Nullable String packageName) {
            if (!android.app.privatecompute.flags.Flags.enablePccAssistantEgress()) {
                return false;
            }
            if (!Process.isPrivateComputeCoreUid(uid)) {
                return false;
            }
            return mPccSandboxManagerInternal != null
                    && mPccSandboxManagerInternal.isRestrictedPccUid(uid, packageName);
        }

        /**
         * Return the WindowMetrics for computing display-scaled memory budgets.
         *
         * <p>Reads {@link DisplayInfo} directly from {@link DisplayManager} for the default
         * display so that when {@link DisplayManager.DisplayListener#onDisplayChanged} fires
         * during a runtime display resize (e.g. {@code wm size}), {@code MemoryLimiter} observes
         * the updated logical bounds and density immediately rather than reading a not-yet-updated
         * {@code mContext.getResources().getConfiguration()} snapshot via
         * {@link WindowManager#getMaximumWindowMetrics()}.
         */
        @Nullable
        WindowMetrics getWindowMetrics() {
            if (mContext == null) {
                return null;
            }
            DisplayManager dm = mContext.getSystemService(DisplayManager.class);
            if (dm != null) {
                try {
                    Display display = dm.getDisplay(Display.DEFAULT_DISPLAY);
                    if (display != null) {
                        DisplayInfo info = new DisplayInfo();
                        if (display.getDisplayInfo(info)
                                && info.logicalWidth > 0
                                && info.logicalHeight > 0) {
                            Rect bounds = new Rect(0, 0, info.logicalWidth, info.logicalHeight);
                            float density =
                                    info.logicalDensityDpi * DisplayMetrics.DENSITY_DEFAULT_SCALE;
                            return new WindowMetrics(bounds, WindowInsets.CONSUMED, density);
                        }
                    }
                } catch (Exception e) {
                    Slog.w(TAG, "Failed to get display info for window metrics: " + e);
                }
            }
            WindowManager wm = mContext.getSystemService(WindowManager.class);
            if (wm == null) {
                return null;
            }
            try {
                return wm.getMaximumWindowMetrics();
            } catch (Exception e) {
                Slog.w(TAG, "Failed to get maximum window metrics: " + e);
                return null;
            }
        }

        /**
         * Listener interface for runtime WindowMetrics / display updates.
         */
        interface WindowMetricsListener {
            void onWindowMetricsChanged();
        }

        private final Object mDisplayListenerLock = new Object();
        @GuardedBy("mDisplayListenerLock")
        private DisplayManager.DisplayListener mDisplayListener = null;
        @GuardedBy("mDisplayListenerLock")
        private WindowMetricsListener mWindowMetricsListener = null;

        /**
         * Register a listener for runtime WindowMetrics and display configuration updates.
         * Only called when at least one process or UID has an active display-scaled budget.
         */
        void registerWindowMetricsListener(
                @NonNull WindowMetricsListener listener) {
            synchronized (mDisplayListenerLock) {
                if (mDisplayListener == null) {
                    if (mContext == null) {
                        mWindowMetricsListener = null;
                        return;
                    }
                    DisplayManager dm = mContext.getSystemService(DisplayManager.class);
                    if (dm == null) {
                        mWindowMetricsListener = null;
                        return;
                    }
                    mDisplayListener = new DisplayManager.DisplayListener() {
                        @Override
                        public void onDisplayAdded(int displayId) {}

                        @Override
                        public void onDisplayRemoved(int displayId) {}

                        @Override
                        public void onDisplayChanged(int displayId) {
                            if (displayId == Display.DEFAULT_DISPLAY) {
                                final WindowMetricsListener l;
                                synchronized (mDisplayListenerLock) {
                                    l = mWindowMetricsListener;
                                }
                                if (l != null) {
                                    l.onWindowMetricsChanged();
                                }
                            }
                        }
                    };
                    Handler handler =
                            mService != null ? mService.mHandler : BackgroundThread.getHandler();
                    dm.registerDisplayListener(mDisplayListener, handler);
                }
                mWindowMetricsListener = listener;
            }
        }

        /**
         * Unregister the listener when no display-scaled budgets are active.
         */
        void unregisterWindowMetricsListener() {
            synchronized (mDisplayListenerLock) {
                mWindowMetricsListener = null;
                if (mDisplayListener != null && mContext != null) {
                    DisplayManager dm = mContext.getSystemService(DisplayManager.class);
                    if (dm != null) {
                        dm.unregisterDisplayListener(mDisplayListener);
                    }
                    mDisplayListener = null;
                }
            }
        }

        @VisibleForTesting
        boolean isWindowMetricsListenerRegistered() {
            synchronized (mDisplayListenerLock) {
                return mDisplayListener != null && mWindowMetricsListener != null;
            }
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

        /**
         * The global list of Limiters.  This list is queried in two situations: a limit is
         * breached (the list is queried for the associated Limiter) or a debug dumpsys is being
         * run.  Limiters are inserted when they become ready (which means their uid and pid are
         * known and will not change).  Limiters are removed if the underlying process is known to
         * have exited.  That only occurs for UID limiters; PID limiters are removed when the
         * limiter is GC'ed.
         */
        private static class LimiterMap {
            private final WeakHashMap<LimiterEnabled, Void> mLimiters = new WeakHashMap<>();

            void add(LimiterEnabled limiter) {
                synchronized (this) {
                    mLimiters.put(limiter, null);
                }
            }

            void remove(LimiterEnabled limiter) {
                synchronized (this) {
                    mLimiters.remove(limiter);
                }
            }

            // This method iterates across all of the current limiters to find a match, but it is
            // only called when a limit is breached.
            LimiterEnabled get(int uid, int pid) {
                synchronized (this) {
                    for (LimiterEnabled e : mLimiters.keySet()) {
                        if (e.mUid == uid && e.mPid == pid) {
                            return e;
                        }
                    }
                    return null;
                }
            }

            List<LimiterEnabled> getAll() {
                synchronized (this) {
                    return new ArrayList<>(mLimiters.keySet());
                }
            }

            // Return the size of the map, for short dumpsys status.
            int size() {
                synchronized (this) {
                    return mLimiters.size();
                }
            }
        }
        private final LimiterMap mLimiterMap = new LimiterMap();

        private static final Cleaner sCleaner = Cleaner.create();

        private static class DisplayScalingCleanup implements Runnable {
            private final ControllerEnabled mController;
            private final AtomicBoolean mActive;

            DisplayScalingCleanup(ControllerEnabled controller, AtomicBoolean active) {
                mController = controller;
                mActive = active;
            }

            @Override
            public void run() {
                if (mActive.getAndSet(false)) {
                    mController.updateWindowMetricsMonitoring(true, false);
                }
            }
        }

        private final Object mWindowMetricsLock = new Object();
        @GuardedBy("mWindowMetricsLock")
        private int mActiveDisplayScaledLimiters = 0;

        void updateWindowMetricsMonitoring(boolean wasActive, boolean isActive) {
            if (wasActive == isActive) {
                return;
            }
            synchronized (mWindowMetricsLock) {
                if (isActive) {
                    mActiveDisplayScaledLimiters++;
                    if (!mInjector.isWindowMetricsListenerRegistered()
                            && mActiveDisplayScaledLimiters > 0) {
                        mInjector.registerWindowMetricsListener(this::onWindowMetricsChanged);
                    }
                } else {
                    mActiveDisplayScaledLimiters--;
                    if (mActiveDisplayScaledLimiters <= 0) {
                        mActiveDisplayScaledLimiters = 0;
                        if (mInjector.isWindowMetricsListenerRegistered()) {
                            mInjector.unregisterWindowMetricsListener();
                        }
                    }
                }
            }
        }

        void onWindowMetricsChanged() {
            final WindowMetrics wm = mInjector.getWindowMetrics();
            if (wm == null) {
                return;
            }
            List<LimiterEnabled> all = mLimiterMap.getAll();
            for (LimiterEnabled limiter : all) {
                limiter.onWindowMetricsChanged(wm);
            }
        }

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
        final CopyOnWriteArrayList<String> mExemptList = new CopyOnWriteArrayList<>();

        // A mutex to ensure that the native layer is not closed underneath a call to dump().
        // dump() is the only operation against the native service that is not single-threaded.
        private final Object mDumpLock = new Object();

        // Local UidObserver
        class LimiterUidObserver extends UidObserver {
            // The list of active UID limiters, indexed by UID.
            private final SparseArray<LimiterEnabled> mLimiters = new SparseArray<>();

            private final AtomicInteger mStarted = new AtomicInteger(0);
            private final AtomicInteger mCurrent = new AtomicInteger(0);
            private final AtomicInteger mUpdated = new AtomicInteger(0);

            @Override
            public void onUidGone(int uid, boolean disabled) {
                synchronized (mLimiters) {
                    LimiterEnabled old = mLimiters.removeReturnOld(uid);
                    if (old != null) {
                        mCurrent.decrementAndGet();
                        mLimiterMap.remove(old);
                        synchronized (old) {
                            old.teardownLocked();
                        }
                    }
                }
                for (LimiterEnabled l : mLimiterMap.getAll()) {
                    if (l.mUid == uid) {
                        mLimiterMap.remove(l);
                        synchronized (l) {
                            l.teardownLocked();
                        }
                    }
                }
            }

            // Fetch a limiter with the two final parameters: the uid and the manifest budgets.
            // The manifest may be null - it is only used in the constructor if a limiter for the
            // uid is not found.
            private LimiterEnabled getLimiter(int uid, @Nullable ManifestMemoryBudgets manifest,
                                              @Nullable LimiterEnabled orig) {
                synchronized (mLimiters) {
                    LimiterEnabled limiter = mLimiters.get(uid);
                    if (limiter == null) {
                        final String pkg = mInjector.getPackageNameForUid(uid);
                        limiter = new LimiterEnabled(uid, pkg, null, true, manifest, orig);
                        mLimiters.put(uid, limiter);
                        mStarted.incrementAndGet();
                        mCurrent.incrementAndGet();
                    }
                    return limiter;
                }
            }

            // A convenience function: return a limiter regardless of the manifest.
            private LimiterEnabled getLimiter(int uid) {
                return getLimiter(uid, null, null);
            }

            @Override
            public void onUidStateChanged(int uid, int procState, long seqNum, int capability) {
                getLimiter(uid).onProcStateUpdated(procState);
            }

            // Set the manifest limits on a group.  This method is called when a PID limiter is
            // created, because that is when the manifest information is most easily found.
            // However, there is a race condition: a UidObserver event might have already occurred
            // for the UID.  That event will trigger the creation of a UID limiter with null
            // manifest information.  The existing UID limiter cannot be modified (the manifest
            // information is final), so this method replaces the existing limiter with a new one,
            // having the correct manifest information.
            public void setManifest(int uid, @Nullable ManifestMemoryBudgets manifest) {
                if (manifest == null) {
                    // If the incoming manifest is null there is no effect. Return immediately.
                    return;
                }
                final WindowMetrics wm = mInjector.getWindowMetrics();
                synchronized (mLimiters) {
                    LimiterEnabled limiter = getLimiter(uid, manifest, null);
                    if (limiter.hasConfiguredManifest()) {
                        // The limiter already has manifest information and we assume it's as good
                        // as the argument to this method.
                        return;
                    }
                    if (limiter.requiresWindowMetrics() && wm == null) {
                        // WindowMetrics is still not available to scale the budget.
                        return;
                    }
                    // The existing limiter is missing manifest information or had unscaled limits
                    // calculated before WindowMetrics became available. Remove it and
                    // recreate it with the correct information.
                    mLimiters.remove(uid);
                    mLimiterMap.remove(limiter);
                    synchronized (limiter) {
                        limiter.teardownLocked();
                    }
                    mCurrent.decrementAndGet();
                    mUpdated.incrementAndGet();
                    getLimiter(uid, manifest, limiter);
                }
                if (wm != null) {
                    for (LimiterEnabled l : mLimiterMap.getAll()) {
                        if (l.mUid == uid && !l.mIsUidLimiter) {
                            l.setManifestBudgets(manifest, wm);
                        }
                    }
                }
            }

            // Set a manual limit on a UID.  This is reached through a PID limiter, so the UID
            // limiter should always be available.
            public void setManualLimit(int uid, long limit) {
                getLimiter(uid).setManualLimit(limit);
            }

            // Set the dynamic limit on a UID.  In normal operation, there is always a UID limiter
            // available because the request comes from a process in the package.
            public void setBudget(int uid, long limit) {
                getLimiter(uid).setBudget(limit);
            }

            @Override
            public String toString() {
                return formatSimple("uid-started=%d uid-current=%d uid-updated=%d",
                        mStarted.get(), mCurrent.get(), mUpdated.get());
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

            mNative.set(initService(ControllerEnabled.this, mInjector.isTestMode()));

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
                                    startLimiter(service, pid, uid);
                                }
                            }

                            case MESSAGE_CONFIG -> {
                                if (msg.obj != null && !shouldIgnore(uid)) {
                                    Limits limit = (Limits) msg.obj;
                                    long mem = limit.memHigh;
                                    long swap = limit.swapHigh;
                                    long anonSwap = limit.anonSwap;
                                    if (pid == 0) {
                                        swap = LIMIT_IS_IGNORED;
                                    }
                                    configureLimiter(service, pid, uid, mem, swap, anonSwap, true);
                                }
                            }

                            case MESSAGE_IGNORE -> {
                                // This message is only issued during testing.  The MemoryLimiter
                                // will ignore all further configuration messages to this UID.  If
                                // the native layer is already watching any process in the UID, it
                                // will continue watching, and will respond to events.  However,
                                // the native layer immediately stops watching for UID events.
                                Boolean ignored = (Boolean) msg.obj;
                                if (ignored) {
                                    // If a uid is being ignored, stop watching it but do not
                                    // touch any limits that might be in place.  Do this before
                                    // updating mIgnoredUid, because test code monitors that value
                                    // to know that the command has completed.
                                    final long lim = LIMIT_IS_IGNORED;
                                    configureLimiter(service, 0, uid, lim, lim, lim, false);
                                }

                                String oldValue = ignoredUid();
                                // Normalize the UID to INVALID if no UID is being ignored.
                                mIgnoredUid.set(ignored ? uid : INVALID_UID);
                                Slog.i(TAG, "ignoring " + ignoredUid() + " was " + oldValue);
                            }

                            case MESSAGE_CLOSE -> {
                                shutdown();
                            }

                            case MESSAGE_KILL -> {
                                KillRequest request = (KillRequest) msg.obj;
                                if (mDisableKill) {
                                    Slog.i(TAG, "not killing process " + pid);
                                } else if (pid != 0) {
                                    Slog.w(TAG, "killing process " + pid);
                                    mInjector.killProcess(pid, uid, request);
                                } else {
                                    Slog.w(TAG, "killing application " + uid);
                                    // TODO (b/504140421) implement group kill.
                                }
                            }

                            case MESSAGE_INIT -> {
                                initializeExemptList();
                                updateRuntimeFlags(DeviceConfig.getProperties(DC_NAMESPACE,
                                                DISABLE_LIMITS_KEY, DISABLE_KILL_KEY));
                                if (mInjector.limitUids()) {
                                    mInjector.registerUidObserver(mUidObserver);
                                }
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
                            closeService(service);
                        }
                        if (mInjector.limitUids()) {
                            mInjector.unregisterUidObserver(mUidObserver);
                        }
                        unregisterForFlagUpdates();
                        mOpen = false;
                        Slog.i(TAG, "shutdown");
                    }
                };

            // Fetch the configuration and construct the correct ceiling limits. Note that
            // getConfiguration() accepts a null input.  The configuration is only used to
            // construct the ceiling ProcessLimits, but it is saved for later debug reporting.
            Configuration config = getConfiguration(mInjector.configFile(), mInjector.memTotal());
            mConfiguration = config;
            if (config != null) {
                // If there is a matching configuration, convert to limits.
                // System vendor configuration specifies visible (foreground) and notVisible
                // (background) limits. The perceptible bucket is unused by system limits (see
                // bucketForLimit) and is set to unlimited to prevent unintentional throttling.
                Limits visible = new Limits(config.memVisible, config.swapVisible);
                Limits perceptible = ProcessLimits.sUnlimitedLimits;
                Limits notVisible = new Limits(config.memNotVisible, config.swapNotVisible);
                mUserAppLimits = new ProcessLimits(visible, perceptible, notVisible);
            } else {
                // If there is no matching configuration, limits are disabled.  A disabled limit is
                // "max", and it is restored if a process sets its dynamic budget and then clears
                // its dynamic budget.
                mUserAppLimits = ProcessLimits.sDisabled;
            }
            // System apps are ignored.  MemoryLimiter does not touch the cgroup files.  This
            // means that dynamic budgets are sticky for system processes.
            mSystemAppLimits = ProcessLimits.sIgnored;
        }

        // Initialize the allow-list
        @VisibleForTesting
        void initializeExemptList() {
            Context context = mInjector.mContext;
            if (context == null) return;

            // Find the well-known exempt processes.
            String serviceStr = context.getString(com.android.internal.R.string
                    .config_defaultOnDeviceSandboxedInferenceService);
            if (serviceStr != null && !serviceStr.isEmpty()) {
                ComponentName componentName = ComponentName.unflattenFromString(serviceStr);
                if (componentName != null && componentName.getPackageName() != null) {
                    String pkg = componentName.getPackageName();
                    mExemptList.add(pkg);
                }
            }

            // Any process that is managed by pmgd is exempt from MemoryLimiter control.
            for (PmgdConfigReader.WatchedProcess process : mInjector.readPmgdProcesses()) {
                mExemptList.add(process.name());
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
            mInjector.onSystemReady();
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

        @Override
        public void setManualLimit(int pid, int uid, long limit) {
            if (pid != 0) {
                // Fetch the limiter for the pid.  Throw IllegalArgumentException if the pid is not
                // found.
                Limiter limiter = mInjector.limiterForPid(pid);
                if (limiter == null) {
                    throw new IllegalArgumentException("pid " + pid + " not found");
                }
                limiter.setManualLimit(limit);
            } else {
                mUidObserver.setManualLimit(uid, limit);
            }
        }

        @Override
        public void setBudget(int pid, int uid, long budget) {
            if (pid != 0) {
                // Fetch the limiter for the pid.  The limiter could be null if the process has
                // exited since this method was triggered.
                Limiter limiter = mInjector.limiterForPid(pid);
                if (limiter != null) {
                    limiter.setBudget(budget);
                }
            } else {
                mUidObserver.setBudget(uid, budget);
            }
        }

        // Allow burst of up to MAX_TOKENS reports in any period.
        static final int MAX_TOKENS = 8;

        // A period is 15 minutes.
        static final long TOKEN_PERIOD_MS = Duration.ofMinutes(15).toMillis();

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
         * LIMIT_TYPE_* constants.  The limit is the value of the limit that was breached.  The
         * native layer is not holding any locks when this function is called, so it is safe to
         * call back.  If the pid is zero then this is an over-limit event for the uid group.
         */
        @UsedByNative
        private void onLimitExceeded(int pid, int uid, int type, long limit) {
            final LimiterEnabled limiter = mLimiterMap.get(uid, pid);
            String pkg = null;
            String name = null;
            @ProcessState int state = ActivityManager.PROCESS_STATE_UNKNOWN;
            @LimitSource int source = LIMIT_SOURCE_UNKNOWN;
            long stateDuration = 0;
            if (limiter != null) {
                synchronized (limiter) {
                    pkg = limiter.mPkg;
                    name = limiter.mName;
                    state = limiter.mProcState;
                    source = limiter.mSource;
                    stateDuration = now() - limiter.mProcStateChangedMs;
                }
            }

            Slog.i(TAG, formatSimple("onLimitExceeded: pid=%d uid=%d type=%s limit=%s"
                            + " state=%s pkg=%s",
                            pid, uid, limitTypeToString(type), Limits.limStr(limit),
                            ActivityManager.procStateToString(state), pkg));

            // statsd logging is throttled to at most 104 events per day.
            if (shouldLogAtom()) {
                final boolean isGroup = (pid <= 0);
                MemcgProcMemoryUtil.MemcgMemoryStatSnapshot mem = isGroup
                        ? MemcgProcMemoryUtil.readMemcgUidStatSnapshot(uid)
                        : MemcgProcMemoryUtil.readMemcgProcessStatSnapshot(uid, pid);
                int atomState = ActivityManager.processStateAmToProto(state);
                FrameworkStatsLog.write(FrameworkStatsLog.MEMORY_LIMITER_OVER_LIMIT_EVENT,
                        uid,                            // uid
                        limitTypeToAtom(type),          // type
                        0,                              // limit_percent (deprecated)
                        limit,                          // limit_absolute
                        pid,                            // pid
                        limitSourceToAtom(source),      // source
                        isGroup,                        // is_group_event
                        atomState,                      // process_state
                        stateDuration,                  // time_in_state_ms
                        (mem != null) ? mem.anonInKiloBytes : -1,
                        (mem != null) ? mem.fileInKiloBytes : -1,
                        (mem != null) ? mem.totalKernelInKiloBytes : -1,
                        (mem != null) ? mem.shmemInKiloBytes : -1,
                        (mem != null) ? mem.fileMappedInKiloBytes : -1,
                        (mem != null) ? mem.memorySwapInKiloBytes : -1,
                        (mem != null) ? mem.memoryHighCount : -1);
            }

            // Release all limits.  This call is safe because the native layer is not
            // holding  any locks.
            if (type == LIMIT_TYPE_ANON_SWAP) {
                configureLimiter(mNative.get(), pid, uid, LIMIT_IS_DISABLED, LIMIT_IS_DISABLED,
                        LIMIT_IS_DISABLED, false);
            }

            // Forward to the next handler, which may be a test override.
            onLimitExceeded(pid, uid, type, limit, pkg, state);
        }

        // This method can be overridden by test clients to capture the full over-limit event
        // without profiling or killing the target.
        public void onLimitExceeded(int pid, int uid, int type, long limit, String pkg,
                @ProcessState int state) {
            if (type != LIMIT_TYPE_ANON_SWAP) {
                return;
            }

            try {
                if (android.os.profiling.Flags.systemTriggeredProfilingNew()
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
            if (pid == 0) {
                KillRequest request = new KillRequest("MemoryLimiter:AnonSwap", true);
                for (int p : getUidPids(uid)) {
                    killOnePid(p, uid, request);
                }
            } else {
                KillRequest request = new KillRequest("MemoryLimiter:AnonSwap", false);
                killOnePid(pid, uid, request);
            }
        }

        // Send a message to kill a single pid.  The only known reason is
        // "MemoryLimiter:AnonSwap".
        private void killOnePid(int pid, int uid, KillRequest request) {
            Message msg = mQueue.obtainMessage(MESSAGE_KILL, pid, uid, request);
            mQueue.sendMessageDelayed(msg, KILL_DELAY_MS);
        }

        @Override
        public void ignoreUid(int uid, boolean ignore) {
            sendCommand(MESSAGE_IGNORE, INVALID_PID, uid, Boolean.valueOf(ignore));
        }

        @Override
        public void close() {
            synchronized (mWindowMetricsLock) {
                if (mInjector.isWindowMetricsListenerRegistered()) {
                    mInjector.unregisterWindowMetricsListener();
                }
                mActiveDisplayScaledLimiters = 0;
            }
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

        // Print a limit.
        private void dumpLimit(PrintWriter pw, String label, Limits limit) {
            dumpLine(pw, formatSimple("%s: %s", label, limit.toString()));
        }

        @Override
        public void dump(PrintWriter pw) {
            final String stats;
            synchronized (mDumpLock) {
                final long service = mNative.get();
                stats = (service != 0) ? getStatistics(service) : "closed";
            }

            final boolean limiting = !mDisableLimits && (mConfiguration != null);
            final boolean killing = limiting && !mDisableKill && (mConfiguration != null);
            final String a = "enabled limits=%s killing=%s ignored=%s";
            dumpLine(pw, formatSimple(a, limiting, killing, ignoredUid()));
            dumpLimit(pw, "visible", mUserAppLimits.foreground);
            dumpLimit(pw, "not-visible", mUserAppLimits.background);
            dumpLine(pw, formatSimple("active=%d %s", mLimiterMap.size(), mUidObserver.toString()));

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

            // The uid that this instance controls.
            private final int mUid;

            // The package name as known at the time the UID was set.
            @Nullable
            private final String mPkg;

            // The process name as known at the time the process record was created.  This is null
            // for UID limiters.
            @Nullable
            private final String mName;

            // The pid that this instance controls.  If this is a UID limiter, the pid is always
            // zero (not INVALID_PID).  However, Limiter code should not test for a zero pid.  It
            // should always test mIsUidLimiter.
            private int mPid = INVALID_PID;

            // True if this is limiting UIDs, not PIDs.
            private final boolean mIsUidLimiter;

            // The last limit assigned to the process or UID;
            private Limits mLimit = null;

            // The last process state that was seen by this limiter.
            @GuardedBy("this")
            private @ProcessState int mProcState;

            // The time at which the process state changed to its current value, in millis
            @GuardedBy("this")
            private long mProcStateChangedMs;

            // No limits are applied until this flag goes true.
            @GuardedBy("this")
            private boolean mIsReady = false;

            // The baseline limits.  This may not be null.  The baseline limits are the manifest
            // limits, if defined, or the system limits.  To ensure the value is not null, it is
            // initialized to system app limits, but it will be updated when the UID is set.
            @NonNull
            private final ProcessLimits mBaseline;

            // The manifest budgets as provided by package manager.
            @Nullable
            @GuardedBy("this")
            private ManifestMemoryBudgets mManifestBudgets;

            // The budget from the manifest.  If not null, these override the baseline limits.
            @Nullable
            @GuardedBy("this")
            private ProcessLimits mManifest;

            // Override the system and manifest limits, if not null.
            @Nullable
            @GuardedBy("this")
            private ProcessLimits mDynamic;

            // Override all other limits, if not null.
            @Nullable
            @GuardedBy("this")
            private ProcessLimits mOverride;

            // The source of any limits.  All limiters have system limits, even if the limits are
            // unlimited and will never trigger an over-limit event.
            @GuardedBy("this")
            private @LimitSource int mSource = LIMIT_SOURCE_SYSTEM;

            // True if manifest budgets contain display-scaling attributes that could not be
            // scaled because WindowMetrics was null when evaluated.
            @GuardedBy("this")
            private boolean mRequiresWindowMetrics;

            // True if this limiter currently has an active display-scaled budget in effect.
            @GuardedBy("this")
            private boolean mDisplayScalingActive = false;
            private final AtomicBoolean mDisplayScalingActiveRef = new AtomicBoolean(false);

            LimiterEnabled(int uid, @Nullable String pkg, @Nullable String name,
                    boolean uidLimiter, @Nullable ManifestMemoryBudgets manifest,
                    @Nullable LimiterEnabled orig) {
                mUid = uid;
                mPkg = pkg;
                mName = name;
                mIsUidLimiter = uidLimiter;
                mPid = mIsUidLimiter ? 0 : INVALID_PID;
                mBaseline = baselineLimits();
                mManifestBudgets = manifest;
                final WindowMetrics wm = mInjector.getWindowMetrics();
                mRequiresWindowMetrics = (wm == null) && hasDisplayScaling(manifest);
                mManifest = manifestLimits(manifest, mBaseline, wm);
                if (orig != null) {
                    // Copy the state of the original limiter.  This is necessary when the UID
                    // limiter is upgraded with manifest information.  The state must be assigned
                    // before maybeStart() tries to set the first limit.
                    mProcState = orig.mProcState;
                    mProcStateChangedMs = orig.mProcStateChangedMs;
                    mDynamic = orig.mDynamic;
                    mOverride = orig.mOverride;
                } else {
                    mProcState = ActivityManager.PROCESS_STATE_UNKNOWN;
                    mProcStateChangedMs = now();
                }
                computeSource();
                sCleaner.register(this,
                        new DisplayScalingCleanup(ControllerEnabled.this,
                                mDisplayScalingActiveRef));
                maybeStart();
            }

            LimiterEnabled(int uid, @Nullable String pkg, @Nullable String name,
                    boolean uidLimiter, @Nullable ManifestMemoryBudgets manifest) {
                this(uid, pkg, name, uidLimiter, manifest, null);
            }

            // Two limiters are the same if their pid and uid are the same.
            @Override
            public boolean equals(Object o) {
                if (this == o) {
                    return true;
                } else if (o instanceof LimiterEnabled r) {
                    return mUid == r.mUid && mPid == r.mPid;
                }
                return false;
            }

            // The hash function respects the equality condition.
            @Override
            public int hashCode() {
                int hash = 17;
                hash = hash * 31 + mUid;
                hash = hash * 31 + mPid;
                return hash;
            }

            /**
             * Compute the baseline limits.  The core identification fields (mUid, mIsUidLimiter,
             * and mPkg) must be set.
             */
            @NonNull
            private ProcessLimits baselineLimits() {
                // Select the baseline limits.  Null limits means "do nothing".
                if (mUid < FIRST_APPLICATION_UID || isExempt(mPkg)) {
                    return mSystemAppLimits;
                } else if (mIsUidLimiter && !mInjector.limitUids()) {
                    // This is a UID limiter but we are not limiting UIDs.  This condition can
                    // only occur in test code, since if the flag is disabled, the feature does
                    // not even create UID limiters.
                    return mSystemAppLimits;
                } else if (mInjector.isRestrictedPccUid(mUid, mPkg)) {
                    return ProcessLimits.sRestrictedPccProcessLimits;
                } else {
                    // This is the right flavor of limiter (UID or PID).
                    return mUserAppLimits;
                }
            }

            private boolean hasDisplayScaling(@Nullable ManifestMemoryBudgets manifest) {
                if (manifest == null) {
                    return false;
                }
                MemoryBudgetInfo fb;
                MemoryBudgetInfo pb;
                MemoryBudgetInfo bb;
                if (mIsUidLimiter) {
                    fb = manifest.getPackageBudget(MemoryBudgetInfo.STATE_FOREGROUND);
                    pb = manifest.getPackageBudget(MemoryBudgetInfo.STATE_PERCEPTIBLE);
                    bb = manifest.getPackageBudget(MemoryBudgetInfo.STATE_BACKGROUND);
                } else {
                    fb = manifest.getProcessBudget(MemoryBudgetInfo.STATE_FOREGROUND);
                    pb = manifest.getProcessBudget(MemoryBudgetInfo.STATE_PERCEPTIBLE);
                    bb = manifest.getProcessBudget(MemoryBudgetInfo.STATE_BACKGROUND);
                }
                return isDisplayScaled(fb) || isDisplayScaled(pb) || isDisplayScaled(bb);
            }

            private static boolean isDisplayScaled(@Nullable MemoryBudgetInfo b) {
                return b != null && (b.getAdditionalBytesPerDisplayPixel() > 0
                        || b.getAdditionalMbPerDensity() > 0);
            }

            /**
             * Compute the manifest limits.  This returns null if there are no manifest budgets or
             * if budgets are not supported.
             */
            @Nullable
            private ProcessLimits manifestLimits(@Nullable ManifestMemoryBudgets manifest,
                                                 @NonNull ProcessLimits baseline,
                                                 @Nullable WindowMetrics wm) {
                if (!Flags.memoryLimiterSetsMemoryBudget()) {
                    return null;
                }
                if (manifest == null) {
                    return null;
                }
                MemoryBudgetInfo fb;
                MemoryBudgetInfo pb;
                MemoryBudgetInfo bb;

                if (mIsUidLimiter) {
                    fb = manifest.getPackageBudget(MemoryBudgetInfo.STATE_FOREGROUND);
                    pb = manifest.getPackageBudget(MemoryBudgetInfo.STATE_PERCEPTIBLE);
                    bb = manifest.getPackageBudget(MemoryBudgetInfo.STATE_BACKGROUND);
                } else {
                    fb = manifest.getProcessBudget(MemoryBudgetInfo.STATE_FOREGROUND);
                    pb = manifest.getProcessBudget(MemoryBudgetInfo.STATE_PERCEPTIBLE);
                    bb = manifest.getProcessBudget(MemoryBudgetInfo.STATE_BACKGROUND);
                }
                if (fb == null && pb == null && bb == null) {
                    return null;
                }
                // This is piecewise construction of the manifest limits.
                Limits fl = budgetLimit(fb, baseline.foreground(), wm);
                Limits pl = budgetLimit(pb, baseline.perceptible(), wm);
                Limits bl = budgetLimit(bb, baseline.background(), wm);
                return new ProcessLimits(fl, pl, bl);
            }

            /**
             * Given a MemoryBudgetInfo and a ceiling, return a suitable limits.
             * A null memory budget picks the ceiling limits.  A budget that
             * exceeds the ceiling is silently replaced by the ceiling.
             */
            @NonNull
            private static Limits budgetLimit(@Nullable MemoryBudgetInfo b, @NonNull Limits base,
                                              @Nullable WindowMetrics wm) {
                if (b == null) {
                    return base;
                }
                long budget = b.calculateBudgetInBytes(wm);
                return base.asBudget(budget);
            }

            /**
             * Compute the source of any limits.
             */
            @GuardedBy("this")
            private void computeSource() {
                if (mOverride != null) {
                    mSource = LIMIT_SOURCE_OVERRIDE;
                } else if (mDynamic != null) {
                    mSource = LIMIT_SOURCE_DYNAMIC;
                } else if (mManifest != null) {
                    mSource = LIMIT_SOURCE_MANIFEST;
                } else {
                    // By construction, the system limits are always present.
                    mSource = LIMIT_SOURCE_SYSTEM;
                }
            }

            /**
             * Return the set of limits that constrain the specified source.  This cannot be null
             * because there are always system limits.  The method finds the "nearest" set of
             * limits that constrain the input source.  If the input source is OVERRIDE then the
             * result will the first set that is not null, out of DYNAMIC, MANIFEST, and SYSTEM.
             * Similarly, if the input source is DYNAMIC, then the result be the first set that is
             * not null, out of MANIFEST and SYSTEM.
             */
            @GuardedBy("this")
            @NonNull
            private ProcessLimits baseLimits(@LimitSource int source) {
                if (source > LIMIT_SOURCE_DYNAMIC && mDynamic != null) {
                    return mDynamic;
                } else if (source > LIMIT_SOURCE_MANIFEST && mManifest != null) {
                    return mManifest;
                } else {
                    return mBaseline;
                }
            }

            /**
             * Update the "ready" state of the Limiter.  This is called whenever the pid or uid
             * changes, whenever the manual limits change, and whenever the manifest or dynamic
             * budgets change.  Return the final state of the flag.
             */
            private boolean updateIsReady() {
                mIsReady = (mIsUidLimiter || (mPid != INVALID_PID)) && (mUid != INVALID_UID);
                return mIsReady;
            }

            /**
             * Start managing the process if the object is ready.  This method is called whenever
             * the pid or uid changes.
             */
            private void maybeStart() {
                if (!updateIsReady()) return;
                mLimiterMap.add(this);
                mLimit = null;
                ControllerEnabled.this.setPidUid(mPid, mUid);
                synchronized (this) {
                    refreshLimitsLocked();
                    updateDisplayScalingActiveLocked();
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
                    // In the unusual case that the pid was valid but is about to change, remove
                    // the limiter from the map.  It will be put back in the map with the new pid
                    // if the new value is valid.
                    if (mIsReady) {
                        mLimiterMap.remove(this);
                        teardownLocked();
                    }
                    mPid = pid;
                    maybeStart();
                }
            }

            /**
             * Return the correct bucket for the proc state, given the current source of limits.
             */
            @GuardedBy("this")
            private @TargetBucket int getBucketLocked(@ProcessState int state) {
                return switch (mSource) {
                    case LIMIT_SOURCE_SYSTEM -> bucketForLimit(state);
                    case LIMIT_SOURCE_MANIFEST -> bucketForBudget(state);
                    case LIMIT_SOURCE_DYNAMIC -> bucketForBudget(state);
                    case LIMIT_SOURCE_OVERRIDE -> bucketForLimit(state);
                    default -> {
                        throw new IllegalStateException("invalid source " + mSource);
                    }
                };
            }

            /**
             * Return the limit set appropriate to the target bucket.  If the feature is disabled
             * at runtime, then a wide-open limit set is returned.  Otherwise, the limit
             * corresponding to the source is returned.
             */
            @GuardedBy("this")
            @Nullable
            private Limits getBucketLimitLocked(@TargetBucket int bucket) {
                if (mDisableLimits) {
                    return ProcessLimits.sDisabled.limitForBucket(bucket);
                }
                return switch (mSource) {
                    case LIMIT_SOURCE_SYSTEM -> mBaseline.limitForBucket(bucket);
                    case LIMIT_SOURCE_MANIFEST -> mManifest.limitForBucket(bucket);
                    case LIMIT_SOURCE_DYNAMIC -> mDynamic.limitForBucket(bucket);
                    case LIMIT_SOURCE_OVERRIDE -> mOverride.limitForBucket(bucket);
                    default -> {
                        throw new IllegalStateException("invalid source " + mSource);
                    }
                };
            }

            /**
             * Refresh the target in case the limits have changed. This does not update the target
             * unless the limits are now different.
             */
            @GuardedBy("this")
            void refreshLimitsLocked() {
                // Do not assign limits if the process is not ready.
                if (!mIsReady) return;

                final @TargetBucket int bucket = getBucketLocked(mProcState);
                final Limits newLimit = getBucketLimitLocked(bucket);
                if (newLimit != null && !Objects.equals(mLimit, newLimit)) {
                    mLimit = newLimit;
                    setLimit(mPid, mUid, mLimit);
                }
            }

            /**
             * React to a new procstate.  If the new process state requires a change to the limits,
             * the controller will be notified.
             */
            @Override
            public void onProcStateUpdated(@ProcessState int newState) {
                synchronized (this) {
                    // If there is no change to the proc state, this API does not trigger a change
                    // in limits.  Just return.
                    if (newState == mProcState) {
                        return;
                    }
                    // Remember the proc state in case this target goes over-limit.
                    mProcState = newState;
                    mProcStateChangedMs = now();
                    refreshLimitsLocked();
                    updateDisplayScalingActiveLocked();
                }
            }

            // Set or clear dynamic limits for the process.  It is the caller's responsibility to
            // ensure that the limits are valid.
            @VisibleForTesting
            void setDynamicLimits(@Nullable ProcessLimits proposed) {
                synchronized (this) {
                    mDynamic = proposed;
                    computeSource();
                    updateDisplayScalingActiveLocked();
                }
            }

            // Set or clear override limits for the process.  It is the caller's responsibility to
            // ensure that the limits are valid. This method is only used for testing.
            @VisibleForTesting
            void setOverrideLimits(@Nullable ProcessLimits proposed) {
                synchronized (this) {
                    mOverride = proposed;
                    computeSource();
                    updateDisplayScalingActiveLocked();
                }
            }

            synchronized boolean hasConfiguredManifest() {
                return mManifest != null && !mRequiresWindowMetrics;
            }

            synchronized boolean requiresWindowMetrics() {
                return mRequiresWindowMetrics;
            }

            void setManifestBudgets(@NonNull ManifestMemoryBudgets manifest,
                    @NonNull WindowMetrics wm) {
                synchronized (this) {
                    mManifestBudgets = manifest;
                    mRequiresWindowMetrics = false;
                    mManifest = manifestLimits(manifest, mBaseline, wm);
                    computeSource();
                    refreshLimitsLocked();
                    updateDisplayScalingActiveLocked();
                }
            }

            void onWindowMetricsChanged(@NonNull WindowMetrics wm) {
                synchronized (this) {
                    if (mManifestBudgets == null || !hasDisplayScaling(mManifestBudgets)) {
                        return;
                    }
                    mRequiresWindowMetrics = false;
                    mManifest = manifestLimits(mManifestBudgets, mBaseline, wm);
                    computeSource();
                    refreshLimitsLocked();
                    updateDisplayScalingActiveLocked();
                }
            }

            @GuardedBy("this")
            private boolean isDisplayScalingActiveLocked() {
                if (!mIsReady || mSource != LIMIT_SOURCE_MANIFEST || mManifestBudgets == null) {
                    return false;
                }
                final @TargetBucket int bucket = getBucketLocked(mProcState);
                if (bucket == BUCKET_IGNORED || bucket == BUCKET_CACHED
                        || bucket == BUCKET_UNLIMITED) {
                    return false;
                }
                final MemoryBudgetInfo info;
                if (mIsUidLimiter) {
                    info = switch (bucket) {
                        case BUCKET_FOREGROUND ->
                            mManifestBudgets.getPackageBudget(MemoryBudgetInfo.STATE_FOREGROUND);
                        case BUCKET_PERCEPTIBLE ->
                            mManifestBudgets.getPackageBudget(MemoryBudgetInfo.STATE_PERCEPTIBLE);
                        case BUCKET_BACKGROUND ->
                            mManifestBudgets.getPackageBudget(MemoryBudgetInfo.STATE_BACKGROUND);
                        default -> null;
                    };
                } else {
                    info = switch (bucket) {
                        case BUCKET_FOREGROUND ->
                            mManifestBudgets.getProcessBudget(MemoryBudgetInfo.STATE_FOREGROUND);
                        case BUCKET_PERCEPTIBLE ->
                            mManifestBudgets.getProcessBudget(MemoryBudgetInfo.STATE_PERCEPTIBLE);
                        case BUCKET_BACKGROUND ->
                            mManifestBudgets.getProcessBudget(MemoryBudgetInfo.STATE_BACKGROUND);
                        default -> null;
                    };
                }
                return isDisplayScaled(info);
            }

            @GuardedBy("this")
            private void updateDisplayScalingActiveLocked() {
                final boolean shouldBeActive = isDisplayScalingActiveLocked();
                if (mDisplayScalingActive != shouldBeActive) {
                    mDisplayScalingActive = shouldBeActive;
                    mDisplayScalingActiveRef.set(shouldBeActive);
                    updateWindowMetricsMonitoring(!shouldBeActive, shouldBeActive);
                }
            }

            @GuardedBy("this")
            void teardownLocked() {
                mIsReady = false;
                if (mDisplayScalingActive) {
                    mDisplayScalingActive = false;
                    mDisplayScalingActiveRef.set(false);
                    updateWindowMetricsMonitoring(true, false);
                }
            }

            /**
             * Override the existing limits with the new value.  Use LIMIT_IS_IGNORED to clear the
             * override.  This throws {@link InvalidLimitsException} and does not change the
             * manual limits if the requested limit would be clipped.  LIMIT_IS_DISABLED is
             * invalid.
             */
            @Override
            public void setManualLimit(long limit) {
                synchronized (this) {
                    if (limit == LIMIT_IS_IGNORED) {
                        // Clear the manual override.
                        setOverrideLimits(null);
                    } else {
                        Limits manual = new Limits(limit, limit);
                        ProcessLimits baseline = baseLimits(LIMIT_SOURCE_OVERRIDE);
                        ProcessLimits proposed = new ProcessLimits(manual, manual, manual);
                        if (!baseline.contains(proposed)) {
                            throw new InvalidLimitsException("manual limit "
                                    + Limits.limStr(limit) + " is too large");
                        }
                        setOverrideLimits(proposed);
                    }
                    refreshLimitsLocked();
                }
            }

            /**
             * Set a budget.  This sets the dynamic budget value.  The budget is constructed as a
             * limit on memory that is the same in all buckets.  The budget is always set but at
             * the end, if the requested budget was clipped by enclosing limits, an
             * {@link InvalidLimitsException} will be thrown.  LIMIT_IS_DISABLED is invalid.
             */
            @Override
            public void setBudget(long budget) {
                boolean accepted = true;
                synchronized (this) {
                    if (budget == LIMIT_IS_IGNORED) {
                        setDynamicLimits(null);
                    } else {
                        ProcessLimits reference = baseLimits(LIMIT_SOURCE_DYNAMIC);
                        accepted = reference.contains(budget);
                        setDynamicLimits(reference.withBudget(budget));
                    }
                    refreshLimitsLocked();
                }
                if (!accepted) {
                    throw new InvalidLimitsException("budget "
                            + Limits.limStr(budget) + " is too large");
                }
            }

            @Override
            public String toString() {
                return formatSimple("pid=%d uid=%d", mPid, mUid);
            }
        }

        @Override
        @NonNull
        public Limiter newLimiter(int uid, @Nullable String pkg, @Nullable String name,
                @Nullable ManifestMemoryBudgets budgets) {
            if (!Flags.memoryLimiterSetsMemoryBudget()) {
                // Clear the manifest information if the flag is disabled.  This is more efficient
                // than flag checks in the various places that check for manifest information.
                budgets = null;
            }
            // This is constructing a PID limiter.  Forward the manifest information to the UID
            // limiters.
            if (mInjector.limitUids()) {
                mUidObserver.setManifest(uid, budgets);
            }
            return new LimiterEnabled(uid, pkg, name, false, budgets);
        }
    }

    /**
     * Find a Configuration constructed from the best matching configuration LimitSet.  The best
     * match is the one with the largest "minimumRequiredMemTotal" value that is still below or
     * equal to memTotal, and whose "maximumAllowedMemTotal" (if specified) is greater than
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
            if (cfg.getMaximumAllowedMemTotal() != null) {
                long maxMemTotal = cfg.getMaximumAllowedMemTotal().longValue() * MB;
                if (memTotal >= maxMemTotal) {
                    continue;
                }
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

        } catch (FileNotFoundException e) {
            Slog.i(TAG, "no config file");
            return null;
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
     * Return the configuration that is suitable for the specified available memory.
     */
    @VisibleForTesting
    @Nullable
    static Configuration getConfiguration(long memTotal) {
        return getConfiguration(new Injector(null, null).configFile(), memTotal);
    }

    /**
     * Return the configuration that is suitable for the memory in the current system.
     */
    @VisibleForTesting
    @Nullable
    static Configuration getConfiguration() {
        return getConfiguration(memTotal());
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
        if (Flags.memoryLimiterLimitStack()) {
            Slog.i(TAG, "enabling because of stack flag");
            return true;
        }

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
        return isMemoryLimiterSupported(new Injector(null, null).configFile());
    }

    /**
     * Construct the default memory limiter.
     */
    private static Controller getDefaultController(Context context,
            @Nullable ActivityManagerService service) {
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
            return new ControllerEnabled(new Injector(context, service));
        }
    }

    /**
     * Create the default MemoryLimiter, based on the feature flag and the enclosing process.
     */
    static MemoryLimiter getDefaultMemoryLimiter(Context context,
            @Nullable ActivityManagerService service) {
        return new MemoryLimiter(getDefaultController(context, service));
    }

    /**
     * A record that collects the attributes needed by a Limiter.
     */
    record LimiterArgs(int uid, @Nullable String pkg, @Nullable String name,
            @Nullable ManifestMemoryBudgets budgets) {}

    /**
     * Return a new Limiter, extracting information from a ProcessRecord.
     */
    @NonNull
    Limiter newLimiter(@NonNull LimiterArgs args) {
        return mController.newLimiter(args.uid, args.pkg, args.name, args.budgets);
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
     * Set a manual override for the process with the specified PID or package with the specified
     * UID.  This throws an IllegalArgumentException if the pid is not found, and
     * InvalidLimitsException if the override value is illegal.
     */
    @VisibleForTesting
    void manualLimit(int pid, int uid, long limit) {
        mController.setManualLimit(pid, uid, limit);
    }

    @VisibleForTesting
    void manualLimit(int pid, long limit) {
        manualLimit(pid, 0, limit);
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
     * Set a dynamic budget on a process.  The function throws InvalidLimitsException if the
     * dynamic budget exceeds the manifest budget, if present, or the ceilings, if present.
     */
    void setProcessBudget(int pid, int uid, long budget) {
        checkArgument(pid > 0, "Process pid must be positive");
        checkArgument(uid > 0, "Process uid must be positive");
        checkArgument(budget >= 0, "Process budget must be greater than or equal to zero");
        mController.setBudget(pid, uid, budget);
    }

    /**
     * Set a dynamic budget for a package.  The function throws InvalidLimitsException if the
     * dynamic budget exceeds the manifest budget, if present, or the ceilings, if present.
     */
    void setPackageBudget(int uid, long budget) {
        checkArgument(uid > 0, "Process uid must be positive");
        checkArgument(budget >= 0, "Package budget must be greater than or equal to zero");
        mController.setBudget(0, uid, budget);
    }

    /**
     * Clear the dynamic budget on a process.  It is not an error if there is no dynamic budget.
     * Any manifest budget or system ceiling that was masked by the dynamic budget is resumed.
     */
    void clearProcessBudget(int pid, int uid) {
        checkArgument(pid > 0, "Process pid must be positive");
        checkArgument(uid > 0, "Process uid must be positive");
        mController.setBudget(pid, uid, LIMIT_IS_IGNORED);
    }

    /**
     * Clear the dynamic budget on a package.  It is not an error if there is no dynamic
     * budget. Any manifest budget or system ceiling that was masked by the dynamic budget is
     * resumed.
     */
    void clearPackageBudget(int uid) {
        checkArgument(uid > 0, "Process uid must be positive");
        mController.setBudget(0, uid, LIMIT_IS_IGNORED);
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
    private static native long initService(Controller controller, boolean testMode);

    /**
     * Release the native handler.
     */
    private static native void closeService(long service);

    /**
     * Inform the native layer that a process has started.  No profile is assigned to the process
     * but the native service prepares to monitor the process, if monitoring was enabled when the
     * native service was initialized.
     */
    private static native void startLimiter(long service, int pid, int uid);

    /**
     * Request that a process's memory.high and memory.swap.high be configured to the respective
     * limits.  Negative values for the limit mean "maximum memory".  If watch is true then the
     * process's memory events are monitored as well.  If watch is false, the native stops
     * monitoring memory events.
     * Note that the pid can be zero, in which case the object being configured is the UID cgroup.
     */
    private static native void configureLimiter(long service, int pid, int uid, long memHigh,
            long swapHigh, long anonSwap, boolean watch);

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
     * Supported files are "memory.events" and "memory.stat".  Note that "memory.stat" is not
     * fully parsed.
     *
     * @param file The name of the cgroup file.
     * @param data The contents of the cgroup file.
     * @return An array of longs representing the parsed data.
     */
    @VisibleForTesting
    static native @Nullable long[] testParseCgroup(String file, String data);

    /**
     * This is a test interface for MemoryLimiter-adjacent clients that must write to cgroup
     * files.  The sole purpose is to use the libprocessgroup APIs that generate cgroup paths.
     * The order of parameters is the same as in CgroupGetAttributePathForProcess(), which see for
     * documentation.  The function returns true on success.
     *
     * The function writes "value" to the path computed by CgroupGetAttributePathForProcess (pid
     * not equal to zero) or CgroupGetAttributePathForUser (pid equal to zero).  "file" is the
     * attr_name consumed by these functions.
     *
     * @param attr The attr_name of the file to be written.
     * @param uid The UID of the cgroup file to write.  This is the application UID.
     * @param pid The PID of the cgroup file to write.  A zero means write at the group level.
     * @param value The value to write to the cgroup file.  May not be null.
     * @return True if the write succeeds.
     */
    private static native boolean writeCgroupFile(String attr, int uid, int pid, String value);

    /**
     * Read the contents of a cgroup file.
     *
     * @param attr The attr_name of the file to be read.
     * @param uid The UID of the cgroup file.
     * @param pid The PID of the cgroup file. A zero means read at the group level.
     * @return The contents of the file, or null if the read fails.
     */
    private static native @Nullable String readCgroupFile(String attr, int uid, int pid);

    /**
     * A utility function to parse a string like "100MB", "512", or "3GB" into a long
     * representing bytes.  No unit means bytes. MB = 1024*1024, GB = 1024*1024*1024.
     *
     * @param sizeStr The input string.
     * @return The size in bytes.
     * @throws IllegalArgumentException if the format is invalid or the value is out of range.
     */
    private static long parseSizeToBytes(String sizeStr) {
        if (sizeStr == null || sizeStr.trim().isEmpty()) {
            throw new IllegalArgumentException("Input string cannot be null or empty.");
        }

        String normalized = sizeStr.trim().toUpperCase();

        long multiplier = 1L; // Default to bytes
        String numberPart = normalized;

        if (normalized.endsWith("GB")) {
            multiplier = GB;
            numberPart = normalized.substring(0, normalized.length() - 2).trim();
        } else if (normalized.endsWith("MB")) {
            multiplier = MB;
            numberPart = normalized.substring(0, normalized.length() - 2).trim();
        }

        long value;
        try {
            value = Long.parseLong(numberPart);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Invalid number: " + numberPart, e);
        }

        return value * multiplier;
    }

    // Enforce that the caller has the SET_PROCESS_LIMIT permission, or that this process is not a
    // system process.  The service may be null if the current process is not system_server.
    private void enforcePermission(ActivityManagerService service, @NonNull String what) {
        if (Process.myUid() == Process.SYSTEM_UID) {
            service.enforceCallingPermission(android.Manifest.permission.SET_PROCESS_LIMIT, what);
        }
    }

    /**
     * Process the 'am memory-limiter' command.  The argument is the ShellCommand that launched
     * this method.  Methods that are not functional on a disabled limiter emit a message but
     * do not fail.
     */
    int shellCommand(ActivityManagerService service, ShellCommand shell) {
        final PrintWriter pw = shell.getOutPrintWriter();
        final PrintWriter epw = shell.getErrPrintWriter();
        try {
            String cmd = shell.getNextArgRequired();
            switch (cmd) {
                case "ignore" -> {
                    enforcePermission(service, "memory-limiter ignore");
                    if (!mController.isEnabled()) {
                        pw.println("memory-limiter is disabled");
                        return 0;
                    }

                    String uidString = shell.getNextArgRequired();
                    if (Objects.equals(uidString, "none")) {
                        ignoreUid(MemoryLimiter.ALL_UIDS, false);
                    } else if (Objects.equals(uidString, "all")) {
                        ignoreUid(MemoryLimiter.ALL_UIDS, true);
                    } else {
                        try {
                            final int uid = Integer.parseInt(uidString);
                            if (uid < 0) {
                                epw.println("Invalid UID: \"" + uidString + "\"");
                                return -1;
                            }
                            ignoreUid(uid, true);
                        } catch (NumberFormatException e) {
                            epw.println("Invalid UID: \"" + uidString + "\"");
                            return -1;
                        }
                    }
                }

                case "manual" -> {
                    enforcePermission(service, "memory-limiter manual");

                    if (!mController.isEnabled()) {
                        pw.println("memory-limiter is disabled");
                        return 0;
                    }

                    int pid = 0;
                    int uid = 0;
                    boolean isUidLimit = false;
                    boolean isPidLimit = false;
                    String opt;
                    while ((opt = shell.getNextOption()) != null) {
                        if (opt.equals("-u")) {
                            String uidStr = shell.getNextArgRequired();
                            try {
                                uid = Integer.parseInt(uidStr);
                                isUidLimit = true;
                            } catch (NumberFormatException e) {
                                epw.println("Invalid UID: \"" + uidStr + "\"");
                                return -1;
                            }
                        } else if (opt.equals("-p")) {
                            String pidStr = shell.getNextArgRequired();
                            try {
                                pid = Integer.parseInt(pidStr);
                                isPidLimit = true;
                            } catch (NumberFormatException e) {
                                epw.println("Invalid PID: \"" + pidStr + "\"");
                                return -1;
                            }
                        } else {
                            epw.println("Error: Unknown option: " + opt);
                            return -1;
                        }
                    }
                    if (!isUidLimit && !isPidLimit) {
                        String pidStr = shell.getNextArgRequired();
                        try {
                            pid = Integer.parseInt(pidStr);
                        } catch (NumberFormatException e) {
                            epw.println("Invalid PID: \"" + pidStr + "\"");
                            return -1;
                        }
                    }
                    String limitStr = shell.getNextArgRequired();
                    long limit;
                    if ("none".equals(limitStr)) {
                        limit = MemoryLimiter.LIMIT_IS_IGNORED;
                    } else {
                        try {
                            limit = parseSizeToBytes(limitStr);
                            if (limit <= 0) {
                                epw.println("Invalid limit: \"" + limitStr + "\"");
                                return -1;
                            }
                            // Back-compatibility hack: If the value is small enough then assume
                            // the legacy behavior of default units of MB.
                            if (limit < LEGACY_MANUAL_LIMIT) {
                                Slog.i(TAG, "interpreting manual limit " + limit + " as MB");
                                limit *= MB;
                            }
                        } catch (Exception e) {
                            epw.println("Invalid limit: \"" + limitStr + "\"");
                            return -1;
                        }
                    }

                    try {
                        manualLimit(pid, uid, limit);
                    } catch (InvalidLimitsException e) {
                        epw.println("Error: invalid limit: " + e.getMessage());
                        return -1;
                    } catch (IllegalArgumentException e) {
                        epw.println("Error: invalid arguments: " + e.getMessage());
                        return -1;
                    }
                }

                // This is an internal API meant only to support MemoryLimiter-adjacent CTS tests.
                // It is not guaranteed to be stable across releases.  Because this is an internal
                // command, there is limited help for error handling.  Also, this command is not
                // described in the shell help.
                case "write-cgroup-file" -> {
                    enforcePermission(service, "memory-limiter write-cgroup-file");

                    String attr = shell.getNextArgRequired();
                    if (attr.isEmpty()) {
                        epw.println("Error: empty attr");
                        return -1;
                    }
                    // The list of legal attr_names.  This is an interactive shell command; so a
                    // simple array is sufficiently performant.
                    String[] permitted = { "MemHigh" };
                    if (!Arrays.asList(permitted).contains(attr)) {
                        epw.println("Error: invalid attr");
                        return -1;
                    }

                    int uid;
                    String uidStr = shell.getNextArgRequired();
                    try {
                        uid = Integer.parseInt(uidStr);
                        if (uid < 0) {
                            epw.println("Error: invalid uid");
                            return -1;
                        }
                    } catch (NumberFormatException e) {
                        epw.println("Error: invalid uid: " + uidStr);
                        return -1;
                    }

                    int pid = 0;
                    String arg3 = shell.getNextArgRequired();
                    String value;
                    if (shell.peekNextArg() != null) {
                        try {
                            pid = Integer.parseInt(arg3);
                            if (pid < 0) {
                                epw.println("Error: invalid pid");
                                return -1;
                            }
                        } catch (NumberFormatException e) {
                            epw.println("Error: invalid pid: " + arg3);
                            return -1;
                        }
                        value = shell.getNextArgRequired();
                    } else {
                        value = arg3;
                    }

                    if (value.isEmpty()) {
                        epw.println("Error: empty value");
                        return -1;
                    }
                    if (!writeCgroupFile(attr, uid, pid, value)) {
                        epw.println("Error: write failed");
                        return -1;
                    }
                    return 0;
                }

                case "read-cgroup-file" -> {
                    enforcePermission(service, "memory-limiter read-cgroup-file");

                    String attr = shell.getNextArgRequired();
                    if (attr.isEmpty()) {
                        epw.println("Error: empty attr");
                        return -1;
                    }
                    String[] permitted = { "MemCurrent", "MemHigh" };
                    if (!Arrays.asList(permitted).contains(attr)) {
                        epw.println("Error: invalid attr");
                        return -1;
                    }

                    int uid;
                    String uidStr = shell.getNextArgRequired();
                    try {
                        uid = Integer.parseInt(uidStr);
                        if (uid < 0) {
                            epw.println("Error: invalid uid");
                            return -1;
                        }
                    } catch (NumberFormatException e) {
                        epw.println("Error: invalid uid: " + uidStr);
                        return -1;
                    }

                    int pid = 0;
                    String pidStr = shell.getNextArg();
                    if (pidStr != null) {
                        try {
                            pid = Integer.parseInt(pidStr);
                            if (pid < 0) {
                                epw.println("Error: invalid pid");
                                return -1;
                            }
                        } catch (NumberFormatException e) {
                            epw.println("Error: invalid pid: " + pidStr);
                            return -1;
                        }
                    }

                    String result = readCgroupFile(attr, uid, pid);
                    if (result == null) {
                        epw.println("Error: read failed");
                        return -1;
                    }
                    pw.println(result);
                    return 0;
                }

                case "status" -> {
                    if (Objects.equals("version", shell.peekNextArg())) {
                        // Consume the argument.
                        shell.getNextArg();

                        // This is a special escape that external applications can use to identify
                        // the release level of the MemoryLimiter.  The version number is
                        // informal, but it should increment whenever a test client needs to be
                        // aware of a behavioral change in the MemoryLimiter.
                        if (mController.isEnabled()) {
                            // The new "manual" command is supported.
                            pw.println("1");
                        } else {
                            // The special version for disabled MemoryLimiters.
                            pw.println("0");
                        }
                    } else {
                        dump(pw);
                    }
                }

                case "help" -> {
                    showHelp(pw);
                }

                default -> {
                    epw.println("Error: unknown sub-command \"" + cmd + "\"");
                    return -1;
                }
            }
        } catch (IllegalArgumentException e) {
            epw.println("Error: " + e.getMessage());
            return -1;
        }
        return 0;
    }

    /**
     * Display help for the 'am memory-limiter' shell command.
     */
    static void showHelp(PrintWriter pw) {
        pw.println("  memory-limiter <SUBCOMMAND>");
        pw.println("      status: report the status of the limiter.");
        pw.println("      ignore <UID|none|all>: do not configure limits for the UID.");
        pw.println("          none: resume normal operation for all UIDs.");
        pw.println("          all: ignore all processes (disable limiting globally).");
        pw.println("      manual [-u <UID> | [-p] <PID>] <SIZE|none>: set a manual memory limit"
                + " for a process or a UID.");
        pw.println("          -u <UID>: apply the limit to all processes in the UID.");
        pw.println("          -p <PID>: apply the limit to the process with PID.");
        pw.println("          SIZE: absolute memory limit (integer)."
                + " May be suffixed with MB or GB.");
        pw.println("          none: remove the manual limit override.");
        pw.format("          For back-compat: a SIZE less than %d with no suffix is "
                + "interpreted as MB.\n", LEGACY_MANUAL_LIMIT);
    }
}
