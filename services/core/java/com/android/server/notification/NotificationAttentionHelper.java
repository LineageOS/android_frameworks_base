/*
 * Copyright (C) 2023 The Android Open Source Project
 * Copyright (C) 2015 The CyanogenMod Project
 * Copyright (C) 2017 The LineageOS Project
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

import static android.app.Flags.messagingLights;
import static android.app.Flags.nmContextualDisplayLaunch;
import static android.app.Notification.CATEGORY_MESSAGE;
import static android.app.Notification.FLAG_INSISTENT;
import static android.app.Notification.FLAG_ONLY_ALERT_ONCE;
import static android.app.NotificationManager.IMPORTANCE_MIN;
import static android.app.NotificationManager.Policy.SUPPRESSED_EFFECT_LIGHTS;
import static android.app.NotificationManager.Policy.SUPPRESSED_EFFECT_STATUS_BAR;
import static android.content.pm.PackageManager.PERMISSION_GRANTED;
import static android.media.AudioAttributes.USAGE_NOTIFICATION_RINGTONE;
import static android.media.audio.Flags.focusExclusiveWithRecording;
import static android.service.notification.NotificationListenerService.HINT_HOST_DISABLE_CALL_EFFECTS;
import static android.service.notification.NotificationListenerService.HINT_HOST_DISABLE_EFFECTS;
import static android.service.notification.NotificationListenerService.HINT_HOST_DISABLE_NOTIFICATION_EFFECTS;

import static com.android.server.notification.Flags.favoritesIncomingCallLights;

import android.Manifest.permission;
import android.annotation.ColorInt;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.UserIdInt;
import android.app.ActivityManager;
import android.app.ActivityTaskManager;
import android.app.KeyguardManager;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.StatusBarManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ShortcutInfo;
import android.content.pm.UserInfo;
import android.content.res.Resources;
import android.database.ContentObserver;
import android.graphics.Color;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.IRingtonePlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Binder;
import android.os.RemoteException;
import android.os.SystemProperties;
import android.os.UserHandle;
import android.os.UserManager;
import android.os.VibrationEffect;
import android.provider.ContactsContract;
import android.provider.Settings;
import android.telecom.TelecomManager;
import android.telephony.PhoneStateListener;
import android.telephony.TelephonyManager;
import android.text.TextUtils;
import android.util.Log;
import android.util.Pair;
import android.util.Slog;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;

import androidx.annotation.Nullable;

import com.android.internal.R;
import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.logging.MetricsLogger;
import com.android.internal.logging.nano.MetricsProto;
import com.android.internal.logging.nano.MetricsProto.MetricsEvent;
import com.android.internal.util.VibrationStatsWriter;
import com.android.server.EventLogTags;
import com.android.server.LocalServices;
import com.android.server.lights.LightsManager;
import com.android.server.lights.LogicalLight;
import com.android.server.modes.ZenLog;

import org.lineageos.internal.notification.LedValues;
import org.lineageos.internal.notification.LightsCapabilities;
import org.lineageos.internal.notification.LineageNotificationLights;

import java.io.PrintWriter;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * NotificationManagerService helper for handling notification attention effects:
 *  make noise, vibrate, or flash the LED.
 */
@Hide
public final class NotificationAttentionHelper {
    static final String TAG = "NotifAttentionHelper";
    static final boolean DEBUG = true || Log.isLoggable(TAG, Log.DEBUG);
    static final boolean DEBUG_INTERRUPTIVENESS = SystemProperties.getBoolean(
            "debug.notification.interruptiveness", false);

    private static final float DEFAULT_VOLUME = 1.0f;
    private static final int DEFAULT_NOTIFICATION_COOLDOWN_ENABLED = 1;
    private static final int DEFAULT_NOTIFICATION_COOLDOWN_ENABLED_FOR_WORK = 1;
    private static final int DEFAULT_NOTIFICATION_COOLDOWN_ALL = 1;
    private static final int DEFAULT_NOTIFICATION_COOLDOWN_VIBRATE_UNLOCKED = 0;

    @VisibleForTesting
    static final Set<String> NOTIFICATION_AVALANCHE_TRIGGER_INTENTS = Set.of(
            Intent.ACTION_AIRPLANE_MODE_CHANGED,
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_USER_SWITCHED,
            Intent.ACTION_MANAGED_PROFILE_AVAILABLE
    );

    @VisibleForTesting
    static final Map<String, Pair<String, Boolean>> NOTIFICATION_AVALANCHE_TRIGGER_EXTRAS = Map.of(
            Intent.ACTION_AIRPLANE_MODE_CHANGED, new Pair<>("state", false),
            Intent.ACTION_MANAGED_PROFILE_AVAILABLE, new Pair<>(Intent.EXTRA_QUIET_MODE, false)
    );

    static final int ALERT_BUZZ = 1;
    static final int ALERT_BEEP = 2;
    static final int ALERT_BLINK = 4;

    // Bits 1, 2, 3, 4 are already taken by: beep|buzz|blink|cooldown
    static final int MUTE_REASON_NOT_MUTED = 0;
    static final int MUTE_REASON_NOT_AUDIBLE = 1 << 5;
    static final int MUTE_REASON_SILENT_UPDATE = 1 << 6;
    static final int MUTE_REASON_POST_SILENTLY = 1 << 7;
    static final int MUTE_REASON_LISTENER_HINT = 1 << 8;
    static final int MUTE_REASON_DND = 1 << 9;
    static final int MUTE_REASON_GROUP_ALERT = 1 << 10;
    static final int MUTE_REASON_FLAG_SILENT = 1 << 11;
    static final int MUTE_REASON_RATE_LIMIT = 1 << 12;
    static final int MUTE_REASON_OTHER_INSISTENT_PLAYING = 1 << 13;
    static final int MUTE_REASON_SUPPRESSED_BUBBLE = 1 << 14;
    static final int MUTE_REASON_COOLDOWN = 1 << 15;
    static final int MUTE_REASON_AGENT_TASK = 1 << 16;

    @IntDef(prefix = { "MUTE_REASON_" }, value = {
        MUTE_REASON_NOT_MUTED,
        MUTE_REASON_NOT_AUDIBLE,
        MUTE_REASON_SILENT_UPDATE,
        MUTE_REASON_POST_SILENTLY,
        MUTE_REASON_LISTENER_HINT,
        MUTE_REASON_DND,
        MUTE_REASON_GROUP_ALERT,
        MUTE_REASON_FLAG_SILENT,
        MUTE_REASON_RATE_LIMIT,
        MUTE_REASON_OTHER_INSISTENT_PLAYING,
        MUTE_REASON_SUPPRESSED_BUBBLE,
        MUTE_REASON_COOLDOWN,
        MUTE_REASON_AGENT_TASK,
    })
    @Retention(RetentionPolicy.SOURCE)
    @interface MuteReason {}

    // Generic reasons for showing/preventing light.
    static final int LIGHT_REASON_OK = 0; // Will have lights.
    static final int LIGHT_REASON_NO_LIGHT_AVAILABLE = 1; // No suitable hardware.
    static final int LIGHT_REASON_SYSTEM_NOT_READY = 2;
    static final int LIGHT_REASON_PULSE_DISABLED = 3;
    static final int LIGHT_REASON_NOTIFICATION_BELOW_THRESHOLD = 4;
    static final int LIGHT_REASON_SUPPRESSED_EFFECT = 5;
    static final int LIGHT_REASON_SUPPRESSED_BY_GROUPING = 6;
    static final int LIGHT_REASON_IN_CALL = 7;
    static final int LIGHT_REASON_NOTIFICATION_OTHER_USER = 8;
    static final int LIGHT_REASON_USER_PRESENT = 9; // Can stop lights, but not prevent them.
    static final int LIGHT_REASON_CLEAR_EFFECTS_ALL = 10; // Can stop lights.
    static final int LIGHT_REASON_CLEAR_EFFECTS_NOTIFICATION = 11; // Can stop lights.
    static final int LIGHT_REASON_CANCEL_NOTIFICATION = 12; // Can stop lights.
    static final int LIGHT_REASON_SNOOZE_NOTIFICATION = 13; // Can stop lights.
    static final int LIGHT_REASON_NOTIFICATION_SILENT_UPDATE = 14; // Won't start NOR stop lights.
    // Specific for regular lights.
    static final int LIGHT_REASON_NOTIFICATION_NO_LIGHT = 101;
    // Specific for priority-call & message notifications.
    static final int LIGHT_REASON_NOT_ELIGIBLE_NOTIFICATION = 201;
    static final int LIGHT_REASON_NOT_FAVORITE = 202;
    static final int LIGHT_REASON_CALL_LIGHT_DISABLED = 203;
    static final int LIGHT_REASON_MESSAGING_LIGHT_DISABLED = 204;
    static final int LIGHT_REASON_COOLDOWN = 205;
    static final int LIGHT_REASON_LISTENER_HINTS = 206;
    static final int LIGHT_REASON_INSISTENT_PLAYING = 207;
    static final int LIGHT_REASON_DISABLED_FOR_CONTACT_CALLS = 208;
    static final int LIGHT_REASON_DISABLED_FOR_CONTACT_MESSAGES = 209;
    static final int LIGHT_REASON_DISABLED_DND = 210;

    @IntDef(prefix = { "LIGHT_REASON_" }, value = {
            LIGHT_REASON_OK,
            LIGHT_REASON_NO_LIGHT_AVAILABLE,
            LIGHT_REASON_SYSTEM_NOT_READY,
            LIGHT_REASON_PULSE_DISABLED,
            LIGHT_REASON_NOTIFICATION_BELOW_THRESHOLD,
            LIGHT_REASON_SUPPRESSED_EFFECT,
            LIGHT_REASON_SUPPRESSED_BY_GROUPING,
            LIGHT_REASON_IN_CALL,
            LIGHT_REASON_NOTIFICATION_OTHER_USER,
            LIGHT_REASON_USER_PRESENT,
            LIGHT_REASON_CLEAR_EFFECTS_ALL,
            LIGHT_REASON_CLEAR_EFFECTS_NOTIFICATION,
            LIGHT_REASON_CANCEL_NOTIFICATION,
            LIGHT_REASON_SNOOZE_NOTIFICATION,
            LIGHT_REASON_NOTIFICATION_NO_LIGHT,
            LIGHT_REASON_NOT_ELIGIBLE_NOTIFICATION,
            LIGHT_REASON_NOT_FAVORITE,
            LIGHT_REASON_CALL_LIGHT_DISABLED,
            LIGHT_REASON_MESSAGING_LIGHT_DISABLED,
            LIGHT_REASON_COOLDOWN,
            LIGHT_REASON_LISTENER_HINTS,
            LIGHT_REASON_INSISTENT_PLAYING,
            LIGHT_REASON_DISABLED_FOR_CONTACT_CALLS,
            LIGHT_REASON_DISABLED_FOR_CONTACT_MESSAGES,
            LIGHT_REASON_DISABLED_DND
    })
    @Retention(RetentionPolicy.SOURCE)
    @interface LightReason {}

    static final int FAVORITE_LIGHT_SETTING_VALUE_ON = 1;
    static final int FAVORITE_LIGHT_SETTING_VALUE_OFF = 0;

    static final int PRIORITY_LIGHT_PULSE_DURATION_MS = 1000;

    private final Context mContext;
    //This is NMS.mNotificationLock.
    private final Object mLock;
    private final PackageManager mPackageManager;
    private final TelephonyManager mTelephonyManager;
    private final UserManager mUm;
    private final NotificationManagerPrivate mNMP;
    private AccessibilityManager mAccessibilityManager;
    private KeyguardManager mKeyguardManager;
    private AudioManager mAudioManager;
    private final NotificationUsageStats mUsageStats;
    private final ActivityTaskManager mActivityTaskManager;
    private ComponentName mDefaultPhoneApp;

    private VibratorHelper mVibratorHelper;
    private VibrationStatsWriter mVibrationStatsWriter;

    // The key of the notification that is currently using the notification light.
    @GuardedBy("mLock")
    private String mNotificationLightKey;
    // The key of the notification that is currently using the priority notification light.
    @GuardedBy("mLock")
    private String mPriorityNotificationLightKey;

    private LogicalLight mNotificationLight;
    private LogicalLight mPriorityNotificationLight;

    private final int mFlashMode;

    boolean mHasNotificationLight;
    private final boolean mEnableNotificationAccessibilityEvents;

