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

import com.android.server.companion.datatransfer.continuity.MultiUserResourceCache;
import com.android.server.companion.datatransfer.continuity.connectivity.TaskContinuityMessenger;
import com.android.server.companion.datatransfer.continuity.universalclipboard.parser.ClipDataParser;
import com.android.server.companion.datatransfer.continuity.universalclipboard.transfer.ClipDataTransferManager;

import java.util.Objects;

public class UniversalClipboardControllerCache
        extends MultiUserResourceCache<UniversalClipboardController> {
    private final Context mContext;
    private final ClipDataParser mClipDataParser;
    private final ClipDataTransferManager mClipDataTransferManager;

    public UniversalClipboardControllerCache(@NonNull Context context) {
        mContext = Objects.requireNonNull(context);
        mClipDataParser = new ClipDataParser();
        mClipDataTransferManager = new ClipDataTransferManager();
    }

    @Override
    protected UniversalClipboardController createResourceForUser(int userId) {
        return new UniversalClipboardController(
                mContext,
                userId,
                new TaskContinuityMessenger(
                        userId, mContext, CompanionDeviceManager.FLAG_UNIVERSAL_CLIPBOARD),
                mClipDataParser,
                mClipDataTransferManager);
    }
}
