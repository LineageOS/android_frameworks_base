/*
 * Copyright (C) 2023 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://`www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.android.server.notification;

import static android.app.Flags.messagingLights;
import static android.app.Notification.FLAG_AUTOGROUP_SUMMARY;
import static android.app.Notification.FLAG_BUBBLE;
import static android.app.Notification.FLAG_GROUP_SUMMARY;
import static android.app.Notification.GROUP_ALERT_ALL;
import static android.app.Notification.GROUP_ALERT_CHILDREN;
import static android.app.Notification.GROUP_ALERT_SUMMARY;
import static android.app.NotificationManager.IMPORTANCE_DEFAULT;
import static android.app.NotificationManager.IMPORTANCE_HIGH;
import static android.app.NotificationManager.IMPORTANCE_LOW;
import static android.app.NotificationManager.IMPORTANCE_MIN;
import static android.app.NotificationManager.Policy.SUPPRESSED_EFFECT_LIGHTS;
import static android.content.pm.PackageManager.PERMISSION_DENIED;
import static android.content.pm.PackageManager.PERMISSION_GRANTED;
import static android.media.AudioAttributes.USAGE_NOTIFICATION;
import static android.media.AudioAttributes.USAGE_NOTIFICATION_RINGTONE;

import static com.android.server.notification.NotificationAttentionHelper.ALERT_BEEP;
import static com.android.server.notification.NotificationAttentionHelper.ALERT_BLINK;
import static com.android.server.notification.NotificationAttentionHelper.ALERT_BUZZ;
import static com.android.server.notification.NotificationAttentionHelper.MUTE_REASON_COOLDOWN;
import static com.android.server.notification.NotificationAttentionHelper.MUTE_REASON_FLAG_SILENT;
import static com.android.server.notification.NotificationAttentionHelper.MUTE_REASON_GROUP_ALERT;
import static com.android.server.notification.NotificationAttentionHelper.MUTE_REASON_NOT_MUTED;
import static com.android.server.notification.NotificationAttentionHelper.MUTE_REASON_OTHER_INSISTENT_PLAYING;
import static com.android.server.notification.NotificationAttentionHelper.PRIORITY_LIGHT_PULSE_DURATION_MS;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyFloat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import android.Manifest.permission;
import android.annotation.SuppressLint;
import android.app.ActivityManager;
import android.app.ActivityTaskManager;
import android.app.KeyguardManager;
import android.app.Notification;
import android.app.Notification.Builder;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Person;
import android.content.BroadcastReceiver;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ShortcutInfo;
import android.content.pm.UserInfo;
import android.content.res.Resources;
import android.graphics.Color;
import android.graphics.drawable.Icon;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Message;
import android.os.Process;
import android.os.RemoteException;
import android.os.UserHandle;
import android.os.UserManager;
import android.os.VibrationAttributes;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.provider.ContactsContract;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.telephony.TelephonyManager;
import android.testing.TestWithLooperRule;
import android.testing.TestableLooper;
import android.util.LruCache;
import android.util.Pair;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import com.android.dx.mockito.inline.extended.ExtendedMockito;
import com.android.internal.R;
import com.android.internal.logging.nano.MetricsProto.MetricsEvent;
import com.android.internal.util.VibrationStatsWriter;
import com.android.modules.utils.testing.ExtendedMockitoRule;
import com.android.server.EventLogTags;
import com.android.server.UiServiceTestCase;
import com.android.server.lights.LogicalLight;
import com.android.server.pm.PackageManagerService;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatcher;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.quality.Strictness;
import org.mockito.verification.VerificationMode;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

@SmallTest
@RunWith(AndroidJUnit4.class)
@SuppressLint("GuardedBy")
@TestableLooper.RunWithLooper
public class NotificationAttentionHelperTest extends UiServiceTestCase {
    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();
    @Rule(order = Integer.MAX_VALUE)
    public TestWithLooperRule mLooperRule = new TestWithLooperRule();

    @Rule
    public final ExtendedMockitoRule extendedMockitoRule =
            new ExtendedMockitoRule.Builder(this)
                    .setStrictness(Strictness.LENIENT)
                    .spyStatic(EventLogTags.class)
                    .build();

    @Mock AudioManager mAudioManager;
    @Mock Vibrator mVibrator;
    @Mock android.media.IRingtonePlayer mRingtonePlayer;
    @Mock LogicalLight mLight;
    @Mock LogicalLight mPriorityNotificationLight;
    @Mock
    KeyguardManager mKeyguardManager;
    @Mock
    private UserManager mUserManager;
    @Mock
    private PackageManager mPackageManager;
    @Mock
    private VibrationStatsWriter mVibrationStatsWriter;
    @Mock
    private ActivityTaskManager mActivityTaskManager;

    private TestableNotificationManagerService mService;
    private String mPkg = "com.android.server.notification";
    private int mId = 1001;
    private int mOtherId = 1002;
    private String mTag = null;
    private int mUid = 1000;
    private int mPid = 2000;
    private android.os.UserHandle mUser = UserHandle.of(ActivityManager.getCurrentUser());
    private NotificationChannel mChannel;

    private NotificationAttentionHelper mAttentionHelper;
    private AccessibilityManager mAccessibilityManager;
    private static final NotificationAttentionHelper.Signals DEFAULT_SIGNALS =
        new NotificationAttentionHelper.Signals(false, 0);
    private static final NotificationAttentionHelper.Signals WORK_PROFILE_SIGNALS =
            new NotificationAttentionHelper.Signals(true, 0);

    private VibrateRepeatMatcher mVibrateOnceMatcher = new VibrateRepeatMatcher(-1);
    private VibrateRepeatMatcher mVibrateLoopMatcher = new VibrateRepeatMatcher(0);

    private static final long[] CUSTOM_VIBRATION = new long[] {
        300, 400, 300, 400, 300, 400, 300, 400, 300, 400, 300, 400,
        300, 400, 300, 400, 300, 400, 300, 400, 300, 400, 300, 400,
        300, 400, 300, 400, 300, 400, 300, 400, 300, 400, 300, 400 };
    private static final Uri CUSTOM_SOUND = Settings.System.DEFAULT_ALARM_ALERT_URI;
    private static final AudioAttributes CUSTOM_ATTRIBUTES = new AudioAttributes.Builder()
        .setContentType(AudioAttributes.CONTENT_TYPE_UNKNOWN)
        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
        .build();
    private static final int CUSTOM_LIGHT_COLOR = Color.BLACK;
    private static final int CUSTOM_LIGHT_ON = 10000;
    private static final int CUSTOM_LIGHT_OFF = 10000;
    private static final int MAX_VIBRATION_DELAY = 1000;
    private static final float DEFAULT_VOLUME = 1.0f;
    private float POLITE_VOLUME = .3f;
    private BroadcastReceiver mAvalancheBroadcastReceiver;

    @Before
    public void setUp() throws Exception {
        POLITE_VOLUME = mContext.getResources().getInteger(
                com.android.internal.R.integer.config_notifVolumePolitePercentage) / 100f;

        mContext.addMockSystemService(TelephonyManager.class, mock(TelephonyManager.class));
        mContext.addMockSystemService(Vibrator.class, mVibrator);
        mContext.setMockPackageManager(mPackageManager);
        mContext.addMockSystemService(ActivityTaskManager.class, mActivityTaskManager);
        when(mPackageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)).thenReturn(false);
        when(mPackageManager.checkPermission(eq(permission.RECEIVE_EMERGENCY_BROADCAST),
                anyString())).thenReturn(PERMISSION_DENIED);
        mContext.addMockSystemService(UserManager.class, mUserManager);

        when(mAudioManager.isAudioFocusExclusive()).thenReturn(false);
        when(mAudioManager.getRingtonePlayer()).thenReturn(mRingtonePlayer);
        when(mAudioManager.getStreamVolume(anyInt())).thenReturn(10);
        when(mAudioManager.getRingerModeInternal()).thenReturn(AudioManager.RINGER_MODE_NORMAL);
        when(mAudioManager.getFocusRampTimeMs(anyInt(), any(AudioAttributes.class))).thenReturn(50);
        when(mAudioManager.shouldNotificationSoundPlay(any(AudioAttributes.class)))
                .thenReturn(true);
        mContext.addMockSystemService(AudioManager.class, mAudioManager);
        when(mVibrator.hasFrequencyControl()).thenReturn(false);
        when(mKeyguardManager.isDeviceLocked(anyInt())).thenReturn(false);
        mContext.addMockSystemService(KeyguardManager.class, mKeyguardManager);

        mAccessibilityManager = mock(AccessibilityManager.class);
        when(mAccessibilityManager.isEnabled()).thenReturn(true);
        mContext.addMockSystemService(AccessibilityManager.class, mAccessibilityManager);

        // Enable LED pulse setting by default
        Settings.System.putInt(mContext.getContentResolver(),
                Settings.System.NOTIFICATION_LIGHT_PULSE, 1);

        // Enable notification cooldown independent of device Settings
        Settings.System.putInt(mContext.getContentResolver(),
                Settings.System.NOTIFICATION_COOLDOWN_ENABLED, 1);

        mContext.getOrCreateTestableResources().addOverride(
                com.android.internal.R.bool.config_intrusiveNotificationLed, true);
        mContext.getOrCreateTestableResources().addOverride(
                com.android.internal.R.bool.config_enableNotificationAccessibilityEvents, true);

        Settings.Global.putInt(mContext.getContentResolver(),
                Settings.Global.DEVICE_PROVISIONED, 1);

        // TODO (b/291907312): remove feature flag
        // Disable feature flags by default. Tests should enable as needed.
        mSetFlagsRule.disableFlags(Flags.FLAG_VIBRATE_WHILE_UNLOCKED);

        initAttentionHelper();

        when(mService.mUsageStats.isAlertRateLimited(any())).thenReturn(false);

        mChannel = new NotificationChannel("test", "test", IMPORTANCE_HIGH);
    }

    private void initAttentionHelper() {
        mService = spy(new TestableNotificationManagerService(mContext, TestableLooper.get(this)));
        mService.setLights(mLight, mLight, mPriorityNotificationLight);
        mService.init();
        mAttentionHelper = mService.mAttentionHelper;
        mAttentionHelper.onSystemReady();
        mAttentionHelper.setVibratorHelper(spy(new VibratorHelper(mContext)));
        mAttentionHelper.setScreenOn(false);
        mAttentionHelper.setInCallStateOffHook(false);
        mAttentionHelper.setIntelligenceEnabled(mUserId, true);
        mAttentionHelper.setVibrationStatsWriter(mVibrationStatsWriter);

        mAvalancheBroadcastReceiver = mAttentionHelper.mIntentReceiver;

        assertThat(mAvalancheBroadcastReceiver).isNotNull();
    }

    //
    // Convenience functions for creating notification records
    //

    private NotificationRecord getNoisyOtherNotification() {
        return getNotificationRecord(mOtherId, false /* insistent */, false /* once */,
            true /* noisy */, true /* buzzy*/, false /* lights */);
    }

    private NotificationRecord getBeepyNotification() {
        return getNotificationRecord(mId, false /* insistent */, false /* once */,
            true /* noisy */, false /* buzzy*/, false /* lights */);
    }

    private NotificationRecord getBeepyOtherNotification() {
        return getNotificationRecord(mOtherId, false /* insistent */, false /* once */,
            true /* noisy */, false /* buzzy*/, false /* lights */);
    }

    private NotificationRecord getBeepyOnceNotification() {
        return getNotificationRecord(mId, false /* insistent */, true /* once */,
            true /* noisy */, false /* buzzy*/, false /* lights */);
    }

    private NotificationRecord getQuietNotification() {
        return getNotificationRecord(mId, false /* insistent */, true /* once */,
            false /* noisy */, false /* buzzy*/, false /* lights */);
    }

    private NotificationRecord getQuietOtherNotification() {
        return getNotificationRecord(mOtherId, false /* insistent */, false /* once */,
            false /* noisy */, false /* buzzy*/, false /* lights */);
    }

    private NotificationRecord getQuietOnceNotification() {
        return getNotificationRecord(mId, false /* insistent */, true /* once */,
            false /* noisy */, false /* buzzy*/, false /* lights */);
    }

    private NotificationRecord getInsistentBeepyNotification() {
        return getNotificationRecord(mId, true /* insistent */, false /* once */,
            true /* noisy */, false /* buzzy*/, false /* lights */);
    }

    private NotificationRecord getInsistentBeepyOnceNotification() {
        return getNotificationRecord(mId, true /* insistent */, true /* once */,
            true /* noisy */, false /* buzzy*/, false /* lights */);
    }

    private NotificationRecord getInsistentBeepyLeanbackNotification() {
        return getLeanbackNotificationRecord(mId, true /* insistent */, false /* once */,
            true /* noisy */, false /* buzzy*/, false /* lights */);
    }

    private NotificationRecord getBuzzyNotification() {
        return getNotificationRecord(mId, false /* insistent */, false /* once */,
            false /* noisy */, true /* buzzy*/, false /* lights */);
    }

    private NotificationRecord getBuzzyOtherNotification() {
        return getNotificationRecord(mOtherId, false /* insistent */, false /* once */,
            false /* noisy */, true /* buzzy*/, false /* lights */);
    }

    private NotificationRecord getBuzzyOnceNotification() {
        return getNotificationRecord(mId, false /* insistent */, true /* once */,
            false /* noisy */, true /* buzzy*/, false /* lights */);
    }

    private NotificationRecord getInsistentBuzzyNotification() {
        return getNotificationRecord(mId, true /* insistent */, false /* once */,
            false /* noisy */, true /* buzzy*/, false /* lights */);
    }

    private NotificationRecord getBuzzyBeepyNotification() {
        return getNotificationRecord(mId, false /* insistent */, false /* once */,
            true /* noisy */, true /* buzzy*/, false /* lights */);
    }

    private NotificationRecord getBuzzyBeepyNotification(UserHandle userHandle) {
        return getNotificationRecord(mId, false /* insistent */, false /* once */,
                true /* noisy */, true /* buzzy*/, false /* lights */, userHandle);
    }

    private NotificationRecord getLightsNotification() {
        return getNotificationRecord(mId, false /* insistent */, false /* once */,
            false /* noisy */, false /* buzzy*/, true /* lights */);
    }

    private NotificationRecord getLightsOnceNotification() {
        return getNotificationRecord(mId, false /* insistent */, true /* once */,
            false /* noisy */, false /* buzzy*/, true /* lights */);
    }

    private NotificationRecord getCallRecord(int id, NotificationChannel channel, boolean looping) {
        final Builder builder = new Builder(mContext)
            .setContentTitle("foo")
            .setSmallIcon(android.R.drawable.sym_def_app_icon)
            .setPriority(Notification.PRIORITY_HIGH);
        Notification n = builder.build();
        if (looping) {
            n.flags |= Notification.FLAG_INSISTENT;
        }
        StatusBarNotification sbn = new StatusBarNotification(mPkg, mPkg, id, mTag, mUid,
            mPid, n, mUser, null, System.currentTimeMillis());
        NotificationRecord r = new NotificationRecord(mContext, sbn, channel);
        mService.addNotification(r);

        return r;
    }

    private NotificationRecord getNotificationRecord(int id, boolean insistent, boolean once,
        boolean noisy, boolean buzzy, boolean lights) {
        return getNotificationRecord(id, insistent, once, noisy, buzzy, lights, buzzy, noisy,
            lights, null, Notification.GROUP_ALERT_ALL, false, mUser);
    }

    private NotificationRecord getNotificationRecord(int id, boolean insistent, boolean once,
            boolean noisy, boolean buzzy, boolean lights, UserHandle userHandle) {
        return getNotificationRecord(id, insistent, once, noisy, buzzy, lights, buzzy, noisy,
                lights, null, Notification.GROUP_ALERT_ALL, false, userHandle);
    }

    private NotificationRecord getLeanbackNotificationRecord(int id, boolean insistent,
        boolean once,
        boolean noisy, boolean buzzy, boolean lights) {
        return getNotificationRecord(id, insistent, once, noisy, buzzy, lights, true, true,
            true,
            null, Notification.GROUP_ALERT_ALL, true, mUser);
    }

    private NotificationRecord getBeepyNotificationRecord(String groupKey, int groupAlertBehavior) {
        return getNotificationRecord(mId, false, false, true, false, false, true, true, true,
            groupKey, groupAlertBehavior, false, mUser);
    }

    private NotificationRecord getLightsNotificationRecord(String groupKey,
        int groupAlertBehavior) {
        return getNotificationRecord(mId, false, false, false, false, true /*lights*/, true,
            true, true, groupKey, groupAlertBehavior, false, mUser);
    }

    private NotificationRecord getNotificationRecord(int id,
            boolean insistent, boolean once,
            boolean noisy, boolean buzzy, boolean lights, boolean defaultVibration,
            boolean defaultSound, boolean defaultLights, String groupKey, int groupAlertBehavior,
            boolean isLeanback, UserHandle userHandle) {
        return getNotificationRecord(id, insistent, once, noisy, buzzy, lights, defaultVibration,
                defaultSound, defaultLights, groupKey, groupAlertBehavior, isLeanback, false,
                userHandle, mPkg);
    }

    private NotificationRecord getNotificationRecord(int id,
            boolean insistent, boolean once,
            boolean noisy, boolean buzzy, boolean lights, boolean defaultVibration,
            boolean defaultSound, boolean defaultLights, String groupKey, int groupAlertBehavior,
            boolean isLeanback, UserHandle userHandle, String packageName) {
        return getNotificationRecord(id, insistent, once, noisy, buzzy, lights, defaultVibration,
                defaultSound, defaultLights, groupKey, groupAlertBehavior, isLeanback, false,
                userHandle, packageName);
    }

    private NotificationRecord getNotificationRecord(int id,
            boolean insistent, boolean once,
            boolean noisy, boolean buzzy, boolean lights, boolean defaultVibration,
            boolean defaultSound, boolean defaultLights, String groupKey, int groupAlertBehavior,
            boolean isLeanback, boolean isConversation, UserHandle userHandle, String packageName) {

        final Builder builder = new Builder(mContext)
            .setContentTitle("foo")
            .setSmallIcon(android.R.drawable.sym_def_app_icon)
            .setPriority(Notification.PRIORITY_HIGH)
            .setOnlyAlertOnce(once);

        if (isConversation) {
            builder.setStyle(new Notification.MessagingStyle("test user"));
        }

        int defaults = 0;
        if (noisy) {
            if (defaultSound) {
                defaults |= Notification.DEFAULT_SOUND;
                mChannel.setSound(Settings.System.DEFAULT_NOTIFICATION_URI,
                    Notification.AUDIO_ATTRIBUTES_DEFAULT);
            } else {
                builder.setSound(CUSTOM_SOUND);
                mChannel.setSound(CUSTOM_SOUND, CUSTOM_ATTRIBUTES);
            }
        } else {
            mChannel.setSound(null, null);
        }
        if (buzzy) {
            if (defaultVibration) {
                defaults |= Notification.DEFAULT_VIBRATE;
            } else {
                builder.setVibrate(CUSTOM_VIBRATION);
                mChannel.setVibrationPattern(CUSTOM_VIBRATION);
            }
            mChannel.enableVibration(true);
        } else {
            mChannel.setVibrationPattern(null);
            mChannel.enableVibration(false);
        }

        if (lights) {
            if (defaultLights) {
                defaults |= Notification.DEFAULT_LIGHTS;
            } else {
                builder.setLights(CUSTOM_LIGHT_COLOR, CUSTOM_LIGHT_ON, CUSTOM_LIGHT_OFF);
            }
            mChannel.enableLights(true);
        } else {
            mChannel.enableLights(false);
        }
        builder.setDefaults(defaults);

        builder.setGroup(groupKey);
        builder.setGroupAlertBehavior(groupAlertBehavior);

        Notification n = builder.build();
        if (insistent) {
            n.flags |= Notification.FLAG_INSISTENT;
        }

        when(mPackageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK))
            .thenReturn(isLeanback);

        StatusBarNotification sbn = new StatusBarNotification(packageName, packageName, id, mTag,
                mUid, mPid, n, userHandle, null, System.currentTimeMillis());
        NotificationRecord r = new NotificationRecord(mContext, sbn, mChannel);
        mService.addNotification(r);
        return r;
    }

    private NotificationRecord getConversationSummaryNotificationRecord(int id,
            UserHandle userHandle, String packageName, String shortcutId) {
        mChannel.setConversationId("parent", "child");
        NotificationRecord r = getNotificationRecord(id, false, false, false, false, false,
                false, false, false, "groupKey", GROUP_ALERT_SUMMARY,
                false, false, userHandle, packageName);
        r.getNotification().flags |= FLAG_GROUP_SUMMARY;
        ShortcutInfo.Builder sb = new ShortcutInfo.Builder(mContext);
        r.setShortcutInfo(sb.setId(shortcutId).build());
        r.setHasSentValidMsg(true);
        return r;
    }

    private NotificationRecord getConversationNotificationRecord(int id,
            boolean insistent, boolean once,
            boolean noisy, boolean buzzy, boolean lights, boolean defaultVibration,
            boolean defaultSound, boolean defaultLights, String groupKey, int groupAlertBehavior,
            boolean isLeanback, UserHandle userHandle, String packageName, String shortcutId) {
        NotificationRecord r = getNotificationRecord(id, insistent, once, noisy, buzzy, lights,
                defaultVibration, defaultSound, defaultLights, groupKey, groupAlertBehavior,
                isLeanback, true, userHandle, packageName);
        ShortcutInfo.Builder sb = new ShortcutInfo.Builder(mContext);
        r.setShortcutInfo(sb.setId(shortcutId).build());
        return r;
    }

    private NotificationRecord getAutogroupSummaryNotificationRecord(int id, String groupKey,
            int groupAlertBehavior, UserHandle userHandle, String packageName) {
        final Builder builder = new Builder(mContext)
                .setContentTitle("foo")
                .setSmallIcon(android.R.drawable.sym_def_app_icon)
                .setPriority(Notification.PRIORITY_HIGH)
                .setFlag(FLAG_GROUP_SUMMARY | FLAG_AUTOGROUP_SUMMARY, true);

        int defaults = 0;
        defaults |= Notification.DEFAULT_SOUND;
        mChannel.setSound(Settings.System.DEFAULT_NOTIFICATION_URI,
                Notification.AUDIO_ATTRIBUTES_DEFAULT);

        builder.setDefaults(defaults);
        builder.setGroup(groupKey);
        builder.setGroupAlertBehavior(groupAlertBehavior);
        Notification n = builder.build();

        when(mPackageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)).thenReturn(false);

        StatusBarNotification sbn = new StatusBarNotification(packageName, packageName, id, mTag,
                mUid, mPid, n, userHandle, null, System.currentTimeMillis());
        NotificationRecord r = new NotificationRecord(mContext, sbn, mChannel);
        mService.addNotification(r);
        return r;
    }

    //
    // Convenience functions for interacting with mocks
    //

    private void verifyNeverBeep() throws RemoteException {
        verify(mRingtonePlayer, never()).playAsync(any(), any(), anyBoolean(), any(), anyFloat());
    }

    private void verifyBeepUnlooped() throws RemoteException  {
        verify(mRingtonePlayer, times(1)).playAsync(any(), any(), eq(false), any(),
                eq(DEFAULT_VOLUME));
    }

    private void verifyBeepUnloopedPolite() throws RemoteException  {
        verify(mRingtonePlayer, times(1)).playAsync(any(), any(), eq(false), any(),
                eq(POLITE_VOLUME));
    }

    private void verifyBeepLooped() throws RemoteException  {
        verify(mRingtonePlayer, times(1)).playAsync(any(), any(), eq(true), any(),
                eq(DEFAULT_VOLUME));
    }

    private void verifyBeep(int times)  throws RemoteException  {
        ArgumentCaptor<Float> captor = ArgumentCaptor.forClass(Float.class);
        verify(mRingtonePlayer, times(times)).playAsync(any(), any(), anyBoolean(), any(),
                captor.capture());
        assertThat(captor.getValue() > 0f).isTrue();
    }

    private void verifyBeepVolume(float volume)  throws RemoteException  {
        verify(mRingtonePlayer, times(1)).playAsync(any(), any(), anyBoolean(), any(), eq(volume));
    }

    private void verifyNeverStopAudio() throws RemoteException {
        verify(mRingtonePlayer, never()).stopAsync();
    }

    private void verifyStopAudio() throws RemoteException {
        verify(mRingtonePlayer, times(1)).stopAsync();
    }

    private void verifyNeverVibrate() {
        verify(mVibrator, never()).vibrate(anyInt(), anyString(), any(), anyString(),
            any(VibrationAttributes.class));
    }

    private void verifyVibrate() {
        verifyVibrate(/* times= */ 1);
    }

    private void verifyVibrate(int times) {
        verifyVibrate(mVibrateOnceMatcher, times(times));
    }

    private void verifyVibrateLooped() {
        verifyVibrate(mVibrateLoopMatcher, times(1));
    }

    private void verifyDelayedVibrateLooped() {
        verifyVibrate(mVibrateLoopMatcher, timeout(MAX_VIBRATION_DELAY).times(1));
    }

    private void verifyDelayedVibrate(VibrationEffect effect) {
        verifyVibrate(argument -> Objects.equals(effect, argument),
            timeout(MAX_VIBRATION_DELAY).times(1));
    }

    private void verifyDelayedNeverVibrate() {
        verify(mVibrator, after(MAX_VIBRATION_DELAY).never()).vibrate(anyInt(), anyString(), any(),
            anyString(), any(VibrationAttributes.class));
    }

    private void verifyVibrate(ArgumentMatcher<VibrationEffect> effectMatcher,
        VerificationMode verification) {
        ArgumentCaptor<VibrationAttributes> captor =
            ArgumentCaptor.forClass(VibrationAttributes.class);
        verify(mVibrator, verification).vibrate(eq(Process.SYSTEM_UID),
            eq(PackageManagerService.PLATFORM_PACKAGE_NAME), argThat(effectMatcher),
            anyString(), captor.capture());
        assertEquals(0, (captor.getValue().getFlags()
            & VibrationAttributes.FLAG_BYPASS_INTERRUPTION_POLICY));
    }

    private void verifyStopVibrate() {
        int alarmClassUsageFilter =
            VibrationAttributes.USAGE_CLASS_ALARM | ~VibrationAttributes.USAGE_CLASS_MASK;
        verify(mVibrator, times(1)).cancel(eq(alarmClassUsageFilter));
    }

    private void verifyNeverStopVibrate() {
        verify(mVibrator, never()).cancel();
        verify(mVibrator, never()).cancel(anyInt());
    }

    private void verifyNeverLights() {
        verify(mLight, never()).setFlashing(anyInt(), anyInt(), anyInt(), anyInt());
    }

    private void verifyLights() {
        verify(mLight, times(1)).setFlashing(anyInt(), anyInt(), anyInt(), anyInt());
    }

    //
    // Tests
    //

    @Test
    public void testLights() throws Exception {
        NotificationRecord r = getLightsNotification();
        r.setSystemImportance(NotificationManager.IMPORTANCE_DEFAULT);

        int result = mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        assertThat(result & (ALERT_BUZZ | ALERT_BEEP | ALERT_BLINK)).isEqualTo(ALERT_BLINK);
        verifyLights();
        assertTrue(r.isInterruptive());
        assertEquals(-1, r.getLastAudiblyAlertedMs());
        ExtendedMockito.verify(() -> EventLogTags.writeNotificationAlert(
                eq(r.getKey()), anyInt(), anyInt(), /* blink= */ eq(1), anyInt(), anyInt(),
                eq(NotificationAttentionHelper.LIGHT_REASON_OK), anyInt()));
    }

    @Test
    public void testBeep() throws Exception {
        NotificationRecord r = getBeepyNotification();

        int result = mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        assertThat(result & (ALERT_BUZZ | ALERT_BEEP | ALERT_BLINK)).isEqualTo(ALERT_BEEP);
        verifyBeepUnlooped();
        verifyNeverVibrate();
        verifyAccessibilityEvent(1);
        assertTrue(r.isInterruptive());
        assertNotEquals(-1, r.getLastAudiblyAlertedMs());
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_STATUS_BAR_AGENT_ICON)
    public void testAgentTaskMuteVisualAlerts_mutesAttention() throws Exception {
        NotificationRecord r = getBuzzyNotification();
        NotificationAttentionHelper.Signals signals = new NotificationAttentionHelper.Signals(
                true, // isCurrentProfile
                0,    // listenerHints
                Notification.FLAG_AGENT_TASK_INTERACTION_HIDE_VISUAL_ALERTS // agentInteractionFlags
        );

        int result = mAttentionHelper.buzzBeepBlinkLocked(r, signals);

        // Verify it is muted
        assertThat(result & (ALERT_BUZZ | ALERT_BEEP | ALERT_BLINK)).isEqualTo(0);
        verifyNeverVibrate();
        verifyNeverBeep();
    }

    @Test
    public void testMuteAccessibilityWhenInLockTaskMode() throws Exception {
        when(mActivityTaskManager.isInLockTaskMode()).thenReturn(true);
        NotificationRecord r = getBeepyNotification();

        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        verifyBeepUnlooped();
        verifyAccessibilityEvent(0);
    }

    @Test
    public void testMuteWhenUnprovisioned() throws Exception {
        Settings.Global.putInt(mContext.getContentResolver(),
                Settings.Global.DEVICE_PROVISIONED, 0);
        initAttentionHelper();

        NotificationRecord r = getBeepyNotification();

        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        verifyNeverBeep();
        verifyAccessibilityEvent(0);
    }

    @Test
    public void testLockedPrivateA11yRedaction() throws Exception {
        NotificationRecord r = getBeepyNotification();
        r.setPackageVisibilityOverride(NotificationManager.VISIBILITY_NO_OVERRIDE);
        r.getNotification().visibility = Notification.VISIBILITY_PRIVATE;
        when(mKeyguardManager.isDeviceLocked(anyInt())).thenReturn(true);
        when(mAccessibilityManager.isEnabled()).thenReturn(true);

        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        ArgumentCaptor<AccessibilityEvent> eventCaptor =
            ArgumentCaptor.forClass(AccessibilityEvent.class);

        verify(mAccessibilityManager, times(1)).sendAccessibilityEvent(eventCaptor.capture());

        AccessibilityEvent event = eventCaptor.getValue();
        assertEquals(r.getNotification().publicVersion, event.getParcelableData());
    }

    @Test
    public void testLockedOverridePrivateA11yRedaction() throws Exception {
        NotificationRecord r = getBeepyNotification();
        r.setPackageVisibilityOverride(Notification.VISIBILITY_PRIVATE);
        r.getNotification().visibility = Notification.VISIBILITY_PUBLIC;
        when(mKeyguardManager.isDeviceLocked(anyInt())).thenReturn(true);
        when(mAccessibilityManager.isEnabled()).thenReturn(true);

        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        ArgumentCaptor<AccessibilityEvent> eventCaptor =
                ArgumentCaptor.forClass(AccessibilityEvent.class);

        verify(mAccessibilityManager, times(1)).sendAccessibilityEvent(eventCaptor.capture());

        AccessibilityEvent event = eventCaptor.getValue();
        assertEquals(r.getNotification().publicVersion, event.getParcelableData());
    }

    @Test
    public void testLockedPublicA11yNoRedaction() throws Exception {
        NotificationRecord r = getBeepyNotification();
        r.setPackageVisibilityOverride(NotificationManager.VISIBILITY_NO_OVERRIDE);
        r.getNotification().visibility = Notification.VISIBILITY_PUBLIC;
        when(mKeyguardManager.isDeviceLocked(anyInt())).thenReturn(true);
        when(mAccessibilityManager.isEnabled()).thenReturn(true);

        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        ArgumentCaptor<AccessibilityEvent> eventCaptor =
            ArgumentCaptor.forClass(AccessibilityEvent.class);

        verify(mAccessibilityManager, times(1)).sendAccessibilityEvent(eventCaptor.capture());

        AccessibilityEvent event = eventCaptor.getValue();
        assertEquals(r.getNotification(), event.getParcelableData());
    }

    @Test
    public void testUnlockedPrivateA11yNoRedaction() throws Exception {
        NotificationRecord r = getBeepyNotification();
        r.setPackageVisibilityOverride(NotificationManager.VISIBILITY_NO_OVERRIDE);
        r.getNotification().visibility = Notification.VISIBILITY_PRIVATE;
        when(mKeyguardManager.isDeviceLocked(anyInt())).thenReturn(false);
        when(mAccessibilityManager.isEnabled()).thenReturn(true);

        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        ArgumentCaptor<AccessibilityEvent> eventCaptor =
            ArgumentCaptor.forClass(AccessibilityEvent.class);

        verify(mAccessibilityManager, times(1)).sendAccessibilityEvent(eventCaptor.capture());

        AccessibilityEvent event = eventCaptor.getValue();
        assertEquals(r.getNotification(), event.getParcelableData());
    }

    @Test
    public void testBeepInsistently() throws Exception {
        NotificationRecord r = getInsistentBeepyNotification();

        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        verifyBeepLooped();
        assertTrue(r.isInterruptive());
        assertNotEquals(-1, r.getLastAudiblyAlertedMs());
    }

    @Test
    public void testNoLeanbackBeep() throws Exception {
        NotificationRecord r = getInsistentBeepyLeanbackNotification();

        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        verifyNeverBeep();
        assertFalse(r.isInterruptive());
        assertEquals(-1, r.getLastAudiblyAlertedMs());
    }

    @Test
    public void testNoBeepForAutomotiveIfEffectsDisabled() throws Exception {
        mAttentionHelper.setIsAutomotive(true);
        mAttentionHelper.setNotificationEffectsEnabledForAutomotive(false);

        NotificationRecord r = getBeepyNotification();
        r.setSystemImportance(NotificationManager.IMPORTANCE_HIGH);

        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        verifyNeverBeep();
        assertFalse(r.isInterruptive());
    }

    @Test
    public void testNoBeepForImportanceDefaultInAutomotiveIfEffectsEnabled() throws Exception {
        mAttentionHelper.setIsAutomotive(true);
        mAttentionHelper.setNotificationEffectsEnabledForAutomotive(true);

        NotificationRecord r = getBeepyNotification();
        r.setSystemImportance(NotificationManager.IMPORTANCE_DEFAULT);

        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        verifyNeverBeep();
        assertFalse(r.isInterruptive());
    }

    @Test
    public void testBeepForImportanceHighInAutomotiveIfEffectsEnabled() throws Exception {
        mAttentionHelper.setIsAutomotive(true);
        mAttentionHelper.setNotificationEffectsEnabledForAutomotive(true);

        NotificationRecord r = getBeepyNotification();
        r.setSystemImportance(NotificationManager.IMPORTANCE_HIGH);

        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        verifyBeepUnlooped();
        assertTrue(r.isInterruptive());
    }

    @Test
    public void testNoInterruptionForMin() throws Exception {
        NotificationRecord r = getBeepyNotification();
        r.setSystemImportance(NotificationManager.IMPORTANCE_MIN);

        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        verifyNeverBeep();
        verifyNeverVibrate();
        assertFalse(r.isInterruptive());
        assertEquals(-1, r.getLastAudiblyAlertedMs());
    }

    @Test
    public void testNoInterruptionForIntercepted() throws Exception {
        NotificationRecord r = getBeepyNotification();
        r.setIntercepted(true);

        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        verifyNeverBeep();
        verifyNeverVibrate();
        assertFalse(r.isInterruptive());
        assertEquals(-1, r.getLastAudiblyAlertedMs());
    }

    @Test
    public void testBeepTwice() throws Exception {
        NotificationRecord r = getBeepyNotification();

        // set up internal state
        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        Mockito.reset(mRingtonePlayer);

        // update should beep
        r.isUpdate = true;
        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        verifyBeepUnloopedPolite();
        verifyAccessibilityEvent(2);
        assertTrue(r.isInterruptive());
        assertNotEquals(-1, r.getLastAudiblyAlertedMs());
    }

    @Test
    public void testHonorAlertOnlyOnceForBeep() throws Exception {
        NotificationRecord r = getBeepyNotification();
        NotificationRecord s = getBeepyOnceNotification();
        s.isUpdate = true;

        // set up internal state
        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        Mockito.reset(mRingtonePlayer);

        // update should not beep
        mAttentionHelper.buzzBeepBlinkLocked(s, DEFAULT_SIGNALS);
        verifyNeverBeep();
        verifyAccessibilityEvent(1);
    }

    @Test
    public void testNoisyUpdateDoesNotCancelAudio() throws Exception {
        NotificationRecord r = getBeepyNotification();

        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        r.isUpdate = true;
        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        verifyNeverStopAudio();
        assertTrue(r.isInterruptive());
        assertNotEquals(-1, r.getLastAudiblyAlertedMs());
    }

    @Test
    public void testNoisyOnceUpdateDoesNotCancelAudio() throws Exception {
        NotificationRecord r = getBeepyNotification();
        NotificationRecord s = getBeepyOnceNotification();
        s.isUpdate = true;

        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        mAttentionHelper.buzzBeepBlinkLocked(s, DEFAULT_SIGNALS);

        verifyNeverStopAudio();
        assertTrue(r.isInterruptive());
        assertNotEquals(-1, r.getLastAudiblyAlertedMs());
        assertFalse(s.isInterruptive());
        assertEquals(-1, s.getLastAudiblyAlertedMs());
    }

    /**
     * Tests the case where the user re-posts a {@link Notification} with looping sound where
     * {@link Notification.Builder#setOnlyAlertOnce(true)} has been called.  This should silence
     * the sound associated with the notification.
     * @throws Exception
     */
    @Test
    public void testNoisyOnceUpdateDoesCancelAudio() throws Exception {
        NotificationRecord r = getInsistentBeepyNotification();
        NotificationRecord s = getInsistentBeepyOnceNotification();
        s.isUpdate = true;

        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        mAttentionHelper.buzzBeepBlinkLocked(s, DEFAULT_SIGNALS);

        verifyStopAudio();
    }

    @Test
    public void testQuietUpdateDoesNotCancelAudioFromOther() throws Exception {
        NotificationRecord r = getBeepyNotification();
        NotificationRecord s = getQuietNotification();
        s.isUpdate = true;
        NotificationRecord other = getNoisyOtherNotification();

        // set up internal state
        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        mAttentionHelper.buzzBeepBlinkLocked(other, DEFAULT_SIGNALS); // this takes the audio stream
        Mockito.reset(mRingtonePlayer);

        // should not stop noise, since we no longer own it
        mAttentionHelper.buzzBeepBlinkLocked(s, DEFAULT_SIGNALS); // this no longer owns the stream
        verifyNeverStopAudio();
        assertTrue(other.isInterruptive());
        assertNotEquals(-1, other.getLastAudiblyAlertedMs());
    }

    @Test
    public void testQuietInterloperDoesNotCancelAudio() throws Exception {
        NotificationRecord r = getBeepyNotification();
        NotificationRecord other = getQuietOtherNotification();

        // set up internal state
        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        Mockito.reset(mRingtonePlayer);

        // should not stop noise, since it does not own it
        mAttentionHelper.buzzBeepBlinkLocked(other, DEFAULT_SIGNALS);
        verifyNeverStopAudio();
    }

    @Test
    public void testQuietUpdateCancelsAudio() throws Exception {
        NotificationRecord r = getBeepyNotification();
        NotificationRecord s = getQuietNotification();
        s.isUpdate = true;

        // set up internal state
        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        assertTrue(r.isInterruptive());
        assertNotEquals(-1, r.getLastAudiblyAlertedMs());
        Mockito.reset(mRingtonePlayer);

        // quiet update should stop making noise
        mAttentionHelper.buzzBeepBlinkLocked(s, DEFAULT_SIGNALS);
        verifyStopAudio();
        assertFalse(s.isInterruptive());
        assertEquals(-1, s.getLastAudiblyAlertedMs());
    }

    @Test
    public void testQuietOnceUpdateCancelsAudio() throws Exception {
        NotificationRecord r = getBeepyNotification();
        NotificationRecord s = getQuietOnceNotification();
        s.isUpdate = true;

        // set up internal state
        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        assertTrue(r.isInterruptive());
        assertNotEquals(-1, r.getLastAudiblyAlertedMs());
        Mockito.reset(mRingtonePlayer);

        // stop making noise - this is a weird corner case, but quiet should override once
        mAttentionHelper.buzzBeepBlinkLocked(s, DEFAULT_SIGNALS);
        verifyStopAudio();
        assertFalse(s.isInterruptive());
        assertEquals(-1, s.getLastAudiblyAlertedMs());
    }

    @Test
    public void testInCallNotification() throws Exception {
        NotificationRecord r = getBeepyNotification();

        mAttentionHelper = spy(mAttentionHelper);

        // set up internal state
        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        Mockito.reset(mRingtonePlayer);

        mAttentionHelper.setInCallStateOffHook(true);
        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        verify(mAttentionHelper, times(1)).playInCallNotification();
        verifyNeverBeep(); // doesn't play normal beep
        assertTrue(r.isInterruptive());
        assertNotEquals(-1, r.getLastAudiblyAlertedMs());
    }

    @Test
    public void testNoDemoteSoundToVibrateIfVibrateGiven() throws Exception {
        NotificationRecord r = getBuzzyBeepyNotification();
        assertTrue(r.getSound() != null);

        // the phone is quiet
        when(mAudioManager.getRingerModeInternal()).thenReturn(AudioManager.RINGER_MODE_VIBRATE);
        when(mAudioManager.getStreamVolume(anyInt())).thenReturn(0);
        when(mAudioManager.shouldNotificationSoundPlay(any(AudioAttributes.class)))
                .thenReturn(false);

        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        verifyDelayedVibrate(r.getVibration());
        assertTrue(r.isInterruptive());
        assertNotEquals(-1, r.getLastAudiblyAlertedMs());
    }

    @Test
    public void testNoDemoteSoundToVibrateIfNonNotificationStream() throws Exception {
        NotificationRecord r = getBeepyNotification();
        assertTrue(r.getSound() != null);
        assertNull(r.getVibration());

        // the phone is quiet
        when(mAudioManager.getRingerModeInternal()).thenReturn(AudioManager.RINGER_MODE_VIBRATE);
        when(mAudioManager.getStreamVolume(anyInt())).thenReturn(1);
        // all streams at 1 means no muting from audio framework
        when(mAudioManager.shouldNotificationSoundPlay(any())).thenReturn(true);

        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        verifyNeverVibrate();
        verifyBeepUnlooped();
        assertTrue(r.isInterruptive());
        assertNotEquals(-1, r.getLastAudiblyAlertedMs());
    }

    @Test
    public void testDemoteSoundToVibrate() throws Exception {
        NotificationRecord r = getBeepyNotification();
        assertTrue(r.getSound() != null);
        assertNull(r.getVibration());

        // the phone is quiet
        when(mAudioManager.getRingerModeInternal()).thenReturn(AudioManager.RINGER_MODE_VIBRATE);
        when(mAudioManager.getStreamVolume(anyInt())).thenReturn(0);
        when(mAudioManager.shouldNotificationSoundPlay(any())).thenReturn(false);

        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        verifyDelayedVibrate(
            mAttentionHelper.getVibratorHelper().createFallbackVibration(
                /* insistent= */ false));
        verify(mRingtonePlayer, never()).playAsync(any(), any(), anyBoolean(),
            any(), anyFloat());
        assertTrue(r.isInterruptive());
        assertNotEquals(-1, r.getLastAudiblyAlertedMs());
    }

    @Test
    public void testDemoteInsistentSoundToVibrate() throws Exception {
        NotificationRecord r = getInsistentBeepyNotification();
        assertTrue(r.getSound() != null);
        assertNull(r.getVibration());

        // the phone is quiet
        when(mAudioManager.getStreamVolume(anyInt())).thenReturn(0);
        when(mAudioManager.getRingerModeInternal()).thenReturn(AudioManager.RINGER_MODE_VIBRATE);
        when(mAudioManager.shouldNotificationSoundPlay(any())).thenReturn(false);

        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        verifyDelayedVibrateLooped();
        assertTrue(r.isInterruptive());
        assertNotEquals(-1, r.getLastAudiblyAlertedMs());
    }

    @Test
    public void testVibrate() throws Exception {
        NotificationRecord r = getBuzzyNotification();

        int result = mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        assertThat(result & (ALERT_BUZZ | ALERT_BEEP | ALERT_BLINK)).isEqualTo(ALERT_BUZZ);
        verifyNeverBeep();
        verifyVibrate();
        assertTrue(r.isInterruptive());
        assertNotEquals(-1, r.getLastAudiblyAlertedMs());
    }

    @Test
    public void testInsistentVibrate() {
        NotificationRecord r = getInsistentBuzzyNotification();

        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        verifyVibrateLooped();
        assertTrue(r.isInterruptive());
        assertNotEquals(-1, r.getLastAudiblyAlertedMs());
    }

    @Test
    public void testVibrateTwice() {
        NotificationRecord r = getBuzzyNotification();

        // set up internal state
        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        Mockito.reset(mVibrator);

        // update should vibrate
        r.isUpdate = true;
        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        verifyVibrate();
        assertTrue(r.isInterruptive());
        assertNotEquals(-1, r.getLastAudiblyAlertedMs());
    }

    @Test
    public void testPostSilently() throws Exception {
        NotificationRecord r = getBuzzyNotification();
        r.setPostSilently(true);

        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        verifyNeverBeep();
        assertFalse(r.isInterruptive());
        assertEquals(-1, r.getLastAudiblyAlertedMs());
    }

    @Test
    public void testGroupAlertSummarySilenceChild() throws Exception {
        NotificationRecord child = getBeepyNotificationRecord("a", GROUP_ALERT_SUMMARY);

        mAttentionHelper.buzzBeepBlinkLocked(child, DEFAULT_SIGNALS);

        verifyNeverBeep();
        assertFalse(child.isInterruptive());
        assertEquals(-1, child.getLastAudiblyAlertedMs());
    }

    @Test
    public void testGroupAlertSummaryNoSilenceSummary() throws Exception {
        NotificationRecord summary = getBeepyNotificationRecord("a", GROUP_ALERT_SUMMARY);
        summary.getNotification().flags |= Notification.FLAG_GROUP_SUMMARY;

        mAttentionHelper.buzzBeepBlinkLocked(summary, DEFAULT_SIGNALS);

        verifyBeepUnlooped();
        // summaries are never interruptive for notification counts
        assertFalse(summary.isInterruptive());
        assertNotEquals(-1, summary.getLastAudiblyAlertedMs());
    }

    @Test
    public void testGroupAlertSummaryNoSilenceNonGroupChild() throws Exception {
        NotificationRecord nonGroup = getBeepyNotificationRecord(null, GROUP_ALERT_SUMMARY);

        mAttentionHelper.buzzBeepBlinkLocked(nonGroup, DEFAULT_SIGNALS);

        verifyBeepUnlooped();
        assertTrue(nonGroup.isInterruptive());
        assertNotEquals(-1, nonGroup.getLastAudiblyAlertedMs());
    }

    @Test
    public void testGroupAlertChildSilenceSummary() throws Exception {
        NotificationRecord summary = getBeepyNotificationRecord("a", GROUP_ALERT_CHILDREN);
        summary.getNotification().flags |= Notification.FLAG_GROUP_SUMMARY;

        mAttentionHelper.buzzBeepBlinkLocked(summary, DEFAULT_SIGNALS);

        verifyNeverBeep();
        assertFalse(summary.isInterruptive());
        assertEquals(-1, summary.getLastAudiblyAlertedMs());
    }

    @Test
    public void testGroupAlertChildNoSilenceChild() throws Exception {
        NotificationRecord child = getBeepyNotificationRecord("a", GROUP_ALERT_CHILDREN);

        mAttentionHelper.buzzBeepBlinkLocked(child, DEFAULT_SIGNALS);

        verifyBeepUnlooped();
        assertTrue(child.isInterruptive());
        assertNotEquals(-1, child.getLastAudiblyAlertedMs());
    }

    @Test
    public void testGroupAlertChildNoSilenceNonGroupSummary() throws Exception {
        NotificationRecord nonGroup = getBeepyNotificationRecord(null, GROUP_ALERT_CHILDREN);

        mAttentionHelper.buzzBeepBlinkLocked(nonGroup, DEFAULT_SIGNALS);

        verifyBeepUnlooped();
        assertTrue(nonGroup.isInterruptive());
        assertNotEquals(-1, nonGroup.getLastAudiblyAlertedMs());
    }

    @Test
    public void testGroupAlertAllNoSilenceGroup() throws Exception {
        NotificationRecord group = getBeepyNotificationRecord("a", GROUP_ALERT_ALL);

        mAttentionHelper.buzzBeepBlinkLocked(group, DEFAULT_SIGNALS);

        verifyBeepUnlooped();
        assertTrue(group.isInterruptive());
        assertNotEquals(-1, group.getLastAudiblyAlertedMs());
    }

    @Test
    @EnableFlags(android.service.notification.Flags.FLAG_NOTIFICATION_SILENT_FLAG)
    public void testSilentNotification_flagSilent() throws Exception {
        final Notification n = new Builder(mContext, "test")
                .setSmallIcon(android.R.drawable.sym_def_app_icon)
                .setSilent(true)
                .build();
        StatusBarNotification sbn = new StatusBarNotification(mPkg, mPkg, 0, mTag, mUid,
                mPid, n, mUser, null, System.currentTimeMillis());
        NotificationRecord r = new NotificationRecord(mContext, sbn,
                new NotificationChannel("test", "test", IMPORTANCE_HIGH));

        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        verifyNeverBeep();
        assertFalse(r.isInterruptive());
        assertEquals(-1, r.getLastAudiblyAlertedMs());
        assertThat(mAttentionHelper.shouldMuteNotificationLocked(r, DEFAULT_SIGNALS,
                true)).isEqualTo(MUTE_REASON_FLAG_SILENT);
    }

    @Test
    @DisableFlags(android.service.notification.Flags.FLAG_NOTIFICATION_SILENT_FLAG)
    public void testSilentNotification_groupKeySilent() throws Exception {
        final Notification n = new Builder(mContext, "test")
                .setSmallIcon(android.R.drawable.sym_def_app_icon)
                .setSilent(true)
                .build();
        StatusBarNotification sbn = new StatusBarNotification(mPkg, mPkg, 0, mTag, mUid,
                mPid, n, mUser, null, System.currentTimeMillis());
        NotificationRecord r = new NotificationRecord(mContext, sbn,
                new NotificationChannel("test", "test", IMPORTANCE_HIGH));

        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        verifyNeverBeep();
        assertFalse(r.isInterruptive());
        assertEquals(-1, r.getLastAudiblyAlertedMs());
        assertThat(mAttentionHelper.shouldMuteNotificationLocked(r, DEFAULT_SIGNALS,
                true)).isEqualTo(MUTE_REASON_GROUP_ALERT);
    }

    @Test
    public void testHonorAlertOnlyOnceForBuzz() throws Exception {
        NotificationRecord r = getBuzzyNotification();
        NotificationRecord s = getBuzzyOnceNotification();
        s.isUpdate = true;

        // set up internal state
        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        Mockito.reset(mVibrator);
        assertTrue(r.isInterruptive());
        assertNotEquals(-1, r.getLastAudiblyAlertedMs());

        // update should not beep
        mAttentionHelper.buzzBeepBlinkLocked(s, DEFAULT_SIGNALS);
        verifyNeverVibrate();
        assertFalse(s.isInterruptive());
        assertEquals(-1, s.getLastAudiblyAlertedMs());
    }

    @Test
    public void testNoisyUpdateDoesNotCancelVibrate() throws Exception {
        NotificationRecord r = getBuzzyNotification();

        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        r.isUpdate = true;
        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        verifyNeverStopVibrate();
        assertTrue(r.isInterruptive());
        assertNotEquals(-1, r.getLastAudiblyAlertedMs());
    }

    @Test
    public void testNoisyOnceUpdateDoesNotCancelVibrate() throws Exception {
        NotificationRecord r = getBuzzyNotification();
        NotificationRecord s = getBuzzyOnceNotification();
        s.isUpdate = true;

        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        mAttentionHelper.buzzBeepBlinkLocked(s, DEFAULT_SIGNALS);

        verifyNeverStopVibrate();
        assertTrue(r.isInterruptive());
        assertNotEquals(-1, r.getLastAudiblyAlertedMs());
        assertFalse(s.isInterruptive());
        assertEquals(-1, s.getLastAudiblyAlertedMs());
    }

    @Test
    public void testQuietUpdateDoesNotCancelVibrateFromOther() throws Exception {
        NotificationRecord r = getBuzzyNotification();
        NotificationRecord s = getQuietNotification();
        s.isUpdate = true;
        NotificationRecord other = getNoisyOtherNotification();

        // set up internal state
        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        // this takes the vibrate stream
        mAttentionHelper.buzzBeepBlinkLocked(other, DEFAULT_SIGNALS);
        Mockito.reset(mVibrator);

        // should not stop vibrate, since we no longer own it
        mAttentionHelper.buzzBeepBlinkLocked(s, DEFAULT_SIGNALS); // this no longer owns the stream
        verifyNeverStopVibrate();
        assertTrue(r.isInterruptive());
        assertNotEquals(-1, r.getLastAudiblyAlertedMs());
        assertTrue(other.isInterruptive());
        assertNotEquals(-1, other.getLastAudiblyAlertedMs());
        assertFalse(s.isInterruptive());
        assertEquals(-1, s.getLastAudiblyAlertedMs());
    }

    @Test
    public void testQuietInterloperDoesNotCancelVibrate() throws Exception {
        NotificationRecord r = getBuzzyNotification();
        NotificationRecord other = getQuietOtherNotification();

        // set up internal state
        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        Mockito.reset(mVibrator);

        // should not stop noise, since it does not own it
        mAttentionHelper.buzzBeepBlinkLocked(other, DEFAULT_SIGNALS);
        verifyNeverStopVibrate();
        assertFalse(other.isInterruptive());
        assertEquals(-1, other.getLastAudiblyAlertedMs());
    }

    @Test
    public void testQuietUpdateCancelsVibrate() {
        NotificationRecord r = getBuzzyNotification();
        NotificationRecord s = getQuietNotification();
        s.isUpdate = true;

        // set up internal state
        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        verifyVibrate();

        // quiet update should stop making noise
        mAttentionHelper.buzzBeepBlinkLocked(s, DEFAULT_SIGNALS);
        verifyStopVibrate();
        assertTrue(r.isInterruptive());
        assertNotEquals(-1, r.getLastAudiblyAlertedMs());
        assertFalse(s.isInterruptive());
        assertEquals(-1, s.getLastAudiblyAlertedMs());
    }

    @Test
    public void testQuietOnceUpdateCancelVibrate() throws Exception {
        NotificationRecord r = getBuzzyNotification();
        NotificationRecord s = getQuietOnceNotification();
        s.isUpdate = true;

        // set up internal state
        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        verifyVibrate();

        // stop making noise - this is a weird corner case, but quiet should override once
        mAttentionHelper.buzzBeepBlinkLocked(s, DEFAULT_SIGNALS);
        verifyStopVibrate();
        assertTrue(r.isInterruptive());
        assertNotEquals(-1, r.getLastAudiblyAlertedMs());
        assertFalse(s.isInterruptive());
        assertEquals(-1, s.getLastAudiblyAlertedMs());
    }

    @Test
    public void testQuietUpdateCancelsDemotedVibrate() throws Exception {
        NotificationRecord r = getBeepyNotification();
        NotificationRecord s = getQuietNotification();

        // the phone is quiet
        when(mAudioManager.getStreamVolume(anyInt())).thenReturn(0);
        when(mAudioManager.getRingerModeInternal()).thenReturn(AudioManager.RINGER_MODE_VIBRATE);
        when(mAudioManager.shouldNotificationSoundPlay(any())).thenReturn(false);

        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        verifyDelayedVibrate(mAttentionHelper.getVibratorHelper().createFallbackVibration(false));

        // quiet update should stop making noise
        mAttentionHelper.buzzBeepBlinkLocked(s, DEFAULT_SIGNALS);
        verifyStopVibrate();
        assertTrue(r.isInterruptive());
        assertNotEquals(-1, r.getLastAudiblyAlertedMs());
        assertFalse(s.isInterruptive());
        assertEquals(-1, s.getLastAudiblyAlertedMs());
    }

    @Test
    public void testEmptyUriSoundTreatedAsNoSound() throws Exception {
        NotificationChannel channel = new NotificationChannel("test", "test", IMPORTANCE_HIGH);
        channel.setSound(Uri.EMPTY, null);
        final Notification n = new Builder(mContext, "test")
            .setSmallIcon(android.R.drawable.sym_def_app_icon).build();

        StatusBarNotification sbn = new StatusBarNotification(mPkg, mPkg, 0, mTag, mUid,
            mPid, n, mUser, null, System.currentTimeMillis());
        NotificationRecord r = new NotificationRecord(mContext, sbn, channel);
        mService.addNotification(r);

        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        verifyNeverBeep();
        assertFalse(r.isInterruptive());
        assertEquals(-1, r.getLastAudiblyAlertedMs());
    }

    @Test
    public void testRepeatedSoundOverLimitMuted() throws Exception {
        when(mService.mUsageStats.isAlertRateLimited(any())).thenReturn(true);

        NotificationRecord r = getBeepyNotification();

        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        verifyNeverBeep();
        assertFalse(r.isInterruptive());
        assertEquals(-1, r.getLastAudiblyAlertedMs());
    }

    @Test
    public void testPostingSilentNotificationDoesNotAffectRateLimiting() throws Exception {
        NotificationRecord r = getQuietNotification();
        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        verify(mService.mUsageStats, never()).isAlertRateLimited(any());
    }

    @Test
    public void testPostingGroupSuppressedDoesNotAffectRateLimiting() throws Exception {
        NotificationRecord summary = getBeepyNotificationRecord("a", GROUP_ALERT_CHILDREN);
        summary.getNotification().flags |= Notification.FLAG_GROUP_SUMMARY;

        mAttentionHelper.buzzBeepBlinkLocked(summary, DEFAULT_SIGNALS);
        verify(mService.mUsageStats, never()).isAlertRateLimited(any());
    }

    @Test
    public void testGroupSuppressionFailureDoesNotAffectRateLimiting() {
        NotificationRecord summary = getBeepyNotificationRecord("a", GROUP_ALERT_SUMMARY);
        summary.getNotification().flags |= Notification.FLAG_GROUP_SUMMARY;

        mAttentionHelper.buzzBeepBlinkLocked(summary, DEFAULT_SIGNALS);
        verify(mService.mUsageStats, times(1)).isAlertRateLimited(any());
    }

    @Test
    public void testCrossUserSoundMuted() throws Exception {
        final Notification n = new Builder(mContext, "test")
            .setSmallIcon(android.R.drawable.sym_def_app_icon).build();

        int userId = mUser.getIdentifier() + 1;
        StatusBarNotification sbn = new StatusBarNotification(mPkg, mPkg, 0, mTag, mUid,
            mPid, n, UserHandle.of(userId), null, System.currentTimeMillis());
        NotificationRecord r = new NotificationRecord(mContext, sbn,
            new NotificationChannel("test", "test", IMPORTANCE_HIGH));

        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        verifyNeverBeep();
        assertFalse(r.isInterruptive());
        assertEquals(-1, r.getLastAudiblyAlertedMs());
    }

    @Test
    public void testA11yMinInitialPost() throws Exception {
        NotificationRecord r = getQuietNotification();
        r.setSystemImportance(IMPORTANCE_MIN);
        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        verifyAccessibilityEvent(0);
    }

    @Test
    public void testA11yQuietInitialPost() throws Exception {
        NotificationRecord r = getQuietNotification();
        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        verifyAccessibilityEvent(1);
    }

    @Test
    public void testA11yQuietUpdate() throws Exception {
        NotificationRecord r = getQuietNotification();
        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        r.isUpdate = true;
        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        verifyAccessibilityEvent(1);
    }

    @Test
    public void testA11yCrossUserEventNotSent() throws Exception {
        final Notification n = new Builder(mContext, "test")
            .setSmallIcon(android.R.drawable.sym_def_app_icon).build();
        int userId = mUser.getIdentifier() + 1;
        StatusBarNotification sbn = new StatusBarNotification(mPkg, mPkg, 0, mTag, mUid,
            mPid, n, UserHandle.of(userId), null, System.currentTimeMillis());
        NotificationRecord r = new NotificationRecord(mContext, sbn,
            new NotificationChannel("test", "test", IMPORTANCE_HIGH));

        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        verifyAccessibilityEvent(0);
    }

    @Test
    public void testLightsScreenOn() {
        mAttentionHelper.setScreenOn(true);
        NotificationRecord r = getLightsNotification();
        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        verifyNeverLights();
        assertTrue(r.isInterruptive());
        assertEquals(-1, r.getLastAudiblyAlertedMs());
    }

    @Test
    public void testLightsInCall() {
        mAttentionHelper.setInCallStateOffHook(true);
        NotificationRecord r = getLightsNotification();

        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        verifyNeverLights();
        assertFalse(r.isInterruptive());
        assertEquals(-1, r.getLastAudiblyAlertedMs());
        ExtendedMockito.verify(() -> EventLogTags.writeNotificationAlert(
                eq(r.getKey()), anyInt(), anyInt(), /* blink= */ eq(0), anyInt(), anyInt(),
                eq(NotificationAttentionHelper.LIGHT_REASON_IN_CALL), anyInt()));
    }

    @Test
    public void testLightsSilentUpdate() {
        NotificationRecord r = getLightsOnceNotification();
        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        verifyLights();
        assertTrue(r.isInterruptive());
        assertEquals(-1, r.getLastAudiblyAlertedMs());

        r = getLightsOnceNotification();
        r.isUpdate = true;
        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        // checks that lights happened once, i.e. this new call didn't trigger them again
        verifyLights();
        assertFalse(r.isInterruptive());
        assertEquals(-1, r.getLastAudiblyAlertedMs());
    }

    @Test
    @EnableFlags(Flags.FLAG_FAVORITES_INCOMING_CALL_LIGHTS)
    public void testBuzzBeepBlinkLocked_silentUpdate_doesNotStartNotificationLight() {
        initAttentionHelper();

        mAttentionHelper.setScreenOn(false);
        mAttentionHelper.setUserPresent(false);

        NotificationRecord r = getLightsNotification();
        r.isUpdate = true;
        r.getNotification().flags |= Notification.FLAG_ONLY_ALERT_ONCE;

        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        verifyNeverLights();
    }

    @Test
    @EnableFlags(Flags.FLAG_FAVORITES_INCOMING_CALL_LIGHTS)
    public void testBuzzBeepBlinkLocked_silentUpdate_keepsExistingNotificationLight() {
        initAttentionHelper();

        mAttentionHelper.setScreenOn(false);
        mAttentionHelper.setUserPresent(false);

        // First, start lights
        NotificationRecord r1 = getLightsNotification();
        mAttentionHelper.buzzBeepBlinkLocked(r1, DEFAULT_SIGNALS);
        verifyLights();

        Mockito.reset(mLight);

        // Then, a silent update with same conditions
        NotificationRecord r2 = getLightsNotification();
        r2.isUpdate = true;
        r2.getNotification().flags |= Notification.FLAG_ONLY_ALERT_ONCE;
        mAttentionHelper.buzzBeepBlinkLocked(r2, DEFAULT_SIGNALS);

        // Light should neither flash again nor turn off
        verifyNeverLights();
        verify(mLight, never()).turnOff();
    }

    @Test
    @EnableFlags(Flags.FLAG_FAVORITES_INCOMING_CALL_LIGHTS)
    public void testBuzzBeepBlinkLocked_silentUpdate_conditionChanged_notificationLightTurnsOff() {
        initAttentionHelper();

        mAttentionHelper.setScreenOn(false);
        mAttentionHelper.setUserPresent(false);

        // First, start lights
        NotificationRecord r1 = getLightsNotification();
        mAttentionHelper.buzzBeepBlinkLocked(r1, DEFAULT_SIGNALS);
        verifyLights();

        Mockito.reset(mLight);

        // Then, a silent update with condition changed (e.g. suppressed visual effects)
        NotificationRecord r2 = getLightsNotification();
        r2.setSuppressedVisualEffects(SUPPRESSED_EFFECT_LIGHTS);
        r2.isUpdate = true;
        r2.getNotification().flags |= Notification.FLAG_ONLY_ALERT_ONCE;
        mAttentionHelper.buzzBeepBlinkLocked(r2, DEFAULT_SIGNALS);

        // Light should turn off
        verify(mLight, times(1)).turnOff();
    }

    @Test
    public void testLightsUnimportant() {
        NotificationRecord r = getLightsNotification();
        r.setSystemImportance(IMPORTANCE_LOW);

        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        verifyNeverLights();
        assertFalse(r.isInterruptive());
        assertEquals(-1, r.getLastAudiblyAlertedMs());
        ExtendedMockito.verify(() -> EventLogTags.writeNotificationAlert(
                eq(r.getKey()), anyInt(), anyInt(), /* blink= */ eq(0), anyInt(), anyInt(),
                eq(NotificationAttentionHelper.LIGHT_REASON_NOTIFICATION_BELOW_THRESHOLD),
                anyInt()));
    }

    @Test
    public void testLightsNoLights() {
        NotificationRecord r = getQuietNotification();

        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        verifyNeverLights();
        assertFalse(r.isInterruptive());
        assertEquals(-1, r.getLastAudiblyAlertedMs());
        ExtendedMockito.verify(() -> EventLogTags.writeNotificationAlert(
                eq(r.getKey()), anyInt(), anyInt(), /* blink= */ eq(0), anyInt(), anyInt(),
                eq(NotificationAttentionHelper.LIGHT_REASON_NOTIFICATION_NO_LIGHT), anyInt()));
    }

    @Test
    public void testLightsNoLightOnDevice() {
        mAttentionHelper.mHasNotificationLight = false;
        mAttentionHelper.setLights(null);
        NotificationRecord r = getLightsNotification();

        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        verifyNeverLights();
        assertFalse(r.isInterruptive());
        assertEquals(-1, r.getLastAudiblyAlertedMs());
        ExtendedMockito.verify(() -> EventLogTags.writeNotificationAlert(
                eq(r.getKey()), anyInt(), anyInt(), /* blink= */ eq(0), anyInt(), anyInt(),
                eq(NotificationAttentionHelper.LIGHT_REASON_NO_LIGHT_AVAILABLE), anyInt()));
    }

    @Test
    public void testLightsLightsOffGlobally() {
        Settings.System.putInt(mContext.getContentResolver(),
                Settings.System.NOTIFICATION_LIGHT_PULSE, 0);
        initAttentionHelper();
        NotificationRecord r = getLightsNotification();

        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        verifyNeverLights();
        assertFalse(r.isInterruptive());
        assertEquals(-1, r.getLastAudiblyAlertedMs());
        ExtendedMockito.verify(() -> EventLogTags.writeNotificationAlert(
                eq(r.getKey()), anyInt(), anyInt(), /* blink= */ eq(0), anyInt(), anyInt(),
                eq(NotificationAttentionHelper.LIGHT_REASON_PULSE_DISABLED), anyInt()));
    }

    @Test
    public void testLightsLightsResConfigDisabled() {
        Resources resources = spy(mContext.getResources());
        when(resources.getBoolean(
                com.android.internal.R.bool.config_intrusiveNotificationLed)).thenReturn(false);
        when(mContext.getResources()).thenReturn(resources);
        mService = spy(new TestableNotificationManagerService(mContext, TestableLooper.get(this)));
        mService.init();
        initAttentionHelper();
        mAttentionHelper.setPriorityNotificationLight(null);

        NotificationRecord r = getLightsNotification();
        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        verifyNeverLights();
        assertFalse(r.isInterruptive());
        assertEquals(-1, r.getLastAudiblyAlertedMs());
    }

    @Test
    public void testLightsDndIntercepted() {
        NotificationRecord r = getLightsNotification();
        r.setSuppressedVisualEffects(SUPPRESSED_EFFECT_LIGHTS);

        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        verifyNeverLights();
        assertFalse(r.isInterruptive());
        assertEquals(-1, r.getLastAudiblyAlertedMs());
        ExtendedMockito.verify(() -> EventLogTags.writeNotificationAlert(
                eq(r.getKey()), anyInt(), anyInt(), /* blink= */ eq(0), anyInt(), anyInt(),
                eq(NotificationAttentionHelper.LIGHT_REASON_SUPPRESSED_EFFECT), anyInt()));
    }

    @Test
    public void testGroupAlertSummaryNoLightsChild() {
        NotificationRecord child = getLightsNotificationRecord("a", GROUP_ALERT_SUMMARY);

        mAttentionHelper.buzzBeepBlinkLocked(child, DEFAULT_SIGNALS);

        verifyNeverLights();
        assertFalse(child.isInterruptive());
        assertEquals(-1, child.getLastAudiblyAlertedMs());
        ExtendedMockito.verify(
                () -> EventLogTags.writeNotificationAlert(eq(child.getKey()), anyInt(),
                        anyInt(), /* blink= */ eq(0), anyInt(), anyInt(),
                        eq(NotificationAttentionHelper.LIGHT_REASON_SUPPRESSED_BY_GROUPING),
                        anyInt()));
    }

    @Test
    public void testGroupAlertSummaryLightsSummary() {
        NotificationRecord summary = getLightsNotificationRecord("a", GROUP_ALERT_SUMMARY);
        summary.getNotification().flags |= Notification.FLAG_GROUP_SUMMARY;

        mAttentionHelper.buzzBeepBlinkLocked(summary, DEFAULT_SIGNALS);

        verifyLights();
        // summaries should never count for interruptiveness counts
        assertFalse(summary.isInterruptive());
        assertEquals(-1, summary.getLastAudiblyAlertedMs());
    }

    @Test
    public void testGroupAlertSummaryLightsNonGroupChild() {
        NotificationRecord nonGroup = getLightsNotificationRecord(null, GROUP_ALERT_SUMMARY);

        mAttentionHelper.buzzBeepBlinkLocked(nonGroup, DEFAULT_SIGNALS);

        verifyLights();
        assertTrue(nonGroup.isInterruptive());
        assertEquals(-1, nonGroup.getLastAudiblyAlertedMs());
    }

    @Test
    public void testGroupAlertChildNoLightsSummary() {
        NotificationRecord summary = getLightsNotificationRecord("a", GROUP_ALERT_CHILDREN);
        summary.getNotification().flags |= Notification.FLAG_GROUP_SUMMARY;

        mAttentionHelper.buzzBeepBlinkLocked(summary, DEFAULT_SIGNALS);

        verifyNeverLights();
        assertFalse(summary.isInterruptive());
        assertEquals(-1, summary.getLastAudiblyAlertedMs());
        ExtendedMockito.verify(
                () -> EventLogTags.writeNotificationAlert(eq(summary.getKey()), anyInt(),
                        anyInt(), /* blink= */ eq(0), anyInt(), anyInt(),
                        eq(NotificationAttentionHelper.LIGHT_REASON_SUPPRESSED_BY_GROUPING),
                        anyInt()));
    }

    @Test
    public void testGroupAlertChildLightsChild() {
        NotificationRecord child = getLightsNotificationRecord("a", GROUP_ALERT_CHILDREN);

        mAttentionHelper.buzzBeepBlinkLocked(child, DEFAULT_SIGNALS);

        verifyLights();
        assertTrue(child.isInterruptive());
        assertEquals(-1, child.getLastAudiblyAlertedMs());
    }

    @Test
    public void testGroupAlertChildLightsNonGroupSummary() {
        NotificationRecord nonGroup = getLightsNotificationRecord(null, GROUP_ALERT_CHILDREN);

        mAttentionHelper.buzzBeepBlinkLocked(nonGroup, DEFAULT_SIGNALS);

        verifyLights();
        assertTrue(nonGroup.isInterruptive());
        assertEquals(-1, nonGroup.getLastAudiblyAlertedMs());
    }

    @Test
    public void testGroupAlertAllLightsGroup() {
        NotificationRecord group = getLightsNotificationRecord("a", GROUP_ALERT_ALL);

        mAttentionHelper.buzzBeepBlinkLocked(group, DEFAULT_SIGNALS);

        verifyLights();
        assertTrue(group.isInterruptive());
        assertEquals(-1, group.getLastAudiblyAlertedMs());
    }

    @Test
    public void testLightsCheckCurrentUser() {
        final Notification n = new Builder(mContext, "test")
            .setSmallIcon(android.R.drawable.sym_def_app_icon).build();
        int userId = mUser.getIdentifier() + 10;
        StatusBarNotification sbn = new StatusBarNotification(mPkg, mPkg, 0, mTag, mUid,
            mPid, n, UserHandle.of(userId), null, System.currentTimeMillis());
        NotificationRecord r = new NotificationRecord(mContext, sbn,
            new NotificationChannel("test", "test", IMPORTANCE_HIGH));

        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        verifyNeverLights();
        assertFalse(r.isInterruptive());
        assertEquals(-1, r.getLastAudiblyAlertedMs());
        ExtendedMockito.verify(() -> EventLogTags.writeNotificationAlert(
                eq(r.getKey()), anyInt(), anyInt(), /* blink= */ eq(0), anyInt(), anyInt(),
                eq(NotificationAttentionHelper.LIGHT_REASON_NOTIFICATION_OTHER_USER), anyInt()));
    }

    @Test
    public void testListenerHintCall() throws Exception {
        NotificationChannel ringtoneChannel =
            new NotificationChannel("ringtone", "", IMPORTANCE_HIGH);
        ringtoneChannel.setSound(Settings.System.DEFAULT_RINGTONE_URI,
            new AudioAttributes.Builder().setUsage(USAGE_NOTIFICATION_RINGTONE).build());
        NotificationRecord r = getCallRecord(1, ringtoneChannel, true);

        mAttentionHelper.buzzBeepBlinkLocked(r, new NotificationAttentionHelper.Signals(false,
            NotificationListenerService.HINT_HOST_DISABLE_CALL_EFFECTS));

        verifyNeverBeep();
    }

    @Test
    public void testListenerHintCall_notificationSound() throws Exception {
        NotificationRecord r = getBeepyNotification();

        mAttentionHelper.buzzBeepBlinkLocked(r, new NotificationAttentionHelper.Signals(false,
            NotificationListenerService.HINT_HOST_DISABLE_CALL_EFFECTS));

        verifyBeepUnlooped();
    }

    @Test
    public void testListenerHintNotification() throws Exception {
        NotificationRecord r = getBeepyNotification();

        mAttentionHelper.buzzBeepBlinkLocked(r, new NotificationAttentionHelper.Signals(false,
            NotificationListenerService.HINT_HOST_DISABLE_NOTIFICATION_EFFECTS));

        verifyNeverBeep();
    }

    @Test
    public void testListenerHintBoth() throws Exception {
        NotificationChannel ringtoneChannel =
            new NotificationChannel("ringtone", "", IMPORTANCE_HIGH);
        ringtoneChannel.setSound(Settings.System.DEFAULT_RINGTONE_URI,
            new AudioAttributes.Builder().setUsage(USAGE_NOTIFICATION_RINGTONE).build());
        NotificationRecord r = getCallRecord(1, ringtoneChannel, true);
        NotificationRecord s = getBeepyNotification();

        mAttentionHelper.buzzBeepBlinkLocked(r, new NotificationAttentionHelper.Signals(false,
            NotificationListenerService.HINT_HOST_DISABLE_NOTIFICATION_EFFECTS
                | NotificationListenerService.HINT_HOST_DISABLE_CALL_EFFECTS));
        mAttentionHelper.buzzBeepBlinkLocked(s, new NotificationAttentionHelper.Signals(false,
            NotificationListenerService.HINT_HOST_DISABLE_NOTIFICATION_EFFECTS
                | NotificationListenerService.HINT_HOST_DISABLE_CALL_EFFECTS));

        verifyNeverBeep();
    }

    @Test
    public void testListenerHintNotification_callSound() throws Exception {
        NotificationChannel ringtoneChannel =
            new NotificationChannel("ringtone", "", IMPORTANCE_HIGH);
        ringtoneChannel.setSound(Settings.System.DEFAULT_RINGTONE_URI,
            new AudioAttributes.Builder().setUsage(USAGE_NOTIFICATION_RINGTONE).build());
        NotificationRecord r = getCallRecord(1, ringtoneChannel, true);

        mAttentionHelper.buzzBeepBlinkLocked(r, new NotificationAttentionHelper.Signals(false,
            NotificationListenerService.HINT_HOST_DISABLE_NOTIFICATION_EFFECTS));

        verifyBeepLooped();
    }

    @Test
    public void testCannotInterruptRingtoneInsistentBeep() throws Exception {
        NotificationChannel ringtoneChannel =
            new NotificationChannel("ringtone", "", IMPORTANCE_HIGH);
        ringtoneChannel.setSound(Settings.System.DEFAULT_RINGTONE_URI,
            new AudioAttributes.Builder().setUsage(USAGE_NOTIFICATION_RINGTONE).build());
        NotificationRecord ringtoneNotification = getCallRecord(1, ringtoneChannel, true);
        mService.addNotification(ringtoneNotification);

        mAttentionHelper.buzzBeepBlinkLocked(ringtoneNotification, DEFAULT_SIGNALS);
        verifyBeepLooped();

        NotificationRecord interrupter = getBeepyOtherNotification();
        assertThat(
                mAttentionHelper.shouldMuteNotificationLocked(interrupter, DEFAULT_SIGNALS,
                true)).isEqualTo(MUTE_REASON_OTHER_INSISTENT_PLAYING);
        mAttentionHelper.buzzBeepBlinkLocked(interrupter, DEFAULT_SIGNALS);

        verifyBeep(1);

        assertFalse(interrupter.isInterruptive());
        assertEquals(-1, interrupter.getLastAudiblyAlertedMs());
    }

    @Test
    public void testRingtoneInsistentBeep_canUpdate() throws Exception {
        NotificationChannel ringtoneChannel =
            new NotificationChannel("ringtone", "", IMPORTANCE_HIGH);
        ringtoneChannel.setSound(Uri.fromParts("a", "b", "c"),
            new AudioAttributes.Builder().setUsage(USAGE_NOTIFICATION_RINGTONE).build());
        ringtoneChannel.enableVibration(true);
        NotificationRecord ringtoneNotification = getCallRecord(1, ringtoneChannel, true);
        mService.addNotification(ringtoneNotification);
        assertThat(mAttentionHelper.shouldMuteNotificationLocked(ringtoneNotification,
                DEFAULT_SIGNALS, true)).isEqualTo(MUTE_REASON_NOT_MUTED);
        mAttentionHelper.buzzBeepBlinkLocked(ringtoneNotification, DEFAULT_SIGNALS);
        verifyBeepLooped();
        verifyDelayedVibrateLooped();
        Mockito.reset(mVibrator);
        Mockito.reset(mRingtonePlayer);

        assertThat(mAttentionHelper.shouldMuteNotificationLocked(ringtoneNotification,
                DEFAULT_SIGNALS, true)).isEqualTo(MUTE_REASON_NOT_MUTED);
        mAttentionHelper.buzzBeepBlinkLocked(ringtoneNotification, DEFAULT_SIGNALS);

        // beep wasn't reset
        verifyNeverBeep();
        verifyNeverVibrate();
        verifyNeverStopAudio();
        verifyNeverStopVibrate();
    }

    @Test
    public void testRingtoneInsistentBeep_clearEffectsStopsSoundAndVibration() throws Exception {
        NotificationChannel ringtoneChannel =
            new NotificationChannel("ringtone", "", IMPORTANCE_HIGH);
        ringtoneChannel.setSound(Uri.fromParts("a", "b", "c"),
            new AudioAttributes.Builder().setUsage(USAGE_NOTIFICATION_RINGTONE).build());
        ringtoneChannel.enableVibration(true);
        NotificationRecord ringtoneNotification = getCallRecord(1, ringtoneChannel, true);
        mService.addNotification(ringtoneNotification);
        assertThat(mAttentionHelper.shouldMuteNotificationLocked(ringtoneNotification,
                DEFAULT_SIGNALS, true)).isEqualTo(MUTE_REASON_NOT_MUTED);
        mAttentionHelper.buzzBeepBlinkLocked(ringtoneNotification, DEFAULT_SIGNALS);
        verifyBeepLooped();
        verifyDelayedVibrateLooped();

        mAttentionHelper.clearSoundLocked();
        mAttentionHelper.clearVibrateLocked();

        verifyStopAudio();
        verifyStopVibrate();
    }

    @Test
    public void testRingtoneInsistentBeep_neverVibratesWhenEffectsClearedBeforeDelay()
        throws Exception {
        NotificationChannel ringtoneChannel =
            new NotificationChannel("ringtone", "", IMPORTANCE_HIGH);
        ringtoneChannel.setSound(Uri.fromParts("a", "b", "c"),
            new AudioAttributes.Builder().setUsage(USAGE_NOTIFICATION_RINGTONE).build());
        ringtoneChannel.enableVibration(true);
        NotificationRecord ringtoneNotification = getCallRecord(1, ringtoneChannel, true);
        mService.addNotification(ringtoneNotification);
        assertThat(mAttentionHelper.shouldMuteNotificationLocked(ringtoneNotification,
                DEFAULT_SIGNALS, true)).isEqualTo(MUTE_REASON_NOT_MUTED);
        mAttentionHelper.buzzBeepBlinkLocked(ringtoneNotification, DEFAULT_SIGNALS);
        verifyBeepLooped();
        verifyNeverVibrate();

        mAttentionHelper.clearSoundLocked();
        mAttentionHelper.clearVibrateLocked();

        verifyStopAudio();
        verifyDelayedNeverVibrate();
    }

    @Test
    public void testCannotInterruptRingtoneInsistentBuzz() {
        NotificationChannel ringtoneChannel =
            new NotificationChannel("ringtone", "", IMPORTANCE_HIGH);
        ringtoneChannel.setSound(Uri.EMPTY,
            new AudioAttributes.Builder().setUsage(USAGE_NOTIFICATION_RINGTONE).build());
        ringtoneChannel.enableVibration(true);
        NotificationRecord ringtoneNotification = getCallRecord(1, ringtoneChannel, true);
        assertThat(mAttentionHelper.shouldMuteNotificationLocked(ringtoneNotification,
                DEFAULT_SIGNALS, true)).isEqualTo(MUTE_REASON_NOT_MUTED);

        mAttentionHelper.buzzBeepBlinkLocked(ringtoneNotification, DEFAULT_SIGNALS);
        verifyVibrateLooped();

        NotificationRecord interrupter = getBuzzyOtherNotification();
        assertThat(mAttentionHelper.shouldMuteNotificationLocked(interrupter,
                DEFAULT_SIGNALS, true)).isEqualTo(MUTE_REASON_OTHER_INSISTENT_PLAYING);
        mAttentionHelper.buzzBeepBlinkLocked(interrupter, DEFAULT_SIGNALS);

        verifyVibrate(1);

        assertFalse(interrupter.isInterruptive());
        assertEquals(-1, interrupter.getLastAudiblyAlertedMs());
    }

    @Test
    public void testCanInterruptRingtoneNonInsistentBeep() throws Exception {
        NotificationChannel ringtoneChannel =
            new NotificationChannel("ringtone", "", IMPORTANCE_HIGH);
        ringtoneChannel.setSound(Settings.System.DEFAULT_RINGTONE_URI,
            new AudioAttributes.Builder().setUsage(USAGE_NOTIFICATION_RINGTONE).build());
        NotificationRecord ringtoneNotification = getCallRecord(1, ringtoneChannel, false);

        mAttentionHelper.buzzBeepBlinkLocked(ringtoneNotification, DEFAULT_SIGNALS);
        verifyBeepUnlooped();

        NotificationRecord interrupter = getBeepyOtherNotification();
        mAttentionHelper.buzzBeepBlinkLocked(interrupter, DEFAULT_SIGNALS);

        verifyBeep(2);

        assertTrue(interrupter.isInterruptive());
    }

    @Test
    public void testCanInterruptRingtoneNonInsistentBuzz() {
        NotificationChannel ringtoneChannel =
            new NotificationChannel("ringtone", "", IMPORTANCE_HIGH);
        ringtoneChannel.setSound(null,
            new AudioAttributes.Builder().setUsage(USAGE_NOTIFICATION_RINGTONE).build());
        ringtoneChannel.enableVibration(true);
        NotificationRecord ringtoneNotification = getCallRecord(1, ringtoneChannel, false);

        mAttentionHelper.buzzBeepBlinkLocked(ringtoneNotification, DEFAULT_SIGNALS);
        verifyVibrate();

        NotificationRecord interrupter = getBuzzyOtherNotification();
        mAttentionHelper.buzzBeepBlinkLocked(interrupter, DEFAULT_SIGNALS);

        verifyVibrate(2);

        assertTrue(interrupter.isInterruptive());
    }

    @Test
    public void testCanInterruptNonRingtoneInsistentBuzzWithOtherBuzzyNotification() {
        NotificationRecord r = getInsistentBuzzyNotification();
        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        verifyVibrateLooped();
        assertTrue(r.isInterruptive());
        assertNotEquals(-1, r.getLastAudiblyAlertedMs());
        Mockito.reset(mVibrator);

        // New buzzy notification stops previous looping vibration
        NotificationRecord interrupter = getBuzzyOtherNotification();
        mAttentionHelper.buzzBeepBlinkLocked(interrupter, DEFAULT_SIGNALS);
        verifyStopVibrate();
        // And then vibrates itself
        verifyVibrate(1);
        assertTrue(interrupter.isInterruptive());
        assertNotEquals(-1, interrupter.getLastAudiblyAlertedMs());
    }

    @Test
    public void testRingtoneInsistentBeep_doesNotBlockFutureSoundsOnceStopped() throws Exception {
        NotificationChannel ringtoneChannel =
            new NotificationChannel("ringtone", "", IMPORTANCE_HIGH);
        ringtoneChannel.setSound(Settings.System.DEFAULT_RINGTONE_URI,
            new AudioAttributes.Builder().setUsage(USAGE_NOTIFICATION_RINGTONE).build());
        NotificationRecord ringtoneNotification = getCallRecord(1, ringtoneChannel, true);

        mAttentionHelper.buzzBeepBlinkLocked(ringtoneNotification, DEFAULT_SIGNALS);
        verifyBeepLooped();

        mAttentionHelper.clearSoundLocked();

        NotificationRecord interrupter = getBeepyOtherNotification();
        mAttentionHelper.buzzBeepBlinkLocked(interrupter, DEFAULT_SIGNALS);

        verifyBeep(2);

        assertTrue(interrupter.isInterruptive());
    }

    @Test
    public void testRingtoneInsistentBuzz_doesNotBlockFutureSoundsOnceStopped() {
        NotificationChannel ringtoneChannel =
            new NotificationChannel("ringtone", "", IMPORTANCE_HIGH);
        ringtoneChannel.setSound(null,
            new AudioAttributes.Builder().setUsage(USAGE_NOTIFICATION_RINGTONE).build());
        ringtoneChannel.enableVibration(true);
        NotificationRecord ringtoneNotification = getCallRecord(1, ringtoneChannel, true);

        mAttentionHelper.buzzBeepBlinkLocked(ringtoneNotification, DEFAULT_SIGNALS);
        verifyVibrateLooped();

        mAttentionHelper.clearVibrateLocked();

        NotificationRecord interrupter = getBuzzyOtherNotification();
        mAttentionHelper.buzzBeepBlinkLocked(interrupter, DEFAULT_SIGNALS);

        verifyVibrate(2);

        assertTrue(interrupter.isInterruptive());
    }

    @Test
    public void testCanInterruptNonRingtoneInsistentBeep() throws Exception {
        NotificationChannel fakeRingtoneChannel =
            new NotificationChannel("ringtone", "", IMPORTANCE_HIGH);
        NotificationRecord ringtoneNotification = getCallRecord(1, fakeRingtoneChannel, true);

        mAttentionHelper.buzzBeepBlinkLocked(ringtoneNotification, DEFAULT_SIGNALS);
        verifyBeepLooped();

        NotificationRecord interrupter = getBeepyOtherNotification();
        mAttentionHelper.buzzBeepBlinkLocked(interrupter, DEFAULT_SIGNALS);

        verifyBeep(2);

        assertTrue(interrupter.isInterruptive());
    }

    @Test
    public void testCanInterruptNonRingtoneInsistentBuzz() {
        NotificationChannel fakeRingtoneChannel =
            new NotificationChannel("ringtone", "", IMPORTANCE_HIGH);
        fakeRingtoneChannel.enableVibration(true);
        fakeRingtoneChannel.setSound(null,
            new AudioAttributes.Builder().setUsage(USAGE_NOTIFICATION).build());
        NotificationRecord ringtoneNotification = getCallRecord(1, fakeRingtoneChannel, true);

        mAttentionHelper.buzzBeepBlinkLocked(ringtoneNotification, DEFAULT_SIGNALS);

        NotificationRecord interrupter = getBuzzyOtherNotification();
        mAttentionHelper.buzzBeepBlinkLocked(interrupter, DEFAULT_SIGNALS);

        verifyVibrate(2);

        assertTrue(interrupter.isInterruptive());
    }

    @Test
    public void testBubbleSuppressedNotificationDoesntMakeSound() {
        Notification.BubbleMetadata metadata = new Notification.BubbleMetadata.Builder(
            mock(PendingIntent.class), mock(Icon.class))
            .build();

        NotificationRecord record = getBuzzyNotification();
        metadata.setFlags(Notification.BubbleMetadata.FLAG_SUPPRESS_NOTIFICATION);
        record.getNotification().setBubbleMetadata(metadata);
        record.setAllowBubble(true);
        record.getNotification().flags |= FLAG_BUBBLE;
        record.isUpdate = true;
        record.setInterruptive(false);

        mAttentionHelper.buzzBeepBlinkLocked(record, DEFAULT_SIGNALS);
        verifyNeverVibrate();
    }

    @Test
    public void testOverflowBubbleSuppressedNotificationDoesntMakeSound() {
        Notification.BubbleMetadata metadata = new Notification.BubbleMetadata.Builder(
            mock(PendingIntent.class), mock(Icon.class))
            .build();

        NotificationRecord record = getBuzzyNotification();
        metadata.setFlags(Notification.BubbleMetadata.FLAG_SUPPRESS_NOTIFICATION);
        record.getNotification().setBubbleMetadata(metadata);
        record.setFlagBubbleRemoved(true);
        record.setAllowBubble(true);
        record.isUpdate = true;
        record.setInterruptive(false);

        mAttentionHelper.buzzBeepBlinkLocked(record, DEFAULT_SIGNALS);
        verifyNeverVibrate();
    }

    @Test
    public void testBubbleUpdateMakesSound() {
        Notification.BubbleMetadata metadata = new Notification.BubbleMetadata.Builder(
            mock(PendingIntent.class), mock(Icon.class))
            .build();

        NotificationRecord record = getBuzzyNotification();
        record.getNotification().setBubbleMetadata(metadata);
        record.setAllowBubble(true);
        record.getNotification().flags |= FLAG_BUBBLE;
        record.isUpdate = true;
        record.setInterruptive(true);

        mAttentionHelper.buzzBeepBlinkLocked(record, DEFAULT_SIGNALS);
        verifyVibrate(1);
    }

    @Test
    public void testNewBubbleSuppressedNotifMakesSound() {
        Notification.BubbleMetadata metadata = new Notification.BubbleMetadata.Builder(
            mock(PendingIntent.class), mock(Icon.class))
            .build();

        NotificationRecord record = getBuzzyNotification();
        metadata.setFlags(Notification.BubbleMetadata.FLAG_SUPPRESS_NOTIFICATION);
        record.getNotification().setBubbleMetadata(metadata);
        record.setAllowBubble(true);
        record.getNotification().flags |= FLAG_BUBBLE;
        record.isUpdate = false;
        record.setInterruptive(true);

        mAttentionHelper.buzzBeepBlinkLocked(record, DEFAULT_SIGNALS);
        verifyVibrate(1);
    }

    @Test
    public void testStartFlashNotificationEvent_receiveBeepyNotification() throws Exception {
        NotificationRecord r = getBeepyNotification();

        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        verifyBeepUnlooped();
        verifyNeverVibrate();
        verify(mAccessibilityManager).startFlashNotificationEvent(any(), anyInt(),
            eq(r.getSbn().getPackageName()));
        assertTrue(r.isInterruptive());
        assertNotEquals(-1, r.getLastAudiblyAlertedMs());
    }

    @Test
    public void testStartFlashNotificationEvent_receiveBuzzyNotification() throws Exception {
        NotificationRecord r = getBuzzyNotification();

        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        verifyNeverBeep();
        verifyVibrate();
        verify(mAccessibilityManager).startFlashNotificationEvent(any(), anyInt(),
            eq(r.getSbn().getPackageName()));
        assertTrue(r.isInterruptive());
        assertNotEquals(-1, r.getLastAudiblyAlertedMs());
    }

    @Test
    public void testStartFlashNotificationEvent_receiveBuzzyBeepyNotification() throws Exception {
        NotificationRecord r = getBuzzyBeepyNotification();

        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        verifyBeepUnlooped();
        verifyDelayedVibrate(r.getVibration());
        verify(mAccessibilityManager).startFlashNotificationEvent(any(), anyInt(),
            eq(r.getSbn().getPackageName()));
        assertTrue(r.isInterruptive());
        assertNotEquals(-1, r.getLastAudiblyAlertedMs());
    }

    @Test
    public void testStartFlashNotificationEvent_receiveBuzzyBeepyNotification_ringerModeSilent()
        throws Exception {
        NotificationRecord r = getBuzzyBeepyNotification();
        when(mAudioManager.getRingerModeInternal()).thenReturn(AudioManager.RINGER_MODE_SILENT);
        when(mAudioManager.getStreamVolume(anyInt())).thenReturn(0);
        when(mAudioManager.shouldNotificationSoundPlay(any())).thenReturn(false);

        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        verifyNeverBeep();
        verifyNeverVibrate();
        verify(mAccessibilityManager).startFlashNotificationEvent(any(), anyInt(),
            eq(r.getSbn().getPackageName()));
        assertFalse(r.isInterruptive());
        assertEquals(-1, r.getLastAudiblyAlertedMs());
    }

    @Test
    public void testBeepVolume_politeNotif() throws Exception {
        initAttentionHelper();

        NotificationRecord r = getBeepyNotification();

        // set up internal state
        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        assertNotEquals(-1, r.getLastAudiblyAlertedMs());
        Mockito.reset(mRingtonePlayer);

        // update should beep at 30% volume
        r.isUpdate = true;
        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        verifyBeepVolume(POLITE_VOLUME);
        assertNotEquals(-1, r.getLastAudiblyAlertedMs());

        // 2nd update should beep at 0% volume
        Mockito.reset(mRingtonePlayer);
        int buzzBeepBlink = mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        verifyNeverBeep();
        assertThat(buzzBeepBlink).isEqualTo(MetricsEvent.ALERT_MUTED | MUTE_REASON_COOLDOWN);
        assertThat(mAttentionHelper.shouldMuteNotificationLocked(r, DEFAULT_SIGNALS, true))
                .isEqualTo(MUTE_REASON_COOLDOWN);

        verifyAccessibilityEvent(2);
        assertEquals(-1, r.getLastAudiblyAlertedMs());
    }

    @Test
    public void testBeepVolume_politeNotif_AvalancheStrategy() throws Exception {
        initAttentionHelper();

        triggerAvalancheEvent();

        NotificationRecord r = getBeepyNotification();

        // set up internal state
        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        assertEquals(-1, r.getLastAudiblyAlertedMs());
        Mockito.reset(mRingtonePlayer);

        // Use different package for next notifications
        NotificationRecord r2 = getNotificationRecord(mId, false /* insistent */, false /* once */,
                true /* noisy */, false /* buzzy*/, false /* lights */, true, true,
                false, null, Notification.GROUP_ALERT_ALL, false, mUser, "anotherPkg");

        // update should beep at 0% volume
        int buzzBeepBlink = mAttentionHelper.buzzBeepBlinkLocked(r2, DEFAULT_SIGNALS);
        assertEquals(-1, r2.getLastAudiblyAlertedMs());
        verifyNeverBeep();
        assertThat(buzzBeepBlink).isEqualTo(MetricsEvent.ALERT_MUTED | MUTE_REASON_COOLDOWN);

        // Use different package for next notifications
        NotificationRecord r3 = getNotificationRecord(mId, false /* insistent */, false /* once */,
                true /* noisy */, false /* buzzy*/, false /* lights */, true, true,
                false, null, Notification.GROUP_ALERT_ALL, false, mUser, "yetAnotherPkg");

        // 2nd update should beep at 0% volume
        Mockito.reset(mRingtonePlayer);
        buzzBeepBlink = mAttentionHelper.buzzBeepBlinkLocked(r3, DEFAULT_SIGNALS);
        verifyNeverBeep();
        assertThat(buzzBeepBlink).isEqualTo(MetricsEvent.ALERT_MUTED | MUTE_REASON_COOLDOWN);

        verifyAccessibilityEvent(3);
        assertEquals(-1, r3.getLastAudiblyAlertedMs());
    }

    @Test
    public void testBeepVolume_politeNotif_notEnabledIfNoNAS() throws Exception {
        initAttentionHelper();
        mAttentionHelper.setIntelligenceEnabled(mUserId, false);

        triggerAvalancheEvent();

        NotificationRecord r = getBeepyNotification();

        // set up internal state
        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        assertThat(r.getLastAudiblyAlertedMs()).isGreaterThan(0);
        Mockito.reset(mRingtonePlayer);

        // Use different package for next notifications
        NotificationRecord r2 = getNotificationRecord(mId, false /* insistent */, false /* once */,
                true /* noisy */, false /* buzzy*/, false /* lights */, true, true,
                false, null, Notification.GROUP_ALERT_ALL, false, mUser, "anotherPkg");

        // update should beep at 100% volume
        int buzzBeepBlink = mAttentionHelper.buzzBeepBlinkLocked(r2, DEFAULT_SIGNALS);
        assertThat(r2.getLastAudiblyAlertedMs()).isGreaterThan(0);
        verifyBeepVolume(DEFAULT_VOLUME);
        assertThat(buzzBeepBlink).isEqualTo(MetricsEvent.ALERT_BEEP);

        // Use different package for next notifications
        NotificationRecord r3 = getNotificationRecord(mId, false /* insistent */, false /* once */,
                true /* noisy */, false /* buzzy*/, false /* lights */, true, true,
                false, null, Notification.GROUP_ALERT_ALL, false, mUser, "yetAnotherPkg");

        // 2nd update should also beep at 100% volume
        Mockito.reset(mRingtonePlayer);
        buzzBeepBlink = mAttentionHelper.buzzBeepBlinkLocked(r3, DEFAULT_SIGNALS);
        assertThat(r3.getLastAudiblyAlertedMs()).isGreaterThan(0);
        verifyBeepVolume(DEFAULT_VOLUME);
        assertThat(buzzBeepBlink).isEqualTo(MetricsEvent.ALERT_BEEP);

        verifyAccessibilityEvent(3);
    }

    @Test
    public void testBeepVolume_politeNotif_AvalancheStrategy_exempt()
            throws Exception {
        initAttentionHelper();

        triggerAvalancheEvent();

        NotificationRecord r = getBeepyNotification();
        r.getNotification().category = Notification.CATEGORY_EVENT;

        // Should beep at 100% volume
        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        verifyBeepVolume(1.0f);
        assertNotEquals(-1, r.getLastAudiblyAlertedMs());
        Mockito.reset(mRingtonePlayer);

        // Use different package for next notifications
        NotificationRecord r2 = getConversationNotificationRecord(mId, false /* insistent */,
                false /* once */, true /* noisy */, false /* buzzy*/, false /* lights */, true,
                true, false, null, Notification.GROUP_ALERT_ALL, false, mUser, "anotherPkg",
                "shortcut");

        // Should beep at 100% volume
        mAttentionHelper.buzzBeepBlinkLocked(r2, DEFAULT_SIGNALS);
        assertNotEquals(-1, r2.getLastAudiblyAlertedMs());
        verifyBeepVolume(1.0f);

        // Use different package for next notifications
        mChannel = new NotificationChannel("test3", "test3", IMPORTANCE_DEFAULT);
        NotificationRecord r3 = getNotificationRecord(mId, false /* insistent */, false /* once */,
                true /* noisy */, false /* buzzy*/, false /* lights */, true, true,
                false, null, Notification.GROUP_ALERT_ALL, false, mUser, "yetAnotherPkg");

        r3.getNotification().category = Notification.CATEGORY_REMINDER;

        // Should beep at 100% volume
        Mockito.reset(mRingtonePlayer);
        mAttentionHelper.buzzBeepBlinkLocked(r3, DEFAULT_SIGNALS);
        assertNotEquals(-1, r3.getLastAudiblyAlertedMs());
        verifyBeepVolume(1.0f);

        // Same package as r3 for next notifications
        NotificationRecord r4 = getConversationNotificationRecord(mId, false /* insistent */,
                false /* once */, true /* noisy */, false /* buzzy*/, false /* lights */, true,
                true, false, null, Notification.GROUP_ALERT_ALL, false, mUser, "yetAnotherPkg",
                "shortcut");

        // 2nd update should beep at 50% volume
        Mockito.reset(mRingtonePlayer);
        mAttentionHelper.buzzBeepBlinkLocked(r4, DEFAULT_SIGNALS);
        verifyBeepVolume(POLITE_VOLUME);

        // Set important conversation
        mChannel.setImportantConversation(true);
        NotificationRecord r5 = getConversationNotificationRecord(mId, false /* insistent */,
                false /* once */, true /* noisy */, false /* buzzy*/, false /* lights */, true,
                true, false, null, Notification.GROUP_ALERT_ALL, false, mUser, "yetAnotherPkg",
                "shortcut");

        // important conversation should beep at 100% volume
        Mockito.reset(mRingtonePlayer);
        mAttentionHelper.buzzBeepBlinkLocked(r5, DEFAULT_SIGNALS);
        verifyBeepVolume(1.0f);

        verifyAccessibilityEvent(5);
        assertNotEquals(-1, r5.getLastAudiblyAlertedMs());
    }

    @Test
    public void testBeepVolume_politeNotif_AvalancheStrategy_mixedNotif() throws Exception {
        initAttentionHelper();

        triggerAvalancheEvent();

        // Regular notification: should beep at 0% volume
        NotificationRecord r = getBeepyNotification();
        int buzzBeepBlink = mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        verifyNeverBeep();
        assertThat(buzzBeepBlink).isEqualTo(MetricsEvent.ALERT_MUTED | MUTE_REASON_COOLDOWN);
        assertEquals(-1, r.getLastAudiblyAlertedMs());
        Mockito.reset(mRingtonePlayer);

        // Conversation notification
        mChannel = new NotificationChannel("test2", "test2", IMPORTANCE_DEFAULT);
        NotificationRecord r2 = getConversationNotificationRecord(mId, false /* insistent */,
                false /* once */, true /* noisy */, false /* buzzy*/, false /* lights */, true,
                true, false, null, Notification.GROUP_ALERT_ALL, false, mUser, mPkg,
                "shortcut");

        // Should beep at 100% volume
        mAttentionHelper.buzzBeepBlinkLocked(r2, DEFAULT_SIGNALS);
        assertNotEquals(-1, r2.getLastAudiblyAlertedMs());
        verifyBeepVolume(1.0f);

        // Conversation notification on a different channel
        mChannel = new NotificationChannel("test3", "test3", IMPORTANCE_DEFAULT);
        NotificationRecord r3 = getConversationNotificationRecord(mId, false /* insistent */,
                false /* once */, true /* noisy */, false /* buzzy*/, false /* lights */, true,
                true, false, null, Notification.GROUP_ALERT_ALL, false, mUser, mPkg,
                "shortcut");

        // Should beep at 50% volume
        Mockito.reset(mRingtonePlayer);
        mAttentionHelper.buzzBeepBlinkLocked(r3, DEFAULT_SIGNALS);
        assertNotEquals(-1, r3.getLastAudiblyAlertedMs());
        verifyBeepVolume(POLITE_VOLUME);

        // 2nd update should beep at 0% volume
        Mockito.reset(mRingtonePlayer);
        buzzBeepBlink = mAttentionHelper.buzzBeepBlinkLocked(r3, DEFAULT_SIGNALS);
        verifyNeverBeep();
        assertThat(buzzBeepBlink).isEqualTo(MetricsEvent.ALERT_MUTED | MUTE_REASON_COOLDOWN);

        // Set important conversation
        mChannel.setImportantConversation(true);
        r3 = getConversationNotificationRecord(mId, false /* insistent */,
            false /* once */, true /* noisy */, false /* buzzy*/, false /* lights */, true,
            true, false, null, Notification.GROUP_ALERT_ALL, false, mUser, mPkg,
            "shortcut");

        // important conversation should beep at 100% volume
        Mockito.reset(mRingtonePlayer);
        mAttentionHelper.buzzBeepBlinkLocked(r3, DEFAULT_SIGNALS);
        verifyBeepVolume(1.0f);

        verifyAccessibilityEvent(5);
        assertNotEquals(-1, r3.getLastAudiblyAlertedMs());
    }

    @Test
    public void testBeepVolume_politeNotif_Avalanche_exemptEmergency() throws Exception {
        initAttentionHelper();

        triggerAvalancheEvent();

        NotificationRecord r = getBeepyNotification();

        // Grant RECEIVE_EMERGENCY_BROADCAST to notification's package
        when(mPackageManager.checkPermission(eq(permission.RECEIVE_EMERGENCY_BROADCAST),
                eq(r.getSbn().getPackageName()))).thenReturn(PERMISSION_GRANTED);

        // Should beep at 100% volume
        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        verifyBeepVolume(1.0f);
        assertNotEquals(-1, r.getLastAudiblyAlertedMs());
        verifyAccessibilityEvent(1);
    }

    @Test
    public void testBeepVolume_politeNotif_Avalanche_exemptCategories() throws Exception {
        initAttentionHelper();

        triggerAvalancheEvent();

        // CATEGORY_ALARM is exempted
        NotificationRecord r = getBeepyNotification();
        r.getNotification().category = Notification.CATEGORY_ALARM;
        // Should beep at 100% volume
        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        verifyBeepVolume(1.0f);
        assertNotEquals(-1, r.getLastAudiblyAlertedMs());

        // CATEGORY_CAR_EMERGENCY is exempted
        Mockito.reset(mRingtonePlayer);
        NotificationRecord r2 = getBeepyNotification();
        r2.getNotification().category = Notification.CATEGORY_CAR_EMERGENCY;
        // Should beep at 100% volume
        mAttentionHelper.buzzBeepBlinkLocked(r2, DEFAULT_SIGNALS);
        verifyBeepVolume(1.0f);
        assertNotEquals(-1, r2.getLastAudiblyAlertedMs());

        // CATEGORY_CAR_WARNING is exempted
        Mockito.reset(mRingtonePlayer);
        NotificationRecord r3 = getBeepyNotification();
        r3.getNotification().category = Notification.CATEGORY_CAR_WARNING;
        // Should beep at 100% volume
        mAttentionHelper.buzzBeepBlinkLocked(r3, DEFAULT_SIGNALS);
        verifyBeepVolume(1.0f);
        assertNotEquals(-1, r3.getLastAudiblyAlertedMs());

        verifyAccessibilityEvent(3);
    }

    @Test
    public void testBeepVolume_politeNotif_AvalancheStrategy_exempt_msgCategory() throws Exception {
        initAttentionHelper();

        triggerAvalancheEvent();

        // Create a conversation group with GROUP_ALERT_SUMMARY behavior
        // Where the summary is not MessagingStyle
        final String groupKey = "grup_name";
        final String shortcutId = "shortcut";
        NotificationRecord summary = getBeepyNotificationRecord(groupKey, GROUP_ALERT_SUMMARY);
        summary.getNotification().flags |= Notification.FLAG_GROUP_SUMMARY;
        summary.getNotification().category = Notification.CATEGORY_MESSAGE;
        ShortcutInfo.Builder sb = new ShortcutInfo.Builder(mContext);
        summary.setShortcutInfo(sb.setId(shortcutId).build());

        // Should beep at 100% volume
        mAttentionHelper.buzzBeepBlinkLocked(summary, DEFAULT_SIGNALS);
        verifyBeepVolume(1.0f);
        assertNotEquals(-1, summary.getLastAudiblyAlertedMs());
        Mockito.reset(mRingtonePlayer);

        // Post child notifications with GROUP_ALERT_SUMMARY
        NotificationRecord child = getConversationNotificationRecord(mId, false /* insistent */,
                false /* once */, true /* noisy */, false /* buzzy*/, false /* lights */, true,
                true, false, groupKey, Notification.GROUP_ALERT_SUMMARY, false, mUser, mPkg,
                shortcutId);

        // Should not beep
        mAttentionHelper.buzzBeepBlinkLocked(child, DEFAULT_SIGNALS);
        verifyNeverBeep();
        assertFalse(child.isInterruptive());
        assertEquals(-1, child.getLastAudiblyAlertedMs());
        Mockito.reset(mRingtonePlayer);

        // 2nd update for summary should beep at 50% volume
        mAttentionHelper.buzzBeepBlinkLocked(summary, DEFAULT_SIGNALS);
        verifyBeepVolume(POLITE_VOLUME);
        assertNotEquals(-1, summary.getLastAudiblyAlertedMs());
        Mockito.reset(mRingtonePlayer);

        // 3rd update for summary should not beep
        mAttentionHelper.buzzBeepBlinkLocked(summary, DEFAULT_SIGNALS);
        verifyNeverBeep();
        assertFalse(summary.isInterruptive());
        assertEquals(-1, summary.getLastAudiblyAlertedMs());
    }

    private void triggerAvalancheEvent() throws Exception {
        // Trigger avalanche trigger intent
        final Intent intent = new Intent(Intent.ACTION_AIRPLANE_MODE_CHANGED);
        intent.putExtra("state", false);
        mAvalancheBroadcastReceiver.onReceive(mContext, intent);
        // Wait after avalanche trigger before posting notifications
        // so that notification#getWhen() is not the same value
        Thread.sleep(100);
    }

    @Test
    public void testBeepVolume_politeNotif_exemptEmergency() throws Exception {
        // NOTIFICATION_COOLDOWN_ALL setting is enabled
        Settings.System.putInt(mContext.getContentResolver(),
                Settings.System.NOTIFICATION_COOLDOWN_ALL, 1);

        NotificationRecord r = getBeepyNotification();
        // Grant RECEIVE_EMERGENCY_BROADCAST to notification's package
        when(mPackageManager.checkPermission(eq(permission.RECEIVE_EMERGENCY_BROADCAST),
                eq(r.getSbn().getPackageName()))).thenReturn(PERMISSION_GRANTED);

        initAttentionHelper();

        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        Mockito.reset(mRingtonePlayer);

        // update should beep at 100% volume
        NotificationRecord r2 = getBeepyNotification();
        mAttentionHelper.buzzBeepBlinkLocked(r2, DEFAULT_SIGNALS);
        assertNotEquals(-1, r2.getLastAudiblyAlertedMs());
        verifyBeepVolume(1.0f);

        // 2nd update should beep at 100% volume
        Mockito.reset(mRingtonePlayer);
        mAttentionHelper.buzzBeepBlinkLocked(r2, DEFAULT_SIGNALS);
        assertNotEquals(-1, r2.getLastAudiblyAlertedMs());
        verifyBeepVolume(1.0f);

        verifyAccessibilityEvent(3);
    }

    @Test
    public void testBeepVolume_politeNotif_exemptCallStyle() throws Exception {
        // NOTIFICATION_COOLDOWN_ALL setting is enabled
        Settings.System.putInt(mContext.getContentResolver(),
                Settings.System.NOTIFICATION_COOLDOWN_ALL, 1);
        initAttentionHelper();

        NotificationRecord r = getIncomingCallRecord(mId, false);

        // set up internal state
        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        Mockito.reset(mRingtonePlayer);

        // update should beep at 100% volume
        NotificationRecord r2 = getIncomingCallRecord(mId, false);
        r2.isUpdate = true;
        mAttentionHelper.buzzBeepBlinkLocked(r2, DEFAULT_SIGNALS);
        assertNotEquals(-1, r2.getLastAudiblyAlertedMs());
        verifyBeepVolume(1.0f);

        // 2nd update should beep at 100% volume
        Mockito.reset(mRingtonePlayer);
        mAttentionHelper.buzzBeepBlinkLocked(r2, DEFAULT_SIGNALS);
        assertNotEquals(-1, r2.getLastAudiblyAlertedMs());
        verifyBeepVolume(1.0f);

        verifyAccessibilityEvent(3);
    }

    @Test
    public void testBeepVolume_politeNotif_exemptCategories() throws Exception {
        // NOTIFICATION_COOLDOWN_ALL setting is enabled
        Settings.System.putInt(mContext.getContentResolver(),
                Settings.System.NOTIFICATION_COOLDOWN_ALL, 1);
        initAttentionHelper();

        // CATEGORY_ALARM is exempted
        NotificationRecord r = getBeepyNotification();
        r.getNotification().category = Notification.CATEGORY_ALARM;
        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        Mockito.reset(mRingtonePlayer);

        // update should beep at 100% volume
        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        assertNotEquals(-1, r.getLastAudiblyAlertedMs());
        verifyBeepVolume(1.0f);

        // 2nd update should beep at 100% volume
        Mockito.reset(mRingtonePlayer);
        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        assertNotEquals(-1, r.getLastAudiblyAlertedMs());
        verifyBeepVolume(1.0f);

        // CATEGORY_CAR_WARNING is exempted
        r = getBeepyNotification();
        r.getNotification().category = Notification.CATEGORY_CAR_WARNING;
        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        Mockito.reset(mRingtonePlayer);

        // update should beep at 100% volume
        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        assertNotEquals(-1, r.getLastAudiblyAlertedMs());
        verifyBeepVolume(1.0f);

        // 2nd update should beep at 100% volume
        Mockito.reset(mRingtonePlayer);
        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        assertNotEquals(-1, r.getLastAudiblyAlertedMs());
        verifyBeepVolume(1.0f);

        // CATEGORY_CAR_EMERGENCY is exempted
        r = getBeepyNotification();
        r.getNotification().category = Notification.CATEGORY_CAR_EMERGENCY;
        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        Mockito.reset(mRingtonePlayer);

        // update should beep at 100% volume
        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        assertNotEquals(-1, r.getLastAudiblyAlertedMs());
        verifyBeepVolume(1.0f);

        // 2nd update should beep at 100% volume
        Mockito.reset(mRingtonePlayer);
        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        assertNotEquals(-1, r.getLastAudiblyAlertedMs());
        verifyBeepVolume(1.0f);

        verifyAccessibilityEvent(9);
    }

    @Test
    public void testBeepVolume_politeNotif_justSummaries() throws Exception {
        // NOTIFICATION_COOLDOWN_ALL setting is enabled
        Settings.System.putInt(mContext.getContentResolver(),
                Settings.System.NOTIFICATION_COOLDOWN_ALL, 1);
        initAttentionHelper();

        NotificationRecord summary = getBeepyNotificationRecord("a", GROUP_ALERT_ALL);
        summary.getNotification().flags |= Notification.FLAG_GROUP_SUMMARY;

        // first update at 100% volume
        mAttentionHelper.buzzBeepBlinkLocked(summary, DEFAULT_SIGNALS);
        assertNotEquals(-1, summary.getLastAudiblyAlertedMs());
        verifyBeepVolume(1.0f);
        Mockito.reset(mRingtonePlayer);

        // update should beep at 50% volume
        summary = getBeepyNotificationRecord("a", GROUP_ALERT_ALL);
        summary.getNotification().flags |= Notification.FLAG_GROUP_SUMMARY;
        mAttentionHelper.buzzBeepBlinkLocked(summary, DEFAULT_SIGNALS);
        assertNotEquals(-1, summary.getLastAudiblyAlertedMs());
        verifyBeepVolume(POLITE_VOLUME);
        Mockito.reset(mRingtonePlayer);

        // next update at 0% volume
        int buzzBeepBlink = mAttentionHelper.buzzBeepBlinkLocked(summary, DEFAULT_SIGNALS);
        assertEquals(-1, summary.getLastAudiblyAlertedMs());
        verifyNeverBeep();
        assertThat(buzzBeepBlink).isEqualTo(MetricsEvent.ALERT_MUTED | MUTE_REASON_COOLDOWN);

        verifyAccessibilityEvent(3);
    }

    @Test
    public void testBeepVolume_politeNotif_autogroupSummary() throws Exception {
        // NOTIFICATION_COOLDOWN_ALL setting is enabled
        Settings.System.putInt(mContext.getContentResolver(),
                Settings.System.NOTIFICATION_COOLDOWN_ALL, 1);
        initAttentionHelper();

        // child should beep at 100% volume
        NotificationRecord child = getBeepyNotificationRecord("a", GROUP_ALERT_ALL);
        mAttentionHelper.buzzBeepBlinkLocked(child, DEFAULT_SIGNALS);
        assertNotEquals(-1, child.getLastAudiblyAlertedMs());
        verifyBeepVolume(1.0f);
        Mockito.reset(mRingtonePlayer);

        // summary 0% volume (GROUP_ALERT_CHILDREN)
        NotificationRecord summary = getAutogroupSummaryNotificationRecord(mId, "a",
                GROUP_ALERT_CHILDREN, mUser, mPkg);
        mAttentionHelper.buzzBeepBlinkLocked(summary, DEFAULT_SIGNALS);
        verifyNeverBeep();
        assertFalse(summary.isInterruptive());
        assertEquals(-1, summary.getLastAudiblyAlertedMs());
        Mockito.reset(mRingtonePlayer);

        // next update at 50% volume because autogroup summary was ignored
        mAttentionHelper.buzzBeepBlinkLocked(child, DEFAULT_SIGNALS);
        assertNotEquals(-1, child.getLastAudiblyAlertedMs());
        verifyBeepVolume(POLITE_VOLUME);

        verifyAccessibilityEvent(3);
    }

    @Test
    public void testBeepVolume_politeNotif_applyPerApp() throws Exception {
        // NOTIFICATION_COOLDOWN_ALL setting is enabled
        Settings.System.putInt(mContext.getContentResolver(),
                Settings.System.NOTIFICATION_COOLDOWN_ALL, 1);
        initAttentionHelper();

        NotificationRecord r = getBeepyNotification();

        // set up internal state
        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        Mockito.reset(mRingtonePlayer);

        // Use different channel for next notifications
        mChannel = new NotificationChannel("test2", "test2", IMPORTANCE_DEFAULT);

        // update should beep at 50% volume
        NotificationRecord r2 = getBeepyNotification();
        mAttentionHelper.buzzBeepBlinkLocked(r2, DEFAULT_SIGNALS);
        assertNotEquals(-1, r2.getLastAudiblyAlertedMs());
        verifyBeepVolume(POLITE_VOLUME);

        // 2nd update should beep at 0% volume
        Mockito.reset(mRingtonePlayer);
        int buzzBeepBlink = mAttentionHelper.buzzBeepBlinkLocked(r2, DEFAULT_SIGNALS);
        assertEquals(-1, r2.getLastAudiblyAlertedMs());
        verifyNeverBeep();
        assertThat(buzzBeepBlink).isEqualTo(MetricsEvent.ALERT_MUTED | MUTE_REASON_COOLDOWN);

        // Use different package for next notifications
        NotificationRecord r3 = getNotificationRecord(mId, false /* insistent */, false /* once */,
                true /* noisy */, false /* buzzy*/, false /* lights */, true, true,
                false, null, Notification.GROUP_ALERT_ALL, false, mUser, "anotherPkg");

        // Update from new package should beep at 100% volume
        Mockito.reset(mRingtonePlayer);
        mAttentionHelper.buzzBeepBlinkLocked(r3, DEFAULT_SIGNALS);
        verifyBeepVolume(1.0f);

        verifyAccessibilityEvent(4);
        assertNotEquals(-1, r3.getLastAudiblyAlertedMs());
    }

    @Test
    public void testBeepVolume_politeNotif_applyPerApp_ChannelHasUserSound() throws Exception {
        // NOTIFICATION_COOLDOWN_ALL setting is enabled
        Settings.System.putInt(mContext.getContentResolver(),
                Settings.System.NOTIFICATION_COOLDOWN_ALL, 1);
        initAttentionHelper();

        NotificationRecord r = getBeepyNotification();

        // set up internal state
        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        Mockito.reset(mRingtonePlayer);

        // Use different channel for next notifications
        mChannel = new NotificationChannel("test2", "test2", IMPORTANCE_DEFAULT);
        mChannel.lockFields(NotificationChannel.USER_LOCKED_SOUND);

        // update should beep at 100% volume
        NotificationRecord r2 = getBeepyNotification();
        mAttentionHelper.buzzBeepBlinkLocked(r2, DEFAULT_SIGNALS);
        assertNotEquals(-1, r2.getLastAudiblyAlertedMs());
        verifyBeepVolume(1.0f);

        // 2nd update should beep at 50% volume
        Mockito.reset(mRingtonePlayer);
        mAttentionHelper.buzzBeepBlinkLocked(r2, DEFAULT_SIGNALS);
        assertNotEquals(-1, r2.getLastAudiblyAlertedMs());
        verifyBeepVolume(POLITE_VOLUME);

        // Use different package for next notifications
        mChannel = new NotificationChannel("test3", "test3", IMPORTANCE_DEFAULT);
        NotificationRecord r3 = getNotificationRecord(mId, false /* insistent */, false /* once */,
                true /* noisy */, false /* buzzy*/, false /* lights */, true, true,
                false, null, Notification.GROUP_ALERT_ALL, false, mUser, "anotherPkg");

        // Update from new package should beep at 100% volume
        Mockito.reset(mRingtonePlayer);
        mAttentionHelper.buzzBeepBlinkLocked(r3, DEFAULT_SIGNALS);
        verifyBeepVolume(1.0f);

        verifyAccessibilityEvent(4);
        assertNotEquals(-1, r3.getLastAudiblyAlertedMs());
    }

    @Test
    public void testBeepVolume_politeNotif_groupAlertSummary() throws Exception {
        // NOTIFICATION_COOLDOWN_ALL setting is enabled
        Settings.System.putInt(mContext.getContentResolver(),
                Settings.System.NOTIFICATION_COOLDOWN_ALL, 1);
        initAttentionHelper();

        // child should beep at 0% volume
        NotificationRecord child = getBeepyNotificationRecord("a", GROUP_ALERT_SUMMARY);
        mAttentionHelper.buzzBeepBlinkLocked(child, DEFAULT_SIGNALS);
        verifyNeverBeep();
        assertFalse(child.isInterruptive());
        assertEquals(-1, child.getLastAudiblyAlertedMs());
        Mockito.reset(mRingtonePlayer);

        // child should beep at 0% volume
        child = getBeepyNotificationRecord("a", GROUP_ALERT_SUMMARY);
        mAttentionHelper.buzzBeepBlinkLocked(child, DEFAULT_SIGNALS);
        verifyNeverBeep();
        assertFalse(child.isInterruptive());
        assertEquals(-1, child.getLastAudiblyAlertedMs());
        Mockito.reset(mRingtonePlayer);

        // summary 100% volume (GROUP_ALERT_SUMMARY)
        NotificationRecord summary = getBeepyNotificationRecord("a", GROUP_ALERT_SUMMARY);
        summary.getNotification().flags |= Notification.FLAG_GROUP_SUMMARY;
        mAttentionHelper.buzzBeepBlinkLocked(summary, DEFAULT_SIGNALS);
        assertNotEquals(-1, summary.getLastAudiblyAlertedMs());
        verifyBeepVolume(1.0f);
        Mockito.reset(mRingtonePlayer);

        // next update at 50% volume because only summary was tracked as alerting
        mAttentionHelper.buzzBeepBlinkLocked(summary, DEFAULT_SIGNALS);
        assertNotEquals(-1, summary.getLastAudiblyAlertedMs());
        verifyBeepVolume(POLITE_VOLUME);

        verifyAccessibilityEvent(4);
    }

    @Test
    public void testBeepVolume_politeNotif_groupAlertChildren() throws Exception {
        // NOTIFICATION_COOLDOWN_ALL setting is enabled
        Settings.System.putInt(mContext.getContentResolver(),
                Settings.System.NOTIFICATION_COOLDOWN_ALL, 1);
        initAttentionHelper();

        // summary 0% volume (GROUP_ALERT_CHILDREN)
        NotificationRecord summary = getBeepyNotificationRecord("a", GROUP_ALERT_CHILDREN);
        summary.getNotification().flags |= Notification.FLAG_GROUP_SUMMARY;
        mAttentionHelper.buzzBeepBlinkLocked(summary, DEFAULT_SIGNALS);
        verifyNeverBeep();
        assertFalse(summary.isInterruptive());
        assertEquals(-1, summary.getLastAudiblyAlertedMs());
        Mockito.reset(mRingtonePlayer);

        // child should beep at 100% volume
        NotificationRecord child = getBeepyNotificationRecord("a", GROUP_ALERT_CHILDREN);
        mAttentionHelper.buzzBeepBlinkLocked(child, DEFAULT_SIGNALS);
        assertNotEquals(-1, child.getLastAudiblyAlertedMs());
        verifyBeepVolume(1.0f);
        Mockito.reset(mRingtonePlayer);

        // child should beep at 50% volume
        child = getBeepyNotificationRecord("a", GROUP_ALERT_CHILDREN);
        mAttentionHelper.buzzBeepBlinkLocked(child, DEFAULT_SIGNALS);
        assertNotEquals(-1, child.getLastAudiblyAlertedMs());
        verifyBeepVolume(POLITE_VOLUME);
        Mockito.reset(mRingtonePlayer);

        // child should beep at 0% volume
        mAttentionHelper.buzzBeepBlinkLocked(child, DEFAULT_SIGNALS);
        verifyNeverBeep();
        assertTrue(child.isInterruptive());
        assertEquals(-1, child.getLastAudiblyAlertedMs());

        verifyAccessibilityEvent(4);
    }

    @Test
    public void testVibrationIntensity_politeNotif() throws Exception {
        initAttentionHelper();
        NotificationRecord r = getBuzzyBeepyNotification();

        // set up internal state
        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        verifyDelayedVibrate(r.getVibration());
        VibratorHelper vibratorHelper = mAttentionHelper.getVibratorHelper();
        Mockito.clearInvocations(mVibrator, vibratorHelper);

        // update should buzz at 50% intensity
        r.isUpdate = true;
        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        verify(vibratorHelper, times(1)).scale(any(), eq(POLITE_VOLUME));
        verify(mVibrator, timeout(MAX_VIBRATION_DELAY).times(1)).vibrate(anyInt(), anyString(),
                any(), anyString(), any(VibrationAttributes.class));
        Mockito.clearInvocations(mVibrator, vibratorHelper);

        // 2nd update should buzz at 0% intensity
        int buzzBeepBlink = mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        verifyDelayedNeverVibrate();
        assertThat(buzzBeepBlink).isEqualTo(MetricsEvent.ALERT_MUTED | MUTE_REASON_COOLDOWN);
    }

    @Test
    public void testBuzzOnlyOnScreenUnlock_politeNotif() throws Exception {
        mSetFlagsRule.enableFlags(Flags.FLAG_VIBRATE_WHILE_UNLOCKED);
        // When NOTIFICATION_COOLDOWN_VIBRATE_UNLOCKED setting is enabled
        Settings.System.putInt(mContext.getContentResolver(),
                Settings.System.NOTIFICATION_COOLDOWN_VIBRATE_UNLOCKED, 1);

        initAttentionHelper();
        // And screen is unlocked
        mAttentionHelper.setUserPresent(true);

        NotificationRecord r = getBuzzyBeepyNotification();
        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        // The notification attention should only buzz
        verifyNeverBeep();
        verifyVibrate();
        assertNotEquals(-1, r.getLastAudiblyAlertedMs());
    }

    @Test
    public void testBeepVolume_politeNotif_disabled() throws Exception {

        // When NOTIFICATION_COOLDOWN_ENABLED setting is disabled
        Settings.System.putInt(mContext.getContentResolver(),
                Settings.System.NOTIFICATION_COOLDOWN_ENABLED, 0);

        initAttentionHelper();

        NotificationRecord r = getBeepyNotification();

        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        Mockito.reset(mRingtonePlayer);

        // update should beep at 100% volume
        r.isUpdate = true;
        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        verifyBeepVolume(1.0f);

        // 2nd update should beep at 100% volume
        Mockito.reset(mRingtonePlayer);
        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        verifyBeepVolume(1.0f);

        assertNotEquals(-1, r.getLastAudiblyAlertedMs());
    }

    @Test
    public void testBeepVolume_politeNotif_workProfile() throws Exception {
        final int workProfileUserId = mUser.getIdentifier() + 1;

        // Enable notifications cooldown for work profile
        Settings.System.putIntForUser(mContext.getContentResolver(),
                Settings.System.NOTIFICATION_COOLDOWN_ENABLED, 1, workProfileUserId);

        when(mUserManager.getProfiles(mUser.getIdentifier())).thenReturn(
                List.of(new UserInfo(workProfileUserId, "work_profile", null,
                        UserInfo.FLAG_PROFILE | UserInfo.FLAG_MANAGED_PROFILE,
                        UserInfo.getDefaultUserType(UserInfo.FLAG_MANAGED_PROFILE))));

        initAttentionHelper();

        final NotificationRecord r = getBuzzyBeepyNotification(UserHandle.of(workProfileUserId));

        // set up internal state
        mAttentionHelper.buzzBeepBlinkLocked(r, WORK_PROFILE_SIGNALS);
        assertNotEquals(-1, r.getLastAudiblyAlertedMs());
        Mockito.reset(mRingtonePlayer);

        // update should beep at 50% volume
        r.isUpdate = true;
        mAttentionHelper.buzzBeepBlinkLocked(r, WORK_PROFILE_SIGNALS);
        verifyBeepVolume(POLITE_VOLUME);
        assertNotEquals(-1, r.getLastAudiblyAlertedMs());

        // 2nd update should beep at 0% volume
        Mockito.reset(mRingtonePlayer);
        int buzzBeepBlink = mAttentionHelper.buzzBeepBlinkLocked(r, WORK_PROFILE_SIGNALS);
        verifyNeverBeep();
        assertThat(buzzBeepBlink).isEqualTo(MetricsEvent.ALERT_MUTED | MUTE_REASON_COOLDOWN);

        verifyAccessibilityEvent(2);
        assertEquals(-1, r.getLastAudiblyAlertedMs());
    }

    @Test
    public void testBeepVolume_politeNotif_workProfile_disabled() throws Exception {
        final int workProfileUserId = mUser.getIdentifier() + 1;

        // Disable notifications cooldown for work profile
        Settings.System.putIntForUser(mContext.getContentResolver(),
                Settings.System.NOTIFICATION_COOLDOWN_ENABLED, 0, workProfileUserId);

        when(mUserManager.getProfiles(mUser.getIdentifier())).thenReturn(
                List.of(new UserInfo(workProfileUserId, "work_profile", null,
                        UserInfo.FLAG_PROFILE | UserInfo.FLAG_MANAGED_PROFILE,
                        UserInfo.getDefaultUserType(UserInfo.FLAG_MANAGED_PROFILE))));

        initAttentionHelper();

        final NotificationRecord r = getBuzzyBeepyNotification(UserHandle.of(workProfileUserId));

        mAttentionHelper.buzzBeepBlinkLocked(r, WORK_PROFILE_SIGNALS);
        Mockito.reset(mRingtonePlayer);

        // update should beep at 100% volume
        r.isUpdate = true;
        mAttentionHelper.buzzBeepBlinkLocked(r, WORK_PROFILE_SIGNALS);
        verifyBeepVolume(1.0f);

        // 2nd update should beep at 100% volume
        Mockito.reset(mRingtonePlayer);
        mAttentionHelper.buzzBeepBlinkLocked(r, WORK_PROFILE_SIGNALS);
        verifyBeepVolume(1.0f);

        assertNotEquals(-1, r.getLastAudiblyAlertedMs());
    }

    @Test
    public void testAvalancheStrategyTriggers() throws Exception {
        final int avalancheTimeoutMs = 100;
        mContext.getOrCreateTestableResources().addOverride(
                com.android.internal.R.integer.config_notifAvalancheTimeoutMillis,
                avalancheTimeoutMs);

        initAttentionHelper();

        // Trigger avalanche trigger intents
        for (String intentAction
                : NotificationAttentionHelper.NOTIFICATION_AVALANCHE_TRIGGER_INTENTS) {
            // Set the action and extras to trigger the avalanche strategy
            Intent intent = new Intent(intentAction);
            Pair<String, Boolean> extras =
                    NotificationAttentionHelper.NOTIFICATION_AVALANCHE_TRIGGER_EXTRAS
                        .get(intentAction);
            if (extras != null) {
                intent.putExtra(extras.first, extras.second);
            }
            mAvalancheBroadcastReceiver.onReceive(mContext, intent);
            assertThat(mAttentionHelper.getPolitenessStrategy().isActive()).isTrue();

            // Wait for avalanche timeout
            Thread.sleep(avalancheTimeoutMs + 1);

            // Check that avalanche strategy is inactive
            assertThat(mAttentionHelper.getPolitenessStrategy().isActive()).isFalse();
        }
    }

    @Test
    public void testAvalancheStrategyTriggers_disabledExtras() throws Exception {
        initAttentionHelper();

        for (String intentAction
                : NotificationAttentionHelper.NOTIFICATION_AVALANCHE_TRIGGER_INTENTS) {
            Intent intent = new Intent(intentAction);
            Pair<String, Boolean> extras =
                    NotificationAttentionHelper.NOTIFICATION_AVALANCHE_TRIGGER_EXTRAS
                        .get(intentAction);
            // Test only for intents with extras
            if (extras != null) {
                // Set the action extras to NOT trigger the avalanche strategy
                intent.putExtra(extras.first, !extras.second);
                mAvalancheBroadcastReceiver.onReceive(mContext, intent);
                // Check that avalanche strategy is inactive
                assertThat(mAttentionHelper.getPolitenessStrategy().isActive()).isFalse();
            }
        }
    }

    @Test
    public void testAvalancheStrategyTriggers_nonAvalancheIntents() throws Exception {
        initAttentionHelper();

        // Broadcast intents that are not avalanche triggers
        final Set<String> notAvalancheTriggerIntents = Set.of(
                Intent.ACTION_USER_ADDED,
                Intent.ACTION_SCREEN_ON,
                Intent.ACTION_POWER_CONNECTED
        );
        for (String intentAction : notAvalancheTriggerIntents) {
            Intent intent = new Intent(intentAction);
            mAvalancheBroadcastReceiver.onReceive(mContext, intent);
            // Check that avalanche strategy is inactive
            assertThat(mAttentionHelper.getPolitenessStrategy().isActive()).isFalse();
        }
    }

    @Test
    public void testSoundResetsRankingTime() throws Exception {
        initAttentionHelper();

        NotificationRecord r = getBuzzyBeepyNotification();
        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        assertThat(r.getRankingTimeMs()).isEqualTo(r.getSbn().getPostTime());
    }

    @Test
    public void testAccessibilityEventsEnabledInConfig() throws Exception {
        Resources resources = spy(mContext.getResources());
        when(resources.getBoolean(R.bool.config_enableNotificationAccessibilityEvents))
                .thenReturn(true);
        when(mContext.getResources()).thenReturn(resources);
        initAttentionHelper();
        NotificationRecord r = getBeepyNotification();

        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        verifyAccessibilityEvent(1);
    }

    @Test
    public void testAccessibilityEventsDisabledInConfig() throws Exception {
        Resources resources = spy(mContext.getResources());
        when(resources.getBoolean(R.bool.config_enableNotificationAccessibilityEvents))
                .thenReturn(false);
        when(mContext.getResources()).thenReturn(resources);
        initAttentionHelper();
        NotificationRecord r = getBeepyNotification();

        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        verifyAccessibilityEvent(0);
    }

    @Test
    @EnableFlags(Flags.FLAG_NOTIFICATION_VIBRATION_IN_SOUND_URI)
    public void testVibrationStatsWriter_logWhenVibrate() {
        NotificationChannel ringtoneChannel =
                new NotificationChannel("ringtone", "", IMPORTANCE_HIGH);
        ringtoneChannel.setSound(Settings.System.DEFAULT_NOTIFICATION_URI,
                new AudioAttributes.Builder().setUsage(USAGE_NOTIFICATION_RINGTONE).build());
        ringtoneChannel.enableVibration(true);
        NotificationRecord ringtoneNotification = getCallRecord(1, ringtoneChannel, true);
        mService.addNotification(ringtoneNotification);
        mAttentionHelper.buzzBeepBlinkLocked(ringtoneNotification, DEFAULT_SIGNALS);
        verifyDelayedVibrateLooped();

        verify(mVibrationStatsWriter).logCustomVibrationPatternEventIfNeeded(
                VibrationStatsWriter.VIBRATION_PATTERN_PLAYED,
                RingtoneManager.TYPE_NOTIFICATION, ringtoneNotification.getSound());
    }

    private NotificationRecord getScreeningCallRecord(int id, boolean isStarred) {
        PendingIntent pi =
                PendingIntent.getActivity(
                        mContext, 0, new Intent(), PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder =
                new Builder(mContext, mChannel.getId())
                        .setContentTitle("call")
                        .setSmallIcon(android.R.drawable.sym_def_app_icon)
                        .setStyle(
                                Notification.CallStyle.forScreeningCall(
                                        new Person.Builder().setName("caller").build(), pi, pi));

        Notification n = builder.build();

        StatusBarNotification sbn =
                new StatusBarNotification(mPkg, mPkg, id, mTag, mUid,mPid,
                        n, mUser, null,System.currentTimeMillis());

        NotificationRecord r = new NotificationRecord(mContext, sbn, mChannel);
        if (isStarred) {
            r.setContactAffinity(NotificationRecord.CONTACT_LEVEL_STARRED_CONTACT);
        } else {
            r.setContactAffinity(NotificationRecord.CONTACT_LEVEL_NONE);
        }
        r.setIsRealCallIncomingNotification(false);
        mService.addNotification(r);
        return r;
    }

    private NotificationRecord getIncomingCallRecord(int id, boolean isStarred) {
        PendingIntent pi =
                PendingIntent.getActivity(
                        mContext, 0, new Intent(), PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder =
                new Builder(mContext, mChannel.getId())
                        .setContentTitle("call")
                        .setSmallIcon(android.R.drawable.sym_def_app_icon)
                        .setStyle(
                                Notification.CallStyle.forIncomingCall(
                                        new Person.Builder().setName("caller").build(), pi, pi));

        Notification n = builder.build();

        StatusBarNotification sbn =
                new StatusBarNotification(mPkg, mPkg, id, mTag, mUid,mPid,
                        n, mUser, null,System.currentTimeMillis());

        NotificationRecord r = new NotificationRecord(mContext, sbn, mChannel);
        if (isStarred) {
            r.setContactAffinity(NotificationRecord.CONTACT_LEVEL_STARRED_CONTACT);
        } else {
            r.setContactAffinity(NotificationRecord.CONTACT_LEVEL_NONE);
        }
        r.setIsRealCallIncomingNotification(true);
        mService.addNotification(r);
        return r;
    }

    private NotificationRecord getNonCallStyleRecord(int id, boolean isStarred, String category) {
        Notification.Builder builder =
                new Builder(mContext, mChannel.getId())
                        .setContentTitle("call")
                        .setSmallIcon(android.R.drawable.sym_def_app_icon);
        if (category != null) {
            builder.setCategory(category);
        }
        Notification n = builder.build();
        StatusBarNotification sbn =
                new StatusBarNotification(mPkg, mPkg, id, mTag, mUid,mPid,
                        n, mUser, null,System.currentTimeMillis());

        NotificationRecord r = new NotificationRecord(mContext, sbn, mChannel);
        r.setContactAffinity(
                isStarred
                        ? NotificationRecord.CONTACT_LEVEL_STARRED_CONTACT
                        : NotificationRecord.CONTACT_LEVEL_NONE);
        r.setIsRealCallIncomingNotification(false);
        mService.addNotification(r);
        return r;
    }

    @Test
    @EnableFlags(Flags.FLAG_FAVORITES_INCOMING_CALL_LIGHTS)
    public void testBuzzBeepBlinkLocked_incomingCall_favorite() {
        setupForFancyLights();
        // Ensure that the notification is otherwise non-buzzy/beepy/blinky so that the
        // blink & interruptiveness is solely caused by the priority lights.
        mChannel.setSound(null, null);
        mChannel.setVibrationPattern(null);
        mChannel.enableVibration(false);
        mChannel.enableLights(false);
        NotificationRecord r = getIncomingCallRecord(mId, true);

        int result = mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        assertThat(result & (ALERT_BUZZ | ALERT_BEEP | ALERT_BLINK)).isEqualTo(ALERT_BLINK);
        verify(mPriorityNotificationLight)
                .setFlashing(
                        eq(Color.WHITE), eq(LogicalLight.LIGHT_FLASH_TIMED), eq(500), eq(2000));
        assertThat(r.isInterruptive()).isTrue();
        ExtendedMockito.verify(() -> EventLogTags.writeNotificationAlert(
                eq(r.getKey()), anyInt(), anyInt(), /* blink= */ eq(1), anyInt(), anyInt(),
                anyInt(), eq(NotificationAttentionHelper.LIGHT_REASON_OK)));
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_MESSAGING_LIGHTS)
    public void testBuzzBeepBlinkLocked_incomingCall_favorite_suppressedByDnD() {
        setupForFancyLights();
        // Ensure that the notification is otherwise non-buzzy/beepy/blinky so that the
        // blink & interruptiveness is solely caused by the priority lights.
        mChannel.setSound(null, null);
        mChannel.setVibrationPattern(null);
        mChannel.enableVibration(false);
        mChannel.enableLights(false);
        NotificationRecord r = getIncomingCallRecord(mId, true);
        r.setIntercepted(true);

        int result = mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        assertThat(result & (ALERT_BUZZ | ALERT_BEEP | ALERT_BLINK)).isEqualTo(0);
        verify(mPriorityNotificationLight, never())
                .setFlashing(anyInt(), anyInt(), anyInt(), anyInt());
        assertThat(r.isInterruptive()).isFalse();
        ExtendedMockito.verify(() -> EventLogTags.writeNotificationAlert(
                eq(r.getKey()), anyInt(), anyInt(), /* blink= */ eq(0), anyInt(), anyInt(),
                anyInt(), eq(NotificationAttentionHelper.LIGHT_REASON_DISABLED_DND)));
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_MESSAGING_LIGHTS)
    public void testBuzzBeepBlinkLocked_calls_favorite_obeysListenerHints_all() {
        setupForFancyLights();
        // Ensure that the notification is otherwise non-buzzy/beepy/blinky so that the
        // blink & interruptiveness is solely caused by the priority lights.
        mChannel.setSound(null, null);
        mChannel.setVibrationPattern(null);
        mChannel.enableVibration(false);
        mChannel.enableLights(false);
        NotificationRecord r = getIncomingCallRecord(mId, true);

        int result = mAttentionHelper.buzzBeepBlinkLocked(r,
                new NotificationAttentionHelper.Signals(true,
                        NotificationListenerService.HINT_HOST_DISABLE_EFFECTS));

        assertThat(result & (ALERT_BUZZ | ALERT_BEEP | ALERT_BLINK)).isEqualTo(0);
        verify(mPriorityNotificationLight, never())
                .setFlashing(anyInt(), anyInt(), anyInt(), anyInt());
        assertThat(r.isInterruptive()).isFalse();
        ExtendedMockito.verify(() -> EventLogTags.writeNotificationAlert(
                eq(r.getKey()), anyInt(), anyInt(), /* blink= */ eq(0), anyInt(), anyInt(),
                anyInt(), eq(NotificationAttentionHelper.LIGHT_REASON_LISTENER_HINTS)));
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_MESSAGING_LIGHTS)
    public void testBuzzBeepBlinkLocked_calls_favorite_obeysListenerHints_notifs() {
        setupForFancyLights();
        // Ensure that the notification is otherwise non-buzzy/beepy/blinky so that the
        // blink & interruptiveness is solely caused by the priority lights.
        mChannel.setSound(null, null);
        mChannel.setVibrationPattern(null);
        mChannel.enableVibration(false);
        mChannel.enableLights(false);
        NotificationRecord r = getIncomingCallRecord(mId, true);

        int result = mAttentionHelper.buzzBeepBlinkLocked(r,
                new NotificationAttentionHelper.Signals(true,
                        NotificationListenerService.HINT_HOST_DISABLE_NOTIFICATION_EFFECTS));

        assertThat(result & (ALERT_BUZZ | ALERT_BEEP | ALERT_BLINK)).isEqualTo(ALERT_BLINK);
        verify(mPriorityNotificationLight)
                .setFlashing(
                        eq(Color.WHITE), eq(LogicalLight.LIGHT_FLASH_TIMED), eq(500), eq(2000));
        assertThat(r.isInterruptive()).isTrue();
        ExtendedMockito.verify(() -> EventLogTags.writeNotificationAlert(
                eq(r.getKey()), anyInt(), anyInt(), /* blink= */ eq(1), anyInt(), anyInt(),
                anyInt(), eq(NotificationAttentionHelper.LIGHT_REASON_OK)));
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_MESSAGING_LIGHTS)
    public void testBuzzBeepBlinkLocked_calls_favorite_obeysListenerHints_calls() {
        setupForFancyLights();
        // Ensure that the notification is otherwise non-buzzy/beepy/blinky so that the
        // blink & interruptiveness is solely caused by the priority lights.
        mChannel.setSound(null, null);
        mChannel.setVibrationPattern(null);
        mChannel.enableVibration(false);
        mChannel.enableLights(false);
        NotificationRecord r = getIncomingCallRecord(mId, true);

        int result = mAttentionHelper.buzzBeepBlinkLocked(r,
                new NotificationAttentionHelper.Signals(true,
                        NotificationListenerService.HINT_HOST_DISABLE_CALL_EFFECTS));

        assertThat(result & (ALERT_BUZZ | ALERT_BEEP | ALERT_BLINK)).isEqualTo(0);
        verify(mPriorityNotificationLight, never())
                .setFlashing(anyInt(), anyInt(), anyInt(), anyInt());
        assertThat(r.isInterruptive()).isFalse();
        ExtendedMockito.verify(() -> EventLogTags.writeNotificationAlert(
                eq(r.getKey()), anyInt(), anyInt(), /* blink= */ eq(0), anyInt(), anyInt(),
                anyInt(), eq(NotificationAttentionHelper.LIGHT_REASON_LISTENER_HINTS)));
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_MESSAGING_LIGHTS)
    public void testBuzzBeepBlinkLocked_messaging_favorite() {
        setupForFancyLights();
        // Ensure that the notification is otherwise non-buzzy/beepy/blinky so that the
        // blink & interruptiveness is solely caused by the priority lights.
        NotificationRecord r = getConversationNotificationRecord(mId, false /* insistent */,
                false /* once */, false /* noisy */, false /* buzzy*/, false /* lights */, false,
                false, false, null, Notification.GROUP_ALERT_ALL, false, mUser, "anotherPkg",
                "shortcut");
        r.setContactAffinity(NotificationRecord.CONTACT_LEVEL_STARRED_CONTACT);

        int result = mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        assertThat(result & (ALERT_BUZZ | ALERT_BEEP | ALERT_BLINK)).isEqualTo(ALERT_BLINK);
        verify(mPriorityNotificationLight).pulse(eq(Color.WHITE),
                eq(PRIORITY_LIGHT_PULSE_DURATION_MS));
        assertThat(r.isInterruptive()).isTrue();
        ExtendedMockito.verify(() -> EventLogTags.writeNotificationAlert(
                eq(r.getKey()), anyInt(), anyInt(), /* blink= */ eq(1), anyInt(), anyInt(),
                anyInt(), eq(NotificationAttentionHelper.LIGHT_REASON_OK)));
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_MESSAGING_LIGHTS)
    public void testBuzzBeepBlinkLocked_messaging_summary_favorite() {
        setupForFancyLights();
        // Ensure that the notification is otherwise non-buzzy/beepy/blinky so that the
        // blink & interruptiveness is solely caused by the priority lights.
        NotificationRecord r = getConversationSummaryNotificationRecord(mId, mUser, "anotherPkg",
                "shortcut");
        r.setContactAffinity(NotificationRecord.CONTACT_LEVEL_STARRED_CONTACT);

        int result = mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        assertThat(result & (ALERT_BUZZ | ALERT_BEEP | ALERT_BLINK)).isEqualTo(ALERT_BLINK);
        verify(mPriorityNotificationLight).pulse(eq(Color.WHITE),
                eq(PRIORITY_LIGHT_PULSE_DURATION_MS));
        ExtendedMockito.verify(() -> EventLogTags.writeNotificationAlert(
                eq(r.getKey()), anyInt(), anyInt(), /* blink= */ eq(1), anyInt(), anyInt(),
                anyInt(), eq(NotificationAttentionHelper.LIGHT_REASON_OK)));
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_MESSAGING_LIGHTS)
    public void testBuzzBeepBlinkLocked_messaging_summary_favorite_withNoHistory() {
        setupForFancyLights();
        // Ensure that the notification is otherwise non-buzzy/beepy/blinky so that the
        // blink & interruptiveness is solely caused by the priority lights.
        NotificationRecord r = getConversationSummaryNotificationRecord(mId, mUser, "anotherPkg",
                "shortcut");
        r.setContactAffinity(NotificationRecord.CONTACT_LEVEL_STARRED_CONTACT);
        r.setHasSentValidMsg(false);

        int result = mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        assertThat(result & (ALERT_BUZZ | ALERT_BEEP | ALERT_BLINK)).isEqualTo(0);
        verify(mPriorityNotificationLight, never()).pulse(anyInt(), anyInt());
        ExtendedMockito.verify(() -> EventLogTags.writeNotificationAlert(
                eq(r.getKey()), anyInt(), anyInt(), /* blink= */ eq(0), anyInt(), anyInt(),
                anyInt(), eq(NotificationAttentionHelper.LIGHT_REASON_NOT_ELIGIBLE_NOTIFICATION)));
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_MESSAGING_LIGHTS)
    public void testBuzzBeepBlinkLocked_summary_notConversationChannel_favorite() {
        setupForFancyLights();
        // Ensure that the notification is otherwise non-buzzy/beepy/blinky so that the
        // blink & interruptiveness is solely caused by the priority lights.
        NotificationRecord r = getNotificationRecord(mId, false /* insistent */,
                false /* once */, false /* noisy */, false /* buzzy*/, false /* lights */, false,
                false, false, "grp", Notification.GROUP_ALERT_ALL, false, false, mUser,
                "anotherPkg");
        r.setHasSentValidMsg(true);
        r.getNotification().flags |= FLAG_GROUP_SUMMARY;
        r.setContactAffinity(NotificationRecord.CONTACT_LEVEL_STARRED_CONTACT);

        int result = mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        assertThat(result & (ALERT_BUZZ | ALERT_BEEP | ALERT_BLINK)).isEqualTo(0);
        verify(mPriorityNotificationLight, never()).pulse(anyInt(), anyInt());
        ExtendedMockito.verify(() -> EventLogTags.writeNotificationAlert(
                eq(r.getKey()), anyInt(), anyInt(), /* blink= */ eq(0), anyInt(), anyInt(),
                anyInt(), eq(NotificationAttentionHelper.LIGHT_REASON_NOT_ELIGIBLE_NOTIFICATION)));
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_MESSAGING_LIGHTS)
    public void testBuzzBeepBlinkLocked_messaging_favorite_obeysListenerHints_all() {
        setupForFancyLights();
        // Ensure that the notification is otherwise non-buzzy/beepy/blinky so that the
        // blink & interruptiveness is solely caused by the priority lights.
        NotificationRecord r = getConversationNotificationRecord(mId, false /* insistent */,
                false /* once */, false /* noisy */, false /* buzzy*/, false /* lights */, false,
                false, false, null, Notification.GROUP_ALERT_ALL, false, mUser, "anotherPkg",
                "shortcut");
        r.setContactAffinity(NotificationRecord.CONTACT_LEVEL_STARRED_CONTACT);

        int result = mAttentionHelper.buzzBeepBlinkLocked(r,
                new NotificationAttentionHelper.Signals(true,
                NotificationListenerService.HINT_HOST_DISABLE_EFFECTS));

        assertThat(result & (ALERT_BUZZ | ALERT_BEEP | ALERT_BLINK)).isEqualTo(0);
        verify(mPriorityNotificationLight, never()).pulse(anyInt(), anyInt());
        ExtendedMockito.verify(() -> EventLogTags.writeNotificationAlert(
                eq(r.getKey()), anyInt(), anyInt(), /* blink= */ eq(0), anyInt(), anyInt(),
                anyInt(), eq(NotificationAttentionHelper.LIGHT_REASON_LISTENER_HINTS)));
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_MESSAGING_LIGHTS)
    public void testBuzzBeepBlinkLocked_messaging_favorite_obeysListenerHints_notifs() {
        setupForFancyLights();
        // Ensure that the notification is otherwise non-buzzy/beepy/blinky so that the
        // blink & interruptiveness is solely caused by the priority lights.
        NotificationRecord r = getConversationNotificationRecord(mId, false /* insistent */,
                false /* once */, false /* noisy */, false /* buzzy*/, false /* lights */, false,
                false, false, null, Notification.GROUP_ALERT_ALL, false, mUser, "anotherPkg",
                "shortcut");
        r.setContactAffinity(NotificationRecord.CONTACT_LEVEL_STARRED_CONTACT);

        int result = mAttentionHelper.buzzBeepBlinkLocked(r,
                new NotificationAttentionHelper.Signals(true,
                        NotificationListenerService.HINT_HOST_DISABLE_NOTIFICATION_EFFECTS));

        assertThat(result & (ALERT_BUZZ | ALERT_BEEP | ALERT_BLINK)).isEqualTo(0);
        verify(mPriorityNotificationLight, never()).pulse(anyInt(), anyInt());
        ExtendedMockito.verify(() -> EventLogTags.writeNotificationAlert(
                eq(r.getKey()), anyInt(), anyInt(), /* blink= */ eq(0), anyInt(), anyInt(),
                anyInt(), eq(NotificationAttentionHelper.LIGHT_REASON_LISTENER_HINTS)));
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_MESSAGING_LIGHTS)
    public void testBuzzBeepBlinkLocked_messaging_favorite_obeysListenerHints_calls() {
        setupForFancyLights();
        // Ensure that the notification is otherwise non-buzzy/beepy/blinky so that the
        // blink & interruptiveness is solely caused by the priority lights.
        NotificationRecord r = getConversationNotificationRecord(mId, false /* insistent */,
                false /* once */, false /* noisy */, false /* buzzy*/, false /* lights */, false,
                false, false, null, Notification.GROUP_ALERT_ALL, false, mUser, "anotherPkg",
                "shortcut");
        r.setContactAffinity(NotificationRecord.CONTACT_LEVEL_STARRED_CONTACT);

        int result = mAttentionHelper.buzzBeepBlinkLocked(r,
                new NotificationAttentionHelper.Signals(true,
                        NotificationListenerService.HINT_HOST_DISABLE_CALL_EFFECTS));

        assertThat(result & (ALERT_BUZZ | ALERT_BEEP | ALERT_BLINK)).isEqualTo(ALERT_BLINK);
        verify(mPriorityNotificationLight).pulse(anyInt(), anyInt());
        ExtendedMockito.verify(() -> EventLogTags.writeNotificationAlert(
                eq(r.getKey()), anyInt(), anyInt(), /* blink= */ eq(1), anyInt(), anyInt(),
                anyInt(), eq(NotificationAttentionHelper.LIGHT_REASON_OK)));
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_MESSAGING_LIGHTS)
    public void testBuzzBeepBlinkLocked_messaging_favorite_notIfLightInUse() {
        setupForFancyLights();

        // incoming call has triggered light, insistently
        mChannel.setSound(null, null);
        mChannel.setVibrationPattern(null);
        mChannel.enableVibration(false);
        mChannel.enableLights(false);
        NotificationRecord r = getIncomingCallRecord(mId, true);

        int result = mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        verify(mPriorityNotificationLight)
                .setFlashing(
                        eq(Color.WHITE), eq(LogicalLight.LIGHT_FLASH_TIMED), eq(500), eq(2000));

        // incoming message arrives while light is flashing
        NotificationRecord r2 = getConversationNotificationRecord(mId + 1, false /* insistent */,
                false /* once */, true /* noisy */, false /* buzzy*/, false /* lights */, false,
                false, false, null, Notification.GROUP_ALERT_ALL, false, mUser, "anotherPkg",
                "shortcut");
        r2.setContactAffinity(NotificationRecord.CONTACT_LEVEL_STARRED_CONTACT);

        result = mAttentionHelper.buzzBeepBlinkLocked(r2, DEFAULT_SIGNALS);

        assertThat(result & (ALERT_BUZZ | ALERT_BEEP | ALERT_BLINK)).isEqualTo(ALERT_BEEP);
        verify(mPriorityNotificationLight, never()).pulse(anyInt(), anyInt());
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_MESSAGING_LIGHTS)
    public void testBuzzBeepBlinkLocked_messaging_favorite_obeysCooldown() {
        setupForFancyLights();
        // Ensure that the notification is otherwise non-buzzy/beepy/blinky so that the
        // blink & interruptiveness is solely caused by the priority lights.
        NotificationRecord r = getConversationNotificationRecord(mId, false /* insistent */,
                false /* once */, true /* noisy */, false /* buzzy*/, false /* lights */, false,
                false, false, null, Notification.GROUP_ALERT_ALL, false, mUser, "anotherPkg",
                "shortcut");
        r.setContactAffinity(NotificationRecord.CONTACT_LEVEL_STARRED_CONTACT);

        int result = mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        assertThat(result & (ALERT_BUZZ | ALERT_BEEP | ALERT_BLINK))
                .isEqualTo(ALERT_BEEP | ALERT_BLINK);
        verify(mPriorityNotificationLight).pulse(eq(Color.WHITE),
                eq(PRIORITY_LIGHT_PULSE_DURATION_MS));
        Mockito.clearInvocations(mPriorityNotificationLight);

        // update should also flash
        r.isUpdate = true;
        result = mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        assertThat(result & (ALERT_BUZZ | ALERT_BEEP | ALERT_BLINK))
                .isEqualTo(ALERT_BEEP | ALERT_BLINK);
        verify(mPriorityNotificationLight).pulse(eq(Color.WHITE),
                eq(PRIORITY_LIGHT_PULSE_DURATION_MS));
        Mockito.clearInvocations(mPriorityNotificationLight);

        // 2nd update should not flash
        result = mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);
        verifyNeverLights();
        verify(mPriorityNotificationLight, never())
                .setFlashing(anyInt(), anyInt(), anyInt(), anyInt());
        verify(mPriorityNotificationLight, never()).pulse(anyInt(), anyInt());
        assertThat(result & (ALERT_BUZZ | ALERT_BEEP | ALERT_BLINK)).isEqualTo(0);
    }

    @Test
    @EnableFlags(Flags.FLAG_FAVORITES_INCOMING_CALL_LIGHTS)
    public void testBuzzBeepBlinkLocked_notRealIncomingCall_noPriorityLight() {
        setupForFancyLights();
        NotificationRecord r = getIncomingCallRecord(mId, true);
        r.setIsRealCallIncomingNotification(false);

        int result = mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        assertThat(result & ALERT_BLINK).isEqualTo(0);
        ExtendedMockito.verify(() -> EventLogTags.writeNotificationAlert(
                eq(r.getKey()), anyInt(), anyInt(), /* blink= */ eq(0), anyInt(), anyInt(),
                anyInt(), eq(NotificationAttentionHelper.LIGHT_REASON_NOT_ELIGIBLE_NOTIFICATION)));
    }

    @Test
    @EnableFlags(Flags.FLAG_FAVORITES_INCOMING_CALL_LIGHTS)
    public void testBuzzBeepBlinkLocked_suppressedLights_noPriorityLight() {
        setupForFancyLights();
        NotificationRecord r = getIncomingCallRecord(mId, true);
        r.setSuppressedVisualEffects(SUPPRESSED_EFFECT_LIGHTS);

        int result = mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        assertThat(result & ALERT_BLINK).isEqualTo(0);
        ExtendedMockito.verify(() -> EventLogTags.writeNotificationAlert(
                eq(r.getKey()), anyInt(), anyInt(), /* blink= */ eq(0), anyInt(), anyInt(),
                anyInt(), eq(NotificationAttentionHelper.LIGHT_REASON_SUPPRESSED_EFFECT)));
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_MESSAGING_LIGHTS)
    public void testBuzzBeepBlinkLocked_suppressedLights_messaging_noPriorityLight() {
        setupForFancyLights();
        NotificationRecord r = getConversationNotificationRecord(mId, false /* insistent */,
                false /* once */, false /* noisy */, false /* buzzy*/, false /* lights */, true,
                true, false, null, Notification.GROUP_ALERT_ALL, false, mUser, "anotherPkg",
                "shortcut");
        r.setContactAffinity(NotificationRecord.CONTACT_LEVEL_STARRED_CONTACT);
        r.setSuppressedVisualEffects(SUPPRESSED_EFFECT_LIGHTS);

        int result = mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        assertThat(result & ALERT_BLINK).isEqualTo(0);
        ExtendedMockito.verify(() -> EventLogTags.writeNotificationAlert(
                eq(r.getKey()), anyInt(), anyInt(), /* blink= */ eq(0), anyInt(), anyInt(),
                anyInt(), eq(NotificationAttentionHelper.LIGHT_REASON_SUPPRESSED_EFFECT)));
    }

    @Test
    @EnableFlags(Flags.FLAG_FAVORITES_INCOMING_CALL_LIGHTS)
    public void testBuzzBeepBlinkLocked_incomingCallFavorite_lightPulseDisabled_stillFlashes() {
        Settings.System.putInt(mContext.getContentResolver(),
                Settings.System.NOTIFICATION_LIGHT_PULSE, 0);
        setupForFancyLights();
        NotificationRecord r = getIncomingCallRecord(mId, true);

        int result = mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        assertThat(result & ALERT_BLINK).isEqualTo(ALERT_BLINK);
        verify(mPriorityNotificationLight).setFlashing(anyInt(), anyInt(), anyInt(), anyInt());
        ExtendedMockito.verify(() -> EventLogTags.writeNotificationAlert(
                eq(r.getKey()), anyInt(), anyInt(), /* blink= */ eq(1), anyInt(), anyInt(),
                anyInt(), eq(NotificationAttentionHelper.LIGHT_REASON_OK)));
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_MESSAGING_LIGHTS)
    public void testBuzzBeepBlinkLocked_messagingFavorite_lightPulseDisabled_stillFlashes() {
        Settings.System.putInt(mContext.getContentResolver(),
                Settings.System.NOTIFICATION_LIGHT_PULSE, 0);
        setupForFancyLights();
        NotificationRecord r = getConversationNotificationRecord(mId, false /* insistent */,
                false /* once */, false /* noisy */, false /* buzzy*/, false /* lights */, true,
                true, false, null, Notification.GROUP_ALERT_ALL, false, mUser, "anotherPkg",
                "shortcut");
        r.setContactAffinity(NotificationRecord.CONTACT_LEVEL_STARRED_CONTACT);

        int result = mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        assertThat(result & ALERT_BLINK).isEqualTo(ALERT_BLINK);
        verify(mPriorityNotificationLight).pulse(eq(Color.WHITE),
                eq(PRIORITY_LIGHT_PULSE_DURATION_MS));
        ExtendedMockito.verify(() -> EventLogTags.writeNotificationAlert(
                eq(r.getKey()), anyInt(), anyInt(), /* blink= */ eq(1), anyInt(), anyInt(),
                anyInt(), eq(NotificationAttentionHelper.LIGHT_REASON_OK)));
    }

    @Test
    @EnableFlags({Flags.FLAG_FAVORITES_INCOMING_CALL_LIGHTS,
            android.app.Flags.FLAG_ENABLE_INCOMING_CALL_LIGHT_COLORS})
    public void testBuzzBeepBlinkLocked_incomingCall_favorite_customColor() {
        setupForFancyLights();
        NotificationRecord r = getIncomingCallRecord(mId, true);
        r.setContactColor(ContactsContract.COLOR_RED);

        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        verify(mPriorityNotificationLight)
                .setFlashing(eq(Color.RED), anyInt(), anyInt(), anyInt());
    }

    @Test
    @EnableFlags({android.app.Flags.FLAG_MESSAGING_LIGHTS,
            android.app.Flags.FLAG_ENABLE_INCOMING_CALL_LIGHT_COLORS})
    public void testBuzzBeepBlinkLocked_messaging_favorite_customColor() {
        setupForFancyLights();
        NotificationRecord r = getConversationNotificationRecord(mId, false /* insistent */,
                false /* once */, false /* noisy */, false /* buzzy*/, false /* lights */, true,
                true, false, null, Notification.GROUP_ALERT_ALL, false, mUser, "anotherPkg",
                "shortcut");
        r.setContactColor(ContactsContract.COLOR_RED);
        r.setContactAffinity(NotificationRecord.CONTACT_LEVEL_STARRED_CONTACT);

        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        verify(mPriorityNotificationLight).pulse(eq(Color.RED),
                eq(PRIORITY_LIGHT_PULSE_DURATION_MS));
    }

    @Test
    @EnableFlags({Flags.FLAG_FAVORITES_INCOMING_CALL_LIGHTS,
            android.app.Flags.FLAG_ENABLE_INCOMING_CALL_LIGHT_COLORS})
    public void testBuzzBeepBlinkLocked_incomingCall_favorite_defaultColor() {
        setupForFancyLights();
        NotificationRecord r = getIncomingCallRecord(mId, true);
        // No call to r.setContactColor();

        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        verify(mPriorityNotificationLight)
                .setFlashing(eq(Color.WHITE), anyInt(), anyInt(), anyInt());
    }

    @Test
    @EnableFlags({android.app.Flags.FLAG_MESSAGING_LIGHTS,
            android.app.Flags.FLAG_ENABLE_INCOMING_CALL_LIGHT_COLORS})
    public void testBuzzBeepBlinkLocked_messaging_favorite_defaultColor() {
        setupForFancyLights();
        NotificationRecord r = getConversationNotificationRecord(mId, false /* insistent */,
                false /* once */, false /* noisy */, false /* buzzy*/, false /* lights */, true,
                true, false, null, Notification.GROUP_ALERT_ALL, false, mUser, "anotherPkg",
                "shortcut");
        r.setContactAffinity(NotificationRecord.CONTACT_LEVEL_STARRED_CONTACT);
        // No call to r.setContactColor();

        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        verify(mPriorityNotificationLight).pulse(eq(Color.WHITE),
                eq(PRIORITY_LIGHT_PULSE_DURATION_MS));
    }

    @Test
    @EnableFlags({Flags.FLAG_FAVORITES_INCOMING_CALL_LIGHTS,
            android.app.Flags.FLAG_ENABLE_INCOMING_CALL_LIGHT_COLORS})
    public void testBuzzBeepBlinkLocked_incomingCall_favorite_invalidColorUsesDefault() {
        setupForFancyLights();
        NotificationRecord r = getIncomingCallRecord(mId, true);
        r.setContactColor("a fake color");

        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        verify(mPriorityNotificationLight)
                .setFlashing(eq(Color.WHITE), anyInt(), anyInt(), anyInt());
    }

    @Test
    @EnableFlags({android.app.Flags.FLAG_MESSAGING_LIGHTS,
            android.app.Flags.FLAG_ENABLE_INCOMING_CALL_LIGHT_COLORS})
    public void testBuzzBeepBlinkLocked_messaging_favorite_invalidColorUsesDefault() {
        setupForFancyLights();
        NotificationRecord r = getConversationNotificationRecord(mId, false /* insistent */,
                false /* once */, false /* noisy */, false /* buzzy*/, false /* lights */, true,
                true, false, null, Notification.GROUP_ALERT_ALL, false, mUser, "anotherPkg",
                "shortcut");
        r.setContactColor("a fake color");
        r.setContactAffinity(NotificationRecord.CONTACT_LEVEL_STARRED_CONTACT);

        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        verify(mPriorityNotificationLight).pulse(eq(Color.WHITE),
                eq(PRIORITY_LIGHT_PULSE_DURATION_MS));
    }

    @Test
    @EnableFlags({Flags.FLAG_FAVORITES_INCOMING_CALL_LIGHTS,
            android.app.Flags.FLAG_ENABLE_INCOMING_CALL_LIGHT_COLORS})
    @DisableFlags(android.app.Flags.FLAG_MESSAGING_LIGHTS)
    public void testBuzzBeepBlinkLocked_incomingCall_favorite_noColor() {
        setupForFancyLights();
        NotificationRecord r = getIncomingCallRecord(mId, true);
        r.setContactColor(ContactsContract.COLOR_NONE);

        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        verify(mPriorityNotificationLight, never())
                .setFlashing(anyInt(), anyInt(), anyInt(), anyInt());
    }

    @Test
    @EnableFlags(Flags.FLAG_FAVORITES_INCOMING_CALL_LIGHTS)
    public void testBuzzBeepBlinkLocked_incomingCall_notFavorite() {
        setupForFancyLights();
        // Ensure that the notification is otherwise non-buzzy/beepy/blinky so that the
        // interruptiveness is solely caused by the priority lights.
        mChannel.setSound(null, null);
        mChannel.setVibrationPattern(null);
        mChannel.enableVibration(false);
        mChannel.enableLights(false);
        NotificationRecord r = getIncomingCallRecord(mId, false);

        int result = mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        assertThat(result & ALERT_BLINK).isEqualTo(0);
        verify(mPriorityNotificationLight, never())
                .setFlashing(anyInt(), anyInt(), anyInt(), anyInt());
        assertThat(r.isInterruptive()).isFalse();
        ExtendedMockito.verify(() -> EventLogTags.writeNotificationAlert(
                eq(r.getKey()), anyInt(), anyInt(), /* blink= */ eq(0), anyInt(), anyInt(),
                anyInt(), eq(NotificationAttentionHelper.LIGHT_REASON_NOT_FAVORITE)));
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_MESSAGING_LIGHTS)
    public void testBuzzBeepBlinkLocked_messaging_notFavorite() {
        setupForFancyLights();
        // Ensure that the notification is otherwise non-buzzy/beepy/blinky so that the
        // interruptiveness is solely caused by the priority lights.
        NotificationRecord r = getConversationNotificationRecord(mId, false /* insistent */,
                false /* once */, false /* noisy */, false /* buzzy*/, false /* lights */, false,
                false, false, null, Notification.GROUP_ALERT_ALL, false, mUser, "anotherPkg",
                "shortcut");

        int result = mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        assertThat(result & ALERT_BLINK).isEqualTo(0);
        verify(mPriorityNotificationLight, never()).pulse(anyInt(), anyInt());
        assertThat(r.isInterruptive()).isFalse();
        ExtendedMockito.verify(() -> EventLogTags.writeNotificationAlert(
                eq(r.getKey()), anyInt(), anyInt(), /* blink= */ eq(0), anyInt(), anyInt(),
                anyInt(), eq(NotificationAttentionHelper.LIGHT_REASON_NOT_FAVORITE)));
    }

    @Test
    @EnableFlags(Flags.FLAG_FAVORITES_INCOMING_CALL_LIGHTS)
    public void testEvaluateLatePriorityLightLocked_incomingCall_favorite_screenOff() {
        setupForFancyLights();
        NotificationRecord r = getIncomingCallRecord(mId, true);

        mAttentionHelper.evaluateLatePriorityLightLocked(r, DEFAULT_SIGNALS);

        verify(mPriorityNotificationLight)
                .setFlashing(
                        eq(Color.WHITE), eq(LogicalLight.LIGHT_FLASH_TIMED), eq(500), eq(2000));
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_MESSAGING_LIGHTS)
    public void testEvaluateLatePriorityLightLocked_messaging_favorite_screenOff() {
        setupForFancyLights();
        NotificationRecord r = getConversationNotificationRecord(mId, false /* insistent */,
                false /* once */, false /* noisy */, false /* buzzy*/, false /* lights */, true,
                true, false, null, Notification.GROUP_ALERT_ALL, false, mUser, "anotherPkg",
                "shortcut");
        r.setContactAffinity(NotificationRecord.CONTACT_LEVEL_STARRED_CONTACT);

        mAttentionHelper.evaluateLatePriorityLightLocked(r, DEFAULT_SIGNALS);

        verify(mPriorityNotificationLight).pulse(eq(Color.WHITE),
                eq(PRIORITY_LIGHT_PULSE_DURATION_MS));
    }

    @Test
    @EnableFlags(Flags.FLAG_FAVORITES_INCOMING_CALL_LIGHTS)
    public void testEvaluateLatePriorityLightLocked_incomingCall_notFavorite() {
        setupForFancyLights();
        NotificationRecord r = getIncomingCallRecord(mId, false);

        mAttentionHelper.evaluateLatePriorityLightLocked(r, DEFAULT_SIGNALS);

        verify(mPriorityNotificationLight, never())
                .setFlashing(anyInt(), anyInt(), anyInt(), anyInt());
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_MESSAGING_LIGHTS)
    public void testEvaluateLatePriorityLightLocked_incomingCall_favoriteAndDndBypass() {
        setupForFancyLights();

        // notification arrives as not a favorite and intercepted by DND
        Uri lookupUri = Uri.withAppendedPath(
                ContactsContract.Contacts.CONTENT_LOOKUP_URI, "1");
        NotificationRecord r = getIncomingCallRecord(mId, false);
        ArrayList<String> people = new ArrayList<>();
        people.add(lookupUri.toString());
        r.getSbn().getNotification().extras.putStringArrayList(Notification.EXTRA_PEOPLE_LIST,
                people);
        r.setIntercepted(true);
        mService.addNotification(r);
        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        // after querying contacts, we know it's a favorite
        TestContactsHelper contactsHelper = new TestContactsHelper();
        contactsHelper.setupQueryBehavior(lookupUri, 1, "testlookupkey", true, true,
                ContactsContract.COLOR_GREEN, ContactsContract.FLAG_COLOR_ENABLED_FOR_CALLS);

        ValidateNotificationPeople vnp = new ValidateNotificationPeople();
        vnp.initForTests(contactsHelper.getContext(), mock(NotificationUsageStats.class),
                new LruCache<>(5));
        RankingReconsideration rr = vnp.validatePeople(contactsHelper.getContext(), r);
        ValidateNotificationPeople.PeopleRankingReconsideration
                prr = (ValidateNotificationPeople.PeopleRankingReconsideration) rr;
        prr.work();
        Message message = new Message();
        message.obj = prr;

        // we don't need to do any setup for the DND change because the mock for
        // ContextualModeManagerService will return 'not intercepted' by default

        mService.handleRankingReconsideration(message);

        // light should trigger, but only once
        ExtendedMockito.verify(() -> EventLogTags.writeNotificationAlert(
                eq(r.getKey()), anyInt(), anyInt(), /* blink= */ eq(1), anyInt(), anyInt(),
                anyInt(), eq(NotificationAttentionHelper.LIGHT_REASON_OK)));
        verify(mPriorityNotificationLight, times(1))
                .setFlashing(
                        eq(Color.GREEN), eq(LogicalLight.LIGHT_FLASH_TIMED), eq(500), eq(2000));
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_MESSAGING_LIGHTS)
    public void testEvaluateLatePriorityLightLocked_message_favoriteAndDndBypass() {
        setupForFancyLights();

        // notification arrives as not a favorite and intercepted by DND
        Uri lookupUri = Uri.withAppendedPath(
                ContactsContract.Contacts.CONTENT_LOOKUP_URI, "1");
        NotificationRecord r = getConversationNotificationRecord(mId, false /* insistent */,
                false /* once */, false /* noisy */, false /* buzzy*/, false /* lights */, false,
                false, false, null, Notification.GROUP_ALERT_ALL, false, mUser, "anotherPkg",
                "shortcut");
        ArrayList<String> people = new ArrayList<>();
        people.add(lookupUri.toString());
        r.getSbn().getNotification().extras.putStringArrayList(Notification.EXTRA_PEOPLE_LIST,
                people);
        r.setIntercepted(true);
        mService.addNotification(r);
        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        // after querying contacts, we know it's a favorite
        TestContactsHelper contactsHelper = new TestContactsHelper();
        contactsHelper.setupQueryBehavior(lookupUri, 1, "testlookupkey", true, true,
                ContactsContract.COLOR_GREEN, ContactsContract.FLAG_COLOR_ENABLED_FOR_MESSAGES);

        ValidateNotificationPeople vnp = new ValidateNotificationPeople();
        vnp.initForTests(contactsHelper.getContext(), mock(NotificationUsageStats.class),
                new LruCache<>(5));
        RankingReconsideration rr = vnp.validatePeople(contactsHelper.getContext(), r);
        ValidateNotificationPeople.PeopleRankingReconsideration
                prr = (ValidateNotificationPeople.PeopleRankingReconsideration) rr;
        prr.work();
        Message message = new Message();
        message.obj = prr;

        // we don't need to do any setup for the DND change because the mock for
        // ContextualModeManagerService will return 'not intercepted' by default

        mService.handleRankingReconsideration(message);

        // light should trigger, but only once
        ExtendedMockito.verify(() -> EventLogTags.writeNotificationAlert(
                eq(r.getKey()), anyInt(), anyInt(), /* blink= */ eq(1), anyInt(), anyInt(),
                anyInt(), eq(NotificationAttentionHelper.LIGHT_REASON_OK)));
        verify(mPriorityNotificationLight, times(1)).pulse(eq(Color.GREEN),
                eq(PRIORITY_LIGHT_PULSE_DURATION_MS));
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_MESSAGING_LIGHTS)
    public void testEvaluateLatePriorityLightLocked_messsaging_notFavorite() {
        setupForFancyLights();
        NotificationRecord r = getConversationNotificationRecord(mId, false /* insistent */,
                false /* once */, false /* noisy */, false /* buzzy*/, false /* lights */, true,
                true, false, null, Notification.GROUP_ALERT_ALL, false, mUser, "anotherPkg",
                "shortcut");

        mAttentionHelper.evaluateLatePriorityLightLocked(r, DEFAULT_SIGNALS);

        verify(mPriorityNotificationLight, never()).pulse(anyInt(), anyInt());
    }

    @Test
    @EnableFlags(Flags.FLAG_FAVORITES_INCOMING_CALL_LIGHTS)
    public void testEvaluateLatePriorityLightLocked_incomingCall_favorite_disabledSettings() {
        Settings.Secure.putInt(
                mContext.getContentResolver(),
                Settings.Secure.LIGHT_ANIMATION_FAVORITE_CALLS_ENABLED,
                0);

        initAttentionHelper();

        mAttentionHelper.setScreenOn(false);
        mAttentionHelper.setUserPresent(false);

        NotificationRecord r = getIncomingCallRecord(mId, true);

        mAttentionHelper.evaluateLatePriorityLightLocked(r, DEFAULT_SIGNALS);

        verify(mPriorityNotificationLight, never())
                .setFlashing(anyInt(), anyInt(), anyInt(), anyInt());
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_MESSAGING_LIGHTS)
    public void testEvaluateLatePriorityLightLocked_messaging_favorite_disabledSettings() {
        Settings.Secure.putInt(
                mContext.getContentResolver(),
                Settings.Secure.LIGHT_ANIMATION_FAVORITE_MESSAGES_ENABLED,
                0);

        initAttentionHelper();

        mAttentionHelper.setScreenOn(false);
        mAttentionHelper.setUserPresent(false);

        NotificationRecord r = getConversationNotificationRecord(mId, false /* insistent */,
                false /* once */, false /* noisy */, false /* buzzy*/, false /* lights */, true,
                true, false, null, Notification.GROUP_ALERT_ALL, false, mUser, "anotherPkg",
                "shortcut");
        r.setContactAffinity(NotificationRecord.CONTACT_LEVEL_STARRED_CONTACT);

        mAttentionHelper.evaluateLatePriorityLightLocked(r, DEFAULT_SIGNALS);

        verify(mPriorityNotificationLight, never()).pulse(anyInt(), anyInt());
    }

    @Test
    @EnableFlags(Flags.FLAG_FAVORITES_INCOMING_CALL_LIGHTS)
    public void testEvaluateLatePriorityLightLocked_incomingCall_favorite_userPresent() {
        Settings.Secure.putInt(
                mContext.getContentResolver(),
                Settings.Secure.LIGHT_ANIMATION_FAVORITE_CALLS_ENABLED,
                1);

        initAttentionHelper();

        mAttentionHelper.setScreenOn(true);
        mAttentionHelper.setUserPresent(true);

        NotificationRecord r = getIncomingCallRecord(mId, true);

        mAttentionHelper.evaluateLatePriorityLightLocked(r, DEFAULT_SIGNALS);

        verify(mPriorityNotificationLight)
                .setFlashing(anyInt(), anyInt(), anyInt(), anyInt());
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_MESSAGING_LIGHTS)
    public void testEvaluateLatePriorityLightLocked_messaging_favorite_userPresent() {
        setupForFancyLights();

        mAttentionHelper.setScreenOn(true);
        mAttentionHelper.setUserPresent(true);

        NotificationRecord r = getConversationNotificationRecord(mId, false /* insistent */,
                false /* once */, false /* noisy */, false /* buzzy*/, false /* lights */, true,
                true, false, null, Notification.GROUP_ALERT_ALL, false, mUser, "anotherPkg",
                "shortcut");
        r.setContactAffinity(NotificationRecord.CONTACT_LEVEL_STARRED_CONTACT);

        mAttentionHelper.evaluateLatePriorityLightLocked(r, DEFAULT_SIGNALS);

        verify(mPriorityNotificationLight).pulse(eq(Color.WHITE),
                eq(PRIORITY_LIGHT_PULSE_DURATION_MS));
    }

    @Test
    @EnableFlags(Flags.FLAG_FAVORITES_INCOMING_CALL_LIGHTS)
    public void testEvaluateLateCallLightLocked_stopLight() {
        setupForFancyLights();
        NotificationRecord r = getIncomingCallRecord(mId, true);

        // Start light
        mAttentionHelper.evaluateLatePriorityLightLocked(r, DEFAULT_SIGNALS);
        verify(mPriorityNotificationLight)
                .setFlashing(
                        eq(Color.WHITE), eq(LogicalLight.LIGHT_FLASH_TIMED), eq(500), eq(2000));

        // Stop light
        mAttentionHelper.setInCallStateOffHook(true);
        mAttentionHelper.updateLightsLocked(NotificationAttentionHelper.LIGHT_REASON_IN_CALL);

        verify(mPriorityNotificationLight, atLeastOnce()).turnOff();
    }

    @Test
    @EnableFlags(Flags.FLAG_FAVORITES_INCOMING_CALL_LIGHTS)
    public void testCallLight_UpdateToScreeningCallCancelsLight() {
        setupForFancyLights();

        // 1. Initial valid call notification
        NotificationRecord r = getIncomingCallRecord(mId, true);
        mAttentionHelper.evaluateLatePriorityLightLocked(r, DEFAULT_SIGNALS);
        verify(mPriorityNotificationLight)
                .setFlashing(
                        eq(Color.WHITE), eq(LogicalLight.LIGHT_FLASH_TIMED), eq(500), eq(2000));

        // 2. Update to screening call
        NotificationRecord screeningCall = getScreeningCallRecord(mId, true);
        mAttentionHelper.evaluateLatePriorityLightLocked(screeningCall, DEFAULT_SIGNALS);

        // Light should turn off because it's no longer an incoming call
        verify(mPriorityNotificationLight, atLeastOnce()).turnOff();
    }

    @Test
    @EnableFlags(Flags.FLAG_FAVORITES_INCOMING_CALL_LIGHTS)
    public void testCallLight_UpdateToIncomingCallDoesNotRestartLight() {
        setupForFancyLights();

        // 1. Initial valid call notification
        NotificationRecord r = getIncomingCallRecord(mId, true);
        mAttentionHelper.evaluateLatePriorityLightLocked(r, DEFAULT_SIGNALS);
        verify(mPriorityNotificationLight)
                .setFlashing(
                        eq(Color.WHITE), eq(LogicalLight.LIGHT_FLASH_TIMED), eq(500), eq(2000));

        Mockito.reset(mPriorityNotificationLight);

        // 2. Update with another incoming call notification
        NotificationRecord r2 = getIncomingCallRecord(mId, true);
        mAttentionHelper.evaluateLatePriorityLightLocked(r2, DEFAULT_SIGNALS);

        // Light should NOT be restarted (flashing again)
        verify(mPriorityNotificationLight, never())
                .setFlashing(anyInt(), anyInt(), anyInt(), anyInt());
    }

    @Test
    @EnableFlags(Flags.FLAG_FAVORITES_INCOMING_CALL_LIGHTS)
    public void testCallLight_MissedCallCancelsLight() {
        setupForFancyLights();

        // 1. Initial valid call notification
        NotificationRecord r = getIncomingCallRecord(mId, true);
        mAttentionHelper.evaluateLatePriorityLightLocked(r, DEFAULT_SIGNALS);
        verify(mPriorityNotificationLight)
                .setFlashing(
                        eq(Color.WHITE), eq(LogicalLight.LIGHT_FLASH_TIMED), eq(500), eq(2000));

        Mockito.reset(mPriorityNotificationLight);

        // 2. Update with Missed Call category
        NotificationRecord missedCall =
                getNonCallStyleRecord(mId, true, Notification.CATEGORY_MISSED_CALL);
        mAttentionHelper.evaluateLatePriorityLightLocked(missedCall, DEFAULT_SIGNALS);

        // Light should turn off because missed call clears cache
        verify(mPriorityNotificationLight).turnOff();
    }

    @Test
    @EnableFlags(Flags.FLAG_FAVORITES_INCOMING_CALL_LIGHTS)
    public void testBuzzBeepBlinkLocked_silentUpdate_lightDoesNotStop() {
        setupForFancyLights();

        // First, start lights
        NotificationRecord r1 = getIncomingCallRecord(mId, true);
        mAttentionHelper.buzzBeepBlinkLocked(r1, DEFAULT_SIGNALS);
        verify(mPriorityNotificationLight, times(1))
                .setFlashing(
                        eq(Color.WHITE), eq(LogicalLight.LIGHT_FLASH_TIMED), eq(500), eq(2000));

        Mockito.reset(mPriorityNotificationLight);

        // Then, a silent update with same conditions
        NotificationRecord r2 = getIncomingCallRecord(mId, true);
        r2.isUpdate = true;
        r2.getNotification().flags |= Notification.FLAG_ONLY_ALERT_ONCE;
        mAttentionHelper.buzzBeepBlinkLocked(r2, DEFAULT_SIGNALS);

        // Light should neither flash again nor turn off
        verify(mPriorityNotificationLight, never())
                .setFlashing(anyInt(), anyInt(), anyInt(), anyInt());
        verify(mPriorityNotificationLight, never()).turnOff();
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_MESSAGING_LIGHTS)
    public void testBuzzBeepBlinkLocked_silentUpdate_messaging_lightDoesNotStop() {
        setupForFancyLights();

        // First, start lights
        NotificationRecord r1 = getConversationNotificationRecord(mId, false /* insistent */,
                false /* once */, false /* noisy */, false /* buzzy*/, false /* lights */, true,
                true, false, null, Notification.GROUP_ALERT_ALL, false, mUser, "anotherPkg",
                "shortcut");
        r1.setContactAffinity(NotificationRecord.CONTACT_LEVEL_STARRED_CONTACT);
        mAttentionHelper.buzzBeepBlinkLocked(r1, DEFAULT_SIGNALS);
        verify(mPriorityNotificationLight).pulse(eq(Color.WHITE),
                eq(PRIORITY_LIGHT_PULSE_DURATION_MS));

        Mockito.reset(mPriorityNotificationLight);

        // Then, a silent update with same conditions
        NotificationRecord r2 = getConversationNotificationRecord(mId, false /* insistent */,
                false /* once */, false /* noisy */, false /* buzzy*/, false /* lights */, true,
                true, false, null, Notification.GROUP_ALERT_ALL, false, mUser, "anotherPkg",
                "shortcut");
        r2.setContactAffinity(NotificationRecord.CONTACT_LEVEL_STARRED_CONTACT);
        r2.isUpdate = true;
        r2.getNotification().flags |= Notification.FLAG_ONLY_ALERT_ONCE;
        mAttentionHelper.buzzBeepBlinkLocked(r2, DEFAULT_SIGNALS);

        // Light should neither flash again nor turn off
        verify(mPriorityNotificationLight, never()).pulse(anyInt(), anyInt());
        verify(mPriorityNotificationLight, never()).turnOff();
    }

    @Test
    @EnableFlags(Flags.FLAG_FAVORITES_INCOMING_CALL_LIGHTS)
    public void testBuzzBeepBlinkLocked_silentUpdate_afterLightStopped_lightDoesNotRestart() {
        setupForFancyLights();

        // First notification -> starts lights.
        NotificationRecord r1 = getIncomingCallRecord(mId, true);
        mAttentionHelper.buzzBeepBlinkLocked(r1, DEFAULT_SIGNALS);
        verify(mPriorityNotificationLight).setFlashing(anyInt(), anyInt(), anyInt(), anyInt());

        // Attention effects are cleared (e.g. volume down pressed) -> stops lights.
        mAttentionHelper.clearAttentionEffects();
        verify(mPriorityNotificationLight, atLeastOnce()).turnOff();
        Mockito.clearInvocations(mPriorityNotificationLight);

        // Then the app updates the notification for whatever reason.
        NotificationRecord r2 = getIncomingCallRecord(mId, true);
        r2.isUpdate = true;
        r2.getNotification().flags |= Notification.FLAG_ONLY_ALERT_ONCE;
        mAttentionHelper.buzzBeepBlinkLocked(r2, DEFAULT_SIGNALS);

        // Light does not restart.
        verifyNoMoreInteractions(mPriorityNotificationLight);
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_MESSAGING_LIGHTS)
    public void testBuzzBeepBlinkLocked_silentUpdate_afterLightStopped_msg_lightDoesNotRestart() {
        setupForFancyLights();

        // First notification -> starts lights.
        NotificationRecord r1 = getConversationNotificationRecord(mId, false /* insistent */,
                false /* once */, false /* noisy */, false /* buzzy*/, false /* lights */, true,
                true, false, null, Notification.GROUP_ALERT_ALL, false, mUser, "anotherPkg",
                "shortcut");
        r1.setContactAffinity(NotificationRecord.CONTACT_LEVEL_STARRED_CONTACT);
        mAttentionHelper.buzzBeepBlinkLocked(r1, DEFAULT_SIGNALS);
        verify(mPriorityNotificationLight).pulse(eq(Color.WHITE),
                eq(PRIORITY_LIGHT_PULSE_DURATION_MS));
        Mockito.clearInvocations(mPriorityNotificationLight);

        // Then the app updates the notification for whatever reason.
        NotificationRecord r2 = getConversationNotificationRecord(mId, false /* insistent */,
                false /* once */, false /* noisy */, false /* buzzy*/, false /* lights */, true,
                true, false, null, Notification.GROUP_ALERT_ALL, false, mUser, "anotherPkg",
                "shortcut");
        r2.setContactAffinity(NotificationRecord.CONTACT_LEVEL_STARRED_CONTACT);
        r2.isUpdate = true;
        r2.getNotification().flags |= Notification.FLAG_ONLY_ALERT_ONCE;
        mAttentionHelper.buzzBeepBlinkLocked(r2, DEFAULT_SIGNALS);

        // Light does not restart.
        verify(mPriorityNotificationLight, never()).pulse(anyInt(), anyInt());
    }

    @Test
    @EnableFlags(Flags.FLAG_FAVORITES_INCOMING_CALL_LIGHTS)
    public void testBuzzBeepBlinkLocked_silentUpdate_conditionChanged_lightsTurnOff() {
        setupForFancyLights();

        // First, start lights
        NotificationRecord r1 = getIncomingCallRecord(mId, true);
        mAttentionHelper.buzzBeepBlinkLocked(r1, DEFAULT_SIGNALS);
        verify(mPriorityNotificationLight, times(1))
                .setFlashing(
                        eq(Color.WHITE), eq(LogicalLight.LIGHT_FLASH_TIMED), eq(500), eq(2000));

        Mockito.reset(mPriorityNotificationLight);

        // Then, a silent update with condition changed (e.g. suppressed visual effects)
        NotificationRecord r2 = getIncomingCallRecord(mId, true);
        r2.setSuppressedVisualEffects(SUPPRESSED_EFFECT_LIGHTS);
        r2.isUpdate = true;
        r2.getNotification().flags |= Notification.FLAG_ONLY_ALERT_ONCE;
        mAttentionHelper.buzzBeepBlinkLocked(r2, DEFAULT_SIGNALS);

        // Light should turn off
        verify(mPriorityNotificationLight, times(1)).turnOff();
    }

    @Test
    @EnableFlags(Flags.FLAG_FAVORITES_INCOMING_CALL_LIGHTS)
    public void testEvaluateLatePriorityLightLocked_favoriteCall_silentUpdate_lights() {
        setupForFancyLights();

        // First, normal notification, not favorite, no lights
        NotificationRecord r1 = getIncomingCallRecord(mId, false);
        mAttentionHelper.buzzBeepBlinkLocked(r1, DEFAULT_SIGNALS);
        verify(mPriorityNotificationLight, never())
                .setFlashing(anyInt(), anyInt(), anyInt(), anyInt());

        Mockito.reset(mPriorityNotificationLight);

        // Then, silent update but contact affinity changed to favorite
        NotificationRecord r2 = getIncomingCallRecord(mId, true);
        r2.isUpdate = true;
        r2.getNotification().flags |= Notification.FLAG_ONLY_ALERT_ONCE;

        mAttentionHelper.evaluateLatePriorityLightLocked(r2, DEFAULT_SIGNALS);

        // Light should start
        verify(mPriorityNotificationLight, times(1))
                .setFlashing(
                        eq(Color.WHITE), eq(LogicalLight.LIGHT_FLASH_TIMED), eq(500), eq(2000));
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_MESSAGING_LIGHTS)
    public void testEvaluateLatePriorityLightLocked_faveMessage_silentUpdate_lights() {
        setupForFancyLights();

        // First, normal notification, not favorite, no lights
        NotificationRecord r1 = getConversationNotificationRecord(mId, false /* insistent */,
                false /* once */, false /* noisy */, false /* buzzy*/, false /* lights */, true,
                true, false, null, Notification.GROUP_ALERT_ALL, false, mUser, "anotherPkg",
                "shortcut");
        mAttentionHelper.buzzBeepBlinkLocked(r1, DEFAULT_SIGNALS);
        verify(mPriorityNotificationLight, never()).pulse(anyInt(), anyInt());

        Mockito.reset(mPriorityNotificationLight);

        // Then, silent update but contact affinity changed to favorite
        NotificationRecord r2 = getConversationNotificationRecord(mId, false /* insistent */,
                false /* once */, false /* noisy */, false /* buzzy*/, false /* lights */, true,
                true, false, null, Notification.GROUP_ALERT_ALL, false, mUser, "anotherPkg",
                "shortcut");
        r2.setContactAffinity(NotificationRecord.CONTACT_LEVEL_STARRED_CONTACT);
        r2.isUpdate = true;
        r2.getNotification().flags |= Notification.FLAG_ONLY_ALERT_ONCE;

        mAttentionHelper.evaluateLatePriorityLightLocked(r2, DEFAULT_SIGNALS);

        // Light should start
        verify(mPriorityNotificationLight).pulse(eq(Color.WHITE),
                eq(PRIORITY_LIGHT_PULSE_DURATION_MS));
    }

    @Test
    @EnableFlags(Flags.FLAG_FAVORITES_INCOMING_CALL_LIGHTS)
    public void testEvaluateLateCallLightLocked_silentUpdate_conditionChanged_lightsTurnOff() {
        setupForFancyLights();

        // First, start lights
        NotificationRecord r1 = getIncomingCallRecord(mId, true);
        mAttentionHelper.evaluateLatePriorityLightLocked(r1, DEFAULT_SIGNALS);
        verify(mPriorityNotificationLight, times(1))
                .setFlashing(
                        eq(Color.WHITE), eq(LogicalLight.LIGHT_FLASH_TIMED), eq(500), eq(2000));

        Mockito.reset(mPriorityNotificationLight);

        // Then, a silent update with condition changed (e.g. no longer an incoming call,
        // but a missed call)
        NotificationRecord r2 = getNonCallStyleRecord(mId, true, Notification.CATEGORY_MISSED_CALL);
        r2.isUpdate = true;
        r2.getNotification().flags |= Notification.FLAG_ONLY_ALERT_ONCE;
        mAttentionHelper.evaluateLatePriorityLightLocked(r2, DEFAULT_SIGNALS);

        // Light should turn off
        verify(mPriorityNotificationLight, times(1)).turnOff();
    }

    @Test
    @EnableFlags({Flags.FLAG_FAVORITES_INCOMING_CALL_LIGHTS,
            android.app.Flags.FLAG_ENABLE_INCOMING_CALL_LIGHT_COLORS,
            android.app.Flags.FLAG_MESSAGING_LIGHTS})
    public void testBuzzBeepBlinkLocked_incomingCall_favorite_contactColorDisabledForCalls() {
        setupForFancyLights();
        NotificationRecord r = getIncomingCallRecord(mId, true);
        r.setContactColor(ContactsContract.COLOR_RED);
        r.setEnableContactColorForCalls(false);

        int result = mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        assertThat(result & ALERT_BLINK).isEqualTo(0);
        verify(mPriorityNotificationLight, never())
                .setFlashing(anyInt(), anyInt(), anyInt(), anyInt());
        ExtendedMockito.verify(() -> EventLogTags.writeNotificationAlert(
                eq(r.getKey()), anyInt(), anyInt(), /* blink= */ eq(0), anyInt(), anyInt(),
                anyInt(), eq(NotificationAttentionHelper.LIGHT_REASON_DISABLED_FOR_CONTACT_CALLS)));
    }

    @Test
    @EnableFlags({Flags.FLAG_FAVORITES_INCOMING_CALL_LIGHTS,
            android.app.Flags.FLAG_ENABLE_INCOMING_CALL_LIGHT_COLORS,
            android.app.Flags.FLAG_MESSAGING_LIGHTS})
    public void testBuzzBeepBlinkLocked_incomingCall_favorite_contactColorEnabledForCalls() {
        setupForFancyLights();
        NotificationRecord r = getIncomingCallRecord(mId, true);
        r.setContactColor(ContactsContract.COLOR_RED);
        r.setEnableContactColorForCalls(true);

        int result = mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        assertThat(result & ALERT_BLINK).isEqualTo(ALERT_BLINK);
        verify(mPriorityNotificationLight)
                .setFlashing(eq(Color.RED), anyInt(), anyInt(), anyInt());
        ExtendedMockito.verify(() -> EventLogTags.writeNotificationAlert(
                eq(r.getKey()), anyInt(), anyInt(), /* blink= */ eq(1), anyInt(), anyInt(),
                anyInt(), eq(NotificationAttentionHelper.LIGHT_REASON_OK)));
    }

    @Test
    @EnableFlags({android.app.Flags.FLAG_MESSAGING_LIGHTS,
            android.app.Flags.FLAG_ENABLE_INCOMING_CALL_LIGHT_COLORS})
    public void testBuzzBeepBlinkLocked_messaging_favorite_contactColorDisabledForMessages() {
        setupForFancyLights();
        NotificationRecord r = getConversationNotificationRecord(mId, false /* insistent */,
                false /* once */, false /* noisy */, false /* buzzy*/, false /* lights */, true,
                true, false, null, Notification.GROUP_ALERT_ALL, false, mUser, "anotherPkg",
                "shortcut");
        r.setContactColor(ContactsContract.COLOR_RED);
        r.setContactAffinity(NotificationRecord.CONTACT_LEVEL_STARRED_CONTACT);
        r.setEnableContactColorForMessages(false);

        int result = mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        assertThat(result & ALERT_BLINK).isEqualTo(0);
        verify(mPriorityNotificationLight, never()).pulse(anyInt(), anyInt());
        ExtendedMockito.verify(() -> EventLogTags.writeNotificationAlert(
                eq(r.getKey()), anyInt(), anyInt(), /* blink= */ eq(0), anyInt(), anyInt(),
                anyInt(),
                eq(NotificationAttentionHelper.LIGHT_REASON_DISABLED_FOR_CONTACT_MESSAGES)));
    }

    @Test
    @EnableFlags({android.app.Flags.FLAG_MESSAGING_LIGHTS,
            android.app.Flags.FLAG_ENABLE_INCOMING_CALL_LIGHT_COLORS})
    public void testBuzzBeepBlinkLocked_messaging_favorite_contactColorEnabledForMessages() {
        setupForFancyLights();
        NotificationRecord r = getConversationNotificationRecord(mId, false /* insistent */,
                false /* once */, false /* noisy */, false /* buzzy*/, false /* lights */, true,
                true, false, null, Notification.GROUP_ALERT_ALL, false, mUser, "anotherPkg",
                "shortcut");
        r.setContactColor(ContactsContract.COLOR_RED);
        r.setContactAffinity(NotificationRecord.CONTACT_LEVEL_STARRED_CONTACT);
        r.setEnableContactColorForMessages(true);

        int result = mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        assertThat(result & ALERT_BLINK).isEqualTo(ALERT_BLINK);
        verify(mPriorityNotificationLight).pulse(eq(Color.RED),
                eq(PRIORITY_LIGHT_PULSE_DURATION_MS));
        ExtendedMockito.verify(() -> EventLogTags.writeNotificationAlert(
                eq(r.getKey()), anyInt(), anyInt(), /* blink= */ eq(1), anyInt(), anyInt(),
                anyInt(), eq(NotificationAttentionHelper.LIGHT_REASON_OK)));
    }

    @Test
    @EnableFlags({Flags.FLAG_FAVORITES_INCOMING_CALL_LIGHTS,
            android.app.Flags.FLAG_ENABLE_INCOMING_CALL_LIGHT_COLORS,
            android.app.Flags.FLAG_MESSAGING_LIGHTS})
    public void testBuzzBeepBlinkLocked_incomingCall_disabledForMessages_stillLightsForCalls() {
        setupForFancyLights();
        NotificationRecord r = getIncomingCallRecord(mId, true);
        r.setContactColor(ContactsContract.COLOR_RED);
        r.setEnableContactColorForCalls(true);
        r.setEnableContactColorForMessages(false);

        int result = mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        assertThat(result & ALERT_BLINK).isEqualTo(ALERT_BLINK);
        verify(mPriorityNotificationLight)
                .setFlashing(eq(Color.RED), anyInt(), anyInt(), anyInt());
    }

    @Test
    @EnableFlags({android.app.Flags.FLAG_MESSAGING_LIGHTS,
            android.app.Flags.FLAG_ENABLE_INCOMING_CALL_LIGHT_COLORS})
    public void testBuzzBeepBlinkLocked_messaging_disabledForCalls_stillLightsForMessages() {
        setupForFancyLights();
        NotificationRecord r = getConversationNotificationRecord(mId, false /* insistent */,
                false /* once */, false /* noisy */, false /* buzzy*/, false /* lights */, true,
                true, false, null, Notification.GROUP_ALERT_ALL, false, mUser, "anotherPkg",
                "shortcut");
        r.setContactColor(ContactsContract.COLOR_RED);
        r.setContactAffinity(NotificationRecord.CONTACT_LEVEL_STARRED_CONTACT);
        r.setEnableContactColorForMessages(true);
        r.setEnableContactColorForCalls(false);

        int result = mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        assertThat(result & ALERT_BLINK).isEqualTo(ALERT_BLINK);
        verify(mPriorityNotificationLight).pulse(eq(Color.RED),
                eq(PRIORITY_LIGHT_PULSE_DURATION_MS));
    }

    @Test
    @EnableFlags({Flags.FLAG_FAVORITES_INCOMING_CALL_LIGHTS,
            android.app.Flags.FLAG_ENABLE_INCOMING_CALL_LIGHT_COLORS,
            android.app.Flags.FLAG_MESSAGING_LIGHTS})
    public void testEvaluateLatePriorityLightLocked_incomingCall_contactColorDisabledForCalls() {
        setupForFancyLights();
        NotificationRecord r = getIncomingCallRecord(mId, true);
        r.setContactColor(ContactsContract.COLOR_RED);
        r.setEnableContactColorForCalls(false);

        mAttentionHelper.evaluateLatePriorityLightLocked(r, DEFAULT_SIGNALS);

        verify(mPriorityNotificationLight, never())
                .setFlashing(anyInt(), anyInt(), anyInt(), anyInt());
    }

    @Test
    @EnableFlags({android.app.Flags.FLAG_MESSAGING_LIGHTS,
            android.app.Flags.FLAG_ENABLE_INCOMING_CALL_LIGHT_COLORS})
    public void testEvaluateLatePriorityLightLocked_messaging_contactColorDisabledForMessages() {
        setupForFancyLights();
        NotificationRecord r = getConversationNotificationRecord(mId, false /* insistent */,
                false /* once */, false /* noisy */, false /* buzzy*/, false /* lights */, true,
                true, false, null, Notification.GROUP_ALERT_ALL, false, mUser, "anotherPkg",
                "shortcut");
        r.setContactColor(ContactsContract.COLOR_RED);
        r.setContactAffinity(NotificationRecord.CONTACT_LEVEL_STARRED_CONTACT);
        r.setEnableContactColorForMessages(false);

        mAttentionHelper.evaluateLatePriorityLightLocked(r, DEFAULT_SIGNALS);

        verify(mPriorityNotificationLight, never()).pulse(anyInt(), anyInt());
    }

    @Test
    @EnableFlags({Flags.FLAG_FAVORITES_INCOMING_CALL_LIGHTS,
            android.app.Flags.FLAG_ENABLE_INCOMING_CALL_LIGHT_COLORS})
    @DisableFlags(android.app.Flags.FLAG_MESSAGING_LIGHTS)
    public void testBuzzBeepBlinkLocked_incomingCall_legacyColorNone_whenMessagingLightsDisabled() {
        setupForFancyLights();
        NotificationRecord r = getIncomingCallRecord(mId, true);
        r.setContactColor(ContactsContract.COLOR_NONE);

        mAttentionHelper.buzzBeepBlinkLocked(r, DEFAULT_SIGNALS);

        // For the non-messaging_lights path shouldShowPriorityLight() is NOT the method to
        // disqualify COLOR_NONE so the result of buzzBeepBlinkLocked (and the logged value) is
        // ALERT_BLINK / LIGHT_REASON_OK even though there is no light. So here we only verify
        // the mock non-invocation.
        verify(mPriorityNotificationLight, never())
                .setFlashing(anyInt(), anyInt(), anyInt(), anyInt());
    }

    private void setupForFancyLights() {
        if (android.app.Flags.enableIncomingCallLightColors()) {
            // Use fixed colors so that the test is deterministic even if an overlay tweaks them.
            mContext.getOrCreateTestableResources().addOverride(
                    com.android.internal.R.array.config_notificationPriorityLightColorsMap,
                    new String[]{
                            ContactsContract.COLOR_RED + "," + "#ff0000",
                            ContactsContract.COLOR_GREEN + "," + "#00ff00",
                            ContactsContract.COLOR_BLUE + "," + "#0000ff"
                    });
            mContext.getOrCreateTestableResources().addOverride(
                    com.android.internal.R.color.config_notificationPriorityLightColorDefault,
                    Color.WHITE);
        }

        Settings.Secure.putInt(
                getContext().getContentResolver(),
                Settings.Secure.LIGHT_ANIMATION_FAVORITE_CALLS_ENABLED,
                1);
        if (messagingLights()) {
            Settings.Secure.putInt(
                    getContext().getContentResolver(),
                    Settings.Secure.LIGHT_ANIMATION_FAVORITE_MESSAGES_ENABLED,
                    1);
        }
        initAttentionHelper();
        mAttentionHelper.setScreenOn(false);
        mAttentionHelper.setUserPresent(false);
    }

    static class VibrateRepeatMatcher implements ArgumentMatcher<VibrationEffect> {
        private final int mRepeatIndex;

        VibrateRepeatMatcher(int repeatIndex) {
            mRepeatIndex = repeatIndex;
        }

        @Override
        public boolean matches(VibrationEffect actual) {
            if (actual instanceof VibrationEffect.Composed
                && ((VibrationEffect.Composed) actual).getRepeatIndex() == mRepeatIndex) {
                return true;
            }
            // All non-waveform effects are essentially one shots.
            return mRepeatIndex == -1;
        }

        @Override
        public String toString() {
            return "repeatIndex=" + mRepeatIndex;
        }
    }

    private void verifyAccessibilityEvent(int times) {
        try {
            verify(mAccessibilityManager, times(times)).sendAccessibilityEvent(any());
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}