    private final SettingsObserver mSettingsObserver;

    private boolean mIsAutomotive;
    private boolean mNotificationEffectsEnabledForAutomotive;
    private boolean mDisableNotificationEffects;
    private int mCallState;
    private String mSoundNotificationKey;
    private String mVibrateNotificationKey;
    private boolean mSystemReady;
    private boolean mInCallStateOffHook = false;
    @GuardedBy("mLock")
    private boolean mScreenOn = true;
    private boolean mUserPresent = false;
    @GuardedBy("mLock")
    private boolean mNotificationPulseEnabled;
    private final Uri mInCallNotificationUri;
    private final AudioAttributes mInCallNotificationAudioAttributes;
    private final float mInCallNotificationVolume;
    private Binder mCallNotificationToken = null;
    private LineageNotificationLights mLineageNotificationLights;

    // Settings flags
    private boolean mNotificationCooldownEnabled;
    private boolean mNotificationCooldownForWorkEnabled;
    private boolean mNotificationCooldownApplyToAll;
    private boolean mNotificationCooldownVibrateUnlocked;

    // intelligence setting
    private final Map<Integer, Boolean> mIntelligenceEnabled = new HashMap<>();

    private boolean mFavoritesIncomingCallLightsEnabled;
    private boolean mFavoritesIncomingCallLightsForWorkEnabled;
    private boolean mFavoritesMessagingLightsEnabled;
    private boolean mFavoritesMessagingLightsForWorkEnabled;
    private final Map<String, /* @ColorInt */ Integer> mPriorityNotificationMapContactToLightColor;
    private final @ColorInt int mPriorityNotificationDefaultLightColor;

    private final PolitenessStrategy mStrategy;
    private int mCurrentWorkProfileId = UserHandle.USER_NULL;

    private final int mCooldownPoliteMillis;
    private final int mCooldownMuteMillis;
    private final int mCooldownVolumePolitePercentage;
    private final int mCooldownVolumeMutePercentage;
    private final int mCooldownCounterReset;
    final int mAvalancheTimeoutMillis;

    public NotificationAttentionHelper(Context context, Object lock,
            PackageManager packageManager,
            NotificationUsageStats usageStats,
            NotificationManagerPrivate notificationManagerPrivate,
            VibrationStatsWriter vibrationStatsWriter) {
        mContext = context;
        mLock = lock;
        mPackageManager = packageManager;
        mTelephonyManager = mContext.getSystemService(TelephonyManager.class);
        mAccessibilityManager = mContext.getSystemService(AccessibilityManager.class);
        mUm = mContext.getSystemService(UserManager.class);
        mNMP = notificationManagerPrivate;
        mUsageStats = usageStats;
        mActivityTaskManager = context.getSystemService(ActivityTaskManager.class);

        mVibratorHelper = new VibratorHelper(context);
        mVibrationStatsWriter = vibrationStatsWriter;

        LightsManager lightsManager = LocalServices.getService(LightsManager.class);
        mNotificationLight = lightsManager.getLight(LightsManager.LIGHT_ID_NOTIFICATIONS);
        if (favoritesIncomingCallLights() || messagingLights()) {
            mPriorityNotificationLight =
                    lightsManager.getLight(LightsManager.LIGHT_ID_PRIORITY_NOTIFICATIONS);
        }

        mFlashMode = LightsCapabilities.supports(context,
                LightsCapabilities.LIGHTS_BREATHING_LED)
                        ? LogicalLight.LIGHT_FLASH_HARDWARE
                        : LogicalLight.LIGHT_FLASH_TIMED;

        Resources resources = context.getResources();
        mHasNotificationLight =
                resources.getBoolean(com.android.internal.R.bool.config_intrusiveNotificationLed);
        mEnableNotificationAccessibilityEvents =
                resources.getBoolean(
                        com.android.internal.R.bool.config_enableNotificationAccessibilityEvents);

        mCooldownPoliteMillis = resources.getInteger(
                com.android.internal.R.integer.config_notifCooldownPoliteMillis);
        mCooldownMuteMillis = resources.getInteger(
                com.android.internal.R.integer.config_notifCooldownMuteMillis);
        mCooldownVolumePolitePercentage = resources.getInteger(
                com.android.internal.R.integer.config_notifVolumePolitePercentage);
        mCooldownVolumeMutePercentage = resources.getInteger(
                com.android.internal.R.integer.config_notifVolumeMutePercentage);
        mCooldownCounterReset = resources.getInteger(
                com.android.internal.R.integer.config_notifCooldownCounterReset);
        mAvalancheTimeoutMillis = resources.getInteger(
                com.android.internal.R.integer.config_notifAvalancheTimeoutMillis);

        // Don't start allowing notifications until the setup wizard has run once.
        // After that, including subsequent boots, init with notifications turned on.
        // This works on the first boot because the setup wizard will toggle this
        // flag at least once and we'll go back to 0 after that.
        if (Settings.Global.getInt(context.getContentResolver(),
                Settings.Global.DEVICE_PROVISIONED, 0) == 0) {
            mDisableNotificationEffects = true;
        }

        mInCallNotificationUri = Uri.parse(
                "file://" + resources.getString(R.string.config_inCallNotificationSound));
        mInCallNotificationAudioAttributes = new AudioAttributes.Builder()
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                .build();
        mInCallNotificationVolume = resources.getFloat(R.dimen.config_inCallNotificationVolume);

        mLineageNotificationLights = new LineageNotificationLights(mContext,
                 new LineageNotificationLights.LedUpdater() {
            public void update() {
                updateLightsLocked();
            }
        });

        mZenModeHelper.addCallback(new ZenModeHelper.Callback() {
            @Override
            public void onZenModeChanged() {
                Binder.withCleanCallingIdentity(() -> {
                    mLineageNotificationLights.setZenMode(mZenModeHelper.getZenMode());
                });
            }
        });

        mStrategy = createPolitenessStrategy();


        mPriorityNotificationMapContactToLightColor = new HashMap<>();
        if (android.app.Flags.enableIncomingCallLightColors()) {
            String[] colorMap = resources.getStringArray(
                    com.android.internal.R.array.config_notificationPriorityLightColorsMap);
            for (String entry : colorMap) {
                String[] parts = entry.split(",");
                if (parts.length == 2) {
                    try {
                        mPriorityNotificationMapContactToLightColor.put(parts[0],
                                Color.parseColor(parts[1]));
                    } catch (Exception e) {
                        Slog.e(TAG, "Invalid entry in config_notificationPriorityLightColorsMap: "
                                + entry, e);
                    }
                }
            }
            mPriorityNotificationDefaultLightColor = resources.getColor(
                    com.android.internal.R.color.config_notificationPriorityLightColorDefault);
        } else {
            mPriorityNotificationDefaultLightColor = Color.WHITE;
        }

        mSettingsObserver = new SettingsObserver();
        loadUserSettings();
    }

    private PolitenessStrategy createPolitenessStrategy() {
        PolitenessStrategy appStrategy = new StrategyPerApp(
                mCooldownPoliteMillis,
                mCooldownMuteMillis,
                mCooldownVolumePolitePercentage,
                mCooldownVolumeMutePercentage,
                mCooldownCounterReset,
                record -> {
                    final String category = record.getNotification().category;
                    if (Notification.CATEGORY_ALARM.equals(category)
                            || Notification.CATEGORY_CAR_EMERGENCY.equals(category)
                            || Notification.CATEGORY_CAR_WARNING.equals(category)) {
                        return true;
                    }
                    if (record.getNotification().isStyle(Notification.CallStyle.class)) {
                        return true;
                    }
                    return mPackageManager.checkPermission(
                        permission.RECEIVE_EMERGENCY_BROADCAST,
                        record.getSbn().getPackageName()) == PERMISSION_GRANTED;
                });

        return new StrategyAvalanche(
                mCooldownPoliteMillis,
                mCooldownMuteMillis,
                mCooldownVolumePolitePercentage,
                mCooldownVolumeMutePercentage,
                mAvalancheTimeoutMillis,
                appStrategy, appStrategy.mExemptionProvider);
    }

    @VisibleForTesting
    PolitenessStrategy getPolitenessStrategy() {
        return mStrategy;
    }

    public void onSystemReady() {
        mSystemReady = true;

        mIsAutomotive = mPackageManager.hasSystemFeature(PackageManager.FEATURE_AUTOMOTIVE, 0);
        mNotificationEffectsEnabledForAutomotive = mContext.getResources().getBoolean(
                R.bool.config_enableServerNotificationEffectsForAutomotive);

        mAudioManager = mContext.getSystemService(AudioManager.class);
        mKeyguardManager = mContext.getSystemService(KeyguardManager.class);

        registerBroadcastListeners();
    }

    private void registerBroadcastListeners() {
        if (mPackageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)) {
            mTelephonyManager.listen(new PhoneStateListener() {
                @Override
                public void onCallStateChanged(int state, String incomingNumber) {
                    if (mCallState == state) return;
                    if (DEBUG) Slog.d(TAG, "Call state changed: " + callStateToString(state));
                    mCallState = state;
                }
            }, PhoneStateListener.LISTEN_CALL_STATE);
        }

        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        filter.addAction(TelephonyManager.ACTION_PHONE_STATE_CHANGED);
        filter.addAction(Intent.ACTION_USER_PRESENT);
        filter.addAction(Intent.ACTION_USER_ADDED);
        filter.addAction(Intent.ACTION_USER_REMOVED);
        filter.addAction(Intent.ACTION_USER_SWITCHED);
        filter.addAction(Intent.ACTION_USER_UNLOCKED);
        for (String avalancheIntent : NOTIFICATION_AVALANCHE_TRIGGER_INTENTS) {
            filter.addAction(avalancheIntent);
        }
        mContext.registerReceiverAsUser(mIntentReceiver, UserHandle.ALL, filter, null, null);

        mContext.getContentResolver().registerContentObserver(
                SettingsObserver.NOTIFICATION_LIGHT_PULSE_URI, false, mSettingsObserver,
                UserHandle.USER_ALL);

        if (favoritesIncomingCallLights()) {
            mContext.getContentResolver()
                    .registerContentObserver(
                            SettingsObserver.LIGHT_ANIMATION_FAVORITE_CALLS_ENABLED_URI,
                            false,
                            mSettingsObserver,
                            UserHandle.USER_ALL);
        }
        if (messagingLights()) {
            mContext.getContentResolver()
                    .registerContentObserver(
                            SettingsObserver.LIGHT_ANIMATION_FAVORITE_MESSAGES_ENABLED_URI,
                            false,
                            mSettingsObserver,
                            UserHandle.USER_ALL);
        }

