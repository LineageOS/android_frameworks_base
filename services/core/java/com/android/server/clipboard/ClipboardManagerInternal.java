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

import android.annotation.IntDef;
import android.annotation.Nullable;
import android.annotation.UserIdInt;
import android.content.ClipData;
import android.content.ClipDescription;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/** Internal interface for the clipboard manager. */
public interface ClipboardManagerInternal {

    /** Flags indicating the context or exemptions of the clipboard access. */
    @IntDef(
            flag = true,
            prefix = {"FLAG_CLIP_ACCESS_"},
            value = {
                    FLAG_CLIP_ACCESS_IME,
                    FLAG_CLIP_ACCESS_CONTENT_CAPTURE,
                    FLAG_CLIP_ACCESS_AUTOFILL,
                    FLAG_CLIP_ACCESS_SUPPRESS_NOTIFICATION_PERMISSION,
                    FLAG_CLIP_ACCESS_USER_AUTHORIZED,
                    FLAG_CLIP_ACCESS_SETTING_DISABLED,
                    FLAG_CLIP_ACCESS_SAME_APP,
                    FLAG_CLIP_ACCESS_VDM_OWNER,
                    FLAG_CLIP_ACCESS_ALREADY_NOTIFIED_LOCALLY
            })
    @Retention(RetentionPolicy.SOURCE)
    @interface ClipAccessFlags {}

    int FLAG_CLIP_ACCESS_IME = 1;
    int FLAG_CLIP_ACCESS_CONTENT_CAPTURE = 1 << 1;
    int FLAG_CLIP_ACCESS_AUTOFILL = 1 << 2;
    int FLAG_CLIP_ACCESS_SUPPRESS_NOTIFICATION_PERMISSION = 1 << 3;
    int FLAG_CLIP_ACCESS_USER_AUTHORIZED = 1 << 4;
    int FLAG_CLIP_ACCESS_SETTING_DISABLED = 1 << 5;
    int FLAG_CLIP_ACCESS_SAME_APP = 1 << 6;
    int FLAG_CLIP_ACCESS_VDM_OWNER = 1 << 7;
    int FLAG_CLIP_ACCESS_ALREADY_NOTIFIED_LOCALLY = 1 << 8;

    /** Listener for internal primary clip events */
    interface PrimaryClipListener {
        void onPrimaryClipChanged(ClipData clip, @UserIdInt int userId);

        void onPrimaryClipAccessed(
                String packageName,
                int uid,
                @UserIdInt int userId,
                @ClipAccessFlags int accessSourceFlags);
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