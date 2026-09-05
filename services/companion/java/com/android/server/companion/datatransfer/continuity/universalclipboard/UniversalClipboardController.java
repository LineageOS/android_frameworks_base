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
import android.content.pm.PackageManager;
import android.os.Binder;
import android.os.Build;
import android.os.PersistableBundle;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.Slog;

import com.android.server.clipboard.ClipboardManagerInternal;
import com.android.server.companion.datatransfer.continuity.FeatureController;
import com.android.server.companion.datatransfer.continuity.connectivity.SystemDataTransportMessenger;
import com.android.server.companion.datatransfer.continuity.messages.TaskContinuityMessage;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.EncodedClipDescription;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.UniversalClipboardClipAccessedMessage;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.UniversalClipboardClipChangedMessage;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.UniversalClipboardClipItemRequestMessage;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.UniversalClipboardClipItemRequestResponseMessage;
import com.android.server.companion.datatransfer.continuity.universalclipboard.transfer.IncomingClipDataTransferManager;
import com.android.server.companion.datatransfer.continuity.universalclipboard.transfer.OutgoingClipDataTransferManager;

import java.util.Objects;

public class UniversalClipboardController extends FeatureController {

    private final IncomingClipDataTransferManager mIncomingClipDataTransferManager;
    private final OutgoingClipDataTransferManager mOutgoingClipDataTransferManager;
    private final ClipboardWrapper mClipboardWrapper;
    private final ToastPresenter mToastPresenter;
    private final Context mContext;

    public UniversalClipboardController(
            @NonNull Context context,
            int userId,
            @NonNull SystemDataTransportMessenger systemDataTransportMessenger,
            @NonNull ClipboardWrapper clipboardWrapper,
            @NonNull IncomingClipDataTransferManager incomingClipDataTransferManager,
            @NonNull OutgoingClipDataTransferManager outgoingClipDataTransferManager,
            @NonNull ToastPresenter toastPresenter) {
        super(userId, systemDataTransportMessenger);
        mContext = Objects.requireNonNull(context);
        mIncomingClipDataTransferManager = Objects.requireNonNull(incomingClipDataTransferManager);
        mOutgoingClipDataTransferManager = Objects.requireNonNull(outgoingClipDataTransferManager);
        mClipboardWrapper = Objects.requireNonNull(clipboardWrapper);
        mToastPresenter = Objects.requireNonNull(toastPresenter);
    }

    public void sendClip(@Nullable ClipData clipData) {
        if (!isEnabled()) {
            return;
        }
        if (clipData != null && isClipRemote(clipData)) {
            return;
        }

        final long ident = Binder.clearCallingIdentity();
        try {
            mClipboardWrapper.setPrimaryClip(clipData, 0);

            if (clipData == null) {
                return;
            }

            if (isClipOptedOut(clipData)) {
                return;
            }

            if (mSystemDataTransportMessenger.getConnectedAssociations().isEmpty()) {
                Slog.i(getTag(), "No enabled associations available");
                return;
            }

            ClipDescription clipDescription = clipData.getDescription();
            CharSequence label = clipDescription != null ? clipDescription.getLabel() : null;
            PersistableBundle extra = clipDescription != null ? clipDescription.getExtras() : null;

            String deviceName =
                    Settings.Global.getString(
                            mContext.getContentResolver(), Settings.Global.DEVICE_NAME);
            EncodedClipDescription description =
                    new EncodedClipDescription.Builder()
                            .setLabel(
                                    TextUtils.nullIfEmpty(label != null ? label.toString() : null))
                            .setIsSensitive(
                                    extra != null
                                            && extra.getBoolean(
                                                    ClipDescription.EXTRA_IS_SENSITIVE, false))
                            .setTimestampMs(
                                    clipDescription != null
                                            ? clipDescription.getTimestamp()
                                            : SystemClock.elapsedRealtime())
                            .setDeviceName(
                                    (deviceName == null || deviceName.isBlank())
                                            ? Build.MODEL
                                            : deviceName)
                            .build();

            UniversalClipboardClipChangedMessage clipChangedMessage =
                    new UniversalClipboardClipChangedMessage.Builder()
                            .setDescription(description)
                            .setItemCount(clipData.getItemCount())
                            .build();

            SystemDataTransportMessenger.SendMessageResult sendChangedMessageResult =
                    mSystemDataTransportMessenger.sendMessage(
                            new TaskContinuityMessage.Builder()
                                    .setData(clipChangedMessage)
                                    .build());

            if (sendChangedMessageResult
                    != SystemDataTransportMessenger.SendMessageResult.SUCCESS) {
                Slog.e(getTag(), "Failed to send clip changed message");
            }
        } finally {
            Binder.restoreCallingIdentity(ident);
        }
    }

