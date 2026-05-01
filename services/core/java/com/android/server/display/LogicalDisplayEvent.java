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

package com.android.server.display;

import android.view.DisplayInfo;

import com.android.server.display.feature.flags.Flags;

import java.util.Arrays;

/** Represents {@link LogicalDisplay} events. */
final class LogicalDisplayEvent {
    public static final int LOGICAL_DISPLAY_EVENT_BASE = 0;
    public static final int LOGICAL_DISPLAY_EVENT_ADDED = 1 << 0;
    public static final int LOGICAL_DISPLAY_EVENT_BASIC_CHANGED = 1 << 1;
    public static final int LOGICAL_DISPLAY_EVENT_REMOVED = 1 << 2;
    public static final int LOGICAL_DISPLAY_EVENT_SWAPPED = 1 << 3;
    public static final int LOGICAL_DISPLAY_EVENT_FRAME_RATE_OVERRIDES_CHANGED = 1 << 4;
    public static final int LOGICAL_DISPLAY_EVENT_DEVICE_STATE_TRANSITION = 1 << 5;
    public static final int LOGICAL_DISPLAY_EVENT_HDR_SDR_RATIO_CHANGED = 1 << 6;
    public static final int LOGICAL_DISPLAY_EVENT_CONNECTED = 1 << 7;
    public static final int LOGICAL_DISPLAY_EVENT_DISCONNECTED = 1 << 8;
    public static final int LOGICAL_DISPLAY_EVENT_REFRESH_RATE_CHANGED = 1 << 9;
    public static final int LOGICAL_DISPLAY_EVENT_STATE_CHANGED = 1 << 10;
    public static final int LOGICAL_DISPLAY_EVENT_COMMITTED_STATE_CHANGED = 1 << 11;

    /**
     * Returns the event mask for given diff flag on a dirty display.
     *
     * @param diff The DisplayDeviceInfo.DIFF_* of what actually changed to enable finer-grained
     *     display update listeners
     */
    public static int forDirtyDisplay(int diff) {
        if (diff == DisplayDeviceInfo.DIFF_HDR_SDR_RATIO) {
            // If only the hdr/sdr ratio changed, then send just the event for that case
            return LOGICAL_DISPLAY_EVENT_HDR_SDR_RATIO_CHANGED;
        }
        return LOGICAL_DISPLAY_EVENT_BASIC_CHANGED
                | LOGICAL_DISPLAY_EVENT_REFRESH_RATE_CHANGED
                | LOGICAL_DISPLAY_EVENT_STATE_CHANGED;
    }

    /**
     * Returns the event mask for display property changes.
     *
     * @param hasBasicInfoChanged Whether the basic {@link DisplayInfo} properties have changed.
     * @param diff The DisplayDeviceInfo.DIFF_* of what actually changed to enable finer-grained
     *     display update listeners.
     * @param oldDisplayInfo The old display info.
     * @param newDisplayInfo The new display info.
     */
    public static int forDisplayPropertyChanges(
            boolean hasBasicInfoChanged, int diff, DisplayInfo oldDisplayInfo,
            DisplayInfo newDisplayInfo) {
        // If only the hdr/sdr ratio changed, then send just the event for that case
        if (diff == DisplayDeviceInfo.DIFF_HDR_SDR_RATIO) {
            return LOGICAL_DISPLAY_EVENT_HDR_SDR_RATIO_CHANGED;
        }
        int mask = forNonBasicDisplayPropertyChanges(oldDisplayInfo, newDisplayInfo);
        if (hasBasicInfoChanged) {
            mask |= LOGICAL_DISPLAY_EVENT_BASIC_CHANGED;
        }
        return mask;
    }

    /** Returns the event mask for non-basic display property changes. */
    public static int forNonBasicDisplayPropertyChanges(
            DisplayInfo oldDisplayInfo, DisplayInfo newDisplayInfo) {
        int mask = LOGICAL_DISPLAY_EVENT_BASE;
        if (hasRefreshRateChanges(oldDisplayInfo, newDisplayInfo)) {
            mask |= LOGICAL_DISPLAY_EVENT_REFRESH_RATE_CHANGED;
        }
        if (oldDisplayInfo.state != newDisplayInfo.state) {
            mask |= LOGICAL_DISPLAY_EVENT_STATE_CHANGED;
        }
        if (Flags.committedStateSeparateEvent()
                && oldDisplayInfo.committedState != newDisplayInfo.committedState) {
            mask |= LOGICAL_DISPLAY_EVENT_COMMITTED_STATE_CHANGED;
        }
        return mask;
    }

    /** Returns true if any of the display properties have changed. */
    public static boolean hasDisplayPropertyChanges(
            boolean hasBasicInfoChanged, DisplayInfo oldDisplayInfo, DisplayInfo newDisplayInfo) {
        return hasBasicInfoChanged
                || hasRefreshRateChanges(oldDisplayInfo, newDisplayInfo)
                || oldDisplayInfo.state != newDisplayInfo.state
                || oldDisplayInfo.committedState != newDisplayInfo.committedState;
    }

    /** Returns true if any of the refresh rate properties have changed. */
    public static boolean hasRefreshRateChanges(
            DisplayInfo oldDisplayInfo, DisplayInfo newDisplayInfo) {
        return oldDisplayInfo.getRefreshRate() != newDisplayInfo.getRefreshRate()
                || oldDisplayInfo.appVsyncOffsetNanos != newDisplayInfo.appVsyncOffsetNanos
                || oldDisplayInfo.presentationDeadlineNanos
                        != newDisplayInfo.presentationDeadlineNanos
                || !Arrays.equals(
                        oldDisplayInfo.supportedRefreshRates, newDisplayInfo.supportedRefreshRates);
    }

    /** Converts an event mask to a string. */
    public static String toString(int eventMask) {
        if (eventMask == 0) {
            return "NONE";
        }
        StringBuilder sb = new StringBuilder();
        int remainingEvents = eventMask;
        while (remainingEvents != 0) {
            int nextEvent = Integer.lowestOneBit(remainingEvents);
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append(displayEventToString(nextEvent));
            remainingEvents &= ~nextEvent;
        }
        return sb.toString();
    }

    /** Converts a single event to a string. */
    private static String displayEventToString(int event) {
        return switch (event) {
            case LOGICAL_DISPLAY_EVENT_ADDED -> "added";
            case LOGICAL_DISPLAY_EVENT_DEVICE_STATE_TRANSITION -> "transition";
            case LOGICAL_DISPLAY_EVENT_FRAME_RATE_OVERRIDES_CHANGED -> "framerate_override";
            case LOGICAL_DISPLAY_EVENT_SWAPPED -> "swapped";
            case LOGICAL_DISPLAY_EVENT_REMOVED -> "removed";
            case LOGICAL_DISPLAY_EVENT_HDR_SDR_RATIO_CHANGED -> "hdr_sdr_ratio_changed";
            case LOGICAL_DISPLAY_EVENT_CONNECTED -> "connected";
            case LOGICAL_DISPLAY_EVENT_DISCONNECTED -> "disconnected";
            case LOGICAL_DISPLAY_EVENT_STATE_CHANGED -> "state_changed";
            case LOGICAL_DISPLAY_EVENT_COMMITTED_STATE_CHANGED -> "committed_state_changed";
            case LOGICAL_DISPLAY_EVENT_REFRESH_RATE_CHANGED -> "refresh_rate_changed";
            case LOGICAL_DISPLAY_EVENT_BASIC_CHANGED -> "basic_changed";
            default -> "unknown";
        };
    }

    private LogicalDisplayEvent() {}
}
