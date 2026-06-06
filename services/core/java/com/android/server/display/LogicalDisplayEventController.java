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

import static com.android.server.display.DisplayGroupEvent.DISPLAY_GROUP_EVENT_ADDED;
import static com.android.server.display.DisplayGroupEvent.DISPLAY_GROUP_EVENT_CHANGED;
import static com.android.server.display.DisplayGroupEvent.DISPLAY_GROUP_EVENT_NONE;
import static com.android.server.display.DisplayGroupEvent.DISPLAY_GROUP_EVENT_REMOVED;
import static com.android.server.display.LogicalDisplayEvent.LOGICAL_DISPLAY_EVENT_BASE;
import static com.android.server.display.LogicalDisplayEvent.LOGICAL_DISPLAY_EVENT_BASIC_CHANGED;
import static com.android.server.display.LogicalDisplayEvent.LOGICAL_DISPLAY_EVENT_CONNECTED;
import static com.android.server.display.LogicalDisplayEvent.LOGICAL_DISPLAY_EVENT_COMMITTED_STATE_CHANGED;
import static com.android.server.display.LogicalDisplayEvent.LOGICAL_DISPLAY_EVENT_DISCONNECTED;
import static com.android.server.display.LogicalDisplayEvent.LOGICAL_DISPLAY_EVENT_FRAME_RATE_OVERRIDES_CHANGED;
import static com.android.server.display.LogicalDisplayEvent.LOGICAL_DISPLAY_EVENT_ADDED;
import static com.android.server.display.LogicalDisplayEvent.LOGICAL_DISPLAY_EVENT_REFRESH_RATE_CHANGED;
import static com.android.server.display.LogicalDisplayEvent.LOGICAL_DISPLAY_EVENT_REMOVED;
import static com.android.server.display.LogicalDisplayEvent.LOGICAL_DISPLAY_EVENT_STATE_CHANGED;
import static com.android.server.display.LogicalDisplayEvent.LOGICAL_DISPLAY_EVENT_SWAPPED;
import static com.android.server.display.LogicalDisplayEvent.LOGICAL_DISPLAY_EVENT_DEVICE_STATE_TRANSITION;
import static com.android.server.display.LogicalDisplayEvent.LOGICAL_DISPLAY_EVENT_HDR_SDR_RATIO_CHANGED;

import android.annotation.NonNull;
import android.text.TextUtils;
import android.util.Slog;
import android.util.SparseBooleanArray;
import android.util.SparseIntArray;
import android.view.DisplayInfo;

import com.android.internal.annotations.VisibleForTesting;
import com.android.server.display.feature.flags.Flags;

import java.io.PrintWriter;
import java.util.Arrays;
/**
 * Responsible for handling {@link LogicalDisplay} and {@link DisplayGroup} events.
 *
 * <p>This controller will keep track of which displays and groups have been updated, using the diff
 * to determine what event types need to be sent in the event masks.
 *
 * <p>The {@link LogicalDisplayMapper} is still responsible for updating and removing the displays
 * and groups, using the event listener to perform operations after the events are sent if necessary
 * (e.g. removing a display and groups from the mapper's internal data structures).
 */
final class LogicalDisplayEventController {
    /**
     * Event mask for {@link DisplayManagerInternal.MultiDisplayListener} clients (WindowManager)
     */
    private static final int DISPLAYS_CHANGED_LISTENER_EVENT_MASK =
            LOGICAL_DISPLAY_EVENT_ADDED
                    | LOGICAL_DISPLAY_EVENT_BASIC_CHANGED
                    | LOGICAL_DISPLAY_EVENT_REMOVED
                    | LOGICAL_DISPLAY_EVENT_STATE_CHANGED;

    private static final int UPDATE_STATE_NEW = 0;
    private static final int UPDATE_STATE_TRANSITION = 1;
    private static final int UPDATE_STATE_UPDATED = 2;

    /**
     * Has an entry for every logical display that the rest of the system has been notified about.
     * The values are any of the {@code UPDATE_STATE_*} constant types.
     */
    private final SparseIntArray mUpdatedLogicalDisplays = new SparseIntArray();

    /**
     * Keeps track of all the display groups that we already told other people about. IOW, if a
     * display group is in this array, then we *must* send change and remove notifications for it
     * because other components know about them. Also, what this array stores is a change counter
     * for each group, so we know if the group itself has changes since we last sent out a
     * notification. See {@link DisplayGroup#getChangeCountLocked}.
     */
    private final SparseIntArray mUpdatedDisplayGroups = new SparseIntArray();

