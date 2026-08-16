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

package com.android.server.am;

import static android.app.ActivityManager.UidFrozenStateChangedCallback.UID_FROZEN_STATE_FROZEN;
import static android.app.ActivityManager.UidFrozenStateChangedCallback.UID_FROZEN_STATE_UNFROZEN;
import static android.app.ActivityManagerInternal.OOM_ADJ_REASON_ACTIVITY;
import static android.app.ActivityManagerInternal.OOM_ADJ_REASON_ALLOWLIST;
import static android.app.ActivityManagerInternal.OOM_ADJ_REASON_BACKUP;
import static android.app.ActivityManagerInternal.OOM_ADJ_REASON_BATCH_UPDATE_REQUEST;
import static android.app.ActivityManagerInternal.OOM_ADJ_REASON_BIND_SERVICE;
import static android.app.ActivityManagerInternal.OOM_ADJ_REASON_COMPONENT_DISABLED;
import static android.app.ActivityManagerInternal.OOM_ADJ_REASON_EXECUTING_SERVICE;
import static android.app.ActivityManagerInternal.OOM_ADJ_REASON_FINISH_RECEIVER;
import static android.app.ActivityManagerInternal.OOM_ADJ_REASON_FOLLOW_UP;
import static android.app.ActivityManagerInternal.OOM_ADJ_REASON_GET_PROVIDER;
import static android.app.ActivityManagerInternal.OOM_ADJ_REASON_PROCESS_BEGIN;
import static android.app.ActivityManagerInternal.OOM_ADJ_REASON_PROCESS_END;
import static android.app.ActivityManagerInternal.OOM_ADJ_REASON_RECONFIGURATION;
import static android.app.ActivityManagerInternal.OOM_ADJ_REASON_REMOVE_PROVIDER;
import static android.app.ActivityManagerInternal.OOM_ADJ_REASON_REMOVE_TASK;
import static android.app.ActivityManagerInternal.OOM_ADJ_REASON_RESTRICTION_CHANGE;
import static android.app.ActivityManagerInternal.OOM_ADJ_REASON_SERVICE_BINDER_CALL;
import static android.app.ActivityManagerInternal.OOM_ADJ_REASON_SHELL;
import static android.app.ActivityManagerInternal.OOM_ADJ_REASON_SHORT_FGS_TIMEOUT;
import static android.app.ActivityManagerInternal.OOM_ADJ_REASON_START_RECEIVER;
import static android.app.ActivityManagerInternal.OOM_ADJ_REASON_START_SERVICE;
import static android.app.ActivityManagerInternal.OOM_ADJ_REASON_STOP_SERVICE;
import static android.app.ActivityManagerInternal.OOM_ADJ_REASON_SYSTEM_INIT;
import static android.app.ActivityManagerInternal.OOM_ADJ_REASON_UID_IDLE;
import static android.app.ActivityManagerInternal.OOM_ADJ_REASON_UI_VISIBILITY;
import static android.app.ActivityManagerInternal.OOM_ADJ_REASON_UNBIND_SERVICE;
import static android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND;
import static android.os.PerfettoCategories.FREEZER_CATEGORY;
import static android.os.PerfettoCategories.FREEZER_TRACK_NAME;

import static com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidFreezerEvent.FROZEN_DUR_MS;
import static com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidFreezerEvent.PID;
import static com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidFreezerEvent.UID;
import static com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidFreezerEvent.UNFREEZE_REASON;
import static com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidFreezerEvent.UNFROZEN_DUR_MS;
import static com.android.internal.FrameworksBaseTrackEventOuterClass.FrameworksBaseTrackEvent.FREEZER_EVENT;
import static com.android.server.am.ActivityManagerDebugConfig.DEBUG_COMPACTION;
import static com.android.server.am.ActivityManagerDebugConfig.DEBUG_FREEZER;
import static com.android.server.am.ActivityManagerDebugConfig.DEBUG_WRITEBACK;
import static com.android.server.am.ActivityManagerDebugConfig.TAG_AM;
import static com.android.server.am.psc.Constants.CACHED_APP_MAX_ADJ;
import static com.android.server.am.psc.Constants.CACHED_APP_MIN_ADJ;
import static com.android.server.am.psc.Constants.PERCEPTIBLE_APP_ADJ;

import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.RequiresNoPermission;
import android.annotation.UptimeMillisLong;
import android.app.ActivityManager;
import android.app.ActivityManagerInternal.FrozenProcessListener;
import android.app.ActivityManagerInternal.OomAdjReason;
import android.app.ActivityThread;
import android.app.AlarmManager;
import android.app.ApplicationExitInfo;
import android.app.ApplicationExitInfo.Reason;
import android.app.ApplicationExitInfo.SubReason;
import android.app.IApplicationThread;
import android.content.pm.ApplicationInfo;
import android.content.res.Resources;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.FileUtils;
import android.os.Handler;
import android.os.IBinder;
import android.os.IMmd;
import android.os.IMmdProcessWritebackCallback;
import android.os.Message;
import android.os.ParcelFileDescriptor;
import android.os.PowerManagerInternal;
import android.os.Process;
import android.os.RemoteException;
import android.os.ServiceManager;
import android.os.SystemClock;
import android.os.Trace;
import android.provider.DeviceConfig;
import android.provider.DeviceConfig.OnPropertiesChangedListener;
import android.provider.DeviceConfig.Properties;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.EventLog;
import android.util.IntArray;
import android.util.Pair;
import android.util.Slog;
import android.util.SparseArray;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.Keep;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.dev.perfetto.sdk.PerfettoTrace;
import com.android.internal.os.BinderfsStatsReader;
import com.android.internal.os.KernelAllocationStats;
import com.android.internal.os.ProcLocksReader;
import com.android.internal.util.FrameworkStatsLog;
import com.android.server.ServiceThread;
import com.android.server.am.compaction.CompactionStatsManager;
import com.android.server.am.compaction.SingleCompactionStats;
import com.android.server.am.psc.Constants.OomAdjust;
import com.android.server.am.psc.OomAdjuster;

import dalvik.annotation.optimization.NeverCompile;

import java.io.File;
import java.io.FileDescriptor;
import java.io.IOException;
import java.io.PrintWriter;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.Executor;

public class CachedAppOptimizer {

    // Flags stored in the DeviceConfig API.
    @VisibleForTesting static final String KEY_USE_COMPACTION = "use_compaction";
    @VisibleForTesting static final String KEY_USE_FREEZER = "use_freezer";
    @VisibleForTesting static final String KEY_COMPACT_THROTTLE_1 = "compact_throttle_1";
    @VisibleForTesting static final String KEY_COMPACT_THROTTLE_2 = "compact_throttle_2";
    @VisibleForTesting static final String KEY_COMPACT_THROTTLE_3 = "compact_throttle_3";
    @VisibleForTesting static final String KEY_COMPACT_THROTTLE_4 = "compact_throttle_4";
    @VisibleForTesting static final String KEY_COMPACT_THROTTLE_5 = "compact_throttle_5";
    @VisibleForTesting static final String KEY_COMPACT_THROTTLE_6 = "compact_throttle_6";
    @VisibleForTesting static final String KEY_ZRAM_WRITEBACK_ENABLED = "zram_writeback_enabled";
    @VisibleForTesting static final String KEY_ZRAM_WRITEBACK_FORCE_DISABLE_ALARM_MANAGER =
            "zram_writeback_force_disable_alarm_manager";
    @VisibleForTesting static final String KEY_ZRAM_WRITEBACK_WAIT_SECONDS =
            "zram_writeback_wait_seconds";
    @VisibleForTesting static final String KEY_ZRAM_WRITEBACK_OOM_ADJ =
            "zram_writeback_oom_adj";
    @VisibleForTesting static final String KEY_ZRAM_WRITEBACK_THRESHOLD_KB =
            "zram_writeback_threshold_kb";
    @VisibleForTesting static final String KEY_ZRAM_WRITEBACK_GPU_MEM_THRESHOLD_KB =
            "zram_writeback_gpu_mem_threshold_kb";
    @VisibleForTesting static final String KEY_ZRAM_WRITEBACK_DMABUF_MEM_THRESHOLD_KB =
            "zram_writeback_dmabuf_mem_threshold_kb";
    @VisibleForTesting static final String KEY_COMPACT_THROTTLE_MIN_OOM_ADJ =
            "compact_throttle_min_oom_adj";
    @VisibleForTesting static final String KEY_COMPACT_THROTTLE_MAX_OOM_ADJ =
            "compact_throttle_max_oom_adj";
    @VisibleForTesting static final String KEY_COMPACT_STATSD_SAMPLE_RATE =
            "compact_statsd_sample_rate";
    @VisibleForTesting static final String KEY_FREEZER_STATSD_SAMPLE_RATE =
            "freeze_statsd_sample_rate";
    @VisibleForTesting static final String KEY_COMPACT_FULL_RSS_THROTTLE_KB =
            "compact_full_rss_throttle_kb";
    @VisibleForTesting static final String KEY_COMPACT_FULL_DELTA_RSS_THROTTLE_KB =
            "compact_full_delta_rss_throttle_kb";
    @VisibleForTesting static final String KEY_COMPACT_PROC_STATE_THROTTLE =
            "compact_proc_state_throttle";
    @VisibleForTesting static final String KEY_FREEZER_DEBOUNCE_TIMEOUT =
            "freeze_debounce_timeout";
    @VisibleForTesting static final String KEY_FREEZER_EXEMPT_INST_PKG =
            "freeze_exempt_inst_pkg";
    @VisibleForTesting static final String KEY_FREEZER_BINDER_ENABLED =
            "freeze_binder_enabled";
    @VisibleForTesting static final String KEY_FREEZER_BINDER_DIVISOR =
            "freeze_binder_divisor";
    @VisibleForTesting static final String KEY_FREEZER_BINDER_OFFSET =
            "freeze_binder_offset";
    @VisibleForTesting static final String KEY_FREEZER_BINDER_THRESHOLD =
            "freeze_binder_threshold";
    @VisibleForTesting static final String KEY_FREEZER_BINDER_CALLBACK_ENABLED =
            "freeze_binder_callback_enabled";
    @VisibleForTesting static final String KEY_FREEZER_BINDER_CALLBACK_THROTTLE =
            "freeze_binder_callback_throttle";
    @VisibleForTesting static final String KEY_FREEZER_BINDER_ASYNC_THRESHOLD =
            "freeze_binder_async_threshold";

    // LINT.IfChange(UnfreezeReasonCode)
    static final int UNFREEZE_REASON_NONE =
            FrameworkStatsLog.APP_FREEZE_CHANGED__UNFREEZE_REASON_V2__UFR_NONE;
    static final int UNFREEZE_REASON_ACTIVITY =
            FrameworkStatsLog.APP_FREEZE_CHANGED__UNFREEZE_REASON_V2__UFR_ACTIVITY;
    static final int UNFREEZE_REASON_FINISH_RECEIVER =
            FrameworkStatsLog.APP_FREEZE_CHANGED__UNFREEZE_REASON_V2__UFR_FINISH_RECEIVER;
    static final int UNFREEZE_REASON_START_RECEIVER =
            FrameworkStatsLog.APP_FREEZE_CHANGED__UNFREEZE_REASON_V2__UFR_START_RECEIVER;
    static final int UNFREEZE_REASON_BIND_SERVICE =
            FrameworkStatsLog.APP_FREEZE_CHANGED__UNFREEZE_REASON_V2__UFR_BIND_SERVICE;
    static final int UNFREEZE_REASON_UNBIND_SERVICE =
            FrameworkStatsLog.APP_FREEZE_CHANGED__UNFREEZE_REASON_V2__UFR_UNBIND_SERVICE;
    static final int UNFREEZE_REASON_START_SERVICE =
            FrameworkStatsLog.APP_FREEZE_CHANGED__UNFREEZE_REASON_V2__UFR_START_SERVICE;
    static final int UNFREEZE_REASON_GET_PROVIDER =
            FrameworkStatsLog.APP_FREEZE_CHANGED__UNFREEZE_REASON_V2__UFR_GET_PROVIDER;
    static final int UNFREEZE_REASON_REMOVE_PROVIDER =
            FrameworkStatsLog.APP_FREEZE_CHANGED__UNFREEZE_REASON_V2__UFR_REMOVE_PROVIDER;
    static final int UNFREEZE_REASON_UI_VISIBILITY =
            FrameworkStatsLog.APP_FREEZE_CHANGED__UNFREEZE_REASON_V2__UFR_UI_VISIBILITY;
    static final int UNFREEZE_REASON_ALLOWLIST =
            FrameworkStatsLog.APP_FREEZE_CHANGED__UNFREEZE_REASON_V2__UFR_ALLOWLIST;
    static final int UNFREEZE_REASON_PROCESS_BEGIN =
            FrameworkStatsLog.APP_FREEZE_CHANGED__UNFREEZE_REASON_V2__UFR_PROCESS_BEGIN;
    static final int UNFREEZE_REASON_PROCESS_END =
            FrameworkStatsLog.APP_FREEZE_CHANGED__UNFREEZE_REASON_V2__UFR_PROCESS_END;
    static final int UNFREEZE_REASON_TRIM_MEMORY =
            FrameworkStatsLog.APP_FREEZE_CHANGED__UNFREEZE_REASON_V2__UFR_TRIM_MEMORY;
    static final int UNFREEZE_REASON_PING =
            FrameworkStatsLog.APP_FREEZE_CHANGED__UNFREEZE_REASON_V2__UFR_PING;
    static final int UNFREEZE_REASON_FILE_LOCKS =
            FrameworkStatsLog.APP_FREEZE_CHANGED__UNFREEZE_REASON_V2__UFR_FILE_LOCKS;
    static final int UNFREEZE_REASON_FILE_LOCK_CHECK_FAILURE =
            FrameworkStatsLog.APP_FREEZE_CHANGED__UNFREEZE_REASON_V2__UFR_FILE_LOCK_CHECK_FAILURE;
    static final int UNFREEZE_REASON_BINDER_TXNS =
            FrameworkStatsLog.APP_FREEZE_CHANGED__UNFREEZE_REASON_V2__UFR_BINDER_TXNS;
    static final int UNFREEZE_REASON_FEATURE_FLAGS =
            FrameworkStatsLog.APP_FREEZE_CHANGED__UNFREEZE_REASON_V2__UFR_FEATURE_FLAGS;
    static final int UNFREEZE_REASON_SHORT_FGS_TIMEOUT =
            FrameworkStatsLog.APP_FREEZE_CHANGED__UNFREEZE_REASON_V2__UFR_SHORT_FGS_TIMEOUT;
    static final int UNFREEZE_REASON_SYSTEM_INIT =
            FrameworkStatsLog.APP_FREEZE_CHANGED__UNFREEZE_REASON_V2__UFR_SYSTEM_INIT;
    static final int UNFREEZE_REASON_BACKUP =
            FrameworkStatsLog.APP_FREEZE_CHANGED__UNFREEZE_REASON_V2__UFR_BACKUP;
    static final int UNFREEZE_REASON_SHELL =
            FrameworkStatsLog.APP_FREEZE_CHANGED__UNFREEZE_REASON_V2__UFR_SHELL;
    static final int UNFREEZE_REASON_REMOVE_TASK =
            FrameworkStatsLog.APP_FREEZE_CHANGED__UNFREEZE_REASON_V2__UFR_REMOVE_TASK;
    static final int UNFREEZE_REASON_UID_IDLE =
            FrameworkStatsLog.APP_FREEZE_CHANGED__UNFREEZE_REASON_V2__UFR_UID_IDLE;
    static final int UNFREEZE_REASON_STOP_SERVICE =
            FrameworkStatsLog.APP_FREEZE_CHANGED__UNFREEZE_REASON_V2__UFR_STOP_SERVICE;
    static final int UNFREEZE_REASON_EXECUTING_SERVICE =
            FrameworkStatsLog.APP_FREEZE_CHANGED__UNFREEZE_REASON_V2__UFR_EXECUTING_SERVICE;
    static final int UNFREEZE_REASON_RESTRICTION_CHANGE =
            FrameworkStatsLog.APP_FREEZE_CHANGED__UNFREEZE_REASON_V2__UFR_RESTRICTION_CHANGE;
    static final int UNFREEZE_REASON_COMPONENT_DISABLED =
            FrameworkStatsLog.APP_FREEZE_CHANGED__UNFREEZE_REASON_V2__UFR_COMPONENT_DISABLED;
    static final int UNFREEZE_REASON_OOM_ADJ_FOLLOW_UP =
            FrameworkStatsLog.APP_FREEZE_CHANGED__UNFREEZE_REASON_V2__UFR_OOM_ADJ_FOLLOW_UP;
    static final int UNFREEZE_REASON_OOM_ADJ_RECONFIGURATION =
            FrameworkStatsLog.APP_FREEZE_CHANGED__UNFREEZE_REASON_V2__UFR_OOM_ADJ_RECONFIGURATION;
    static final int UNFREEZE_REASON_OOM_ADJ_SERVICE_BINDER_CALL = FrameworkStatsLog
            .APP_FREEZE_CHANGED__UNFREEZE_REASON_V2__UFR_OOM_ADJ_REASON_SERVICE_BINDER_CALL;
    static final int UNFREEZE_REASON_OOM_ADJ_BATCH_UPDATE_REQUEST = FrameworkStatsLog
            .APP_FREEZE_CHANGED__UNFREEZE_REASON_V2__UFR_OOM_ADJ_REASON_BATCH_UPDATE_REQUEST;
    // LINT.ThenChange(
    //   :UnfreezeReasonIntDef,
    //   proto/tracing/frameworks_base_common.proto:UnfreezeReasonEnum
    // )

    // LINT.IfChange(UnfreezeReasonIntDef)
    @IntDef(prefix = {"UNFREEZE_REASON_"}, value = {
        UNFREEZE_REASON_NONE,
        UNFREEZE_REASON_ACTIVITY,
        UNFREEZE_REASON_FINISH_RECEIVER,
        UNFREEZE_REASON_START_RECEIVER,
        UNFREEZE_REASON_BIND_SERVICE,
        UNFREEZE_REASON_UNBIND_SERVICE,
        UNFREEZE_REASON_START_SERVICE,
        UNFREEZE_REASON_GET_PROVIDER,
        UNFREEZE_REASON_REMOVE_PROVIDER,
        UNFREEZE_REASON_UI_VISIBILITY,
        UNFREEZE_REASON_ALLOWLIST,
        UNFREEZE_REASON_PROCESS_BEGIN,
        UNFREEZE_REASON_PROCESS_END,
        UNFREEZE_REASON_TRIM_MEMORY,
        UNFREEZE_REASON_PING,
        UNFREEZE_REASON_FILE_LOCKS,
        UNFREEZE_REASON_FILE_LOCK_CHECK_FAILURE,
        UNFREEZE_REASON_BINDER_TXNS,
        UNFREEZE_REASON_FEATURE_FLAGS,
        UNFREEZE_REASON_SHORT_FGS_TIMEOUT,
        UNFREEZE_REASON_SYSTEM_INIT,
        UNFREEZE_REASON_BACKUP,
        UNFREEZE_REASON_SHELL,
        UNFREEZE_REASON_REMOVE_TASK,
        UNFREEZE_REASON_UID_IDLE,
        UNFREEZE_REASON_STOP_SERVICE,
        UNFREEZE_REASON_EXECUTING_SERVICE,
        UNFREEZE_REASON_RESTRICTION_CHANGE,
        UNFREEZE_REASON_COMPONENT_DISABLED,
        UNFREEZE_REASON_OOM_ADJ_FOLLOW_UP,
        UNFREEZE_REASON_OOM_ADJ_RECONFIGURATION,
        UNFREEZE_REASON_OOM_ADJ_SERVICE_BINDER_CALL,
        UNFREEZE_REASON_OOM_ADJ_BATCH_UPDATE_REQUEST,
    })
    @Retention(RetentionPolicy.SOURCE)
    public @interface UnfreezeReason {}
    // LINT.ThenChange(UnfreezeReasonCode)

    // RSS Indices
    private static final int RSS_TOTAL_INDEX = 0;
    private static final int RSS_FILE_INDEX = 1;
    private static final int RSS_ANON_INDEX = 2;
    private static final int RSS_SWAP_INDEX = 3;

    // Keeps these flags in sync with services/core/jni/com_android_server_am_CachedAppOptimizer.cpp
    private static final int COMPACT_ACTION_FILE_FLAG = 1;
    private static final int COMPACT_ACTION_ANON_FLAG = 2;

    private static final String ATRACE_COMPACTION_TRACK = "Compaction";
    public static final String ATRACE_FREEZER_TRACK = "Freezer";
    public static final String ATRACE_ZRAM_WRITEBACK_TRACK = "ZramWriteback";

    private static final int FREEZE_BINDER_TIMEOUT_MS = 0;
    private static final int FREEZE_DEADLOCK_TIMEOUT_MS = 1000;

    // If enabled, any compaction issued will apply to code mappings and share memory mappings.
    @VisibleForTesting static final boolean ENABLE_SHARED_AND_CODE_COMPACT = false;

