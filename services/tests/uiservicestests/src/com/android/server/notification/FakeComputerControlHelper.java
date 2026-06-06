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

package com.android.server.notification;

import android.annotation.NonNull;
import android.annotation.Nullable;

class FakeComputerControlHelper implements ComputerControlHelper {
    private boolean mDefaultResponse = false;
    private boolean mIsNotificationChannelAssociated = false;

    // this simple fake is sufficient for our current testing.
    void setDefaultResponse(boolean defaultResponse) {
        mDefaultResponse = defaultResponse;
    }

    void setNotificationChannelAssociatedWithAnyComputerControlSession(boolean associated) {
        mIsNotificationChannelAssociated = associated;
    }

    @Override
    public boolean isComputerControlNotification(
            int notificationId, @Nullable String notificationTag, @NonNull String packageName) {
        return mDefaultResponse;
    }

    @Override
    public boolean isNotificationChannelAssociatedWithAnyComputerControlSession(
            @NonNull String packageName, int userId, @NonNull String channelId) {
        return mIsNotificationChannelAssociated;
    }

    @Override
    public boolean isUidEligibleToSetComputerControlFlag(int uid) {
        return true;
    }
}
