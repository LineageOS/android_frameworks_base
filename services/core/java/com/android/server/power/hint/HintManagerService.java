/*
 * Copyright (C) 2021 The Android Open Source Project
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

package com.android.server.power.hint;

import static com.android.internal.util.ConcurrentUtils.DIRECT_EXECUTOR;
import static com.android.internal.util.FrameworkStatsLog.CPU_HEADROOM_REPORTED__STATUS__HAL_ERROR;
import static com.android.internal.util.FrameworkStatsLog.CPU_HEADROOM_REPORTED__STATUS__INCONSISTENT_THREAD_CORE_AFFINITY;
import static com.android.internal.util.FrameworkStatsLog.CPU_HEADROOM_REPORTED__STATUS__INSUFFICIENT_USER_MODE_TIME;
import static com.android.internal.util.FrameworkStatsLog.CPU_HEADROOM_REPORTED__STATUS__INVALID_TID;
import static com.android.internal.util.FrameworkStatsLog.CPU_HEADROOM_REPORTED__STATUS__SUCCESS;
import static com.android.internal.util.FrameworkStatsLog.CPU_HEADROOM_REPORTED__TYPE__AVERAGE;
import static com.android.internal.util.FrameworkStatsLog.CPU_HEADROOM_REPORTED__TYPE__MIN;
import static com.android.internal.util.FrameworkStatsLog.CPU_HEADROOM_REPORTED__TYPE__UNKNOWN_CALCULATION_TYPE;
import static com.android.internal.util.FrameworkStatsLog.GPU_HEADROOM_REPORTED__STATUS__HAL_ERROR;
import static com.android.internal.util.FrameworkStatsLog.GPU_HEADROOM_REPORTED__STATUS__SUCCESS;
import static com.android.internal.util.FrameworkStatsLog.GPU_HEADROOM_REPORTED__TYPE__AVERAGE;
import static com.android.internal.util.FrameworkStatsLog.GPU_HEADROOM_REPORTED__TYPE__MIN;
import static com.android.internal.util.FrameworkStatsLog.GPU_HEADROOM_REPORTED__TYPE__UNKNOWN_CALCULATION_TYPE;

import android.Manifest;
import android.adpf.ISessionManager;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.ActivityManager;
import android.app.ActivityManagerInternal;
import android.app.IActivityManager;
import android.app.StatsManager;
import android.app.UidObserver;
import android.app.role.RoleManager;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.PackageManagerInternal;
import android.hardware.power.ChannelConfig;
import android.hardware.power.CpuHeadroomParams;
import android.hardware.power.CpuHeadroomResult;
import android.hardware.power.GpuHeadroomParams;
import android.hardware.power.GpuHeadroomResult;
import android.hardware.power.IPower;
import android.hardware.power.SessionConfig;
import android.hardware.power.SessionMode;
import android.hardware.power.SessionTag;
import android.hardware.power.SupportInfo;
import android.hardware.power.WorkDuration;
import android.os.Binder;
import android.os.CpuHeadroomParamsInternal;
import android.os.DeadObjectException;
import android.os.GpuHeadroomParamsInternal;
import android.os.Handler;
import android.os.IBinder;
import android.os.IHintManager;
import android.os.IHintSession;
import android.os.Looper;
import android.os.Message;
import android.os.PerformanceHintManager;
import android.os.Process;
import android.os.RemoteException;
import android.os.ServiceManager;
import android.os.SessionCreationConfig;
import android.os.SystemProperties;
import android.os.UserHandle;
import android.system.Os;
import android.system.OsConstants;
import android.text.TextUtils;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.util.IntArray;
import android.util.Slog;
import android.util.SparseArray;
import android.util.SparseIntArray;
import android.util.StatsEvent;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.util.DumpUtils;
import com.android.internal.util.FrameworkStatsLog;
import com.android.internal.util.Preconditions;
import com.android.server.FgThread;
import com.android.server.LocalServices;
import com.android.server.ServiceThread;
import com.android.server.SystemService;
import com.android.server.utils.Slogf;

import java.io.BufferedReader;
import java.io.FileDescriptor;
import java.io.FileReader;
import java.io.IOException;
import java.io.PrintWriter;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** An hint service implementation that runs in System Server process. */
public final class HintManagerService extends SystemService {
    private static final String TAG = "HintManagerService";
    private static final boolean DEBUG = false;

    private static final int EVENT_CLEAN_UP_UID = 3;
    @VisibleForTesting  static final int CLEAN_UP_UID_DELAY_MILLIS = 1000;

    // example: cpu  2255 34 2290 22625563 6290 127 456
    private static final Pattern PROC_STAT_CPU_TIME_TOTAL_PATTERN =
            Pattern.compile("cpu\\s+(?<user>[0-9]+)\\s(?<nice>[0-9]+).+");

    @VisibleForTesting final long mHintSessionPreferredRate;

    @VisibleForTesting static final int MAX_GRAPHICS_PIPELINE_THREADS_COUNT = 5;
    private static final int DEFAULT_MAX_CPU_HEADROOM_THREADS_COUNT = 5;
    private static final int DEFAULT_CHECK_HEADROOM_PROC_STAT_MIN_MILLIS = 50;

    // Multi-level map storing all active AppHintSessions.
    // First level is keyed by the UID of the client process creating the session.
    // Second level is keyed by an IBinder passed from client process. This is used to observe
    // when the process exits. The client generally uses the same IBinder object across multiple
    // sessions, so the value is a set of AppHintSessions.
    @GuardedBy("mLock")
    private final ArrayMap<Integer, ArrayMap<IBinder, ArraySet<AppHintSession>>> mActiveSessions;

    // Multi-level map storing all the channel binder token death listeners.
    // First level is keyed by the UID of the client process owning the channel.
    // Second level is the tgid of the process, which will often just be size one.
    // Each channel is unique per (tgid, uid) pair, so this map associates each pair with an
    // object that listens for the death notification of the binder token that was provided by
    // that client when it created the channel, so we can detect when the client process dies.
    @GuardedBy("mChannelMapLock")
    private ArrayMap<Integer, TreeMap<Integer, ChannelItem>> mChannelMap;

    /*
     * Multi-level map storing the session statistics since last pull from StatsD.
     * The first level is keyed by the UID of the process owning the session.
     * The second level is keyed by the tag of the session. The point of separating different
     * tags is that since different categories (e.g. HWUI vs APP) of the sessions may have different
     * behaviors.
     */
    @GuardedBy("mSessionSnapshotMapLock")
    private SparseArray<SparseArray<AppHintSessionSnapshot>> mSessionSnapshotMap;

    /** Lock to protect mActiveSessions and the UidObserver. */
    private final Object mLock = new Object();

    /** Lock to protect mChannelMap. */
    private final Object mChannelMapLock = new Object();

    /*
     * Lock to protect mSessionSnapshotMap.
     * Nested acquisition of mSessionSnapshotMapLock and mLock should be avoided.
     * We should grab these separately.
     * When we need to have nested acquisitions, we should always follow the order of acquiring
     * mSessionSnapshotMapLock first then mLock.
     */
    private final Object mSessionSnapshotMapLock = new Object();

    @GuardedBy("mNonIsolatedTidsLock")
    private final Map<Integer, Set<Long>> mNonIsolatedTids;

    private final Object mNonIsolatedTidsLock = new Object();

    @VisibleForTesting final MyUidObserver mUidObserver;

    private final NativeWrapper mNativeWrapper;
    private final CleanUpHandler mCleanUpHandler;

    private final IActivityManager mActivityManager;
    private final ActivityManagerInternal mAmInternal;

    private final Context mContext;

    private AtomicBoolean mConfigCreationSupport = new AtomicBoolean(true);

    private final IPower mPowerHal;
    private int mPowerHalVersion;
    private final int mVendorApiLevel;
    private SupportInfo mSupportInfo = null;
    private final PackageManager mPackageManager;

    private boolean mUsesFmq;

    private static final String PROPERTY_SF_ENABLE_CPU_HINT = "debug.sf.enable_adpf_cpu_hint";
    private static final String PROPERTY_HWUI_ENABLE_HINT_MANAGER = "debug.hwui.use_hint_manager";
    private static final String PROPERTY_VENDOR_API_LEVEL = "ro.vendor.api_level";
    private static final String PROPERTY_USE_HAL_HEADROOMS = "persist.hms.use_hal_headrooms";
    private static final String PROPERTY_CHECK_HEADROOM_TID = "persist.hms.check_headroom_tid";
    private static final String PROPERTY_CHECK_HEADROOM_AFFINITY =
            "persist.hms.check_headroom_affinity";
    private static final String PROPERTY_CHECK_HEADROOM_PROC_STAT_MIN_MILLIS =
            "persist.hms.check_headroom_proc_stat_min_millis";
    private static final String PROPERTY_CPU_HEADROOM_TID_MAX_CNT =
            "persist.hms.cpu_headroom_tid_max_cnt";
    private Boolean mFMQUsesIntegratedEventFlag = false;

    private final Object mCpuHeadroomLock = new Object();
    @VisibleForTesting
    final float mJiffyMillis;
    private final boolean mCheckHeadroomTid;
    private final boolean mCheckHeadroomAffinity;
    private final int mCheckHeadroomProcStatMinMillis;
    private final int mCpuHeadroomMaxTidCnt;
    @GuardedBy("mCpuHeadroomLock")
    private long mLastCpuUserModeTimeCheckedMillis = 0;
    @GuardedBy("mCpuHeadroomLock")
    private long mLastCpuUserModeJiffies = 0;
    @GuardedBy("mCpuHeadroomLock")
    private final Map<Integer, Long> mUidToLastUserModeJiffies;
    @VisibleForTesting
    private String mProcStatFilePathOverride = null;
    @VisibleForTesting
    private boolean mEnforceCpuHeadroomUserModeCpuTimeCheck = false;

    private volatile ISessionManager mSessionManager;

    private int mSysuiUid = Process.INVALID_UID;

    // this cache tracks the expiration time of the items and performs cleanup on lookup
    private static class HeadroomCache<K, V> {
        final List<HeadroomCacheItem> mItemList;
        final Map<K, HeadroomCacheItem> mKeyItemMap;
        final long mItemExpDurationMillis;

        class HeadroomCacheItem {
            long mExpTime;
            K mKey;
            V mValue;

            HeadroomCacheItem(K k, V v) {
                mExpTime = System.currentTimeMillis() + mItemExpDurationMillis;
                mKey = k;
                mValue = v;
            }

            boolean isExpired() {
                return mExpTime <= System.currentTimeMillis();
            }
        }

        void add(K key, V value) {
            if (mKeyItemMap.containsKey(key)) {
                final HeadroomCacheItem item = mKeyItemMap.get(key);
                mItemList.remove(item);
            }
            final HeadroomCacheItem item = new HeadroomCacheItem(key, value);
            mItemList.add(item);
            mKeyItemMap.put(key, item);
        }

        V get(K key) {
            while (!mItemList.isEmpty() && mItemList.getFirst().isExpired()) {
                mKeyItemMap.remove(mItemList.removeFirst().mKey);
            }
            final HeadroomCacheItem item = mKeyItemMap.get(key);
            if (item == null) {
                return null;
            }
            return item.mValue;
        }

        HeadroomCache(int size, long expDurationMillis) {
            mItemList = new LinkedList<>();
            mKeyItemMap = new ArrayMap<>(size);
            mItemExpDurationMillis = expDurationMillis;
        }
    }

    @GuardedBy("mCpuHeadroomLock")
    private final HeadroomCache<CpuHeadroomParams, CpuHeadroomResult> mCpuHeadroomCache;

    private final Object mGpuHeadroomLock = new Object();

    @GuardedBy("mGpuHeadroomLock")
    private final HeadroomCache<GpuHeadroomParams, GpuHeadroomResult> mGpuHeadroomCache;

    @VisibleForTesting
    final IHintManager.Stub mService = new BinderService();

    public HintManagerService(Context context) {
        this(context, new Injector());
    }

