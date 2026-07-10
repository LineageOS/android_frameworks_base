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
import android.content.ClipDescription;
import android.util.ArraySet;

/** Encapsulates the state and deduplication tracking for a remote primary clip. */
public class RemoteClipState {
    private final int mAssociationId;
    private final ClipDescription mDescription;
    private final ArraySet<String> mNotifiedAppAccesses = new ArraySet<>();
    private long mLastUserAccessMessageSentTime = 0;
    private String mLastUserAccessedApp;

    public RemoteClipState(int associationId, @NonNull ClipDescription description) {
        mAssociationId = associationId;
        mDescription = description;
    }

    public int getAssociationId() {
        return mAssociationId;
    }

    @NonNull
    public ClipDescription getDescription() {
        return mDescription;
    }

    public boolean checkNotifiedAppAccess(String packageName) {
        return mNotifiedAppAccesses.contains(packageName);
    }

    public void addNotifiedAppAccess(String packageName) {
        mNotifiedAppAccesses.add(packageName);
    }

    public long getLastUserAccessMessageSentTime() {
        return mLastUserAccessMessageSentTime;
    }

    public String getLastUserAccessedApp() {
        return mLastUserAccessedApp;
    }

    public void setLastAccess(String app, long time) {
        mLastUserAccessedApp = app;
        mLastUserAccessMessageSentTime = time;
    }
}
