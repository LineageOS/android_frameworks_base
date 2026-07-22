/*
 * Copyright (C) 2023 The Android Open Source Project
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

package com.android.server.am.psc;

import static android.app.ActivityManager.MAX_PROCESS_STATE;
import static android.app.ActivityManager.PROCESS_CAPABILITY_ALL;
import static android.app.ActivityManager.PROCESS_CAPABILITY_BFSL;
import static android.app.ActivityManager.PROCESS_CAPABILITY_FOREGROUND_AUDIO_CONTROL;
import static android.app.ActivityManager.PROCESS_CAPABILITY_FOREGROUND_CAMERA;
import static android.app.ActivityManager.PROCESS_CAPABILITY_FOREGROUND_LOCATION;
import static android.app.ActivityManager.PROCESS_CAPABILITY_FOREGROUND_MICROPHONE;
import static android.app.ActivityManager.PROCESS_CAPABILITY_NONE;
import static android.app.ActivityManager.PROCESS_CAPABILITY_POWER_RESTRICTED_NETWORK;
import static android.app.ActivityManager.PROCESS_CAPABILITY_USER_RESTRICTED_NETWORK;
import static android.app.ActivityManager.PROCESS_STATE_BACKUP;
import static android.app.ActivityManager.PROCESS_STATE_BOUND_FOREGROUND_SERVICE;
import static android.app.ActivityManager.PROCESS_STATE_BOUND_TOP;
import static android.app.ActivityManager.PROCESS_STATE_CACHED_ACTIVITY;
import static android.app.ActivityManager.PROCESS_STATE_CACHED_ACTIVITY_CLIENT;
import static android.app.ActivityManager.PROCESS_STATE_CACHED_EMPTY;
import static android.app.ActivityManager.PROCESS_STATE_CACHED_RECENT;
import static android.app.ActivityManager.PROCESS_STATE_FOREGROUND_SERVICE;
import static android.app.ActivityManager.PROCESS_STATE_HEAVY_WEIGHT;
import static android.app.ActivityManager.PROCESS_STATE_HOME;
import static android.app.ActivityManager.PROCESS_STATE_IMPORTANT_BACKGROUND;
import static android.app.ActivityManager.PROCESS_STATE_IMPORTANT_FOREGROUND;
import static android.app.ActivityManager.PROCESS_STATE_LAST_ACTIVITY;
import static android.app.ActivityManager.PROCESS_STATE_PERSISTENT;
import static android.app.ActivityManager.PROCESS_STATE_PERSISTENT_UI;
import static android.app.ActivityManager.PROCESS_STATE_RECEIVER;
import static android.app.ActivityManager.PROCESS_STATE_SERVICE;
import static android.app.ActivityManager.PROCESS_STATE_TOP;
import static android.app.ActivityManager.PROCESS_STATE_TOP_SLEEPING;
import static android.app.ActivityManager.PROCESS_STATE_TRANSIENT_BACKGROUND;
import static android.app.ActivityManager.PROCESS_STATE_UNKNOWN;
import static android.app.ActivityManager.procStateToString;
import static android.content.Context.BIND_ABOVE_CLIENT;
import static android.content.Context.BIND_IMPORTANT;
import static android.content.Context.BIND_TREAT_LIKE_VISIBLE_FOREGROUND_SERVICE;
import static android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA;
import static android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION;
import static android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
import static android.media.audio.Flags.roForegroundAudioControl;

import static com.android.server.am.psc.CapabilityController.getFilterForBindIncludeCapabilities;
import static com.android.server.am.psc.Constants.BACKUP_APP_ADJ;
import static com.android.server.am.psc.Constants.CACHED_APP_MAX_ADJ;
import static com.android.server.am.psc.Constants.CACHED_APP_MIN_ADJ;
import static com.android.server.am.psc.Constants.DEBUG;
import static com.android.server.am.psc.Constants.FOREGROUND_APP_ADJ;
import static com.android.server.am.psc.Constants.HEAVY_WEIGHT_APP_ADJ;
import static com.android.server.am.psc.Constants.HOME_APP_ADJ;
import static com.android.server.am.psc.Constants.INVALID_ADJ;
import static com.android.server.am.psc.Constants.NATIVE_ADJ;
import static com.android.server.am.psc.Constants.PERCEPTIBLE_APP_ADJ;
import static com.android.server.am.psc.Constants.PERCEPTIBLE_LOW_APP_ADJ;
import static com.android.server.am.psc.Constants.PERCEPTIBLE_MEDIUM_APP_ADJ;
import static com.android.server.am.psc.Constants.PERCEPTIBLE_RECENT_FOREGROUND_APP_ADJ;
import static com.android.server.am.psc.Constants.PERSISTENT_PROC_ADJ;
import static com.android.server.am.psc.Constants.PERSISTENT_SERVICE_ADJ;
import static com.android.server.am.psc.Constants.PREVIOUS_APP_ADJ;
import static com.android.server.am.psc.Constants.PREVIOUS_APP_MAX_ADJ;
import static com.android.server.am.psc.Constants.SCHED_GROUP_BACKGROUND;
import static com.android.server.am.psc.Constants.SCHED_GROUP_DEFAULT;
import static com.android.server.am.psc.Constants.SCHED_GROUP_RESTRICTED;
import static com.android.server.am.psc.Constants.SCHED_GROUP_TOP_APP;
import static com.android.server.am.psc.Constants.SCHED_GROUP_TOP_APP_BOUND;
import static com.android.server.am.psc.Constants.SERVICE_ADJ;
import static com.android.server.am.psc.Constants.SERVICE_B_ADJ;
import static com.android.server.am.psc.Constants.SYSTEM_ADJ;
import static com.android.server.am.psc.Constants.UNKNOWN_ADJ;
import static com.android.server.am.psc.Constants.VISIBLE_APP_ADJ;
import static com.android.server.am.psc.Constants.VISIBLE_APP_MAX_ADJ;
import static com.android.server.am.psc.PlatformCompatCache.CACHED_COMPAT_CHANGE_CAMERA_MICROPHONE_CAPABILITY;
import static com.android.server.am.psc.PlatformCompatCache.CACHED_COMPAT_CHANGE_PROCESS_CAPABILITY;
import static com.android.server.am.psc.ProcStateController.Tracer.INCONSISTENT_BEHAVIOR_BACKUP;
import static com.android.server.am.psc.ProcStateController.Tracer.INCONSISTENT_BEHAVIOR_CLIENT_ACT_TREAT_LIKE_ACT;
import static com.android.server.am.psc.ProcStateController.Tracer.INCONSISTENT_BEHAVIOR_FORCE_IMP;
import static com.android.server.am.psc.ProcStateController.Tracer.INCONSISTENT_BEHAVIOR_INITIALIZATION_IF_ELSE;
import static com.android.server.am.psc.ProcStateController.Tracer.INCONSISTENT_BEHAVIOR_PERSISTENT_POLICY;

import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.ActivityManager;
import android.app.ActivityManager.ProcessCapability;
import android.app.ActivityManager.ProcessState;
import android.app.ActivityManagerInternal.OomAdjReason;
import android.content.Context;
import android.content.pm.ServiceInfo;
import android.os.Handler;
import android.os.IBinder;
import android.os.Trace;
import android.util.ArraySet;
import android.util.Slog;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.server.ServiceThread;
import com.android.server.am.Flags;
import com.android.server.am.psc.Constants.OomAdjust;
import com.android.server.am.psc.Constants.SchedGroup;
import com.android.server.am.psc.ProcessGraph.GraphEdge;
import com.android.server.am.psc.ProcessGraph.ProcessNode;
import com.android.server.am.psc.ProcessGraph.SystemNode;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.ToIntFunction;

/**
 * The implementation of the oom adjuster traversal algorithm and policies.
 */
public class OomAdjusterImpl extends OomAdjuster {
    /**
     * Special object to denote toast as the reason for importance set via
     * {@link android.app.ActivityManagerInternal#setIsToastActive(int, boolean)}
     */
    @VisibleForTesting
    public static final String TOAST_TOKEN = "SimpleImportanceToken { toast }";

    /**
     * Special object to denote the importance set via
     * {@link com.android.server.am.ActivityManagerService#setProcessImportant(IBinder, int,
     * boolean, String)}. This method of elevating importance is considered unsupported and should
     * NOT be used.
     */
    private static final String LEGACY_FORCED_IMPORTANT_TOKEN =
            "LegacyImportanceToken { forced-imp }";

    static final String TAG = "OomAdjusterImpl";

    // The ADJ_SLOT_INVALID is NOT an actual slot.
    static final int ADJ_SLOT_INVALID = -1;
    static final int ADJ_SLOT_NATIVE = 0;
    static final int ADJ_SLOT_SYSTEM = 1;
    static final int ADJ_SLOT_PERSISTENT_PROC = 2;
    static final int ADJ_SLOT_PERSISTENT_SERVICE = 3;
    static final int ADJ_SLOT_FOREGROUND_APP = 4;
    static final int ADJ_SLOT_PERCEPTIBLE_RECENT_FOREGROUND_APP = 5;
    static final int ADJ_SLOT_VISIBLE_APP = 6;
    static final int ADJ_SLOT_PERCEPTIBLE_APP = 7;
    static final int ADJ_SLOT_PERCEPTIBLE_MEDIUM_APP = 8;
    static final int ADJ_SLOT_PERCEPTIBLE_LOW_APP = 9;
    static final int ADJ_SLOT_BACKUP_APP = 10;
    static final int ADJ_SLOT_HEAVY_WEIGHT_APP = 11;
    static final int ADJ_SLOT_SERVICE = 12;
    static final int ADJ_SLOT_HOME_APP = 13;
    static final int ADJ_SLOT_PREVIOUS_APP = 14;
    static final int ADJ_SLOT_SERVICE_B = 15;
    static final int ADJ_SLOT_CACHED_APP = 16;
    static final int ADJ_SLOT_UNKNOWN = 17;

    @IntDef(prefix = { "ADJ_SLOT_" }, value = {
        ADJ_SLOT_INVALID,
        ADJ_SLOT_NATIVE,
        ADJ_SLOT_SYSTEM,
        ADJ_SLOT_PERSISTENT_PROC,
        ADJ_SLOT_PERSISTENT_SERVICE,
        ADJ_SLOT_FOREGROUND_APP,
        ADJ_SLOT_PERCEPTIBLE_RECENT_FOREGROUND_APP,
        ADJ_SLOT_VISIBLE_APP,
        ADJ_SLOT_PERCEPTIBLE_APP,
        ADJ_SLOT_PERCEPTIBLE_MEDIUM_APP,
        ADJ_SLOT_PERCEPTIBLE_LOW_APP,
        ADJ_SLOT_BACKUP_APP,
        ADJ_SLOT_HEAVY_WEIGHT_APP,
        ADJ_SLOT_SERVICE,
        ADJ_SLOT_HOME_APP,
        ADJ_SLOT_PREVIOUS_APP,
        ADJ_SLOT_SERVICE_B,
        ADJ_SLOT_CACHED_APP,
        ADJ_SLOT_UNKNOWN,
    })
    @Retention(RetentionPolicy.SOURCE)
    @interface AdjSlot{}

    static final int[] ADJ_SLOT_VALUES = new int[] {
        NATIVE_ADJ,
        SYSTEM_ADJ,
        PERSISTENT_PROC_ADJ,
        PERSISTENT_SERVICE_ADJ,
        FOREGROUND_APP_ADJ,
        PERCEPTIBLE_RECENT_FOREGROUND_APP_ADJ,
        VISIBLE_APP_ADJ,
        PERCEPTIBLE_APP_ADJ,
        PERCEPTIBLE_MEDIUM_APP_ADJ,
        PERCEPTIBLE_LOW_APP_ADJ,
        BACKUP_APP_ADJ,
        HEAVY_WEIGHT_APP_ADJ,
        SERVICE_ADJ,
        HOME_APP_ADJ,
        PREVIOUS_APP_ADJ,
        SERVICE_B_ADJ,
        CACHED_APP_MIN_ADJ,
        UNKNOWN_ADJ,
    };

    /**
     * Note: Always use the raw adj to call this API.
     */
    static @AdjSlot int adjToSlot(int adj) {
        if (adj >= ADJ_SLOT_VALUES[0] && adj <= ADJ_SLOT_VALUES[ADJ_SLOT_VALUES.length - 1]) {
            // Conduct a binary search, in most of the cases it'll get a hit.
            final int index = Arrays.binarySearch(ADJ_SLOT_VALUES, adj);
            if (index >= 0) {
                return index;
            }
            // If not found, the returned index above should be (-(insertion point) - 1),
            // let's return the first slot that's less than the adj value.
            return -(index + 1) - 1;
        }
        return ADJ_SLOT_VALUES.length - 1;
    }

    static final int[] PROC_STATE_SLOTS = new int[] {
        PROCESS_STATE_PERSISTENT, // 0
        PROCESS_STATE_PERSISTENT_UI,
        PROCESS_STATE_TOP,
        PROCESS_STATE_BOUND_TOP,
        PROCESS_STATE_FOREGROUND_SERVICE,
        PROCESS_STATE_BOUND_FOREGROUND_SERVICE,
        PROCESS_STATE_IMPORTANT_FOREGROUND,
        PROCESS_STATE_IMPORTANT_BACKGROUND,
        PROCESS_STATE_TRANSIENT_BACKGROUND,
        PROCESS_STATE_BACKUP,
        PROCESS_STATE_SERVICE,
        PROCESS_STATE_RECEIVER,
        PROCESS_STATE_TOP_SLEEPING,
        PROCESS_STATE_HEAVY_WEIGHT,
        PROCESS_STATE_HOME,
        PROCESS_STATE_LAST_ACTIVITY,
        PROCESS_STATE_CACHED_ACTIVITY,
        PROCESS_STATE_CACHED_ACTIVITY_CLIENT,
        PROCESS_STATE_CACHED_RECENT,
        PROCESS_STATE_CACHED_EMPTY,
        PROCESS_STATE_UNKNOWN, // -1
    };

    static int processStateToSlot(@ProcessState int state) {
        if (state >= PROCESS_STATE_PERSISTENT && state <= PROCESS_STATE_CACHED_EMPTY) {
            return state;
        }
        return PROC_STATE_SLOTS.length - 1;
    }

    /**
     * A container node in the {@link LinkedProcessRecordList},
     * holding the references to {@link ProcessRecordInternal}.
     * TODO(b/425766486): Change to package-private after moving the class to the psc package.
     */
    public static class ProcessRecordNode {
        static final int NODE_TYPE_PROC_STATE = 0;
        static final int NODE_TYPE_ADJ = 1;

        @IntDef(prefix = { "NODE_TYPE_" }, value = {
            NODE_TYPE_PROC_STATE,
            NODE_TYPE_ADJ,
        })
        @Retention(RetentionPolicy.SOURCE)
        @interface NodeType {}