    @VisibleForTesting
    HintManagerService(Context context, Injector injector) {
        super(context);
        mContext = context;
        mCleanUpHandler = new CleanUpHandler(createCleanUpThread().getLooper());
        mNonIsolatedTids = new HashMap<>();
        mPackageManager = mContext.getPackageManager();
        mActiveSessions = new ArrayMap<>();
        mChannelMap = new ArrayMap<>();
        mSessionSnapshotMap = new SparseArray<>();
        mNativeWrapper = injector.createNativeWrapper();
        mNativeWrapper.halInit();
        mHintSessionPreferredRate = mNativeWrapper.halGetHintSessionPreferredRate();
        mUidObserver = new MyUidObserver();
        mActivityManager = Objects.requireNonNull(injector.getIActivityManager());
        mAmInternal = Objects.requireNonNull(
                LocalServices.getService(ActivityManagerInternal.class));
        mPowerHal = injector.createIPower();
        mPowerHalVersion = 0;
        mVendorApiLevel = Integer.parseInt(SystemProperties.get(PROPERTY_VENDOR_API_LEVEL, ""));
        mUsesFmq = false;
        if (mPowerHal != null) {
            try {
                mSupportInfo = getSupportInfo();
            } catch (RemoteException e) {
                throw new IllegalStateException("Could not contact PowerHAL!", e);
            }
        }
        if (mSupportInfo.headroom.isCpuSupported) {
            mCpuHeadroomCache = new HeadroomCache<>(2, mSupportInfo.headroom.cpuMinIntervalMillis);
            mUidToLastUserModeJiffies = new ArrayMap<>();
            long jiffyHz = Os.sysconf(OsConstants._SC_CLK_TCK);
            mJiffyMillis = 1000.0f / jiffyHz;
            mCheckHeadroomTid = SystemProperties.getBoolean(PROPERTY_CHECK_HEADROOM_TID, true);
            mCheckHeadroomAffinity = SystemProperties.getBoolean(PROPERTY_CHECK_HEADROOM_AFFINITY,
                    true);
            mCheckHeadroomProcStatMinMillis = SystemProperties.getInt(
                    PROPERTY_CHECK_HEADROOM_PROC_STAT_MIN_MILLIS,
                    DEFAULT_CHECK_HEADROOM_PROC_STAT_MIN_MILLIS);
            mCpuHeadroomMaxTidCnt = Math.min(SystemProperties.getInt(
                    PROPERTY_CPU_HEADROOM_TID_MAX_CNT, DEFAULT_MAX_CPU_HEADROOM_THREADS_COUNT),
                    mSupportInfo.headroom.cpuMaxTidCount);
        } else {
            mCpuHeadroomCache = null;
            mUidToLastUserModeJiffies = null;
            mJiffyMillis = 0.0f;
            mCheckHeadroomTid = true;
            mCheckHeadroomAffinity = true;
            mCheckHeadroomProcStatMinMillis = 0;
            mCpuHeadroomMaxTidCnt = 0;
        }
        if (mSupportInfo.headroom.isGpuSupported) {
            mGpuHeadroomCache = new HeadroomCache<>(2, mSupportInfo.headroom.gpuMinIntervalMillis);
        } else {
            mGpuHeadroomCache = null;
        }
    }

    SupportInfo getSupportInfo() throws RemoteException {
        try {
            mPowerHalVersion = mPowerHal.getInterfaceVersion();
            if (mPowerHalVersion >= 6) {
                return mPowerHal.getSupportInfo();
            }
        } catch (RemoteException e) {
            throw new IllegalStateException("Could not contact PowerHAL!", e);
        }

        SupportInfo supportInfo = new SupportInfo();
        supportInfo.usesSessions = isHintSessionSupported();
        // Global boosts & modes aren't currently relevant for HMS clients
        supportInfo.boosts = 0;
        supportInfo.modes = 0;
        supportInfo.sessionHints = 0;
        supportInfo.sessionModes = 0;
        supportInfo.sessionTags = 0;

        supportInfo.headroom = new SupportInfo.HeadroomSupportInfo();
        supportInfo.headroom.isCpuSupported = false;
        supportInfo.headroom.isGpuSupported = false;

        supportInfo.compositionData = new SupportInfo.CompositionDataSupportInfo();
        if (isHintSessionSupported()) {
            if (mPowerHalVersion == 4) {
                // Assume we support the V4 hints & modes unless specified
                // otherwise; this is to avoid breaking backwards compat
                // since we historically just assumed they were.
                supportInfo.sessionHints = 31; // first 5 bits are ones
            }
            if (mPowerHalVersion == 5) {
                // Assume we support the V5 hints & modes unless specified
                // otherwise; this is to avoid breaking backwards compat
                // since we historically just assumed they were.

                // Hal V5 has 8 modes, all of which it assumes are supported,
                // so we represent that by having the first 8 bits set
                supportInfo.sessionHints = 255; // first 8 bits are ones
                // Hal V5 has 1 mode which it assumes is supported, so we
                // represent that by having the first bit set
                supportInfo.sessionModes = 1;
                // Hal V5 has 5 tags, all of which it assumes are supported,
                // so we represent that by having the first 5 bits set
                supportInfo.sessionTags = 31;
            }
        }
        return supportInfo;
    }

    @VisibleForTesting
    void setProcStatPathOverride(String override) {
        mProcStatFilePathOverride = override;
        mEnforceCpuHeadroomUserModeCpuTimeCheck = true;
    }

    private ServiceThread createCleanUpThread() {
        final ServiceThread handlerThread = new ServiceThread(TAG,
                Process.THREAD_PRIORITY_LOWEST, true /*allowIo*/);
        handlerThread.start();
        return handlerThread;
    }

    @VisibleForTesting
    static class Injector {
        NativeWrapper createNativeWrapper() {
            return new NativeWrapper();
        }
        IPower createIPower() {
            return IPower.Stub.asInterface(
                ServiceManager.waitForDeclaredService(IPower.DESCRIPTOR + "/default"));
        }
        IActivityManager getIActivityManager() {
            return ActivityManager.getService();
        }
    }

    private class AppHintSessionSnapshot {
        /*
         * Per-Uid and Per-SessionTag snapshot that tracks metrics including
         * number of created sessions, number of power efficienct sessions, and
         * maximum number of threads in a session.
         * Given that it's Per-SessionTag, each uid can have multiple snapshots.
         */
        int mCurrentSessionCount;
        int mMaxConcurrentSession;
        int mMaxThreadCount;
        int mPowerEfficientSessionCount;
        int mGraphicsPipelineSessionCount;

        final int mTargetDurationNsCountPQSize = 100;
        PriorityQueue<TargetDurationRecord> mTargetDurationNsCountPQ;

        class TargetDurationRecord implements Comparable<TargetDurationRecord> {
            long mTargetDurationNs;
            long mTimestamp;
            int mCount;
            TargetDurationRecord(long targetDurationNs) {
                mTargetDurationNs = targetDurationNs;
                mTimestamp = System.currentTimeMillis();
                mCount = 1;
            }

            @Override
            public int compareTo(TargetDurationRecord t) {
                int tCount = t.getCount();
                int thisCount = this.getCount();
                // Here we sort in the order of number of count in ascending order.
                // i.e. the lowest count of target duration is at the head of the queue.
                // Upon same count, the tiebreaker is the timestamp, the older item will be at the
                // front of the queue.
                if (tCount == thisCount) {
                    return (t.getTimestamp() < this.getTimestamp()) ? 1 : -1;
                }
                return (tCount < thisCount) ? 1 : -1;
            }
            long getTargetDurationNs() {
                return mTargetDurationNs;
            }

            int getCount() {
                return mCount;
            }

            long getTimestamp() {
                return mTimestamp;
            }

            void setCount(int count) {
                mCount = count;
            }

            void setTimestamp() {
                mTimestamp = System.currentTimeMillis();
            }

            void setTargetDurationNs(long targetDurationNs) {
                mTargetDurationNs = targetDurationNs;
            }
        }

        AppHintSessionSnapshot() {
            mCurrentSessionCount = 0;
            mMaxConcurrentSession = 0;
            mMaxThreadCount = 0;
            mPowerEfficientSessionCount = 0;
            mGraphicsPipelineSessionCount = 0;
            mTargetDurationNsCountPQ = new PriorityQueue<>(1);
        }

        void updateUponSessionCreation(int threadCount, long targetDuration) {
            mCurrentSessionCount += 1;
            mMaxConcurrentSession = Math.max(mMaxConcurrentSession, mCurrentSessionCount);
            mMaxThreadCount = Math.max(mMaxThreadCount, threadCount);
            updateTargetDurationNs(targetDuration);
        }

        void updateUponSessionClose() {
            mCurrentSessionCount -= 1;
        }

        void logPowerEfficientSession() {
            mPowerEfficientSessionCount += 1;
        }

        void logGraphicsPipelineSession() {
            mGraphicsPipelineSessionCount += 1;
        }

        void updateThreadCount(int threadCount) {
            mMaxThreadCount = Math.max(mMaxThreadCount, threadCount);
        }

        void updateTargetDurationNs(long targetDurationNs) {
            for (TargetDurationRecord t : mTargetDurationNsCountPQ) {
                if (t.getTargetDurationNs() == targetDurationNs) {
                    t.setCount(t.getCount() + 1);
                    t.setTimestamp();
                    return;
                }
            }
            if (mTargetDurationNsCountPQ.size() == mTargetDurationNsCountPQSize) {
                mTargetDurationNsCountPQ.poll();
            }
            mTargetDurationNsCountPQ.add(new TargetDurationRecord(targetDurationNs));
        }

        int getMaxConcurrentSession() {
            return mMaxConcurrentSession;
        }

        int getMaxThreadCount() {
            return mMaxThreadCount;
        }

        int getPowerEfficientSessionCount() {
            return mPowerEfficientSessionCount;
        }

        int getGraphicsPipelineSessionCount() {
            return mGraphicsPipelineSessionCount;
        }

        long[] targetDurationNsList() {
            final int listSize = 5;
            long[] targetDurations = new long[listSize];
            while (mTargetDurationNsCountPQ.size() > listSize) {
                mTargetDurationNsCountPQ.poll();
            }
            for (int i = 0; i < listSize && !mTargetDurationNsCountPQ.isEmpty(); ++i) {
                targetDurations[i] = mTargetDurationNsCountPQ.poll().getTargetDurationNs();
            }
            return targetDurations;
        }
    }
    private boolean isHintSessionSupported() {
        return mHintSessionPreferredRate != -1;
    }

    private boolean isTimelineApiSupported() {
        return com.android.graphics.surfaceflinger.flags.Flags.adpfTimelineApi()
                && mSupportInfo != null
                && mSupportInfo.compositionData != null
                && mSupportInfo.compositionData.isSupported;
    }

    @Override
    public void onStart() {
        publishBinderService(Context.PERFORMANCE_HINT_SERVICE, mService);
    }

    @Override
    public void onBootPhase(int phase) {
        if (phase == SystemService.PHASE_SYSTEM_SERVICES_READY) {
            systemReady();
        }
        if (phase == SystemService.PHASE_BOOT_COMPLETED) {
            registerStatsCallbacks();
        }
    }

    private void systemReady() {
        Slogf.v(TAG, "Initializing HintManager service...");
        try {
            mActivityManager.registerUidObserver(mUidObserver,
                    ActivityManager.UID_OBSERVER_PROCSTATE | ActivityManager.UID_OBSERVER_GONE,
                    ActivityManager.PROCESS_STATE_UNKNOWN, null);
        } catch (RemoteException e) {
            // ignored; both services live in system_server
        }

        PackageManagerInternal pm = LocalServices.getService(PackageManagerInternal.class);
        mSysuiUid = pm.getPackageUid(pm.getSystemUiServiceComponent().getPackageName(),
            PackageManager.MATCH_SYSTEM_ONLY, UserHandle.USER_SYSTEM);
    }

    private void registerStatsCallbacks() {
        final StatsManager statsManager = mContext.getSystemService(StatsManager.class);
        if (statsManager == null) {
            return;
        }
        statsManager.setPullAtomCallback(
                FrameworkStatsLog.ADPF_SYSTEM_COMPONENT_INFO,
                null, // use default PullAtomMetadata values
                DIRECT_EXECUTOR,
                this::onPullAtom);
        statsManager.setPullAtomCallback(
                FrameworkStatsLog.ADPF_SESSION_SNAPSHOT,
                null, // use default PullAtomMetadata values
                DIRECT_EXECUTOR,
                this::onPullAtom);
        statsManager.setPullAtomCallback(
                FrameworkStatsLog.ADPF_SUPPORT_INFO,
                null, // use default PullAtomMetadata values
                DIRECT_EXECUTOR,
                this::onPullAtom);
    }

