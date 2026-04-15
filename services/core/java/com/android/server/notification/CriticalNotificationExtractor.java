/*
 * Copyright (C) 2018 The Android Open Source Project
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

import static com.android.server.notification.NotificationRecord.CRITICALITY_CRITICAL;
import static com.android.server.notification.NotificationRecord.CRITICALITY_LOW;
import static com.android.server.notification.NotificationRecord.CRITICALITY_NORMAL;

import android.app.Notification;
import android.content.Context;
import android.content.pm.PackageManager;
import android.util.Slog;

import com.android.server.modes.ZenModeHelper;

/**
 * Sets the criticality of a notification record. This is used to allow a bypass to all other
 * ranking signals. It is required in the automotive use case to facilitate placing emergency and
 * warning notifications above all others. It does not process notifications unless the system
 * has the automotive feature flag set.
 * <p>
 * Note: it is up to the notification ranking system to determine the effect of criticality values
 * on a notification record
 *
 */
public class CriticalNotificationExtractor implements NotificationSignalExtractor {

    private static final String TAG = "CriticalNotificationExt";
    private static final boolean DBG = false;
    private boolean mSupportsCriticalNotifications = false;

    @Override
    public void initialize(Context context, NotificationUsageStats usageStats) {
        if (DBG) Slog.d(TAG, "Initializing  " + getClass().getSimpleName() + ".");
        mSupportsCriticalNotifications = supportsCriticalNotifications(context);
    }

    private boolean supportsCriticalNotifications(Context context) {
        return context.getPackageManager().hasSystemFeature(PackageManager.FEATURE_AUTOMOTIVE, 0);
    }

    @Override
    public RankingReconsideration process(NotificationRecord record) {
        if (!mSupportsCriticalNotifications) {
            if (DBG) Slog.d(TAG, "skipping since system does not support critical notification");
            return null;
        }
        if (record == null || record.getNotification() == null) {
            if (DBG) Slog.d(TAG, "skipping empty notification");
            return null;
        }
        // Note: The use of both CATEGORY_CAR_EMERGENCY and CATEGORY_CAR_WARNING is restricted to
        // System apps
        if (record.isCategory(Notification.CATEGORY_CAR_EMERGENCY)) {
            record.setCriticality(CRITICALITY_CRITICAL);
        } else if (record.isCategory(Notification.CATEGORY_CAR_WARNING)) {
            record.setCriticality(CRITICALITY_LOW);
        } else {
            record.setCriticality(CRITICALITY_NORMAL);
        }
        return null;
    }

    @Override
    public void setConfig(RankingConfig config) {
    }

    @Override
    public void setZenHelper(ZenModeHelper helper) {
    }

}