        public static final int NUM_NODE_TYPE = NODE_TYPE_ADJ + 1;

        @Nullable ProcessRecordNode mPrev;
        @Nullable ProcessRecordNode mNext;
        final @Nullable ProcessRecordInternal mApp;

        public ProcessRecordNode(@Nullable ProcessRecordInternal app) {
            mApp = app;
        }

        void unlink() {
            if (mPrev != null) {
                mPrev.mNext = mNext;
            }
            if (mNext != null) {
                mNext.mPrev = mPrev;
            }
            mPrev = mNext = null;
        }

        boolean isLinked() {
            return mPrev != null && mNext != null;
        }

        @Override
        public String toString() {
            final StringBuilder sb = new StringBuilder();
            sb.append("ProcessRecordNode{");
            sb.append(Integer.toHexString(System.identityHashCode(this)));
            sb.append(' ');
            sb.append(mApp);
            sb.append(' ');
            sb.append(mApp != null ? mApp.getCurProcState() : PROCESS_STATE_UNKNOWN);
            sb.append(' ');
            sb.append(mApp != null ? mApp.getCurAdj() : UNKNOWN_ADJ);
            sb.append(' ');
            sb.append(Integer.toHexString(System.identityHashCode(mPrev)));
            sb.append(' ');
            sb.append(Integer.toHexString(System.identityHashCode(mNext)));
            sb.append('}');
            return sb.toString();
        }
    }

    private class ProcessRecordNodes {
        private final @ProcessRecordNode.NodeType int mType;

        private final LinkedProcessRecordList[] mProcessRecordNodes;

        private final ToIntFunction<ProcessRecordInternal> mSlotFunction;
        // Cache of the most important slot with a node in it.
        private int mFirstPopulatedSlot = 0;

        ProcessRecordNodes(@ProcessRecordNode.NodeType int type, int size) {
            mType = type;
            final ToIntFunction<ProcessRecordInternal> valueFunction;
            switch (mType) {
                case ProcessRecordNode.NODE_TYPE_PROC_STATE:
                    valueFunction = (proc) -> proc.getCurProcState();
                    mSlotFunction = (proc) -> processStateToSlot(proc.getCurProcState());
                    break;
                case ProcessRecordNode.NODE_TYPE_ADJ:
                    valueFunction = (proc) -> proc.getCurRawAdj();
                    mSlotFunction = (proc) -> adjToSlot(proc.getCurRawAdj());
                    break;
                default:
                    valueFunction = (proc) -> 0;
                    mSlotFunction = (proc) -> 0;
                    break;
            }

            mProcessRecordNodes = new LinkedProcessRecordList[size];
            for (int i = 0; i < size; i++) {
                mProcessRecordNodes[i] = new LinkedProcessRecordList(valueFunction);
            }
            reset();
        }

        @VisibleForTesting
        void reset() {
            for (int i = 0; i < mProcessRecordNodes.length; i++) {
                mProcessRecordNodes[i].reset();
            }
        }

        ProcessRecordInternal poll() {
            ProcessRecordNode node = null;
            final int size = mProcessRecordNodes.length;
            // Find the next node.
            while (node == null && mFirstPopulatedSlot < size) {
                node = mProcessRecordNodes[mFirstPopulatedSlot].poll();
                if (node == null) {
                    // This slot is now empty, move on to the next.
                    mFirstPopulatedSlot++;
                }
            }
            if (node == null) return null;
            return node.mApp;
        }

        void offer(ProcessRecordInternal proc) {
            ProcessRecordNode node = proc.mLinkedNodes[mType];
            // Find which slot to add the node to.
            final int newSlot = mSlotFunction.applyAsInt(proc);
            if (newSlot < mFirstPopulatedSlot) {
                // node is being added to a more important slot.
                mFirstPopulatedSlot = newSlot;
            }
            node.unlink();
            mProcessRecordNodes[newSlot].offer(node);
        }

        void unlink(@NonNull ProcessRecordInternal app) {
            final ProcessRecordNode node = app.mLinkedNodes[mType];
            node.unlink();
        }

        /**
         * A simple version of {@link java.util.LinkedList}, as here we don't allocate new node
         * while adding an object to it.
         */
        private static class LinkedProcessRecordList {
            // Sentinel head/tail, to make bookkeeping work easier.
            final ProcessRecordNode HEAD = new ProcessRecordNode(null);
            final ProcessRecordNode TAIL = new ProcessRecordNode(null);
            final ToIntFunction<ProcessRecordInternal> mValueFunction;

            LinkedProcessRecordList(ToIntFunction<ProcessRecordInternal> valueFunction) {
                HEAD.mNext = TAIL;
                TAIL.mPrev = HEAD;
                mValueFunction = valueFunction;
            }

            ProcessRecordNode poll() {
                final ProcessRecordNode next = HEAD.mNext;
                if (next == TAIL) return null;
                next.unlink();
                return next;
            }

            void offer(@NonNull ProcessRecordNode node) {
                final int newValue = mValueFunction.applyAsInt(node.mApp);

                // Find the last node with less than or equal value to the new node.
                ProcessRecordNode curNode = TAIL.mPrev;
                while (curNode != HEAD && mValueFunction.applyAsInt(curNode.mApp) > newValue) {
                    curNode = curNode.mPrev;
                }

                // Insert the new node after the found node.
                node.mPrev = curNode;
                node.mNext = curNode.mNext;
                curNode.mNext.mPrev = node;
                curNode.mNext = node;
            }

            @VisibleForTesting
            void reset() {
                if (HEAD.mNext != TAIL) {
                    HEAD.mNext.mPrev = TAIL.mPrev.mNext = null;
                }
                HEAD.mNext = TAIL;
                TAIL.mPrev = HEAD;
            }
        }
    }

    /**
     * A data class for holding the parameters in computing oom adj.
     */
    private class OomAdjusterArgs {
        ProcessRecordInternal mApp;
        ProcessRecordInternal mTopApp;
        long mNow;
        int mCachedAdj;
        @OomAdjReason int mOomAdjReason;
        @NonNull
        ActiveUidsInternal mUids;
        boolean mFullUpdate;

        void update(ProcessRecordInternal topApp, long now, int cachedAdj,
                @OomAdjReason int oomAdjReason, @NonNull ActiveUidsInternal uids,
                boolean fullUpdate) {
            mTopApp = topApp;
            mNow = now;
            mCachedAdj = cachedAdj;
            mOomAdjReason = oomAdjReason;
            mUids = uids;
            mFullUpdate = fullUpdate;
        }
    }

    /**
     * A {@link Connection} represents any connection between two processes that can cause a
     * change in importance in the host process based on the client process and connection state.
     */
    public interface Connection {
        int CPU_TIME_TRANSMISSION_NONE = 0;
        int CPU_TIME_TRANSMISSION_NORMAL = 1;
        int CPU_TIME_TRANSMISSION_LEGACY = 2;

        @IntDef(prefix = "CPU_TIME_TRANSMISSION_", value = {
                CPU_TIME_TRANSMISSION_NONE,
                CPU_TIME_TRANSMISSION_NORMAL,
                CPU_TIME_TRANSMISSION_LEGACY,
        })
        @interface CpuTimeTransmissionType {
        }

        /**
         * Compute the impact this connection has on the host's importance values.
         */
        void computeHostOomAdjLSP(OomAdjuster oomAdjuster, ProcessRecordInternal host,
                ProcessRecordInternal client, long now, ProcessRecordInternal topApp,
                boolean doingAll, int oomAdjReason, int cachedAdj);

        /**
         * Returns the type of transmission of ALL_CPU_TIME_CAPABILITIES to the host, if the client
         * possesses it.
         */
        @CpuTimeTransmissionType
        default int cpuTimeTransmissionType() {
            return CPU_TIME_TRANSMISSION_NORMAL;
        }
    }

    /**
     * A helper consumer for marking and collecting reachable processes.
     */
    private static class ReachableCollectingConsumer implements
            BiConsumer<Connection, ProcessRecordInternal> {
        ArrayList<ProcessRecordInternal> mReachables = null;

        public void init(ArrayList<ProcessRecordInternal> reachables) {
            mReachables = reachables;
        }

        @Override
        public void accept(Connection unused, ProcessRecordInternal host) {
            if (host.isReachable()) {
                return;
            }
            host.setReachable(true);
            mReachables.add(host);
        }
    }

    private final ReachableCollectingConsumer mReachableCollectingConsumer =
            new ReachableCollectingConsumer();

    /**
     * A helper consumer for computing the importance of a connection from a client.
     * Connections for clients marked reachable will be ignored.
     */
    private class ComputeConnectionIgnoringReachableClientsConsumer implements
            BiConsumer<Connection, ProcessRecordInternal> {
        private OomAdjusterArgs mArgs = null;

        public void init(OomAdjusterArgs args) {
            mArgs = args;
        }

        @Override
        public void accept(Connection conn, ProcessRecordInternal client) {
            final ProcessRecordInternal host = mArgs.mApp;
            final ProcessRecordInternal topApp = mArgs.mTopApp;
            final long now = mArgs.mNow;
            final @OomAdjReason int oomAdjReason = mArgs.mOomAdjReason;

            if (client.isReachable()) {
                return;
            }

            conn.computeHostOomAdjLSP(OomAdjusterImpl.this, host, client, now, topApp, false,
                    oomAdjReason, UNKNOWN_ADJ);
        }
    }

    private final ComputeConnectionIgnoringReachableClientsConsumer
            mComputeConnectionIgnoringReachableClientsConsumer =
            new ComputeConnectionIgnoringReachableClientsConsumer();

    /**
     * A helper consumer for computing host process importance from a connection from a client app.
     */
    private class ComputeHostConsumer implements BiConsumer<Connection, ProcessRecordInternal> {
        public OomAdjusterArgs args = null;

        @Override
        public void accept(Connection conn, ProcessRecordInternal host) {
            final ProcessRecordInternal client = args.mApp;
            final @OomAdjust int cachedAdj = args.mCachedAdj;
            final ProcessRecordInternal topApp = args.mTopApp;
            final long now = args.mNow;
            final @OomAdjReason int oomAdjReason = args.mOomAdjReason;
            final boolean fullUpdate = args.mFullUpdate;

            final @ProcessState int prevProcState = host.getCurProcState();
            final @OomAdjust int prevAdj = host.getCurRawAdj();

            conn.computeHostOomAdjLSP(OomAdjusterImpl.this, host, client, now, topApp,
                    fullUpdate, oomAdjReason, cachedAdj);

            updateProcStateSlotIfNecessary(host, prevProcState);
            updateAdjSlotIfNecessary(host, prevAdj);
        }
    }
    private final ComputeHostConsumer mComputeHostConsumer = new ComputeHostConsumer();

    /**
     * A helper consumer for computing all connections from an app.
     */
    private class ComputeConnectionsConsumer implements Consumer<OomAdjusterArgs> {
        @Override
        public void accept(OomAdjusterArgs args) {
            final ProcessRecordInternal app = args.mApp;
            final ActiveUidsInternal uids = args.mUids;

            // This process was updated in some way, mark that it was last calculated this sequence.
            app.setCompletedAdjSeq(mAdjSeq);
            if (uids != null) {
                final UidRecordInternal uidRec = app.getUidRecord();
                if (uidRec != null) {
                    uids.put(uidRec.getUid(), uidRec);
                }
            }
            mComputeHostConsumer.args = args;
            forEachConnectionLSP(app, mComputeHostConsumer);
        }
    }
    private final ComputeConnectionsConsumer mComputeConnectionsConsumer =
            new ComputeConnectionsConsumer();

    private int mZramWritebackOomAdj = DEFAULT_ZRAM_WRITEBACK_OOM_ADJ;

    public OomAdjusterImpl(Object serviceLock, Object procLock, ProcessListInternal processList,
            ActiveUidsInternal activeUids, ServiceThread adjusterThread, Constants oomConstants,
            @NonNull GlobalState globalState, Injector injector, Callback callback,
            Handler updateHandler,
            HostingTypeProvider hostingTypeProvider) {
        super(serviceLock, procLock, processList, activeUids, adjusterThread, oomConstants,
                globalState, injector, callback, updateHandler, hostingTypeProvider);

        if (ProcessGraph.isEnabled()) {
            SystemNode.initInstance(processList);
            mEdgesToUpdate = new ArrayList<>();
            mAddEdgeToUpdateConsumer = mEdgesToUpdate::add;
            mReachableNodes = new ArrayList<>();
            mGraphGlobalArgs = new ProcessGraph.GlobalArgs(globalState, oomConstants);
        } else {
            mEdgesToUpdate = null;
            mAddEdgeToUpdateConsumer = null;
            mReachableNodes = null;
            mGraphGlobalArgs = null;
        }
        if (Flags.enableCapabilityControllerComputation()) {
            mCapabilityController = new CapabilityController(mServiceLock, mProcLock);
        } else {
            mCapabilityController = null;
        }
        // ProcessGraph.isEnabled() is guaranteed to be true when
        // enableProcstateControllerComputation() is enabled.
        if (Flags.enableProcstateControllerComputation()) {
            mProcStateController = new ProcStateController(mGraphGlobalArgs,
                    mServiceLock, mProcLock);
        } else {
            mProcStateController = null;
        }
    }

    private final ProcessRecordNodes mProcessRecordProcStateNodes = new ProcessRecordNodes(
            ProcessRecordNode.NODE_TYPE_PROC_STATE, PROC_STATE_SLOTS.length);
    private final ProcessRecordNodes mProcessRecordAdjNodes = new ProcessRecordNodes(
            ProcessRecordNode.NODE_TYPE_ADJ, ADJ_SLOT_VALUES.length);
    private final OomAdjusterArgs mTmpOomAdjusterArgs = new OomAdjusterArgs();

    private final ProcessGraph.GlobalArgs mGraphGlobalArgs;
    private final CapabilityController mCapabilityController;
    private final ProcStateController mProcStateController;
    /** A list of edges for partial graph updates in {@link #partialUpdateProcessGraphLSP}. */
    private final ArrayList<GraphEdge> mEdgesToUpdate;
    private final Consumer<GraphEdge> mAddEdgeToUpdateConsumer;
    /**
     * A list of reachable nodes for partial graph updates in {@link #partialUpdateProcessGraphLSP}.
     */
    private final ArrayList<ProcessNode> mReachableNodes;

    void unlinkProcessRecordFromList(@NonNull ProcessRecordInternal app) {
        mProcessRecordProcStateNodes.unlink(app);
        mProcessRecordAdjNodes.unlink(app);
    }

    @Override
    @VisibleForTesting
    public void resetInternal() {
        mProcessRecordProcStateNodes.reset();
        mProcessRecordAdjNodes.reset();
    }