    private int onPullAtom(int atomTag, @NonNull List<StatsEvent> data) {
        if (atomTag == FrameworkStatsLog.ADPF_SYSTEM_COMPONENT_INFO) {
            final boolean isSurfaceFlingerUsingCpuHint =
                    SystemProperties.getBoolean(PROPERTY_SF_ENABLE_CPU_HINT, false);
            final boolean isHwuiHintManagerEnabled =
                    SystemProperties.getBoolean(PROPERTY_HWUI_ENABLE_HINT_MANAGER, false);

            data.add(FrameworkStatsLog.buildStatsEvent(
                    FrameworkStatsLog.ADPF_SYSTEM_COMPONENT_INFO,
                    isSurfaceFlingerUsingCpuHint,
                    isHwuiHintManagerEnabled,
                    getFmqUsage()));
        }
        if (atomTag == FrameworkStatsLog.ADPF_SESSION_SNAPSHOT) {
            synchronized (mSessionSnapshotMapLock) {
                for (int i = 0; i < mSessionSnapshotMap.size(); ++i) {
                    final int uid = mSessionSnapshotMap.keyAt(i);
                    final SparseArray<AppHintSessionSnapshot> sessionSnapshots =
                            mSessionSnapshotMap.valueAt(i);
                    for (int j = 0; j < sessionSnapshots.size(); ++j) {
                        final int sessionTag = sessionSnapshots.keyAt(j);
                        final AppHintSessionSnapshot sessionSnapshot = sessionSnapshots.valueAt(j);
                        data.add(FrameworkStatsLog.buildStatsEvent(
                                FrameworkStatsLog.ADPF_SESSION_SNAPSHOT,
                                uid,
                                sessionTag,
                                sessionSnapshot.getMaxConcurrentSession(),
                                sessionSnapshot.getMaxThreadCount(),
                                sessionSnapshot.getPowerEfficientSessionCount(),
                                sessionSnapshot.targetDurationNsList(),
                                sessionSnapshot.getGraphicsPipelineSessionCount(),
                                0 /* num_audio_performance_session */
                        ));
                    }
                }
            }
            restoreSessionSnapshot();
        }
        if (atomTag == FrameworkStatsLog.ADPF_SUPPORT_INFO) {
            data.add(FrameworkStatsLog.buildStatsEvent(
                    FrameworkStatsLog.ADPF_SUPPORT_INFO,
                    mPowerHalVersion,
                    mVendorApiLevel,
                    mSupportInfo.usesSessions,
                    mSupportInfo.boosts,
                    mSupportInfo.modes,
                    mSupportInfo.sessionHints,
                    mSupportInfo.sessionModes,
                    mSupportInfo.sessionTags,
                    mSupportInfo.compositionData.isSupported,
                    mSupportInfo.compositionData.disableGpuFences,
                    mSupportInfo.compositionData.maxBatchSize,
                    mSupportInfo.compositionData.alwaysBatch,
                    mSupportInfo.headroom.isCpuSupported,
                    mSupportInfo.headroom.isGpuSupported,
                    mSupportInfo.headroom.cpuMinIntervalMillis,
                    mSupportInfo.headroom.gpuMinIntervalMillis,
                    mSupportInfo.headroom.cpuMinCalculationWindowMillis,
                    mSupportInfo.headroom.cpuMaxCalculationWindowMillis,
                    mSupportInfo.headroom.gpuMinCalculationWindowMillis,
                    mSupportInfo.headroom.gpuMaxCalculationWindowMillis,
                    mSupportInfo.headroom.cpuMaxTidCount));
        }
        return android.app.StatsManager.PULL_SUCCESS;
    }

    private int getFmqUsage() {
        if (mUsesFmq) {
            return FrameworkStatsLog.ADPFSYSTEM_COMPONENT_INFO__FMQ_SUPPORTED__SUPPORTED;
        } else if (mPowerHalVersion < 5) {
            return FrameworkStatsLog.ADPFSYSTEM_COMPONENT_INFO__FMQ_SUPPORTED__HAL_VERSION_NOT_MET;
        } else {
            return FrameworkStatsLog.ADPFSYSTEM_COMPONENT_INFO__FMQ_SUPPORTED__UNSUPPORTED;
        }
    }

    private void restoreSessionSnapshot() {
        // clean up snapshot map and rebuild with current active sessions
        synchronized (mSessionSnapshotMapLock) {
            mSessionSnapshotMap.clear();
            synchronized (mLock) {
                for (int i = 0; i < mActiveSessions.size(); i++) {
                    ArrayMap<IBinder, ArraySet<AppHintSession>> tokenMap =
                            mActiveSessions.valueAt(i);
                    for (int j = 0; j < tokenMap.size(); j++) {
                        ArraySet<AppHintSession> sessionSet = tokenMap.valueAt(j);
                        for (int k = 0; k < sessionSet.size(); ++k) {
                            AppHintSession appHintSession = sessionSet.valueAt(k);
                            final int tag = appHintSession.getTag();
                            final int uid = appHintSession.getUid();
                            final long targetDuationNs =
                                    appHintSession.getTargetDurationNs();
                            final int threadCount = appHintSession.getThreadIds().length;
                            SparseArray<AppHintSessionSnapshot> snapshots =
                                    mSessionSnapshotMap.get(uid);
                            if (snapshots == null) {
                                snapshots = new SparseArray<>();
                                mSessionSnapshotMap.put(uid, snapshots);
                            }
                            AppHintSessionSnapshot snapshot = snapshots.get(tag);
                            if (snapshot == null) {
                                snapshot = new AppHintSessionSnapshot();
                                snapshots.put(tag, snapshot);
                            }
                            snapshot.updateUponSessionCreation(threadCount,
                                    targetDuationNs);
                        }
                    }
                }
            }
        }
    }

    /**
     * Wrapper around the static-native methods from native.
     *
     * This class exists to allow us to mock static native methods in our tests. If mocking static
     * methods becomes easier than this in the future, we can delete this class.
     */
    @VisibleForTesting
    public static class NativeWrapper {
        private native void nativeInit();

        private static native long nativeGetHintSessionPreferredRate();

        private static native long nativeCreateHintSession(int tgid, int uid, int[] tids,
                long durationNanos);

        private static native long nativeCreateHintSessionWithConfig(int tgid, int uid, int[] tids,
                long durationNanos, int tag, SessionConfig config);

        private static native void nativePauseHintSession(long halPtr);

        private static native void nativeResumeHintSession(long halPtr);

        private static native void nativeCloseHintSession(long halPtr);

        private static native void nativeUpdateTargetWorkDuration(
                long halPtr, long targetDurationNanos);

        private static native void nativeReportActualWorkDuration(
                long halPtr, long[] actualDurationNanos, long[] timeStampNanos);

        private static native void nativeSendHint(long halPtr, int hint);

        private static native void nativeSetThreads(long halPtr, int[] tids);

        private static native void nativeSetMode(long halPtr, int mode, boolean enabled);

        private static native void nativeReportActualWorkDuration(
                long halPtr, WorkDuration[] workDurations);

        /** Wrapper for HintManager.nativeInit */
        public void halInit() {
            nativeInit();
        }

        /** Wrapper for HintManager.nativeGetHintSessionPreferredRate */
        public long halGetHintSessionPreferredRate() {
            return nativeGetHintSessionPreferredRate();
        }

        /** Wrapper for HintManager.nativeCreateHintSession */
        public long halCreateHintSession(int tgid, int uid, int[] tids, long durationNanos) {
            return nativeCreateHintSession(tgid, uid, tids, durationNanos);
        }

        /** Wrapper for HintManager.nativeCreateHintSessionWithConfig */
        public long halCreateHintSessionWithConfig(
                int tgid, int uid, int[] tids, long durationNanos, int tag, SessionConfig config) {
            return nativeCreateHintSessionWithConfig(tgid, uid, tids, durationNanos, tag, config);
        }

        /** Wrapper for HintManager.nativePauseHintSession */
        public void halPauseHintSession(long halPtr) {
            nativePauseHintSession(halPtr);
        }

        /** Wrapper for HintManager.nativeResumeHintSession */
        public void halResumeHintSession(long halPtr) {
            nativeResumeHintSession(halPtr);
        }

        /** Wrapper for HintManager.nativeCloseHintSession */
        public void halCloseHintSession(long halPtr) {
            nativeCloseHintSession(halPtr);
        }

        /** Wrapper for HintManager.nativeUpdateTargetWorkDuration */
        public void halUpdateTargetWorkDuration(long halPtr, long targetDurationNanos) {
            nativeUpdateTargetWorkDuration(halPtr, targetDurationNanos);
        }

        /** Wrapper for HintManager.nativeReportActualWorkDuration */
        public void halReportActualWorkDuration(
                long halPtr, long[] actualDurationNanos, long[] timeStampNanos) {
            nativeReportActualWorkDuration(halPtr, actualDurationNanos,
                    timeStampNanos);
        }

        /** Wrapper for HintManager.sendHint */
        public void halSendHint(long halPtr, int hint) {
            nativeSendHint(halPtr, hint);
        }

        /** Wrapper for HintManager.nativeSetThreads */
        public void halSetThreads(long halPtr, int[] tids) {
            nativeSetThreads(halPtr, tids);
        }

        /** Wrapper for HintManager.setMode */
        public void halSetMode(long halPtr, int mode, boolean enabled) {
            nativeSetMode(halPtr, mode, enabled);
        }

        /** Wrapper for HintManager.nativeReportActualWorkDuration */
        public void halReportActualWorkDuration(long halPtr, WorkDuration[] workDurations) {
            nativeReportActualWorkDuration(halPtr, workDurations);
        }
    }

    @VisibleForTesting
    final class MyUidObserver extends UidObserver {
        @GuardedBy("mLock")
        private final SparseIntArray mProcStatesCache = new SparseIntArray();
        public boolean isUidForeground(int uid) {
            synchronized (mLock) {
                return mProcStatesCache.get(uid, ActivityManager.PROCESS_STATE_IMPORTANT_FOREGROUND)
                        <= ActivityManager.PROCESS_STATE_IMPORTANT_FOREGROUND;
            }
        }

        @Override
        public void onUidGone(int uid, boolean disabled) {
            FgThread.getHandler().post(() -> {
                final IntArray closedSessionsForSf = new IntArray();
                synchronized (mLock) {
                    mProcStatesCache.delete(uid);
                    ArrayMap<IBinder, ArraySet<AppHintSession>> tokenMap = mActiveSessions.get(uid);
                    if (tokenMap == null) {
                        return;
                    }
                    Slog.d(TAG, "Uid gone for " + uid);
                    for (int i = tokenMap.size() - 1; i >= 0; i--) {
                        // Will remove the session from tokenMap
                        ArraySet<AppHintSession> sessionSet = tokenMap.valueAt(i);
                        // Batch the closure call to SF for all the sessions that die
                        for (int j = sessionSet.size() - 1; j >= 0; j--) {
                            AppHintSession session = sessionSet.valueAt(j);
                            if (session.isTrackedBySf()) {
                                // Mark it as untracked so we don't untrack again on close
                                session.setTrackedBySf(false);
                                if (session.getSessionId() != null) {
                                    closedSessionsForSf.add(session.getSessionId());
                                }
                            }
                        }
                        for (int j = sessionSet.size() - 1; j >= 0; j--) {
                            sessionSet.valueAt(j).close();
                        }
                    }
                }
                final ISessionManager sessionManager = mSessionManager;
                if (sessionManager != null && closedSessionsForSf.size() > 0) {
                    try {
                        sessionManager.trackedSessionsDied(closedSessionsForSf.toArray());
                    } catch (RemoteException e) {
                        Slog.e(TAG, "Failed to communicate with SessionManager", e);
                    }
                }
                synchronized (mChannelMapLock) {
                    // Clean up the uid's session channels
                    final TreeMap<Integer, ChannelItem> uidMap = mChannelMap.get(uid);
                    if (uidMap != null) {
                        for (Map.Entry<Integer, ChannelItem> entry : uidMap.entrySet()) {
                            entry.getValue().closeChannel();
                        }
                        mChannelMap.remove(uid);
                    }
                }
                synchronized (mCpuHeadroomLock) {
                    if (mSupportInfo.headroom.isCpuSupported && mUidToLastUserModeJiffies != null) {
                        mUidToLastUserModeJiffies.remove(uid);
                    }
                }
            });
        }

        /**
         * The IUidObserver callback is called from the system_server, so it'll be a direct function
         * call from ActivityManagerService. Do not do heavy logic here.
         */
        @Override
        public void onUidStateChanged(int uid, int procState, long procStateSeq, int capability) {
            FgThread.getHandler().post(() -> {
                synchronized (mLock) {
                    boolean shouldCleanup = false;
                    if (mPowerHalVersion >= 4) {
                        int prevProcState = mProcStatesCache.get(uid, Integer.MAX_VALUE);
                        shouldCleanup =
                                prevProcState <= ActivityManager.PROCESS_STATE_IMPORTANT_FOREGROUND
                                        && procState
                                        > ActivityManager.PROCESS_STATE_IMPORTANT_FOREGROUND;
                    }

                    mProcStatesCache.put(uid, procState);
                    ArrayMap<IBinder, ArraySet<AppHintSession>> tokenMap = mActiveSessions.get(uid);
                    if (tokenMap == null) {
                        return;
                    }
                    if (shouldCleanup) {
                        final Message msg = mCleanUpHandler.obtainMessage(EVENT_CLEAN_UP_UID,
                                uid);
                        mCleanUpHandler.sendMessageDelayed(msg, CLEAN_UP_UID_DELAY_MILLIS);
                        Slog.d(TAG, "Sent cleanup message for uid " + uid);
                    }
                    boolean shouldAllowUpdate = isUidForeground(uid);
                    for (int i = tokenMap.size() - 1; i >= 0; i--) {
                        final ArraySet<AppHintSession> sessionSet = tokenMap.valueAt(i);
                        for (int j = sessionSet.size() - 1; j >= 0; j--) {
                            sessionSet.valueAt(j).updateHintAllowedByProcState(shouldAllowUpdate);
                        }
                    }
                }
            });
        }
    }

    /**
     * Creates a channel item in the channel map if one does not exist, then returns
     * the entry in the channel map.
     */
    public ChannelItem getOrCreateMappedChannelItem(int tgid, int uid, IBinder token) {
        synchronized (mChannelMapLock) {
            if (!mChannelMap.containsKey(uid)) {
                mChannelMap.put(uid, new TreeMap<Integer, ChannelItem>());
            }
            TreeMap<Integer, ChannelItem> map = mChannelMap.get(uid);
            if (!map.containsKey(tgid)) {
                ChannelItem item = new ChannelItem(tgid, uid, token);
                item.openChannel();
                map.put(tgid, item);
            }
            return map.get(tgid);
        }
    }