        mCurrentWorkProfileId = getManagedProfileId(ActivityManager.getCurrentUser());
        mContext.getContentResolver().registerContentObserver(
                SettingsObserver.NOTIFICATION_COOLDOWN_ENABLED_URI, false, mSettingsObserver,
                UserHandle.USER_ALL);
        mContext.getContentResolver().registerContentObserver(
                SettingsObserver.NOTIFICATION_COOLDOWN_ALL_URI, false, mSettingsObserver,
                UserHandle.USER_ALL);
        mContext.getContentResolver().registerContentObserver(
                SettingsObserver.NOTIFICATION_COOLDOWN_VIBRATE_UNLOCKED_URI, false,
                mSettingsObserver, UserHandle.USER_ALL);
        mSettingsObserver.onChange(false, null);
    }

    private void loadUserSettings() {
        boolean pulseEnabled = Settings.System.getIntForUser(mContext.getContentResolver(),
                Settings.System.NOTIFICATION_LIGHT_PULSE, 0, UserHandle.USER_CURRENT) != 0;
        synchronized (mLock) {
            if (mNotificationPulseEnabled != pulseEnabled) {
                mNotificationPulseEnabled = pulseEnabled;
                updateLightsLocked(LIGHT_REASON_PULSE_DISABLED);
            }
        }

        try {
            mCurrentWorkProfileId = getManagedProfileId(ActivityManager.getCurrentUser());

            mNotificationCooldownEnabled =
                    Settings.System.getIntForUser(mContext.getContentResolver(),
                            Settings.System.NOTIFICATION_COOLDOWN_ENABLED,
                            DEFAULT_NOTIFICATION_COOLDOWN_ENABLED, UserHandle.USER_CURRENT) != 0;
            if (mCurrentWorkProfileId != UserHandle.USER_NULL) {
                mNotificationCooldownForWorkEnabled = Settings.System.getIntForUser(
                        mContext.getContentResolver(),
                        Settings.System.NOTIFICATION_COOLDOWN_ENABLED,
                        DEFAULT_NOTIFICATION_COOLDOWN_ENABLED_FOR_WORK, mCurrentWorkProfileId)
                        != 0;
            } else {
                mNotificationCooldownForWorkEnabled = false;
            }
            mNotificationCooldownApplyToAll = Settings.System.getIntForUser(
                    mContext.getContentResolver(),
                    Settings.System.NOTIFICATION_COOLDOWN_ALL, DEFAULT_NOTIFICATION_COOLDOWN_ALL,
                    UserHandle.USER_CURRENT) != 0;
            mStrategy.setApplyCooldownPerPackage(mNotificationCooldownApplyToAll);
            if (Flags.vibrateWhileUnlocked()) {
                mNotificationCooldownVibrateUnlocked = Settings.System.getIntForUser(
                        mContext.getContentResolver(),
                        Settings.System.NOTIFICATION_COOLDOWN_VIBRATE_UNLOCKED,
                        DEFAULT_NOTIFICATION_COOLDOWN_VIBRATE_UNLOCKED,
                        UserHandle.USER_CURRENT) != 0;
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed to read Settings: " + e);
        }


        if (mCurrentWorkProfileId == UserHandle.USER_NULL) {
            mCurrentWorkProfileId = getManagedProfileId(ActivityManager.getCurrentUser());
        }

        if (favoritesIncomingCallLights()) {
            try {
                final boolean favoritesIncomingCallLightsEnabled =
                        Settings.Secure.getIntForUser(
                                        mContext.getContentResolver(),
                                        Settings.Secure.LIGHT_ANIMATION_FAVORITE_CALLS_ENABLED,
                                FAVORITE_LIGHT_SETTING_VALUE_ON,
                                        UserHandle.USER_CURRENT)
                                != FAVORITE_LIGHT_SETTING_VALUE_OFF;
                boolean favoritesIncomingCallLightsForWorkEnabled = false;

                if (mCurrentWorkProfileId != UserHandle.USER_NULL) {
                    favoritesIncomingCallLightsForWorkEnabled =
                            Settings.Secure.getIntForUser(
                                            mContext.getContentResolver(),
                                            Settings.Secure.LIGHT_ANIMATION_FAVORITE_CALLS_ENABLED,
                                    FAVORITE_LIGHT_SETTING_VALUE_ON,
                                            mCurrentWorkProfileId)
                                    != FAVORITE_LIGHT_SETTING_VALUE_OFF;
                } else {
                    favoritesIncomingCallLightsForWorkEnabled = false;
                }
                synchronized (mLock) {
                    if (mFavoritesIncomingCallLightsEnabled != favoritesIncomingCallLightsEnabled
                            || mFavoritesIncomingCallLightsForWorkEnabled
                                    != favoritesIncomingCallLightsForWorkEnabled) {

                        mFavoritesIncomingCallLightsEnabled = favoritesIncomingCallLightsEnabled;
                        mFavoritesIncomingCallLightsForWorkEnabled =
                                favoritesIncomingCallLightsForWorkEnabled;

                        updateLightsLocked(LIGHT_REASON_CALL_LIGHT_DISABLED);
                    }
                }

            } catch (Exception e) {
                Log.e(TAG, "Failed to read Settings: " + e);
            }
        }

        if (messagingLights()) {
            try {
                final boolean favoritesMessagingLightsEnabled =
                        Settings.Secure.getIntForUser(
                                mContext.getContentResolver(),
                                Settings.Secure.LIGHT_ANIMATION_FAVORITE_MESSAGES_ENABLED,
                                FAVORITE_LIGHT_SETTING_VALUE_OFF,
                                UserHandle.USER_CURRENT)
                                != FAVORITE_LIGHT_SETTING_VALUE_OFF;
                boolean favoritesMessagingLightsForWorkEnabled = false;

                if (mCurrentWorkProfileId != UserHandle.USER_NULL) {
                    favoritesMessagingLightsForWorkEnabled =
                            Settings.Secure.getIntForUser(
                                    mContext.getContentResolver(),
                                    Settings.Secure.LIGHT_ANIMATION_FAVORITE_MESSAGES_ENABLED,
                                    FAVORITE_LIGHT_SETTING_VALUE_OFF,
                                    mCurrentWorkProfileId)
                                    != FAVORITE_LIGHT_SETTING_VALUE_OFF;
                } else {
                    favoritesMessagingLightsForWorkEnabled = false;
                }
                synchronized (mLock) {
                    if (mFavoritesMessagingLightsEnabled != favoritesMessagingLightsEnabled
                            || mFavoritesMessagingLightsForWorkEnabled
                            != favoritesMessagingLightsForWorkEnabled) {

                        mFavoritesMessagingLightsEnabled = favoritesMessagingLightsEnabled;
                        mFavoritesMessagingLightsForWorkEnabled =
                                favoritesMessagingLightsForWorkEnabled;

                        updateLightsLocked(LIGHT_REASON_MESSAGING_LIGHT_DISABLED);
                    }
                }

            } catch (Exception e) {
                Log.e(TAG, "Failed to read Settings: " + e);
            }
        }

        if (nmContextualDisplayLaunch()) {
            int userId = ActivityManager.getCurrentUser();
            mIntelligenceEnabled.put(userId,
                    mNMP.hasEnabledNotificationAssistant(userId));
        }
    }

    @VisibleForTesting
    /**
     * Determine whether this notification should attempt to make noise, vibrate, or flash the LED
     * @return buzzBeepBlink - bitfield (buzz ? 1 : 0) | (beep ? 2 : 0) | (blink ? 4 : 0) |
     *  (polite_attenuated ? 8 : 0) | (polite_muted ? 16 : 0)
     */
    int buzzBeepBlinkLocked(NotificationRecord record, Signals signals) {
        if (mIsAutomotive && !mNotificationEffectsEnabledForAutomotive) {
            return 0;
        }
        boolean buzz = false;
        boolean beep = false;
        boolean blink = false;
        @MuteReason int shouldMuteReason = MUTE_REASON_NOT_MUTED;

        final String key = record.getKey();

        if (DEBUG) {
            Log.d(TAG, "buzzBeepBlinkLocked " + record);
        }

        // Should this notification make noise, vibe, or use the LED?
        final boolean aboveThreshold =
                mIsAutomotive
                        ? record.getImportance() > NotificationManager.IMPORTANCE_DEFAULT
                        : record.getImportance() >= NotificationManager.IMPORTANCE_DEFAULT;
        // Remember if this notification already owns the notification channels.
        boolean wasBeep = key != null && key.equals(mSoundNotificationKey);
        boolean wasBuzz = key != null && key.equals(mVibrateNotificationKey);
        // These are set inside the conditional if the notification is allowed to make noise.
        boolean hasValidVibrate = false;
        boolean hasValidSound = false;
        boolean sentAccessibilityEvent = false;

        // If the notification will appear in the status bar, it should send an accessibility event
        final boolean suppressedByDnd = record.isIntercepted()
                && (record.getSuppressedVisualEffects() & SUPPRESSED_EFFECT_STATUS_BAR) != 0;
        if (!record.isUpdate
                && record.getImportance() > IMPORTANCE_MIN
                && !suppressedByDnd
                && isNotificationForCurrentUser(record, signals)) {
            sentAccessibilityEvent = sendAccessibilityEvent(record);
        }

        if (aboveThreshold && isNotificationForCurrentUser(record, signals)) {
            if (mSystemReady && mAudioManager != null) {
                Uri soundUri = record.getSound();
                hasValidSound = soundUri != null && !Uri.EMPTY.equals(soundUri);
                VibrationEffect vibration = record.getVibration();
                // Demote sound to vibration if vibration missing & phone in vibration mode.
                if (vibration == null
                        && hasValidSound
                        && (mAudioManager.getRingerModeInternal()
                        == AudioManager.RINGER_MODE_VIBRATE)
                        && mAudioManager.getStreamVolume(
                        AudioAttributes.toLegacyStreamType(record.getAudioAttributes())) == 0) {
                    boolean insistent = (record.getFlags() & Notification.FLAG_INSISTENT) != 0;
                    vibration = mVibratorHelper.createFallbackVibration(insistent);
                }
                hasValidVibrate = vibration != null;
                // Vibration-only if unlocked and Settings flag set
                boolean vibrateOnly =
                        hasValidVibrate && mNotificationCooldownVibrateUnlocked && mUserPresent;
                boolean hasAudibleAlert = hasValidSound || hasValidVibrate;
                shouldMuteReason = shouldMuteNotificationLocked(record, signals, hasAudibleAlert);
                if (shouldMuteReason == MUTE_REASON_NOT_MUTED) {
                    if (!sentAccessibilityEvent) {
                        sentAccessibilityEvent = sendAccessibilityEvent(record);
                    }
                    if (DEBUG) Slog.v(TAG, "Interrupting!");
                    boolean isInsistentUpdate = isInsistentUpdate(record);
                    if (hasValidSound && !vibrateOnly) {
                        if (isInsistentUpdate) {
                            // don't reset insistent sound, it's jarring
                            beep = true;
                        } else {
                            if (isInCall()) {
                                playInCallNotification();
                                beep = true;
                            } else {
                                beep = playSound(record, soundUri);
                            }
                            if (beep) {
                                mSoundNotificationKey = key;
                            }
                        }
                    }

                    final boolean ringerModeSilent =
                            mAudioManager.getRingerModeInternal()
                                    == AudioManager.RINGER_MODE_SILENT;
                    if (!isInCall() && hasValidVibrate && !ringerModeSilent) {
                        if (isInsistentUpdate) {
                            buzz = true;
                        } else {
                            buzz = playVibration(record, vibration, hasValidSound && !vibrateOnly);
                            if (buzz) {
                                mVibrateNotificationKey = key;
                            }
                        }
                    }

                    // Try to start flash notification event whenever an audible and non-suppressed
                    // notification is received
                    mAccessibilityManager.startFlashNotificationEvent(mContext,
                            AccessibilityManager.FLASH_REASON_NOTIFICATION,
                            record.getSbn().getPackageName());

                } else if ((record.getFlags() & Notification.FLAG_INSISTENT) != 0) {
                    hasValidSound = false;
                    hasValidVibrate = false;
                }
            }
        }
        // If a notification is updated to remove the actively playing sound or vibrate,
        // cancel that feedback now
        if (wasBeep && !hasValidSound) {
            clearSoundLocked();
        }
        if (wasBuzz && !hasValidVibrate) {
            clearVibrateLocked();
        }

        // lights
        @LightReason int baseLightReason = canShowAnyLightLocked(record, signals, aboveThreshold);
        @LightReason int notificationLightReason = shouldShowNotificationLight(record,
                baseLightReason);
        @LightReason int priorityLightReason =
                shouldShowPriorityLight(record, signals, baseLightReason);

        boolean wasNotificationLight = key != null && key.equals(mNotificationLightKey);
        boolean wasPriorityNotificationLight =
                key != null && key.equals(mPriorityNotificationLightKey);

        if (notificationLightReason == LIGHT_REASON_OK) {
            if (!isSilentUpdate(record)) {
                mNotificationLightKey = key;
                updateLightsLocked(LIGHT_REASON_OK);
                blink = true;
            } else {
                notificationLightReason = LIGHT_REASON_NOTIFICATION_SILENT_UPDATE;
            }
        } else {
            if (wasNotificationLight) {
                mNotificationLightKey = null;
                stopNotificationLight();
            }
        }

        if (priorityLightReason == LIGHT_REASON_OK) {
            if (!isSilentUpdate(record)) {
                if (!wasPriorityNotificationLight) {
                    if (!messagingLights() || record.isRealCallIncomingNotification()) {
                        mPriorityNotificationLightKey = key;
                    }
                    startPriorityNotificationLight(record);
                    blink = true;
                }
            } else {
                priorityLightReason = LIGHT_REASON_NOTIFICATION_SILENT_UPDATE;
            }
        } else {
            if (wasPriorityNotificationLight) {
                mPriorityNotificationLightKey = null;
                stopPriorityNotificationLight(priorityLightReason);
            }
        }

        if (buzz || beep || blink) {
            // Ignore summary updates because we don't display most of the information.
            if (record.getSbn().isGroup() && record.getSbn().getNotification().isGroupSummary()) {
                if (DEBUG_INTERRUPTIVENESS) {
                    Slog.v(TAG, "INTERRUPTIVENESS: "
                            + record.getKey() + " is not interruptive: summary");
                }
            } else if (record.canBubble()) {
                if (DEBUG_INTERRUPTIVENESS) {
                    Slog.v(TAG, "INTERRUPTIVENESS: "
                            + record.getKey() + " is not interruptive: bubble");
                }
            } else {
                record.setInterruptive(true);
                if (DEBUG_INTERRUPTIVENESS) {
                    Slog.v(TAG, "INTERRUPTIVENESS: "
                            + record.getKey() + " is interruptive: alerted");
                }
                if (buzz || beep) {
                    record.resetRankingTime();
                }
            }
        }
        final int buzzBeepBlinkLoggingCode =
                (buzz ? ALERT_BUZZ : 0) | (beep ? ALERT_BEEP : 0) | (blink ? ALERT_BLINK : 0)
                | getPoliteBit(record) | shouldMuteReason;
        if (buzzBeepBlinkLoggingCode > 0) {
            MetricsLogger.action(record.getLogMaker()
                    .setCategory(MetricsEvent.NOTIFICATION_ALERT)
                    .setType(MetricsEvent.TYPE_OPEN)
                    .setSubtype(buzzBeepBlinkLoggingCode));
        }

        EventLogTags.writeNotificationAlert(key, buzz ? 1 : 0, beep ? 1 : 0, blink ? 1 : 0,
                getPolitenessState(record), shouldMuteReason, notificationLightReason,
                priorityLightReason);

        // Update last alert time
        if (buzz || beep) {
            mStrategy.setLastNotificationUpdateTimeMs(record, System.currentTimeMillis());
        }

        record.setAudiblyAlerted((buzz || beep)
                && getPolitenessState(record) != PolitenessStrategy.POLITE_STATE_MUTED);

        return buzzBeepBlinkLoggingCode;
    }

    private int getPoliteBit(final NotificationRecord record) {
        switch (getPolitenessState(record)) {
            case PolitenessStrategy.POLITE_STATE_POLITE:
                return MetricsProto.MetricsEvent.ALERT_POLITE;
            case PolitenessStrategy.POLITE_STATE_MUTED:
                return MetricsProto.MetricsEvent.ALERT_MUTED;
            default:
                return 0;
        }
    }

    private int getPolitenessState(final NotificationRecord record) {
        if (!isPoliteNotificationFeatureEnabled(record)) {
            return PolitenessStrategy.POLITE_STATE_DEFAULT;
        }
        return mStrategy.getPolitenessState(record);
    }

    boolean isInsistentUpdate(final NotificationRecord record) {
        return (Objects.equals(record.getKey(), mSoundNotificationKey)
                || Objects.equals(record.getKey(), mVibrateNotificationKey))
                && isCurrentlyInsistent();
    }

    boolean isCurrentlyInsistent() {
        return isLoopingRingtoneNotification(mNMP.getNotificationByKey(mSoundNotificationKey))
                || isLoopingRingtoneNotification(
                mNMP.getNotificationByKey(mVibrateNotificationKey));
    }

    @MuteReason int shouldMuteNotificationLocked(final NotificationRecord record,
            final Signals signals, boolean hasAudibleAlert) {
        // Suppressed because no audible alert
        if (!hasAudibleAlert) {
            return MUTE_REASON_NOT_AUDIBLE;
        }
        // Suppressed because it's a silent update
        final Notification notification = record.getNotification();
        if (record.isUpdate && (notification.flags & FLAG_ONLY_ALERT_ONCE) != 0) {
            return MUTE_REASON_SILENT_UPDATE;
        }

        // Suppressed because a user manually unsnoozed something (or similar)
        if (record.shouldPostSilently()) {
            return MUTE_REASON_POST_SILENTLY;
        }

        // muted by listener
        final String disableEffects = matchesNotificationEffects(record, signals.listenerHints);
        if (disableEffects != null) {
            ZenLog.traceDisableEffects(record, disableEffects);
            return MUTE_REASON_LISTENER_HINT;
        }

        // suppressed due to DND
        if (record.isIntercepted()) {
            return MUTE_REASON_DND;
        }

        // Suppressed because another notification in its group handles alerting
        if (record.getSbn().isGroup()) {
            if (notification.suppressAlertingDueToGrouping()) {
                return MUTE_REASON_GROUP_ALERT;
            }
        }

        // Suppressed because notification was explicitly flagged as silent
        if (android.service.notification.Flags.notificationSilentFlag()) {
            if (notification.isSilent()) {
                return MUTE_REASON_FLAG_SILENT;
            }
        }

        // Suppressed because agent task requested hiding visual alerts
        if (android.app.Flags.statusBarAgentIcon() && (signals.mAgentInteractionFlags
                & Notification.FLAG_AGENT_TASK_INTERACTION_HIDE_VISUAL_ALERTS) != 0) {
            return MUTE_REASON_AGENT_TASK;
        }

        // Suppressed for being too recently noisy
        final String pkg = record.getSbn().getPackageName();
        if (mUsageStats.isAlertRateLimited(pkg)) {
            Slog.e(TAG, "Muting recently noisy " + record.getKey());
            return MUTE_REASON_RATE_LIMIT;
        }

        // A different looping ringtone, such as an incoming call is playing
        if (isCurrentlyInsistent() && !isInsistentUpdate(record)) {
            return MUTE_REASON_OTHER_INSISTENT_PLAYING;
        }

        // Suppressed since it's a non-interruptive update to a bubble-suppressed notification
        final boolean isBubbleOrOverflowed = record.canBubble() && (record.isFlagBubbleRemoved()
                || record.getNotification().isBubbleNotification());
        if (record.isUpdate && !record.isInterruptive() && isBubbleOrOverflowed
                && record.getNotification().getBubbleMetadata() != null) {
            if (record.getNotification().getBubbleMetadata().isNotificationSuppressed()) {
                return MUTE_REASON_SUPPRESSED_BUBBLE;
            }
        }

        if (isPoliteNotificationFeatureEnabled(record)) {
            // Notify the politeness strategy that an alerting notification is posted
            if (!isInsistentUpdate(record)) {
                mStrategy.onNotificationPosted(record);
            }

            // Suppress if politeness is muted and it's not an update for insistent
            if (getPolitenessState(record) == PolitenessStrategy.POLITE_STATE_MUTED) {
                return MUTE_REASON_COOLDOWN;
            }
        }

        return MUTE_REASON_NOT_MUTED;
    }

    private boolean isLoopingRingtoneNotification(final NotificationRecord playingRecord) {
        if (playingRecord != null) {
            if (playingRecord.getAudioAttributes().getUsage() == USAGE_NOTIFICATION_RINGTONE
                    && (playingRecord.getNotification().flags & FLAG_INSISTENT) != 0) {
                return true;
            }
        }
        return false;
    }

    private boolean playSound(final NotificationRecord record, Uri soundUri) {
        final boolean shouldPlay;
        if (focusExclusiveWithRecording()) {
            // flagged path
            shouldPlay = mAudioManager.shouldNotificationSoundPlay(record.getAudioAttributes());
        } else {
            // legacy path
            // play notifications if there is no user of exclusive audio focus
            // and the stream volume is not 0 (non-zero volume implies not silenced by SILENT or
            //   VIBRATE ringer mode)
            shouldPlay = !mAudioManager.isAudioFocusExclusive()
                    && (mAudioManager.getStreamVolume(
                    AudioAttributes.toLegacyStreamType(record.getAudioAttributes())) != 0);
        }
        if (!shouldPlay) {
            if (DEBUG) Slog.v(TAG, "Not playing sound " + soundUri + " due to focus/volume");
            return false;
        }

        boolean looping = (record.getNotification().flags & FLAG_INSISTENT) != 0;
        final long identity = Binder.clearCallingIdentity();
        try {
            final IRingtonePlayer player = mAudioManager.getRingtonePlayer();
            if (player != null) {
                if (DEBUG) {
                    Slog.v(TAG, "Playing sound " + soundUri + " with attributes "
                            + record.getAudioAttributes());
                }
                player.playAsync(soundUri, record.getSbn().getUser(), looping,
                        record.getAudioAttributes(), getSoundVolume(record));
                return true;
            }
        } catch (RemoteException e) {
            Log.e(TAG, "Failed playSound: " + e);
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
        return false;
    }

    private boolean isPoliteNotificationFeatureEnabled(final NotificationRecord record) {
        // The user can enable/disable all intelligence features in Settings
        if (!mIntelligenceEnabled.getOrDefault(record.getSbn().getNormalizedUserId(), true)) {
            return false;
        }

        // The user can enable/disable notifications cooldown from the Settings app
        if (!mNotificationCooldownEnabled) {
            return false;
        }

        // The user can enable/disable notifications cooldown for work profile from the Settings app
        if (isNotificationForWorkProfile(record) && !mNotificationCooldownForWorkEnabled) {
            return false;
        }

        // The user can choose to apply cooldown for all apps/conversations only from the
        // Settings app
        if (!mNotificationCooldownApplyToAll && !record.isConversation()) {
            return false;
        }

        return true;
    }

    private float getSoundVolume(final NotificationRecord record) {
        if (!isPoliteNotificationFeatureEnabled(record)) {
            return DEFAULT_VOLUME;
        }

        return mStrategy.getSoundVolume(record);
    }

    private float getVibrationIntensity(final NotificationRecord record) {
        if (!isPoliteNotificationFeatureEnabled(record)) {
            return DEFAULT_VOLUME;
        }

        return mStrategy.getVibrationIntensity(record);
    }

    private boolean playVibration(final NotificationRecord record, final VibrationEffect effect,
            boolean delayVibForSound) {
        // Escalate privileges so we can use the vibrator even if the
        // notifying app does not have the VIBRATE permission.
        final long identity = Binder.clearCallingIdentity();
        try {
            // Need to explicitly cancel a previously playing vibration
            // Otherwise a looping vibration will not be stopped when starting a new one.
            if (mVibrateNotificationKey != null
                    && !mVibrateNotificationKey.equals(record.getKey())) {
                mVibrateNotificationKey = null;
                mVibratorHelper.cancelVibration();
            }
            final float scale = getVibrationIntensity(record);
            final VibrationEffect scaledEffect = Float.compare(scale, DEFAULT_VOLUME) != 0
                    ? mVibratorHelper.scale(effect, scale) : effect;
            if (delayVibForSound) {
                new Thread(() -> {
                    // delay the vibration by the same amount as the notification sound
                    final int waitMs = mAudioManager.getFocusRampTimeMs(
                            AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK,
                            record.getAudioAttributes());
                    if (DEBUG) {
                        Slog.v(TAG, "Delaying vibration for notification "
                                + record.getKey() + " by " + waitMs + "ms");
                    }
                    try {
                        Thread.sleep(waitMs);
                    } catch (InterruptedException e) { }
                    // Notifications might be canceled before it actually vibrates due to waitMs,
                    // so need to check that the notification is still valid for vibrate.
                    if (mNMP.getNotificationByKey(record.getKey()) != null) {
                        if (record.getKey().equals(mVibrateNotificationKey)) {
                            vibrate(record, scaledEffect, true);
                        } else {
                            if (DEBUG) {
                                Slog.v(TAG, "No vibration for notification "
                                        + record.getKey() + ": a new notification is "
                                        + "vibrating, or effects were cleared while waiting");
                            }
                        }
                    } else {
                        Slog.w(TAG, "No vibration for canceled notification "
                                + record.getKey());
                    }
                }).start();
            } else {
                vibrate(record, scaledEffect, false);
            }
            return true;
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }

    private void vibrate(NotificationRecord record, VibrationEffect effect, boolean delayed) {
        // We need to vibrate as "android" so we can breakthrough DND. VibratorManagerService
        // doesn't have a concept of vibrating on an app's behalf, so add the app information
        // to the reason so we can still debug from bugreports
        String reason = "Notification (" + record.getSbn().getOpPkg() + " "
                + record.getSbn().getUid() + ") " + (delayed ? "(Delayed)" : "");
        mVibratorHelper.vibrate(effect, record.getAudioAttributes(), reason);
        if (com.android.server.notification.Flags.notificationVibrationInSoundUri()) {
            mVibrationStatsWriter.logCustomVibrationPatternEventIfNeeded(
                    VibrationStatsWriter.VIBRATION_PATTERN_PLAYED,
                    RingtoneManager.TYPE_NOTIFICATION, record.getSound());
        }
    }

    void playInCallNotification() {
        // TODO b/270456865: Should we apply politeness to mInCallNotificationVolume ?
        final ContentResolver cr = mContext.getContentResolver();
        if (mAudioManager.getRingerModeInternal() == AudioManager.RINGER_MODE_NORMAL
                && Settings.Secure.getIntForUser(cr,
                Settings.Secure.IN_CALL_NOTIFICATION_ENABLED, 1, cr.getUserId()) != 0) {
            new Thread() {
                @Override
                public void run() {
                    final long identity = Binder.clearCallingIdentity();
                    try {
                        final IRingtonePlayer player = mAudioManager.getRingtonePlayer();
                        if (player != null) {
                            if (mCallNotificationToken != null) {
                                player.stop(mCallNotificationToken);
                            }
                            mCallNotificationToken = new Binder();
                            player.play(mCallNotificationToken, mInCallNotificationUri,
                                    mInCallNotificationAudioAttributes,
                                    mInCallNotificationVolume, false);
                        }
                    } catch (RemoteException e) {
                        Log.e(TAG, "Failed playInCallNotification: " + e);
                    } finally {
                        Binder.restoreCallingIdentity(identity);
                    }
                }
            }.start();
        }
    }

    void clearSoundLocked() {
        mSoundNotificationKey = null;
        final long identity = Binder.clearCallingIdentity();
        try {
            final IRingtonePlayer player = mAudioManager.getRingtonePlayer();
            if (player != null) {
                player.stopAsync();
            }
        } catch (RemoteException e) {
            Log.e(TAG, "Failed clearSoundLocked: " + e);
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }

    void clearVibrateLocked() {
        mVibrateNotificationKey = null;
        final long identity = Binder.clearCallingIdentity();
        try {
            mVibratorHelper.cancelVibration();
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }

    private void clearLightsLocked() {
        // clear only if lockscreen is not active
        if (!mLineageNotificationLights.isKeyguardLocked()) {
            mNotificationLightKey = null;
            mPriorityNotificationLightKey = null;
            updateLightsLocked(LIGHT_REASON_CLEAR_EFFECTS_ALL);
        }
    }

    public void clearEffectsLocked(String key) {
        if (key.equals(mSoundNotificationKey)) {
            clearSoundLocked();
        }
        if (key.equals(mVibrateNotificationKey)) {
            clearVibrateLocked();
        }
        boolean clearLights = false;
        if (key.equals(mNotificationLightKey)) {
            mNotificationLightKey = null;
            clearLights = true;
        }
        if (key.equals(mPriorityNotificationLightKey)) {
            mPriorityNotificationLightKey = null;
            clearLights = true;
        }
        if (clearLights) {
            updateLightsLocked(LIGHT_REASON_CLEAR_EFFECTS_NOTIFICATION);
        }
    }

    public void clearAttentionEffects() {
        clearSoundLocked();
        clearVibrateLocked();
        clearLightsLocked();
    }

    public void evaluateLatePriorityLightLocked(
            final NotificationRecord record, final Signals signals) {
        if (!favoritesIncomingCallLights() && !messagingLights()) return;

        // Should this notification make noise, vibe, or use the LED?
        final boolean aboveThreshold =
                mIsAutomotive
                        ? record.getImportance() > NotificationManager.IMPORTANCE_DEFAULT
                        : record.getImportance() >= NotificationManager.IMPORTANCE_DEFAULT;

        @LightReason int priorityLightReason = shouldShowPriorityLight(record, signals,
                canShowAnyLightLocked(record, signals, aboveThreshold));

        String key = record.getKey();
        boolean wasPriorityNotificationLight = key.equals(mPriorityNotificationLightKey);

        // EvaluateLateCallLightLocked is called only if contact affinity changes.
        // So Light can be shown even if notification is silentUpdate at this stage.
        if (priorityLightReason == LIGHT_REASON_OK && !wasPriorityNotificationLight) {
            if (!messagingLights() || record.isRealCallIncomingNotification()) {
                mPriorityNotificationLightKey = key;
            }
            startPriorityNotificationLight(record);
        }

        if (priorityLightReason != LIGHT_REASON_OK && wasPriorityNotificationLight) {
            mPriorityNotificationLightKey = null;
            stopPriorityNotificationLight(priorityLightReason);
        }
    }

    // Handles stopping the priority notification light.
    // Priority notification light should not be restarted once stopped.
    private void updatePriorityNotificationLightLocked(@LightReason int possibleReason) {
        if (mPriorityNotificationLight == null) {
            return;
        }
        if (!mLineageNotificationLights.showLightsScreenOn()) {
            // Stop light if user is in call or someone cleared the key because of `possibleReason`.
            if (mPriorityNotificationLightKey == null) {
                stopPriorityNotificationLight(possibleReason);
            } else if (isInCall()) {
                mPriorityNotificationLightKey = null;
                stopPriorityNotificationLight(LIGHT_REASON_IN_CALL);
            }
        }
    }


    // Handles stopping and starting the notification light.
    // Notification light can be restarted if screen is turned off or call ends.
    private void updateNotificationLightLocked() {
        if (mNotificationLight == null) {
            return;
        }

        if (mNotificationLightKey == null) {
            mNotificationLight.turnOff();
            return;
        }

        NotificationRecord ledNotification = mNMP.getNotificationByKey(mNotificationLightKey);
        if (ledNotification == null) {
            Slog.wtfStack(TAG, "LED Notification does not exist: " + mNotificationLightKey);
            return;
        }

        NotificationRecord.Light light = ledNotification.getLight();
        if (mLineageNotificationLights == null || light == null) {
            mNotificationLight.turnOff();
            return;
        }

        int ledColor = light.color;
        if (isLedForcedOn(ledNotification) && ledColor == 0) {
            // User has requested color 0.  However, lineage-sdk interprets
            // color 0 as "supply a default" therefore adjust alpha to make
            // the color still black but non-zero.
            ledColor = 0x01000000;
        }

        LedValues ledValues = new LedValues(ledColor, light.onMs, light.offMs);
        mLineageNotificationLights.calcLights(ledValues, ledNotification.getSbn().getPackageName(),
                ledNotification.getSbn().getNotification(), mScreenOn || isInCall(),
                ledNotification.getSuppressedVisualEffects());

        if (!ledValues.isEnabled()) {
            mNotificationLight.turnOff();
            return;
        }

        mNotificationLight.setModes(ledValues.getBrightness());

        // we are using 1:0 to indicate LED should stay always on
        if (ledValues.getOnMs() == 1 && ledValues.getOffMs() == 0) {
            mNotificationLight.setColor(ledValues.getColor());
        } else {
            mNotificationLight.setFlashing(ledValues.getColor(), mFlashMode, ledValues.getOnMs(),
                    ledValues.getOffMs());
        }
    }

    void updateLightsLocked(@LightReason int possibleReason) {
        updateNotificationLightLocked();
        if (favoritesIncomingCallLights() || messagingLights()) {
            updatePriorityNotificationLightLocked(possibleReason);
        }
    }

    private void stopNotificationLight() {
        if (mNotificationLight != null) {
            mNotificationLight.turnOff();
            if (DEBUG) {
                Slog.d(TAG, "STOP.  stopNotificationLight");
            }
        }
    }

    private void startPriorityNotificationLight(NotificationRecord record) {
        if (android.app.Flags.enableIncomingCallLightColors()) {
            Integer lightColor = contactColorToLightColor(record.getContactColor());
            if (lightColor != null) {
                boolean isInsistent = true;
                if (messagingLights() && record.isConversation()) {
                    isInsistent = false;
                }
                startPriorityNotificationLight(lightColor, isInsistent);
            }
        } else {
            startPriorityNotificationLight(Color.WHITE, true);
        }
    }

    /**
     * Maps a {@link ContactsContract.ContactColor} enum to actual light color. Returns the color
     * to supply to {@link LogicalLight}, or {@code null} to indicate the light should not flash.
     *
     * @param contactColor value from {@link ContactsContract.Contacts#COLOR}. If
     * {@code null}, a default light color will be used.
     */
    private @Nullable @ColorInt Integer contactColorToLightColor(
            @Nullable @ContactsContract.ContactColor String contactColor) {
        if (contactColor == null) {
            return mPriorityNotificationDefaultLightColor;
        }
        if (!messagingLights()) {
            // Before messaging_lights added the color_flags field, COLOR_NONE was used to signal
            // "no call light for this contact". Now we have an explicit flag so any COLOR_NONE
            // color values are leftovers we ignore.
            if (ContactsContract.COLOR_NONE.equals(contactColor)) {
                return null;
            }
        }
        return mPriorityNotificationMapContactToLightColor.getOrDefault(contactColor,
                mPriorityNotificationDefaultLightColor);
    }

    private void startPriorityNotificationLight(@ColorInt int color, boolean isInsistent) {
        if (mPriorityNotificationLight != null) {
            if (isInsistent) {
                mPriorityNotificationLight.setFlashing(
                        color, LogicalLight.LIGHT_FLASH_TIMED, 500, 2000);
                if (DEBUG) {
                    Slog.d(TAG, "START. startPriorityNotificationLight, insistent");
                }
            } else {
                mPriorityNotificationLight.pulse(color, PRIORITY_LIGHT_PULSE_DURATION_MS);
                if (DEBUG) {
                    Slog.d(TAG, "START. startPriorityNotificationLight, pulse");
                }
            }
        }
    }

    private void stopPriorityNotificationLight(@LightReason int reason) {
        if (mPriorityNotificationLight != null) {
            mPriorityNotificationLight.turnOff();
            if (DEBUG) {
                Slog.d(TAG, "STOP. stopPriorityNotificationLight (if previously on!), reason="
                        + reason);
            }
        }
    }

    private boolean isLedForcedOn(NotificationRecord nr) {
        return nr != null && mLineageNotificationLights.isForcedOn(nr.getSbn().getNotification());
    }

    @LightReason
    int canShowAnyLightLocked(final NotificationRecord record, final Signals signals,
            boolean aboveThreshold) {
        if (!mSystemReady) {
            return LIGHT_REASON_SYSTEM_NOT_READY;
        }

        // no light available on device
        if (!mHasNotificationLight && mPriorityNotificationLight == null) {
            return LIGHT_REASON_NO_LIGHT_AVAILABLE;
        }

        // Forced on
        // Used by LineageParts light picker
        // eg to allow selecting battery light color when notification led is turned off.
        if (isLedForcedOn(record)) {
            return true;
        }

        if (!favoritesIncomingCallLights() && !messagingLights()) {
            // User turned LED lights off globally. Does not apply to incoming call lights.
            if (!mNotificationPulseEnabled) {
                return LIGHT_REASON_PULSE_DISABLED;
            }
        }

        // unimportant notification
        if (!aboveThreshold) {
            return LIGHT_REASON_NOTIFICATION_BELOW_THRESHOLD;
        }
        // Suppressed because another notification in its group handles alerting
        if (record.getSbn().isGroup() && record.getNotification().suppressAlertingDueToGrouping()) {
            return LIGHT_REASON_SUPPRESSED_BY_GROUPING;
        }
        // check current user
        if (!isNotificationForCurrentUser(record, signals)) {
            return LIGHT_REASON_NOTIFICATION_OTHER_USER;
        }
        // Light, but only when the screen is off
        return LIGHT_REASON_OK;
    }

    @LightReason
    private int shouldShowNotificationLight(NotificationRecord record,
            @LightReason int baseReason) {
        if (baseReason != LIGHT_REASON_OK) {
            return baseReason; // Already disqualified.
        }
        if (!mHasNotificationLight) {
            return LIGHT_REASON_NO_LIGHT_AVAILABLE;
        }
        if (!mNotificationPulseEnabled) {
            return LIGHT_REASON_PULSE_DISABLED;
        }
        if (record.getLight() == null) {
            return LIGHT_REASON_NOTIFICATION_NO_LIGHT;
        }
        return LIGHT_REASON_OK;
    }

    @LightReason
    int shouldShowPriorityLight(NotificationRecord record, Signals signals,
            @LightReason int baseReason) {
        if (baseReason != LIGHT_REASON_OK) {
            return baseReason; // Already disqualified.
        }
        if (!favoritesIncomingCallLights() && !messagingLights()) {
            return LIGHT_REASON_NO_LIGHT_AVAILABLE; // Not strictly true but reasonable enough.
        }
        if (mPriorityNotificationLight == null) {
            return LIGHT_REASON_NO_LIGHT_AVAILABLE;
        }
        if (messagingLights()) {
            if (!record.isRealCallIncomingNotification() && !record.isConversation()) {
                return LIGHT_REASON_NOT_ELIGIBLE_NOTIFICATION;
            }
        } else {
            if (!record.isRealCallIncomingNotification()) {
                return LIGHT_REASON_NOT_ELIGIBLE_NOTIFICATION;
            }
        }
        if (messagingLights() && record.isConversation()) {
            if (getPolitenessState(record) == PolitenessStrategy.POLITE_STATE_MUTED) {
                return LIGHT_REASON_COOLDOWN;
            }
        }
        if (record.getContactAffinity() < NotificationRecord.CONTACT_LEVEL_STARRED_CONTACT) {
            return LIGHT_REASON_NOT_FAVORITE;
        }
        if (record.isRealCallIncomingNotification()
                && !isFavoritesIncomingCallLightsEnabled(record)) {
            return LIGHT_REASON_CALL_LIGHT_DISABLED;
        }
        if (messagingLights()) {
            // suppressed due to DND
            if (record.isIntercepted()) {
                return LIGHT_REASON_DISABLED_DND;
            }
            if (record.isConversation() && !isFavoritesMessagingLightsEnabled(record)) {
                return LIGHT_REASON_MESSAGING_LIGHT_DISABLED;
            }
            if (record.isRealCallIncomingNotification()
                    && matchesNotificationEffects(signals.listenerHints, true) != null) {
                return LIGHT_REASON_LISTENER_HINTS;
            }
            if (record.isConversation()
                    && matchesNotificationEffects(signals.listenerHints, false) != null) {
                return LIGHT_REASON_LISTENER_HINTS;
            }
            synchronized (mLock) {
                if (mPriorityNotificationLightKey != null
                        && !mPriorityNotificationLightKey.equals(record.getKey())) {
                    return LIGHT_REASON_INSISTENT_PLAYING;
                }
            }
        }

        if (messagingLights()) {
            if (record.isRealCallIncomingNotification()
                    && !record.getEnableContactColorForCalls()) {
                return LIGHT_REASON_DISABLED_FOR_CONTACT_CALLS;
            }
            if (record.isConversation() && !record.getEnableContactColorForMessages()) {
                return LIGHT_REASON_DISABLED_FOR_CONTACT_MESSAGES;
            }
        }

        return LIGHT_REASON_OK;
    }

    private boolean isFavoritesIncomingCallLightsEnabled(NotificationRecord record) {
        return isNotificationForWorkProfile(record)
                ? mFavoritesIncomingCallLightsForWorkEnabled
                : mFavoritesIncomingCallLightsEnabled;
    }

    private boolean isFavoritesMessagingLightsEnabled(NotificationRecord record) {
        return isNotificationForWorkProfile(record)
                ? mFavoritesMessagingLightsForWorkEnabled
                : mFavoritesMessagingLightsEnabled;
    }

    // Indicates that notification should not start any new alerts.
    private boolean isSilentUpdate(final NotificationRecord record) {
        final Notification notification = record.getNotification();
        return record.isUpdate && (notification.flags & FLAG_ONLY_ALERT_ONCE) != 0;
    }

    private String matchesNotificationEffects(NotificationRecord record, int listenerHints) {
        if (mDisableNotificationEffects) {
            return "booleanState";
        }

        if (record != null && record.getAudioAttributes() != null) {
            return matchesNotificationEffects(listenerHints, record.getAudioAttributes().getUsage()
                    == AudioAttributes.USAGE_NOTIFICATION_RINGTONE);
        }

        if (mCallState != TelephonyManager.CALL_STATE_IDLE
                && !isCall(record.getSbn().getPackageName())) {
            return "callState";
        }

        return null;
    }

    private String matchesNotificationEffects(int listenerHints, boolean isCall) {
        if ((listenerHints & HINT_HOST_DISABLE_EFFECTS) != 0) {
            return "listenerHints";
        }
        if (isCall) {
            if ((listenerHints & HINT_HOST_DISABLE_CALL_EFFECTS) != 0) {
                return "listenerCall";
            }
        } else {
            if ((listenerHints & HINT_HOST_DISABLE_NOTIFICATION_EFFECTS) != 0) {
                return "listenerNoti";
            }
        }
        return null;
    }

    private boolean isCall(String pkg) {
        if (mDefaultPhoneApp == null) {
            final TelecomManager telecomm =
                    (TelecomManager) mContext.getSystemService(Context.TELECOM_SERVICE);
            mDefaultPhoneApp = telecomm != null ? telecomm.getDefaultPhoneApp() : null;
            if (DEBUG) Slog.d(TAG, "Default phone app: " + mDefaultPhoneApp);
        }
        return pkg != null && mDefaultPhoneApp != null
                && pkg.equals(mDefaultPhoneApp.getPackageName());
    }

    public void updateDisableNotificationEffectsLocked(int status) {
        mDisableNotificationEffects =
                (status & StatusBarManager.DISABLE_NOTIFICATION_ALERTS) != 0;
        //if (matchesNotificationEffects(null) != null) {
        if (mDisableNotificationEffects) {
            // cancel whatever is going on
            clearAttentionEffects();
        }
    }

    private boolean isInCall() {
        if (mInCallStateOffHook) {
            return true;
        }
        int audioMode = mAudioManager.getMode();
        if (audioMode == AudioManager.MODE_IN_CALL
                || audioMode == AudioManager.MODE_IN_COMMUNICATION) {
            return true;
        }
        return false;
    }

    private static String callStateToString(int state) {
        switch (state) {
            case TelephonyManager.CALL_STATE_IDLE: return "CALL_STATE_IDLE";
            case TelephonyManager.CALL_STATE_RINGING: return "CALL_STATE_RINGING";
            case TelephonyManager.CALL_STATE_OFFHOOK: return "CALL_STATE_OFFHOOK";
            default: return "CALL_STATE_UNKNOWN_" + state;
        }
    }

    private boolean isNotificationForCurrentUser(final NotificationRecord record,
            final Signals signals) {
        final int currentUser;
        final long token = Binder.clearCallingIdentity();
        try {
            currentUser = ActivityManager.getCurrentUser();
        } finally {
            Binder.restoreCallingIdentity(token);
        }
        return (record.getUserId() == UserHandle.USER_ALL || record.getUserId() == currentUser
                || signals.isCurrentProfile);
    }

    private boolean isNotificationForWorkProfile(final NotificationRecord record) {
        return (record.getUser().getIdentifier() == mCurrentWorkProfileId
                && mCurrentWorkProfileId != UserHandle.USER_NULL);
    }

    private int getManagedProfileId(int parentUserId) {
        final List<UserInfo> profiles = mUm.getProfiles(parentUserId);
        for (UserInfo profile : profiles) {
            if (profile.isManagedProfile()
                    && profile.getUserHandle().getIdentifier() != parentUserId) {
                return profile.getUserHandle().getIdentifier();
            }
        }
        return UserHandle.USER_NULL;
    }

    boolean sendAccessibilityEvent(NotificationRecord record) {
        if (!mAccessibilityManager.isEnabled() || !mEnableNotificationAccessibilityEvents
                || (mActivityTaskManager != null && mActivityTaskManager.isInLockTaskMode())
                || mDisableNotificationEffects) {
            return false;
        }

        final Notification notification = record.getNotification();
        final CharSequence packageName = record.getSbn().getPackageName();
        final AccessibilityEvent event =
                AccessibilityEvent.obtain(AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED);
        event.setPackageName(packageName);
        event.setClassName(Notification.class.getName());
        final int visibilityOverride = record.getPackageVisibilityOverride();
        final int notifVisibility = visibilityOverride == NotificationManager.VISIBILITY_NO_OVERRIDE
                ? notification.visibility : visibilityOverride;
        final int userId = record.getUser().getIdentifier();
        final boolean needPublic = userId >= 0 && mKeyguardManager.isDeviceLocked(userId);
        if (needPublic && notifVisibility != Notification.VISIBILITY_PUBLIC) {
            // Emit the public version if we're on the lockscreen and this notification isn't
            // publicly visible.
            event.setParcelableData(notification.publicVersion);
        } else {
            event.setParcelableData(notification);
        }
        final CharSequence tickerText = notification.tickerText;
        if (!TextUtils.isEmpty(tickerText)) {
            event.getText().add(tickerText);
        }

        mAccessibilityManager.sendAccessibilityEvent(event);
        return true;
    }

    /**
     * Notify the attention helper of a user interaction with a notification
     * @param record that was interacted with
     */
    public void onUserInteraction(final NotificationRecord record) {
        if (isPoliteNotificationFeatureEnabled(record)) {
            mStrategy.onUserInteraction(record);
        }
    }

    public void setIntelligenceEnabled(@UserIdInt int userId, boolean intelligenceEnabled) {
        mIntelligenceEnabled.put(userId, intelligenceEnabled);
    }

    public void dumpLocked(PrintWriter pw, String prefix,
            NotificationManagerService.DumpFilter filter) {
        pw.println("\n  Notification attention state:");
        pw.print(prefix);
        pw.println("  mIntelligenceEnabled=" + mIntelligenceEnabled);
        pw.print(prefix);
        pw.println("  mSoundNotificationKey=" + mSoundNotificationKey);
        pw.print(prefix);
        pw.println("  mVibrateNotificationKey=" + mVibrateNotificationKey);
        pw.print(prefix);
        pw.println("  mDisableNotificationEffects=" + mDisableNotificationEffects);
        pw.print(prefix);
        pw.println("  mCallState=" + callStateToString(mCallState));
        pw.print(prefix);
        pw.println("  mSystemReady=" + mSystemReady);
        pw.print(prefix);
        pw.println("  mNotificationPulseEnabled=" + mNotificationPulseEnabled);
        pw.print(prefix);
        pw.println("  mFavoritesIncomingCallLightsEnabled=" + mFavoritesIncomingCallLightsEnabled);
        pw.print(prefix);
        pw.println("  mFavoritesMessagingLightsEnabled=" + mFavoritesMessagingLightsEnabled);
        pw.print(prefix);
        pw.println("  mFavoritesIncomingCallLightsForWorkEnabled="
                + mFavoritesIncomingCallLightsForWorkEnabled);
        pw.println("  mFavoritesMessagingLightsForWorkEnabled="
                + mFavoritesMessagingLightsForWorkEnabled);
    }

    // External signals set from NMS
    public static class Signals {
        private final boolean isCurrentProfile;
        private final int listenerHints;
        private final int mAgentInteractionFlags;

        public Signals(boolean isCurrentProfile, int listenerHints) {
            this(isCurrentProfile, listenerHints, 0);
        }

        public Signals(boolean isCurrentProfile, int listenerHints, int agentInteractionFlags) {
            this.isCurrentProfile = isCurrentProfile;
            this.listenerHints = listenerHints;
            this.mAgentInteractionFlags = agentInteractionFlags;
        }
    }

    // Returns true if a notification should be exempted from attenuation
    private interface ExemptionProvider {
        boolean isExempted(NotificationRecord record);
    }

    @VisibleForTesting
    abstract static class PolitenessStrategy {
        static final int POLITE_STATE_DEFAULT = 0;
        static final int POLITE_STATE_POLITE = 1;
        static final int POLITE_STATE_MUTED = 2;

        @IntDef(prefix = { "POLITE_STATE_" }, value = {
                POLITE_STATE_DEFAULT,
                POLITE_STATE_POLITE,
                POLITE_STATE_MUTED,
        })
        @Retention(RetentionPolicy.SOURCE)
        @interface PolitenessState {}

        protected final Map<String, Integer> mVolumeStates;

        // Cooldown timer for transitioning into polite state
        protected final int mTimeoutPolite;
        // Cooldown timer for transitioning into muted state
        protected final int mTimeoutMuted;
        // Volume for polite state
        protected final float mVolumePolite;
        // Volume for muted state
        protected final float mVolumeMuted;

        protected boolean mApplyPerPackage;
        protected final Map<String, Long> mLastUpdatedTimestampByPackage;

        protected boolean mIsActive = true;

        protected final ExemptionProvider mExemptionProvider;

        public PolitenessStrategy(int timeoutPolite, int timeoutMuted, int volumePolite,
                int volumeMuted, ExemptionProvider exemptionProvider) {
            mVolumeStates = new HashMap<>();
            mLastUpdatedTimestampByPackage = new HashMap<>();

            this.mTimeoutPolite = timeoutPolite;
            this.mTimeoutMuted = timeoutMuted;
            this.mVolumePolite = volumePolite / 100.0f;
            this.mVolumeMuted = volumeMuted / 100.0f;
            this.mExemptionProvider = exemptionProvider;
        }

        abstract void onNotificationPosted(NotificationRecord record);

        /**
         *  Set true if the cooldown strategy should apply per app(package).
         *  Otherwise apply per conversation channel.
         * @param applyPerPackage if the cooldown should be applied per app
         */
        void setApplyCooldownPerPackage(boolean applyPerPackage) {
            mApplyPerPackage = applyPerPackage;
        }

        /**
         * Get the key that determines the grouping for the cooldown behavior.
         *
         * @param record the notification being posted
         * @return the key to group this notification under
         */
        String getChannelKey(final NotificationRecord record) {
            // Use conversationId if it's a conversation
            String channelId = record.getChannel().getConversationId() != null
                    ? record.getChannel().getConversationId() : record.getChannel().getId();

            // Use only the package name to apply cooldown per app, unless the user explicitly
            // changed the channel notification sound => treat separately
            if (mApplyPerPackage && !record.getChannel().hasUserSetSound()) {
                channelId = "";
            }

            return record.getSbn().getNormalizedUserId() + ":" + record.getSbn().getPackageName()
                    + ":" + channelId;
        }

        public float getSoundVolume(final NotificationRecord record) {
            float volume = DEFAULT_VOLUME;
            final String key = getChannelKey(record);
            final @PolitenessState int volState = getPolitenessState(record);

            switch (volState) {
                case POLITE_STATE_DEFAULT:
                    volume = DEFAULT_VOLUME;
                    break;
                case POLITE_STATE_POLITE:
                    volume = mVolumePolite;
                    break;
                case POLITE_STATE_MUTED:
                    volume = mVolumeMuted;
                    break;
                default:
                    Log.w(TAG, "getSoundVolume unexpected volume state: " + volState);
                    break;
            }

            if (DEBUG) {
                Log.i(TAG,
                        "getSoundVolume state: " + volState + " vol: " + volume + " key: " + key);
            }

            return volume;
        }

        private float getVibrationIntensity(final NotificationRecord record) {
            // TODO b/270456865: maybe use different scaling for vibration/sound ?
            return getSoundVolume(record);
        }

        public void onUserInteraction(final NotificationRecord record) {
            final String key = getChannelKey(record);
            // reset to default state after user interaction
            mVolumeStates.put(key, POLITE_STATE_DEFAULT);
            setLastNotificationUpdateTimeMs(record, 0);
        }

        public @PolitenessState int getPolitenessState(final NotificationRecord record) {
            return mVolumeStates.getOrDefault(getChannelKey(record), POLITE_STATE_DEFAULT);
        }

        void setLastNotificationUpdateTimeMs(final NotificationRecord record,
                long timestampMillis) {
            record.getChannel().setLastNotificationUpdateTimeMs(timestampMillis);
            mLastUpdatedTimestampByPackage.put(record.getSbn().getPackageName(), timestampMillis);
        }

        long getLastNotificationUpdateTimeMs(final NotificationRecord record) {
            if (record.getChannel().hasUserSetSound() || !mApplyPerPackage) {
                return record.getChannel().getLastNotificationUpdateTimeMs();
            } else {
                return mLastUpdatedTimestampByPackage.getOrDefault(record.getSbn().getPackageName(),
                        0L);
            }
        }

        @PolitenessState int getNextState(@PolitenessState final int currState,
                final long timeSinceLastNotif) {
            @PolitenessState int nextState = currState;
            switch (currState) {
                case POLITE_STATE_DEFAULT:
                    if (timeSinceLastNotif < mTimeoutPolite) {
                        nextState = POLITE_STATE_POLITE;
                    }
                    break;
                case POLITE_STATE_POLITE:
                    if (timeSinceLastNotif < mTimeoutMuted) {
                        nextState = POLITE_STATE_MUTED;
                    } else if (timeSinceLastNotif > mTimeoutPolite) {
                        nextState = POLITE_STATE_DEFAULT;
                    } else {
                        nextState = POLITE_STATE_POLITE;
                    }
                    break;
                case POLITE_STATE_MUTED:
                    if (timeSinceLastNotif > mTimeoutMuted) {
                        nextState = POLITE_STATE_POLITE;
                    } else {
                        nextState = POLITE_STATE_MUTED;
                    }
                    break;
                default:
                    Log.w(TAG, "getNextState unexpected volume state: " + currState);
                    break;
            }
            return nextState;
        }

        boolean isActive() {
            return mIsActive;
        }
    }

    /**
     *  Polite notification strategy 1:
     *   - Transitions from default (loud) => polite (lower volume) state if a notification
     *  alerts the same channel before timeoutPolite.
     *   - Transitions from polite => muted state if a notification alerts the same channel
     *   before timeoutMuted OR transitions back to the default state if a notification alerts
     *   after timeoutPolite.
     *   - Transitions from muted => default state if the muted channel received more than maxPosted
     *  notifications OR transitions back to the polite state if a notification alerts
     *  after timeoutMuted.
     *  - Transitions back to the default state after a user interaction with a notification.
     */
    private static class StrategyPerApp extends PolitenessStrategy {
        // Keep track of the number of notifications posted per channel
        private final Map<String, Integer> mNumPosted;
        // Reset to default state if number of posted notifications exceed this value when muted
        private final int mMaxPostedForReset;

        public StrategyPerApp(int timeoutPolite, int timeoutMuted, int volumePolite,
                int volumeMuted, int maxPosted, ExemptionProvider exemptionProvider) {
            super(timeoutPolite, timeoutMuted, volumePolite, volumeMuted, exemptionProvider);

            mNumPosted = new HashMap<>();
            mMaxPostedForReset = maxPosted;

            if (DEBUG) {
                Log.i(TAG, "StrategyPerApp: " + timeoutPolite + " " + timeoutMuted);
            }
        }

        @Override
        public void onNotificationPosted(final NotificationRecord record) {
            long timeSinceLastNotif =
                    System.currentTimeMillis() - getLastNotificationUpdateTimeMs(record);

            final String key = getChannelKey(record);
            @PolitenessState final int currState = getPolitenessState(record);
            @PolitenessState int nextState = getNextState(currState, timeSinceLastNotif, record);

            // Reset to default state if number of posted notifications exceed this value when muted
            int numPosted = mNumPosted.getOrDefault(key, 0) + 1;
            mNumPosted.put(key, numPosted);
            if (currState == POLITE_STATE_MUTED && numPosted >= mMaxPostedForReset) {
                nextState = POLITE_STATE_DEFAULT;
                mNumPosted.put(key, 0);
            }

            if (DEBUG) {
                Log.i(TAG, "onNotificationPosted time delta: " + timeSinceLastNotif + " vol state: "
                        + nextState + " key: " + key + " numposted " + numPosted);
            }

            mVolumeStates.put(key, nextState);
        }

        @PolitenessState int getNextState(@PolitenessState final int currState,
                final long timeSinceLastNotif, final NotificationRecord record) {
            if (mExemptionProvider.isExempted(record)) {
                return POLITE_STATE_DEFAULT;
            }
            return getNextState(currState, timeSinceLastNotif);
        }

        @Override
        public void onUserInteraction(final NotificationRecord record) {
            super.onUserInteraction(record);
            mNumPosted.put(getChannelKey(record), 0);
        }
    }

    /**
     * Avalanche (cross-app) strategy.
     */
    private static class StrategyAvalanche extends PolitenessStrategy {
        private static final String COMMON_KEY = "cross_app_common_key";

        private final PolitenessStrategy mAppStrategy;
        private long mLastNotificationTimestamp = 0;

        private final int mTimeoutAvalanche;
        private long mLastAvalancheTriggerTimestamp = 0;

        StrategyAvalanche(int timeoutPolite, int timeoutMuted, int volumePolite,
                    int volumeMuted, int timeoutAvalanche, PolitenessStrategy appStrategy,
                    ExemptionProvider exemptionProvider) {
            super(timeoutPolite, timeoutMuted, volumePolite, volumeMuted, exemptionProvider);

            mTimeoutAvalanche = timeoutAvalanche;
            mAppStrategy = appStrategy;

            if (DEBUG) {
                Log.i(TAG, "StrategyAvalanche: " + timeoutPolite + " " + timeoutMuted + " "
                        + timeoutAvalanche);
            }
        }

        @Override
        void onNotificationPosted(NotificationRecord record) {
            if (isAvalancheActive()) {
                long timeSinceLastNotif =
                    System.currentTimeMillis() - getLastNotificationUpdateTimeMs(record);

                final String key = getChannelKey(record);
                @PolitenessState final int currState = getPolitenessState(record);
                @PolitenessState int nextState = getNextState(currState, timeSinceLastNotif,
                        record);

                if (DEBUG) {
                    Log.i(TAG,
                            "StrategyAvalanche onNotificationPosted time delta: "
                            + timeSinceLastNotif
                            + " vol state: " + nextState + " key: " + key);
                }

                mVolumeStates.put(key, nextState);
            }

            mAppStrategy.onNotificationPosted(record);
        }

        @PolitenessState int getNextState(@PolitenessState final int currState,
                final long timeSinceLastNotif, final NotificationRecord record) {
            // Mute all except priority conversations
            if (!isAvalancheExempted(record)) {
                return POLITE_STATE_MUTED;
            }
            if (isAvalancheExemptedFullVolume(record)) {
                return POLITE_STATE_DEFAULT;
            }
            return getNextState(currState, timeSinceLastNotif);
        }

        public @PolitenessState int getPolitenessState(final NotificationRecord record) {
            if (isAvalancheActive()) {
                return super.getPolitenessState(record);
            } else {
                return mAppStrategy.getPolitenessState(record);
            }
        }

        @Override
        public float getSoundVolume(final NotificationRecord record) {
            if (isAvalancheActive()) {
                return super.getSoundVolume(record);
            } else {
                return mAppStrategy.getSoundVolume(record);
            }
        }

        @Override
        public void onUserInteraction(final NotificationRecord record) {
            super.onUserInteraction(record);
            mAppStrategy.onUserInteraction(record);
        }

        @Override
        String getChannelKey(final NotificationRecord record) {
            if (isAvalancheActive()) {
                // Treat high importance conversations independently
                if (isAvalancheExempted(record)) {
                    return super.getChannelKey(record);
                } else {
                    // Use one global key per user
                    return record.getSbn().getNormalizedUserId() + ":" + COMMON_KEY;
                }
            } else {
                return mAppStrategy.getChannelKey(record);
            }
        }

        @Override
        public void setLastNotificationUpdateTimeMs(NotificationRecord record,
                long timestampMillis) {
            // Set last update per package/channel only for exempt notifications
            if (isAvalancheExempted(record)) {
                super.setLastNotificationUpdateTimeMs(record, timestampMillis);
            }
            mLastNotificationTimestamp = timestampMillis;
            mAppStrategy.setLastNotificationUpdateTimeMs(record, timestampMillis);
        }

        long getLastNotificationUpdateTimeMs(final NotificationRecord record) {
            // Mute all except priority conversations
            if (isAvalancheExempted(record)) {
                return super.getLastNotificationUpdateTimeMs(record);
            } else {
                return mLastNotificationTimestamp;
            }
        }

        @Override
        void setApplyCooldownPerPackage(boolean applyPerPackage) {
            super.setApplyCooldownPerPackage(applyPerPackage);
            mAppStrategy.setApplyCooldownPerPackage(applyPerPackage);
        }

        boolean isAvalancheActive() {
            mIsActive = (System.currentTimeMillis() - mLastAvalancheTriggerTimestamp
                    < mTimeoutAvalanche);
            if (DEBUG) {
                Log.i(TAG, "StrategyAvalanche: active " + mIsActive);
            }
            return mIsActive;
        }

        @Override
        boolean isActive() {
            return isAvalancheActive();
        }

        void setTriggerTimeMs(long timestamp) {
            mLastAvalancheTriggerTimestamp = timestamp;
        }

        private boolean isAvalancheExemptedFullVolume(final NotificationRecord record) {
            // important conversation
            if (record.isConversation() && record.getChannel().isImportantConversation()) {
                return true;
            }

            // call notification
            if (record.getNotification().isStyle(Notification.CallStyle.class)) {
                return true;
            }

            // alarm/reminder
            final String category = record.getNotification().category;
            if (Notification.CATEGORY_REMINDER.equals(category)
                    || Notification.CATEGORY_EVENT.equals(category)) {
                return true;
            }

            return mExemptionProvider.isExempted(record);
        }

        private boolean isAvalancheExempted(final NotificationRecord record) {
            if (isAvalancheExemptedFullVolume(record)) {
                return true;
            }

            // recent conversation
            if ((record.isConversation() || isConversationMessage(record))
                    && record.getNotification().getWhen() > mLastAvalancheTriggerTimestamp) {
                return true;
            }

            if (record.getNotification().fullScreenIntent != null) {
                return true;
            }

            if (record.getNotification().isColorized()) {
                return true;
            }

            return false;
        }

        // Relaxed signals for conversations messages
        private boolean isConversationMessage(final NotificationRecord record) {
            if (!CATEGORY_MESSAGE.equals(record.getSbn().getNotification().category)) {
                return false;
            }
            if (record.getChannel().isDemoted()) {
                return false;
            }
            final ShortcutInfo shortcut = record.getShortcutInfo();
            if (shortcut == null) {
                return false;
            }
            return true;
        }
    }

    //======================  Observers  =============================
    final BroadcastReceiver mIntentReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (action == null) {
                return;
            }

            if (action.equals(Intent.ACTION_SCREEN_ON)) {
                // Keep track of screen on/off state, but do not turn off the notification light
                // until user passes through the lock screen or views the notification.
                synchronized (mLock) {
                    mScreenOn = true;
                    updateNotificationLightLocked();
                }
            } else if (action.equals(Intent.ACTION_SCREEN_OFF)) {
                synchronized (mLock) {
                    mScreenOn = false;
                    mUserPresent = false;
                    updateNotificationLightLocked();
                }
            } else if (action.equals(TelephonyManager.ACTION_PHONE_STATE_CHANGED)) {
                mInCallStateOffHook = TelephonyManager.EXTRA_STATE_OFFHOOK
                        .equals(intent.getStringExtra(TelephonyManager.EXTRA_STATE));
                synchronized (mLock) {
                    updateLightsLocked(LIGHT_REASON_IN_CALL);
                }
            } else if (action.equals(Intent.ACTION_USER_PRESENT)) {
                mUserPresent = true;
                // turn off LED when user passes through lock screen
                if (!mLineageNotificationLights.showLightsScreenOn()) {
                    stopNotificationLight();
                    stopPriorityNotificationLight(LIGHT_REASON_USER_PRESENT);
                }
            } else if (action.equals(Intent.ACTION_USER_ADDED)
                        || action.equals(Intent.ACTION_USER_REMOVED)
                        || action.equals(Intent.ACTION_USER_SWITCHED)
                        || action.equals(Intent.ACTION_USER_UNLOCKED)) {
                loadUserSettings();
            }

            if (NOTIFICATION_AVALANCHE_TRIGGER_INTENTS.contains(action)) {
                boolean enableAvalancheStrategy = true;
                // Some actions must also match extras, ie. airplane mode => disabled
                Pair<String, Boolean> expectedExtras =
                        NOTIFICATION_AVALANCHE_TRIGGER_EXTRAS.get(action);
                if (expectedExtras != null) {
                    enableAvalancheStrategy =
                            intent.getBooleanExtra(expectedExtras.first, false)
                            == expectedExtras.second;
                }

                if (DEBUG) {
                    Log.i(TAG, "Avalanche trigger intent received: " + action
                            + ". Enabling avalanche strategy: " + enableAvalancheStrategy);
                }

                if (enableAvalancheStrategy && mStrategy instanceof StrategyAvalanche) {
                    ((StrategyAvalanche) mStrategy)
                            .setTriggerTimeMs(System.currentTimeMillis());
                }
            }
        }
    };

    private final class SettingsObserver extends ContentObserver {

        private static final Uri NOTIFICATION_LIGHT_PULSE_URI = Settings.System.getUriFor(
                Settings.System.NOTIFICATION_LIGHT_PULSE);
        private static final Uri LIGHT_ANIMATION_FAVORITE_CALLS_ENABLED_URI =
                Settings.Secure.getUriFor(Settings.Secure.LIGHT_ANIMATION_FAVORITE_CALLS_ENABLED);
        private static final Uri LIGHT_ANIMATION_FAVORITE_MESSAGES_ENABLED_URI =
                Settings.Secure.getUriFor(
                        Settings.Secure.LIGHT_ANIMATION_FAVORITE_MESSAGES_ENABLED);
        private static final Uri NOTIFICATION_COOLDOWN_ENABLED_URI = Settings.System.getUriFor(
                Settings.System.NOTIFICATION_COOLDOWN_ENABLED);
        private static final Uri NOTIFICATION_COOLDOWN_ALL_URI = Settings.System.getUriFor(
                Settings.System.NOTIFICATION_COOLDOWN_ALL);
        private static final Uri NOTIFICATION_COOLDOWN_VIBRATE_UNLOCKED_URI =
                Settings.System.getUriFor(Settings.System.NOTIFICATION_COOLDOWN_VIBRATE_UNLOCKED);
        public SettingsObserver() {
            super(null);
        }

        @Override
        public void onChange(boolean selfChange, Uri uri) {
            if (uri == null || NOTIFICATION_LIGHT_PULSE_URI.equals(uri)) {
                boolean pulseEnabled = Settings.System.getIntForUser(
                        mContext.getContentResolver(),
                        Settings.System.NOTIFICATION_LIGHT_PULSE, 0,
                        UserHandle.USER_CURRENT)
                        != 0;
                synchronized (mLock) {
                    if (mNotificationPulseEnabled != pulseEnabled) {
                        mNotificationPulseEnabled = pulseEnabled;
                        updateLightsLocked(LIGHT_REASON_PULSE_DISABLED);
                    }
                }
            }
            if (favoritesIncomingCallLights()
                    && LIGHT_ANIMATION_FAVORITE_CALLS_ENABLED_URI.equals(uri)) {
                mFavoritesIncomingCallLightsEnabled =
                        Settings.Secure.getIntForUser(
                                        mContext.getContentResolver(),
                                        Settings.Secure.LIGHT_ANIMATION_FAVORITE_CALLS_ENABLED,
                                        1,
                                        UserHandle.USER_CURRENT)
                                != 0;

                if (mCurrentWorkProfileId != UserHandle.USER_NULL) {
                    mFavoritesIncomingCallLightsForWorkEnabled =
                            Settings.Secure.getIntForUser(
                                            mContext.getContentResolver(),
                                            Settings.Secure.LIGHT_ANIMATION_FAVORITE_CALLS_ENABLED,
                                            1,
                                            mCurrentWorkProfileId)
                                    != 0;
                } else {
                    mFavoritesIncomingCallLightsForWorkEnabled = false;
                }

                synchronized (mLock) {
                    updateLightsLocked(LIGHT_REASON_CALL_LIGHT_DISABLED);
                }
            }
            if (messagingLights()
                    && LIGHT_ANIMATION_FAVORITE_MESSAGES_ENABLED_URI.equals(uri)) {
                mFavoritesMessagingLightsEnabled =
                        Settings.Secure.getIntForUser(
                                mContext.getContentResolver(),
                                Settings.Secure.LIGHT_ANIMATION_FAVORITE_MESSAGES_ENABLED,
                                FAVORITE_LIGHT_SETTING_VALUE_OFF,
                                UserHandle.USER_CURRENT)
                                != 0;

                if (mCurrentWorkProfileId != UserHandle.USER_NULL) {
                    mFavoritesMessagingLightsForWorkEnabled =
                            Settings.Secure.getIntForUser(
                                    mContext.getContentResolver(),
                                    Settings.Secure.LIGHT_ANIMATION_FAVORITE_MESSAGES_ENABLED,
                                    FAVORITE_LIGHT_SETTING_VALUE_OFF,
                                    mCurrentWorkProfileId)
                                    != 0;
                } else {
                    mFavoritesMessagingLightsForWorkEnabled = false;
                }

                synchronized (mLock) {
                    updateLightsLocked(LIGHT_REASON_MESSAGING_LIGHT_DISABLED);
                }
            }
            if (uri == null || NOTIFICATION_COOLDOWN_ENABLED_URI.equals(uri)) {
                mNotificationCooldownEnabled = Settings.System.getIntForUser(
                        mContext.getContentResolver(),
                        Settings.System.NOTIFICATION_COOLDOWN_ENABLED,
                        DEFAULT_NOTIFICATION_COOLDOWN_ENABLED,
                        UserHandle.USER_CURRENT) != 0;

                if (mCurrentWorkProfileId != UserHandle.USER_NULL) {
                    mNotificationCooldownForWorkEnabled = Settings.System.getIntForUser(
                            mContext.getContentResolver(),
                            Settings.System.NOTIFICATION_COOLDOWN_ENABLED,
                            DEFAULT_NOTIFICATION_COOLDOWN_ENABLED_FOR_WORK,
                            mCurrentWorkProfileId)
                            != 0;
                } else {
                    mNotificationCooldownForWorkEnabled = false;
                }
            }
            if (uri == null || NOTIFICATION_COOLDOWN_ALL_URI.equals(uri)) {
                mNotificationCooldownApplyToAll = Settings.System.getIntForUser(
                        mContext.getContentResolver(),
                        Settings.System.NOTIFICATION_COOLDOWN_ALL,
                        DEFAULT_NOTIFICATION_COOLDOWN_ALL, UserHandle.USER_CURRENT)
                        != 0;
                mStrategy.setApplyCooldownPerPackage(mNotificationCooldownApplyToAll);
            }
            if (Flags.vibrateWhileUnlocked()) {
                if (uri == null || NOTIFICATION_COOLDOWN_VIBRATE_UNLOCKED_URI.equals(uri)) {
                    mNotificationCooldownVibrateUnlocked = Settings.System.getIntForUser(
                            mContext.getContentResolver(),
                            Settings.System.NOTIFICATION_COOLDOWN_VIBRATE_UNLOCKED,
                            DEFAULT_NOTIFICATION_COOLDOWN_VIBRATE_UNLOCKED,
                            UserHandle.USER_CURRENT) != 0;
                }
            }
        }
    }


    // TODO b/270456865: cleanup most (all?) of these
    //======================= FOR TESTS =====================
    @VisibleForTesting
    void setIsAutomotive(boolean isAutomotive) {
        mIsAutomotive = isAutomotive;
    }

    @VisibleForTesting
    void setNotificationEffectsEnabledForAutomotive(boolean isEnabled) {
        mNotificationEffectsEnabledForAutomotive = isEnabled;
    }

    @VisibleForTesting
    VibratorHelper getVibratorHelper() {
        return mVibratorHelper;
    }

    @VisibleForTesting
    void setVibratorHelper(VibratorHelper helper) {
        mVibratorHelper = helper;
    }

    @VisibleForTesting
    void setScreenOn(boolean on) {
        synchronized (mLock) {
            mScreenOn = on;
        }
    }

    @VisibleForTesting
    void setUserPresent(boolean userPresent) {
        mUserPresent = userPresent;
    }

    @VisibleForTesting
    void setLights(LogicalLight light) {
        mNotificationLight = light;
        if (favoritesIncomingCallLights() || messagingLights()) {
            mPriorityNotificationLight = light;
        }
    }

    @VisibleForTesting
    void setPriorityNotificationLight(LogicalLight priorityNotificationLight) {
        mPriorityNotificationLight = priorityNotificationLight;
    }

    @VisibleForTesting
    void setInCallStateOffHook(boolean inCallStateOffHook) {
        mInCallStateOffHook = inCallStateOffHook;
    }

    @VisibleForTesting
    void setVibrationStatsWriter(VibrationStatsWriter writer) {
        mVibrationStatsWriter = writer;
    }
}