    @GuardedBy("mServiceLock")
    @Override
    public void onProcessEndLocked(@NonNull ProcessRecordInternal app) {
        if (app.mLinkedNodes[ProcessRecordNode.NODE_TYPE_PROC_STATE] != null
                && app.mLinkedNodes[ProcessRecordNode.NODE_TYPE_PROC_STATE].isLinked()) {
            unlinkProcessRecordFromList(app);
        }
    }

    @GuardedBy("mServiceLock")
    @Override
    public void onProcessStateChanged(@NonNull ProcessRecordInternal app,
            @ProcessState int prevProcState) {
        updateProcStateSlotIfNecessary(app, prevProcState);
    }

    @GuardedBy("mServiceLock")
    void onProcessOomAdjChanged(@NonNull ProcessRecordInternal app, @OomAdjust int prevAdj) {
        updateAdjSlotIfNecessary(app, prevAdj);
    }

    private void updateAdjSlotIfNecessary(ProcessRecordInternal app, @OomAdjust int prevRawAdj) {
        if (app.getCurRawAdj() != prevRawAdj) {
            mProcessRecordAdjNodes.offer(app);
        }
    }

    private void updateProcStateSlotIfNecessary(ProcessRecordInternal app,
             @ProcessState int prevProcState) {
        if (app.getCurProcState() != prevProcState) {
            mProcessRecordProcStateNodes.offer(app);
        }
    }

    @Override
    protected void performUpdateOomAdjLSP(@OomAdjReason int oomAdjReason) {
        mProcessStateCurTop = getTopProcessState();
        // Clear any pending ones because we are doing a full update now.
        mPendingProcessSet.clear();

        mLastReason = oomAdjReason;
        try {
            Trace.traceBegin(Trace.TRACE_TAG_ACTIVITY_MANAGER, oomAdjReasonToString(oomAdjReason));

            fullUpdateLSP(oomAdjReason);
        } finally {
            Trace.traceEnd(Trace.TRACE_TAG_ACTIVITY_MANAGER);
        }
    }

    @GuardedBy({"mServiceLock", "mProcLock"})
    @Override
    protected boolean performUpdateOomAdjLSP(ProcessRecordInternal app,
            @OomAdjReason int oomAdjReason) {
        mPendingProcessSet.add(app);
        performUpdateOomAdjPendingTargetsLocked(oomAdjReason);
        return true;
    }

    @GuardedBy("mServiceLock")
    @Override
    protected void performUpdateOomAdjPendingTargetsLocked(@OomAdjReason int oomAdjReason) {
        mLastReason = oomAdjReason;
        mProcessStateCurTop = enqueuePendingTopAppIfNecessaryLSP();
        try {
            Trace.traceBegin(Trace.TRACE_TAG_ACTIVITY_MANAGER, oomAdjReasonToString(oomAdjReason));

            synchronized (mProcLock) {
                partialUpdateLSP(oomAdjReason, mPendingProcessSet);
            }
            mPendingProcessSet.clear();
        } finally {
            Trace.traceEnd(Trace.TRACE_TAG_ACTIVITY_MANAGER);
        }
    }

    /**
     * Perform a full update on the entire process list.
     */
    @GuardedBy({"mServiceLock", "mProcLock"})
    private void fullUpdateLSP(@OomAdjReason int oomAdjReason) {
        final ProcessRecordInternal topApp = getTopProcess();
        final long now = mInjector.getUptimeMillis();
        final long nowElapsed = mInjector.getElapsedRealtimeMillis();
        final long oldTime = now - mOomConstants.mMaxEmptyTimeMillis;

        mAdjSeq++;

        mNewNumServiceProcs = 0;
        mNewNumAServiceProcs = 0;

        // Clear the priority queues.
        mProcessRecordProcStateNodes.reset();
        mProcessRecordAdjNodes.reset();

        // Update the tracer enable flag at the beginning of the OOM update, then the flag is kept
        // unchanged during the OOM update.
        if (ProcessGraph.isEnabled()) {
            ProcessGraph.updateIsTraceEnabled();
        }

        final ArrayList<? extends ProcessRecordInternal> lru = mProcessList.getLruProcessesLOSP();
        for (int i = lru.size() - 1; i >= 0; i--) {
            final ProcessRecordInternal app = lru.get(i);
            app.resetCachedInfo();
            final UidRecordInternal uidRec = app.getUidRecord();
            if (uidRec != null) {
                if (DEBUG) {
                    Slog.i(TAG, "Starting update of " + uidRec);
                }
                uidRec.reset();
            }

            // Compute initial values, the procState and adj priority queues will be populated here.
            computeOomAdjLSP(app, topApp, true, now);

            // Just add to the procState priority queue. The adj priority queue should be
            // empty going into the traversal step.
            mProcessRecordProcStateNodes.offer(app);
        }

        // Set adj last nodes now, this way a process will only be reevaluated during the adj node
        // iteration if they adj score changed during the procState node iteration.
        mProcessRecordAdjNodes.reset();
        mTmpOomAdjusterArgs.update(topApp, now, UNKNOWN_ADJ, oomAdjReason, null, true);
        computeConnectionsLSP();

        if (ProcessGraph.isEnabled()) {
            mGraphGlobalArgs.updateArgs(mProcessStateCurTop,
                    topApp != null ? topApp.getProcessNode() : null, now);
        }
        if (Flags.enableProcstateControllerComputation()) {

            final ArrayList<? extends ProcessRecordInternal> processes =
                    mProcessList.getLruProcessesLOSP();
            for (int i = processes.size() - 1; i >= 0; i--) {
                processes.get(i).getProcessNode().updateCachedFields(mGraphGlobalArgs);
            }

            mProcStateController.fullUpdate(SystemNode.getInstance(), oomAdjReason);
        }
        // Capability computation needs updated process state values, so this should be after
        // computeConnectionsLSP and ProcStateController update. It also needs to be before
        // postUpdateOomAdjInnerLSP because updated capabilities are read there.
        if (Flags.enableCapabilityControllerComputation()) {
            mCapabilityController.fullUpdate(SystemNode.getInstance(), oomAdjReason);
        }

        applyLruAdjust(mProcessList.getLruProcessesLOSP());
        postUpdateOomAdjInnerLSP(oomAdjReason, mActiveUids, now, nowElapsed, oldTime, true);
    }

    /**
     * Traverse the process graph and update processes based on changes in connection importances.
     */
    @GuardedBy({"mServiceLock", "mProcLock"})
    private void computeConnectionsLSP() {
        // 1st pass, iterate all nodes in order of procState importance.
        ProcessRecordInternal proc = mProcessRecordProcStateNodes.poll();
        while (proc != null) {
            mTmpOomAdjusterArgs.mApp = proc;
            mComputeConnectionsConsumer.accept(mTmpOomAdjusterArgs);
            proc = mProcessRecordProcStateNodes.poll();
        }

        // 2nd pass, iterate all nodes in order of adj importance.
        proc = mProcessRecordAdjNodes.poll();
        while (proc != null) {
            mTmpOomAdjusterArgs.mApp = proc;
            mComputeConnectionsConsumer.accept(mTmpOomAdjusterArgs);
            proc = mProcessRecordAdjNodes.poll();
        }
    }

    /**
     * Perform a partial update on the target processes and their reachable processes.
     */
    @GuardedBy({"mServiceLock", "mProcLock"})
    private void partialUpdateLSP(@OomAdjReason int oomAdjReason,
            ArraySet<ProcessRecordInternal> targets) {
        final ProcessRecordInternal topApp = getTopProcess();
        final long now = mInjector.getUptimeMillis();
        final long nowElapsed = mInjector.getElapsedRealtimeMillis();
        final long oldTime = now - mOomConstants.mMaxEmptyTimeMillis;

        final ActiveUidsInternal activeUids = mTmpUidRecords;
        activeUids.clear();
        mTmpOomAdjusterArgs.update(topApp, now, UNKNOWN_ADJ, oomAdjReason, activeUids, false);

        mAdjSeq++;

        final ArrayList<ProcessRecordInternal> reachables = mTmpProcessList;
        reachables.clear();

        // Update the tracer enable flag at the beginning of the OOM update, then the flag is kept
        // unchanged during the OOM update.
        if (ProcessGraph.isEnabled()) {
            ProcessGraph.updateIsTraceEnabled();
        }

        for (int i = 0, size = targets.size(); i < size; i++) {
            final ProcessRecordInternal target = targets.valueAtUnchecked(i);
            target.resetCachedInfo();
            target.setReachable(true);
            reachables.add(target);
        }

        // Collect all processes that are reachable.
        // Any process not found in this step will not change in importance during this update.
        collectAndMarkReachableProcessesLSP(reachables);

        // Initialize the reachable processes based on their own values plus any
        // connections from processes not found in the previous step. Since those non-reachable
        // processes cannot change as a part of this update, their current values can be used
        // right now.
        mProcessRecordProcStateNodes.reset();
        initReachableStatesLSP(reachables, mTmpOomAdjusterArgs);

        // Set adj last nodes now, this way a process will only be reevaluated during the adj node
        // iteration if they adj score changed during the procState node iteration.
        mProcessRecordAdjNodes.reset();
        // Now traverse and compute the connections of processes with changed importance.
        computeConnectionsLSP();

        boolean needLruAdjust = false;
        for (int i = 0, size = reachables.size(); i < size; i++) {
            final ProcessRecordInternal state = reachables.get(i);
            state.setReachable(false);
            state.setCompletedAdjSeq(mAdjSeq);
            final int curAdj = state.getCurAdj();
            // Processes assigned the PREV oomscore will have a laddered oomscore with respect to
            // their positions in the LRU list. i.e. prev+0, prev+1, prev+2, etc.
            final boolean isPrevApp = Flags.oomadjusterPrevLaddering()
                    && PREVIOUS_APP_ADJ <= curAdj && curAdj <= PREVIOUS_APP_MAX_ADJ;
            final boolean isVisApp = Flags.oomadjusterVisLaddering()
                    && Flags.removeLruSpamPrevention()
                    && VISIBLE_APP_ADJ <= curAdj && curAdj <= VISIBLE_APP_MAX_ADJ;
            if (curAdj >= UNKNOWN_ADJ || isPrevApp || isVisApp) {
                needLruAdjust = true;
            }
        }

        // Capability computation needs updated process state values, so this should be after
        // computeConnectionsLSP, where the process state computation is done. It also needs to
        // be before updateAppUidRecIfNecessaryLSP because updated capabilities are read there.
        // TODO: b/479715665 - After the ProcStateController is launched, make CapabilityController
        //                     switch to use the procState from ProcStateController. Then the
        //                     computation can be moved before computeConnectionsLSP.
        if (ProcessGraph.isEnabled()) {
            partialUpdateProcessGraphLSP(targets, reachables, topApp, now, oomAdjReason);
        }

        // If all processes have an assigned adj, no need to calculate and assign cached adjs.
        if (needLruAdjust) {
            // TODO: b/319163103 - optimize cache adj assignment to not require the whole lru list.
            applyLruAdjust(mProcessList.getLruProcessesLOSP());
        }

        // Repopulate any uid record that may have changed.
        for (int i = 0, size = activeUids.size(); i < size; i++) {
            final UidRecordInternal uidRec = activeUids.valueAt(i);
            uidRec.reset();
            for (int j = uidRec.getNumOfProcs() - 1; j >= 0; j--) {
                final ProcessRecordInternal proc = uidRec.getProcessRecordByIndex(j);
                updateAppUidRecIfNecessaryLSP(proc);
            }
        }

        postUpdateOomAdjInnerLSP(oomAdjReason, activeUids, now, nowElapsed, oldTime, false);
    }

    /**
     * Performs a partial update to the process graph.
     *
     * @param targets    The set of target processes that have triggered the update.
     * @param reachables The list of processes that are reachable from {@code targets} and may
     *                   change in the update.
     * @param topApp     The current top application.
     * @param now        The current system time in milliseconds.
     */
    @GuardedBy({"mServiceLock", "mProcLock"})
    private void partialUpdateProcessGraphLSP(ArraySet<ProcessRecordInternal> targets,
            ArrayList<ProcessRecordInternal> reachables, final ProcessRecordInternal topApp,
            final long now, @OomAdjReason int oomAdjReason) {
        if (!mEdgesToUpdate.isEmpty()) {
            Slog.e(TAG, "mEdgesToUpdate is not empty at the beginning of a partial update");
            mEdgesToUpdate.clear();
        }
        if (!mReachableNodes.isEmpty()) {
            Slog.e(TAG, "mReachableNodes is not empty at the beginning of a partial update");
            mReachableNodes.clear();
        }

        if (ProcessGraph.isEnabled()) {
            mGraphGlobalArgs.updateArgs(mProcessStateCurTop,
                    topApp != null ? topApp.getProcessNode() : null, now);
        }
        for (int i = 0, size = targets.size(); i < size; i++) {
            final ProcessNode node = targets.valueAt(i).getProcessNode();
            node.forEachIncomingEdge(mAddEdgeToUpdateConsumer);

            if (Flags.enableProcstateControllerComputation()) {
                node.updateCachedFields(mGraphGlobalArgs);
            }
        }
        for (int i = 0, size = reachables.size(); i < size; i++) {
            mReachableNodes.add(reachables.get(i).getProcessNode());
        }

        // Only triggers computations without using its result.
        if (Flags.enableProcstateControllerComputation()) {
            mProcStateController.partialUpdate(mEdgesToUpdate, mReachableNodes, oomAdjReason);
        }
        if (Flags.enableCapabilityControllerComputation()) {
            mCapabilityController.partialUpdate(mReachableNodes, oomAdjReason);
        }
        mEdgesToUpdate.clear();
        mReachableNodes.clear();
    }

    @GuardedBy({"mServiceLock", "mProcLock"})
    @Override
    protected void collectReachableProcessesLSP(
            @NonNull ArrayList<ProcessRecordInternal> reachables) {
        collectAndMarkReachableProcessesLSP(reachables);
        for (int i = 0, size = reachables.size(); i < size; i++) {
            final ProcessRecordInternal state = reachables.get(i);
            state.setReachable(false);
        }
    }

    /**
     * Mark all processes reachable from the {@code reachables} processes and add them to the
     * provided {@code reachables} list (targets excluded).
     */
    @GuardedBy({"mServiceLock", "mProcLock"})
    private void collectAndMarkReachableProcessesLSP(ArrayList<ProcessRecordInternal> reachables) {
        mReachableCollectingConsumer.init(reachables);
        for (int i = 0; i < reachables.size(); i++) {
            ProcessRecordInternal pr = reachables.get(i);
            forEachConnectionLSP(pr, mReachableCollectingConsumer);
        }
    }