    /**
     * This removes an entry in the binder token callback map when a channel is closed,
     * and unregisters its callbacks.
     */
    public void removeChannelItem(Integer tgid, Integer uid) {
        synchronized (mChannelMapLock) {
            TreeMap<Integer, ChannelItem> map = mChannelMap.get(uid);
            if (map != null) {
                ChannelItem item = map.get(tgid);
                if (item != null) {
                    item.closeChannel();
                    map.remove(tgid);
                }
                if (map.isEmpty()) {
                    mChannelMap.remove(uid);
                }
            }
        }
    }

    /**
     * Manages the lifecycle of a single channel. This includes caching the channel descriptor,
     * receiving binder token death notifications, and handling cleanup on uid termination. There
     * can only be one ChannelItem per (tgid, uid) pair in mChannelMap, and channel creation happens
     * when a ChannelItem enters the map, while destruction happens when it leaves the map.
     */
    private class ChannelItem implements IBinder.DeathRecipient {
        @Override
        public void binderDied() {
            removeChannelItem(mTgid, mUid);
        }

        ChannelItem(int tgid, int uid, IBinder token) {
            this.mTgid = tgid;
            this.mUid = uid;
            this.mToken = token;
            this.mLinked = false;
            this.mConfig = null;
        }

        public void closeChannel() {
            if (mLinked) {
                mToken.unlinkToDeath(this, 0);
                mLinked = false;
            }
            if (mConfig != null) {
                try {
                    mPowerHal.closeSessionChannel(mTgid, mUid);
                } catch (DeadObjectException e) {
                    // If the remote end is dead, then we can assume the channel is closed.
                } catch (RemoteException e) {
                    throw new IllegalStateException("Failed to close session channel!", e);
                }
                mConfig = null;
            }
        }

        public void openChannel() {
            if (!mLinked) {
                try {
                    mToken.linkToDeath(this, 0);
                } catch (RemoteException e) {
                    throw new IllegalStateException("Client already dead", e);
                }
                mLinked = true;
            }
            if (mConfig == null) {
                try {
                    // This method uses PowerHAL directly through the SDK,
                    // to avoid needing to pass the ChannelConfig through JNI.
                    mConfig = mPowerHal.getSessionChannel(mTgid, mUid);
                } catch (RemoteException e) {
                    removeChannelItem(mTgid, mUid);
                    throw new IllegalStateException("Failed to create session channel!", e);
                }
            }
        }

        ChannelConfig getConfig() {
            return mConfig;
        }

        // To avoid accidental double-linking / unlinking
        boolean mLinked;
        final int mTgid;
        final int mUid;
        final IBinder mToken;
        ChannelConfig mConfig;
    }

    final class CleanUpHandler extends Handler {
        // status of processed tid used for caching
        private static final int TID_NOT_CHECKED = 0;
        private static final int TID_PASSED_CHECK = 1;
        private static final int TID_EXITED = 2;

        CleanUpHandler(Looper looper) {
            super(looper);
        }

        @Override
        public void handleMessage(Message msg) {
            if (msg.what == EVENT_CLEAN_UP_UID) {
                if (hasEqualMessages(msg.what, msg.obj)) {
                    removeEqualMessages(msg.what, msg.obj);
                    final Message newMsg = obtainMessage(msg.what, msg.obj);
                    sendMessageDelayed(newMsg, CLEAN_UP_UID_DELAY_MILLIS);
                    Slog.d(TAG, "Duplicate messages for " + msg.obj);
                    return;
                }
                Slog.d(TAG, "Starts cleaning for " + msg.obj);
                final int uid = (int) msg.obj;
                boolean isForeground = mUidObserver.isUidForeground(uid);
                // store all sessions in a list and release the global lock
                // we don't need to worry about stale data or racing as the session is synchronized
                // itself and will perform its own closed status check in setThreads call
                final List<AppHintSession> sessions;
                synchronized (mLock) {
                    final ArrayMap<IBinder, ArraySet<AppHintSession>> tokenMap =
                            mActiveSessions.get(uid);
                    if (tokenMap == null || tokenMap.isEmpty()) {
                        return;
                    }
                    sessions = new ArrayList<>(tokenMap.size());
                    for (int i = tokenMap.size() - 1; i >= 0; i--) {
                        final ArraySet<AppHintSession> set = tokenMap.valueAt(i);
                        for (int j = set.size() - 1; j >= 0; j--) {
                            sessions.add(set.valueAt(j));
                        }
                    }
                }
                final long[] durationList = new long[sessions.size()];
                final int[] invalidTidCntList = new int[sessions.size()];
                final SparseIntArray checkedTids = new SparseIntArray();
                int[] totalTidCnt = new int[1];
                for (int i = sessions.size() - 1; i >= 0; i--) {
                    final AppHintSession session = sessions.get(i);
                    final long start = System.nanoTime();
                    try {
                        final int invalidCnt = cleanUpSession(session, checkedTids, totalTidCnt);
                        final long elapsed = System.nanoTime() - start;
                        invalidTidCntList[i] = invalidCnt;
                        durationList[i] = elapsed;
                    } catch (Exception e) {
                        Slog.e(TAG, "Failed to clean up session " + session.mHalSessionPtr
                                + " for UID " + session.mUid);
                    }
                }
                logCleanUpMetrics(uid, invalidTidCntList, durationList, sessions.size(),
                        totalTidCnt[0], isForeground);
            }
        }

        private void logCleanUpMetrics(int uid, int[] count, long[] durationNsList, int sessionCnt,
                int totalTidCnt, boolean isForeground) {
            int maxInvalidTidCnt = Integer.MIN_VALUE;
            int totalInvalidTidCnt = 0;
            for (int i = 0; i < count.length; i++) {
                totalInvalidTidCnt += count[i];
                maxInvalidTidCnt = Math.max(maxInvalidTidCnt, count[i]);
            }
            if (DEBUG || totalInvalidTidCnt > 0) {
                Arrays.sort(durationNsList);
                long totalDurationNs = 0;
                for (int i = 0; i < durationNsList.length; i++) {
                    totalDurationNs += durationNsList[i];
                }
                int totalDurationUs = (int) TimeUnit.NANOSECONDS.toMicros(totalDurationNs);
                int maxDurationUs = (int) TimeUnit.NANOSECONDS.toMicros(
                        durationNsList[durationNsList.length - 1]);
                int minDurationUs = (int) TimeUnit.NANOSECONDS.toMicros(durationNsList[0]);
                int avgDurationUs = (int) TimeUnit.NANOSECONDS.toMicros(
                        totalDurationNs / durationNsList.length);
                int th90DurationUs = (int) TimeUnit.NANOSECONDS.toMicros(
                        durationNsList[(int) (durationNsList.length * 0.9)]);
                FrameworkStatsLog.write(FrameworkStatsLog.ADPF_HINT_SESSION_TID_CLEANUP, uid,
                        totalDurationUs, maxDurationUs, totalTidCnt, totalInvalidTidCnt,
                        maxInvalidTidCnt, sessionCnt, isForeground);
                Slog.w(TAG,
                        "Invalid tid found for UID" + uid + " in " + totalDurationUs + "us:\n\t"
                                + "count("
                                + " session: " + sessionCnt
                                + " totalTid: " + totalTidCnt
                                + " maxInvalidTid: " + maxInvalidTidCnt
                                + " totalInvalidTid: " + totalInvalidTidCnt + ")\n\t"
                                + "time per session("
                                + " min: " + minDurationUs + "us"
                                + " max: " + maxDurationUs + "us"
                                + " avg: " + avgDurationUs + "us"
                                + " 90%: " + th90DurationUs + "us" + ")\n\t"
                                + "isForeground: " + isForeground);
            }
        }

        // This will check if each TID currently linked to the session still exists. If it's
        // previously registered as not an isolated process, then it will run tkill(pid, tid, 0) to
        // verify that it's still running under the same pid. Otherwise, it will run
        // kill(tid, 0) to only check if it exists. The result will be cached in checkedTids
        // map with tid as the key and checked status as value.
        public int cleanUpSession(AppHintSession session, SparseIntArray checkedTids, int[] total) {
            if (session.isClosed() || session.isForcePaused()) {
                return 0;
            }
            final int pid = session.mPid;
            final int[] tids = session.getTidsInternal();
            if (total != null && total.length == 1) {
                total[0] += tids.length;
            }
            final IntArray filtered = new IntArray(tids.length);
            for (int i = 0; i < tids.length; i++) {
                int tid = tids[i];
                if (checkedTids.get(tid, 0) != TID_NOT_CHECKED) {
                    if (checkedTids.get(tid) == TID_PASSED_CHECK) {
                        filtered.add(tid);
                    }
                    continue;
                }
                // if it was registered as a non-isolated then we perform more restricted check
                final boolean isNotIsolated;
                synchronized (mNonIsolatedTidsLock) {
                    isNotIsolated = mNonIsolatedTids.containsKey(tid);
                }
                try {
                    if (isNotIsolated) {
                        Process.checkTid(pid, tid);
                    } else {
                        Process.checkPid(tid);
                    }
                    checkedTids.put(tid, TID_PASSED_CHECK);
                    filtered.add(tid);
                } catch (NoSuchElementException e) {
                    checkedTids.put(tid, TID_EXITED);
                } catch (Exception e) {
                    Slog.w(TAG, "Unexpected exception when checking TID " + tid + " under PID "
                            + pid + "(isolated: " + !isNotIsolated + ")", e);
                    // if anything unexpected happens then we keep it, but don't store it as checked
                    filtered.add(tid);
                }
            }
            final int diff = tids.length - filtered.size();
            if (diff > 0) {
                synchronized (session) {
                    // in case thread list is updated during the cleanup then we skip updating
                    // the session but just return the number for reporting purpose
                    final int[] newTids = session.getTidsInternal();
                    if (newTids.length != tids.length) {
                        Slog.d(TAG, "Skipped cleaning up the session as new tids are added");
                        return diff;
                    }
                    Arrays.sort(newTids);
                    Arrays.sort(tids);
                    if (!Arrays.equals(newTids, tids)) {
                        Slog.d(TAG, "Skipped cleaning up the session as new tids are updated");
                        return diff;
                    }
                    Slog.d(TAG, "Cleaned up " + diff + " invalid tids for session "
                            + session.mHalSessionPtr + " with UID " + session.mUid + "\n\t"
                            + "before: " + Arrays.toString(tids) + "\n\t"
                            + "after: " + filtered);
                    final int[] filteredTids = filtered.toArray();
                    if (filteredTids.length == 0) {
                        session.mShouldForcePause = true;
                        if (session.mUpdateAllowedByProcState) {
                            session.pause();
                        }
                    } else {
                        session.setThreadsInternal(filteredTids, false);
                    }
                }
            }
            return diff;
        }
    }

    @VisibleForTesting
    IHintManager.Stub getBinderServiceInstance() {
        return mService;
    }

    @VisibleForTesting
    Boolean hasChannel(int tgid, int uid) {
        synchronized (mChannelMapLock) {
            TreeMap<Integer, ChannelItem> uidMap = mChannelMap.get(uid);
            if (uidMap != null) {
                ChannelItem item = uidMap.get(tgid);
                return item != null;
            }
            return false;
        }
    }

    // returns the first invalid tid or null if not found
    private Integer checkTidValid(int uid, int tgid, int[] tids, IntArray nonIsolated) {
        // Make sure all tids belongs to the same UID (including isolated UID),
        // tids can belong to different application processes.
        List<Integer> isolatedPids = null;
        for (int i = 0; i < tids.length; i++) {
            int tid = tids[i];
            final String[] procStatusKeys = new String[]{
                    "Uid:",
                    "Tgid:"
            };
            long[] output = new long[procStatusKeys.length];
            Process.readProcLines("/proc/" + tid + "/status", procStatusKeys, output);
            int uidOfThreadId = (int) output[0];
            int pidOfThreadId = (int) output[1];

            // use PID check for non-isolated processes
            if (nonIsolated != null && pidOfThreadId == tgid) {
                nonIsolated.add(tid);
                continue;
            }
            // use UID check for isolated processes.
            if (uidOfThreadId == uid) {
                continue;
            }
            // Only call into AM if the tid is either isolated or invalid
            if (isolatedPids == null) {
                // To avoid deadlock, do not call into AMS if the call is from system.
                if (UserHandle.getAppId(uid) == Process.SYSTEM_UID) {
                    return tid;
                }
                isolatedPids = mAmInternal.getIsolatedProcesses(uid);
                if (isolatedPids == null) {
                    return tid;
                }
            }
            if (isolatedPids.contains(pidOfThreadId)) {
                continue;
            }
            return tid;
        }
        return null;
    }

    private String formatTidCheckErrMsg(int callingUid, int[] tids, Integer invalidTid) {
        return "Tid" + invalidTid + " from list " + Arrays.toString(tids)
                + " doesn't belong to the calling application " + callingUid;
    }

    private boolean contains(final int[] array, final int target) {
        for (int element : array) {
            if (element == target) {
                return true;
            }
        }
        return false;
    }

