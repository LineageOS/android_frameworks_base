/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.server.supervision;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.UserIdInt;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.icu.text.MeasureFormat;
import android.icu.util.Measure;
import android.icu.util.MeasureUnit;
import android.os.Bundle;
import android.os.UserHandle;
import android.provider.Settings;

import com.android.internal.R;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.notification.SystemNotificationChannels;
import com.android.server.utils.Slogf;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Locale;

/** Helper class for posting supervision notifications. */
public class SupervisionNotificationHelper {
    @VisibleForTesting
    static final String ACTION_MANAGE_SUPERVISION_APP_LIMITS =
            "android.settings.action.MANAGE_SUPERVISION_APP_LIMITS";

    @VisibleForTesting static final int NOTIFICATION_ID_POLICY_UPDATE = 1;
    @VisibleForTesting static final int NOTIFICATION_ID_TIME_LIMIT_WARNING = 2;

    private final Context mContext;
    private final NotificationManager mNotificationManager;
    private final PackageManager mPackageManager;

    public SupervisionNotificationHelper(
            @NonNull Context context, @NonNull NotificationManager notificationManager) {
        mContext = context;
        mNotificationManager = notificationManager;
        mPackageManager = context.getPackageManager();
    }

    public void postApplicationHiddenNotification(
            @UserIdInt int userId, String packageName, boolean hidden) {
        String title = mContext.getString(R.string.supervision_policy_update_title);
        String appLabel = getApplicationLabel(userId, packageName);
        if (appLabel == null) {
            // Package is uninstalled, just skip the notification.
            return;
        }

        String text =
                mContext.getString(
                        hidden
                                ? R.string.supervision_blocked_app_content
                                : R.string.supervision_unblocked_app_content,
                        appLabel);

        final Intent intent =
                hidden
                        ? new Intent(Settings.ACTION_SUPERVISION_SETTINGS)
                                .setPackage(SupervisionService.SETTINGS_PACKAGE_NAME)
                        : mPackageManager.getLaunchIntentForPackage(packageName);

        postSupervisionNotification(
                userId, packageName, NOTIFICATION_ID_POLICY_UPDATE, title, text, intent);
    }

    public void postApplicationTimeLimitSetNotification(
            @UserIdInt int userId, String packageName, Duration timeLimit) {
        String title = mContext.getString(R.string.supervision_policy_update_title);
        String appLabel = getApplicationLabel(userId, packageName);
        if (appLabel == null) {
            // Package is uninstalled, just skip the notification.
            return;
        }

        String text =
                mContext.getString(
                        R.string.supervision_app_time_limit_set_content_v2,
                        formatDuration(timeLimit),
                        appLabel);

        final Intent intent =
                new Intent(ACTION_MANAGE_SUPERVISION_APP_LIMITS)
                        .setPackage(SupervisionService.SETTINGS_PACKAGE_NAME);

        postSupervisionNotification(
                userId, packageName, NOTIFICATION_ID_POLICY_UPDATE, title, text, intent);
    }

    public void postApplicationTimeLimitWarningNotification(
            @UserIdInt int userId, String packageName, Duration remainingUsage) {
        String appLabel = getApplicationLabel(userId, packageName);
        if (appLabel == null) {
            // Package is uninstalled, just skip the notification.
            return;
        }
        String title =
                mContext.getString(R.string.supervision_app_time_limit_warning_title, appLabel);

        long minutesLeft = remainingUsage.toMinutes();
        String text =
                mContext.getString(
                        R.string.supervision_app_time_limit_warning_content, minutesLeft);

        final Intent intent =
                new Intent(ACTION_MANAGE_SUPERVISION_APP_LIMITS)
                        .setPackage(SupervisionService.SETTINGS_PACKAGE_NAME);

        postSupervisionNotification(
                userId, packageName, NOTIFICATION_ID_TIME_LIMIT_WARNING, title, text, intent);
    }

    private void postSupervisionNotification(
            @UserIdInt int userId,
            @NonNull String tag,
            int notificationId,
            @NonNull String title,
            @NonNull String text,
            @Nullable Intent intent) {
        final Bundle extras = new Bundle();
        extras.putString(
                Notification.EXTRA_SUBSTITUTE_APP_NAME,
                mContext.getString(R.string.notification_channel_parental_controls));
        final Notification notification =
                new Notification.Builder(mContext, SystemNotificationChannels.PARENTAL_CONTROLS)
                        .setSmallIcon(R.drawable.ic_account_child_invert)
                        .setTicker(title)
                        .setColor(mContext.getColor(R.color.system_notification_accent_color))
                        .setContentTitle(title)
                        .setContentText(text)
                        .setContentIntent(createActivityPendingIntent(intent, userId))
                        .setExtras(extras)
                        .setOnlyAlertOnce(true)
                        .build();

        mNotificationManager.notifyAsUser(tag, notificationId, notification, UserHandle.of(userId));
    }

    private PendingIntent createActivityPendingIntent(Intent intent, int userId) {
        if (intent == null) {
            return null;
        }
        return PendingIntent.getActivityAsUser(
                mContext, 0, intent, PendingIntent.FLAG_IMMUTABLE, null, UserHandle.of(userId));
    }

    @Nullable
    private String getApplicationLabel(@UserIdInt int userId, String packageName) {
        try {
            return mPackageManager
                    .getApplicationInfoAsUser(
                            packageName,
                            PackageManager.MATCH_UNINSTALLED_PACKAGES,
                            UserHandle.of(userId))
                    .loadLabel(mPackageManager)
                    .toString();
        } catch (PackageManager.NameNotFoundException e) {
            Slogf.e(SupervisionLog.TAG, "getApplicationLabel: package not found " + packageName);
            return null;
        }
    }

    private String formatDuration(@NonNull Duration duration) {
        ArrayList<Measure> measures = new ArrayList<>();
        if (duration.toHours() > 0) {
            measures.add(new Measure(duration.toHours(), MeasureUnit.HOUR));
        }
        if (duration.toMinutes() % 60 > 0 || measures.isEmpty()) {
            measures.add(new Measure(duration.toMinutes() % 60, MeasureUnit.MINUTE));
        }
        Locale locale = mContext.getResources().getConfiguration().getLocales().get(0);
        return MeasureFormat.getInstance(locale, MeasureFormat.FormatWidth.SHORT)
                .formatMeasures(measures.toArray(Measure[]::new));
    }
}
