/*
 * Copyright (C) 2006 The Android Open Source Project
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

import static android.app.ActivityManagerInternal.OOM_ADJ_REASON_ACTIVITY;
import static android.app.ProcessMemoryState.HOSTING_COMPONENT_TYPE_FOREGROUND_SERVICE;

import static com.android.internal.util.Preconditions.checkArgument;
import static com.android.server.am.ActivityManagerDebugConfig.TAG_AM;
import static com.android.server.am.ActivityManagerDebugConfig.TAG_WITH_CLASS_NAME;
import static com.android.server.am.ActivityManagerService.MY_PID;
import static com.android.server.am.psc.Constants.INVALID_ADJ;

import static java.util.Objects.requireNonNull;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.app.ApplicationExitInfo.Reason;
import android.app.ApplicationExitInfo.SubReason;
import android.app.BackgroundStartPrivileges;
import android.app.IApplicationThread;
import android.app.ProcessMemoryState.HostingComponentType;
import android.content.ComponentName;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManagerInternal;
import android.content.pm.ProcessInfo;
import android.content.pm.VersionedPackage;
import android.content.res.CompatibilityInfo;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Process;
import android.os.RemoteException;
import android.os.SystemClock;
import android.os.Trace;
import android.os.UserHandle;
import android.server.ServerProtoEnums;
import android.system.OsConstants;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.util.DebugUtils;
import android.util.EventLog;
import android.util.IndentingPrintWriter;
import android.util.Slog;
import android.util.TimeUtils;
import android.util.proto.ProtoOutputStream;

import com.android.internal.annotations.CompositeRWLock;
import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.app.procstats.ProcessState;
import com.android.internal.app.procstats.ProcessStats;
import com.android.internal.os.Zygote;
import com.android.server.FgThread;
import com.android.server.am.psc.Constants.OomAdjust;
import com.android.server.am.psc.Constants.SchedGroup;
import com.android.server.am.psc.OomAdjuster;
import com.android.server.am.psc.OomAdjusterImpl.ProcessRecordNode;
import com.android.server.am.psc.ProcessRecordInternal;
import com.android.server.am.psc.ProcessServiceRecordInternal;
import com.android.server.wm.WindowProcessController;
import com.android.server.wm.WindowProcessListener;

import java.io.StringWriter;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

/**
 * Full information about a particular process that
 * is currently running.
 */
