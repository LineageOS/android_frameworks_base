/*
 * Copyright (C) 2026 The Android Open Source Project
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

package com.android.server.vibrator;

import android.os.vibrator.BasicPwleSegment;
import android.os.vibrator.PrebakedSegment;
import android.os.vibrator.PresetSegment;
import android.os.vibrator.PrimitiveSegment;
import android.os.vibrator.PwleSegment;
import android.os.vibrator.BeatingSegment;
import android.os.vibrator.StepSegment;
import android.os.vibrator.VibrationEffectSegment;
import android.util.Log;
import android.util.Slog;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * Tracks and logs haptics fallback transitions for debugging efficiently.
 *
 * <p>Supports three levels of logging detail based on the log tag configuration (e.g., {@code adb
 * shell setprop log.tag.VibrationFallbackAdapter <LEVEL>}):
 *
 * <ul>
 *   <li><b>INFO</b> (Default): Logs a single-line concise summary.
 *       <pre>
 *       I/VibrationFallbackAdapter: Fallback applied: Primitive -> PWLE -> Waveform -> OnOff
 *       </pre>
 *   <li><b>DEBUG</b>: Logs the mid-level summary (reasons and start/end states).
 *       <pre>
 *       D/VibrationFallbackAdapter: Fallback(s) applied to vibration effect:
 *         fromState: [Primitive{primitive=CLICK, scale=1.0, delay=0,
 *             delayType=PAUSE}], size: 1, repeatIndex: -1
 *           -> Transition: Primitive -> PWLE -> Waveform
 *           -> [Reasons: Primitive 1 unsupported by hardware,
 *               device lacks CAP_COMPOSE_PWLE_EFFECTS_V2 capability
 *               (converted BasicPWLE to StepSegments)]
 *         toState: [Step{amplitude=0.0, duration=10},
 *             Step{amplitude=1.0, duration=20}], size: 2, repeatIndex: -1
 *       </pre>
 *   <li><b>VERBOSE</b>: Logs the detailed step-by-step transitions.
 *       <pre>
 *       V/VibrationFallbackAdapter: Fallback(s) applied to vibration effect:
 *         fromState: [Primitive{primitive=CLICK, scale=1.0, delay=0,
 *             delayType=PAUSE}], size: 1, repeatIndex: -1
 *           -> [Reasons: Primitive 1 unsupported by hardware]
 *         toState (Intermediate 1): [BasicPwle{startIntensity=0.0,
 *             endIntensity=1.0, startSharpness=0.5, endSharpness=1.0,
 *             duration=50}], size: 1, repeatIndex: -1
 *           -> [Reasons: device lacks CAP_COMPOSE_PWLE_EFFECTS_V2
 *               capability (converted BasicPWLE to StepSegments)]
 *         toState (Final): [Step{amplitude=0.0, duration=10},
 *             Step{amplitude=1.0, duration=20}], size: 2, repeatIndex: -1
 *       </pre>
 * </ul>
 */
final class VibrationFallbackTracker {
    private static final VibrationFallbackTracker NO_OP = new VibrationFallbackTracker();

    private final String mTag;
    private final List<String> mPendingReasons;
    private final List<Transition> mTransitions;
    private RecordedState mInitialState;
    private RecordedState mLastState;

    private VibrationFallbackTracker() {
        mTag = null;
        mPendingReasons = null;
        mTransitions = null;
    }

    private VibrationFallbackTracker(
            String tag, List<VibrationEffectSegment> segments, int repeatIndex) {
        mTag = tag;
        mPendingReasons = new ArrayList<>();
        mTransitions = new ArrayList<>();
        mInitialState = new RecordedState(segments, repeatIndex);
        mLastState = mInitialState;
    }

    /** Creates a tracker if logging is enabled, otherwise returns a no-op instance. */
    static VibrationFallbackTracker forTag(
            String tag, List<VibrationEffectSegment> segments, int repeatIndex) {
        if (Log.isLoggable(tag, Log.INFO)) {
            return new VibrationFallbackTracker(tag, segments, repeatIndex);
        }
        return NO_OP;
    }

    /** Records the current state of the vibration segments list and repeat index. */
    void recordState(List<VibrationEffectSegment> segments, int repeatIndex) {
        if (this == NO_OP) {
            return;
        }
        if (mPendingReasons.isEmpty()) {
            return;
        }
        RecordedState newState = new RecordedState(segments, repeatIndex);
        List<String> reasons = List.copyOf(mPendingReasons);
        mTransitions.add(new Transition(newState, reasons));
        mLastState = newState;
        mPendingReasons.clear();
    }

    /** Adds a reason for a fallback transition. */
    void addReason(String reason) {
        if (this == NO_OP) {
            return;
        }
        mPendingReasons.add(reason);
    }