    /** Used to track events that need to be sent out. */
    private final SparseIntArray mLogicalDisplaysToUpdate = new SparseIntArray();

    /** Used to track events that need to be sent out. */
    private final SparseIntArray mDisplayGroupsToUpdate = new SparseIntArray();

    /** Cache whether or not the display was enabled on the last update. */
    private final SparseBooleanArray mDisplaysEnabledCache = new SparseBooleanArray();

    /** Temporary display info, used for comparing display configurations. */
    private final DisplayInfo mTempDisplayInfo = new DisplayInfo();

    private final Listener mListener;

    LogicalDisplayEventController(@NonNull Listener listener) {
        mListener = listener;
    }

    /**
     * Returns true if the display was previously updated by
     * {@link #updateLogicalDisplayStateLocked} or {@link #setIsInTransitionLocked}.
     */
    boolean wasDisplayPreviouslyUpdatedLocked(int displayId) {
        return mUpdatedLogicalDisplays.get(displayId, UPDATE_STATE_NEW) != UPDATE_STATE_NEW;
    }

    // TODO(b/377856043): Remove this once display_event_controller_enabled is enabled.
    boolean isDisplayStateInTransitionLocked(int displayId) {
        return mUpdatedLogicalDisplays.get(displayId, UPDATE_STATE_NEW) == UPDATE_STATE_TRANSITION;
    }

    // TODO(b/377856043): Remove this once display_event_controller_enabled is enabled.
    void setDisplayStateUpdatedLocked(int displayId) {
        mUpdatedLogicalDisplays.put(displayId, UPDATE_STATE_UPDATED);
    }

    /**
     * Marks the given display as being in transition.
     *
     * <p>This will cause a {@link #LOGICAL_DISPLAY_EVENT_DEVICE_STATE_TRANSITION} event to be sent
     * out when {@link #updateLogicalDisplayStateLocked} is called.
     */
    void setDisplayStateInTransitionLocked(int displayId) {
        mUpdatedLogicalDisplays.put(displayId, UPDATE_STATE_TRANSITION);
    }

    // TODO(b/377856043): Remove this once display_event_controller_enabled is enabled.
    void removeDisplayStateLocked(int displayId) {
        mUpdatedLogicalDisplays.delete(displayId);
    }

    // TODO(b/377856043): Remove this once display_event_controller_enabled is enabled.
    boolean wasDisplayPreviouslyEnabledLocked(int displayId) {
        return mDisplaysEnabledCache.get(displayId);
    }

    // TODO(b/377856043): Remove this once display_event_controller_enabled is enabled.
    void setDisplayEnabledLocked(int displayId) {
        mDisplaysEnabledCache.put(displayId, true);
    }

    // TODO(b/377856043): Remove this once display_event_controller_enabled is enabled.
    void removeDisplayEnabledLocked(int displayId) {
        mDisplaysEnabledCache.delete(displayId);
    }

    // TODO(b/377856043): Remove this once display_event_controller_enabled is enabled.
    boolean wasDisplayGroupPreviouslyUpdatedLocked(int groupId) {
        return mUpdatedDisplayGroups.indexOfKey(groupId) > -1;
    }

    // TODO(b/377856043): Remove this once display_event_controller_enabled is enabled.
    int getDisplayGroupPreviousChangeCountLocked(int groupId) {
        return mUpdatedDisplayGroups.get(groupId);
    }

    // TODO(b/377856043): Remove this once display_event_controller_enabled is enabled.
    void setDisplayGroupChangeCountLocked(int groupId, int changeCount) {
        mUpdatedDisplayGroups.put(groupId, changeCount);
    }

    // TODO(b/377856043): Remove this once display_event_controller_enabled is enabled.
    void removeDisplayGroupChangeCountLocked(int groupId) {
        mUpdatedDisplayGroups.delete(groupId);
    }

    // TODO(b/377856043): Remove this once display_event_controller_enabled is enabled.
    boolean hasPendingDisplaysChangedEventLocked() {
        for (int i = mLogicalDisplaysToUpdate.size() - 1; i >= 0; --i) {
            final int eventMask = mLogicalDisplaysToUpdate.valueAt(i);
            final int eventsToDispatch = DISPLAYS_CHANGED_LISTENER_EVENT_MASK & eventMask;
            if (eventsToDispatch != 0) {
                return true;
            }
        }
        return false;
    }

