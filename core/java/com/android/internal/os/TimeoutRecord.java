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

package com.android.internal.os;

import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.AnrTypes;
import android.app.AnrTypes.AnrType;
import android.app.ApplicationExitInfo;
import android.app.ApplicationExitInfo.SubReason;
import android.os.PerfettoCategories;
import android.os.Trace;
import android.text.TextUtils;
import android.util.Slog;

import com.android.internal.os.anr.AnrLatencyTracker;

import java.io.PrintWriter;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.UUID;

/**
 * A timeout that has triggered on the system.
 *
 * Note on thread-safety: The fields in this object are not thread-safe intentionally.
 * This is because there are only expected races with dumpsys and we prefer to avoid paying for
 * memory barriers (volatile) at the expense of showing a potentially stale value in dumpsys.
 *
 * @hide
 */
public class TimeoutRecord {
    /** Kind of timeout, e.g. BROADCAST_RECEIVER, etc. */
    @IntDef(value = {
            TimeoutKind.INPUT_DISPATCH_NO_FOCUSED_WINDOW,
            TimeoutKind.INPUT_DISPATCH_WINDOW_UNRESPONSIVE,
            TimeoutKind.BROADCAST_RECEIVER,
            TimeoutKind.SERVICE_START,
            TimeoutKind.SERVICE_EXEC,
            TimeoutKind.CONTENT_PROVIDER,
            TimeoutKind.APP_REGISTERED,
            TimeoutKind.SHORT_FGS_TIMEOUT,
            TimeoutKind.JOB_SERVICE,
            TimeoutKind.APP_START,
            TimeoutKind.UNSPECIFIED,
    })

    @Retention(RetentionPolicy.SOURCE)
    public @interface TimeoutKind {
        int INPUT_DISPATCH_NO_FOCUSED_WINDOW = 1;
        int INPUT_DISPATCH_WINDOW_UNRESPONSIVE = 2;
        int BROADCAST_RECEIVER = 3;
        int SERVICE_START = 4;
        int SERVICE_EXEC = 5;
        int CONTENT_PROVIDER = 6;
        int APP_REGISTERED = 7;
        int SHORT_FGS_TIMEOUT = 8;
        int JOB_SERVICE = 9;
        int APP_START = 10;
        int UNSPECIFIED = Integer.MAX_VALUE;
    }

    /**
     * For convenience we use 0 as the indicator for no origination assigned as that tends to be
     * the default value for integers to simplify calling code.
     */
    public static final int NO_ORIGINATION_ID = 0;

    /** Kind of timeout, e.g. BROADCAST_RECEIVER, etc. */
    @TimeoutKind
    public final int mKind;

    /** Reason for the timeout. */
    public String mReason;

    /** System uptime in millis when the timeout was triggered. */
    public final long mEndUptimeMillis;

    /** Latency tracker associated with this instance. */
    public final AnrLatencyTracker mLatencyTracker;

    /** A handle to the timer that expired.  A value of null means "no timer". */
    private Object mExpiredTimer;

    private static final String TAG = "TimeoutRecord";

    /**
     * id provided via {@link #setOriginationId(int)} which is assigned by the client that
     * generated the ANR and is used for internally tracking the ANR.
     */
    private int mOriginationId = NO_ORIGINATION_ID;

    private static final String TRACE_COUNTER_PREFIX = "ErrorId:";
    private static final int TRACE_COUNTER_PLACEHOLDER_VALUE = 1;

    // This is a smaller version of the {@link mErrorId} which is slightly more
    // efficient for transport but provides better uniqueness guarantees than the
    // {@link mOriginationId}.
    private int mAnrId;

    // This represents a unique ID which has the least chance of ID collisions between
    // different devices.
    private UUID mErrorId;

    // Process name for {@link #mPid}
    private String mProcessName;

    // Pid that triggered the ANR
    private int mPid;

    private long mAnrWarningMs;

    private long mExpectedTimeoutMs;
    private long mRealTimeoutMs;

    private boolean mUserPerceptible;

    // App-facing ANR Info.
    ApplicationExitInfo.AnrInfo mAnrInfo;

    private TimeoutRecord(@TimeoutKind int kind, @NonNull String reason, long endUptimeMillis) {
        this.mKind = kind;
        this.mReason = reason;
        this.mEndUptimeMillis = endUptimeMillis;
        this.mLatencyTracker = new AnrLatencyTracker(kind, endUptimeMillis);
        this.mExpiredTimer = null;
        mErrorId = UUID.randomUUID();

        // ANR ID is derived from the ErrorId (UUID) as a consolidated version that works with APIs
        // the goal is for it to be used for public APIs where integers are sent instead of UUIDs
        // inherently there will be a higher chance of collision than UUID based due to the
        // size of integers vs UUIDs.
        // Note: For the ANR IDs we generate we allow any value including negative values to
        // minimize collision odds between different Anr IDs.
        mAnrId = mErrorId.hashCode();
    }

