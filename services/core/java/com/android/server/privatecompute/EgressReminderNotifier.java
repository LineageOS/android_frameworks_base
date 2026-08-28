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
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.UserHandle;
import android.provider.Settings;
import android.util.Log;

/**
 * Handles posting and dismissing egress reminder notifications.
 */
final class EgressReminderNotifier {
    static final String ACTION_DO_NOT_SHOW_AGAIN =
            "com.android.server.privatecompute.action.DO_NOT_SHOW_AGAIN";
    static final String EXTRA_FEATURE_NAME =
            "com.android.server.privatecompute.extra.FEATURE_NAME";

    private static final String TAG = "EgressReminderNotifier";
    private static final String NOTIFICATION_CHANNEL_ID = "pcc_egress_reminder_channel";
    private static final int NOTIFICATION_ID_BASE = 1000000;

    private final Context mContext;

    EgressReminderNotifier(Context context) {
        mContext = context;
    }

    static int getNotificationId(@NonNull String featureName) {
        return NOTIFICATION_ID_BASE + Math.floorMod(featureName.hashCode(), 100000);
    }

    void showNotification(@UserIdInt int userId, @NonNull String featureName) {
        final Context userContext;
        try {
            userContext = mContext.createContextAsUser(UserHandle.of(userId), 0);
        } catch (Exception e) {
            Log.e(TAG, "Failed to create user context for user: " + userId, e);
            return;
        }
        final NotificationManager notificationManager =
                userContext.getSystemService(NotificationManager.class);
        if (notificationManager == null) {
            Log.w(TAG, "NotificationManager not available, cannot show reminder.");
            return;
        }

        String title = mContext.getString(
                com.android.internal.R.string.pcc_egress_reminder_title);
        NotificationChannel channel = new NotificationChannel(
                NOTIFICATION_CHANNEL_ID, title, NotificationManager.IMPORTANCE_DEFAULT);
        notificationManager.createNotificationChannel(channel);
        String text = mContext.getString(
                com.android.internal.R.string.pcc_egress_reminder_text);
        String actionText = mContext.getString(
                com.android.internal.R.string.pcc_egress_reminder_action_do_not_show_again);

        Intent settingsIntent = new Intent(Settings.ACTION_PERSONAL_CONTEXT_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent contentIntent = null;
        try {
            contentIntent = PendingIntent.getActivityAsUser(mContext, 0, settingsIntent,
                    PendingIntent.FLAG_IMMUTABLE, null, UserHandle.of(userId));
        } catch (SecurityException e) {
            Log.w(TAG, "Failed to create settings PendingIntent for user: " + userId, e);
        }

        Intent actionIntent = new Intent(ACTION_DO_NOT_SHOW_AGAIN);
        actionIntent.setPackage(mContext.getPackageName());
        actionIntent.putExtra(Intent.EXTRA_USER_HANDLE, userId);
        actionIntent.putExtra(EXTRA_FEATURE_NAME, featureName);
        int requestCode = (userId * 31) + featureName.hashCode();
        PendingIntent actionPendingIntent = null;
        try {
            actionPendingIntent = PendingIntent.getBroadcastAsUser(mContext, requestCode,
                    actionIntent, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT,
                    UserHandle.of(userId));
        } catch (SecurityException e) {
            Log.w(TAG, "Failed to create action PendingIntent for user: " + userId, e);
        }

        Notification.Builder builder =
                new Notification.Builder(userContext, NOTIFICATION_CHANNEL_ID)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setSmallIcon(com.android.internal.R.drawable.ic_notification_badge_general)
                .setAutoCancel(true);
        if (contentIntent != null) {
            builder.setContentIntent(contentIntent);
        }
        if (actionPendingIntent != null) {
            builder.addAction(new Notification.Action.Builder(
                    null, actionText, actionPendingIntent).build());
        }

        Bundle extras = new Bundle();
        extras.putString(Notification.EXTRA_SUBSTITUTE_APP_NAME, mContext.getString(
                com.android.internal.R.string.pcc_egress_reminder_substitute_app_name));
        builder.addExtras(extras);

        int notificationId = getNotificationId(featureName);
        notificationManager.notifyAsUser(
                TAG, notificationId, builder.build(), UserHandle.of(userId));
        Log.d(TAG, "Posted egress reminder notification for user: " + userId
                + ", feature: " + featureName + ", notificationId: " + notificationId);
    }

    void cancelNotification(@UserIdInt int userId, @NonNull String featureName) {
        try {
            Context userContext = mContext.createContextAsUser(UserHandle.of(userId), 0);
            NotificationManager notificationManager =
                    userContext.getSystemService(NotificationManager.class);
            if (notificationManager != null) {
                notificationManager.cancelAsUser(
                        TAG, getNotificationId(featureName), UserHandle.of(userId));
            }
        } catch (Exception e) {
            Log.w(TAG, "Failed to cancel notification for user: " + userId, e);
        }
    }
}