    // TODO(b/377856043): Remove this once display_event_controller_enabled is enabled.
    int getPendingDisplayEventMaskLocked(int displayId) {
        return mLogicalDisplaysToUpdate.get(displayId, LOGICAL_DISPLAY_EVENT_BASE);
    }

    // TODO(b/377856043): Remove this once display_event_controller_enabled is enabled.
    void setDisplayEventMaskLocked(int displayId, int eventMask) {
        mLogicalDisplaysToUpdate.put(displayId, eventMask);
    }

    // TODO(b/377856043): Remove this once display_event_controller_enabled is enabled.
    void setDisplayGroupEventLocked(int groupId, int event) {
        mDisplayGroupsToUpdate.put(groupId, event);
    }

    // TODO(b/377856043): Remove this once display_event_controller_enabled is enabled.
    SparseIntArray getPendingDisplayGroupEventsLocked() {
        return mDisplayGroupsToUpdate;
    }

    // TODO(b/377856043): Remove this once display_event_controller_enabled is enabled.
    SparseIntArray getPendingLogicalDisplayEventsLocked() {
        return mLogicalDisplaysToUpdate;
    }

    // TODO(b/377856043): Remove this once display_event_controller_enabled is enabled.
    void clearPendingEventsLocked() {
        mDisplayGroupsToUpdate.clear();
        mLogicalDisplaysToUpdate.clear();
    }

    /**
     * Updates the logical display state for the given display.
     *
     * @param display The logical display to update.
     * @param oldDisplayInfo The old display info for the logical display.
     * @param oldNonOverrideDisplayInfo The old non-override display info for the logical display.
     * @param diff The DisplayDeviceInfo.DIFF_* of what actually changed to enable finer-grained
     *     display update listeners
     * @param wasDirty Whether the display is dirty flag was set before the update.
     * @return True if the update was completed, false if a second update call is needed.
     */
    public boolean updateLogicalDisplayStateLocked(LogicalDisplay display,
            DisplayInfo oldDisplayInfo, DisplayInfo oldNonOverrideDisplayInfo, int diff,
            boolean wasDirty) {
        boolean isUpdateComplete = true;
        final int displayId = display.getDisplayIdLocked();
        final DisplayInfo newDisplayInfo = display.getDisplayInfoLocked();
        final int updateState = mUpdatedLogicalDisplays.get(displayId, UPDATE_STATE_NEW);
        final boolean wasPreviouslyUpdated = updateState != UPDATE_STATE_NEW;
        final boolean wasPreviouslyEnabled = mDisplaysEnabledCache.get(displayId);
        final boolean isCurrentlyEnabled = display.isEnabledLocked();
        int eventMask = mLogicalDisplaysToUpdate.get(displayId, LOGICAL_DISPLAY_EVENT_BASE);
        boolean hasBasicInfoChanged =
                !oldDisplayInfo.equals(newDisplayInfo, /* compareOnlyBasicChanges */ true);

        // The display is no longer valid and needs to be removed.
        if (!display.isValidLocked()) {
            if (wasPreviouslyUpdated) {
                if (mDisplaysEnabledCache.get(displayId)) {
                    // We still need to send LOGICAL_DISPLAY_EVENT_DISCONNECTED
                    isUpdateComplete = false;
                    eventMask |= LOGICAL_DISPLAY_EVENT_REMOVED;
                } else {
                    // This display never left this class, safe to remove without notification
                    mUpdatedLogicalDisplays.delete(displayId);
                    eventMask |= LOGICAL_DISPLAY_EVENT_DISCONNECTED;
                }
            }

        // The display is new.
        } else if (!wasPreviouslyUpdated) {
            // We still need to send LOGICAL_DISPLAY_EVENT_ADDED
            isUpdateComplete = false;
            eventMask |= LOGICAL_DISPLAY_EVENT_CONNECTED;

        // Underlying displays device has changed to a different one.
        } else if (!TextUtils.equals(oldDisplayInfo.uniqueId, newDisplayInfo.uniqueId)) {
            eventMask |= LOGICAL_DISPLAY_EVENT_SWAPPED;

        // Something about the display device has changed.
        } else if (wasPreviouslyEnabled != isCurrentlyEnabled) {
            eventMask |= isCurrentlyEnabled
                    ? LOGICAL_DISPLAY_EVENT_ADDED
                    : LOGICAL_DISPLAY_EVENT_REMOVED;

        // Something about the display state has changed.
        } else if (wasDirty) {
            eventMask |= LogicalDisplayEvent.forDirtyDisplay(diff);

        // Something about the display info has changed.
        } else if (LogicalDisplayEvent.hasDisplayPropertyChanges(
                hasBasicInfoChanged, oldDisplayInfo, newDisplayInfo)) {
            eventMask |= LogicalDisplayEvent.forDisplayPropertyChanges(hasBasicInfoChanged,
                    diff, oldDisplayInfo, newDisplayInfo);

        // The display is involved in a display layout transition
        } else if (updateState == UPDATE_STATE_TRANSITION) {
            eventMask |= LOGICAL_DISPLAY_EVENT_DEVICE_STATE_TRANSITION;

        // Display frame rate overrides changed.
        } else if (!display.getPendingFrameRateOverrideUids().isEmpty()) {
            eventMask |= LOGICAL_DISPLAY_EVENT_FRAME_RATE_OVERRIDES_CHANGED;

        // Non-override display values changed.
        } else {
            // While application shouldn't know nor care about the non-overridden info, we
            // still need to let WindowManager know so it can update its own internal state for
            // things like display cutouts.
            display.getNonOverrideDisplayInfoLocked(mTempDisplayInfo);
            if (!oldNonOverrideDisplayInfo.equals(
                    mTempDisplayInfo, /* compareOnlyBasicChanges */ true)) {
                eventMask |= LOGICAL_DISPLAY_EVENT_BASIC_CHANGED;
            }
            eventMask |= LogicalDisplayEvent.forNonBasicDisplayPropertyChanges(
                    oldNonOverrideDisplayInfo, mTempDisplayInfo);
        }

        mLogicalDisplaysToUpdate.put(displayId, eventMask);
        if (display.isValidLocked()) {
            // Only set updated state if we're not removing the display.
            mUpdatedLogicalDisplays.put(displayId, UPDATE_STATE_UPDATED);
        }
        return isUpdateComplete;
    }