    /**
     * Creates a timeout record with a timeout that may be in the future.
     *
     * @param kind timeout type
     * @param reason human-readable reason for the timeout
     * @param endUptimeMillis time when the timeout will occur
     * @return timeout record
     */
    @NonNull
    public static TimeoutRecord endingAt(
            @TimeoutKind int kind, String reason, long endUptimeMillis) {
        return new TimeoutRecord(kind, reason, endUptimeMillis);
    }

    /**
     * Creates a TimeoutRecord for a specific ANR type.
     *
     * @param reason The reason for the timeout.
     * @param anrType The ANR type.
     * @param endUptimeMillis The uptime in milliseconds when the timeout occurred/will occur.
     * @return A new TimeoutRecord instance.
     */
    @NonNull
    public static TimeoutRecord forAnrType(
            @NonNull String reason, @AnrType int anrType, long endUptimeMillis) {
        TimeoutRecord record =
                TimeoutRecord.endingAt(timeoutKindFor(anrType), reason, endUptimeMillis);
        return record;
    }

    /**
     * Record the timer that expired. The argument is an opaque handle.
     */
    @NonNull
    public TimeoutRecord setExpiredTimer(@Nullable Object handle) {
        mExpiredTimer = handle;
        return this;
    }

    /**
     * Return the expired timer.
     */
    @Nullable
    public Object getExpiredTimer() {
        return mExpiredTimer;
    }

    public void setOriginationId(int originationId) {
        mOriginationId = originationId;
    }

    /**
     * @return the Origination ID which may be provided by clients in case the ANR wants to be
     * internally identified. If none is provided it will default to {@link #NO_ORIGINATION_ID}.
     */
    public int getOriginationId() {
        return mOriginationId;
    }

    /**
     * Used to specify a process where the ANR was originated.
     *
     * @param processName name of ANRing process.
     * @param pid pid of ANRing process.
     */
    public void setAnrProcess(String processName, int pid) {
        mProcessName = processName;
        mPid = pid;
    }

    /**
     * @param warningMs Sets the time elapsed since ANR start until ANR Warning was issued.
     */
    public void setWarningMs(long warningMs) {
        mAnrWarningMs = warningMs;
    }

    /**
     * @param timeoutMs sets the expected timeout for this ANR.
     */
    public void setExpectedTimeoutMs(long timeoutMs) {
        mExpectedTimeoutMs = timeoutMs;
    }

    public void setIsUserPerceptible(boolean userPerceptible) {
        mUserPerceptible = userPerceptible;
    }

    /**
     * @param reason Sets the human readable reason for this ANR.
     */
    public void setReason(String reason) {
        mReason = reason;
    }

    /**
     * @param timeout sets the elapsed time until the timeout for the ANR actually occurred.
     */
    public void setRealTimeoutMs(long timeout) {
        mRealTimeoutMs = timeout;
    }

    /**
     * @return lighter integer version of the {@link #getErrorId()} for communicating
     * with clients.
     */
    public int getAnrId() {
        return mAnrId;
    }

    /**
     * @return Provides the generated unique ID for the ANR originated with
     * {@link #getOriginationId()} which can be used to differentiate between ANRs coming
     * from different devices.
     */
    public @NonNull UUID getErrorId() {
        return mErrorId;
    }

    /**
     * @return ANRing process name, if none was provided returns an empty string.
     */
    public String getProcessName() {
        return mProcessName != null ? mProcessName : "";
    }

    public int getPid() {
        return mPid;
    }

    public @Nullable ApplicationExitInfo.AnrInfo getAnrInfo() {
        return mAnrInfo;
    }

    /**
     * @return the time elapsed since ANR start until ANR Warning was issued.
     */
    public long getWarningMs() {
        return mAnrWarningMs;
    }

    /**
     * @return the expected timeout for this ANR in milliseconds.
     */
    public long getExpectedTimeoutMs() {
        return mExpectedTimeoutMs;
    }

    public long getEndUptimeMillis() {
        return mEndUptimeMillis;
    }

    /**
     * @return human-readable reason for this ANR.
     */
    public String getReason() {
        return mReason != null ? mReason : "";
    }

    /**
     * @return the actual timeout for this ANR in milliseconds.
     */
    public long getRealTimeoutMs() {
        return mRealTimeoutMs;
    }

    /**
     * @return true if the ANR is user perceptible, false otherwise.
     */
    public boolean getIsUserPerceptible() {
        return mUserPerceptible;
    }

