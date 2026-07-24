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
import android.companion.CompanionDeviceManager;
import android.content.Context;
import android.content.IClipboard;
import android.os.ServiceManager;


import com.android.internal.os.BackgroundThread;
import com.android.server.companion.datatransfer.continuity.MultiUserResourceCache;
import com.android.server.companion.datatransfer.continuity.connectivity.TaskContinuityMessenger;
import com.android.server.companion.datatransfer.continuity.universalclipboard.transfer.IncomingClipDataTransferManager;
import com.android.server.companion.datatransfer.continuity.universalclipboard.transfer.OutgoingClipDataTransferManager;
import com.android.server.companion.datatransfer.continuity.universalclipboard.transfer.TimeoutManager;

import java.util.Objects;

public class UniversalClipboardControllerCache
        extends MultiUserResourceCache<UniversalClipboardController> {

    private final Context mContext;
    private final ClipDataEncoder mClipDataEncoder;

    public UniversalClipboardControllerCache(@NonNull Context context) {
        mContext = Objects.requireNonNull(context);
        mClipDataEncoder = new ClipDataEncoder();
    }

    @Override
    protected UniversalClipboardController createResourceForUser(int userId) {
        IClipboard clipboard = (IClipboard) ServiceManager.getService(Context.CLIPBOARD_SERVICE);
        ClipboardWrapper clipboardWrapper = new ClipboardWrapper(mContext, clipboard, userId);
        ToastPresenter toastPresenter = new ToastPresenter(mContext);
        TaskContinuityMessenger taskContinuityMessenger =
                new TaskContinuityMessenger(
                        userId,
                        CompanionDeviceManager.FLAG_UNIVERSAL_CLIPBOARD,
                        BackgroundThread.getExecutor());
        IncomingClipDataTransferManager incomingClipDataTransferManager =
                new IncomingClipDataTransferManager(
                        mContext,
                        clipboardWrapper,
                        userId,
                        mClipDataEncoder,
                        taskContinuityMessenger,
                        new TimeoutManager(BackgroundThread.getHandler()));
        OutgoingClipDataTransferManager outgoingClipDataTransferManager =
                new OutgoingClipDataTransferManager(
                        mContext,
                        userId,
                        taskContinuityMessenger,
                        mClipDataEncoder,
                        toastPresenter);
        return new UniversalClipboardController(
                mContext,
                userId,
                taskContinuityMessenger,
                clipboardWrapper,
                incomingClipDataTransferManager,
                outgoingClipDataTransferManager,
                toastPresenter);
    }
}
