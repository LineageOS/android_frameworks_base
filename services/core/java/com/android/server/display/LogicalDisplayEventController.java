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

import static com.android.server.display.LogicalDisplayEvent.LOGICAL_DISPLAY_EVENT_ADDED;
import static com.android.server.display.LogicalDisplayEvent.LOGICAL_DISPLAY_EVENT_BASE;
import static com.android.server.display.LogicalDisplayEvent.LOGICAL_DISPLAY_EVENT_BASIC_CHANGED;
import static com.android.server.display.LogicalDisplayEvent.LOGICAL_DISPLAY_EVENT_DISCONNECTED;
import static com.android.server.display.LogicalDisplayEvent.LOGICAL_DISPLAY_EVENT_REMOVED;
import static com.android.server.display.LogicalDisplayEvent.LOGICAL_DISPLAY_EVENT_STATE_CHANGED;

import android.util.SparseBooleanArray;
import android.util.SparseIntArray;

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

    LogicalDisplayEventController() {
    }

    boolean wasDisplayPreviouslyUpdated(int displayId) {
        return mUpdatedLogicalDisplays.get(displayId, UPDATE_STATE_NEW) != UPDATE_STATE_NEW;
    }

    boolean isDisplayStateInTransition(int displayId) {
        return mUpdatedLogicalDisplays.get(displayId, UPDATE_STATE_NEW) == UPDATE_STATE_TRANSITION;
    }

    void setDisplayStateUpdated(int displayId) {
        mUpdatedLogicalDisplays.put(displayId, UPDATE_STATE_UPDATED);
    }

    void setDisplayStateInTransition(int displayId) {
        mUpdatedLogicalDisplays.put(displayId, UPDATE_STATE_TRANSITION);
    }

    void removeDisplayState(int displayId) {
        mUpdatedLogicalDisplays.delete(displayId);
    }

    boolean wasDisplayPreviouslyEnabled(int displayId) {
        return mDisplaysEnabledCache.get(displayId);
    }

    void setDisplayEnabled(int displayId) {
        mDisplaysEnabledCache.put(displayId, true);
    }

    void removeDisplayEnabled(int displayId) {
        mDisplaysEnabledCache.delete(displayId);
    }

    boolean wasDisplayGroupPreviouslyUpdated(int groupId) {
        return mUpdatedDisplayGroups.indexOfKey(groupId) > -1;
    }

    int getDisplayGroupPreviousChangeCount(int groupId) {
        return mUpdatedDisplayGroups.get(groupId);
    }

    void setDisplayGroupChangeCount(int groupId, int changeCount) {
        mUpdatedDisplayGroups.put(groupId, changeCount);
    }

    void removeDisplayGroupChangeCount(int groupId) {
        mUpdatedDisplayGroups.delete(groupId);
    }

    boolean hasPendingDisplaysChangedEvent() {
        for (int i = mLogicalDisplaysToUpdate.size() - 1; i >= 0; --i) {
            final int eventMask = mLogicalDisplaysToUpdate.valueAt(i);
            final int eventsToDispatch = DISPLAYS_CHANGED_LISTENER_EVENT_MASK & eventMask;
            if (eventsToDispatch != 0) {
                return true;
            }
        }
        return false;
    }

    int getPendingDisplayEventMask(int displayId) {
        return mLogicalDisplaysToUpdate.get(displayId, LOGICAL_DISPLAY_EVENT_BASE);
    }

    void setDisplayEventMask(int displayId, int eventMask) {
        mLogicalDisplaysToUpdate.put(displayId, eventMask);
    }

    void setDisplayGroupEvent(int groupId, int event) {
        mDisplayGroupsToUpdate.put(groupId, event);
    }

    SparseIntArray getPendingDisplayGroupEvents() {
        return mDisplayGroupsToUpdate;
    }

    SparseIntArray getPendingLogicalDisplayEvents() {
        return mLogicalDisplaysToUpdate;
    }

    void clearPendingEvents() {
        mDisplayGroupsToUpdate.clear();
        mLogicalDisplaysToUpdate.clear();
    }
}