    /**
     * Calculate initial importance states for {@code reachables} and update their slot position
     * if necessary.
     */
    private void initReachableStatesLSP(ArrayList<ProcessRecordInternal> reachables,
            OomAdjusterArgs args) {
        for (int i = 0, size = reachables.size(); i < size; i++) {
            final ProcessRecordInternal reachable = reachables.get(i);
            args.mApp = reachable;
            computeOomAdjIgnoringReachablesLSP(args);

            // Just add to the procState priority queue. The adj priority queue should be
            // empty going into the traversal step.
            mProcessRecordProcStateNodes.offer(reachable);
        }
    }

    /**
     * Calculate initial importance states for {@code app}.
     * Processes not marked reachable cannot change as a part of this update, so connections from
     * those process can be calculated now.
     */
    @GuardedBy({"mServiceLock", "mProcLock"})
    private void computeOomAdjIgnoringReachablesLSP(OomAdjusterArgs args) {
        final ProcessRecordInternal app = args.mApp;
        final ProcessRecordInternal topApp = args.mTopApp;
        final long now = args.mNow;

        computeOomAdjLSP(app, topApp, false, now);

        mComputeConnectionIgnoringReachableClientsConsumer.init(args);
        forEachClientConnectionLSP(app, mComputeConnectionIgnoringReachableClientsConsumer);
    }

    /**
     * Stream the connections with {@code app} as a client to
     * {@code connectionConsumer}.
     */
    // LINT.IfChange(forEachConnectionLSP)
    @GuardedBy({"mServiceLock", "mProcLock"})
    private static void forEachConnectionLSP(ProcessRecordInternal app,
            BiConsumer<Connection, ProcessRecordInternal> connectionConsumer) {
        final ProcessServiceRecordInternal psr =  app.getServices();
        for (int i = psr.numberOfConnections() - 1; i >= 0; i--) {
            final ConnectionRecordInternal cr = psr.getConnectionInternalAt(i);
            ProcessRecordInternal service = cr.hasFlag(ServiceInfo.FLAG_ISOLATED_PROCESS)
                    ? cr.getService().getIsolationHostProcess()
                    : cr.getService().getHostProcessInternal();
            if (service == null || service == app || isSandboxAttributedConnection(cr, service)) {
                continue;
            }
            // If the host is high priority, skip the connection recompute unless the connection has
            // flags, which needs extra consideration. e.g. BIND_SCHEDULE_LIKE_TOP_APP
            if (isHighPriorityProcess(service) && allowSkipForBindScheduleLikeTopApp(cr, service)) {
                continue;
            }
            connectionConsumer.accept(cr, service);
        }

        for (int i = psr.numberOfSdkSandboxConnections() - 1; i >= 0; i--) {
            final ConnectionRecordInternal cr = psr.getSdkSandboxConnectionInternalAt(i);
            final ProcessRecordInternal service = cr.getService().getHostProcessInternal();
            if (service == null || service == app) {
                continue;
            }
            if (isHighPriorityProcess(service) && allowSkipForBindScheduleLikeTopApp(cr, service)) {
                continue;
            }
            connectionConsumer.accept(cr, service);
        }

        final ProcessProviderRecordInternal ppr = app.getProviders();
        for (int i = ppr.numberOfProviderConnections() - 1; i >= 0; i--) {
            ContentProviderConnectionInternal cpc = ppr.getProviderConnectionInternalAt(i);
            ProcessRecordInternal provider = cpc.getProvider().getHostProcess();
            if (provider == null || provider == app || isHighPriorityProcess(provider)) {
                continue;
            }
            connectionConsumer.accept(cpc, provider);
        }
    }
    // LINT.ThenChange(
    //     ProcessGraph.java:ProcessNode_forEachOutgoingEdge|
    //     ProcessGraph.java:ServiceBindingEdge_getServiceHost
    // )

    /**
     * This is one of the condition that blocks the skipping of connection evaluation. This method
     * returns false when the given connection has flag {@link Context#BIND_SCHEDULE_LIKE_TOP_APP}
     * but the host process has not set the corresponding flag,
     * {@link ProcessRecordInternal#mScheduleLikeTopApp}.
     */
    private static boolean allowSkipForBindScheduleLikeTopApp(ConnectionRecordInternal cr,
            ProcessRecordInternal host) {
        // Need to check shouldScheduleLikeTopApp otherwise, there will be too many recompute which
        // leads to OOM.
        return !(cr.hasFlag(Context.BIND_SCHEDULE_LIKE_TOP_APP) && !host.getScheduleLikeTopApp());
    }

    private static boolean isSandboxAttributedConnection(ConnectionRecordInternal cr,
            ProcessRecordInternal host) {
        return host.isSdkSandbox && cr.getAttributedClient() != null;
    }

    private static boolean isHighPriorityProcess(ProcessRecordInternal proc) {
        final boolean isPersistentSystemProcess = proc.getMaxAdj() >= SYSTEM_ADJ
                && proc.getMaxAdj() < FOREGROUND_APP_ADJ;

        final boolean isEffectivelyForeground = proc.getCurAdj() <= FOREGROUND_APP_ADJ
                && proc.getCurrentSchedulingGroup() > SCHED_GROUP_BACKGROUND
                && proc.getCurProcState() <= PROCESS_STATE_TOP;

        return isPersistentSystemProcess || isEffectivelyForeground;
    }

    /**
     * Stream the connections from clients with {@code app} as the host to {@code
     * connectionConsumer}.
     */
    // LINT.IfChange(forEachClientConnectionLSP)
    @GuardedBy({"mServiceLock", "mProcLock"})
    private static void forEachClientConnectionLSP(ProcessRecordInternal app,
            BiConsumer<Connection, ProcessRecordInternal> connectionConsumer) {
        final ProcessServiceRecordInternal psr = app.getServices();

        for (int i = psr.numberOfRunningServices() - 1; i >= 0; i--) {
            final ServiceRecordInternal s = psr.getRunningServiceInternalAt(i);
            for (int j = s.getConnectionsSize() - 1; j >= 0; j--) {
                final ArrayList<? extends ConnectionRecordInternal> clist =
                        s.getConnectionAt(j);
                for (int k = clist.size() - 1; k >= 0; k--) {
                    final ConnectionRecordInternal cr = clist.get(k);
                    final ProcessRecordInternal client;
                    if (app.isSdkSandbox && cr.getAttributedClient() != null) {
                        client = cr.getAttributedClient();
                    } else {
                        client = cr.getClient();
                    }
                    if (client == null || client == app) continue;
                    connectionConsumer.accept(cr, client);
                }
            }
        }

        final ProcessProviderRecordInternal ppr = app.getProviders();
        for (int i = ppr.numberOfProviders() - 1; i >= 0; i--) {
            final ContentProviderRecordInternal cpr = ppr.getProviderInternalAt(i);
            for (int j = cpr.numberOfConnections() - 1; j >= 0; j--) {
                final ContentProviderConnectionInternal conn = cpr.getConnectionsAt(j);
                connectionConsumer.accept(conn, conn.getClient());
            }
        }
    }
    // LINT.ThenChange(
    //     ProcessGraph.java:ProcessNode_forEachIncomingEdge|
    //     ProcessGraph.java:ServiceBindingEdge_getServiceClient
    // )

