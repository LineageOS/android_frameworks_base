/*
 * Copyright (C) 2014 The Android Open Source Project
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

import static android.app.Flags.highlightsSectionUi;
import static android.app.Flags.messagingLights;
import static android.app.Flags.nmContextualDisplayLaunch;
import static android.app.NotificationChannel.USER_LOCKED_IMPORTANCE;
import static android.app.NotificationManager.IMPORTANCE_DEFAULT;
import static android.app.NotificationManager.IMPORTANCE_HIGH;
import static android.app.NotificationManager.IMPORTANCE_LOW;
import static android.app.NotificationManager.IMPORTANCE_MAX;
import static android.app.NotificationManager.IMPORTANCE_MIN;
import static android.app.NotificationManager.IMPORTANCE_NONE;
import static android.app.NotificationManager.IMPORTANCE_UNSPECIFIED;
import static android.service.notification.Adjustment.KEY_BREAKTHROUGH_ALL_MODES;
import static android.service.notification.Adjustment.KEY_CONTEXTUAL_ACTIONS;
import static android.service.notification.Adjustment.KEY_DYNAMIC_BUNDLE;
import static android.service.notification.Adjustment.KEY_GROUP_KEY;
import static android.service.notification.Adjustment.KEY_HIGHLIGHT;
import static android.service.notification.Adjustment.KEY_IMPORTANCE;
import static android.service.notification.Adjustment.KEY_IMPORTANCE_PROPOSAL;
import static android.service.notification.Adjustment.KEY_LIGHT;
import static android.service.notification.Adjustment.KEY_MODE_BREAKTHROUGH_LIST;
import static android.service.notification.Adjustment.KEY_NOTIFICATION_RULES;
import static android.service.notification.Adjustment.KEY_NOT_CONVERSATION;
import static android.service.notification.Adjustment.KEY_PEOPLE;
import static android.service.notification.Adjustment.KEY_RANKING_SCORE;
import static android.service.notification.Adjustment.KEY_SENSITIVE_CONTENT;
import static android.service.notification.Adjustment.KEY_SNOOZE_CRITERIA;
import static android.service.notification.Adjustment.KEY_SOUND;
import static android.service.notification.Adjustment.KEY_SUMMARIZATION;
import static android.service.notification.Adjustment.KEY_TEXT_REPLIES;
import static android.service.notification.Adjustment.KEY_TYPE;
import static android.service.notification.Adjustment.KEY_UNCLASSIFY;
import static android.service.notification.Adjustment.KEY_USER_SENTIMENT;
import static android.service.notification.NotificationListenerService.Ranking.USER_SENTIMENT_NEUTRAL;
import static android.service.notification.NotificationListenerService.Ranking.USER_SENTIMENT_POSITIVE;

import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.KeyguardManager;
import android.app.Notification;
import android.app.Notification.BridgedNotificationMetadata;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.NotificationRule;
import android.app.Person;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.pm.PackageManagerInternal;
import android.content.pm.ShortcutInfo;
import android.graphics.Bitmap;
import android.media.AudioAttributes;
import android.media.AudioSystem;
import android.metrics.LogMaker;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.Trace;
import android.os.UserHandle;
import android.os.VibrationEffect;
import android.provider.ContactsContract;
import android.provider.Settings;
import android.service.notification.Adjustment;
import android.service.notification.NotificationListenerService;
import android.service.notification.NotificationRecordProto;
import android.service.notification.NotificationStats;
import android.service.notification.SnoozeCriterion;
import android.service.notification.StatusBarNotification;
import android.text.TextUtils;
import android.util.ArraySet;
import android.util.Log;
import android.util.Slog;
import android.util.proto.ProtoOutputStream;
import android.widget.RemoteViews;

import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.logging.MetricsLogger;
import com.android.internal.logging.nano.MetricsProto.MetricsEvent;
import com.android.server.EventLogTags;
import com.android.server.LocalServices;
import com.android.server.uri.UriGrantsManagerInternal;

import dalvik.annotation.optimization.NeverCompile;

import java.io.PrintWriter;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.reflect.Array;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Holds data about notifications that should not be shared with the
 * {@link android.service.notification.NotificationListenerService}s.
 *
 * <p>These objects should not be mutated unless the code is synchronized
 * on {@link NotificationManagerService#mNotificationLock}, and any
 * modification should be followed by a sorting of that list.</p>
 *
 * <p>Is sortable by {@link NotificationComparator}.</p>
 */
@Hide
public final class NotificationRecord {
    static final String TAG = "NotificationRecord";
    static final boolean DBG = Log.isLoggable(TAG, Log.DEBUG);
    // the period after which a notification is updated where it can make sound
    private static final int MAX_SOUND_DELAY_MS = 2000;
    private final StatusBarNotification sbn;
    private final UriGrantsManagerInternal mUgmInternal;
    final int mTargetSdkVersion;
    final int mOriginalFlags;
    private final Context mContext;
    private KeyguardManager mKeyguardManager;
    private final PowerManager mPowerManager;
    NotificationUsageStats.SingleNotificationStats stats;
    boolean isCanceled;
    IBinder permissionOwner;

    /**
     * Indicates that the notification does not reference any valid contacts.
     */
    @Hide
    public static final float CONTACT_LEVEL_NONE = 0f;

    /**
     * Affinity will be equal to or greater than this value on notifications
     * that reference a valid contact.
     */
    @Hide
    public static final float CONTACT_LEVEL_CONTACT = 0.5f;

    /**
     * Affinity will be equal to or greater than this value on notifications
     * that reference a starred contact.
     */
    @Hide
    public static final float CONTACT_LEVEL_STARRED_CONTACT = 1f;

    /**
     * Intended to bypass all other ranking, notification should be placed above all others.
     * In the automotive case, the notification would be used to tell a driver to pull over
     * immediately
     */
    @Hide
    public static final int CRITICALITY_CRITICAL = 0;

    /**
     * Indicates a notification should be place above all notifications except those marked as
     * critical. In the automotive case this is a check engine light.
     */
    @Hide
    public static final int CRITICALITY_LOW = 1;

    /**
     * Normal notification.
     */
    @Hide
    public static final int CRITICALITY_NORMAL = 2;

    @Hide
    @IntDef(flag = true, prefix = {"CRITICALITY_"}, value = {
            CRITICALITY_CRITICAL,
            CRITICALITY_LOW,
            CRITICALITY_NORMAL
    })
    @Retention(RetentionPolicy.SOURCE)
    public @interface Criticality{}

    static final boolean DEFAULT_ENABLE_CONTACT_COLOR_FOR_CALLS = true;
    static final boolean DEFAULT_ENABLE_CONTACT_COLOR_FOR_MESSAGES = true;

    // These members are used by NotificationSignalExtractors
    // to communicate with the ranking module.
    private float mContactAffinity;
    private @Nullable @ContactsContract.ContactColor String mContactColor;
    private boolean mEnableContactColorForCalls = DEFAULT_ENABLE_CONTACT_COLOR_FOR_CALLS;
    private boolean mEnableContactColorForMessages =
            android.app.Flags.messagingLights() && DEFAULT_ENABLE_CONTACT_COLOR_FOR_MESSAGES;

    // is this notification currently being intercepted by Zen Mode?
    private boolean mIntercept;
    // has the intercept value been set explicitly? we only want to log it if new or changed
    private boolean mInterceptSet;

    // is this notification hidden since the app pkg is suspended?
    private boolean mHidden;

    // The timestamp used for ranking.
    private long mRankingTimeMs;

    // The first post time, stable across updates.
    private long mCreationTimeMs;

    // The most recent visibility event.
    private long mVisibleSinceMs;

    // The most recent update time, or the creation time if no updates.
    @VisibleForTesting
    final long mUpdateTimeMs;

    // The most recent interruption time, or the creation time if no updates. Differs from the
    // above value because updates are filtered based on whether they actually interrupted the
    // user
    private long mInterruptionTimeMs;

    // The most recent time the notification made noise or buzzed the device, or -1 if it did not.
    private long mLastAudiblyAlertedMs;

    // Is this record an update of an old record?
    public boolean isUpdate;
    private int mPackagePriority;

    private int mAuthoritativeRank;
    private String mGlobalSortKey;
    private int mPackageVisibility;
    private int mSystemImportance = IMPORTANCE_UNSPECIFIED;
    private int mAssistantImportance = IMPORTANCE_UNSPECIFIED;
    private int mRuleImportance = IMPORTANCE_UNSPECIFIED;
    private int mRuleImportanceReason = 0;
    private int mImportance = IMPORTANCE_UNSPECIFIED;
    private float mRankingScore = 0f;
    // Field used in global sort key to bypass normal notifications
    private int mCriticality = CRITICALITY_NORMAL;
    // A MetricsEvent.NotificationImportanceExplanation, tracking source of mImportance.
    private int mImportanceExplanationCode = MetricsEvent.IMPORTANCE_EXPLANATION_UNKNOWN;
    // A MetricsEvent.NotificationImportanceExplanation for initial importance.
    private int mInitialImportanceExplanationCode = MetricsEvent.IMPORTANCE_EXPLANATION_UNKNOWN;

    private int mSuppressedVisualEffects = 0;
    private boolean mPreChannelsNotification = true;
    private Uri mSound;
    private Uri mRuleSound;
    private int mRuleSoundReason = 0;
    private VibrationEffect mVibration;
    private @NonNull AudioAttributes mAttributes;
    // The applied channel
    private NotificationChannel mChannel;
    // The channel provided by the app
    private final NotificationChannel mAppChannel;
    // The channel provided by the NAS (via KEY_TYPE or KEY_NOTIFICATION_RULES)
    private NotificationChannel mAsstChannel;
    // The channel provided by the OS (e.g. a conversation channel)
    private NotificationChannel mSystemChannel;
    private int mRuleChannelReason = 0;
    private ArrayList<String> mPeopleOverride;
    private ArrayList<SnoozeCriterion> mSnoozeCriteria;
    private boolean mShowBadge;
    private boolean mAllowBubble;
    private Light mLight;
    private Light mAsstLight;
    private int mRuleLightReason = 0;
    private boolean mIsNotConversationOverride;
    private ShortcutInfo mShortcutInfo;
    private boolean mProcessedAutogroupOnPost;
    /**
     * This list contains system generated smart actions from NAS, app-generated smart actions are
     * stored in Notification.actions with isContextual() set to true.
     */
    private ArrayList<Notification.Action> mSystemGeneratedSmartActions;
    private ArrayList<CharSequence> mSmartReplies;

    // The ID of the highest-priority matching NotificationRule for this record.
    private int mHighestPriorityMatchingRule;

    private final List<Adjustment> mAdjustments;
    private String mAdjustmentIssuer;
    private final NotificationStats mStats;
    private int mUserSentiment;
    private boolean mIsInterruptive;
    private boolean mTextChanged;
    private boolean mRecordedInterruption;
    private int mNumberOfSmartRepliesAdded;
    private int mNumberOfSmartActionsAdded;
    private int mNumberOfAnimatedRepliesAdded;
    private int mNumberOfAnimatedActionsAdded;
    private boolean mSuggestionsGeneratedByAssistant;
    private boolean mEditChoicesBeforeSending;
    private boolean mHasSeenSmartReplies;
    private boolean mFlagBubbleRemoved;
    private boolean mPostSilently;
    private boolean mHasSentValidMsg;
    private boolean mAppDemotedFromConvo;
    private boolean mPkgAllowedAsConvo;
    private boolean mImportanceFixed;
    /**
     * Whether this notification (and its channels) should be considered user locked. Used in
     * conjunction with user sentiment calculation.
     */
    private boolean mIsAppImportanceLocked;
    private ArraySet<Uri> mGrantableUris;

