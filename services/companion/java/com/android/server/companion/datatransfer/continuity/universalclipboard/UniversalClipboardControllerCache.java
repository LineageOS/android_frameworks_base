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

import com.android.internal.os.BackgroundThread;
import com.android.server.companion.datatransfer.continuity.MultiUserResourceCache;
import com.android.server.companion.datatransfer.continuity.connectivity.TaskContinuityMessenger;
import com.android.server.companion.datatransfer.continuity.universalclipboard.transfer.IncomingClipDataTransferManager;
import com.android.server.companion.datatransfer.continuity.universalclipboard.transfer.OutgoingClipDataTransferManager;
import com.android.server.companion.datatransfer.continuity.universalclipboard.transfer.TimeoutManager;

import java.util.Objects;

public class UniversalClipboardControllerCache
        extends MultiUserResourceCache<UniversalClipboardController> {

    private static final int MAX_CHUNK_SIZE = 512 * 1024; // 512KB for a single chunk
    private static final int MAX_CHUNK_COUNT = 20; // 20 clips = 10 MB total size limitation

    private final Context mContext;
    private final ClipDataEncoder mClipDataEncoder;

    public UniversalClipboardControllerCache(@NonNull Context context) {
        mContext = Objects.requireNonNull(context);
        mClipDataEncoder = new ClipDataEncoder();
    }

    @Override
    protected UniversalClipboardController createResourceForUser(int userId) {
        IncomingClipDataTransferManager incomingClipDataTransferManager =
                new IncomingClipDataTransferManager(
                        mClipDataEncoder,
                        MAX_CHUNK_SIZE,
                        MAX_CHUNK_COUNT,
                        new TimeoutManager(BackgroundThread.getHandler()));
        OutgoingClipDataTransferManager outgoingClipDataTransferManager =
                new OutgoingClipDataTransferManager(
                        mContext,
                        userId,
                        MAX_CHUNK_SIZE,
                        MAX_CHUNK_COUNT,
                        new TaskContinuityMessenger(
                                userId,
                                CompanionDeviceManager.FLAG_UNIVERSAL_CLIPBOARD,
                                BackgroundThread.getExecutor()),
                        mClipDataEncoder,
                        new ToastPresenter(mContext));
        return new UniversalClipboardController(
                mContext,
                userId,
                new TaskContinuityMessenger(
                        userId,
                        CompanionDeviceManager.FLAG_UNIVERSAL_CLIPBOARD,
                        BackgroundThread.getExecutor()),
                incomingClipDataTransferManager,
                outgoingClipDataTransferManager);
    }
}