    @GuardedBy({"mServiceLock", "mProcLock"})
    private void computeOomAdjLSP(ProcessRecordInternal app, ProcessRecordInternal topApp,
            boolean doingAll, long now) {
        if (ProcessGraph.isTraceEnabled()) {
            app.getProcessNode().clearProcStateInconsistentBehaviors();
        }
        // We'll evaluate the reasons within getCpuCapability and getImplicitCpuCapability later.
        app.clearCurCpuTimeReasons();
        app.clearCurImplicitCpuTimeReasons();

        if (Flags.enableCapabilityControllerComputation()) {
            // We'll set this later when evaluating implicit CPU time capability.
            app.getProcessNode().setHasIntrinsicImplicitCpuTime(false);
        }

        // Remove any follow up update this process might have. It will be rescheduled if still
        // needed.
        app.setFollowupUpdateUptimeMs(NO_FOLLOW_UP_TIME);

        // TODO: b/498439255 - The "process running" state is not currently managed by
        //                     ProcessStateController or ProcessRecordInternal's PSC-related fields.
        // LINT.IfChange(computeOomAdjLSP_isProcessNotRunning)
        if (!app.isProcessRunning()) {
            app.setAdjSeq(mAdjSeq);
            app.setCurrentSchedulingGroup(SCHED_GROUP_BACKGROUND);
            app.setCurProcState(PROCESS_STATE_CACHED_EMPTY);
            app.setCurRawProcState(PROCESS_STATE_CACHED_EMPTY);
            app.setCurAdj(CACHED_APP_MAX_ADJ);
            app.setCurRawAdj(CACHED_APP_MAX_ADJ);
            app.setCompletedAdjSeq(app.getAdjSeq());
            app.setCurCapability(PROCESS_CAPABILITY_NONE);
            return;
        }
        // LINT.ThenChange(ProcStateController.java:evaluateProcState_isProcessNotRunning)

        app.setAdjTypeCode(ActivityManager.RunningAppProcessInfo.REASON_UNKNOWN);
        app.setAdjSource(null);
        app.setAdjTarget(null);

        final boolean reportDebugMsgs = DEBUG || mGlobalState.isDebugEnabled(app);

        final ProcessServiceRecordInternal psr = app.getServices();

        // LINT.IfChange(computeOomAdjLSP_maxAdjBelowForeground)
        if (app.getMaxAdj() <= FOREGROUND_APP_ADJ) {
            // The max adjustment doesn't allow this app to be anything
            // below foreground, so it is not worth doing work for it.
            if (reportDebugMsgs) {
                reportOomAdjMessageLocked(TAG, "Making fixed: " + app);
            }
            app.setAdjType("fixed");
            app.setAdjSeq(mAdjSeq);
            app.setCurRawAdj(app.getMaxAdj());
            app.setHasForegroundActivities(false);
            app.setCurrentSchedulingGroup(SCHED_GROUP_DEFAULT);
            app.setCurCapability(PROCESS_CAPABILITY_ALL); // BFSL allowed
            app.addCurCpuTimeReasons(CPU_TIME_REASON_OTHER);
            app.addCurImplicitCpuTimeReasons(IMPLICIT_CPU_TIME_REASON_OTHER);
            if (Flags.enableCapabilityControllerComputation()) {
                app.getProcessNode().setHasIntrinsicImplicitCpuTime(true);
            }
            app.setCurProcState(ActivityManager.PROCESS_STATE_PERSISTENT);
            // System processes can do UI, and when they do we want to have
            // them trim their memory after the user leaves the UI.  To
            // facilitate this, here we need to determine whether or not it
            // is currently showing UI.
            app.setSystemNoUi(true);
            if (app == topApp) {
                app.setSystemNoUi(false);
                app.setCurrentSchedulingGroup(SCHED_GROUP_TOP_APP);
                app.setAdjType("pers-top-activity");
            } else if (app.getHasTopUi()) {
                // sched group/proc state adjustment is below
                app.setSystemNoUi(false);
                app.setAdjType("pers-top-ui");
            } else if (app.getHasVisibleActivities()) {
                app.setSystemNoUi(false);
            }
            if (!app.isSystemNoUi()) {
                if (isScreenOnOrAnimatingLocked(app)) {
                    // screen on or animating, promote UI
                    app.setCurProcState(ActivityManager.PROCESS_STATE_PERSISTENT_UI);
                    app.setCurrentSchedulingGroup(SCHED_GROUP_TOP_APP);
                } else if (!isVisibleDozeUiProcess(app)) {
                    // screen off, restrict UI scheduling
                    app.setCurProcState(PROCESS_STATE_BOUND_FOREGROUND_SERVICE);
                    app.setCurrentSchedulingGroup(SCHED_GROUP_RESTRICTED);
                }
            }
            app.setCurRawProcState(app.getCurProcState());
            app.setCurAdj(app.getMaxAdj());
            app.setCompletedAdjSeq(app.getAdjSeq());
            return;
        }
        // LINT.ThenChange(
        //     CapabilityController.java:evaluateMaxAdjPolicy|
        //     ProcStateController.java:evaluateProcState_maxAdjBelowForeground|
        //     ProcStateController.java:ProcessEdge_evaluateSystemProcessPolicy|
        //     ProcessGraph.java:ProcessNode_updateHasUi)

        app.setSystemNoUi(false);

        final int PROCESS_STATE_CUR_TOP = mProcessStateCurTop;

        // Determine the importance of the process, starting with most
        // important to least, and assign an appropriate OOM adjustment.
        @OomAdjust int adj;
        @SchedGroup int schedGroup;
        @ProcessState int procState;
        @ProcessCapability int capability = PROCESS_CAPABILITY_NONE;

        boolean hasVisibleActivities = false;
        // b/475982344 Inconsistent behavior in ProcStateController:
        // ProcStateController splits the series of if-else-if statements into multiple independent
        // policies and chooses the most important results.
        // LINT.IfChange(computeOomAdjLSP_topAppAndTopState)
        if (app == topApp && PROCESS_STATE_CUR_TOP == PROCESS_STATE_TOP) {
            // The last app on the list is the foreground app.
            adj = FOREGROUND_APP_ADJ;
            if (useTopSchedGroupForTopProcess()) {
                schedGroup = SCHED_GROUP_TOP_APP;
                app.setAdjType("top-activity");
            } else {
                // Demote the scheduling group to avoid CPU contention if there is another more
                // important process which also uses top-app, such as if SystemUI is animating.
                schedGroup = SCHED_GROUP_DEFAULT;
                app.setAdjType("intermediate-top-activity");
            }
            hasVisibleActivities = true;
            procState = PROCESS_STATE_TOP;
            // LINT.ThenChange(ProcStateController.java:ProcessEdge_evaluateTopPolicy)
            if (reportDebugMsgs) {
                reportOomAdjMessageLocked(TAG, "Making top: " + app);
            }
            // LINT.IfChange(computeOomAdjLSP_isRunningRemoteAnimation)
        } else if (app.isRunningRemoteAnimation()) {
            adj = VISIBLE_APP_ADJ;
            schedGroup = SCHED_GROUP_TOP_APP;
            app.setAdjType("running-remote-anim");
            procState = PROCESS_STATE_CUR_TOP;
            // LINT.ThenChange(
            //     ProcStateController.java:ProcessEdge_evaluateRunningRemoteAnimationPolicy)
            if (reportDebugMsgs) {
                reportOomAdjMessageLocked(TAG, "Making running remote anim: " + app);
            }

            // LINT.IfChange(computeOomAdjLSP_hasActiveInstrumentation)
        } else if (app.hasActiveInstrumentation()) {
            // Don't want to kill running instrumentation.
            adj = FOREGROUND_APP_ADJ;
            schedGroup = SCHED_GROUP_DEFAULT;
            app.setAdjType("instrumentation");
            procState = PROCESS_STATE_FOREGROUND_SERVICE;
            capability |= PROCESS_CAPABILITY_BFSL;
            // LINT.ThenChange(
            //     ProcStateController.java:ProcessEdge_evaluateActiveInstrumentationPolicy)
            if (reportDebugMsgs) {
                reportOomAdjMessageLocked(TAG, "Making instrumentation: " + app);
            }

            // LINT.IfChange(computeOomAdjLSP_isReceivingBroadcast)
        } else if (isReceivingBroadcast(app)) {
            // TODO: b/476480930 - Not every running receiver needs to elevated in importance.
            //  Update this policy and the ProcessStateController API to distinguish different
            //  importance receivers.

            // An app that is currently receiving a broadcast also
            // counts as being in the foreground for OOM killer purposes.
            // It's placed in a sched group based on the nature of the
            // broadcast as reflected by which queue it's active in.
            adj = FOREGROUND_APP_ADJ;
            schedGroup = app.getReceivers().getBroadcastReceiverSchedGroup();
            app.setAdjType("broadcast");
            procState = ActivityManager.PROCESS_STATE_RECEIVER;
            // LINT.ThenChange(
            //     ProcStateController.java:ProcessEdge_evaluateReceivingBroadcastPolicy)
            if (reportDebugMsgs) {
                reportOomAdjMessageLocked(TAG, "Making broadcast: " + app);
            }

            // LINT.IfChange(computeOomAdjLSP_hasExecutingServices)
        } else if (psr.hasExecutingServices()) {
            // An app that is currently executing a service callback also
            // counts as being in the foreground.
            adj = FOREGROUND_APP_ADJ;
            schedGroup = psr.isExecServicesFg() ? SCHED_GROUP_DEFAULT : SCHED_GROUP_BACKGROUND;
            app.setAdjType("exec-service");
            procState = PROCESS_STATE_SERVICE;
            // LINT.ThenChange(
            //     ProcStateController.java:ProcessEdge_evaluateHasExecutingServicesPolicy)

            if (reportDebugMsgs) {
                reportOomAdjMessageLocked(TAG, "Making exec-service: " + app);
            }
            // LINT.IfChange(computeOomAdjLSP_topAppAndTopSleepingState)
        } else if (app == topApp) {
            adj = FOREGROUND_APP_ADJ;
            schedGroup = SCHED_GROUP_BACKGROUND;
            app.setAdjType("top-sleeping");
            procState = PROCESS_STATE_CUR_TOP;
            // LINT.ThenChange(ProcStateController.java:ProcessEdge_evaluateTopPolicy)
            if (reportDebugMsgs) {
                reportOomAdjMessageLocked(TAG, "Making top (sleeping): " + app);
            }
        } else {
            // As far as we know the process is empty.  We may change our mind later.
            schedGroup = SCHED_GROUP_BACKGROUND;
            // At this point we don't actually know the adjustment, assign to UNKNOWN_ADJ for now.
            adj = UNKNOWN_ADJ;
            procState = PROCESS_STATE_CACHED_EMPTY;
            app.setAdjType("cch-empty");
            if (reportDebugMsgs) {
                reportOomAdjMessageLocked(TAG, "Making empty: " + app);
            }
        }

        // LINT.IfChange(computeOomAdjLSP_traceInitialization)
        // Trace the inconsistent behavior with ProcStateController: b/475982344.
        if (ProcessGraph.isTraceEnabled()) {
            int pscState = MAX_PROCESS_STATE;
            if (app == topApp) {
                pscState = Math.min(pscState, PROCESS_STATE_CUR_TOP);
            }
            if (app.isRunningRemoteAnimation()) {
                pscState = Math.min(pscState, PROCESS_STATE_CUR_TOP);
            }
            if (app.hasActiveInstrumentation()) {
                pscState = Math.min(pscState, PROCESS_STATE_FOREGROUND_SERVICE);
            }
            if (isReceivingBroadcast(app)) {
                pscState = Math.min(pscState, PROCESS_STATE_RECEIVER);
            }
            if (psr.hasExecutingServices()) {
                pscState = Math.min(pscState, PROCESS_STATE_SERVICE);
            }
            if (pscState < procState) {
                app.getProcessNode().addProcStateInconsistentBehavior(
                        INCONSISTENT_BEHAVIOR_INITIALIZATION_IF_ELSE);
            }
        }
        // LINT.ThenChange(
        //     ProcStateController.java:ProcessEdge_evaluateTopPolicy|
        //     ProcStateController.java:ProcessEdge_evaluateRunningRemoteAnimationPolicy|
        //     ProcStateController.java:ProcessEdge_evaluateActiveInstrumentationPolicy|
        //     ProcStateController.java:ProcessEdge_evaluateReceivingBroadcastPolicy|
        //     ProcStateController.java:ProcessEdge_evaluateHasExecutingServicesPolicy)

        // Examine all non-top activities.
        boolean foregroundActivities = app == topApp;
        // LINT.IfChange(computeOomAdjLSP_getHasActivities)
        if (!foregroundActivities && app.getHasActivities()) {
            mTmpOomAdjWindowCalculator.computeOomAdjFromActivitiesIfNecessary(app, adj,
                    foregroundActivities, hasVisibleActivities, procState, schedGroup,
                    PROCESS_STATE_CUR_TOP, reportDebugMsgs);

            adj = app.getCachedAdj();
            foregroundActivities = app.getCachedForegroundActivities();
            hasVisibleActivities = app.getHasVisibleActivities();
            procState = app.getCachedProcState();
            schedGroup = app.getCachedSchedGroup();
            app.setAdjType(app.getCachedAdjType());
        }
        // LINT.ThenChange(
        //     ProcStateController.java:ProcessEdge_evaluateActivityPolicy_HasActivities)

        // LINT.IfChange(computeOomAdjLSP_hasRecentTasks)
        if (procState > PROCESS_STATE_CACHED_RECENT && app.getHasRecentTasks()) {
            procState = PROCESS_STATE_CACHED_RECENT;
            // LINT.ThenChange(ProcStateController.java:ProcessEdge_evaluateHasRecentTasksPolicy)

            app.setAdjType("cch-rec");
            if (reportDebugMsgs) {
                reportOomAdjMessageLocked(TAG, "Raise procstate to cached recent: " + app);
            }
        }

        @ProcessCapability int capabilityFromFGS = 0; // capability from foreground service.

        // Adjust for FGS or "has-overlay-ui".
        if (adj > PERCEPTIBLE_APP_ADJ
                || procState > PROCESS_STATE_FOREGROUND_SERVICE) {
            String adjType = null;
            @OomAdjust int newAdj = 0;
            @ProcessState int newProcState = PROCESS_STATE_UNKNOWN;

            // LINT.IfChange(computeOomAdjLSP_foregroundService)
            final boolean hasForegroundServices = psr.hasForegroundServices();
            final boolean hasNonShortForegroundServices = psr.hasNonShortForegroundServices();
            final boolean hasShortForegroundServices = hasForegroundServices
                    && !psr.areAllShortForegroundServicesProcstateTimedOut(now);

            if (hasForegroundServices && hasNonShortForegroundServices) {
                // For regular (non-short) FGS.
                adjType = "fg-service";
                newAdj = PERCEPTIBLE_APP_ADJ;
                newProcState = PROCESS_STATE_FOREGROUND_SERVICE;
                capabilityFromFGS |= PROCESS_CAPABILITY_BFSL;

            } else if (hasShortForegroundServices) {

                // For short FGS.
                adjType = "fg-service-short";

                // We use MEDIUM_APP_ADJ + 1 so we can tell apart EJ
                // (which uses MEDIUM_APP_ADJ + 1)
                // from short-FGS.
                // (We use +1 and +2, not +0 and +1, to be consistent with the following
                // RECENT_FOREGROUND_APP_ADJ tweak)
                newAdj = PERCEPTIBLE_MEDIUM_APP_ADJ + 1;

                // We give the FGS procstate, but not PROCESS_CAPABILITY_BFSL, so
                // short-fgs can't start FGS from the background.
                newProcState = PROCESS_STATE_FOREGROUND_SERVICE;
                // LINT.ThenChange(
                //     ProcStateController.java:ProcessEdge_evaluateForegroundServicePolicy)

            // LINT.IfChange(computeOomAdjLSP_getHasOverlayUi)
            } else if (app.getHasOverlayUi()) {
                adjType = "has-overlay-ui";
                newAdj = PERCEPTIBLE_APP_ADJ;
                newProcState = PROCESS_STATE_IMPORTANT_FOREGROUND;
            }
            // LINT.ThenChange(
            //     ProcStateController.java:ProcessEdge_evaluateHasOverlayUiPolicy)

            if (adjType != null) {
                adj = newAdj;
                procState = newProcState;
                app.setAdjType(adjType);
                schedGroup = SCHED_GROUP_DEFAULT;

                if (reportDebugMsgs) {
                    reportOomAdjMessageLocked(TAG, "Raise to " + adjType + ": "
                            + app + " ");
                }
            }
        }

        // If the app was recently in the foreground and moved to a foreground service status,
        // allow it to get a higher rank in memory for some time, compared to other foreground
        // services so that it can finish performing any persistence/processing of in-memory state.
        if (psr.hasForegroundServices() && adj > PERCEPTIBLE_RECENT_FOREGROUND_APP_ADJ
                && (app.getLastTopTime() + mOomConstants.mTopToFgsGraceDuration > now
                || app.getSetProcState() <= PROCESS_STATE_TOP)) {
            if (psr.hasNonShortForegroundServices()) {
                adj = PERCEPTIBLE_RECENT_FOREGROUND_APP_ADJ;
                app.setAdjType("fg-service-act");
            } else {
                // For short-service FGS, we +1 the value, so we'll be able to detect it in
                // various dashboards.
                adj = PERCEPTIBLE_RECENT_FOREGROUND_APP_ADJ + 1;
                app.setAdjType("fg-service-short-act");
            }
            if (reportDebugMsgs) {
                reportOomAdjMessageLocked(TAG, "Raise to recent fg: " + app);
            }
            maybeSetProcessFollowUpUpdateLocked(app,
                    app.getLastTopTime() + mOomConstants.mTopToFgsGraceDuration, now);
        }

        // If the app was recently in the foreground and has expedited jobs running,
        // allow it to get a higher rank in memory for some time, compared to other EJS and even
        // foreground services so that it can finish performing any persistence/processing of
        // in-memory state.
        if (psr.hasTopStartedAlmostPerceptibleServices()
                && (adj > PERCEPTIBLE_RECENT_FOREGROUND_APP_ADJ + 2)
                && (app.getLastTopTime() + mOomConstants.mTopToAlmostPerceptibleGraceDuration > now
                || app.getSetProcState() <= PROCESS_STATE_TOP)) {
            // For EJ, we +2 the value, so we'll be able to detect it in
            // various dashboards.
            adj = PERCEPTIBLE_RECENT_FOREGROUND_APP_ADJ + 2;
            // This shall henceforth be called the "EJ" exemption, despite utilizing the
            // ALMOST_PERCEPTIBLE flag to work.
            app.setAdjType("top-ej-act");
            if (reportDebugMsgs) {
                reportOomAdjMessageLocked(TAG, "Raise to recent fg for EJ: " + app);
            }
            maybeSetProcessFollowUpUpdateLocked(app,
                    app.getLastTopTime() + mOomConstants.mTopToAlmostPerceptibleGraceDuration, now);
        }

        // b/475982199 Inconsistent behavior in ProcStateController:
        // ProcStateController removes the `adj > PERCEPTIBLE_APP_ADJ` condition when
        // promoting the ProcState to {@link ActivityManager#PROCESS_STATE_TRANSIENT_BACKGROUND}.
        // LINT.IfChange(computeOomAdjLSP_isForcedToImportant)

        // Trace the inconsistent behavior with ProcStateController: b/475982199.
        if (ProcessGraph.isTraceEnabled()) {
            if (adj > PERCEPTIBLE_APP_ADJ && procState < PROCESS_STATE_TRANSIENT_BACKGROUND
                    && app.isForcedToImportant()) {
                app.getProcessNode().addProcStateInconsistentBehavior(
                        INCONSISTENT_BEHAVIOR_FORCE_IMP);
            }
        }

        if (adj > PERCEPTIBLE_APP_ADJ
                || procState > PROCESS_STATE_TRANSIENT_BACKGROUND) {
            if (app.isForcedToImportant()) {
                // This was used for toasts...  but now it is supported on a best effort
                // basis for compatibility of unknown legacy use-cases. This path can break or be
                // deleted in the future.
                adj = PERCEPTIBLE_APP_ADJ;
                procState = PROCESS_STATE_TRANSIENT_BACKGROUND;
                app.setAdjType("force-imp");
                app.setAdjSource(LEGACY_FORCED_IMPORTANT_TOKEN);
                schedGroup = SCHED_GROUP_DEFAULT;
                if (reportDebugMsgs) {
                    reportOomAdjMessageLocked(TAG, "Raise to force imp: " + app);
                }
            }
        }
        // LINT.ThenChange(ProcStateController.java:ProcessEdge_evaluateForceToImportantPolicy)

        // LINT.IfChange(computeOomAdjLSP_toasts)
        if (app.isToastActive()) {
            if (adj > PERCEPTIBLE_APP_ADJ) {
                adj = PERCEPTIBLE_APP_ADJ;
                app.setAdjType("toast");
                app.setAdjSource(TOAST_TOKEN);
                schedGroup = SCHED_GROUP_DEFAULT;
                if (reportDebugMsgs) {
                    reportOomAdjMessageLocked(TAG, "Raise adj to toast: " + app);
                }
            }
            if (procState > PROCESS_STATE_TRANSIENT_BACKGROUND) {
                procState = PROCESS_STATE_TRANSIENT_BACKGROUND;
                // Schedgroup is not updated if the ADJ was good enough in consistency with other
                // policies.
                if (reportDebugMsgs) {
                    reportOomAdjMessageLocked(TAG, "Raise procstate to toast: " + app);
                }
            }
        }
        // LINT.ThenChange(ProcStateController.java:ProcessEdge_evaluateToastPolicy)

        // LINT.IfChange(computeOomAdjLSP_isHeavyWeightProcess)
        if (isHeavyWeightProcess(app)) {
            if (adj > HEAVY_WEIGHT_APP_ADJ) {
                // We don't want to kill the current heavy-weight process.
                adj = HEAVY_WEIGHT_APP_ADJ;
                schedGroup = SCHED_GROUP_BACKGROUND;
                app.setAdjType("heavy");
                if (reportDebugMsgs) {
                    reportOomAdjMessageLocked(TAG, "Raise adj to heavy: " + app);
                }
            }
            if (procState > ActivityManager.PROCESS_STATE_HEAVY_WEIGHT) {
                procState = ActivityManager.PROCESS_STATE_HEAVY_WEIGHT;
                app.setAdjType("heavy");
                if (reportDebugMsgs) {
                    reportOomAdjMessageLocked(TAG, "Raise procstate to heavy: " + app);
                }
            }
        }
        // LINT.ThenChange(ProcStateController.java:ProcessEdge_evaluateHeavyWeightProcessPolicy)

        // LINT.IfChange(computeOomAdjLSP_isHomeProcess)
        if (isHomeProcess(app)) {
            if (adj > HOME_APP_ADJ) {
                // This process is hosting what we currently consider to be the
                // home app, so we don't want to let it go into the background.
                adj = HOME_APP_ADJ;
                schedGroup = SCHED_GROUP_BACKGROUND;
                app.setAdjType("home");
                if (reportDebugMsgs) {
                    reportOomAdjMessageLocked(TAG, "Raise adj to home: " + app);
                }
            }
            if (procState > ActivityManager.PROCESS_STATE_HOME) {
                procState = ActivityManager.PROCESS_STATE_HOME;
                app.setAdjType("home");
                if (reportDebugMsgs) {
                    reportOomAdjMessageLocked(TAG, "Raise procstate to home: " + app);
                }
            }
        }
        // LINT.ThenChange(ProcStateController.java:ProcessEdge_evaluateHomeProcessPolicy)

        // LINT.IfChange(computeOomAdjLSP_isPreviousProcess)
        if (isPreviousProcess(app) && app.getHasActivities()) {
            // This was the previous process that showed UI to the user.  We want to
            // try to keep it around more aggressively, to give a good experience
            // around switching between two apps. However, we don't want to keep the
            // process in this privileged state indefinitely. Eventually, allow the
            // app to be demoted to cached.
            if (procState >= PROCESS_STATE_LAST_ACTIVITY
                    && app.getSetProcState() == PROCESS_STATE_LAST_ACTIVITY
                    && (app.getLastStateTime() + mOomConstants.mMaxPreviousTime) <= now) {
                procState = PROCESS_STATE_LAST_ACTIVITY;
                schedGroup = SCHED_GROUP_BACKGROUND;
                app.setAdjType("previous-expired");
                if (reportDebugMsgs) {
                    reportOomAdjMessageLocked(TAG, "Expire prev adj: " + app);
                }
            } else {
                if (adj > PREVIOUS_APP_ADJ) {
                    adj = PREVIOUS_APP_ADJ;
                    schedGroup = SCHED_GROUP_BACKGROUND;
                    app.setAdjType("previous");
                    if (reportDebugMsgs) {
                        reportOomAdjMessageLocked(TAG, "Raise adj to prev: " + app);
                    }
                }
                if (procState > PROCESS_STATE_LAST_ACTIVITY) {
                    procState = PROCESS_STATE_LAST_ACTIVITY;
                    app.setAdjType("previous");
                    if (reportDebugMsgs) {
                        reportOomAdjMessageLocked(TAG, "Raise procstate to prev: " + app);
                    }
                }
                final long lastStateTime;
                if (app.getSetProcState() == PROCESS_STATE_LAST_ACTIVITY) {
                    lastStateTime = app.getLastStateTime();
                } else {
                    lastStateTime = now;
                }
                maybeSetProcessFollowUpUpdateLocked(app,
                        lastStateTime + mOomConstants.mMaxPreviousTime, now);
            }
        }
        // LINT.ThenChange(ProcStateController.java:ProcessEdge_evaluatePreviousProcessPolicy)

        app.setCurRawAdj(adj);
        app.setCurRawProcState(procState);

        app.setHasStartedServices(false);
        app.setAdjSeq(mAdjSeq);

        // b/475982332 Inconsistent behavior in ProcStateController:
        // When the oom adj is larger than BACKUP_APP_ADJ, ProcStateController doesn't promote
        // ProcState to {@link ActivityManager#PROCESS_STATE_TRANSIENT_BACKGROUND}.
        // LINT.IfChange(computeOomAdjLSP_isBackupProcess)
        if (isBackupProcess(app)) {
            // If possible we want to avoid killing apps while they're being backed up
            if (adj > BACKUP_APP_ADJ) {
                if (DEBUG) Slog.v(TAG, "oom BACKUP_APP_ADJ for " + app);
                adj = BACKUP_APP_ADJ;
                if (procState > PROCESS_STATE_TRANSIENT_BACKGROUND) {
                    procState = PROCESS_STATE_TRANSIENT_BACKGROUND;

                    // Trace the inconsistent behavior with ProcStateController: b/475982332.
                    if (ProcessGraph.isTraceEnabled()) {
                        app.getProcessNode().addProcStateInconsistentBehavior(
                                INCONSISTENT_BEHAVIOR_BACKUP);
                    }
                }
                app.setAdjType("backup");
                if (reportDebugMsgs) {
                    reportOomAdjMessageLocked(TAG, "Raise adj to backup: " + app);
                }
            }
            if (procState > ActivityManager.PROCESS_STATE_BACKUP) {
                procState = ActivityManager.PROCESS_STATE_BACKUP;
                app.setAdjType("backup");
                if (reportDebugMsgs) {
                    reportOomAdjMessageLocked(TAG, "Raise procstate to backup: " + app);
                }
            }
        }
        // LINT.ThenChange(ProcStateController.java:ProcessEdge_evaluateBackupProcessPolicy)

        app.setCurBoundByNonBgRestrictedApp(false);

        app.setScheduleLikeTopApp(false);

        for (int is = psr.numberOfRunningServices() - 1;
                is >= 0 && (adj > FOREGROUND_APP_ADJ
                        || schedGroup == SCHED_GROUP_BACKGROUND
                        || procState > PROCESS_STATE_TOP);
                is--) {
            ServiceRecordInternal s = psr.getRunningServiceInternalAt(is);

            // LINT.IfChange(computeOomAdjLSP_isStartRequested)
            if (s.isStartRequested()) {
                app.setHasStartedServices(true);
                if (procState > PROCESS_STATE_SERVICE) {
                    procState = PROCESS_STATE_SERVICE;
                    app.setAdjType("started-services");
                    if (reportDebugMsgs) {
                        reportOomAdjMessageLocked(TAG,
                                "Raise procstate to started service: " + app);
                    }
                }
                if (!s.isKeepWarming() && app.getHasShownUi() && !isHomeProcess(app)) {
                    // If this process has shown some UI, let it immediately
                    // go to the LRU list because it may be pretty heavy with
                    // UI stuff.  We'll tag it with a label just to help
                    // debug and understand what is going on.
                    if (adj > SERVICE_ADJ) {
                        app.setAdjType("cch-started-ui-services");
                    }
                } else {
                    if (s.isKeepWarming()
                            || now < (s.getLastActivity() + mOomConstants.mMaxServiceInactivity)) {
                        // This service has seen some activity within
                        // recent memory, so we will keep its process ahead
                        // of the background processes. This does not apply
                        // to the SDK sandbox process since it should never
                        // be more important than its corresponding app.
                        if (!app.isSdkSandbox && adj > SERVICE_ADJ) {
                            adj = SERVICE_ADJ;
                            app.setAdjType("started-services");
                            if (reportDebugMsgs) {
                                reportOomAdjMessageLocked(TAG,
                                        "Raise adj to started service: " + app);
                            }
                            maybeSetProcessFollowUpUpdateLocked(app,
                                    s.getLastActivity() + mOomConstants.mMaxServiceInactivity, now);
                        }
                    }
                    // If we have let the service slide into the background
                    // state, still have some text describing what it is doing
                    // even though the service no longer has an impact.
                    if (adj > SERVICE_ADJ) {
                        app.setAdjType("cch-started-services");
                    }
                }
            }
            // LINT.ThenChange(
            //     ProcStateController.java:ProcessEdge_evaluateStartRequestedServicePolicy)

            // LINT.IfChange(getForegroundServiceCapability)
            if (s.isForeground()) {
                final int fgsType = s.getForegroundServiceType();
                if (s.isFgsAllowedWiu_forCapabilities()) {
                    capabilityFromFGS |=
                            (fgsType & FOREGROUND_SERVICE_TYPE_LOCATION)
                                    != 0 ? PROCESS_CAPABILITY_FOREGROUND_LOCATION : 0;

                    if (roForegroundAudioControl()) { // flag check
                        // TODO(b/335373208) - revisit restriction of FOREGROUND_AUDIO_CONTROL
                        //  when it can be limited to specific FGS types
                        capabilityFromFGS |= PROCESS_CAPABILITY_FOREGROUND_AUDIO_CONTROL;
                    }

                    final boolean enabled = app.getCachedCompatChange(
                            CACHED_COMPAT_CHANGE_CAMERA_MICROPHONE_CAPABILITY);
                    if (enabled) {
                        capabilityFromFGS |=
                                (fgsType & FOREGROUND_SERVICE_TYPE_CAMERA)
                                        != 0 ? PROCESS_CAPABILITY_FOREGROUND_CAMERA : 0;
                        capabilityFromFGS |=
                                (fgsType & FOREGROUND_SERVICE_TYPE_MICROPHONE)
                                        != 0 ? PROCESS_CAPABILITY_FOREGROUND_MICROPHONE : 0;
                    } else {
                        capabilityFromFGS |= PROCESS_CAPABILITY_FOREGROUND_CAMERA
                                | PROCESS_CAPABILITY_FOREGROUND_MICROPHONE;
                    }
                }
            }
            // LINT.ThenChange(CapabilityController.java:getForegroundServiceCapability)
        }

        // LINT.IfChange(computeOomAdjLSP_getHasExternalProcessHandles)
        final ProcessProviderRecordInternal ppr = app.getProviders();
        for (int provi = ppr.numberOfProviders() - 1;
                provi >= 0 && (adj > FOREGROUND_APP_ADJ
                        || schedGroup == SCHED_GROUP_BACKGROUND
                        || procState > PROCESS_STATE_TOP);
                provi--) {
            final ContentProviderRecordInternal cpr = ppr.getProviderInternalAt(provi);
            // If the provider has external (non-framework) process
            // dependencies, ensure that its adjustment is at least
            // FOREGROUND_APP_ADJ.
            if (cpr.getHasExternalProcessHandles()) {
                if (adj > FOREGROUND_APP_ADJ) {
                    adj = FOREGROUND_APP_ADJ;
                    app.setCurRawAdj(adj);
                    schedGroup = SCHED_GROUP_DEFAULT;
                    app.setAdjType("ext-provider");
                    app.setAdjTarget(cpr.name);
                    if (reportDebugMsgs) {
                        reportOomAdjMessageLocked(TAG,
                                "Raise adj to external provider: " + app);
                    }
                }
                if (procState > PROCESS_STATE_IMPORTANT_FOREGROUND) {
                    procState = PROCESS_STATE_IMPORTANT_FOREGROUND;
                    app.setCurRawProcState(procState);
                    if (reportDebugMsgs) {
                        reportOomAdjMessageLocked(TAG,
                                "Raise procstate to external provider: " + app);
                    }
                }
            }
        }
        // LINT.ThenChange(
        //     ProcStateController.java:ProcessEdge_evaluateHasExternalProcessHandlePolicy)

        // LINT.IfChange(computeOomAdjLSP_contentProviderRetainTime)
        if ((ppr.getLastProviderTime() + mOomConstants.mContentProviderRetainTime) > now) {
            if (adj > PREVIOUS_APP_ADJ) {
                adj = PREVIOUS_APP_ADJ;
                schedGroup = SCHED_GROUP_BACKGROUND;
                app.setAdjType("recent-provider");
                if (reportDebugMsgs) {
                    reportOomAdjMessageLocked(TAG,
                            "Raise adj to recent provider: " + app);
                }
                maybeSetProcessFollowUpUpdateLocked(app,
                        ppr.getLastProviderTime() + mOomConstants.mContentProviderRetainTime, now);
            }
            if (procState > PROCESS_STATE_LAST_ACTIVITY) {
                procState = PROCESS_STATE_LAST_ACTIVITY;
                app.setAdjType("recent-provider");
                if (reportDebugMsgs) {
                    reportOomAdjMessageLocked(TAG,
                            "Raise procstate to recent provider: " + app);
                }
                maybeSetProcessFollowUpUpdateLocked(app,
                        ppr.getLastProviderTime() + mOomConstants.mContentProviderRetainTime, now);
            }
        }
        // LINT.ThenChange(
        //     ProcStateController.java:ProcessEdge_evaluateProviderRetainTimePolicy)

        // b/513452568 Inconsistent behavior in ProcStateController:
        // ProcStateController removes the `procState >= PROCESS_STATE_CACHED_EMPTY` condition when
        // promoting the ProcState. Also, it makes the hasClientActivities and isTreatLikeActivity
        // handling independent.
        // LINT.IfChange(computeOomAdjLSP_hasClientActivities)
        if (procState >= PROCESS_STATE_CACHED_EMPTY) {
            if (psr.hasClientActivities()) {
                // This is a cached process, but with client activities.  Mark it so.
                procState = PROCESS_STATE_CACHED_ACTIVITY_CLIENT;
                // LINT.ThenChange(
                //     ProcStateController.java:ProcessEdge_evaluateHasClientActivitiesPolicy)

                app.setAdjType("cch-client-act");

                // LINT.IfChange(computeOomAdjLSP_isTreatLikeActivity)
            } else if (psr.isTreatLikeActivity()) {
                // This is a cached process, but somebody wants us to treat it like it has
                // an activity, okay!
                procState = PROCESS_STATE_CACHED_ACTIVITY;
                // LINT.ThenChange(
                //     ProcStateController.java:ProcessEdge_evaluateTreatLikeActivityPolicy)

                app.setAdjType("cch-as-act");
            }
        }

        // LINT.IfChange(computeOomAdjLSP_traceTreatLikeActivity)
        // Trace the inconsistent behavior with ProcStateController: b/513452568.
        if (ProcessGraph.isTraceEnabled()) {
            int pscProcState = MAX_PROCESS_STATE;
            if (psr.hasClientActivities()) {
                pscProcState = PROCESS_STATE_CACHED_ACTIVITY_CLIENT;
            }
            if (psr.isTreatLikeActivity()) {
                pscProcState = PROCESS_STATE_CACHED_ACTIVITY;
            }
            if (pscProcState != MAX_PROCESS_STATE && pscProcState < procState) {
                app.getProcessNode().addProcStateInconsistentBehavior(
                        INCONSISTENT_BEHAVIOR_CLIENT_ACT_TREAT_LIKE_ACT);
            }
        }
        // LINT.ThenChange(
        //     ProcStateController.java:ProcessEdge_evaluateTreatLikeActivityPolicy|
        //     ProcStateController.java:ProcessEdge_evaluateHasClientActivitiesPolicy)

        if (adj == SERVICE_ADJ) {
            if (doingAll) {
                app.setServiceB(mNewNumAServiceProcs > (mNumServiceProcs / 3));
                mNewNumServiceProcs++;
                if (!app.isServiceB()) {
                    // This service isn't far enough down on the LRU list to
                    // normally be a B service, but if we are low on RAM and it
                    // is large we want to force it down since we would prefer to
                    // keep launcher over it.
                    long lastPssOrRss = mOomConstants.mForceEnablePssProfiling
                            ? app.getLastPss() : app.getLastRss();

                    // RSS is larger than PSS, but the RSS/PSS ratio varies per-process based on how
                    // many shared pages a process uses. The threshold is increased if the flag for
                    // reading RSS instead of PSS is enabled.
                    //
                    // TODO(b/296454553): Tune the second value so that the relative number of
                    // service B is similar before/after this flag is enabled.
                    double thresholdModifier = mOomConstants.mForceEnablePssProfiling
                            ? 1 : mOomConstants.mPssToRssThresholdModifier;
                    double cachedRestoreThreshold =
                            mProcessList.getCachedRestoreThresholdKb() * thresholdModifier;

                    if (!isLastMemoryLevelNormal() && lastPssOrRss >= cachedRestoreThreshold) {
                        app.setServiceHighRam(true);
                        app.setServiceB(true);
                        //Slog.i(TAG, "ADJ " + app + " high ram!");
                    } else {
                        mNewNumAServiceProcs++;
                        //Slog.i(TAG, "ADJ " + app + " not high ram!");
                    }
                } else {
                    app.setServiceHighRam(false);
                }
            }
            if (app.isServiceB()) {
                adj = SERVICE_B_ADJ;
            }
        }

        // apply capability from FGS.
        if (psr.hasForegroundServices()) {
            capability |= capabilityFromFGS;
        }

        capability |= getDefaultCapability(app, procState);
        capability |= getCpuCapability(app, procState, foregroundActivities);
        capability |= getImplicitCpuCapability(app, adj);

        // LINT.IfChange(computeOomAdjLSP_revokeBfslAndAudio)
        // Procstates below BFGS should never have these capabilities.
        if (procState > PROCESS_STATE_BOUND_FOREGROUND_SERVICE) {
            capability &= ~PROCESS_CAPABILITY_BFSL;
            if (Flags.alwaysRevokeAudioCapabilityAboveBfgs()) {
                capability &= ~PROCESS_CAPABILITY_FOREGROUND_AUDIO_CONTROL;
            }
        }
        // LINT.ThenChange(CapabilityController.java:getForegroundServiceCapability)

        // LINT.IfChange(computeOomAdjLSP_isPendingFinishAttach)
        if (app.isPendingFinishAttach()) {
            // If the app is still starting up. We reset the computations to the
            // hardcoded values in setAttachingProcessStatesLSP. This ensures that the app keeps
            // hard-coded default 'startup' oom scores while starting up. When it finishes startup,
            // we'll recompute oom scores based on it's actual hosted components.
            setAttachingProcessStatesLSP(app);
            app.setAdjSeq(mAdjSeq);
            app.setCompletedAdjSeq(app.getAdjSeq());
            return;
        }
        // LINT.ThenChange(ProcStateController.java:evaluateProcState_isPendingFinishAttach)

        // Do final modification to adj.  Everything we do between here and applying
        // the final setAdj must be done in this function, because we will also use
        // it when computing the final cached adj later.  Note that we don't need to
        // worry about this for max adj above, since max adj will always be used to
        // keep it out of the cached values.
        app.setCurCapability(capability);
        app.updateLastInvisibleTime(hasVisibleActivities);
        app.setHasForegroundActivities(foregroundActivities);
        app.setCompletedAdjSeq(mAdjSeq);

        schedGroup = setIntermediateAdjLSP(app, adj, schedGroup);
        setIntermediateProcStateLSP(app, procState);
        setIntermediateSchedGroupLSP(app, schedGroup);
    }

