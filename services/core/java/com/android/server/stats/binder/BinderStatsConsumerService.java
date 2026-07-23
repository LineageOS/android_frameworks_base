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

package com.android.server.stats.binder;

import static android.os.binder.flags.Flags.binderStatsV3;

import android.annotation.Hide;
import android.annotation.Nullable;
import android.annotation.PermissionManuallyEnforced;
import android.annotation.RequiresNoPermission;
import android.content.Context;
import android.os.Binder;
import android.os.Build;
import android.os.SystemClock;
import android.os.binder.BinderCallsStats;
import android.os.binder.BinderSpamStats;
import android.os.binder.DroppedBinderStats;
import android.os.binder.IBinderStatsConsumerService;
import android.os.binder.SingleSecondBinderStats;
import android.util.Slog;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.util.FrameworkStatsLog;
import com.android.server.LocalServices;
import com.android.server.SystemService;
import com.android.server.signalcollector.SignalCollectorManagerInternal;

import java.io.FileDescriptor;
import java.io.PrintWriter;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Service that acts as a proxy to statsd for native binder stats.
 *
 * <p>The binder stats are collected in libbinder and sent to this service. This service then
 * forwards the stats to statsd via socket using {@link FrameworkStatsLog} class.
 */
@Hide
public class BinderStatsConsumerService extends IBinderStatsConsumerService.Stub {
    private static final String TAG = "BinderStatsConsumerService";
    private static final boolean DEBUG = false;
    private static final int MAX_STATS_BUFFER_SIZE = 6000;
    static final long AGGREGATION_WINDOW_MS = 60_000; // 1 minute
    private static final int MAX_INCOMING_STATS_ARRAY_LENGTH = 256;
    private static final int MAX_INCOMING_STRING_LENGTH = 256;
    private static final long RATE_LIMIT_TIME_WINDOW_MS = 100;
    private static final int MAX_REPORTED_STATS_IN_TIME_WINDOW = 10;
    private static final long METADATA_REPORT_INTERVAL_MS = 60_000L; // 1 minute
    private static final double MILLIS_TO_HOUR = 3_600_000; // 1 hour

    private static final int[] EMPTY_HISTOGRAM = new int[0];

    @GuardedBy("mFlushLock")
    private long mStartOfCurrentTimeWindowMillis = 0;
    @GuardedBy("mFlushLock")
    private int mReportingCapacityInCurrentTimeWindow = MAX_REPORTED_STATS_IN_TIME_WINDOW;

    // Map to buffer and aggregate stats
    private final ConcurrentHashMap<BinderStatsKey, AidlTargetStats> mStatsBuffer =
            new ConcurrentHashMap<>();
    // Entries are added to this queue when a new AidlTargetStats is created, which occurs the first
    // time stats for a particular (clientUid, callingUid, interface, method) tuple are received.
    // Entries are removed and processed after they have been in the queue for at least
    // AGGREGATION_WINDOW_MS.
    // For every BinderStatsReport in this queue, the corresponding BinderStatsKey and
    // AidlTargetStats must exist in mStatsBuffer.
    private final ConcurrentLinkedQueue<BinderStatsReport> mStatsQueue =
            new ConcurrentLinkedQueue<>();
    // Lock to synchronize flushing of stats.
    private final Object mFlushLock = new Object();
    // Tracks the number of entries in mStatsBuffer.
    // mStatsBufferCount is always equal to mStatsBuffer.size() and mStatsQueue.size().
    private AtomicInteger mStatsBufferCount = new AtomicInteger(0);

    // 5-minute sliding window matrix tracking top 16 spam entries.
    @VisibleForTesting
    final BinderSpamRecordsBuffer mSpamRecordsBuffer = new BinderSpamRecordsBuffer();

    private long mLastMetadataReportTimeMs = 0;
    private final MetadataTracker mMetadataTracker = new MetadataTracker();

    @Nullable private volatile SignalCollectorManagerInternal mSignalCollectorManagerInternal;

    BinderStatsConsumerService() {
    }

