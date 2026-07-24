/*
 * Copyright (C) 2022 The Android Open Source Project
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

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.UptimeMillisLong;
import android.app.ActivityManager;
import android.content.Intent;
import android.os.Bundle;
import android.os.Trace;
import android.util.ArrayMap;
import android.util.SparseArray;
import android.util.TimeUtils;
import android.util.proto.ProtoOutputStream;

import com.android.internal.annotations.VisibleForTesting;

import dalvik.annotation.optimization.NeverCompile;

import java.io.PrintWriter;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Collection of recent historical broadcasts that are available to be dumped
 * for debugging purposes. Automatically trims itself over time.
 */
public class BroadcastHistory {
    /**
     * The number of top broadcast actions to dump in the summary for a given UID.
     */
    @VisibleForTesting
    static final int TOP_N_INTENTS_TO_DUMP = 5;

    private final int mMaxBroadcastHistory;
    private final int mMaxBroadcastSummaryHistory;
    private final int mMaxSelfBroadcastHistory;
    private final BroadcastConstants mConstants;

    public BroadcastHistory(@NonNull BroadcastConstants constants) {
        mConstants = constants;
        mMaxBroadcastHistory = Math.max(0, constants.MAX_HISTORY_COMPLETE_SIZE);
        mMaxBroadcastSummaryHistory = Math.max(0, constants.MAX_HISTORY_SUMMARY_SIZE);
        mMaxSelfBroadcastHistory = Math.max(0, constants.MAX_SELF_BROADCAST_HISTORY);

        mBroadcastHistory = new BroadcastRecord[mMaxBroadcastHistory];
        mBroadcastSummaryHistory = new Intent[mMaxBroadcastSummaryHistory];
        mSummaryHistoryEnqueueTime = new long[mMaxBroadcastSummaryHistory];
        mSummaryHistoryDispatchTime = new long[mMaxBroadcastSummaryHistory];
        mSummaryHistoryFinishTime = new long[mMaxBroadcastSummaryHistory];
        mSelfBroadcastHistory = new BroadcastRecord[mMaxSelfBroadcastHistory];
    }

    /**
     * List of broadcasts which are being delivered or yet to be delivered.
     */
    private final ArrayList<BroadcastRecord> mPendingBroadcasts = new ArrayList<>();

    /**
     * Historical data of past broadcasts, for debugging.  This is a ring buffer
     * whose last element is at {@code mHistoryNext - 1}.
     */
    final BroadcastRecord[] mBroadcastHistory;
    int mHistoryNext = 0;

    /**
     * Historical data of past self-broadcasts, for debugging.  This is a ring buffer
     * whose last element is at {@code mSelfBroadcastHistoryNext - 1}.
     */
    final BroadcastRecord[] mSelfBroadcastHistory;
    int mSelfBroadcastHistoryNext = 0;

    /**
     * Summary of historical data of past broadcasts, for debugging.  This is a
     * ring buffer whose last element is at {@code mSummaryHistoryNext - 1}.
     */
    final Intent[] mBroadcastSummaryHistory;
    int mSummaryHistoryNext = 0;

    /**
     * Various milestone timestamps of entries in the mBroadcastSummaryHistory ring
     * buffer, also tracked via the mSummaryHistoryNext index.  These are all in wall
     * clock time, not elapsed.
     */
    final long[] mSummaryHistoryEnqueueTime;
    final long[] mSummaryHistoryDispatchTime;
    final long[] mSummaryHistoryFinishTime;

    /**
     * Map of uids to number of pending broadcasts it sent.
     */
    private final SparseArray<ArrayMap<String, Integer>> mPendingBroadcastCountsPerUid =
            new SparseArray<>();

    /**
     * Map of uids to process names to number of pending broadcasts it sent.
     */
    private final SparseArray<ArrayMap<String, Integer>> mPendingBroadcastCountsPerProcess =
            new SparseArray<>();


    void onBroadcastEnqueuedLocked(@NonNull BroadcastRecord r) {
        if (mPendingBroadcasts.add(r)) {
            updatePendingBroadcastCounterAndLogToTrace(r, /* delta= */ 1);
        }
    }

    void onBroadcastFinishedLocked(@NonNull BroadcastRecord r) {
        if (mPendingBroadcasts.remove(r)) {
            updatePendingBroadcastCounterAndLogToTrace(r, /* delta= */ -1);
        }
        addBroadcastToHistoryLocked(r);
    }