    // Storage for phone numbers that were found to be associated with
    // contacts in this notification.
    private ArraySet<String> mPhoneNumbers;

    // Whether this notification record should have an update logged the next time notifications
    // are sorted.
    private boolean mPendingLogUpdate = false;
    private int mProposedImportance = IMPORTANCE_UNSPECIFIED;
    private boolean mSensitiveContent = false;
    // Whether an app has attempted to cancel this notification after it has been marked as
    // lifetime extended.
    private boolean mCanceledAfterLifetimeExtension = false;

    // type of the bundle if the notification was classified
    private int mBundleType = Adjustment.TYPE_OTHER;

    private String mSummarization = null;

    // If this notification was unclassified, whether the notification's original group summary
    // was present at the time of unclassification.
    private boolean mHadGroupSummaryWhenUnclassified = false;

    // If this notification was classified into a bundle, this value stores the visibility of the
    // original channel associated with this notification. If the original channel is set to be
    // secret, that information should override any more generous visibility settings on the newly
    // assigned bundle.
    private int mOriginalChannelVisibility = NotificationManager.VISIBILITY_NO_OVERRIDE;

    // For bridged notifications, this is the UID of the corresponding local app, if it exists.
    // Used for permission checks against the local app's notification permissions.
    private int mBridgedAppUid = android.os.Process.INVALID_UID;

    // Whether this notification is a real call incoming notification.
    private boolean mIsRealCallIncomingNotification = false;

    // Whether this notification should (as determined by a HIGHLIGHT_AND_ALERT notification rule)
    // bypass all mode filtering, and the rule ID from that adjustment.
    private boolean mShouldBreakthroughAllModes = false;
    private int mBreakthroughAllModesReason = 0;

    // The set of mode IDs that this rule should be permitted to break through, and the rule(s)
    // that provided the corresponding adjustment(s).
    private ArraySet<String> mModeBreakthroughIds;
    private List<Integer> mModeBreakthroughIdsReasons;

    public NotificationRecord(Context context, StatusBarNotification sbn,
            NotificationChannel channel) {
        this.sbn = sbn;
        mTargetSdkVersion = LocalServices.getService(PackageManagerInternal.class)
                .getPackageTargetSdkVersion(sbn.getPackageName());
        mUgmInternal = LocalServices.getService(UriGrantsManagerInternal.class);
        mOriginalFlags = sbn.getNotification().flags;
        mRankingTimeMs = calculateRankingTimeMs(0L);
        mCreationTimeMs = sbn.getPostTime();
        mUpdateTimeMs = mCreationTimeMs;
        mInterruptionTimeMs = mCreationTimeMs;
        mContext = context;
        mKeyguardManager = mContext.getSystemService(KeyguardManager.class);
        mPowerManager = mContext.getSystemService(PowerManager.class);
        stats = new NotificationUsageStats.SingleNotificationStats();
        mAppChannel = channel;
        mChannel = mAppChannel;
        mPreChannelsNotification = isPreChannelsNotification();
        mSound = calculateSound();
        mVibration = calculateVibration();
        mAttributes = calculateAttributes();
        mImportance = calculateInitialImportance();
        mLight = calculateLights();
        mAdjustments = new ArrayList<>();
        mStats = new NotificationStats();
        calculateUserSentiment();
        calculateGrantableUris();
        calculateBridgingInfo();
    }

    /**
     * If this is a bridged notification, find the UID of the corresponding local app and store it.
     */
    private void calculateBridgingInfo() {
        if (android.app.Flags.bridgedNotifications()) {
            BridgedNotificationMetadata bridgedMetadata =
                    this.sbn.getNotification().getBridgedNotificationMetadata();
            if (bridgedMetadata != null) {
                mBridgedAppUid = LocalServices.getService(
                        PackageManagerInternal.class).getPackageUid(
                        bridgedMetadata.getPackageName(), 0, getUserId());
            }
        }
    }

    private boolean isPreChannelsNotification() {
        if (NotificationChannel.DEFAULT_CHANNEL_ID.equals(getChannel().getId())) {
            if (mTargetSdkVersion < Build.VERSION_CODES.O) {
                return true;
            }
        }
        return false;
    }

    private Uri calculateSound() {
        final Notification n = getSbn().getNotification();

        // No notification sounds on tv
        if (mContext.getPackageManager().hasSystemFeature(PackageManager.FEATURE_LEANBACK)) {
            return null;
        }

        Uri sound = mChannel.getSound();
        if (mPreChannelsNotification && (getChannel().getUserLockedFields()
                & NotificationChannel.USER_LOCKED_SOUND) == 0) {

            final boolean useDefaultSound = (n.defaults & Notification.DEFAULT_SOUND) != 0;
            if (useDefaultSound) {
                sound = Settings.System.DEFAULT_NOTIFICATION_URI;
            } else {
                sound = n.sound;
            }
        }
        if (mRuleSound != null) {
            return mRuleSound;
        }
        return sound;
    }

    private Light calculateLights() {
        if (mAsstLight != null) {
            return mAsstLight;
        }
        int defaultLightColor = mContext.getResources().getColor(
                com.android.internal.R.color.config_defaultNotificationColor);
        int defaultLightOn = mContext.getResources().getInteger(
                com.android.internal.R.integer.config_defaultNotificationLedOn);
        int defaultLightOff = mContext.getResources().getInteger(
                com.android.internal.R.integer.config_defaultNotificationLedOff);

        int channelLightColor = getChannel().getLightColor() != 0 ? getChannel().getLightColor()
                : defaultLightColor;
        Light light = getChannel().shouldShowLights() ? new Light(channelLightColor,
                defaultLightOn, defaultLightOff) : null;
        if (mPreChannelsNotification
                && (getChannel().getUserLockedFields()
                & NotificationChannel.USER_LOCKED_LIGHTS) == 0) {
            final Notification notification = getSbn().getNotification();
            if ((notification.flags & Notification.FLAG_SHOW_LIGHTS) != 0) {
                light = new Light(notification.ledARGB, notification.ledOnMS,
                        notification.ledOffMS);
                if ((notification.defaults & Notification.DEFAULT_LIGHTS) != 0) {
                    light = new Light(defaultLightColor, defaultLightOn,
                            defaultLightOff);
                }
            } else {
                light = null;
            }
        }
        return light;
    }

    private VibrationEffect getVibrationForChannel(
            NotificationChannel channel, VibratorHelper helper, boolean insistent) {
        if (!channel.shouldVibrate()) {
            return null;
        }

        final VibrationEffect vibration = channel.getVibrationEffect();
        if (vibration != null && helper.areEffectComponentsSupported(vibration)) {
            // Adjust the vibration's repeat behavior based on the `insistent` property.
            return vibration.applyRepeatingIndefinitely(insistent, /* loopDelayMs= */ 0);
        }

        VibrationEffect vibrationFromPattern = VibratorHelper.createWaveformVibration(
                channel.getVibrationPattern(), insistent);
        if (vibrationFromPattern != null) {
            return vibrationFromPattern;
        }

        if (com.android.server.notification.Flags.notificationVibrationInSoundUriForChannel()) {
            final VibrationEffect vibrationEffectFromSoundUri =
                    helper.createVibrationEffectFromSoundUri(channel.getSound(), insistent);
            if (vibrationEffectFromSoundUri != null) {
                return vibrationEffectFromSoundUri;
            }
        }

        return helper.createDefaultVibration(insistent);
    }

    private VibrationEffect calculateVibration() {
        VibratorHelper helper = new VibratorHelper(mContext);
        final Notification notification = getSbn().getNotification();
        final boolean insistent = (notification.flags & Notification.FLAG_INSISTENT) != 0;

        if (mPreChannelsNotification
                && (getChannel().getUserLockedFields()
                & NotificationChannel.USER_LOCKED_VIBRATION) == 0) {
            final boolean useDefaultVibrate =
                    (notification.defaults & Notification.DEFAULT_VIBRATE) != 0;
            if (useDefaultVibrate) {
                return helper.createDefaultVibration(insistent);
            }
            return helper.createWaveformVibration(notification.vibrate, insistent);
        }
        return getVibrationForChannel(getChannel(), helper, insistent);
    }

    private @NonNull AudioAttributes calculateAttributes() {
        final Notification n = getSbn().getNotification();
        AudioAttributes attributes = getChannel().getAudioAttributes();
        if (attributes == null) {
            attributes = Notification.AUDIO_ATTRIBUTES_DEFAULT;
        }

        if (mPreChannelsNotification
                && (getChannel().getUserLockedFields()
                & NotificationChannel.USER_LOCKED_SOUND) == 0) {
            if (n.audioAttributes != null) {
                // prefer audio attributes to stream type
                attributes = n.audioAttributes;
            } else if (n.audioStreamType >= 0
                    && n.audioStreamType < AudioSystem.getNumStreamTypes()) {
                // the stream type is valid, use it
                attributes = new AudioAttributes.Builder()
                        .setInternalLegacyStreamType(n.audioStreamType)
                        .build();
            } else if (n.audioStreamType != AudioSystem.STREAM_DEFAULT) {
                Log.w(TAG, String.format("Invalid stream type: %d", n.audioStreamType));
            }
        }
        return attributes;
    }

    private int calculateInitialImportance() {
        final Notification n = getSbn().getNotification();
        int importance = getChannel().getImportance();  // Post-channels notifications use this
        if (highlightsSectionUi()) {
            // apps cannot highlight their own notifications
            importance = Math.min(IMPORTANCE_HIGH, importance);
        }
        mInitialImportanceExplanationCode = getChannel().hasUserSetImportance()
                ? MetricsEvent.IMPORTANCE_EXPLANATION_USER
                : MetricsEvent.IMPORTANCE_EXPLANATION_APP;

        // Migrate notification priority flag to a priority value.
        if (0 != (n.flags & Notification.FLAG_HIGH_PRIORITY)) {
            n.priority = Notification.PRIORITY_MAX;
        }

        // Convert priority value to an importance value, used only for pre-channels notifications.
        int requestedImportance = IMPORTANCE_DEFAULT;
        n.priority = NotificationManagerService.clamp(n.priority, Notification.PRIORITY_MIN,
                Notification.PRIORITY_MAX);
        switch (n.priority) {
            case Notification.PRIORITY_MIN:
                requestedImportance = IMPORTANCE_MIN;
                break;
            case Notification.PRIORITY_LOW:
                requestedImportance = IMPORTANCE_LOW;
                break;
            case Notification.PRIORITY_DEFAULT:
                requestedImportance = IMPORTANCE_DEFAULT;
                break;
            case Notification.PRIORITY_HIGH:
            case Notification.PRIORITY_MAX:
                requestedImportance = IMPORTANCE_HIGH;
                break;
        }
        stats.requestedImportance = requestedImportance;
        stats.isNoisy = mSound != null || mVibration != null;

        // For pre-channels notifications, apply system overrides and then use requestedImportance
        // as importance.
        if (mPreChannelsNotification
                && (importance == IMPORTANCE_UNSPECIFIED
                || (!getChannel().hasUserSetImportance()))) {
            if (!stats.isNoisy && requestedImportance > IMPORTANCE_LOW) {
                requestedImportance = IMPORTANCE_LOW;
            }

            if (stats.isNoisy) {
                if (requestedImportance < IMPORTANCE_DEFAULT) {
                    requestedImportance = IMPORTANCE_DEFAULT;
                }
            }

            if (n.fullScreenIntent != null) {
                requestedImportance = IMPORTANCE_HIGH;
            }
            importance = requestedImportance;
            mInitialImportanceExplanationCode =
                    MetricsEvent.IMPORTANCE_EXPLANATION_APP_PRE_CHANNELS;
        }

        stats.naturalImportance = importance;
        return importance;
    }

