/*
 * Copyright (C) 2023 The Android Open Source Project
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

import static android.app.NotificationManager.IMPORTANCE_MAX;

import android.app.Notification;
import android.app.NotificationChannel;
import android.service.notification.SnoozeCriterion;
import android.util.Log;

import java.util.ArrayList;
import java.util.Objects;

/**
 * Class that stores any field in a NotificationRecord that can change via an extractor.
 * Used to cache previous data used in a sort.
 */
public final class NotificationRecordExtractorData {
    private static final String TAG = "NotifRecordExtractor";
    private static final boolean DEBUG = false;
    private final int mPosition;
    private final int mVisibility;
    private final boolean mShowBadge;
    private final boolean mAllowBubble;
    private final boolean mIsBubble;
    private final NotificationChannel mChannel;
    private final String mGroupKey;
    private final ArrayList<String> mOverridePeople;
    private final ArrayList<SnoozeCriterion> mSnoozeCriteria;
    private final Integer mUserSentiment;
    private final Integer mSuppressVisually;
    private final ArrayList<Notification.Action> mSystemSmartActions;
    private final ArrayList<CharSequence> mSmartReplies;
    private final int mImportance;
    private final int mProposedImportance;
    private final int mHighestPriorityMatchingRule;

    // These fields may not trigger a reranking but diffs here may be logged.
    private final float mRankingScore;
    private final boolean mIsConversation;
    private final boolean mSensitiveContent;
    private final String mSummarization;
    private final boolean mIsAppGroup;

    NotificationRecordExtractorData(int position, NotificationRecord r) {
        this(position,
                r.getPackageVisibilityOverride(),
                r.canShowBadge(),
                r.canBubble(),
                r.getNotification().isBubbleNotification(),
                r.getChannel(),
                r.getGroupKey(),
                r.getPeopleOverride(),
                r.getSnoozeCriteria(),
                r.getUserSentiment(),
                r.getSuppressedVisualEffects(),
                r.getSystemGeneratedSmartActions(),
                r.getSmartReplies(),
                r.getImportance(),
                r.getRankingScore(),
                r.isConversation(),
                r.getProposedImportance(),
                r.hasSensitiveContent(),
                r.getSummarization(),
                r.getHighestPriorityMatchingRule(),
                r.getSbn().isAppGroup());
    }

    NotificationRecordExtractorData(int position, int visibility, boolean showBadge,
            boolean allowBubble, boolean isBubble, NotificationChannel channel, String groupKey,
            ArrayList<String> overridePeople, ArrayList<SnoozeCriterion> snoozeCriteria,
            Integer userSentiment, Integer suppressVisually,
            ArrayList<Notification.Action> systemSmartActions,
            ArrayList<CharSequence> smartReplies, int importance, float rankingScore,
            boolean isConversation, int proposedImportance, boolean sensitiveContent,
            String summarization, int highestPriorityMatchingRule, boolean isAppGroup) {
        mPosition = position;
        mVisibility = visibility;
        mShowBadge = showBadge;
        mAllowBubble = allowBubble;
        mIsBubble = isBubble;
        mChannel = channel;
        mGroupKey = groupKey;
        mOverridePeople = overridePeople;
        mSnoozeCriteria = snoozeCriteria;
        mUserSentiment = userSentiment;
        mSuppressVisually = suppressVisually;
        mSystemSmartActions = systemSmartActions;
        mSmartReplies = smartReplies;
        mImportance = importance;
        mRankingScore = rankingScore;
        mIsConversation = isConversation;
        mProposedImportance = proposedImportance;
        mSensitiveContent = sensitiveContent;
        mSummarization = summarization;
        mHighestPriorityMatchingRule = highestPriorityMatchingRule;
        mIsAppGroup = isAppGroup;
    }

    // Returns whether the provided NotificationRecord differs from the cached data in any way.
    // Should be guarded by mNotificationLock; not annotated here as this class is static.
    boolean hasDiffForRankingLocked(NotificationRecord r, int newPosition) {
        if (DEBUG) {
            logDetailedDiff(r, newPosition);
        }

        return mPosition != newPosition
                || mVisibility != r.getPackageVisibilityOverride()
                || mShowBadge != r.canShowBadge()
                || mAllowBubble != r.canBubble()
                || mIsBubble != r.getNotification().isBubbleNotification()
                || !Objects.equals(mChannel, r.getChannel())
                || !Objects.equals(mGroupKey, r.getGroupKey())
                || !Objects.equals(mOverridePeople, r.getPeopleOverride())
                || !Objects.equals(mSnoozeCriteria, r.getSnoozeCriteria())
                || !Objects.equals(mUserSentiment, r.getUserSentiment())
                || !Objects.equals(mSuppressVisually, r.getSuppressedVisualEffects())
                || !Objects.equals(mSystemSmartActions, r.getSystemGeneratedSmartActions())
                || !Objects.equals(mSmartReplies, r.getSmartReplies())
                || mImportance != r.getImportance()
                || mProposedImportance != r.getProposedImportance()
                || mSensitiveContent != r.hasSensitiveContent()
                || !Objects.equals(mSummarization, r.getSummarization())
                || mHighestPriorityMatchingRule != r.getHighestPriorityMatchingRule();
    }