    private void updatePendingBroadcastCounterAndLogToTrace(@NonNull BroadcastRecord r,
            int delta) {
        String processName = null;
        int pendingBroadcastCountForSenderProcess = 0;
        if (r.callerApp != null) {
            processName = r.callerApp.processName;
            ArrayMap<String, Integer> processCounts =
                    mPendingBroadcastCountsPerProcess.get(r.callingUid);
            if (processCounts == null) {
                processCounts = new ArrayMap<>();
                mPendingBroadcastCountsPerProcess.put(r.callingUid, processCounts);
            }
            final int newCount = processCounts.getOrDefault(processName, 0) + delta;
            pendingBroadcastCountForSenderProcess = newCount;

            if (newCount <= 0) {
                processCounts.remove(processName);
                if (processCounts.isEmpty()) {
                    mPendingBroadcastCountsPerProcess.remove(r.callingUid);
                }
            } else {
                processCounts.put(processName, newCount);
            }
        }

        ArrayMap<String, Integer> pendingBroadcastCounts =
                mPendingBroadcastCountsPerUid.get(r.callingUid);
        if (pendingBroadcastCounts == null) {
            pendingBroadcastCounts = new ArrayMap<>();
            mPendingBroadcastCountsPerUid.put(r.callingUid, pendingBroadcastCounts);
        }
        final String callerPackage = r.callerPackage == null ? "null" : r.callerPackage;
        final Integer currentCount = pendingBroadcastCounts.get(callerPackage);
        final int newCount = (currentCount == null ? 0 : currentCount) + delta;
        if (newCount == 0) {
            pendingBroadcastCounts.remove(callerPackage);
            if (pendingBroadcastCounts.isEmpty()) {
                mPendingBroadcastCountsPerUid.remove(r.callingUid);
            }
        } else {
            pendingBroadcastCounts.put(callerPackage, newCount);
        }

        Trace.instantForTrack(Trace.TRACE_TAG_ACTIVITY_MANAGER, "Broadcasts pending per uid",
                callerPackage + "/" + r.callingUid + ":" + newCount);
        Trace.traceCounter(Trace.TRACE_TAG_ACTIVITY_MANAGER, "Broadcasts pending",
                mPendingBroadcasts.size());

        // Log the PendingBroadcastUpdated atom if the broadcast is enqueued.
        if (r.callerApp != null) {
            ExcessivePendingBroadcastLogger.onPendingBroadcastCountUpdated(
                    r.callingUid,
                    ActivityManager.processStateAmToProto(r.callerProcState),
                    pendingBroadcastCountForSenderProcess,
                    r.callingPid,
                    processName,
                    mConstants.EXCESSIVE_PENDING_BROADCASTS_PER_SENDER_PROCESS,
                    delta);
        }
    }

    public void addBroadcastToHistoryLocked(@NonNull BroadcastRecord original) {
        // Note sometimes (only for sticky broadcasts?) we reuse BroadcastRecords,
        // So don't change the incoming record directly.
        final BroadcastRecord historyRecord = original.maybeStripForHistory();
        if (mMaxBroadcastHistory <= 0) {
            addSummaryToHistoryLocked(historyRecord);
            return;
        }

        final BroadcastRecord evicted = mBroadcastHistory[mHistoryNext];
        if (evicted != null) {
            addSummaryToHistoryLocked(evicted);
        }

        mBroadcastHistory[mHistoryNext] = historyRecord;
        mHistoryNext = ringAdvance(mHistoryNext, 1, mMaxBroadcastHistory);
    }

    private void addSummaryToHistoryLocked(@NonNull BroadcastRecord r) {
        if (mMaxBroadcastSummaryHistory <= 0) {
            return;
        }
        mBroadcastSummaryHistory[mSummaryHistoryNext] = r.intent;
        mSummaryHistoryEnqueueTime[mSummaryHistoryNext] = r.enqueueClockTime;
        mSummaryHistoryDispatchTime[mSummaryHistoryNext] = r.dispatchClockTime;
        // Derive the wall-clock finish time by adding the monotonic duration
        // (finishTime - dispatchTime) to the wall-clock dispatch time.
        // This ensures the summary duration is accurate even if the system
        // clock changes during execution. Fall back to dispatch time if not finished.
        mSummaryHistoryFinishTime[mSummaryHistoryNext] = (r.finishTime > 0 && r.dispatchTime > 0)
                ? r.dispatchClockTime + (r.finishTime - r.dispatchTime)
                : r.dispatchClockTime;
        mSummaryHistoryNext = ringAdvance(mSummaryHistoryNext, 1, mMaxBroadcastSummaryHistory);
    }