    // Defaults for phenotype flags.
    @VisibleForTesting static final boolean DEFAULT_USE_COMPACTION = true;
    @VisibleForTesting static final boolean DEFAULT_USE_FREEZER = true;
    @VisibleForTesting static final long DEFAULT_COMPACT_THROTTLE_1 = 5_000;
    @VisibleForTesting static final long DEFAULT_COMPACT_THROTTLE_2 = 10_000;
    @VisibleForTesting static final long DEFAULT_COMPACT_THROTTLE_3 = 500;
    @VisibleForTesting static final long DEFAULT_COMPACT_THROTTLE_4 = 10_000;
    @VisibleForTesting static final long DEFAULT_COMPACT_THROTTLE_5 = 10 * 60 * 1000;
    @VisibleForTesting static final long DEFAULT_COMPACT_THROTTLE_6 = 10 * 60 * 1000;
    @VisibleForTesting static final boolean DEFAULT_ZRAM_WRITEBACK_ENABLED = false;
    @VisibleForTesting static final boolean DEFAULT_ZRAM_WRITEBACK_FORCE_DISABLE_ALARM_MANAGER =
            false;
    @VisibleForTesting static final long DEFAULT_ZRAM_WRITEBACK_WAIT_SECONDS = 10 * 60;
    @VisibleForTesting static final long DEFAULT_ZRAM_WRITEBACK_THRESHOLD_KB = 150 * 1024L;
    @VisibleForTesting static final int DEFAULT_ZRAM_WRITEBACK_GPU_MEM_THRESHOLD_KB = 60;
    @VisibleForTesting static final int DEFAULT_ZRAM_WRITEBACK_DMABUF_MEM_THRESHOLD_KB = 0;
    // The window length for zRAM writeback alarms to allow batching (10 minutes)
    private static final long ZRAM_WRITEBACK_ALARM_WINDOW_MS = 10 * 60 * 1000;
    @VisibleForTesting static final long DEFAULT_COMPACT_THROTTLE_MIN_OOM_ADJ = CACHED_APP_MIN_ADJ;
    @VisibleForTesting static final long DEFAULT_COMPACT_THROTTLE_MAX_OOM_ADJ = CACHED_APP_MAX_ADJ;
    // The sampling rate to push app compaction events into statsd for upload.
    @VisibleForTesting static final float DEFAULT_STATSD_SAMPLE_RATE = 0.1f;
    @VisibleForTesting static final long DEFAULT_COMPACT_FULL_RSS_THROTTLE_KB = 12_000L;
    @VisibleForTesting static final long DEFAULT_COMPACT_FULL_DELTA_RSS_THROTTLE_KB = 8_000L;
    // Format of this string should be a comma separated list of integers.
    @VisibleForTesting static final String DEFAULT_COMPACT_PROC_STATE_THROTTLE =
            String.valueOf(ActivityManager.PROCESS_STATE_RECEIVER);
    // The debounce timeout is a grace period for apps that run background cleanup operations
    // outside their valid lifecycles.  A too-aggressive value (that is, a too-low value) may
    // freeze these apps before the operations complete.  The default has been found to work on
    // phones.  (A lower default has been found to work on Wear).  However, once these apps have
    // been corrected to honor their valid lifecycles, this debounce default may be lowerered or
    // set to zero.
    @VisibleForTesting final int mDefaultFreezerDebounceTimeout;
    @VisibleForTesting static final boolean DEFAULT_FREEZER_EXEMPT_INST_PKG = false;
    @VisibleForTesting static final boolean DEFAULT_FREEZER_BINDER_ENABLED = true;
    @VisibleForTesting static final long DEFAULT_FREEZER_BINDER_DIVISOR = 4;
    @VisibleForTesting static final int DEFAULT_FREEZER_BINDER_OFFSET = 500;
    @VisibleForTesting static final long DEFAULT_FREEZER_BINDER_THRESHOLD = 1_000;
    @VisibleForTesting static final boolean DEFAULT_FREEZER_BINDER_CALLBACK_ENABLED = true;
    @VisibleForTesting static final long DEFAULT_FREEZER_BINDER_CALLBACK_THROTTLE = 10_000L;
    @VisibleForTesting static final int DEFAULT_FREEZER_BINDER_ASYNC_THRESHOLD = 1_024;

    @VisibleForTesting static final Uri CACHED_APP_FREEZER_ENABLED_URI = Settings.Global.getUriFor(
                Settings.Global.CACHED_APPS_FREEZER_ENABLED);

    @VisibleForTesting
    interface PropertyChangedCallbackForTest {
        void onPropertyChanged();
    }
    private PropertyChangedCallbackForTest mTestCallback;

    // This interface is for functions related to the Process object that need a different
    // implementation in the tests as we are not creating real processes when testing compaction.
    @VisibleForTesting
    interface ProcessDependencies {
        long[] getRss(int pid);
        void performCompaction(@CompactProfile int action, int pid)
                throws IOException; // deprecated
        void performMemcgCompaction(@CompactProfile int action, int uid, int pid)
                throws IOException;
        void performNativeCompaction(@CompactProfile int action, int pid) throws IOException;
    }

    /**
     * An interface to abstract away static KernelAllocationStats calls for testing.
     */
    @VisibleForTesting
    interface KernelAllocationStatsProvider {
        KernelAllocationStats.ProcessGpuMem[] getGpuAllocations();
        long getDmabufSizeForProcessKb(int pid);
    }

    private static class DefaultKernelAllocationStatsProvider
            implements KernelAllocationStatsProvider {
        @Override
        public KernelAllocationStats.ProcessGpuMem[] getGpuAllocations() {
            return KernelAllocationStats.getGpuAllocations();
        }

        @Override
        public long getDmabufSizeForProcessKb(int pid) {
            return KernelAllocationStats.getDmabufSizeForProcessKb(pid);
        }
    }

    // LINT.IfChange(compact_profile)
    @IntDef(prefix = { "COMPACT_PROFILE_" }, value = {
        COMPACT_PROFILE_INVALID,
        COMPACT_PROFILE_NONE,
        COMPACT_PROFILE_SOME,
        COMPACT_PROFILE_ANON,
        COMPACT_PROFILE_FULL
    })
    @Retention(RetentionPolicy.SOURCE)
    public @interface CompactProfile {}

    public static final int COMPACT_PROFILE_INVALID = -1;
    public static final int COMPACT_PROFILE_NONE = 0;
    public static final int COMPACT_PROFILE_SOME = 1;
    public static final int COMPACT_PROFILE_ANON = 2;
    public static final int COMPACT_PROFILE_FULL = 3;
    // LINT.ThenChange(
    //   services/core/jni/com_android_server_am_CachedAppOptimizer.cpp:compact_profile,
    //   services/core/java/com/android/server/am/CachedAppOptimizer.java:compact_profile_map
    // )

    public static String compactProfileToString(@CompactProfile int profile) {
        return switch (profile) {
            case COMPACT_PROFILE_INVALID -> "INVALID";
            case COMPACT_PROFILE_NONE -> "NONE";
            case COMPACT_PROFILE_SOME -> "SOME";
            case COMPACT_PROFILE_ANON -> "ANON";
            case COMPACT_PROFILE_FULL -> "FULL";
            default -> "UNKNOWN (" + profile + ")";
        };
    }

    // This indicates who initiated the compaction request
    @IntDef(prefix = { "COMPACT_SOURCE_" }, value = {
        COMPACT_SOURCE_APP,
        COMPACT_SOURCE_SHELL
    })
    @Retention(RetentionPolicy.SOURCE)
    public @interface CompactSource {}

    public static final int COMPACT_SOURCE_APP = 0;
    public static final int COMPACT_SOURCE_SHELL = 1;

    public static String compactSourceToString(@CompactSource int source) {
        return switch (source) {
            case COMPACT_SOURCE_APP -> "APP";
            case COMPACT_SOURCE_SHELL -> "SHELL";
            default -> "UNKNOWN (" + source + ")";
        };
    }

    public enum CancelCompactReason {
        SCREEN_ON, // screen was turned on which cancels all compactions.
        OOM_IMPROVEMENT // process moved out of cached state and into a more perceptible state.
    }

    // Handler constants.
    static final int COMPACT_PROCESS_MSG = 1;
    static final int COMPACT_SYSTEM_MSG = 2;
    static final int SET_FROZEN_PROCESS_MSG = 3;
    static final int REPORT_UNFREEZE_MSG = 4;
    static final int COMPACT_NATIVE_MSG = 5;
    static final int UID_FROZEN_STATE_CHANGED_MSG = 6;
    static final int DEADLOCK_WATCHDOG_MSG = 7;
    static final int BINDER_ERROR_MSG = 8;
    static final int ZRAM_WRITEBACK_MSG = 9;

    // When free swap falls below this percentage threshold any full (file + anon)
    // compactions will be downgraded to file only compactions to reduce pressure
    // on swap resources as file.
    static final double COMPACT_DOWNGRADE_FREE_SWAP_THRESHOLD = 0.2;

    static final int DO_FREEZE = 1;
    static final int REPORT_UNFREEZE = 2;

    // Bitfield values for sync/async transactions reveived by frozen processes
    static final int SYNC_RECEIVED_WHILE_FROZEN = 1;
    static final int ASYNC_RECEIVED_WHILE_FROZEN = 2;

    // Bitfield values for sync transactions received by frozen binder threads
    static final int TXNS_PENDING_WHILE_FROZEN = 4;

    private static final String MMD_SERVICE_NAME = "mmd";

    /**
     * This thread must be moved to the system background cpuset.
     * If that doesn't happen, it's probably going to draw a lot of power.
     * However, this has to happen after the first updateOomAdjLocked, because
     * that will wipe out the cpuset assignment for system_server threads.
     * Accordingly, this is in the AMS constructor.
     */
    final ServiceThread mCachedAppOptimizerThread;

    @GuardedBy("mProcLock")
    private final ArrayList<ProcessRecord> mPendingCompactionProcesses =
            new ArrayList<ProcessRecord>();

    @GuardedBy("mProcLock")
    private final SparseArray<ProcessRecord> mFrozenProcesses =
            new SparseArray<>();

    private final ActivityManagerService mAm;

    private final ActivityManagerGlobalLock mProcLock;

    public final Object mFreezerLock = new Object();

    private final OnPropertiesChangedListener mOnFlagsChangedListener =
            new OnPropertiesChangedListener() {
                @Override
                public void onPropertiesChanged(Properties properties) {
                    synchronized (mPhenotypeFlagLock) {
                        for (String name : properties.getKeyset()) {
                            if (KEY_USE_COMPACTION.equals(name)) {
                                updateUseCompaction();
                            } else if (KEY_COMPACT_THROTTLE_1.equals(name)
                                    || KEY_COMPACT_THROTTLE_2.equals(name)
                                    || KEY_COMPACT_THROTTLE_3.equals(name)
                                    || KEY_COMPACT_THROTTLE_4.equals(name)
                                    || KEY_COMPACT_THROTTLE_5.equals(name)
                                    || KEY_COMPACT_THROTTLE_6.equals(name)) {
                                updateCompactionThrottles();
                            } else if (KEY_COMPACT_STATSD_SAMPLE_RATE.equals(name)) {
                                updateCompactStatsdSampleRate();
                            } else if (KEY_FREEZER_STATSD_SAMPLE_RATE.equals(name)) {
                                updateFreezerStatsdSampleRate();
                            } else if (KEY_COMPACT_FULL_RSS_THROTTLE_KB.equals(name)) {
                                updateFullRssThrottle();
                            } else if (KEY_COMPACT_FULL_DELTA_RSS_THROTTLE_KB.equals(name)) {
                                updateFullDeltaRssThrottle();
                            } else if (KEY_COMPACT_PROC_STATE_THROTTLE.equals(name)) {
                                updateProcStateThrottle();
                            } else if (KEY_COMPACT_THROTTLE_MIN_OOM_ADJ.equals(name)) {
                                updateMinOomAdjThrottle();
                            } else if (KEY_COMPACT_THROTTLE_MAX_OOM_ADJ.equals(name)) {
                                updateMaxOomAdjThrottle();
                            } else if (KEY_ZRAM_WRITEBACK_ENABLED.equals(name)) {
                                updateZramWritebackEnabled();
                            } else if (KEY_ZRAM_WRITEBACK_FORCE_DISABLE_ALARM_MANAGER.equals(
                                    name)) {
                                updateZramWritebackForceDisableAlarmManager();
                            } else if (KEY_ZRAM_WRITEBACK_WAIT_SECONDS.equals(name)) {
                                updateZramWritebackWait();
                            } else if (KEY_ZRAM_WRITEBACK_OOM_ADJ.equals(name)) {
                                updateZramWritebackOomAdj();
                            } else if (KEY_ZRAM_WRITEBACK_THRESHOLD_KB.equals(name)) {
                                updateZramWritebackThresholdKb();
                            } else if (KEY_ZRAM_WRITEBACK_GPU_MEM_THRESHOLD_KB.equals(name)) {
                                updateZramWritebackGpuMemThresholdKb();
                            } else if (KEY_ZRAM_WRITEBACK_DMABUF_MEM_THRESHOLD_KB.equals(name)) {
                                updateZramWritebackDmabufMemThresholdKb();
                            }
                        }
                    }
                    if (mTestCallback != null) {
                        mTestCallback.onPropertyChanged();
                    }
                }
            };

    private final OnPropertiesChangedListener mOnNativeBootFlagsChangedListener =
            new OnPropertiesChangedListener() {
                @Override
                public void onPropertiesChanged(Properties properties) {
                    synchronized (mPhenotypeFlagLock) {
                        for (String name : properties.getKeyset()) {
                            if (KEY_FREEZER_DEBOUNCE_TIMEOUT.equals(name)) {
                                updateFreezerDebounceTimeout();
                            } else if (KEY_FREEZER_EXEMPT_INST_PKG.equals(name)) {
                                updateFreezerExemptInstPkg();
                            } else if (KEY_FREEZER_BINDER_ENABLED.equals(name)
                                    || KEY_FREEZER_BINDER_DIVISOR.equals(name)
                                    || KEY_FREEZER_BINDER_THRESHOLD.equals(name)
                                    || KEY_FREEZER_BINDER_OFFSET.equals(name)
                                    || KEY_FREEZER_BINDER_CALLBACK_ENABLED.equals(name)
                                    || KEY_FREEZER_BINDER_CALLBACK_THROTTLE.equals(name)
                                    || KEY_FREEZER_BINDER_ASYNC_THRESHOLD.equals(name)) {
                                updateFreezerBinderState();
                            }
                        }
                    }
                    if (mTestCallback != null) {
                        mTestCallback.onPropertyChanged();
                    }
                }
            };

    private final class SettingsContentObserver extends ContentObserver {
        SettingsContentObserver() {
            super(mAm.mHandler);
        }

        @Override
        public void onChange(boolean selfChange, Uri uri) {
            if (CACHED_APP_FREEZER_ENABLED_URI.equals(uri)) {
                synchronized (mPhenotypeFlagLock) {
                    updateUseFreezer();
                }
            }
        }
    }

    private final SettingsContentObserver mSettingsObserver;

    @VisibleForTesting
    final Object mPhenotypeFlagLock = new Object();

    // Configured by phenotype. Updates from the server take effect immediately.
    @GuardedBy("mPhenotypeFlagLock")
    @VisibleForTesting volatile long mCompactThrottleSomeSome = DEFAULT_COMPACT_THROTTLE_1;
    @GuardedBy("mPhenotypeFlagLock")
    @VisibleForTesting volatile long mCompactThrottleSomeFull = DEFAULT_COMPACT_THROTTLE_2;
    @GuardedBy("mPhenotypeFlagLock")
    @VisibleForTesting volatile long mCompactThrottleFullSome = DEFAULT_COMPACT_THROTTLE_3;
    @GuardedBy("mPhenotypeFlagLock")
    @VisibleForTesting volatile long mCompactThrottleFullFull = DEFAULT_COMPACT_THROTTLE_4;
    @GuardedBy("mPhenotypeFlagLock")
    @VisibleForTesting volatile long mCompactThrottleMinOomAdj =
            DEFAULT_COMPACT_THROTTLE_MIN_OOM_ADJ;
    @GuardedBy("mPhenotypeFlagLock")
    @VisibleForTesting volatile long mCompactThrottleMaxOomAdj =
            DEFAULT_COMPACT_THROTTLE_MAX_OOM_ADJ;
    @GuardedBy("mPhenotypeFlagLock")
    @VisibleForTesting volatile boolean mZramWritebackEnabled = DEFAULT_ZRAM_WRITEBACK_ENABLED;
    @GuardedBy("mPhenotypeFlagLock")
    @VisibleForTesting volatile boolean mZramWritebackForceDisableAlarmManager =
            DEFAULT_ZRAM_WRITEBACK_FORCE_DISABLE_ALARM_MANAGER;
    @VisibleForTesting final boolean mZramWritebackPerProcessForceEnabled;
    @GuardedBy("mPhenotypeFlagLock")
    @VisibleForTesting volatile long mZramWritebackWaitSeconds =
            DEFAULT_ZRAM_WRITEBACK_WAIT_SECONDS;
    @GuardedBy("mPhenotypeFlagLock")
    @VisibleForTesting volatile long mZramWritebackThresholdKb =
            DEFAULT_ZRAM_WRITEBACK_THRESHOLD_KB;
    @GuardedBy("mPhenotypeFlagLock")
    @VisibleForTesting volatile long mZramWritebackGpuMemThresholdKb =
            DEFAULT_ZRAM_WRITEBACK_GPU_MEM_THRESHOLD_KB;
    @GuardedBy("mPhenotypeFlagLock")
    @VisibleForTesting volatile long mZramWritebackDmabufMemThresholdKb =
            DEFAULT_ZRAM_WRITEBACK_DMABUF_MEM_THRESHOLD_KB;
    @GuardedBy("mPhenotypeFlagLock")
    @VisibleForTesting volatile int mZramWritebackOomAdj =
            OomAdjuster.DEFAULT_ZRAM_WRITEBACK_OOM_ADJ;
    @GuardedBy("mPhenotypeFlagLock")
    private volatile boolean mUseCompaction = DEFAULT_USE_COMPACTION;
    private volatile boolean mUseFreezer = false; // set to DEFAULT in init()
    @GuardedBy("this")
    private int mFreezerDisableCount = 1; // Freezer is initially disabled, until enabled
    private final Random mRandom = new Random();
    @GuardedBy("mPhenotypeFlagLock")
    @VisibleForTesting volatile float mCompactStatsdSampleRate = DEFAULT_STATSD_SAMPLE_RATE;
    @VisibleForTesting volatile float mFreezerStatsdSampleRate = DEFAULT_STATSD_SAMPLE_RATE;
    @GuardedBy("mPhenotypeFlagLock")
    @VisibleForTesting volatile long mFullAnonRssThrottleKb =
            DEFAULT_COMPACT_FULL_RSS_THROTTLE_KB;
    @GuardedBy("mPhenotypeFlagLock")
    @VisibleForTesting volatile long mFullDeltaRssThrottleKb =
            DEFAULT_COMPACT_FULL_DELTA_RSS_THROTTLE_KB;
    @GuardedBy("mPhenotypeFlagLock")
    @VisibleForTesting final Set<Integer> mProcStateThrottle;

    @GuardedBy("mPhenotypeFlagLock")
    @VisibleForTesting volatile boolean mFreezerBinderEnabled = DEFAULT_FREEZER_BINDER_ENABLED;
    @GuardedBy("mPhenotypeFlagLock")
    @VisibleForTesting volatile long mFreezerBinderDivisor = DEFAULT_FREEZER_BINDER_DIVISOR;
    @GuardedBy("mPhenotypeFlagLock")
    @VisibleForTesting volatile int mFreezerBinderOffset = DEFAULT_FREEZER_BINDER_OFFSET;
    @GuardedBy("mPhenotypeFlagLock")
    @VisibleForTesting volatile long mFreezerBinderThreshold = DEFAULT_FREEZER_BINDER_THRESHOLD;
    @GuardedBy("mPhenotypeFlagLock")
    @VisibleForTesting volatile boolean mFreezerBinderCallbackEnabled =
            DEFAULT_FREEZER_BINDER_CALLBACK_ENABLED;
    @GuardedBy("mPhenotypeFlagLock")
    @VisibleForTesting volatile long mFreezerBinderCallbackThrottle =
            DEFAULT_FREEZER_BINDER_CALLBACK_THROTTLE;
    @GuardedBy("mPhenotypeFlagLock")
    @VisibleForTesting volatile int mFreezerBinderAsyncThreshold =
            DEFAULT_FREEZER_BINDER_ASYNC_THRESHOLD;

    // Handler on which compaction runs.
    @VisibleForTesting
    Handler mCompactionHandler;
    @VisibleForTesting
    CompactionStatsManager mCompactStatsManager;

    @VisibleForTesting
    Handler mFreezeHandler;
    @GuardedBy("mProcLock")
    private boolean mFreezerOverride = false;
    private long mFreezerBinderCallbackLast = -1;
    private boolean mBinderMonitorEnabled = false;

    @VisibleForTesting volatile long mFreezerDebounceTimeout;
    @VisibleForTesting volatile boolean mFreezerExemptInstPkg = DEFAULT_FREEZER_EXEMPT_INST_PKG;

    private final ProcessDependencies mProcessDependencies;
    private final ProcLocksReader mProcLocksReader;
    private final BinderfsStatsReader mBinderfsStatsReader;

    private final Freezer mFreezer;

    private volatile IMmd mMmd;
    private volatile Boolean mHasZramWritebackSupport;

    private KernelAllocationStatsProvider mKernelAllocationStats =
            new DefaultKernelAllocationStatsProvider();

    public CachedAppOptimizer(ActivityManagerService am) {
        this(am, null, new DefaultProcessDependencies());
    }

    @VisibleForTesting
    CachedAppOptimizer(ActivityManagerService am, PropertyChangedCallbackForTest callback,
            ProcessDependencies processDependencies) {
        mAm = am;
        mProcLock = am.mProcLock;
        mCachedAppOptimizerThread = new ServiceThread("CachedAppOptimizerThread",
            Process.THREAD_GROUP_SYSTEM, true);
        mProcStateThrottle = new HashSet<>();
        mProcessDependencies = processDependencies;
        mTestCallback = callback;
        mSettingsObserver = new SettingsContentObserver();
        mProcLocksReader = new ProcLocksReader();
        mBinderfsStatsReader = new BinderfsStatsReader();
        mFreezer = mAm.getFreezer();

        final Resources res = mAm.mContext.getResources();
        mDefaultFreezerDebounceTimeout = res.getInteger(
            com.android.internal.R.integer.config_defaultFreezerDebounceTimeout);
        mFreezerDebounceTimeout = mDefaultFreezerDebounceTimeout;
        mZramWritebackPerProcessForceEnabled = res.getBoolean(
                com.android.internal.R.bool.config_zramWritebackPerProcessForceEnabled);

        // This must be done exactly once, and as early as possible so that system_server can open
        // the singleton binder netlink socket.  mBinderMonitorEnabled will be false in test
        // processes, regardless of the flag.
        mBinderMonitorEnabled = android.os.Flags.binderNetlinkEnabled() && enableBinderReport();

        // Start the monitor thread only if binder monitoring is enabled.
        if (mBinderMonitorEnabled) {
            new Thread("BinderMonitor") {
                @Override
                public void run() {
                    Slog.d(TAG_AM, "BinderMonitor enabled");
                    try {
                        handleBinderReport();
                    } catch (RuntimeException e) {
                        Slog.e(TAG_AM, "Binder monitor failed", e);
                    } finally {
                        Slog.e(TAG_AM, "BinderMonitor disabled");
                        // The thread has exited: ensure that further errors are processed with
                        // legacy logic.
                        mBinderMonitorEnabled = false;
                    }
                }
            }.start();
        }
    }