    @GuardedBy({"mServiceLock", "mProcLock"})
    @Override
    public boolean computeServiceHostOomAdjLSP(ConnectionRecordInternal cr,
            ProcessRecordInternal app, ProcessRecordInternal client, long now, boolean dryRun) {
        // LINT.IfChange(computeServiceHostOomAdjLSP_isPendingFinishAttach)
        if (app.isPendingFinishAttach()) {
            // We've set the attaching process state in the setAttachingProcessStatesLSP.
            // Skip it here.
            return false;
        }
        // LINT.ThenChange(
        //     ProcStateController.java:evaluateProcState_ServiceBindingEdge_isPendingFinishAttach)

        if (Flags.fixBoundServiceStateOnClientDeath() && (client.getCurRawAdj() == INVALID_ADJ
                || client.isKilledByAm())) {
            // The client is already dead/dying (INVALID_ADJ / killedByAm), so its state
            // should not be propagated across service binding edges.
            return false;
        }

        boolean updated = false;

        @OomAdjust int clientAdj = client.getCurRawAdj();
        @ProcessState int clientProcState = client.getCurRawProcState();

        final boolean clientIsSystem = clientProcState < PROCESS_STATE_TOP;

        @OomAdjust int adj = app.getCurRawAdj();
        @ProcessState int procState = app.getCurRawProcState();
        @SchedGroup int schedGroup = app.getCurrentSchedulingGroup();
        @ProcessCapability int capability = app.getCurCapability();

        final @OomAdjust int prevRawAdj = adj;
        final @ProcessState int prevProcState = procState;
        final @SchedGroup int prevSchedGroup = schedGroup;
        final @ProcessCapability int prevCapability = capability;

        final boolean reportDebugMsgs = DEBUG || mGlobalState.isDebugEnabled(app);

        if (!dryRun) {
            app.setCurBoundByNonBgRestrictedApp(app.isCurBoundByNonBgRestrictedApp()
                    || client.isCurBoundByNonBgRestrictedApp()
                    || clientProcState <= PROCESS_STATE_BOUND_TOP
                    || (clientProcState == PROCESS_STATE_FOREGROUND_SERVICE
                    && !client.isBackgroundRestricted()));
        }

        boolean trackedProcState = false;

        // We always propagate PROCESS_CAPABILITY_BFSL over bindings here,
        // but, right before actually setting it to the process,
        // we check the final procstate, and remove it if the procsate is below BFGS.
        capability |= getBfslCapabilityFromClient(client);

        capability |= getCpuCapabilitiesFromClient(app, client, cr);

        capability |= getAudioCapabilitiesFromClient(client);

        if (cr.notHasFlag(Context.BIND_WAIVE_PRIORITY)) {
            capability |= getFilterForBindIncludeCapabilities(cr.getFlags())
                    & client.getCurCapability();

            // LINT.IfChange(bindNetworkCapabilities)
            // If an app has network capability by default
            // (by having procstate <= BFGS), then the apps it binds to will get
            // elevated to a high enough procstate anyway to get network unless they
            // request otherwise, so don't propagate the network capability by default
            // in this case unless they explicitly request it.
            if ((client.getCurCapability()
                    & PROCESS_CAPABILITY_POWER_RESTRICTED_NETWORK) != 0) {
                if (clientProcState <= PROCESS_STATE_BOUND_FOREGROUND_SERVICE) {
                    // This is used to grant network access to Expedited Jobs.
                    if (cr.hasFlag(Context.BIND_BYPASS_POWER_NETWORK_RESTRICTIONS)) {
                        capability |= PROCESS_CAPABILITY_POWER_RESTRICTED_NETWORK;
                    }
                } else {
                    capability |= PROCESS_CAPABILITY_POWER_RESTRICTED_NETWORK;
                }
            }
            if ((client.getCurCapability()
                    & PROCESS_CAPABILITY_USER_RESTRICTED_NETWORK) != 0) {
                if (clientProcState <= PROCESS_STATE_IMPORTANT_FOREGROUND) {
                    // This is used to grant network access to User Initiated Jobs.
                    if (cr.hasFlag(Context.BIND_BYPASS_USER_NETWORK_RESTRICTIONS)) {
                        capability |= PROCESS_CAPABILITY_USER_RESTRICTED_NETWORK;
                    }
                }
            }
            // LINT.ThenChange(CapabilityController.java:evaluateNetworkPolicy)

            // LINT.IfChange(computeServiceHostOomAdjLSP_Cached)
            if (clientProcState >= PROCESS_STATE_CACHED_ACTIVITY) {
                // If the other app is cached for any reason, for purposes here
                // we are going to consider it empty.  The specific cached state
                // doesn't propagate except under certain conditions.
                clientProcState = PROCESS_STATE_CACHED_EMPTY;
            }
            // LINT.ThenChange(
            //     ProcStateController.java:evaluateProcState_ServiceBindingEdge_Cached|
            //     ProcStateController.java:ServiceBindingEdge_evaluateTreatLikeActivityPolicy)
            String adjType = null;

            // LINT.IfChange(computeServiceHostOomAdjLSP_BindAllowOomManagement)
            if (cr.hasFlag(Context.BIND_ALLOW_OOM_MANAGEMENT)) {
                // Not doing bind OOM management, so treat
                // this guy more like a started service.
                if (app.getHasShownUi() && !isHomeProcess(app)) {
                    // If this process has shown some UI, let it immediately
                    // go to the LRU list because it may be pretty heavy with
                    // UI stuff.  We'll tag it with a label just to help
                    // debug and understand what is going on.
                    if (adj > clientAdj) {
                        adjType = "cch-bound-ui-services";
                    }

                    if (app.isCached() && dryRun) {
                        // Bail out early, as we only care about the return value for a dryrun.
                        return true;
                    }

                    clientAdj = adj;
                    clientProcState = procState;
                } else {
                    if (now >= (cr.getService().getLastActivity()
                            + mOomConstants.mMaxServiceInactivity)) {
                        // This service has not seen activity within
                        // recent memory, so allow it to drop to the
                        // LRU list if there is no other reason to keep
                        // it around.  We'll also tag it with a label just
                        // to help debug and undertand what is going on.
                        if (adj > clientAdj) {
                            adjType = "cch-bound-services";
                        }
                        clientAdj = adj;
                    }
                }
            }
            // LINT.ThenChange(
            //     ProcStateController.java:evaluateProcState_ServiceBindingEdge_AllowOomManagement)

            if (adj > clientAdj) {
                // If this process has recently shown UI, and the process that is binding to it
                // is less important than a state that can be actively running, then we don't
                // care about the binding as much as we care about letting this process get into
                // the LRU list to be killed and restarted if needed for memory.
                if (app.getHasShownUi() && !isHomeProcess(app)
                        && clientAdj > CACHING_UI_SERVICE_CLIENT_ADJ_THRESHOLD) {
                    if (adj >= CACHED_APP_MIN_ADJ) {
                        adjType = "cch-bound-ui-services";
                    }
                } else {
                    // LINT.IfChange(computeServiceHostOomAdjLSP_BindAboveClient)
                    @OomAdjust int newAdj;
                    @OomAdjust int lbAdj = VISIBLE_APP_ADJ; // lower bound of adj.
                    if (cr.hasFlag(Context.BIND_ABOVE_CLIENT
                            | Context.BIND_IMPORTANT)) {
                        if (clientAdj >= PERSISTENT_SERVICE_ADJ) {
                            newAdj = clientAdj;
                        } else {
                            // Note that INVALID_ADJ < PERSISTENT_SERVICE_ADJ, but we skip all
                            // this logic by returning early on top in that case.
                            // Make this service persistent
                            newAdj = PERSISTENT_SERVICE_ADJ;
                            schedGroup = SCHED_GROUP_DEFAULT;
                            procState = ActivityManager.PROCESS_STATE_PERSISTENT;
                            if (!dryRun) {
                                cr.trackProcState(procState, mAdjSeq);
                            }
                            trackedProcState = true;
                        }
                        // LINT.ThenChange(
                        //     ProcStateController.java:ServiceBindingEdge_evaluatePersistentPolicy)

                    } else if (cr.hasFlag(Context.BIND_NOT_PERCEPTIBLE)
                            && clientAdj <= PERCEPTIBLE_APP_ADJ
                            && adj >= (lbAdj = PERCEPTIBLE_LOW_APP_ADJ)) {
                        newAdj = PERCEPTIBLE_LOW_APP_ADJ;
                    } else if (cr.hasFlag(Context.BIND_ALMOST_PERCEPTIBLE)
                            && cr.notHasFlag(Context.BIND_NOT_FOREGROUND)
                            && clientAdj < PERCEPTIBLE_APP_ADJ
                            && adj >= (lbAdj = PERCEPTIBLE_APP_ADJ)) {
                        // This is for user-initiated jobs.
                        // We use APP_ADJ + 1 here, so we can tell them apart from FGS.
                        newAdj = PERCEPTIBLE_APP_ADJ + 1;
                    } else if (cr.hasFlag(Context.BIND_ALMOST_PERCEPTIBLE)
                            && cr.hasFlag(Context.BIND_NOT_FOREGROUND)
                            && clientAdj < PERCEPTIBLE_APP_ADJ
                            && adj >= (lbAdj = (PERCEPTIBLE_MEDIUM_APP_ADJ + 2))) {
                        // This is for expedited jobs.
                        // We use MEDIUM_APP_ADJ + 2 here, so we can tell apart
                        // EJ and short-FGS.
                        newAdj = PERCEPTIBLE_MEDIUM_APP_ADJ + 2;
                    } else if (cr.hasFlag(Context.BIND_NOT_VISIBLE)
                            && clientAdj < PERCEPTIBLE_APP_ADJ
                            && adj >= (lbAdj = PERCEPTIBLE_APP_ADJ)) {
                        newAdj = PERCEPTIBLE_APP_ADJ;
                    } else if (clientAdj >= PERCEPTIBLE_APP_ADJ) {
                        newAdj = clientAdj;
                    } else if (cr.hasFlag(BIND_TREAT_LIKE_VISIBLE_FOREGROUND_SERVICE)
                            && clientAdj <= VISIBLE_APP_ADJ
                            && adj > VISIBLE_APP_ADJ) {
                        newAdj = VISIBLE_APP_ADJ;
                    } else {
                        if (adj > VISIBLE_APP_ADJ) {
                            // TODO: Is this too limiting for apps bound from TOP?
                            newAdj = Math.max(clientAdj, lbAdj);
                        } else {
                            newAdj = adj;
                        }
                    }

                    if (!client.isCached()) {
                        if (app.isCached() && dryRun) {
                            // Bail out early, as we only care about the return value for a dryrun.
                            return true;
                        }
                    }

                    if (newAdj == clientAdj && app.isolated) {
                        // Make bound isolated processes have slightly worse score than their client
                        newAdj = clientAdj + 1;
                    }

                    if (adj >  newAdj) {
                        adj = newAdj;
                        if (app.setCurRawAdj(adj, dryRun)) {
                            // Bail out early, as we only care about the return value for a dryrun.
                        }
                        adjType = "service";
                    }
                }
            }

            // LINT.IfChange(computeServiceHostOomAdjLSP_TracePersistentPolicy)
            // Trace the inconsistent behavior with ProcStateController: b/523051709.
            if (ProcessGraph.isTraceEnabled()) {
                int pscProcState = MAX_PROCESS_STATE;
                if (client.getCurProcState() <= PROCESS_STATE_PERSISTENT_UI
                        && cr.hasFlag(BIND_ABOVE_CLIENT | BIND_IMPORTANT)) {
                    pscProcState = client.getCurProcState();
                }

                if (pscProcState != MAX_PROCESS_STATE && pscProcState != procState) {
                    app.getProcessNode().addProcStateInconsistentBehavior(
                            INCONSISTENT_BEHAVIOR_PERSISTENT_POLICY);
                }
            }
            // LINT.ThenChange(ProcStateController.java:ServiceBindingEdge_evaluatePersistentPolicy)

            // LINT.IfChange(computeServiceHostOomAdjLSP_BindImportantBackground)
            if (cr.notHasFlag(Context.BIND_NOT_FOREGROUND
                    | Context.BIND_IMPORTANT_BACKGROUND)) {
                // This will treat important bound services identically to
                // the top app, which may behave differently than generic
                // foreground work.
                final int curSchedGroup = client.getCurrentSchedulingGroup();
                if (curSchedGroup > schedGroup) {
                    if (cr.hasFlag(Context.BIND_IMPORTANT)) {
                        schedGroup = curSchedGroup;
                    } else {
                        schedGroup = SCHED_GROUP_DEFAULT;
                    }
                }
                if (clientProcState < PROCESS_STATE_TOP) {
                    // Special handling for above-top states (persistent
                    // processes).  These should not bring the current process
                    // into the top state, since they are not on top.  Instead
                    // give them the best bound state after that.
                    if (cr.hasFlag(BIND_TREAT_LIKE_VISIBLE_FOREGROUND_SERVICE)) {
                        clientProcState = PROCESS_STATE_FOREGROUND_SERVICE;
                    } else if (cr.hasFlag(Context.BIND_FOREGROUND_SERVICE)) {
                        clientProcState = PROCESS_STATE_BOUND_FOREGROUND_SERVICE;
                    } else if (mGlobalState.isAwake()
                            && cr.hasFlag(Context.BIND_FOREGROUND_SERVICE_WHILE_AWAKE)) {
                        clientProcState = PROCESS_STATE_BOUND_FOREGROUND_SERVICE;
                    } else {
                        clientProcState =
                                PROCESS_STATE_IMPORTANT_FOREGROUND;
                    }
                } else if (clientProcState == PROCESS_STATE_TOP) {
                    // Go at most to BOUND_TOP, unless requested to elevate
                    // to client's state.
                    clientProcState = PROCESS_STATE_BOUND_TOP;
                    // When CACHED_COMPAT_CHANGE_PROCESS_CAPABILITY is enabled, whether capabilities
                    // are propagated from the TOP process relies on the BIND_INCLUDE_CAPABILITIES
                    // flag, and this is already considered in preceding code, so within this
                    // specific block we only need to consider the case when the compat change is
                    // disabled.
                    if (!client.getCachedCompatChange(CACHED_COMPAT_CHANGE_PROCESS_CAPABILITY)) {
                        // TOP process passes all capabilities to the service.
                        capability |= client.getCurCapability();
                    }
                }
            } else if (cr.notHasFlag(Context.BIND_IMPORTANT_BACKGROUND)) {
                if (clientProcState < PROCESS_STATE_TRANSIENT_BACKGROUND) {
                    clientProcState =
                            PROCESS_STATE_TRANSIENT_BACKGROUND;
                }
            } else {
                if (clientProcState < PROCESS_STATE_IMPORTANT_BACKGROUND) {
                    clientProcState =
                            PROCESS_STATE_IMPORTANT_BACKGROUND;
                }
            }
            // LINT.ThenChange(
            //     CapabilityController.java:evaluateTopSourcePolicy|
            //     ProcStateController.java:ServiceBindingEdge_evaluateMainPolicy)

            if (cr.hasFlag(Context.BIND_SCHEDULE_LIKE_TOP_APP) && clientIsSystem) {
                schedGroup = SCHED_GROUP_TOP_APP;
                if (dryRun) {
                    if (prevSchedGroup < schedGroup) {
                        // Bail out early, as we only care about the return value for a dryrun.
                        return true;
                    }
                } else {
                    app.setScheduleLikeTopApp(true);
                }
            }

            if (!trackedProcState && !dryRun) {
                cr.trackProcState(clientProcState, mAdjSeq);
            }

            if (procState > clientProcState) {
                procState = clientProcState;
                if (app.setCurRawProcState(procState, dryRun)) {
                    // Bail out early, as we only care about the return value for a dryrun.
                    return true;
                }
                if (adjType == null) {
                    adjType = "service";
                }
            }
            if (procState < PROCESS_STATE_IMPORTANT_BACKGROUND
                    && cr.hasFlag(Context.BIND_SHOWING_UI) && !dryRun) {
                app.setPendingUiClean(true);
            }
            if (adjType != null && !dryRun) {
                app.setAdjType(adjType);
                app.setAdjTypeCode(ActivityManager.RunningAppProcessInfo.REASON_SERVICE_IN_USE);
                app.setAdjSource(client);
                app.setAdjSourceProcState(clientProcState);
                app.setAdjTarget(cr.getService().instanceName);
                if (reportDebugMsgs) {
                    reportOomAdjMessageLocked(TAG, "Raise to " + adjType
                            + ": " + app + ", due to " + client
                            + " adj=" + adj + " procState="
                            + procStateToString(procState));
                }
            }
        }

        // LINT.IfChange(computeServiceHostOomAdjLSP_TreatLikeActivity)
        if (cr.hasFlag(Context.BIND_TREAT_LIKE_ACTIVITY)) {
            if (!dryRun) {
                app.getServices().setTreatLikeActivity(true);
            }
            if (clientProcState <= PROCESS_STATE_CACHED_ACTIVITY
                    && procState > PROCESS_STATE_CACHED_ACTIVITY) {
                // This is a cached process, but somebody wants us to treat it like it has
                // an activity, okay!
                procState = PROCESS_STATE_CACHED_ACTIVITY;
                app.setAdjType("cch-as-act");
            }
        }
        // LINT.ThenChange(
        //     ProcStateController.java:ServiceBindingEdge_evaluateTreatLikeActivityPolicy)
        if (cr.hasFlag(Context.BIND_ADJUST_WITH_ACTIVITY)) {
            if (adj > FOREGROUND_APP_ADJ && cr.isClientActivityVisible()) {
                adj = FOREGROUND_APP_ADJ;
                if (app.setCurRawAdj(adj, dryRun)) {
                    return true;
                }
                if (cr.notHasFlag(Context.BIND_NOT_FOREGROUND)) {
                    if (cr.hasFlag(Context.BIND_IMPORTANT)) {
                        schedGroup = SCHED_GROUP_TOP_APP_BOUND;
                    } else {
                        schedGroup = SCHED_GROUP_DEFAULT;
                    }
                }

                if (!dryRun) {
                    app.setAdjType("service");
                    app.setAdjTypeCode(ActivityManager.RunningAppProcessInfo.REASON_SERVICE_IN_USE);
                    app.setAdjSource(cr.getActivityAdjSource());
                    app.setAdjSourceProcState(procState);
                    app.setAdjTarget(cr.getService().instanceName);
                    if (reportDebugMsgs) {
                        reportOomAdjMessageLocked(TAG,
                                "Raise to service w/activity: " + app);
                    }
                }
            }
        }

        capability |= getDefaultCapability(app, procState);

        // LINT.IfChange(computeServiceHostOomAdjLSP_revokeBfslAndAudio)
        // Procstates below BFGS should never have these capabilities
        if (procState > PROCESS_STATE_BOUND_FOREGROUND_SERVICE) {
            capability &= ~PROCESS_CAPABILITY_BFSL;
            capability &= ~PROCESS_CAPABILITY_FOREGROUND_AUDIO_CONTROL;
        }
        // LINT.ThenChange(CapabilityController.java:evaluateAudioPolicy)
        if (!updated) {
            if (adj < prevRawAdj || procState < prevProcState || schedGroup > prevSchedGroup) {
                updated = true;
            }

            if ((capability != prevCapability)
                    && ((capability & prevCapability) == prevCapability)) {
                updated = true;
            }
        }

        if (dryRun) {
            return updated;
        }
        if (adj < prevRawAdj) {
            schedGroup = setIntermediateAdjLSP(app, adj, schedGroup);
        }
        if (procState < prevProcState) {
            setIntermediateProcStateLSP(app, procState);
        }
        if (schedGroup > prevSchedGroup) {
            setIntermediateSchedGroupLSP(app, schedGroup);
        }
        app.setCurCapability(capability);

        return updated;
    }