    @Override
    @RequiresNoPermission
    public void reportCallStats(BinderCallsStats[] callStatsArray) {
        if (DEBUG) {
            Slog.d(TAG, "reportCallStats");
        }
        if (callStatsArray.length > MAX_INCOMING_STATS_ARRAY_LENGTH) {
            Slog.w(TAG,
                    "Too many call stats received, dropping stats. Count: "
                            + callStatsArray.length);
            return;
        }
        if (getSignalCollectorManagerInternal() != null) {
            getSignalCollectorManagerInternal().reportBinderStats(callStatsArray);
        }

        int callingUid = Binder.getCallingUid();
        for (BinderCallsStats callStats : callStatsArray) {
            if (callStats.interfaceDescriptor.length() > MAX_INCOMING_STRING_LENGTH
                    || callStats.aidlMethod.length() > MAX_INCOMING_STRING_LENGTH) {
                Slog.w(TAG, "Interface descriptor or AIDL method too long, dropping stats.");
                continue;
            }
            FrameworkStatsLog.write(FrameworkStatsLog.BINDER_CALLS_REPORTED, callStats.clientUid,
                    callingUid, callStats.interfaceDescriptor, callStats.aidlMethod,
                    callStats.callCount, callStats.durationSumMicros,
                    callStats.secondsWithAtLeast10Calls, callStats.secondsWithAtLeast50Calls,
                    callStats.callDurationSumSquaredMicros, callStats.cpuTimeCount,
                    callStats.cpuTimeSumMicros, callStats.cpuTimeSumSquaredMicros,
                    /* secondsWithAtLeast125Calls = */ 0,
                    /* secondsWithAtLeast250Calls = */ 0, EMPTY_HISTOGRAM,
                    /* is_blocking_main_thread = */ false, /* client_process_state = */ 0,
                    /* parcelSizeSum = */ 0L,
                    /* parcelsWithAtLeast100KibData = */ 0,
                    /* parcelSizeCount = */ 0);
        }
    }

    @Override
    @RequiresNoPermission
    public void reportSpamStats(BinderSpamStats[] spamStatsArray) {
        if (DEBUG) {
            Slog.d(TAG, "reportSpamStats");
        }
        if (spamStatsArray.length > MAX_INCOMING_STATS_ARRAY_LENGTH) {
            Slog.w(TAG,
                    "Too many spam stats received, dropping stats. Count: "
                            + spamStatsArray.length);
            return;
        }
        int callingUid = Binder.getCallingUid();
        for (BinderSpamStats spamStats : spamStatsArray) {
            if (spamStats.interfaceDescriptor.length() > MAX_INCOMING_STRING_LENGTH
                    || spamStats.aidlMethod.length() > MAX_INCOMING_STRING_LENGTH) {
                Slog.w(TAG, "Interface descriptor or AIDL method too long, dropping spam stats.");
                continue;
            }
            FrameworkStatsLog.write(FrameworkStatsLog.BINDER_SPAM_REPORTED, spamStats.clientUid,
                    callingUid, spamStats.interfaceDescriptor, spamStats.aidlMethod,
                    spamStats.secondsWithAtLeast125Calls, spamStats.secondsWithAtLeast250Calls);
        }
    }

    @Override
    @RequiresNoPermission
    public void reportSecondGranularityStats(
            SingleSecondBinderStats[] singleSecondStatsArray, DroppedBinderStats metadata) {
        reportSecondGranularityStats(
                singleSecondStatsArray, metadata, SystemClock.elapsedRealtime());
    }