    /**
     * Generates and adds the serializable {@link ApplicationExitInfo.AnrInfo} that can be stored
     * on-device.
     */
    public void generateAndAddAnrInfo() {
        ApplicationExitInfo.AnrInfo anrInfo = new ApplicationExitInfo.AnrInfo(
                mAnrId, getAnrType(), mRealTimeoutMs, mUserPerceptible);
        mAnrInfo = anrInfo;
    }

    /**
     * Adds trace points for this ANR, this is expected to be called when ANR has been detected.
     */
    public void traceAnr() {
        // Pushes a counter containing a unique id and a label {@link #TRACE_COUNTER_PREFIX}
        // so that traces can be uniquely identified. We also add the same id to the dropbox entry
        // of the error, so that we can join the trace and the error server-side.
        Trace.traceCounter(Trace.TRACE_TAG_ACTIVITY_MANAGER,
                TRACE_COUNTER_PREFIX + getProcessName() + " " + mPid + "#" + mErrorId.toString(),
                TRACE_COUNTER_PLACEHOLDER_VALUE);

        // Pushes a counter containing an ANR/Watchdog subject and a unique id so that the subject
        // can be uniquely identified.
        Trace.traceCounter(Trace.TRACE_TAG_ACTIVITY_MANAGER,
                TextUtils.formatSimple("Subject(for ErrorId %s):%s", mErrorId, getReason()),
                TRACE_COUNTER_PLACEHOLDER_VALUE);

        // Add trace instant which consolidates all the ANR information.
        com.android.internal.dev.perfetto.sdk.PerfettoTrace
                .instant(PerfettoCategories.ANR_CATEGORY, "ANR Detected")
                .addArg("anrId", mAnrId)
                .addArg("errorId", mErrorId.toString())
                .addArg("anrTimeoutMs", mRealTimeoutMs != 0 ? mRealTimeoutMs : mExpectedTimeoutMs)
                .addArg("pid", mPid)
                .addArg("process", getProcessName())
                .addArg("description", getReason())
                .emit();
    }

    /**
     * Dump the record.
     */
    public void dump(@NonNull PrintWriter pw) {
        pw.println("");
        pw.println("--Timeout Record--");
        pw.println("originationId: " + mOriginationId + " anrId: " + mAnrId
                + " errorId: " + mErrorId);
        pw.println("warningTimeMs: " + mAnrWarningMs + " expectedTimeout: " + mExpectedTimeoutMs
                + " realTimeout: " + getRealTimeoutMs());
        pw.println("endUptimeMs: " + mEndUptimeMillis);
        pw.println("pid: " + mPid + " process: " + getProcessName());
        pw.println("anrType: " + getAnrType());
        pw.println("anrReason: " + getReason());
        pw.println("isUserPerceptible: " + getIsUserPerceptible());
    }

    /**
     * Maps a {@link TimeoutRecord.TimeoutKind} to its corresponding
     * {@link ApplicationExitInfo.SubReason} for ANR (Application Not Responding)
     * events.
     *
     * @return The {@link ApplicationExitInfo.SubReason} corresponding to the
     *         internal {@code mKind}. Returns {@link ApplicationExitInfo#SUBREASON_UNKNOWN}
     *         if the {@code mKind} does not match any known ANR subreason.
     */
    public @SubReason int getAppExitInfoAnrSubreason() {
        return switch (mKind) {
            case TimeoutRecord.TimeoutKind.APP_REGISTERED ->
                    ApplicationExitInfo.SUBREASON_ANR_TYPE_APP_TRIGGERED;
            case TimeoutRecord.TimeoutKind.APP_START ->
                    ApplicationExitInfo.SUBREASON_ANR_TYPE_BIND_APPLICATION;
            case TimeoutRecord.TimeoutKind.BROADCAST_RECEIVER ->
                    ApplicationExitInfo.SUBREASON_ANR_TYPE_BROADCAST_OF_INTENT;
            case TimeoutRecord.TimeoutKind.CONTENT_PROVIDER ->
                    ApplicationExitInfo.SUBREASON_ANR_TYPE_CONTENT_PROVIDER_NOT_RESPONDING;
            case TimeoutRecord.TimeoutKind.SERVICE_EXEC ->
                    ApplicationExitInfo.SUBREASON_ANR_TYPE_EXECUTING_SERVICE;
            case TimeoutRecord.TimeoutKind.SHORT_FGS_TIMEOUT ->
                    ApplicationExitInfo.SUBREASON_ANR_TYPE_FOREGROUND_SHORT_SERVICE_TIMEOUT;
            case TimeoutRecord.TimeoutKind.INPUT_DISPATCH_WINDOW_UNRESPONSIVE ->
                    ApplicationExitInfo.SUBREASON_ANR_TYPE_INPUT_DISPATCHING_TIMEOUT;
            case TimeoutRecord.TimeoutKind.INPUT_DISPATCH_NO_FOCUSED_WINDOW -> ApplicationExitInfo
                    .SUBREASON_ANR_TYPE_INPUT_DISPATCHING_TIMEOUT_NO_FOCUSED_WINDOW;
            case TimeoutRecord.TimeoutKind.JOB_SERVICE ->
                    ApplicationExitInfo.SUBREASON_ANR_TYPE_JOB_SERVICE_START;
            case TimeoutRecord.TimeoutKind.SERVICE_START ->
                    ApplicationExitInfo.SUBREASON_ANR_TYPE_START_FOREGROUND_SERVICE;
            default -> {
                Slog.e(TAG, "Unknown TimeoutKind: " + mKind);
                yield ApplicationExitInfo.SUBREASON_UNKNOWN;
            }
        };
    }