    // Returns whether the NotificationRecord has a change from this data for which we should
    // log an update. This method specifically targets fields that may be changed via
    // adjustments from the assistant.
    //
    // Fields here are the union of things in NotificationRecordLogger.shouldLogReported
    // and NotificationRecord.applyAdjustments.
    //
    // Should be guarded by mNotificationLock; not annotated here as this class is static.
    boolean hasDiffForLoggingLocked(NotificationRecord r, int newPosition) {
        return mPosition != newPosition
                || !Objects.equals(mChannel, r.getChannel())
                || !Objects.equals(mGroupKey, r.getGroupKey())
                || !Objects.equals(mOverridePeople, r.getPeopleOverride())
                || !Objects.equals(mSnoozeCriteria, r.getSnoozeCriteria())
                || !Objects.equals(mUserSentiment, r.getUserSentiment())
                || !Objects.equals(mSystemSmartActions, r.getSystemGeneratedSmartActions())
                || !Objects.equals(mSmartReplies, r.getSmartReplies())
                || mImportance != r.getImportance()
                || !r.rankingScoreMatches(mRankingScore)
                || mIsConversation != r.isConversation()
                || mProposedImportance != r.getProposedImportance()
                || mSensitiveContent != r.hasSensitiveContent()
                || !Objects.equals(mSummarization, r.getSummarization())
                || mHighestPriorityMatchingRule != r.getHighestPriorityMatchingRule();
    }

    boolean hasAutoGroupLogDiff(NotificationRecord r) {
        return mIsAppGroup && mIsAppGroup != r.getSbn().isAppGroup()
                && r.getSbn().getOverrideGroupKey() != null;
    }

    private void logDetailedDiff(NotificationRecord r, int newPosition) {
        Log.d(TAG, "Diffing " + r.getKey());
        if (mPosition != newPosition) {
            Log.d(TAG, "Position different");
        }
        if (mVisibility != r.getPackageVisibilityOverride()) {
            Log.d(TAG, "Visibility different");
        }
        if (mShowBadge != r.canShowBadge()) {
            Log.d(TAG, "canShowBadge different");
        }
        if (mAllowBubble != r.canBubble()) {
            Log.d(TAG, "canBubble different");
        }
        if (mIsBubble != r.getNotification().isBubbleNotification()) {
            Log.d(TAG, "isBubble different");
        }
        if (!Objects.equals(mChannel, r.getChannel())) {
            Log.d(TAG, "channel different");
        }
        if (!Objects.equals(mGroupKey, r.getGroupKey())) {
            Log.d(TAG, "group key different: " + mGroupKey + " vs " + r.getGroupKey());
        }
        if (!Objects.equals(mOverridePeople, r.getPeopleOverride())) {
            Log.d(TAG, "people override different");
        }
        if (!Objects.equals(mSnoozeCriteria, r.getSnoozeCriteria())) {
            Log.d(TAG, "snooze different");
        }
        if (!Objects.equals(mUserSentiment, r.getUserSentiment())) {
            Log.d(TAG, "sentiment different");
        }
        if (!Objects.equals(mSuppressVisually, r.getSuppressedVisualEffects())) {
            Log.d(TAG, "suppressed viz different");
        }
        if (!Objects.equals(mSystemSmartActions, r.getSystemGeneratedSmartActions())) {
            Log.d(TAG, "system smart actions different");
        }
        if (!Objects.equals(mSmartReplies, r.getSmartReplies())) {
            Log.d(TAG, "smart replies different");
        }
        if (mImportance != r.getImportance()) {
            Log.d(TAG, "importance different");
        }
        if (mProposedImportance != r.getProposedImportance()) {
            Log.d(TAG, "proposed importance different");
        }
        if (mSensitiveContent != r.hasSensitiveContent()) {
            Log.d(TAG, "sensitive content different");
        }
        if (!Objects.equals(mSummarization, r.getSummarization())) {
            Log.d(TAG, "summarization different");
        }
        if (mHighestPriorityMatchingRule != r.getHighestPriorityMatchingRule()) {
            Log.d(TAG, "rule id different");
        }
        if (mIsAppGroup != r.getSbn().isAppGroup()) {
            Log.d(TAG, "isAppGroup different");
        }
    }
}
