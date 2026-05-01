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

/** Represents {@link DisplayGroup} events. */
final class DisplayGroupEvent {
    public static final int DISPLAY_GROUP_EVENT_NONE = 0;
    public static final int DISPLAY_GROUP_EVENT_ADDED = 1;
    public static final int DISPLAY_GROUP_EVENT_CHANGED = 2;
    public static final int DISPLAY_GROUP_EVENT_REMOVED = 3;

    /** Returns the event for display group changes. */
    public static int forDisplayGroup(
            DisplayGroup group, boolean wasPreviouslyUpdated, int previousChangeCount) {
        final int changeCount = group.getChangeCountLocked();
        // The group is empty and needs to be removed.
        if (group.isEmptyLocked()) {
            if (wasPreviouslyUpdated) {
                // Only send removed event if the group was notified before.
                return DISPLAY_GROUP_EVENT_REMOVED;
            }
        // The group was never notified before.
        } else if (!wasPreviouslyUpdated) {
            return DISPLAY_GROUP_EVENT_ADDED;
        // The change count is the only thing that is notified as changed event.
        } else if (previousChangeCount != changeCount) {
            return DISPLAY_GROUP_EVENT_CHANGED;
        }
        // No event is needed for this group.
        return DISPLAY_GROUP_EVENT_NONE;
    }

    private DisplayGroupEvent() {}
}
