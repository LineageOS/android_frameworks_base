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

package com.android.server.clipboard;

import android.annotation.Nullable;
import android.annotation.UserIdInt;
import android.content.ClipData;
import android.content.ClipDescription;

/**
 * Internal interface for the clipboard manager.
 */
public interface ClipboardManagerInternal {
    /** Listener for internal primary clip events */
    interface PrimaryClipListener {
        void onPrimaryClipChanged(ClipData clip, @UserIdInt int userId);

        void onPrimaryClipAccessed(String packageName, int userId);
    }

    /**
     * Adds a listener to receive events related to primary clip.
     *
     * @param listener The listener that handles primary clip events.
     */
    void addPrimaryClipListener(PrimaryClipListener listener);

    /**
     * Removes a listener from the service.
     *
     * @param listener The listener needs to be removed.
     */
    void removePrimaryClipListener(PrimaryClipListener listener);

    /**
     * Notifies that the user has authorized clipboard access for the given UID.
     *
     * @param uid The UID for which clipboard access is authorized.
     */
    void notifyUserAuthorizedClipAccess(int uid);

    /**
     * Sets the primary clip directly from a remote clipboard. This bypasses the security stripping
     * applied to the public API so that the remote clip properties (like source device name) are
     * preserved.
     */
    void setPrimaryClipFromRemoteClipboard(
            ClipData clip, String sourcePackage, @UserIdInt int userId, int deviceId);

    /**
     * Gets the primary clip description directly from a system service without any permission
     * checks.
     */
    @Nullable
    ClipDescription getPrimaryClipDescription(@UserIdInt int userId, int deviceId);
}