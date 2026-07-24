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

package com.android.server.companion.datatransfer.continuity.universalclipboard;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.Context;
import android.content.IClipboard;
import android.os.RemoteException;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.Slog;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.server.LocalServices;
import com.android.server.clipboard.ClipboardManagerInternal;

import java.util.Objects;

/** Wrapper for managing states related to primary clip in system ClipboardService */
public class ClipboardWrapper {
    private static final String TAG = ClipboardWrapper.class.getSimpleName();

    private static final long DEBOUNCE_DELAY_MS = 5000;

    private final IClipboard mClipboard;
    private final Context mContext;
    private final int mUserId;

    @GuardedBy("this")
    private RemoteClipState mRemoteClipState = null;

    public ClipboardWrapper(@NonNull Context context, IClipboard clipboard, int userId) {
        mContext = Objects.requireNonNull(context);
        mClipboard = clipboard;
        mUserId = userId;
    }

    /**
     * Sets the primary clip if it's newer than the local clip, or clears the remote state if a
     * local clip is set.
     *
     * @param clipData The clip data.
     * @param associationId The association ID of the remote clip, or 0 if it's a local clip.
     */
    public void setPrimaryClip(@Nullable ClipData clipData, int associationId) {
        if (associationId == 0) {
            synchronized (this) {
                mRemoteClipState = null;
            }
            return;
        }

        Objects.requireNonNull(clipData);
        // TODO(b/522430853): Add new function in ClipboardManagerInternal to get/set clip data
        // without using IClipboard or ClipboardManager.
        ClipDescription localClipDescription;
        try {
            localClipDescription =
                    mClipboard.getPrimaryClipDescription(
                            mContext.getOpPackageName(),
                            mContext.getAttributionTag(),
                            mUserId,
                            mContext.getDeviceId());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }

        // TODO(b//522431353): Use the timestamp of when remote clip metadata is received.
        if (localClipDescription != null
                && localClipDescription.getTimestamp()
                        >= clipData.getDescription().getTimestamp()) {
            Slog.i(
                    TAG,
                    "Received clip is copied later than local clip, ignore the new clip and"
                            + " keep local clip");
            return;
        }
        ClipboardManagerInternal clipboardInternal =
                LocalServices.getService(ClipboardManagerInternal.class);
        if (clipboardInternal != null) {
            clipboardInternal.setPrimaryClipFromRemoteClipboard(
                    clipData, mContext.getOpPackageName(), mUserId, mContext.getDeviceId());
            Slog.i(TAG, "Successfully set new remote clip");
        } else {
            Slog.e(TAG, "ClipboardManagerInternal not found");
        }

        synchronized (this) {
            mRemoteClipState = new RemoteClipState(associationId, clipData.getDescription());
        }

        Slog.i(TAG, "Successfully set new remote clip");
    }

    /** Returns the remote clip state if a notification should be sent, null otherwise. */
    @Nullable
    public RemoteClipState getRemoteClipStateToNotify(
            String packageName, int clipboardAccessSourceFlags) {
        int ignoredFlags =
                ClipboardManagerInternal.FLAG_CLIP_ACCESS_IME
                        | ClipboardManagerInternal.FLAG_CLIP_ACCESS_CONTENT_CAPTURE
                        | ClipboardManagerInternal.FLAG_CLIP_ACCESS_AUTOFILL
                        | ClipboardManagerInternal
                                .FLAG_CLIP_ACCESS_SUPPRESS_NOTIFICATION_PERMISSION;
        if ((clipboardAccessSourceFlags & ignoredFlags) != 0) {
            return null;
        }

        boolean isUserAccess =
                (clipboardAccessSourceFlags
                                & ClipboardManagerInternal.FLAG_CLIP_ACCESS_USER_AUTHORIZED)
                        != 0;

        long now = getCurrentTime();

        synchronized (this) {
            if (mRemoteClipState == null) {
                return null;
            }

            if (!isUserAccess) {
                if (mRemoteClipState.checkNotifiedAppAccess(packageName)) {
                    return null;
                }
                mRemoteClipState.addNotifiedAppAccess(packageName);
            } else {
                if (TextUtils.equals(packageName, mRemoteClipState.getLastUserAccessedApp())
                        && (now - mRemoteClipState.getLastUserAccessMessageSentTime())
                                < DEBOUNCE_DELAY_MS) {
                    return null;
                }
                mRemoteClipState.setLastAccess(packageName, now);
            }
            return mRemoteClipState;
        }
    }

    @VisibleForTesting
    protected long getCurrentTime() {
        return SystemClock.elapsedRealtime();
    }
}