    /**
     * Reads phenotype config to determine whether app compaction is enabled or not and
     * starts the background thread if necessary.
     */
    public void init() {
        // TODO: initialize flags to default and only update them if values are set in DeviceConfig
        DeviceConfig.addOnPropertiesChangedListener(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                ActivityThread.currentApplication().getMainExecutor(), mOnFlagsChangedListener);
        DeviceConfig.addOnPropertiesChangedListener(
                DeviceConfig.NAMESPACE_ACTIVITY_MANAGER_NATIVE_BOOT,
                ActivityThread.currentApplication().getMainExecutor(),
                mOnNativeBootFlagsChangedListener);
        mAm.mContext.getContentResolver().registerContentObserver(
                CACHED_APP_FREEZER_ENABLED_URI, false, mSettingsObserver);
        synchronized (mPhenotypeFlagLock) {
            updateUseCompaction();
            updateCompactionThrottles();
            updateCompactStatsdSampleRate();
            updateFreezerStatsdSampleRate();
            updateFullRssThrottle();
            updateFullDeltaRssThrottle();
            updateProcStateThrottle();
            updateUseFreezer();
            updateMinOomAdjThrottle();
            updateMaxOomAdjThrottle();
            updateZramWritebackEnabled();
            updateZramWritebackForceDisableAlarmManager();
            updateZramWritebackWait();
            updateZramWritebackOomAdj();
            updateZramWritebackThresholdKb();
            updateZramWritebackGpuMemThresholdKb();
            updateZramWritebackDmabufMemThresholdKb();
        }
    }

    /**
     * Returns whether compaction is enabled.
     */
    public boolean useCompaction() {
        synchronized (mPhenotypeFlagLock) {
            return mUseCompaction;
        }
    }

    /**
     * Returns whether freezer is enabled.
     */
    public boolean useFreezer() {
        synchronized (mPhenotypeFlagLock) {
            return mUseFreezer;
        }
    }

    @NeverCompile
    void dump(PrintWriter pw) {
        dumpCompact(pw);
        dumpFreezer(pw);
    }

    @NeverCompile
    @SuppressWarnings("GuardedBy")
    void dumpCompact(PrintWriter pw) {
        pw.println("Compaction settings");
        synchronized (mPhenotypeFlagLock) {
            pw.println("  " + KEY_USE_COMPACTION + "=" + mUseCompaction);
            pw.println("  " + KEY_COMPACT_THROTTLE_1 + "=" + mCompactThrottleSomeSome);
            pw.println("  " + KEY_COMPACT_THROTTLE_2 + "=" + mCompactThrottleSomeFull);
            pw.println("  " + KEY_COMPACT_THROTTLE_3 + "=" + mCompactThrottleFullSome);
            pw.println("  " + KEY_COMPACT_THROTTLE_4 + "=" + mCompactThrottleFullFull);
            pw.println("  " + KEY_COMPACT_THROTTLE_MIN_OOM_ADJ + "=" + mCompactThrottleMinOomAdj);
            pw.println("  " + KEY_COMPACT_THROTTLE_MAX_OOM_ADJ + "=" + mCompactThrottleMaxOomAdj);
            pw.println("  " + KEY_ZRAM_WRITEBACK_ENABLED + "=" + mZramWritebackEnabled);
            pw.println("  " + KEY_ZRAM_WRITEBACK_WAIT_SECONDS + "=" + mZramWritebackWaitSeconds);
            pw.println("  " + KEY_ZRAM_WRITEBACK_OOM_ADJ + "=" + mZramWritebackOomAdj);
            pw.println("  " + KEY_ZRAM_WRITEBACK_THRESHOLD_KB + "=" + mZramWritebackThresholdKb);
            pw.println("  " + KEY_ZRAM_WRITEBACK_GPU_MEM_THRESHOLD_KB + "="
                    + mZramWritebackGpuMemThresholdKb);
            pw.println("  " + KEY_ZRAM_WRITEBACK_DMABUF_MEM_THRESHOLD_KB + "="
                    + mZramWritebackDmabufMemThresholdKb);
            pw.println("  " + KEY_COMPACT_STATSD_SAMPLE_RATE + "=" + mCompactStatsdSampleRate);
            pw.println("  " + KEY_COMPACT_FULL_RSS_THROTTLE_KB + "="
                    + mFullAnonRssThrottleKb);
            pw.println("  " + KEY_COMPACT_FULL_DELTA_RSS_THROTTLE_KB + "="
                    + mFullDeltaRssThrottleKb);
            pw.println("  " + KEY_COMPACT_PROC_STATE_THROTTLE + "="
                    + Arrays.toString(mProcStateThrottle.toArray(new Integer[0])));
        }
        pw.println("  config_zramWritebackPerProcessForceEnabled="
                + mZramWritebackPerProcessForceEnabled);

        if (mCompactStatsManager != null) {
            // Compaction stats manager only exists when compaction is enabled.
            mCompactStatsManager.dump(pw);
        }

        synchronized (mProcLock) {
            if (!mPendingCompactionProcesses.isEmpty()) {
                pw.println("  Pending compactions:");
                int size = mPendingCompactionProcesses.size();
                for (int i = 0; i < size; i++) {
                    ProcessRecord app = mPendingCompactionProcesses.get(i);
                    pw.println("    pid: " + app.getPid() + ". name: " + app.processName
                            + ". hasPendingCompact: " + app.mOptRecord.hasPendingCompact());
                }
            }
        }
        pw.println();
    }

    @NeverCompile
    @SuppressWarnings("GuardedBy")
    void dumpFreezer(PrintWriter pw) {
        pw.println("Freezer settings");
        synchronized (mPhenotypeFlagLock) {
            pw.println("  " + KEY_USE_FREEZER + "=" + mUseFreezer);
            pw.println("  " + KEY_FREEZER_STATSD_SAMPLE_RATE + "=" + mFreezerStatsdSampleRate);
            pw.println("  " + KEY_FREEZER_DEBOUNCE_TIMEOUT + "=" + mFreezerDebounceTimeout);
            pw.println("  " + KEY_FREEZER_EXEMPT_INST_PKG + "=" + mFreezerExemptInstPkg);
            pw.println("  " + KEY_FREEZER_BINDER_ENABLED + "=" + mFreezerBinderEnabled);
            pw.println("  " + KEY_FREEZER_BINDER_THRESHOLD + "=" + mFreezerBinderThreshold);
            pw.println("  " + KEY_FREEZER_BINDER_DIVISOR + "=" + mFreezerBinderDivisor);
            pw.println("  " + KEY_FREEZER_BINDER_OFFSET + "=" + mFreezerBinderOffset);
            pw.println("  " + KEY_FREEZER_BINDER_CALLBACK_ENABLED + "="
                    + mFreezerBinderCallbackEnabled);
            pw.println("  " + KEY_FREEZER_BINDER_CALLBACK_THROTTLE + "="
                    + mFreezerBinderCallbackThrottle);
            pw.println("  " + KEY_FREEZER_BINDER_ASYNC_THRESHOLD + "="
                    + mFreezerBinderAsyncThreshold);
            synchronized (mProcLock) {
                int size = mFrozenProcesses.size();
                pw.println("  Apps frozen: " + size);
                for (int i = 0; i < size; i++) {
                    ProcessRecord app = mFrozenProcesses.valueAt(i);
                    pw.println("    " + app.mOptRecord.getFreezeUnfreezeTime() + ": " + app.getPid()
                            + " " + app.processName
                            + (app.mOptRecord.isFreezeSticky() ? " (sticky)" : ""));
                }
            }
        }
    }

    @GuardedBy("mProcLock")
    @SuppressWarnings("GuardedBy")
    boolean compactApp(
            ProcessRecord app, @CompactProfile int compactProfile,
            @CompactSource int source, boolean force) {
        app.mOptRecord.setReqCompactSource(source);
        app.mOptRecord.setReqCompactProfile(compactProfile);

        if (compactProfile == COMPACT_PROFILE_NONE) {
            return false;
        }
        if (mCompactionHandler == null) {
            return false;
        }
        final String processName = (app.processName != null ? app.processName : "");
        mCompactStatsManager.logCompactionRequested(source, compactProfile, processName);

        if (!app.mOptRecord.hasPendingCompact()) {
            if (DEBUG_COMPACTION) {
                Slog.d(TAG_AM,
                        "compactApp " + compactSourceToString(
                                app.mOptRecord.getReqCompactSource()) + " "
                                + compactProfileToString(app.mOptRecord.getReqCompactProfile())
                                + " " + processName);
            }
            app.mOptRecord.setHasPendingCompact(true);
            app.mOptRecord.setForceCompact(force);
            mPendingCompactionProcesses.add(app);
            mCompactionHandler.sendMessage(mCompactionHandler.obtainMessage(
                    COMPACT_PROCESS_MSG, app.getOomAdj(), app.getSetProcState()));
            return true;
        }

        if (DEBUG_COMPACTION) {
            Slog.d(TAG_AM,
                    " compactApp Skipped for " + app.processName + " pendingCompact= "
                            + app.mOptRecord.hasPendingCompact() + ". Requested compact profile: "
                            + compactProfileToString(app.mOptRecord.getReqCompactProfile())
                            + ". Compact source " + compactSourceToString(
                                    app.mOptRecord.getReqCompactSource()));
        }
        return false;
    }

    void compactNative(@CompactProfile int compactProfile, int pid) {
        if (useCompaction()) {
            mCompactionHandler.sendMessage(mCompactionHandler.obtainMessage(
                    COMPACT_NATIVE_MSG, pid, compactProfile));
        }
    }

    void compactAllSystem() {
        if (useCompaction()) {
            if (DEBUG_COMPACTION) {
                Slog.d(TAG_AM, "compactAllSystem");
            }
            Trace.instantForTrack(
                    Trace.TRACE_TAG_ACTIVITY_MANAGER, ATRACE_COMPACTION_TRACK, "compactAllSystem");
            mCompactionHandler.sendMessage(mCompactionHandler.obtainMessage(
                                              COMPACT_SYSTEM_MSG));
        }
    }

    private native void compactSystem();
    private native void compactSystemWithMemcg();

    /**
     * Enable binder reports via generic netlink
     * @return true if the operation completed successfully, false otherwise.
     */
    private native boolean enableBinderReport();

    /**
     * Wait, read and process binder reports from kernel binder driver.
     */
    private native void handleBinderReport();

    /**
     * Compacts a process or app
     * @param pid pid of process to compact
     * @param compactionFlags selects the compaction type as defined by COMPACT_ACTION_{TYPE}_FLAG
     *         constants
     */
    private static native void compactProcess(int pid, int compactionFlags);
    private static native void performNativeMemcgCompaction(int uid, int pid, int compactionFlags);
    private static native void compactNativeProcess(int pid, int compactionFlags);
    private static native boolean compactionFlagsValidForMemcg(int compactionFlags);

    static private native void cancelCompaction();

    /**
     * Returns the cpu time for the current thread
     */
    static private native long threadCpuTimeNs();

    /**
     * Retrieves the free swap percentage.
     */
    static native double getFreeSwapPercent();

    /**
     * Retrieves the total used physical ZRAM
     */
    static private native long getUsedZramMemory();

    /**
     * Amount of memory that has been made free due to compaction.
     * It represents uncompressed memory size - compressed memory size.
     */
    static private native long getMemoryFreedCompaction();

    private static long getUncompressedPagesOnZramDisk() {
        if (!Flags.reportUncompressedZramPages()) {
            return -1;
        }
        try {
            String bdStat = FileUtils.readTextFile(new File("/sys/block/zram0/bd_stat"), 128, "");
            return Long.parseLong(bdStat.trim().split("\\s+")[0], 10);
        } catch (Exception e) {
            // Ignore errors
        }
        return -1;
    }

    private static void logZramWritebackEvent(int eventType, ZramWritebackData data,
            long bytesWritten, long uncompressedPages) {
        final String processNameForLogging = getProcessNameForLogging(data.processName(),
                data.packageName());
        FrameworkStatsLog.write(FrameworkStatsLog.ZRAM_WRITEBACK_EVENT,
                eventType,
                data.uid(),
                processNameForLogging,
                data.hasActivities(),
                data.zramUsedDeltaKb(),
                bytesWritten,
                data.dmaBufMemTooHigh(),
                data.gpuMemoryTooHigh(),
                data.dmaBufKb(),
                data.gpuMemKb(),
                uncompressedPages,
                data.pid());
    }

    private long getGpuMemoryKb(int pid) {
        long graphicsMemKbVal = 0;
        final KernelAllocationStats.ProcessGpuMem[] gpuAllocations =
                mKernelAllocationStats.getGpuAllocations();
        if (gpuAllocations != null) {
            for (final KernelAllocationStats.ProcessGpuMem pgm : gpuAllocations) {
                if (pgm.pid == pid) {
                    graphicsMemKbVal = pgm.gpuMemoryKb;
                    break;
                }
            }
        }
        return graphicsMemKbVal;
    }

    /**
     * Reads the flag value from DeviceConfig to determine whether app compaction
     * should be enabled, and starts the freeze/compaction thread if needed.
     */
    @GuardedBy("mPhenotypeFlagLock")
    private void updateUseCompaction() {
        mUseCompaction = DeviceConfig.getBoolean(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                    KEY_USE_COMPACTION, DEFAULT_USE_COMPACTION);

        if (mUseCompaction && mCompactionHandler == null) {
            if (!mCachedAppOptimizerThread.isAlive()) {
                mCachedAppOptimizerThread.start();
            }

            mCompactionHandler = new MemCompactionHandler();
            mCompactStatsManager = CompactionStatsManager.getInstance();

            Process.setThreadGroupAndCpuset(mCachedAppOptimizerThread.getThreadId(),
                    Process.THREAD_GROUP_SYSTEM);
        }
    }

    /**
     * Enables or disabled the app freezer.
     * @param enable Enables the freezer if true, disables it if false.
     * @return true if the operation completed successfully, false otherwise.
     */
    @SuppressWarnings("GuardedBy")
    public synchronized boolean enableFreezer(boolean enable) {
        if (!mUseFreezer) {
            return false;
        }

        if (enable) {
            mFreezerDisableCount--;

            if (mFreezerDisableCount > 0) {
                return true;
            } else if (mFreezerDisableCount < 0) {
                Slog.e(TAG_AM, "unbalanced call to enableFreezer, ignoring");
                mFreezerDisableCount = 0;
                return false;
            }
        } else {
            mFreezerDisableCount++;

            if (mFreezerDisableCount > 1) {
                return true;
            }
        }

        // Override is applied immediately, restore is delayed
        synchronized (mAm) {
            synchronized (mProcLock) {
                mFreezerOverride = !enable;
                Slog.d(TAG_AM, "freezer override set to " + mFreezerOverride);

                mAm.mProcessList.forEachLruProcessesLOSP(true, process -> {
                    if (process == null) {
                        return;
                    }

                    final ProcessCachedOptimizerRecord opt = process.mOptRecord;
                    if (enable && opt.hasFreezerOverride()) {
                        if (OomAdjuster.getFreezePolicy(process)) {
                            freezeAppAsyncLSP(process);
                        }
                        opt.setFreezerOverride(false);
                    }

                    if (!enable && opt.isFrozen()) {
                        unfreezeAppLSP(process, UNFREEZE_REASON_FEATURE_FLAGS);

                        // Set freezerOverride *after* calling unfreezeAppLSP (it resets the flag)
                        opt.setFreezerOverride(true);
                    }
                });
            }
        }

        return true;
    }

    /**
     * Reads the flag value from DeviceConfig to determine whether app freezer
     * should be enabled, and starts the freeze/compaction thread if needed.
     */
    @GuardedBy("mPhenotypeFlagLock")
    private void updateUseFreezer() {
        final String configOverride = Settings.Global.getString(mAm.mContext.getContentResolver(),
                Settings.Global.CACHED_APPS_FREEZER_ENABLED);

        if ("disabled".equals(configOverride)) {
            mUseFreezer = false;
        } else if ("enabled".equals(configOverride)
                || DeviceConfig.getBoolean(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER_NATIVE_BOOT,
                    KEY_USE_FREEZER, DEFAULT_USE_FREEZER)) {
            mUseFreezer = mFreezer.isFreezerSupported();
            updateFreezerDebounceTimeout();
            updateFreezerExemptInstPkg();
        } else {
            mUseFreezer = false;
        }

        final boolean useFreezer = mUseFreezer;
        // enableFreezer() would need the global ActivityManagerService lock, post it.
        mAm.mHandler.post(() -> {
            if (useFreezer) {
                Slog.d(TAG_AM, "Freezer enabled");
                enableFreezer(true);

                if (!mCachedAppOptimizerThread.isAlive()) {
                    mCachedAppOptimizerThread.start();
                }

                if (mFreezeHandler == null) {
                    mFreezeHandler = new FreezeHandler();
                }

                Process.setThreadGroupAndCpuset(mCachedAppOptimizerThread.getThreadId(),
                        Process.THREAD_GROUP_SYSTEM);
            } else {
                Slog.d(TAG_AM, "Freezer disabled");
                enableFreezer(false);
            }
        });
    }