    // copy any notes that the ranking system may have made before the update
    public void copyRankingInformation(NotificationRecord previous) {
        mContactAffinity = previous.mContactAffinity;
        mContactColor = previous.mContactColor;
        mEnableContactColorForCalls = previous.mEnableContactColorForCalls;
        mEnableContactColorForMessages = previous.mEnableContactColorForMessages;
        mPackagePriority = previous.mPackagePriority;
        mPackageVisibility = previous.mPackageVisibility;
        mIntercept = previous.mIntercept;
        mHidden = previous.mHidden;
        mRankingTimeMs = calculateRankingTimeMs(previous.getRankingTimeMs());
        mCreationTimeMs = previous.mCreationTimeMs;
        mVisibleSinceMs = previous.mVisibleSinceMs;
        if (previous.getSbn().getOverrideGroupKey() != null) {
            getSbn().setOverrideGroupKey(previous.getSbn().getOverrideGroupKey());
        }
        // Don't copy importance information or mGlobalSortKey, recompute them.
    }

    public Notification getNotification() {
        return getSbn().getNotification();
    }

    public int getFlags() {
        return getSbn().getNotification().flags;
    }

    public UserHandle getUser() {
        return getSbn().getUser();
    }

    public String getKey() {
        return getSbn().getKey();
    }

    /** @deprecated Use {@link #getUser()} instead. */
    public int getUserId() {
        return getSbn().getUserId();
    }

    public int getUid() {
        return getSbn().getUid();
    }

    void dump(ProtoOutputStream proto, long fieldId, boolean redact, int state) {
        final long token = proto.start(fieldId);

        proto.write(NotificationRecordProto.KEY, getSbn().getKey());
        proto.write(NotificationRecordProto.STATE, state);
        if (getChannel() != null) {
            proto.write(NotificationRecordProto.CHANNEL_ID, getChannel().getId());
        }
        proto.write(NotificationRecordProto.CAN_SHOW_LIGHT, getLight() != null);
        proto.write(NotificationRecordProto.CAN_VIBRATE, getVibration() != null);
        proto.write(NotificationRecordProto.FLAGS, getSbn().getNotification().flags);
        proto.write(NotificationRecordProto.GROUP_KEY, getGroupKey());
        proto.write(NotificationRecordProto.IMPORTANCE, getImportance());
        if (getSound() != null) {
            proto.write(NotificationRecordProto.SOUND, getSound().toString());
        }
        if (getAudioAttributes() != null) {
            getAudioAttributes().dumpDebug(proto, NotificationRecordProto.AUDIO_ATTRIBUTES);
        }
        proto.write(NotificationRecordProto.PACKAGE, getSbn().getPackageName());
        proto.write(NotificationRecordProto.DELEGATE_PACKAGE, getSbn().getOpPkg());

        proto.end(token);
    }

    String formatRemoteViews(RemoteViews rv) {
        if (rv == null) return "null";
        return String.format("%s/0x%08x (%d bytes): %s",
                rv.getPackage(), rv.getLayoutId(), rv.estimateMemoryUsage(), rv.toString());
    }

    // Avoid size overhead of debugging code.
    @NeverCompile
    void dump(PrintWriter pw, String prefix, Context baseContext, boolean redact) {
        final Notification notification = getSbn().getNotification();
        pw.println(prefix + this);
        prefix = prefix + "  ";
        pw.println(prefix + "uid=" + getSbn().getUid() + " userId=" + getSbn().getUserId());
        pw.println(prefix + "opPkg=" + getSbn().getOpPkg());
        pw.println(prefix + "icon=" + notification.getSmallIcon());
        pw.println(prefix + "flags=" + Notification.flagsToString(notification.flags));
        pw.println(prefix + "originalFlags=" + Notification.flagsToString(mOriginalFlags));
        pw.println(prefix + "pri=" + notification.priority);
        pw.println(prefix + "key=" + getSbn().getKey());
        pw.println(prefix + "seen=" + mStats.hasSeen());
        pw.println(prefix + "groupKey=" + getGroupKey());
        pw.println(prefix + "notification=");
        dumpNotification(pw, prefix + prefix, notification, redact);
        pw.println(prefix + "publicNotification=");
        dumpNotification(pw, prefix + prefix, notification.publicVersion, redact);
        pw.println(prefix + "stats=" + stats.toString());
        pw.println(prefix + "mContactAffinity=" + mContactAffinity);
        pw.println(prefix + "mContactColor=" + mContactColor);
        pw.println(prefix + "mEnableContactColorForCalls=" + mEnableContactColorForCalls);
        pw.println(prefix + "mEnableContactColorForMessages=" + mEnableContactColorForMessages);
        pw.println(prefix + "mPackagePriority=" + mPackagePriority);
        pw.println(prefix + "mPackageVisibility=" + mPackageVisibility);
        pw.println(prefix + "mSystemImportance="
                + NotificationListenerService.Ranking.importanceToString(mSystemImportance));
        pw.println(prefix + "mAsstImportance="
                + NotificationListenerService.Ranking.importanceToString(mAssistantImportance));
        pw.println(prefix + "mRuleImportance="
                + NotificationListenerService.Ranking.importanceToString(mRuleImportance));
        pw.println(prefix + "mImportance="
                + NotificationListenerService.Ranking.importanceToString(mImportance));
        pw.println(prefix + "mImportanceExplanation=" + getImportanceExplanation());
        pw.println(prefix + "mProposedImportance="
                + NotificationListenerService.Ranking.importanceToString(mProposedImportance));
        pw.println(prefix + "mIsAppImportanceLocked=" + mIsAppImportanceLocked);
        pw.println(prefix + "mSensitiveContent=" + mSensitiveContent);
        pw.println(prefix + "mCanceledAfterLifetimeExtension=" + mCanceledAfterLifetimeExtension);
        pw.println(prefix + "mIntercept=" + mIntercept);
        pw.println(prefix + "mHidden==" + mHidden);
        pw.println(prefix + "mGlobalSortKey=" + mGlobalSortKey);
        pw.println(prefix + "mRankingTimeMs=" + mRankingTimeMs);
        pw.println(prefix + "mCreationTimeMs=" + mCreationTimeMs);
        pw.println(prefix + "mVisibleSinceMs=" + mVisibleSinceMs);
        pw.println(prefix + "mUpdateTimeMs=" + mUpdateTimeMs);
        pw.println(prefix + "mInterruptionTimeMs=" + mInterruptionTimeMs);
        pw.println(prefix + "mSuppressedVisualEffects= " + mSuppressedVisualEffects);
        if (mPreChannelsNotification) {
            pw.println(prefix + "defaults=" + Notification.defaultsToString(notification.defaults));
            pw.println(prefix + "n.sound=" + notification.sound);
            pw.println(prefix + "n.audioStreamType=" + notification.audioStreamType);
            pw.println(prefix + "n.audioAttributes=" + notification.audioAttributes);
            pw.println(prefix + String.format("  led=0x%08x onMs=%d offMs=%d",
                    notification.ledARGB, notification.ledOnMS, notification.ledOffMS));
            pw.println(prefix + "vibrate=" + Arrays.toString(notification.vibrate));
        }
        pw.println(prefix + "mSound= " + mSound);
        pw.println(prefix + "mVibration= " + mVibration);
        pw.println(prefix + "mAttributes= " + mAttributes);
        pw.println(prefix + "mLight= " + mLight);
        pw.println(prefix + "mShowBadge=" + mShowBadge);
        pw.println(prefix + "mColorized=" + notification.isColorized());
        pw.println(prefix + "mAllowBubble=" + mAllowBubble);
        pw.println(prefix + "isBubble=" + notification.isBubbleNotification());
        pw.println(prefix + "mIsInterruptive=" + mIsInterruptive);
        pw.println(prefix + "effectiveNotificationChannel=" + getChannel());
        if (getPeopleOverride() != null) {
            pw.println(prefix + "overridePeople= " + TextUtils.join(",", getPeopleOverride()));
        }
        if (getSnoozeCriteria() != null) {
            pw.println(prefix + "snoozeCriteria=" + TextUtils.join(",", getSnoozeCriteria()));
        }
        pw.println(prefix + "mAdjustments=" + mAdjustments);
        pw.println(prefix + "mRuleChannelReason=" + mRuleChannelReason);
        pw.println(prefix + "mRuleSoundReason=" + mRuleSoundReason);
        pw.println(prefix + "mRuleLightReason=" + mRuleLightReason);
        pw.println(prefix + "shortcut=" + notification.getShortcutId()
                + " found valid? " + (mShortcutInfo != null));
        pw.println(prefix + "mUserVisOverride=" + getPackageVisibilityOverride());
        pw.println(prefix + "hasSummarization=" + (mSummarization != null));
        pw.println(prefix + "bundleType=" + getBundleType());
        pw.println(prefix + "mShouldBreakthroughAllModes=" + mShouldBreakthroughAllModes);
        pw.println(prefix + "mBreakthroughAllModesReason=" + mBreakthroughAllModesReason);
        if (getModeBreakthroughIds() != null && mModeBreakthroughIdsReasons != null) {
            pw.println(prefix + "mModeBreakthroughIds=" + TextUtils.join(",",
                    getModeBreakthroughIds()));
            pw.println(prefix + "mModeBreakthroughIdsReasons=" + mModeBreakthroughIdsReasons);
        }
        pw.println(prefix + "mHighestPriorityMatchingRule=" + mHighestPriorityMatchingRule);
    }

    private void dumpNotification(PrintWriter pw, String prefix, Notification notification,
            boolean redact) {
        if (notification == null) {
            pw.println(prefix + "None");
            return;

        }
        pw.println(prefix + "fullscreenIntent=" + notification.fullScreenIntent);
        pw.println(prefix + "contentIntent=" + notification.contentIntent);
        pw.println(prefix + "deleteIntent=" + notification.deleteIntent);
        pw.println(prefix + "number=" + notification.number);
        pw.println(prefix + "groupAlertBehavior=" + notification.getGroupAlertBehavior());
        pw.println(prefix + "when=" + notification.when + "/" + notification.getWhen());

        pw.print(prefix + "tickerText=");
        if (!TextUtils.isEmpty(notification.tickerText)) {
            final String ticker = notification.tickerText.toString();
            if (redact) {
                // if the string is long enough, we allow ourselves a few bytes for debugging
                pw.print(ticker.length() > 16 ? ticker.substring(0, 8) : "");
                pw.println("...");
            } else {
                pw.println(ticker);
            }
        } else {
            pw.println("null");
        }
        pw.println(prefix + "vis=" + notification.visibility);
        pw.println(prefix + "contentView=" + formatRemoteViews(notification.contentView));
        pw.println(prefix + "bigContentView=" + formatRemoteViews(notification.bigContentView));
        pw.println(prefix + "headsUpContentView="
                + formatRemoteViews(notification.headsUpContentView));
        pw.println(prefix + String.format("color=0x%08x", notification.color));
        pw.println(prefix + "timeout=" + Duration.ofMillis(notification.getTimeoutAfter()));
        if (notification.actions != null && notification.actions.length > 0) {
            pw.println(prefix + "actions={");
            final int N = notification.actions.length;
            for (int i = 0; i < N; i++) {
                final Notification.Action action = notification.actions[i];
                if (action != null) {
                    pw.println(String.format("%s    [%d] \"%s\" -> %s",
                            prefix,
                            i,
                            action.title,
                            action.actionIntent == null ? "null" : action.actionIntent.toString()
                    ));
                }
            }
            pw.println(prefix + "  }");
        }
        if (notification.extras != null && notification.extras.size() > 0) {
            pw.println(prefix + "extras={");
            for (String key : notification.extras.keySet()) {
                pw.print(prefix + "    " + key + "=");
                Object val = notification.extras.get(key);
                if (val == null) {
                    pw.println("null");
                } else {
                    pw.print(val.getClass().getSimpleName());
                    if (redact && (val instanceof CharSequence) && shouldRedactStringExtra(key)) {
                        pw.print(String.format(" [length=%d]", ((CharSequence) val).length()));
                        // redact contents from bugreports
                    } else if (val instanceof Bitmap) {
                        pw.print(String.format(" (%dx%d)",
                                ((Bitmap) val).getWidth(),
                                ((Bitmap) val).getHeight()));
                    } else if (val.getClass().isArray()) {
                        final int N = Array.getLength(val);
                        pw.print(" (" + N + ")");
                        if (!redact) {
                            for (int j = 0; j < N; j++) {
                                pw.println();
                                pw.print(String.format("%s      [%d] %s",
                                        prefix, j, String.valueOf(Array.get(val, j))));
                            }
                        }
                    } else {
                        pw.print(" (" + String.valueOf(val) + ")");
                    }
                    pw.println();
                }
            }
            pw.println(prefix + "}");
        }
    }