    @VisibleForTesting
    void reportSecondGranularityStats(SingleSecondBinderStats[] singleSecondStatsArray,
            DroppedBinderStats metadata, long nowMillis) {
        if (DEBUG) {
            Slog.d(TAG,
                    "reportSecondGranularityStats called with " + singleSecondStatsArray.length
                            + " items");
        }
        if (metadata == null) {
            Slog.wtf(TAG, "DroppedBinderStats is null.");
            return;
        }
        mMetadataTracker.onMetadataReported(metadata);

        if (singleSecondStatsArray.length > MAX_INCOMING_STATS_ARRAY_LENGTH) {
            Slog.wtf(TAG,
                    "Too many stats received in reportSecondGranularityStats. Count: "
                            + singleSecondStatsArray.length);
            return;
        }
        if (getSignalCollectorManagerInternal() != null) {
            getSignalCollectorManagerInternal().reportBinderStats(singleSecondStatsArray);
        }

        int callingUid = Binder.getCallingUid();

    outerLoop:
        for (SingleSecondBinderStats stats : singleSecondStatsArray) {
            if (stats.interfaceDescriptor == null || stats.aidlMethod == null) {
                Slog.wtf(TAG, "Received stats with null interface or method.");
                mMetadataTracker.addInvalidData(stats.callCount);
                continue;
            }
            if (stats.interfaceDescriptor.length() > MAX_INCOMING_STRING_LENGTH
                    || stats.aidlMethod.length() > MAX_INCOMING_STRING_LENGTH) {
                Slog.wtf(TAG, "Interface descriptor or AIDL method too long.");
                mMetadataTracker.addInvalidData(stats.callCount);
                continue;
            }
            if (binderStatsV3()) {
                if (stats.durationBinIndices.length != stats.durationCount) {
                    Slog.wtf(TAG, "Invalid number of duration bin Indices.");
                    mMetadataTracker.addInvalidData(stats.callCount);
                    continue outerLoop;
                }
                for (byte x : stats.durationBinIndices) {
                    if (x < 0 || x > 99) {
                        Slog.wtf(TAG, "Invalid duration bin index.");
                        mMetadataTracker.addInvalidData(stats.callCount);
                        continue outerLoop;
                    }
                }
            }

            BinderStatsKey key =
                    new BinderStatsKey(stats.clientUid, callingUid, stats.interfaceDescriptor,
                            stats.aidlMethod, stats.isBlockingMainThread, stats.clientProcessState);

            // Drop stats if Buffer is full.
            if (!mStatsBuffer.containsKey(key)
                    && mStatsBufferCount.get() >= MAX_STATS_BUFFER_SIZE) {
                mMetadataTracker.addPerMinBufferFull(stats.callCount);
                continue;
            }

            mStatsBuffer.compute(key, (k, v) -> {
                if (v == null) {
                    v = new AidlTargetStats(nowMillis);
                    mStatsQueue.add(new BinderStatsReport(k, v));
                    mStatsBufferCount.incrementAndGet();
                }
                v.add(stats);
                return v;
            });
        }
        maybeFlushOldValues(nowMillis);
    }

    @VisibleForTesting
    void maybeFlushOldValues(long nowMillis) {
        // Keep calling flushStat as long as it returns true.
        while (flushStat(nowMillis)) { /* Continue flushing */ }

        synchronized (mFlushLock) {
            long timeMonitoredMillis = nowMillis - mLastMetadataReportTimeMs;
            if (timeMonitoredMillis >= METADATA_REPORT_INTERVAL_MS) {
                mLastMetadataReportTimeMs = nowMillis;
                reportMetadata(timeMonitoredMillis);
            }
        }
    }

    private boolean flushStat(long nowMillis) {
        BinderStatsReport report = mStatsQueue.peek();
        if (report == null) {
            return false;
        }
        if (nowMillis - report.mStats.mCreationTimestampMs < AGGREGATION_WINDOW_MS) {
            return false;
        }
        synchronized (mFlushLock) {
            if (mStartOfCurrentTimeWindowMillis + RATE_LIMIT_TIME_WINDOW_MS <= nowMillis) {
                mStartOfCurrentTimeWindowMillis = nowMillis;
                mReportingCapacityInCurrentTimeWindow = MAX_REPORTED_STATS_IN_TIME_WINDOW;
            }

            if (mReportingCapacityInCurrentTimeWindow <= 0) {
                return false;
            }
            if (report == mStatsQueue.peek()) {
                mStatsQueue.poll();
                mReportingCapacityInCurrentTimeWindow--;
            } else {
                return false;
            }
        }
        if (mStatsBuffer.remove(report.mKey, report.mStats)) {
            reportStats(report.mKey, report.mStats, nowMillis);
            mStatsBufferCount.decrementAndGet();
        } else {
            Slog.wtf(TAG, "Failed to remove stats from buffer for key: " + report.mKey
                    + " and stats: " + report.mStats);
        }
        return true;
    }