    @GuardedBy("mPhenotypeFlagLock")
    private void updateCompactionThrottles() {
        boolean useThrottleDefaults = false;
        // TODO: improve efficiency by calling DeviceConfig only once for all flags.
        String throttleSomeSomeFlag =
                DeviceConfig.getProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                    KEY_COMPACT_THROTTLE_1);
        String throttleSomeFullFlag =
                DeviceConfig.getProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                    KEY_COMPACT_THROTTLE_2);
        String throttleFullSomeFlag =
                DeviceConfig.getProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                    KEY_COMPACT_THROTTLE_3);
        String throttleFullFullFlag =
                DeviceConfig.getProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                    KEY_COMPACT_THROTTLE_4);
        String throttleBFGSFlag =
                DeviceConfig.getProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                    KEY_COMPACT_THROTTLE_5);
        String throttlePersistentFlag =
                DeviceConfig.getProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                    KEY_COMPACT_THROTTLE_6);
        String throttleMinOomAdjFlag =
                DeviceConfig.getProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                    KEY_COMPACT_THROTTLE_MIN_OOM_ADJ);
        String throttleMaxOomAdjFlag =
                DeviceConfig.getProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                    KEY_COMPACT_THROTTLE_MAX_OOM_ADJ);

        if (TextUtils.isEmpty(throttleSomeSomeFlag) || TextUtils.isEmpty(throttleSomeFullFlag)
                || TextUtils.isEmpty(throttleFullSomeFlag)
                || TextUtils.isEmpty(throttleFullFullFlag)
                || TextUtils.isEmpty(throttleBFGSFlag)
                || TextUtils.isEmpty(throttlePersistentFlag)
                || TextUtils.isEmpty(throttleMinOomAdjFlag)
                || TextUtils.isEmpty(throttleMaxOomAdjFlag)) {
            // Set defaults for all if any are not set.
            useThrottleDefaults = true;
        } else {
            try {
                mCompactThrottleSomeSome = Integer.parseInt(throttleSomeSomeFlag);
                mCompactThrottleSomeFull = Integer.parseInt(throttleSomeFullFlag);
                mCompactThrottleFullSome = Integer.parseInt(throttleFullSomeFlag);
                mCompactThrottleFullFull = Integer.parseInt(throttleFullFullFlag);
                mCompactThrottleMinOomAdj = Long.parseLong(throttleMinOomAdjFlag);
                mCompactThrottleMaxOomAdj = Long.parseLong(throttleMaxOomAdjFlag);
            } catch (NumberFormatException e) {
                useThrottleDefaults = true;
            }
        }

        if (useThrottleDefaults) {
            mCompactThrottleSomeSome = DEFAULT_COMPACT_THROTTLE_1;
            mCompactThrottleSomeFull = DEFAULT_COMPACT_THROTTLE_2;
            mCompactThrottleFullSome = DEFAULT_COMPACT_THROTTLE_3;
            mCompactThrottleFullFull = DEFAULT_COMPACT_THROTTLE_4;
            mCompactThrottleMinOomAdj = DEFAULT_COMPACT_THROTTLE_MIN_OOM_ADJ;
            mCompactThrottleMaxOomAdj = DEFAULT_COMPACT_THROTTLE_MAX_OOM_ADJ;
        }
    }

    @GuardedBy("mPhenotypeFlagLock")
    private void updateCompactStatsdSampleRate() {
        mCompactStatsdSampleRate = DeviceConfig.getFloat(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                KEY_COMPACT_STATSD_SAMPLE_RATE, DEFAULT_STATSD_SAMPLE_RATE);
        mCompactStatsdSampleRate = Math.min(1.0f, Math.max(0.0f, mCompactStatsdSampleRate));
    }

    @GuardedBy("mPhenotypeFlagLock")
    private void updateFreezerStatsdSampleRate() {
        mFreezerStatsdSampleRate = DeviceConfig.getFloat(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                KEY_FREEZER_STATSD_SAMPLE_RATE, DEFAULT_STATSD_SAMPLE_RATE);
        mFreezerStatsdSampleRate = Math.min(1.0f, Math.max(0.0f, mFreezerStatsdSampleRate));
    }

    @GuardedBy("mPhenotypeFlagLock")
    private void updateFullRssThrottle() {
        mFullAnonRssThrottleKb = DeviceConfig.getLong(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                KEY_COMPACT_FULL_RSS_THROTTLE_KB, DEFAULT_COMPACT_FULL_RSS_THROTTLE_KB);

        // Don't allow negative values. 0 means don't apply the throttle.
        if (mFullAnonRssThrottleKb < 0) {
            mFullAnonRssThrottleKb = DEFAULT_COMPACT_FULL_RSS_THROTTLE_KB;
        }
    }

    @GuardedBy("mPhenotypeFlagLock")
    private void updateFullDeltaRssThrottle() {
        mFullDeltaRssThrottleKb = DeviceConfig.getLong(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                KEY_COMPACT_FULL_DELTA_RSS_THROTTLE_KB, DEFAULT_COMPACT_FULL_DELTA_RSS_THROTTLE_KB);

        if (mFullDeltaRssThrottleKb < 0) {
            mFullDeltaRssThrottleKb = DEFAULT_COMPACT_FULL_DELTA_RSS_THROTTLE_KB;
        }
    }

    @GuardedBy("mPhenotypeFlagLock")
    private void updateProcStateThrottle() {
        String procStateThrottleString = DeviceConfig.getString(
                DeviceConfig.NAMESPACE_ACTIVITY_MANAGER, KEY_COMPACT_PROC_STATE_THROTTLE,
                DEFAULT_COMPACT_PROC_STATE_THROTTLE);
        if (!parseProcStateThrottle(procStateThrottleString)) {
            Slog.w(TAG_AM, "Unable to parse app compact proc state throttle \""
                    + procStateThrottleString + "\" falling back to default.");
            if (!parseProcStateThrottle(DEFAULT_COMPACT_PROC_STATE_THROTTLE)) {
                Slog.wtf(TAG_AM,
                        "Unable to parse default app compact proc state throttle "
                                + DEFAULT_COMPACT_PROC_STATE_THROTTLE);
            }
        }
    }

    @GuardedBy("mPhenotypeFlagLock")
    private void updateMinOomAdjThrottle() {
        mCompactThrottleMinOomAdj = DeviceConfig.getLong(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
            KEY_COMPACT_THROTTLE_MIN_OOM_ADJ, DEFAULT_COMPACT_THROTTLE_MIN_OOM_ADJ);

        // Should only compact cached processes.
        if (mCompactThrottleMinOomAdj < CACHED_APP_MIN_ADJ) {
            mCompactThrottleMinOomAdj = DEFAULT_COMPACT_THROTTLE_MIN_OOM_ADJ;
        }
    }

    @GuardedBy("mPhenotypeFlagLock")
    private void updateMaxOomAdjThrottle() {
        mCompactThrottleMaxOomAdj = DeviceConfig.getLong(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
            KEY_COMPACT_THROTTLE_MAX_OOM_ADJ, DEFAULT_COMPACT_THROTTLE_MAX_OOM_ADJ);

        // Should only compact cached processes.
        if (mCompactThrottleMaxOomAdj > CACHED_APP_MAX_ADJ) {
            mCompactThrottleMaxOomAdj = DEFAULT_COMPACT_THROTTLE_MAX_OOM_ADJ;
        }
    }

    @GuardedBy("mPhenotypeFlagLock")
    private void updateZramWritebackEnabled() {
        mZramWritebackEnabled = DeviceConfig.getBoolean(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                KEY_ZRAM_WRITEBACK_ENABLED, DEFAULT_ZRAM_WRITEBACK_ENABLED);
    }

    @GuardedBy("mPhenotypeFlagLock")
    private void updateZramWritebackForceDisableAlarmManager() {
        mZramWritebackForceDisableAlarmManager = DeviceConfig.getBoolean(
                DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                KEY_ZRAM_WRITEBACK_FORCE_DISABLE_ALARM_MANAGER,
                DEFAULT_ZRAM_WRITEBACK_FORCE_DISABLE_ALARM_MANAGER);
    }

    @GuardedBy("mPhenotypeFlagLock")
    private void updateZramWritebackWait() {
        mZramWritebackWaitSeconds = DeviceConfig.getLong(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                KEY_ZRAM_WRITEBACK_WAIT_SECONDS, DEFAULT_ZRAM_WRITEBACK_WAIT_SECONDS);
        // Don't allow negative values.
        if (mZramWritebackWaitSeconds < 0) {
            mZramWritebackWaitSeconds = DEFAULT_ZRAM_WRITEBACK_WAIT_SECONDS;
        }
    }

    @GuardedBy("mPhenotypeFlagLock")
    private void updateZramWritebackOomAdj() {
        mZramWritebackOomAdj = DeviceConfig.getInt(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                KEY_ZRAM_WRITEBACK_OOM_ADJ, OomAdjuster.DEFAULT_ZRAM_WRITEBACK_OOM_ADJ);
        mAm.mOomAdjuster.configureAdjForZramWriteback(mZramWritebackOomAdj);
    }

    @GuardedBy("mPhenotypeFlagLock")
    private void updateZramWritebackThresholdKb() {
        mZramWritebackThresholdKb = DeviceConfig.getLong(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                KEY_ZRAM_WRITEBACK_THRESHOLD_KB, DEFAULT_ZRAM_WRITEBACK_THRESHOLD_KB);
        if (mZramWritebackThresholdKb <= 0) {
            mZramWritebackThresholdKb = DEFAULT_ZRAM_WRITEBACK_THRESHOLD_KB;
        }
    }

    @GuardedBy("mPhenotypeFlagLock")
    private void updateZramWritebackGpuMemThresholdKb() {
        mZramWritebackGpuMemThresholdKb = DeviceConfig.getLong(
                DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                KEY_ZRAM_WRITEBACK_GPU_MEM_THRESHOLD_KB,
                DEFAULT_ZRAM_WRITEBACK_GPU_MEM_THRESHOLD_KB);
        if (mZramWritebackGpuMemThresholdKb < 0) {
            mZramWritebackGpuMemThresholdKb = DEFAULT_ZRAM_WRITEBACK_GPU_MEM_THRESHOLD_KB;
        }
    }

    @GuardedBy("mPhenotypeFlagLock")
    private void updateZramWritebackDmabufMemThresholdKb() {
        mZramWritebackDmabufMemThresholdKb = DeviceConfig.getLong(
                DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                KEY_ZRAM_WRITEBACK_DMABUF_MEM_THRESHOLD_KB,
                DEFAULT_ZRAM_WRITEBACK_DMABUF_MEM_THRESHOLD_KB);
        if (mZramWritebackDmabufMemThresholdKb < 0) {
            mZramWritebackDmabufMemThresholdKb = DEFAULT_ZRAM_WRITEBACK_DMABUF_MEM_THRESHOLD_KB;
        }
    }

    @GuardedBy("mPhenotypeFlagLock")
    private void updateFreezerDebounceTimeout() {
        mFreezerDebounceTimeout = DeviceConfig.getLong(
                DeviceConfig.NAMESPACE_ACTIVITY_MANAGER_NATIVE_BOOT,
                KEY_FREEZER_DEBOUNCE_TIMEOUT, mDefaultFreezerDebounceTimeout);

        if (mFreezerDebounceTimeout < 0) {
            mFreezerDebounceTimeout = mDefaultFreezerDebounceTimeout;
        }
        Slog.d(TAG_AM, "Freezer timeout set to " + mFreezerDebounceTimeout);
    }

    @GuardedBy("mPhenotypeFlagLock")
    private void updateFreezerExemptInstPkg() {
        mFreezerExemptInstPkg = DeviceConfig.getBoolean(
                DeviceConfig.NAMESPACE_ACTIVITY_MANAGER_NATIVE_BOOT,
                KEY_FREEZER_EXEMPT_INST_PKG, DEFAULT_FREEZER_EXEMPT_INST_PKG);
        Slog.d(TAG_AM, "Freezer exemption set to " + mFreezerExemptInstPkg);
    }

    @GuardedBy("mPhenotypeFlagLock")
    private void updateFreezerBinderState() {
        mFreezerBinderEnabled = DeviceConfig.getBoolean(
                DeviceConfig.NAMESPACE_ACTIVITY_MANAGER_NATIVE_BOOT,
                KEY_FREEZER_BINDER_ENABLED, DEFAULT_FREEZER_BINDER_ENABLED);
        mFreezerBinderDivisor = DeviceConfig.getLong(
                DeviceConfig.NAMESPACE_ACTIVITY_MANAGER_NATIVE_BOOT,
                KEY_FREEZER_BINDER_DIVISOR, DEFAULT_FREEZER_BINDER_DIVISOR);
        mFreezerBinderOffset = DeviceConfig.getInt(
                DeviceConfig.NAMESPACE_ACTIVITY_MANAGER_NATIVE_BOOT,
                KEY_FREEZER_BINDER_OFFSET, DEFAULT_FREEZER_BINDER_OFFSET);
        mFreezerBinderThreshold = DeviceConfig.getLong(
                DeviceConfig.NAMESPACE_ACTIVITY_MANAGER_NATIVE_BOOT,
                KEY_FREEZER_BINDER_THRESHOLD, DEFAULT_FREEZER_BINDER_THRESHOLD);
        mFreezerBinderCallbackEnabled = DeviceConfig.getBoolean(
                DeviceConfig.NAMESPACE_ACTIVITY_MANAGER_NATIVE_BOOT,
                KEY_FREEZER_BINDER_CALLBACK_ENABLED, DEFAULT_FREEZER_BINDER_CALLBACK_ENABLED);
        mFreezerBinderCallbackThrottle = DeviceConfig.getLong(
                DeviceConfig.NAMESPACE_ACTIVITY_MANAGER_NATIVE_BOOT,
                KEY_FREEZER_BINDER_CALLBACK_THROTTLE, DEFAULT_FREEZER_BINDER_CALLBACK_THROTTLE);
        mFreezerBinderAsyncThreshold = DeviceConfig.getInt(
                DeviceConfig.NAMESPACE_ACTIVITY_MANAGER_NATIVE_BOOT,
                KEY_FREEZER_BINDER_ASYNC_THRESHOLD, DEFAULT_FREEZER_BINDER_ASYNC_THRESHOLD);
        Slog.d(TAG_AM, "Freezer binder state set to enabled=" + mFreezerBinderEnabled
                + ", divisor=" + mFreezerBinderDivisor
                + ", offset=" + mFreezerBinderOffset
                + ", threshold=" + mFreezerBinderThreshold
                + ", callback enabled=" + mFreezerBinderCallbackEnabled
                + ", callback throttle=" + mFreezerBinderCallbackThrottle
                + ", async threshold=" + mFreezerBinderAsyncThreshold);
    }

    private boolean parseProcStateThrottle(String procStateThrottleString) {
        String[] procStates = TextUtils.split(procStateThrottleString, ",");
        mProcStateThrottle.clear();
        for (String procState : procStates) {
            try {
                mProcStateThrottle.add(Integer.parseInt(procState));
            } catch (NumberFormatException e) {
                Slog.e(TAG_AM, "Failed to parse default app compaction proc state: "
                        + procState);
                return false;
            }
        }
        return true;
    }

    /**
     * Returns the earliest time (relative) from now that the app can be frozen.
     * @param app The app to update
     * @param delayMillis How much to delay freezing by
     */
    @GuardedBy("mProcLock")
    @SuppressWarnings("GuardedBy")
    private long updateEarliestFreezableTime(ProcessRecord app, long delayMillis) {
        final long now = SystemClock.uptimeMillis();
        app.mOptRecord.setEarliestFreezableTime(
                Math.max(app.mOptRecord.getEarliestFreezableTime(), now + delayMillis));
        return app.mOptRecord.getEarliestFreezableTime() - now;
    }

    // This will ensure app will be out of the freezer for at least mFreezerDebounceTimeout.
    @GuardedBy("mAm")
    @SuppressWarnings("GuardedBy")
    void unfreezeTemporarily(ProcessRecord app, @UnfreezeReason int reason) {
        unfreezeTemporarily(app, reason, mFreezerDebounceTimeout);
    }

    // This will ensure app will be out of the freezer for at least mFreezerDebounceTimeout.
    @GuardedBy("mAm")
    @SuppressWarnings("GuardedBy")
    void unfreezeTemporarily(ProcessRecord app, @UnfreezeReason int reason, long delayMillis) {
        if (mUseFreezer) {
            synchronized (mProcLock) {
                // Move the earliest freezable time further, if necessary
                final long delay = updateEarliestFreezableTime(app, delayMillis);
                if (app.mOptRecord.isFrozen() || app.mOptRecord.isPendingFreeze()) {
                    unfreezeAppLSP(app, reason);
                    freezeAppAsyncLSP(app, delay);
                }
            }
        }
    }

    @GuardedBy({"mAm", "mProcLock"})
    void freezeAppAsyncLSP(ProcessRecord app) {
        freezeAppAsyncLSP(app, updateEarliestFreezableTime(app, mFreezerDebounceTimeout));
    }

    @GuardedBy({"mAm", "mProcLock"})
    void forceFreezeAppAsyncLSP(ProcessRecord app) {
        freezeAppAsyncInternalLSP(app, 0 /* delayMillis */, true /* force */);
    }

    @GuardedBy({"mAm", "mProcLock"})
    private void freezeAppAsyncLSP(ProcessRecord app, @UptimeMillisLong long delayMillis) {
        freezeAppAsyncInternalLSP(app, delayMillis, false /* force */);
    }

    @GuardedBy({"mAm", "mProcLock"})
    void freezeAppAsyncAtEarliestLSP(ProcessRecord app) {
        freezeAppAsyncLSP(app, updateEarliestFreezableTime(app, 0));
    }

    // TODO: Update freezeAppAsyncAtEarliestLSP to actually freeze the app at the earliest
    // and remove this method.
    @GuardedBy({"mAm", "mProcLock"})
    void freezeAppAsyncImmediateLSP(ProcessRecord app) {
        freezeAppAsyncInternalLSP(app, 0 /* delayMillis */, false /* force */);
    }

    @GuardedBy({"mAm", "mProcLock"})
    @SuppressWarnings("GuardedBy")
    private void freezeAppAsyncInternalLSP(ProcessRecord app, @UptimeMillisLong long delayMillis,
            boolean force) {
        final ProcessCachedOptimizerRecord opt = app.mOptRecord;
        if (opt.isPendingFreeze()) {
            if (delayMillis == 0) {
                // Caller is requesting to freeze the process without delay, so remove
                // any already posted messages which would have been handled with a delay and
                // post a new message without a delay.
                mFreezeHandler.removeMessages(SET_FROZEN_PROCESS_MSG, app);
                mFreezeHandler.sendMessage(mFreezeHandler.obtainMessage(
                        SET_FROZEN_PROCESS_MSG, DO_FREEZE, force ? 1 : 0, app));
            }
            // Skip redundant DO_FREEZE message
            return;
        }

        if (opt.isFreezeSticky() && !force) {
            if (DEBUG_FREEZER) {
                Slog.d(TAG_AM,
                        "Skip freezing because unfrozen state is sticky pid=" + app.getPid() + " "
                                + app.processName);
            }
            return;
        }

        if (app.getSetAdj() >= CACHED_APP_MIN_ADJ) {
            final IApplicationThread thread = app.getThread();
            if (thread != null) {
                try {
                    thread.scheduleTrimMemory(TRIM_MEMORY_BACKGROUND);
                } catch (RemoteException e) {
                    // do nothing
                }
            }
        }
        reportProcessFreezableChangedLocked(app);
        app.mOptRecord.setLastUsedTimeout(delayMillis);
        mFreezeHandler.sendMessageDelayed(
                mFreezeHandler.obtainMessage(SET_FROZEN_PROCESS_MSG, DO_FREEZE, force ? 1 : 0, app),
                delayMillis);
        opt.setPendingFreeze(true);
        if (DEBUG_FREEZER) {
            Slog.d(TAG_AM, "Async freezing " + app.getPid() + " " + app.processName);
        }
    }

    /**
     * Returns true if the app was frozen and became unfrozen, otherwise false.
     *
     * Do not call this directly.  It will unfreeze a process but it will not send out any
     * notifications.  Instead call unfreezeAppLSP().
     */
    @GuardedBy({"mAm", "mProcLock", "mFreezerLock"})
    @SuppressWarnings("GuardedBy")
    private boolean unfreezeAppInternalLSP(ProcessRecord app, @UnfreezeReason int reason,
            boolean force) {
        final int pid = app.getPid();
        final ProcessCachedOptimizerRecord opt = app.mOptRecord;
        boolean sticky = opt.isFreezeSticky();
        if (sticky && !force) {
            // Sticky freezes will not change their state unless forced out of it.
            if (DEBUG_FREEZER) {
                Slog.d(TAG_AM,
                        "Skip unfreezing because frozen state is sticky pid=" + pid + " "
                                + app.processName);
            }
            return false;
        }
        boolean processFreezableChangeReported = false;
        if (opt.isPendingFreeze()) {
            // Remove pending DO_FREEZE message
            mFreezeHandler.removeMessages(SET_FROZEN_PROCESS_MSG, app);
            opt.setPendingFreeze(false);
            reportProcessFreezableChangedLocked(app);
            processFreezableChangeReported = true;
            if (DEBUG_FREEZER) {
                Slog.d(TAG_AM, "Cancel freezing " + pid + " " + app.processName);
            }
        }

        UidRecord uidRec = app.getUidRecord();
        if (uidRec != null && uidRec.isFrozen()) {
            uidRec.setFrozen(false);
            postUidFrozenMessage(uidRec.getUid(), false);
        }

        opt.setFreezerOverride(false);
        // If the process has no valid PID, it cannot be frozen or freezing. Return false.
        if (pid == 0) {
            return false;
        }

        if (Flags.freezerReleaseLockDuringJni()) {
            // If the process is currently freezing (unlocked JNI in progress), we cannot
            // unfreeze it immediately. Mark it as pending unfreeze; the freezer thread
            // will execute the unfreeze once it finishes JNI and re-acquires the locks.
            if (opt.getFreezeState() == ProcessCachedOptimizerRecord.FREEZE_STATE_FREEZING) {
                opt.setPendingUnfreeze(true);
                opt.setPendingUnfreezeReason(reason);
                if (DEBUG_FREEZER) {
                    Slog.d(TAG_AM, "Pending unfreeze set for " + pid + " " + app.processName
                            + " reason=" + reason);
                }
                return false;
            }
        }
        // Only proceed with OS-level unfreeze operations if the process is currently frozen.
        // Note: Processes in FREEZE_STATE_FREEZING are handled above by setting pendingUnfreeze.
        if (!opt.isFrozen()) {
            return false;
        }

        if (Flags.cancelZramWritebackOnUnfreeze()) {
            Object token = opt.getPendingWritebackToken();
            if (token != null) {
                opt.setPendingWritebackToken(null);
                if (token instanceof AlarmManager.OnAlarmListener) {
                    AlarmManager alarmManager = mAm.mContext.getSystemService(AlarmManager.class);
                    if (alarmManager != null && mCompactionHandler != null) {
                        final AlarmManager.OnAlarmListener listener =
                                (AlarmManager.OnAlarmListener) token;
                        mCompactionHandler.post(() -> alarmManager.cancel(listener));
                    }
                } else if (token instanceof ZramWritebackData) {
                    mCompactionHandler.removeEqualMessages(ZRAM_WRITEBACK_MSG, token);
                }
            }
        }

        // Unfreeze the binder interface first, to avoid transactions triggered by timers fired
        // right after unfreezing the process to fail
        boolean processKilled = false;

        try {
            int freezeInfo = mFreezer.getBinderFreezeInfo(pid);

            if ((freezeInfo & SYNC_RECEIVED_WHILE_FROZEN) != 0) {
                Slog.d(TAG_AM, "pid " + pid + " " + app.processName
                        + " received sync transactions while frozen, killing");
                app.killLocked("Sync transaction while in frozen state",
                        ApplicationExitInfo.REASON_FREEZER,
                        ApplicationExitInfo.SUBREASON_FREEZER_BINDER_TRANSACTION, true);
                processKilled = true;
            }

            if ((freezeInfo & ASYNC_RECEIVED_WHILE_FROZEN) != 0 && DEBUG_FREEZER) {
                Slog.d(TAG_AM, "pid " + pid + " " + app.processName
                        + " received async transactions while frozen");
            }
        } catch (Exception e) {
            Slog.d(TAG_AM, "Unable to query binder frozen info for pid " + pid + " "
                    + app.processName + ". Killing it. Exception: " + e);
            app.killLocked("Unable to query binder frozen stats",
                    ApplicationExitInfo.REASON_FREEZER,
                    ApplicationExitInfo.SUBREASON_FREEZER_BINDER_IOCTL, true);
            processKilled = true;
        }

        if (processKilled) {
            return false;
        }
        if (!processFreezableChangeReported) {
            reportProcessFreezableChangedLocked(app);
        }

        long freezeTime = opt.getFreezeUnfreezeTime();

        try {
            mFreezer.freezeBinder(pid, false, FREEZE_BINDER_TIMEOUT_MS);
        } catch (RuntimeException e) {
            Slog.e(TAG_AM, "Unable to unfreeze binder for " + pid + " " + app.processName
                    + ". Killing it");
            app.killLocked("Unable to unfreeze",
                    ApplicationExitInfo.REASON_FREEZER,
                    ApplicationExitInfo.SUBREASON_FREEZER_BINDER_IOCTL, true);
            return false;
        }

        try {
            traceAppFreeze(app.processName, pid, reason);
            mFreezer.setProcessFrozen(pid, app.getCgroupUid(), false);

            opt.setFreezeUnfreezeTime(SystemClock.uptimeMillis());
            opt.setUnfreezeReason(reason);
            opt.setFrozen(false);
            final boolean wasZramWrittenBack = app.isZramWrittenBack();
            mAm.mProcessStateController.setIsZramWrittenBack(app, false);
            if (wasZramWrittenBack) {
                prefetchZram(app, reason);
            }
            mFrozenProcesses.delete(pid);
            mAm.mProcessStateController.setFrozenProcessCount(mFrozenProcesses.size());
        } catch (Exception e) {
            Slog.e(TAG_AM, "Unable to unfreeze " + pid + " " + app.processName
                    + ". This might cause inconsistency or UI hangs.");
        }

        if (!opt.isFrozen()) {
            Slog.d(TAG_AM, "sync unfroze " + pid + " " + app.processName + " for " + reason);

            mFreezeHandler.sendMessage(
                    mFreezeHandler.obtainMessage(REPORT_UNFREEZE_MSG,
                        pid,
                        (int) Math.min(opt.getFreezeUnfreezeTime() - freezeTime, Integer.MAX_VALUE),
                        new Pair<ProcessRecord, Integer>(app, reason)));
            return true;
        }
        return false;
    }

    @GuardedBy({"mAm", "mProcLock"})
    @SuppressWarnings("GuardedBy")
    void unfreezeAppLSP(ProcessRecord app, @UnfreezeReason int reason, boolean force) {
        final boolean shouldDispatch;
        synchronized (mFreezerLock) {
            shouldDispatch = unfreezeAppInternalLSP(app, reason, force);
        }
        if (shouldDispatch) {
            app.mOptRecord.dispatchUnfrozenEvent();
        }
    }

    @GuardedBy({"mAm", "mProcLock"})
    @SuppressWarnings("GuardedBy")
    void unfreezeAppLSP(ProcessRecord app, @UnfreezeReason int reason) {
        unfreezeAppLSP(app, reason, false);
    }

    /**
     * This quick function works around the race condition between WM/ATMS and AMS, allowing
     * the former to directly unfreeze a frozen process before the latter runs updateOomAdj.
     * After the race issue is solved, this workaround can be removed. (b/213288355)
     * The caller of this function should still trigger updateOomAdj for AMS to unfreeze the app.
     * @param pid pid of the process to be unfrozen
     */
    void unfreezeProcess(int pid, @OomAdjReason int reason) {
        final ProcessRecord app;
        synchronized (mFreezerLock) {
            app = mFrozenProcesses.get(pid);
            if (app == null) {
                return;
            }
            Slog.d(TAG_AM, "quick sync unfreeze " + pid + " for " +  reason);
            try {
                mFreezer.freezeBinder(pid, false, FREEZE_BINDER_TIMEOUT_MS);
            } catch (RuntimeException e) {
                Slog.e(TAG_AM, "Unable to quick unfreeze binder for " + pid);
                return;
            }

            try {
                traceAppFreeze(app.processName, pid, reason);
                mFreezer.setProcessFrozen(pid, app.getCgroupUid(), false);
            } catch (Exception e) {
                Slog.e(TAG_AM, "Unable to quick unfreeze " + pid);
            }
        }
        app.mOptRecord.dispatchUnfrozenEvent();
    }

    /**
     * Trace app freeze status
     * @param processName The name of the target process
     * @param pid The pid of the target process
     * @param reason UNFREEZE_REASON_XXX (>=0) for unfreezing and -1 for freezing
     */
    private static void traceAppFreeze(String processName, int pid, int reason) {
        Trace.instantForTrack(Trace.TRACE_TAG_ACTIVITY_MANAGER, ATRACE_FREEZER_TRACK,
                (reason < 0 ? "Freeze " : "Unfreeze ") + processName + ":" + pid + " " + reason);
    }

    /**
     * To be called when the given app is killed.
     */
    @GuardedBy({"mAm", "mProcLock"})
    @SuppressWarnings("GuardedBy")
    void onCleanupApplicationRecordLocked(ProcessRecord app) {
        if (mUseFreezer) {
            final ProcessCachedOptimizerRecord opt = app.mOptRecord;
            if (opt.isPendingFreeze()) {
                // Remove pending DO_FREEZE message
                mFreezeHandler.removeMessages(SET_FROZEN_PROCESS_MSG, app);
                opt.setPendingFreeze(false);
            }

            final UidRecord uidRec = app.getUidRecord();
            if (uidRec != null) {
                final boolean isFrozen = uidRec.getNumOfProcs() > 1
                        && uidRec.areAllProcessesFrozen(app);
                if (isFrozen != uidRec.isFrozen()) {
                    uidRec.setFrozen(isFrozen);
                    postUidFrozenMessage(uidRec.getUid(), isFrozen);
                }
            }

            mFrozenProcesses.delete(app.getPid());
            mAm.mProcessStateController.setFrozenProcessCount(mFrozenProcesses.size());
        }
    }

    void onWakefulnessChanged(int wakefulness) {
        if(wakefulness == PowerManagerInternal.WAKEFULNESS_AWAKE) {
            if (useCompaction()) {
                // Remove any pending compaction we may have scheduled to happen while screen was
                // off
                cancelAllCompactions(CancelCompactReason.SCREEN_ON);
            }
        }
    }

    void cancelAllCompactions(CancelCompactReason reason) {
        synchronized (mProcLock) {
            while(!mPendingCompactionProcesses.isEmpty()) {
                if (DEBUG_COMPACTION) {
                    Slog.e(TAG_AM,
                            "Cancel pending compaction as system is awake for process="
                                    + mPendingCompactionProcesses.get(0).processName);
                }
                cancelCompactionForProcess(mPendingCompactionProcesses.get(0), reason);
            }
            mPendingCompactionProcesses.clear();
        }
    }

    @GuardedBy("mProcLock")
    @SuppressWarnings("GuardedBy")
    void cancelCompactionForProcess(ProcessRecord app, CancelCompactReason cancelReason) {
        boolean cancelled = false;
        if (mPendingCompactionProcesses.contains(app)) {
            app.mOptRecord.setHasPendingCompact(false);
            mPendingCompactionProcesses.remove(app);
            cancelled = true;
        }
        if (DefaultProcessDependencies.mPidCompacting == app.mPid) {
            cancelCompaction();
            cancelled = true;
        }
        if (cancelled) {
            mCompactStatsManager.logCompactionCancelled(cancelReason);
            if (DEBUG_COMPACTION) {
                Slog.d(TAG_AM,
                        "Cancelled pending or running compactions for process: " +
                                app.processName != null ? app.processName : "" +
                                " reason: " + cancelReason.name());
            }
        }
    }

    @GuardedBy({"mService", "mProcLock"})
    void onOomAdjustChanged(@OomAdjust int oldAdj, @OomAdjust int newAdj, ProcessRecord app) {
        if (useCompaction()) {
            // Cancel any currently executing compactions
            // if the process moved out of cached state
            if (newAdj < oldAdj && newAdj < CACHED_APP_MIN_ADJ) {
                cancelCompactionForProcess(app, CancelCompactReason.OOM_IMPROVEMENT);
            }
        }
    }

    /**
     * Callback received after a process has been frozen.
     */
    void onProcessFrozen(ProcessRecord frozenProc) {
        if (useCompaction()) {
            synchronized (mProcLock) {
                // only full-compact if process is cached
                if (frozenProc.getSetAdj() >= mCompactThrottleMinOomAdj) {
                    compactApp(frozenProc, COMPACT_PROFILE_FULL, COMPACT_SOURCE_APP, false);
                }
            }
        }
        frozenProc.onProcessFrozen();
    }

    /**
     * Callback received when an attempt to freeze a process is cancelled (failed).
     */
    void onProcessFrozenCancelled(ProcessRecord app) {
        app.onProcessFrozenCancelled();
    }

    /**
     * Computes the final compaction profile to be used which depends on compaction
     * features enabled and swap usage.
     */
    @CompactProfile int resolveCompactionProfile(@CompactProfile int profile) {
        if (profile == COMPACT_PROFILE_FULL) {
            double swapFreePercent = getFreeSwapPercent();
            // Downgrade compaction under swap memory pressure
            if (swapFreePercent < COMPACT_DOWNGRADE_FREE_SWAP_THRESHOLD) {
                profile = COMPACT_PROFILE_SOME;
                mCompactStatsManager.logCompactionDowngrade();
                if (DEBUG_COMPACTION) {
                    Slog.d(TAG_AM,
                            "Downgraded compaction to " + compactProfileToString(profile)
                                    + " due to low swap. Swap Free% " + swapFreePercent);
                }
            }
        }

        if (!ENABLE_SHARED_AND_CODE_COMPACT) {
            if (profile == COMPACT_PROFILE_SOME) {
                profile = COMPACT_PROFILE_NONE;
            } else if (profile == COMPACT_PROFILE_FULL) {
                profile = COMPACT_PROFILE_ANON;
            }
            if (DEBUG_COMPACTION) {
                Slog.d(TAG_AM,
                        "Final compaction profile " + compactProfileToString(profile)
                                + " due to file compact disabled");
            }
        }

        return profile;
    }

    boolean isProcessFrozen(int pid) {
        synchronized (mProcLock) {
            return mFrozenProcesses.contains(pid);
        }
    }

    private IMmd getMmd() {
        if (mMmd == null) {
            IBinder b = ServiceManager.getService(MMD_SERVICE_NAME);
            if (b != null) {
                mMmd = IMmd.Stub.asInterface(b);
            }
            if (mMmd == null && DEBUG_WRITEBACK) {
                Slog.w(TAG_AM, "mmd service not available");
            }
        }
        return mMmd;
    }

    @VisibleForTesting
    void setMmd(IMmd mmd) {
        mMmd = mmd;
    }

    @VisibleForTesting
    void setKernelAllocationStatsForTest(@NonNull KernelAllocationStatsProvider provider) {
        mKernelAllocationStats = provider;
    }

    private static int getCompactionFlags(@CompactProfile int profile) {
        if (profile == COMPACT_PROFILE_FULL) {
            return COMPACT_ACTION_FILE_FLAG | COMPACT_ACTION_ANON_FLAG;
        } else if (profile == COMPACT_PROFILE_SOME) {
            return COMPACT_ACTION_FILE_FLAG;
        } else if (profile == COMPACT_PROFILE_ANON) {
            return COMPACT_ACTION_ANON_FLAG;
        }
        return 0;
    }

    private boolean cancelZramWritebackIfNeeded(Object token, ZramWritebackData data) {
        if (!Flags.cancelZramWritebackOnUnfreeze()) {
            return false;
        }
        final ProcessRecord app = data.app();
        synchronized (mProcLock) {
            Object pendingToken = getPendingWritebackToken(app.mOptRecord);
            if (pendingToken != token) {
                int eventType = FrameworkStatsLog
                        .ZRAM_WRITEBACK_EVENT__EVENT_TYPE__CANCELED_TOKEN_MISMATCH;
                if (pendingToken == null || !isFrozen(app)) {
                    eventType = FrameworkStatsLog
                            .ZRAM_WRITEBACK_EVENT__EVENT_TYPE__CANCELED_UNFROZEN;
                }
                logZramWritebackEvent(eventType, data, /* bytesWritten= */ 0,
                        /* uncompressedPages= */ -1);
                return true;
            }
            if (!isFrozen(app)) {
                setPendingWritebackToken(app.mOptRecord, null);
                logZramWritebackEvent(FrameworkStatsLog
                                .ZRAM_WRITEBACK_EVENT__EVENT_TYPE__CANCELED_UNFROZEN,
                        data, /* bytesWritten= */ 0,
                        /* uncompressedPages= */ -1);
                return true;
            }
            setPendingWritebackToken(app.mOptRecord, null);
        }
        return false;
    }

    private ZramWritebackData checkZramWritebackPolicy(ZramWritebackData data) {
        // The per-process zram writeback feature is controlled by a few toggles:
        // 1. Flags.enableZramWriteback: aconfig flag for trunk stable rollout
        // 2. mZramWritebackEnabled: phenotype flag for server controlled experiment
        // Both of the above need to be enabled for the feature to be turned on,
        // alternatively OEMs could force enabling the feature via the 3rd
        // toggle: resource overlay named mPerProcessZramWritebackForceEnabled.
        final boolean zramWritebackEnabled = mZramWritebackPerProcessForceEnabled
                || (Flags.enableZramWriteback() && mZramWritebackEnabled);
        if (!zramWritebackEnabled) {
            logZramWritebackEvent(
                    FrameworkStatsLog.ZRAM_WRITEBACK_EVENT__EVENT_TYPE__DISABLED_BY_FLAG,
                    data, /* bytesWritten= */ 0, /* uncompressedPages= */ -1);
            return null;
        }

        final int pid = data.pid();
        final String processName = data.processName();
        final long zramUsedDeltaKb = data.zramUsedDeltaKb();
        final boolean hasActivities = data.hasActivities();

        if (DEBUG_WRITEBACK) {
            Slog.i(
                TAG_AM,
                "maybeWritebackZram "
                        + " enableZramWriteback(flag): "
                        + Flags.enableZramWriteback()
                        + " enableZramWriteback(deviceConfig): "
                        + mZramWritebackEnabled
                        + " enableZramWriteback(resourceOverlay): "
                        + mZramWritebackPerProcessForceEnabled
                        + " processName: "
                        + processName
                        + " pid: "
                        + pid
                        + " zramUsedDeltaKb: "
                        + zramUsedDeltaKb
                        + " hasActivities: "
                        + hasActivities
                        );
        }

        final long gpuThresholdKb;
        final long dmaBufThresholdKb;
        final long thresholdKb;
        synchronized (mPhenotypeFlagLock) {
            gpuThresholdKb = mZramWritebackGpuMemThresholdKb;
            dmaBufThresholdKb = mZramWritebackDmabufMemThresholdKb;
            thresholdKb = mZramWritebackThresholdKb;
        }

        long graphicsMemKbVal = data.gpuMemKb();
        if (graphicsMemKbVal < 0) {
            graphicsMemKbVal = getGpuMemoryKb(pid);
        }
        final long graphicsMemKb = graphicsMemKbVal;
        final boolean gpuMemoryTooHigh = graphicsMemKb > gpuThresholdKb;

        long dmaBufSizeKbVal = data.dmaBufKb();
        if (dmaBufSizeKbVal < 0) {
            dmaBufSizeKbVal = mKernelAllocationStats.getDmabufSizeForProcessKb(pid);
        }
        final long dmaBufSizeKb = dmaBufSizeKbVal;
        final boolean dmaBufMemTooHigh = dmaBufSizeKb > dmaBufThresholdKb;

        // Create resolved data for logging
        final ZramWritebackData resolvedData = new ZramWritebackData(
                data.app(), data.pid(), data.processName(), data.packageName(), data.uid(),
                data.zramUsedDeltaKb(), data.hasActivities(),
                graphicsMemKb, gpuMemoryTooHigh,
                dmaBufSizeKb, dmaBufMemTooHigh);

        int eventTypeToLog =
                FrameworkStatsLog.ZRAM_WRITEBACK_EVENT__EVENT_TYPE__SKIPPED_OTHER_REASONS;
        boolean failed = false;

        if (zramUsedDeltaKb >= thresholdKb) {
            eventTypeToLog =
                    FrameworkStatsLog
                            .ZRAM_WRITEBACK_EVENT__EVENT_TYPE__SKIPPED_RSS_SWAP_TOO_HIGH;
            failed = true;
        } else if (!hasActivities) {
            eventTypeToLog =
                    FrameworkStatsLog
                            .ZRAM_WRITEBACK_EVENT__EVENT_TYPE__SKIPPED_NO_ACTIVITY;
            failed = true;
        } else if (gpuMemoryTooHigh) {
            eventTypeToLog =
                    FrameworkStatsLog
                            .ZRAM_WRITEBACK_EVENT__EVENT_TYPE__SKIPPED_GPU_MEMORY_TOO_HIGH;
            failed = true;
        } else if (dmaBufMemTooHigh) {
            eventTypeToLog =
                    FrameworkStatsLog
                            .ZRAM_WRITEBACK_EVENT__EVENT_TYPE__SKIPPED_DMA_BUF_TOO_HIGH;
            failed = true;
        } else {
            final IMmd mmd = getMmd();
            if (mmd == null) {
                eventTypeToLog =
                        FrameworkStatsLog
                                .ZRAM_WRITEBACK_EVENT__EVENT_TYPE__SKIPPED_MMD_SERVICE_UNAVAILABLE;
                failed = true;
            } else {
                try {
                    if (mHasZramWritebackSupport == null) {
                        mHasZramWritebackSupport = mmd.supportsProcessMemoryZramOps();
                    }
                    if (!Boolean.TRUE.equals(mHasZramWritebackSupport)) {
                        eventTypeToLog = FrameworkStatsLog
                                .ZRAM_WRITEBACK_EVENT__EVENT_TYPE__SKIPPED_UNSUPPORTED_BY_MMD;
                        failed = true;
                    }
                } catch (RemoteException e) {
                    eventTypeToLog = FrameworkStatsLog
                            .ZRAM_WRITEBACK_EVENT__EVENT_TYPE__FAILED_OTHER;
                    Slog.w(TAG_AM, "Failed to call mmd.", e);
                    failed = true;
                }
            }
        }

        if (failed) {
            if (eventTypeToLog != FrameworkStatsLog
                    .ZRAM_WRITEBACK_EVENT__EVENT_TYPE__STARTED) {
                Trace.instantForTrack(Trace.TRACE_TAG_ACTIVITY_MANAGER,
                        ATRACE_ZRAM_WRITEBACK_TRACK,
                        "ZramWriteback: did not attempt writeback for "
                                + processName + ":" + pid + " eventType: " + eventTypeToLog);
            }
            logZramWritebackEvent(eventTypeToLog, resolvedData, /* bytesWritten= */ 0,
                    /* uncompressedPages= */ -1);
            return null;
        }
        return resolvedData;
    }

    private void performWriteback(ZramWritebackData data) {
        final IMmd mmd = getMmd();
        if (mmd == null) {
            logZramWritebackEvent(FrameworkStatsLog
                            .ZRAM_WRITEBACK_EVENT__EVENT_TYPE__SKIPPED_MMD_SERVICE_UNAVAILABLE,
                    data, /* bytesWritten= */ 0, /* uncompressedPages= */ -1);
            return;
        }

        final int pid = data.pid();
        final String processName = data.processName();
        final ZramWritebackData finalData = data;

        final IMmdProcessWritebackCallback callback =
                new IMmdProcessWritebackCallback.Stub() {
                    @Override
                    @RequiresNoPermission
                    @SuppressWarnings("GuardedBy")
                    public void onProcessMemoryWritebackComplete(
                            byte status, long bytesWritten) {
                        if (status != IMmdProcessWritebackCallback.WritebackStatus.SUCCESS
                                && DEBUG_WRITEBACK) {
                            Slog.d(TAG_AM, "onProcessMemoryWritebackComplete failed for "
                                            + processName + ":" + pid + "status=" + status);
                        }
                        Trace.asyncTraceForTrackEnd(Trace.TRACE_TAG_ACTIVITY_MANAGER,
                                ATRACE_ZRAM_WRITEBACK_TRACK, pid);
                        Trace.instantForTrack(Trace.TRACE_TAG_ACTIVITY_MANAGER,
                                ATRACE_ZRAM_WRITEBACK_TRACK,
                                "ZramWriteback: writeback completed for "
                                        + processName + ":" + pid + " status: " + status);
                        if (status == IMmdProcessWritebackCallback.WritebackStatus.SUCCESS) {
                            synchronized (mAm) {
                                synchronized (mAm.mProcLock) {
                                    mAm.mProcessStateController
                                            .setIsZramWrittenBack(finalData.app(), true);
                                }
                            }
                        }
                        logZramWritebackEvent(getZramWritebackEventType(status), finalData,
                                bytesWritten, getUncompressedPagesOnZramDisk());
                    }
                };
        int eventTypeToLog = FrameworkStatsLog.ZRAM_WRITEBACK_EVENT__EVENT_TYPE__STARTED;
        try {
            final FileDescriptor fd = Process.openPidFd(pid, 0);
            try (final ParcelFileDescriptor pfd =
                    ParcelFileDescriptor.adoptFd(fd.getInt$())) {
                Trace.asyncTraceForTrackBegin(Trace.TRACE_TAG_ACTIVITY_MANAGER,
                        ATRACE_ZRAM_WRITEBACK_TRACK, "asyncWritebackProcessZramMemory", pid);
                mmd.asyncWritebackProcessZramMemory(pfd, callback);
            }
        } catch (IOException e) {
            eventTypeToLog =
                    FrameworkStatsLog.ZRAM_WRITEBACK_EVENT__EVENT_TYPE__FAILED_OTHER;
            Slog.w(TAG_AM, "Failed to get pidfd for " + pid, e);
        } catch (RemoteException e) {
            eventTypeToLog =
                    FrameworkStatsLog.ZRAM_WRITEBACK_EVENT__EVENT_TYPE__FAILED_OTHER;
            Slog.w(TAG_AM, "Failed to call mmd.", e);
        } finally {
            if (eventTypeToLog != FrameworkStatsLog.ZRAM_WRITEBACK_EVENT__EVENT_TYPE__STARTED) {
                Trace.instantForTrack(Trace.TRACE_TAG_ACTIVITY_MANAGER,
                        ATRACE_ZRAM_WRITEBACK_TRACK,
                        "ZramWriteback: did not attempt writeback for "
                                + processName + ":" + pid + " eventType: " + eventTypeToLog);
            }
            logZramWritebackEvent(eventTypeToLog, data, /* bytesWritten= */ 0,
                    /* uncompressedPages= */ -1);
        }
    }

    private void maybeWritebackZram(ZramWritebackData data) {
        ZramWritebackData resolvedData = checkZramWritebackPolicy(data);
        if (resolvedData != null) {
            performWriteback(resolvedData);
        }
    }

    private void writebackZramNewPath(Object token, ZramWritebackData data) {
        if (!cancelZramWritebackIfNeeded(token, data)) {
            performWriteback(data);
        }
    }

    private void considerZramWriteback(ProcessRecord proc, int pid, String name,
            String packageName, int uid, long zramUsedDeltaKb, boolean hasActivities) {
        final boolean forceDisableAlarmManager;
        final long waitSeconds;
        synchronized (mPhenotypeFlagLock) {
            forceDisableAlarmManager = mZramWritebackForceDisableAlarmManager;
            waitSeconds = mZramWritebackWaitSeconds;
        }

        if (Flags.cancelZramWritebackOnUnfreeze()) {
            final ZramWritebackData rawData = new ZramWritebackData(proc,
                    pid, name, packageName, uid, zramUsedDeltaKb,
                    hasActivities, -1, false, -1, false);

            final ZramWritebackData resolvedData = checkZramWritebackPolicy(rawData);
            if (resolvedData == null) {
                // Policy check failed, already logged. Do not schedule.
                return;
            }

            // Policy check passed. Log QUEUED and schedule.
            logZramWritebackEvent(
                    FrameworkStatsLog.ZRAM_WRITEBACK_EVENT__EVENT_TYPE__QUEUED,
                    resolvedData, /* bytesWritten= */ 0,
                    getUncompressedPagesOnZramDisk());

            AlarmManager alarmManager = Flags.zramWritebackUseAlarmManager()
                    && !forceDisableAlarmManager
                    ? mAm.mContext.getSystemService(AlarmManager.class) : null;
            final ProcessCachedOptimizerRecord opt = proc.mOptRecord;
            if (alarmManager != null) {
                final WritebackAlarmListener listener =
                        new WritebackAlarmListener(resolvedData);
                synchronized (mProcLock) {
                    setPendingWritebackToken(opt, listener);
                }
                alarmManager.setWindow(AlarmManager.ELAPSED_REALTIME,
                        SystemClock.elapsedRealtime()
                                + waitSeconds * 1000,
                        ZRAM_WRITEBACK_ALARM_WINDOW_MS,
                        "ZramWriteback",
                        listener,
                        mCompactionHandler);
            }
        } else {
            // Old path: schedule unconditionally (policy checks done at trigger time)
            final ZramWritebackData data = new ZramWritebackData(proc,
                    pid, name, packageName, uid, zramUsedDeltaKb,
                    hasActivities, -1, false, -1, false);

            AlarmManager alarmManager = Flags.zramWritebackUseAlarmManager()
                    && !forceDisableAlarmManager
                    ? mAm.mContext.getSystemService(AlarmManager.class) : null;
            if (alarmManager != null) {
                alarmManager.setWindow(AlarmManager.ELAPSED_REALTIME,
                        SystemClock.elapsedRealtime()
                                + waitSeconds * 1000,
                        ZRAM_WRITEBACK_ALARM_WINDOW_MS,
                        "ZramWriteback",
                        () -> maybeWritebackZram(data),
                        mCompactionHandler);
            } else {
                mCompactionHandler.sendMessageDelayed(
                        mCompactionHandler.obtainMessage(ZRAM_WRITEBACK_MSG, data),
                        waitSeconds * 1000);
            }
        }
    }

    private static int getZramWritebackEventType(byte status) {
        switch (status) {
            case IMmdProcessWritebackCallback.WritebackStatus.SUCCESS:
                return FrameworkStatsLog.ZRAM_WRITEBACK_EVENT__EVENT_TYPE__SUCCEEDED;
            case IMmdProcessWritebackCallback.WritebackStatus.FAILURE_DEVICE_FULL:
                return FrameworkStatsLog.ZRAM_WRITEBACK_EVENT__EVENT_TYPE__FAILED_DEVICE_FULL;
            case IMmdProcessWritebackCallback.WritebackStatus.FAILURE_UNSUPPORTED:
                return FrameworkStatsLog.ZRAM_WRITEBACK_EVENT__EVENT_TYPE__FAILED_UNSUPPORTED;
            default:
                return FrameworkStatsLog.ZRAM_WRITEBACK_EVENT__EVENT_TYPE__FAILED_OTHER;
        }
    }

    private static String getProcessNameForLogging(String processName, String packageName) {
        if (processName != null && packageName != null) {
            if (processName.equals(packageName)) {
                return null;
            } else if (processName.startsWith(packageName + ":")) {
                return processName.substring(packageName.length());
            }
        }
        return processName;
    }

    @SuppressWarnings("GuardedBy")
    private void setPendingWritebackToken(ProcessCachedOptimizerRecord opt, Object token) {
        opt.setPendingWritebackToken(token);
    }

    @SuppressWarnings("GuardedBy")
    private Object getPendingWritebackToken(ProcessCachedOptimizerRecord opt) {
        return opt.getPendingWritebackToken();
    }

    @SuppressWarnings("GuardedBy")
    private boolean isFrozen(ProcessRecord app) {
        return app.mOptRecord.isFrozen();
    }

    private record ZramWritebackData(ProcessRecord app, int pid, String processName,
            String packageName, int uid, long zramUsedDeltaKb, boolean hasActivities,
            long gpuMemKb, boolean gpuMemoryTooHigh,
            long dmaBufKb, boolean dmaBufMemTooHigh) {}

    private final class WritebackAlarmListener implements AlarmManager.OnAlarmListener {
        private final ZramWritebackData mData;

        WritebackAlarmListener(ZramWritebackData data) {
            mData = data;
        }

        @Override
        public void onAlarm() {
            writebackZramNewPath(this, mData);
        }
    }

    private final class MemCompactionHandler extends Handler {
        private MemCompactionHandler() {
            super(mCachedAppOptimizerThread.getLooper());
        }

        private boolean shouldOomAdjThrottleCompaction(ProcessRecord proc, int setAdj) {
            final String name = proc.processName;

            // don't compact if the process has returned to perceptible
            // and this is only a cached/home/prev compaction
            if (setAdj <= PERCEPTIBLE_APP_ADJ) {
                if (DEBUG_COMPACTION) {
                    Slog.d(TAG_AM,
                            "Skipping compaction as process " + name + " is "
                                    + "now perceptible.");
                }
                return true;
            }

            return false;
        }

        @SuppressWarnings("GuardedBy")
        private boolean shouldTimeThrottleCompaction(String name, long start,
                @CompactProfile int pendingProfile, @CompactSource int source,
                @CompactProfile int lastCompactProfile, long lastCompactTime) {
            // basic throttling
            // use the Phenotype flag knobs to determine whether current/previous
            // compaction combo should be throttled or not.
            // Note that we explicitly don't take mPhenotypeFlagLock here as the flags
            // should very seldom change, and taking the risk of using the wrong action is
            // preferable to taking the lock for every single compaction action.
            if (lastCompactTime != 0) {
                if (source == COMPACT_SOURCE_APP) {
                    if (pendingProfile == COMPACT_PROFILE_SOME) {
                        if ((lastCompactProfile == COMPACT_PROFILE_SOME
                                    && (start - lastCompactTime < mCompactThrottleSomeSome))
                                || (lastCompactProfile == COMPACT_PROFILE_FULL
                                        && (start - lastCompactTime < mCompactThrottleSomeFull))) {
                            if (DEBUG_COMPACTION) {
                                Slog.d(TAG_AM,
                                        "Skipping some compaction for " + name
                                                + ": too soon. throttle=" + mCompactThrottleSomeSome
                                                + "/" + mCompactThrottleSomeFull
                                                + " last=" + (start - lastCompactTime) + "ms ago");
                            }
                            return true;
                        }
                    } else if (pendingProfile == COMPACT_PROFILE_FULL) {
                        if ((lastCompactProfile == COMPACT_PROFILE_SOME
                                    && (start - lastCompactTime < mCompactThrottleFullSome))
                                || (lastCompactProfile == COMPACT_PROFILE_FULL
                                        && (start - lastCompactTime < mCompactThrottleFullFull))) {
                            if (DEBUG_COMPACTION) {
                                Slog.d(TAG_AM,
                                        "Skipping full compaction for " + name
                                                + ": too soon. throttle=" + mCompactThrottleFullSome
                                                + "/" + mCompactThrottleFullFull
                                                + " last=" + (start - lastCompactTime) + "ms ago");
                            }
                            return true;
                        }
                    }
                }
            }

            return false;
        }

        @SuppressWarnings("GuardedBy")
        private boolean shouldThrottleMiscCompaction(ProcessRecord proc, int procState) {
            if (mProcStateThrottle.contains(procState)) {
                if (DEBUG_COMPACTION) {
                    final String name = proc.processName;
                    Slog.d(TAG_AM,
                            "Skipping full compaction for process " + name + "; proc state is "
                                    + procState);
                }
                return true;
            }

            return false;
        }

        @SuppressWarnings("GuardedBy")
        private boolean shouldRssThrottleCompaction(
                @CompactProfile int profile, int pid, String name, long[] rssBefore) {
            long anonRssBefore = rssBefore[RSS_ANON_INDEX];
            SingleCompactionStats lastCompactionStats =
                    mCompactStatsManager.getLastCompactionStats(pid);

            if (rssBefore[RSS_TOTAL_INDEX] == 0 && rssBefore[RSS_FILE_INDEX] == 0
                    && rssBefore[RSS_ANON_INDEX] == 0 && rssBefore[RSS_SWAP_INDEX] == 0) {
                if (DEBUG_COMPACTION) {
                    Slog.d(TAG_AM,
                            "Skipping compaction for"
                                    + "process " + pid + " with no memory usage. Dead?");
                }
                return true;
            }

            if (profile == COMPACT_PROFILE_FULL) {
                if (mFullAnonRssThrottleKb > 0L && anonRssBefore < mFullAnonRssThrottleKb) {
                    if (DEBUG_COMPACTION) {
                        Slog.d(TAG_AM,
                                "Skipping full compaction for process " + name
                                        + "; anon RSS is too small: " + anonRssBefore + "KB.");
                    }
                    return true;
                }

                if (lastCompactionStats != null && mFullDeltaRssThrottleKb > 0L) {
                    long[] lastRss = lastCompactionStats.getRssAfterCompaction();
                    long absDelta = Math.abs(rssBefore[RSS_FILE_INDEX] - lastRss[RSS_FILE_INDEX])
                            + Math.abs(rssBefore[RSS_ANON_INDEX] - lastRss[RSS_ANON_INDEX])
                            + Math.abs(rssBefore[RSS_SWAP_INDEX] - lastRss[RSS_SWAP_INDEX]);
                    if (absDelta <= mFullDeltaRssThrottleKb) {
                        if (DEBUG_COMPACTION) {
                            Slog.d(TAG_AM,
                                    "Skipping full compaction for process " + name
                                            + "; abs delta is too small: " + absDelta + "KB.");
                        }
                        return true;
                    }
                }
            }

            return false;
        }

        // LINT.IfChange(compact_profile_map)
        private final Boolean[] mProfileValidForMemcgMap = new Boolean[4];
        // LINT.ThenChange(
        //   services/core/java/com/android/server/am/CachedAppOptimizer.java:compact_profile
        // )

        private boolean profileValidForMemcg(@CompactProfile int profile) {
            if (profile < 0 || profile >= mProfileValidForMemcgMap.length) {
                return false;
            }
            Boolean valid = mProfileValidForMemcgMap[profile];

            if (valid == null) {
                // Use JNI only once
                valid = compactionFlagsValidForMemcg(getCompactionFlags(profile));
                mProfileValidForMemcgMap[profile] = valid;
            }

            return valid.booleanValue();
        }

        @Override
        @SuppressWarnings("GuardedBy")
        public void handleMessage(Message msg) {
            switch (msg.what) {
                case COMPACT_PROCESS_MSG: {
                    long start = SystemClock.uptimeMillis();
                    ProcessRecord proc;
                    final ProcessCachedOptimizerRecord opt;
                    int uid;
                    int pid;
                    final String name;
                    final String packageName;
                    @CompactProfile int lastCompactProfile;
                    long lastCompactTime;
                    int newOomAdj = msg.arg1;
                    int procState = msg.arg2;
                    boolean forceCompaction;
                    @CompactSource int compactSource;
                    @CompactProfile int requestedProfile;
                    int oomAdjReason;
                    boolean hasActivities;
                    int setAdj;
                    synchronized (mProcLock) {
                        if (mPendingCompactionProcesses.isEmpty()) {
                            if (DEBUG_COMPACTION) {
                                Slog.d(TAG_AM, "No processes pending compaction, bail out");
                            }
                            return;
                        }
                        proc = mPendingCompactionProcesses.remove(0);
                        opt = proc.mOptRecord;
                        forceCompaction = opt.isForceCompact();
                        opt.setForceCompact(false); // since this is a one-shot operation
                        uid = proc.getCgroupUid();
                        pid = proc.getPid();
                        name = proc.processName;
                        packageName = proc.getPackageName();
                        opt.setHasPendingCompact(false);
                        compactSource = opt.getReqCompactSource();
                        requestedProfile = opt.getReqCompactProfile();
                        lastCompactProfile = opt.getLastCompactProfile();
                        lastCompactTime = opt.getLastCompactTime();
                        oomAdjReason = opt.getLastOomAdjChangeReason();
                        hasActivities = proc.hasActivities();
                        setAdj = proc.getSetAdj();
                    }

                    long[] rssBefore;
                    if (pid == 0) {
                        // not a real process, either one being launched or one being killed
                        if (DEBUG_COMPACTION) {
                            Slog.d(TAG_AM, "Compaction failed, pid is 0");
                        }
                        mCompactStatsManager.logCompactionThrottled(
                                CompactionStatsManager.COMPACT_THROTTLE_REASON_NO_PID,
                                compactSource, name);
                        return;
                    }

                    if (!forceCompaction) {
                        if (shouldOomAdjThrottleCompaction(proc, setAdj)) {
                            mCompactStatsManager.logCompactionThrottled(
                                    CompactionStatsManager.COMPACT_THROTTLE_REASON_OOM_ADJ,
                                    compactSource, name);
                            return;
                        }
                        if (shouldTimeThrottleCompaction(
                                    name, start, requestedProfile, compactSource,
                                    lastCompactProfile, lastCompactTime)) {
                            mCompactStatsManager.logCompactionThrottled(
                                    CompactionStatsManager.COMPACT_THROTTLE_REASON_TIME_TOO_SOON,
                                    compactSource, name);
                            return;
                        }
                        if (shouldThrottleMiscCompaction(proc, procState)) {
                            mCompactStatsManager.logCompactionThrottled(
                                    CompactionStatsManager.COMPACT_THROTTLE_REASON_PROC_STATE,
                                    compactSource, name);
                            return;
                        }
                        rssBefore = mProcessDependencies.getRss(pid);
                        if (shouldRssThrottleCompaction(requestedProfile, pid, name, rssBefore)) {
                            mCompactStatsManager.logCompactionThrottled(
                                    CompactionStatsManager.COMPACT_THROTTLE_REASON_DELTA_RSS,
                                    compactSource, name);
                            return;
                        }
                    } else {
                        rssBefore = mProcessDependencies.getRss(pid);
                        if (DEBUG_COMPACTION) {
                            Slog.d(TAG_AM, "Forcing compaction for " + name);
                        }
                    }

                    @CompactProfile int resolvedProfile =
                            resolveCompactionProfile(requestedProfile);
                    if (resolvedProfile == COMPACT_PROFILE_NONE) {
                        // No point on issuing compaction call as we don't want to compact.
                        if (DEBUG_COMPACTION) {
                            Slog.d(TAG_AM, "Resolved no compaction for "+ name +
                                    " requested profile="+compactProfileToString(requestedProfile));
                        }
                        return;
                    }

                    try {
                        Trace.traceBegin(Trace.TRACE_TAG_ACTIVITY_MANAGER,
                                "Compact " + compactProfileToString(resolvedProfile) + ": " + name
                                        + " lastOomAdjReason: " + oomAdjReason
                                        + " source: " + compactSourceToString(compactSource));
                        long zramUsedKbBefore = getUsedZramMemory();
                        long startCpuTime = threadCpuTimeNs();

                        if (profileValidForMemcg(resolvedProfile)) {
                            mProcessDependencies.performMemcgCompaction(resolvedProfile, uid, pid);
                        } else {
                            mProcessDependencies.performCompaction(resolvedProfile, pid);
                        }

                        long endCpuTime = threadCpuTimeNs();
                        long[] rssAfter = mProcessDependencies.getRss(pid);
                        long end = SystemClock.uptimeMillis();
                        long time = end - start;
                        long deltaCpuTimeNanos = endCpuTime - startCpuTime;
                        long zramUsedKbAfter = getUsedZramMemory();
                        long deltaTotalRss = rssAfter[RSS_TOTAL_INDEX] - rssBefore[RSS_TOTAL_INDEX];
                        long deltaFileRss = rssAfter[RSS_FILE_INDEX] - rssBefore[RSS_FILE_INDEX];
                        long deltaAnonRss = rssAfter[RSS_ANON_INDEX] - rssBefore[RSS_ANON_INDEX];
                        long deltaSwapRss = rssAfter[RSS_SWAP_INDEX] - rssBefore[RSS_SWAP_INDEX];
                        considerZramWriteback(proc, pid, name, packageName, uid,
                                rssAfter[RSS_SWAP_INDEX], hasActivities);
                        switch (requestedProfile) {
                            case COMPACT_PROFILE_SOME:
                                mCompactStatsManager.logSomeCompactionPerformed(compactSource,
                                    name);
                                break;
                            case COMPACT_PROFILE_FULL:
                                long anonRssSavings = -deltaAnonRss;
                                long zramConsumed = zramUsedKbAfter - zramUsedKbBefore;
                                long memFreed = anonRssSavings - zramConsumed;
                                long totalCpuTimeMillis = deltaCpuTimeNanos / 1000000;
                                long origAnonRss = rssBefore[RSS_ANON_INDEX];
                                mCompactStatsManager.logFullCompactionPerformed(
                                        compactSource, name, packageName, anonRssSavings,
                                        zramConsumed, memFreed, origAnonRss, totalCpuTimeMillis,
                                        rssAfter, procState, newOomAdj, oomAdjReason, proc.uid,
                                        pid, !forceCompaction);
                                break;
                            default:
                                // We likely missed adding this category, it needs to be added
                                // if we end up here. In the meantime, gracefully fallback to
                                // attribute to app.
                                Slog.wtf(TAG_AM, "Compaction: Unknown requested action");
                                return;
                        }
                        EventLog.writeEvent(EventLogTags.AM_COMPACT, pid, name,
                                compactProfileToString(resolvedProfile), rssBefore[RSS_TOTAL_INDEX],
                                rssBefore[RSS_FILE_INDEX], rssBefore[RSS_ANON_INDEX],
                                rssBefore[RSS_SWAP_INDEX], deltaTotalRss, deltaFileRss,
                                deltaAnonRss, deltaSwapRss, time,
                                compactProfileToString(lastCompactProfile),
                                lastCompactTime, newOomAdj, procState, zramUsedKbBefore,
                                zramUsedKbBefore - zramUsedKbAfter);
                        synchronized (mProcLock) {
                            opt.setLastCompactTime(end);
                            opt.setLastCompactProfile(requestedProfile);
                        }
                    } catch (Exception e) {
                        // nothing to do, presumably the process died
                        Slog.d(TAG_AM,
                                "Exception occurred while compacting pid: " + name
                                        + ". Exception:" + e.getMessage());
                    } finally {
                        Trace.traceEnd(Trace.TRACE_TAG_ACTIVITY_MANAGER);
                    }
                    break;
                }
                case COMPACT_SYSTEM_MSG: {
                    Trace.traceBegin(Trace.TRACE_TAG_ACTIVITY_MANAGER, "compactSystem");
                    long memFreedBefore = getMemoryFreedCompaction();
                    compactSystemWithMemcg();
                    long memFreedAfter = getMemoryFreedCompaction();
                    long memFreed = memFreedAfter - memFreedBefore;
                    mCompactStatsManager.logSystemCompactionPerformed(memFreed);
                    Trace.traceEnd(Trace.TRACE_TAG_ACTIVITY_MANAGER);
                    break;
                }
                case COMPACT_NATIVE_MSG: {
                    int pid = msg.arg1;
                    @CompactProfile int compactProfile = msg.arg2;
                    Slog.d(TAG_AM,
                            "Performing native compaction for pid=" + pid
                                    + " type=" + compactProfileToString(compactProfile));
                    Trace.traceBegin(Trace.TRACE_TAG_ACTIVITY_MANAGER, "compactNative");
                    try {
                        mProcessDependencies.performNativeCompaction(compactProfile, pid);
                    } catch (Exception e) {
                        Slog.d(TAG_AM, "Failed compacting native pid= " + pid);
                    }
                    Trace.traceEnd(Trace.TRACE_TAG_ACTIVITY_MANAGER);
                    break;
                }
                case ZRAM_WRITEBACK_MSG: {
                    final ZramWritebackData data = (ZramWritebackData) msg.obj;
                    maybeWritebackZram(data);
                    break;
                }
            }
        }
    }

    private void reportOneUidFrozenStateChanged(int uid, boolean frozen) {
        final int[] uids = new int[1];
        final int[] frozenStates = new int[1];

        uids[0] = uid;
        frozenStates[0] = frozen ? UID_FROZEN_STATE_FROZEN : UID_FROZEN_STATE_UNFROZEN;

        if (DEBUG_FREEZER) {
            Slog.d(TAG_AM, "reportOneUidFrozenStateChanged uid " + uid + " frozen = " + frozen);
        }

        mAm.reportUidFrozenStateChanged(uids, frozenStates);
    }

    private void postUidFrozenMessage(int uid, boolean frozen) {
        final Integer uidObj = Integer.valueOf(uid);
        mFreezeHandler.removeEqualMessages(UID_FROZEN_STATE_CHANGED_MSG, uidObj);

        final int op = frozen ? 1 : 0;
        mFreezeHandler.sendMessage(mFreezeHandler.obtainMessage(UID_FROZEN_STATE_CHANGED_MSG, op,
                0, uidObj));
    }

    @GuardedBy("mAm")
    private void reportProcessFreezableChangedLocked(ProcessRecord app) {
        mAm.onProcessFreezableChangedLocked(app);
    }

    private final class FreezeHandler extends Handler implements
            ProcLocksReader.ProcLocksReaderCallback {
        private FreezeHandler() {
            super(mCachedAppOptimizerThread.getLooper());
        }

        @Override
        @SuppressWarnings("GuardedBy")
        public void handleMessage(Message msg) {
            switch (msg.what) {
                case SET_FROZEN_PROCESS_MSG: {
                    ProcessRecord proc = (ProcessRecord) msg.obj;
                    // msg.arg2 != 0 indicates the freeze was explicitly forced (e.g. via shell
                    // or test).
                    boolean force = (msg.arg2 != 0);
                    // If the flag is enabled, call the new deadlock-free freeze path which
                    // handles locks internally.
                    if (Flags.freezerReleaseLockDuringJni()) {
                        freezeProcess(proc, force);
                    } else {
                        // Otherwise, fall back to the legacy path where AMS and Proc locks are
                        // held during JNI calls.
                        synchronized (mAm) {
                            if (!proc.mOptRecord.isPendingFreeze()) {
                                return;
                            }
                            freezeProcessLegacy(proc, force);
                        }
                        if (proc.mOptRecord.isFrozen()) {
                            onProcessFrozen(proc);
                            removeMessages(DEADLOCK_WATCHDOG_MSG);
                            sendEmptyMessageDelayed(DEADLOCK_WATCHDOG_MSG,
                                    FREEZE_DEADLOCK_TIMEOUT_MS);
                        } else {
                            onProcessFrozenCancelled(proc);
                        }
                    }
                } break;
                case REPORT_UNFREEZE_MSG: {
                    int pid = msg.arg1;
                    int frozenDuration = msg.arg2;
                    Pair<ProcessRecord, Integer> obj = (Pair<ProcessRecord, Integer>) msg.obj;
                    ProcessRecord app = obj.first;
                    String processName = app.processName;
                    int reason = obj.second;

                    reportUnfreeze(app, pid, frozenDuration, processName, reason);
                } break;
                case UID_FROZEN_STATE_CHANGED_MSG: {
                    final boolean frozen = (msg.arg1 == 1);
                    final int uid = (int) msg.obj;
                    reportOneUidFrozenStateChanged(uid, frozen);
                } break;
                case DEADLOCK_WATCHDOG_MSG: {
                    try {
                        // post-check to prevent deadlock
                        if (DEBUG_FREEZER) {
                            Slog.d(TAG_AM, "Freezer deadlock watchdog");
                        }
                        mProcLocksReader.handleBlockingFileLocks(this);
                    } catch (IOException e) {
                        Slog.w(TAG_AM, "Unable to check file locks");
                    }
                } break;
                case BINDER_ERROR_MSG: {
                    IntArray pids = new IntArray();
                    // Copy the frozen pids to a local array to release mProcLock ASAP
                    synchronized (mProcLock) {
                        int size = mFrozenProcesses.size();
                        for (int i = 0; i < size; i++) {
                            pids.add(mFrozenProcesses.keyAt(i));
                        }
                    }

                    // Check binder errors to frozen processes
                    // Freezer lock is not required as we don't perform (un)freeze operations here
                    binderErrorInternal(pids);
                } break;
                default:
                    return;
            }
        }


        /**
         * Freezes a process without holding ActivityManagerService lock during JNI calls.
         *
         * <p>This method implements the deadlock-free freeze path. It performs setup under locks,
         * releases locks to execute JNI calls, and then re-acquires locks to update state and
         * check for pending binder transactions.
         *
         * @param proc the process record to freeze
         * @param force true if freeze was explicitly forced (e.g. via shell or test command)
         */
        @GuardedBy({"mAm"})
        @SuppressWarnings("GuardedBy")
        private void freezeProcess(final ProcessRecord proc, boolean force) {
            final int pid;
            final String name = proc.processName;
            final ProcessCachedOptimizerRecord opt = proc.mOptRecord;
            final long unfreezeTime;
            final int cgroupUid;

            // Step 1: Perform initial checks and set state to FREEZING under locks.
            // We capture pid and cgroupUid here while holding locks to satisfy GuardedBy
            // annotations and ensure we use consistent values throughout the freeze lifecycle.
            synchronized (mAm) {
                synchronized (mProcLock) {
                    unfreezeTime = checkFreezeSetupLSP(proc, name, true, force);
                    if (unfreezeTime == -1) {
                        return;
                    }
                    pid = proc.getPid();
                    cgroupUid = proc.getCgroupUid();
                }
            }

            // Step 2: Release locks and execute JNI calls. This prevents deadlocks if JNI blocks.
            FreezeJniResult jniResult = performFreezeJni(pid, cgroupUid, name);

            boolean success = false;
            boolean callCancel = false;
            boolean pendingUnfreeze = false;
            int pendingUnfreezeReason = UNFREEZE_REASON_NONE;
            long unfrozenDuration = 0;

            // Step 3: Re-acquire locks to update state based on JNI outcome and handle
            // pending unfreeze.
            synchronized (mAm) {
                synchronized (mProcLock) {
                    // Capture any unfreeze requests that arrived while we were JNI-blocked.
                    pendingUnfreeze = opt.isPendingUnfreeze();
                    pendingUnfreezeReason = opt.getPendingUnfreezeReason();
                    opt.setPendingUnfreeze(false);

                    // Since locks were released during the JNI call, the process could have died
                    // and been cleaned up concurrently. Validate that the process is still alive
                    // and matches the expected PID before proceeding, to prevent adding a dead
                    // process to mFrozenProcesses and causing a memory leak.
                    if (proc.getPid() != pid || proc.getThread() == null || proc.isKilled()) {
                        Slog.w(TAG_AM, "Process " + pid + " " + name
                                + " died while freezing; aborting freeze");
                        opt.setFreezeState(ProcessCachedOptimizerRecord.FREEZE_STATE_UNFROZEN);
                        // If the process record was not recycled (PID still matches), call cancel
                        // callback to clean up service state.
                        if (proc.getPid() == pid) {
                            callCancel = true;
                        }
                    } else {
                        // JNI freeze succeeded; update process record state and add to
                        // frozen processes list.
                        if (jniResult.processFrozen) {
                            opt.setFreezeUnfreezeTime(SystemClock.uptimeMillis());
                            opt.setUnfreezeReason(UNFREEZE_REASON_NONE);
                            opt.setFreezeState(ProcessCachedOptimizerRecord.FREEZE_STATE_FROZEN);
                            opt.setHasCollectedFrozenPSS(false);
                            synchronized (mFreezerLock) {
                                mFrozenProcesses.put(pid, proc);
                                mAm.mProcessStateController
                                    .setFrozenProcessCount(mFrozenProcesses.size());
                            }
                            unfrozenDuration = opt.getFreezeUnfreezeTime() - unfreezeTime;
                            success = true;
                        } else {
                            // JNI freeze failed; reset state and kill the app or
                            // handle binder retry.
                            opt.setFreezeState(ProcessCachedOptimizerRecord.FREEZE_STATE_UNFROZEN);
                            if (jniResult.shouldKill) {
                                proc.killLocked(jniResult.killReason,
                                        ApplicationExitInfo.REASON_FREEZER,
                                        ApplicationExitInfo.SUBREASON_FREEZER_BINDER_IOCTL, true);
                            } else if (jniResult.binderTxnPending) {
                                // Do not retry freeze if there is a pending unfreeze request
                                // (e.g., the app transitioned to the foreground during JNI).
                                // Retrying would incorrectly reschedule a freeze on an active app.
                                if (!pendingUnfreeze) {
                                    handleBinderFreezerFailure(proc, "outstanding txns");
                                }
                            }
                            callCancel = true;
                        }
                    }
                }

                // If JNI succeeded, finalize the freeze (logs, stats, binder check)
                // and execute pending unfreeze if needed.
                if (success) {
                    logAppFreeze(proc, unfrozenDuration);
                    updateUidFrozenState(proc);

                    if (pendingUnfreeze) {
                        // An unfreeze request arrived while we were JNI-blocked.
                        // Since we just froze the app, we must unfreeze it immediately.
                        // We skip post-freeze binder checks and notifications because
                        // the app is moving out of the frozen state anyway.
                        synchronized (mProcLock) {
                            unfreezeAppLSP(proc, pendingUnfreezeReason, true);
                        }
                        success = false;
                        callCancel = true;
                    } else {
                        success = checkBinderFreezeInfo(proc, pid, name);
                        // If binder check failed (e.g., pending transactions arrived
                        // during freeze), we must cancel the freeze. checkBinderFreezeInfo
                        // has already handled unfreezing or killing the app, so we just
                        // trigger the cancel callback.
                        if (!success) {
                            callCancel = true;
                        }
                    }
                }
            }

            // Post-lock execution of callbacks to avoid deadlocks. Calling these callbacks
            // while holding the AMS lock can lead to deadlock cycles if the callbacks
            // block or call back into AMS.
            if (success) {
                onProcessFrozen(proc);
                removeMessages(DEADLOCK_WATCHDOG_MSG);
                sendEmptyMessageDelayed(DEADLOCK_WATCHDOG_MSG,
                        FREEZE_DEADLOCK_TIMEOUT_MS);
                opt.dispatchFrozenEvent();
            } else if (callCancel) {
                // Call cancel callback to clean up state if the freeze failed, was cancelled
                // due to pending unfreeze, or if the process died during the freeze attempt.
                onProcessFrozenCancelled(proc);
            }
        }

        /**
         * Freezes a process while holding ActivityManagerService and ProcessLock during JNI calls.
         *
         * <p>This method implements the legacy freeze path where locks are held throughout the
         * entire operation, including JNI calls.
         *
         * @param proc the process record to freeze
         * @param force true if freeze was explicitly forced (e.g. via shell or test command)
         */
        @GuardedBy({"mAm"})
        private void freezeProcessLegacy(final ProcessRecord proc, boolean force) {
            final int pid = proc.getPid();
            final String name = proc.processName;
            final long unfrozenDuration;
            final boolean frozen;
            final ProcessCachedOptimizerRecord opt = proc.mOptRecord;
            final long unfreezeTime;

            // In the legacy path, all operations including JNI are executed while holding
            // mProcLock.
            synchronized (mProcLock) {
                unfreezeTime = checkFreezeSetupLSP(proc, name, false, force);
                if (unfreezeTime == -1) {
                    return;
                }

                // Execute JNI calls while holding the lock. This is the legacy behavior.
                FreezeJniResult jniResult = performFreezeJni(pid, proc.getCgroupUid(), name);

                if (jniResult.processFrozen) {
                    opt.setFreezeUnfreezeTime(SystemClock.uptimeMillis());
                    opt.setUnfreezeReason(UNFREEZE_REASON_NONE);
                    opt.setFrozen(true);
                    opt.setHasCollectedFrozenPSS(false);
                    mFrozenProcesses.put(pid, proc);
                    mAm.mProcessStateController.setFrozenProcessCount(mFrozenProcesses.size());
                } else {
                    if (jniResult.shouldKill) {
                        // Since we hold mProcLock, we must post the kill to the handler
                        // to avoid deadlocks when calling killLocked.
                        mFreezeHandler.post(() -> {
                            synchronized (mAm) {
                                // Synchronizing on mAm acquires the ActivityManagerService
                                // instance (proc.mService) lock required by proc.killLocked.
                                proc.killLocked(jniResult.killReason,
                                        ApplicationExitInfo.REASON_FREEZER,
                                        ApplicationExitInfo.SUBREASON_FREEZER_BINDER_IOCTL, true);
                            }
                        });
                    } else if (jniResult.binderTxnPending) {
                        handleBinderFreezerFailure(proc, "outstanding txns");
                    }
                }

                unfrozenDuration = opt.getFreezeUnfreezeTime() - unfreezeTime;
                frozen = opt.isFrozen();
            }

            // If freeze failed, return early. Otherwise, proceed with post-freeze logging
            // and checks.
            if (!frozen) {
                return;
            }

            // Perform post-freeze tasks: log the event, update UID state, and run a
            // post-freeze binder transaction check to prevent races.
            logAppFreeze(proc, unfrozenDuration);
            updateUidFrozenState(proc);

            if (!checkBinderFreezeInfo(proc, pid, name)) {
                return;
            }
            opt.dispatchFrozenEvent();
        }

        /**
         * Reports that a process has been unfrozen.
         *
         * <p>Logs the unfreeze event to EventLog, Perfetto, and FrameworkStatsLog,
         * and notifies the process record.
         *
         * @param app the process record
         * @param pid the process ID
         * @param frozenDuration the duration the process was frozen in milliseconds
         * @param processName the name of the process
         * @param reason the reason for unfreezing
         */
        private void reportUnfreeze(ProcessRecord app, int pid, int frozenDuration,
                String processName, @UnfreezeReason int reason) {

            EventLog.writeEvent(EventLogTags.AM_UNFREEZE, pid, processName, reason);
            app.onProcessUnfrozen();

            PerfettoTrace.instant(FREEZER_CATEGORY, "unfreeze")
                    .usingProcessNamedTrack(FREEZER_TRACK_NAME.hashCode(), FREEZER_TRACK_NAME)
                    .beginProto()
                    .beginNested(FREEZER_EVENT)
                    .addField(UID, app.uid)
                    .addField(PID, pid)
                    .addField(FROZEN_DUR_MS, frozenDuration)
                    .addField(UNFREEZE_REASON, reason)
                    .endNested()
                    .endProto()
                    .emit();

            // See above for why we're not taking mPhenotypeFlagLock here
            ApplicationInfo appInfo = app.info;
            FrameworkStatsLog.write(
                    FrameworkStatsLog.APP_FREEZE_CHANGED,
                    FrameworkStatsLog.APP_FREEZE_CHANGED__ACTION__UNFREEZE_APP,
                    pid,
                    processName,
                    frozenDuration,
                    FrameworkStatsLog.APP_FREEZE_CHANGED__UNFREEZE_REASON__NONE, // deprecated
                    reason,
                    appInfo != null ? appInfo.uid : -1);
        }

        /**
         * Called when a blocking file lock is detected.
         *
         * <p>This method is invoked when a frozen process is holding a file lock that is blocking
         * other processes. It identifies the frozen process and unfreezes it to resolve the block.
         *
         * @param pids an array of PIDs, where the first PID is the blocker (frozen) and subsequent
         *             PIDs are the blocked processes
         */
        @GuardedBy({"mAm"})
        @Override
        public void onBlockingFileLock(IntArray pids) {
            if (DEBUG_FREEZER) {
                Slog.d(TAG_AM, "Blocking file lock found: " + pids);
            }
            synchronized (mAm) {
                synchronized (mProcLock) {
                    int pid = pids.get(0);
                    ProcessRecord app = mFrozenProcesses.get(pid);
                    ProcessRecord pr;
                    if (app != null) {
                        for (int i = 1; i < pids.size(); i++) {
                            int blocked = pids.get(i);
                            synchronized (mAm.mPidsSelfLocked) {
                                pr = mAm.mPidsSelfLocked.get(blocked);
                            }
                            if (pr != null && !pr.isFreezable()) {
                                Slog.d(TAG_AM, app.processName + " (" + pid + ") blocks "
                                        + pr.processName + " (" + blocked + ")");
                                // Found at least one blocked unfrozen process
                                unfreezeAppLSP(app, UNFREEZE_REASON_FILE_LOCKS);
                                break;
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * Logs the freeze event to EventLog, Perfetto, and FrameworkStatsLog.
     *
     * @param proc the process record
     * @param unfrozenDuration the duration the process was unfrozen before this freeze
     */
    private void logAppFreeze(ProcessRecord proc, long unfrozenDuration) {
        final int pid = proc.getPid();
        final String name = proc.processName;
        EventLog.writeEvent(EventLogTags.AM_FREEZE, pid, name);

        PerfettoTrace.instant(FREEZER_CATEGORY, "freeze")
                .usingProcessNamedTrack(
                        FREEZER_TRACK_NAME.hashCode(), FREEZER_TRACK_NAME)
                .beginProto()
                .beginNested(FREEZER_EVENT)
                .addField(UID, proc.uid)
                .addField(PID, pid)
                .addField(UNFROZEN_DUR_MS, unfrozenDuration)
                .endNested()
                .endProto()
                .emit();

        ApplicationInfo appInfo = proc.info;
        FrameworkStatsLog.write(FrameworkStatsLog.APP_FREEZE_CHANGED,
                FrameworkStatsLog.APP_FREEZE_CHANGED__ACTION__FREEZE_APP,
                pid,
                name,
                unfrozenDuration,
                FrameworkStatsLog.APP_FREEZE_CHANGED__UNFREEZE_REASON__NONE,
                UNFREEZE_REASON_NONE,
                appInfo != null ? appInfo.uid : -1);
    }

    /**
     * Updates the frozen state of the UID record associated with the process.
     *
     * <p>If all processes belonging to the UID are frozen, sets the UID record's frozen state
     * to true and posts a message to notify listeners.
     *
     * @param proc the process record
     */
    private void updateUidFrozenState(ProcessRecord proc) {
        final UidRecord uidRec = proc.getUidRecord();
        if (uidRec != null) {
            synchronized (mProcLock) {
                if (uidRec.areAllProcessesFrozen()) {
                    uidRec.setFrozen(true);
                    postUidFrozenMessage(uidRec.getUid(), true);
                }
            }
        }
    }

    /**
     * Checks binder freeze info for a process after it has been frozen.
     *
     * <p>This method verifies if there are any pending binder transactions that occurred
     * during the freeze. If pending transactions are detected, it handles the failure
     * (which may result in rescheduling or killing the process).
     *
     * @param proc the process record
     * @param pid the process ID
     * @param name the name of the process
     * @return true if the process has no pending binder transactions, false if a binder
     *         transaction was pending or an error occurred
     */
    @GuardedBy({"mAm"})
    private boolean checkBinderFreezeInfo(ProcessRecord proc, int pid, String name) {
        try {
            // Query binder driver to check if transactions arrived while we were freezing.
            int freezeInfo = mFreezer.getBinderFreezeInfo(pid);
            if ((freezeInfo & TXNS_PENDING_WHILE_FROZEN) != 0) {
                synchronized (mProcLock) {
                    handleBinderFreezerFailure(proc, "new pending txns");
                }
                return false;
            }
        } catch (RuntimeException e) {
            // If query fails, assume binder driver/ioctl error and kill the app to be safe.
            Slog.e(TAG_AM, "Unable to freeze binder for " + pid + " " + name);
            proc.killLocked("Unable to freeze binder interface",
                    ApplicationExitInfo.REASON_FREEZER,
                    ApplicationExitInfo.SUBREASON_FREEZER_BINDER_IOCTL, true);
            return false;
        }
        return true;
    }

    /**
     * Handles the case where a process couldn't be frozen due to pending binder transactions.
     *
     * <p>In order to prevent apps from avoiding the freezer by spamming binder transactions,
     * there is an exponential decrease in freezer retry times plus a random offset per attempt
     * to avoid phase issues. Once the last-attempted timeout is below a threshold, we assume
     * that the app is spamming binder calls and can never be frozen, and we will then crash the
     * app.
     *
     * @param proc the process record that failed to freeze
     * @param reason the reason for the failure
     */
    @GuardedBy({"mAm", "mProcLock"})
    @SuppressWarnings("GuardedBy")
    private void handleBinderFreezerFailure(final ProcessRecord proc, final String reason) {
        // If binder freezer is disabled, just reschedule freeze asynchronously.
        if (!mFreezerBinderEnabled) {
            unfreezeAppLSP(proc, UNFREEZE_REASON_BINDER_TXNS);
            freezeAppAsyncLSP(proc);
            return;
        }
        // If retry timeout is below threshold, assume app is spamming binder calls and kill it.
        if (proc.mOptRecord.getLastUsedTimeout() <= mFreezerBinderThreshold) {
            // We've given the app plenty of chances, assume broken. Time to die.
            Slog.d(TAG_AM, "Kill app due to repeated failure to freeze binder: "
                    + proc.getPid() + " " + proc.processName);
            // Access app fields here because mProcLock is held.
            final int uid = proc.uid;
            final String packageName = proc.info != null ? proc.info.packageName : null;

            mAm.mHandler.post(() -> {
                synchronized (mAm) {
                    // Crash regardless of procstate in case the app has found another way
                    // to abuse oom_adj
                    if (proc.getThread() == null) {
                        return;
                    }
                    proc.killLocked("excessive binder traffic during cached",
                            ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE,
                            ApplicationExitInfo.SUBREASON_EXCESSIVE_CPU,
                            true);
                }
                if (packageName != null) {
                    mAm.sendKillExcessiveCpuProfilingTrigger(uid, packageName);
                }
            });
            return;
        }

        // Calculate next timeout with exponential backoff and random offset to avoid phase issues.
        long timeout = proc.mOptRecord.getLastUsedTimeout() / mFreezerBinderDivisor;
        // range is [-mFreezerBinderOffset, +mFreezerBinderOffset]. Guard against non-positive
        // values which would cause mRandom.nextInt to throw IllegalArgumentException.
        int offset = 0;
        if (mFreezerBinderOffset > 0) {
            offset = mRandom.nextInt(mFreezerBinderOffset * 2) - mFreezerBinderOffset;
        }
        timeout = Math.max(timeout + offset, mFreezerBinderThreshold);

        Slog.d(TAG_AM, "Reschedule freeze for process " + proc.getPid()
                + " " + proc.processName + " (" + reason  + "), timeout=" + timeout);
        Trace.instantForTrack(Trace.TRACE_TAG_ACTIVITY_MANAGER, ATRACE_FREEZER_TRACK,
                "Reschedule freeze " + proc.processName + ":" + proc.getPid()
                + " timeout=" + timeout + ", reason=" + reason);

        unfreezeAppLSP(proc, UNFREEZE_REASON_BINDER_TXNS);
        freezeAppAsyncLSP(proc, timeout);
    }

    /**
     * Performs initial checks and state setup before freezing a process.
     *
     * <p>Checks if freeze is pending, if override is enabled, or if the process is already
     * frozen/freezing. If not skipping, logs the start of freezing and updates the state
     * if {@code releaseLockDuringJni} is true.
     *
     * @param proc the process record
     * @param name the name of the process
     * @param releaseLockDuringJni whether we will release the locks during JNI call (gates state
     *                             updates)
     * @param force true if freeze was explicitly forced (e.g. via shell or test command),
     *              bypassing cached OOM adj safety checks
     * @return the previous unfreeze time if freeze should proceed, or -1 if freeze should be
     *         skipped
     */
    @GuardedBy({"mProcLock"})
    private long checkFreezeSetupLSP(ProcessRecord proc, String name,
            boolean releaseLockDuringJni, boolean force) {
        ProcessCachedOptimizerRecord opt = proc.mOptRecord;
        // If freeze was cancelled before we started, skip.
        if (!opt.isPendingFreeze()) {
            return -1;
        }
        opt.setPendingFreeze(false);
        int pid = proc.getPid();

        // Safety check: ensure the process is still in a cached state before freezing.
        // If it moved out of cached (e.g., to foreground) while the message was pending,
        // or due to a race, abort the freeze. Unless the freeze was explicitly forced or sticky.
        if (!force && !opt.isFreezeSticky() && proc.getSetAdj() < CACHED_APP_MIN_ADJ) {
            Slog.w(TAG_AM, "Skipping freeze for process " + pid + " " + name
                    + " oomAdj = " + proc.getOomAdj() + " (no longer cached)");
            return -1;
        }

        // If freezer is temporarily disabled (override), skip and mark override on record.
        if (mFreezerOverride) {
            opt.setFreezerOverride(true);
            Slog.d(TAG_AM, "Skipping freeze for process " + pid
                    + " " + name + " oomAdj = " + proc.getOomAdj()
                    + "(override)");
            return -1;
        }

        // Skip if already frozen, freezing (in progress), or not a valid process.
        if (pid == 0 || opt.isFrozen()
                || opt.getFreezeState() == ProcessCachedOptimizerRecord.FREEZE_STATE_FREEZING) {
            if (DEBUG_FREEZER) {
                Slog.d(TAG_AM, "Skipping freeze for process " + pid + " " + name
                        + ". Already freezing/frozen or not a real process");
            }
            return -1;
        }

        Slog.d(TAG_AM, "freezing " + pid + " " + name);
        long unfreezeTime = opt.getFreezeUnfreezeTime();
        // If we will release locks during JNI, set state to FREEZING to block concurrent
        // unfreezes.
        if (releaseLockDuringJni) {
            opt.setFreezeState(ProcessCachedOptimizerRecord.FREEZE_STATE_FREEZING);
            opt.setPendingUnfreeze(false);
        }
        return unfreezeTime;
    }

    /**
     * Holds the results of the JNI freeze operations.
     */
    private static final class FreezeJniResult {
        /** True if the binder interface was successfully frozen. */
        boolean binderFrozen;
        /** True if the process was successfully frozen. */
        boolean processFrozen;
        /** True if binder freeze failed due to pending transactions. */
        boolean binderTxnPending;
        /** True if the process should be killed due to JNI failure. */
        boolean shouldKill;
        /** The reason for killing the process if {@code shouldKill} is true. */
        String killReason;
    }

    /**
     * Performs the binder and process freeze JNI calls.
     *
     * <p>This method freezes the binder interface first to flush pending transactions,
     * then freezes the process itself. If the process freeze fails, it rolls back
     * the binder freeze.
     *
     * @param pid the process ID to freeze
     * @param uid the UID of the process
     * @param name the name of the process (for logging)
     * @return a {@link FreezeJniResult} indicating the outcome of the operations
     */
    private FreezeJniResult performFreezeJni(int pid, int uid, String name) {
        FreezeJniResult result = new FreezeJniResult();
        try {
            // Freeze binder interface first. If it returns 0, there are no pending transactions.
            if (mFreezer.freezeBinder(pid, true, FREEZE_BINDER_TIMEOUT_MS) == 0) {
                result.binderFrozen = true;
                traceAppFreeze(name, pid, -1);
                try {
                    // Binder frozen successfully; now freeze the process.
                    mFreezer.setProcessFrozen(pid, uid, true);
                    result.processFrozen = true;
                } catch (Exception e) {
                    Slog.w(TAG_AM, "Unable to freeze " + pid + " " + name);
                    try {
                        // Process freeze failed; rollback binder freeze to avoid blocking the app.
                        mFreezer.freezeBinder(pid, false, FREEZE_BINDER_TIMEOUT_MS);
                    } catch (Exception rollbackEx) {
                        Slog.e(TAG_AM, "Unable to rollback binder freeze for " + pid);
                    }
                    result.binderFrozen = false;
                }
            } else {
                // Binder freeze returned non-zero, meaning transactions are pending.
                result.binderTxnPending = true;
            }
        } catch (RuntimeException e) {
            // JNI call threw exception; mark for killing.
            Slog.e(TAG_AM, "Unable to freeze binder for " + pid + " " + name);
            result.shouldKill = true;
            result.killReason = "Unable to freeze binder interface";
        }
        return result;
    }

    /**
     * Default implementation for ProcessDependencies, public for visibility to OomAdjuster class.
     */
    private static final class DefaultProcessDependencies implements ProcessDependencies {
        public static volatile int mPidCompacting = -1;

        // Get memory RSS from process.
        @Override
        public long[] getRss(int pid) {
            return Process.getRss(pid);
        }

        // Compact process.
        @Override
        public void performCompaction(@CompactProfile int profile, int pid) throws IOException {
            mPidCompacting = pid;
            if (profile == COMPACT_PROFILE_FULL) {
                compactProcess(pid, COMPACT_ACTION_FILE_FLAG | COMPACT_ACTION_ANON_FLAG);
            } else if (profile == COMPACT_PROFILE_SOME) {
                compactProcess(pid, COMPACT_ACTION_FILE_FLAG);
            } else if (profile == COMPACT_PROFILE_ANON) {
                compactProcess(pid, COMPACT_ACTION_ANON_FLAG);
            }
            mPidCompacting = -1;
        }

        @Override
        public void performMemcgCompaction(@CompactProfile int profile, int uid, int pid)
                throws IOException {
            int compactionFlags = getCompactionFlags(profile);
            mPidCompacting = pid;
            performNativeMemcgCompaction(uid, pid, compactionFlags);
            mPidCompacting = -1;
        }

        // Compaction normally requires the UID to identify the correct cgroup path for the process
        // so that we can use memory cgroup reclaim without looking up its cgroup placement. Most
        // of the time the (real/effective/saved) UID of the process matches its UID cgroup
        // placement, but that is not true for native processes launched under adb shells which have
        // UIDs of 2000 but live under the adbd cgroup in uid_0 as a child or grandchild of adbd.
        // Both the UID and the PID would cause the generated cgroup path to be incorrect for shell
        // processes in this case. So here we do not attempt to use cgroup reclaim, and always scan
        // all VMAs and madvise the individual process.
        // An alternative would be to reclaim the adbd cgroup, but this would compact *all* shells
        // (and any running commands under them) which could be more than just the specified pid.
        @Override
        public void performNativeCompaction(@CompactProfile int profile, int pid)
                throws IOException {
            int compactionFlags = getCompactionFlags(profile);
            mPidCompacting = pid;
            compactNativeProcess(pid, compactionFlags);
            mPidCompacting = -1;
        }
    }

    static int getUnfreezeReasonCodeFromOomAdjReason(@OomAdjReason int oomAdjReason) {
        switch (oomAdjReason) {
            case OOM_ADJ_REASON_ACTIVITY:
                return UNFREEZE_REASON_ACTIVITY;
            case OOM_ADJ_REASON_FINISH_RECEIVER:
                return UNFREEZE_REASON_FINISH_RECEIVER;
            case OOM_ADJ_REASON_START_RECEIVER:
                return UNFREEZE_REASON_START_RECEIVER;
            case OOM_ADJ_REASON_BIND_SERVICE:
                return UNFREEZE_REASON_BIND_SERVICE;
            case OOM_ADJ_REASON_UNBIND_SERVICE:
                return UNFREEZE_REASON_UNBIND_SERVICE;
            case OOM_ADJ_REASON_START_SERVICE:
                return UNFREEZE_REASON_START_SERVICE;
            case OOM_ADJ_REASON_GET_PROVIDER:
                return UNFREEZE_REASON_GET_PROVIDER;
            case OOM_ADJ_REASON_REMOVE_PROVIDER:
                return UNFREEZE_REASON_REMOVE_PROVIDER;
            case OOM_ADJ_REASON_UI_VISIBILITY:
                return UNFREEZE_REASON_UI_VISIBILITY;
            case OOM_ADJ_REASON_ALLOWLIST:
                return UNFREEZE_REASON_ALLOWLIST;
            case OOM_ADJ_REASON_PROCESS_BEGIN:
                return UNFREEZE_REASON_PROCESS_BEGIN;
            case OOM_ADJ_REASON_PROCESS_END:
                return UNFREEZE_REASON_PROCESS_END;
            case OOM_ADJ_REASON_SHORT_FGS_TIMEOUT:
                return UNFREEZE_REASON_SHORT_FGS_TIMEOUT;
            case OOM_ADJ_REASON_SYSTEM_INIT:
                return UNFREEZE_REASON_SYSTEM_INIT;
            case OOM_ADJ_REASON_BACKUP:
                return UNFREEZE_REASON_BACKUP;
            case OOM_ADJ_REASON_SHELL:
                return UNFREEZE_REASON_SHELL;
            case OOM_ADJ_REASON_REMOVE_TASK:
                return UNFREEZE_REASON_REMOVE_TASK;
            case OOM_ADJ_REASON_UID_IDLE:
                return UNFREEZE_REASON_UID_IDLE;
            case OOM_ADJ_REASON_STOP_SERVICE:
                return UNFREEZE_REASON_STOP_SERVICE;
            case OOM_ADJ_REASON_EXECUTING_SERVICE:
                return UNFREEZE_REASON_EXECUTING_SERVICE;
            case OOM_ADJ_REASON_RESTRICTION_CHANGE:
                return UNFREEZE_REASON_RESTRICTION_CHANGE;
            case OOM_ADJ_REASON_COMPONENT_DISABLED:
                return UNFREEZE_REASON_COMPONENT_DISABLED;
            case OOM_ADJ_REASON_FOLLOW_UP:
                return UNFREEZE_REASON_OOM_ADJ_FOLLOW_UP;
            case OOM_ADJ_REASON_RECONFIGURATION:
                return UNFREEZE_REASON_OOM_ADJ_RECONFIGURATION;
            case OOM_ADJ_REASON_SERVICE_BINDER_CALL:
                return UNFREEZE_REASON_OOM_ADJ_SERVICE_BINDER_CALL;
            case OOM_ADJ_REASON_BATCH_UPDATE_REQUEST:
                return UNFREEZE_REASON_OOM_ADJ_BATCH_UPDATE_REQUEST;
            default:
                return UNFREEZE_REASON_NONE;
        }
    }

    // Binder error codes that are shared between the jni and java layers.
    // LINT.IfChange(binderCodes)
    private static final int BR_REPORT_FAILED = -1;
    private static final int BR_FROZEN_REPLY = 1;
    private static final int BR_FAILED_REPLY = 2;
    private static final int BR_ONEWAY_SPAM_SUSPECT = 3;
    private static final int BR_TRANSACTION_PENDING_FROZEN = 4;
    // LINT.ThenChange(/services/core/jni/com_android_server_am_CachedAppOptimizer.cpp:binderCodes)

    /**
     * Process a binder error message.  This method is called by the binder monitor thread in the
     * native layer.  The method returns false if there is an error and the monitor thread should
     * exit.
     */
    @Keep
    private boolean handleBinderReport(int error, int fromPid, int toPid, boolean large,
            boolean oneway) {
        switch (error) {
            case BR_REPORT_FAILED:
                Slog.e(TAG_AM, "failed to retrieve binder report");
                break;

            case BR_FROZEN_REPLY:
                killFrozenProcess(toPid, "Sync transaction while frozen",
                        ApplicationExitInfo.REASON_FREEZER,
                        ApplicationExitInfo.SUBREASON_FREEZER_BINDER_TRANSACTION);
                break;

            case BR_FAILED_REPLY:
                if (large) {
                    // If the message was "large", a TransactionTooLargeException} will be
                    // thrown, and the process will be dealt with in the handler.
                    Slog.d(TAG_AM, "Ignoring TransactionTooLarge failure");
                } else if (!oneway) {
                    // This is an unknown synchronous message failure.  The target might be
                    // dead, but nothing can be done here.
                    Slog.d(TAG_AM, "Ignoring unknown synchronous message failure");
                } else {
                    killFrozenProcess(toPid, "Async binder space running out while frozen",
                            ApplicationExitInfo.REASON_FREEZER,
                            ApplicationExitInfo.SUBREASON_FREEZER_BINDER_ASYNC_FULL);
                }
                break;

            case BR_ONEWAY_SPAM_SUSPECT:
            case BR_TRANSACTION_PENDING_FROZEN:
                // Binder spamming.
                break;

            default:
                // Should not be sent from the lower layers.
                Slog.e(TAG_AM, "unknown binder error code: " + error);
                break;
        }
        // The monitor thread should continue unless the error code is "failure".  If the monitor
        // thread exits, the code reverts to
        return error != BR_REPORT_FAILED;
    }

    /**
     * Kill a frozen process with a specified reason
     */
    @Keep
    private void killFrozenProcess(int pid, String reason, @Reason int reasonCode,
            @SubReason int subReason) {
        Slog.i(TAG_AM, "binder error: kill " + pid + " " + reason);
        mAm.mHandler.post(() -> {
            synchronized (mAm) {
                synchronized (mProcLock) {
                    ProcessRecord proc = mFrozenProcesses.get(pid);
                    // The process might have been killed or unfrozen by others
                    if (proc != null && proc.getThread() != null && !proc.isKilledByAm()) {
                        proc.killLocked(reason, reasonCode, subReason, true);
                    }
                }
            }
        });
    }

    /**
     * Freeze or unfreeze a process.  This should only be used for testing.
     */
    @VisibleForTesting
    void forceFreezeForTest(ProcessRecord proc, boolean freeze) {
        forceFreezeForTest(proc, freeze, UNFREEZE_REASON_NONE);
    }

    /**
     * Freeze or unfreeze a process.  This should only be used for testing.
     */
    @VisibleForTesting
    void forceFreezeForTest(ProcessRecord proc, boolean freeze, @UnfreezeReason int reason) {
        synchronized (mAm) {
            synchronized (mProcLock) {
                if (freeze) {
                    forceFreezeAppAsyncLSP(proc);
                } else {
                    unfreezeAppLSP(proc, reason, true);
                }
            }
        }
    }

    /**
     * Sending binder transactions to frozen apps most likely indicates there's a bug. Log it and
     * kill the frozen apps if they 1) receive sync binder transactions while frozen, or 2) miss
     * async binder transactions due to kernel binder buffer running out.
     *
     * @param debugPid The binder transaction sender
     * @param app The ProcessRecord of the sender
     * @param code The binder transaction code
     * @param flags The binder transaction flags
     * @param err The binder transaction error
     */
    public void binderError(int debugPid, ProcessRecord app, int code, int flags, int err) {
        Slog.w(TAG_AM, "pid " + debugPid + " " + (app == null ? "null" : app.processName)
                + " sent binder code " + code + " with flags " + flags + " and got error " + err);

        // Do nothing if the binder error callback is not enabled.
        // That means the frozen apps in a wrong state will be killed when they are unfrozen later.
        if (!mUseFreezer || !mFreezerBinderCallbackEnabled || mBinderMonitorEnabled) {
            return;
        }

        final long now = SystemClock.uptimeMillis();
        if (now < mFreezerBinderCallbackLast + mFreezerBinderCallbackThrottle) {
            Slog.d(TAG_AM, "Too many transaction errors, throttling transaction error callback.");
            return;
        }
        mFreezerBinderCallbackLast = now;

        // Check all frozen processes in Freezer handler
        mFreezeHandler.sendEmptyMessage(BINDER_ERROR_MSG);
    }

    private void binderErrorInternal(IntArray pids) {
        // PIDs that run out of async binder buffer when being frozen
        final int[] pidsWithAsync =
                (mFreezerBinderAsyncThreshold < 0) ? null : new int[pids.size()];
        int pidsWithAsyncCount = 0;

        Trace.traceBegin(Trace.TRACE_TAG_ACTIVITY_MANAGER, "binderErrorSync");
        for (int i = 0; i < pids.size(); i++) {
            int current = pids.get(i);
            try {
                int freezeInfo = mFreezer.getBinderFreezeInfo(current);

                if ((freezeInfo & SYNC_RECEIVED_WHILE_FROZEN) != 0) {
                    killFrozenProcess(current, "Sync transaction while frozen",
                            ApplicationExitInfo.REASON_FREEZER,
                            ApplicationExitInfo.SUBREASON_FREEZER_BINDER_TRANSACTION);

                    // No need to check async transactions in this case
                    continue;
                }

                if ((freezeInfo & ASYNC_RECEIVED_WHILE_FROZEN) != 0) {
                    if (pidsWithAsync != null) {
                        pidsWithAsync[pidsWithAsyncCount++] = current;
                    }
                    if (DEBUG_FREEZER) {
                        Slog.w(TAG_AM, "pid " + current
                                + " received async transactions while frozen");
                    }
                }
            } catch (Exception e) {
                // The process has died. No need to kill it again.
                Slog.w(TAG_AM, "Unable to query binder frozen stats for pid " + current);
            }
        }
        Trace.traceEnd(Trace.TRACE_TAG_ACTIVITY_MANAGER);

        // TODO: when kernel binder driver supports, poll the binder status directly.
        // Binderfs stats, like other debugfs files, is not a reliable interface. But it's the
        // only true source for now. The following code checks all frozen PIDs. If any of them
        // is running out of async binder buffer, kill it. Otherwise it will be killed at a
        // later time when AMS unfreezes it, which causes race issues.
        if (pidsWithAsyncCount == 0) {
            return;
        }

        Trace.traceBegin(Trace.TRACE_TAG_ACTIVITY_MANAGER, "binderErrorAsync");
        final int[] pidsAsync = Arrays.copyOf(pidsWithAsync, pidsWithAsyncCount);
        Arrays.sort(pidsAsync);
        mBinderfsStatsReader.handleFreeAsyncSpace(
                // Check if the frozen process has pending async calls
                pidsAsync,

                // Kill the current process if it's running out of async binder space
                (current, free) -> {
                    if (free < mFreezerBinderAsyncThreshold) {
                        Slog.w(TAG_AM, "pid " + current
                                + " has " + free + " free async space, killing");
                        killFrozenProcess(current, "Async binder space running out while frozen",
                                ApplicationExitInfo.REASON_FREEZER,
                                ApplicationExitInfo.SUBREASON_FREEZER_BINDER_ASYNC_FULL);
                    }
                },

                // Log the error if binderfs stats can't be accesses or correctly parsed
                exception -> Slog.e(TAG_AM, "Unable to parse binderfs stats"));
        Trace.traceEnd(Trace.TRACE_TAG_ACTIVITY_MANAGER);
    }

    /**
     * Register a callback to notify when a process's frozen state changes.
     */
    public void addFrozenProcessListener(ProcessRecord app, Executor executor,
            FrozenProcessListener listener) {
        app.mOptRecord.addFrozenProcessListener(executor, listener);
    }

    public int getFrozenProcessCount() {
        return mFrozenProcesses.size();
    }

    private void prefetchZram(ProcessRecord app, @UnfreezeReason int reason) {
        if (reason != UNFREEZE_REASON_ACTIVITY) {
            return;
        }
        final boolean zramWritebackEnabled = mZramWritebackPerProcessForceEnabled
                || (Flags.enableZramWriteback() && mZramWritebackEnabled);
        if (!zramWritebackEnabled) {
            return;
        }

        final IMmd mmd = getMmd();
        if (mmd == null) {
            return;
        }

        try {
            if (mHasZramWritebackSupport == null) {
                mHasZramWritebackSupport = mmd.supportsProcessMemoryZramOps();
            }
            if (!Boolean.TRUE.equals(mHasZramWritebackSupport)) {
                return;
            }

            final int pid = app.getPid();
            final String processNameForLogging =
                    getProcessNameForLogging(app.processName, app.info.packageName);
            FrameworkStatsLog.write(FrameworkStatsLog.ZRAM_WRITEBACK_EVENT,
                    FrameworkStatsLog.ZRAM_WRITEBACK_EVENT__EVENT_TYPE__PREFETCHED,
                    app.uid, processNameForLogging, app.hasActivities(),
                    /* rss_swap_kb */ 0, /* zram_bytes_written */ 0,
                    /* has_dma_buf */ false, /* has_gpu_memory */ false,
                    /* dma_buf_size_kb */ 0, /* gpu_memory_size_kb */ 0,
                    /* uncompressed_pages_on_zram_disk= */ -1,
                    pid);
            Trace.instantForTrack(
                    Trace.TRACE_TAG_ACTIVITY_MANAGER,
                    ATRACE_ZRAM_WRITEBACK_TRACK,
                    "ZramWriteback: prefetch for "
                            + app.processName
                            + ":"
                            + pid);
            try {
                final FileDescriptor fd = Process.openPidFd(pid, 0);
                try (final ParcelFileDescriptor pfd =
                        ParcelFileDescriptor.adoptFd(fd.getInt$())) {
                    mmd.asyncPrefetchProcessZramMemory(pfd);
                }
            } catch (IOException e) {
                Slog.w(TAG_AM, "Failed to get pidfd for " + pid, e);
            }
        } catch (RemoteException e) {
            Slog.w(TAG_AM, "Failed to call mmd.", e);
        }
    }
}