    @VisibleForTesting
    final class BinderService extends IHintManager.Stub {
        @Override
        public IHintManager.SessionCreationReturn createHintSessionWithConfig(
                    @NonNull IBinder token, @SessionTag int tag,
                    SessionCreationConfig creationConfig, SessionConfig config) {
            if (!isHintSessionSupported()) {
                throw new UnsupportedOperationException("PowerHintSessions are not supported!");
            }

            java.util.Objects.requireNonNull(token);
            java.util.Objects.requireNonNull(creationConfig.tids);

            final int[] tids = creationConfig.tids;
            Preconditions.checkArgument(tids.length != 0, "tids should"
                    + " not be empty.");


            final int callingUid = Binder.getCallingUid();
            final int callingTgid = Process.getThreadGroupLeader(Binder.getCallingPid());
            final long identity = Binder.clearCallingIdentity();
            final long durationNanos = creationConfig.targetWorkDurationNanos;

            boolean isGraphicsPipeline = false;
            boolean isAutoTimed = false;
            if (creationConfig.modesToEnable != null) {
                for (int mode : creationConfig.modesToEnable) {
                    if (mode == SessionMode.GRAPHICS_PIPELINE) {
                        isGraphicsPipeline = true;
                    }
                    if (mode == SessionMode.AUTO_CPU || mode == SessionMode.AUTO_GPU) {
                        isAutoTimed = true;
                    }
                }
            }

            if (isAutoTimed) {
                Preconditions.checkArgument(isGraphicsPipeline,
                        "graphics pipeline mode not enabled for an automatically timed session");
            }

            try {
                final IntArray nonIsolated = new IntArray(tids.length);
                final Integer invalidTid = checkTidValid(callingUid, callingTgid, tids,
                        nonIsolated);
                if (invalidTid != null) {
                    final String errMsg = formatTidCheckErrMsg(callingUid, tids, invalidTid);
                    Slogf.w(TAG, errMsg);
                    throw new SecurityException(errMsg);
                }
                try {
                    for (int tid : tids) {
                        int policy = Process.getThreadScheduler(tid);
                        // If the thread is not using the default scheduling policy (SCHED_OTHER),
                        // we don't change it.
                        if (policy != Process.SCHED_OTHER) {
                            continue;
                        }
                        // set the SCHED_RESET_ON_FORK flag.
                        int prio = Process.getThreadPriority(tid);
                        Process.setThreadScheduler(tid, Process.SCHED_OTHER
                                | Process.SCHED_RESET_ON_FORK, 0);
                        Process.setThreadPriority(tid, prio);
                    }
                } catch (Exception e) {
                    Slog.e(TAG, "Failed to set SCHED_RESET_ON_FORK for tids "
                            + Arrays.toString(tids), e);
                }

                tag = updateSessionTag(tag, callingUid);

                config.id = -1;
                Long halSessionPtr = null;
                if (mConfigCreationSupport.get()) {
                    try {
                        halSessionPtr = mNativeWrapper.halCreateHintSessionWithConfig(
                                callingTgid, callingUid, tids, durationNanos, tag, config);
                    } catch (UnsupportedOperationException e) {
                        mConfigCreationSupport.set(false);
                    } catch (IllegalStateException e) {
                        Slog.e("createHintSessionWithConfig failed: ", e.getMessage());
                        throw new IllegalStateException(
                            "createHintSessionWithConfig failed: " + e.getMessage());
                    }
                }

                if (halSessionPtr == null) {
                    try {
                        halSessionPtr = mNativeWrapper.halCreateHintSession(callingTgid,
                                callingUid, tids, durationNanos);
                    } catch (UnsupportedOperationException e) {
                        Slog.w("createHintSession unsupported: ", e.getMessage());
                        throw new UnsupportedOperationException(
                            "createHintSession unsupported: " + e.getMessage());
                    } catch (IllegalStateException e) {
                        Slog.e("createHintSession failed: ", e.getMessage());
                        throw new IllegalStateException(
                            "createHintSession failed: " + e.getMessage());
                    }
                }
                synchronized (mNonIsolatedTidsLock) {
                    for (int i = nonIsolated.size() - 1; i >= 0; i--) {
                        mNonIsolatedTids.putIfAbsent(nonIsolated.get(i), new ArraySet<>());
                        mNonIsolatedTids.get(nonIsolated.get(i)).add(halSessionPtr);
                    }
                }
                AppHintSession hs = null;
                synchronized (mLock) {
                    Integer configId = null;
                    if (config.id != -1) {
                        configId = (int) config.id;
                    }
                    hs = new AppHintSession(callingUid, callingTgid, tag, tids,
                            token, halSessionPtr, durationNanos, configId);
                    ArrayMap<IBinder, ArraySet<AppHintSession>> tokenMap =
                            mActiveSessions.get(callingUid);
                    if (tokenMap == null) {
                        tokenMap = new ArrayMap<>(1);
                        mActiveSessions.put(callingUid, tokenMap);
                    }
                    ArraySet<AppHintSession> sessionSet = tokenMap.get(token);
                    if (sessionSet == null) {
                        sessionSet = new ArraySet<>(1);
                        tokenMap.put(token, sessionSet);
                    }
                    sessionSet.add(hs);
                    mUsesFmq = mUsesFmq || hasChannel(callingTgid, callingUid);
                }

                boolean powerEfficiency = false;
                boolean graphicsPipeline = false;
                if (hs != null) {
                    if (creationConfig.modesToEnable != null) {
                        for (int sessionMode : creationConfig.modesToEnable) {
                            if (sessionMode == SessionMode.POWER_EFFICIENCY) {
                                powerEfficiency = true;
                            }
                            if (sessionMode == SessionMode.GRAPHICS_PIPELINE) {
                                graphicsPipeline = true;
                            }
                            hs.setMode(sessionMode, true);
                        }
                    }

                    if (creationConfig.layerTokens != null
                            && creationConfig.layerTokens.length > 0) {
                        hs.associateToLayers(creationConfig.layerTokens);
                    }
                }

                final long sessionIdForTracing = config.id != -1 ? config.id : halSessionPtr;
                logPerformanceHintSessionAtom(
                        callingUid, sessionIdForTracing, durationNanos, tids,
                        tag, powerEfficiency, graphicsPipeline);


                synchronized (mSessionSnapshotMapLock) {
                    // Update session snapshot upon session creation
                    SparseArray<AppHintSessionSnapshot> snapshots =
                            mSessionSnapshotMap.get(callingUid);
                    if (snapshots == null) {
                        snapshots = new SparseArray<>();
                        mSessionSnapshotMap.put(callingUid, snapshots);
                    }

                    AppHintSessionSnapshot snapshot = snapshots.get(tag);
                    if (snapshot == null) {
                        snapshot = new AppHintSessionSnapshot();
                        snapshots.put(tag, snapshot);
                    }

                    snapshot.updateUponSessionCreation(tids.length, durationNanos);
                }

                IHintManager.SessionCreationReturn out = new IHintManager.SessionCreationReturn();
                // TODO(b/441120571): Check if the thread limit should be re-implemented or removed
                out.pipelineThreadLimitExceeded = false;
                out.tag = tag;
                out.session = hs;
                return out;
            } finally {
                Binder.restoreCallingIdentity(identity);
            }
        }

        @Override
        public @Nullable ChannelConfig getSessionChannel(IBinder token) {
            if (mPowerHalVersion < 5 || mFMQUsesIntegratedEventFlag) {
                return null;
            }
            java.util.Objects.requireNonNull(token);
            final int callingTgid = Process.getThreadGroupLeader(Binder.getCallingPid());
            final int callingUid = Binder.getCallingUid();
            ChannelItem item = getOrCreateMappedChannelItem(callingTgid, callingUid, token);
            // FMQ V1 requires a separate event flag to be passed, and the default no-op
            // implmenentation in PowerHAL does not return such a shared flag. This helps
            // avoid using the FMQ on a default impl that does not support it.
            if (item.getConfig().eventFlagDescriptor == null) {
                mFMQUsesIntegratedEventFlag = true;
                closeSessionChannel();
                return null;
            }
            return item.getConfig();
        };

        @Override
        public void closeSessionChannel() {
            if (mPowerHalVersion < 5) {
                return;
            }
            final int callingTgid = Process.getThreadGroupLeader(Binder.getCallingPid());
            final int callingUid = Binder.getCallingUid();
            removeChannelItem(callingTgid, callingUid);
        };

        public int getMaxGraphicsPipelineThreadsCount() {
            return MAX_GRAPHICS_PIPELINE_THREADS_COUNT;
        }

        @Override
        public void setHintSessionThreads(@NonNull IHintSession hintSession, @NonNull int[] tids) {
            AppHintSession appHintSession = (AppHintSession) hintSession;
            appHintSession.setThreads(tids);
        }

        @Override
        public int[] getHintSessionThreadIds(@NonNull IHintSession hintSession) {
            AppHintSession appHintSession = (AppHintSession) hintSession;
            return appHintSession.getThreadIds();
        }

        @Override
        public CpuHeadroomResult getCpuHeadroom(@NonNull CpuHeadroomParamsInternal params) {
            if (!mSupportInfo.headroom.isCpuSupported) {
                throw new UnsupportedOperationException();
            }
            checkCpuHeadroomParams(params);
            final int uid = Binder.getCallingUid();
            final int pid = Binder.getCallingPid();
            final CpuHeadroomParams halParams = new CpuHeadroomParams();
            halParams.tids = new int[]{pid};
            halParams.calculationType = params.calculationType;
            halParams.calculationWindowMillis = params.calculationWindowMillis;
            if (params.usesDeviceHeadroom) {
                halParams.tids = new int[]{};
            } else if (params.tids != null && params.tids.length > 0) {
                if (UserHandle.getAppId(uid) != Process.SYSTEM_UID && mCheckHeadroomTid) {
                    final int tgid = Process.getThreadGroupLeader(Binder.getCallingPid());
                    for (int tid : params.tids) {
                        if (Process.getThreadGroupLeader(tid) != tgid) {
                            logCpuHeadroomReported(
                                    /* cpuHeadroomParams */ params,
                                    /* status= */ CPU_HEADROOM_REPORTED__STATUS__INVALID_TID,
                                    /* isFromCache= */ false,
                                    /* value= */ -1);
                            throw new SecurityException("TID " + tid
                                    + " doesn't belong to the calling process with pid "
                                    + tgid);
                        }
                    }
                }
                if (mCheckHeadroomAffinity && params.tids.length > 1) {
                    checkThreadAffinityForTids(params);
                }
                halParams.tids = params.tids;
            }
            synchronized (mCpuHeadroomLock) {
                final CpuHeadroomResult res = mCpuHeadroomCache.get(halParams);
                if (res != null) {
                    logCpuHeadroomReported(
                            /* cpuHeadroomParams */ params,
                            /* status= */ CPU_HEADROOM_REPORTED__STATUS__SUCCESS,
                            /* isFromCache= */ true,
                            /* value= */ res.getGlobalHeadroom());
                    return res;
                }
            }
            final boolean shouldCheckUserModeCpuTime =
                    mEnforceCpuHeadroomUserModeCpuTimeCheck
                            || (UserHandle.getAppId(uid) != Process.SYSTEM_UID
                            && mContext.checkCallingPermission(
                            Manifest.permission.DEVICE_POWER)
                            == PackageManager.PERMISSION_DENIED);

            if (shouldCheckUserModeCpuTime) {
                synchronized (mCpuHeadroomLock) {
                    if (!checkPerUidUserModeCpuTimeElapsedLocked(uid)) {
                        logCpuHeadroomReported(
                                /* cpuHeadroomParams */ params,
                                /* status= */
                                CPU_HEADROOM_REPORTED__STATUS__INSUFFICIENT_USER_MODE_TIME,
                                /* isFromCache= */ false,
                                /* value= */ -1);
                        return null;
                    }
                }
            }
            // return from HAL directly
            try {
                final CpuHeadroomResult res = mPowerHal.getCpuHeadroom(halParams);
                if (res == null) {
                    logCpuHeadroomReported(
                            /* cpuHeadroomParams */ params,
                            /* status= */ CPU_HEADROOM_REPORTED__STATUS__HAL_ERROR,
                            /* isFromCache= */ false,
                            /* value= */ -1);
                    Slog.wtf(TAG, "CPU headroom from Power HAL is invalid");
                    return null;
                }
                synchronized (mCpuHeadroomLock) {
                    mCpuHeadroomCache.add(halParams, res);
                }
                if (shouldCheckUserModeCpuTime) {
                    synchronized (mCpuHeadroomLock) {
                        mUidToLastUserModeJiffies.put(uid, mLastCpuUserModeJiffies);
                    }
                }
                logCpuHeadroomReported(
                        /* cpuHeadroomParams */ params,
                        /* status= */ CPU_HEADROOM_REPORTED__STATUS__SUCCESS,
                        /* isFromCache= */ false,
                        /* value= */ res.getGlobalHeadroom());
                return res;
            } catch (RemoteException e) {
                logCpuHeadroomReported(
                        /* cpuHeadroomParams */ params,
                        /* status= */ CPU_HEADROOM_REPORTED__STATUS__HAL_ERROR,
                        /* isFromCache= */ false,
                        /* value= */ -1);
                Slog.e(TAG, "Failed to get CPU headroom from Power HAL", e);
                return null;
            }
        }