    private void reportStats(BinderStatsKey key, AidlTargetStats aggregatedStats, long nowMillis) {
        if (aggregatedStats.mSecondsWithAtLeast125Calls > 0
                || aggregatedStats.mSecondsWithAtLeast250Calls > 0) {
            FrameworkStatsLog.write(FrameworkStatsLog.BINDER_SPAM_REPORTED, key.clientUid(),
                    key.callingUid(), key.interfaceDescriptor(), key.aidlMethod(),
                    aggregatedStats.mSecondsWithAtLeast125Calls,
                    aggregatedStats.mSecondsWithAtLeast250Calls);
            // record spam stats for bug reports
            mSpamRecordsBuffer.recordSpamEntry(key, aggregatedStats, nowMillis);
        }

        if (aggregatedStats.mDurationCount > 0) {
            FrameworkStatsLog.write(FrameworkStatsLog.BINDER_CALLS_REPORTED, key.clientUid(),
                    key.callingUid(), key.interfaceDescriptor(), key.aidlMethod(),
                    aggregatedStats.mCallCount, aggregatedStats.mDurationMicrosSum,
                    aggregatedStats.mSecondsWithAtLeast10Calls,
                    aggregatedStats.mSecondsWithAtLeast50Calls,
                    aggregatedStats.mDurationMicrosSquaredSum, aggregatedStats.mCpuTimeCount,
                    aggregatedStats.mCpuTimeMicrosSum, aggregatedStats.mCpuTimeMicrosSquaredSum,
                    aggregatedStats.mSecondsWithAtLeast125Calls,
                    aggregatedStats.mSecondsWithAtLeast250Calls,
                    aggregatedStats.getLatencyHistogram(), key.isBlockingMainThread(),
                    key.clientProcessState(), aggregatedStats.mParcelSizeSum,
                    aggregatedStats.mParcelsWithOver100KibData, aggregatedStats.mParcelSizeCount);
            mMetadataTracker.addTotalReported(aggregatedStats.mCallCount);
        }
    }

    @PermissionManuallyEnforced
    @Override
    protected void dump(FileDescriptor fd, PrintWriter pw, String[] args) {
        if (!com.android.internal.util.DumpUtils.checkDumpAndUsageStatsPermission(
                android.app.ActivityThread.currentApplication(), TAG, pw)) {
            return;
        }
        dumpInternal(pw, args);
    }

    @VisibleForTesting
    void dumpInternal(PrintWriter pw, String[] args) {
        if (args != null && args.length > 0 && "--reset".equals(args[0])) {
            reset();
            pw.println("binder_stats_consumer reset.");
            return;
        }

        mSpamRecordsBuffer.dump(pw);
    }

    @VisibleForTesting
    void reset() {
        mStatsBuffer.clear();
        mStatsQueue.clear();
        mStatsBufferCount.set(0);
        mSpamRecordsBuffer.reset();
    }

    /**
     * Get the {@link SignalCollectorManagerInternal} local service if it is available. This method
     * could return null if the local service not published yet, or the service is not enabled at
     * all.
     */
    @Nullable
    private SignalCollectorManagerInternal getSignalCollectorManagerInternal() {
        if (mSignalCollectorManagerInternal == null) {
            mSignalCollectorManagerInternal =
                    LocalServices.getService(SignalCollectorManagerInternal.class);
        }
        return mSignalCollectorManagerInternal;
    }

    private void reportMetadata(long timeMonitoredMillis) {
        mMetadataTracker.report(timeMonitoredMillis);
    }

    /** Lifecycle and related code */
    public static final class Lifecycle extends SystemService {
        private BinderStatsConsumerService mService;

        public Lifecycle(Context context) {
            super(context);
        }

        @Override
        public void onStart() {
            mService = new BinderStatsConsumerService();
            try {
                publishBinderService(Context.BINDER_STATS_CONSUMER_SERVICE, mService);
                if (DEBUG) {
                    Slog.d(TAG, "Published binder_stats_consumer service");
                }
            } catch (Exception e) {
                Slog.e(TAG, "Failed to publish binder_stats_consumer service", e);
            }
        }
    }