    /** Updates the state for the given display group. */
    public void updateDisplayGroupStateLocked(DisplayGroup group) {
        final int groupId = group.getGroupId();
        final boolean wasPreviouslyUpdated = mUpdatedDisplayGroups.indexOfKey(groupId) > -1;
        final int previousChangeCount = mUpdatedDisplayGroups.get(groupId);

        if (group.isEmptyLocked()) {
            mUpdatedDisplayGroups.delete(groupId);
        } else {
            mUpdatedDisplayGroups.put(groupId, group.getChangeCountLocked());
        }

        int event = DisplayGroupEvent.forDisplayGroup(group, wasPreviouslyUpdated,
                previousChangeCount);
        if (event != DISPLAY_GROUP_EVENT_NONE) {
            mDisplayGroupsToUpdate.put(groupId, event);
        }
    }

    /** Sends all pending events for all displays and display groups. */
    public void sendPendingEventsLocked() {
        // Send the multi-display listener updates, here the order of the events does not matter,
        // since we have only single event whenever any change like addition/removal/update happens.
        sendPendingDisplaysChangedLocked();

        // Send the display and display group updates in order by message type. This is important
        // to ensure that addition and removal notifications happen in the right order.
        sendPendingLogicalDisplayEventsLocked(LOGICAL_DISPLAY_EVENT_DEVICE_STATE_TRANSITION);
        sendPendingDisplayGroupEventsLocked(DISPLAY_GROUP_EVENT_ADDED);
        if (Flags.enableDisplayEventMerging()) {
            sendPendingLogicalDisplayEventsLocked(
                    LOGICAL_DISPLAY_EVENT_REMOVED
                            | LOGICAL_DISPLAY_EVENT_DISCONNECTED
                            | LOGICAL_DISPLAY_EVENT_BASIC_CHANGED
                            | LOGICAL_DISPLAY_EVENT_REFRESH_RATE_CHANGED
                            | LOGICAL_DISPLAY_EVENT_STATE_CHANGED
                            | LOGICAL_DISPLAY_EVENT_COMMITTED_STATE_CHANGED
                            | LOGICAL_DISPLAY_EVENT_FRAME_RATE_OVERRIDES_CHANGED
                            | LOGICAL_DISPLAY_EVENT_SWAPPED
                            | LOGICAL_DISPLAY_EVENT_CONNECTED
                            | LOGICAL_DISPLAY_EVENT_ADDED
                            | LOGICAL_DISPLAY_EVENT_HDR_SDR_RATIO_CHANGED);
        } else {
            sendPendingLogicalDisplayEventsLocked(LOGICAL_DISPLAY_EVENT_REMOVED);
            sendPendingLogicalDisplayEventsLocked(LOGICAL_DISPLAY_EVENT_DISCONNECTED);
            sendPendingLogicalDisplayEventsLocked(LOGICAL_DISPLAY_EVENT_BASIC_CHANGED);
            sendPendingLogicalDisplayEventsLocked(LOGICAL_DISPLAY_EVENT_REFRESH_RATE_CHANGED);
            sendPendingLogicalDisplayEventsLocked(LOGICAL_DISPLAY_EVENT_STATE_CHANGED);
            sendPendingLogicalDisplayEventsLocked(LOGICAL_DISPLAY_EVENT_COMMITTED_STATE_CHANGED);
            sendPendingLogicalDisplayEventsLocked(
                LOGICAL_DISPLAY_EVENT_FRAME_RATE_OVERRIDES_CHANGED);
            sendPendingLogicalDisplayEventsLocked(LOGICAL_DISPLAY_EVENT_SWAPPED);
            sendPendingLogicalDisplayEventsLocked(LOGICAL_DISPLAY_EVENT_CONNECTED);
            sendPendingLogicalDisplayEventsLocked(LOGICAL_DISPLAY_EVENT_ADDED);
            sendPendingLogicalDisplayEventsLocked(LOGICAL_DISPLAY_EVENT_HDR_SDR_RATIO_CHANGED);
        }
        sendPendingDisplayGroupEventsLocked(DISPLAY_GROUP_EVENT_CHANGED);
        sendPendingDisplayGroupEventsLocked(DISPLAY_GROUP_EVENT_REMOVED);

        // Clear all pending events for all displays and display groups.
        mLogicalDisplaysToUpdate.clear();
        mDisplayGroupsToUpdate.clear();
    }