    /**
     * Adds a self-broadcast record to the historical record.
     */
    void addSelfBroadcastToHistoryLocked(@NonNull BroadcastRecord original) {
        if (mMaxSelfBroadcastHistory <= 0) {
            return;
        }
        final BroadcastRecord historyRecord = original.maybeStripForHistory();

        mSelfBroadcastHistory[mSelfBroadcastHistoryNext] = historyRecord;
        mSelfBroadcastHistoryNext = ringAdvance(mSelfBroadcastHistoryNext, 1,
                mMaxSelfBroadcastHistory);
    }

    public int getPendingBroadcastsCount() {
        return mPendingBroadcasts.size();
    }

    int getPendingBroadcastCountForSenderProcess(int uid, @NonNull String processName) {
        final ArrayMap<String, Integer> processCounts = mPendingBroadcastCountsPerProcess.get(uid);
        if (processCounts == null) {
            return 0;
        }
        return processCounts.getOrDefault(processName, 0);
    }

    int getPendingBroadcastCountForSenderUid(int uid) {
        final ArrayMap<String, Integer> countsPerPkg = mPendingBroadcastCountsPerUid.get(uid);
        if (countsPerPkg == null) {
            return 0;
        }
        final int pkgCount = countsPerPkg.size();
        int pendingCount = 0;
        for (int i = 0; i < pkgCount; i++) {
            pendingCount += countsPerPkg.valueAt(i);
        }
        return pendingCount;
    }

    int getPendingBroadcastCountForSenderProcessSince(int uid, @NonNull String processName,
            @UptimeMillisLong long sinceTime) {
        int count = 0;
        final int size = mPendingBroadcasts.size();
        for (int i = 0; i < size; i++) {
            final BroadcastRecord br = mPendingBroadcasts.get(i);
            if (br.callingUid == uid && br.callerApp != null
                    && Objects.equals(br.callerApp.processName, processName)) {
                if (br.enqueueTime >= sinceTime) {
                    count++;
                }
            }
        }
        return count;
    }

    void appendPendingBroadcastsSummaryForUid(@NonNull StringBuilder summary, int uid) {
        final HashMap<String, Integer> actionCounts = new HashMap<>();
        for (int i = 0; i < mPendingBroadcasts.size(); i++) {
            final BroadcastRecord br = mPendingBroadcasts.get(i);
            if (br.callingUid == uid) {
                final String action = br.intent.getAction();
                actionCounts.put(action, actionCounts.getOrDefault(action, 0) + 1);
            }
        }

        if (actionCounts.isEmpty()) {
            return;
        }

        // Sort the entries by count
        final ArrayList<Map.Entry<String, Integer>> sortedActions =
                new ArrayList<>(actionCounts.entrySet());
        sortedActions.sort(Map.Entry.comparingByValue(Comparator.reverseOrder()));

        // Build the summary string
        summary.append(" Top 5 broadcast actions:\n");
        final int limit = Math.min(sortedActions.size(), TOP_N_INTENTS_TO_DUMP);
        for (int i = 0; i < limit; i++) {
            final Map.Entry<String, Integer> entry = sortedActions.get(i);
            summary.append("  ")
                    .append(entry.getKey())
                    .append(": ")
                    .append(entry.getValue());
            if (i < limit - 1) {
                summary.append("\n");
            }
        }
    }

    private int ringAdvance(int x, final int increment, final int ringSize) {
        x += increment;
        if (x < 0) return (ringSize - 1);
        else if (x >= ringSize) return 0;
        else return x;
    }