    private boolean shouldRedactStringExtra(String key) {
        if (key == null) return true;
        switch (key) {
            // none of these keys contain user-related information; they do not need to be redacted
            case Notification.EXTRA_SUBSTITUTE_APP_NAME:
            case Notification.EXTRA_TEMPLATE:
            case "android.support.v4.app.extra.COMPAT_TEMPLATE":
            case "androidx.core.app.extra.COMPAT_TEMPLATE":
                return false;
            default:
                return true;
        }
    }

    @Override
    public String toString() {
        return String.format(
                "NotificationRecord(0x%08x: pkg=%s user=%s id=%d tag=%s importance=%d key=%s" +
                        ": %s)",
                System.identityHashCode(this),
                this.getSbn().getPackageName(), this.getSbn().getUser(), this.getSbn().getId(),
                this.getSbn().getTag(), this.mImportance, this.getSbn().getKey(),
                this.getSbn().getNotification());
    }

    @VisibleForTesting
    int getPendingAdjustmentCount() {
        synchronized (mAdjustments) {
            return mAdjustments.size();
        }
    }

    public boolean hasPendingBlockAdjustment(NotificationRuleManager ruleManager) {
        synchronized (mAdjustments) {
            for (Adjustment adjustment : mAdjustments) {
                int importance = adjustment.getSignals().getInt(
                        KEY_IMPORTANCE, IMPORTANCE_UNSPECIFIED);
                if (importance == IMPORTANCE_NONE) {
                    return true;
                }
                if (adjustment.getSignals().containsKey(KEY_NOTIFICATION_RULES)) {
                    List<Adjustment> behavioralAdjustments =
                            ruleManager.getAdjustmentsForRules(adjustment, Adjustment.TYPE_OTHER);
                    for (Adjustment inner : behavioralAdjustments) {
                        int innerImportance = inner.getSignals().getInt(
                                KEY_IMPORTANCE, IMPORTANCE_UNSPECIFIED);
                        if (innerImportance == IMPORTANCE_NONE) {
                            return true;
                        }
                    }
                }
            }
            return false;
        }
    }

    /**
     * Runs before the main logic of NotificationAdjustmentExtractor to handle cases where rules
     * are no longer relevant for a given notification.
     */
    public void resetRuleBehaviors() {
        if (mRuleImportanceReason != 0 || mRuleChannelReason != 0) {
            setProcessedAutogroupOnPost(false);
        }
        mAsstLight = null;
        mRuleLightReason = 0;
        mRuleSound = null;
        mRuleSoundReason = 0;
        mRuleImportance = IMPORTANCE_UNSPECIFIED;
        mRuleImportanceReason = 0;
        mAsstChannel = null;
        mRuleChannelReason = 0;
        calculateNotificationChannel();
        mSound = calculateSound();
        mLight = calculateLights();
        mShouldBreakthroughAllModes = false;
        mBreakthroughAllModesReason = 0;
        mModeBreakthroughIds = null;
        mModeBreakthroughIdsReasons = null;
        mHighestPriorityMatchingRule = 0;
    }

    public Adjustment getMatchingRulesAdjustment() {
        synchronized (mAdjustments) {
            for (Adjustment adjustment : mAdjustments) {
                if (adjustment.getSignals().containsKey(KEY_NOTIFICATION_RULES)) {
                    return adjustment;
                }
            }
        }
        return null;
    }

    public void setProcessedAutogroupOnPost(boolean processed) {
        mProcessedAutogroupOnPost = processed;
    }

    public boolean getProcessedAutogroupOnPost() {
        return mProcessedAutogroupOnPost;
    }

    int getHighestPriorityMatchingRule() {
        return mHighestPriorityMatchingRule;
    }

    void setHighestPriorityMatchingRule(int ruleId) {
        mHighestPriorityMatchingRule = ruleId;
    }

    public boolean hasAdjustment(String key) {
        synchronized (mAdjustments) {
            for (Adjustment adjustment : mAdjustments) {
                if (adjustment.getSignals().containsKey(key)) {
                    return true;
                }
            }
        }
        return false;
    }

    public void addAdjustment(Adjustment newAdjustment) {
        synchronized (mAdjustments) {
            if (nmContextualDisplayLaunch()) {
                if (!mAdjustments.isEmpty() && newAdjustment.getSignals().containsKey(
                        KEY_NOTIFICATION_RULES)) {
                    mAdjustments.replaceAll(adjustment -> {
                        if (adjustment.getSignals().containsKey(KEY_NOTIFICATION_RULES)) {
                            return newAdjustment;
                        }
                        return adjustment;
                    });
                } else {
                    mAdjustments.add(newAdjustment);
                }
            } else {
                mAdjustments.add(newAdjustment);
            }
        }
    }

    public void applyGroupingAdjustment() {
        synchronized (mAdjustments) {
            for (int i = mAdjustments.size() - 1; i >= 0; i--) {
                Adjustment adjustment = mAdjustments.get(i);
                Bundle signals = adjustment.getSignals();
                if (signals.containsKey(KEY_GROUP_KEY)) {
                    final String groupOverrideKey =
                            adjustment.getSignals().getString(KEY_GROUP_KEY);
                    setOverrideGroupKey(groupOverrideKey);
                    EventLogTags.writeNotificationAdjusted(getKey(), KEY_GROUP_KEY,
                            groupOverrideKey);
                    signals.remove(KEY_GROUP_KEY);
                }
                if (adjustment.getSignals().isEmpty()) {
                    mAdjustments.remove(i);
                }
            }
        }
    }

    public void applyAdjustments() {
        applyAdjustments(new ArraySet<>());
    }