        private int convertCpuParamsCalculationTypeToEnum(int type) {
            return switch (type) {
                case CpuHeadroomParams.CalculationType.MIN ->
                        CPU_HEADROOM_REPORTED__TYPE__MIN;
                case CpuHeadroomParams.CalculationType.AVERAGE ->
                        CPU_HEADROOM_REPORTED__TYPE__AVERAGE;
                default -> CPU_HEADROOM_REPORTED__TYPE__UNKNOWN_CALCULATION_TYPE;
            };
        }

        private int convertGpuParamsCalculationTypeToEnum(int type) {
            return switch (type) {
                case GpuHeadroomParams.CalculationType.MIN ->
                        GPU_HEADROOM_REPORTED__TYPE__MIN;
                case GpuHeadroomParams.CalculationType.AVERAGE ->
                        GPU_HEADROOM_REPORTED__TYPE__AVERAGE;
                default -> GPU_HEADROOM_REPORTED__TYPE__UNKNOWN_CALCULATION_TYPE;
            };
        }

        private void logCpuHeadroomReported(
                CpuHeadroomParamsInternal params, int status, boolean isFromCache, float value) {
            if (params.tids == null || params.tids.length == 0) {
                return;
            }
            FrameworkStatsLog.write(FrameworkStatsLog.CPU_HEADROOM_REPORTED,
                    params.tids.length,
                    params.calculationWindowMillis,
                    convertCpuParamsCalculationTypeToEnum(params.calculationType),
                    status,
                    isFromCache,
                    /* write it as [0, 1] */ (value / 100));
        }

        private void checkThreadAffinityForTids(CpuHeadroomParamsInternal params) {
            long[] reference = null;
            int[] tids = params.tids;
            for (int tid : tids) {
                long[] affinity;
                try {
                    affinity = Process.getSchedAffinity(tid);
                } catch (Exception e) {
                    Slog.e(TAG, "Failed to get affinity " + tid, e);
                    throw new IllegalStateException("Could not check affinity for tid " + tid);
                }
                if (reference == null) {
                    reference = affinity;
                } else if (!Arrays.equals(reference, affinity)) {
                    logCpuHeadroomReported(
                            /* cpuHeadroomParams */ params,
                            CPU_HEADROOM_REPORTED__STATUS__INCONSISTENT_THREAD_CORE_AFFINITY,
                            /* isFromCache= */ false,
                            /* value= */ -1);
                    Slog.d(TAG, "Thread affinity is different: tid "
                            + tids[0] + "->" + Arrays.toString(reference) + ", tid "
                            + tid + "->" + Arrays.toString(affinity));
                    throw new IllegalStateException("Thread affinity is not the same for tids "
                            + Arrays.toString(tids));
                }
            }
        }

        // check if there has been sufficient user mode cpu time elapsed since last call
        // from the same uid
        @GuardedBy("mCpuHeadroomLock")
        private boolean checkPerUidUserModeCpuTimeElapsedLocked(int uid) {
            // skip checking proc stat if it's within mCheckHeadroomProcStatMinMillis
            if (System.currentTimeMillis() - mLastCpuUserModeTimeCheckedMillis
                    > mCheckHeadroomProcStatMinMillis) {
                try {
                    mLastCpuUserModeJiffies = getUserModeJiffies();
                } catch (Exception e) {
                    Slog.e(TAG, "Failed to get user mode CPU time", e);
                    return false;
                }
                mLastCpuUserModeTimeCheckedMillis = System.currentTimeMillis();
            }
            if (mUidToLastUserModeJiffies.containsKey(uid)) {
                long uidLastUserModeJiffies = mUidToLastUserModeJiffies.get(uid);
                if ((mLastCpuUserModeJiffies - uidLastUserModeJiffies) * mJiffyMillis
                        < mSupportInfo.headroom.cpuMinIntervalMillis) {
                    Slog.w(TAG, "UID " + uid + " is requesting CPU headroom too soon");
                    Slog.d(TAG, "UID " + uid + " last request at "
                            + uidLastUserModeJiffies * mJiffyMillis
                            + "ms with device currently at "
                            + mLastCpuUserModeJiffies * mJiffyMillis
                            + "ms, the interval: "
                            + (mLastCpuUserModeJiffies - uidLastUserModeJiffies)
                            * mJiffyMillis + "ms is less than require minimum interval "
                            + mSupportInfo.headroom.cpuMinIntervalMillis + "ms");
                    return false;
                }
            }
            return true;
        }

        private void checkCpuHeadroomParams(CpuHeadroomParamsInternal params) {
            boolean calculationTypeMatched = false;
            try {
                for (final Field field :
                        CpuHeadroomParams.CalculationType.class.getDeclaredFields()) {
                    if (field.getType() == byte.class) {
                        byte value = field.getByte(null);
                        if (value == params.calculationType) {
                            calculationTypeMatched = true;
                            break;
                        }
                    }
                }
            } catch (IllegalAccessException e) {
                Slog.wtf(TAG, "Checking the calculation type was unexpectedly not allowed");
            }
            if (!calculationTypeMatched) {
                throw new IllegalArgumentException(
                        "Unknown CPU headroom calculation type " + (int) params.calculationType);
            }
            if (params.calculationWindowMillis < mSupportInfo.headroom.cpuMinCalculationWindowMillis
                    || params.calculationWindowMillis
                    > mSupportInfo.headroom.cpuMaxCalculationWindowMillis) {
                throw new IllegalArgumentException(
                        "Invalid CPU headroom calculation window, expected ["
                                + mSupportInfo.headroom.cpuMinCalculationWindowMillis
                                + ", "
                                + mSupportInfo.headroom.cpuMaxCalculationWindowMillis
                                + "] but got "
                                + params.calculationWindowMillis);
            }
            if (!params.usesDeviceHeadroom) {
                if (params.tids != null && params.tids.length > mCpuHeadroomMaxTidCnt) {
                    throw new IllegalArgumentException(
                            "More than " + mCpuHeadroomMaxTidCnt + " TIDs requested: "
                                    + params.tids.length);
                }
            }
        }

        @Override
        public GpuHeadroomResult getGpuHeadroom(@NonNull GpuHeadroomParamsInternal params) {
            if (!mSupportInfo.headroom.isGpuSupported) {
                throw new UnsupportedOperationException();
            }
            checkGpuHeadroomParams(params);
            final GpuHeadroomParams halParams = new GpuHeadroomParams();
            halParams.calculationType = params.calculationType;
            halParams.calculationWindowMillis = params.calculationWindowMillis;
            synchronized (mGpuHeadroomLock) {
                final GpuHeadroomResult res = mGpuHeadroomCache.get(halParams);
                if (res != null) {
                    logGpuHeadroomReported(
                            /* gpuHeadroomParams */ params,
                            /* status= */ GPU_HEADROOM_REPORTED__STATUS__SUCCESS,
                            /* isFromCache= */ true,
                            /* value= */ res.getGlobalHeadroom());
                    return res;
                }
            }
            // return from HAL directly
            try {
                final GpuHeadroomResult res = mPowerHal.getGpuHeadroom(halParams);
                if (res == null) {
                    logGpuHeadroomReported(
                            /* gpuHeadroomParams */ params,
                            /* status= */ GPU_HEADROOM_REPORTED__STATUS__HAL_ERROR,
                            /* isFromCache= */ false,
                            /* value= */ -1);
                    Slog.wtf(TAG, "GPU headroom from Power HAL is invalid");
                    return null;
                }
                synchronized (mGpuHeadroomLock) {
                    mGpuHeadroomCache.add(halParams, res);
                }
                logGpuHeadroomReported(
                        /* gpuHeadRoomParams */ params,
                        /* status= */ GPU_HEADROOM_REPORTED__STATUS__SUCCESS,
                        /* isFromCache= */ false,
                        /* value= */ res.getGlobalHeadroom());
                return res;
            } catch (RemoteException e) {
                logGpuHeadroomReported(
                        /* gpuHeadRoomParams */ params,
                        /* status= */ GPU_HEADROOM_REPORTED__STATUS__HAL_ERROR,
                        /* isFromCache= */ false,
                        /* value= */ -1);
                Slog.e(TAG, "Failed to get GPU headroom from Power HAL", e);
                return null;
            }
        }

        private void logGpuHeadroomReported(
                GpuHeadroomParamsInternal params, int status, boolean isFromCache, float value) {
            FrameworkStatsLog.write(FrameworkStatsLog.GPU_HEADROOM_REPORTED,
                    params.calculationWindowMillis,
                    convertGpuParamsCalculationTypeToEnum(params.calculationType),
                    isFromCache,
                    status,
                    /* write it as [0, 1] */ (value / 100));
        }

        private void checkGpuHeadroomParams(GpuHeadroomParamsInternal params) {
            boolean calculationTypeMatched = false;
            try {
                for (final Field field :
                        GpuHeadroomParams.CalculationType.class.getDeclaredFields()) {
                    if (field.getType() == byte.class) {
                        byte value = field.getByte(null);
                        if (value == params.calculationType) {
                            calculationTypeMatched = true;
                            break;
                        }
                    }
                }
            } catch (IllegalAccessException e) {
                Slog.wtf(TAG, "Checking the calculation type was unexpectedly not allowed");
            }
            if (!calculationTypeMatched) {
                throw new IllegalArgumentException(
                        "Unknown GPU headroom calculation type " + (int) params.calculationType);
            }
            if (params.calculationWindowMillis < mSupportInfo.headroom.gpuMinCalculationWindowMillis
                    || params.calculationWindowMillis
                    > mSupportInfo.headroom.gpuMaxCalculationWindowMillis) {
                throw new IllegalArgumentException(
                        "Invalid GPU headroom calculation window, expected ["
                                + mSupportInfo.headroom.gpuMinCalculationWindowMillis + ", "
                                + mSupportInfo.headroom.gpuMaxCalculationWindowMillis + "] but got "
                                + params.calculationWindowMillis);
            }
        }

        @Override
        public long getCpuHeadroomMinIntervalMillis() {
            if (!mSupportInfo.headroom.isCpuSupported) {
                throw new UnsupportedOperationException();
            }
            return mSupportInfo.headroom.cpuMinIntervalMillis;
        }

        @Override
        public long getGpuHeadroomMinIntervalMillis() {
            if (!mSupportInfo.headroom.isGpuSupported) {
                throw new UnsupportedOperationException();
            }
            return mSupportInfo.headroom.gpuMinIntervalMillis;
        }

        @Override
        public void passSessionManagerBinder(IBinder sessionManager) {
            final int callingUid = Binder.getCallingUid();
            if (callingUid != Process.SYSTEM_UID && callingUid != Process.myUid()) {
                Slog.e(TAG,
                        "passSessionManagerBinder failed: calling UID " + callingUid
                                + " is not SYSTEM");
                return;
            }
            if (!isTimelineApiSupported()) {
                return;
            }
            if (sessionManager == null) {
                mSessionManager = null;
                return;
            }

            final ISessionManager manager = ISessionManager.Stub.asInterface(sessionManager);
            final IBinder sessionManagerBinder = sessionManager;
            try {
                sessionManagerBinder.linkToDeath(() -> {
                    if (mSessionManager != null
                            && mSessionManager.asBinder() == sessionManagerBinder) {
                        mSessionManager = null;
                    }
                }, 0);
            } catch (RemoteException e) {
                Slog.e(TAG, "Failed to linkToDeath on SessionManager", e);
                return;
            }
            mSessionManager = manager;

            // Resolve boot race: restore layer bindings for all early-started dynamic sessions
            drainPendingLayerTokens();
        }

        /**
         * Replays and clears any pending layer tokens buffered during early boot before
         * SurfaceFlinger's SessionManager registered. This is only called upon initial connection
         * or reconnect of SessionManager.
         */
        private void drainPendingLayerTokens() {
            List<AppHintSession> sessionsToBind = new ArrayList<>();
            synchronized (mLock) {
                // mActiveSessions map hierarchy: UID -> IBinder token -> Set of AppHintSessions
                for (int i = 0; i < mActiveSessions.size(); i++) {
                    ArrayMap<IBinder, ArraySet<AppHintSession>> tokenMap =
                            mActiveSessions.valueAt(i);
                    for (int j = 0; j < tokenMap.size(); j++) {
                        ArraySet<AppHintSession> sessions = tokenMap.valueAt(j);
                        for (AppHintSession session : sessions) {
                            if (session.hasLayerTokens()) {
                                sessionsToBind.add(session);
                            }
                        }
                    }
                }
            }
            for (AppHintSession session : sessionsToBind) {
                session.drainPendingLayerTokens();
            }
        }

        @Override
        public IHintManager.HintManagerClientData
                registerClient(@NonNull IHintManager.IHintManagerClient clientBinder) {
            return getClientData();
        }

        @Override
        public IHintManager.HintManagerClientData getClientData() {
            IHintManager.HintManagerClientData out = new IHintManager.HintManagerClientData();
            out.preferredRateNanos = mHintSessionPreferredRate;
            out.maxGraphicsPipelineThreads = getMaxGraphicsPipelineThreadsCount();
            out.maxCpuHeadroomThreads = DEFAULT_MAX_CPU_HEADROOM_THREADS_COUNT;
            out.powerHalVersion = mPowerHalVersion;
            out.supportInfo = mSupportInfo;
            return out;
        }