    @GuardedBy({"mServiceLock", "mProcLock"})
    @Override
    public boolean computeProviderHostOomAdjLSP(ContentProviderConnectionInternal conn,
            ProcessRecordInternal app, ProcessRecordInternal client, boolean dryRun) {
        // LINT.IfChange(computeProviderHostOomAdjLSP_isPendingFinishAttach)
        if (app.isPendingFinishAttach()) {
            // We've set the attaching process state in the setAttachingProcessStatesLSP.
            // Skip it here.
            return false;
        }
        // LINT.ThenChange(
        //     ProcStateController.java:evaluateProcState_ProviderBindingEdge_isPendingFinishAttach)

        if (client == app) {
            // Being our own client is not interesting.
            return false;
        }

        int clientAdj = client.getCurRawAdj();
        int clientProcState = client.getCurRawProcState();

        int adj = app.getCurRawAdj();
        int procState = app.getCurRawProcState();
        int schedGroup = app.getCurrentSchedulingGroup();
        int capability = app.getCurCapability();

        final int prevRawAdj = adj;
        final int prevProcState = procState;
        final int prevSchedGroup = schedGroup;
        final int prevCapability = capability;

        final boolean reportDebugMsgs = DEBUG || mGlobalState.isDebugEnabled(app);

        // We always propagate PROCESS_CAPABILITY_BFSL to providers here,
        // but, right before actually setting it to the process,
        // we check the final procstate, and remove it if the procsate is below BFGS.
        capability |= getBfslCapabilityFromClient(client);
        capability |= getCpuCapabilitiesFromClient(app, client, conn);

        // LINT.IfChange(computeProviderHostOomAdjLSP_ProcState)
        if (clientProcState >= PROCESS_STATE_CACHED_ACTIVITY) {
            // If the other app is cached for any reason, for purposes here
            // we are going to consider it empty.
            clientProcState = PROCESS_STATE_CACHED_EMPTY;
        }

        if (!dryRun) {
            app.setCurBoundByNonBgRestrictedApp(app.isCurBoundByNonBgRestrictedApp()
                    || client.isCurBoundByNonBgRestrictedApp()
                    || clientProcState <= PROCESS_STATE_BOUND_TOP
                    || (clientProcState == PROCESS_STATE_FOREGROUND_SERVICE
                    && !client.isBackgroundRestricted()));
        }

        String adjType = null;
        if (adj > clientAdj) {
            if (app.getHasShownUi() && !isHomeProcess(app)
                    && clientAdj > PERCEPTIBLE_APP_ADJ) {
                adjType = "cch-ui-provider";
            } else {
                adj = Math.max(clientAdj, FOREGROUND_APP_ADJ);
                if (app.setCurRawAdj(adj, dryRun)) {
                    // Bail out early, as we only care about the return value for a dryrun.
                    return true;
                }
                adjType = "provider";
            }

            if (app.isCached() && !client.isCached() && dryRun) {
                // Bail out early, as we only care about the return value for a dryrun.
                return true;
            }
        }

        if (clientProcState <= PROCESS_STATE_FOREGROUND_SERVICE) {
            if (adjType == null) {
                adjType = "provider";
            }
            if (clientProcState == PROCESS_STATE_TOP) {
                clientProcState = PROCESS_STATE_BOUND_TOP;
            } else {
                clientProcState = PROCESS_STATE_BOUND_FOREGROUND_SERVICE;
            }
        }
        // LINT.ThenChange(ProcStateController.java:evaluateProviderPolicy)

        if (!dryRun) {
            conn.trackProcState(clientProcState, mAdjSeq);
        }
        if (procState > clientProcState) {
            procState = clientProcState;
            if (app.setCurRawProcState(procState, dryRun)) {
                // Bail out early, as we only care about the return value for a dryrun.
                return true;
            }
        }
        if (client.getCurrentSchedulingGroup() > schedGroup) {
            schedGroup = SCHED_GROUP_DEFAULT;
        }
        if (adjType != null && !dryRun) {
            app.setAdjType(adjType);
            app.setAdjTypeCode(ActivityManager.RunningAppProcessInfo.REASON_PROVIDER_IN_USE);
            app.setAdjSource(client);
            app.setAdjSourceProcState(clientProcState);
            app.setAdjTarget(conn.getProvider().name);
            if (reportDebugMsgs) {
                reportOomAdjMessageLocked(TAG, "Raise to " + adjType
                        + ": " + app + ", due to " + client
                        + " adj=" + adj + " procState="
                        + procStateToString(procState));
            }
        }

        // Procstates below BFGS should never have this capability.
        if (procState > PROCESS_STATE_BOUND_FOREGROUND_SERVICE) {
            capability &= ~PROCESS_CAPABILITY_BFSL;
        }

        if (dryRun) {
            if (adj < prevRawAdj || procState < prevProcState || schedGroup > prevSchedGroup) {
                return true;
            }

            if ((capability != prevCapability)
                    && ((capability & prevCapability) == prevCapability)) {
                return true;
            }
        }

        if (adj < prevRawAdj) {
            schedGroup = setIntermediateAdjLSP(app, adj, schedGroup);
        }
        if (procState < prevProcState) {
            setIntermediateProcStateLSP(app, procState);
        }
        if (schedGroup > prevSchedGroup) {
            setIntermediateSchedGroupLSP(app, schedGroup);
        }
        app.setCurCapability(capability);

        return false;
    }

    @Override
    public void configureAdjForZramWriteback(int adj) {
        mZramWritebackOomAdj = adj;
    }

    @Override
    protected int getAdjForZramWriteback() {
        return mZramWritebackOomAdj;
    }

    @GuardedBy({"mServiceLock", "mProcLock"})
    @Override
    public void onZramWritebackStateChanged(@NonNull ProcessRecordInternal app,
            boolean inZramWritebackState) {
        setIntermediateAdjLSP(app, app.getCurRawAdj(), app.getCurrentSchedulingGroup());
        applyOomAdjLSP(app, /* isBatchingOomAdj= */ false);
    }
}