    public void applyAdjustments(@NonNull ArraySet<String> keysToSkip) {
        synchronized (mAdjustments) {
            for (int i = mAdjustments.size() - 1; i >= 0; i--) {
                Adjustment adjustment = mAdjustments.get(i);
                Bundle signals = adjustment.getSignals();
                if (signals.containsKey(KEY_PEOPLE) && !keysToSkip.contains(KEY_PEOPLE)) {
                    final ArrayList<String> people =
                            adjustment.getSignals().getStringArrayList(KEY_PEOPLE);
                    setPeopleOverride(people);
                    EventLogTags.writeNotificationAdjusted(getKey(), KEY_PEOPLE,
                            people.toString());
                    signals.remove(KEY_PEOPLE);
                }
                if (signals.containsKey(KEY_SNOOZE_CRITERIA)
                        && !keysToSkip.contains(KEY_SNOOZE_CRITERIA)) {
                    final ArrayList<SnoozeCriterion> snoozeCriterionList =
                            adjustment.getSignals().getParcelableArrayList(KEY_SNOOZE_CRITERIA,
                                    android.service.notification.SnoozeCriterion.class);
                    setSnoozeCriteria(snoozeCriterionList);
                    EventLogTags.writeNotificationAdjusted(getKey(), KEY_SNOOZE_CRITERIA,
                            snoozeCriterionList.toString());
                    signals.remove(KEY_SNOOZE_CRITERIA);
                }
                if (signals.containsKey(KEY_GROUP_KEY) && !keysToSkip.contains(KEY_GROUP_KEY)
                        && !nmContextualDisplayLaunch()) {
                    final String groupOverrideKey =
                            adjustment.getSignals().getString(KEY_GROUP_KEY);
                    setOverrideGroupKey(groupOverrideKey);
                    EventLogTags.writeNotificationAdjusted(getKey(), KEY_GROUP_KEY,
                            groupOverrideKey);
                    signals.remove(KEY_GROUP_KEY);
                }
                if (signals.containsKey(KEY_USER_SENTIMENT)
                        && !keysToSkip.contains(KEY_USER_SENTIMENT)) {
                    // Only allow user sentiment update from assistant if user hasn't already
                    // expressed a preference for this channel
                    if (!mIsAppImportanceLocked
                            && (getChannel().getUserLockedFields() & USER_LOCKED_IMPORTANCE) == 0) {
                        setUserSentiment(adjustment.getSignals().getInt(
                                KEY_USER_SENTIMENT, USER_SENTIMENT_NEUTRAL));
                        EventLogTags.writeNotificationAdjusted(getKey(),
                                KEY_USER_SENTIMENT,
                                Integer.toString(getUserSentiment()));
                        signals.remove(KEY_USER_SENTIMENT);
                    }
                }
                if (signals.containsKey(KEY_CONTEXTUAL_ACTIONS)
                        && !keysToSkip.contains(KEY_CONTEXTUAL_ACTIONS)) {
                    setSystemGeneratedSmartActions(
                            signals.getParcelableArrayList(KEY_CONTEXTUAL_ACTIONS,
                                    android.app.Notification.Action.class));
                    EventLogTags.writeNotificationAdjusted(getKey(),
                            KEY_CONTEXTUAL_ACTIONS, getSystemGeneratedSmartActions().toString());
                    signals.remove(KEY_CONTEXTUAL_ACTIONS);
                }
                if (signals.containsKey(KEY_TEXT_REPLIES)
                        && !keysToSkip.contains(KEY_TEXT_REPLIES)) {
                    setSmartReplies(signals.getCharSequenceArrayList(KEY_TEXT_REPLIES));
                    EventLogTags.writeNotificationAdjusted(getKey(), KEY_TEXT_REPLIES,
                            getSmartReplies().toString());
                    signals.remove(KEY_TEXT_REPLIES);
                }
                if (signals.containsKey(KEY_IMPORTANCE) && !keysToSkip.contains(KEY_IMPORTANCE)) {
                    int importance = signals.getInt(KEY_IMPORTANCE);
                    importance = Math.max(IMPORTANCE_UNSPECIFIED, importance);
                    importance = Math.min(IMPORTANCE_HIGH, importance);
                    if (nmContextualDisplayLaunch() && adjustment.getOriginatingRuleId() != 0) {
                        setRuleImportance(importance, adjustment.getOriginatingRuleId());
                        setProcessedAutogroupOnPost(false);
                    } else {
                        setAssistantImportance(importance);
                    }
                    calculateImportance();
                    EventLogTags.writeNotificationAdjusted(
                            getKey(), KEY_IMPORTANCE, Integer.toString(importance));
                    signals.remove(KEY_IMPORTANCE);
                }
                if (signals.containsKey(KEY_RANKING_SCORE)
                        && !keysToSkip.contains(KEY_RANKING_SCORE)) {
                    mRankingScore = signals.getFloat(KEY_RANKING_SCORE);
                    EventLogTags.writeNotificationAdjusted(
                            getKey(), KEY_RANKING_SCORE, Float.toString(mRankingScore));
                    signals.remove(KEY_RANKING_SCORE);
                }
                if (signals.containsKey(KEY_NOT_CONVERSATION)
                        && !keysToSkip.contains(KEY_NOT_CONVERSATION)) {
                    mIsNotConversationOverride = signals.getBoolean(KEY_NOT_CONVERSATION);
                    EventLogTags.writeNotificationAdjusted(getKey(),
                            KEY_NOT_CONVERSATION, Boolean.toString(mIsNotConversationOverride));
                    signals.remove(KEY_NOT_CONVERSATION);
                }
                if (signals.containsKey(KEY_IMPORTANCE_PROPOSAL)
                        && !keysToSkip.contains(KEY_IMPORTANCE_PROPOSAL)) {
                    mProposedImportance = signals.getInt(KEY_IMPORTANCE_PROPOSAL);
                    EventLogTags.writeNotificationAdjusted(getKey(),
                            KEY_IMPORTANCE_PROPOSAL,
                            Integer.toString(mProposedImportance));
                    signals.remove(KEY_IMPORTANCE_PROPOSAL);
                }
                if (signals.containsKey(KEY_SENSITIVE_CONTENT)
                        && !keysToSkip.contains(KEY_SENSITIVE_CONTENT)) {
                    mSensitiveContent = signals.getBoolean(KEY_SENSITIVE_CONTENT);
                    EventLogTags.writeNotificationAdjusted(getKey(),
                            KEY_SENSITIVE_CONTENT, Boolean.toString(mSensitiveContent));
                    signals.remove(KEY_SENSITIVE_CONTENT);
                }
                if (signals.containsKey(KEY_TYPE) && !keysToSkip.contains(KEY_TYPE)) {
                    if (nmContextualDisplayLaunch()) {
                        Slog.wtf(TAG, "", new RuntimeException("invalid flag/code state"));
                        signals.remove(KEY_TYPE);
                        continue;
                    }
                    // Store original channel visibility before re-assigning channel
                    if (!mChannel.isBundleChannel()) {
                        setOriginalChannelVisibility(mChannel.getLockscreenVisibility());
                    }
                    updateSystemNotificationChannel(signals.getParcelable(KEY_TYPE,
                            NotificationChannel.class));

                    EventLogTags.writeNotificationAdjusted(
                            getKey(), KEY_TYPE, mChannel.getId());
                    signals.remove(KEY_TYPE);
                }
                if (signals.containsKey(KEY_UNCLASSIFY)
                        && !keysToSkip.contains(KEY_UNCLASSIFY)) {
                    if (nmContextualDisplayLaunch()) {
                        Slog.wtf(TAG, "", new RuntimeException("invalid flag/code state"));
                        signals.remove(KEY_UNCLASSIFY);
                        continue;
                    }
                    // reset original channel visibility as we're returning to the original
                    setOriginalChannelVisibility(NotificationManager.VISIBILITY_NO_OVERRIDE);
                    updateSystemNotificationChannel(signals.getParcelable(KEY_UNCLASSIFY,
                            NotificationChannel.class));
                    EventLogTags.writeNotificationAdjusted(getKey(),
                            KEY_UNCLASSIFY, mChannel.getId());
                    signals.remove(KEY_UNCLASSIFY);
                }
                if (signals.containsKey(KEY_SUMMARIZATION)
                        && !keysToSkip.contains(KEY_SUMMARIZATION)) {
                    CharSequence summary = signals.getCharSequence(KEY_SUMMARIZATION,
                            signals.getString(KEY_SUMMARIZATION));
                    if (summary != null) {
                        mSummarization = summary.toString();
                    } else {
                        mSummarization = null;
                    }
                    EventLogTags.writeNotificationAdjusted(getKey(),
                            KEY_SUMMARIZATION, Boolean.toString(mSummarization != null));
                    signals.remove(KEY_SUMMARIZATION);
                }
                if (nmContextualDisplayLaunch()
                        && signals.containsKey(KEY_DYNAMIC_BUNDLE)
                        && !keysToSkip.contains(KEY_DYNAMIC_BUNDLE)) {
                    String origChannelId = mChannel.getId();
                    // Store original channel visibility before re-assigning channel
                    if (!mChannel.isBundleChannel()) {
                        setOriginalChannelVisibility(mChannel.getLockscreenVisibility());
                    }
                    setRuleNotificationChannelOverride(signals.getParcelable(KEY_DYNAMIC_BUNDLE,
                            NotificationChannel.class), adjustment.getOriginatingRuleId());
                    calculateNotificationChannel();
                    if (!Objects.equals(origChannelId, mChannel.getId())) {
                        EventLogTags.writeNotificationAdjusted(
                                getKey(), KEY_DYNAMIC_BUNDLE, mChannel.getId());
                    }
                    signals.remove(KEY_DYNAMIC_BUNDLE);
                    setProcessedAutogroupOnPost(false);
                }
                if (nmContextualDisplayLaunch()
                        && signals.containsKey(KEY_LIGHT)
                        && !keysToSkip.contains(KEY_LIGHT)) {
                    int lightColor = signals.getInt(KEY_LIGHT);
                    setAssistantLightsOverride(lightColor, adjustment.getOriginatingRuleId());
                    EventLogTags.writeNotificationAdjusted(
                            getKey(), KEY_LIGHT, String.valueOf(lightColor));
                    signals.remove(KEY_LIGHT);
                }
                if (nmContextualDisplayLaunch()
                        && signals.containsKey(KEY_BREAKTHROUGH_ALL_MODES)
                        && !keysToSkip.contains(KEY_BREAKTHROUGH_ALL_MODES)) {
                    boolean shouldBreakthrough = signals.getBoolean(KEY_BREAKTHROUGH_ALL_MODES);
                    setBreakthroughAllModes(shouldBreakthrough, adjustment.getOriginatingRuleId());
                    EventLogTags.writeNotificationAdjusted(getKey(), KEY_BREAKTHROUGH_ALL_MODES,
                            String.valueOf(shouldBreakthrough));
                    signals.remove(KEY_BREAKTHROUGH_ALL_MODES);
                }
                if (nmContextualDisplayLaunch()
                        && signals.containsKey(KEY_MODE_BREAKTHROUGH_LIST)
                        && !keysToSkip.contains(KEY_MODE_BREAKTHROUGH_LIST)) {
                    List<String> modeIds = signals.getStringArrayList(KEY_MODE_BREAKTHROUGH_LIST);
                    mergeModeBreakthroughIds(modeIds, adjustment.getOriginatingRuleId());
                    EventLogTags.writeNotificationAdjusted(getKey(), KEY_MODE_BREAKTHROUGH_LIST,
                            modeIds.toString());
                    signals.remove(KEY_MODE_BREAKTHROUGH_LIST);
                }
                if (nmContextualDisplayLaunch()
                        && signals.containsKey(KEY_SOUND)
                        && !keysToSkip.contains(KEY_SOUND)) {
                    Uri sound = signals.getParcelable(KEY_SOUND, Uri.class);
                    setAssistantSoundOverride(sound, adjustment.getOriginatingRuleId());
                    EventLogTags.writeNotificationAdjusted(
                            getKey(), KEY_SOUND, Boolean.toString(sound != null));
                    signals.remove(KEY_SOUND);
                }
                if (nmContextualDisplayLaunch() && highlightsSectionUi()
                        && signals.containsKey(KEY_HIGHLIGHT)
                        && !keysToSkip.contains(KEY_HIGHLIGHT)) {
                    boolean highlight = signals.getBoolean(KEY_HIGHLIGHT);
                    if (highlight) {
                        setRuleImportance(IMPORTANCE_MAX, adjustment.getOriginatingRuleId());
                    } else {
                        setRuleImportance(IMPORTANCE_UNSPECIFIED,
                                adjustment.getOriginatingRuleId());
                    }
                    calculateImportance();
                    EventLogTags.writeNotificationAdjusted(
                            getKey(), KEY_HIGHLIGHT, String.valueOf(highlight));
                    signals.remove(KEY_HIGHLIGHT);
                    setProcessedAutogroupOnPost(false);
                }
                // KEY_NOTIFICATION_RULES stays 'live' on the notification until it's empty
                // so that user preference changes (e.g. disabling a rule) can be applied to all
                // notifications affected by that rule
                if (nmContextualDisplayLaunch()
                        && signals.containsKey(KEY_NOTIFICATION_RULES)
                        && !keysToSkip.contains(KEY_NOTIFICATION_RULES)) {
                    if (signals.getIntegerArrayList(
                            Adjustment.KEY_NOTIFICATION_RULES).isEmpty()) {
                        signals.remove(KEY_NOTIFICATION_RULES);
                    }
                }

                if (!signals.isEmpty() && adjustment.getIssuer() != null) {
                    mAdjustmentIssuer = adjustment.getIssuer();
                }
                if (adjustment.getSignals().isEmpty()) {
                    mAdjustments.remove(i);
                }
            }
        }
    }

    String getAdjustmentIssuer() {
        return mAdjustmentIssuer;
    }

    public void setIsAppImportanceLocked(boolean isAppImportanceLocked) {
        mIsAppImportanceLocked = isAppImportanceLocked;
        calculateUserSentiment();
    }

    public void setContactAffinity(float contactAffinity) {
        mContactAffinity = contactAffinity;
    }

    public float getContactAffinity() {
        return mContactAffinity;
    }

    public void setContactColor(@Nullable @ContactsContract.ContactColor String color) {
        mContactColor = color;
    }

    public @Nullable @ContactsContract.ContactColor String getContactColor() {
        return mContactColor;
    }

    public void setEnableContactColorForCalls(boolean enable) {
        mEnableContactColorForCalls = enable;
    }

    public boolean getEnableContactColorForCalls() {
        return mEnableContactColorForCalls;
    }

    public void setEnableContactColorForMessages(boolean enable) {
        mEnableContactColorForMessages = enable;
    }

    public boolean getEnableContactColorForMessages() {
        return mEnableContactColorForMessages;
    }

    public void setPackagePriority(int packagePriority) {
        mPackagePriority = packagePriority;
    }

    public int getPackagePriority() {
        return mPackagePriority;
    }

    public void setPackageVisibilityOverride(int packageVisibility) {
        mPackageVisibility = packageVisibility;
    }

    public int getPackageVisibilityOverride() {
        return mPackageVisibility;
    }

    /**
     * Sets the importance value the system thinks the record should have.
     * e.g. bumping up foreground service notifications or people to people notifications.
     */
    public void setSystemImportance(int importance) {
        mSystemImportance = importance;
        // System importance is only changed in enqueue, so it's ok for us to calculate the
        // importance directly instead of waiting for signal extractor.
        calculateImportance();
    }

    /**
     * Sets the importance value the
     * {@link android.service.notification.NotificationAssistantService} thinks the record should
     * have.
     */
    public void setAssistantImportance(int importance) {
        mAssistantImportance = importance;
        // Unlike the system importance, the assistant importance can change on posted
        // notifications, so don't calculateImportance() here, but wait for the signal extractors.
    }

    /**
     * Returns the importance set by the assistant, or IMPORTANCE_UNSPECIFIED if the assistant
     * hasn't set it.
     */
    public int getAssistantImportance() {
        return mAssistantImportance;
    }