        @Override
        public void dump(FileDescriptor fd, PrintWriter pw, String[] args) {
            if (!DumpUtils.checkDumpPermission(getContext(), TAG, pw)) {
                return;
            }
            pw.println("HintSessionPreferredRate: " + mHintSessionPreferredRate);
            pw.println("MaxGraphicsPipelineThreadsCount: " + MAX_GRAPHICS_PIPELINE_THREADS_COUNT);
            pw.println("Hint Session Support: " + isHintSessionSupported());
            pw.println("Active Sessions:");
            synchronized (mLock) {
                for (int i = 0; i < mActiveSessions.size(); i++) {
                    pw.println("Uid " + mActiveSessions.keyAt(i).toString() + ":");
                    ArrayMap<IBinder, ArraySet<AppHintSession>> tokenMap =
                            mActiveSessions.valueAt(i);
                    for (int j = 0; j < tokenMap.size(); j++) {
                        ArraySet<AppHintSession> sessionSet = tokenMap.valueAt(j);
                        for (int k = 0; k < sessionSet.size(); ++k) {
                            pw.println("  Session:");
                            sessionSet.valueAt(k).dump(pw, "    ");
                        }
                    }
                }
            }
            pw.println("CPU Headroom Supported: " + mSupportInfo.headroom.isCpuSupported);
            if (mSupportInfo.headroom.isCpuSupported) {
                pw.println("CPU Headroom Interval: " + mSupportInfo.headroom.cpuMinIntervalMillis);
                pw.println("CPU Headroom TID Max Count: " + mCpuHeadroomMaxTidCnt);
                pw.println("CPU Headroom TID Max Count From HAL: "
                        + mSupportInfo.headroom.cpuMaxTidCount);
                pw.println("CPU Headroom Calculation Window Range: ["
                        + mSupportInfo.headroom.cpuMinCalculationWindowMillis + ", "
                        + mSupportInfo.headroom.cpuMaxCalculationWindowMillis + "]");
                try {
                    CpuHeadroomParamsInternal params = new CpuHeadroomParamsInternal();
                    params.usesDeviceHeadroom = true;
                    CpuHeadroomResult ret = getCpuHeadroom(params);
                    pw.println("CPU Headroom parameters: " + params.toString());
                    pw.println("CPU headroom: " + (ret == null ? "N/A" : ret.getGlobalHeadroom()));
                } catch (Exception e) {
                    Slog.d(TAG, "Failed to dump CPU headroom", e);
                    pw.println("CPU headroom: N/A");
                }
            }
            pw.println("GPU Headroom Supported: " + mSupportInfo.headroom.isGpuSupported);
            if (mSupportInfo.headroom.isGpuSupported) {
                pw.println("GPU Headroom Interval: " + mSupportInfo.headroom.gpuMinIntervalMillis);
                pw.println("GPU Headroom Calculation Window Range: ["
                        + mSupportInfo.headroom.gpuMinCalculationWindowMillis + ", "
                        + mSupportInfo.headroom.gpuMaxCalculationWindowMillis + "]");
                try {
                    GpuHeadroomParamsInternal params = new GpuHeadroomParamsInternal();
                    GpuHeadroomResult ret = getGpuHeadroom(params);
                    pw.println("GPU Headroom parameters: " + params.toString());
                    pw.println("GPU headroom: " + (ret == null ? "N/A" : ret.getGlobalHeadroom()));
                } catch (Exception e) {
                    Slog.d(TAG, "Failed to dump GPU headroom", e);
                    pw.println("GPU headroom: N/A");
                }
            }
        }

        private long getUserModeJiffies() throws IOException {
            String filePath =
                    mProcStatFilePathOverride == null ? "/proc/stat" : mProcStatFilePathOverride;
            try (BufferedReader reader = new BufferedReader(new FileReader(filePath))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    Matcher matcher = PROC_STAT_CPU_TIME_TOTAL_PATTERN.matcher(line.trim());
                    if (matcher.find()) {
                        long userJiffies = Long.parseLong(matcher.group("user"));
                        long niceJiffies = Long.parseLong(matcher.group("nice"));
                        Slog.d(TAG,
                                "user: " + userJiffies + " nice: " + niceJiffies
                                        + " total " + (userJiffies + niceJiffies));
                        reader.close();
                        return userJiffies + niceJiffies;
                    }
                }
            }
            throw new IllegalStateException("Can't find cpu line in " + filePath);
        }

        private void logPerformanceHintSessionAtom(int uid, long sessionId,
                long targetDuration, int[] tids, @SessionTag int sessionTag,
                boolean powerEfficiency, boolean graphicsPipeline) {
            FrameworkStatsLog.write(FrameworkStatsLog.PERFORMANCE_HINT_SESSION_REPORTED, uid,
                    sessionId, targetDuration, tids.length, sessionTag,
                    powerEfficiency, graphicsPipeline, false /* is_audio_performance */);
        }

        private @SessionTag int updateSessionTag(@SessionTag int incomingTag, int callingUid) {
            if (isUidSysui(callingUid) || isUidLauncher(callingUid)) {
                return SessionTag.SYSUI;
            }

            if (incomingTag != SessionTag.APP) {
                return incomingTag;
            }

            return switch (getUidApplicationCategory(callingUid)) {
                case ApplicationInfo.CATEGORY_GAME -> SessionTag.GAME;
                case ApplicationInfo.CATEGORY_UNDEFINED ->
                    // We use CATEGORY_UNDEFINED to filter the case when
                    // PackageManager.NameNotFoundException is caught,
                    // which should not happen.
                    SessionTag.APP;
                default -> SessionTag.APP;
            };
        }

        private boolean isUidSysui(int uid) {
            return mSysuiUid != Process.INVALID_UID && mSysuiUid == uid;
        }

        private boolean isUidLauncher(int uid) {
            RoleManager roleManager = Objects.requireNonNull(
                    mContext.getSystemService(RoleManager.class));

            List<String> packages = roleManager.getRoleHolders(RoleManager.ROLE_HOME);
            if (packages.size() != 1) {
                Slog.w(TAG, "Unexpected number of role holders for ROLE_HOME.");
                return false;
            }

            int launcherUid;
            try {
                launcherUid = mPackageManager.getPackageUid(packages.getFirst(),
                        PackageManager.MATCH_DEFAULT_ONLY);
            } catch (PackageManager.NameNotFoundException exception) {
                return false;
            }

            return uid == launcherUid;
        }