    @NeverCompile
    public void dumpDebug(@NonNull ProtoOutputStream proto) {
        for (int i = 0; i < mPendingBroadcasts.size(); ++i) {
            final BroadcastRecord r = mPendingBroadcasts.get(i);
            r.dumpDebug(proto, BroadcastQueueProto.PENDING_BROADCASTS);
        }

        if (mMaxBroadcastHistory > 0) {
            int lastIndex = mHistoryNext;
            int ringIndex = lastIndex;
            do {
                // increasing index = more recent entry, and we want to print the most
                // recent first and work backwards, so we roll through the ring backwards.
                ringIndex = ringAdvance(ringIndex, -1, mMaxBroadcastHistory);
                BroadcastRecord r = mBroadcastHistory[ringIndex];
                if (r != null) {
                    r.dumpDebug(proto, BroadcastQueueProto.HISTORICAL_BROADCASTS);
                }
            } while (ringIndex != lastIndex);
        }

        if (mMaxBroadcastSummaryHistory > 0) {
            int lastIndex = mSummaryHistoryNext;
            int ringIndex = lastIndex;
            do {
                ringIndex = ringAdvance(ringIndex, -1, mMaxBroadcastSummaryHistory);
                Intent intent = mBroadcastSummaryHistory[ringIndex];
                if (intent == null) {
                    continue;
                }
                long summaryToken = proto.start(BroadcastQueueProto.HISTORICAL_BROADCASTS_SUMMARY);
                intent.dumpDebug(proto, BroadcastQueueProto.BroadcastSummary.INTENT,
                        false, true, true, false);
                proto.write(BroadcastQueueProto.BroadcastSummary.ENQUEUE_CLOCK_TIME_MS,
                        mSummaryHistoryEnqueueTime[ringIndex]);
                proto.write(BroadcastQueueProto.BroadcastSummary.DISPATCH_CLOCK_TIME_MS,
                        mSummaryHistoryDispatchTime[ringIndex]);
                proto.write(BroadcastQueueProto.BroadcastSummary.FINISH_CLOCK_TIME_MS,
                        mSummaryHistoryFinishTime[ringIndex]);
                proto.end(summaryToken);
            } while (ringIndex != lastIndex);
        }
    }

    @NeverCompile
    public boolean dumpLocked(@NonNull PrintWriter pw, @Nullable String dumpPackage,
            @Nullable String dumpIntentAction,
            @NonNull SimpleDateFormat sdf, boolean dumpAll) {
        boolean needSep = true;
        dumpBroadcastList(pw, sdf, mPendingBroadcasts, dumpIntentAction, dumpAll, "Pending");

        needSep = dumpHistoryListLocked(pw, sdf, dumpPackage, dumpIntentAction, dumpAll,
                needSep, mBroadcastHistory, mHistoryNext, mMaxBroadcastHistory,
                "  Historical broadcasts:", "  Historical Broadcast #");

        needSep = dumpHistoryListLocked(pw, sdf, dumpPackage, dumpIntentAction, dumpAll,
                needSep, mSelfBroadcastHistory, mSelfBroadcastHistoryNext,
                mMaxSelfBroadcastHistory, "  Historical self-broadcasts:",
                "  Historical Self-Broadcast #");

        if (dumpPackage == null && dumpIntentAction == null && mMaxBroadcastSummaryHistory > 0) {
            int historyCount = 0;
            for (BroadcastRecord r : mBroadcastHistory) {
                if (r != null) {
                    historyCount++;
                }
            }
            // Start numbering summary entries from where complete history left off.
            int i = historyCount - 1;

            int lastIndex = mSummaryHistoryNext;
            int ringIndex = lastIndex;
            boolean printed = false;
            int dumpedSummaryCount = 0;

            do {
                ringIndex = ringAdvance(ringIndex, -1, mMaxBroadcastSummaryHistory);
                Intent intent = mBroadcastSummaryHistory[ringIndex];
                if (intent == null) {
                    continue;
                }
                if (!printed) {
                    if (needSep) {
                        pw.println();
                    }
                    needSep = true;
                    pw.println("  Historical broadcasts summary:");
                    printed = true;
                }
                if (!dumpAll && dumpedSummaryCount >= 50) {
                    pw.println("  ...");
                    break;
                }
                dumpedSummaryCount++;
                i++;
                pw.print("  #"); pw.print(i); pw.print(": ");
                pw.println(intent.toShortString(false, true, true, false));
                pw.print("    ");
                TimeUtils.formatDuration(mSummaryHistoryDispatchTime[ringIndex]
                        - mSummaryHistoryEnqueueTime[ringIndex], pw);
                pw.print(" dispatch ");
                TimeUtils.formatDuration(mSummaryHistoryFinishTime[ringIndex]
                        - mSummaryHistoryDispatchTime[ringIndex], pw);
                pw.println(" finish");
                pw.print("    enq=");
                pw.print(sdf.format(new Date(mSummaryHistoryEnqueueTime[ringIndex])));
                pw.print(" disp=");
                pw.print(sdf.format(new Date(mSummaryHistoryDispatchTime[ringIndex])));
                pw.print(" fin=");
                pw.println(sdf.format(new Date(mSummaryHistoryFinishTime[ringIndex])));
                Bundle bundle = intent.getExtras();
                if (bundle != null) {
                    pw.print("    extras: "); pw.println(bundle.toString());
                }
            } while (ringIndex != lastIndex);
        }
        return needSep;
    }