    /**
     * Sets the importance value to the value provided by a matching {@link NotificationRule}.
     */
    public void setRuleImportance(int importance, int ruleId) {
        mRuleImportance = importance;
        mRuleImportanceReason = ruleId;
    }

    public void setImportanceFixed(boolean fixed) {
        mImportanceFixed = fixed;
    }

    public boolean isImportanceFixed() {
        return mImportanceFixed;
    }

    /**
     * Recalculates the importance of the record after fields affecting importance have changed,
     * and records an explanation.
     */
    protected void calculateImportance() {
        mImportance = calculateInitialImportance();
        mImportanceExplanationCode = mInitialImportanceExplanationCode;

        // Consider Notification Assistant and system overrides to importance.
        // rule importance > system importance > assistant importance
        if (!getChannel().hasUserSetImportance()
                && mAssistantImportance != IMPORTANCE_UNSPECIFIED
                && !mImportanceFixed) {
            mImportance = mAssistantImportance;
            mImportanceExplanationCode = MetricsEvent.IMPORTANCE_EXPLANATION_ASST;
        }
        if (mSystemImportance != IMPORTANCE_UNSPECIFIED) {
            mImportance = mSystemImportance;
            mImportanceExplanationCode = MetricsEvent.IMPORTANCE_EXPLANATION_SYSTEM;
        }
        if (mRuleImportance != IMPORTANCE_UNSPECIFIED) {
            mImportance = mRuleImportance;
            mImportanceExplanationCode = MetricsEvent.IMPORTANCE_EXPLANATION_USER;
        }
    }

    public int getImportance() {
        return mImportance;
    }

    int getInitialImportance() {
        return stats.naturalImportance;
    }

    public int getProposedImportance() {
        return mProposedImportance;
    }

    /**
     * @return true if the notification contains sensitive content detected by the assistant.
     */
    public boolean hasSensitiveContent() {
        return mSensitiveContent;
    }

    public float getRankingScore() {
        return mRankingScore;
    }

    int getImportanceExplanationCode() {
        return mImportanceExplanationCode;
    }

    int getInitialImportanceExplanationCode() {
        return mInitialImportanceExplanationCode;
    }

    /**
     * Set whether this record should break through all active modes, along with the ID of the
     * NotificationRule that indicates it should break through.
     */
    @VisibleForTesting
    public void setBreakthroughAllModes(boolean shouldBreakthrough, int ruleId) {
        mShouldBreakthroughAllModes = shouldBreakthrough;
        mBreakthroughAllModesReason = ruleId;
    }

    /**
     * Returns whether this record should break through all active modes (as determined by an
     * applicable NotificationRule).
     */
    public boolean shouldBreakthroughAllModes() {
        return mShouldBreakthroughAllModes;
    }

    /**
     * Merge the given list of mode IDs into the list of modes that this record can break through.
     * This list contains all modes specified by any of the NotificationRules this record matches.
     */
    @VisibleForTesting
    public void mergeModeBreakthroughIds(List<String> modeIds, int ruleId) {
        // initialize if not already
        if (mModeBreakthroughIds == null) {
            mModeBreakthroughIds = new ArraySet<>();
        }
        mModeBreakthroughIds.addAll(modeIds);

        if (mModeBreakthroughIdsReasons == null) {
            mModeBreakthroughIdsReasons = new ArrayList<>();
        }
        mModeBreakthroughIdsReasons.add(ruleId);
    }

    // Get the set of modes this record should be permitted to break through.
    ArraySet<String> getModeBreakthroughIds() {
        return mModeBreakthroughIds;
    }

    /**
     * Returns whether this notification should break through the provided list of active mode IDs.
     * This will be true if *all* of the currently-active modes are in the list of modes this
     * notification should break through. This method does not take into account whether the
     * record should break through all modes; for that, use {@link #shouldBreakthroughAllModes}.
     *
     * Returns false if either specified mode breakthrough IDs or activeModes is null or empty:
     * given insufficient information, the modes list should not be used to factor into whether a
     * record should break through or be intercepted.
     */
    public boolean shouldBreakthroughActiveModes(@Nullable List<String> activeModes) {
        if (mModeBreakthroughIds == null || activeModes == null || activeModes.isEmpty()) {
            return false;
        }
        return mModeBreakthroughIds.containsAll(activeModes);
    }

    public CharSequence getImportanceExplanation() {
        switch (mImportanceExplanationCode) {
            case MetricsEvent.IMPORTANCE_EXPLANATION_UNKNOWN:
                return null;
            case MetricsEvent.IMPORTANCE_EXPLANATION_APP:
            case MetricsEvent.IMPORTANCE_EXPLANATION_APP_PRE_CHANNELS:
                return "app";
            case MetricsEvent.IMPORTANCE_EXPLANATION_USER:
                return "user";
            case MetricsEvent.IMPORTANCE_EXPLANATION_ASST:
                return "asst";
            case MetricsEvent.IMPORTANCE_EXPLANATION_SYSTEM:
                return "system";
        }
        return null;
    }

    public @Nullable String getSummarization() {
        return mSummarization;
    }

    public boolean setIntercepted(boolean intercept) {
        mIntercept = intercept;
        mInterceptSet = true;
        return mIntercept;
    }

    /**
     * Set to affect global sort key.
     *
     * @param criticality used in a string based sort thus 0 is the most critical
     */
    public void setCriticality(@Criticality int criticality) {
        mCriticality = criticality;
    }

    public @Criticality int getCriticality() {
        return mCriticality;
    }

    public boolean isIntercepted() {
        return mIntercept;
    }

    public boolean hasInterceptBeenSet() {
        return mInterceptSet;
    }

    public boolean isNewEnoughForAlerting(long now) {
        return getFreshnessMs(now) <= MAX_SOUND_DELAY_MS;
    }

    public void setHidden(boolean hidden) {
        mHidden = hidden;
    }

    public boolean isHidden() {
        return mHidden;
    }

    public boolean isForegroundService() {
        return 0 != (getFlags() & Notification.FLAG_FOREGROUND_SERVICE);
    }

    /**
     * Override of all alerting information on the channel and notification. Used when notifications
     * are reposted in response to direct user action and thus don't need to alert.
     */
    public void setPostSilently(boolean postSilently) {
        mPostSilently = postSilently;
    }

    public boolean shouldPostSilently() {
        return mPostSilently;
    }

    public void setSuppressedVisualEffects(int effects) {
        mSuppressedVisualEffects = effects;
    }

    public int getSuppressedVisualEffects() {
        return mSuppressedVisualEffects;
    }

    public boolean isCategory(String category) {
        return Objects.equals(getNotification().category, category);
    }

    public boolean isAudioAttributesUsage(int usage) {
        return mAttributes.getUsage() == usage;
    }

    /**
     * Returns the timestamp to use for time-based sorting in the ranker.
     */
    public long getRankingTimeMs() {
        return mRankingTimeMs;
    }

    /**
     * @param now this current time in milliseconds.
     * @returns the number of milliseconds since the most recent update, or the post time if none.
     */
    public int getFreshnessMs(long now) {
        return (int) (now - mUpdateTimeMs);
    }

    /**
     * @param now this current time in milliseconds.
     * @returns the number of milliseconds since the the first post, ignoring updates.
     */
    public int getLifespanMs(long now) {
        return (int) (now - mCreationTimeMs);
    }

    /**
     * @param now this current time in milliseconds.
     * @returns the number of milliseconds since the most recent visibility event, or 0 if never.
     */
    public int getExposureMs(long now) {
        return mVisibleSinceMs == 0 ? 0 : (int) (now - mVisibleSinceMs);
    }

    public int getInterruptionMs(long now) {
        return (int) (now - mInterruptionTimeMs);
    }

    public long getUpdateTimeMs() {
        return mUpdateTimeMs;
    }

    /**
     * Set the visibility of the notification.
     */
    public void setVisibility(boolean visible, int rank, int count,
            NotificationRecordLogger notificationRecordLogger) {
        final long now = System.currentTimeMillis();
        mVisibleSinceMs = visible ? now : mVisibleSinceMs;
        stats.onVisibilityChanged(visible);
        MetricsLogger.action(getLogMaker(now)
                .setCategory(MetricsEvent.NOTIFICATION_ITEM)
                .setType(visible ? MetricsEvent.TYPE_OPEN : MetricsEvent.TYPE_CLOSE)
                .addTaggedData(MetricsEvent.NOTIFICATION_SHADE_INDEX, rank)
                .addTaggedData(MetricsEvent.NOTIFICATION_SHADE_COUNT, count));
        if (visible) {
            setSeen();
            MetricsLogger.histogram(mContext, "note_freshness", getFreshnessMs(now));
        }
        EventLogTags.writeNotificationVisibility(getKey(), visible ? 1 : 0,
                getLifespanMs(now),
                getFreshnessMs(now),
                0, // exposure time
                rank);
        notificationRecordLogger.logNotificationVisibility(this, visible);
    }

    /**
     * @param previousRankingTimeMs for updated notifications, {@link #getRankingTimeMs()}
     *                              of the previous notification record, 0 otherwise
     */
    private long calculateRankingTimeMs(long previousRankingTimeMs) {
        Notification n = getNotification();
        // Take developer provided 'when', unless it's in the future.
        if (n.hasAppProvidedWhen() && n.getWhen() <= getSbn().getPostTime()) {
            return n.getWhen();
        }
        // If we've ranked a previous instance with a timestamp, inherit it. This case is
        // important in order to have ranking stability for updating notifications.
        if (previousRankingTimeMs > 0) {
            return previousRankingTimeMs;
        }
        return getSbn().getPostTime();
    }

    public void setGlobalSortKey(String globalSortKey) {
        mGlobalSortKey = globalSortKey;
    }

    public String getGlobalSortKey() {
        return mGlobalSortKey;
    }

    /** Check if any of the listeners have marked this notification as seen by the user. */
    public boolean isSeen() {
        return mStats.hasSeen();
    }

    /** Mark the notification as seen by the user. */
    public void setSeen() {
        mStats.setSeen();
        if (mTextChanged) {
            setInterruptive(true);
        }
    }

    public void setAuthoritativeRank(int authoritativeRank) {
        mAuthoritativeRank = authoritativeRank;
    }

    public int getAuthoritativeRank() {
        return mAuthoritativeRank;
    }

    public String getGroupKey() {
        return getSbn().getGroupKey();
    }

    public void setOverrideGroupKey(String overrideGroupKey) {
        getSbn().setOverrideGroupKey(overrideGroupKey);
    }

    /**
     * Get the original group key that was set via {@link Notification.Builder#setGroup}
     *
     * This value is different than the value returned by {@link #getGroupKey()} as it does
     * not contain any userId or package name.
     *
     * This value is different than the value returned
     * by {@link StatusBarNotification#getGroup()} if the notification group
     * was overridden: by NotificationAssistantService or by autogrouping.
     */
    @Nullable
    public String getOriginalGroupKey() {
        return getSbn().getNotification().getGroup();
    }

    public NotificationChannel getChannel() {
        return mChannel;
    }

    /**
     * @see PermissionHelper#isPermissionUserSet(String, int)
     */
    public boolean getIsAppImportanceLocked() {
        return mIsAppImportanceLocked;
    }

    protected void setRuleNotificationChannelOverride(NotificationChannel channel, int ruleId) {
        mAsstChannel = channel;
        mRuleChannelReason = ruleId;
    }

    protected void updateSystemNotificationChannel(NotificationChannel channel) {
        if (channel != null) {
            mSystemChannel = channel;
            calculateNotificationChannel();
        }
    }

