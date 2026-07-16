/**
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

import static android.app.Flags.nmContextualDisplayLaunch;
import static android.app.NotificationManager.IMPORTANCE_MAX;
import static android.os.Trace.TRACE_TAG_SYSTEM_SERVER;
import static android.service.notification.Adjustment.KEY_GROUP_KEY;
import static android.service.notification.Adjustment.KEY_NOTIFICATION_RULES;
import static android.service.notification.Adjustment.KEY_TYPE;

import static com.android.server.notification.NotificationRecord.CRITICALITY_NORMAL;

import android.app.Notification;
import android.content.Context;
import android.os.Bundle;
import android.os.Trace;
import android.service.notification.Adjustment;
import android.service.notification.StatusBarNotification;
import android.util.Log;
import android.util.Slog;

import com.android.internal.annotations.VisibleForTesting;
import com.android.server.EventLogTags;

import java.util.Objects;

/**
 * Potentially adds an autogrouping adjustment for a record. Otherwise, notifies the group helper
 * for further autogrouping updates with a delay.
 */
public class AutogroupExtractor implements NotificationSignalExtractor {
    static final String TAG = "AutogroupExtractor";
    private static final boolean DBG = Log.isLoggable(TAG, Log.VERBOSE);;
    private GroupHelper mGroupHelper;
    private NotificationManagerPrivate mPrivate;

    // Wait 3 seconds so that the app has a chance to post
    // a group summary or children (complete a group)
    @VisibleForTesting
    static final long DELAY_FORCE_REGROUP_TIME = 3000;

    public void initialize(Context ctx, NotificationUsageStats usageStats) {
        if (DBG) Slog.d(TAG, "Initializing  " + getClass().getSimpleName() + ".");
    }

    public RankingReconsideration process(NotificationRecord old, NotificationRecord record) {
        if (!nmContextualDisplayLaunch()) {
            return null;
        }
        Trace.traceBegin(TRACE_TAG_SYSTEM_SERVER, TAG);
        try {
            if (record == null || record.getNotification() == null) {
                if (DBG) Slog.d(TAG, "skipping empty notification");
                return null;
            }
            if (record.getNotification().getSmallIcon() == null || isCritical(record)) {
                if (DBG) {
                    Slog.d(TAG,
                            "process: skipping crit or iconless notification " + record.getKey());
                }
                return null;
            }

            StatusBarNotification sbn = record.getSbn();
            Notification n = sbn.getNotification();

            StatusBarNotification oldSbn = (old != null) ? old.getSbn() : null;
            if ((oldSbn == null || !Objects.equals(oldSbn.getGroup(), n.getGroup())
                    || !Objects.equals(oldSbn.getNotification().getGroup(), n.getGroup())
                    || oldSbn.getNotification().flags != n.flags
                    || !old.getChannel().getId().equals(record.getChannel().getId())
                    || old.hasAdjustment(KEY_GROUP_KEY))
                    && !record.getProcessedAutogroupOnPost()) {
                record.setProcessedAutogroupOnPost(true);
                // TODO (b/519997788): make this safer to run multiple times so we don't need
                // setProcessedAutogroupOnPost
                boolean willBeAutogrouped =
                        mGroupHelper.onNotificationPosted(record,
                                mPrivate.hasAutoGroupSummary(record));
                if (willBeAutogrouped) {
                    return null;
                } else {
                    return getRegroupReconsideration(record);
                }
            }
            record.setProcessedAutogroupOnPost(true);
            return null;
        } finally {
            Trace.traceEnd(TRACE_TAG_SYSTEM_SERVER);
        }
    }

    public void setNotificationManagerPrivate(NotificationManagerPrivate privateService) {
        mPrivate = privateService;
    }

    @Override
    public void setConfig(RankingConfig config) {
    }

    @Override
    public void setGroupHelper(GroupHelper groupHelper) {
        mGroupHelper = groupHelper;
    }

    private RankingReconsideration getRegroupReconsideration(NotificationRecord record) {
        return new RankingReconsideration(record.getKey(), DELAY_FORCE_REGROUP_TIME) {
            @Override
            public void work() {
                // pass
            }

            @Override
            public void applyChangesLocked(NotificationRecord record) {
                mGroupHelper.onNotificationPostedWithDelay(
                        record, mPrivate.getPostedNotifications(),
                        mPrivate.getSummaryMap());
            }
        };
    }

    /**
     * Check if the notification is classified as critical.
     *
     * @param record the record to test for criticality
     * @return {@code true} if notification is considered critical
     *
     * @see CriticalNotificationExtractor for criteria
     */
    private boolean isCritical(NotificationRecord record) {
        // 0 is the most critical
        return record.getCriticality() < CRITICALITY_NORMAL;
    }
}