    private static class BinderStatsReport {
        final BinderStatsKey mKey;
        final AidlTargetStats mStats;

        BinderStatsReport(BinderStatsKey key, AidlTargetStats stats) {
            mKey = key;
            mStats = stats;
        }
    }

    // Key for the aggregation map
    record BinderStatsKey(int clientUid, int callingUid, String interfaceDescriptor,
            String aidlMethod, boolean isBlockingMainThread, byte clientProcessState) {
        BinderStatsKey {
            Objects.requireNonNull(interfaceDescriptor);
            Objects.requireNonNull(aidlMethod);
        }
    }

    // Mutable container for aggregated stats
    static class AidlTargetStats {
        private static final int HISTOGRAM_FULL_SIZE = 100;
        private static final int SMALL_HISTOGRAM_REPRESENTATION_LENGTH = 16;

        final long mCreationTimestampMs;
        int mCallCount;
        int mDurationCount;
        long mDurationMicrosSum;
        long mDurationMicrosSquaredSum;
        int mCpuTimeCount;
        long mCpuTimeMicrosSum;
        long mCpuTimeMicrosSquaredSum;
        // For spam stats
        int mSecondsWithAtLeast125Calls;
        int mSecondsWithAtLeast250Calls;
        // For call stats
        int mSecondsWithAtLeast10Calls;
        int mSecondsWithAtLeast50Calls;
        long mParcelSizeSum;
        int mParcelsWithOver100KibData;
        int mParcelSizeCount;

        /**
         * Histogram state inlined to avoid object and array overhead.
         *
         * Representation Invariant:
         *
         *   {@code mDurationCount} is the number of samples in the histogram after
         *       addSamplesToHistogram is finished.
         *   If {@code mLatencyHistogramFullCounts == null}:
         *       The samples are stored in {@code mLatencyHistogramSamplesLo} (indices 0-7)
         *           and {@code mLatencyHistogramSamplesHi} (indices 8-15) as 8-bit values.
         *
         *   If {@code mLatencyHistogramFullCounts != null}:
         *       {@code mLatencyHistogramFullCounts} is an int[100] containing bucket counts.
         *       {@code mLatencyHistogramSamplesLo/Hi} are unused (0).
         */
        private long mLatencyHistogramSamplesLo = 0;
        private long mLatencyHistogramSamplesHi = 0;
        private int[] mLatencyHistogramFullCounts;

        AidlTargetStats(long creationTimestampMs) {
            mCreationTimestampMs = creationTimestampMs;
        }

        AidlTargetStats(AidlTargetStats other) {
            mCreationTimestampMs = other.mCreationTimestampMs;
            mCallCount = other.mCallCount;
            mSecondsWithAtLeast125Calls = other.mSecondsWithAtLeast125Calls;
            mSecondsWithAtLeast250Calls = other.mSecondsWithAtLeast250Calls;
            mDurationMicrosSum = other.mDurationMicrosSum;
            mCpuTimeMicrosSum = other.mCpuTimeMicrosSum;
            mParcelSizeSum = other.mParcelSizeSum;
        }

        void add(SingleSecondBinderStats stats) {
            mCallCount += stats.callCount;
            mDurationMicrosSum += stats.durationMicrosSum;
            mDurationMicrosSquaredSum += stats.durationMicrosSquaredSum;
            mCpuTimeCount += stats.cpuTimeCount;
            mCpuTimeMicrosSum += stats.cpuTimeMicrosSum;
            mCpuTimeMicrosSquaredSum += stats.cpuTimeMicrosSquaredSum;

            if (stats.callCount >= 125) {
                mSecondsWithAtLeast125Calls++;
            }
            if (stats.callCount >= 250) {
                mSecondsWithAtLeast250Calls++;
            }
            if (stats.durationCount >= 10) {
                mSecondsWithAtLeast10Calls++;
            }
            if (stats.durationCount >= 50) {
                mSecondsWithAtLeast50Calls++;
            }
            mParcelSizeSum += stats.parcelSizeSum;
            mParcelsWithOver100KibData += stats.parcelsWithOver100KibData;
            mParcelSizeCount += stats.parcelSizeCount;

            if (binderStatsV3()) {
                addSamplesToHistogram(stats.durationBinIndices);
            } else {
                mDurationCount += stats.durationCount;
            }
        }