    /**
     * Maps anrType to TimeoutKind.
     */
    public static @TimeoutKind int timeoutKindFor(@AnrType int anrType) {
        return switch (anrType) {
            case AnrTypes.ANR_TYPE_INPUT_DISPATCH_NO_FOCUSED_WINDOW ->
                TimeoutKind.INPUT_DISPATCH_NO_FOCUSED_WINDOW;
            case AnrTypes.ANR_TYPE_INPUT_DISPATCH -> TimeoutKind.INPUT_DISPATCH_WINDOW_UNRESPONSIVE;
            case AnrTypes.ANR_TYPE_BROADCAST_OF_INTENT -> TimeoutKind.BROADCAST_RECEIVER;
            case AnrTypes.ANR_TYPE_START_FOREGROUND_SERVICE -> TimeoutKind.SERVICE_START;
            case AnrTypes.ANR_TYPE_EXECUTE_SERVICE -> TimeoutKind.SERVICE_EXEC;
            case AnrTypes.ANR_TYPE_CONTENT_PROVIDER_NOT_RESPONDING -> TimeoutKind.CONTENT_PROVIDER;
            case AnrTypes.ANR_TYPE_APP_TRIGGERED -> TimeoutKind.APP_REGISTERED;
            case AnrTypes.ANR_TYPE_FOREGROUND_SHORT_SERVICE_TIMEOUT ->
                TimeoutKind.SHORT_FGS_TIMEOUT;
            case AnrTypes.ANR_TYPE_JOB_SERVICE_START -> TimeoutKind.JOB_SERVICE;
            case AnrTypes.ANR_TYPE_APPLICATION_START -> TimeoutKind.APP_START;
            case AnrTypes.ANR_TYPE_OTHER -> TimeoutKind.UNSPECIFIED;
            default -> TimeoutKind.UNSPECIFIED;
        };
    }

    /**
     * Maps a {@link TimeoutRecord.TimeoutKind} to its corresponding {@link AnrTypes.AnrType} for
     * ANR events.
     *
     * @return The {@link AnrTypes.AnrType} corresponding to the internal {@code mKind}. Returns
     *     {@link AnrTypes#ANR_TYPE_OTHER} if the {@code mKind} does not match any known ANR type.
     */
    public @AnrType int getAnrType() {
        return switch (mKind) {
            case TimeoutKind.INPUT_DISPATCH_NO_FOCUSED_WINDOW ->
                    AnrTypes.ANR_TYPE_INPUT_DISPATCH_NO_FOCUSED_WINDOW;
            case TimeoutKind.INPUT_DISPATCH_WINDOW_UNRESPONSIVE -> AnrTypes.ANR_TYPE_INPUT_DISPATCH;
            case TimeoutKind.BROADCAST_RECEIVER -> AnrTypes.ANR_TYPE_BROADCAST_OF_INTENT;
            case TimeoutKind.SERVICE_START -> AnrTypes.ANR_TYPE_START_FOREGROUND_SERVICE;
            case TimeoutKind.SERVICE_EXEC -> AnrTypes.ANR_TYPE_EXECUTE_SERVICE;
            case TimeoutKind.CONTENT_PROVIDER -> AnrTypes.ANR_TYPE_CONTENT_PROVIDER_NOT_RESPONDING;
            case TimeoutKind.APP_REGISTERED -> AnrTypes.ANR_TYPE_APP_TRIGGERED;
            case TimeoutKind.SHORT_FGS_TIMEOUT ->
                    AnrTypes.ANR_TYPE_FOREGROUND_SHORT_SERVICE_TIMEOUT;
            case TimeoutKind.JOB_SERVICE -> AnrTypes.ANR_TYPE_JOB_SERVICE_START;
            case TimeoutKind.APP_START -> AnrTypes.ANR_TYPE_APPLICATION_START;
            default -> {
                Slog.e(TAG, "Unknown TimeoutKind: " + mKind);
                yield AnrTypes.ANR_TYPE_OTHER;
            }
        };
    }
}