    private void sendPendingDisplaysChangedLocked() {
        // We should notify if any display has changes in DISPLAYS_CHANGED_LISTENER_EVENT_MASK
        boolean hasChangesToNotify = false;
        for (int i = mLogicalDisplaysToUpdate.size() - 1; i >= 0; --i) {
            final int eventMask = mLogicalDisplaysToUpdate.valueAt(i);
            final int eventsToDispatch = DISPLAYS_CHANGED_LISTENER_EVENT_MASK & eventMask;
            if (eventsToDispatch != 0) {
                hasChangesToNotify = true;
                break;
            }
        }
        if (hasChangesToNotify) {
            mListener.onDisplaysChangedLocked();
        }
    }

    private void sendPendingLogicalDisplayEventsLocked(int eventMask) {
        for (int i = mLogicalDisplaysToUpdate.size() - 1; i >= 0; --i) {
            final int logicalDisplayEventMask = mLogicalDisplaysToUpdate.valueAt(i);
            final int eventsToDispatch = eventMask & logicalDisplayEventMask;
            if (eventsToDispatch == 0) {
                continue;
            }

            final int displayId = mLogicalDisplaysToUpdate.keyAt(i);

            if ((eventsToDispatch & LOGICAL_DISPLAY_EVENT_ADDED) != 0) {
                mDisplaysEnabledCache.put(displayId, true);
            } else if ((eventsToDispatch & LOGICAL_DISPLAY_EVENT_REMOVED) != 0) {
                mDisplaysEnabledCache.delete(displayId);
            }

            mListener.onLogicalDisplayEventLocked(displayId, eventsToDispatch);
        }
    }

    private void sendPendingDisplayGroupEventsLocked(int event) {
        for (int i = mDisplayGroupsToUpdate.size() - 1; i >= 0; --i) {
            final int groupEvent = mDisplayGroupsToUpdate.valueAt(i);
            if (groupEvent != event) {
                continue;
            }
            final int groupId = mDisplayGroupsToUpdate.keyAt(i);
            mListener.onDisplayGroupEventLocked(groupId, event);
        }
    }

    /** Listener for {@link LogicalDisplay} and {@link DisplayGroup} events. */
    public interface Listener {
        void onDisplaysChangedLocked();

        void onLogicalDisplayEventLocked(int displayId, int eventMask);

        void onDisplayGroupEventLocked(int groupId, int event);
    }
}
