/**
* Copyright (C) 2017 The Android Open Source Project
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
import static android.app.Flags.highlightsSectionUi;
import static android.app.Notification.CATEGORY_ALARM;
import static android.app.NotificationRule.RESERVED_ID_PRIORITY_CONVERSATIONS;
import static android.media.AudioAttributes.USAGE_NOTIFICATION;
import static android.service.notification.Adjustment.KEY_NOTIFICATION_RULES;

import android.app.Notification;
import android.app.NotificationChannel;
import android.compat.annotation.ChangeId;
import android.compat.annotation.LoggingOnly;
import android.content.Context;
import android.media.AudioAttributes;
import android.os.Binder;
import android.os.Bundle;
import android.os.RemoteException;
import android.service.notification.Adjustment;
import android.util.Slog;

import com.android.internal.compat.IPlatformCompat;

import java.util.ArrayList;

/**
 * Stores the latest notification channel information for this notification
 */
public class NotificationChannelExtractor implements NotificationSignalExtractor {
    private static final String TAG = "ChannelExtractor";
    private static final boolean DBG = false;

    /**
     * Corrects audio attributes for notifications based on characteristics of the notifications.
     */
    @ChangeId
    @LoggingOnly
    static final long RESTRICT_AUDIO_ATTRIBUTES = 331793339L;

    private RankingConfig mConfig;
    private IPlatformCompat mPlatformCompat;

    public void initialize(Context ctx, NotificationUsageStats usageStats) {
        if (DBG) Slog.d(TAG, "Initializing  " + getClass().getSimpleName() + ".");
    }

    public void setCompatChangeLogger(IPlatformCompat platformCompat) {
        mPlatformCompat = platformCompat;
    }

    public RankingReconsideration process(NotificationRecord old, NotificationRecord record) {
        if (record == null || record.getNotification() == null) {
            if (DBG) Slog.d(TAG, "skipping empty notification");
            return null;
        }

        if (mConfig == null) {
            if (DBG) Slog.d(TAG, "missing config");
            return null;
        }
        NotificationChannel updatedChannel = mConfig.getConversationNotificationChannel(
                record.getSbn().getPackageName(),
                record.getSbn().getUid(), record.getChannel().getId(),
                record.getSbn().getShortcutId(), true, false);
        if (!record.getChannel().equals(updatedChannel)) {
            record.updateSystemNotificationChannel(updatedChannel);
        }

        AudioAttributes attributes = record.getChannel().getAudioAttributes();
        if (attributes == null) {
            if (DBG) Slog.d(TAG, "missing AudioAttributes");
            return null;
        }

        boolean updateAttributes =  false;
        if (!record.getNotification().isStyle(Notification.CallStyle.class)
                && attributes.getUsage() == AudioAttributes.USAGE_NOTIFICATION_RINGTONE) {
            updateAttributes = true;
        }
        if (!CATEGORY_ALARM.equals(record.getNotification().category)
               && attributes.getUsage() == AudioAttributes.USAGE_ALARM) {
            updateAttributes = true;
        }

        if (attributes.getUsage() == AudioAttributes.USAGE_UNKNOWN
                || attributes.getUsage() == AudioAttributes.USAGE_MEDIA) {
            updateAttributes = true;
        }

        if (updateAttributes) {
            reportAudioAttributesChanged(record.getUid());
            NotificationChannel clone = record.getChannel().copy();
            clone.setSound(clone.getSound(), new AudioAttributes.Builder(attributes)
                    .setUsage(USAGE_NOTIFICATION)
                     .build());
            record.updateSystemNotificationChannel(clone);
        }

        // priority conversations are handled as a 'system rule', so now that we know the final
        // (system) channel for the notification, add a priority convo adjustment for priority
        // conversations
        if (nmContextualDisplayLaunch() && highlightsSectionUi()) {
            if (record.getChannel().isImportantConversation() && !record.getChannel().isDemoted()
                && !(record.getSbn().isAppGroup() && record.getNotification().isGroupSummary())) {
                addPriorityConversationRuleAdjustment(record);
            } else {
                if (record.getMatchingRulesAdjustment() != null &&
                        record.getMatchingRulesAdjustment().getSignals().getIntegerArrayList(
                                KEY_NOTIFICATION_RULES) != null) {
                    record.getMatchingRulesAdjustment().getSignals().getIntegerArrayList(
                            KEY_NOTIFICATION_RULES).remove(
                            Integer.valueOf(RESERVED_ID_PRIORITY_CONVERSATIONS));
                }
            }
        }

        return null;
    }

    private void reportAudioAttributesChanged(int uid) {
        final long id = Binder.clearCallingIdentity();
        try {
            mPlatformCompat.reportChangeByUid(RESTRICT_AUDIO_ATTRIBUTES, uid);
        } catch (RemoteException e) {
            Slog.e(TAG, "Unexpected exception while reporting to changecompat", e);
        } finally {
            Binder.restoreCallingIdentity(id);
        }
    }

    @Override
    public void setConfig(RankingConfig config) {
        mConfig = config;
    }

    private void addPriorityConversationRuleAdjustment(NotificationRecord record) {
        Adjustment ruleAdjustment = record.getMatchingRulesAdjustment();
        if (ruleAdjustment == null) {
            ruleAdjustment = new Adjustment(record.getSbn().getPackageName(),
                    record.getKey(), new Bundle(), "", record.getUserId());
            record.addAdjustment(ruleAdjustment);
        }
        if (!ruleAdjustment.getSignals().containsKey(KEY_NOTIFICATION_RULES)) {
            ruleAdjustment.getSignals().putIntegerArrayList(
                    KEY_NOTIFICATION_RULES, new ArrayList<>());
        }
        ArrayList<Integer> ruleIds = ruleAdjustment.getSignals().getIntegerArrayList(
                KEY_NOTIFICATION_RULES);
        if (!ruleIds.contains(RESERVED_ID_PRIORITY_CONVERSATIONS)) {
            ruleIds.add(RESERVED_ID_PRIORITY_CONVERSATIONS);
        }
    }
}