        private int getUidApplicationCategory(int uid) {
            try {
                final String packageName = mPackageManager.getNameForUid(uid);
                final ApplicationInfo applicationInfo =
                        mPackageManager.getApplicationInfo(packageName, PackageManager.MATCH_ALL);
                return applicationInfo.category;
            } catch (PackageManager.NameNotFoundException e) {
                return ApplicationInfo.CATEGORY_UNDEFINED;
            }
        }
    }

    @VisibleForTesting
    final class AppHintSession extends IHintSession.Stub implements IBinder.DeathRecipient {
        protected final int mUid;
        protected final int mPid;
        protected final int mTag;
        protected int[] mThreadIds;
        protected final IBinder mToken;
        protected long mHalSessionPtr;
        protected long mTargetDurationNanos;
        protected boolean mUpdateAllowedByProcState;
        protected int[] mNewThreadIds;
        protected boolean mPowerEfficient;
        protected boolean mGraphicsPipeline;
        protected boolean mHasBeenPowerEfficient;
        protected boolean mHasBeenGraphicsPipeline;
        protected boolean mShouldForcePause;
        protected Integer mSessionId;
        protected boolean mTrackedBySF;
        protected volatile IBinder[] mLayerTokens = null;

        public boolean hasLayerTokens() {
            synchronized (this) {
                return mLayerTokens != null && mLayerTokens.length > 0;
            }
        }

        public void drainPendingLayerTokens() {
            final IBinder[] tokens;
            synchronized (this) {
                tokens = mLayerTokens;
                mLayerTokens = null;
            }
            if (tokens != null) {
                associateToLayers(tokens);
            }
        }

        protected AppHintSession(
                int uid, int pid, int sessionTag, int[] threadIds, IBinder token,
                long halSessionPtr, long durationNanos, Integer sessionId) {
            mUid = uid;
            mPid = pid;
            mTag = sessionTag;
            mToken = token;
            mThreadIds = threadIds;
            mHalSessionPtr = halSessionPtr;
            mTargetDurationNanos = durationNanos;
            mUpdateAllowedByProcState = true;
            mPowerEfficient = false;
            mGraphicsPipeline = false;
            mHasBeenPowerEfficient = false;
            mHasBeenGraphicsPipeline = false;
            mShouldForcePause = false;
            mSessionId = sessionId;
            mTrackedBySF = false;
            final boolean allowed = mUidObserver.isUidForeground(mUid);
            updateHintAllowedByProcState(allowed);
            try {
                token.linkToDeath(this, 0);
            } catch (RemoteException e) {
                mNativeWrapper.halCloseHintSession(mHalSessionPtr);
                throw new IllegalStateException("Client already dead", e);
            }
        }

        @VisibleForTesting
        boolean updateHintAllowedByProcState(boolean allowed) {
            synchronized (this) {
                if (allowed && !mUpdateAllowedByProcState && !mShouldForcePause) {
                    resume();
                }
                if (!allowed && mUpdateAllowedByProcState) {
                    pause();
                }
                mUpdateAllowedByProcState = allowed;
                return mUpdateAllowedByProcState;
            }
        }

        boolean isHintAllowed() {
            return mHalSessionPtr != 0 && mUpdateAllowedByProcState && !mShouldForcePause;
        }

        @Override
        public void updateTargetWorkDuration(long targetDurationNanos) {
            synchronized (this) {
                if (!isHintAllowed()) {
                    return;
                }
                Preconditions.checkArgument(targetDurationNanos >= 0, "Expected"
                        + " the target duration to be greater than or equal to 0.");
                mNativeWrapper.halUpdateTargetWorkDuration(mHalSessionPtr, targetDurationNanos);
                mTargetDurationNanos = targetDurationNanos;
            }
            synchronized (mSessionSnapshotMapLock) {
                SparseArray<AppHintSessionSnapshot> sessionSnapshots =
                        mSessionSnapshotMap.get(mUid);
                if (sessionSnapshots == null) {
                    Slogf.w(TAG, "Session snapshot map is null for uid " + mUid);
                    return;
                }
                AppHintSessionSnapshot sessionSnapshot = sessionSnapshots.get(mTag);
                if (sessionSnapshot == null) {
                    Slogf.w(TAG, "Session snapshot is null for uid " + mUid + " and tag " + mTag);
                    return;
                }
                sessionSnapshot.updateTargetDurationNs(mTargetDurationNanos);
            }
        }

        @Override
        public void reportActualWorkDuration(long[] actualDurationNanos, long[] timeStampNanos) {
            synchronized (this) {
                if (!isHintAllowed()) {
                    return;
                }
                Preconditions.checkArgument(actualDurationNanos.length != 0, "the count"
                        + " of hint durations shouldn't be 0.");
                Preconditions.checkArgument(actualDurationNanos.length == timeStampNanos.length,
                        "The length of durations and timestamps should be the same.");
                for (int i = 0; i < actualDurationNanos.length; i++) {
                    if (actualDurationNanos[i] <= 0) {
                        throw new IllegalArgumentException(
                                String.format("durations[%d]=%d should be greater than 0",
                                        i, actualDurationNanos[i]));
                    }
                }
                mNativeWrapper.halReportActualWorkDuration(mHalSessionPtr, actualDurationNanos,
                        timeStampNanos);
            }
        }

        /** TODO: consider monitor session threads and close session if any thread is dead. */
        @Override
        public void close() {
            final ISessionManager manager;
            final Integer sessionId;
            synchronized (this) {
                mLayerTokens = null;
                if (mHalSessionPtr == 0) return;
                mNativeWrapper.halCloseHintSession(mHalSessionPtr);
                mHalSessionPtr = 0;
                try {
                    mToken.unlinkToDeath(this, 0);
                } catch (NoSuchElementException ignored) {
                    Slogf.d(TAG, "Death link does not exist for session with UID " + mUid);
                }
                if (mTrackedBySF) {
                    mTrackedBySF = false;
                    manager = mSessionManager;
                    sessionId = mSessionId;
                } else {
                    manager = null;
                    sessionId = null;
                }
            }
            if (manager != null && sessionId != null) {
                try {
                    manager.trackedSessionsDied(new int[]{sessionId});
                } catch (RemoteException e) {
                    Slog.e(TAG,
                            "Failed to communicate trackedSessionsDied to"
                                    + " SessionManager",
                            e);
                }
            }
            synchronized (mLock) {
                ArrayMap<IBinder, ArraySet<AppHintSession>> tokenMap = mActiveSessions.get(mUid);
                if (tokenMap == null) {
                    Slogf.w(TAG, "UID %d is not present in active session map", mUid);
                    return;
                }
                ArraySet<AppHintSession> sessionSet = tokenMap.get(mToken);
                if (sessionSet == null) {
                    Slogf.w(TAG, "Token %s is not present in token map", mToken.toString());
                    return;
                }
                sessionSet.remove(this);
                if (sessionSet.isEmpty()) tokenMap.remove(mToken);
                if (tokenMap.isEmpty()) mActiveSessions.remove(mUid);
            }
            synchronized (mSessionSnapshotMapLock) {
                SparseArray<AppHintSessionSnapshot> sessionSnapshots =
                        mSessionSnapshotMap.get(mUid);
                if (sessionSnapshots == null) {
                    Slogf.w(TAG, "Session snapshot map is null for uid " + mUid);
                    return;
                }
                AppHintSessionSnapshot sessionSnapshot = sessionSnapshots.get(mTag);
                if (sessionSnapshot == null) {
                    Slogf.w(TAG, "Session snapshot is null for uid " + mUid + " and tag " + mTag);
                    return;
                }
                sessionSnapshot.updateUponSessionClose();
            }

            synchronized (mNonIsolatedTidsLock) {
                final int[] tids = getTidsInternal();
                for (int tid : tids) {
                    if (mNonIsolatedTids.containsKey(tid)) {
                        mNonIsolatedTids.get(tid).remove(mHalSessionPtr);
                        if (mNonIsolatedTids.get(tid).isEmpty()) {
                            mNonIsolatedTids.remove(tid);
                        }
                    }
                }
            }
        }

        @Override
        public void sendHint(@PerformanceHintManager.Session.Hint int hint) {
            synchronized (this) {
                if (!isHintAllowed()) {
                    return;
                }
                Preconditions.checkArgument(hint >= 0, "the hint ID value should be"
                        + " greater than zero.");
                mNativeWrapper.halSendHint(mHalSessionPtr, hint);
            }
        }

        @Override
        public void associateToLayers(IBinder[] layerTokens) {
            if (!isTimelineApiSupported() || layerTokens == null) {
                return;
            }

            final ISessionManager manager;
            final int sessionId;
            final int uid;

            synchronized (this) {
                if (mHalSessionPtr == 0 || mSessionId == null) {
                    return;
                }
                mTrackedBySF = layerTokens.length > 0;
                if (mSessionManager == null) {
                    // Temporarily buffer layer tokens until SessionManager is passed during boot
                    mLayerTokens = layerTokens.length > 0 ? layerTokens : null;
                    return;
                }
                mLayerTokens = null;
                manager = mSessionManager;
                sessionId = mSessionId;
                uid = mUid;
            }

            try {
                manager.associateSessionToLayers(sessionId, uid, layerTokens);
            } catch (RemoteException e) {
                Slog.e(TAG, "Failed to associate session to layers", e);
            }
        }

        public void setThreads(@NonNull int[] tids) {
            setThreadsInternal(tids, true);
        }

        private void setThreadsInternal(int[] tids, boolean checkTid) {
            if (tids.length == 0) {
                throw new IllegalArgumentException("Thread id list can't be empty.");
            }

            final int callingUid = Binder.getCallingUid();

            synchronized (this) {
                if (mHalSessionPtr == 0) {
                    return;
                }
                if (!mUpdateAllowedByProcState) {
                    Slogf.v(TAG, "update hint not allowed, storing tids.");
                    mNewThreadIds = tids;
                    mShouldForcePause = false;
                    return;
                }
                if (checkTid) {
                    final int callingTgid = Process.getThreadGroupLeader(Binder.getCallingPid());
                    final IntArray nonIsolated = new IntArray();
                    final long identity = Binder.clearCallingIdentity();
                    try {
                        final Integer invalidTid = checkTidValid(callingUid, callingTgid, tids,
                                nonIsolated);
                        if (invalidTid != null) {
                            final String errMsg = formatTidCheckErrMsg(callingUid, tids,
                                    invalidTid);
                            Slogf.w(TAG, errMsg);
                            throw new SecurityException(errMsg);
                        }
                        try {
                            for (int tid : tids) {
                                int policy = Process.getThreadScheduler(tid);
                                // If the thread is not using
                                // the default scheduling policy (SCHED_OTHER), we don't change it.
                                if (policy != Process.SCHED_OTHER) {
                                    continue;
                                }
                                // set the SCHED_RESET_ON_FORK flag.
                                int prio = Process.getThreadPriority(tid);
                                Process.setThreadScheduler(tid, Process.SCHED_OTHER
                                        | Process.SCHED_RESET_ON_FORK, 0);
                                Process.setThreadPriority(tid, prio);
                            }
                        } catch (Exception e) {
                            Slog.e(TAG, "Failed to set SCHED_RESET_ON_FORK for tids "
                                    + Arrays.toString(tids), e);
                        }
                        synchronized (mNonIsolatedTidsLock) {
                            for (int i = nonIsolated.size() - 1; i >= 0; i--) {
                                mNonIsolatedTids.putIfAbsent(nonIsolated.get(i),
                                        new ArraySet<>());
                                mNonIsolatedTids.get(nonIsolated.get(i)).add(mHalSessionPtr);
                            }
                        }
                    } finally {
                        Binder.restoreCallingIdentity(identity);
                    }
                }
                mNativeWrapper.halSetThreads(mHalSessionPtr, tids);
                mThreadIds = tids;
                mNewThreadIds = null;
                // if the update is allowed but the session is force paused by tid clean up, then
                // it's waiting for this tid update to resume
                if (mShouldForcePause) {
                    resume();
                    mShouldForcePause = false;
                }
            }
            synchronized (mSessionSnapshotMapLock) {
                SparseArray<AppHintSessionSnapshot> sessionSnapshots =
                        mSessionSnapshotMap.get(mUid);
                if (sessionSnapshots == null) {
                    Slogf.w(TAG, "Session snapshot map is null for uid " + mUid);
                    return;
                }
                AppHintSessionSnapshot sessionSnapshot = sessionSnapshots.get(mTag);
                if (sessionSnapshot == null) {
                    Slogf.w(TAG, "Session snapshot is null for uid " + mUid + " and tag "
                            + mTag);
                    return;
                }
                sessionSnapshot.updateThreadCount(tids.length);
            }
        }

        public int[] getThreadIds() {
            synchronized (this) {
                return Arrays.copyOf(mThreadIds, mThreadIds.length);
            }
        }

        @VisibleForTesting
        int[] getTidsInternal() {
            synchronized (this) {
                return mNewThreadIds != null ? Arrays.copyOf(mNewThreadIds, mNewThreadIds.length)
                        : Arrays.copyOf(mThreadIds, mThreadIds.length);
            }
        }

        boolean isClosed() {
            synchronized (this) {
                return mHalSessionPtr == 0;
            }
        }

        boolean isForcePaused() {
            synchronized (this) {
                return mShouldForcePause;
            }
        }
        @Override
        public void setMode(int mode, boolean enabled) {
            synchronized (this) {
                if (!isHintAllowed()) {
                    return;
                }
                Preconditions.checkArgument(mode >= 0, "the mode Id value should be"
                        + " greater than zero.");
                if (mode == SessionMode.POWER_EFFICIENCY) {
                    mPowerEfficient = enabled;
                } else if (mode == SessionMode.GRAPHICS_PIPELINE) {
                    mGraphicsPipeline = enabled;
                }
                mNativeWrapper.halSetMode(mHalSessionPtr, mode, enabled);
            }
            if (enabled) {
                if (mode == SessionMode.POWER_EFFICIENCY) {
                    if (!mHasBeenPowerEfficient) {
                        mHasBeenPowerEfficient = true;
                        synchronized (mSessionSnapshotMapLock) {
                            SparseArray<AppHintSessionSnapshot> sessionSnapshots =
                                    mSessionSnapshotMap.get(mUid);
                            if (sessionSnapshots == null) {
                                Slogf.w(TAG, "Session snapshot map is null for uid " + mUid);
                                return;
                            }
                            AppHintSessionSnapshot sessionSnapshot = sessionSnapshots.get(mTag);
                            if (sessionSnapshot == null) {
                                Slogf.w(TAG, "Session snapshot is null for uid " + mUid
                                        + " and tag " + mTag);
                                return;
                            }
                            sessionSnapshot.logPowerEfficientSession();
                        }
                    }
                } else if (mode == SessionMode.GRAPHICS_PIPELINE) {
                    if (!mHasBeenGraphicsPipeline) {
                        mHasBeenGraphicsPipeline = true;
                        synchronized (mSessionSnapshotMapLock) {
                            SparseArray<AppHintSessionSnapshot> sessionSnapshots =
                                    mSessionSnapshotMap.get(mUid);
                            if (sessionSnapshots == null) {
                                Slogf.w(TAG, "Session snapshot map is null for uid " + mUid);
                                return;
                            }
                            AppHintSessionSnapshot sessionSnapshot = sessionSnapshots.get(mTag);
                            if (sessionSnapshot == null) {
                                Slogf.w(TAG, "Session snapshot is null for uid " + mUid
                                        + " and tag " + mTag);
                                return;
                            }
                            sessionSnapshot.logGraphicsPipelineSession();
                        }
                    }
                }
            }
        }

        @Override
        public void reportActualWorkDuration2(WorkDuration[] workDurations) {
            synchronized (this) {
                if (!isHintAllowed()) {
                    return;
                }
                Preconditions.checkArgument(workDurations.length != 0, "the count"
                        + " of work durations shouldn't be 0.");
                for (int i = 0; i < workDurations.length; i++) {
                    validateWorkDuration(workDurations[i]);
                }
                mNativeWrapper.halReportActualWorkDuration(mHalSessionPtr, workDurations);
            }
        }

        public boolean isPowerEfficient() {
            synchronized (this) {
                return mPowerEfficient;
            }
        }

        public boolean isGraphicsPipeline() {
            synchronized (this) {
                return mGraphicsPipeline;
            }
        }

        public int getUid() {
            return mUid;
        }

        public boolean isTrackedBySf() {
            synchronized (this) {
                return mTrackedBySF;
            }
        }

        public void setTrackedBySf(boolean tracked) {
            synchronized (this) {
                mTrackedBySF = tracked;
            }
        }


        public int getTag() {
            return mTag;
        }

        public Integer getSessionId() {
            return mSessionId;
        }

        public long getTargetDurationNs() {
            synchronized (this) {
                return mTargetDurationNanos;
            }
        }

        void validateWorkDuration(WorkDuration workDuration) {
            if (DEBUG) {
                Slogf.d(TAG, "WorkDuration("
                        + workDuration.durationNanos + ", "
                        + workDuration.workPeriodStartTimestampNanos + ", "
                        + workDuration.cpuDurationNanos + ", "
                        + workDuration.gpuDurationNanos + ")");
            }

            // Allow work period start timestamp to be zero in system server side because
            // legacy API call will use zero value. It can not be estimated with the timestamp
            // the sample is received because the samples could stack up.
            if (workDuration.durationNanos <= 0) {
                throw new IllegalArgumentException(
                    TextUtils.formatSimple("Actual total duration (%d) should be greater than 0",
                            workDuration.durationNanos));
            }
            if (workDuration.workPeriodStartTimestampNanos < 0) {
                throw new IllegalArgumentException(
                    TextUtils.formatSimple(
                            "Work period start timestamp (%d) should be greater than 0",
                            workDuration.workPeriodStartTimestampNanos));
            }
            if (workDuration.cpuDurationNanos < 0) {
                throw new IllegalArgumentException(
                    TextUtils.formatSimple(
                        "Actual CPU duration (%d) should be greater than or equal to 0",
                            workDuration.cpuDurationNanos));
            }
            if (workDuration.gpuDurationNanos < 0) {
                throw new IllegalArgumentException(
                    TextUtils.formatSimple(
                        "Actual GPU duration (%d) should greater than or equal to 0",
                            workDuration.gpuDurationNanos));
            }
            if (workDuration.cpuDurationNanos
                    + workDuration.gpuDurationNanos <= 0) {
                throw new IllegalArgumentException(
                    TextUtils.formatSimple(
                        "The actual CPU duration (%d) and the actual GPU duration (%d)"
                        + " should not both be 0", workDuration.cpuDurationNanos,
                        workDuration.gpuDurationNanos));
            }
        }

        private void pause() {
            synchronized (this) {
                if (mHalSessionPtr == 0) return;
                mNativeWrapper.halPauseHintSession(mHalSessionPtr);
            }
        }

        private void resume() {
            synchronized (this) {
                if (mHalSessionPtr == 0) return;
                mNativeWrapper.halResumeHintSession(mHalSessionPtr);
                if (mNewThreadIds != null) {
                    mNativeWrapper.halSetThreads(mHalSessionPtr, mNewThreadIds);
                    mThreadIds = mNewThreadIds;
                    mNewThreadIds = null;
                }
            }
        }

        private void dump(PrintWriter pw, String prefix) {
            synchronized (this) {
                pw.println(prefix + "PID: " + mPid);
                pw.println(prefix + "UID: " + mUid);
                pw.println(prefix + "TIDs: " + Arrays.toString(mThreadIds));
                pw.println(prefix + "Tag: " + mTag);
                pw.println(prefix + "TargetDurationNanos: " + mTargetDurationNanos);
                pw.println(prefix + "AllowedByProcState: " + mUpdateAllowedByProcState);
                pw.println(prefix + "ForcePaused: " + mShouldForcePause);
                pw.println(prefix + "PowerEfficient: " + (mPowerEfficient ? "true" : "false"));
                pw.println(prefix + "GraphicsPipeline: " + (mGraphicsPipeline ? "true" : "false"));
            }
        }

        @Override
        public void binderDied() {
            close();
        }

    }
}