    /** Records that the vibration was truncated due to overall duration limits. */
    void recordTruncation(long originalDuration, long newDuration) {
        String message =
                "Vibration fallback truncated from "
                        + originalDuration
                        + " ms to "
                        + newDuration
                        + " ms due to overall duration limit.";
        Slog.w(mTag != null ? mTag : "UnknownTrackerTag", message);
        if (this != NO_OP) {
            addReason(
                    "truncated from "
                            + originalDuration
                            + " to "
                            + newDuration
                            + " ms due to duration limit");
        }
    }

    /**
     * Prints the fallback story (either detailed transitions or a simple summary) based on debug
     * level.
     */
    void logIfFallbackApplied() {
        if (this == NO_OP) {
            return;
        }
        if (mTransitions.isEmpty()) {
            return;
        }

        if (Log.isLoggable(mTag, Log.VERBOSE)) {
            Slog.v(mTag, buildDetailedLog());
        } else if (Log.isLoggable(mTag, Log.DEBUG)) {
            Slog.d(mTag, buildSummaryLog());
        } else if (Log.isLoggable(mTag, Log.INFO)) {
            Slog.i(mTag, buildOneLineLog());
        }
    }

    private String buildDetailedLog() {
        StringBuilder sb = new StringBuilder("Fallback(s) applied to vibration effect:\n");
        sb.append("  fromState: ").append(mInitialState).append("\n");
        for (int i = 0; i < mTransitions.size(); i++) {
            Transition t = mTransitions.get(i);
            sb.append("    -> [Reasons: ").append(String.join(", ", t.reasons)).append("]\n");
            if (i == mTransitions.size() - 1) {
                sb.append("  toState (Final): ").append(t.newState).append("\n");
            } else {
                sb.append("  toState (Intermediate ")
                        .append(i + 1)
                        .append("): ")
                        .append(t.newState)
                        .append("\n");
            }
        }
        return sb.toString();
    }

    private String getTransitionChain() {
        List<String> states = new ArrayList<>();
        states.add(mInitialState.getRepresentativeType());
        for (Transition t : mTransitions) {
            states.add(t.newState.getRepresentativeType());
        }
        return String.join(" -> ", states);
    }

    private String buildSummaryLog() {
        StringBuilder sb = new StringBuilder("Fallback(s) applied to vibration effect:\n");
        List<String> allReasons = new ArrayList<>();
        for (Transition t : mTransitions) {
            allReasons.addAll(t.reasons);
        }
        sb.append("  fromState: ").append(mInitialState).append("\n");
        sb.append("    -> Transition: ").append(getTransitionChain()).append("\n");
        sb.append("    -> [Reasons: ")
                .append(String.join(", ", new LinkedHashSet<>(allReasons)))
                .append("]\n");
        sb.append("  toState: ").append(mLastState).append("\n");
        return sb.toString();
    }

    private String buildOneLineLog() {
        return "Fallback applied: " + getTransitionChain();
    }

    private static class RecordedState {
        final List<VibrationEffectSegment> segments;
        final int repeatIndex;

        private RecordedState(List<VibrationEffectSegment> segments, int repeatIndex) {
            // Copy the list structure to avoid tracking in-place mutations
            this.segments = new ArrayList<>(segments);
            this.repeatIndex = repeatIndex;
        }

        private String getRepresentativeType() {
            boolean hasPrimitive = false;
            boolean hasPwle = false;
            boolean hasBasicPwle = false;
            boolean hasStep = false;
            boolean hasPrebaked = false;
            boolean hasPreset = false;
            boolean hasNonBinaryStep = false;
            boolean hasBeating = false;

            for (VibrationEffectSegment segment : segments) {
                if (segment instanceof PrimitiveSegment) {
                    hasPrimitive = true;
                } else if (segment instanceof PwleSegment) {
                    hasPwle = true;
                } else if (segment instanceof BasicPwleSegment) {
                    hasBasicPwle = true;
                } else if (segment instanceof StepSegment) {
                    hasStep = true;
                    float amp = ((StepSegment) segment).getAmplitude();
                    if (amp != 0f && amp != 1f && amp != -1f) {
                        hasNonBinaryStep = true;
                    }
                } else if (segment instanceof PrebakedSegment) {
                    hasPrebaked = true;
                } else if (segment instanceof PresetSegment) {
                    hasPreset = true;
                } else if (segment instanceof BeatingSegment) {
                    hasBeating = true;
                }
            }

            if (hasPrimitive) return "Primitive";
            if (hasPreset) return "Preset";
            if (hasPwle || hasBasicPwle) return "PWLE";
            if (hasBeating) return "Beating";
            if (hasPrebaked) return "Prebaked";
            if (hasStep) {
                return hasNonBinaryStep ? "Waveform" : "OnOff";
            }
            return "Unknown";
        }

        @Override
        public String toString() {
            return segments.toString()
                    + ", size: "
                    + segments.size()
                    + ", repeatIndex: "
                    + repeatIndex;
        }
    }

    private static class Transition {
        final RecordedState newState;
        final List<String> reasons;

        Transition(RecordedState newState, List<String> reasons) {
            this.newState = newState;
            this.reasons = reasons;
        }
    }
}