        private void addSamplesToHistogram(byte[] bucketIndices) {
            if (mLatencyHistogramFullCounts == null
                && mDurationCount + bucketIndices.length > SMALL_HISTOGRAM_REPRESENTATION_LENGTH) {
                expandToFullHistogram();
            }

            if (mLatencyHistogramFullCounts == null) {
                addToBinIndices(bucketIndices);
            } else {
                addToFullHistogram(bucketIndices);
            }
        }

        private void addToFullHistogram(byte[] bucketIndices) {
            for (byte b : bucketIndices) {
                int bucketIndex = (int) b;
                mLatencyHistogramFullCounts[bucketIndex]++;
                mDurationCount++;
            }
        }

        private void addToBinIndices(byte[] bucketIndices) {
            for (int i = 0; i < bucketIndices.length; i++) {
                setDurationSample(mDurationCount++, bucketIndices[i]);
            }
        }

        private byte getDurationSample(int index) {
            int shift = (index % 8) * 8;
            long samples = (index < 8) ? mLatencyHistogramSamplesLo : mLatencyHistogramSamplesHi;
            return (byte) ((samples >> shift) & 0xFF);
        }

        private void setDurationSample(int index, byte value) {
            int shift = (index % 8) * 8;
            long valueLong = (long) (value & 0xFF);
            long mask = ~(0xFFL << shift);
            if (index < 8) {
                mLatencyHistogramSamplesLo = (mLatencyHistogramSamplesLo & mask)
                        | (valueLong << shift);
            } else {
                mLatencyHistogramSamplesHi = (mLatencyHistogramSamplesHi & mask)
                        | (valueLong << shift);
            }
        }

        private void expandToFullHistogram() {
            mLatencyHistogramFullCounts = new int[HISTOGRAM_FULL_SIZE];
            for (int i = 0; i < mDurationCount; i++) {
                mLatencyHistogramFullCounts[(int) getDurationSample(i)]++;
            }
            mLatencyHistogramSamplesLo = 0;
            mLatencyHistogramSamplesHi = 0;
        }

        int[] getLatencyHistogram() {
            if (!binderStatsV3()) {
                return EMPTY_HISTOGRAM;
            }
            if (mLatencyHistogramFullCounts == null) {
                expandToFullHistogram();
            }
            return mLatencyHistogramFullCounts;
        }
    }

    private static class MetadataTracker {
        private static final int INDEX_TOTAL_SEEN = 0;
        private static final int INDEX_QUEUE_FULL = 1;
        private static final int INDEX_BUFFER_FULL = 2;
        private static final int INDEX_DELAYED_STAT = 3;
        private static final int INDEX_INTEGER_OVERFLOW = 4;
        private static final int INDEX_SERVICE_NOT_FOUND = 5;
        private static final int INDEX_INVALID_DATA = 6;
        private static final int INDEX_PER_MIN_BUFFER_FULL = 7;
        private static final int INDEX_JVM_ERROR = 8;
        private static final int INDEX_REPORTING_FAILED = 9;
        private static final int INDEX_TOTAL_REPORTED = 10;
        private static final int NUM_METADATA_INDICES = 11;

        private final java.util.concurrent.atomic.AtomicLongArray mCurrentStatsMetadata =
                new java.util.concurrent.atomic.AtomicLongArray(NUM_METADATA_INDICES);
        private final long[] mLastReportedMetadata = new long[NUM_METADATA_INDICES];

        void onMetadataReported(DroppedBinderStats metadata) {
            mCurrentStatsMetadata.addAndGet(INDEX_TOTAL_SEEN, metadata.totalSeenCount);
            mCurrentStatsMetadata.addAndGet(INDEX_QUEUE_FULL, metadata.queueFullCount);
            mCurrentStatsMetadata.addAndGet(INDEX_BUFFER_FULL, metadata.bufferFullCount);
            mCurrentStatsMetadata.addAndGet(INDEX_DELAYED_STAT, metadata.delayedStatCount);
            mCurrentStatsMetadata.addAndGet(INDEX_INTEGER_OVERFLOW, metadata.integerOverflowCount);
            mCurrentStatsMetadata.addAndGet(INDEX_SERVICE_NOT_FOUND, metadata.serviceNotFoundCount);
            mCurrentStatsMetadata.addAndGet(INDEX_JVM_ERROR, metadata.jvmErrorCount);
            mCurrentStatsMetadata.addAndGet(INDEX_REPORTING_FAILED, metadata.reportingFailedCount);
        }