    private void calculateNotificationChannel() {
        mChannel = mAppChannel;
        if (mSystemChannel != null) {
            mChannel = mSystemChannel;
        }
        if (mAsstChannel != null) {
            mChannel = mAsstChannel;
        }
        calculateImportance();
        calculateUserSentiment();
        mVibration = calculateVibration();
        if (mChannel.getAudioAttributes() != null) {
            mAttributes = mChannel.getAudioAttributes();
        } else {
            mAttributes = Notification.AUDIO_ATTRIBUTES_DEFAULT;
        }
    }

    public void setAssistantSoundOverride(Uri sound, int ruleId) {
        mRuleSound = sound;
        mRuleSoundReason = ruleId;
        mSound = calculateSound();
    }

    public void setAssistantLightsOverride(int lightColor, int ruleId) {
        int defaultLightOn = mContext.getResources().getInteger(
                com.android.internal.R.integer.config_defaultNotificationLedOn);
        int defaultLightOff = mContext.getResources().getInteger(
                com.android.internal.R.integer.config_defaultNotificationLedOff);
        mAsstLight = new Light(lightColor, defaultLightOn, defaultLightOff);
        mRuleLightReason = ruleId;

        mLight = calculateLights();
    }

    public void setShowBadge(boolean showBadge) {
        mShowBadge = showBadge;
    }

    public boolean canBubble() {
        return mAllowBubble;
    }

    public void setAllowBubble(boolean allow) {
        mAllowBubble = allow;
    }

    public boolean canShowBadge() {
        return mShowBadge;
    }

    public Light getLight() {
        return mLight;
    }

    public Uri getSound() {
        return mSound;
    }

    public VibrationEffect getVibration() {
        return mVibration;
    }

    public @NonNull AudioAttributes getAudioAttributes() {
        return mAttributes;
    }

    public ArrayList<String> getPeopleOverride() {
        return mPeopleOverride;
    }

    public void resetRankingTime() {
        mRankingTimeMs = calculateRankingTimeMs(getSbn().getPostTime());
    }

    public void setInterruptive(boolean interruptive) {
        mIsInterruptive = interruptive;
        final long now = System.currentTimeMillis();
        mInterruptionTimeMs = interruptive ? now : mInterruptionTimeMs;

        if (interruptive) {
            MetricsLogger.action(getLogMaker()
                    .setCategory(MetricsEvent.NOTIFICATION_INTERRUPTION)
                    .setType(MetricsEvent.TYPE_OPEN)
                    .addTaggedData(MetricsEvent.NOTIFICATION_SINCE_INTERRUPTION_MILLIS,
                            getInterruptionMs(now)));
            MetricsLogger.histogram(mContext, "note_interruptive", getInterruptionMs(now));
        }
    }

    public void setAudiblyAlerted(boolean audiblyAlerted) {
        mLastAudiblyAlertedMs = audiblyAlerted ? System.currentTimeMillis() : -1;
    }

    public void setTextChanged(boolean textChanged) {
        mTextChanged = textChanged;
    }

    public void setRecordedInterruption(boolean recorded) {
        mRecordedInterruption = recorded;
    }

    public boolean hasRecordedInterruption() {
        return mRecordedInterruption;
    }

    public boolean isInterruptive() {
        return mIsInterruptive;
    }

    public boolean isTextChanged() {
        return mTextChanged;
    }

    /** Returns the time the notification audibly alerted the user. */
    public long getLastAudiblyAlertedMs() {
        return mLastAudiblyAlertedMs;
    }

    protected void setPeopleOverride(ArrayList<String> people) {
        mPeopleOverride = people;
    }

    public ArrayList<SnoozeCriterion> getSnoozeCriteria() {
        return mSnoozeCriteria;
    }

    protected void setSnoozeCriteria(ArrayList<SnoozeCriterion> snoozeCriteria) {
        mSnoozeCriteria = snoozeCriteria;
    }

    private void calculateUserSentiment() {
        if ((getChannel().getUserLockedFields() & USER_LOCKED_IMPORTANCE) != 0
                || mIsAppImportanceLocked) {
            mUserSentiment = USER_SENTIMENT_POSITIVE;
        }
    }

    private void setUserSentiment(int userSentiment) {
        mUserSentiment = userSentiment;
    }

    public int getUserSentiment() {
        return mUserSentiment;
    }

    public NotificationStats getStats() {
        return mStats;
    }

    public void recordExpanded() {
        mStats.setExpanded();
    }

    /** Run when the notification is direct replied. */
    public void recordDirectReplied() {
        Notification notification = getSbn().getNotification();
        notification.flags |= Notification.FLAG_LIFETIME_EXTENDED_BY_DIRECT_REPLY;

        mStats.setDirectReplied();
    }

    /** Run when the notification is smart replied. */
    public void recordSmartReplied() {
        Notification notification = getSbn().getNotification();
        notification.flags |= Notification.FLAG_LIFETIME_EXTENDED_BY_DIRECT_REPLY;

        mStats.setSmartReplied();
    }

    public void recordDismissalSurface(@NotificationStats.DismissalSurface int surface) {
        mStats.setDismissalSurface(surface);
    }

    public void recordDismissalSentiment(@NotificationStats.DismissalSentiment int sentiment) {
        mStats.setDismissalSentiment(sentiment);
    }

    public void recordSnoozed() {
        mStats.setSnoozed();
    }

    public void recordViewedSettings() {
        mStats.setViewedSettings();
    }

    public void setNumSmartRepliesAdded(int noReplies) {
        mNumberOfSmartRepliesAdded = noReplies;
    }

    /**
     * Returns the number of non-animated smart replies added to the notification.
     * Excludes animated replies.
     */
    public int getNumSmartRepliesAdded() {
        return mNumberOfSmartRepliesAdded;
    }

    public void setNumSmartActionsAdded(int noActions) {
        mNumberOfSmartActionsAdded = noActions;
    }

    /**
     * Returns the number of non-animated smart actions added to the notification.
     * Excludes animated actions.
     */
    public int getNumSmartActionsAdded() {
        return mNumberOfSmartActionsAdded;
    }

    public void setNumAnimatedRepliesAdded(int noReplies) {
        mNumberOfAnimatedRepliesAdded = noReplies;
    }

    /**
     * Returns the number of animated smart replies added to the notification.
     */
    public int getNumAnimatedRepliesAdded() {
        return mNumberOfAnimatedRepliesAdded;
    }

    public void setNumAnimatedActionsAdded(int noActions) {
        mNumberOfAnimatedActionsAdded = noActions;
    }

    /**
     * Returns the number of animated smart actions added to the notification.
     */
    public int getNumAnimatedActionsAdded() {
        return mNumberOfAnimatedActionsAdded;
    }

    public void setSuggestionsGeneratedByAssistant(boolean generatedByAssistant) {
        mSuggestionsGeneratedByAssistant = generatedByAssistant;
    }

    public boolean getSuggestionsGeneratedByAssistant() {
        return mSuggestionsGeneratedByAssistant;
    }

    public boolean getEditChoicesBeforeSending() {
        return mEditChoicesBeforeSending;
    }

    public void setEditChoicesBeforeSending(boolean editChoicesBeforeSending) {
        mEditChoicesBeforeSending = editChoicesBeforeSending;
    }

    public boolean hasSeenSmartReplies() {
        return mHasSeenSmartReplies;
    }

    public void setSeenSmartReplies(boolean hasSeenSmartReplies) {
        mHasSeenSmartReplies = hasSeenSmartReplies;
    }

    /**
     * Returns whether this notification has been visible and expanded at the same time.
     */
    public boolean hasBeenVisiblyExpanded() {
        return stats.hasBeenVisiblyExpanded();
    }

    /**
     * When the bubble state on a notif changes due to user action (e.g. dismiss a bubble) then
     * this value is set until an update or bubble change event due to user action (e.g. create
     * bubble from sysui)
     **/
    public boolean isFlagBubbleRemoved() {
        return mFlagBubbleRemoved;
    }

    public void setFlagBubbleRemoved(boolean flagBubbleRemoved) {
        mFlagBubbleRemoved = flagBubbleRemoved;
    }

    public void setSystemGeneratedSmartActions(
            ArrayList<Notification.Action> systemGeneratedSmartActions) {
        mSystemGeneratedSmartActions = systemGeneratedSmartActions;
    }

    public ArrayList<Notification.Action> getSystemGeneratedSmartActions() {
        return mSystemGeneratedSmartActions;
    }

    public void setSmartReplies(ArrayList<CharSequence> smartReplies) {
        mSmartReplies = smartReplies;
    }

    public ArrayList<CharSequence> getSmartReplies() {
        return mSmartReplies;
    }

    /**
     * Returns whether this notification was posted by a secondary app
     */
    public boolean isProxied() {
        return !Objects.equals(getSbn().getPackageName(), getSbn().getOpPkg());
    }

    public int getNotificationType() {
        if (isConversation()) {
            return NotificationListenerService.FLAG_FILTER_TYPE_CONVERSATIONS;
        } else if (getImportance() >= IMPORTANCE_DEFAULT) {
            return NotificationListenerService.FLAG_FILTER_TYPE_ALERTING;
        } else {
            return NotificationListenerService.FLAG_FILTER_TYPE_SILENT;
        }
    }

    /**
     * @return all {@link Uri} that should have permission granted to whoever
     * will be rendering it. This list has already been vetted to only
     * include {@link Uri} that the enqueuing app can grant.
     */
    public @Nullable ArraySet<Uri> getGrantableUris() {
        return mGrantableUris;
    }

    /**
     * Collect all {@link Uri} that should have permission granted to whoever
     * will be rendering it.
     */
    private void calculateGrantableUris() {
        Trace.beginSection("NotificationRecord.calculateGrantableUris");
        try {
            // We can't grant URI permissions from system.
            final int sourceUid = getSbn().getUid();
            if (sourceUid == android.os.Process.SYSTEM_UID) return;

            final Notification notification = getNotification();
            notification.visitUris((uri) -> {
                visitGrantableUri(uri, false, false);
            });

            if (notification.getChannelId() != null) {
                NotificationChannel channel = getChannel();
                if (channel != null) {
                    visitGrantableUri(channel.getSound(), (channel.getUserLockedFields()
                            & NotificationChannel.USER_LOCKED_SOUND) != 0, true);
                }
            }
        } finally {
            Trace.endSection();
        }
    }

    /**
     * Note the presence of a {@link Uri} that should have permission granted to
     * whoever will be rendering it.
     * <p>
     * If the enqueuing app has the ability to grant access, it will be added to
     * {@link #mGrantableUris}. Otherwise, this will either log or throw
     * {@link SecurityException} depending on target SDK of enqueuing app.
     */
    private void visitGrantableUri(Uri uri, boolean userOverriddenUri,
            boolean isSound) {
        if (uri == null) {
            return;
        }

        if (mGrantableUris != null && mGrantableUris.contains(uri)) {
            return; // already verified this URI
        }

        final int sourceUid = getSbn().getUid();
        try {
            PermissionHelper.grantUriPermission(mUgmInternal, uri, sourceUid);

            if (mGrantableUris == null) {
                mGrantableUris = new ArraySet<>();
            }
            mGrantableUris.add(uri);
        } catch (SecurityException e) {
            if (!userOverriddenUri) {
                if (isSound) {
                    mSound = Settings.System.DEFAULT_NOTIFICATION_URI;
                    Log.w(TAG, "Replacing " + uri + " from " + sourceUid + ": " + e.getMessage());
                } else {
                    if (mTargetSdkVersion >= Build.VERSION_CODES.P) {
                        throw e;
                    } else {
                        Log.w(TAG,
                                "Ignoring " + uri + " from " + sourceUid + ": " + e.getMessage());
                    }
                }
            }
        }
    }

