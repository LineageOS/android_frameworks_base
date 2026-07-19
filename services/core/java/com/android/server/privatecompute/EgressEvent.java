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

package com.android.server.privatecompute;

import android.annotation.NonNull;
import android.annotation.UserIdInt;
import android.app.privatecompute.AuditLogDataEntry;
import android.os.PersistableBundle;

/**
 * Base class representing an egress event for auditing.
 */
abstract class EgressEvent {
    @UserIdInt private final int mUserId;
    private final int mCallingUid;
    private final int mTargetUid;
    private final String mPackageName;

    protected EgressEvent(final int userId, final int callingUid, final int targetUid,
            @NonNull final String packageName) {
        mUserId = userId;
        mCallingUid = callingUid;
        mTargetUid = targetUid;
        mPackageName = packageName;
    }

    /**
     * Returns the Android user ID associated with this event.
     */
    @UserIdInt
    public final int getUserId() {
        return mUserId;
    }

    /**
     * Returns the UID of the client app that triggered this egress.
     */
    public final int getCallingUid() {
        return mCallingUid;
    }

    /**
     * Returns the UID of the target package.
     */
    public final int getTargetUid() {
        return mTargetUid;
    }

    /**
     * Returns the package name of the client app.
     */
    @NonNull
    public final String getPackageName() {
        return mPackageName;
    }

    /**
     * Returns the feature associated with this egress event.
     */
    @AuditLogDataEntry.AuditFeature
    protected abstract int getFeature();

    /**
     * Writes the event details to the provided bundle.
     */
    protected abstract void writeFeatureToBundle(@NonNull PersistableBundle bundle);
}