    @Override
    protected void onDisabled() {
        mIncomingClipDataTransferManager.cancelActiveTransfer();
        final long ident = Binder.clearCallingIdentity();
        try {
            mClipboardWrapper.setPrimaryClip(null, 0);
        } finally {
            Binder.restoreCallingIdentity(ident);
        }
    }

    public void onPrimaryClipAccessed(
            String packageName,
            @ClipboardManagerInternal.ClipAccessFlags int clipboardAccessSourceFlags) {
        final long ident = Binder.clearCallingIdentity();
        try {
            if (!isEnabled()) {
                return;
            }

            RemoteClipState remoteClipState =
                    mClipboardWrapper.getRemoteClipStateToNotify(
                            packageName, clipboardAccessSourceFlags);
            if (remoteClipState == null) {
                return;
            }
            String deviceName =
                    Settings.Global.getString(
                            mContext.getContentResolver(), Settings.Global.DEVICE_NAME);
            boolean isUserAccess =
                    (clipboardAccessSourceFlags
                                    & ClipboardManagerInternal.FLAG_CLIP_ACCESS_USER_AUTHORIZED)
                            != 0;

            String appName = packageName;
            PackageManager pm = mContext.getPackageManager();
            if (pm != null) {
                try {
                    appName =
                            pm.getApplicationLabel(
                                            pm.getApplicationInfoAsUser(packageName, 0, mUserId))
                                    .toString();
                } catch (PackageManager.NameNotFoundException e) {
                    Slog.w(getTag(), "Could not find app label for " + packageName, e);
                }
            }

            TaskContinuityMessage clipAccessedMessage =
                    new TaskContinuityMessage.Builder()
                            .setData(
                                    new UniversalClipboardClipAccessedMessage.Builder()
                                            .setDeviceName(
                                                    (deviceName == null || deviceName.isBlank())
                                                            ? Build.MODEL
                                                            : deviceName)
                                            .setAppName(appName)
                                            .setTimestamp(System.currentTimeMillis())
                                            .setAccessType(
                                                    isUserAccess
                                                            ? android.companion
                                                                    .UniversalClipboardClipAccessedMessage
                                                                    .USER
                                                            : android.companion
                                                                    .UniversalClipboardClipAccessedMessage
                                                                    .APP)
                                            .build())
                            .build();
            mSystemDataTransportMessenger.sendMessage(
                    remoteClipState.getAssociationId(), clipAccessedMessage);
        } finally {
            Binder.restoreCallingIdentity(ident);
        }
    }

    @Override
    protected void onUniversalClipboardClipItemRequestMessageReceived(
            int associationId, @NonNull UniversalClipboardClipItemRequestMessage message) {
        if (!isEnabled()) {
            return;
        }
        Slog.i(getTag(), "Received Universal Clipboard clip item request from " + associationId);
        mOutgoingClipDataTransferManager.sendClipItemToAssociation(
                associationId, message.description(), message.itemId());
    }

    @Override
    protected void onUniversalClipboardClipChangedMessageReceived(
            int associationId, @NonNull UniversalClipboardClipChangedMessage message) {
        if (!isEnabled()) {
            return;
        }
        mIncomingClipDataTransferManager.maybeStartTransfer(
                associationId, message.description(), message.itemCount());
    }

    @Override
    protected void onUniversalClipboardClipItemRequestResponseMessageReceived(
            int associationId, @NonNull UniversalClipboardClipItemRequestResponseMessage message) {
        if (!isEnabled()) {
            return;
        }
        mIncomingClipDataTransferManager.processClipItemResponse(associationId, message);
    }

    @Override
    protected void onUniversalClipboardClipAccessedMessageReceived(
            int associationId, @NonNull UniversalClipboardClipAccessedMessage message) {
        if (!isEnabled()) {
            return;
        }
        Objects.requireNonNull(message);
        mToastPresenter.showClipAccessedToast(message);
    }

    @NonNull
    @Override
    protected String getTag() {
        return UniversalClipboardController.class.getSimpleName();
    }

    private boolean isClipRemote(ClipData clipData) {
        if (clipData.getDescription() == null) {
            return false;
        }
        return clipData.getDescription().isRemoteClipboard();
    }

    private boolean isClipOptedOut(ClipData clipData) {
        if (clipData.getDescription() == null) {
            return false;
        }
        return clipData.getDescription().isExcludedFromRemoteClipboard();
    }
}