    public LogMaker getLogMaker(long now) {
        LogMaker lm = getSbn().getLogMaker()
                .addTaggedData(MetricsEvent.FIELD_NOTIFICATION_CHANNEL_IMPORTANCE, mImportance)
                .addTaggedData(MetricsEvent.NOTIFICATION_SINCE_CREATE_MILLIS, getLifespanMs(now))
                .addTaggedData(MetricsEvent.NOTIFICATION_SINCE_UPDATE_MILLIS, getFreshnessMs(now))
                .addTaggedData(MetricsEvent.NOTIFICATION_SINCE_VISIBLE_MILLIS, getExposureMs(now))
                .addTaggedData(MetricsEvent.NOTIFICATION_SINCE_INTERRUPTION_MILLIS,
                        getInterruptionMs(now));
        // Record results of the calculateImportance() calculation if available.
        if (mImportanceExplanationCode != MetricsEvent.IMPORTANCE_EXPLANATION_UNKNOWN) {
            lm.addTaggedData(MetricsEvent.FIELD_NOTIFICATION_IMPORTANCE_EXPLANATION,
                    mImportanceExplanationCode);
            // To avoid redundancy, we log the initial importance information only if it was
            // overridden.
            if (((mImportanceExplanationCode == MetricsEvent.IMPORTANCE_EXPLANATION_ASST)
                    || (mImportanceExplanationCode == MetricsEvent.IMPORTANCE_EXPLANATION_SYSTEM))
                    && (stats.naturalImportance != IMPORTANCE_UNSPECIFIED)) {
                // stats.naturalImportance is due to one of the 3 sources of initial importance.
                lm.addTaggedData(MetricsEvent.FIELD_NOTIFICATION_IMPORTANCE_INITIAL_EXPLANATION,
                        mInitialImportanceExplanationCode);
                lm.addTaggedData(MetricsEvent.FIELD_NOTIFICATION_IMPORTANCE_INITIAL,
                        stats.naturalImportance);
            }
        }
        // Log Assistant override if present, whether or not importance calculation is complete.
        if (mAssistantImportance != IMPORTANCE_UNSPECIFIED
                || mRuleImportance != IMPORTANCE_UNSPECIFIED) {
            lm.addTaggedData(MetricsEvent.FIELD_NOTIFICATION_IMPORTANCE_ASST,
                    Math.max(mAssistantImportance, mRuleImportance));
        }
        // Log the issuer of any adjustments that may have affected this notification. We only log
        // the hash here as NotificationItem events are frequent, and the number of NAS
        // implementations (and hence the chance of collisions) is low.
        if (mAdjustmentIssuer != null) {
            lm.addTaggedData(MetricsEvent.FIELD_NOTIFICATION_ASSISTANT_SERVICE_HASH,
                    mAdjustmentIssuer.hashCode());
        }
        return lm;
    }

    public LogMaker getLogMaker() {
        return getLogMaker(System.currentTimeMillis());
    }

    public LogMaker getItemLogMaker() {
        return getLogMaker().setCategory(MetricsEvent.NOTIFICATION_ITEM);
    }

    public boolean hasUndecoratedRemoteView() {
        Notification notification = getNotification();
        boolean hasDecoratedStyle =
                notification.isStyle(Notification.DecoratedCustomViewStyle.class)
                        || notification.isStyle(Notification.DecoratedMediaCustomViewStyle.class);
        boolean hasCustomRemoteView = notification.contentView != null
                || notification.bigContentView != null
                || notification.headsUpContentView != null;
        return hasCustomRemoteView && !hasDecoratedStyle;
    }

    public void setShortcutInfo(ShortcutInfo shortcutInfo) {
        mShortcutInfo = shortcutInfo;
    }

    public ShortcutInfo getShortcutInfo() {
        return mShortcutInfo;
    }

    public void setHasSentValidMsg(boolean hasSentValidMsg) {
        mHasSentValidMsg = hasSentValidMsg;
    }

    public void userDemotedAppFromConvoSpace(boolean userDemoted) {
        mAppDemotedFromConvo = userDemoted;
    }

    public void setPkgAllowedAsConvo(boolean allowedAsConvo) {
        mPkgAllowedAsConvo = allowedAsConvo;
    }

    public boolean isCanceledAfterLifetimeExtension() {
        return mCanceledAfterLifetimeExtension;
    }

    public void setCanceledAfterLifetimeExtension(boolean canceledAfterLifetimeExtension) {
        mCanceledAfterLifetimeExtension = canceledAfterLifetimeExtension;
    }

    public int getBundleType() {
        return mBundleType;
    }

    public void setBundleType(int bundleType) {
        mBundleType = bundleType;
    }

    public boolean hadGroupSummaryWhenUnclassified() {
        return mHadGroupSummaryWhenUnclassified;
    }

    public void setHadGroupSummaryWhenUnclassified(boolean exists) {
        mHadGroupSummaryWhenUnclassified = exists;
    }

    public int getOriginalChannelVisibility() {
        return mOriginalChannelVisibility;
    }

    public void setOriginalChannelVisibility(int visibility) {
        mOriginalChannelVisibility = visibility;
    }

    /**
     * Whether this notification is a conversation notification.
     */
    public boolean isConversation() {
        return isConversation(false);
    }

    /**
     * Whether this notification is a conversation notification.
     *
     * If allowAffiliateSummaries is true, summaries of any style that have been posted to a
     * conversation notificationchannel are considered conversations, assuming they don't have
     * other disqualifying characteristics
     */
    public boolean isConversation(boolean allowAffiliateSummaries) {
        Notification notification = getNotification();
        // user kicked it out of convo space
        if (mChannel.isDemoted() || mAppDemotedFromConvo) {
            return false;
        }
        // NAS kicked it out of notification space
        if (mIsNotConversationOverride) {
            return false;
        }
        if (!notification.isStyle(Notification.MessagingStyle.class)) {
            // some non-msgStyle notifs can temporarily appear in the conversation space if category
            // is right
            if (mPkgAllowedAsConvo && mTargetSdkVersion < Build.VERSION_CODES.R
                    && Notification.CATEGORY_MESSAGE.equals(getNotification().category)) {
                return true;
            }

            if (messagingLights()
                    && allowAffiliateSummaries
                    && getSbn().getNotification().isGroupSummary()
                    && mChannel.isConversation()
                    && mHasSentValidMsg
                    && mShortcutInfo != null) {
                return true;
            }
            return false;
        }

        if (mTargetSdkVersion >= Build.VERSION_CODES.R
                && notification.isStyle(Notification.MessagingStyle.class)) {
            if (mShortcutInfo == null || isOnlyBots(mShortcutInfo.getPersons())) {
                return false;
            }
            if (hasUndecoratedRemoteView()) {
                return false;
            }
        }
        if (mHasSentValidMsg && mShortcutInfo == null) {
            return false;
        }
        return true;
    }

    /**
     * Determines if the {@link ShortcutInfo#getPersons()} array includes only bots, for the purpose
     * of excluding that shortcut from the "conversations" section of the notification shade.  If
     * the shortcut has no people, this returns false to allow the conversation into the shade, and
     * if there is any non-bot person we allow it as well.  Otherwise, this is only bots and will
     * not count as a conversation.
     */
    private boolean isOnlyBots(Person[] persons) {
        // Return false if there are no persons at all
        if (persons == null || persons.length == 0) {
            return false;
        }
        // Return false if there are any non-bot persons
        for (Person person : persons) {
            if (!person.isBot()) {
                return false;
            }
        }
        // Return true otherwise
        return true;
    }

    public StatusBarNotification getSbn() {
        return sbn;
    }

    /**
     * Returns the UID of the local application corresponding to a bridged notification.
     * Returns {@link android.os.Process#INVALID_UID} if the notification is not bridged,
     * or if the bridged package is not installed on the local device.
     */
    public int getBridgedAppUid() {
        return mBridgedAppUid;
    }

    /**
     * If the record is for a bridged notification, return the bridged package name,
     * or {@code null} otherwise.
     */
    @Nullable
    public String getBridgedPackageName() {
        if (android.app.Flags.bridgedNotifications()) {
            BridgedNotificationMetadata metadata =
                    getSbn().getNotification().getBridgedNotificationMetadata();
            if (metadata != null) {
                return metadata.getPackageName();
            }
        }
        return null;
    }

    /**
     * If the record is for a bridged notification, return the bridged channel ID, or {@code null}
     * otherwise.
     */
    @Nullable
    public String getBridgedChannelId() {
        if (android.app.Flags.bridgedNotifications()) {
            BridgedNotificationMetadata metadata =
                    getSbn().getNotification().getBridgedNotificationMetadata();
            if (metadata != null) {
                return metadata.getChannelId();
            }
        }
        return null;
    }

    /**
     * Returns whether this record's ranking score is approximately equal to otherScore
     * (the difference must be within 0.0001).
     */
    public boolean rankingScoreMatches(float otherScore) {
        return Math.abs(mRankingScore - otherScore) < 0.0001;
    }

    protected void setPendingLogUpdate(boolean pendingLogUpdate) {
        mPendingLogUpdate = pendingLogUpdate;
    }

    // If a caller of this function subsequently logs the update, they should also call
    // setPendingLogUpdate to false to make sure other callers don't also do so.
    protected boolean hasPendingLogUpdate() {
        return mPendingLogUpdate;
    }

    /**
     * Merge the given set of phone numbers into the list of phone numbers that
     * are cached on this notification record.
     */
    public void mergePhoneNumbers(ArraySet<String> phoneNumbers) {
        // if the given phone numbers are null or empty then don't do anything
        if (phoneNumbers == null || phoneNumbers.size() == 0) {
            return;
        }
        // initialize if not already
        if (mPhoneNumbers == null) {
            mPhoneNumbers = new ArraySet<>();
        }
        mPhoneNumbers.addAll(phoneNumbers);
    }

    public ArraySet<String> getPhoneNumbers() {
        return mPhoneNumbers;
    }

    boolean isLocked() {
        return getKeyguardManager().isKeyguardLocked()
                || !mPowerManager.isInteractive();  // Unlocked AOD
    }

    /**
     * For some early {@link NotificationRecord}, {@link KeyguardManager} can be {@code null} in
     * the constructor. Retrieve it again if it is null.
     */
    private KeyguardManager getKeyguardManager() {
        if (mKeyguardManager == null) {
            mKeyguardManager = mContext.getSystemService(KeyguardManager.class);
        }
        return mKeyguardManager;
    }

    /**
     * Returns whether this notification is a real call notification.
     */
    public boolean isRealCallIncomingNotification() {
        return mIsRealCallIncomingNotification;
    }

    /**
     * Sets whether this notification is a real call notification.
     */
    public void setIsRealCallIncomingNotification(boolean isRealCallIncomingNotification) {
        mIsRealCallIncomingNotification = isRealCallIncomingNotification;
    }

    @VisibleForTesting
    static final class Light {
        public final int color;
        public final int onMs;
        public final int offMs;

        public Light(int color, int onMs, int offMs) {
            this.color = color;
            this.onMs = onMs;
            this.offMs = offMs;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (o == null || getClass() != o.getClass()) return false;

            Light light = (Light) o;

            if (color != light.color) return false;
            if (onMs != light.onMs) return false;
            return offMs == light.offMs;

        }

        @Override
        public int hashCode() {
            int result = color;
            result = 31 * result + onMs;
            result = 31 * result + offMs;
            return result;
        }

        @Override
        public String toString() {
            return "Light{" +
                    "color=" + color +
                    ", onMs=" + onMs +
                    ", offMs=" + offMs +
                    '}';
        }
    }
}