    /**
     * Dumps a list of historical broadcasts from a ring buffer.
     *
     * @param pw The writer to dump to.
     * @param sdf The date format to use for timestamps.
     * @param dumpPackage Optional package name to filter by.
     * @param dumpIntentAction Optional intent action to filter by.
     * @param dumpAll Whether to dump all details.
     * @param needSep Whether a separator (blank line) is needed before printing the header.
     * @param history The ring buffer containing the broadcast records.
     * @param historyNext The next index to write to in the ring buffer.
     * @param historySize The maximum size of the ring buffer.
     * @param header The header string to print for this section.
     * @param entryLabel The label prefix for each historical entry.
     * @return {@code true} if a separator (blank line) is needed before the next section,
     *         {@code false} otherwise.
     */
    @NeverCompile
    private boolean dumpHistoryListLocked(@NonNull PrintWriter pw, @NonNull SimpleDateFormat sdf,
            @Nullable String dumpPackage, @Nullable String dumpIntentAction, boolean dumpAll,
            boolean needSep, @NonNull BroadcastRecord[] history, int historyNext,
            int historySize, @NonNull String header, @NonNull String entryLabel) {
        if (historySize <= 0) {
            return needSep;
        }
        boolean printed = false;
        int i = -1;
        int lastIndex = historyNext;
        int ringIndex = lastIndex;
        do {
            ringIndex = ringAdvance(ringIndex, -1, historySize);
            BroadcastRecord r = history[ringIndex];
            if (r == null) {
                continue;
            }

            i++; // genuine record of some sort even if we're filtering it out
            if (dumpPackage != null && !dumpPackage.equals(r.callerPackage)) {
                continue;
            }
            if (dumpIntentAction != null && !Objects.equals(dumpIntentAction,
                    r.intent.getAction())) {
                continue;
            }
            if (!printed) {
                if (needSep) {
                    pw.println();
                }
                needSep = true;
                pw.println(header);
                printed = true;
            }
            if (dumpIntentAction != null) {
                pw.print(entryLabel);
                pw.print(i); pw.println(":");
                r.dump(pw, "    ", sdf);
                if (!dumpAll) {
                    break;
                }
            } else if (dumpAll) {
                pw.print(entryLabel);
                pw.print(i); pw.println(":");
                r.dump(pw, "    ", sdf);
            } else {
                pw.print("  #"); pw.print(i); pw.print(": "); pw.println(r);
                pw.print("    ");
                pw.println(r.intent.toShortString(false, true, true, false));
                if (r.targetComp != null && r.targetComp != r.intent.getComponent()) {
                    pw.print("    targetComp: "); pw.println(r.targetComp.toShortString());
                }
                Bundle bundle = r.intent.getExtras();
                if (bundle != null) {
                    pw.print("    extras: "); pw.println(bundle.toString());
                }
            }
        } while (ringIndex != lastIndex);
        return needSep;
    }

    private void dumpBroadcastList(@NonNull PrintWriter pw, @NonNull SimpleDateFormat sdf,
            @NonNull ArrayList<BroadcastRecord> broadcasts, @Nullable String dumpIntentAction,
            boolean dumpAll, @NonNull String flavor) {
        pw.print("  "); pw.print(flavor); pw.println(" broadcasts:");
        if (broadcasts.isEmpty()) {
            pw.println("    <empty>");
        } else {
            boolean printedAnything = false;
            for (int idx = broadcasts.size() - 1; idx >= 0; --idx) {
                final BroadcastRecord r = broadcasts.get(idx);
                if (dumpIntentAction != null && !Objects.equals(dumpIntentAction,
                        r.intent.getAction())) {
                    continue;
                }
                pw.print(flavor); pw.print("  broadcast #"); pw.print(idx); pw.println(":");
                r.dump(pw, "    ", sdf);
                printedAnything = true;
                if (dumpIntentAction != null && !dumpAll) {
                    break;
                }
            }
            if (!printedAnything) {
                pw.println("    <no-matches>");
            }
        }
    }
}