class ProcessRecord extends ProcessRecordInternal implements WindowProcessListener,
        ProcessServiceRecordInternal.Observer {
    static final String TAG = TAG_WITH_CLASS_NAME ? "ProcessRecord" : TAG_AM;

    final ActivityManagerService mService; // where we came from
    private final ActivityManagerGlobalLock mProcLock;

    // =========================================================
    // Basic info of the process, immutable or semi-immutable over
    // the lifecycle of the process
    // =========================================================
    volatile ApplicationInfo info; // all about the first app in the process
    final ProcessInfo processInfo; // if non-null, process-specific manifest info
    final boolean appZygote;    // true if this is forked from the app zygote
    final String sdkSandboxClientAppPackage; // if this is an sdk sandbox process, name of the
                                             // app package for which it is running
    final String sdkSandboxClientAppVolumeUuid; // uuid of the app for which the sandbox is running
    // Volatile to allow lock-free, safe reads by background crash-tracking threads
    // (e.g. AppExitInfoTracker) that do not hold the master lock during process teardown.
    private volatile int mHostingDefiningUid; // the defining UID from the HostingRecord
    // whether the hosting record says it is a native service
    private volatile boolean mHostingIsNativeService;

    int getHostingDefiningUid() {
        return mHostingDefiningUid;
    }

    boolean isHostingNativeService() {
        return mHostingIsNativeService;
    }

    /**
     * Overall state of process's uid.
     */
    @CompositeRWLock({"mService", "mProcLock"})
    private UidRecord mUidRecord;

    /**
     * List of packages running in the process.
     */
    private final PackageList mPkgList = new PackageList(this);

    /**
     * Additional packages we have a dependency on.
     */
    @CompositeRWLock({"mService", "mProcLock"})
    private ArraySet<String> mPkgDeps;

    /**
     * The process of this application; 0 if none.
     */
    @CompositeRWLock({"mService", "mProcLock"})
    int mPid;

    /**
     * The process ID which will be set when we're killing this process.
     */
    @GuardedBy("mService")
    private int mDyingPid;

    /**
     * The gids this process was launched with.
     */
    @GuardedBy("mService")
    private int[] mGids;

    /**
     * The ABI this process was launched with.
     */
    @GuardedBy("mService")
    private String mRequiredAbi;

    /**
     * The instruction set this process was launched with.
     */
    @GuardedBy("mService")
    private String mInstructionSet;

    /**
     * The actual proc...  may be null only if 'persistent' is true
     * (in which case we are in the process of launching the app).
     */
    @CompositeRWLock({"mService", "mProcLock"})
    private ApplicationThreadDeferred mThread;

    /**
     * Instance of {@link #mThread} that will always meet the {@code oneway}
     * contract, possibly by using {@link SameProcessApplicationThread}.
     */
    @CompositeRWLock({"mService", "mProcLock"})
    private IApplicationThread mOnewayThread;

    /**
     * Always keep this application running?
     */
    private volatile boolean mPersistent;

    /**
     * Caching of toShortString() result.
     * <p>Note: No lock here, it doesn't matter in case of race condition</p>
     */
    private String mShortStringName;

    /**
     * Caching of toString() result.
     * <p>Note: No lock here, it doesn't matter in case of race condition</p>
     */
    private String mStringName;

    /**
     * Process start is pending.
     */
    @GuardedBy("mService")
    private boolean mPendingStart;

    /**
     * Seq no. Indicating the latest process start associated with this process record.
     */
    @CompositeRWLock({"mService", "mProcLock"})
    private long mStartSeq;

    /**
     * Sequence id for identifying LRU update cycles.
     */
    @GuardedBy("mService")
    private int mLruSeq;

    /**
     * Params used in starting this process.
     */
    private volatile HostingRecord mHostingRecord;

    /**
     * Selinux info of this process.
     */
    private volatile String mSeInfo;

    /**
     * When the process is started. (before zygote fork)
     */
    private volatile long mStartUptime;

    /**
     * When the process is started. (before zygote fork)
     */
    private volatile long mStartElapsedTime;

    /**
     * When the process was sent the bindApplication request
     */
    private volatile long mBindApplicationTime;

    /**
     * This will be same as {@link #uid} usually except for some apps used during factory testing.
     */
    private volatile int mStartUid;

    /**
     * Indicates how the external storage was mounted for this process.
     */
    private volatile int mMountMode;

    /**
     * True if Android/obb and Android/data need to be bind mount.
     */
    private volatile boolean mBindMountPending;

    /**
     * True when proc was started in user unlocked state.
     */
    @GuardedBy("mProcLock")
    private boolean mUnlocked;

    /**
     * Last used compatibility mode.
     */
    @GuardedBy("mService")
    private CompatibilityInfo mCompat;

    /**
     * Set of disabled compat changes for the process (all others are enabled).
     */
    @GuardedBy("mService")
    private long[] mDisabledCompatChanges;

    /**
     * Set of enabled compat changes for the process (overrides).
     */
    @GuardedBy("mService")
    private long[] mEnabledCompatChanges;

    /**
     * Set of compat changes for the process that are intended to be logged to logcat.
     */
    @GuardedBy("mService")
    private long[] mLoggableCompatChanges;

    /**
     * Whether to log compat change checks to statsd.
     */
    @GuardedBy("mService")
    private boolean mLogChangeChecksToStatsD;

    /**
     * Who is watching for the death.
     */
    @GuardedBy("mService")
    private IBinder.DeathRecipient mDeathRecipient;

    /**
     * Set to currently active instrumentation running in process.
     */
    @CompositeRWLock({"mService", "mProcLock"})
    private ActiveInstrumentation mInstr;

    /**
     * The timestamp in uptime when this process was killed.
     */
    @CompositeRWLock({"mService", "mProcLock"})
    private long mKillTime;

    /**
     * Whether this process should be killed and removed from process list.
     * It is set when the package is force-stopped or the process has crashed too many times.
     */
    private volatile boolean mRemoved;

    /**
     * Was app launched for debugging?
     */
    @GuardedBy("mService")
    private boolean mDebugging;

    /**
     * Has process show wait for debugger dialog?
     */
    @GuardedBy("mProcLock")
    private boolean mWaitedForDebugger;

    /**
     * Set to true when process was launched with a wrapper attached.
     */
    @GuardedBy("mService")
    private boolean mUsingWrapper;

    /**
     * Arguments to pass to isolatedEntryPoint's main().
     */
    @GuardedBy("mService")
    private String[] mIsolatedEntryPointArgs;

    /**
     * Process is currently hosting a backup agent for backup or restore. Note that this is only set
     * when the process is put into restricted backup mode.
     */
    @GuardedBy("mService")
    private boolean mInFullBackup;

    /**
     * A set of tokens that currently contribute to this process being temporarily allowed
     * to start certain components (eg. activities or foreground services) even if it's not
     * in the foreground.
     */
    @GuardedBy("mBackgroundStartPrivileges")
    private final ArrayMap<Binder, BackgroundStartPrivileges> mBackgroundStartPrivileges =
            new ArrayMap<>();

    /**
     * The merged BackgroundStartPrivileges based on what's in {@link #mBackgroundStartPrivileges}.
     * This is lazily generated using {@link #getBackgroundStartPrivileges()}.
     */
    @Nullable
    @GuardedBy("mBackgroundStartPrivileges")
    private BackgroundStartPrivileges mBackgroundStartPrivilegesMerged =
            BackgroundStartPrivileges.NONE;

    /**
     * Whether we have told usage stats about it being an interaction.
     */
    @CompositeRWLock({"mService", "mProcLock"})
    private boolean mHasReportedInteraction;

    /**
     * When we became foreground for interaction purposes.
     */
    @CompositeRWLock({"mService", "mProcLock"})
    private long mFgInteractionTime;

    /**
     * The time we sent the last interaction event.
     */
    @CompositeRWLock({"mService", "mProcLock"})
    private long mInteractionEventTime;

    /**
     * When (uptime) the process last became unimportant.
     */
    @CompositeRWLock({"mService", "mProcLock"})
    private long mWhenUnimportant;

    /**
     * Controller for driving the process state on the window manager side.
     */
    private final WindowProcessController mWindowProcessController;

    /**
     * Profiling info of the process, such as PSS, cpu, etc.
     */
    final ProcessProfileRecord mProfile;

    /**
     * All about the services in this process.
     */
    final ProcessServiceRecord mServices;

    /**
     * All about the providers in this process.
     */
    final ProcessProviderRecord mProviders;

    /**
     * All about the receivers in this process.
     */
    final ProcessReceiverRecord mReceivers;

    /**
     * All about the error state(crash, ANR) in this process.
     */
    final ProcessErrorStateRecord mErrorState;

    /**
     * All about the state info of the optimizer when the process is cached.
     */
    final ProcessCachedOptimizerRecord mOptRecord;

    /**
     * The MemoryLimiter associated with this process.
     */
    @NonNull
    final MemoryLimiter.Limiter mMemoryLimiter;

    /**
     * The preceding instance of the process, which would exist when the previous process is killed
     * but not fully dead yet; in this case, the new instance of the process should be held until
     * this preceding instance is fully dead.
     */
    volatile ProcessRecord mPredecessor;

    /**
     * The succeeding instance of the process, which is going to be started after this process
     * is killed successfully.
     */
    volatile ProcessRecord mSuccessor;

    /**
     * The routine to start its successor process.
     *
     * <p>Note: It should be accessed from process start thread only.</p>
     */
    Runnable mSuccessorStartRunnable;

    /**
     * Whether or not the process group of this process has been created.
     */
    volatile boolean mProcessGroupCreated;

    /**
     * Whether or not we should skip the process group creation.
     */
    volatile boolean mSkipProcessGroupCreation;

    /** Whether the app was launched from a stopped state and is being unstopped. */
    @GuardedBy("mService")
    volatile boolean mWasForceStopped;

    /**
     * The last adjustment that was verified as actually being set.
     */
    @GuardedBy("mService")
    private @OomAdjust int mVerifiedAdj = INVALID_ADJ;

    /**
     * Last time the process state changed significantly enough to affect memory tracking
     * (i.e. changed memory buckets). Used for PSS scheduling. Measured in uptime.
     */
    @CompositeRWLock({"mService", "mProcLock"})
    private long mLastStateTime;

    /**
     * Last time the process state changed to any new value. Used for tracking time-in-state.
     * Measured in uptime. This is different from mLastStateTime because that one groups the
     * proc states in a certain way. This one tracks raw proc state changes.
     */
    @CompositeRWLock({"mService", "mProcLock"})
    private long mLastProcStateChangeTime;

    void setStartParams(int startUid, HostingRecord hostingRecord, String seInfo,
            long startUptime, long startElapsedTime) {
        this.mStartUid = startUid;
        setHostingRecord(hostingRecord);
        this.mSeInfo = seInfo;
        this.mStartUptime = startUptime;
        this.mStartElapsedTime = startElapsedTime;
    }

    @GuardedBy({"mService", "mProcLock"})
    void dump(@NonNull IndentingPrintWriter pw) {
        final long nowUptime = SystemClock.uptimeMillis();
        final long nowElapsedTime = SystemClock.elapsedRealtime();

        pw.print("user #"); pw.print(userId);
        pw.print(" uid="); pw.print(info.uid);
        if (uid != info.uid) {
            pw.print(" ISOLATED uid="); pw.print(uid);
        }
        pw.print(" gids={");
        if (mGids != null) {
            for (int gi = 0; gi < mGids.length; gi++) {
                if (gi != 0) pw.print(", ");
                pw.print(mGids[gi]);

            }
        }
        pw.println("}");

        if (processInfo != null) {
            pw.println("processInfo:");
            pw.increaseIndent();
            if (processInfo.deniedPermissions != null) {
                for (int i = 0; i < processInfo.deniedPermissions.size(); i++) {
                    pw.print("deny: ");
                    pw.println(processInfo.deniedPermissions.valueAt(i));
                }
            }
            if (processInfo.gwpAsanMode != ApplicationInfo.GWP_ASAN_DEFAULT) {
                pw.print("gwpAsanMode", processInfo.gwpAsanMode).println();
            }
            if (processInfo.memtagMode != ApplicationInfo.MEMTAG_DEFAULT) {
                pw.print("memtagMode", processInfo.memtagMode).println();
            }
            pw.decreaseIndent();
        }

        pw.print("mRequiredAbi", mRequiredAbi);
        pw.print("instructionSet", mInstructionSet).println();
        if (info.className != null) {
            pw.print("class", info.className).println();
        }
        if (info.manageSpaceActivityName != null) {
            pw.print("manageSpaceActivityName", info.manageSpaceActivityName).println();
        }

        pw.print("dir", info.sourceDir);
        pw.print("publicDir", info.publicSourceDir);
        pw.print("data", info.dataDir).println();
        mPkgList.dump(pw);
        if (mPkgDeps != null) {
            pw.print("packageDependencies={");
            for (int i = 0; i < mPkgDeps.size(); i++) {
                if (i > 0) pw.print(", ");
                pw.print(mPkgDeps.valueAt(i));
            }
            pw.println("}");
        }
        pw.print("compat", mCompat).println();
        if (mInstr != null) {
            pw.print("mInstr", mInstr).println();
        }
        pw.print("thread", mThread).println();
        pw.print("pid", mPid).println();
        pw.print("lastActivityTime=");
        TimeUtils.formatDuration(getLastActivityTime(), nowUptime, pw);
        pw.print(" startUpTime=");
        TimeUtils.formatDuration(mStartUptime, nowUptime, pw);
        pw.print(" startElapsedTime=");
        TimeUtils.formatDuration(mStartElapsedTime, nowElapsedTime, pw);
        pw.println();
        if (mPersistent || mRemoved) {
            pw.print("persistent", mPersistent);
            pw.print("removed", mRemoved).println();
        }
        if (mDebugging) {
            pw.print("mDebugging", mDebugging).println();
        }
        if (mPendingStart) {
            pw.print("pendingStart", mPendingStart).println();
        }
        pw.print("startSeq", mStartSeq);
        pw.print("lruSeq", mLruSeq).println();
        pw.print("mountMode",
                DebugUtils.valueToString(Zygote.class, "MOUNT_EXTERNAL_", mMountMode)).println();
        if (isKilled() || isKilledByAm() || getWaitingToKill() != null) {
            pw.print("killed", isKilled());
            pw.print("killedByAm", isKilledByAm());
            pw.print("waitingToKill", getWaitingToKill()).println();
        }
        if (getIsolatedEntryPoint() != null || mIsolatedEntryPointArgs != null) {
            pw.print("isolatedEntryPoint", getIsolatedEntryPoint()).println();
            pw.print("isolatedEntryPointArgs", Arrays.toString(mIsolatedEntryPointArgs)).println();
        }
        if (getSetProcState() > ActivityManager.PROCESS_STATE_SERVICE) {
            mProfile.dumpCputime(pw);
        }
        if (mProfile.hasPendingUiClean()) {
            pw.print("pendingUiClean", mProfile.hasPendingUiClean()).println();
        }
        mProfile.dumpPss(pw, nowUptime);
        if (mHasReportedInteraction || mFgInteractionTime != 0) {
            pw.print("reportedInteraction=");
            pw.print(mHasReportedInteraction);
            if (mInteractionEventTime != 0) {
                pw.print(" time=");
                TimeUtils.formatDuration(mInteractionEventTime, SystemClock.elapsedRealtime(), pw);
            }
            if (mFgInteractionTime != 0) {
                pw.print(" fgInteractionTime=");
                TimeUtils.formatDuration(mFgInteractionTime, SystemClock.elapsedRealtime(), pw);
            }
            pw.println();
        }
        super.dump(pw, nowUptime);
        if (getSetProcState() > ActivityManager.PROCESS_STATE_SERVICE) {
            pw.print("whenUnimportant=");
            TimeUtils.formatDuration(mWhenUnimportant - nowUptime, pw);
            pw.println();
        }
        mErrorState.dump(pw, nowUptime);
        mServices.dump(pw);
        mProviders.dump(pw, nowUptime);
        mReceivers.dump(pw, nowUptime);
        mOptRecord.dump(pw, nowUptime);
        mWindowProcessController.dump(pw);
    }

    ProcessRecord(ActivityManagerService service, ApplicationInfo info, String processName,
            int uid) {
        this(service, info, processName, uid, null, Process.INVALID_UID, null, false);
    }

    ProcessRecord(ActivityManagerService service, ApplicationInfo info, String processName,
            int uid, String sdkSandboxClientAppPackage, int definingUid,
            String definingProcessName) {
        this(service, info, processName, uid, sdkSandboxClientAppPackage, definingUid,
                definingProcessName, false);
    }

    ProcessRecord(ActivityManagerService service, ApplicationInfo info, String processName,
            int uid, String sdkSandboxClientAppPackage, int definingUid,
            String definingProcessName, boolean isNativeService) {
        super(processName, uid, service, service.mProcLock);
        mService = service;
        mProcLock = service.mProcLock;
        this.info = info;
        ProcessInfo procInfo = null;
        if (service.getPackageManagerInternal() != null) {
            if (definingUid > 0) {
                ArrayMap<String, ProcessInfo> processes =
                        service.getPackageManagerInternal().getProcessesForUid(definingUid);
                if (processes != null) procInfo = processes.get(definingProcessName);
            } else {
                ArrayMap<String, ProcessInfo> processes =
                        service.getPackageManagerInternal().getProcessesForUid(uid);
                if (processes != null) procInfo = processes.get(processName);
            }
            if (procInfo != null && procInfo.deniedPermissions == null
                    && procInfo.gwpAsanMode == ApplicationInfo.GWP_ASAN_DEFAULT
                    && procInfo.memtagMode == ApplicationInfo.MEMTAG_DEFAULT
                    && procInfo.nativeHeapZeroInitialized == ApplicationInfo.ZEROINIT_DEFAULT) {
                // If this process hasn't asked for permissions to be denied, or for a
                // non-default GwpAsan mode, or any other non-default setting, then we don't
                // care about it.
                procInfo = null;
            }
        }
        processInfo = procInfo;
        appZygote = (UserHandle.getAppId(uid) >= Process.FIRST_APP_ZYGOTE_ISOLATED_UID
                && UserHandle.getAppId(uid) <= Process.LAST_APP_ZYGOTE_ISOLATED_UID);
        mHostingDefiningUid = definingUid;
        mHostingIsNativeService = isNativeService;
        this.sdkSandboxClientAppPackage = sdkSandboxClientAppPackage;
        if (isSdkSandbox) {
            final ApplicationInfo clientInfo = getClientInfoForSdkSandbox();
            sdkSandboxClientAppVolumeUuid = clientInfo != null
                    ? clientInfo.volumeUuid : null;
        } else {
            sdkSandboxClientAppVolumeUuid = null;
        }
        mPersistent = false;
        mRemoved = false;
        mProfile = new ProcessProfileRecord(this);
        mServices = new ProcessServiceRecord(this);
        mProviders = new ProcessProviderRecord(this);
        mReceivers = new ProcessReceiverRecord(mService);
        mErrorState = new ProcessErrorStateRecord(this);
        mWindowProcessController = new WindowProcessController(
                mService.mActivityTaskManager, info, processName, uid, userId, this, this);

        mMemoryLimiter = mService.newMemoryLimiter(
                new MemoryLimiter.LimiterArgs(
                    getCgroupUid(),
                    getPackageName(),
                    getProcessName(),
                    new ManifestMemoryBudgets(getApplicationInfo(), processInfo)));

        mOptRecord = new ProcessCachedOptimizerRecord(this);
        final long now = SystemClock.uptimeMillis();
        mProfile.init(now);
        mOptRecord.init(now);
        mLastStateTime = now;
        mLastProcStateChangeTime = now;
        super.init(mWindowProcessController, mProfile);
        mPkgList.put(info.packageName, new ProcessStats.ProcessStateHolder(info.longVersionCode));
        updateProcessRecordNodes(this);
    }

    /**
     * Helper function to let test cases update the pointers.
     */
    @VisibleForTesting
    static void updateProcessRecordNodes(@NonNull ProcessRecord app) {
        for (int i = 0; i < app.mLinkedNodes.length; i++) {
            app.mLinkedNodes[i] = new ProcessRecordNode(app);
        }
    }

    /**
     * Perform cleanups if the process record is going to be discarded in an early
     * stage of the process lifecycle, specifically when the process has not even
     * attached itself to the system_server.
     */
    @GuardedBy("mService")
    void doEarlyCleanupIfNecessaryLocked() {
        if (getThread() == null) {
            // It's not even attached, make sure we unlink its process nodes.
            mService.mOomAdjuster.onProcessEndLocked(this);
        } else {
            // Let the binder died callback handle the cleanup.
        }
    }

    void resetCrashingOnRestart() {
        mErrorState.setCrashing(false);
    }

    @Override
    @GuardedBy(anyOf = {"mService", "mProcLock"})
    @Nullable
    public UidRecord getUidRecord() {
        return mUidRecord;
    }

    /**
     * Returns the UID to use for cgroup path resolution.
     * Under the isolated process accounting feature, this maps to the parent app's UID (info.uid)
     * for isolated processes, ensuring they share cgroup memory limits.
     */
    @Override
    public int getCgroupUid() {
        if (Flags.isolatedProcessAccounting()
                && Process.isIsolatedUid(uid)
                && info != null
                && info.uid >= Process.FIRST_APPLICATION_UID) {
            return info.uid;
        }
        return uid;
    }

    @GuardedBy({"mService", "mProcLock"})
    void setUidRecord(UidRecord uidRecord) {
        mUidRecord = uidRecord;
    }

    PackageList getPkgList() {
        return mPkgList;
    }

    @GuardedBy(anyOf = {"mService", "mProcLock"})
    ArraySet<String> getPkgDeps() {
        return mPkgDeps;
    }

    @GuardedBy({"mService", "mProcLock"})
    void setPkgDeps(ArraySet<String> pkgDeps) {
        mPkgDeps = pkgDeps;
    }

    @Override
    @GuardedBy(anyOf = {"mService", "mProcLock"})
    public int getPid() {
        return mPid;
    }

    @GuardedBy({"mService", "mProcLock"})
    void setPid(int pid) {
        // If the pid is changing and not the first time pid is being assigned, clear stopped state
        // So if the process record is re-used for a different pid, it wouldn't keep the state.
        if (pid != mPid && mPid != 0) {
            setWasForceStopped(false);
        }
        mPid = pid;
        mWindowProcessController.setPid(pid);
        mMemoryLimiter.setPid(getPid());
        mShortStringName = null;
        mStringName = null;
        synchronized (mProfile.mProfilerLock) {
            mProfile.setPid(pid);
        }
    }

    @GuardedBy(anyOf = {"mService", "mProcLock"})
    IApplicationThread getThread() {
        return mThread;
    }

    @Override
    @GuardedBy(anyOf = {"mService", "mProcLock"})
    public void setProcessStateToThread(int state) {
        if (mThread == null) {
            return;
        }

        try {
            mThread.setProcessState(state);
        } catch (RemoteException ignored) {
        }
    }

    @GuardedBy(anyOf = {"mService", "mProcLock"})
    IApplicationThread getOnewayThread() {
        return mOnewayThread;
    }


    @GuardedBy({"mService", "mProcLock"})
    public void makeActive(ApplicationThreadDeferred thread, ProcessStatsService tracker) {
        mProfile.onProcessActive(thread, tracker);
        mThread = thread;
        mService.mProcessStateController.setProcessRunning(this, true);
        if (mPid == Process.myPid()) {
            mOnewayThread = new SameProcessApplicationThread(mThread, FgThread.getHandler());
        } else {
            mOnewayThread = mThread;
        }
        mWindowProcessController.setThread(mThread);
        if (mWindowProcessController.useFifoUiScheduling()) {
            mService.mSpecifiedFifoProcesses.add(this);
        }
    }

    @GuardedBy({"mService", "mProcLock"})
    public void makeInactive(ProcessStatsService tracker) {
        mThread = null;
        mService.mProcessStateController.setProcessRunning(this, false);
        mOnewayThread = null;
        mWindowProcessController.setThread(null);
        if (mWindowProcessController.useFifoUiScheduling()) {
            mService.mSpecifiedFifoProcesses.remove(this);
        }
        mProfile.onProcessInactive(tracker);
    }

    @Override
    @GuardedBy(anyOf = {"mService", "mProcLock"})
    public boolean useFifoUiScheduling() {
        // TODO: b/439611239 - Migrate control of mAllowSpecifiedFifoScheduling to
        //  ProcessStateController.
        return mService.mUseFifoUiScheduling
                || (mService.mAllowSpecifiedFifoScheduling
                        && mWindowProcessController.useFifoUiScheduling());
    }

    @Override
    public void notifyTopProcChanged() {
        mWindowProcessController.onTopProcChanged();
    }

    @GuardedBy("mService")
    int getDyingPid() {
        return mDyingPid;
    }

    @GuardedBy("mService")
    void setDyingPid(int dyingPid) {
        mDyingPid = dyingPid;
    }

    @GuardedBy("mService")
    int[] getGids() {
        return mGids;
    }

    @GuardedBy("mService")
    void setGids(int[] gids) {
        mGids = gids;
    }

    @GuardedBy("mService")
    String getRequiredAbi() {
        return mRequiredAbi;
    }

    @GuardedBy("mService")
    void setRequiredAbi(String requiredAbi) {
        mRequiredAbi = requiredAbi;
    }

    @GuardedBy("mService")
    String getInstructionSet() {
        return mInstructionSet;
    }

    @GuardedBy("mService")
    void setInstructionSet(String instructionSet) {
        mInstructionSet = instructionSet;
    }

    void setPersistent(boolean persistent) {
        mPersistent = persistent;
        mWindowProcessController.setPersistent(persistent);
    }

    boolean isPersistent() {
        return mPersistent;
    }

    @GuardedBy("mService")
    boolean isPendingStart() {
        return mPendingStart;
    }

    @GuardedBy("mService")
    void setPendingStart(boolean pendingStart) {
        mPendingStart = pendingStart;
    }

    @GuardedBy("mService")
    boolean isThreadReady() {
        return mThread != null && !isPendingFinishAttach();
    }

    @GuardedBy(anyOf = {"mService", "mProcLock"})
    long getStartSeq() {
        return mStartSeq;
    }

    @GuardedBy({"mService", "mProcLock"})
    void setStartSeq(long startSeq) {
        mStartSeq = startSeq;
    }

    @GuardedBy("mService")
    int getLruSeq() {
        return mLruSeq;
    }

    @GuardedBy("mService")
    void setLruSeq(int lruSeq) {
        mLruSeq = lruSeq;
    }

    HostingRecord getHostingRecord() {
        return mHostingRecord;
    }
    /**
     * Updates the hosting record of this process.
     * Note: Calling this method with a {@code null} hosting record is intentionally used during
     * architectural teardown processes to explicitly strip and reset cached construction-time
     * metadata (such as defining UID).
     */
    void setHostingRecord(HostingRecord hostingRecord) {
        if (hostingRecord != null) {
            mHostingDefiningUid = hostingRecord.getDefiningUid();
            mHostingIsNativeService = hostingRecord.isNativeService();
        }
        mHostingRecord = hostingRecord;
    }

    String getSeInfo() {
        return mSeInfo;
    }

    void setSeInfo(String seInfo) {
        mSeInfo = seInfo;
    }

    long getStartUptime() {
        return mStartUptime;
    }

    /**
     * Same as {@link #getStartUptime()}.
     * @deprecated use {@link #getStartUptime()} instead for clarity.
     */
    @Deprecated
    long getStartTime() {
        return mStartUptime;
    }

    long getStartElapsedTime() {
        return mStartElapsedTime;
    }

    long getBindApplicationTime() {
        return mBindApplicationTime;
    }

    void setBindApplicationTime(long bindApplicationTime) {
        mBindApplicationTime = bindApplicationTime;
    }

    int getStartUid() {
        return mStartUid;
    }

    void setStartUid(int startUid) {
        mStartUid = startUid;
    }

    int getMountMode() {
        return mMountMode;
    }

    void setMountMode(int mountMode) {
        mMountMode = mountMode;
    }

    boolean isBindMountPending() {
        return mBindMountPending;
    }

    void setBindMountPending(boolean bindMountPending) {
        mBindMountPending = bindMountPending;
    }

    @GuardedBy("mProcLock")
    boolean isUnlocked() {
        return mUnlocked;
    }

    @GuardedBy("mProcLock")
    void setUnlocked(boolean unlocked) {
        mUnlocked = unlocked;
    }

    @GuardedBy("mService")
    CompatibilityInfo getCompat() {
        return mCompat;
    }

    @GuardedBy("mService")
    void setCompat(CompatibilityInfo compat) {
        mCompat = compat;
    }

    @GuardedBy("mService")
    long[] getDisabledCompatChanges() {
        return mDisabledCompatChanges;
    }

    @GuardedBy("mService")
    @Nullable
    long[] getEnabledCompatChanges() {
        return mEnabledCompatChanges;
    }

    @GuardedBy("mService")
    long[] getLoggableCompatChanges() {
        return mLoggableCompatChanges;
    }

    @GuardedBy("mService")
    boolean isLogChangeChecksToStatsD() {
        return mLogChangeChecksToStatsD;
    }

    @GuardedBy("mService")
    void setDisabledCompatChanges(long[] disabledCompatChanges) {
        mDisabledCompatChanges = disabledCompatChanges;
    }

    @GuardedBy("mService")
    void setEnabledCompatChanges(@Nullable long[] enabledCompatChanges) {
        mEnabledCompatChanges = enabledCompatChanges;
    }

    @GuardedBy("mService")
    void setLoggableCompatChanges(long[] loggableCompatChanges) {
        mLoggableCompatChanges = loggableCompatChanges;
    }

    @GuardedBy("mService")
    void setLogChangeChecksToStatsD(boolean logChangeChecksToStatsD) {
        mLogChangeChecksToStatsD = logChangeChecksToStatsD;
    }

    @GuardedBy("mService")
    void unlinkDeathRecipient() {
        if (mDeathRecipient != null && mThread != null) {
            mThread.asBinder().unlinkToDeath(mDeathRecipient, 0);
        }
        mDeathRecipient = null;
    }

    @GuardedBy("mService")
    void setDeathRecipient(IBinder.DeathRecipient deathRecipient) {
        mDeathRecipient = deathRecipient;
    }

    @GuardedBy("mService")
    IBinder.DeathRecipient getDeathRecipient() {
        return mDeathRecipient;
    }

    @GuardedBy({"mService", "mProcLock"})
    void setActiveInstrumentation(ActiveInstrumentation instr) {
        mInstr = instr;
        boolean isInstrumenting = instr != null;
        mWindowProcessController.setInstrumenting(
                isInstrumenting,
                isInstrumenting ? instr.mSourceUid : -1,
                isInstrumenting && instr.mHasBackgroundActivityStartsPermission);
        mService.mProcessStateController.setHasActiveInstrumentation(this, isInstrumenting);
    }

    @GuardedBy(anyOf = {"mService", "mProcLock"})
    ActiveInstrumentation getActiveInstrumentation() {
        return mInstr;
    }

    @GuardedBy(anyOf = {"mService", "mProcLock"})
    long getKillTime() {
        return mKillTime;
    }

    @GuardedBy({"mService", "mProcLock"})
    void setKillTime(long killTime) {
        mKillTime = killTime;
    }

    @Override
    public boolean isRemoved() {
        return mRemoved;
    }

    void setRemoved(boolean removed) {
        mRemoved = removed;
    }

    @GuardedBy("mService")
    boolean isDebugging() {
        return mDebugging;
    }

    @GuardedBy({"mServiceLock", "mProcLock"})
    void setHasReportedInteraction(boolean hasReportedInteraction) {
        mHasReportedInteraction = hasReportedInteraction;
    }

    @GuardedBy(anyOf = {"mServiceLock", "mProcLock"})
    boolean getHasReportedInteraction() {
        return mHasReportedInteraction;
    }

    /**
     * Sets the time the process became foreground for interaction purposes, and notifies the
     * WindowProcessController.
     */
    @GuardedBy({"mServiceLock", "mProcLock"})
    void setFgInteractionTime(long fgInteractionTime) {
        mFgInteractionTime = fgInteractionTime;
        mWindowProcessController.setFgInteractionTime(mFgInteractionTime);
    }

    @GuardedBy(anyOf = {"mServiceLock", "mProcLock"})
    long getFgInteractionTime() {
        return mFgInteractionTime;
    }

    /**
     * Sets the time the last interaction event was sent, and notifies the WindowProcessController.
     */
    @GuardedBy({"mServiceLock", "mProcLock"})
    void setInteractionEventTime(long interactionEventTime) {
        mInteractionEventTime = interactionEventTime;
        mWindowProcessController.setInteractionEventTime(mInteractionEventTime);
    }

    @GuardedBy(anyOf = {"mServiceLock", "mProcLock"})
    long getInteractionEventTime() {
        return mInteractionEventTime;
    }

    /**
     * Sets the uptime in milliseconds when the process last became unimportant, and notifies the
     * WindowProcessController.
     */
    @GuardedBy({"mServiceLock", "mProcLock"})
    void setWhenUnimportant(long whenUnimportant) {
        mWhenUnimportant = whenUnimportant;
        mWindowProcessController.setWhenUnimportant(mWhenUnimportant);
    }

    @GuardedBy(anyOf = {"mServiceLock", "mProcLock"})
    long getWhenUnimportant() {
        return mWhenUnimportant;
    }

    @Nullable
    public ApplicationInfo getClientInfoForSdkSandbox() {
        if (!isSdkSandbox || sdkSandboxClientAppPackage == null) {
            throw new IllegalStateException(
                    "getClientInfoForSdkSandbox called for non-sandbox process"
            );
        }
        PackageManagerInternal pm = mService.getPackageManagerInternal();
        return pm.getApplicationInfo(
                sdkSandboxClientAppPackage, /* flags */0, Process.SYSTEM_UID, userId);
    }

    public boolean isDebuggable() {
        if ((info.flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            return true;
        }
        if (isSdkSandbox) {
            ApplicationInfo clientInfo = getClientInfoForSdkSandbox();
            return clientInfo != null && (clientInfo.flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
        }
        return false;
    }

    @GuardedBy("mService")
    void setDebugging(boolean debugging) {
        mDebugging = debugging;
        mWindowProcessController.setDebugging(debugging);
    }

    @GuardedBy("mProcLock")
    boolean hasWaitedForDebugger() {
        return mWaitedForDebugger;
    }

    @GuardedBy("mProcLock")
    void setWaitedForDebugger(boolean waitedForDebugger) {
        mWaitedForDebugger = waitedForDebugger;
    }

    @GuardedBy("mService")
    boolean isUsingWrapper() {
        return mUsingWrapper;
    }

    @GuardedBy("mService")
    void setUsingWrapper(boolean usingWrapper) {
        mUsingWrapper = usingWrapper;
        mWindowProcessController.setUsingWrapper(usingWrapper);
    }

    @GuardedBy("mService")
    String[] getIsolatedEntryPointArgs() {
        return mIsolatedEntryPointArgs;
    }

    @GuardedBy("mService")
    void setIsolatedEntryPointArgs(String[] isolatedEntryPointArgs) {
        mIsolatedEntryPointArgs = isolatedEntryPointArgs;
    }

    @GuardedBy("mService")
    boolean isInFullBackup() {
        return mInFullBackup;
    }

    @GuardedBy("mService")
    void setInFullBackup(boolean inFullBackup) {
        mInFullBackup = inFullBackup;
    }

    public boolean hasActivities() {
        return mWindowProcessController.hasActivities();
    }

    public boolean hasRecentTasks() {
        return mWindowProcessController.hasRecentTasks();
    }


    @Override
    @NonNull
    public ProcessServiceRecord getServices() {
        return mServices;
    }

    @Override
    @NonNull
    public ProcessProviderRecord getProviders() {
        return mProviders;
    }

    @Override
    @NonNull
    public ProcessReceiverRecord getReceivers() {
        return mReceivers;
    }

    /** Returns whether this process is frozen. */
    @GuardedBy(anyOf = {"mService.mProcLock", "mProcLock"})
    public boolean isFrozen() {
        return mOptRecord.isFrozen();
    }

    /** Returns the timestamp in uptime millis when the process was frozen or unfrozen. */
    @GuardedBy(anyOf = {"mService.mProcLock", "mProcLock"})
    public long getFreezeUnfreezeTime() {
        return mOptRecord.getFreezeUnfreezeTime();
    }

    /** Returns the reason why the process was most recently unfrozen. */
    @GuardedBy(anyOf = {"mService.mProcLock", "mProcLock"})
    public @CachedAppOptimizer.UnfreezeReason int getUnfreezeReason() {
        return mOptRecord.getUnfreezeReason();
    }

    /** Returns whether this process has been scheduled for freezing. */
    public boolean isPendingFreeze() {
        return mOptRecord.isPendingFreeze();
    }

    @Override
    @GuardedBy(anyOf = {"mService.mProcLock", "mProcLock"})
    public long getEarliestFreezableTime() {
        return mOptRecord.getEarliestFreezableTime();
    }

    @Override
    public int getApplicationUid() {
        return info.uid;
    }

    @Override
    @NonNull
    public String getPackageName() {
        return info.packageName;
    }

    @Override
    public boolean isInstantApp() {
        return info.isInstantApp();
    }

    @Override
    public long getLastPss() {
        return mProfile.getLastPss();
    }

    @Override
    public long getLastRss() {
        return mProfile.getLastRss();
    }

    boolean hasActivitiesOrRecentTasks() {
        return mWindowProcessController.hasActivitiesOrRecentTasks();
    }

    @GuardedBy("mService")
    public ApplicationInfo getApplicationInfo() {
        return info;
    }

    @GuardedBy("mService")
    void setVerifiedAdj(@OomAdjust int verifiedAdj) {
        mVerifiedAdj = verifiedAdj;
    }

    @GuardedBy("mService")
    @OomAdjust int getVerifiedAdj() {
        return mVerifiedAdj;
    }

    @GuardedBy({"mService", "mProcLock"})
    boolean onCleanupApplicationRecordLSP(ProcessStatsService processStats, boolean allowRestart,
            boolean unlinkDeath) {
        mErrorState.onCleanupApplicationRecordLSP();

        resetPackageList(processStats);
        if (unlinkDeath) {
            unlinkDeathRecipient();
        }
        makeInactive(processStats);
        mService.mProcessStateController.setWaitingToKill(this, /* reason= */ null);

        super.onCleanupApplicationRecordLSP();
        mVerifiedAdj = INVALID_ADJ;
        mService.mProcessStateController.onCleanupApplicationRecord(mServices);
        mReceivers.onCleanupApplicationRecordLocked();
        mService.mOomAdjuster.onProcessEndLocked(this);

        return mProviders.onCleanupApplicationRecordLocked(allowRestart);
    }

    /**
     * This method returns true if any of the activities within the process record are interesting
     * to the user. See HistoryRecord.isInterestingToUserLocked()
     */
    public boolean isInterestingToUserLocked() {
        if (mWindowProcessController.isInterestingToUser()) {
            return true;
        }

        return mServices.hasForegroundServices();
    }

    /**
     * Let an app process throw an exception on a binder thread, which typically crashes the
     * process, unless it has an unhandled exception handler.
     *
     * See {@link ActivityThread#throwRemoteServiceException}.
     *
     * @param message exception message
     * @param exceptionTypeId ID defined in {@link android.app.RemoteServiceException} or one
     *                        of its subclasses.
     * @param extras optional extras to pass to the exception.
     * @param subReason the subreason for the crash if it fails to schedule.
     */
    @GuardedBy("mService")
    void scheduleCrashLocked(String message, int exceptionTypeId, @Nullable Bundle extras,
            @SubReason int subReason) {
        // Checking killedbyAm should keep it from showing the crash dialog if the process
        // was already dead for a good / normal reason.
        if (!isKilledByAm()) {
            if (mThread != null) {
                if (mPid == Process.myPid()) {
                    Slog.w(TAG, "scheduleCrash: trying to crash system process!");
                    return;
                }
                final long ident = Binder.clearCallingIdentity();
                try {
                    mThread.scheduleCrash(message, exceptionTypeId, extras);
                } catch (RemoteException e) {
                    // If it's already dead our work is done. If it's wedged just kill it.
                    // We won't get the crash dialog or the error reporting.
                    killLocked("scheduleCrash for '" + message + "' failed",
                            ApplicationExitInfo.REASON_CRASH, subReason, true);
                } finally {
                    Binder.restoreCallingIdentity(ident);
                }
            }
        }
    }

    public long getRss(int pid) {
        long[] rss = Process.getRss(pid);
        return (rss != null && rss.length > 0) ? rss[0] : 0;
    }

    @Override
    @GuardedBy("mService")
    public void killLocked(
            @NonNull String reason,
            @NonNull String description,
            @Reason int reasonCode,
            @SubReason int subReason,
            @Nullable ApplicationExitInfo.AnrInfo anrInfo,
            boolean noisy,
            boolean asyncKPG) {
        if (!isKilledByAm()) {
            if (Trace.isTagEnabled(Trace.TRACE_TAG_ACTIVITY_MANAGER)) {
                Trace.traceBegin(Trace.TRACE_TAG_ACTIVITY_MANAGER,
                        "kill/" + processName + "/" + reasonCode + "/" + subReason);
            }
            if (reasonCode == ApplicationExitInfo.REASON_ANR
                    && mErrorState.getAnrAnnotation() != null) {
                description = description + ": " + mErrorState.getAnrAnnotation();
            }
            if (mService != null
                    && (noisy || info.uid == mService.mProcessStateController.getDebugUid())) {
                mService.reportUidInfoMessageLocked(TAG,
                        "Killing " + toShortString() + " (adj " + getSetAdj()
                        + "): " + reason, info.uid);
            }
            // Since the process is getting killed, reset the freezable related state.
            synchronized (mProcLock) {
                mOptRecord.setPendingFreeze(false);
                mOptRecord.setFrozen(false);
            }
            if (mPid > 0) {
                mService.mProcessList.noteAppKill(
                        this, reasonCode, subReason, description, anrInfo);
                EventLog.writeEvent(EventLogTags.AM_KILL,
                        userId, mPid, processName, getSetAdj(), reason, getRss(mPid));
                Process.killProcessQuiet(mPid);
                killProcessGroupIfNecessaryLocked(asyncKPG, reason);
            } else {
                mPendingStart = false;
            }
            if (!mPersistent) {
                synchronized (mProcLock) {
                    mService.mProcessStateController.setKilled(this, true);
                    mService.mProcessStateController.setKilledByAm(this, true);
                    mKillTime = SystemClock.uptimeMillis();
                }
            }
            Trace.traceEnd(Trace.TRACE_TAG_ACTIVITY_MANAGER);
        }
    }

    @GuardedBy(anyOf = {"mService", "mProcLock"})
    @Override
    public long getLastStateTime() {
        return mLastStateTime;
    }

    /**
     * Sets the uptime millis when proc state changes.
     * @param timeMillis The uptime millis when the change occurred.
     */
    @GuardedBy(anyOf = {"mService", "mProcLock"})
    void setLastProcStateChangeTime(long timeMillis) {
        mLastProcStateChangeTime = timeMillis;
    }

    /**
     * @return the uptime millis when the last proc state change occurred.
     */
    @GuardedBy(anyOf = {"mService", "mProcLock"})
    long getLastProcStateChangeTime() {
        return mLastProcStateChangeTime;
    }

    @GuardedBy("mService")
    void killProcessGroupIfNecessaryLocked(boolean async, String reason) {
        final boolean killProcessGroup;
        if (mHostingRecord != null
                && (mHostingRecord.usesWebviewZygote() || mHostingRecord.usesAppZygote())) {
            synchronized (ProcessRecord.this) {
                killProcessGroup = mProcessGroupCreated;
                if (!killProcessGroup) {
                    // The process group hasn't been created, request to skip it.
                    mSkipProcessGroupCreation = true;
                }
            }
        } else {
            killProcessGroup = true;
        }
        if (killProcessGroup) {
            final int cgroupUid = getCgroupUid();
            if (!async) {
                Process.sendSignalToProcessGroup(cgroupUid, mPid, OsConstants.SIGKILL);
            }
            ProcessList.killProcessGroup(cgroupUid, mPid, reason);
        }
    }

    @Override
    public void dumpDebug(ProtoOutputStream proto, long fieldId) {
        dumpDebug(proto, fieldId, -1);
    }

    public void dumpDebug(ProtoOutputStream proto, long fieldId, int lruIndex) {
        long token = proto.start(fieldId);
        proto.write(ProcessRecordProto.PID, mPid);
        proto.write(ProcessRecordProto.PROCESS_NAME, processName);
        proto.write(ProcessRecordProto.UID, info.uid);
        if (UserHandle.getAppId(info.uid) >= Process.FIRST_APPLICATION_UID) {
            proto.write(ProcessRecordProto.USER_ID, userId);
            proto.write(ProcessRecordProto.APP_ID, UserHandle.getAppId(info.uid));
        }
        if (uid != info.uid) {
            proto.write(ProcessRecordProto.ISOLATED_APP_ID, UserHandle.getAppId(uid));
        }
        proto.write(ProcessRecordProto.PERSISTENT, mPersistent);
        if (lruIndex >= 0) {
            proto.write(ProcessRecordProto.LRU_INDEX, lruIndex);
        }
        proto.end(token);
    }

    @GuardedBy(anyOf = {"mService", "mProcLock"})
    String makeAdjReason() {
        final Object adjSource = getAdjSource();
        final Object adjTarget = getAdjTarget();
        if (adjSource == null && adjTarget == null) {
            return null;
        }

        StringBuilder sb = new StringBuilder(128);
        sb.append(' ');
        if (adjTarget instanceof ComponentName) {
            sb.append(((ComponentName) adjTarget).flattenToShortString());
        } else if (adjTarget != null) {
            sb.append(adjTarget);
        } else {
            sb.append("{null}");
        }
        sb.append("<=");
        if (adjSource instanceof ProcessRecord) {
            sb.append("Proc{");
            sb.append(((ProcessRecord) adjSource).toShortString());
            sb.append("}");
        } else if (adjSource != null) {
            sb.append(adjSource);
        } else {
            sb.append("{null}");
        }
        return sb.toString();
    }

    /** Returns a short string representation of the process, including PID, name, and UID. */
    public String toShortString() {
        final String shortStringName = mShortStringName;
        if (shortStringName != null) {
            return shortStringName;
        }
        StringBuilder sb = new StringBuilder(128);
        toShortString(sb);
        return mShortStringName = sb.toString();
    }

    void toShortString(StringBuilder sb) {
        sb.append(mPid);
        sb.append(':');
        sb.append(processName);
        sb.append('/');
        if (info.uid < Process.FIRST_APPLICATION_UID) {
            sb.append(uid);
        } else {
            sb.append('u');
            sb.append(userId);
            int appId = UserHandle.getAppId(info.uid);
            if (appId >= Process.FIRST_APPLICATION_UID) {
                sb.append('a');
                sb.append(appId - Process.FIRST_APPLICATION_UID);
            } else {
                sb.append('s');
                sb.append(appId);
            }
            if (uid != info.uid) {
                if (Process.isPrivateComputeCoreUid(uid))  {
                    sb.append('p');
                    sb.append(UserHandle.getAppId(uid) - Process.FIRST_PCC_UID);
                } else {
                    sb.append('i');
                    sb.append(UserHandle.getAppId(uid) - Process.FIRST_ISOLATED_UID);
                }
            }
        }
    }

    public String toString() {
        final String stringName = mStringName;
        if (stringName != null) {
            return stringName;
        }
        StringBuilder sb = new StringBuilder(128);
        sb.append("ProcessRecord{");
        sb.append(Integer.toHexString(System.identityHashCode(this)));
        sb.append(' ');
        toShortString(sb);
        sb.append('}');
        return mStringName = sb.toString();
    }

    String toDetailedString() {
        final StringBuilder sb = new StringBuilder();
        sb.append(this);
        final StringWriter sw = new StringWriter();
        final IndentingPrintWriter pw = new IndentingPrintWriter(sw, "  ", "  ");
        dump(pw);
        sb.append(sw);
        return sb.toString();
    }

    /*
     *  Return true if package has been added false if not
     */
    public boolean addPackage(String pkg, long versionCode, ProcessStatsService tracker) {
        synchronized (tracker.mLock) {
            synchronized (mPkgList) {
                if (!mPkgList.containsKey(pkg)) {
                    ProcessStats.ProcessStateHolder holder = new ProcessStats.ProcessStateHolder(
                            versionCode);
                    final ProcessState baseProcessTracker = mProfile.getBaseProcessTracker();
                    if (baseProcessTracker != null) {
                        tracker.updateProcessStateHolderLocked(holder, pkg, info.uid, versionCode,
                                processName);
                        mPkgList.put(pkg, holder);
                        if (holder.state != baseProcessTracker) {
                            holder.state.makeActive();
                        }
                    } else {
                        mPkgList.put(pkg, holder);
                    }
                    return true;
                }
            }
        }
        return false;
    }

    void onProcessFrozen() {
        mProfile.onProcessFrozen();
        final ApplicationThreadDeferred t;
        synchronized (mService) {
            t = mThread;
        }
        // Release the lock before calling the notifier, in case that calls back into AM.
        if (t != null) t.onProcessPaused();
    }

    void onProcessUnfrozen() {
        final ApplicationThreadDeferred t;
        synchronized (mService) {
            t = mThread;
        }
        // Release the lock before calling the notifier, in case that calls back into AM.
        if (t != null) t.onProcessUnpaused();
        mProfile.onProcessUnfrozen();
        mServices.onProcessUnfrozen();
    }

    void onProcessFrozenCancelled() {
        final ApplicationThreadDeferred t;
        synchronized (mService) {
            t = mThread;
        }
        // Release the lock before calling the notifier, in case that calls back into AM.
        if (t != null) t.onProcessPausedCancelled();
        mServices.onProcessFrozenCancelled();
    }

    @Override
    public long getFreezerDebounceTimeout() {
        return mService.getCachedAppOptimizer().getFreezerDebounceTimeout();
    }

    /**
     * Called when the process state is updated.
     *
     * @param newProcState The new process state.
     */
    void onProcStateUpdated(@ActivityManager.ProcessState int newProcState) {
        if (Flags.encapsulateCurProcState()) {
            mWindowProcessController.setCurrentProcState(newProcState);
        }
        mMemoryLimiter.onProcStateUpdated(newProcState);
    }

    /**
     * Called when the OOM adjustment of this process has changed.
     *
     * @param newAdj The new OOM adjustment value.
     */
    void onOomAdjUpdated(@OomAdjust int newAdj) {
        if (Flags.encapsulateCurOomAdj()) {
            mWindowProcessController.setCurrentAdj(newAdj);
        }
    }

    /**
     * Called when the scheduling group of this process has changed.
     *
     * @param newSchedGroup The new scheduling group.
     */
    void onSchedGroupUpdated(@SchedGroup int newSchedGroup) {
        if (Flags.encapsulateCurSchedGroup()) {
            mWindowProcessController.setCurrentSchedulingGroup(newSchedGroup);
        }
    }

    /*
     *  Delete all packages from list except the package indicated in info
     */
    public void resetPackageList(ProcessStatsService tracker) {
        synchronized (tracker.mLock) {
            final ProcessState baseProcessTracker = mProfile.getBaseProcessTracker();
            synchronized (mPkgList) {
                final int numOfPkgs = mPkgList.size();
                if (baseProcessTracker != null) {
                    long now = SystemClock.uptimeMillis();
                    baseProcessTracker.setState(ProcessStats.STATE_NOTHING,
                            tracker.getMemFactorLocked(), now, mPkgList.getPackageListLocked());
                    if (numOfPkgs != 1) {
                        mPkgList.forEachPackageProcessStats(holder -> {
                            if (holder.state != null && holder.state != baseProcessTracker) {
                                holder.state.makeInactive();
                            }
                        });
                        mPkgList.clear();
                        ProcessStats.ProcessStateHolder holder =
                                new ProcessStats.ProcessStateHolder(info.longVersionCode);
                        tracker.updateProcessStateHolderLocked(holder, info.packageName, info.uid,
                                info.longVersionCode, processName);
                        mPkgList.put(info.packageName, holder);
                        if (holder.state != baseProcessTracker) {
                            holder.state.makeActive();
                        }
                    }
                } else if (numOfPkgs != 1) {
                    mPkgList.clear();
                    mPkgList.put(info.packageName,
                            new ProcessStats.ProcessStateHolder(info.longVersionCode));
                }
            }
        }
    }

    /** Returns an array of package names associated with this process. */
    public String[] getProcessPackageNames() {
        return mPkgList.getPackageNames();
    }

    @Override
    public boolean hasPackage(String packageName) {
        return mPkgList.containsKey(packageName);
    }

    @Override
    public boolean shouldKeepWarm() {
        final ArraySet<ComponentName> warmServices = mService.mConstants.KEEP_WARMING_SERVICES;
        for (int i = warmServices.size() - 1; i >= 0; i--) {
            if (mPkgList.containsKey(warmServices.valueAt(i).getPackageName())) {
                return true;
            }
        }
        return false;
    }

    List<VersionedPackage> getPackageListWithVersionCode() {
        return mPkgList.getPackageListWithVersionCode();
    }

    WindowProcessController getWindowProcessController() {
        return mWindowProcessController;
    }

    /**
     * Allows background activity starts using token {@code entity}. Optionally, you can provide
     * {@code originatingToken} if you have one such originating token, this is useful for tracing
     * back the grant in the case of the notification token.
     */
    void addOrUpdateBackgroundStartPrivileges(@NonNull Binder entity,
            @NonNull BackgroundStartPrivileges backgroundStartPrivileges) {
        requireNonNull(entity, "entity");
        requireNonNull(backgroundStartPrivileges, "backgroundStartPrivileges");
        checkArgument(backgroundStartPrivileges.allowsAny(),
                "backgroundStartPrivileges does not allow anything");
        mWindowProcessController.addOrUpdateBackgroundStartPrivileges(entity,
                backgroundStartPrivileges);
        setBackgroundStartPrivileges(entity, backgroundStartPrivileges);
    }

    void removeBackgroundStartPrivileges(@NonNull Binder entity) {
        requireNonNull(entity, "entity");
        mWindowProcessController.removeBackgroundStartPrivileges(entity);
        setBackgroundStartPrivileges(entity, null);
    }

    @NonNull
    BackgroundStartPrivileges getBackgroundStartPrivileges() {
        synchronized (mBackgroundStartPrivileges) {
            if (mBackgroundStartPrivilegesMerged == null) {
                // Lazily generate the merged version when it's actually needed.
                mBackgroundStartPrivilegesMerged = BackgroundStartPrivileges.NONE;
                for (int i = mBackgroundStartPrivileges.size() - 1; i >= 0; --i) {
                    mBackgroundStartPrivilegesMerged =
                            mBackgroundStartPrivilegesMerged.merge(
                                    mBackgroundStartPrivileges.valueAt(i));
                }
            }
            return mBackgroundStartPrivilegesMerged;
        }
    }

    private void setBackgroundStartPrivileges(@NonNull Binder entity,
            @Nullable BackgroundStartPrivileges backgroundStartPrivileges) {
        synchronized (mBackgroundStartPrivileges) {
            final boolean changed;
            if (backgroundStartPrivileges == null) {
                changed = mBackgroundStartPrivileges.remove(entity) != null;
            } else {
                final BackgroundStartPrivileges oldBsp =
                        mBackgroundStartPrivileges.put(entity, backgroundStartPrivileges);
                // BackgroundStartPrivileges tries to reuse the same object and avoid creating
                // additional objects. For now, we just compare the reference to see if something
                // has changed.
                // TODO: actually compare the individual values to see if there's a change
                changed = backgroundStartPrivileges != oldBsp;
            }
            if (changed) {
                mBackgroundStartPrivilegesMerged = null;
            }
        }
    }

    @Override
    public void clearProfilerIfNeeded() {
        synchronized (mService.mAppProfiler.mProfilerLock) {
            mService.mAppProfiler.clearProfilerLPf();
        }
    }

    @Override
    public void updateServiceConnectionActivities() {
        synchronized (mService) {
            mService.mServices.updateServiceConnectionActivitiesLocked(mServices);
        }
    }

    @Override
    public long getNextPssTime() {
        return mProfile.getNextPssTime();
    }

    void setLastCpuTime(long time) {
        mProfile.mLastCpuTime.set(time);
    }

    @Override
    public void setPendingUiClean(boolean pendingUiClean) {
        synchronized (mProcLock) {
            mProfile.setPendingUiClean(pendingUiClean);
        }
    }

    @Override
    public void setPendingUiCleanAndForceProcessStateUpTo(int newState) {
        synchronized (mService) {
            setPendingUiClean(true);
            mService.mProcessStateController.forceProcessStateUpTo(this, newState);
        }
    }

    @Override
    public void updateProcessInfo(boolean updateServiceConnectionActivities, boolean activityChange,
            boolean updateOomAdj) {
        synchronized (mService) {
            if (updateServiceConnectionActivities) {
                mService.mServices.updateServiceConnectionActivitiesLocked(mServices);
            }
            if (mThread == null) {
                // Only update lru and oom-adj if the process is alive. Because it may be called
                // when cleaning up the last activity from handling process died, the dead process
                // should not be added to lru list again.
                return;
            }
            mService.updateLruProcessLocked(this, activityChange, null /* client */);
            if (updateOomAdj) {
                mService.updateOomAdjLocked(this, OOM_ADJ_REASON_ACTIVITY);
            }
        }
    }

    /**
     * Returns the total time (in milliseconds) spent executing in both user and system code.
     * Safe to call without lock held.
     */
    @Override
    public long getCpuTime() {
        return mService.mAppProfiler.getCpuTimeForPid(mPid);
    }

    public long getCpuDelayTime() {
        return mService.mAppProfiler.getCpuDelayTimeForPid(mPid);
    }

    @Override
    public void onStartActivity(int topProcessState, boolean setProfileProc, String packageName,
            long versionCode) {
        synchronized (mService) {
            mService.mProcessStateController.setWaitingToKill(this, /* reason= */ null);
            if (setProfileProc) {
                synchronized (mService.mAppProfiler.mProfilerLock) {
                    mService.mAppProfiler.setProfileProcLPf(this);
                }
            }
            if (packageName != null) {
                addPackage(packageName, versionCode, mService.mProcessStats);
            }

            // Update oom adj first, we don't want the additional states are involved in this round.
            updateProcessInfo(false /* updateServiceConnectionActivities */,
                    true /* activityChange */, true /* updateOomAdj */);
            setPendingUiClean(true);
            mService.mProcessStateController.setHasShownUi(this, true);
            mService.mProcessStateController.forceProcessStateUpTo(this, topProcessState);
        }
    }

    @Override
    public void appDied(String reason, @Reason int exitInfoReason,
            @SubReason int exitInfoSubReason) {
        synchronized (mService) {
            mService.appDiedLocked(this, mPid, mThread, false /* fromBinderDied */, reason,
                    exitInfoReason, exitInfoSubReason);
        }
    }

    @Override
    public void setRunningRemoteAnimation(boolean runningRemoteAnimation) {
        if (mPid == Process.myPid()) {
            Slog.wtf(TAG, "system can't run remote animation");
            return;
        }
        synchronized (mService) {
            mService.mProcessStateController.setRunningRemoteAnimation(this,
                    runningRemoteAnimation);
        }
    }

    public long getInputDispatchingTimeoutMillis() {
        return mWindowProcessController.getInputDispatchingTimeoutMillis();
    }

    public int getProcessClassEnum() {
        if (mPid == MY_PID) {
            return ServerProtoEnums.SYSTEM_SERVER;
        }
        if (info == null) {
            return ServerProtoEnums.ERROR_SOURCE_UNKNOWN;
        }
        return (info.flags & ApplicationInfo.FLAG_SYSTEM) != 0 ? ServerProtoEnums.SYSTEM_APP :
            ServerProtoEnums.DATA_APP;
    }

    /** Non-private access is for tests only. */
    @VisibleForTesting
    List<ProcessRecord> getLruProcessList() {
        return mService.mProcessList.getLruProcessesLOSP();
    }

    public void setWasForceStopped(boolean stopped) {
        mWasForceStopped = stopped;
    }

    public boolean wasForceStopped() {
        return mWasForceStopped;
    }

    boolean isFreezable() {
        return OomAdjuster.getFreezePolicy(this);
    }

    public void forEachConnectionHost(Consumer<ProcessRecord> consumer) {
        for (int i = mServices.numberOfConnections() - 1; i >= 0; i--) {
            final ConnectionRecord cr = mServices.getConnectionAt(i);
            final ProcessRecord service = cr.binding.service.getHostProcess();
            consumer.accept(service);
        }
        for (int i = mServices.numberOfSdkSandboxConnections() - 1; i >= 0; i--) {
            final ConnectionRecord cr = mServices.getSdkSandboxConnectionAt(i);
            final ProcessRecord service = cr.binding.service.getHostProcess();
            consumer.accept(service);
        }
        for (int i = mProviders.numberOfProviderConnections() - 1; i >= 0; i--) {
            ContentProviderConnection cpc = mProviders.getProviderConnectionAt(i);
            ProcessRecord provider = cpc.provider.mProc;
            consumer.accept(provider);
        }
    }

    @Override
    public void onHasClientActivitiesChanged(boolean hasClientActivities) {
        mWindowProcessController.setHasClientActivities(hasClientActivities);
    }

    @Override
    public void onHasForegroundServicesChanged(boolean hasForegroundServices) {
        mWindowProcessController.setHasForegroundServices(hasForegroundServices);
        mService.mProcessStateInfoMap.updateForegroundService(getPid(), hasForegroundServices);
        if (hasForegroundServices) {
            mProfile.addHostingComponentType(HOSTING_COMPONENT_TYPE_FOREGROUND_SERVICE);
        } else {
            mProfile.clearHostingComponentType(HOSTING_COMPONENT_TYPE_FOREGROUND_SERVICE);
        }
    }

    @Override
    public void addHostingComponentType(@HostingComponentType int type) {
        mProfile.addHostingComponentType(type);
    }

    @Override
    public void clearHostingComponentType(@HostingComponentType int type) {
        mProfile.clearHostingComponentType(type);
    }

    @GuardedBy({"mService", "mProcLock"})
    void setLastStateTime(long lastStateTime) {
        mLastStateTime = lastStateTime;
    }

    @NonNull
    public String getProcessName() {
        return processName;
    }
}