        void addInvalidData(int count) {
            mCurrentStatsMetadata.addAndGet(INDEX_INVALID_DATA, count);
        }

        void addPerMinBufferFull(int count) {
            mCurrentStatsMetadata.addAndGet(INDEX_PER_MIN_BUFFER_FULL, count);
        }

        void addTotalReported(int count) {
            mCurrentStatsMetadata.addAndGet(INDEX_TOTAL_REPORTED, count);
        }

        void report(long timeMonitoredMillis) {
            // The The scaling factor is decided by the sharding percentage of process and
            // aidl methods. For debug builds, this is 10 as there is 1 in 10 chance that an
            // aidl would be monitored, and for release builds, 1 in 1000.
            // Keep this in sync with getSystemServerSharding and getOtherProcessesSharding in
            // frameworks/native/libs/binder/observer/BinderObserverConfig.cpp
            float scaledtimeMonitoredHrs = (float) (timeMonitoredMillis
                    / (MILLIS_TO_HOUR * (Build.IS_DEBUGGABLE ? 10 : 1000)));
            long[] currentStatsMetadata = new long[NUM_METADATA_INDICES];
            int[] deltas = new int[NUM_METADATA_INDICES];
            boolean shouldReport = false;


            for (int i = 0; i < NUM_METADATA_INDICES; i++) {
                currentStatsMetadata[i] = mCurrentStatsMetadata.get(i);
                deltas[i] = (int) (currentStatsMetadata[i] - mLastReportedMetadata[i]);
                if (deltas[i] > 0) {
                    shouldReport = true;
                }
            }

            if (shouldReport) {
                android.util.Slog.d("BinderStats",
                        "Reporting dropped stats: "
                                + "seen=" + deltas[INDEX_TOTAL_SEEN]
                                + ", total=" + deltas[INDEX_TOTAL_REPORTED] + ", qFull="
                                + deltas[INDEX_QUEUE_FULL] + ", bFull=" + deltas[INDEX_BUFFER_FULL]
                                + ", delayed=" + deltas[INDEX_DELAYED_STAT]
                                + ", overflow=" + deltas[INDEX_INTEGER_OVERFLOW]
                                + ", noSvc=" + deltas[INDEX_SERVICE_NOT_FOUND]
                                + ", badData=" + deltas[INDEX_INVALID_DATA]
                                + ", minBFull=" + deltas[INDEX_PER_MIN_BUFFER_FULL]
                                + ", jvmErr=" + deltas[INDEX_JVM_ERROR]
                                + ", reportFail=" + deltas[INDEX_REPORTING_FAILED]
                                + ", timeMonitoredMillisHrs=" + scaledtimeMonitoredHrs);

                FrameworkStatsLog.write(FrameworkStatsLog.BINDER_STATS_METADATA_REPORTED,
                        deltas[INDEX_TOTAL_SEEN], deltas[INDEX_TOTAL_REPORTED],
                        deltas[INDEX_QUEUE_FULL], deltas[INDEX_BUFFER_FULL],
                        deltas[INDEX_DELAYED_STAT], deltas[INDEX_INTEGER_OVERFLOW],
                        deltas[INDEX_SERVICE_NOT_FOUND], deltas[INDEX_INVALID_DATA],
                        deltas[INDEX_PER_MIN_BUFFER_FULL], deltas[INDEX_JVM_ERROR],
                        deltas[INDEX_REPORTING_FAILED], scaledtimeMonitoredHrs);

                System.arraycopy(currentStatsMetadata, 0, mLastReportedMetadata, 0,
                        NUM_METADATA_INDICES);
            }
        }
    }
}
