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

package com.android.server.companion.datatransfer.continuity.universalclipboard.transfer;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.Context;
import android.util.Slog;

import com.android.internal.R;
import com.android.internal.annotations.GuardedBy;
import com.android.server.LocalServices;
import com.android.server.clipboard.ClipboardManagerInternal;
import com.android.server.companion.datatransfer.continuity.connectivity.SystemDataTransportMessenger;
import com.android.server.companion.datatransfer.continuity.messages.TaskContinuityMessage;
import com.android.server.companion.datatransfer.continuity.universalclipboard.ClipDataEncoder;
import com.android.server.companion.datatransfer.continuity.universalclipboard.ToastPresenter;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.EncodedClipDataItem;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.EncodedClipDescription;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.UniversalClipboardClipItemRequestResponseMessage;

import java.util.Objects;

/** Manages sending the local primary clipboard data to other connected associations. */
public class OutgoingClipDataTransferManager {

    private static final String TAG = OutgoingClipDataTransferManager.class.getSimpleName();

    private final Context mContext;
    private final int mUserId;
    private final SystemDataTransportMessenger mSystemDataTransportMessenger;
    private final ClipDataEncoder mClipDataEncoder;
    private final ToastPresenter mToastPresenter;

    @GuardedBy("this")
    private long mLastToastShownClipTimestamp = 0;

    public OutgoingClipDataTransferManager(
            @NonNull Context context,
            int userId,
            @NonNull SystemDataTransportMessenger systemDataTransportMessenger,
            @NonNull ClipDataEncoder clipDataEncoder,
            @NonNull ToastPresenter toastPresenter) {
        mContext = Objects.requireNonNull(context);
        mUserId = userId;
        mSystemDataTransportMessenger = Objects.requireNonNull(systemDataTransportMessenger);
        mClipDataEncoder = Objects.requireNonNull(clipDataEncoder);
        mToastPresenter = Objects.requireNonNull(toastPresenter);
    }

    /** Sends the requested clip item to the specific association if it matches the current clip. */
    public void sendClipItemToAssociation(
            int associationId, @NonNull EncodedClipDescription encodedDescription, int itemId) {
        Objects.requireNonNull(encodedDescription);

        ClipData clipData = getPrimaryClip();
        if (clipData == null) {
            sendClipItemRequestResponse(
                    associationId,
                    encodedDescription,
                    itemId,
                    null,
                    UniversalClipboardClipItemRequestResponseMessage.FailureCode
                            .CURRENT_CLIP_DOES_NOT_MATCH);
            return;
        }

        ClipDescription description = clipData.getDescription();
        if (description == null) {
            sendClipItemRequestResponse(
                    associationId,
                    encodedDescription,
                    itemId,
                    null,
                    UniversalClipboardClipItemRequestResponseMessage.FailureCode
                            .CURRENT_CLIP_DOES_NOT_MATCH);
            return;
        }

        if (description.isExcludedFromRemoteClipboard() || description.isRemoteClipboard()) {
            sendClipItemRequestResponse(
                    associationId,
                    encodedDescription,
                    itemId,
                    null,
                    UniversalClipboardClipItemRequestResponseMessage.FailureCode
                            .CURRENT_CLIP_DOES_NOT_MATCH);
            return;
        }

        String label = description.getLabel() != null ? description.getLabel().toString() : null;
        if (description.getTimestamp() != encodedDescription.timestampMs()
                || !Objects.equals(label, encodedDescription.label())) {
            sendClipItemRequestResponse(
                    associationId,
                    encodedDescription,
                    itemId,
                    null,
                    UniversalClipboardClipItemRequestResponseMessage.FailureCode
                            .CURRENT_CLIP_DOES_NOT_MATCH);
            return;
        }

        if (itemId < 0 || itemId >= clipData.getItemCount()) {
            sendClipItemRequestResponse(
                    associationId,
                    encodedDescription,
                    itemId,
                    null,
                    UniversalClipboardClipItemRequestResponseMessage.FailureCode.ITEM_ID_NOT_FOUND);
            return;
        }

        sendClipItemRequestResponse(
                associationId,
                encodedDescription,
                itemId,
                mClipDataEncoder.encode(clipData.getItemAt(itemId)),
                null);
        if (itemId == clipData.getItemCount() - 1) {
            synchronized (this) {
                if (mLastToastShownClipTimestamp != description.getTimestamp()) {
                    mLastToastShownClipTimestamp = description.getTimestamp();
                    mToastPresenter.showToast(
                            mContext.getText(
                                    R.string.universal_clipboard_transferred_to_nearby_devices));
                }
            }
        }
    }

    private void sendClipItemRequestResponse(
            int associationId,
            @NonNull EncodedClipDescription encodedDescription,
            int itemId,
            @Nullable EncodedClipDataItem item,
            @Nullable UniversalClipboardClipItemRequestResponseMessage.FailureCode failureCode) {
        Objects.requireNonNull(encodedDescription);

        UniversalClipboardClipItemRequestResponseMessage messageData =
                new UniversalClipboardClipItemRequestResponseMessage.Builder()
                        .setDescription(encodedDescription)
                        .setItemId(itemId)
                        .setItem(item)
                        .setFailureCode(failureCode)
                        .build();

        TaskContinuityMessage message =
                new TaskContinuityMessage.Builder().setData(messageData).build();

        SystemDataTransportMessenger.SendMessageResult result =
                mSystemDataTransportMessenger.sendMessage(associationId, message);
        if (result != SystemDataTransportMessenger.SendMessageResult.SUCCESS) {
            Slog.e(
                    TAG,
                    "Failed to send clip item response to association "
                            + associationId
                            + " due to "
                            + (result != null ? result.name() : "null result"));
        }
    }

    @Nullable
    private ClipData getPrimaryClip() {
        ClipboardManagerInternal clipboardInternal =
                LocalServices.getService(ClipboardManagerInternal.class);
        if (clipboardInternal == null) {
            Slog.e(TAG, "ClipboardManagerInternal not found");
            return null;
        }

        return clipboardInternal.getPrimaryClip(mUserId, mContext.getDeviceId());
    }
}
