/*
 * Copyright (C) 2017 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distriZenbuted on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.server.modes;

import static android.app.AutomaticZenRule.TYPE_BEDTIME;
import static android.app.AutomaticZenRule.TYPE_DRIVING;
import static android.app.AutomaticZenRule.TYPE_IMMERSIVE;
import static android.app.AutomaticZenRule.TYPE_SCHEDULE_TIME;
import static android.app.AutomaticZenRule.TYPE_THEATER;
import static android.app.AutomaticZenRule.TYPE_UNKNOWN;
import static android.app.Flags.FLAG_BACKUP_RESTORE_LOGGING;
import static android.app.Flags.FLAG_NM_CONTEXTUAL_DISPLAY_LAUNCH;
import static android.app.Flags.nmContextualDisplayLaunch;
import static android.app.NotificationLoggingConstants.DATA_TYPE_ZEN_CONFIG;
import static android.app.NotificationLoggingConstants.DATA_TYPE_ZEN_RULES;
import static android.app.NotificationManager.AUTOMATIC_RULE_STATUS_ACTIVATED;
import static android.app.NotificationManager.AUTOMATIC_RULE_STATUS_DEACTIVATED;
import static android.app.NotificationManager.AUTOMATIC_RULE_STATUS_DISABLED;
import static android.app.NotificationManager.AUTOMATIC_RULE_STATUS_ENABLED;
import static android.app.NotificationManager.AUTOMATIC_RULE_STATUS_UNKNOWN;
import static android.app.NotificationManager.INTERRUPTION_FILTER_ALARMS;
import static android.app.NotificationManager.INTERRUPTION_FILTER_ALL;
import static android.app.NotificationManager.INTERRUPTION_FILTER_NONE;
import static android.app.NotificationManager.INTERRUPTION_FILTER_PRIORITY;
import static android.app.NotificationManager.Policy.CONVERSATION_SENDERS_ANYONE;
import static android.app.NotificationManager.Policy.CONVERSATION_SENDERS_IMPORTANT;
import static android.app.NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS;
import static android.app.NotificationManager.Policy.PRIORITY_CATEGORY_CALLS;
import static android.app.NotificationManager.Policy.PRIORITY_CATEGORY_CONVERSATIONS;
import static android.app.NotificationManager.Policy.PRIORITY_CATEGORY_EVENTS;
import static android.app.NotificationManager.Policy.PRIORITY_CATEGORY_MEDIA;
import static android.app.NotificationManager.Policy.PRIORITY_CATEGORY_MESSAGES;
import static android.app.NotificationManager.Policy.PRIORITY_CATEGORY_REMINDERS;
import static android.app.NotificationManager.Policy.PRIORITY_CATEGORY_REPEAT_CALLERS;
import static android.app.NotificationManager.Policy.PRIORITY_CATEGORY_SYSTEM;
import static android.app.NotificationManager.Policy.PRIORITY_SENDERS_ANY;
import static android.app.NotificationManager.Policy.PRIORITY_SENDERS_CONTACTS;
import static android.app.NotificationManager.Policy.PRIORITY_SENDERS_STARRED;
import static android.app.NotificationManager.Policy.STATE_PRIORITY_CHANNELS_BLOCKED;
import static android.app.NotificationManager.Policy.SUPPRESSED_EFFECT_BADGE;
import static android.content.pm.PackageManager.PERMISSION_GRANTED;
import static android.os.Process.SYSTEM_UID;
import static android.provider.Settings.Global.ZEN_MODE_ALARMS;
import static android.provider.Settings.Global.ZEN_MODE_IMPORTANT_INTERRUPTIONS;
import static android.provider.Settings.Global.ZEN_MODE_NO_INTERRUPTIONS;
import static android.provider.Settings.Global.ZEN_MODE_OFF;
import static android.service.notification.Condition.SOURCE_CONTEXT;
import static android.service.notification.Condition.SOURCE_SCHEDULE;
import static android.service.notification.Condition.SOURCE_USER_ACTION;
import static android.service.notification.Condition.STATE_FALSE;
import static android.service.notification.Condition.STATE_TRUE;
import static android.service.notification.Flags.splitSoundVibrationForNotificationBreakthrough;
import static android.service.notification.ZenModeConfig.ORIGIN_APP;
import static android.service.notification.ZenModeConfig.ORIGIN_INIT;
import static android.service.notification.ZenModeConfig.ORIGIN_INIT_USER;
import static android.service.notification.ZenModeConfig.ORIGIN_SYSTEM;
import static android.service.notification.ZenModeConfig.ORIGIN_UNKNOWN;
import static android.service.notification.ZenModeConfig.ORIGIN_USER_IN_APP;
import static android.service.notification.ZenModeConfig.ORIGIN_USER_IN_SYSTEMUI;
import static android.service.notification.ZenModeConfig.ZenRule.OVERRIDE_ACTIVATE;
import static android.service.notification.ZenModeConfig.ZenRule.OVERRIDE_DEACTIVATE;
import static android.service.notification.ZenModeConfig.ZenRule.OVERRIDE_NONE;
import static android.service.notification.ZenModeConfig.implicitRuleId;
import static android.service.notification.ZenPolicy.PEOPLE_TYPE_CONTACTS;
import static android.service.notification.ZenPolicy.PEOPLE_TYPE_NONE;
import static android.service.notification.ZenPolicy.PEOPLE_TYPE_STARRED;
import static android.service.notification.ZenPolicy.VISUAL_EFFECT_AMBIENT;
import static android.service.notification.ZenPolicy.VISUAL_EFFECT_BADGE;
import static android.service.notification.ZenPolicy.VISUAL_EFFECT_FULL_SCREEN_INTENT;
import static android.service.notification.ZenPolicy.VISUAL_EFFECT_LIGHTS;
import static android.service.notification.ZenPolicy.VISUAL_EFFECT_PEEK;

import static com.android.media.audio.Flags.FLAG_FILTER_CALL_ON_LISTENER_HINT;
import static com.android.os.dnd.DNDProtoEnums.CONV_IMPORTANT;
import static com.android.os.dnd.DNDProtoEnums.PEOPLE_STARRED;
import static com.android.os.dnd.DNDProtoEnums.ROOT_CONFIG;
import static com.android.os.dnd.DNDProtoEnums.STATE_ALLOW;
import static com.android.os.dnd.DNDProtoEnums.STATE_DISALLOW;
import static com.android.server.modes.ZenModeEventLogger.ACTIVE_RULE_TYPE_MANUAL;
import static com.android.server.modes.ZenModeHelper.RULE_LIMIT_PER_PACKAGE;
import static com.android.server.modes.ZenModeHelper.SUPPRESSED_EFFECT_ALL;
import static com.android.server.modes.ZenModeHelper.SUPPRESSED_EFFECT_CALLS;
import static com.android.server.modes.ZenModeHelper.SUPPRESSED_EFFECT_NOTIFICATIONS;

import static com.google.common.base.Preconditions.checkNotNull;
import static com.google.common.collect.Iterables.getOnlyElement;
import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import static junit.framework.Assert.assertEquals;
import static junit.framework.Assert.assertFalse;
import static junit.framework.Assert.assertNotNull;
import static junit.framework.TestCase.assertTrue;
import static junit.framework.TestCase.fail;

import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assume.assumeFalse;
import static org.junit.Assume.assumeTrue;
import static org.mockito.AdditionalMatchers.aryEq;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.notNull;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import static java.time.temporal.ChronoUnit.DAYS;

import android.Manifest;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SuppressLint;
import android.app.AlarmManager;
import android.app.AppGlobals;
import android.app.AppOpsManager;
import android.app.AutomaticZenRule;
import android.app.NotificationManager;
import android.app.NotificationManager.Policy;
import android.app.backup.BackupRestoreEventLogger;
import android.app.compat.CompatChanges;
import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Resources;
import android.content.res.XmlResourceParser;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.AudioManagerInternal;
import android.media.AudioSystem;
import android.media.VolumePolicy;
import android.net.Uri;
import android.os.Build;
import android.os.Parcel;
import android.os.SimpleClock;
import android.os.UserHandle;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.FlagsParameterization;
import android.provider.Settings;
import android.provider.Settings.Global;
import android.service.notification.Condition;
import android.service.notification.ConditionProviderService;
import android.service.notification.DeviceEffectsApplier;
import android.service.notification.IConditionProvider;
import android.service.notification.SystemZenRules;
import android.service.notification.ZenAdapters;
import android.service.notification.ZenDeviceEffects;
import android.service.notification.ZenModeConfig;
import android.service.notification.ZenModeConfig.ScheduleInfo;
import android.service.notification.ZenModeConfig.ZenRule;
import android.service.notification.ZenModeDiff;
import android.service.notification.ZenPolicy;
import android.testing.TestWithLooperRule;
import android.testing.TestableLooper;
import android.testing.TestableResources;
import android.util.ArrayMap;
import android.util.IntArray;
import android.util.StatsEvent;
import android.util.StatsEventTestUtils;
import android.util.Xml;

import androidx.test.filters.SmallTest;

import com.android.internal.R;
import com.android.internal.config.sysui.TestableFlagResolver;
import com.android.modules.utils.TypedXmlPullParser;
import com.android.modules.utils.TypedXmlSerializer;
import com.android.os.AtomsProto;
import com.android.os.dnd.DNDModeProto;
import com.android.os.dnd.DNDPolicyProto;
import com.android.os.dnd.DNDProtoEnums;
import com.android.server.notification.ManagedServices.UserProfiles;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableSet;
import com.google.common.truth.Correspondence;
import com.google.common.util.concurrent.SettableFuture;
import com.google.protobuf.InvalidProtocolBufferException;

import org.junit.Before;
import org.junit.Ignore;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.xmlpull.v1.XmlPullParserException;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.io.Reader;
import java.io.StringWriter;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import platform.test.runner.parameterized.ParameterizedAndroidJunit4;
import platform.test.runner.parameterized.Parameters;

@SmallTest
@SuppressLint("GuardedBy") // It's ok for this test to access guarded methods from the service.
@RunWith(ParameterizedAndroidJunit4.class)
@TestableLooper.RunWithLooper
public class ZenModeHelperTest extends ModeBaseTestCase {

    private static final String SCHEDULE_DEFAULT_RULE_ID =
            ZenModeConfig.EVERY_NIGHT_DEFAULT_RULE_ID;
    private static final String CUSTOM_PKG_NAME = "not.android";
    private static final String CUSTOM_APP_LABEL = "This is not Android";
    private static final int CUSTOM_PKG_UID = 1;
    private static final String CUSTOM_RULE_ID = "custom_rule";

    private static final String NAME = "name";
    private static final ComponentName OWNER = new ComponentName("pkg", "cls");
    private static final ComponentName CONFIG_ACTIVITY = new ComponentName("pkg", "act");
    private static final ZenPolicy POLICY = new ZenPolicy.Builder().allowAlarms(true).build();
    private static final Uri CONDITION_ID = new Uri.Builder().scheme("scheme")
            .authority("authority")
            .appendPath("path")
            .appendPath("test")
            .build();

    private static final Condition CONDITION_TRUE = new Condition(CONDITION_ID, "",
            Condition.STATE_TRUE);
    private static final Condition CONDITION_FALSE = new Condition(CONDITION_ID, "",
            Condition.STATE_FALSE);
    private static final String TRIGGER_DESC = "Every Night, 10pm to 6am";
    private static final int TYPE = TYPE_BEDTIME;
    private static final boolean ALLOW_MANUAL = true;
    private static final String ICON_RES_NAME = "com.android.server.notification:drawable/res_name";
    private static final int ICON_RES_ID = 123;
    private static final int INTERRUPTION_FILTER_ZR = Settings.Global.ZEN_MODE_ALARMS;

    private static final int INTERRUPTION_FILTER_AZR
            = NotificationManager.INTERRUPTION_FILTER_ALARMS;
    private static final boolean ENABLED = true;
    private static final int CREATION_TIME = 123;
    private static final ZenDeviceEffects NO_EFFECTS = new ZenDeviceEffects.Builder().build();
    private static final int[] SDK_USAGES = AudioAttributes.getSdkUsages();

    @Rule(order = Integer.MAX_VALUE) // set the highest order so it's the innermost rule
    public TestWithLooperRule mLooperRule = new TestWithLooperRule();

    ConditionProviders mConditionProviders;
    @Mock
    NotificationManager mNotificationManager;
    @Mock
    PackageManager mPackageManager;
    private TestableLooper mTestableLooper;
    private final TestClock mTestClock = new TestClock();
    private ZenModeHelper mZenModeHelper;
    @Mock
    DeviceEffectsApplier mDeviceEffectsApplier;
    @Mock
    AppOpsManager mAppOps;
    ZenModeEventLoggerFake mZenModeEventLogger;
    private String mPkg;

    @Parameters(name = "{0}")
    public static List<FlagsParameterization> getParams() {
        return FlagsParameterization.allCombinationsOf(
                FLAG_BACKUP_RESTORE_LOGGING,
                android.service.notification.Flags
                        .FLAG_SPLIT_SOUND_VIBRATION_FOR_NOTIFICATION_BREAKTHROUGH,
                FLAG_NM_CONTEXTUAL_DISPLAY_LAUNCH);
    }

    public ZenModeHelperTest(FlagsParameterization flags) {
        mSetFlagsRule.setFlagsParameterization(flags);
    }

    @Before
    public void setUp() throws PackageManager.NameNotFoundException {
        mTestableLooper = TestableLooper.get(this);

        mPkg = mContext.getPackageName();
        mContext.ensureTestableResources();
        mContext.getOrCreateTestableResources().addResourceNameOverride(ICON_RES_ID, ICON_RES_NAME);
        mContext.getOrCreateTestableResources().addIdentifierOverride(ICON_RES_NAME, ICON_RES_ID);
        mContext.getOrCreateTestableResources().addOverride(
                com.android.internal.R.bool.config_supportsExtendedModesBehaviors,
                true);
        Resources res = mContext.getResources();
        when(mPackageManager.getResourcesForApplication(anyString())).thenReturn(res);
        Context mockUserContext = mock(Context.class);
        when(mockUserContext.getPackageManager()).thenReturn(mPackageManager);
        doReturn(mockUserContext).when(mContext).createContextAsUser(any(), anyInt());

        mContext.addMockSystemService(AppOpsManager.class, mAppOps);
        mContext.addMockSystemService(NotificationManager.class, mNotificationManager);
        mContext.addMockSystemService(Context.ALARM_SERVICE, mock(AlarmManager.class));

        mConditionProviders = new ConditionProviders(mContext, new UserProfiles(),
                AppGlobals.getPackageManager());
        CountdownConditionProvider countdown = spy(new CountdownConditionProvider());
        ScheduleConditionProvider schedule = spy(new ScheduleConditionProvider());
        doNothing().when(countdown).notifyConditions(any());
        doNothing().when(schedule).notifyConditions(any());
        mConditionProviders.addSystemProvider(countdown);
        mConditionProviders.addSystemProvider(schedule);
        mZenModeEventLogger = new ZenModeEventLoggerFake(mPackageManager);
        mZenModeHelper = new ZenModeHelper(mContext, mTestableLooper.getLooper(), mTestClock,
                mConditionProviders, mZenModeEventLogger);

        ResolveInfo ri = new ResolveInfo();
        ri.activityInfo = new ActivityInfo();
        when(mPackageManager.queryIntentActivitiesAsUser(any(), anyInt(), anyInt())).thenReturn(
                ImmutableList.of(ri));
        when(mPackageManager.getPackageUidAsUser(eq(CUSTOM_PKG_NAME), anyInt()))
                .thenReturn(CUSTOM_PKG_UID);
        when(mPackageManager.getPackagesForUid(anyInt())).thenReturn(
                new String[]{mPkg});

        ApplicationInfo appInfoSpy = spy(new ApplicationInfo());
        appInfoSpy.icon = ICON_RES_ID;
        when(appInfoSpy.loadLabel(any())).thenReturn(CUSTOM_APP_LABEL);
        when(mPackageManager.getApplicationInfo(eq(CUSTOM_PKG_NAME), anyInt()))
                .thenReturn(appInfoSpy);
        when(mPackageManager.getApplicationInfo(eq(mPkg), anyInt()))
                .thenReturn(appInfoSpy);
        mZenModeHelper.mPm = mPackageManager;

        if (android.service.notification.Flags.listenerHintExemptPackages()) {
            mZenModeHelper.setExemptPackages(new String[]{}, new String[]{});
        } else {
            mZenModeHelper.setPriorityOnlyDndExemptPackages(new String[]{});
        }

        mZenModeEventLogger.reset();
    }

    private ByteArrayOutputStream writeXmlAndPurge(Integer version) throws Exception {
        TypedXmlSerializer serializer = Xml.newFastSerializer();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        serializer.setOutput(new BufferedOutputStream(baos), "utf-8");
        serializer.startDocument(null, true);
        mZenModeHelper.writeXml(serializer, false, version, UserHandle.USER_ALL, null);
        serializer.endDocument();
        serializer.flush();
        mZenModeHelper.setConfig(new ZenModeConfig(), null, ORIGIN_INIT, "writing xml",
                SYSTEM_UID);
        return baos;
    }

    private ByteArrayOutputStream writeXmlAndPurgeForUser(Integer version, int userId,
            boolean forBackup, BackupRestoreEventLogger logger)
            throws Exception {
        TypedXmlSerializer serializer = Xml.newFastSerializer();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        serializer.setOutput(new BufferedOutputStream(baos), "utf-8");
        serializer.startDocument(null, true);
        mZenModeHelper.writeXml(serializer, forBackup, version, userId, logger);
        serializer.endDocument();
        serializer.flush();
        ZenModeConfig newConfig = new ZenModeConfig();
        newConfig.user = userId;
        mZenModeHelper.setConfig(newConfig, null, ORIGIN_INIT, "writing xml",
                SYSTEM_UID);
        return baos;
    }

    private TypedXmlPullParser getParserForByteStream(ByteArrayOutputStream baos) throws Exception {
        TypedXmlPullParser parser = Xml.newFastPullParser();
        parser.setInput(
                new BufferedInputStream(new ByteArrayInputStream(baos.toByteArray())), null);
        parser.nextTag();
        return parser;
    }

    private ArrayMap<String, ZenModeConfig.ZenRule> getCustomAutomaticRules() {
        return getCustomAutomaticRules(ZEN_MODE_IMPORTANT_INTERRUPTIONS);
    }

    private ArrayMap<String, ZenModeConfig.ZenRule> getCustomAutomaticRules(int zenMode) {
        ArrayMap<String, ZenModeConfig.ZenRule> automaticRules = new ArrayMap<>();
        ZenModeConfig.ZenRule rule = createCustomAutomaticRule(zenMode, CUSTOM_RULE_ID);
        automaticRules.put(rule.id, rule);
        return automaticRules;
    }

    private ZenModeConfig.ZenRule createCustomAutomaticRule(int zenMode, String id) {
        ZenModeConfig.ZenRule customRule = new ZenModeConfig.ZenRule();
        final ScheduleInfo customRuleInfo = new ScheduleInfo();
        customRule.enabled = true;
        customRule.creationTime = 0;
        customRule.id = id;
        customRule.name = "Custom Rule with id=" + id;
        customRule.zenMode = zenMode;
        customRule.conditionId = ZenModeConfig.toScheduleConditionId(customRuleInfo);
        customRule.configurationActivity =
                new ComponentName(CUSTOM_PKG_NAME, "ScheduleConditionProvider");
        customRule.pkg = customRule.configurationActivity.getPackageName();
        return customRule;
    }

    // Verify that the appropriate app ops operations are called for the restrictions requested.
    // Note that this method assumes that priority only DND exempt packages is set to something
    // in order to be able to distinguish it from the null case, so callers should make sure
    // setPriorityOnlyDndExemptPackages has been called bofre this verify statement.
    // Additionally, these mocking tests assume array equality (in sorted order) for the usage
    // types, rather than set equality, which is technically all that is required for correct
    // behavior. Although this is slightly brittle, permit it to simplify mocking, given that any
    // reasonable implementation will generate these arrays by iterating over SDK_USAGES.
    private void verifyApplyRestrictions(boolean zenPriorityOnly, boolean mute, int[] usages) {
        int expectedMode = mute ? AppOpsManager.MODE_IGNORED : AppOpsManager.MODE_ALLOWED;

        if (android.service.notification.Flags.listenerHintExemptPackages()) {
            if (expectedMode == AppOpsManager.MODE_ALLOWED) {
                // MODE_ALLOWED has null as exempted pkg list
                verify(mAppOps, atLeastOnce())
                        .setAudioRestriction(eq(AppOpsManager.OP_VIBRATE), aryEq(usages),
                                eq(expectedMode), eq(null));
                verify(mAppOps, atLeastOnce()).setAudioRestriction(eq(AppOpsManager.OP_PLAY_AUDIO),
                        aryEq(usages), eq(expectedMode), eq(null));
            } else {
                for (int usage: usages) {
                    verify(mAppOps, times(1))
                            .setAudioRestriction(eq(AppOpsManager.OP_VIBRATE),
                                    aryEq(new int[]{usage}),
                                    eq(expectedMode), zenPriorityOnly ? notNull() : eq(null));
                    verify(mAppOps, times(1))
                            .setAudioRestriction(eq(AppOpsManager.OP_PLAY_AUDIO),
                                    aryEq(new int[]{usage}),
                                    eq(expectedMode), zenPriorityOnly ? notNull() : eq(null));
                }
            }
        } else {
            verify(mAppOps, atLeastOnce())
                    .setAudioRestriction(eq(AppOpsManager.OP_VIBRATE), aryEq(usages),
                        eq(expectedMode), zenPriorityOnly ? notNull() : eq(null));
            verify(mAppOps, atLeastOnce()).setAudioRestriction(eq(AppOpsManager.OP_PLAY_AUDIO),
                    aryEq(usages), eq(expectedMode), zenPriorityOnly ? notNull() : eq(null));
        }
    }

    // Given a sorted list of usages, return all SDK usages which are NOT in this list (in sorted
    // order). This is useful since we always set the restriction state across the full usage set.
    private int[] audioUsagesComplement(int[] usages) {
        IntArray complement = new IntArray();
        int usageIndex = 0;

        for (int currentSdkUsage : SDK_USAGES) {
            if (usageIndex < usages.length && currentSdkUsage == usages[usageIndex]) {
                usageIndex++;
            } else {
                complement.add(currentSdkUsage);
            }
        }
        return complement.toArray();
    }

    @Test
    public void testZenOff_NoMuteApplied() {
        mZenModeHelper.mZenMode = ZEN_MODE_OFF;
        mZenModeHelper.setPriorityOnlyDndExemptPackages(new String[]{PKG_O});
        mZenModeHelper.mConsolidatedPolicy = new Policy(Policy.PRIORITY_CATEGORY_ALARMS
                | PRIORITY_CATEGORY_MEDIA, 0, 0, 0, 0, 0);
        mZenModeHelper.applyRestrictions();
        // Check that we restrict nothing
        verifyApplyRestrictions(false, false, SDK_USAGES);
    }

    @Test
    public void testZenOn_NotificationApplied() {
        mZenModeHelper.mZenMode = ZEN_MODE_IMPORTANT_INTERRUPTIONS;
        mZenModeHelper.setPriorityOnlyDndExemptPackages(new String[]{PKG_O});
        // The most permissive policy
        mZenModeHelper.mConsolidatedPolicy = new Policy(Policy.PRIORITY_CATEGORY_ALARMS
                | PRIORITY_CATEGORY_MEDIA | PRIORITY_CATEGORY_MESSAGES
                | PRIORITY_CATEGORY_CONVERSATIONS | PRIORITY_CATEGORY_CALLS
                | PRIORITY_CATEGORY_ALARMS | PRIORITY_CATEGORY_EVENTS | PRIORITY_CATEGORY_REMINDERS
                | PRIORITY_CATEGORY_REPEAT_CALLERS | PRIORITY_CATEGORY_SYSTEM, PRIORITY_SENDERS_ANY,
                PRIORITY_SENDERS_ANY, 0, CONVERSATION_SENDERS_ANYONE);
        mZenModeHelper.applyRestrictions();

        final int[] mutedUsages = new int[] {
            AudioAttributes.USAGE_NOTIFICATION,
            AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_INSTANT,
            AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_DELAYED,
            AudioAttributes.USAGE_NOTIFICATION_EVENT,
        };

        verifyApplyRestrictions(true, true, mutedUsages);
        verifyApplyRestrictions(true, false, audioUsagesComplement(mutedUsages));
    }

    @Test
    public void testZenOn_RepeatCallers_CallTypesBlocked() {
        mZenModeHelper.mZenMode = ZEN_MODE_IMPORTANT_INTERRUPTIONS;
        mZenModeHelper.setPriorityOnlyDndExemptPackages(new String[]{PKG_O});
        // Any call allowed but no repeat callers
        mZenModeHelper.mConsolidatedPolicy = new Policy(PRIORITY_CATEGORY_CALLS
                | PRIORITY_CATEGORY_MEDIA | Policy.PRIORITY_CATEGORY_ALARMS
                | PRIORITY_CATEGORY_SYSTEM,
                PRIORITY_SENDERS_ANY, 0, 0, 0);
        mZenModeHelper.applyRestrictions();

        final int[] mutedUsages = new int[] {
            AudioAttributes.USAGE_NOTIFICATION,
            AudioAttributes.USAGE_NOTIFICATION_RINGTONE,
            AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_REQUEST,
            AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_INSTANT,
            AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_DELAYED,
            AudioAttributes.USAGE_NOTIFICATION_EVENT,
        };
        verifyApplyRestrictions(true, true, mutedUsages);
        verifyApplyRestrictions(true, false, audioUsagesComplement(mutedUsages));
    }


    @Test
    public void testZenOn_StarredCallers_CallTypesBlocked() {
        mZenModeHelper.mZenMode = ZEN_MODE_IMPORTANT_INTERRUPTIONS;
        mZenModeHelper.setPriorityOnlyDndExemptPackages(new String[]{PKG_O});
        // The most permissive policy
        mZenModeHelper.mConsolidatedPolicy = new Policy(Policy.PRIORITY_CATEGORY_ALARMS
                | PRIORITY_CATEGORY_MEDIA | PRIORITY_CATEGORY_MESSAGES
                | PRIORITY_CATEGORY_CONVERSATIONS | PRIORITY_CATEGORY_CALLS
                | PRIORITY_CATEGORY_ALARMS | PRIORITY_CATEGORY_EVENTS | PRIORITY_CATEGORY_REMINDERS
                | PRIORITY_CATEGORY_SYSTEM,
                PRIORITY_SENDERS_STARRED,
                PRIORITY_SENDERS_ANY, 0, CONVERSATION_SENDERS_ANYONE);
        mZenModeHelper.applyRestrictions();
        final int[] mutedUsages = new int[] {
            AudioAttributes.USAGE_NOTIFICATION,
            AudioAttributes.USAGE_NOTIFICATION_RINGTONE,
            AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_REQUEST,
            AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_INSTANT,
            AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_DELAYED,
            AudioAttributes.USAGE_NOTIFICATION_EVENT,
        };
        verifyApplyRestrictions(true, true, mutedUsages);
        verifyApplyRestrictions(true, false, audioUsagesComplement(mutedUsages));
    }

    @Test
    public void testZenOn_AllCallers_CallTypesAllowed() {
        mZenModeHelper.mZenMode = ZEN_MODE_IMPORTANT_INTERRUPTIONS;
        mZenModeHelper.setPriorityOnlyDndExemptPackages(new String[]{PKG_O});
        // The most permissive policy
        mZenModeHelper.mConsolidatedPolicy = new Policy(Policy.PRIORITY_CATEGORY_ALARMS
                | PRIORITY_CATEGORY_MEDIA | PRIORITY_CATEGORY_MESSAGES
                | PRIORITY_CATEGORY_CONVERSATIONS | PRIORITY_CATEGORY_CALLS
                | PRIORITY_CATEGORY_ALARMS | PRIORITY_CATEGORY_EVENTS | PRIORITY_CATEGORY_REMINDERS
                | PRIORITY_CATEGORY_REPEAT_CALLERS | PRIORITY_CATEGORY_SYSTEM,
                PRIORITY_SENDERS_ANY,
                PRIORITY_SENDERS_ANY, 0, CONVERSATION_SENDERS_ANYONE);
        mZenModeHelper.applyRestrictions();

        final int[] mutedUsages = new int[] {
            AudioAttributes.USAGE_NOTIFICATION,
            AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_INSTANT,
            AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_DELAYED,
            AudioAttributes.USAGE_NOTIFICATION_EVENT,
        };

        verifyApplyRestrictions(true, true, mutedUsages);
        verifyApplyRestrictions(true, false, audioUsagesComplement(mutedUsages));
    }

    @Test
    @EnableFlags(android.service.notification.Flags.FLAG_LISTENER_HINT_EXEMPT_PACKAGES)
    public void testZenOn_AllowAlarmsMedia_NoAlarmMediaMuteApplied() {
        mZenModeHelper.mZenMode = ZEN_MODE_IMPORTANT_INTERRUPTIONS;
        mZenModeHelper.setPriorityOnlyDndExemptPackages(new String[]{PKG_O});
        mZenModeHelper.mConsolidatedPolicy = new Policy(Policy.PRIORITY_CATEGORY_ALARMS
                | PRIORITY_CATEGORY_MEDIA, 0, 0, 0, 0, 0);

        mZenModeHelper.applyRestrictions();

        // All usages but alarm and media-like
        final IntArray mutedUsages = IntArray.wrap(new int[] {
                AudioAttributes.USAGE_NOTIFICATION,
                AudioAttributes.USAGE_NOTIFICATION_RINGTONE,
                AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_REQUEST,
                AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_INSTANT,
                AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_DELAYED,
                AudioAttributes.USAGE_NOTIFICATION_EVENT,
        });
        for (int usage: mutedUsages.toArray()) {
            verify(mAppOps, times(1)).setAudioRestriction(AppOpsManager.OP_VIBRATE,
                    new int[]{usage}, AppOpsManager.MODE_IGNORED, new String[]{PKG_O});
        }
        verify(mAppOps, atLeastOnce()).setAudioRestriction(AppOpsManager.OP_VIBRATE,
                audioUsagesComplement(mutedUsages.toArray()), AppOpsManager.MODE_ALLOWED,
                null);

        mutedUsages.add(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION);

        for (int usage: mutedUsages.toArray()) {
            verify(mAppOps, times(1)).setAudioRestriction(AppOpsManager.OP_PLAY_AUDIO,
                    new int[]{usage}, AppOpsManager.MODE_IGNORED, new String[]{PKG_O});
        }
        verify(mAppOps, atLeastOnce()).setAudioRestriction(AppOpsManager.OP_PLAY_AUDIO,
                audioUsagesComplement(mutedUsages.toArray()), AppOpsManager.MODE_ALLOWED,
                null);
    }

    @Test
    @EnableFlags({android.service.notification.Flags.FLAG_LISTENER_HINT_EXEMPT_PACKAGES,
            android.service.notification.Flags
                    .FLAG_SPLIT_SOUND_VIBRATION_FOR_NOTIFICATION_BREAKTHROUGH})
    public void testZenOn_AllowAlarmsMedia_AllowVibrationForAlarms() {
        mZenModeHelper.mZenMode = ZEN_MODE_IMPORTANT_INTERRUPTIONS;
        mZenModeHelper.setPriorityOnlyDndExemptPackages(new String[]{PKG_O});

        mZenModeHelper.mConsolidatedPolicy = new Policy(
                Policy.PRIORITY_CATEGORY_ALARMS | PRIORITY_CATEGORY_MEDIA,
                0, 0, 0, 0, 0,
                PRIORITY_CATEGORY_MEDIA,
                Policy.PRIORITY_CATEGORY_ALARMS | PRIORITY_CATEGORY_MEDIA);

        mZenModeHelper.applyRestrictions();

        final IntArray mutedUsages = IntArray.wrap(new int[] {
                AudioAttributes.USAGE_NOTIFICATION,
                AudioAttributes.USAGE_NOTIFICATION_RINGTONE,
                AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_REQUEST,
                AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_INSTANT,
                AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_DELAYED,
                AudioAttributes.USAGE_NOTIFICATION_EVENT,
        });

        for (int usage: mutedUsages.toArray()) {
            verify(mAppOps, times(1)).setAudioRestriction(AppOpsManager.OP_VIBRATE,
                    new int[]{usage}, AppOpsManager.MODE_IGNORED, new String[]{PKG_O});
        }
        verify(mAppOps, atLeastOnce()).setAudioRestriction(AppOpsManager.OP_VIBRATE,
                audioUsagesComplement(mutedUsages.toArray()), AppOpsManager.MODE_ALLOWED,
                null);

        mutedUsages.add(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION);
        mutedUsages.add(0, AudioAttributes.USAGE_ALARM);

        for (int usage: mutedUsages.toArray()) {
            verify(mAppOps, times(1)).setAudioRestriction(AppOpsManager.OP_PLAY_AUDIO,
                    new int[]{usage}, AppOpsManager.MODE_IGNORED, new String[]{PKG_O});
        }
        verify(mAppOps, atLeastOnce()).setAudioRestriction(AppOpsManager.OP_PLAY_AUDIO,
                audioUsagesComplement(mutedUsages.toArray()), AppOpsManager.MODE_ALLOWED,
                null);
    }

    @Test
    @DisableFlags(android.service.notification.Flags.FLAG_LISTENER_HINT_EXEMPT_PACKAGES)
    public void testZenOn_AllowAlarmsMedia_NoAlarmMediaMuteApplied_legacy() {
        mZenModeHelper.mZenMode = ZEN_MODE_IMPORTANT_INTERRUPTIONS;
        mZenModeHelper.setPriorityOnlyDndExemptPackages(new String[]{PKG_O});
        mZenModeHelper.mConsolidatedPolicy = new Policy(Policy.PRIORITY_CATEGORY_ALARMS
            | PRIORITY_CATEGORY_MEDIA, 0, 0, 0, 0, 0);

        mZenModeHelper.applyRestrictions();

        // All usages but alarm and media-like
        final IntArray mutedUsages = IntArray.wrap(new int[] {
            AudioAttributes.USAGE_NOTIFICATION,
            AudioAttributes.USAGE_NOTIFICATION_RINGTONE,
            AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_REQUEST,
            AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_INSTANT,
            AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_DELAYED,
            AudioAttributes.USAGE_NOTIFICATION_EVENT,
        });
        verify(mAppOps, atLeastOnce()).setAudioRestriction(AppOpsManager.OP_VIBRATE,
                mutedUsages.toArray(), AppOpsManager.MODE_IGNORED, new String[]{PKG_O});
        verify(mAppOps, atLeastOnce()).setAudioRestriction(AppOpsManager.OP_VIBRATE,
                audioUsagesComplement(mutedUsages.toArray()), AppOpsManager.MODE_ALLOWED,
                new String[]{PKG_O});

        mutedUsages.add(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION);

        verify(mAppOps, atLeastOnce()).setAudioRestriction(AppOpsManager.OP_PLAY_AUDIO,
                mutedUsages.toArray(), AppOpsManager.MODE_IGNORED, new String[]{PKG_O});
        verify(mAppOps, atLeastOnce()).setAudioRestriction(AppOpsManager.OP_PLAY_AUDIO,
                audioUsagesComplement(mutedUsages.toArray()), AppOpsManager.MODE_ALLOWED,
                new String[]{PKG_O});
    }

    @Test
    @EnableFlags(android.service.notification.Flags.FLAG_LISTENER_HINT_EXEMPT_PACKAGES)
    public void testZenOn_DisallowAlarmsMedia_AlarmMediaMuteApplied() {
        mZenModeHelper.mZenMode = ZEN_MODE_IMPORTANT_INTERRUPTIONS;
        mZenModeHelper.setPriorityOnlyDndExemptPackages(new String[]{PKG_O});
        mZenModeHelper.mConsolidatedPolicy = new Policy(0, 0, 0, 0, 0, 0);
        mZenModeHelper.applyRestrictions();

        final IntArray mutedUsages = IntArray.wrap(new int[] {
            AudioAttributes.USAGE_UNKNOWN,
            AudioAttributes.USAGE_MEDIA,
            AudioAttributes.USAGE_ALARM,
            AudioAttributes.USAGE_NOTIFICATION,
            AudioAttributes.USAGE_NOTIFICATION_RINGTONE,
            AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_REQUEST,
            AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_INSTANT,
            AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_DELAYED,
            AudioAttributes.USAGE_NOTIFICATION_EVENT,
            AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE,
            AudioAttributes.USAGE_GAME,
            AudioAttributes.USAGE_ASSISTANT,
        });
        for (int usage: mutedUsages.toArray()) {
            verify(mAppOps, times(1)).setAudioRestriction(AppOpsManager.OP_VIBRATE,
                    new int[]{usage}, AppOpsManager.MODE_IGNORED, new String[]{PKG_O});
        }
        verify(mAppOps, atLeastOnce()).setAudioRestriction(AppOpsManager.OP_VIBRATE,
                audioUsagesComplement(mutedUsages.toArray()), AppOpsManager.MODE_ALLOWED,
                null);

        mutedUsages.add(10, AudioAttributes.USAGE_ASSISTANCE_SONIFICATION);

        for (int usage: mutedUsages.toArray()) {
            verify(mAppOps, times(1)).setAudioRestriction(AppOpsManager.OP_PLAY_AUDIO,
                new int[]{usage}, AppOpsManager.MODE_IGNORED, new String[]{PKG_O});
        }
        verify(mAppOps, atLeastOnce()).setAudioRestriction(AppOpsManager.OP_PLAY_AUDIO,
                audioUsagesComplement(mutedUsages.toArray()), AppOpsManager.MODE_ALLOWED,
                null);
    }

    @Test
    @DisableFlags(android.service.notification.Flags.FLAG_LISTENER_HINT_EXEMPT_PACKAGES)
    public void testZenOn_DisallowAlarmsMedia_AlarmMediaMuteApplied_legacy() {
        mZenModeHelper.mZenMode = ZEN_MODE_IMPORTANT_INTERRUPTIONS;
        mZenModeHelper.setPriorityOnlyDndExemptPackages(new String[]{PKG_O});
        mZenModeHelper.mConsolidatedPolicy = new Policy(0, 0, 0, 0, 0, 0);
        mZenModeHelper.applyRestrictions();

        final IntArray mutedUsages = IntArray.wrap(new int[] {
                AudioAttributes.USAGE_UNKNOWN,
                AudioAttributes.USAGE_MEDIA,
                AudioAttributes.USAGE_ALARM,
                AudioAttributes.USAGE_NOTIFICATION,
                AudioAttributes.USAGE_NOTIFICATION_RINGTONE,
                AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_REQUEST,
                AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_INSTANT,
                AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_DELAYED,
                AudioAttributes.USAGE_NOTIFICATION_EVENT,
                AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE,
                AudioAttributes.USAGE_GAME,
                AudioAttributes.USAGE_ASSISTANT,
        });

        verify(mAppOps, atLeastOnce()).setAudioRestriction(AppOpsManager.OP_VIBRATE,
                mutedUsages.toArray(), AppOpsManager.MODE_IGNORED, new String[]{PKG_O});
        verify(mAppOps, atLeastOnce()).setAudioRestriction(AppOpsManager.OP_VIBRATE,
                audioUsagesComplement(mutedUsages.toArray()), AppOpsManager.MODE_ALLOWED,
                new String[]{PKG_O});

        mutedUsages.add(10, AudioAttributes.USAGE_ASSISTANCE_SONIFICATION);

        verify(mAppOps, atLeastOnce()).setAudioRestriction(AppOpsManager.OP_PLAY_AUDIO,
                mutedUsages.toArray(), AppOpsManager.MODE_IGNORED, new String[]{PKG_O});
        verify(mAppOps, atLeastOnce()).setAudioRestriction(AppOpsManager.OP_PLAY_AUDIO,
                audioUsagesComplement(mutedUsages.toArray()), AppOpsManager.MODE_ALLOWED,
                new String[]{PKG_O});
    }

    @Test
    @EnableFlags(android.service.notification.Flags.FLAG_LISTENER_HINT_EXEMPT_PACKAGES)
    public void testTotalSilence() {
        mZenModeHelper.mZenMode = Settings.Global.ZEN_MODE_NO_INTERRUPTIONS;
        // The following policy settings should not affect the restriction state
        mZenModeHelper.setPriorityOnlyDndExemptPackages(new String[]{PKG_O});
        mZenModeHelper.mConsolidatedPolicy = new Policy(Policy.PRIORITY_CATEGORY_ALARMS
                | PRIORITY_CATEGORY_MEDIA, 0, 0, 0, 0, 0);
        mZenModeHelper.applyRestrictions();

        final var mutedUsages = IntArray.wrap(new int[] {
            AudioAttributes.USAGE_UNKNOWN,
            AudioAttributes.USAGE_MEDIA,
            AudioAttributes.USAGE_ALARM,
            AudioAttributes.USAGE_NOTIFICATION,
            AudioAttributes.USAGE_NOTIFICATION_RINGTONE,
            AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_REQUEST,
            AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_INSTANT,
            AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_DELAYED,
            AudioAttributes.USAGE_NOTIFICATION_EVENT,
            AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE,
            AudioAttributes.USAGE_GAME,
            AudioAttributes.USAGE_ASSISTANT,
        });

        // Total silence will silence alarms, media and system noises (but not vibrations)
        for (int usage: mutedUsages.toArray()) {
            verify(mAppOps, times(1)).setAudioRestriction(AppOpsManager.OP_VIBRATE,
                    new int[]{usage}, AppOpsManager.MODE_IGNORED, null);
        }
        verify(mAppOps, atLeastOnce()).setAudioRestriction(AppOpsManager.OP_VIBRATE,
                audioUsagesComplement(mutedUsages.toArray()), AppOpsManager.MODE_ALLOWED, null);

        mutedUsages.add(10, AudioAttributes.USAGE_ASSISTANCE_SONIFICATION);
        for (int usage: mutedUsages.toArray()) {
            verify(mAppOps, times(1)).setAudioRestriction(AppOpsManager.OP_PLAY_AUDIO,
                    new int[]{usage}, AppOpsManager.MODE_IGNORED, null);
        }
        verify(mAppOps, atLeastOnce()).setAudioRestriction(AppOpsManager.OP_PLAY_AUDIO,
                audioUsagesComplement(mutedUsages.toArray()), AppOpsManager.MODE_ALLOWED, null);
    }

    @Test
    @DisableFlags(android.service.notification.Flags.FLAG_LISTENER_HINT_EXEMPT_PACKAGES)
    public void testTotalSilence_legacy() {
        mZenModeHelper.mZenMode = Settings.Global.ZEN_MODE_NO_INTERRUPTIONS;
        // The following policy settings should not affect the restriction state
        mZenModeHelper.setPriorityOnlyDndExemptPackages(new String[]{PKG_O});
        mZenModeHelper.mConsolidatedPolicy = new Policy(Policy.PRIORITY_CATEGORY_ALARMS
                | PRIORITY_CATEGORY_MEDIA, 0, 0, 0, 0, 0);
        mZenModeHelper.applyRestrictions();

        final var mutedUsages = IntArray.wrap(new int[] {
                AudioAttributes.USAGE_UNKNOWN,
                AudioAttributes.USAGE_MEDIA,
                AudioAttributes.USAGE_ALARM,
                AudioAttributes.USAGE_NOTIFICATION,
                AudioAttributes.USAGE_NOTIFICATION_RINGTONE,
                AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_REQUEST,
                AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_INSTANT,
                AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_DELAYED,
                AudioAttributes.USAGE_NOTIFICATION_EVENT,
                AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE,
                AudioAttributes.USAGE_GAME,
                AudioAttributes.USAGE_ASSISTANT,
        });

        // Total silence will silence alarms, media and system noises (but not vibrations)
        verify(mAppOps, atLeastOnce()).setAudioRestriction(AppOpsManager.OP_VIBRATE,
                mutedUsages.toArray(), AppOpsManager.MODE_IGNORED, null);

        verify(mAppOps, atLeastOnce()).setAudioRestriction(AppOpsManager.OP_VIBRATE,
                audioUsagesComplement(mutedUsages.toArray()), AppOpsManager.MODE_ALLOWED, null);

        mutedUsages.add(10, AudioAttributes.USAGE_ASSISTANCE_SONIFICATION);
        verify(mAppOps, atLeastOnce()).setAudioRestriction(AppOpsManager.OP_PLAY_AUDIO,
                mutedUsages.toArray(), AppOpsManager.MODE_IGNORED, null);
        verify(mAppOps, atLeastOnce()).setAudioRestriction(AppOpsManager.OP_PLAY_AUDIO,
                audioUsagesComplement(mutedUsages.toArray()), AppOpsManager.MODE_ALLOWED, null);

    }

    @Test
    @EnableFlags(android.service.notification.Flags.FLAG_LISTENER_HINT_EXEMPT_PACKAGES)
    public void testAlarmsOnly_alarmMediaMuteNotApplied() {
        mZenModeHelper.mZenMode = Settings.Global.ZEN_MODE_ALARMS;
        mZenModeHelper.setPriorityOnlyDndExemptPackages(new String[]{PKG_O});
        mZenModeHelper.mConsolidatedPolicy = new Policy(0, 0, 0, 0, 0, 0);
        mZenModeHelper.applyRestrictions();

        // Alarms only mode will not silence alarms, media
        // Will silence calls despite priority-mode config
        final var mutedUsages = IntArray.wrap(new int[] {
                AudioAttributes.USAGE_NOTIFICATION,
                AudioAttributes.USAGE_NOTIFICATION_RINGTONE,
                AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_REQUEST,
                AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_INSTANT,
                AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_DELAYED,
                AudioAttributes.USAGE_NOTIFICATION_EVENT,
        });

        for (int usage: mutedUsages.toArray()) {
            verify(mAppOps, atLeastOnce()).setAudioRestriction(AppOpsManager.OP_VIBRATE,
                    new int[]{usage}, AppOpsManager.MODE_IGNORED, null);
        }
        verify(mAppOps, atLeastOnce()).setAudioRestriction(AppOpsManager.OP_VIBRATE,
                audioUsagesComplement(mutedUsages.toArray()), AppOpsManager.MODE_ALLOWED, null);

        // Alarms only will silence system noises (but not vibrations)
        mutedUsages.add(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION);
        for (int usage: mutedUsages.toArray()) {
            verify(mAppOps, atLeastOnce()).setAudioRestriction(AppOpsManager.OP_PLAY_AUDIO,
                    new int[]{usage}, AppOpsManager.MODE_IGNORED, null);
        }
        verify(mAppOps, atLeastOnce()).setAudioRestriction(AppOpsManager.OP_PLAY_AUDIO,
                audioUsagesComplement(mutedUsages.toArray()), AppOpsManager.MODE_ALLOWED, null);
    }

    @Test
    @DisableFlags(android.service.notification.Flags.FLAG_LISTENER_HINT_EXEMPT_PACKAGES)
    public void testAlarmsOnly_alarmMediaMuteNotApplied_legacy() {
        mZenModeHelper.mZenMode = Settings.Global.ZEN_MODE_ALARMS;
        mZenModeHelper.setPriorityOnlyDndExemptPackages(new String[]{PKG_O});
        mZenModeHelper.mConsolidatedPolicy = new Policy(0, 0, 0, 0, 0, 0);
        mZenModeHelper.applyRestrictions();

        // Alarms only mode will not silence alarms, media
        // Will silence calls despite priority-mode config
        final var mutedUsages = IntArray.wrap(new int[] {
            AudioAttributes.USAGE_NOTIFICATION,
            AudioAttributes.USAGE_NOTIFICATION_RINGTONE,
            AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_REQUEST,
            AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_INSTANT,
            AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_DELAYED,
            AudioAttributes.USAGE_NOTIFICATION_EVENT,
        });

        verify(mAppOps, atLeastOnce()).setAudioRestriction(AppOpsManager.OP_VIBRATE,
                mutedUsages.toArray(), AppOpsManager.MODE_IGNORED, null);
        verify(mAppOps, atLeastOnce()).setAudioRestriction(AppOpsManager.OP_VIBRATE,
                audioUsagesComplement(mutedUsages.toArray()), AppOpsManager.MODE_ALLOWED, null);

        // Alarms only will silence system noises (but not vibrations)
        mutedUsages.add(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION);
        verify(mAppOps, atLeastOnce()).setAudioRestriction(AppOpsManager.OP_PLAY_AUDIO,
                mutedUsages.toArray(), AppOpsManager.MODE_IGNORED, null);
        verify(mAppOps, atLeastOnce()).setAudioRestriction(AppOpsManager.OP_PLAY_AUDIO,
                audioUsagesComplement(mutedUsages.toArray()), AppOpsManager.MODE_ALLOWED, null);
    }

    @Test
    @EnableFlags(android.service.notification.Flags.FLAG_LISTENER_HINT_EXEMPT_PACKAGES)
    public void testZenAllCannotBypass() {
        // Only audio attributes with SUPPRESIBLE_NEVER can bypass
        // with special case USAGE_ASSISTANCE_SONIFICATION
        mZenModeHelper.mZenMode = ZEN_MODE_IMPORTANT_INTERRUPTIONS;
        mZenModeHelper.setPriorityOnlyDndExemptPackages(new String[]{PKG_O});
        mZenModeHelper.mConsolidatedPolicy = new Policy(0, 0, 0, 0, 0, 0);
        mZenModeHelper.applyRestrictions();

        final var mutedUsages = IntArray.wrap(new int[] {
            AudioAttributes.USAGE_UNKNOWN,
            AudioAttributes.USAGE_MEDIA,
            AudioAttributes.USAGE_ALARM,
            AudioAttributes.USAGE_NOTIFICATION,
            AudioAttributes.USAGE_NOTIFICATION_RINGTONE,
            AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_REQUEST,
            AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_INSTANT,
            AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_DELAYED,
            AudioAttributes.USAGE_NOTIFICATION_EVENT,
            AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE,
            AudioAttributes.USAGE_GAME,
            AudioAttributes.USAGE_ASSISTANT,
        });

        // Total silence will silence alarms, media, and system noises (but not vibrations)
        for (int usage: mutedUsages.toArray()) {
            verify(mAppOps, times(1)).setAudioRestriction(AppOpsManager.OP_VIBRATE,
                    new int[]{usage}, AppOpsManager.MODE_IGNORED, new String[]{PKG_O});
        }
        verify(mAppOps, atLeastOnce()).setAudioRestriction(AppOpsManager.OP_VIBRATE,
                audioUsagesComplement(mutedUsages.toArray()), AppOpsManager.MODE_ALLOWED,
                null);

        mutedUsages.add(10, AudioAttributes.USAGE_ASSISTANCE_SONIFICATION);
        for (int usage: mutedUsages.toArray()) {
            verify(mAppOps, times(1)).setAudioRestriction(AppOpsManager.OP_PLAY_AUDIO,
                    new int[]{usage}, AppOpsManager.MODE_IGNORED, new String[]{PKG_O});
        }
        verify(mAppOps, atLeastOnce()).setAudioRestriction(AppOpsManager.OP_PLAY_AUDIO,
                audioUsagesComplement(mutedUsages.toArray()), AppOpsManager.MODE_ALLOWED,
                null);
    }

    @Test
    @DisableFlags(android.service.notification.Flags.FLAG_LISTENER_HINT_EXEMPT_PACKAGES)
    public void testZenAllCannotBypass_legacy() {
        // Only audio attributes with SUPPRESIBLE_NEVER can bypass
        // with special case USAGE_ASSISTANCE_SONIFICATION
        mZenModeHelper.mZenMode = ZEN_MODE_IMPORTANT_INTERRUPTIONS;
        mZenModeHelper.setPriorityOnlyDndExemptPackages(new String[]{PKG_O});
        mZenModeHelper.mConsolidatedPolicy = new Policy(0, 0, 0, 0, 0, 0);
        mZenModeHelper.applyRestrictions();

        final var mutedUsages = IntArray.wrap(new int[] {
                AudioAttributes.USAGE_UNKNOWN,
                AudioAttributes.USAGE_MEDIA,
                AudioAttributes.USAGE_ALARM,
                AudioAttributes.USAGE_NOTIFICATION,
                AudioAttributes.USAGE_NOTIFICATION_RINGTONE,
                AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_REQUEST,
                AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_INSTANT,
                AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_DELAYED,
                AudioAttributes.USAGE_NOTIFICATION_EVENT,
                AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE,
                AudioAttributes.USAGE_GAME,
                AudioAttributes.USAGE_ASSISTANT,
        });

        // Total silence will silence alarms, media, and system noises (but not vibrations)
        verify(mAppOps, atLeastOnce()).setAudioRestriction(AppOpsManager.OP_VIBRATE,
                mutedUsages.toArray(), AppOpsManager.MODE_IGNORED, new String[]{PKG_O});
        verify(mAppOps, atLeastOnce()).setAudioRestriction(AppOpsManager.OP_VIBRATE,
                audioUsagesComplement(mutedUsages.toArray()), AppOpsManager.MODE_ALLOWED,
                new String[]{PKG_O});

        mutedUsages.add(10, AudioAttributes.USAGE_ASSISTANCE_SONIFICATION);
        verify(mAppOps, atLeastOnce()).setAudioRestriction(AppOpsManager.OP_PLAY_AUDIO,
                mutedUsages.toArray(), AppOpsManager.MODE_IGNORED, new String[]{PKG_O});
        verify(mAppOps, atLeastOnce()).setAudioRestriction(AppOpsManager.OP_PLAY_AUDIO,
                audioUsagesComplement(mutedUsages.toArray()), AppOpsManager.MODE_ALLOWED,
                new String[]{PKG_O});
    }

    @Test
    public void testTotalSilence_consolidatedPolicyDisallowsAll() {
        // Start with zen mode off just to make sure global/manual mode isn't doing anything.
        mZenModeHelper.mZenMode = ZEN_MODE_OFF;

        // Create a zen rule that calls for total silence via zen mode, but does not specify any
        // particular policy. This confirms that the application of the policy is based only on the
        // actual zen mode setting.
        AutomaticZenRule azr = new AutomaticZenRule.Builder("OriginalName", CONDITION_ID)
                .setInterruptionFilter(INTERRUPTION_FILTER_NONE)
                .build();
        String ruleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), azr, ORIGIN_SYSTEM, "reason", SYSTEM_UID);

        // Enable rule
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, ruleId,
                new Condition(azr.getConditionId(), "", STATE_TRUE), ORIGIN_SYSTEM,
                SYSTEM_UID);

        // Confirm that the consolidated policy doesn't allow anything
        NotificationManager.Policy policy = mZenModeHelper.getConsolidatedNotificationPolicy();
        assertThat(policy.allowAlarms()).isFalse();
        assertThat(policy.allowMedia()).isFalse();
        assertThat(policy.allowCalls()).isFalse();
        assertThat(policy.allowMessages()).isFalse();
        assertThat(policy.allowConversations()).isFalse();
        assertThat(policy.allowEvents()).isFalse();
        assertThat(policy.allowReminders()).isFalse();
        assertThat(policy.allowRepeatCallers()).isFalse();
        assertThat(policy.allowPriorityChannels()).isFalse();
    }

    @Test
    @EnableFlags(FLAG_FILTER_CALL_ON_LISTENER_HINT)
    public void testSuppressedCallEffects_matchesCallFilter() {
        var pm = mContext.getPackageManager();
        assumeFalse(pm.hasSystemFeature(PackageManager.FEATURE_WATCH));
        // With suppressed effects, regardless of Zen state, all calls should be filtered out
        mZenModeHelper.setSuppressedEffects(ZenModeHelper.SUPPRESSED_EFFECT_CALLS);

        mZenModeHelper.mZenMode = ZEN_MODE_OFF;
        assertFalse(mZenModeHelper.matchesCallFilter(UserHandle.CURRENT, null, null, 0, 0, 0));

        mZenModeHelper.mZenMode = ZEN_MODE_IMPORTANT_INTERRUPTIONS;
        mZenModeHelper.mConsolidatedPolicy = new Policy(PRIORITY_CATEGORY_CALLS,
                PRIORITY_SENDERS_ANY, PRIORITY_SENDERS_ANY, 0, CONVERSATION_SENDERS_ANYONE);

        assertFalse(mZenModeHelper.matchesCallFilter(UserHandle.CURRENT, null, null, 0, 0, 0));

        mZenModeHelper.mConsolidatedPolicy = new Policy(0,
                PRIORITY_SENDERS_ANY, PRIORITY_SENDERS_ANY, 0, CONVERSATION_SENDERS_ANYONE);
        assertFalse(mZenModeHelper.matchesCallFilter(UserHandle.CURRENT, null, null, 0, 0, 0));
    }

    @Test
    @EnableFlags(FLAG_FILTER_CALL_ON_LISTENER_HINT)
    public void testSuppressedCallEffects_matchesCallFilter_LegacyOnWatch() {
        // Verify retainining legacy behavior on Watch
        var pm = mContext.getPackageManager();
        assumeTrue(pm.hasSystemFeature(PackageManager.FEATURE_WATCH));

        mZenModeHelper.setSuppressedEffects(ZenModeHelper.SUPPRESSED_EFFECT_CALLS);

        mZenModeHelper.mZenMode = ZEN_MODE_OFF;
        // Should be allowed because suppression check is skipped
        assertTrue(mZenModeHelper.matchesCallFilter(UserHandle.CURRENT, null, null, 0, 0, 0));
    }

    @Test
    @DisableFlags(FLAG_FILTER_CALL_ON_LISTENER_HINT)
    public void testSuppressedCallEffects_matchesCallFilter_flagDisabled() {
        // With suppressed effects, but flag disabled, calls should NOT be filtered out by
        // suppression
        mZenModeHelper.setSuppressedEffects(ZenModeHelper.SUPPRESSED_EFFECT_CALLS);

        mZenModeHelper.mZenMode = ZEN_MODE_OFF;
        // Should be allowed because suppression check is skipped
        assertTrue(mZenModeHelper.matchesCallFilter(UserHandle.CURRENT, null, null, 0, 0, 0));
    }

    @Test
    public void testNoSuppressedCallEffects_matchesCallFilter() {
        // Without suppressed effects, zen-based call filtering should apply correctly
        mZenModeHelper.setSuppressedEffects(0);

        mZenModeHelper.mZenMode = ZEN_MODE_OFF;
        assertTrue(mZenModeHelper.matchesCallFilter(UserHandle.CURRENT, null, null, 0, 0, 0));

        // Without suppressed effects, calls should be allowed by a permissive policy.
        mZenModeHelper.mZenMode = ZEN_MODE_IMPORTANT_INTERRUPTIONS;
        mZenModeHelper.mConsolidatedPolicy = new Policy(PRIORITY_CATEGORY_CALLS,
                PRIORITY_SENDERS_ANY, PRIORITY_SENDERS_ANY, 0, CONVERSATION_SENDERS_ANYONE);
        assertTrue(mZenModeHelper.matchesCallFilter(UserHandle.CURRENT, null, null, 0, 0, 0));

        // Without suppressed effects, calls should be blocked by a non-permissive policy.
        mZenModeHelper.mConsolidatedPolicy = new Policy(0,
                PRIORITY_SENDERS_ANY, PRIORITY_SENDERS_ANY, 0, CONVERSATION_SENDERS_ANYONE);
        assertFalse(mZenModeHelper.matchesCallFilter(UserHandle.CURRENT, null, null, 0, 0, 0));
    }

    @Test
    public void testAlarmsOnly_consolidatedPolicyOnlyAllowsAlarmsAndMedia() {
        // Start with zen mode off just to make sure global/manual mode isn't doing anything.
        mZenModeHelper.mZenMode = ZEN_MODE_OFF;

        // Create a zen rule that calls for alarms only via zen mode, but does not specify any
        // particular policy. This confirms that the application of the policy is based only on the
        // actual zen mode setting.
        AutomaticZenRule azr = new AutomaticZenRule.Builder("OriginalName", CONDITION_ID)
                .setInterruptionFilter(INTERRUPTION_FILTER_ALARMS)
                .build();
        String ruleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), azr, ORIGIN_SYSTEM, "reason", SYSTEM_UID);

        // Enable rule
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, ruleId,
                new Condition(azr.getConditionId(), "", STATE_TRUE), ORIGIN_SYSTEM,
                SYSTEM_UID);

        // Confirm that the consolidated policy allows only alarms and media and nothing else
        NotificationManager.Policy policy = mZenModeHelper.getConsolidatedNotificationPolicy();
        assertThat(policy.allowAlarms()).isTrue();
        assertThat(policy.allowMedia()).isTrue();
        assertThat(policy.allowCalls()).isFalse();
        assertThat(policy.allowMessages()).isFalse();
        assertThat(policy.allowConversations()).isFalse();
        assertThat(policy.allowEvents()).isFalse();
        assertThat(policy.allowReminders()).isFalse();
        assertThat(policy.allowRepeatCallers()).isFalse();
        assertThat(policy.allowPriorityChannels()).isFalse();
    }

    @Test
    public void testZenSetInternalRinger_AllPriorityNotificationSoundsMuted() {
        AudioManagerInternal mAudioManager = mock(AudioManagerInternal.class);
        mZenModeHelper.mAudioManager = mAudioManager;
        Global.putString(mContext.getContentResolver(), Global.ZEN_MODE_RINGER_LEVEL,
                Integer.toString(AudioManager.RINGER_MODE_NORMAL));

        // 1. Current ringer is normal
        when(mAudioManager.getRingerModeInternal()).thenReturn(AudioManager.RINGER_MODE_NORMAL);
        // Set zen to priority-only with all notification sounds muted (so ringer will be muted)
        Policy totalSilence = new Policy(0, 0, 0);
        mZenModeHelper.setNotificationPolicy(UserHandle.CURRENT, totalSilence, ORIGIN_APP, 1);
        mZenModeHelper.mZenMode = ZEN_MODE_IMPORTANT_INTERRUPTIONS;

        // 2. verify ringer is unchanged
        mZenModeHelper.applyZenToRingerMode();
        verify(mAudioManager, never()).setRingerModeInternal(AudioManager.RINGER_MODE_SILENT,
                mZenModeHelper.TAG);

        // 3. apply zen off - verify zen is set to previous ringer (normal)
        when(mAudioManager.getRingerModeInternal()).thenReturn(AudioManager.RINGER_MODE_SILENT);
        mZenModeHelper.mZenMode = ZEN_MODE_OFF;
        mZenModeHelper.applyZenToRingerMode();
        verify(mAudioManager, atLeastOnce()).setRingerModeInternal(AudioManager.RINGER_MODE_NORMAL,
                mZenModeHelper.TAG);
    }

    @Test
    public void testRingerAffectedStreamsTotalSilence() {
        // in total silence:
        // ringtone, notification, system, alarm, streams, music are affected by ringer mode
        mZenModeHelper.mZenMode = Settings.Global.ZEN_MODE_NO_INTERRUPTIONS;
        ZenModeHelper.RingerModeDelegate ringerModeDelegate =
                mZenModeHelper.new RingerModeDelegate();
        int ringerModeAffectedStreams = ringerModeDelegate.getRingerModeAffectedStreams(0);
        assertTrue((ringerModeAffectedStreams & (1 << AudioSystem.STREAM_RING)) != 0);
        assertTrue((ringerModeAffectedStreams & (1 << AudioSystem.STREAM_NOTIFICATION))
                != 0);
        assertTrue((ringerModeAffectedStreams & (1 << AudioSystem.STREAM_SYSTEM)) != 0);
        assertTrue((ringerModeAffectedStreams & (1 << AudioSystem.STREAM_ALARM)) != 0);
        assertTrue((ringerModeAffectedStreams & (1 << AudioSystem.STREAM_MUSIC)) != 0);
        assertTrue((ringerModeAffectedStreams & (1 << AudioSystem.STREAM_ASSISTANT)) != 0);
    }

    @Test
    public void testRingerAffectedStreamsPriorityOnly() {
        // in priority only mode:
        // ringtone, notification and system streams are affected by ringer mode
        mZenModeHelper.setManualZenMode(UserHandle.CURRENT, ZEN_MODE_IMPORTANT_INTERRUPTIONS,
                Uri.EMPTY, ORIGIN_APP, "test", "caller", 1);
        ZenModeHelper.RingerModeDelegate ringerModeDelegateRingerMuted =
                mZenModeHelper.new RingerModeDelegate();

        int ringerModeAffectedStreams =
                ringerModeDelegateRingerMuted.getRingerModeAffectedStreams(0);
        assertTrue((ringerModeAffectedStreams & (1 << AudioSystem.STREAM_RING)) != 0);
        assertTrue((ringerModeAffectedStreams & (1 << AudioSystem.STREAM_NOTIFICATION))
                != 0);
        assertTrue((ringerModeAffectedStreams & (1 << AudioSystem.STREAM_SYSTEM)) != 0);
        assertTrue((ringerModeAffectedStreams & (1 << AudioSystem.STREAM_ALARM)) == 0);
        assertTrue((ringerModeAffectedStreams & (1 << AudioSystem.STREAM_MUSIC)) == 0);
        assertTrue((ringerModeAffectedStreams & (1 << AudioSystem.STREAM_ASSISTANT)) == 0);

        // even when ringer is muted (since all ringer sounds cannot bypass DND),
        // system stream is still affected by ringer mode
        mZenModeHelper.setNotificationPolicy(UserHandle.CURRENT, new Policy(0, 0, 0), ORIGIN_APP,
                1);
        mZenModeHelper.setManualZenMode(UserHandle.CURRENT, ZEN_MODE_IMPORTANT_INTERRUPTIONS,
                Uri.EMPTY, ORIGIN_APP, "test", "caller", 1);
        ZenModeHelper.RingerModeDelegate ringerModeDelegateRingerNotMuted =
                mZenModeHelper.new RingerModeDelegate();

        int ringerMutedRingerModeAffectedStreams =
                ringerModeDelegateRingerNotMuted.getRingerModeAffectedStreams(0);
        assertTrue((ringerMutedRingerModeAffectedStreams & (1 << AudioSystem.STREAM_RING)) != 0);
        assertTrue((ringerMutedRingerModeAffectedStreams & (1 << AudioSystem.STREAM_NOTIFICATION))
                != 0);
        assertTrue((ringerMutedRingerModeAffectedStreams & (1 << AudioSystem.STREAM_SYSTEM))
                != 0);
        assertTrue((ringerMutedRingerModeAffectedStreams & (1 << AudioSystem.STREAM_ALARM)) == 0);
        assertTrue((ringerMutedRingerModeAffectedStreams & (1 << AudioSystem.STREAM_MUSIC)) == 0);
        assertTrue((ringerModeAffectedStreams & (1 << AudioSystem.STREAM_ASSISTANT)) == 0);
    }

    @Test
    public void applyZenToRingerMode_ZEN_MODE_IMPORTANT_INTERRUPTIONS() {
        AudioManagerInternal mAudioManager = mock(AudioManagerInternal.class);
        mZenModeHelper.mAudioManager = mAudioManager;
        Global.putString(mContext.getContentResolver(), Global.ZEN_MODE_RINGER_LEVEL,
                Integer.toString(AudioManager.RINGER_MODE_NORMAL));

        // 1. Current ringer is normal
        when(mAudioManager.getRingerModeInternal()).thenReturn(AudioManager.RINGER_MODE_NORMAL);
        mZenModeHelper.mZenMode = ZEN_MODE_IMPORTANT_INTERRUPTIONS;

        // 2. apply priority only zen - verify ringer is normal
        mZenModeHelper.applyZenToRingerMode();
        verify(mAudioManager, atLeastOnce()).setRingerModeInternal(AudioManager.RINGER_MODE_NORMAL,
                mZenModeHelper.TAG);

        // 3.  apply zen off - verify ringer remains normal
        when(mAudioManager.getRingerModeInternal()).thenReturn(AudioManager.RINGER_MODE_NORMAL);
        mZenModeHelper.mZenMode = ZEN_MODE_OFF;
        mZenModeHelper.applyZenToRingerMode();
        verify(mAudioManager, atLeastOnce()).setRingerModeInternal(AudioManager.RINGER_MODE_NORMAL,
                mZenModeHelper.TAG);
    }

    @Test
    public void testZenSetInternalRinger_NotAllPriorityNotificationSoundsMuted_StartSilent() {
        AudioManagerInternal mAudioManager = mock(AudioManagerInternal.class);
        mZenModeHelper.mAudioManager = mAudioManager;
        Global.putString(mContext.getContentResolver(), Global.ZEN_MODE_RINGER_LEVEL,
                Integer.toString(AudioManager.RINGER_MODE_SILENT));

        // 1. Current ringer is silent
        when(mAudioManager.getRingerModeInternal()).thenReturn(AudioManager.RINGER_MODE_SILENT);
        mZenModeHelper.mZenMode = ZEN_MODE_IMPORTANT_INTERRUPTIONS;

        // 2. apply priority only zen - verify ringer is silent
        mZenModeHelper.applyZenToRingerMode();
        verify(mAudioManager, atLeastOnce()).setRingerModeInternal(AudioManager.RINGER_MODE_SILENT,
                mZenModeHelper.TAG);

        // 3. apply zen-off - verify ringer is still silent
        when(mAudioManager.getRingerModeInternal()).thenReturn(AudioManager.RINGER_MODE_SILENT);
        mZenModeHelper.mZenMode = ZEN_MODE_OFF;
        mZenModeHelper.applyZenToRingerMode();
        verify(mAudioManager, atLeastOnce()).setRingerModeInternal(AudioManager.RINGER_MODE_SILENT,
                mZenModeHelper.TAG);
    }

    @Test
    public void testZenSetInternalRinger_NotAllPriorityNotificationSoundsMuted_RingerChanges() {
        AudioManagerInternal mAudioManager = mock(AudioManagerInternal.class);
        mZenModeHelper.mAudioManager = mAudioManager;
        Global.putString(mContext.getContentResolver(), Global.ZEN_MODE_RINGER_LEVEL,
                Integer.toString(AudioManager.RINGER_MODE_NORMAL));

        // 1. Current ringer is normal
        when(mAudioManager.getRingerModeInternal()).thenReturn(AudioManager.RINGER_MODE_NORMAL);
        // Set zen to priority-only with all notification sounds muted (so ringer will be muted)
        mZenModeHelper.mZenMode = ZEN_MODE_IMPORTANT_INTERRUPTIONS;

        // 2. apply priority only zen - verify zen will still be normal
        mZenModeHelper.applyZenToRingerMode();
        verify(mAudioManager, atLeastOnce()).setRingerModeInternal(AudioManager.RINGER_MODE_NORMAL,
                mZenModeHelper.TAG);

        // 3. change ringer from normal to silent, verify previous ringer set to new ringer (silent)
        ZenModeHelper.RingerModeDelegate ringerModeDelegate =
                mZenModeHelper.new RingerModeDelegate();
        ringerModeDelegate.onSetRingerModeInternal(AudioManager.RINGER_MODE_NORMAL,
                AudioManager.RINGER_MODE_SILENT, "test", AudioManager.RINGER_MODE_NORMAL,
                VolumePolicy.DEFAULT);
        assertEquals(AudioManager.RINGER_MODE_SILENT, Global.getInt(mContext.getContentResolver(),
                Global.ZEN_MODE_RINGER_LEVEL, AudioManager.RINGER_MODE_NORMAL));

        // 4.  apply zen off - verify ringer still silenced
        when(mAudioManager.getRingerModeInternal()).thenReturn(AudioManager.RINGER_MODE_SILENT);
        mZenModeHelper.mZenMode = ZEN_MODE_OFF;
        mZenModeHelper.applyZenToRingerMode();
        verify(mAudioManager, atLeastOnce()).setRingerModeInternal(AudioManager.RINGER_MODE_SILENT,
                mZenModeHelper.TAG);
    }

    @Test
    public void testSilentRingerSavedInZenOff_startsZenOff() {
        AudioManagerInternal mAudioManager = mock(AudioManagerInternal.class);
        mZenModeHelper.mConfig = new ZenModeConfig();
        mZenModeHelper.mAudioManager = mAudioManager;

        // apply zen off multiple times - verify ringer is not set to normal
        when(mAudioManager.getRingerModeInternal()).thenReturn(AudioManager.RINGER_MODE_SILENT);
        for (int i = 0; i < 3; i++) {
            mZenModeHelper.setManualZenMode(UserHandle.CURRENT, ZEN_MODE_OFF, Uri.EMPTY,
                    ORIGIN_APP, "test", "caller", 1);
        }
        verify(mAudioManager, never()).setRingerModeInternal(AudioManager.RINGER_MODE_NORMAL,
                mZenModeHelper.TAG);
    }

    @Test
    public void testSilentRingerSavedOnZenOff_startsZenOn() {
        AudioManagerInternal mAudioManager = mock(AudioManagerInternal.class);
        mZenModeHelper.mAudioManager = mAudioManager;

        // previously set silent ringer
        ZenModeHelper.RingerModeDelegate ringerModeDelegate =
                mZenModeHelper.new RingerModeDelegate();
        ringerModeDelegate.onSetRingerModeInternal(AudioManager.RINGER_MODE_NORMAL,
                AudioManager.RINGER_MODE_SILENT, "test", AudioManager.RINGER_MODE_NORMAL,
                VolumePolicy.DEFAULT);
        assertEquals(AudioManager.RINGER_MODE_SILENT, Global.getInt(mContext.getContentResolver(),
                Global.ZEN_MODE_RINGER_LEVEL, AudioManager.RINGER_MODE_NORMAL));

        // apply zen on multiple times - verify ringer is not set to normal
        when(mAudioManager.getRingerModeInternal()).thenReturn(AudioManager.RINGER_MODE_SILENT);
        for (int i = 0; i < 3; i++) {
            // if zen doesn't change, zen should not reapply itself to the ringer
            mZenModeHelper.setManualZenMode(UserHandle.CURRENT, ZEN_MODE_OFF, Uri.EMPTY,
                    ORIGIN_APP, "test", "caller", 1);
        }
        verify(mAudioManager, never()).setRingerModeInternal(AudioManager.RINGER_MODE_NORMAL,
                mZenModeHelper.TAG);
    }

    @Test
    public void testVibrateRingerSavedOnZenOff_startsZenOn() {
        AudioManagerInternal mAudioManager = mock(AudioManagerInternal.class);
        mZenModeHelper.mAudioManager = mAudioManager;

        // previously set silent ringer
        ZenModeHelper.RingerModeDelegate ringerModeDelegate =
                mZenModeHelper.new RingerModeDelegate();
        ringerModeDelegate.onSetRingerModeInternal(AudioManager.RINGER_MODE_NORMAL,
                AudioManager.RINGER_MODE_VIBRATE, "test", AudioManager.RINGER_MODE_NORMAL,
                VolumePolicy.DEFAULT);
        assertEquals(AudioManager.RINGER_MODE_VIBRATE, Global.getInt(mContext.getContentResolver(),
                Global.ZEN_MODE_RINGER_LEVEL, AudioManager.RINGER_MODE_NORMAL));

        // apply zen off multiple times - verify ringer is not set to normal
        when(mAudioManager.getRingerModeInternal()).thenReturn(AudioManager.RINGER_MODE_VIBRATE);
        for (int i = 0; i < 3; i++) {
            // if zen doesn't change, zen should not reapply itself to the ringer
            mZenModeHelper.setManualZenMode(UserHandle.CURRENT, ZEN_MODE_OFF, Uri.EMPTY,
                    ORIGIN_APP, "test", "caller", 1);
        }
        verify(mAudioManager, never()).setRingerModeInternal(AudioManager.RINGER_MODE_NORMAL,
                mZenModeHelper.TAG);
    }

    @Test
    public void testSetConfig_updatesAudioEventually() {
        AudioManagerInternal mAudioManager = mock(AudioManagerInternal.class);
        mZenModeHelper.mAudioManager = mAudioManager;
        setupZenConfig();
        mTestableLooper.processAllMessages();
        reset(mAudioManager);

        // Turn manual zen mode on
        mZenModeHelper.setManualZenMode(UserHandle.CURRENT, ZEN_MODE_IMPORTANT_INTERRUPTIONS, null,
                ORIGIN_APP, null, "test", CUSTOM_PKG_UID);

        // audio manager shouldn't do anything until the handler processes its messages
        verify(mAudioManager, never()).updateRingerModeAffectedStreamsInternal();

        // now process the looper's messages
        mTestableLooper.processAllMessages();

        // Expect calls to audio manager
        verify(mAudioManager, times(1)).updateRingerModeAffectedStreamsInternal();

        // called during applyZenToRingerMode(), which should be true since zen changed
        verify(mAudioManager, atLeastOnce()).getRingerModeInternal();
    }

    @Test
    public void testSetConfig_updatesAudioForSequentialChangesToZenMode() {
        AudioManagerInternal mAudioManager = mock(AudioManagerInternal.class);
        mZenModeHelper.mAudioManager = mAudioManager;
        setupZenConfig();
        mTestableLooper.processAllMessages();
        reset(mAudioManager);

        // Turn manual zen mode on
        mZenModeHelper.setManualZenMode(
                UserHandle.CURRENT,
                ZEN_MODE_IMPORTANT_INTERRUPTIONS,
                null,
                ORIGIN_APP,
                null,
                "test",
                CUSTOM_PKG_UID);
        mZenModeHelper.setManualZenMode(
                UserHandle.CURRENT,
                ZEN_MODE_IMPORTANT_INTERRUPTIONS,
                null,
                ORIGIN_APP,
                null,
                "test",
                CUSTOM_PKG_UID);

        // audio manager shouldn't do anything until the handler processes its messages
        verify(mAudioManager, never()).updateRingerModeAffectedStreamsInternal();

        // now process the looper's messages
        mTestableLooper.processAllMessages();

        // Expect calls to audio manager
        verify(mAudioManager, times(2)).updateRingerModeAffectedStreamsInternal();
        verify(mAudioManager, times(1)).setRingerModeInternal(anyInt(), anyString());

        // called during applyZenToRingerMode(), which should be true since zen changed
        verify(mAudioManager, atLeastOnce()).getRingerModeInternal();
    }

    @Test
    public void testParcelConfig() {
        mZenModeHelper.setNotificationPolicy(UserHandle.CURRENT,
                new Policy(PRIORITY_CATEGORY_EVENTS
                        | PRIORITY_CATEGORY_MESSAGES | PRIORITY_CATEGORY_REPEAT_CALLERS
                        | PRIORITY_CATEGORY_CONVERSATIONS, PRIORITY_SENDERS_STARRED,
                        PRIORITY_SENDERS_STARRED, 0, CONVERSATION_SENDERS_ANYONE),
                ORIGIN_UNKNOWN,
                1);
        mZenModeHelper.setManualZenRuleDeviceEffects(UserHandle.CURRENT,
                new ZenDeviceEffects.Builder()
                        .setShouldDimWallpaper(true)
                        .setShouldDisplayGrayscale(true)
                        .setShouldUseNightMode(true)
                        .build(),
                ORIGIN_UNKNOWN, "test", 1);
        mZenModeHelper.setManualZenMode(UserHandle.CURRENT, ZEN_MODE_IMPORTANT_INTERRUPTIONS,
                Uri.EMPTY, ORIGIN_UNKNOWN, "test", "me", 1);

        ZenModeConfig actual = mZenModeHelper.mConfig.copy();

        assertEquals(mZenModeHelper.mConfig, actual);
    }

    @Test
    public void testWriteXml() throws Exception {
        mZenModeHelper.setNotificationPolicy(UserHandle.CURRENT,
                new Policy(PRIORITY_CATEGORY_EVENTS
                        | PRIORITY_CATEGORY_MESSAGES | PRIORITY_CATEGORY_REPEAT_CALLERS
                        | PRIORITY_CATEGORY_CONVERSATIONS, PRIORITY_SENDERS_STARRED,
                        PRIORITY_SENDERS_STARRED, SUPPRESSED_EFFECT_BADGE,
                        CONVERSATION_SENDERS_ANYONE),
                ORIGIN_UNKNOWN, 1);
        mZenModeHelper.setManualZenRuleDeviceEffects(UserHandle.CURRENT,
                new ZenDeviceEffects.Builder()
                        .setShouldDimWallpaper(true)
                        .setShouldDisplayGrayscale(true)
                        .build(),
                ORIGIN_UNKNOWN, "test", 1);
        mZenModeHelper.setManualZenMode(UserHandle.CURRENT, ZEN_MODE_IMPORTANT_INTERRUPTIONS,
                Uri.EMPTY, ORIGIN_UNKNOWN, "test", "me", 1);

        ZenModeConfig expected = mZenModeHelper.mConfig.copy();
        // Reading the configuration will upgrade it, so for equality comparison also upgrade
        // the expected value.
        SystemZenRules.maybeUpgradeRules(mContext, expected);

        ByteArrayOutputStream baos = writeXmlAndPurge(null);
        TypedXmlPullParser parser = getParserForByteStream(baos);
        mZenModeHelper.readXml(parser, false, UserHandle.USER_ALL, null);

        assertEquals("Config mismatch: current vs expected: "
                        + new ZenModeDiff.ConfigDiff(mZenModeHelper.mConfig, expected), expected,
                mZenModeHelper.mConfig);
    }

    @Test
    public void testProto() throws InvalidProtocolBufferException {
        mZenModeHelper.setManualZenMode(UserHandle.CURRENT, ZEN_MODE_IMPORTANT_INTERRUPTIONS, null,
                ORIGIN_USER_IN_SYSTEMUI, null, "test", CUSTOM_PKG_UID);

        mZenModeHelper.mConfig.automaticRules = new ArrayMap<>(); // no automatic rules

        List<String> ids = new ArrayList<>();
        ids.add(ZenModeConfig.MANUAL_RULE_ID);
        ids.add(""); // for ROOT_CONFIG, logged with empty string as id

        List<StatsEvent> events = new LinkedList<>();
        mZenModeHelper.pullRules(events);
        assertEquals(2, events.size());  // manual rule + root config
        for (StatsEvent ev : events) {
            AtomsProto.Atom atom = StatsEventTestUtils.convertToAtom(ev);
            assertTrue(atom.hasDndModeRule());
            DNDModeProto cfg = atom.getDndModeRule();
            // Additional check for ID to clearly identify the root config because there's some
            // odd behavior in the test util around enum value of 0 (the usual default, but not in
            // this case).
            if (cfg.getZenMode().getNumber() == ROOT_CONFIG && cfg.getId().equals("")) {
                assertTrue(cfg.getEnabled());
                assertFalse(cfg.getChannelsBypassing());
            }
            String name = cfg.getId();
            assertTrue("unexpected rule id", ids.contains(name));
            ids.remove(name);
        }
        assertEquals("extra rule in output", 0, ids.size());
    }

    @Test
    public void testProtoWithAutoRule() throws Exception {
        setupZenConfig();
        // one enabled automatic rule. we use a non-usual zen mode value (though it has to be
        // a real one in the enum because non-valid enum values are reverted to default).
        mZenModeHelper.mConfig.automaticRules = getCustomAutomaticRules(ZEN_MODE_ALARMS);

        List<StatsEvent> events = new LinkedList<>();
        mZenModeHelper.pullRules(events);

        boolean foundCustomEvent = false;
        for (StatsEvent ev : events) {
            AtomsProto.Atom atom = StatsEventTestUtils.convertToAtom(ev);
            assertTrue(atom.hasDndModeRule());
            DNDModeProto cfg = atom.getDndModeRule();
            if (cfg.getZenMode().getNumber() == ZEN_MODE_ALARMS) {
                foundCustomEvent = true;
                assertEquals(CUSTOM_PKG_UID, cfg.getUid());
                assertTrue(cfg.getEnabled());
            }
        }
        assertTrue("couldn't find custom rule", foundCustomEvent);
    }

    @Test
    public void testProtoWithDefaultAutoRules() throws Exception {
        setupZenConfig();
        // clear the automatic rules so we can reset to only the default rules
        mZenModeHelper.mConfig.automaticRules = new ArrayMap<>();

        // read in XML to restore the default rules
        ByteArrayOutputStream baos = writeXmlAndPurge(5);
        TypedXmlPullParser parser = Xml.newFastPullParser();
        parser.setInput(new BufferedInputStream(
                new ByteArrayInputStream(baos.toByteArray())), null);
        parser.nextTag();
        mZenModeHelper.readXml(parser, false, UserHandle.USER_ALL, null);
        List<StatsEvent> events = new LinkedList<>();
        mZenModeHelper.pullRules(events);

        // list for tracking which ids we've seen in the pulled atom output
        List<String> ids = new ArrayList<>();
        ids.addAll(ZenModeConfig.getDefaultRuleIds());
        ids.add("");  // empty string for root config

        for (StatsEvent ev : events) {
            AtomsProto.Atom atom = StatsEventTestUtils.convertToAtom(ev);
            assertTrue(atom.hasDndModeRule());
            DNDModeProto cfg = atom.getDndModeRule();
            if (!ids.contains(cfg.getId())) {
                fail("unexpected ID found: " + cfg.getId());
            }
            ids.remove(cfg.getId());
        }
        assertEquals("default ID(s) not found", 0, ids.size());
    }

    @Test
    public void testProtoWithAutoRuleCustomPolicy_classic() throws Exception {
        setupZenConfig();
        // clear any automatic rules just to make sure
        mZenModeHelper.mConfig.automaticRules = new ArrayMap<>();

        // Add an automatic rule with a custom policy
        ZenRule rule = createCustomAutomaticRule(ZEN_MODE_IMPORTANT_INTERRUPTIONS, CUSTOM_RULE_ID);
        rule.zenPolicy = new ZenPolicy.Builder()
                .allowAlarms(true)
                .allowRepeatCallers(false)
                .allowCalls(PEOPLE_TYPE_STARRED)
                .build();
        mZenModeHelper.mConfig.automaticRules.put(rule.id, rule);
        List<StatsEvent> events = new LinkedList<>();
        mZenModeHelper.pullRules(events);

        boolean foundCustomEvent = false;
        for (StatsEvent ev : events) {
            AtomsProto.Atom atom = StatsEventTestUtils.convertToAtom(ev);
            assertTrue(atom.hasDndModeRule());
            DNDModeProto cfg = atom.getDndModeRule();
            if (cfg.getUid() == CUSTOM_PKG_UID) {
                foundCustomEvent = true;
                // Check that the pieces of the policy are applied.
                assertThat(cfg.hasPolicy()).isTrue();
                DNDPolicyProto policy = cfg.getPolicy();
                assertThat(policy.getAlarms().getNumber()).isEqualTo(DNDProtoEnums.STATE_ALLOW);
                assertThat(policy.getRepeatCallers().getNumber())
                        .isEqualTo(DNDProtoEnums.STATE_DISALLOW);
                assertThat(policy.getCalls().getNumber()).isEqualTo(DNDProtoEnums.STATE_ALLOW);
                assertThat(policy.getAllowCallsFrom().getNumber())
                        .isEqualTo(DNDProtoEnums.PEOPLE_STARRED);
            }
        }
        assertTrue("couldn't find custom rule", foundCustomEvent);
    }

    @Test
    public void testProtoWithAutoRuleCustomPolicy() throws Exception {
        setupZenConfig();
        // clear any automatic rules just to make sure
        mZenModeHelper.mConfig.automaticRules = new ArrayMap<>();

        // Add an automatic rule with a custom policy
        ZenRule rule = createCustomAutomaticRule(ZEN_MODE_IMPORTANT_INTERRUPTIONS, CUSTOM_RULE_ID);
        rule.zenPolicy = new ZenPolicy.Builder()
                .allowAlarms(true)
                .allowRepeatCallers(false)
                .allowCalls(PEOPLE_TYPE_STARRED)
                .allowPriorityChannels(false)
                .build();
        mZenModeHelper.mConfig.automaticRules.put(rule.id, rule);
        List<StatsEvent> events = new LinkedList<>();
        mZenModeHelper.pullRules(events);

        boolean foundCustomEvent = false;
        for (StatsEvent ev : events) {
            AtomsProto.Atom atom = StatsEventTestUtils.convertToAtom(ev);
            assertTrue(atom.hasDndModeRule());
            DNDModeProto cfg = atom.getDndModeRule();
            if (cfg.getUid() == CUSTOM_PKG_UID) {
                foundCustomEvent = true;
                // Check that the pieces of the policy are applied.
                assertThat(cfg.hasPolicy()).isTrue();
                DNDPolicyProto policy = cfg.getPolicy();
                assertThat(policy.getAlarms().getNumber()).isEqualTo(DNDProtoEnums.STATE_ALLOW);
                assertThat(policy.getRepeatCallers().getNumber())
                        .isEqualTo(DNDProtoEnums.STATE_DISALLOW);
                assertThat(policy.getCalls().getNumber()).isEqualTo(DNDProtoEnums.STATE_ALLOW);
                assertThat(policy.getAllowCallsFrom().getNumber())
                        .isEqualTo(DNDProtoEnums.PEOPLE_STARRED);
                assertThat(policy.getAllowChannels().getNumber())
                        .isEqualTo(DNDProtoEnums.CHANNEL_POLICY_NONE);
            }
        }
        assertTrue("couldn't find custom rule", foundCustomEvent);
    }

    @Test
    public void testProtoWithAutoRuleWithModifiedFields() throws Exception {
        setupZenConfig();
        mZenModeHelper.mConfig.automaticRules = new ArrayMap<>();
        ZenRule rule = createCustomAutomaticRule(ZEN_MODE_IMPORTANT_INTERRUPTIONS, CUSTOM_RULE_ID);
        rule.userModifiedFields = AutomaticZenRule.FIELD_NAME;
        rule.zenPolicyUserModifiedFields = ZenPolicy.FIELD_PRIORITY_CATEGORY_MEDIA;
        rule.zenDeviceEffectsUserModifiedFields = ZenDeviceEffects.FIELD_GRAYSCALE;
        mZenModeHelper.mConfig.automaticRules.put(rule.id, rule);

        List<StatsEvent> events = new ArrayList<>();
        mZenModeHelper.pullRules(events);

        assertThat(events).hasSize(2); // Global config + 1 automatic rule
        DNDModeProto ruleProto = StatsEventTestUtils.convertToAtom(events.get(1)).getDndModeRule();
        assertThat(ruleProto.getRuleModifiedFields()).isEqualTo(rule.userModifiedFields);
        assertThat(ruleProto.getPolicyModifiedFields()).isEqualTo(rule.zenPolicyUserModifiedFields);
        assertThat(ruleProto.getDeviceEffectsModifiedFields()).isEqualTo(
                rule.zenDeviceEffectsUserModifiedFields);
    }

    @Test
    public void ruleUidsCached() throws Exception {
        setupZenConfig();
        // one enabled automatic rule
        mZenModeHelper.mConfig.automaticRules = getCustomAutomaticRules();
        List<StatsEvent> events = new LinkedList<>();
        // first time retrieving uid:
        mZenModeHelper.pullRules(events);
        verify(mPackageManager, atLeastOnce()).getPackageUidAsUser(anyString(), anyInt());

        // second time retrieving uid:
        reset(mPackageManager);
        mZenModeHelper.pullRules(events);
        verify(mPackageManager, never()).getPackageUidAsUser(anyString(), anyInt());

        // new rule from same package + user added
        reset(mPackageManager);
        ZenModeConfig.ZenRule rule = createCustomAutomaticRule(ZEN_MODE_IMPORTANT_INTERRUPTIONS,
                CUSTOM_RULE_ID + "2");
        mZenModeHelper.mConfig.automaticRules.put(rule.id, rule);
        mZenModeHelper.pullRules(events);
        verify(mPackageManager, never()).getPackageUidAsUser(anyString(), anyInt());
    }

    @Test
    public void ruleUidAutomaticZenRuleRemovedUpdatesCache() throws Exception {
        when(mContext.checkCallingPermission(anyString()))
                .thenReturn(PERMISSION_GRANTED);

        setupZenConfig();
        // one enabled automatic rule
        mZenModeHelper.mConfig.automaticRules = getCustomAutomaticRules();
        List<StatsEvent> events = new LinkedList<>();

        mZenModeHelper.pullRules(events);
        mZenModeHelper.removeAutomaticZenRule(UserHandle.CURRENT, CUSTOM_RULE_ID, ORIGIN_APP,
                "test", CUSTOM_PKG_UID);
        assertTrue(-1
                == mZenModeHelper.mRulesUidCache.getOrDefault(CUSTOM_PKG_NAME + "|" + 0, -1));
    }

    @Test
    public void testProtoRedactsIds() throws Exception {
        setupZenConfig();
        // one enabled automatic rule
        mZenModeHelper.mConfig.automaticRules = getCustomAutomaticRules();

        List<StatsEvent> events = new LinkedList<>();
        mZenModeHelper.pullRules(events);

        for (StatsEvent ev : events) {
            AtomsProto.Atom atom = StatsEventTestUtils.convertToAtom(ev);
            assertTrue(atom.hasDndModeRule());
            DNDModeProto cfg = atom.getDndModeRule();
            if ("customRule".equals(cfg.getId())) {
                fail("non-default IDs should be redacted");
            }
        }
    }

    @Test
    public void testProtoWithManualRule() throws Exception {
        setupZenConfig();
        mZenModeHelper.mConfig.automaticRules = getCustomAutomaticRules();
        mZenModeHelper.setManualZenMode(UserHandle.CURRENT, INTERRUPTION_FILTER_PRIORITY, Uri.EMPTY,
                ORIGIN_APP, "test", "me", 1);

        List<StatsEvent> events = new LinkedList<>();
        mZenModeHelper.pullRules(events);

        boolean foundManualRule = false;
        for (StatsEvent ev : events) {
            AtomsProto.Atom atom = StatsEventTestUtils.convertToAtom(ev);
            assertTrue(atom.hasDndModeRule());
            DNDModeProto cfg = atom.getDndModeRule();
            if (ZenModeConfig.MANUAL_RULE_ID.equals(cfg.getId())) {
                assertEquals(0, cfg.getUid());
                foundManualRule = true;
            }
        }
        assertTrue("couldn't find manual rule", foundManualRule);
    }

    @Test
    public void testWriteXml_onlyBackupsTargetUser() throws Exception {
        BackupRestoreEventLogger logger = null;
        if (android.app.Flags.backupRestoreLogging()) {
            logger = mock(BackupRestoreEventLogger.class);
        }
        // Setup configs for user 10 and 11.
        setupZenConfig();
        ZenModeConfig config10 = mZenModeHelper.mConfig.copy();
        Policy policy = new Policy(PRIORITY_CATEGORY_MEDIA | PRIORITY_CATEGORY_ALARMS, 0, 0);
        config10.applyNotificationPolicy(policy);
        config10.user = 10;
        mZenModeHelper.setConfig(config10, null, ORIGIN_INIT, "writeXml",
                SYSTEM_UID);
        ZenModeConfig config11 = mZenModeHelper.mConfig.copy();
        config11.user = 11;
        policy = new Policy(0, 0, 0);
        config11.applyNotificationPolicy(policy);
        mZenModeHelper.setConfig(config11, null, ORIGIN_INIT, "writeXml",
                SYSTEM_UID);

        // Backup user 10 and reset values.
        ByteArrayOutputStream baos = writeXmlAndPurgeForUser(null, 10, true, logger);
        ZenModeConfig newConfig11 = new ZenModeConfig();
        newConfig11.user = 11;
        mZenModeHelper.mConfigs.put(11, newConfig11);

        // Parse backup data.
        TypedXmlPullParser parser = getParserForByteStream(baos);
        mZenModeHelper.readXml(parser, true, 10, logger);
        parser = getParserForByteStream(baos);
        mZenModeHelper.readXml(parser, true, 11, logger);

        ZenModeConfig actual = mZenModeHelper.mConfigs.get(10);
        // Reading the configuration will upgrade it, so for equality comparison also upgrade
        // the expected value.
        SystemZenRules.maybeUpgradeRules(mContext, config10);
        SystemZenRules.maybeUpgradeRules(mContext, config11);

        assertEquals(
                "Config mismatch: current vs expected: "
                        + new ZenModeDiff.ConfigDiff(actual, config10), config10, actual);
        assertNotEquals("Expected config mismatch", config11, mZenModeHelper.mConfigs.get(11));

        if (android.app.Flags.backupRestoreLogging()) {
            verify(logger).logItemsBackedUp(DATA_TYPE_ZEN_CONFIG, 1);
            // manual + single default rule
            verify(logger).logItemsBackedUp(DATA_TYPE_ZEN_RULES, 1 + 1);
            verify(logger, never())
                    .logItemsBackupFailed(anyString(), anyInt(), anyString());

            verify(logger, times(2)).logItemsRestored(DATA_TYPE_ZEN_RULES, 2);
            verify(logger, never())
                    .logItemsRestoreFailed(anyString(), anyInt(), anyString());
        }
    }

    @Test
    public void testReadXmlRestore_forSystemUser() throws Exception {
        BackupRestoreEventLogger logger = null;
        if (android.app.Flags.backupRestoreLogging()) {
            logger = mock(BackupRestoreEventLogger.class);
        }
        setupZenConfig();
        // one enabled automatic rule
        mZenModeHelper.mConfig.automaticRules = getCustomAutomaticRules();
        ZenModeConfig original = mZenModeHelper.mConfig.copy();

        ByteArrayOutputStream baos = writeXmlAndPurgeForUser(
                null, UserHandle.USER_SYSTEM, true, logger);
        TypedXmlPullParser parser = getParserForByteStream(baos);
        mZenModeHelper.readXml(parser, true, UserHandle.USER_SYSTEM, logger);

        assertEquals("Config mismatch: current vs original: "
                        + new ZenModeDiff.ConfigDiff(mZenModeHelper.mConfig, original),
                original, mZenModeHelper.mConfig);
        assertEquals(original.hashCode(), mZenModeHelper.mConfig.hashCode());

        if (android.app.Flags.backupRestoreLogging()) {
            verify(logger).logItemsBackedUp(DATA_TYPE_ZEN_CONFIG, 1);
            verify(logger).logItemsBackedUp(DATA_TYPE_ZEN_RULES, 2);
            verify(logger, never())
                    .logItemsBackupFailed(anyString(), anyInt(), anyString());
            verify(logger).logItemsRestored(DATA_TYPE_ZEN_RULES, 2);
            verify(logger, never())
                    .logItemsRestoreFailed(anyString(), anyInt(), anyString());
        }
    }

    /** Restore should ignore the data's user id and restore for the target user. */
    @Test
    public void testReadXmlRestore_forNonSystemUser() throws Exception {
        BackupRestoreEventLogger logger = null;
        if (android.app.Flags.backupRestoreLogging()) {
            logger = mock(BackupRestoreEventLogger.class);
        }
        // Setup config.
        setupZenConfig();
        mZenModeHelper.mConfig.automaticRules = getCustomAutomaticRules();
        ZenModeConfig expected = mZenModeHelper.mConfig.copy();

        // Backup data for user 0.
        ByteArrayOutputStream baos = writeXmlAndPurgeForUser(
                null, UserHandle.USER_SYSTEM, true, logger);

        // Restore data for user 10.
        TypedXmlPullParser parser = getParserForByteStream(baos);
        mZenModeHelper.readXml(parser, true, 10, logger);

        ZenModeConfig actual = mZenModeHelper.mConfigs.get(10);
        expected.user = 10;
        assertEquals("Config mismatch: current vs original: "
                        + new ZenModeDiff.ConfigDiff(actual, expected),
                expected, actual);
        assertEquals(expected.hashCode(), actual.hashCode());
        expected.user = 0;
        assertNotEquals(expected, mZenModeHelper.mConfig);
    }

    @Test
    public void testReadXmlRestore_doesNotEnableManualRule() throws Exception {
        BackupRestoreEventLogger logger = null;
        if (android.app.Flags.backupRestoreLogging()) {
            logger = mock(BackupRestoreEventLogger.class);
        }
        setupZenConfig();

        // Turn on manual zen mode
        mZenModeHelper.setManualZenMode(UserHandle.CURRENT, ZEN_MODE_IMPORTANT_INTERRUPTIONS, null,
                ORIGIN_USER_IN_SYSTEMUI, "", "someCaller", SYSTEM_UID);
        ZenModeConfig original = mZenModeHelper.mConfig.copy();
        assertThat(original.isManualActive()).isTrue();

        ByteArrayOutputStream baos = writeXmlAndPurge(null);
        TypedXmlPullParser parser = getParserForByteStream(baos);
        mZenModeHelper.readXml(parser, true, UserHandle.USER_ALL, logger);

        ZenModeConfig result = mZenModeHelper.getConfig();
        assertThat(result.isManualActive()).isFalse();

        // confirm that we do still keep policy information
        assertThat(result.manualRule.zenPolicy).isNotNull();
    }

    @Test
    public void testWriteXmlWithZenPolicy() throws Exception {
        final String ruleId = "customRule";
        setupZenConfig();

        // one enabled automatic rule with zen policy
        ArrayMap<String, ZenModeConfig.ZenRule> automaticRules = new ArrayMap<>();
        ZenModeConfig.ZenRule customRule = new ZenModeConfig.ZenRule();
        final ScheduleInfo customRuleInfo = new ScheduleInfo();
        customRule.enabled = true;
        customRule.creationTime = 0;
        customRule.id = "customRule";
        customRule.name = "Custom Rule";
        customRule.zenMode = ZEN_MODE_IMPORTANT_INTERRUPTIONS;
        customRule.conditionId = ZenModeConfig.toScheduleConditionId(customRuleInfo);
        customRule.configurationActivity =
                new ComponentName("android", "ScheduleConditionProvider");
        customRule.pkg = customRule.configurationActivity.getPackageName();
        customRule.zenPolicy = new ZenPolicy.Builder()
                .allowAlarms(false)
                .allowMedia(false)
                .allowRepeatCallers(false)
                .allowCalls(ZenPolicy.PEOPLE_TYPE_NONE)
                .allowMessages(PEOPLE_TYPE_CONTACTS)
                .allowEvents(true)
                .allowReminders(false)
                .build();
        automaticRules.put("customRule", customRule);
        mZenModeHelper.mConfig.automaticRules = automaticRules;

        ZenModeConfig expected = mZenModeHelper.mConfig.copy();
        // Reading the configuration will upgrade it, so for equality comparison also upgrade
        // the expected value.
        SystemZenRules.maybeUpgradeRules(mContext, expected);

        ByteArrayOutputStream baos = writeXmlAndPurge(null);
        TypedXmlPullParser parser = Xml.newFastPullParser();
        parser.setInput(new BufferedInputStream(
                new ByteArrayInputStream(baos.toByteArray())), null);
        parser.nextTag();
        mZenModeHelper.readXml(parser, false, UserHandle.USER_ALL, null);

        ZenModeConfig.ZenRule original = expected.automaticRules.get(ruleId);
        ZenModeConfig.ZenRule current = mZenModeHelper.mConfig.automaticRules.get(ruleId);

        assertEquals("Automatic rules mismatch: current vs expected: "
                + new ZenModeDiff.RuleDiff(original, current), original, current);
    }

    @Test
    public void testReadXmlRestoreWithZenPolicy_forSystemUser() throws Exception {
        BackupRestoreEventLogger logger = null;
        if (android.app.Flags.backupRestoreLogging()) {
            logger = mock(BackupRestoreEventLogger.class);
        }
        final String ruleId = "customRule";
        setupZenConfig();

        // one enabled automatic rule with zen policy
        ArrayMap<String, ZenModeConfig.ZenRule> automaticRules = new ArrayMap<>();
        ZenModeConfig.ZenRule customRule = new ZenModeConfig.ZenRule();
        final ScheduleInfo customRuleInfo = new ScheduleInfo();
        customRule.enabled = true;
        customRule.creationTime = 0;
        customRule.id = ruleId;
        customRule.name = "Custom Rule";
        customRule.zenMode = ZEN_MODE_IMPORTANT_INTERRUPTIONS;
        customRule.conditionId = ZenModeConfig.toScheduleConditionId(customRuleInfo);
        customRule.configurationActivity =
                new ComponentName("android", "ScheduleConditionProvider");
        customRule.pkg = customRule.configurationActivity.getPackageName();
        customRule.zenPolicy = new ZenPolicy.Builder()
                .allowSystem(true)
                .allowCalls(ZenPolicy.PEOPLE_TYPE_ANYONE)
                .allowReminders(true)
                .build();
        automaticRules.put(ruleId, customRule);
        mZenModeHelper.mConfig.automaticRules = automaticRules;

        ZenModeConfig expected = mZenModeHelper.mConfig.copy();
        // Reading the configuration will upgrade it, so for equality comparison also upgrade
        // the expected value.
        SystemZenRules.maybeUpgradeRules(mContext, expected);

        ByteArrayOutputStream baos = writeXmlAndPurgeForUser(
                null, UserHandle.USER_SYSTEM, true, logger);
        TypedXmlPullParser parser = getParserForByteStream(baos);
        mZenModeHelper.readXml(parser, true, UserHandle.USER_SYSTEM, logger);

        ZenModeConfig.ZenRule original = expected.automaticRules.get(ruleId);
        ZenModeConfig.ZenRule current = mZenModeHelper.mConfig.automaticRules.get(ruleId);

        assertEquals("Automatic rules mismatch: current vs expected: "
                + new ZenModeDiff.RuleDiff(original, current), original, current);
    }

    @Test
    public void testReadXmlRulesNotOverridden() throws Exception {
        setupZenConfig();
        Policy originalPolicy = mZenModeHelper.getNotificationPolicy(UserHandle.CURRENT);

        // automatic zen rule is enabled on upgrade so rules should not be overriden to default
        ArrayMap<String, ZenModeConfig.ZenRule> enabledAutoRule = new ArrayMap<>();
        ZenModeConfig.ZenRule customRule = new ZenModeConfig.ZenRule();
        final ScheduleInfo weeknights = new ScheduleInfo();
        customRule.enabled = true;
        customRule.name = "Custom Rule";
        customRule.zenMode = ZEN_MODE_IMPORTANT_INTERRUPTIONS;
        customRule.conditionId = ZenModeConfig.toScheduleConditionId(weeknights);
        customRule.component = new ComponentName("android", "ScheduleConditionProvider");
        enabledAutoRule.put("customRule", customRule);
        mZenModeHelper.mConfig.automaticRules = enabledAutoRule;

        // set previous version
        ByteArrayOutputStream baos = writeXmlAndPurge(5);
        TypedXmlPullParser parser = Xml.newFastPullParser();
        parser.setInput(new BufferedInputStream(
                new ByteArrayInputStream(baos.toByteArray())), null);
        parser.nextTag();
        mZenModeHelper.readXml(parser, false, UserHandle.USER_ALL, null);

        assertTrue(mZenModeHelper.mConfig.automaticRules.containsKey("customRule"));
        assertEquals(originalPolicy, mZenModeHelper.getNotificationPolicy(UserHandle.CURRENT));
    }

    @Test
    public void testMigrateSuppressedVisualEffects_oneExistsButOff() throws Exception {
        String xml = "<zen version=\"6\" user=\"0\">\n"
                + "<allow calls=\"false\" repeatCallers=\"false\" messages=\"true\" "
                + "reminders=\"false\" events=\"false\" callsFrom=\"1\" messagesFrom=\"2\" "
                + "visualScreenOff=\"true\" alarms=\"true\" "
                + "media=\"true\" system=\"false\" />\n"
                + "<disallow visualEffects=\"511\" />"
                + "</zen>";

        TypedXmlPullParser parser = Xml.newFastPullParser();
        parser.setInput(new BufferedInputStream(
                new ByteArrayInputStream(xml.getBytes())), null);
        parser.nextTag();
        mZenModeHelper.readXml(parser, false, UserHandle.USER_ALL, null);

        assertTrue(mZenModeHelper.mConfig.getZenPolicy().shouldShowAllVisualEffects());

        xml = "<zen version=\"6\" user=\"0\">\n"
                + "<allow calls=\"false\" repeatCallers=\"false\" messages=\"true\" "
                + "reminders=\"false\" events=\"false\" callsFrom=\"1\" messagesFrom=\"2\" "
                + "visualScreenOn=\"true\" alarms=\"true\" "
                + "media=\"true\" system=\"false\" />\n"
                + "<disallow visualEffects=\"511\" />"
                + "</zen>";

        parser = Xml.newFastPullParser();
        parser.setInput(new BufferedInputStream(
                new ByteArrayInputStream(xml.getBytes())), null);
        parser.nextTag();
        mZenModeHelper.readXml(parser, false, UserHandle.USER_ALL, null);

        assertTrue(mZenModeHelper.mConfig.getZenPolicy().shouldShowAllVisualEffects());
    }

    @Test
    public void testMigrateSuppressedVisualEffects_bothExistButOff() throws Exception {
        String xml = "<zen version=\"6\" user=\"0\">\n"
                + "<allow calls=\"false\" repeatCallers=\"false\" messages=\"true\" "
                + "reminders=\"false\" events=\"false\" callsFrom=\"1\" messagesFrom=\"2\" "
                + "visualScreenOff=\"true\" visualScreenOn=\"true\" alarms=\"true\" "
                + "media=\"true\" system=\"false\" />\n"
                + "<disallow visualEffects=\"511\" />"
                + "</zen>";

        TypedXmlPullParser parser = Xml.newFastPullParser();
        parser.setInput(new BufferedInputStream(
                new ByteArrayInputStream(xml.getBytes())), null);
        parser.nextTag();
        mZenModeHelper.readXml(parser, false, UserHandle.USER_ALL, null);

        assertTrue(mZenModeHelper.mConfig.getZenPolicy().shouldShowAllVisualEffects());
    }

    @Test
    public void testMigrateSuppressedVisualEffects_bothExistButOn() throws Exception {
        String xml = "<zen version=\"6\" user=\"0\">\n"
                + "<allow calls=\"false\" repeatCallers=\"false\" messages=\"true\" "
                + "reminders=\"false\" events=\"false\" callsFrom=\"1\" messagesFrom=\"2\" "
                + "visualScreenOff=\"false\" visualScreenOn=\"false\" alarms=\"true\" "
                + "media=\"true\" system=\"false\" />\n"
                + "<disallow visualEffects=\"511\" />"
                + "</zen>";

        TypedXmlPullParser parser = Xml.newFastPullParser();
        parser.setInput(new BufferedInputStream(
                new ByteArrayInputStream(xml.getBytes())), null);
        parser.nextTag();
        mZenModeHelper.readXml(parser, false, UserHandle.USER_ALL, null);

        assertThat(mZenModeHelper.mConfig.getZenPolicy()
                .isVisualEffectAllowed(VISUAL_EFFECT_FULL_SCREEN_INTENT, true)).isFalse();
        assertThat(mZenModeHelper.mConfig.getZenPolicy()
                .isVisualEffectAllowed(VISUAL_EFFECT_LIGHTS, true)).isFalse();
        assertThat(mZenModeHelper.mConfig.getZenPolicy()
                .isVisualEffectAllowed(VISUAL_EFFECT_PEEK, true)).isFalse();
        assertThat(mZenModeHelper.mConfig.getZenPolicy()
                .isVisualEffectAllowed(VISUAL_EFFECT_AMBIENT, true)).isFalse();
        assertThat(mZenModeHelper.mConfig.getZenPolicy()
                .isVisualEffectAllowed(VISUAL_EFFECT_BADGE, true)).isTrue();

        xml = "<zen version=\"6\" user=\"0\">\n"
                + "<allow calls=\"false\" repeatCallers=\"false\" messages=\"true\" "
                + "reminders=\"false\" events=\"false\" callsFrom=\"1\" messagesFrom=\"2\" "
                + "visualScreenOff=\"true\" visualScreenOn=\"false\" alarms=\"true\" "
                + "media=\"true\" system=\"false\" />\n"
                + "<disallow visualEffects=\"511\" />"
                + "</zen>";

        parser = Xml.newFastPullParser();
        parser.setInput(new BufferedInputStream(
                new ByteArrayInputStream(xml.getBytes())), null);
        parser.nextTag();
        mZenModeHelper.readXml(parser, false, UserHandle.USER_ALL, null);

        assertThat(mZenModeHelper.mConfig.getZenPolicy()
                .isVisualEffectAllowed(VISUAL_EFFECT_PEEK, true)).isFalse();
        assertThat(mZenModeHelper.mConfig.getZenPolicy()
                .isVisualEffectAllowed(VISUAL_EFFECT_AMBIENT, true)).isTrue();

        xml = "<zen version=\"6\" user=\"0\">\n"
                + "<allow calls=\"false\" repeatCallers=\"false\" messages=\"true\" "
                + "reminders=\"false\" events=\"false\" callsFrom=\"1\" messagesFrom=\"2\" "
                + "visualScreenOff=\"false\" visualScreenOn=\"true\" alarms=\"true\" "
                + "media=\"true\" system=\"false\" />\n"
                + "<disallow visualEffects=\"511\" />"
                + "</zen>";

        parser = Xml.newFastPullParser();
        parser.setInput(new BufferedInputStream(
                new ByteArrayInputStream(xml.getBytes())), null);
        parser.nextTag();
        mZenModeHelper.readXml(parser, false, UserHandle.USER_ALL, null);

        assertThat(mZenModeHelper.mConfig.getZenPolicy()
                .isVisualEffectAllowed(VISUAL_EFFECT_FULL_SCREEN_INTENT, true)).isFalse();
        assertThat(mZenModeHelper.mConfig.getZenPolicy()
                .isVisualEffectAllowed(VISUAL_EFFECT_LIGHTS, true)).isFalse();
        assertThat(mZenModeHelper.mConfig.getZenPolicy()
                .isVisualEffectAllowed(VISUAL_EFFECT_AMBIENT, true)).isFalse();
        assertThat(mZenModeHelper.mConfig.getZenPolicy()
                .isVisualEffectAllowed(VISUAL_EFFECT_BADGE, true)).isTrue();
    }

    @Test
    public void testReadXmlResetDefaultRules() throws Exception {
        setupZenConfig();
        Policy originalPolicy = mZenModeHelper.getNotificationPolicy(UserHandle.CURRENT);

        // no enabled automatic zen rules and no default rules
        // so rules should be overridden by default rules
        mZenModeHelper.mConfig.automaticRules = new ArrayMap<>();

        // set previous version
        ByteArrayOutputStream baos = writeXmlAndPurge(5);
        TypedXmlPullParser parser = Xml.newFastPullParser();
        parser.setInput(new BufferedInputStream(
                new ByteArrayInputStream(baos.toByteArray())), null);
        parser.nextTag();
        mZenModeHelper.readXml(parser, false, UserHandle.USER_ALL, null);

        // check default rules
        ArrayMap<String, ZenModeConfig.ZenRule> rules = mZenModeHelper.mConfig.automaticRules;
        assertTrue(rules.size() != 0);
        for (String defaultId : ZenModeConfig.getDefaultRuleIds()) {
            assertTrue(rules.containsKey(defaultId));
        }

        assertEquals(originalPolicy, mZenModeHelper.getNotificationPolicy(UserHandle.CURRENT));
    }

    @Test
    public void testReadXmlAllDisabledRulesResetDefaultRules() throws Exception {
        setupZenConfig();
        Policy originalPolicy = mZenModeHelper.getNotificationPolicy(UserHandle.CURRENT);

        // all automatic zen rules are disabled on upgrade (and default rules don't already exist)
        // so rules should be overriden by default rules
        ArrayMap<String, ZenModeConfig.ZenRule> disabledAutoRule = new ArrayMap<>();
        ZenModeConfig.ZenRule customRule = new ZenModeConfig.ZenRule();
        final ScheduleInfo weeknights = new ScheduleInfo();
        customRule.enabled = false;
        customRule.name = "Custom Rule";
        customRule.zenMode = ZEN_MODE_IMPORTANT_INTERRUPTIONS;
        customRule.conditionId = ZenModeConfig.toScheduleConditionId(weeknights);
        customRule.component = new ComponentName("android", "ScheduleConditionProvider");
        disabledAutoRule.put("customRule", customRule);
        mZenModeHelper.mConfig.automaticRules = disabledAutoRule;

        // set previous version
        ByteArrayOutputStream baos = writeXmlAndPurge(5);
        TypedXmlPullParser parser = Xml.newFastPullParser();
        parser.setInput(new BufferedInputStream(
                new ByteArrayInputStream(baos.toByteArray())), null);
        parser.nextTag();
        mZenModeHelper.readXml(parser, false, UserHandle.USER_ALL, null);

        // check default rules
        ArrayMap<String, ZenModeConfig.ZenRule> rules = mZenModeHelper.mConfig.automaticRules;
        assertTrue(rules.size() != 0);
        for (String defaultId : ZenModeConfig.getDefaultRuleIds()) {
            assertTrue(rules.containsKey(defaultId));
        }
        assertFalse(rules.containsKey("customRule"));

        assertEquals(originalPolicy, mZenModeHelper.getNotificationPolicy(UserHandle.CURRENT));
    }

    @Test
    public void testReadXmlDefaultRulesExist() throws Exception {
        setupZenConfig();
        Policy originalPolicy = mZenModeHelper.getNotificationPolicy(UserHandle.CURRENT);

        // Default rules exist so rules should not be overridden by defaults
        ArrayMap<String, ZenModeConfig.ZenRule> automaticRules = new ArrayMap<>();
        ZenModeConfig.ZenRule customRule = new ZenModeConfig.ZenRule();
        final ScheduleInfo customRuleInfo = new ScheduleInfo();
        customRule.enabled = false;
        customRule.name = "Custom Rule";
        customRule.zenMode = ZEN_MODE_IMPORTANT_INTERRUPTIONS;
        customRule.conditionId = ZenModeConfig.toScheduleConditionId(customRuleInfo);
        customRule.component = new ComponentName("android", "ScheduleConditionProvider");
        customRule.zenPolicy = new ZenPolicy.Builder()
                .allowReminders(true)
                .allowMessages(ZenPolicy.PEOPLE_TYPE_ANYONE)
                .build();
        automaticRules.put("customRule", customRule);

        ZenModeConfig.ZenRule defaultScheduleRule = new ZenModeConfig.ZenRule();
        final ScheduleInfo defaultScheduleRuleInfo = new ScheduleInfo();
        defaultScheduleRule.enabled = false;
        defaultScheduleRule.name = "Default Schedule Rule";
        defaultScheduleRule.zenMode = ZEN_MODE_IMPORTANT_INTERRUPTIONS;
        defaultScheduleRule.conditionId = ZenModeConfig.toScheduleConditionId(
                defaultScheduleRuleInfo);
        defaultScheduleRule.id = ZenModeConfig.EVERY_NIGHT_DEFAULT_RULE_ID;
        defaultScheduleRule.zenPolicy = new ZenPolicy.Builder()
                .allowEvents(true)
                .allowMessages(ZenPolicy.PEOPLE_TYPE_ANYONE)
                .build();
        automaticRules.put(ZenModeConfig.EVERY_NIGHT_DEFAULT_RULE_ID, defaultScheduleRule);

        ZenModeConfig.ZenRule defaultEventRule = new ZenModeConfig.ZenRule();
        final ScheduleInfo defaultEventRuleInfo = new ScheduleInfo();
        defaultEventRule.enabled = false;
        defaultEventRule.name = "Default Event Rule";
        defaultEventRule.zenMode = ZEN_MODE_IMPORTANT_INTERRUPTIONS;
        defaultEventRule.conditionId = ZenModeConfig.toScheduleConditionId(
                defaultEventRuleInfo);
        defaultEventRule.id = ZenModeConfig.EVENTS_OBSOLETE_RULE_ID;
        defaultScheduleRule.zenPolicy = new ZenPolicy.Builder()
                .allowAlarms(false)
                .allowMedia(false)
                .allowRepeatCallers(false)
                .build();
        automaticRules.put(ZenModeConfig.EVENTS_OBSOLETE_RULE_ID, defaultEventRule);

        mZenModeHelper.mConfig.automaticRules = automaticRules;

        // set previous version
        ByteArrayOutputStream baos = writeXmlAndPurge(5);
        TypedXmlPullParser parser = Xml.newFastPullParser();
        parser.setInput(new BufferedInputStream(
                new ByteArrayInputStream(baos.toByteArray())), null);
        parser.nextTag();
        mZenModeHelper.readXml(parser, false, UserHandle.USER_ALL, null);

        // check default rules
        int expectedNumAutoRules = 1 + ZenModeConfig.getDefaultRuleIds().size(); // custom + default
        ArrayMap<String, ZenModeConfig.ZenRule> rules = mZenModeHelper.mConfig.automaticRules;
        assertThat(rules).hasSize(expectedNumAutoRules);
        for (String defaultId : ZenModeConfig.getDefaultRuleIds()) {
            assertThat(rules).containsKey(defaultId);
        }
        assertThat(rules).containsKey("customRule");

        assertEquals(originalPolicy, mZenModeHelper.getNotificationPolicy(UserHandle.CURRENT));

        List<StatsEvent> events = new LinkedList<>();
        mZenModeHelper.pullRules(events);
        assertThat(events).hasSize(expectedNumAutoRules + 1); // auto + manual
    }

    @Test
    public void testReadXml_onModesApi_noUpgrade() throws Exception {
        // When reading XML for something that is already on the modes API system, make sure no
        // rules' policies get changed.
        setupZenConfig();
        Policy originalPolicy = mZenModeHelper.getNotificationPolicy(UserHandle.CURRENT);

        // Shared for rules
        ArrayMap<String, ZenModeConfig.ZenRule> enabledAutoRules = new ArrayMap<>();
        final ScheduleInfo weeknights = new ScheduleInfo();

        // Custom rule with a custom policy
        ZenModeConfig.ZenRule customRule = new ZenModeConfig.ZenRule();
        customRule.enabled = true;
        customRule.name = "Custom Rule";
        customRule.zenMode = ZEN_MODE_IMPORTANT_INTERRUPTIONS;
        customRule.conditionId = ZenModeConfig.toScheduleConditionId(weeknights);
        customRule.component = new ComponentName("android", "ScheduleConditionProvider");
        ZenPolicy policy = new ZenPolicy.Builder()
                .allowCalls(PEOPLE_TYPE_CONTACTS)
                .allowAlarms(true)
                .allowRepeatCallers(false)
                .build();
        // Fill in policy fields, since on modes api we do not expect any rules to have unset fields
        customRule.zenPolicy = mZenModeHelper.getDefaultZenPolicy().overwrittenWith(policy);
        enabledAutoRules.put("customRule", customRule);
        mZenModeHelper.mConfig.automaticRules = enabledAutoRules;

        // set version to post-modes-API = 11
        ByteArrayOutputStream baos = writeXmlAndPurge(11);
        TypedXmlPullParser parser = Xml.newFastPullParser();
        parser.setInput(new BufferedInputStream(
                new ByteArrayInputStream(baos.toByteArray())), null);
        parser.nextTag();
        mZenModeHelper.readXml(parser, false, UserHandle.USER_ALL, null);

        // basic check: global config maintained
        assertEquals(originalPolicy, mZenModeHelper.getNotificationPolicy(UserHandle.CURRENT));

        // Find our automatic rules.
        ArrayMap<String, ZenModeConfig.ZenRule> rules = mZenModeHelper.mConfig.automaticRules;
        assertThat(rules).hasSize(1);
        assertThat(rules).containsKey("customRule");
        ZenRule rule = rules.get("customRule");
        assertThat(rule.zenPolicy).isEqualTo(customRule.zenPolicy);
    }

    @Test
    public void testReadXml_upgradeToModesApi_makesCustomPolicies() throws Exception {
        // When reading in an XML file written from a pre-modes-API version, confirm that we create
        // a custom policy matching the global config for any automatic rule with no specified
        // policy.
        setupZenConfig();
        Policy originalPolicy = mZenModeHelper.getNotificationPolicy(UserHandle.CURRENT);

        ArrayMap<String, ZenModeConfig.ZenRule> enabledAutoRule = new ArrayMap<>();
        ZenModeConfig.ZenRule customRule = new ZenModeConfig.ZenRule();
        final ScheduleInfo weeknights = new ScheduleInfo();
        customRule.enabled = true;
        customRule.name = "Custom Rule";
        customRule.zenMode = ZEN_MODE_IMPORTANT_INTERRUPTIONS;
        customRule.conditionId = ZenModeConfig.toScheduleConditionId(weeknights);
        customRule.component = new ComponentName("android", "ScheduleConditionProvider");
        enabledAutoRule.put("customRule", customRule);  // no custom policy set
        mZenModeHelper.mConfig.automaticRules = enabledAutoRule;

        // set version to pre-modes-API = 10
        ByteArrayOutputStream baos = writeXmlAndPurge(10);
        TypedXmlPullParser parser = Xml.newFastPullParser();
        parser.setInput(new BufferedInputStream(
                new ByteArrayInputStream(baos.toByteArray())), null);
        parser.nextTag();
        mZenModeHelper.readXml(parser, false, UserHandle.USER_ALL, null);

        // basic check: global config maintained
        assertEquals(originalPolicy, mZenModeHelper.getNotificationPolicy(UserHandle.CURRENT));

        // Find our automatic rule and check that it has a policy set now
        ArrayMap<String, ZenModeConfig.ZenRule> rules = mZenModeHelper.mConfig.automaticRules;
        assertThat(rules).hasSize(1);
        assertThat(rules).containsKey("customRule");
        ZenRule rule = rules.get("customRule");
        assertThat(rule.zenPolicy).isNotNull();

        // Check policy values as set up in setupZenConfig() to confirm they match
        assertThat(rule.zenPolicy.getPriorityCategoryAlarms()).isEqualTo(STATE_DISALLOW);
        assertThat(rule.zenPolicy.getPriorityCategoryMedia()).isEqualTo(STATE_DISALLOW);
        assertThat(rule.zenPolicy.getPriorityCategorySystem()).isEqualTo(STATE_DISALLOW);
        assertThat(rule.zenPolicy.getPriorityCategoryReminders()).isEqualTo(STATE_ALLOW);
        assertThat(rule.zenPolicy.getPriorityCategoryCalls()).isEqualTo(STATE_ALLOW);
        assertThat(rule.zenPolicy.getPriorityCallSenders()).isEqualTo(PEOPLE_TYPE_STARRED);
        assertThat(rule.zenPolicy.getPriorityCategoryMessages()).isEqualTo(STATE_ALLOW);
        assertThat(rule.zenPolicy.getPriorityCategoryConversations()).isEqualTo(STATE_ALLOW);
        assertThat(rule.zenPolicy.getPriorityCategoryEvents()).isEqualTo(STATE_ALLOW);
        assertThat(rule.zenPolicy.getPriorityCategoryRepeatCallers()).isEqualTo(STATE_ALLOW);
        assertThat(rule.zenPolicy.getVisualEffectBadge()).isEqualTo(STATE_DISALLOW);
    }

    @Test
    public void testReadXml_upgradeToModesApi_fillsInCustomPolicies() throws Exception {
        // When reading in an XML file written from a pre-modes-API version, confirm that for an
        // underspecified ZenPolicy, we fill in all of the gaps with things from the global config
        // in order to maintain consistency of behavior.
        setupZenConfig();
        Policy originalPolicy = mZenModeHelper.getNotificationPolicy(UserHandle.CURRENT);

        ArrayMap<String, ZenModeConfig.ZenRule> enabledAutoRule = new ArrayMap<>();
        ZenModeConfig.ZenRule customRule = new ZenModeConfig.ZenRule();
        final ScheduleInfo weeknights = new ScheduleInfo();
        customRule.enabled = true;
        customRule.name = "Custom Rule";
        customRule.zenMode = ZEN_MODE_IMPORTANT_INTERRUPTIONS;
        customRule.conditionId = ZenModeConfig.toScheduleConditionId(weeknights);
        customRule.component = new ComponentName("android", "ScheduleConditionProvider");
        customRule.zenPolicy = new ZenPolicy.Builder()
                .allowAlarms(true)
                .allowMedia(true)
                .allowRepeatCallers(false)
                .build();
        enabledAutoRule.put("customRule", customRule);
        mZenModeHelper.mConfig.automaticRules = enabledAutoRule;

        // set version to pre-modes-API = 10
        ByteArrayOutputStream baos = writeXmlAndPurge(10);
        TypedXmlPullParser parser = Xml.newFastPullParser();
        parser.setInput(new BufferedInputStream(
                new ByteArrayInputStream(baos.toByteArray())), null);
        parser.nextTag();
        mZenModeHelper.readXml(parser, false, UserHandle.USER_ALL, null);

        // basic check: global config maintained
        assertEquals(originalPolicy, mZenModeHelper.getNotificationPolicy(UserHandle.CURRENT));

        // Find our automatic rule and check that it has a policy set now
        ArrayMap<String, ZenModeConfig.ZenRule> rules = mZenModeHelper.mConfig.automaticRules;
        assertThat(rules).hasSize(1);
        assertThat(rules).containsKey("customRule");
        ZenRule rule = rules.get("customRule");
        assertThat(rule.zenPolicy).isNotNull();

        // Check unset policy values match values in setupZenConfig().
        // Check that set policy values match the values set in the policy.
        assertThat(rule.zenPolicy.getPriorityCategoryAlarms()).isEqualTo(STATE_ALLOW);
        assertThat(rule.zenPolicy.getPriorityCategoryMedia()).isEqualTo(STATE_ALLOW);
        assertThat(rule.zenPolicy.getPriorityCategoryRepeatCallers()).isEqualTo(STATE_DISALLOW);

        // Check that the rest is filled in from the default
        assertThat(rule.zenPolicy.getPriorityCategorySystem()).isEqualTo(STATE_DISALLOW);
        assertThat(rule.zenPolicy.getPriorityCategoryReminders()).isEqualTo(STATE_ALLOW);
        assertThat(rule.zenPolicy.getPriorityCategoryCalls()).isEqualTo(STATE_ALLOW);
        assertThat(rule.zenPolicy.getPriorityCallSenders()).isEqualTo(PEOPLE_TYPE_STARRED);
        assertThat(rule.zenPolicy.getPriorityCategoryMessages()).isEqualTo(STATE_ALLOW);
        assertThat(rule.zenPolicy.getPriorityCategoryConversations()).isEqualTo(STATE_ALLOW);
        assertThat(rule.zenPolicy.getPriorityCategoryEvents()).isEqualTo(STATE_ALLOW);
        assertThat(rule.zenPolicy.getVisualEffectBadge()).isEqualTo(STATE_DISALLOW);
    }

    @Test
    public void testReadXml_upgradeToModesApi_existingDefaultRulesGetCustomPolicy()
            throws Exception {
        setupZenConfig();

        // Default rules, if they exist and have no policies, should get a snapshot of the global
        // policy, even if they are disabled upon upgrade.
        ArrayMap<String, ZenModeConfig.ZenRule> automaticRules = new ArrayMap<>();
        ZenModeConfig.ZenRule defaultScheduleRule = new ZenModeConfig.ZenRule();
        final ScheduleInfo defaultScheduleRuleInfo = new ScheduleInfo();
        defaultScheduleRule.enabled = false;
        defaultScheduleRule.name = "Default Schedule Rule";
        defaultScheduleRule.zenMode = ZEN_MODE_IMPORTANT_INTERRUPTIONS;
        defaultScheduleRule.conditionId = ZenModeConfig.toScheduleConditionId(
                defaultScheduleRuleInfo);
        defaultScheduleRule.id = ZenModeConfig.EVERY_NIGHT_DEFAULT_RULE_ID;
        automaticRules.put(ZenModeConfig.EVERY_NIGHT_DEFAULT_RULE_ID, defaultScheduleRule);

        ZenModeConfig.ZenRule defaultEventRule = new ZenModeConfig.ZenRule();
        final ScheduleInfo defaultEventRuleInfo = new ScheduleInfo();
        defaultEventRule.enabled = false;
        defaultEventRule.name = "Default Event Rule";
        defaultEventRule.zenMode = ZEN_MODE_IMPORTANT_INTERRUPTIONS;
        defaultEventRule.conditionId = ZenModeConfig.toScheduleConditionId(
                defaultEventRuleInfo);
        defaultEventRule.id = ZenModeConfig.EVENTS_OBSOLETE_RULE_ID;
        automaticRules.put(ZenModeConfig.EVENTS_OBSOLETE_RULE_ID, defaultEventRule);

        mZenModeHelper.mConfig.automaticRules = automaticRules;

        // set previous version
        ByteArrayOutputStream baos = writeXmlAndPurge(10);
        TypedXmlPullParser parser = Xml.newFastPullParser();
        parser.setInput(new BufferedInputStream(
                new ByteArrayInputStream(baos.toByteArray())), null);
        parser.nextTag();
        mZenModeHelper.readXml(parser, false, UserHandle.USER_ALL, null);

        // check default rules
        ArrayMap<String, ZenModeConfig.ZenRule> rules = mZenModeHelper.mConfig.automaticRules;
        assertThat(rules.size()).isGreaterThan(0);
        for (String defaultId : ZenModeConfig.getDefaultRuleIds()) {
            assertThat(rules).containsKey(defaultId);
            ZenRule rule = rules.get(defaultId);
            assertThat(rule.zenPolicy).isNotNull();

            // Check policy values as set up in setupZenConfig() to confirm they match
            assertThat(rule.zenPolicy.getPriorityCategoryAlarms()).isEqualTo(STATE_DISALLOW);
            assertThat(rule.zenPolicy.getPriorityCategoryMedia()).isEqualTo(STATE_DISALLOW);
            assertThat(rule.zenPolicy.getPriorityCategorySystem()).isEqualTo(STATE_DISALLOW);
            assertThat(rule.zenPolicy.getPriorityCategoryReminders()).isEqualTo(STATE_ALLOW);
            assertThat(rule.zenPolicy.getPriorityCategoryCalls()).isEqualTo(STATE_ALLOW);
            assertThat(rule.zenPolicy.getPriorityCallSenders()).isEqualTo(PEOPLE_TYPE_STARRED);
            assertThat(rule.zenPolicy.getPriorityCategoryMessages()).isEqualTo(STATE_ALLOW);
            assertThat(rule.zenPolicy.getPriorityCategoryConversations()).isEqualTo(STATE_ALLOW);
            assertThat(rule.zenPolicy.getPriorityCategoryEvents()).isEqualTo(STATE_ALLOW);
            assertThat(rule.zenPolicy.getPriorityCategoryRepeatCallers()).isEqualTo(STATE_ALLOW);
            assertThat(rule.zenPolicy.getVisualEffectBadge()).isEqualTo(STATE_DISALLOW);
        }
    }

    @Test
    public void testReadXml_upgradeToModesUi_resetsImplicitRuleIcon() throws Exception {
        setupZenConfig();
        mZenModeHelper.mConfig.automaticRules.clear();

        ZenRule implicitRuleWithModesUi = expectedImplicitRule("pkg",
                ZEN_MODE_IMPORTANT_INTERRUPTIONS, POLICY, null);

        // Add one implicit rule in the pre-MODES_UI configuration.
        ZenRule implicitRuleBeforeModesUi = implicitRuleWithModesUi.copy();
        implicitRuleBeforeModesUi.iconResName = "pkg_icon";
        mZenModeHelper.mConfig.automaticRules.put(implicitRuleBeforeModesUi.id,
                implicitRuleBeforeModesUi);
        // Plus one other normal rule.
        ZenRule anotherRule = newZenRule("other_rule", "other_pkg", Instant.now());
        anotherRule.iconResName = "other_icon";
        anotherRule.type = TYPE_IMMERSIVE;
        mZenModeHelper.mConfig.automaticRules.put(anotherRule.id, anotherRule);

        // Write with pre-modes-ui version, then re-read.
        ByteArrayOutputStream baos = writeXmlAndPurge(ZenModeConfig.XML_VERSION_MODES_API);
        TypedXmlPullParser parser = Xml.newFastPullParser();
        parser.setInput(new BufferedInputStream(
                new ByteArrayInputStream(baos.toByteArray())), null);
        parser.nextTag();
        mZenModeHelper.readXml(parser, false, UserHandle.USER_ALL, null);

        // Implicit rule was updated.
        assertThat(mZenModeHelper.mConfig.automaticRules.get(implicitRuleBeforeModesUi.id))
                .isEqualTo(implicitRuleWithModesUi);

        // The other rule was untouched.
        assertThat(mZenModeHelper.mConfig.automaticRules.get(anotherRule.id))
                .isEqualTo(anotherRule);
    }

    @Test
    public void testReadXml_onModesUi_implicitRulesUntouched() throws Exception {
        setupZenConfig();
        mZenModeHelper.mConfig.automaticRules.clear();

        // Add one implicit rule already in its post-modes-UI configuration, also customized with
        // an icon;
        ZenRule implicitRuleWithModesUi = expectedImplicitRule("pkg",
                ZEN_MODE_IMPORTANT_INTERRUPTIONS, POLICY, null);
        implicitRuleWithModesUi.iconResName = "icon_chosen_by_user";
        mZenModeHelper.mConfig.automaticRules.put(implicitRuleWithModesUi.id,
                implicitRuleWithModesUi);

        // Plus one other normal rule.
        ZenRule anotherRule = newZenRule("other_rule", "other_pkg", Instant.now());
        anotherRule.iconResName = "other_icon";
        anotherRule.type = TYPE_IMMERSIVE;
        mZenModeHelper.mConfig.automaticRules.put(anotherRule.id, anotherRule);

        // Write with modes_ui version, then re-read.
        ByteArrayOutputStream baos = writeXmlAndPurge(ZenModeConfig.XML_VERSION_MODES_UI);
        TypedXmlPullParser parser = Xml.newFastPullParser();
        parser.setInput(new BufferedInputStream(
                new ByteArrayInputStream(baos.toByteArray())), null);
        parser.nextTag();
        mZenModeHelper.readXml(parser, false, UserHandle.USER_ALL, null);

        // Both rules were untouched
        assertThat(mZenModeHelper.mConfig.automaticRules.get(implicitRuleWithModesUi.id))
                .isEqualTo(implicitRuleWithModesUi);
        assertThat(mZenModeHelper.mConfig.automaticRules.get(anotherRule.id))
                .isEqualTo(anotherRule);
    }

    @Test
    public void testCountdownConditionSubscription() throws Exception {
        ZenModeConfig config = new ZenModeConfig();
        mZenModeHelper.mConfig = config;
        mZenModeHelper.mConditions.evaluateConfig(mZenModeHelper.mConfig, null, true);
        assertEquals(0, mZenModeHelper.mConditions.mSubscriptions.size());

        mZenModeHelper.mConfig.manualRule = new ZenModeConfig.ZenRule();
        Uri conditionId = ZenModeConfig.toCountdownConditionId(9000000, false);
        mZenModeHelper.mConfig.manualRule.conditionId = conditionId;
        mZenModeHelper.mConfig.manualRule.component = new ComponentName("android",
                CountdownConditionProvider.class.getName());
        mZenModeHelper.mConfig.manualRule.condition = new Condition(conditionId, "", "", "", 0,
                STATE_TRUE, Condition.FLAG_RELEVANT_NOW);
        mZenModeHelper.mConfig.manualRule.enabled = true;
        ZenModeConfig originalConfig = mZenModeHelper.mConfig.copy();

        mZenModeHelper.mConditions.evaluateConfig(mZenModeHelper.mConfig, null, true);

        assertEquals(true, ZenModeConfig.isValidCountdownConditionId(conditionId));
        assertEquals(originalConfig, mZenModeHelper.mConfig);
        assertEquals(1, mZenModeHelper.mConditions.mSubscriptions.size());
    }

    @Test
    public void testEmptyDefaultRulesMap() {
        List<StatsEvent> events = new LinkedList<>();
        ZenModeConfig config = new ZenModeConfig();
        config.automaticRules = new ArrayMap<>();
        mZenModeHelper.mConfig = config;
        mZenModeHelper.updateZenRulesOnLocaleChange(); // shouldn't throw null pointer
        mZenModeHelper.pullRules(events); // shouldn't throw null pointer
    }

    @Test
    public void testDoNotUpdateModifiedDefaultAutoRule() {
        // mDefaultConfig is set to default config in setup by getDefaultConfigParser
        when(mContext.checkCallingPermission(anyString()))
                .thenReturn(PERMISSION_GRANTED);

        // shouldn't update rule that's been modified
        ZenModeConfig.ZenRule updatedDefaultRule = new ZenModeConfig.ZenRule();
        updatedDefaultRule.userModifiedFields = AutomaticZenRule.FIELD_NAME;
        updatedDefaultRule.enabled = false;
        updatedDefaultRule.creationTime = 0;
        updatedDefaultRule.id = SCHEDULE_DEFAULT_RULE_ID;
        updatedDefaultRule.name = "Schedule Default Rule";
        updatedDefaultRule.zenMode = ZEN_MODE_IMPORTANT_INTERRUPTIONS;
        updatedDefaultRule.conditionId = ZenModeConfig.toScheduleConditionId(new ScheduleInfo());
        updatedDefaultRule.component = new ComponentName("android", "ScheduleConditionProvider");

        ArrayMap<String, ZenModeConfig.ZenRule> autoRules = new ArrayMap<>();
        autoRules.put(SCHEDULE_DEFAULT_RULE_ID, updatedDefaultRule);
        mZenModeHelper.mConfig.automaticRules = autoRules;

        mZenModeHelper.updateZenRulesOnLocaleChange();
        assertEquals(updatedDefaultRule,
                mZenModeHelper.mConfig.automaticRules.get(SCHEDULE_DEFAULT_RULE_ID));
    }

    @Test
    public void testUpdateDefaultAutoRule() {
        // mDefaultConfig is set to default config in setup by getDefaultConfigParser
        final String defaultRuleName = "rule name test";
        when(mContext.checkCallingPermission(anyString()))
                .thenReturn(PERMISSION_GRANTED);

        // will update rule that is not enabled and modified
        ZenModeConfig.ZenRule customDefaultRule = new ZenModeConfig.ZenRule();
        customDefaultRule.pkg = SystemZenRules.PACKAGE_ANDROID;
        customDefaultRule.userModifiedFields = AutomaticZenRule.FIELD_NAME;
        customDefaultRule.enabled = false;
        customDefaultRule.creationTime = 0;
        customDefaultRule.id = SCHEDULE_DEFAULT_RULE_ID;
        customDefaultRule.name = "Schedule Default Rule";
        customDefaultRule.zenMode = ZEN_MODE_IMPORTANT_INTERRUPTIONS;
        ScheduleInfo scheduleInfo = new ScheduleInfo();
        scheduleInfo.days = new int[]{Calendar.SUNDAY};
        scheduleInfo.startHour = 18;
        scheduleInfo.endHour = 19;
        customDefaultRule.conditionId = ZenModeConfig.toScheduleConditionId(scheduleInfo);
        customDefaultRule.component = new ComponentName("android", "ScheduleConditionProvider");

        ArrayMap<String, ZenModeConfig.ZenRule> autoRules = new ArrayMap<>();
        autoRules.put(SCHEDULE_DEFAULT_RULE_ID, customDefaultRule);
        mZenModeHelper.mConfig.automaticRules = autoRules;

        mZenModeHelper.updateZenRulesOnLocaleChange();
        ZenModeConfig.ZenRule ruleAfterUpdating =
                mZenModeHelper.mConfig.automaticRules.get(SCHEDULE_DEFAULT_RULE_ID);
        assertEquals(customDefaultRule.enabled, ruleAfterUpdating.enabled);
        assertEquals(customDefaultRule.userModifiedFields, ruleAfterUpdating.userModifiedFields);
        assertEquals(customDefaultRule.id, ruleAfterUpdating.id);
        assertEquals(customDefaultRule.conditionId, ruleAfterUpdating.conditionId);
        assertNotEquals(defaultRuleName, ruleAfterUpdating.name); // update name
        assertThat(ruleAfterUpdating.triggerDescription).isNotEmpty(); // update trigger desc
    }

    @Test
    public void testDefaultRulesFromConfig_getPolicies() {
        // After mZenModeHelper was created, set some things in the policy so it's changed from
        // default.
        setupZenConfig();

        // Find default rules; check they have non-null policies; check that they match the default
        // and not whatever has been set up in setupZenConfig.
        ArrayMap<String, ZenModeConfig.ZenRule> rules = mZenModeHelper.mConfig.automaticRules;
        for (String defaultId : ZenModeConfig.getDefaultRuleIds()) {
            assertThat(rules).containsKey(defaultId);
            ZenRule rule = rules.get(defaultId);
            assertThat(rule.zenPolicy).isNotNull();

            assertThat(rule.zenPolicy).isEqualTo(mZenModeHelper.getDefaultZenPolicy());
        }
    }

    @Test
    public void testAddAutomaticZenRule_beyondSystemLimit() {
        for (int i = 0; i < RULE_LIMIT_PER_PACKAGE; i++) {
            ScheduleInfo si = new ScheduleInfo();
            si.startHour = i;
            AutomaticZenRule zenRule = new AutomaticZenRule("name" + i,
                    null,
                    new ComponentName("android", "ScheduleConditionProvider"),
                    ZenModeConfig.toScheduleConditionId(si),
                    new ZenPolicy.Builder().build(),
                    NotificationManager.INTERRUPTION_FILTER_PRIORITY, true);
            // We need the package name to be something that's not "android" so there aren't any
            // existing rules under that package.
            String id = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, "pkgname", zenRule,
                    ORIGIN_APP, "test", CUSTOM_PKG_UID);
            assertNotNull(id);
        }
        try {
            AutomaticZenRule zenRule = new AutomaticZenRule("name",
                    null,
                    new ComponentName("android", "ScheduleConditionProvider"),
                    ZenModeConfig.toScheduleConditionId(new ScheduleInfo()),
                    new ZenPolicy.Builder().build(),
                    NotificationManager.INTERRUPTION_FILTER_PRIORITY, true);
            String id = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, "pkgname", zenRule,
                    ORIGIN_APP, "test", CUSTOM_PKG_UID);
            fail("allowed too many rules to be created");
        } catch (IllegalArgumentException e) {
            // yay
        }
    }

    @Test
    public void testAddAutomaticZenRule_beyondSystemLimit_differentComponents() {
        // Make sure the system limit is enforced per-package even with different component provider
        // names.
        for (int i = 0; i < RULE_LIMIT_PER_PACKAGE; i++) {
            ScheduleInfo si = new ScheduleInfo();
            si.startHour = i;
            AutomaticZenRule zenRule = new AutomaticZenRule("name" + i,
                    null,
                    new ComponentName("android", "ScheduleConditionProvider" + i),
                    ZenModeConfig.toScheduleConditionId(si),
                    new ZenPolicy.Builder().build(),
                    NotificationManager.INTERRUPTION_FILTER_PRIORITY, true);
            String id = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, "pkgname", zenRule,
                    ORIGIN_APP, "test", CUSTOM_PKG_UID);
            assertNotNull(id);
        }
        try {
            AutomaticZenRule zenRule = new AutomaticZenRule("name",
                    null,
                    new ComponentName("android", "ScheduleConditionProviderFinal"),
                    ZenModeConfig.toScheduleConditionId(new ScheduleInfo()),
                    new ZenPolicy.Builder().build(),
                    NotificationManager.INTERRUPTION_FILTER_PRIORITY, true);
            String id = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, "pkgname", zenRule,
                    ORIGIN_APP, "test", CUSTOM_PKG_UID);
            fail("allowed too many rules to be created");
        } catch (IllegalArgumentException e) {
            // yay
        }
    }

    @Test
    @Ignore("TODO: b/398023814 - disabled due to taking a long time; restore when we have a "
            + "better approach to not timing out")
    public void testAddAutomaticZenRule_claimedSystemOwner() {
        // Make sure anything that claims to have a "system" owner but not actually part of the
        // system package still gets limited on number of rules
        for (int i = 0; i < RULE_LIMIT_PER_PACKAGE; i++) {
            ScheduleInfo si = new ScheduleInfo();
            si.startHour = i;
            AutomaticZenRule zenRule = new AutomaticZenRule("name" + i,
                    new ComponentName("android", "ScheduleConditionProvider" + i),
                    null, // configuration activity
                    ZenModeConfig.toScheduleConditionId(si),
                    new ZenPolicy.Builder().build(),
                    NotificationManager.INTERRUPTION_FILTER_PRIORITY, true);
            String id = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, "pkgname", zenRule,
                    ORIGIN_APP, "test", CUSTOM_PKG_UID);
            assertNotNull(id);
        }
        try {
            AutomaticZenRule zenRule = new AutomaticZenRule("name",
                    new ComponentName("android", "ScheduleConditionProviderFinal"),
                    null, // configuration activity
                    ZenModeConfig.toScheduleConditionId(new ScheduleInfo()),
                    new ZenPolicy.Builder().build(),
                    NotificationManager.INTERRUPTION_FILTER_PRIORITY, true);
            String id = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, "pkgname", zenRule,
                    ORIGIN_APP, "test", CUSTOM_PKG_UID);
            fail("allowed too many rules to be created");
        } catch (IllegalArgumentException e) {
            // yay
        }
    }

    @Test
    public void testAddAutomaticZenRule_CA() {
        AutomaticZenRule zenRule = new AutomaticZenRule("name",
                null,
                new ComponentName("android", "ScheduleConditionProvider"),
                ZenModeConfig.toScheduleConditionId(new ScheduleInfo()),
                new ZenPolicy.Builder().build(),
                NotificationManager.INTERRUPTION_FILTER_PRIORITY, true);
        String id = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, "android", zenRule,
                ORIGIN_SYSTEM, "test", SYSTEM_UID);

        assertTrue(id != null);
        ZenModeConfig.ZenRule ruleInConfig = mZenModeHelper.mConfig.automaticRules.get(id);
        assertTrue(ruleInConfig != null);
        assertEquals(zenRule.isEnabled(), ruleInConfig.enabled);
        assertEquals(zenRule.getConditionId(), ruleInConfig.conditionId);
        assertEquals(NotificationManager.zenModeFromInterruptionFilter(
                zenRule.getInterruptionFilter(), -1), ruleInConfig.zenMode);
        assertEquals(zenRule.getName(), ruleInConfig.name);
        assertEquals("android", ruleInConfig.pkg);
    }

    @Test
    public void testAddAutomaticZenRule_CPS() {
        AutomaticZenRule zenRule = new AutomaticZenRule("name",
                new ComponentName("android", "ScheduleConditionProvider"),
                ZenModeConfig.toScheduleConditionId(new ScheduleInfo()),
                NotificationManager.INTERRUPTION_FILTER_PRIORITY, true);
        String id = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, "android", zenRule,
                ORIGIN_SYSTEM, "test", SYSTEM_UID);

        assertTrue(id != null);
        ZenModeConfig.ZenRule ruleInConfig = mZenModeHelper.mConfig.automaticRules.get(id);
        assertTrue(ruleInConfig != null);
        assertEquals(zenRule.isEnabled(), ruleInConfig.enabled);
        assertEquals(zenRule.getConditionId(), ruleInConfig.conditionId);
        assertEquals(NotificationManager.zenModeFromInterruptionFilter(
                zenRule.getInterruptionFilter(), -1), ruleInConfig.zenMode);
        assertEquals(zenRule.getName(), ruleInConfig.name);
        assertEquals("android", ruleInConfig.pkg);
    }

    @Test
    public void testAddAutomaticZenRule_fillsInDefaultValues() {
        // When a new automatic zen rule is added with only some fields filled in, ensure that
        // all unset fields are filled in with device defaults.

        // Zen rule with null policy: should get entirely the default state
        AutomaticZenRule zenRule1 = new AutomaticZenRule("name",
                new ComponentName("android", "ScheduleConditionProvider"),
                ZenModeConfig.toScheduleConditionId(new ScheduleInfo()),
                NotificationManager.INTERRUPTION_FILTER_PRIORITY, true);
        String id1 = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, "android", zenRule1,
                ORIGIN_SYSTEM, "test", SYSTEM_UID);

        // Zen rule with partially-filled policy: should get all of the filled fields set, and the
        // rest filled with default state
        AutomaticZenRule zenRule2 = new AutomaticZenRule("name",
                null,
                new ComponentName(mContext.getPackageName(), "ScheduleConditionProvider"),
                ZenModeConfig.toScheduleConditionId(new ScheduleInfo()),
                new ZenPolicy.Builder()
                        .allowCalls(PEOPLE_TYPE_NONE)
                        .allowMessages(PEOPLE_TYPE_CONTACTS)
                        .showFullScreenIntent(true)
                        .build(),
                NotificationManager.INTERRUPTION_FILTER_PRIORITY, true);
        String id2 = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, "android", zenRule2,
                ORIGIN_SYSTEM, "test", SYSTEM_UID);

        // rule 1 should exist
        assertThat(id1).isNotNull();
        ZenModeConfig.ZenRule rule1InConfig = mZenModeHelper.mConfig.automaticRules.get(id1);
        assertThat(rule1InConfig).isNotNull();
        assertThat(rule1InConfig.zenPolicy).isNotNull();  // we passed in null; it should now not be

        // all of rule 1 should be the device default's policy
        assertThat(rule1InConfig.zenPolicy).isEqualTo(mZenModeHelper.getDefaultZenPolicy());

        // rule 2 should exist
        assertThat(id2).isNotNull();
        ZenModeConfig.ZenRule rule2InConfig = mZenModeHelper.mConfig.automaticRules.get(id2);
        assertThat(rule2InConfig).isNotNull();

        // rule 2: values set from the policy itself
        assertThat(rule2InConfig.zenPolicy.getPriorityCallSenders()).isEqualTo(PEOPLE_TYPE_NONE);
        assertThat(rule2InConfig.zenPolicy.getPriorityMessageSenders())
                .isEqualTo(PEOPLE_TYPE_CONTACTS);
        assertThat(rule2InConfig.zenPolicy.getVisualEffectFullScreenIntent())
                .isEqualTo(STATE_ALLOW);

        // the rest of rule 2's settings should be the device defaults
        assertThat(rule2InConfig.zenPolicy.getPriorityConversationSenders())
                .isEqualTo(CONVERSATION_SENDERS_IMPORTANT);
        assertThat(rule2InConfig.zenPolicy.getPriorityCategorySystem())
                .isEqualTo(STATE_DISALLOW);
        assertThat(rule2InConfig.zenPolicy.getPriorityCategoryAlarms())
                .isEqualTo(STATE_ALLOW);
        assertThat(rule2InConfig.zenPolicy.getVisualEffectPeek())
                .isEqualTo(STATE_DISALLOW);
        assertThat(rule2InConfig.zenPolicy.getVisualEffectNotificationList())
                .isEqualTo(STATE_ALLOW);
    }

    @Test
    public void testSetAutomaticZenRuleStateFromConditionProvider_nullPkg() {
        AutomaticZenRule zenRule = new AutomaticZenRule("name",
                null,
                new ComponentName(mContext.getPackageName(), "ScheduleConditionProvider"),
                ZenModeConfig.toScheduleConditionId(new ScheduleInfo()),
                new ZenPolicy.Builder().build(),
                NotificationManager.INTERRUPTION_FILTER_PRIORITY, true);

        String id = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, null, zenRule,
                ORIGIN_APP, "test", CUSTOM_PKG_UID);
        mZenModeHelper.setAutomaticZenRuleStateFromConditionProvider(UserHandle.CURRENT,
                zenRule.getConditionId(), new Condition(zenRule.getConditionId(), "", STATE_TRUE),
                ORIGIN_APP, CUSTOM_PKG_UID);

        ZenModeConfig.ZenRule ruleInConfig = mZenModeHelper.mConfig.automaticRules.get(id);
        assertEquals(STATE_TRUE, ruleInConfig.condition.state);
    }

    @Test
    public void testUpdateAutomaticZenRule_nullPkg() {
        AutomaticZenRule zenRule = new AutomaticZenRule("name",
                null,
                new ComponentName(mContext.getPackageName(), "ScheduleConditionProvider"),
                ZenModeConfig.toScheduleConditionId(new ScheduleInfo()),
                new ZenPolicy.Builder().build(),
                NotificationManager.INTERRUPTION_FILTER_PRIORITY, true);

        String id = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, null, zenRule,
                ORIGIN_APP, "test", CUSTOM_PKG_UID);

        AutomaticZenRule zenRule2 = new AutomaticZenRule("NEW",
                null,
                new ComponentName(mContext.getPackageName(), "ScheduleConditionProvider"),
                ZenModeConfig.toScheduleConditionId(new ScheduleInfo()),
                new ZenPolicy.Builder().build(),
                NotificationManager.INTERRUPTION_FILTER_PRIORITY, true);

        mZenModeHelper.updateAutomaticZenRule(UserHandle.CURRENT, id, zenRule2, ORIGIN_APP, "",
                CUSTOM_PKG_UID);

        ZenModeConfig.ZenRule ruleInConfig = mZenModeHelper.mConfig.automaticRules.get(id);
        assertEquals("NEW", ruleInConfig.name);
    }

    @Test
    public void testRemoveAutomaticZenRule_nullPkg() {
        AutomaticZenRule zenRule = new AutomaticZenRule("name",
                null,
                new ComponentName(mContext.getPackageName(), "ScheduleConditionProvider"),
                ZenModeConfig.toScheduleConditionId(new ScheduleInfo()),
                new ZenPolicy.Builder().build(),
                NotificationManager.INTERRUPTION_FILTER_PRIORITY, true);

        String id = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, null, zenRule,
                ORIGIN_APP, "test", CUSTOM_PKG_UID);

        assertTrue(id != null);
        ZenModeConfig.ZenRule ruleInConfig = mZenModeHelper.mConfig.automaticRules.get(id);
        assertTrue(ruleInConfig != null);
        assertEquals(zenRule.getName(), ruleInConfig.name);

        mZenModeHelper.removeAutomaticZenRule(UserHandle.CURRENT, id, ORIGIN_APP, "test",
                CUSTOM_PKG_UID);
        assertNull(mZenModeHelper.mConfig.automaticRules.get(id));
    }

    @Test
    public void testRemoveAutomaticZenRules_nullPkg() {
        AutomaticZenRule zenRule = new AutomaticZenRule("name",
                null,
                new ComponentName(mContext.getPackageName(), "ScheduleConditionProvider"),
                ZenModeConfig.toScheduleConditionId(new ScheduleInfo()),
                new ZenPolicy.Builder().build(),
                NotificationManager.INTERRUPTION_FILTER_PRIORITY, true);
        String id = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, null, zenRule,
                ORIGIN_APP, "test", CUSTOM_PKG_UID);

        assertTrue(id != null);
        ZenModeConfig.ZenRule ruleInConfig = mZenModeHelper.mConfig.automaticRules.get(id);
        assertTrue(ruleInConfig != null);
        assertEquals(zenRule.getName(), ruleInConfig.name);

        mZenModeHelper.removeAutomaticZenRules(UserHandle.CURRENT, mContext.getPackageName(),
                ORIGIN_APP, "test", CUSTOM_PKG_UID);
        assertNull(mZenModeHelper.mConfig.automaticRules.get(id));
    }

    @Test
    public void testRulesWithSameUri() {
        // Needs a "valid" CPS otherwise ZenModeConditions will balk and clear rule.condition
        ComponentName packageCpsName = new ComponentName(mContext,
                PackageConditionProviderService.class);
        ConditionProviderService packageCps = new PackageConditionProviderService();
        mConditionProviders.registerGuestService(mConditionProviders.new ManagedServiceInfo(
                (IConditionProvider) packageCps.onBind(null), packageCpsName,
                mContext.getUserId(), false, mock(ServiceConnection.class),
                Build.VERSION_CODES.TIRAMISU, 44));
        Uri sharedUri = Uri.parse("packageConditionId");

        AutomaticZenRule zenRule = new AutomaticZenRule("name", packageCpsName,
                sharedUri, INTERRUPTION_FILTER_PRIORITY, true);
        String id = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, mPkg, zenRule,
                ORIGIN_SYSTEM, "test", SYSTEM_UID);
        AutomaticZenRule zenRule2 = new AutomaticZenRule("name2", packageCpsName,
                sharedUri, INTERRUPTION_FILTER_PRIORITY, true);
        String id2 = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, mPkg, zenRule2,
                ORIGIN_SYSTEM, "test", SYSTEM_UID);

        Condition condition = new Condition(sharedUri, "", STATE_TRUE);
        mZenModeHelper.setAutomaticZenRuleStateFromConditionProvider(UserHandle.CURRENT, sharedUri,
                condition, ORIGIN_SYSTEM, SYSTEM_UID);

        for (ZenModeConfig.ZenRule rule : mZenModeHelper.mConfig.automaticRules.values()) {
            if (rule.id.equals(id)) {
                assertNotNull(rule.condition);
                assertEquals(STATE_TRUE, rule.condition.state);
            }
            if (rule.id.equals(id2)) {
                assertNotNull(rule.condition);
                assertEquals(STATE_TRUE, rule.condition.state);
            }
        }

        condition = new Condition(sharedUri, "", STATE_FALSE);
        mZenModeHelper.setAutomaticZenRuleStateFromConditionProvider(UserHandle.CURRENT, sharedUri,
                condition, ORIGIN_SYSTEM, SYSTEM_UID);

        for (ZenModeConfig.ZenRule rule : mZenModeHelper.mConfig.automaticRules.values()) {
            if (rule.id.equals(id)) {
                assertNotNull(rule.condition);
                assertEquals(STATE_FALSE, rule.condition.state);
            }
            if (rule.id.equals(id2)) {
                assertNotNull(rule.condition);
                assertEquals(STATE_FALSE, rule.condition.state);
            }
        }
    }

    @Test
    @EnableFlags(android.service.notification.Flags.FLAG_APPLY_BRIGHTNESS_CLAMPING_FOR_MODES)
    public void addAutomaticZenRule_fromApp_ignoresHiddenEffects() {
        ZenDeviceEffects zde =
                new ZenDeviceEffects.Builder()
                        .setShouldDisplayGrayscale(true)
                        .setShouldSuppressAmbientDisplay(true)
                        .setShouldDimWallpaper(true)
                        .setShouldUseNightMode(true)
                        .setShouldDisableAutoBrightness(true)
                        .setShouldDisableTapToWake(true)
                        .setShouldDisableTiltToWake(true)
                        .setShouldDisableTouch(true)
                        .setShouldMinimizeRadioUsage(true)
                        .setShouldMaximizeDoze(true)
                        .setShouldUseNightLight(true)
                        .setBrightnessCap(0.5f)
                        .build();

        String ruleId =
                mZenModeHelper.addAutomaticZenRule(
                        UserHandle.CURRENT,
                        mContext.getPackageName(),
                        new AutomaticZenRule.Builder("Rule", CONDITION_ID)
                                .setOwner(OWNER)
                                .setDeviceEffects(zde)
                                .build(),
                        ORIGIN_APP,
                        "reasons",
                        CUSTOM_PKG_UID);

        AutomaticZenRule savedRule =
                mZenModeHelper.getAutomaticZenRule(UserHandle.CURRENT, ruleId, CUSTOM_PKG_UID);
        assertThat(savedRule.getDeviceEffects())
                .isEqualTo(
                        new ZenDeviceEffects.Builder()
                                .setShouldDisplayGrayscale(true)
                                .setShouldSuppressAmbientDisplay(true)
                                .setShouldDimWallpaper(true)
                                .setShouldUseNightMode(true)
                                .build());
    }

    @Test
    @DisableFlags(android.service.notification.Flags.FLAG_APPLY_BRIGHTNESS_CLAMPING_FOR_MODES)
    public void addAutomaticZenRule_fromApp_ignoresHiddenEffects_legacy() {
        ZenDeviceEffects zde =
                new ZenDeviceEffects.Builder()
                        .setShouldDisplayGrayscale(true)
                        .setShouldSuppressAmbientDisplay(true)
                        .setShouldDimWallpaper(true)
                        .setShouldUseNightMode(true)
                        .setShouldDisableAutoBrightness(true)
                        .setShouldDisableTapToWake(true)
                        .setShouldDisableTiltToWake(true)
                        .setShouldDisableTouch(true)
                        .setShouldMinimizeRadioUsage(true)
                        .setShouldMaximizeDoze(true)
                        .setShouldUseNightLight(true)
                        .build();

        String ruleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(),
                new AutomaticZenRule.Builder("Rule", CONDITION_ID)
                        .setOwner(OWNER)
                        .setDeviceEffects(zde)
                        .build(),
                ORIGIN_APP, "reasons", CUSTOM_PKG_UID);

        AutomaticZenRule savedRule = mZenModeHelper.getAutomaticZenRule(UserHandle.CURRENT, ruleId,
                CUSTOM_PKG_UID);
        assertThat(savedRule.getDeviceEffects()).isEqualTo(
                new ZenDeviceEffects.Builder()
                        .setShouldDisplayGrayscale(true)
                        .setShouldSuppressAmbientDisplay(true)
                        .setShouldDimWallpaper(true)
                        .setShouldUseNightMode(true)
                        .build());
    }

    @Test
    public void addAutomaticZenRule_fromSystem_respectsHiddenEffects() {
        ZenDeviceEffects zde = new ZenDeviceEffects.Builder()
                .setShouldDisplayGrayscale(true)
                .setShouldSuppressAmbientDisplay(true)
                .setShouldDimWallpaper(true)
                .setShouldUseNightMode(true)
                .setShouldDisableAutoBrightness(true)
                .setShouldDisableTapToWake(true)
                .setShouldDisableTiltToWake(true)
                .setShouldDisableTouch(true)
                .setShouldMinimizeRadioUsage(true)
                .setShouldMaximizeDoze(true)
                .build();

        String ruleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(),
                new AutomaticZenRule.Builder("Rule", CONDITION_ID)
                        .setOwner(OWNER)
                        .setDeviceEffects(zde)
                        .build(),
                ORIGIN_SYSTEM, "reasons", SYSTEM_UID);

        AutomaticZenRule savedRule = mZenModeHelper.getAutomaticZenRule(UserHandle.CURRENT, ruleId,
                SYSTEM_UID);
        assertThat(savedRule.getDeviceEffects()).isEqualTo(zde);
    }

    @Test
    public void addAutomaticZenRule_fromUser_respectsHiddenEffects() throws Exception {
        ZenDeviceEffects zde = new ZenDeviceEffects.Builder()
                .setShouldDisplayGrayscale(true)
                .setShouldSuppressAmbientDisplay(true)
                .setShouldDimWallpaper(true)
                .setShouldUseNightMode(true)
                .setShouldDisableAutoBrightness(true)
                .setShouldDisableTapToWake(true)
                .setShouldDisableTiltToWake(true)
                .setShouldDisableTouch(true)
                .setShouldMinimizeRadioUsage(true)
                .setShouldMaximizeDoze(true)
                .build();

        String ruleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(),
                new AutomaticZenRule.Builder("Rule", CONDITION_ID)
                        .setOwner(OWNER)
                        .setDeviceEffects(zde)
                        .build(),
                ORIGIN_USER_IN_SYSTEMUI,
                "reasons", 0);

        AutomaticZenRule savedRule = mZenModeHelper.getAutomaticZenRule(UserHandle.CURRENT, ruleId,
                SYSTEM_UID);

        assertThat(savedRule.getDeviceEffects()).isEqualTo(zde);
    }

    @Test
    public void updateAutomaticZenRule_fromApp_preservesPreviousHiddenEffects() {
        ZenDeviceEffects original = new ZenDeviceEffects.Builder()
                .setShouldDisableTapToWake(true)
                .addExtraEffect("extra")
                .build();
        String ruleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(),
                new AutomaticZenRule.Builder("Rule", CONDITION_ID)
                        .setOwner(OWNER)
                        .setDeviceEffects(original)
                        .build(),
                ORIGIN_SYSTEM, "reasons", SYSTEM_UID);

        ZenDeviceEffects updateFromApp = new ZenDeviceEffects.Builder()
                .setShouldUseNightMode(true) // Good
                .setShouldMaximizeDoze(true) // Bad
                .addExtraEffect("should be rejected") // Bad
                .build();
        mZenModeHelper.updateAutomaticZenRule(UserHandle.CURRENT, ruleId,
                new AutomaticZenRule.Builder("Rule", CONDITION_ID)
                        .setOwner(OWNER)
                        .setDeviceEffects(updateFromApp)
                        .build(),
                ORIGIN_APP, "reasons", CUSTOM_PKG_UID);

        AutomaticZenRule savedRule = mZenModeHelper.getAutomaticZenRule(UserHandle.CURRENT, ruleId,
                CUSTOM_PKG_UID);
        assertThat(savedRule.getDeviceEffects()).isEqualTo(
                new ZenDeviceEffects.Builder()
                        .setShouldUseNightMode(true) // From update.
                        .setShouldDisableTapToWake(true) // From original.
                        .addExtraEffect("extra")
                        .build());
    }

    @Test
    public void updateAutomaticZenRule_fromSystem_updatesHiddenEffects() {
        ZenDeviceEffects original = new ZenDeviceEffects.Builder()
                .setShouldDisableTapToWake(true)
                .build();
        String ruleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(),
                new AutomaticZenRule.Builder("Rule", CONDITION_ID)
                        .setOwner(OWNER)
                        .setDeviceEffects(original)
                        .build(),
                ORIGIN_SYSTEM, "reasons", SYSTEM_UID);

        ZenDeviceEffects updateFromSystem = new ZenDeviceEffects.Builder()
                .setShouldUseNightMode(true) // Good
                .setShouldMaximizeDoze(true) // Also good
                .build();
        mZenModeHelper.updateAutomaticZenRule(UserHandle.CURRENT, ruleId,
                new AutomaticZenRule.Builder("Rule", CONDITION_ID)
                        .setDeviceEffects(updateFromSystem)
                        .build(),
                ORIGIN_SYSTEM, "reasons", SYSTEM_UID);

        AutomaticZenRule savedRule = mZenModeHelper.getAutomaticZenRule(UserHandle.CURRENT, ruleId,
                SYSTEM_UID);
        assertThat(savedRule.getDeviceEffects()).isEqualTo(updateFromSystem);
    }

    @Test
    public void updateAutomaticZenRule_fromUser_updatesHiddenEffects() {
        ZenDeviceEffects original = new ZenDeviceEffects.Builder()
                .setShouldDisableTapToWake(true)
                .build();
        String ruleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(),
                new AutomaticZenRule.Builder("Rule", CONDITION_ID)
                        .setOwner(OWNER)
                        .setDeviceEffects(original)
                        .build(),
                ORIGIN_SYSTEM, "reasons", SYSTEM_UID);

        ZenDeviceEffects updateFromUser = new ZenDeviceEffects.Builder()
                .setShouldUseNightMode(true)
                .setShouldMaximizeDoze(true)
                // Just to emphasize that unset values default to false;
                // even with this line removed, tap to wake would be set to false.
                .setShouldDisableTapToWake(false)
                .build();
        mZenModeHelper.updateAutomaticZenRule(UserHandle.CURRENT, ruleId,
                new AutomaticZenRule.Builder("Rule", CONDITION_ID)
                        .setDeviceEffects(updateFromUser)
                        .build(),
                ORIGIN_USER_IN_SYSTEMUI, "reasons", SYSTEM_UID);

        AutomaticZenRule savedRule = mZenModeHelper.getAutomaticZenRule(UserHandle.CURRENT, ruleId,
                SYSTEM_UID);

        assertThat(savedRule.getDeviceEffects()).isEqualTo(updateFromUser);
    }

    @Test
    public void updateAutomaticZenRule_nullPolicy_doesNothing() {
        // Test that when updateAutomaticZenRule is called with a null policy, nothing changes
        // about the existing policy.
        String ruleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(),
                new AutomaticZenRule.Builder("Rule", CONDITION_ID)
                        .setOwner(OWNER)
                        .setZenPolicy(new ZenPolicy.Builder()
                                .allowCalls(ZenPolicy.PEOPLE_TYPE_NONE) // default is stars
                                .build())
                        .build(),
                ORIGIN_APP, "reasons", CUSTOM_PKG_UID);

        mZenModeHelper.updateAutomaticZenRule(UserHandle.CURRENT, ruleId,
                new AutomaticZenRule.Builder("Rule", CONDITION_ID)
                        // no zen policy
                        .build(),
                ORIGIN_APP, "reasons", CUSTOM_PKG_UID);

        AutomaticZenRule savedRule = mZenModeHelper.getAutomaticZenRule(UserHandle.CURRENT, ruleId,
                CUSTOM_PKG_UID);
        assertThat(savedRule.getZenPolicy().getPriorityCategoryCalls())
                .isEqualTo(STATE_DISALLOW);
    }

    @Test
    public void updateAutomaticZenRule_overwritesExistingPolicy() {
        // Test that when updating an automatic zen rule with an existing policy, the newly set
        // fields overwrite those from the previous policy, but unset fields in the new policy
        // keep values from the previous one.
        String ruleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(),
                new AutomaticZenRule.Builder("Rule", CONDITION_ID)
                        .setOwner(OWNER)
                        .setZenPolicy(new ZenPolicy.Builder()
                                .allowCalls(ZenPolicy.PEOPLE_TYPE_NONE) // default is stars
                                .allowAlarms(false)
                                .allowReminders(true)
                                .build())
                        .build(),
                ORIGIN_SYSTEM, "reasons", SYSTEM_UID);

        mZenModeHelper.updateAutomaticZenRule(UserHandle.CURRENT, ruleId,
                new AutomaticZenRule.Builder("Rule", CONDITION_ID)
                        .setZenPolicy(new ZenPolicy.Builder()
                                .allowCalls(ZenPolicy.PEOPLE_TYPE_CONTACTS)
                                .build())
                        .build(),
                ORIGIN_APP, "reasons", CUSTOM_PKG_UID);

        AutomaticZenRule savedRule = mZenModeHelper.getAutomaticZenRule(UserHandle.CURRENT, ruleId,
                CUSTOM_PKG_UID);
        assertThat(savedRule.getZenPolicy().getPriorityCategoryCalls())
                .isEqualTo(STATE_ALLOW);  // from update
        assertThat(savedRule.getZenPolicy().getPriorityCallSenders())
                .isEqualTo(ZenPolicy.PEOPLE_TYPE_CONTACTS);  // from update
        assertThat(savedRule.getZenPolicy().getPriorityCategoryAlarms())
                .isEqualTo(STATE_DISALLOW);  // from original
        assertThat(savedRule.getZenPolicy().getPriorityCategoryReminders())
                .isEqualTo(STATE_ALLOW);  // from original
    }


    @Test
    public void addAutomaticZenRule_withTypeBedtime_replacesDisabledSleeping() {
        ZenRule sleepingRule = createCustomAutomaticRule(ZEN_MODE_IMPORTANT_INTERRUPTIONS,
                ZenModeConfig.EVERY_NIGHT_DEFAULT_RULE_ID);
        sleepingRule.enabled = false;
        sleepingRule.userModifiedFields = 0;
        sleepingRule.name = "ZZZZZZZ...";
        mZenModeHelper.mConfig.automaticRules.clear();
        mZenModeHelper.mConfig.automaticRules.put(sleepingRule.id, sleepingRule);

        AutomaticZenRule bedtime = new AutomaticZenRule.Builder("Bedtime Mode (TM)", CONDITION_ID)
                .setType(TYPE_BEDTIME)
                .build();
        String bedtimeRuleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, "pkg",
                bedtime, ORIGIN_APP, "reason", CUSTOM_PKG_UID);

        assertThat(mZenModeHelper.mConfig.automaticRules.keySet()).containsExactly(bedtimeRuleId);
    }

    @Test
    public void addAutomaticZenRule_withTypeBedtime_keepsEnabledSleeping() {
        ZenRule sleepingRule = createCustomAutomaticRule(ZEN_MODE_IMPORTANT_INTERRUPTIONS,
                ZenModeConfig.EVERY_NIGHT_DEFAULT_RULE_ID);
        sleepingRule.enabled = true;
        sleepingRule.userModifiedFields = 0;
        sleepingRule.name = "ZZZZZZZ...";
        mZenModeHelper.mConfig.automaticRules.clear();
        mZenModeHelper.mConfig.automaticRules.put(sleepingRule.id, sleepingRule);

        AutomaticZenRule bedtime = new AutomaticZenRule.Builder("Bedtime Mode (TM)", CONDITION_ID)
                .setType(TYPE_BEDTIME)
                .build();
        String bedtimeRuleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, "pkg",
                bedtime, ORIGIN_APP, "reason", CUSTOM_PKG_UID);

        assertThat(mZenModeHelper.mConfig.automaticRules.keySet()).containsExactly(
                ZenModeConfig.EVERY_NIGHT_DEFAULT_RULE_ID, bedtimeRuleId);
    }

    @Test
    public void addAutomaticZenRule_withTypeBedtime_keepsCustomizedSleeping() {
        ZenRule sleepingRule = createCustomAutomaticRule(ZEN_MODE_IMPORTANT_INTERRUPTIONS,
                ZenModeConfig.EVERY_NIGHT_DEFAULT_RULE_ID);
        sleepingRule.enabled = false;
        sleepingRule.userModifiedFields = AutomaticZenRule.FIELD_INTERRUPTION_FILTER;
        sleepingRule.name = "ZZZZZZZ...";
        mZenModeHelper.mConfig.automaticRules.clear();
        mZenModeHelper.mConfig.automaticRules.put(sleepingRule.id, sleepingRule);

        AutomaticZenRule bedtime = new AutomaticZenRule.Builder("Bedtime Mode (TM)", CONDITION_ID)
                .setType(TYPE_BEDTIME)
                .build();
        String bedtimeRuleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, "pkg",
                bedtime, ORIGIN_APP, "reason", CUSTOM_PKG_UID);

        assertThat(mZenModeHelper.mConfig.automaticRules.keySet()).containsExactly(
                ZenModeConfig.EVERY_NIGHT_DEFAULT_RULE_ID, bedtimeRuleId);
    }

    @Test
    public void updateAutomaticZenRule_withTypeBedtime_replacesDisabledSleeping() {
        ZenRule sleepingRule = createCustomAutomaticRule(ZEN_MODE_IMPORTANT_INTERRUPTIONS,
                ZenModeConfig.EVERY_NIGHT_DEFAULT_RULE_ID);
        sleepingRule.enabled = false;
        sleepingRule.userModifiedFields = 0;
        sleepingRule.name = "ZZZZZZZ...";
        mZenModeHelper.mConfig.automaticRules.clear();
        mZenModeHelper.mConfig.automaticRules.put(sleepingRule.id, sleepingRule);

        AutomaticZenRule futureBedtime = new AutomaticZenRule.Builder("Bedtime (?)", CONDITION_ID)
                .build();
        String bedtimeRuleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, mPkg,
                futureBedtime, ORIGIN_APP, "reason", CUSTOM_PKG_UID);
        assertThat(mZenModeHelper.mConfig.automaticRules.keySet())
                .containsExactly(sleepingRule.id, bedtimeRuleId);

        AutomaticZenRule bedtime = new AutomaticZenRule.Builder("Bedtime (!)", CONDITION_ID)
                .setType(TYPE_BEDTIME)
                .build();
        mZenModeHelper.updateAutomaticZenRule(UserHandle.CURRENT, bedtimeRuleId, bedtime,
                ORIGIN_APP, "reason", CUSTOM_PKG_UID);

        assertThat(mZenModeHelper.mConfig.automaticRules.keySet()).containsExactly(bedtimeRuleId);
    }

    @Test
    public void getAutomaticZenRules_returnsOwnedRules() {
        AutomaticZenRule myRule1 = new AutomaticZenRule.Builder("My Rule 1", Uri.parse("1"))
                .setPackage(mPkg)
                .setConfigurationActivity(new ComponentName(mPkg, "myActivity"))
                .build();
        AutomaticZenRule myRule2 = new AutomaticZenRule.Builder("My Rule 2", Uri.parse("2"))
                .setPackage(mPkg)
                .setConfigurationActivity(new ComponentName(mPkg, "myActivity"))
                .build();
        AutomaticZenRule otherPkgRule = new AutomaticZenRule.Builder("Other", Uri.parse("3"))
                .setPackage("com.other.package")
                .setConfigurationActivity(new ComponentName("com.other.package", "theirActivity"))
                .build();

        String rule1Id = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, mPkg, myRule1,
                ORIGIN_APP, "reason", CUSTOM_PKG_UID);
        String rule2Id = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, mPkg, myRule2,
                ORIGIN_APP, "reason", CUSTOM_PKG_UID);
        String otherRuleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                "com.other.package", otherPkgRule, ORIGIN_APP, "reason", CUSTOM_PKG_UID);

        Map<String, AutomaticZenRule> rules = mZenModeHelper.getAutomaticZenRules(
                UserHandle.CURRENT, CUSTOM_PKG_UID);

        assertThat(rules.keySet()).containsExactly(rule1Id, rule2Id);
    }

    @Test
    public void testSetManualZenMode() {
        setupZenConfig();

        // note that caller=null because that's how it comes in from NMS.setZenMode
        mZenModeHelper.setManualZenMode(UserHandle.CURRENT, ZEN_MODE_IMPORTANT_INTERRUPTIONS, null,
                ORIGIN_SYSTEM, "", null, SYSTEM_UID);

        // confirm that setting zen mode via setManualZenMode changed the zen mode correctly
        assertEquals(ZEN_MODE_IMPORTANT_INTERRUPTIONS, mZenModeHelper.mZenMode);
        assertEquals(true, mZenModeHelper.mConfig.manualRule.allowManualInvocation);

        // and also that it works to turn it back off again
        mZenModeHelper.setManualZenMode(UserHandle.CURRENT, Global.ZEN_MODE_OFF, null,
                ORIGIN_SYSTEM, "", null, SYSTEM_UID);

        assertEquals(Global.ZEN_MODE_OFF, mZenModeHelper.mZenMode);
    }

    @Test
    public void setManualZenMode_off_doesNotSnoozeRulesIfFromUserInSystemUi() {
        for (ZenChangeOrigin origin : ZenChangeOrigin.values()) {
            // Start with an active rule and an inactive rule
            mZenModeHelper.mConfig.automaticRules.clear();
            AutomaticZenRule activeRule = new AutomaticZenRule.Builder("Test", CONDITION_ID)
                    .setInterruptionFilter(INTERRUPTION_FILTER_PRIORITY)
                    .build();
            String activeRuleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                    mContext.getPackageName(), activeRule, ORIGIN_APP, "add it", CUSTOM_PKG_UID);
            mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, activeRuleId,
                    CONDITION_TRUE, ORIGIN_APP, CUSTOM_PKG_UID);
            AutomaticZenRule inactiveRule = new AutomaticZenRule.Builder("Test", CONDITION_ID)
                    .setInterruptionFilter(INTERRUPTION_FILTER_PRIORITY)
                    .build();
            String inactiveRuleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                    mContext.getPackageName(), inactiveRule, ORIGIN_APP, "add it", CUSTOM_PKG_UID);

            assertThat(mZenModeHelper.getZenMode()).isEqualTo(ZEN_MODE_IMPORTANT_INTERRUPTIONS);

            // User turns DND off.
            mZenModeHelper.setManualZenMode(UserHandle.CURRENT, ZEN_MODE_OFF, null, origin.value(),
                    "snoozing", "systemui", SYSTEM_UID);
            ZenModeConfig config = mZenModeHelper.mConfig;
            if (origin == ZenChangeOrigin.ORIGIN_USER_IN_SYSTEMUI) {
                // Other rule was unaffected.
                assertWithMessage("Failure for origin " + origin.name()).that(
                        mZenModeHelper.getZenMode()).isEqualTo(ZEN_MODE_IMPORTANT_INTERRUPTIONS);
                assertWithMessage("Failure for origin " + origin.name()).that(
                        config.automaticRules.get(activeRuleId).getConditionOverride())
                        .isEqualTo(OVERRIDE_NONE);
                assertWithMessage("Failure for origin " + origin.name()).that(
                        config.automaticRules.get(inactiveRuleId).getConditionOverride())
                        .isEqualTo(OVERRIDE_NONE);
            } else {
                assertWithMessage("Failure for origin " + origin.name()).that(
                        mZenModeHelper.getZenMode()).isEqualTo(ZEN_MODE_OFF);
                assertWithMessage("Failure for origin " + origin.name()).that(
                        config.automaticRules.get(activeRuleId).getConditionOverride())
                        .isEqualTo(OVERRIDE_DEACTIVATE);
                assertWithMessage("Failure for origin " + origin.name()).that(
                        config.automaticRules.get(inactiveRuleId).getConditionOverride())
                        .isEqualTo(OVERRIDE_NONE);
            }
        }
    }

    @Test
    public void testSetManualZenMode_legacy() {
        setupZenConfig();

        // note that caller=null because that's how it comes in from NMS.setZenMode
        mZenModeHelper.setManualZenMode(UserHandle.CURRENT, ZEN_MODE_IMPORTANT_INTERRUPTIONS, null,
                ORIGIN_SYSTEM, "", null, SYSTEM_UID);

        // confirm that setting zen mode via setManualZenMode changed the zen mode correctly
        assertEquals(ZEN_MODE_IMPORTANT_INTERRUPTIONS, mZenModeHelper.mZenMode);

        // and also that it works to turn it back off again
        mZenModeHelper.setManualZenMode(UserHandle.CURRENT, ZEN_MODE_OFF, null,
                ORIGIN_SYSTEM, "", null, SYSTEM_UID);

        assertEquals(ZEN_MODE_OFF, mZenModeHelper.mZenMode);
    }

    @Test
    public void testZenModeEventLog_setManualZenMode()
            throws IllegalArgumentException {
        setupZenConfig();

        // Turn zen mode on (to important_interruptions)
        // Need to additionally call the looper in order to finish the post-apply-config process
        mZenModeHelper.setManualZenMode(UserHandle.CURRENT, ZEN_MODE_IMPORTANT_INTERRUPTIONS, null,
                ORIGIN_USER_IN_SYSTEMUI, "", null, SYSTEM_UID);

        // Now turn zen mode off, but via a different package UID -- this should get registered as
        // "not an action by the user" because some other app is changing zen mode
        mZenModeHelper.setManualZenMode(UserHandle.CURRENT, ZEN_MODE_OFF, null, ORIGIN_APP, "",
                null, CUSTOM_PKG_UID);

        // In total, this should be 2 loggable changes
        assertEquals(2, mZenModeEventLogger.numLoggedChanges());

        // we expect the following changes from turning zen mode on:
        //   - manual rule added
        //   - zen mode -> ZEN_MODE_IMPORTANT_INTERRUPTIONS
        // This should combine to 1 log event (zen mode turns on) with the following properties:
        //   - event ID: DND_TURNED_ON
        //   - new zen mode = important interruptions; prev zen mode = off
        //   - changed rule type = manual
        //   - rules active = 1
        //   - user action = true (system-based turning zen mode on)
        //   - package uid = system (as set above)
        //   - resulting DNDPolicyProto the same as the values in setupZenConfig() (global policy)
        assertEquals(ZenModeEventLogger.ZenStateChangedEvent.DND_TURNED_ON.getId(),
                mZenModeEventLogger.getEventId(0));
        assertEquals(ZEN_MODE_OFF, mZenModeEventLogger.getPrevZenMode(0));
        assertEquals(ZEN_MODE_IMPORTANT_INTERRUPTIONS, mZenModeEventLogger.getNewZenMode(0));
        assertEquals(DNDProtoEnums.MANUAL_RULE, mZenModeEventLogger.getChangedRuleType(0));
        assertEquals(1, mZenModeEventLogger.getNumRulesActive(0));
        assertThat(mZenModeEventLogger.getFromSystemOrSystemUi(0)).isFalse();
        assertTrue(mZenModeEventLogger.getIsUserAction(0));
        assertEquals(SYSTEM_UID, mZenModeEventLogger.getPackageUid(0));
        checkDndProtoMatchesSetupZenConfig(mZenModeEventLogger.getPolicyProto(0));
        // change origin should be populated only under modes_ui
        assertThat(mZenModeEventLogger.getChangeOrigin(0)).isEqualTo(ORIGIN_USER_IN_SYSTEMUI);

        // and from turning zen mode off:
        //   - event ID: DND_TURNED_OFF
        //   - new zen mode = off; previous = important interruptions
        //   - changed rule type = manual
        //   - rules active = 0
        //   - user action = false
        //   - package uid = custom one passed in above
        //   - DNDPolicyProto still the same
        assertEquals(ZenModeEventLogger.ZenStateChangedEvent.DND_TURNED_OFF.getId(),
                mZenModeEventLogger.getEventId(1));
        assertEquals(ZEN_MODE_IMPORTANT_INTERRUPTIONS, mZenModeEventLogger.getPrevZenMode(1));
        assertEquals(ZEN_MODE_OFF, mZenModeEventLogger.getNewZenMode(1));
        assertEquals(DNDProtoEnums.MANUAL_RULE, mZenModeEventLogger.getChangedRuleType(1));
        assertEquals(0, mZenModeEventLogger.getNumRulesActive(1));
        assertFalse(mZenModeEventLogger.getIsUserAction(1));
        assertEquals(CUSTOM_PKG_UID, mZenModeEventLogger.getPackageUid(1));
        assertThat(mZenModeEventLogger.getPolicyProto(1)).isNull();
        assertThat(mZenModeEventLogger.getChangeOrigin(1)).isEqualTo(ORIGIN_APP);
    }

    @Test
    public void testZenModeEventLog_automaticRules()
            throws IllegalArgumentException {
        setupZenConfig();

        // Add a new automatic zen rule that's enabled
        AutomaticZenRule zenRule = new AutomaticZenRule("name",
                null,
                new ComponentName(CUSTOM_PKG_NAME, "ScheduleConditionProvider"),
                ZenModeConfig.toScheduleConditionId(new ScheduleInfo()),
                null,
                NotificationManager.INTERRUPTION_FILTER_PRIORITY, true);
        String id = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), zenRule, ORIGIN_APP, "test", CUSTOM_PKG_UID);

        // Event 1: Mimic the rule coming on automatically by setting the Condition to STATE_TRUE
        // Note that pre-modes_ui, this event serves as a test that automatic changes to an app's
        // that look like they're coming from the system are attributed to the app, but when
        // modes_ui is true, we opt to trust the provided change origin.
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, id,
                new Condition(zenRule.getConditionId(), "", STATE_TRUE),
                ORIGIN_APP, CUSTOM_PKG_UID);

        // Event 2: "User" turns off the automatic rule (sets it to not enabled)
        zenRule.setEnabled(false);
        mZenModeHelper.updateAutomaticZenRule(UserHandle.CURRENT, id, zenRule,
                ORIGIN_USER_IN_SYSTEMUI, "", SYSTEM_UID);

        AutomaticZenRule systemRule = new AutomaticZenRule("systemRule",
                null,
                new ComponentName("android", "ScheduleConditionProvider"),
                ZenModeConfig.toScheduleConditionId(new ScheduleInfo()),
                null,
                NotificationManager.INTERRUPTION_FILTER_PRIORITY, true);
        String systemId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), systemRule,
                ORIGIN_USER_IN_SYSTEMUI, "test", SYSTEM_UID);

        // Event 3: turn on the system rule
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, systemId,
                new Condition(zenRule.getConditionId(), "", STATE_TRUE),
                ORIGIN_SYSTEM, SYSTEM_UID);

        // Event 4: "User" deletes the rule
        mZenModeHelper.removeAutomaticZenRule(UserHandle.CURRENT, systemId,
                ORIGIN_USER_IN_SYSTEMUI, "", SYSTEM_UID);
        // In total, this represents 4 events
        assertEquals(4, mZenModeEventLogger.numLoggedChanges());

        // We should see an event from the automatic rule turning on; it should have the following
        // properties:
        //   - event ID: DND_TURNED_ON
        //   - zen mode: OFF -> IMPORTANT_INTERRUPTIONS
        //   - automatic rule change
        //   - 1 rule (newly) active
        //   - automatic (is not a user action)
        //   - package UID is written to be the rule *owner* even though it "comes from system"
        //   - zen policy is the default as it's unspecified
        assertEquals(ZenModeEventLogger.ZenStateChangedEvent.DND_TURNED_ON.getId(),
                mZenModeEventLogger.getEventId(0));
        assertEquals(ZEN_MODE_OFF, mZenModeEventLogger.getPrevZenMode(0));
        assertEquals(ZEN_MODE_IMPORTANT_INTERRUPTIONS, mZenModeEventLogger.getNewZenMode(0));
        assertEquals(DNDProtoEnums.AUTOMATIC_RULE, mZenModeEventLogger.getChangedRuleType(0));
        assertEquals(1, mZenModeEventLogger.getNumRulesActive(0));
        assertFalse(mZenModeEventLogger.getIsUserAction(0));
        assertEquals(CUSTOM_PKG_UID, mZenModeEventLogger.getPackageUid(0));
        checkDndProtoMatchesDefaultZenConfig(mZenModeEventLogger.getPolicyProto(0));
        assertThat(mZenModeEventLogger.getChangeOrigin(0)).isEqualTo(ORIGIN_APP);

        // When the automatic rule is disabled, this should turn off zen mode and also count as a
        // user action. We don't care what the consolidated policy is when DND turns off.
        // When modes_ui is true, this event should look like a user action attributed to the
        // specific app.
        assertEquals(ZenModeEventLogger.ZenStateChangedEvent.DND_TURNED_OFF.getId(),
                mZenModeEventLogger.getEventId(1));
        assertEquals(ZEN_MODE_IMPORTANT_INTERRUPTIONS, mZenModeEventLogger.getPrevZenMode(1));
        assertEquals(ZEN_MODE_OFF, mZenModeEventLogger.getNewZenMode(1));
        assertEquals(DNDProtoEnums.AUTOMATIC_RULE, mZenModeEventLogger.getChangedRuleType(1));
        assertEquals(0, mZenModeEventLogger.getNumRulesActive(1));
        assertTrue(mZenModeEventLogger.getIsUserAction(1));
        assertThat(mZenModeEventLogger.getPackageUid(1)).isEqualTo(CUSTOM_PKG_UID);
        assertThat(mZenModeEventLogger.getPolicyProto(1)).isNull();
        assertThat(mZenModeEventLogger.getChangeOrigin(1)).isEqualTo(ORIGIN_USER_IN_SYSTEMUI);

        // When the system rule is enabled, this counts as an automatic action that comes from the
        // system and turns on DND
        assertEquals(ZenModeEventLogger.ZenStateChangedEvent.DND_TURNED_ON.getId(),
                mZenModeEventLogger.getEventId(2));
        assertEquals(DNDProtoEnums.AUTOMATIC_RULE, mZenModeEventLogger.getChangedRuleType(2));
        assertEquals(1, mZenModeEventLogger.getNumRulesActive(2));
        assertFalse(mZenModeEventLogger.getIsUserAction(2));
        assertEquals(SYSTEM_UID, mZenModeEventLogger.getPackageUid(2));
        assertThat(mZenModeEventLogger.getChangeOrigin(2)).isEqualTo(ORIGIN_SYSTEM);

        // When the system rule is deleted, we consider this a user action that turns DND off
        // (again)
        assertEquals(ZenModeEventLogger.ZenStateChangedEvent.DND_TURNED_OFF.getId(),
                mZenModeEventLogger.getEventId(3));
        assertEquals(DNDProtoEnums.AUTOMATIC_RULE, mZenModeEventLogger.getChangedRuleType(3));
        assertEquals(0, mZenModeEventLogger.getNumRulesActive(3));
        assertTrue(mZenModeEventLogger.getIsUserAction(3));
        assertEquals(SYSTEM_UID, mZenModeEventLogger.getPackageUid(3));
        assertThat(mZenModeEventLogger.getChangeOrigin(3)).isEqualTo(ORIGIN_USER_IN_SYSTEMUI);
    }

    @Test
    public void testZenModeEventLog_automaticRuleActivatedFromAppByAppAndUser()
            throws IllegalArgumentException {
        setupZenConfig();

        // Ann app adds an automatic zen rule
        AutomaticZenRule zenRule = new AutomaticZenRule("name",
                null,
                new ComponentName(CUSTOM_PKG_NAME, "ScheduleConditionProvider"),
                ZenModeConfig.toScheduleConditionId(new ScheduleInfo()),
                null,
                NotificationManager.INTERRUPTION_FILTER_PRIORITY, true);
        String id = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), zenRule, ORIGIN_APP, "test", CUSTOM_PKG_UID);

        // Event 1: Mimic the rule coming on manually when the user turns it on in the app
        // ("Turn on bedtime now" because user goes to bed earlier).
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, id,
                new Condition(zenRule.getConditionId(), "", STATE_TRUE, SOURCE_USER_ACTION),
                ORIGIN_USER_IN_APP, CUSTOM_PKG_UID);

        // Event 2: App deactivates the rule automatically (it's 8 AM, bedtime schedule ends)
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, id,
                new Condition(zenRule.getConditionId(), "", STATE_FALSE, SOURCE_SCHEDULE),
                ORIGIN_APP, CUSTOM_PKG_UID);

        // Event 3: App activates the rule automatically (it's now 11 PM, bedtime schedule starts)
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, id,
                new Condition(zenRule.getConditionId(), "", STATE_TRUE, SOURCE_SCHEDULE),
                ORIGIN_APP, CUSTOM_PKG_UID);

        // Event 4: User deactivates the rule manually (they get up before 8 AM on the next day)
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, id,
                new Condition(zenRule.getConditionId(), "", STATE_FALSE, SOURCE_USER_ACTION),
                ORIGIN_USER_IN_APP, CUSTOM_PKG_UID);

        // In total, this represents 4 events
        assertEquals(4, mZenModeEventLogger.numLoggedChanges());

        // Automatic rule turning on manually:
        //   - event ID: DND_TURNED_ON
        //   - 1 rule (newly) active
        //   - is a user action
        //   - package UID is the calling package
        assertEquals(ZenModeEventLogger.ZenStateChangedEvent.DND_TURNED_ON.getId(),
                mZenModeEventLogger.getEventId(0));
        assertEquals(1, mZenModeEventLogger.getNumRulesActive(0));
        assertTrue(mZenModeEventLogger.getIsUserAction(0));
        assertEquals(CUSTOM_PKG_UID, mZenModeEventLogger.getPackageUid(0));
        assertThat(mZenModeEventLogger.getChangeOrigin(0)).isEqualTo(ORIGIN_USER_IN_APP);

        // Automatic rule turned off automatically by app:
        //   - event ID: DND_TURNED_OFF
        //   - 0 rules active
        //   - is not a user action
        //   - package UID is the calling package
        assertEquals(ZenModeEventLogger.ZenStateChangedEvent.DND_TURNED_OFF.getId(),
                mZenModeEventLogger.getEventId(1));
        assertEquals(0, mZenModeEventLogger.getNumRulesActive(1));
        assertFalse(mZenModeEventLogger.getIsUserAction(1));
        assertEquals(CUSTOM_PKG_UID, mZenModeEventLogger.getPackageUid(1));
        assertThat(mZenModeEventLogger.getChangeOrigin(1)).isEqualTo(ORIGIN_APP);

        // Automatic rule turned on automatically by app:
        //   - event ID: DND_TURNED_ON
        //   - 1 rule (newly) active
        //   - is not a user action
        //   - package UID is the calling package
        assertEquals(ZenModeEventLogger.ZenStateChangedEvent.DND_TURNED_ON.getId(),
                mZenModeEventLogger.getEventId(2));
        assertEquals(DNDProtoEnums.AUTOMATIC_RULE, mZenModeEventLogger.getChangedRuleType(2));
        assertEquals(1, mZenModeEventLogger.getNumRulesActive(2));
        assertFalse(mZenModeEventLogger.getIsUserAction(2));
        assertEquals(CUSTOM_PKG_UID, mZenModeEventLogger.getPackageUid(2));
        assertThat(mZenModeEventLogger.getChangeOrigin(2)).isEqualTo(ORIGIN_APP);

        // Automatic rule turned off automatically by the user:
        //   - event ID: DND_TURNED_ON
        //   - 0 rules active
        //   - is a user action
        //   - package UID is the calling package
        assertEquals(ZenModeEventLogger.ZenStateChangedEvent.DND_TURNED_OFF.getId(),
                mZenModeEventLogger.getEventId(3));
        assertEquals(0, mZenModeEventLogger.getNumRulesActive(3));
        assertTrue(mZenModeEventLogger.getIsUserAction(3));
        assertEquals(CUSTOM_PKG_UID, mZenModeEventLogger.getPackageUid(3));
        assertThat(mZenModeEventLogger.getChangeOrigin(3)).isEqualTo(ORIGIN_USER_IN_APP);
    }

    @Test
    public void testZenModeEventLog_policyChanges()
            throws IllegalArgumentException {
        setupZenConfig();

        // First just turn zen mode on
        mZenModeHelper.setManualZenMode(UserHandle.CURRENT, ZEN_MODE_IMPORTANT_INTERRUPTIONS, null,
                ORIGIN_USER_IN_SYSTEMUI, "", null, SYSTEM_UID);

        // Now change the policy slightly; want to confirm that this'll be reflected in the logs
        ZenModeConfig newConfig = mZenModeHelper.mConfig.copy();
        mZenModeHelper.setNotificationPolicy(UserHandle.CURRENT,
                new Policy(PRIORITY_CATEGORY_ALARMS, 0, 0),
                ORIGIN_USER_IN_SYSTEMUI, SYSTEM_UID);

        // Turn zen mode off; we want to make sure policy changes do not get logged when zen mode
        // is off.
        mZenModeHelper.setManualZenMode(UserHandle.CURRENT, ZEN_MODE_OFF, null,
                ORIGIN_SYSTEM, "", null, SYSTEM_UID);

        // Change the policy again
        mZenModeHelper.setNotificationPolicy(UserHandle.CURRENT,
                new Policy(PRIORITY_CATEGORY_REPEAT_CALLERS, 0, 0),
                ORIGIN_USER_IN_SYSTEMUI, SYSTEM_UID);

        // Total events: we only expect ones for turning on, changing policy, and turning off
        assertEquals(3, mZenModeEventLogger.numLoggedChanges());

        // The first event is just turning DND on; make sure the policy is what we expect there
        // before it changes in the next stage
        assertEquals(ZenModeEventLogger.ZenStateChangedEvent.DND_TURNED_ON.getId(),
                mZenModeEventLogger.getEventId(0));
        checkDndProtoMatchesSetupZenConfig(mZenModeEventLogger.getPolicyProto(0));

        // Second message where we change the policy:
        //   - DND_POLICY_CHANGED (indicates only the policy changed and nothing else)
        //   - rule type: unknown (it's a policy change, not a rule change)
        //   - user action (because it comes from a "system" uid)
        //   - check the specific things changed above
        assertEquals(ZenModeEventLogger.ZenStateChangedEvent.DND_POLICY_CHANGED.getId(),
                mZenModeEventLogger.getEventId(1));
        assertEquals(DNDProtoEnums.UNKNOWN_RULE, mZenModeEventLogger.getChangedRuleType(1));
        assertTrue(mZenModeEventLogger.getIsUserAction(1));
        assertEquals(SYSTEM_UID, mZenModeEventLogger.getPackageUid(1));
        DNDPolicyProto dndProto = mZenModeEventLogger.getPolicyProto(1);
        assertEquals(STATE_ALLOW, dndProto.getAlarms().getNumber());
        assertEquals(STATE_DISALLOW, dndProto.getRepeatCallers().getNumber());

        // The third and final event should turn DND off
        assertEquals(ZenModeEventLogger.ZenStateChangedEvent.DND_TURNED_OFF.getId(),
                mZenModeEventLogger.getEventId(2));

        // There should be no fourth event for changing the policy the second time.
    }

    @Test
    public void testZenModeEventLog_ruleCounts() throws IllegalArgumentException {
        setupZenConfig();

        AutomaticZenRule zenRule = new AutomaticZenRule("name",
                null,
                new ComponentName("android", "ScheduleConditionProvider"),
                ZenModeConfig.toScheduleConditionId(new ScheduleInfo()),
                null,
                NotificationManager.INTERRUPTION_FILTER_PRIORITY, true);
        String id = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), zenRule, ORIGIN_SYSTEM, "test", SYSTEM_UID);

        // Rule 2, same as rule 1
        AutomaticZenRule zenRule2 = new AutomaticZenRule("name2",
                null,
                new ComponentName("android", "ScheduleConditionProvider"),
                ZenModeConfig.toScheduleConditionId(new ScheduleInfo()),
                null,
                NotificationManager.INTERRUPTION_FILTER_PRIORITY, true);
        String id2 = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), zenRule2, ORIGIN_SYSTEM, "test", SYSTEM_UID);

        // Rule 3, has stricter settings than the default settings
        ZenModeConfig ruleConfig = mZenModeHelper.mConfig.copy();
        ruleConfig.applyNotificationPolicy(new Policy(0, 0, 0));
        AutomaticZenRule zenRule3 = new AutomaticZenRule("name3",
                null,
                new ComponentName("android", "ScheduleConditionProvider"),
                ZenModeConfig.toScheduleConditionId(new ScheduleInfo()),
                ruleConfig.getZenPolicy(),
                NotificationManager.INTERRUPTION_FILTER_PRIORITY, true);
        String id3 = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), zenRule3, ORIGIN_SYSTEM, "test", SYSTEM_UID);

        // First: turn on rule 1
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, id,
                new Condition(zenRule.getConditionId(), "", STATE_TRUE), ORIGIN_SYSTEM, SYSTEM_UID);

        // Second: turn on rule 2
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, id2,
                new Condition(zenRule2.getConditionId(), "", STATE_TRUE), ORIGIN_SYSTEM,
                SYSTEM_UID);

        // Third: turn on rule 3
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, id3,
                new Condition(zenRule3.getConditionId(), "", STATE_TRUE), ORIGIN_SYSTEM,
                SYSTEM_UID);

        // Fourth: Turn *off* rule 2
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, id2,
                new Condition(zenRule2.getConditionId(), "", STATE_FALSE), ORIGIN_SYSTEM,
                SYSTEM_UID);

        // This should result in a total of four events
        assertEquals(4, mZenModeEventLogger.numLoggedChanges());

        // Event 1: rule 1 turns on. We expect this to turn on DND (zen mode) overall, so that's
        // what the event should reflect. At this time, the policy is the default.
        assertEquals(ZenModeEventLogger.ZenStateChangedEvent.DND_TURNED_ON.getId(),
                mZenModeEventLogger.getEventId(0));
        assertEquals(ZEN_MODE_OFF, mZenModeEventLogger.getPrevZenMode(0));
        assertEquals(ZEN_MODE_IMPORTANT_INTERRUPTIONS, mZenModeEventLogger.getNewZenMode(0));
        assertEquals(1, mZenModeEventLogger.getNumRulesActive(0));
        assertFalse(mZenModeEventLogger.getIsUserAction(0));
        assertEquals(SYSTEM_UID, mZenModeEventLogger.getPackageUid(0));
        checkDndProtoMatchesDefaultZenConfig(mZenModeEventLogger.getPolicyProto(0));

        // Event 2: rule 2 turns on. This should not change anything about the policy, so the only
        // change is that there are more rules active now.
        assertEquals(ZenModeEventLogger.ZenStateChangedEvent.DND_ACTIVE_RULES_CHANGED.getId(),
                mZenModeEventLogger.getEventId(1));
        assertEquals(2, mZenModeEventLogger.getNumRulesActive(1));
        assertFalse(mZenModeEventLogger.getIsUserAction(1));
        assertEquals(SYSTEM_UID, mZenModeEventLogger.getPackageUid(1));
        checkDndProtoMatchesDefaultZenConfig(mZenModeEventLogger.getPolicyProto(1));

        // Event 3: rule 3 turns on. This should trigger a policy change, and be classified as such,
        // but meanwhile also change the number of active rules.
        // Rule 3 is also set up to be a "system"-owned rule, so the caller UID should remain system
        assertEquals(ZenModeEventLogger.ZenStateChangedEvent.DND_POLICY_CHANGED.getId(),
                mZenModeEventLogger.getEventId(2));
        assertEquals(3, mZenModeEventLogger.getNumRulesActive(2));
        assertFalse(mZenModeEventLogger.getIsUserAction(2));
        assertEquals(SYSTEM_UID, mZenModeEventLogger.getPackageUid(2));
        DNDPolicyProto dndProto = mZenModeEventLogger.getPolicyProto(2);
        assertEquals(STATE_DISALLOW, dndProto.getReminders().getNumber());
        assertEquals(STATE_DISALLOW, dndProto.getCalls().getNumber());
        assertEquals(STATE_DISALLOW, dndProto.getMessages().getNumber());

        // Event 4: rule 2 turns off. Because rule 3 is still on and stricter than rule 1 (also
        // still on), there should be no policy change as a result of rule 2 going away. Therefore
        // this event should again only be an active rule change.
        assertEquals(ZenModeEventLogger.ZenStateChangedEvent.DND_ACTIVE_RULES_CHANGED.getId(),
                mZenModeEventLogger.getEventId(3));
        assertEquals(2, mZenModeEventLogger.getNumRulesActive(3));
        assertFalse(mZenModeEventLogger.getIsUserAction(3));
    }

    @Test
    public void testZenModeEventLog_noLogWithNoConfigChange() throws IllegalArgumentException {
        // If evaluateZenMode is called independently of a config change, don't log.
        setupZenConfig();

        // Artificially turn zen mode "on". Re-evaluating zen mode should cause it to turn back off
        // given that we don't have any zen rules active.
        mZenModeHelper.mZenMode = ZEN_MODE_IMPORTANT_INTERRUPTIONS;
        mZenModeHelper.evaluateZenModeLocked(ORIGIN_UNKNOWN, "test", true);

        // Check that the change actually took: zen mode should be off now
        assertEquals(ZEN_MODE_OFF, mZenModeHelper.mZenMode);

        // but still, nothing should've been logged
        assertEquals(0, mZenModeEventLogger.numLoggedChanges());
    }

    @Test
    public void testZenModeEventLog_reassignUid()
            throws IllegalArgumentException {
        // Test that, only in specific cases, we reassign the calling UID to one associated with
        // the automatic rule owner.
        setupZenConfig();

        // Explicitly set up all rules with the same policy as the manual rule so there will be
        // no policy changes in this test case.
        ZenPolicy manualRulePolicy = mZenModeHelper.mConfig.getZenPolicy();

        // Rule 1, owned by a package
        AutomaticZenRule zenRule = new AutomaticZenRule("name",
                null,
                new ComponentName(CUSTOM_PKG_NAME, "ScheduleConditionProvider"),
                ZenModeConfig.toScheduleConditionId(new ScheduleInfo()),
                manualRulePolicy,
                NotificationManager.INTERRUPTION_FILTER_PRIORITY, true);
        String id = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), zenRule, ORIGIN_APP, "test", SYSTEM_UID);

        // Rule 2, same as rule 1 but owned by the system
        AutomaticZenRule zenRule2 = new AutomaticZenRule("name2",
                null,
                new ComponentName("android", "ScheduleConditionProvider"),
                ZenModeConfig.toScheduleConditionId(new ScheduleInfo()),
                manualRulePolicy,
                NotificationManager.INTERRUPTION_FILTER_PRIORITY, true);
        String id2 = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), zenRule2, ORIGIN_USER_IN_SYSTEMUI, "test", SYSTEM_UID);

        // Turn on rule 1; call looks like it's from the system. Because setting a condition is
        // typically an automatic (non-user-initiated) action, expect the calling UID to be
        // re-evaluated to the one associated with CUSTOM_PKG_NAME.
        // When modes_ui is true: we expect the change origin to be the source of truth.
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, id,
                new Condition(zenRule.getConditionId(), "", STATE_TRUE),
                ORIGIN_APP, SYSTEM_UID);

        // Second: turn on rule 2. This is a system-owned rule and the UID should not be modified
        // (nor even looked up; the mock PackageManager won't handle "android" as input).
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, id2,
                new Condition(zenRule2.getConditionId(), "", STATE_TRUE), ORIGIN_SYSTEM,
                SYSTEM_UID);

        // Disable rule 1. Because this looks like a user action, the UID should not be modified
        // from the system-provided one unless modes_ui is true.
        zenRule.setEnabled(false);
        mZenModeHelper.updateAutomaticZenRule(UserHandle.CURRENT, id, zenRule,
                ORIGIN_USER_IN_SYSTEMUI, "", SYSTEM_UID);

        // Add a manual rule. Any manual rule changes should not get calling uids reassigned.
        mZenModeHelper.setManualZenMode(UserHandle.CURRENT, ZEN_MODE_IMPORTANT_INTERRUPTIONS, null,
                ORIGIN_APP, "", null, CUSTOM_PKG_UID);

        // Change rule 2's condition, but from some other UID. Since it doesn't look like it's from
        // the system, we keep the UID info.
        // Note that this probably shouldn't be able to occur in real scenarios.
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, id2,
                new Condition(zenRule2.getConditionId(), "", STATE_FALSE), ORIGIN_APP, 12345);

        // That was 5 events total
        assertEquals(5, mZenModeEventLogger.numLoggedChanges());

        // The first event (activating rule 1) should be of type "zen mode turns on", automatic,
        // have a package UID of CUSTOM_PKG_UID
        assertEquals(ZenModeEventLogger.ZenStateChangedEvent.DND_TURNED_ON.getId(),
                mZenModeEventLogger.getEventId(0));
        assertEquals(DNDProtoEnums.AUTOMATIC_RULE, mZenModeEventLogger.getChangedRuleType(0));
        assertFalse(mZenModeEventLogger.getIsUserAction(0));
        assertEquals(CUSTOM_PKG_UID, mZenModeEventLogger.getPackageUid(0));

        // The second event (activating rule 2) should have similar other properties but the UID
        // should be system.
        assertEquals(ZenModeEventLogger.ZenStateChangedEvent.DND_ACTIVE_RULES_CHANGED.getId(),
                mZenModeEventLogger.getEventId(1));
        assertEquals(DNDProtoEnums.AUTOMATIC_RULE, mZenModeEventLogger.getChangedRuleType(1));
        assertFalse(mZenModeEventLogger.getIsUserAction(1));
        assertEquals(SYSTEM_UID, mZenModeEventLogger.getPackageUid(1));

        // Third event: disable rule 1. This looks like a user action so UID should be left alone.
        // When modes_ui is true, we assign log this user action with the app that owns the rule.
        assertEquals(ZenModeEventLogger.ZenStateChangedEvent.DND_ACTIVE_RULES_CHANGED.getId(),
                mZenModeEventLogger.getEventId(2));
        assertEquals(DNDProtoEnums.AUTOMATIC_RULE, mZenModeEventLogger.getChangedRuleType(2));
        assertTrue(mZenModeEventLogger.getIsUserAction(2));
        assertThat(mZenModeEventLogger.getPackageUid(2)).isEqualTo(CUSTOM_PKG_UID);

        // Fourth event: turns on manual mode. Doesn't change effective policy so this is just a
        // change in active rules. Confirm that the package UID is left unchanged.
        // Because it's a manual mode change not from the system, isn't considered a user action.
        assertEquals(ZenModeEventLogger.ZenStateChangedEvent.DND_ACTIVE_RULES_CHANGED.getId(),
                mZenModeEventLogger.getEventId(3));
        assertEquals(DNDProtoEnums.MANUAL_RULE, mZenModeEventLogger.getChangedRuleType(3));
        assertFalse(mZenModeEventLogger.getIsUserAction(3));
        assertEquals(CUSTOM_PKG_UID, mZenModeEventLogger.getPackageUid(3));

        // Fourth event: changed condition on rule 2 (turning it off via condition).
        // This comes from a random different UID so we expect that to remain untouched.
        assertEquals(ZenModeEventLogger.ZenStateChangedEvent.DND_ACTIVE_RULES_CHANGED.getId(),
                mZenModeEventLogger.getEventId(4));
        assertEquals(DNDProtoEnums.AUTOMATIC_RULE, mZenModeEventLogger.getChangedRuleType(4));
        assertFalse(mZenModeEventLogger.getIsUserAction(4));
        assertEquals(12345, mZenModeEventLogger.getPackageUid(4));
    }

    @Test
    public void testZenModeEventLog_channelsBypassingChanges() {
        // Verify that the right thing happens when the canBypassDnd value changes.
        setupZenConfig();

        // Turn on zen mode with a manual rule with an enabler set. This should *not* count
        // as a user action, and *should* get its UID reassigned.
        mZenModeHelper.setManualZenMode(UserHandle.CURRENT, ZEN_MODE_IMPORTANT_INTERRUPTIONS, null,
                ORIGIN_SYSTEM, "", CUSTOM_PKG_NAME, SYSTEM_UID);
        assertEquals(1, mZenModeEventLogger.numLoggedChanges());

        // Now change apps bypassing to true
        ZenModeConfig newConfig = mZenModeHelper.mConfig.copy();
        newConfig.hasPriorityChannels = true;
        mZenModeHelper.setNotificationPolicy(UserHandle.CURRENT, newConfig.toNotificationPolicy(),
                ORIGIN_SYSTEM, SYSTEM_UID);
        assertEquals(2, mZenModeEventLogger.numLoggedChanges());

        // and then back to false, all without changing anything else
        newConfig.hasPriorityChannels = false;
        mZenModeHelper.setNotificationPolicy(UserHandle.CURRENT, newConfig.toNotificationPolicy(),
                ORIGIN_SYSTEM, SYSTEM_UID);
        assertEquals(3, mZenModeEventLogger.numLoggedChanges());

        // Turn off manual mode, call from a package: don't reset UID even though enabler is set
        mZenModeHelper.setManualZenMode(UserHandle.CURRENT, ZEN_MODE_OFF, null, ORIGIN_APP, "",
                CUSTOM_PKG_NAME, 12345);
        assertEquals(4, mZenModeEventLogger.numLoggedChanges());

        // And likewise when turning it back on again
        mZenModeHelper.setManualZenMode(UserHandle.CURRENT, ZEN_MODE_IMPORTANT_INTERRUPTIONS, null,
                ORIGIN_APP, "", CUSTOM_PKG_NAME, 12345);

        // These are 5 events in total.
        assertEquals(5, mZenModeEventLogger.numLoggedChanges());

        // First event: turns on, UID reassigned for manual mode
        assertEquals(ZenModeEventLogger.ZenStateChangedEvent.DND_TURNED_ON.getId(),
                mZenModeEventLogger.getEventId(0));
        assertFalse(mZenModeEventLogger.getIsUserAction(0));
        assertEquals(CUSTOM_PKG_UID, mZenModeEventLogger.getPackageUid(0));

        // Second event should be a policy-only change with are channels bypassing = true
        assertEquals(ZenModeEventLogger.ZenStateChangedEvent.DND_POLICY_CHANGED.getId(),
                mZenModeEventLogger.getEventId(1));
        assertTrue(mZenModeEventLogger.getAreChannelsBypassing(1));

        // Third event also a policy-only change but with channels bypassing now false
        assertEquals(ZenModeEventLogger.ZenStateChangedEvent.DND_POLICY_CHANGED.getId(),
                mZenModeEventLogger.getEventId(2));
        assertFalse(mZenModeEventLogger.getAreChannelsBypassing(2));

        // Fourth event: should turn DND off, not have UID reassigned
        assertEquals(ZenModeEventLogger.ZenStateChangedEvent.DND_TURNED_OFF.getId(),
                mZenModeEventLogger.getEventId(3));
        assertFalse(mZenModeEventLogger.getIsUserAction(3));
        assertEquals(12345, mZenModeEventLogger.getPackageUid(3));

        // Fifth event: turn DND back on, not have UID reassigned
        assertEquals(ZenModeEventLogger.ZenStateChangedEvent.DND_TURNED_ON.getId(),
                mZenModeEventLogger.getEventId(4));
        assertFalse(mZenModeEventLogger.getIsUserAction(4));
        assertEquals(12345, mZenModeEventLogger.getPackageUid(4));
    }

    @Test
    public void testZenModeEventLog_policyAllowChannels() {
        // Ensure that any change in allow_channels gets logged, even when there are no other
        // changes.
        // Default zen config has allow channels = priority (aka on)
        setupZenConfig();

        // First just turn zen mode on
        mZenModeHelper.setManualZenMode(UserHandle.CURRENT, ZEN_MODE_IMPORTANT_INTERRUPTIONS, null,
                ORIGIN_SYSTEM, "", null, SYSTEM_UID);

        // Now change only the channels part of the policy; want to confirm that this'll be
        // reflected in the logs
        ZenModeConfig newConfig = mZenModeHelper.mConfig.copy();
        Policy oldPolicy = newConfig.toNotificationPolicy();
        Policy newPolicy = new Policy(oldPolicy.priorityCategories, oldPolicy.priorityCallSenders,
                oldPolicy.priorityMessageSenders, oldPolicy.suppressedVisualEffects,
                STATE_PRIORITY_CHANNELS_BLOCKED,
                oldPolicy.priorityConversationSenders);
        mZenModeHelper.setNotificationPolicy(UserHandle.CURRENT, newPolicy, ORIGIN_SYSTEM,
                SYSTEM_UID);

        // Total events: one for turning on, one for changing policy
        assertThat(mZenModeEventLogger.numLoggedChanges()).isEqualTo(2);

        // The first event is just turning DND on; make sure the policy is what we expect there
        // before it changes in the next stage
        assertThat(mZenModeEventLogger.getEventId(0))
                .isEqualTo(ZenModeEventLogger.ZenStateChangedEvent.DND_TURNED_ON.getId());
        DNDPolicyProto origDndProto = mZenModeEventLogger.getPolicyProto(0);
        checkDndProtoMatchesSetupZenConfig(origDndProto);
        assertThat(origDndProto.getAllowChannels().getNumber())
                .isEqualTo(DNDProtoEnums.CHANNEL_POLICY_PRIORITY);

        // Second message where we change the policy:
        //   - DND_POLICY_CHANGED (indicates only the policy changed and nothing else)
        //   - rule type: unknown (it's a policy change, not a rule change)
        //   - change is in allow channels, and final policy
        assertThat(mZenModeEventLogger.getEventId(1))
                .isEqualTo(ZenModeEventLogger.ZenStateChangedEvent.DND_POLICY_CHANGED.getId());
        assertThat(mZenModeEventLogger.getChangedRuleType(1))
                .isEqualTo(DNDProtoEnums.UNKNOWN_RULE);
        DNDPolicyProto dndProto = mZenModeEventLogger.getPolicyProto(1);
        assertThat(dndProto.getAllowChannels().getNumber())
                .isEqualTo(DNDProtoEnums.CHANNEL_POLICY_NONE);
    }

    @Test
    public void testZenModeEventLog_ruleWithInterruptionFilterAll_notLoggedAsDndChange() {
        setupZenConfig();

        // An app adds an automatic zen rule
        AutomaticZenRule zenRule = new AutomaticZenRule("name",
                null,
                new ComponentName(CUSTOM_PKG_NAME, "cls"),
                Uri.parse("condition"),
                null,
                NotificationManager.INTERRUPTION_FILTER_ALL, true);
        String id = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), zenRule, ORIGIN_APP, "test", CUSTOM_PKG_UID);

        // Event 1: App activates the rule automatically.
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, id,
                new Condition(zenRule.getConditionId(), "", STATE_TRUE, SOURCE_SCHEDULE),
                ORIGIN_APP, CUSTOM_PKG_UID);

        // Event 2: App deactivates the rule automatically.
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, id,
                new Condition(zenRule.getConditionId(), "", STATE_FALSE, SOURCE_SCHEDULE),
                ORIGIN_APP, CUSTOM_PKG_UID);

        // In total, this represents 2 events.
        assertEquals(2, mZenModeEventLogger.numLoggedChanges());

        // However, they are not DND_TURNED_ON/_OFF (no notification filtering is taking place).
        // Also, no consolidated ZenPolicy is logged (because of the same reason).
        assertThat(mZenModeEventLogger.getEventId(0)).isEqualTo(
                ZenModeEventLogger.ZenStateChangedEvent.DND_ACTIVE_RULES_CHANGED.getId());
        assertThat(mZenModeEventLogger.getNumRulesActive(0)).isEqualTo(1);
        assertThat(mZenModeEventLogger.getPolicyProto(0)).isNull();

        assertThat(mZenModeEventLogger.getEventId(1)).isEqualTo(
                ZenModeEventLogger.ZenStateChangedEvent.DND_ACTIVE_RULES_CHANGED.getId());
        assertThat(mZenModeEventLogger.getNumRulesActive(1)).isEqualTo(0);
        assertThat(mZenModeEventLogger.getPolicyProto(1)).isNull();
    }

    @Test
    public void testZenModeEventLog_activeRuleTypes() {
        setupZenConfig();

        // Create bedtime rule
        // This one has INTERRUPTION_FILTER_ALL to make sure active rules still count when zen mode
        // (in the notification filtering sense) is not on
        AutomaticZenRule bedtime = new AutomaticZenRule.Builder("Bedtime Mode (TM)", CONDITION_ID)
                .setInterruptionFilter(INTERRUPTION_FILTER_ALL)
                .setType(TYPE_BEDTIME)
                .build();
        String bedtimeRuleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, mPkg, bedtime,
                ORIGIN_APP, "reason", CUSTOM_PKG_UID);

        // Create immersive rule
        AutomaticZenRule immersive = new AutomaticZenRule.Builder("Immersed", CONDITION_ID)
                .setType(TYPE_IMMERSIVE)
                .setZenPolicy(mZenModeHelper.mConfig.getZenPolicy()) // same as the manual rule
                .build();
        String immersiveId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, mPkg, immersive,
                ORIGIN_APP, "reason", CUSTOM_PKG_UID);

        // Event 1: Activate bedtime rule. This doesn't turn on notification filtering
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, bedtimeRuleId,
                new Condition(bedtime.getConditionId(), "", STATE_TRUE, SOURCE_SCHEDULE),
                ORIGIN_APP, CUSTOM_PKG_UID);

        // Event 2: turn on manual zen mode. Manual rule will have ACTIVE_RULE_TYPE_MANUAL
        mZenModeHelper.setManualZenMode(UserHandle.CURRENT, ZEN_MODE_IMPORTANT_INTERRUPTIONS, null,
                ORIGIN_SYSTEM, "", null, SYSTEM_UID);

        // Event 3: Turn immersive on
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, immersiveId,
                new Condition(immersive.getConditionId(), "", STATE_TRUE, SOURCE_SCHEDULE),
                ORIGIN_APP, CUSTOM_PKG_UID);

        // Event 4: Turn off bedtime mode, leaving just manual + immersive
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, bedtimeRuleId,
                new Condition(bedtime.getConditionId(), "", STATE_FALSE, SOURCE_SCHEDULE),
                ORIGIN_APP, CUSTOM_PKG_UID);

        // Total of 4 events
        assertEquals(4, mZenModeEventLogger.numLoggedChanges());

        // First event: active rules changed; active rules: 1; type is ACTIVE_RULE_TYPE_MANUAL
        assertThat(mZenModeEventLogger.getEventId(0)).isEqualTo(
                ZenModeEventLogger.ZenStateChangedEvent.DND_ACTIVE_RULES_CHANGED.getId());
        assertThat(mZenModeEventLogger.getChangedRuleType(0)).isEqualTo(
                DNDProtoEnums.AUTOMATIC_RULE);
        assertThat(mZenModeEventLogger.getNumRulesActive(0)).isEqualTo(1);
        int[] ruleTypes0 = mZenModeEventLogger.getActiveRuleTypes(0);
        assertThat(ruleTypes0.length).isEqualTo(1);
        assertThat(ruleTypes0[0]).isEqualTo(TYPE_BEDTIME);

        // Second event: active rules: 2; types are TYPE_MANUAL and TYPE_BEDTIME
        assertThat(mZenModeEventLogger.getEventId(1)).isEqualTo(
                ZenModeEventLogger.ZenStateChangedEvent.DND_TURNED_ON.getId());
        assertThat(mZenModeEventLogger.getChangedRuleType(1)).isEqualTo(
                DNDProtoEnums.MANUAL_RULE);
        assertThat(mZenModeEventLogger.getNumRulesActive(1)).isEqualTo(2);
        int[] ruleTypes1 = mZenModeEventLogger.getActiveRuleTypes(1);
        assertThat(ruleTypes1.length).isEqualTo(2);
        assertThat(ruleTypes1[0]).isEqualTo(TYPE_BEDTIME);
        assertThat(ruleTypes1[1]).isEqualTo(ACTIVE_RULE_TYPE_MANUAL);

        // Third event: active rules: 3
        assertThat(mZenModeEventLogger.getEventId(2)).isEqualTo(
                ZenModeEventLogger.ZenStateChangedEvent.DND_ACTIVE_RULES_CHANGED.getId());
        assertThat(mZenModeEventLogger.getChangedRuleType(2)).isEqualTo(
                DNDProtoEnums.AUTOMATIC_RULE);
        int[] ruleTypes2 = mZenModeEventLogger.getActiveRuleTypes(2);
        assertThat(ruleTypes2.length).isEqualTo(3);
        assertThat(ruleTypes2[0]).isEqualTo(TYPE_BEDTIME);
        assertThat(ruleTypes2[1]).isEqualTo(TYPE_IMMERSIVE);
        assertThat(ruleTypes2[2]).isEqualTo(ACTIVE_RULE_TYPE_MANUAL);

        // Fourth event: active rules 2, types are TYPE_MANUAL and TYPE_IMMERSIVE
        assertThat(mZenModeEventLogger.getEventId(3)).isEqualTo(
                ZenModeEventLogger.ZenStateChangedEvent.DND_ACTIVE_RULES_CHANGED.getId());
        assertThat(mZenModeEventLogger.getChangedRuleType(3)).isEqualTo(
                DNDProtoEnums.AUTOMATIC_RULE);
        int[] ruleTypes3 = mZenModeEventLogger.getActiveRuleTypes(3);
        assertThat(ruleTypes3.length).isEqualTo(2);
        assertThat(ruleTypes3[0]).isEqualTo(TYPE_IMMERSIVE);
        assertThat(ruleTypes3[1]).isEqualTo(ACTIVE_RULE_TYPE_MANUAL);
    }

    @Test
    public void testUpdateConsolidatedPolicy_defaultRulesOnly_takesDefault() {
        setupZenConfig();

        // When there's one automatic rule active and it doesn't specify a policy, test that the
        // resulting consolidated policy is one that matches the default *device* settings.
        AutomaticZenRule zenRule = new AutomaticZenRule("name",
                null,
                new ComponentName(CUSTOM_PKG_NAME, "ScheduleConditionProvider"),
                ZenModeConfig.toScheduleConditionId(new ScheduleInfo()),
                null,  // null policy
                NotificationManager.INTERRUPTION_FILTER_PRIORITY, true);
        String id = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), zenRule, ORIGIN_SYSTEM, "test", SYSTEM_UID);

        // enable the rule
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, id,
                new Condition(zenRule.getConditionId(), "", STATE_TRUE),
                ORIGIN_SYSTEM, SYSTEM_UID);

        // inspect the consolidated policy, which should match the device default settings.
        assertThat(ZenAdapters.notificationPolicyToZenPolicy(mZenModeHelper.mConsolidatedPolicy))
                .isEqualTo(mZenModeHelper.getDefaultZenPolicy());

        if (nmContextualDisplayLaunch()) {
            assertThat(mZenModeHelper.mActiveModeIds).containsExactly(id);
        }
    }

    @Test
    public void testUpdateConsolidatedPolicy_customPolicyOnly_fillInWithDefault() {
        setupZenConfig();

        // when there's only one automatic rule active and it has a custom policy, make sure that's
        // what the consolidated policy reflects whether or not it's stricter than what the default
        // would specify.
        ZenPolicy customPolicy = new ZenPolicy.Builder()
                .allowSystem(true)  // more lenient than default
                .allowRepeatCallers(false)  // more restrictive than default
                .allowCalls(ZenPolicy.PEOPLE_TYPE_NONE)  // more restrictive than default
                .showFullScreenIntent(true)  // more lenient
                .showBadges(false)  // more restrictive
                .build();

        AutomaticZenRule zenRule = new AutomaticZenRule("name",
                null,
                new ComponentName(CUSTOM_PKG_NAME, "ScheduleConditionProvider"),
                ZenModeConfig.toScheduleConditionId(new ScheduleInfo()),
                customPolicy,
                NotificationManager.INTERRUPTION_FILTER_PRIORITY, true);
        String id = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), zenRule, ORIGIN_SYSTEM, "test", SYSTEM_UID);

        // enable the rule; this will update the consolidated policy
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, id,
                new Condition(zenRule.getConditionId(), "", STATE_TRUE), ORIGIN_SYSTEM, SYSTEM_UID);

        // since this is the only active rule, the consolidated policy should match the custom
        // policy for every field specified, and take default values (from either device default
        // policy or manual rule) for unspecified things
        assertThat(mZenModeHelper.mConsolidatedPolicy.allowAlarms()).isTrue(); // default
        assertThat(mZenModeHelper.mConsolidatedPolicy.allowMedia()).isTrue(); // default
        assertThat(mZenModeHelper.mConsolidatedPolicy.allowSystem()).isTrue();  // custom
        assertThat(mZenModeHelper.mConsolidatedPolicy.allowReminders()).isFalse(); // default
        assertThat(mZenModeHelper.mConsolidatedPolicy.allowCalls()).isFalse();  // custom
        assertThat(mZenModeHelper.mConsolidatedPolicy.allowMessages()).isTrue(); // default
        assertThat(mZenModeHelper.mConsolidatedPolicy.allowRepeatCallers()).isFalse();  // custom
        assertThat(mZenModeHelper.mConsolidatedPolicy.showBadges()).isFalse();  // custom
        assertThat(mZenModeHelper.mConsolidatedPolicy.showFullScreenIntents()).isTrue();  // custom

        if (nmContextualDisplayLaunch()) {
            assertThat(mZenModeHelper.mActiveModeIds).containsExactly(id);
        }
    }

    @Test
    public void testUpdateConsolidatedPolicy_defaultAndCustomActive_mergesWithDefault() {
        setupZenConfig();

        // when there are two rules active, one inheriting the default policy and one setting its
        // own custom policy, they should be merged to form the most restrictive combination.

        // rule 1: no custom policy
        AutomaticZenRule zenRule = new AutomaticZenRule("name",
                null,
                new ComponentName(CUSTOM_PKG_NAME, "ScheduleConditionProvider"),
                ZenModeConfig.toScheduleConditionId(new ScheduleInfo()),
                null,
                NotificationManager.INTERRUPTION_FILTER_PRIORITY, true);
        String id = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), zenRule, ORIGIN_SYSTEM, "test", SYSTEM_UID);

        // enable rule 1
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, id,
                new Condition(zenRule.getConditionId(), "", STATE_TRUE), ORIGIN_SYSTEM, SYSTEM_UID);

        // custom policy for rule 2
        ZenPolicy customPolicy = new ZenPolicy.Builder()
                .allowAlarms(false) // more restrictive than default
                .allowSystem(true)  // more lenient than default
                .allowRepeatCallers(false)  // more restrictive than default
                .allowCalls(ZenPolicy.PEOPLE_TYPE_NONE)  // more restrictive than default
                .showBadges(false)  // more restrictive
                .showPeeking(true)  // more lenient
                .build();

        AutomaticZenRule zenRule2 = new AutomaticZenRule("name2",
                null,
                new ComponentName(CUSTOM_PKG_NAME, "ScheduleConditionProvider"),
                ZenModeConfig.toScheduleConditionId(new ScheduleInfo()),
                customPolicy,
                NotificationManager.INTERRUPTION_FILTER_PRIORITY, true);
        String id2 = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), zenRule2, ORIGIN_SYSTEM, "test", SYSTEM_UID);

        // enable rule 2; this will update the consolidated policy
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, id2,
                new Condition(zenRule2.getConditionId(), "", STATE_TRUE), ORIGIN_SYSTEM,
                SYSTEM_UID);

        // now both rules should be on, and the consolidated policy should reflect the most
        // restrictive option of each of the two
        assertThat(mZenModeHelper.mConsolidatedPolicy.allowAlarms()).isFalse();  // custom stricter
        assertThat(mZenModeHelper.mConsolidatedPolicy.allowMedia()).isTrue(); // default
        assertThat(mZenModeHelper.mConsolidatedPolicy.allowSystem()).isFalse();  // default stricter
        assertThat(mZenModeHelper.mConsolidatedPolicy.allowReminders()).isFalse(); // default
        assertThat(mZenModeHelper.mConsolidatedPolicy.allowCalls()).isFalse();  // custom stricter
        assertThat(mZenModeHelper.mConsolidatedPolicy.allowMessages()).isTrue(); // default
        assertThat(mZenModeHelper.mConsolidatedPolicy.allowConversations()).isTrue();  // default
        assertThat(mZenModeHelper.mConsolidatedPolicy.allowRepeatCallers())
                .isFalse();  // custom stricter
        assertThat(mZenModeHelper.mConsolidatedPolicy.showBadges()).isFalse();  // custom stricter
        assertThat(mZenModeHelper.mConsolidatedPolicy.showPeeking()).isFalse(); // default

        if (nmContextualDisplayLaunch()) {
            assertThat(mZenModeHelper.mActiveModeIds).containsExactly(id, id2);
        }
    }

    @Test
    public void testUpdateConsolidatedPolicy_allowChannels() {
        setupZenConfig();

        // one rule, custom policy, allows channels
        ZenPolicy customPolicy = new ZenPolicy.Builder()
                .allowPriorityChannels(true)
                .build();

        AutomaticZenRule zenRule = new AutomaticZenRule("name",
                null,
                new ComponentName(CUSTOM_PKG_NAME, "ScheduleConditionProvider"),
                ZenModeConfig.toScheduleConditionId(new ScheduleInfo()),
                customPolicy,
                NotificationManager.INTERRUPTION_FILTER_PRIORITY, true);
        String id = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), zenRule, ORIGIN_SYSTEM, "test", SYSTEM_UID);

        // enable the rule; this will update the consolidated policy
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, id,
                new Condition(zenRule.getConditionId(), "", STATE_TRUE), ORIGIN_SYSTEM, SYSTEM_UID);

        // confirm that channels make it through
        assertTrue(mZenModeHelper.mConsolidatedPolicy.allowPriorityChannels());

        // add new rule with policy that disallows channels
        ZenPolicy strictPolicy = new ZenPolicy.Builder()
                .allowPriorityChannels(false)
                .build();

        AutomaticZenRule zenRule2 = new AutomaticZenRule("name2",
                null,
                new ComponentName(CUSTOM_PKG_NAME, "ScheduleConditionProvider"),
                ZenModeConfig.toScheduleConditionId(new ScheduleInfo()),
                strictPolicy,
                NotificationManager.INTERRUPTION_FILTER_PRIORITY, true);
        String id2 = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), zenRule2, ORIGIN_SYSTEM, "test", SYSTEM_UID);

        // enable rule 2; this will update the consolidated policy
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, id2,
                new Condition(zenRule2.getConditionId(), "", STATE_TRUE), ORIGIN_SYSTEM,
                SYSTEM_UID);

        // rule 2 should override rule 1
        assertFalse(mZenModeHelper.mConsolidatedPolicy.allowPriorityChannels());

        if (nmContextualDisplayLaunch()) {
            assertThat(mZenModeHelper.mActiveModeIds).containsExactly(id, id2);
        }
    }

    @Test
    public void testUpdateConsolidatedPolicy_ignoresActiveRulesWithInterruptionFilterAll() {
        setupZenConfig();

        // Rules with INTERRUPTION_FILTER_ALL are skipped when calculating consolidated policy.
        // Note: rules with filter != PRIORITY should not have a custom policy. However, as of V
        // this is only validated on rule addition, but not on rule update. :/

        // Rule 1: PRIORITY, custom policy but not very strict (in fact, less strict than default).
        AutomaticZenRule zenRuleWithPriority = new AutomaticZenRule("Priority",
                null,
                new ComponentName(CUSTOM_PKG_NAME, "cls"),
                Uri.parse("priority"),
                new ZenPolicy.Builder()
                        .allowMedia(true)
                        .allowSystem(true)
                        .build(),
                NotificationManager.INTERRUPTION_FILTER_PRIORITY, true);
        String rule1Id = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), zenRuleWithPriority, ORIGIN_APP, "test", CUSTOM_PKG_UID);
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, rule1Id,
                new Condition(zenRuleWithPriority.getConditionId(), "", STATE_TRUE),
                ORIGIN_APP, CUSTOM_PKG_UID);

        // Rule 2: ALL, but somehow with a super strict ZenPolicy.
        AutomaticZenRule zenRuleWithAll = new AutomaticZenRule("All",
                null,
                new ComponentName(CUSTOM_PKG_NAME, "cls"),
                Uri.parse("priority"),
                new ZenPolicy.Builder().disallowAllSounds().build(),
                NotificationManager.INTERRUPTION_FILTER_ALL, true);
        String rule2Id = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), zenRuleWithAll, ORIGIN_APP, "test", CUSTOM_PKG_UID);
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, rule2Id,
                new Condition(zenRuleWithPriority.getConditionId(), "", STATE_TRUE),
                ORIGIN_APP, CUSTOM_PKG_UID);

        // Consolidated Policy should be default + rule1.
        assertThat(mZenModeHelper.mConsolidatedPolicy.allowAlarms()).isTrue(); // default
        assertThat(mZenModeHelper.mConsolidatedPolicy.allowMedia()).isTrue(); // priority rule
        assertThat(mZenModeHelper.mConsolidatedPolicy.allowSystem()).isTrue();  // priority rule
        assertThat(mZenModeHelper.mConsolidatedPolicy.allowReminders()).isFalse(); // default
        assertThat(mZenModeHelper.mConsolidatedPolicy.allowCalls()).isTrue();  // default
        assertThat(mZenModeHelper.mConsolidatedPolicy.allowMessages()).isTrue(); // default
        assertThat(mZenModeHelper.mConsolidatedPolicy.allowConversations()).isTrue();  // default
        assertThat(mZenModeHelper.mConsolidatedPolicy.allowRepeatCallers()).isTrue(); // default

        if (nmContextualDisplayLaunch()) {
            // only INTERRUPTION_FILTER_PRIORITY rule should be considered an "active mode"
            assertThat(mZenModeHelper.mActiveModeIds).containsExactly(rule1Id);
        }
    }

    @Test
    @EnableFlags(FLAG_NM_CONTEXTUAL_DISPLAY_LAUNCH)
    public void testActiveModeIds_includesManualMode() {
        setupZenConfig();

        // turn on manual zen mode
        mZenModeHelper.setManualZenMode(UserHandle.CURRENT, ZEN_MODE_IMPORTANT_INTERRUPTIONS, null,
                ORIGIN_USER_IN_SYSTEMUI, "", "someCaller", SYSTEM_UID);

        // manual mode should now be included in active mode IDs
        assertThat(mZenModeHelper.mActiveModeIds).containsExactly(ZenModeConfig.MANUAL_RULE_ID);

        // check that it is removed once turned off
        mZenModeHelper.setManualZenMode(UserHandle.CURRENT, Global.ZEN_MODE_OFF, null,
                ORIGIN_SYSTEM, "", null, SYSTEM_UID);
        assertThat(mZenModeHelper.mActiveModeIds).doesNotContain(ZenModeConfig.MANUAL_RULE_ID);
    }

    @Test
    @EnableFlags(FLAG_NM_CONTEXTUAL_DISPLAY_LAUNCH)
    public void testActiveModeIds_manualAndAutomatic() {
        setupZenConfig();

        // Add two automatic rules; enabled, but not active
        AutomaticZenRule zenRule = new AutomaticZenRule("name",
                null,
                new ComponentName(CUSTOM_PKG_NAME, "ScheduleConditionProvider"),
                ZenModeConfig.toScheduleConditionId(new ScheduleInfo()),
                null,
                NotificationManager.INTERRUPTION_FILTER_PRIORITY, true);
        String id = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), zenRule, ORIGIN_SYSTEM, "test", SYSTEM_UID);

        AutomaticZenRule zenRule2 = new AutomaticZenRule("name2",
                null,
                new ComponentName(CUSTOM_PKG_NAME, "ScheduleConditionProvider"),
                ZenModeConfig.toScheduleConditionId(new ScheduleInfo()),
                null,
                NotificationManager.INTERRUPTION_FILTER_PRIORITY, true);
        String id2 = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), zenRule2, ORIGIN_SYSTEM, "test2", SYSTEM_UID);

        // so far, no active modes
        assertThat(mZenModeHelper.mActiveModeIds).isEmpty();

        // enable only rule 2
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, id2,
                new Condition(zenRule2.getConditionId(), "", STATE_TRUE), ORIGIN_SYSTEM,
                SYSTEM_UID);
        assertThat(mZenModeHelper.mActiveModeIds).containsExactly(id2);

        // enable manual mode as well
        mZenModeHelper.setManualZenMode(UserHandle.CURRENT, ZEN_MODE_IMPORTANT_INTERRUPTIONS, null,
                ORIGIN_USER_IN_SYSTEMUI, "", "someCaller", SYSTEM_UID);
        assertThat(mZenModeHelper.mActiveModeIds).containsExactly(ZenModeConfig.MANUAL_RULE_ID,
                id2);

        // disable rule 2, enable rule 1
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, id2,
                new Condition(zenRule2.getConditionId(), "", STATE_FALSE), ORIGIN_SYSTEM,
                SYSTEM_UID);
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, id,
                new Condition(zenRule.getConditionId(), "", STATE_TRUE), ORIGIN_SYSTEM,
                SYSTEM_UID);

        assertThat(mZenModeHelper.mActiveModeIds).containsExactly(ZenModeConfig.MANUAL_RULE_ID, id);
    }

    @Test
    public void zenRuleToAutomaticZenRule_allFields() {
        when(mPackageManager.getPackagesForUid(anyInt())).thenReturn(
                new String[]{OWNER.getPackageName()});

        ZenModeConfig.ZenRule rule = new ZenModeConfig.ZenRule();
        rule.configurationActivity = CONFIG_ACTIVITY;
        rule.component = OWNER;
        rule.conditionId = CONDITION_ID;
        rule.condition = CONDITION_TRUE;
        rule.enabled = ENABLED;
        rule.creationTime = 123;
        rule.id = "id";
        rule.zenMode = INTERRUPTION_FILTER_ZR;
        rule.name = NAME;
        rule.setConditionOverride(OVERRIDE_DEACTIVATE);
        rule.pkg = OWNER.getPackageName();
        rule.zenPolicy = POLICY;

        rule.allowManualInvocation = ALLOW_MANUAL;
        rule.type = TYPE;
        rule.iconResName = ICON_RES_NAME;
        rule.triggerDescription = TRIGGER_DESC;

        mZenModeHelper.mConfig.automaticRules.put(rule.id, rule);
        AutomaticZenRule actual = mZenModeHelper.getAutomaticZenRule(UserHandle.CURRENT, rule.id,
                SYSTEM_UID);

        assertEquals(NAME, actual.getName());
        assertEquals(OWNER, actual.getOwner());
        assertEquals(CONDITION_ID, actual.getConditionId());
        assertEquals(INTERRUPTION_FILTER_AZR, actual.getInterruptionFilter());
        assertEquals(ENABLED, actual.isEnabled());
        assertEquals(POLICY, actual.getZenPolicy());
        assertEquals(CONFIG_ACTIVITY, actual.getConfigurationActivity());
        assertEquals(TYPE, actual.getType());
        assertEquals(ALLOW_MANUAL, actual.isManualInvocationAllowed());
        assertEquals(CREATION_TIME, actual.getCreationTime());
        assertEquals(OWNER.getPackageName(), actual.getPackageName());
        assertEquals(ICON_RES_ID, actual.getIconResId());
        assertEquals(TRIGGER_DESC, actual.getTriggerDescription());
    }

    @Test
    public void automaticZenRuleToZenRule_allFields() {
        when(mPackageManager.getPackagesForUid(anyInt())).thenReturn(
                new String[]{OWNER.getPackageName()});

        AutomaticZenRule azr = new AutomaticZenRule.Builder(NAME, CONDITION_ID)
                .setEnabled(true)
                .setConfigurationActivity(CONFIG_ACTIVITY)
                .setTriggerDescription(TRIGGER_DESC)
                .setCreationTime(CREATION_TIME)
                .setIconResId(ICON_RES_ID)
                .setZenPolicy(POLICY)
                .setInterruptionFilter(INTERRUPTION_FILTER_AZR)
                .setType(TYPE)
                .setOwner(OWNER)
                .setManualInvocationAllowed(ALLOW_MANUAL)
                .build();

        String ruleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                OWNER.getPackageName(), azr, ORIGIN_APP, "add", CUSTOM_PKG_UID);

        ZenModeConfig.ZenRule storedRule = mZenModeHelper.mConfig.automaticRules.get(ruleId);

        assertThat(storedRule).isNotNull();
        assertEquals(NAME, storedRule.name);
        assertEquals(OWNER, storedRule.component);
        assertEquals(CONDITION_ID, storedRule.conditionId);
        assertEquals(INTERRUPTION_FILTER_ZR, storedRule.zenMode);
        assertEquals(ENABLED, storedRule.enabled);
        assertEquals(mZenModeHelper.getDefaultZenPolicy().overwrittenWith(POLICY),
                storedRule.zenPolicy);
        assertEquals(CONFIG_ACTIVITY, storedRule.configurationActivity);
        assertEquals(TYPE, storedRule.type);
        assertEquals(ALLOW_MANUAL, storedRule.allowManualInvocation);
        assertEquals(OWNER.getPackageName(), storedRule.getPkg());
        assertEquals(ICON_RES_NAME, storedRule.iconResName);
        // Because the origin of the update is the app, we don't expect the bitmask to change.
        assertEquals(0, storedRule.userModifiedFields);
        assertEquals(TRIGGER_DESC, storedRule.triggerDescription);
    }

    @Test
    public void updateAutomaticZenRule_fromApp_updatesNameUnlessUserModified() {
        // Add a starting rule with the name OriginalName.
        AutomaticZenRule azrBase = new AutomaticZenRule.Builder("OriginalName", CONDITION_ID)
                .setInterruptionFilter(INTERRUPTION_FILTER_PRIORITY)
                .build();
        String ruleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), azrBase, ORIGIN_APP, "reason", CUSTOM_PKG_UID);
        AutomaticZenRule rule = mZenModeHelper.getAutomaticZenRule(UserHandle.CURRENT, ruleId,
                CUSTOM_PKG_UID);

        // Checks the name can be changed by the app because the user has not modified it.
        AutomaticZenRule azrUpdate = new AutomaticZenRule.Builder(rule)
                .setName("NewName")
                .build();
        mZenModeHelper.updateAutomaticZenRule(UserHandle.CURRENT, ruleId, azrUpdate, ORIGIN_APP,
                "reason", CUSTOM_PKG_UID);
        rule = mZenModeHelper.getAutomaticZenRule(UserHandle.CURRENT, ruleId, CUSTOM_PKG_UID);
        assertThat(rule.getName()).isEqualTo("NewName");

        // The user modifies some other field in the rule, which makes the rule as a whole not
        // app modifiable.
        azrUpdate = new AutomaticZenRule.Builder(rule)
                .setInterruptionFilter(INTERRUPTION_FILTER_ALARMS)
                .build();
        mZenModeHelper.updateAutomaticZenRule(UserHandle.CURRENT, ruleId, azrUpdate,
                ORIGIN_USER_IN_SYSTEMUI, "reason", SYSTEM_UID);

        // ...but the app can still modify the name, because the name itself hasn't been modified
        // by the user.
        azrUpdate = new AutomaticZenRule.Builder(rule)
                .setName("NewAppName")
                .build();
        mZenModeHelper.updateAutomaticZenRule(UserHandle.CURRENT, ruleId, azrUpdate, ORIGIN_APP,
                "reason", CUSTOM_PKG_UID);
        rule = mZenModeHelper.getAutomaticZenRule(UserHandle.CURRENT, ruleId, CUSTOM_PKG_UID);
        assertThat(rule.getName()).isEqualTo("NewAppName");

        // The user modifies the name.
        azrUpdate = new AutomaticZenRule.Builder(rule)
                .setName("UserProvidedName")
                .build();
        mZenModeHelper.updateAutomaticZenRule(UserHandle.CURRENT, ruleId, azrUpdate,
                ORIGIN_USER_IN_SYSTEMUI, "reason", SYSTEM_UID);
        rule = mZenModeHelper.getAutomaticZenRule(UserHandle.CURRENT, ruleId, CUSTOM_PKG_UID);
        assertThat(rule.getName()).isEqualTo("UserProvidedName");

        // The app is no longer able to modify the name.
        azrUpdate = new AutomaticZenRule.Builder(rule)
                .setName("NewAppName")
                .build();
        mZenModeHelper.updateAutomaticZenRule(UserHandle.CURRENT, ruleId, azrUpdate, ORIGIN_APP,
                "reason", CUSTOM_PKG_UID);
        rule = mZenModeHelper.getAutomaticZenRule(UserHandle.CURRENT, ruleId, CUSTOM_PKG_UID);
        assertThat(rule.getName()).isEqualTo("UserProvidedName");
    }

    @Test
    public void updateAutomaticZenRule_fromUser_updatesBitmaskAndValue() {
        // Adds a starting rule with empty zen policies and device effects
        AutomaticZenRule azrBase = new AutomaticZenRule.Builder(NAME, CONDITION_ID)
                .setInterruptionFilter(INTERRUPTION_FILTER_ALARMS)
                .setZenPolicy(new ZenPolicy.Builder().build())
                .setDeviceEffects(new ZenDeviceEffects.Builder().build())
                .build();
        // Adds the rule using the app, to avoid having any user modified bits set.
        String ruleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), azrBase, ORIGIN_APP, "reason", CUSTOM_PKG_UID);
        AutomaticZenRule rule = mZenModeHelper.getAutomaticZenRule(UserHandle.CURRENT, ruleId,
                CUSTOM_PKG_UID);

        // Modifies the filter, icon, zen policy, and device effects
        ZenPolicy policy = new ZenPolicy.Builder(rule.getZenPolicy())
                .allowPriorityChannels(false)
                .build();
        ZenDeviceEffects deviceEffects =
                new ZenDeviceEffects.Builder(rule.getDeviceEffects())
                        .setShouldDisplayGrayscale(true)
                        .build();
        AutomaticZenRule azrUpdate = new AutomaticZenRule.Builder(rule)
                .setInterruptionFilter(INTERRUPTION_FILTER_PRIORITY)
                .setIconResId(ICON_RES_ID)
                .setZenPolicy(policy)
                .setDeviceEffects(deviceEffects)
                .build();

        // Update the rule with the AZR from origin user.
        mZenModeHelper.updateAutomaticZenRule(UserHandle.CURRENT, ruleId, azrUpdate,
                ORIGIN_USER_IN_SYSTEMUI, "reason", SYSTEM_UID);
        rule = mZenModeHelper.getAutomaticZenRule(UserHandle.CURRENT, ruleId, CUSTOM_PKG_UID);

        // UPDATE_ORIGIN_USER should change the bitmask and change the values.
        assertThat(rule.getInterruptionFilter()).isEqualTo(INTERRUPTION_FILTER_PRIORITY);
        assertThat(rule.getIconResId()).isEqualTo(ICON_RES_ID);
        assertThat(rule.getZenPolicy().getPriorityChannelsAllowed()).isEqualTo(
                STATE_DISALLOW);

        assertThat(rule.getDeviceEffects().shouldDisplayGrayscale()).isTrue();

        ZenRule storedRule = mZenModeHelper.mConfig.automaticRules.get(ruleId);
        assertThat(storedRule.userModifiedFields).isEqualTo(
                AutomaticZenRule.FIELD_INTERRUPTION_FILTER | AutomaticZenRule.FIELD_ICON);
        assertThat(storedRule.zenPolicyUserModifiedFields)
                .isEqualTo(ZenPolicy.FIELD_ALLOW_CHANNELS);
        assertThat(storedRule.zenDeviceEffectsUserModifiedFields)
                .isEqualTo(ZenDeviceEffects.FIELD_GRAYSCALE);
    }

    @Test
    public void updateAutomaticZenRule_fromSystemUi_updatesValues() {
        // Adds a starting rule with empty zen policies and device effects
        AutomaticZenRule azrBase = new AutomaticZenRule.Builder(NAME, CONDITION_ID)
                .setInterruptionFilter(INTERRUPTION_FILTER_ALL)
                .setZenPolicy(new ZenPolicy.Builder()
                        .allowReminders(false)
                        .build())
                .setDeviceEffects(new ZenDeviceEffects.Builder()
                        .setShouldDisplayGrayscale(false)
                        .build())
                .build();
        // Adds the rule using the app, to avoid having any user modified bits set.
        String ruleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), azrBase, ORIGIN_APP, "reason", CUSTOM_PKG_UID);
        AutomaticZenRule rule = mZenModeHelper.getAutomaticZenRule(UserHandle.CURRENT, ruleId,
                CUSTOM_PKG_UID);

        // Modifies the icon, zen policy and device effects
        ZenPolicy policy = new ZenPolicy.Builder(rule.getZenPolicy())
                .allowReminders(true)
                .build();
        ZenDeviceEffects deviceEffects =
                new ZenDeviceEffects.Builder(rule.getDeviceEffects())
                        .setShouldDisplayGrayscale(true)
                        .build();
        AutomaticZenRule azrUpdate = new AutomaticZenRule.Builder(rule)
                .setInterruptionFilter(INTERRUPTION_FILTER_PRIORITY)
                .setIconResId(ICON_RES_ID)
                .setZenPolicy(policy)
                .setDeviceEffects(deviceEffects)
                .build();

        // Update the rule with the AZR from origin systemUI.
        mZenModeHelper.updateAutomaticZenRule(UserHandle.CURRENT, ruleId, azrUpdate, ORIGIN_SYSTEM,
                "reason", SYSTEM_UID);
        rule = mZenModeHelper.getAutomaticZenRule(UserHandle.CURRENT, ruleId, CUSTOM_PKG_UID);

        // UPDATE_ORIGIN_SYSTEM_OR_SYSTEMUI should change the value but NOT update the bitmask.
        assertThat(rule.getIconResId()).isEqualTo(ICON_RES_ID);
        assertThat(rule.getZenPolicy().getPriorityCategoryReminders())
                .isEqualTo(STATE_ALLOW);
        assertThat(rule.getDeviceEffects().shouldDisplayGrayscale()).isTrue();

        ZenRule storedRule = mZenModeHelper.mConfig.automaticRules.get(ruleId);
        assertThat(storedRule.userModifiedFields).isEqualTo(0);
        assertThat(storedRule.zenPolicyUserModifiedFields).isEqualTo(0);
        assertThat(storedRule.zenDeviceEffectsUserModifiedFields).isEqualTo(0);
    }

    @Test
    public void updateAutomaticZenRule_fromApp_updatesValuesIfRuleNotUserModified() {
        // Adds a starting rule with empty zen policies and device effects
        AutomaticZenRule azrBase = new AutomaticZenRule.Builder(NAME, CONDITION_ID)
                .setInterruptionFilter(INTERRUPTION_FILTER_ALL)
                .setZenPolicy(new ZenPolicy.Builder()
                        .allowReminders(false)
                        .build())
                .setDeviceEffects(new ZenDeviceEffects.Builder()
                        .setShouldDisplayGrayscale(false)
                        .build())
                .build();
        // Adds the rule using the app, to avoid having any user modified bits set.
        String ruleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), azrBase, ORIGIN_APP, "reason", CUSTOM_PKG_UID);
        AutomaticZenRule rule = mZenModeHelper.getAutomaticZenRule(UserHandle.CURRENT, ruleId,
                CUSTOM_PKG_UID);

        ZenPolicy policy = new ZenPolicy.Builder()
                .allowReminders(true)
                .build();
        ZenDeviceEffects deviceEffects = new ZenDeviceEffects.Builder()
                .setShouldDisplayGrayscale(true)
                .build();
        AutomaticZenRule azrUpdate = new AutomaticZenRule.Builder(rule)
                .setInterruptionFilter(INTERRUPTION_FILTER_ALARMS)
                .setZenPolicy(policy)
                .setDeviceEffects(deviceEffects)
                .build();

        // Since the rule is not already user modified, UPDATE_ORIGIN_APP can modify the rule.
        // The bitmask is not modified.
        mZenModeHelper.updateAutomaticZenRule(UserHandle.CURRENT, ruleId, azrUpdate, ORIGIN_APP,
                "reason", CUSTOM_PKG_UID);

        ZenRule storedRule = mZenModeHelper.mConfig.automaticRules.get(ruleId);
        assertThat(storedRule.userModifiedFields).isEqualTo(0);

        assertThat(storedRule.zenMode).isEqualTo(ZEN_MODE_ALARMS);
        assertThat(storedRule.zenPolicy.getPriorityCategoryReminders())
                .isEqualTo(STATE_ALLOW);
        assertThat(storedRule.zenDeviceEffects.shouldDisplayGrayscale()).isTrue();
        assertThat(storedRule.userModifiedFields).isEqualTo(0);
        assertThat(storedRule.zenPolicyUserModifiedFields).isEqualTo(0);
        assertThat(storedRule.zenDeviceEffectsUserModifiedFields).isEqualTo(0);

        // Creates another rule, this time from user. This will have user modified bits set.
        String ruleIdUser = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), azrBase, ORIGIN_USER_IN_SYSTEMUI, "reason", SYSTEM_UID);
        storedRule = mZenModeHelper.mConfig.automaticRules.get(ruleIdUser);
        int ruleModifiedFields = storedRule.userModifiedFields;
        int rulePolicyModifiedFields = storedRule.zenPolicyUserModifiedFields;
        int ruleDeviceEffectsModifiedFields = storedRule.zenDeviceEffectsUserModifiedFields;

        // Zen rule update coming from the app again. This cannot fully update the rule, because
        // the rule is already considered user modified.
        mZenModeHelper.updateAutomaticZenRule(UserHandle.CURRENT, ruleIdUser, azrUpdate, ORIGIN_APP,
                "reason", CUSTOM_PKG_UID);
        AutomaticZenRule ruleUser = mZenModeHelper.getAutomaticZenRule(UserHandle.CURRENT,
                ruleIdUser, CUSTOM_PKG_UID);

        // The app can only change the value if the rule is not already user modified,
        // so the rule is not changed, and neither is the bitmask.
        assertThat(ruleUser.getInterruptionFilter()).isEqualTo(INTERRUPTION_FILTER_ALL);
        assertThat(ruleUser.getZenPolicy().getPriorityCategoryReminders())
                .isEqualTo(STATE_DISALLOW);
        assertThat(ruleUser.getDeviceEffects().shouldDisplayGrayscale()).isFalse();

        storedRule = mZenModeHelper.mConfig.automaticRules.get(ruleIdUser);
        assertThat(storedRule.userModifiedFields).isEqualTo(ruleModifiedFields);
        assertThat(storedRule.zenPolicyUserModifiedFields).isEqualTo(rulePolicyModifiedFields);
        assertThat(storedRule.zenDeviceEffectsUserModifiedFields).isEqualTo(
                ruleDeviceEffectsModifiedFields);
    }

    @Test
    public void addAutomaticZenRule_updatesValues() {
        // Adds a starting rule with empty zen policies and device effects
        AutomaticZenRule azrBase = new AutomaticZenRule.Builder(NAME, CONDITION_ID)
                .setInterruptionFilter(INTERRUPTION_FILTER_ALARMS)
                .setZenPolicy(new ZenPolicy.Builder()
                        .allowReminders(true)
                        .build())
                .setDeviceEffects(new ZenDeviceEffects.Builder()
                        .setShouldDisplayGrayscale(true)
                        .build())
                .build();
        String ruleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), azrBase, ORIGIN_APP, "reason", CUSTOM_PKG_UID);
        AutomaticZenRule rule = mZenModeHelper.getAutomaticZenRule(UserHandle.CURRENT, ruleId,
                CUSTOM_PKG_UID);

        // The values are modified but the bitmask is not.
        assertThat(rule.getZenPolicy().getPriorityCategoryReminders())
                .isEqualTo(STATE_ALLOW);
        assertThat(rule.getDeviceEffects().shouldDisplayGrayscale()).isTrue();

        ZenRule storedRule = mZenModeHelper.mConfig.automaticRules.get(ruleId);
        assertThat(storedRule.isUserModified()).isFalse();
    }

    @Test
    public void updateAutomaticZenRule_nullDeviceEffectsUpdate() {
        // Adds a starting rule with empty zen policies and device effects
        ZenDeviceEffects zde = new ZenDeviceEffects.Builder().setShouldUseNightMode(true).build();
        AutomaticZenRule azrBase = new AutomaticZenRule.Builder(NAME, CONDITION_ID)
                .setDeviceEffects(zde)
                .build();
        // Adds the rule using the app, to avoid having any user modified bits set.
        String ruleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), azrBase, ORIGIN_APP, "reason", CUSTOM_PKG_UID);

        AutomaticZenRule azr = new AutomaticZenRule.Builder(azrBase)
                // Sets Device Effects to null
                .setDeviceEffects(null)
                .build();

        // Zen rule update coming from app, but since the rule isn't already
        // user modified, it can be updated.
        mZenModeHelper.updateAutomaticZenRule(UserHandle.CURRENT, ruleId, azr, ORIGIN_APP, "reason",
                CUSTOM_PKG_UID);
        AutomaticZenRule rule = mZenModeHelper.getAutomaticZenRule(UserHandle.CURRENT, ruleId,
                CUSTOM_PKG_UID);

        // When AZR's ZenDeviceEffects is null, the updated rule's device effects are kept.
        assertThat(rule.getDeviceEffects()).isEqualTo(zde);
    }

    @Test
    public void updateAutomaticZenRule_nullPolicyUpdate() {
        // Adds a starting rule with set zen policy and empty device effects
        AutomaticZenRule azrBase = new AutomaticZenRule.Builder(NAME, CONDITION_ID)
                .setZenPolicy(POLICY)
                .build();
        // Adds the rule using the app, to avoid having any user modified bits set.
        String ruleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), azrBase, ORIGIN_APP, "reason", CUSTOM_PKG_UID);

        AutomaticZenRule azr = new AutomaticZenRule.Builder(azrBase)
                // Set zen policy to null
                .setZenPolicy(null)
                .build();

        // Zen rule update coming from app, but since the rule isn't already
        // user modified, it can be updated.
        mZenModeHelper.updateAutomaticZenRule(UserHandle.CURRENT, ruleId, azr, ORIGIN_APP, "reason",
                CUSTOM_PKG_UID);
        AutomaticZenRule rule = mZenModeHelper.getAutomaticZenRule(UserHandle.CURRENT, ruleId,
                CUSTOM_PKG_UID);

        // When AZR's ZenPolicy is null, we expect the updated rule's policy to be unchanged
        // (equivalent to the provided policy, with additional fields filled in with defaults).
        assertThat(rule.getZenPolicy()).isEqualTo(
                mZenModeHelper.getDefaultZenPolicy().overwrittenWith(POLICY));
    }

    @Test
    public void automaticZenRuleToZenRule_nullToNonNullPolicyUpdate() {
        when(mContext.checkCallingPermission(anyString()))
                .thenReturn(PackageManager.PERMISSION_GRANTED);
        // Adds a starting rule with empty zen policies and device effects
        AutomaticZenRule azrBase = new AutomaticZenRule.Builder(NAME, CONDITION_ID)
                .setZenPolicy(null)
                // .setDeviceEffects(new ZenDeviceEffects.Builder().build())
                .build();
        // Adds the rule using the app, to avoid having any user modified bits set.
        String ruleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), azrBase, ORIGIN_APP, "reason", CUSTOM_PKG_UID);

        // Create a fully populated ZenPolicy.
        ZenPolicy policy = new ZenPolicy.Builder()
                .allowPriorityChannels(false) // Differs from the default
                .allowReminders(true) // Differs from the default
                .allowEvents(true) // Differs from the default
                .allowConversations(ZenPolicy.CONVERSATION_SENDERS_IMPORTANT)
                .allowMessages(PEOPLE_TYPE_STARRED)
                .allowCalls(PEOPLE_TYPE_STARRED)
                .allowRepeatCallers(true)
                .allowAlarms(true)
                .allowMedia(true)
                .allowSystem(true) // Differs from the default
                .showFullScreenIntent(true) // Differs from the default
                .showLights(true) // Differs from the default
                .showPeeking(true) // Differs from the default
                .showStatusBarIcons(true)
                .showBadges(true)
                .showInAmbientDisplay(true) // Differs from the default
                .showInNotificationList(true)
                .build();
        AutomaticZenRule azr = new AutomaticZenRule.Builder(azrBase)
                .setZenPolicy(policy)
                .build();

        // Applies the update to the rule.
        // Default config defined in getDefaultConfigParser() is used as the original rule.
        mZenModeHelper.updateAutomaticZenRule(UserHandle.CURRENT, ruleId, azr,
                ORIGIN_USER_IN_SYSTEMUI, "reason", SYSTEM_UID);
        AutomaticZenRule rule = mZenModeHelper.getAutomaticZenRule(UserHandle.CURRENT, ruleId,
                CUSTOM_PKG_UID);

        // New ZenPolicy differs from the default config
        assertThat(rule.getZenPolicy()).isNotNull();
        assertThat(rule.getZenPolicy().getPriorityChannelsAllowed()).isEqualTo(
                STATE_DISALLOW);

        ZenRule storedRule = mZenModeHelper.mConfig.automaticRules.get(ruleId);
        assertThat(storedRule.isUserModified()).isTrue();
        assertThat(storedRule.zenPolicyUserModifiedFields).isEqualTo(
                ZenPolicy.FIELD_ALLOW_CHANNELS
                        | ZenPolicy.FIELD_PRIORITY_CATEGORY_REMINDERS
                        | ZenPolicy.FIELD_PRIORITY_CATEGORY_EVENTS
                        | ZenPolicy.FIELD_PRIORITY_CATEGORY_SYSTEM
                        | ZenPolicy.FIELD_VISUAL_EFFECT_FULL_SCREEN_INTENT
                        | ZenPolicy.FIELD_VISUAL_EFFECT_LIGHTS
                        | ZenPolicy.FIELD_VISUAL_EFFECT_PEEK
                        | ZenPolicy.FIELD_VISUAL_EFFECT_AMBIENT
        );
    }

    @Test
    public void automaticZenRuleToZenRule_nullToNonNullDeviceEffectsUpdate() {
        // Adds a starting rule with empty zen policies and device effects
        AutomaticZenRule azrBase = new AutomaticZenRule.Builder(NAME, CONDITION_ID)
                .setDeviceEffects(null)
                .build();
        // Adds the rule using the app, to avoid having any user modified bits set.
        String ruleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), azrBase, ORIGIN_APP, "reason", CUSTOM_PKG_UID);
        AutomaticZenRule rule = mZenModeHelper.getAutomaticZenRule(UserHandle.CURRENT, ruleId,
                CUSTOM_PKG_UID);

        ZenDeviceEffects deviceEffects = new ZenDeviceEffects.Builder()
                .setShouldDisplayGrayscale(true)
                .build();
        AutomaticZenRule azr = new AutomaticZenRule.Builder(rule)
                .setDeviceEffects(deviceEffects)
                .build();

        // Applies the update to the rule.
        mZenModeHelper.updateAutomaticZenRule(UserHandle.CURRENT, ruleId, azr,
                ORIGIN_USER_IN_SYSTEMUI, "reason", SYSTEM_UID);
        rule = mZenModeHelper.getAutomaticZenRule(UserHandle.CURRENT, ruleId, CUSTOM_PKG_UID);

        // New ZenDeviceEffects is used; all fields considered set, since previously were null.
        assertThat(rule.getDeviceEffects()).isNotNull();
        assertThat(rule.getDeviceEffects().shouldDisplayGrayscale()).isTrue();

        ZenRule storedRule = mZenModeHelper.mConfig.automaticRules.get(ruleId);
        assertThat(storedRule.isUserModified()).isTrue();
        assertThat(storedRule.zenDeviceEffectsUserModifiedFields).isEqualTo(
                ZenDeviceEffects.FIELD_GRAYSCALE);
    }

    @Test
    public void testUpdateAutomaticRule_disabled_triggersBroadcast() throws Exception {
        setupZenConfig();

        // Add a new automatic zen rule that's enabled
        AutomaticZenRule zenRule = new AutomaticZenRule("name",
                null,
                new ComponentName(CUSTOM_PKG_NAME, "ScheduleConditionProvider"),
                ZenModeConfig.toScheduleConditionId(new ScheduleInfo()),
                null,
                NotificationManager.INTERRUPTION_FILTER_PRIORITY, true);
        final String createdId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), zenRule, ORIGIN_SYSTEM, "test", SYSTEM_UID);

        CountDownLatch latch = new CountDownLatch(1);
        final int[] actualStatus = new int[1];
        ZenModeHelper.Callback callback = new ZenModeHelper.Callback() {
            @Override
            public void onAutomaticRuleStatusChanged(
                    int userId, String pkg, String id, int status) {
                if (Objects.equals(createdId, id)) {
                    actualStatus[0] = status;
                    latch.countDown();
                }
            }
        };
        mZenModeHelper.addCallback(callback);

        zenRule.setEnabled(false);
        mZenModeHelper.updateAutomaticZenRule(UserHandle.CURRENT, createdId, zenRule, ORIGIN_SYSTEM,
                "", SYSTEM_UID);

        assertTrue(latch.await(500, TimeUnit.MILLISECONDS));
        assertEquals(AUTOMATIC_RULE_STATUS_DISABLED, actualStatus[0]);
    }

    @Test
    public void testUpdateAutomaticRule_enabled_triggersBroadcast() throws Exception {
        setupZenConfig();

        // Add a new automatic zen rule that's enabled
        AutomaticZenRule zenRule = new AutomaticZenRule("name",
                null,
                new ComponentName(CUSTOM_PKG_NAME, "ScheduleConditionProvider"),
                ZenModeConfig.toScheduleConditionId(new ScheduleInfo()),
                null,
                NotificationManager.INTERRUPTION_FILTER_PRIORITY, false);
        final String createdId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), zenRule, ORIGIN_SYSTEM, "test", SYSTEM_UID);

        CountDownLatch latch = new CountDownLatch(1);
        final int[] actualStatus = new int[1];
        ZenModeHelper.Callback callback = new ZenModeHelper.Callback() {
            @Override
            public void onAutomaticRuleStatusChanged(
                    int userId, String pkg, String id, int status) {
                if (Objects.equals(createdId, id)) {
                    actualStatus[0] = status;
                    latch.countDown();
                }
            }
        };
        mZenModeHelper.addCallback(callback);

        zenRule.setEnabled(true);
        mZenModeHelper.updateAutomaticZenRule(UserHandle.CURRENT, createdId, zenRule, ORIGIN_SYSTEM,
                "", SYSTEM_UID);

        assertTrue(latch.await(500, TimeUnit.MILLISECONDS));
        assertEquals(AUTOMATIC_RULE_STATUS_ENABLED, actualStatus[0]);
    }

    @Test
    public void testUpdateAutomaticRule_activated_triggersBroadcast() throws Exception {
        setupZenConfig();

        // Add a new automatic zen rule that's enabled
        AutomaticZenRule zenRule = new AutomaticZenRule("name",
                null,
                new ComponentName(CUSTOM_PKG_NAME, "ScheduleConditionProvider"),
                ZenModeConfig.toScheduleConditionId(new ScheduleInfo()),
                null,
                NotificationManager.INTERRUPTION_FILTER_PRIORITY, true);
        final String createdId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), zenRule, ORIGIN_SYSTEM, "test", SYSTEM_UID);

        CountDownLatch latch = new CountDownLatch(1);
        final int[] actualStatus = new int[1];
        ZenModeHelper.Callback callback = new ZenModeHelper.Callback() {
            @Override
            public void onAutomaticRuleStatusChanged(
                    int userId, String pkg, String id, int status) {
                if (Objects.equals(createdId, id)) {
                    actualStatus[0] = status;
                    latch.countDown();
                }
            }
        };
        mZenModeHelper.addCallback(callback);

        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, createdId,
                new Condition(zenRule.getConditionId(), "", STATE_TRUE),
                ORIGIN_SYSTEM, SYSTEM_UID);

        assertTrue(latch.await(500, TimeUnit.MILLISECONDS));
        if (CompatChanges.isChangeEnabled(ZenModeHelper.SEND_ACTIVATION_AZR_STATUSES)) {
            assertEquals(AUTOMATIC_RULE_STATUS_ACTIVATED, actualStatus[0]);
        } else {
            assertEquals(AUTOMATIC_RULE_STATUS_UNKNOWN, actualStatus[0]);
        }
    }

    @Test
    public void testUpdateAutomaticRule_deactivatedByUser_triggersBroadcast() throws Exception {
        setupZenConfig();

        // Add a new automatic zen rule that's enabled
        AutomaticZenRule zenRule = new AutomaticZenRule("name",
                null,
                new ComponentName(CUSTOM_PKG_NAME, "ScheduleConditionProvider"),
                ZenModeConfig.toScheduleConditionId(new ScheduleInfo()),
                null,
                NotificationManager.INTERRUPTION_FILTER_PRIORITY, true);
        final String createdId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), zenRule, ORIGIN_SYSTEM, "test", SYSTEM_UID);

        CountDownLatch latch = new CountDownLatch(1);
        final int[] actualStatus = new int[2];
        ZenModeHelper.Callback callback = new ZenModeHelper.Callback() {
            int i = 0;

            @Override
            public void onAutomaticRuleStatusChanged(
                    int userId, String pkg, String id, int status) {
                if (Objects.equals(createdId, id)) {
                    actualStatus[i++] = status;
                    latch.countDown();
                }
            }
        };
        mZenModeHelper.addCallback(callback);

        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, createdId,
                new Condition(zenRule.getConditionId(), "", STATE_TRUE), ORIGIN_SYSTEM, SYSTEM_UID);

        mZenModeHelper.setManualZenMode(UserHandle.CURRENT, Global.ZEN_MODE_OFF, null,
                ORIGIN_SYSTEM, null, "", SYSTEM_UID);

        assertTrue(latch.await(500, TimeUnit.MILLISECONDS));
        if (CompatChanges.isChangeEnabled(ZenModeHelper.SEND_ACTIVATION_AZR_STATUSES)) {
            assertEquals(AUTOMATIC_RULE_STATUS_DEACTIVATED, actualStatus[1]);
        } else {
            assertEquals(AUTOMATIC_RULE_STATUS_UNKNOWN, actualStatus[1]);
        }
    }

    @Test
    public void testUpdateAutomaticRule_deactivatedByApp_triggersBroadcast() throws Exception {
        setupZenConfig();

        // Add a new automatic zen rule that's enabled
        AutomaticZenRule zenRule = new AutomaticZenRule("name",
                null,
                new ComponentName(CUSTOM_PKG_NAME, "ScheduleConditionProvider"),
                ZenModeConfig.toScheduleConditionId(new ScheduleInfo()),
                null,
                NotificationManager.INTERRUPTION_FILTER_PRIORITY, true);
        final String createdId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), zenRule, ORIGIN_SYSTEM, "test", SYSTEM_UID);

        CountDownLatch latch = new CountDownLatch(1);
        final int[] actualStatus = new int[2];
        ZenModeHelper.Callback callback = new ZenModeHelper.Callback() {
            int i = 0;

            @Override
            public void onAutomaticRuleStatusChanged(
                    int userId, String pkg, String id, int status) {
                if (Objects.equals(createdId, id)) {
                    actualStatus[i++] = status;
                    latch.countDown();
                }
            }
        };
        mZenModeHelper.addCallback(callback);

        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, createdId,
                new Condition(zenRule.getConditionId(), "", STATE_TRUE), ORIGIN_SYSTEM, SYSTEM_UID);

        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, createdId,
                new Condition(zenRule.getConditionId(), "", STATE_FALSE), ORIGIN_APP,
                CUSTOM_PKG_UID);

        assertTrue(latch.await(500, TimeUnit.MILLISECONDS));
        if (CompatChanges.isChangeEnabled(ZenModeHelper.SEND_ACTIVATION_AZR_STATUSES)) {
            assertEquals(AUTOMATIC_RULE_STATUS_DEACTIVATED, actualStatus[1]);
        } else {
            assertEquals(AUTOMATIC_RULE_STATUS_UNKNOWN, actualStatus[1]);
        }
    }

    @Test
    public void testUpdateAutomaticRule_unsnoozes() throws IllegalArgumentException {
        setupZenConfig();

        // Add a new automatic zen rule that's enabled
        AutomaticZenRule zenRule = new AutomaticZenRule("name",
                null,
                new ComponentName(CUSTOM_PKG_NAME, "ScheduleConditionProvider"),
                ZenModeConfig.toScheduleConditionId(new ScheduleInfo()),
                null,
                NotificationManager.INTERRUPTION_FILTER_PRIORITY, true);
        final String createdId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), zenRule, ORIGIN_SYSTEM, "test", SYSTEM_UID);

        // Event 1: Mimic the rule coming on automatically by setting the Condition to STATE_TRUE
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, createdId,
                new Condition(zenRule.getConditionId(), "", STATE_TRUE), ORIGIN_SYSTEM, SYSTEM_UID);

        // Event 2: Snooze rule by turning off DND
        mZenModeHelper.setManualZenMode(UserHandle.CURRENT, Global.ZEN_MODE_OFF, null,
                ORIGIN_SYSTEM, "", null, SYSTEM_UID);

        // Event 3: "User" turns off the automatic rule (sets it to not enabled)
        zenRule.setEnabled(false);
        mZenModeHelper.updateAutomaticZenRule(UserHandle.CURRENT, createdId, zenRule, ORIGIN_SYSTEM,
                "", SYSTEM_UID);

        assertEquals(OVERRIDE_NONE,
                mZenModeHelper.mConfig.automaticRules.get(createdId).getConditionOverride());
    }

    @Test
    public void updateAutomaticZenRule_ruleChanged_deactivatesRule() {
        assertThat(mZenModeHelper.getZenMode()).isEqualTo(ZEN_MODE_OFF);
        AutomaticZenRule rule = new AutomaticZenRule.Builder("rule", CONDITION_ID)
                .setConfigurationActivity(new ComponentName(mPkg, "cls"))
                .setInterruptionFilter(INTERRUPTION_FILTER_PRIORITY)
                .build();
        String ruleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, mPkg, rule,
                ORIGIN_APP, "reason", CUSTOM_PKG_UID);
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, ruleId, CONDITION_TRUE,
                ORIGIN_APP, CUSTOM_PKG_UID);
        assertThat(mZenModeHelper.getZenMode()).isEqualTo(ZEN_MODE_IMPORTANT_INTERRUPTIONS);

        AutomaticZenRule updateWithDiff = new AutomaticZenRule.Builder(rule)
                .setTriggerDescription("Whenever")
                .build();
        mZenModeHelper.updateAutomaticZenRule(UserHandle.CURRENT, ruleId, updateWithDiff,
                ORIGIN_APP, "reason", CUSTOM_PKG_UID);

        assertThat(mZenModeHelper.getZenMode()).isEqualTo(ZEN_MODE_OFF);
        assertThat(mZenModeHelper.mConfig.automaticRules.get(ruleId).condition).isNull();
    }

    @Test
    public void updateAutomaticZenRule_ruleNotChanged_doesNotDeactivateRule() {
        assertThat(mZenModeHelper.getZenMode()).isEqualTo(ZEN_MODE_OFF);
        AutomaticZenRule rule = new AutomaticZenRule.Builder("rule", CONDITION_ID)
                .setConfigurationActivity(new ComponentName(mPkg, "cls"))
                .setInterruptionFilter(INTERRUPTION_FILTER_PRIORITY)
                .build();
        String ruleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, mPkg, rule,
                ORIGIN_APP, "reason", CUSTOM_PKG_UID);
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, ruleId, CONDITION_TRUE,
                ORIGIN_APP, CUSTOM_PKG_UID);
        assertThat(mZenModeHelper.getZenMode()).isEqualTo(ZEN_MODE_IMPORTANT_INTERRUPTIONS);

        AutomaticZenRule updateUnchanged = new AutomaticZenRule.Builder(rule).build();
        mZenModeHelper.updateAutomaticZenRule(UserHandle.CURRENT, ruleId, updateUnchanged,
                ORIGIN_APP, "reason", CUSTOM_PKG_UID);

        assertThat(mZenModeHelper.getZenMode()).isEqualTo(ZEN_MODE_IMPORTANT_INTERRUPTIONS);
        assertThat(mZenModeHelper.mConfig.automaticRules.get(ruleId).condition).isEqualTo(
                CONDITION_TRUE);
    }

    @Test
    public void updateAutomaticZenRule_ruleChangedByUser_doesNotDeactivateRule() {
        assertThat(mZenModeHelper.getZenMode()).isEqualTo(ZEN_MODE_OFF);
        AutomaticZenRule rule = new AutomaticZenRule.Builder("rule", CONDITION_ID)
                .setConfigurationActivity(new ComponentName(mPkg, "cls"))
                .setInterruptionFilter(INTERRUPTION_FILTER_PRIORITY)
                .build();
        String ruleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, mPkg, rule,
                ORIGIN_APP, "reason", CUSTOM_PKG_UID);
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, ruleId, CONDITION_TRUE,
                ORIGIN_APP, CUSTOM_PKG_UID);
        assertThat(mZenModeHelper.getZenMode()).isEqualTo(ZEN_MODE_IMPORTANT_INTERRUPTIONS);

        AutomaticZenRule updateWithDiff = new AutomaticZenRule.Builder(rule)
                .setTriggerDescription("Whenever")
                .build();
        mZenModeHelper.updateAutomaticZenRule(UserHandle.CURRENT, ruleId, updateWithDiff,
                ORIGIN_USER_IN_SYSTEMUI, "reason", SYSTEM_UID);

        assertThat(mZenModeHelper.getZenMode()).isEqualTo(ZEN_MODE_IMPORTANT_INTERRUPTIONS);
        assertThat(mZenModeHelper.mConfig.automaticRules.get(ruleId).condition).isEqualTo(
                CONDITION_TRUE);
    }

    @Test
    public void updateAutomaticZenRule_ruleChangedByUser_doesNotDeactivateRule_forWatch() {
        when(mContext.getPackageManager()).thenReturn(mPackageManager);
        when(mPackageManager.hasSystemFeature(PackageManager.FEATURE_WATCH)).thenReturn(true);
        assertThat(mZenModeHelper.getZenMode()).isEqualTo(ZEN_MODE_OFF);
        AutomaticZenRule rule =
                new AutomaticZenRule.Builder("rule", CONDITION_ID)
                        .setConfigurationActivity(new ComponentName(mPkg, "cls"))
                        .setInterruptionFilter(INTERRUPTION_FILTER_PRIORITY)
                        .build();
        String ruleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, mPkg, rule,
                ORIGIN_APP, "reason", CUSTOM_PKG_UID);
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, ruleId, CONDITION_TRUE,
                ORIGIN_APP, CUSTOM_PKG_UID);
        assertThat(mZenModeHelper.getZenMode()).isEqualTo(ZEN_MODE_IMPORTANT_INTERRUPTIONS);

        AutomaticZenRule updateWithDiff =
                new AutomaticZenRule.Builder(rule).setTriggerDescription("Whenever").build();
        mZenModeHelper.updateAutomaticZenRule(UserHandle.CURRENT, ruleId, updateWithDiff,
                ORIGIN_USER_IN_SYSTEMUI, "reason", SYSTEM_UID);

        assertThat(mZenModeHelper.getZenMode()).isEqualTo(ZEN_MODE_IMPORTANT_INTERRUPTIONS);
        assertThat(mZenModeHelper.mConfig.automaticRules.get(ruleId).condition).isEqualTo(
                CONDITION_TRUE);
    }

    @Test
    public void updateAutomaticZenRule_ruleDisabledByUser_doesNotReactivateOnReenable() {
        assertThat(mZenModeHelper.getZenMode()).isEqualTo(ZEN_MODE_OFF);
        AutomaticZenRule rule = new AutomaticZenRule.Builder("rule", CONDITION_ID)
                .setConfigurationActivity(new ComponentName(mPkg, "cls"))
                .setInterruptionFilter(INTERRUPTION_FILTER_PRIORITY)
                .build();
        String ruleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, mPkg, rule,
                ORIGIN_APP, "reason", CUSTOM_PKG_UID);
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, ruleId, CONDITION_TRUE,
                ORIGIN_APP, CUSTOM_PKG_UID);
        assertThat(mZenModeHelper.getZenMode()).isEqualTo(ZEN_MODE_IMPORTANT_INTERRUPTIONS);

        mZenModeHelper.updateAutomaticZenRule(UserHandle.CURRENT, ruleId,
                new AutomaticZenRule.Builder(rule).setEnabled(false).build(),
                ORIGIN_USER_IN_SYSTEMUI, "disable", SYSTEM_UID);
        mZenModeHelper.updateAutomaticZenRule(UserHandle.CURRENT, ruleId,
                new AutomaticZenRule.Builder(rule).setEnabled(true).build(),
                ORIGIN_USER_IN_SYSTEMUI, "enable", SYSTEM_UID);

        assertThat(mZenModeHelper.getZenMode()).isEqualTo(ZEN_MODE_OFF);
        assertThat(mZenModeHelper.mConfig.automaticRules.get(ruleId).condition).isNull();
    }

    @Test
    public void updateAutomaticZenRule_changeOwnerForSystemRule_allowed() {
        when(mContext.checkCallingPermission(anyString()))
                .thenReturn(PackageManager.PERMISSION_GRANTED);
        AutomaticZenRule original = new AutomaticZenRule.Builder("Rule", Uri.EMPTY)
                .setOwner(new ComponentName("android", "some.old.cps"))
                .build();
        String ruleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, "android", original,
                ORIGIN_SYSTEM, "reason", SYSTEM_UID);

        AutomaticZenRule update = new AutomaticZenRule.Builder("Rule", Uri.EMPTY)
                .setOwner(new ComponentName("android", "brand.new.cps"))
                .build();
        mZenModeHelper.updateAutomaticZenRule(UserHandle.CURRENT, ruleId, update,
                ORIGIN_USER_IN_SYSTEMUI, "reason", SYSTEM_UID);

        AutomaticZenRule result = mZenModeHelper.getAutomaticZenRule(UserHandle.CURRENT, ruleId,
                SYSTEM_UID);
        assertThat(result).isNotNull();
        assertThat(result.getOwner().getClassName()).isEqualTo("brand.new.cps");
    }

    @Test
    public void updateAutomaticZenRule_changeOwnerForAppOwnedRule_ignored() {
        AutomaticZenRule original = new AutomaticZenRule.Builder("Rule", Uri.EMPTY)
                .setOwner(new ComponentName(mContext.getPackageName(), "old.third.party.cps"))
                .build();
        String ruleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), original, ORIGIN_APP, "reason", CUSTOM_PKG_UID);

        AutomaticZenRule update = new AutomaticZenRule.Builder("Rule", Uri.EMPTY)
                .setOwner(new ComponentName(mContext.getPackageName(), "new.third.party.cps"))
                .build();
        mZenModeHelper.updateAutomaticZenRule(UserHandle.CURRENT, ruleId, update,
                ORIGIN_USER_IN_SYSTEMUI, "reason", SYSTEM_UID);

        AutomaticZenRule result = mZenModeHelper.getAutomaticZenRule(UserHandle.CURRENT, ruleId,
                CUSTOM_PKG_UID);
        assertThat(result).isNotNull();
        assertThat(result.getOwner().getClassName()).isEqualTo("old.third.party.cps");
    }

    @Test
    @EnableFlags(android.service.notification.Flags.FLAG_ENABLE_DND_SYNC)
    public void addAutomaticZenRule_backgroundUser_receivedChangeCallback() {
        mZenModeHelper.onUserSwitched(UserHandle.USER_SYSTEM);
        mZenModeHelper.onUserSwitched(10);
        AutomaticZenRule rule =
                new AutomaticZenRule.Builder("rule", CONDITION_ID)
                        .setConfigurationActivity(new ComponentName(mPkg, "cls"))
                        .setInterruptionFilter(INTERRUPTION_FILTER_PRIORITY)
                        .build();
        ZenModeHelper.Callback callback = mock(ZenModeHelper.Callback.class);
        mZenModeHelper.addCallback(callback);

        // Add zen rule for background user (USER_SYSTEM)
        mZenModeHelper.addAutomaticZenRule(UserHandle.SYSTEM, mPkg, rule,
                ORIGIN_APP, "reason", CUSTOM_PKG_UID);

        verify(callback).onConfigChanged(UserHandle.SYSTEM);
        verify(callback, never()).onConfigApplied();
    }

    @Test
    @EnableFlags(android.service.notification.Flags.FLAG_ENABLE_DND_SYNC)
    public void updateAutomaticZenRule_backgroundUser_receivedChangeCallback() {
        mZenModeHelper.onUserSwitched(UserHandle.USER_SYSTEM);
        mZenModeHelper.onUserSwitched(10);
        AutomaticZenRule rule =
                new AutomaticZenRule.Builder("rule", CONDITION_ID)
                        .setConfigurationActivity(new ComponentName(mPkg, "cls"))
                        .setInterruptionFilter(INTERRUPTION_FILTER_PRIORITY)
                        .build();
        // Add zen rule for background user (USER_SYSTEM)
        String id = mZenModeHelper.addAutomaticZenRule(UserHandle.SYSTEM, mPkg, rule,
                ORIGIN_APP, "reason", CUSTOM_PKG_UID);
        // Add callback
        ZenModeHelper.Callback callback = mock(ZenModeHelper.Callback.class);
        mZenModeHelper.addCallback(callback);
        // Update that rule.
        rule.setEnabled(false);
        mZenModeHelper.updateAutomaticZenRule(UserHandle.SYSTEM, id, rule, ORIGIN_APP, "reason",
                CUSTOM_PKG_UID);

        verify(callback).onConfigChanged(UserHandle.SYSTEM);
        verify(callback, never()).onConfigApplied();
    }

    @Test
    @EnableFlags(android.service.notification.Flags.FLAG_ENABLE_DND_SYNC)
    public void removeAutomaticZenRule_backgroundUser_receivedChangeCallback() {
        mZenModeHelper.onUserSwitched(UserHandle.USER_SYSTEM);
        mZenModeHelper.onUserSwitched(10);
        AutomaticZenRule rule =
                new AutomaticZenRule.Builder("rule", CONDITION_ID)
                        .setConfigurationActivity(new ComponentName(mPkg, "cls"))
                        .setInterruptionFilter(INTERRUPTION_FILTER_PRIORITY)
                        .build();
        // Add zen rule for background user (USER_SYSTEM)
        String id = mZenModeHelper.addAutomaticZenRule(UserHandle.SYSTEM, mPkg, rule,
                ORIGIN_APP, "reason", CUSTOM_PKG_UID);
        // Add callback
        ZenModeHelper.Callback callback = mock(ZenModeHelper.Callback.class);
        mZenModeHelper.addCallback(callback);
        // Delete the rule.
        mZenModeHelper.removeAutomaticZenRule(UserHandle.SYSTEM, id, ORIGIN_APP, "reason",
                CUSTOM_PKG_UID);

        verify(callback).onConfigChanged(UserHandle.SYSTEM);
        verify(callback, never()).onConfigApplied();
    }

    @Test
    @EnableFlags(android.service.notification.Flags.FLAG_ENABLE_DND_SYNC)
    public void setManualZenMode_backgroundUser_receivedChangeCallback() {
        mZenModeHelper.onUserSwitched(UserHandle.USER_SYSTEM);
        mZenModeHelper.onUserSwitched(10);
        ZenModeHelper.Callback callback = mock(ZenModeHelper.Callback.class);
        mZenModeHelper.addCallback(callback);

        // Change manual zen rule
        mZenModeHelper.setManualZenMode(UserHandle.SYSTEM, ZEN_MODE_IMPORTANT_INTERRUPTIONS,
                Uri.EMPTY, ORIGIN_APP, "reason", "caller", CUSTOM_PKG_UID);

        verify(callback).onConfigChanged(UserHandle.SYSTEM);
        verify(callback, never()).onConfigApplied();
    }

    @Test
    @EnableFlags(android.service.notification.Flags.FLAG_ENABLE_DND_SYNC)
    public void removeBackgroundUser_receivedChangeCallback() {
        mZenModeHelper.onUserSwitched(10);
        mZenModeHelper.onUserSwitched(UserHandle.USER_SYSTEM);
        ZenModeHelper.Callback callback = mock(ZenModeHelper.Callback.class);
        mZenModeHelper.addCallback(callback);

        // Remove user 10.
        mZenModeHelper.onUserRemoved(10);

        verify(callback).onConfigChanged(UserHandle.of(10));
        verify(callback, never()).onConfigApplied();
    }

    @Test
    public void removeAutomaticZenRule_ignoreDeviceEffects_ifConfigFalse() {
        mContext.getOrCreateTestableResources().addOverride(
                com.android.internal.R.bool.config_supportsExtendedModesBehaviors,
                false);
        mZenModeHelper = new ZenModeHelper(mContext, mTestableLooper.getLooper(), mTestClock,
                mConditionProviders, mZenModeEventLogger);
        mZenModeHelper.mPm = mPackageManager;
        if (android.service.notification.Flags.listenerHintExemptPackages()) {
            mZenModeHelper.setExemptPackages(new String[]{}, new String[]{});
        } else {
            mZenModeHelper.setPriorityOnlyDndExemptPackages(new String[]{});
        }
        mZenModeHelper.setDeviceEffectsApplier(mDeviceEffectsApplier);
        reset(mDeviceEffectsApplier);

        String ruleId = addRuleWithEffects(new ZenDeviceEffects.Builder()
                .setShouldSuppressAmbientDisplay(true)
                .setShouldDimWallpaper(true)
                .build());
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, ruleId, CONDITION_TRUE,
                ORIGIN_APP, CUSTOM_PKG_UID);
        mTestableLooper.processAllMessages();
        verify(mDeviceEffectsApplier, never()).apply(any(), eq(ORIGIN_APP));

        // Now delete the (currently active!) rule. For example, assume this is done from settings.
        mZenModeHelper.removeAutomaticZenRule(UserHandle.CURRENT, ruleId, ORIGIN_USER_IN_SYSTEMUI,
                "remove", SYSTEM_UID);
        mTestableLooper.processAllMessages();

        verify(mDeviceEffectsApplier, never()).apply(eq(NO_EFFECTS), eq(ORIGIN_USER_IN_SYSTEMUI));
    }

    @Test
    public void removeAutomaticZenRule_propagatesOriginToEffectsApplier() {
        mZenModeHelper.setDeviceEffectsApplier(mDeviceEffectsApplier);
        reset(mDeviceEffectsApplier);

        String ruleId = addRuleWithEffects(new ZenDeviceEffects.Builder()
                .setShouldSuppressAmbientDisplay(true)
                .setShouldDimWallpaper(true)
                .build());
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, ruleId, CONDITION_TRUE,
                ORIGIN_APP, CUSTOM_PKG_UID);
        mTestableLooper.processAllMessages();
        verify(mDeviceEffectsApplier).apply(any(), eq(ORIGIN_APP));

        // Now delete the (currently active!) rule. For example, assume this is done from settings.
        mZenModeHelper.removeAutomaticZenRule(UserHandle.CURRENT, ruleId, ORIGIN_USER_IN_SYSTEMUI,
                "remove", SYSTEM_UID);
        mTestableLooper.processAllMessages();

        verify(mDeviceEffectsApplier).apply(eq(NO_EFFECTS), eq(ORIGIN_USER_IN_SYSTEMUI));
    }

    @Test
    public void testDeviceEffects_applied() {
        mZenModeHelper.setDeviceEffectsApplier(mDeviceEffectsApplier);
        verify(mDeviceEffectsApplier).apply(eq(NO_EFFECTS), eq(ORIGIN_INIT));

        ZenDeviceEffects effects = new ZenDeviceEffects.Builder()
                .setShouldSuppressAmbientDisplay(true)
                .setShouldDimWallpaper(true)
                .build();
        String ruleId = addRuleWithEffects(effects);
        verifyNoMoreInteractions(mDeviceEffectsApplier);

        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, ruleId, CONDITION_TRUE,
                ORIGIN_APP, CUSTOM_PKG_UID);
        mTestableLooper.processAllMessages();

        verify(mDeviceEffectsApplier).apply(eq(effects), eq(ORIGIN_APP));
        assertTrue(mZenModeHelper.hasDeviceEffectsApplier());
    }

    @Test
    public void testHasDeviceEffectsApplier_returnsFalseIfNotSet() {
        assertFalse(mZenModeHelper.hasDeviceEffectsApplier());
    }

    @Test
    public void testSettingDeviceEffects_throwsExceptionIfAlreadySet() {
        mZenModeHelper.setDeviceEffectsApplier(mDeviceEffectsApplier);

        assertThrows(
                IllegalStateException.class,
                () -> mZenModeHelper.setDeviceEffectsApplier(mDeviceEffectsApplier));
    }

    @Test
    public void testDeviceEffects_onDeactivateRule_applied() {
        mZenModeHelper.setDeviceEffectsApplier(mDeviceEffectsApplier);

        ZenDeviceEffects zde = new ZenDeviceEffects.Builder().setShouldUseNightMode(true).build();
        String ruleId = addRuleWithEffects(zde);
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, ruleId, CONDITION_TRUE,
                ORIGIN_APP, CUSTOM_PKG_UID);
        mTestableLooper.processAllMessages();
        verify(mDeviceEffectsApplier).apply(eq(zde), eq(ORIGIN_APP));

        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, ruleId, CONDITION_FALSE,
                ORIGIN_APP, CUSTOM_PKG_UID);
        mTestableLooper.processAllMessages();

        verify(mDeviceEffectsApplier).apply(eq(NO_EFFECTS), eq(ORIGIN_APP));
    }

    @Test
    public void testDeviceEffects_changeToConsolidatedEffects_applied() {
        mZenModeHelper.setDeviceEffectsApplier(mDeviceEffectsApplier);
        verify(mDeviceEffectsApplier).apply(eq(NO_EFFECTS), eq(ORIGIN_INIT));

        String ruleId = addRuleWithEffects(
                new ZenDeviceEffects.Builder()
                        .setShouldDisplayGrayscale(true)
                        .addExtraEffect("ONE")
                        .build());
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, ruleId, CONDITION_TRUE,
                ORIGIN_APP, CUSTOM_PKG_UID);
        mTestableLooper.processAllMessages();
        verify(mDeviceEffectsApplier).apply(
                eq(new ZenDeviceEffects.Builder()
                        .setShouldDisplayGrayscale(true)
                        .addExtraEffect("ONE")
                        .build()),
                eq(ORIGIN_APP));

        // Now create and activate a second rule that adds more effects.
        String secondRuleId = addRuleWithEffects(
                new ZenDeviceEffects.Builder()
                        .setShouldDimWallpaper(true)
                        .addExtraEffect("TWO")
                        .build());
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, secondRuleId, CONDITION_TRUE,
                ORIGIN_APP, CUSTOM_PKG_UID);
        mTestableLooper.processAllMessages();

        verify(mDeviceEffectsApplier).apply(
                eq(new ZenDeviceEffects.Builder()
                        .setShouldDisplayGrayscale(true)
                        .setShouldDimWallpaper(true)
                        .setExtraEffects(ImmutableSet.of("ONE", "TWO"))
                        .build()),
                eq(ORIGIN_APP));
    }

    @Test
    public void testDeviceEffects_noChangeToConsolidatedEffects_notApplied() {
        mZenModeHelper.setDeviceEffectsApplier(mDeviceEffectsApplier);
        verify(mDeviceEffectsApplier).apply(eq(NO_EFFECTS), eq(ORIGIN_INIT));

        ZenDeviceEffects zde = new ZenDeviceEffects.Builder()
                .setShouldUseNightMode(true)
                .addExtraEffect("extra_effect")
                .build();
        String ruleId = addRuleWithEffects(zde);
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, ruleId, CONDITION_TRUE,
                ORIGIN_APP, CUSTOM_PKG_UID);
        mTestableLooper.processAllMessages();
        verify(mDeviceEffectsApplier).apply(eq(zde), eq(ORIGIN_APP));

        // Now create and activate a second rule that doesn't add any more effects.
        String secondRuleId = addRuleWithEffects(zde);
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, secondRuleId, CONDITION_TRUE,
                ORIGIN_APP, CUSTOM_PKG_UID);
        mTestableLooper.processAllMessages();

        verifyNoMoreInteractions(mDeviceEffectsApplier);
    }

    @Test
    public void testDeviceEffects_activeBeforeApplierProvided_appliedWhenProvided() {
        ZenDeviceEffects zde = new ZenDeviceEffects.Builder().setShouldUseNightMode(true).build();
        String ruleId = addRuleWithEffects(zde);
        verify(mDeviceEffectsApplier, never()).apply(any(), anyInt());

        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, ruleId, CONDITION_TRUE,
                ORIGIN_APP, CUSTOM_PKG_UID);
        mTestableLooper.processAllMessages();
        verify(mDeviceEffectsApplier, never()).apply(any(), anyInt());

        mZenModeHelper.setDeviceEffectsApplier(mDeviceEffectsApplier);
        verify(mDeviceEffectsApplier).apply(eq(zde), eq(ORIGIN_INIT));
    }

    @Test
    public void testDeviceEffects_onUserSwitch_appliedImmediately() {
        mZenModeHelper.setDeviceEffectsApplier(mDeviceEffectsApplier);
        verify(mDeviceEffectsApplier).apply(eq(NO_EFFECTS), eq(ORIGIN_INIT));

        // Initialize default configurations (default rules) for both users.
        mZenModeHelper.onUserSwitched(1);
        mZenModeHelper.onUserSwitched(2);

        // Current user is now 2. Tweak a rule for user 1 so it's active and has effects.
        ZenRule user1Rule = mZenModeHelper.mConfigs.get(1).automaticRules.valueAt(0);
        user1Rule.enabled = true;
        user1Rule.condition = new Condition(user1Rule.conditionId, "on", STATE_TRUE);
        user1Rule.zenDeviceEffects = new ZenDeviceEffects.Builder()
                .setShouldDimWallpaper(true)
                .setShouldUseNightMode(true)
                .build();
        user1Rule.zenPolicy = new ZenPolicy();
        verifyNoMoreInteractions(mDeviceEffectsApplier);

        mZenModeHelper.onUserSwitched(1);
        mTestableLooper.processAllMessages();

        verify(mDeviceEffectsApplier).apply(eq(user1Rule.zenDeviceEffects),
                eq(ORIGIN_INIT_USER));
    }

    @Test
    public void testDeviceEffects_allowsGrayscale() {
        mZenModeHelper.setDeviceEffectsApplier(mDeviceEffectsApplier);
        reset(mDeviceEffectsApplier);
        ZenDeviceEffects grayscale = new ZenDeviceEffects.Builder()
                .setShouldDisplayGrayscale(true)
                .build();
        String ruleId = addRuleWithEffects(TYPE_THEATER, grayscale);

        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, ruleId, CONDITION_TRUE,
                ORIGIN_APP, CUSTOM_PKG_UID);
        mTestableLooper.processAllMessages();

        verify(mDeviceEffectsApplier).apply(eq(grayscale), anyInt());
    }

    @Test
    public void testDeviceEffects_whileDriving_avoidsGrayscale() {
        mZenModeHelper.setDeviceEffectsApplier(mDeviceEffectsApplier);
        reset(mDeviceEffectsApplier);
        ZenDeviceEffects grayscale = new ZenDeviceEffects.Builder()
                .setShouldDisplayGrayscale(true)
                .build();
        String ruleWithGrayscale = addRuleWithEffects(TYPE_THEATER, grayscale);
        String drivingRule = addRuleWithEffects(TYPE_DRIVING, null);

        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, ruleWithGrayscale,
                CONDITION_TRUE, ORIGIN_APP, CUSTOM_PKG_UID);
        mTestableLooper.processAllMessages();

        verify(mDeviceEffectsApplier).apply(eq(grayscale), anyInt());

        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, drivingRule, CONDITION_TRUE,
                ORIGIN_APP, CUSTOM_PKG_UID);
        mTestableLooper.processAllMessages();

        verify(mDeviceEffectsApplier).apply(eq(NO_EFFECTS), anyInt());
    }

    @Test
    public void testDeviceEffects_whileDrivingWithGrayscale_allowsGrayscale() {
        mZenModeHelper.setDeviceEffectsApplier(mDeviceEffectsApplier);
        reset(mDeviceEffectsApplier);
        ZenDeviceEffects grayscale = new ZenDeviceEffects.Builder()
                .setShouldDisplayGrayscale(true)
                .build();
        String weirdoDrivingWithGrayscale = addRuleWithEffects(TYPE_DRIVING, grayscale);

        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, weirdoDrivingWithGrayscale,
                CONDITION_TRUE, ORIGIN_APP, CUSTOM_PKG_UID);
        mTestableLooper.processAllMessages();

        verify(mDeviceEffectsApplier).apply(eq(grayscale), anyInt());
    }

    private String addRuleWithEffects(ZenDeviceEffects effects) {
        return addRuleWithEffects(TYPE_UNKNOWN, effects);
    }

    private String addRuleWithEffects(int type, @Nullable ZenDeviceEffects effects) {
        AutomaticZenRule rule = new AutomaticZenRule.Builder("Test", CONDITION_ID)
                .setPackage(mContext.getPackageName())
                .setType(type)
                .setDeviceEffects(effects)
                .build();
        return mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, mContext.getPackageName(),
                rule, ORIGIN_SYSTEM, "reasons", SYSTEM_UID);
    }

    @Test
    public void removeAndAddAutomaticZenRule_wasCustomized_isRestored() {
        // Start with a rule.
        mZenModeHelper.mConfig.automaticRules.clear();
        mTestClock.setNowMillis(1000);
        AutomaticZenRule rule = new AutomaticZenRule.Builder("Test", CONDITION_ID)
                .setInterruptionFilter(INTERRUPTION_FILTER_PRIORITY)
                .setZenPolicy(new ZenPolicy.Builder().allowRepeatCallers(false).build())
                .build();
        String ruleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), rule, ORIGIN_APP, "add it", CUSTOM_PKG_UID);
        assertThat(mZenModeHelper.getAutomaticZenRule(UserHandle.CURRENT, ruleId,
                CUSTOM_PKG_UID).getCreationTime()).isEqualTo(1000);

        // User customizes it.
        AutomaticZenRule userUpdate = new AutomaticZenRule.Builder(rule)
                .setInterruptionFilter(INTERRUPTION_FILTER_ALARMS)
                .setZenPolicy(new ZenPolicy.Builder().allowRepeatCallers(true).build())
                .build();
        mZenModeHelper.updateAutomaticZenRule(UserHandle.CURRENT, ruleId, userUpdate,
                ORIGIN_USER_IN_SYSTEMUI, "userUpdate", SYSTEM_UID);

        // App deletes it.
        mTestClock.advanceByMillis(1000);
        mZenModeHelper.removeAutomaticZenRule(UserHandle.CURRENT, ruleId, ORIGIN_APP, "delete it",
                CUSTOM_PKG_UID);
        assertThat(mZenModeHelper.mConfig.automaticRules).hasSize(0);
        assertThat(mZenModeHelper.mConfig.deletedRules).hasSize(1);

        // App adds it again.
        mTestClock.advanceByMillis(1000);
        String newRuleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), rule, ORIGIN_APP, "add it again", CUSTOM_PKG_UID);

        // Verify that the rule was restored:
        // - id and creation time is the same as the original one.
        // - ZenPolicy is the one that the user had set.
        // - rule still has the user-modified fields.
        AutomaticZenRule finalRule = mZenModeHelper.getAutomaticZenRule(UserHandle.CURRENT,
                newRuleId, CUSTOM_PKG_UID);
        assertThat(finalRule.getCreationTime()).isEqualTo(1000); // And not 3000.
        assertThat(newRuleId).isEqualTo(ruleId);
        assertThat(finalRule.getInterruptionFilter()).isEqualTo(INTERRUPTION_FILTER_ALARMS);
        assertThat(finalRule.getZenPolicy().getPriorityCategoryRepeatCallers()).isEqualTo(
                STATE_ALLOW);

        ZenRule storedRule = mZenModeHelper.mConfig.automaticRules.get(ruleId);
        assertThat(storedRule.userModifiedFields).isEqualTo(
                AutomaticZenRule.FIELD_INTERRUPTION_FILTER);
        assertThat(storedRule.zenPolicyUserModifiedFields).isEqualTo(
                ZenPolicy.FIELD_PRIORITY_CATEGORY_REPEAT_CALLERS);

        // Also, we discarded the "deleted rule" since we already used it for restoration.
        assertThat(mZenModeHelper.mConfig.deletedRules).hasSize(0);
    }

    @Test
    public void removeAndAddAutomaticZenRule_wasNotCustomized_isNotRestored() {
        // Start with a single rule.
        mZenModeHelper.mConfig.automaticRules.clear();
        mTestClock.setNowMillis(1000);
        AutomaticZenRule rule = new AutomaticZenRule.Builder("Test", CONDITION_ID)
                .setInterruptionFilter(INTERRUPTION_FILTER_PRIORITY)
                .setZenPolicy(new ZenPolicy.Builder().allowRepeatCallers(false).build())
                .build();
        String ruleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), rule, ORIGIN_APP, "add it", CUSTOM_PKG_UID);
        assertThat(mZenModeHelper.getAutomaticZenRule(UserHandle.CURRENT, ruleId,
                CUSTOM_PKG_UID).getCreationTime()).isEqualTo(1000);

        // App deletes it.
        mTestClock.advanceByMillis(1000);
        mZenModeHelper.removeAutomaticZenRule(UserHandle.CURRENT, ruleId, ORIGIN_APP, "delete it",
                CUSTOM_PKG_UID);
        assertThat(mZenModeHelper.mConfig.automaticRules).hasSize(0);
        assertThat(mZenModeHelper.mConfig.deletedRules).hasSize(0);

        // App adds it again.
        mTestClock.advanceByMillis(1000);
        String newRuleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), rule, ORIGIN_APP, "add it again", CUSTOM_PKG_UID);

        // Verify that the rule was recreated. This means id and creation time are new.
        AutomaticZenRule finalRule = mZenModeHelper.getAutomaticZenRule(UserHandle.CURRENT,
                newRuleId, CUSTOM_PKG_UID);
        assertThat(finalRule.getCreationTime()).isEqualTo(3000);
        assertThat(newRuleId).isNotEqualTo(ruleId);
    }

    @Test
    public void removeAndAddAutomaticZenRule_recreatedButNotByApp_isNotRestored() {
        // Start with a single rule.
        mZenModeHelper.mConfig.automaticRules.clear();
        mTestClock.setNowMillis(1000);
        AutomaticZenRule rule = new AutomaticZenRule.Builder("Test", CONDITION_ID)
                .setInterruptionFilter(INTERRUPTION_FILTER_PRIORITY)
                .setZenPolicy(new ZenPolicy.Builder().allowRepeatCallers(false).build())
                .build();
        String ruleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), rule, ORIGIN_APP, "add it", CUSTOM_PKG_UID);
        assertThat(mZenModeHelper.getAutomaticZenRule(UserHandle.CURRENT, ruleId, CUSTOM_PKG_UID)
                .getCreationTime()).isEqualTo(1000);

        // User customizes it.
        mTestClock.advanceByMillis(1000);
        AutomaticZenRule userUpdate = new AutomaticZenRule.Builder(rule)
                .setInterruptionFilter(INTERRUPTION_FILTER_ALARMS)
                .setZenPolicy(new ZenPolicy.Builder().allowRepeatCallers(true).build())
                .build();
        mZenModeHelper.updateAutomaticZenRule(UserHandle.CURRENT, ruleId, userUpdate,
                ORIGIN_USER_IN_SYSTEMUI, "userUpdate", SYSTEM_UID);

        // App deletes it.
        mTestClock.advanceByMillis(1000);
        mZenModeHelper.removeAutomaticZenRule(UserHandle.CURRENT, ruleId, ORIGIN_APP, "delete it",
                CUSTOM_PKG_UID);
        assertThat(mZenModeHelper.mConfig.automaticRules).hasSize(0);
        assertThat(mZenModeHelper.mConfig.deletedRules).hasSize(1);

        // User creates it again (unusual case, but ok).
        mTestClock.advanceByMillis(1000);
        String newRuleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), rule, ORIGIN_USER_IN_SYSTEMUI, "add it anew",
                SYSTEM_UID);

        // Verify that the rule was recreated. This means id and creation time are new, and the rule
        // matches the latest data supplied to addAZR.
        AutomaticZenRule finalRule = mZenModeHelper.getAutomaticZenRule(UserHandle.CURRENT,
                newRuleId, CUSTOM_PKG_UID);
        assertThat(finalRule.getCreationTime()).isEqualTo(4000);
        assertThat(newRuleId).isNotEqualTo(ruleId);
        assertThat(finalRule.getInterruptionFilter()).isEqualTo(INTERRUPTION_FILTER_PRIORITY);
        assertThat(finalRule.getZenPolicy().getPriorityCategoryRepeatCallers()).isEqualTo(
                STATE_DISALLOW);

        // Also, we discarded the "deleted rule" since we're not interested in recreating it.
        assertThat(mZenModeHelper.mConfig.deletedRules).hasSize(0);
    }

    @Test
    public void removeAndAddAutomaticZenRule_removedByUser_isNotRestored() {
        // Start with a single rule.
        mZenModeHelper.mConfig.automaticRules.clear();
        mTestClock.setNowMillis(1000);
        AutomaticZenRule rule = new AutomaticZenRule.Builder("Test", CONDITION_ID)
                .setInterruptionFilter(INTERRUPTION_FILTER_PRIORITY)
                .setZenPolicy(new ZenPolicy.Builder().allowRepeatCallers(false).build())
                .build();
        String ruleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), rule, ORIGIN_APP, "add it", CUSTOM_PKG_UID);
        assertThat(mZenModeHelper.getAutomaticZenRule(UserHandle.CURRENT, ruleId,
                CUSTOM_PKG_UID).getCreationTime()).isEqualTo(1000);

        // User customizes it.
        mTestClock.advanceByMillis(1000);
        AutomaticZenRule userUpdate = new AutomaticZenRule.Builder(rule)
                .setInterruptionFilter(INTERRUPTION_FILTER_ALARMS)
                .setZenPolicy(new ZenPolicy.Builder().allowRepeatCallers(true).build())
                .build();
        mZenModeHelper.updateAutomaticZenRule(UserHandle.CURRENT, ruleId, userUpdate,
                ORIGIN_USER_IN_SYSTEMUI, "userUpdate", SYSTEM_UID);

        // User deletes it.
        mTestClock.advanceByMillis(1000);
        mZenModeHelper.removeAutomaticZenRule(UserHandle.CURRENT, ruleId, ORIGIN_USER_IN_SYSTEMUI,
                "delete it", SYSTEM_UID);
        assertThat(mZenModeHelper.mConfig.automaticRules).hasSize(0);
        assertThat(mZenModeHelper.mConfig.deletedRules).hasSize(0);

        // App creates it again.
        mTestClock.advanceByMillis(1000);
        String newRuleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), rule, ORIGIN_APP, "add it again", CUSTOM_PKG_UID);

        // Verify that the rule was recreated. This means id and creation time are new.
        AutomaticZenRule finalRule = mZenModeHelper.getAutomaticZenRule(UserHandle.CURRENT,
                newRuleId, CUSTOM_PKG_UID);
        assertThat(finalRule.getCreationTime()).isEqualTo(4000);
        assertThat(newRuleId).isNotEqualTo(ruleId);
    }

    @Test
    public void removeAndAddAutomaticZenRule_ifChangingComponent_isAllowedAndDoesNotRestore() {
        // Start with a rule.
        mZenModeHelper.mConfig.automaticRules.clear();
        AutomaticZenRule rule = new AutomaticZenRule.Builder("Test", CONDITION_ID)
                .setOwner(new ComponentName("first", "owner"))
                .setInterruptionFilter(INTERRUPTION_FILTER_ALL)
                .build();
        String ruleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), rule, ORIGIN_APP, "add it", CUSTOM_PKG_UID);

        // User customizes it.
        AutomaticZenRule userUpdate = new AutomaticZenRule.Builder(rule)
                .setInterruptionFilter(INTERRUPTION_FILTER_PRIORITY)
                .build();
        mZenModeHelper.updateAutomaticZenRule(UserHandle.CURRENT, ruleId, userUpdate,
                ORIGIN_USER_IN_SYSTEMUI, "userUpdate", SYSTEM_UID);

        // App deletes it. It's preserved for a possible restoration.
        mZenModeHelper.removeAutomaticZenRule(UserHandle.CURRENT, ruleId, ORIGIN_APP, "delete it",
                CUSTOM_PKG_UID);
        assertThat(mZenModeHelper.mConfig.automaticRules).hasSize(0);
        assertThat(mZenModeHelper.mConfig.deletedRules).hasSize(1);

        // App adds it again, but this time with a different owner!
        AutomaticZenRule readdingWithDifferentOwner = new AutomaticZenRule.Builder(rule)
                .setOwner(new ComponentName("second", "owner"))
                .setInterruptionFilter(INTERRUPTION_FILTER_ALARMS)
                .build();
        String newRuleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), readdingWithDifferentOwner, ORIGIN_APP, "add it again",
                CUSTOM_PKG_UID);

        // Verify that the rule was NOT restored:
        assertThat(newRuleId).isNotEqualTo(ruleId);
        AutomaticZenRule finalRule = mZenModeHelper.getAutomaticZenRule(UserHandle.CURRENT,
                newRuleId, CUSTOM_PKG_UID);
        assertThat(finalRule.getInterruptionFilter()).isEqualTo(INTERRUPTION_FILTER_ALARMS);
        assertThat(finalRule.getOwner()).isEqualTo(new ComponentName("second", "owner"));

        // Also, we discarded the "deleted rule" since we found it but decided not to use it.
        assertThat(mZenModeHelper.mConfig.deletedRules).hasSize(0);
    }

    @Test
    public void removeAutomaticZenRule_preservedForRestoringByPackageAndConditionId() {
        mContext.getTestablePermissions().setPermission(Manifest.permission.MANAGE_NOTIFICATIONS,
                PERMISSION_GRANTED); // So that canManageAZR passes although packages don't match.
        mZenModeHelper.mConfig.automaticRules.clear();

        // Start with a bunch of customized rules where conditionUris are not unique.
        String id1 = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, "pkg1",
                new AutomaticZenRule.Builder("Test1", Uri.parse("uri1")).build(),
                ORIGIN_APP,
                "add it", CUSTOM_PKG_UID);
        String id2 = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, "pkg1",
                new AutomaticZenRule.Builder("Test2", Uri.parse("uri2")).build(),
                ORIGIN_APP,
                "add it", CUSTOM_PKG_UID);
        String id3 = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, "pkg1",
                new AutomaticZenRule.Builder("Test3", Uri.parse("uri2")).build(),
                ORIGIN_APP,
                "add it", CUSTOM_PKG_UID);
        String id4 = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, "pkg2",
                new AutomaticZenRule.Builder("Test4", Uri.parse("uri1")).build(),
                ORIGIN_APP,
                "add it", CUSTOM_PKG_UID);
        String id5 = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, "pkg2",
                new AutomaticZenRule.Builder("Test5", Uri.parse("uri1")).build(),
                ORIGIN_APP,
                "add it", CUSTOM_PKG_UID);
        for (ZenRule zenRule : mZenModeHelper.mConfig.automaticRules.values()) {
            zenRule.userModifiedFields = AutomaticZenRule.FIELD_INTERRUPTION_FILTER;
        }

        mZenModeHelper.removeAutomaticZenRule(UserHandle.CURRENT, id1, ORIGIN_APP, "begone",
                CUSTOM_PKG_UID);
        mZenModeHelper.removeAutomaticZenRule(UserHandle.CURRENT, id2, ORIGIN_APP, "begone",
                CUSTOM_PKG_UID);
        mZenModeHelper.removeAutomaticZenRule(UserHandle.CURRENT, id3, ORIGIN_APP, "begone",
                CUSTOM_PKG_UID);
        mZenModeHelper.removeAutomaticZenRule(UserHandle.CURRENT, id4, ORIGIN_APP, "begone",
                CUSTOM_PKG_UID);
        mZenModeHelper.removeAutomaticZenRule(UserHandle.CURRENT, id5, ORIGIN_APP, "begone",
                CUSTOM_PKG_UID);

        assertThat(mZenModeHelper.mConfig.deletedRules.keySet())
                .containsExactly("pkg1|uri1", "pkg1|uri2", "pkg2|uri1");
        assertThat(mZenModeHelper.mConfig.deletedRules.values().stream().map(zr -> zr.name)
                .collect(Collectors.toList()))
                .containsExactly("Test1", "Test3", "Test5");
    }

    @Test
    public void removeAllZenRules_preservedForRestoring() {
        mZenModeHelper.mConfig.automaticRules.clear();

        mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, mContext.getPackageName(),
                new AutomaticZenRule.Builder("Test1", Uri.parse("uri1")).build(),
                ORIGIN_APP,
                "add it", CUSTOM_PKG_UID);
        mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, mContext.getPackageName(),
                new AutomaticZenRule.Builder("Test2", Uri.parse("uri2")).build(),
                ORIGIN_APP,
                "add it", CUSTOM_PKG_UID);

        for (ZenRule zenRule : mZenModeHelper.mConfig.automaticRules.values()) {
            zenRule.userModifiedFields = AutomaticZenRule.FIELD_INTERRUPTION_FILTER;
        }

        mZenModeHelper.removeAutomaticZenRules(UserHandle.CURRENT, mContext.getPackageName(),
                ORIGIN_APP, "begone", CUSTOM_PKG_UID);

        assertThat(mZenModeHelper.mConfig.deletedRules).hasSize(2);
    }

    @Test
    public void removeAllZenRules_fromSystem_deletesPreservedRulesToo() {
        mZenModeHelper.mConfig.automaticRules.clear();

        // Start with deleted rules from 2 different packages.
        Instant now = Instant.ofEpochMilli(1701796461000L);
        ZenRule pkg1Rule = newDeletedZenRule("1", "pkg1", now.minus(1, DAYS), now);
        ZenRule pkg2Rule = newDeletedZenRule("2", "pkg2", now.minus(2, DAYS), now);
        mZenModeHelper.mConfig.deletedRules.put(ZenModeConfig.deletedRuleKey(pkg1Rule), pkg1Rule);
        mZenModeHelper.mConfig.deletedRules.put(ZenModeConfig.deletedRuleKey(pkg2Rule), pkg2Rule);

        mZenModeHelper.removeAutomaticZenRules(UserHandle.CURRENT, "pkg1",
                ORIGIN_SYSTEM, "goodbye pkg1", SYSTEM_UID);

        // Preserved rules from pkg1 are gone; those from pkg2 are still there.
        assertThat(mZenModeHelper.mConfig.deletedRules.values().stream().map(r -> r.pkg)
                .collect(Collectors.toSet())).containsExactly("pkg2");
    }

    @Test
    public void removeAndAddAutomaticZenRule_wasActive_isRestoredAsInactive() {
        // Start with a rule.
        mZenModeHelper.mConfig.automaticRules.clear();
        AutomaticZenRule rule = new AutomaticZenRule.Builder("Test", CONDITION_ID)
                .setConditionId(CONDITION_ID)
                .setInterruptionFilter(INTERRUPTION_FILTER_PRIORITY)
                .build();
        String ruleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), rule, ORIGIN_APP, "add it", CUSTOM_PKG_UID);

        // User customizes it.
        AutomaticZenRule userUpdate = new AutomaticZenRule.Builder(rule)
                .setInterruptionFilter(INTERRUPTION_FILTER_ALARMS)
                .build();
        mZenModeHelper.updateAutomaticZenRule(UserHandle.CURRENT, ruleId, userUpdate,
                ORIGIN_USER_IN_SYSTEMUI, "userUpdate", SYSTEM_UID);
        assertThat(mZenModeHelper.getZenMode()).isEqualTo(ZEN_MODE_OFF);

        // App activates it.
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, ruleId, CONDITION_TRUE,
                ORIGIN_APP, CUSTOM_PKG_UID);
        assertThat(mZenModeHelper.getZenMode()).isEqualTo(ZEN_MODE_ALARMS);

        // App deletes it.
        mZenModeHelper.removeAutomaticZenRule(UserHandle.CURRENT, ruleId, ORIGIN_APP, "delete it",
                CUSTOM_PKG_UID);
        assertThat(mZenModeHelper.mConfig.automaticRules).hasSize(0);
        assertThat(mZenModeHelper.mConfig.deletedRules).hasSize(1);
        assertThat(mZenModeHelper.getZenMode()).isEqualTo(ZEN_MODE_OFF);

        // App adds it again.
        String newRuleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), rule, ORIGIN_APP, "add it again", CUSTOM_PKG_UID);

        // The rule is restored...
        assertThat(newRuleId).isEqualTo(ruleId);
        AutomaticZenRule finalRule = mZenModeHelper.getAutomaticZenRule(UserHandle.CURRENT,
                newRuleId, CUSTOM_PKG_UID);
        assertThat(finalRule.getInterruptionFilter()).isEqualTo(INTERRUPTION_FILTER_ALARMS);

        // ... but it is NOT active
        ZenRule storedRule = mZenModeHelper.mConfig.automaticRules.get(newRuleId);
        assertThat(storedRule.isActive()).isFalse();
        assertThat(storedRule.isTrueOrUnknown()).isFalse();
        assertThat(storedRule.condition).isNull();
        assertThat(mZenModeHelper.getZenMode()).isEqualTo(ZEN_MODE_OFF);
    }

    @Test
    public void removeAndAddAutomaticZenRule_wasSnoozed_isRestoredAsInactive() {
        // Start with a rule.
        mZenModeHelper.mConfig.automaticRules.clear();
        AutomaticZenRule rule = new AutomaticZenRule.Builder("Test", CONDITION_ID)
                .setConditionId(CONDITION_ID)
                .setInterruptionFilter(INTERRUPTION_FILTER_PRIORITY)
                .build();
        String ruleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), rule, ORIGIN_APP, "add it", CUSTOM_PKG_UID);

        // User customizes it.
        AutomaticZenRule userUpdate = new AutomaticZenRule.Builder(rule)
                .setInterruptionFilter(INTERRUPTION_FILTER_ALARMS)
                .build();
        mZenModeHelper.updateAutomaticZenRule(UserHandle.CURRENT, ruleId, userUpdate,
                ORIGIN_USER_IN_SYSTEMUI, "userUpdate", SYSTEM_UID);
        assertThat(mZenModeHelper.getZenMode()).isEqualTo(ZEN_MODE_OFF);

        // App activates it.
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, ruleId, CONDITION_TRUE,
                ORIGIN_APP, CUSTOM_PKG_UID);
        assertThat(mZenModeHelper.getZenMode()).isEqualTo(ZEN_MODE_ALARMS);

        // User snoozes it.
        mZenModeHelper.setManualZenMode(UserHandle.CURRENT, ZEN_MODE_OFF, null, ORIGIN_SYSTEM,
                "snoozing", "systemui", SYSTEM_UID);
        assertThat(mZenModeHelper.getZenMode()).isEqualTo(ZEN_MODE_OFF);

        // App deletes it.
        mZenModeHelper.removeAutomaticZenRule(UserHandle.CURRENT, ruleId, ORIGIN_APP, "delete it",
                CUSTOM_PKG_UID);
        assertThat(mZenModeHelper.mConfig.automaticRules).hasSize(0);
        assertThat(mZenModeHelper.mConfig.deletedRules).hasSize(1);

        // App adds it again.
        String newRuleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), rule, ORIGIN_APP, "add it again", CUSTOM_PKG_UID);

        // The rule is restored...
        assertThat(newRuleId).isEqualTo(ruleId);
        AutomaticZenRule finalRule = mZenModeHelper.getAutomaticZenRule(UserHandle.CURRENT,
                newRuleId, CUSTOM_PKG_UID);
        assertThat(finalRule.getInterruptionFilter()).isEqualTo(INTERRUPTION_FILTER_ALARMS);

        // ... but it is NEITHER active NOR snoozed.
        ZenRule storedRule = mZenModeHelper.mConfig.automaticRules.get(newRuleId);
        assertThat(storedRule.isActive()).isFalse();
        assertThat(storedRule.isTrueOrUnknown()).isFalse();
        assertThat(storedRule.condition).isNull();
        assertThat(storedRule.getConditionOverride()).isEqualTo(OVERRIDE_NONE);
        assertThat(mZenModeHelper.getZenMode()).isEqualTo(ZEN_MODE_OFF);
    }

    @Test
    public void testRuleCleanup() throws Exception {
        Instant now = Instant.ofEpochMilli(1701796461000L);
        Instant yesterday = now.minus(1, DAYS);
        Instant aWeekAgo = now.minus(7, DAYS);
        Instant twoMonthsAgo = now.minus(60, DAYS);
        mTestClock.setNowMillis(now.toEpochMilli());

        when(mPackageManager.getPackageInfo(eq("good_pkg"), anyInt()))
                .thenReturn(new PackageInfo());
        when(mPackageManager.getPackageInfo(eq("bad_pkg"), anyInt()))
                .thenThrow(new PackageManager.NameNotFoundException("bad_pkg is not here"));

        // Set up a config for another user containing:
        ZenModeConfig config = new ZenModeConfig();
        config.user = 42;
        mZenModeHelper.mConfigs.put(42, config);
        // okay rules (not deleted, package exists, with a range of creation dates).
        config.automaticRules.put("ar1", newZenRule("ar1", "good_pkg", now));
        config.automaticRules.put("ar2", newZenRule("ar2", "good_pkg", yesterday));
        config.automaticRules.put("ar3", newZenRule("ar3", "good_pkg", twoMonthsAgo));
        // newish rules for a missing package
        config.automaticRules.put("ar4", newZenRule("ar4", "bad_pkg", yesterday));
        // oldish rules belonging to a missing package
        config.automaticRules.put("ar5", newZenRule("ar5", "bad_pkg", aWeekAgo));
        // rules deleted recently
        config.deletedRules.put("del1",
                newDeletedZenRule("del1", "good_pkg", twoMonthsAgo, yesterday));
        config.deletedRules.put("del2",
                newDeletedZenRule("del2", "good_pkg", twoMonthsAgo, aWeekAgo));
        // rules deleted a long time ago
        config.deletedRules.put("del3",
                newDeletedZenRule("del3", "good_pkg", twoMonthsAgo, twoMonthsAgo));
        // rules for a missing package, created recently and deleted recently
        config.deletedRules.put("del4", newDeletedZenRule("del4", "bad_pkg", yesterday, now));
        // rules for a missing package, created a long time ago and deleted recently
        config.deletedRules.put("del5", newDeletedZenRule("del5", "bad_pkg", twoMonthsAgo, now));
        // rules for a missing package, created a long time ago and deleted a long time ago
        config.deletedRules.put("del6",
                newDeletedZenRule("del6", "bad_pkg", twoMonthsAgo, twoMonthsAgo));

        mZenModeHelper.onUserSwitched(42); // copies config and cleans it up.

        assertThat(mZenModeHelper.mConfig.automaticRules.keySet())
                .containsExactly("ar1", "ar2", "ar3", "ar4");
        assertThat(mZenModeHelper.mConfig.deletedRules.keySet())
                .containsExactly("del1", "del2", "del4");
    }

    @Test
    public void testRuleCleanup_removesNotRecentlyUsedNotModifiedImplicitRules() throws Exception {
        Instant now = Instant.ofEpochMilli(1701796461000L);
        Instant yesterday = now.minus(1, DAYS);
        Instant aWeekAgo = now.minus(7, DAYS);
        Instant twoMonthsAgo = now.minus(60, DAYS);
        Instant aYearAgo = now.minus(365, DAYS);
        mTestClock.setNowMillis(now.toEpochMilli());
        when(mPackageManager.getPackageInfo(anyString(), anyInt())).thenReturn(new PackageInfo());

        // Set up a config to be loaded, containing a bunch of implicit rules
        ZenModeConfig config = new ZenModeConfig();
        config.user = 42;
        mZenModeHelper.mConfigs.put(42, config);
        // used recently
        ZenRule usedRecently1 = newImplicitZenRule("pkg1", aYearAgo, yesterday);
        ZenRule usedRecently2 = newImplicitZenRule("pkg2", aYearAgo, aWeekAgo);
        config.automaticRules.put(usedRecently1.id, usedRecently1);
        config.automaticRules.put(usedRecently2.id, usedRecently2);
        // not used in a long time
        ZenRule longUnused = newImplicitZenRule("pkg3", aYearAgo, twoMonthsAgo);
        config.automaticRules.put(longUnused.id, longUnused);
        // created a long time ago, before lastActivation tracking
        ZenRule oldAndLastUsageUnknown = newImplicitZenRule("pkg4", twoMonthsAgo, null);
        config.automaticRules.put(oldAndLastUsageUnknown.id, oldAndLastUsageUnknown);
        // created a short time ago, before lastActivation tracking
        ZenRule newAndLastUsageUnknown = newImplicitZenRule("pkg5", aWeekAgo, null);
        config.automaticRules.put(newAndLastUsageUnknown.id, newAndLastUsageUnknown);
        // not used in a long time, but was customized by user
        ZenRule longUnusedButCustomized = newImplicitZenRule("pkg6", aYearAgo, twoMonthsAgo);
        longUnusedButCustomized.zenPolicyUserModifiedFields = ZenPolicy.FIELD_CONVERSATIONS;
        config.automaticRules.put(longUnusedButCustomized.id, longUnusedButCustomized);
        // created a long time ago, before lastActivation tracking, and was customized by user
        ZenRule oldAndLastUsageUnknownAndCustomized = newImplicitZenRule("pkg7", twoMonthsAgo,
                null);
        oldAndLastUsageUnknownAndCustomized.userModifiedFields = AutomaticZenRule.FIELD_ICON;
        config.automaticRules.put(oldAndLastUsageUnknownAndCustomized.id,
                oldAndLastUsageUnknownAndCustomized);

        mZenModeHelper.onUserSwitched(42); // copies config and cleans it up.

        // The recently used OR modified OR last-used-unknown rules stay.
        assertThat(mZenModeHelper.mConfig.automaticRules.values())
                .comparingElementsUsing(IGNORE_METADATA)
                .containsExactly(usedRecently1, usedRecently2, oldAndLastUsageUnknown,
                        newAndLastUsageUnknown, longUnusedButCustomized,
                        oldAndLastUsageUnknownAndCustomized);
    }

    @Test
    public void testRuleCleanup_assignsLastActivationToImplicitRules() throws Exception {
        Instant now = Instant.ofEpochMilli(1701796461000L);
        Instant aWeekAgo = now.minus(7, DAYS);
        Instant aYearAgo = now.minus(365, DAYS);
        mTestClock.setNowMillis(now.toEpochMilli());
        when(mPackageManager.getPackageInfo(anyString(), anyInt())).thenReturn(new PackageInfo());

        // Set up a config to be loaded, containing implicit rules.
        ZenModeConfig config = new ZenModeConfig();
        config.user = 42;
        mZenModeHelper.mConfigs.put(42, config);
        // with last activation known
        ZenRule usedRecently = newImplicitZenRule("pkg1", aYearAgo, aWeekAgo);
        config.automaticRules.put(usedRecently.id, usedRecently);
        // created a long time ago, with last activation unknown
        ZenRule oldAndLastUsageUnknown = newImplicitZenRule("pkg4", aYearAgo, null);
        config.automaticRules.put(oldAndLastUsageUnknown.id, oldAndLastUsageUnknown);
        // created a short time ago, with last activation unknown
        ZenRule newAndLastUsageUnknown = newImplicitZenRule("pkg5", aWeekAgo, null);
        config.automaticRules.put(newAndLastUsageUnknown.id, newAndLastUsageUnknown);

        mZenModeHelper.onUserSwitched(42); // copies config and cleans it up.

        // All rules stayed.
        usedRecently = getZenRule(usedRecently.id);
        oldAndLastUsageUnknown = getZenRule(oldAndLastUsageUnknown.id);
        newAndLastUsageUnknown = getZenRule(newAndLastUsageUnknown.id);

        // The rules with an unknown last usage have been assigned a placeholder one.
        assertThat(usedRecently.lastActivation).isEqualTo(aWeekAgo);
        assertThat(oldAndLastUsageUnknown.lastActivation).isEqualTo(now);
        assertThat(newAndLastUsageUnknown.lastActivation).isEqualTo(now);
    }

    private static ZenRule newDeletedZenRule(String id, String pkg, Instant createdAt,
            @NonNull Instant deletedAt) {
        ZenRule rule = newZenRule(id, pkg, createdAt);
        rule.deletionInstant = deletedAt;
        return rule;
    }

    private static ZenRule newImplicitZenRule(String pkg, @NonNull Instant createdAt,
            @Nullable Instant lastActivatedAt) {
        ZenRule implicitRule = newZenRule(implicitRuleId(pkg), pkg, createdAt);
        implicitRule.lastActivation = lastActivatedAt;
        return implicitRule;
    }

    private static ZenRule newZenRule(String id, String pkg, Instant createdAt) {
        ZenRule rule = new ZenRule();
        rule.id = id;
        rule.pkg = pkg;
        rule.creationTime = createdAt.toEpochMilli();
        rule.enabled = true;
        rule.deletionInstant = null;
        // Plus stuff so that isValidAutomaticRule() passes
        rule.name = "Rule " + id;
        rule.conditionId = Uri.parse(rule.name);
        return rule;
    }

    @Test
    public void getAutomaticZenRuleState_ownedRule_returnsRuleState() {
        String id = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(),
                new AutomaticZenRule.Builder("Rule", CONDITION_ID)
                        .setConfigurationActivity(
                                new ComponentName(mContext.getPackageName(), "Blah"))
                        .build(),
                ORIGIN_APP, "reasons", CUSTOM_PKG_UID);

        // Null condition -> STATE_FALSE
        assertThat(mZenModeHelper.getAutomaticZenRuleState(UserHandle.CURRENT, id, CUSTOM_PKG_UID))
                .isEqualTo(Condition.STATE_FALSE);

        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, id, CONDITION_TRUE, ORIGIN_APP,
                CUSTOM_PKG_UID);
        assertThat(mZenModeHelper.getAutomaticZenRuleState(UserHandle.CURRENT, id, CUSTOM_PKG_UID))
                .isEqualTo(Condition.STATE_TRUE);

        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, id, CONDITION_FALSE, ORIGIN_APP,
                CUSTOM_PKG_UID);
        assertThat(mZenModeHelper.getAutomaticZenRuleState(UserHandle.CURRENT, id, CUSTOM_PKG_UID))
                .isEqualTo(Condition.STATE_FALSE);

        mZenModeHelper.removeAutomaticZenRule(UserHandle.CURRENT, id, ORIGIN_APP, "",
                CUSTOM_PKG_UID);
        assertThat(mZenModeHelper.getAutomaticZenRuleState(UserHandle.CURRENT, id, CUSTOM_PKG_UID))
                .isEqualTo(Condition.STATE_UNKNOWN);
    }

    @Test
    public void getAutomaticZenRuleState_notOwnedRule_returnsStateUnknown() {
        // Assume existence of a system-owned rule that is currently ACTIVE.
        ZenRule systemRule = newZenRule("systemRule", "android", Instant.now());
        systemRule.zenMode = ZEN_MODE_ALARMS;
        systemRule.condition = new Condition(systemRule.conditionId, "on", Condition.STATE_TRUE);
        ZenModeConfig config = mZenModeHelper.mConfig.copy();
        config.automaticRules.put(systemRule.id, systemRule);
        mZenModeHelper.setConfig(config, null, ORIGIN_INIT, "", SYSTEM_UID);
        assertThat(mZenModeHelper.getZenMode()).isEqualTo(ZEN_MODE_ALARMS);

        assertThat(mZenModeHelper.getAutomaticZenRuleState(UserHandle.CURRENT, "systemRule",
                CUSTOM_PKG_UID)).isEqualTo(Condition.STATE_UNKNOWN);
    }

    @Test
    public void setAutomaticZenRuleState_idForNotOwnedRule_ignored() {
        // Assume existence of an other-package-owned rule that is currently ACTIVE.
        assertThat(mZenModeHelper.getZenMode()).isEqualTo(ZEN_MODE_OFF);
        ZenRule otherRule = newZenRule("otherRule", "another.package", Instant.now());
        otherRule.zenMode = ZEN_MODE_ALARMS;
        otherRule.condition = new Condition(otherRule.conditionId, "on", Condition.STATE_TRUE);
        ZenModeConfig config = mZenModeHelper.mConfig.copy();
        config.automaticRules.put(otherRule.id, otherRule);
        mZenModeHelper.setConfig(config, null, ORIGIN_INIT, "", SYSTEM_UID);
        assertThat(mZenModeHelper.getZenMode()).isEqualTo(ZEN_MODE_ALARMS);

        // Should be ignored.
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, "otherRule",
                new Condition(otherRule.conditionId, "off", Condition.STATE_FALSE),
                ORIGIN_APP, CUSTOM_PKG_UID);

        assertThat(mZenModeHelper.getZenMode()).isEqualTo(ZEN_MODE_ALARMS);
    }

    @Test
    public void setAutomaticZenRuleStateFromConditionProvider_conditionForNotOwnedRule_ignored() {
        // Assume existence of an other-package-owned rule that is currently ACTIVE.
        assertThat(mZenModeHelper.getZenMode()).isEqualTo(ZEN_MODE_OFF);
        ZenRule otherRule = newZenRule("otherRule", "another.package", Instant.now());
        otherRule.zenMode = ZEN_MODE_ALARMS;
        otherRule.condition = new Condition(otherRule.conditionId, "on", Condition.STATE_TRUE);
        ZenModeConfig config = mZenModeHelper.mConfig.copy();
        config.automaticRules.put(otherRule.id, otherRule);
        mZenModeHelper.setConfig(config, null, ORIGIN_INIT, "", SYSTEM_UID);
        assertThat(mZenModeHelper.getZenMode()).isEqualTo(ZEN_MODE_ALARMS);

        // Should be ignored.
        mZenModeHelper.setAutomaticZenRuleStateFromConditionProvider(UserHandle.CURRENT,
                otherRule.conditionId,
                new Condition(otherRule.conditionId, "off", Condition.STATE_FALSE),
                ORIGIN_APP, CUSTOM_PKG_UID);

        assertThat(mZenModeHelper.getZenMode()).isEqualTo(ZEN_MODE_ALARMS);
    }

    @Test
    public void testCallbacks_policy() throws Exception {
        setupZenConfig();
        assertThat(mZenModeHelper.getNotificationPolicy(UserHandle.CURRENT).allowReminders())
                .isTrue();
        SettableFuture<Policy> futurePolicy = SettableFuture.create();
        mZenModeHelper.addCallback(new ZenModeHelper.Callback() {
            @Override
            public void onPolicyChanged(Policy newPolicy) {
                futurePolicy.set(newPolicy);
            }
        });

        Policy totalSilencePolicy = new Policy(0, 0, 0);
        mZenModeHelper.setNotificationPolicy(UserHandle.CURRENT, totalSilencePolicy, ORIGIN_APP,
                CUSTOM_PKG_UID);

        Policy callbackPolicy = futurePolicy.get(1, TimeUnit.SECONDS);
        assertThat(callbackPolicy.allowReminders()).isFalse();
    }

    @Test
    public void testCallbacks_consolidatedPolicy() throws Exception {
        assertThat(mZenModeHelper.getConsolidatedNotificationPolicy().allowMedia()).isTrue();
        SettableFuture<Policy> futureConsolidatedPolicy = SettableFuture.create();
        mZenModeHelper.addCallback(new ZenModeHelper.Callback() {
            @Override
            public void onConsolidatedPolicyChanged(Policy newConsolidatedPolicy) {
                futureConsolidatedPolicy.set(newConsolidatedPolicy);
            }
        });

        String totalSilenceRuleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(),
                new AutomaticZenRule.Builder("Rule", CONDITION_ID)
                        .setOwner(OWNER)
                        .setInterruptionFilter(INTERRUPTION_FILTER_NONE)
                        .build(),
                ORIGIN_APP, "reasons", 0);
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, totalSilenceRuleId,
                new Condition(CONDITION_ID, "", STATE_TRUE), ORIGIN_APP, CUSTOM_PKG_UID);

        Policy callbackPolicy = futureConsolidatedPolicy.get(1, TimeUnit.SECONDS);
        assertThat(callbackPolicy.allowMedia()).isFalse();
    }

    @Test
    public void applyGlobalZenModeAsImplicitZenRule_createsImplicitRuleAndActivatesIt() {
        mZenModeHelper.mConfig.automaticRules.clear();

        mZenModeHelper.applyGlobalZenModeAsImplicitZenRule(UserHandle.CURRENT, CUSTOM_PKG_NAME,
                CUSTOM_PKG_UID, ZEN_MODE_IMPORTANT_INTERRUPTIONS);

        assertThat(mZenModeHelper.mConfig.automaticRules.values())
                .comparingElementsUsing(IGNORE_METADATA)
                .containsExactly(
                        expectedImplicitRule(CUSTOM_PKG_NAME, ZEN_MODE_IMPORTANT_INTERRUPTIONS,
                                mZenModeHelper.mConfig.getZenPolicy(), // copy of global config
                                true));
    }

    @Test
    public void applyGlobalZenModeAsImplicitZenRule_updatesImplicitRuleAndActivatesIt() {
        mZenModeHelper.mConfig.automaticRules.clear();

        mZenModeHelper.applyGlobalZenModeAsImplicitZenRule(UserHandle.CURRENT, CUSTOM_PKG_NAME,
                CUSTOM_PKG_UID, ZEN_MODE_IMPORTANT_INTERRUPTIONS);
        mZenModeHelper.setManualZenMode(UserHandle.CURRENT, ZEN_MODE_OFF, null, ORIGIN_APP, "test",
                "test", 0);
        assertThat(mZenModeHelper.mConfig.automaticRules).hasSize(1);

        mZenModeHelper.applyGlobalZenModeAsImplicitZenRule(UserHandle.CURRENT, CUSTOM_PKG_NAME,
                CUSTOM_PKG_UID, ZEN_MODE_ALARMS);

        assertThat(mZenModeHelper.mConfig.automaticRules.values())
                .comparingElementsUsing(IGNORE_METADATA)
                .containsExactly(
                        expectedImplicitRule(CUSTOM_PKG_NAME, ZEN_MODE_ALARMS,
                                mZenModeHelper.mConfig.getZenPolicy(), // copy of global config
                                true));
    }

    @Test
    public void applyGlobalZenModeAsImplicitZenRule_ruleCustomized_doesNotUpdateRule() {
        mZenModeHelper.mConfig.automaticRules.clear();
        String pkg = mContext.getPackageName();

        // From app, call "setInterruptionFilter" and create and implicit rule.
        mZenModeHelper.applyGlobalZenModeAsImplicitZenRule(UserHandle.CURRENT, pkg, CUSTOM_PKG_UID,
                ZEN_MODE_IMPORTANT_INTERRUPTIONS);
        String ruleId = getOnlyElement(mZenModeHelper.mConfig.automaticRules.keySet());
        assertThat(getOnlyElement(mZenModeHelper.mConfig.automaticRules.values()).zenMode)
                .isEqualTo(ZEN_MODE_IMPORTANT_INTERRUPTIONS);

        // From user, update that rule's interruption filter.
        AutomaticZenRule rule = mZenModeHelper.getAutomaticZenRule(UserHandle.CURRENT, ruleId,
                SYSTEM_UID);
        AutomaticZenRule userUpdateRule = new AutomaticZenRule.Builder(rule)
                .setInterruptionFilter(INTERRUPTION_FILTER_ALARMS)
                .build();
        mZenModeHelper.updateAutomaticZenRule(UserHandle.CURRENT, ruleId, userUpdateRule,
                ORIGIN_USER_IN_SYSTEMUI, "reason", SYSTEM_UID);

        // From app, call "setInterruptionFilter" again.
        mZenModeHelper.applyGlobalZenModeAsImplicitZenRule(UserHandle.CURRENT, pkg, CUSTOM_PKG_UID,
                ZEN_MODE_NO_INTERRUPTIONS);

        // The app's update was ignored, and the user's update is still current, and the current
        // mode is the one they chose.
        assertThat(getOnlyElement(mZenModeHelper.mConfig.automaticRules.values()).zenMode)
                .isEqualTo(ZEN_MODE_ALARMS);
        assertThat(mZenModeHelper.getZenMode()).isEqualTo(ZEN_MODE_ALARMS);
    }

    @Test
    public void applyGlobalZenModeAsImplicitZenRule_ruleCustomizedButNotFilter_updatesRule() {
        mZenModeHelper.mConfig.automaticRules.clear();
        String pkg = mContext.getPackageName();

        // From app, call "setInterruptionFilter" and create and implicit rule.
        mZenModeHelper.applyGlobalZenModeAsImplicitZenRule(UserHandle.CURRENT, pkg, CUSTOM_PKG_UID,
                ZEN_MODE_IMPORTANT_INTERRUPTIONS);
        String ruleId = getOnlyElement(mZenModeHelper.mConfig.automaticRules.keySet());
        assertThat(getOnlyElement(mZenModeHelper.mConfig.automaticRules.values()).zenMode)
                .isEqualTo(ZEN_MODE_IMPORTANT_INTERRUPTIONS);

        // From user, update something in that rule, but not the interruption filter.
        AutomaticZenRule rule = mZenModeHelper.getAutomaticZenRule(UserHandle.CURRENT, ruleId,
                SYSTEM_UID);
        AutomaticZenRule userUpdateRule = new AutomaticZenRule.Builder(rule)
                .setName("Renamed")
                .build();
        mZenModeHelper.updateAutomaticZenRule(UserHandle.CURRENT, ruleId, userUpdateRule,
                ORIGIN_USER_IN_SYSTEMUI, "reason", SYSTEM_UID);

        // From app, call "setInterruptionFilter" again.
        mZenModeHelper.applyGlobalZenModeAsImplicitZenRule(UserHandle.CURRENT, pkg, CUSTOM_PKG_UID,
                ZEN_MODE_NO_INTERRUPTIONS);

        // The app's update was accepted, and the current mode is the one that they wanted.
        assertThat(getOnlyElement(mZenModeHelper.mConfig.automaticRules.values()).zenMode)
                .isEqualTo(ZEN_MODE_NO_INTERRUPTIONS);
        assertThat(mZenModeHelper.getZenMode()).isEqualTo(ZEN_MODE_NO_INTERRUPTIONS);
    }

    @Test
    public void applyGlobalZenModeAsImplicitZenRule_modeOff_deactivatesImplicitRule() {
        mZenModeHelper.mConfig.automaticRules.clear();
        mZenModeHelper.applyGlobalZenModeAsImplicitZenRule(UserHandle.CURRENT, mPkg, CUSTOM_PKG_UID,
                ZEN_MODE_IMPORTANT_INTERRUPTIONS);
        assertThat(mZenModeHelper.mConfig.automaticRules).hasSize(1);
        assertThat(mZenModeHelper.mConfig.automaticRules.valueAt(0).condition.state)
                .isEqualTo(STATE_TRUE);

        mZenModeHelper.applyGlobalZenModeAsImplicitZenRule(UserHandle.CURRENT, mPkg, CUSTOM_PKG_UID,
                ZEN_MODE_OFF);

        assertThat(mZenModeHelper.mConfig.automaticRules.valueAt(0).condition.state)
                .isEqualTo(STATE_FALSE);
    }

    @Test
    public void applyGlobalZenModeAsImplicitZenRule_modeOffButNoPreviousRule_ignored() {
        mZenModeHelper.mConfig.automaticRules.clear();

        mZenModeHelper.applyGlobalZenModeAsImplicitZenRule(UserHandle.CURRENT, CUSTOM_PKG_NAME,
                CUSTOM_PKG_UID, ZEN_MODE_OFF);

        assertThat(mZenModeHelper.mConfig.automaticRules).isEmpty();
    }

    @Test
    public void applyGlobalZenModeAsImplicitZenRule_update_unsnoozesRule() {
        mZenModeHelper.mConfig.automaticRules.clear();

        mZenModeHelper.applyGlobalZenModeAsImplicitZenRule(UserHandle.CURRENT, CUSTOM_PKG_NAME,
                CUSTOM_PKG_UID, ZEN_MODE_IMPORTANT_INTERRUPTIONS);
        assertThat(mZenModeHelper.mConfig.automaticRules).hasSize(1);
        assertThat(mZenModeHelper.mConfig.automaticRules.valueAt(0).getConditionOverride())
                .isEqualTo(OVERRIDE_NONE);

        mZenModeHelper.setManualZenMode(UserHandle.CURRENT, ZEN_MODE_OFF, null, ORIGIN_APP, "test",
                "test", 0);
        assertThat(mZenModeHelper.mConfig.automaticRules.valueAt(0).getConditionOverride())
                .isEqualTo(OVERRIDE_DEACTIVATE);

        mZenModeHelper.applyGlobalZenModeAsImplicitZenRule(UserHandle.CURRENT, CUSTOM_PKG_NAME,
                CUSTOM_PKG_UID, ZEN_MODE_ALARMS);

        assertThat(mZenModeHelper.mConfig.automaticRules.valueAt(0).getConditionOverride())
                .isEqualTo(OVERRIDE_NONE);
        assertThat(mZenModeHelper.mConfig.automaticRules.valueAt(0).condition.state)
                .isEqualTo(STATE_TRUE);
    }

    @Test
    public void applyGlobalZenModeAsImplicitZenRule_again_refreshesRuleName() {
        mZenModeHelper.mConfig.automaticRules.clear();
        mZenModeHelper.applyGlobalZenModeAsImplicitZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), CUSTOM_PKG_UID, ZEN_MODE_IMPORTANT_INTERRUPTIONS);
        assertThat(mZenModeHelper.mConfig.automaticRules).hasSize(1);
        assertThat(mZenModeHelper.mConfig.automaticRules.valueAt(0).name)
                .isEqualTo("Do Not Disturb (" + CUSTOM_APP_LABEL + ")");
        // "Break" the rule name to check that applying again restores it.
        mZenModeHelper.mConfig.automaticRules.valueAt(0).name = "BOOM!";

        mZenModeHelper.applyGlobalZenModeAsImplicitZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), CUSTOM_PKG_UID, ZEN_MODE_ALARMS);

        assertThat(mZenModeHelper.mConfig.automaticRules.valueAt(0).name)
                .isEqualTo("Do Not Disturb (" + CUSTOM_APP_LABEL + ")");
    }

    @Test
    public void applyGlobalZenModeAsImplicitZenRule_again_doesNotChangeCustomizedRuleName() {
        mZenModeHelper.mConfig.automaticRules.clear();
        mZenModeHelper.applyGlobalZenModeAsImplicitZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), CUSTOM_PKG_UID, ZEN_MODE_IMPORTANT_INTERRUPTIONS);
        assertThat(mZenModeHelper.mConfig.automaticRules).hasSize(1);
        assertThat(mZenModeHelper.mConfig.automaticRules.valueAt(0).name)
                .isEqualTo("Do Not Disturb (" + CUSTOM_APP_LABEL + ")");
        String ruleId = ZenModeConfig.implicitRuleId(mContext.getPackageName());

        // User chooses a new name.
        AutomaticZenRule azr = mZenModeHelper.getAutomaticZenRule(UserHandle.CURRENT, ruleId,
                SYSTEM_UID);
        mZenModeHelper.updateAutomaticZenRule(UserHandle.CURRENT, ruleId,
                new AutomaticZenRule.Builder(azr).setName("User chose this").build(),
                ORIGIN_USER_IN_SYSTEMUI, "reason", SYSTEM_UID);

        // App triggers the rule again.
        mZenModeHelper.applyGlobalZenModeAsImplicitZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), CUSTOM_PKG_UID, ZEN_MODE_ALARMS);

        assertThat(mZenModeHelper.mConfig.automaticRules.valueAt(0).name)
                .isEqualTo("User chose this");
    }

    @Test
    public void applyGlobalPolicyAsImplicitZenRule_createsImplicitRule() {
        mZenModeHelper.mConfig.automaticRules.clear();

        Policy policy = new Policy(PRIORITY_CATEGORY_CALLS | PRIORITY_CATEGORY_CONVERSATIONS,
                PRIORITY_SENDERS_CONTACTS, PRIORITY_SENDERS_STARRED,
                Policy.getAllSuppressedVisualEffects(), CONVERSATION_SENDERS_IMPORTANT);
        mZenModeHelper.applyGlobalPolicyAsImplicitZenRule(UserHandle.CURRENT, CUSTOM_PKG_NAME,
                CUSTOM_PKG_UID, policy);

        ZenPolicy expectedZenPolicy = new ZenPolicy.Builder()
                .disallowAllSounds()
                .allowCalls(PEOPLE_TYPE_CONTACTS)
                .allowConversations(CONVERSATION_SENDERS_IMPORTANT)
                .hideAllVisualEffects()
                .allowPriorityChannels(true)
                .build();
        assertThat(mZenModeHelper.mConfig.automaticRules.values())
                .comparingElementsUsing(IGNORE_METADATA)
                .containsExactly(
                        expectedImplicitRule(CUSTOM_PKG_NAME, ZEN_MODE_IMPORTANT_INTERRUPTIONS,
                                expectedZenPolicy, /* conditionActive= */ null));
    }

    @Test
    public void applyGlobalPolicyAsImplicitZenRule_updatesImplicitRule() {
        mZenModeHelper.mConfig.automaticRules.clear();

        Policy original = new Policy(PRIORITY_CATEGORY_CALLS | PRIORITY_CATEGORY_CONVERSATIONS,
                PRIORITY_SENDERS_CONTACTS, PRIORITY_SENDERS_STARRED,
                Policy.getAllSuppressedVisualEffects(), CONVERSATION_SENDERS_IMPORTANT);
        mZenModeHelper.applyGlobalPolicyAsImplicitZenRule(UserHandle.CURRENT, CUSTOM_PKG_NAME,
                CUSTOM_PKG_UID, original);

        // Change priorityCallSenders: contacts -> starred.
        Policy updated = new Policy(PRIORITY_CATEGORY_CALLS | PRIORITY_CATEGORY_CONVERSATIONS,
                PRIORITY_SENDERS_STARRED, PRIORITY_SENDERS_STARRED,
                Policy.getAllSuppressedVisualEffects(), CONVERSATION_SENDERS_IMPORTANT);
        mZenModeHelper.applyGlobalPolicyAsImplicitZenRule(UserHandle.CURRENT, CUSTOM_PKG_NAME,
                CUSTOM_PKG_UID, updated);

        ZenPolicy expectedZenPolicy = new ZenPolicy.Builder()
                .disallowAllSounds()
                .allowCalls(PEOPLE_TYPE_STARRED)
                .allowConversations(CONVERSATION_SENDERS_IMPORTANT)
                .hideAllVisualEffects()
                .allowPriorityChannels(true)
                .build();
        assertThat(mZenModeHelper.mConfig.automaticRules.values())
                .comparingElementsUsing(IGNORE_METADATA)
                .containsExactly(
                        expectedImplicitRule(CUSTOM_PKG_NAME, ZEN_MODE_IMPORTANT_INTERRUPTIONS,
                                expectedZenPolicy, /* conditionActive= */ null));
    }

    @Test
    public void applyGlobalPolicyAsImplicitZenRule_ruleCustomized_doesNotUpdateRule() {
        mZenModeHelper.mConfig.automaticRules.clear();
        String pkg = mContext.getPackageName();

        // From app, call "setNotificationPolicy" and create and implicit rule.
        Policy originalPolicy = new Policy(PRIORITY_CATEGORY_MEDIA, 0, 0);
        mZenModeHelper.applyGlobalPolicyAsImplicitZenRule(UserHandle.CURRENT, pkg, CUSTOM_PKG_UID,
                originalPolicy);
        String ruleId = getOnlyElement(mZenModeHelper.mConfig.automaticRules.keySet());

        // Store this for checking later.
        ZenPolicy originalEffectiveZenPolicy = mZenModeHelper.mConfig.automaticRules.get(ruleId)
                .zenPolicy.copy();

        // From user, update that rule's policy.
        AutomaticZenRule rule = mZenModeHelper.getAutomaticZenRule(UserHandle.CURRENT, ruleId,
                SYSTEM_UID);
        ZenPolicy userUpdateZenPolicy = new ZenPolicy.Builder().disallowAllSounds()
                .allowAlarms(true).build();
        AutomaticZenRule userUpdateRule = new AutomaticZenRule.Builder(rule)
                .setZenPolicy(userUpdateZenPolicy)
                .build();
        mZenModeHelper.updateAutomaticZenRule(UserHandle.CURRENT, ruleId, userUpdateRule,
                ORIGIN_USER_IN_SYSTEMUI, "reason", SYSTEM_UID);

        // From app, call "setNotificationPolicy" again.
        Policy appUpdatePolicy = new Policy(PRIORITY_CATEGORY_SYSTEM, 0, 0);
        mZenModeHelper.applyGlobalPolicyAsImplicitZenRule(UserHandle.CURRENT, pkg, CUSTOM_PKG_UID,
                appUpdatePolicy);

        // The app's update was ignored, and the user's update is still current.
        assertThat(mZenModeHelper.mConfig.automaticRules.values())
                .comparingElementsUsing(IGNORE_METADATA)
                .containsExactly(
                        expectedImplicitRule(pkg, ZEN_MODE_IMPORTANT_INTERRUPTIONS,
                                // the final policy for the rule should contain the user's update
                                // overlaid on top of the original existing policy.
                                originalEffectiveZenPolicy.overwrittenWith(userUpdateZenPolicy),
                                /* conditionActive= */ null));
    }

    @Test
    public void applyGlobalPolicyAsImplicitZenRule_ruleCustomizedButNotZenPolicy_updatesRule() {
        mZenModeHelper.mConfig.automaticRules.clear();
        String pkg = mContext.getPackageName();

        // From app, call "setNotificationPolicy" and create and implicit rule.
        Policy originalPolicy = new Policy(PRIORITY_CATEGORY_MEDIA, 0, 0);
        mZenModeHelper.applyGlobalPolicyAsImplicitZenRule(UserHandle.CURRENT, pkg, CUSTOM_PKG_UID,
                originalPolicy);
        String ruleId = getOnlyElement(mZenModeHelper.mConfig.automaticRules.keySet());

        // Store this for checking later.
        ZenPolicy originalEffectiveZenPolicy = mZenModeHelper.mConfig.automaticRules.get(ruleId)
                .zenPolicy.copy();

        // From user, update something in that rule, but not the ZenPolicy.
        AutomaticZenRule rule = mZenModeHelper.getAutomaticZenRule(UserHandle.CURRENT, ruleId,
                SYSTEM_UID);
        AutomaticZenRule userUpdateRule = new AutomaticZenRule.Builder(rule)
                .setName("Rule renamed, not touching policy")
                .build();
        mZenModeHelper.updateAutomaticZenRule(UserHandle.CURRENT, ruleId, userUpdateRule,
                ORIGIN_USER_IN_SYSTEMUI, "reason", SYSTEM_UID);

        // From app, call "setNotificationPolicy" again.
        Policy appUpdatePolicy = new Policy(PRIORITY_CATEGORY_SYSTEM, 0, 0);
        mZenModeHelper.applyGlobalPolicyAsImplicitZenRule(UserHandle.CURRENT, pkg, CUSTOM_PKG_UID,
                appUpdatePolicy);

        // The app's update was applied.
        ZenPolicy appsSecondZenPolicy = new ZenPolicy.Builder()
                .disallowAllSounds()
                .allowSystem(true)
                .allowPriorityChannels(true)
                .build();
        assertThat(getOnlyElement(mZenModeHelper.mConfig.automaticRules.values()).zenPolicy)
                .isEqualTo(originalEffectiveZenPolicy.overwrittenWith(appsSecondZenPolicy));
    }

    @Test
    public void applyGlobalPolicyAsImplicitZenRule_again_refreshesRuleName() {
        mZenModeHelper.mConfig.automaticRules.clear();
        mZenModeHelper.applyGlobalPolicyAsImplicitZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), CUSTOM_PKG_UID, new Policy(0, 0, 0));
        assertThat(mZenModeHelper.mConfig.automaticRules).hasSize(1);
        assertThat(mZenModeHelper.mConfig.automaticRules.valueAt(0).name)
                .isEqualTo("Do Not Disturb (" + CUSTOM_APP_LABEL + ")");
        // "Break" the rule name to check that updating it again restores it.
        mZenModeHelper.mConfig.automaticRules.valueAt(0).name = "BOOM!";

        mZenModeHelper.applyGlobalPolicyAsImplicitZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), CUSTOM_PKG_UID, new Policy(0, 0, 0));

        assertThat(mZenModeHelper.mConfig.automaticRules.valueAt(0).name)
                .isEqualTo("Do Not Disturb (" + CUSTOM_APP_LABEL + ")");
    }

    @Test
    public void applyGlobalPolicyAsImplicitZenRule_again_doesNotChangeCustomizedRuleName() {
        mZenModeHelper.mConfig.automaticRules.clear();
        mZenModeHelper.applyGlobalPolicyAsImplicitZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), CUSTOM_PKG_UID, new Policy(0, 0, 0));
        assertThat(mZenModeHelper.mConfig.automaticRules).hasSize(1);
        assertThat(mZenModeHelper.mConfig.automaticRules.valueAt(0).name)
                .isEqualTo("Do Not Disturb (" + CUSTOM_APP_LABEL + ")");
        String ruleId = ZenModeConfig.implicitRuleId(mContext.getPackageName());

        // User chooses a new name.
        AutomaticZenRule azr = mZenModeHelper.getAutomaticZenRule(UserHandle.CURRENT, ruleId,
                SYSTEM_UID);
        mZenModeHelper.updateAutomaticZenRule(UserHandle.CURRENT, ruleId,
                new AutomaticZenRule.Builder(azr).setName("User chose this").build(),
                ORIGIN_USER_IN_SYSTEMUI, "reason", SYSTEM_UID);

        // App updates the implicit rule again.
        mZenModeHelper.applyGlobalPolicyAsImplicitZenRule(UserHandle.CURRENT,
                mContext.getPackageName(), CUSTOM_PKG_UID, new Policy(0, 0, 0));

        assertThat(mZenModeHelper.mConfig.automaticRules.valueAt(0).name)
                .isEqualTo("User chose this");
    }

    @Test
    public void getNotificationPolicyFromImplicitZenRule_returnsSetPolicy() {
        int priorityCategories = PRIORITY_CATEGORY_CALLS | PRIORITY_CATEGORY_CONVERSATIONS;
        Policy writtenPolicy = (splitSoundVibrationForNotificationBreakthrough())
                ? new Policy(priorityCategories,
                        PRIORITY_SENDERS_CONTACTS, PRIORITY_SENDERS_STARRED,
                        Policy.getAllSuppressedVisualEffects(), STATE_FALSE,
                        CONVERSATION_SENDERS_IMPORTANT, priorityCategories,
                        priorityCategories)
                : new Policy(priorityCategories, PRIORITY_SENDERS_CONTACTS,
                        PRIORITY_SENDERS_STARRED, Policy.getAllSuppressedVisualEffects(),
                        STATE_FALSE, CONVERSATION_SENDERS_IMPORTANT);
        mZenModeHelper.applyGlobalPolicyAsImplicitZenRule(UserHandle.CURRENT, CUSTOM_PKG_NAME,
                CUSTOM_PKG_UID, writtenPolicy);

        Policy readPolicy = mZenModeHelper.getNotificationPolicyFromImplicitZenRule(
                UserHandle.CURRENT, CUSTOM_PKG_NAME);

        assertThat(readPolicy).isEqualTo(writtenPolicy);
    }

    @Test
    @EnableFlags(android.service.notification.Flags
            .FLAG_SPLIT_SOUND_VIBRATION_FOR_NOTIFICATION_BREAKTHROUGH)
    public void
    getNotificationPolicyFromImplicitZenRule_returnsSetPolicy_splitSoundVibration_defaultCtor() {
        int priorityCategories = PRIORITY_CATEGORY_CALLS | PRIORITY_CATEGORY_CONVERSATIONS;
        Policy writtenPolicy = new Policy(priorityCategories,
                PRIORITY_SENDERS_CONTACTS, PRIORITY_SENDERS_STARRED,
                Policy.getAllSuppressedVisualEffects(), STATE_FALSE,
                CONVERSATION_SENDERS_IMPORTANT);
        mZenModeHelper.applyGlobalPolicyAsImplicitZenRule(UserHandle.CURRENT, CUSTOM_PKG_NAME,
                CUSTOM_PKG_UID, writtenPolicy);

        Policy readPolicy = mZenModeHelper.getNotificationPolicyFromImplicitZenRule(
                UserHandle.CURRENT, CUSTOM_PKG_NAME);

        Policy expectedPolicy = new Policy(priorityCategories,
                PRIORITY_SENDERS_CONTACTS, PRIORITY_SENDERS_STARRED,
                Policy.getAllSuppressedVisualEffects(), STATE_FALSE,
                CONVERSATION_SENDERS_IMPORTANT, priorityCategories,
                priorityCategories);

        assertThat(readPolicy).isEqualTo(expectedPolicy);
    }

    @Test
    public void getNotificationPolicyFromImplicitZenRule_noImplicitRule_returnsGlobalPolicy() {
        Policy policy = new Policy(PRIORITY_CATEGORY_CALLS, PRIORITY_SENDERS_STARRED, 0);
        mZenModeHelper.setNotificationPolicy(UserHandle.CURRENT, policy, ORIGIN_APP,
                CUSTOM_PKG_UID);

        Policy readPolicy = mZenModeHelper.getNotificationPolicyFromImplicitZenRule(
                UserHandle.CURRENT, CUSTOM_PKG_NAME);

        assertThat(readPolicy).isNotNull();
        assertThat(readPolicy.allowCalls()).isTrue();
        assertThat(readPolicy.allowConversations()).isFalse();
    }

    @Test
    public void addRule_iconIdWithResourceNameTooLong_ignoresIcon() {
        int resourceId = 999;
        String veryLongResourceName = "com.android.server.notification:drawable/"
                + "omg_this_is_one_long_resource_name".repeat(100);
        mContext.getOrCreateTestableResources().addResourceNameOverride(
                resourceId, veryLongResourceName);
        mContext.getOrCreateTestableResources().addIdentifierOverride(
                veryLongResourceName, resourceId);

        String ruleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT,
                mContext.getPackageName(),
                new AutomaticZenRule.Builder("Rule", CONDITION_ID).setIconResId(resourceId).build(),
                ORIGIN_APP, "reason", CUSTOM_PKG_UID);
        AutomaticZenRule storedRule = mZenModeHelper.getAutomaticZenRule(UserHandle.CURRENT,
                ruleId, CUSTOM_PKG_UID);

        assertThat(storedRule.getIconResId()).isEqualTo(0);
    }

    @Test
    public void addRule_secondaryUser_looksUpIconInSecondaryUserContext() throws Exception {
        int userId = 10;
        UserHandle userHandle = UserHandle.of(userId);
        mZenModeHelper.onUserSwitched(userId);

        int resourceId = 555;
        String resourceName = "com.android.server.notification:drawable/secondary_user_icon";

        Context userContext = mock(Context.class);
        PackageManager userPm = mock(PackageManager.class);
        Resources userRes = mock(Resources.class);

        doReturn(userContext).when(mContext).createContextAsUser(eq(userHandle), anyInt());
        when(userContext.getPackageManager()).thenReturn(userPm);
        when(userPm.getResourcesForApplication(anyString())).thenReturn(userRes);
        when(userRes.getResourceName(resourceId)).thenReturn(resourceName);
        when(userRes.getIdentifier(eq(resourceName), any(), any())).thenReturn(resourceId);

        String ruleId = mZenModeHelper.addAutomaticZenRule(userHandle,
                mContext.getPackageName(),
                new AutomaticZenRule.Builder("Rule", CONDITION_ID).setIconResId(resourceId).build(),
                ORIGIN_APP, "reason", CUSTOM_PKG_UID);
        AutomaticZenRule storedRule = mZenModeHelper.getAutomaticZenRule(userHandle,
                ruleId, CUSTOM_PKG_UID);

        assertThat(storedRule).isNotNull();
        assertThat(storedRule.getIconResId()).isEqualTo(resourceId);
        verify(mContext, atLeastOnce()).createContextAsUser(eq(userHandle), anyInt());
        verify(userPm, atLeastOnce()).getResourcesForApplication(eq(mContext.getPackageName()));
    }

    @Test
    public void setManualZenRuleDeviceEffects_noPreexistingMode() {
        ZenDeviceEffects effects = new ZenDeviceEffects.Builder()
                .setShouldDimWallpaper(true)
                .build();
        mZenModeHelper.setManualZenRuleDeviceEffects(UserHandle.CURRENT, effects,
                ORIGIN_USER_IN_SYSTEMUI, "settings", SYSTEM_UID);

        assertThat(mZenModeHelper.getConfig().manualRule).isNotNull();
        assertThat(mZenModeHelper.getConfig().isManualActive()).isFalse();
        assertThat(mZenModeHelper.getConfig().manualRule.zenDeviceEffects).isEqualTo(effects);
    }

    @Test
    public void setManualZenRuleDeviceEffects_preexistingMode() {
        mZenModeHelper.setManualZenMode(UserHandle.CURRENT, ZEN_MODE_OFF, Uri.EMPTY,
                ORIGIN_USER_IN_SYSTEMUI, "create manual rule", "settings", SYSTEM_UID);

        ZenDeviceEffects effects = new ZenDeviceEffects.Builder()
                .setShouldDimWallpaper(true)
                .build();
        mZenModeHelper.setManualZenRuleDeviceEffects(UserHandle.CURRENT, effects,
                ORIGIN_USER_IN_SYSTEMUI, "settings", SYSTEM_UID);

        assertThat(mZenModeHelper.getConfig().manualRule).isNotNull();
        assertThat(mZenModeHelper.getConfig().isManualActive()).isFalse();
        assertThat(mZenModeHelper.getConfig().manualRule.zenDeviceEffects).isEqualTo(effects);
    }

    @Test
    public void addAutomaticZenRule_startsDisabled_recordsDisabledOrigin() {
        AutomaticZenRule startsDisabled = new AutomaticZenRule.Builder("Rule", Uri.EMPTY)
                .setOwner(new ComponentName(mPkg, "SomeProvider"))
                .setEnabled(false)
                .build();

        String ruleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, mPkg, startsDisabled,
                ORIGIN_APP,
                "new", CUSTOM_PKG_UID);

        assertThat(mZenModeHelper.mConfig.automaticRules.get(ruleId).disabledOrigin).isEqualTo(
                ORIGIN_APP);
    }

    @Test
    public void updateAutomaticZenRule_disabling_recordsDisabledOrigin() {
        AutomaticZenRule startsEnabled = new AutomaticZenRule.Builder("Rule", Uri.EMPTY)
                .setOwner(new ComponentName(mPkg, "SomeProvider"))
                .setEnabled(true)
                .build();
        String ruleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, mPkg, startsEnabled,
                ORIGIN_APP,
                "new", CUSTOM_PKG_UID);
        assertThat(mZenModeHelper.mConfig.automaticRules.get(ruleId).disabledOrigin).isEqualTo(
                ORIGIN_UNKNOWN);

        AutomaticZenRule nowDisabled = new AutomaticZenRule.Builder(startsEnabled)
                .setEnabled(false)
                .build();
        mZenModeHelper.updateAutomaticZenRule(UserHandle.CURRENT, ruleId, nowDisabled,
                ORIGIN_USER_IN_SYSTEMUI, "off", SYSTEM_UID);

        assertThat(mZenModeHelper.mConfig.automaticRules.get(ruleId).disabledOrigin).isEqualTo(
                ORIGIN_USER_IN_SYSTEMUI);
    }

    @Test
    public void updateAutomaticZenRule_keepingDisabled_preservesPreviousDisabledOrigin() {
        AutomaticZenRule startsEnabled = new AutomaticZenRule.Builder("Rule", Uri.EMPTY)
                .setOwner(new ComponentName(mPkg, "SomeProvider"))
                .setEnabled(true)
                .build();
        String ruleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, mPkg, startsEnabled,
                ORIGIN_APP,
                "new", CUSTOM_PKG_UID);
        AutomaticZenRule nowDisabled = new AutomaticZenRule.Builder(startsEnabled)
                .setEnabled(false)
                .build();
        mZenModeHelper.updateAutomaticZenRule(UserHandle.CURRENT, ruleId, nowDisabled,
                ORIGIN_USER_IN_SYSTEMUI, "off", SYSTEM_UID);
        assertThat(mZenModeHelper.mConfig.automaticRules.get(ruleId).disabledOrigin).isEqualTo(
                ORIGIN_USER_IN_SYSTEMUI);

        // Now update it again, for an unrelated reason with a different origin.
        AutomaticZenRule nowRenamed = new AutomaticZenRule.Builder(nowDisabled)
                .setName("Fancy pants rule")
                .build();
        mZenModeHelper.updateAutomaticZenRule(UserHandle.CURRENT, ruleId, nowRenamed, ORIGIN_APP,
                "update", CUSTOM_PKG_UID);

        // Identity of the disabler is preserved.
        assertThat(mZenModeHelper.mConfig.automaticRules.get(ruleId).disabledOrigin).isEqualTo(
                ORIGIN_USER_IN_SYSTEMUI);
    }

    @Test
    public void updateAutomaticZenRule_enabling_clearsDisabledOrigin() {
        AutomaticZenRule startsEnabled = new AutomaticZenRule.Builder("Rule", Uri.EMPTY)
                .setOwner(new ComponentName(mPkg, "SomeProvider"))
                .setEnabled(true)
                .build();
        String ruleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, mPkg, startsEnabled,
                ORIGIN_APP,
                "new", CUSTOM_PKG_UID);
        AutomaticZenRule nowDisabled = new AutomaticZenRule.Builder(startsEnabled)
                .setEnabled(false)
                .build();
        mZenModeHelper.updateAutomaticZenRule(UserHandle.CURRENT, ruleId, nowDisabled,
                ORIGIN_USER_IN_SYSTEMUI, "off", SYSTEM_UID);
        assertThat(mZenModeHelper.mConfig.automaticRules.get(ruleId).disabledOrigin).isEqualTo(
                ORIGIN_USER_IN_SYSTEMUI);

        // Now enable it again
        AutomaticZenRule nowEnabled = new AutomaticZenRule.Builder(nowDisabled)
                .setEnabled(true)
                .build();
        mZenModeHelper.updateAutomaticZenRule(UserHandle.CURRENT, ruleId, nowEnabled, ORIGIN_APP,
                "on", CUSTOM_PKG_UID);

        // Identity of the disabler was cleared.
        assertThat(mZenModeHelper.mConfig.automaticRules.get(ruleId).disabledOrigin).isEqualTo(
                ORIGIN_UNKNOWN);
    }

    @Test
    public void setAutomaticZenRuleState_manualActivation_appliesOverride() {
        AutomaticZenRule rule = new AutomaticZenRule.Builder("Rule", Uri.parse("cond"))
                .setPackage(mPkg)
                .build();
        String ruleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, mPkg, rule,
                ORIGIN_APP, "adding", CUSTOM_PKG_UID);

        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, ruleId,
                new Condition(rule.getConditionId(), "manual-on", STATE_TRUE, SOURCE_USER_ACTION),
                ORIGIN_USER_IN_SYSTEMUI, SYSTEM_UID);

        ZenRule zenRule = mZenModeHelper.mConfig.automaticRules.get(ruleId);
        assertThat(zenRule.getConditionOverride()).isEqualTo(OVERRIDE_ACTIVATE);
        assertThat(zenRule.condition).isNull();
    }

    @Test
    public void setAutomaticZenRuleState_manualActivationAndThenDeactivation_removesOverride() {
        AutomaticZenRule rule = new AutomaticZenRule.Builder("Rule", Uri.parse("cond"))
                .setPackage(mPkg)
                .build();
        String ruleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, mPkg, rule,
                ORIGIN_APP, "adding", CUSTOM_PKG_UID);
        Condition autoOn = new Condition(rule.getConditionId(), "auto-on", STATE_TRUE,
                SOURCE_CONTEXT);
        ZenRule zenRule;

        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, ruleId,
                new Condition(rule.getConditionId(), "manual-on", STATE_TRUE, SOURCE_USER_ACTION),
                ORIGIN_USER_IN_SYSTEMUI, SYSTEM_UID);
        zenRule = mZenModeHelper.mConfig.automaticRules.get(ruleId);
        assertThat(zenRule.isActive()).isTrue();
        assertThat(zenRule.getConditionOverride()).isEqualTo(OVERRIDE_ACTIVATE);
        assertThat(zenRule.condition).isNull();

        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, ruleId,
                new Condition(rule.getConditionId(), "manual-off", STATE_FALSE, SOURCE_USER_ACTION),
                ORIGIN_USER_IN_SYSTEMUI, SYSTEM_UID);
        zenRule = mZenModeHelper.mConfig.automaticRules.get(ruleId);
        assertThat(zenRule.isActive()).isFalse();
        assertThat(zenRule.getConditionOverride()).isEqualTo(OVERRIDE_NONE);
        assertThat(zenRule.condition).isNull();

        // Bonus check: app has resumed control over the rule and can now turn it on.
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, ruleId, autoOn, ORIGIN_APP,
                CUSTOM_PKG_UID);
        zenRule = mZenModeHelper.mConfig.automaticRules.get(ruleId);
        assertThat(zenRule.isActive()).isTrue();
        assertThat(zenRule.getConditionOverride()).isEqualTo(OVERRIDE_NONE);
        assertThat(zenRule.condition).isEqualTo(autoOn);
    }

    @Test
    public void setAutomaticZenRuleState_manualDeactivationAndThenReactivation_removesOverride() {
        AutomaticZenRule rule = new AutomaticZenRule.Builder("Rule", Uri.parse("cond"))
                .setPackage(mPkg)
                .build();
        String ruleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, mPkg, rule,
                ORIGIN_APP, "adding", CUSTOM_PKG_UID);
        Condition autoOn = new Condition(rule.getConditionId(), "auto-on", STATE_TRUE,
                SOURCE_CONTEXT);
        Condition autoOff = new Condition(rule.getConditionId(), "auto-off", STATE_FALSE,
                SOURCE_CONTEXT);
        ZenRule zenRule;

        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, ruleId, autoOn, ORIGIN_APP,
                CUSTOM_PKG_UID);
        zenRule = mZenModeHelper.mConfig.automaticRules.get(ruleId);
        assertThat(zenRule.isActive()).isTrue();
        assertThat(zenRule.getConditionOverride()).isEqualTo(OVERRIDE_NONE);
        assertThat(zenRule.condition).isEqualTo(autoOn);

        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, ruleId,
                new Condition(rule.getConditionId(), "manual-off", STATE_FALSE, SOURCE_USER_ACTION),
                ORIGIN_USER_IN_SYSTEMUI, SYSTEM_UID);
        zenRule = mZenModeHelper.mConfig.automaticRules.get(ruleId);
        assertThat(zenRule.isActive()).isFalse();
        assertThat(zenRule.getConditionOverride()).isEqualTo(OVERRIDE_DEACTIVATE);
        assertThat(zenRule.condition).isEqualTo(autoOn);

        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, ruleId,
                new Condition(rule.getConditionId(), "manual-on", STATE_TRUE, SOURCE_USER_ACTION),
                ORIGIN_USER_IN_SYSTEMUI, SYSTEM_UID);
        zenRule = mZenModeHelper.mConfig.automaticRules.get(ruleId);
        assertThat(zenRule.isActive()).isTrue();
        assertThat(zenRule.getConditionOverride()).isEqualTo(OVERRIDE_NONE);
        assertThat(zenRule.condition).isEqualTo(autoOn);

        // Bonus check: app has resumed control over the rule and can now turn it off.
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, ruleId, autoOff, ORIGIN_APP,
                CUSTOM_PKG_UID);
        zenRule = mZenModeHelper.mConfig.automaticRules.get(ruleId);
        assertThat(zenRule.isActive()).isFalse();
        assertThat(zenRule.getConditionOverride()).isEqualTo(OVERRIDE_NONE);
        assertThat(zenRule.condition).isEqualTo(autoOff);
    }

    @Test
    public void setAutomaticZenRuleState_manualDeactivation_appliesOverride() {
        AutomaticZenRule rule = new AutomaticZenRule.Builder("Rule", Uri.parse("cond"))
                .setPackage(mPkg)
                .build();
        String ruleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, mPkg, rule,
                ORIGIN_APP, "adding", CUSTOM_PKG_UID);

        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, ruleId,
                new Condition(rule.getConditionId(), "auto-on", STATE_TRUE, SOURCE_CONTEXT),
                ORIGIN_APP, CUSTOM_PKG_UID);
        ZenRule zenRuleOn = mZenModeHelper.mConfig.automaticRules.get(ruleId);
        assertThat(zenRuleOn.isActive()).isTrue();
        assertThat(zenRuleOn.getConditionOverride()).isEqualTo(OVERRIDE_NONE);
        assertThat(zenRuleOn.condition).isNotNull();

        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, ruleId,
                new Condition(rule.getConditionId(), "manual-off", STATE_FALSE, SOURCE_USER_ACTION),
                ORIGIN_USER_IN_SYSTEMUI, SYSTEM_UID);
        ZenRule zenRuleOff = mZenModeHelper.mConfig.automaticRules.get(ruleId);
        assertThat(zenRuleOff.isActive()).isFalse();
        assertThat(zenRuleOff.getConditionOverride()).isEqualTo(OVERRIDE_DEACTIVATE);
        assertThat(zenRuleOff.condition).isNotNull();
    }

    @Test
    public void setAutomaticZenRuleState_ifManualActive_appCannotDeactivateBeforeActivating() {
        AutomaticZenRule rule = new AutomaticZenRule.Builder("Rule", Uri.parse("cond"))
                .setPackage(mPkg)
                .build();
        String ruleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, mPkg, rule,
                ORIGIN_APP, "adding", CUSTOM_PKG_UID);
        ZenRule zenRule;

        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, ruleId,
                new Condition(rule.getConditionId(), "manual-on", STATE_TRUE, SOURCE_USER_ACTION),
                ORIGIN_USER_IN_SYSTEMUI, SYSTEM_UID);
        zenRule = mZenModeHelper.mConfig.automaticRules.get(ruleId);
        assertThat(zenRule.isActive()).isTrue();
        assertThat(zenRule.getConditionOverride()).isEqualTo(OVERRIDE_ACTIVATE);

        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, ruleId,
                new Condition(rule.getConditionId(), "auto-off", STATE_FALSE, SOURCE_CONTEXT),
                ORIGIN_APP, CUSTOM_PKG_UID);
        zenRule = mZenModeHelper.mConfig.automaticRules.get(ruleId);
        assertThat(zenRule.isActive()).isTrue();
        assertThat(zenRule.getConditionOverride()).isEqualTo(OVERRIDE_ACTIVATE);

        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, ruleId,
                new Condition(rule.getConditionId(), "auto-on", STATE_TRUE, SOURCE_CONTEXT),
                ORIGIN_APP, CUSTOM_PKG_UID);
        zenRule = mZenModeHelper.mConfig.automaticRules.get(ruleId);
        assertThat(zenRule.isActive()).isTrue();
        assertThat(zenRule.getConditionOverride()).isEqualTo(OVERRIDE_NONE);
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, ruleId,
                new Condition(rule.getConditionId(), "auto-off", STATE_FALSE, SOURCE_CONTEXT),
                ORIGIN_APP, CUSTOM_PKG_UID);
        zenRule = mZenModeHelper.mConfig.automaticRules.get(ruleId);
        assertThat(zenRule.isActive()).isFalse();
    }

    @Test
    public void setAutomaticZenRuleState_ifManualInactive_appCannotReactivateBeforeDeactivating() {
        AutomaticZenRule rule = new AutomaticZenRule.Builder("Rule", Uri.parse("cond"))
                .setPackage(mPkg)
                .build();
        String ruleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, mPkg, rule,
                ORIGIN_APP, "adding", CUSTOM_PKG_UID);
        ZenRule zenRule;

        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, ruleId,
                new Condition(rule.getConditionId(), "auto-on", STATE_TRUE, SOURCE_CONTEXT),
                ORIGIN_APP, CUSTOM_PKG_UID);
        zenRule = mZenModeHelper.mConfig.automaticRules.get(ruleId);
        assertThat(zenRule.isActive()).isTrue();
        assertThat(zenRule.getConditionOverride()).isEqualTo(OVERRIDE_NONE);

        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, ruleId,
                new Condition(rule.getConditionId(), "manual-off", STATE_FALSE, SOURCE_USER_ACTION),
                ORIGIN_USER_IN_SYSTEMUI, SYSTEM_UID);
        zenRule = mZenModeHelper.mConfig.automaticRules.get(ruleId);
        assertThat(zenRule.isActive()).isFalse();
        assertThat(zenRule.getConditionOverride()).isEqualTo(OVERRIDE_DEACTIVATE);

        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, ruleId,
                new Condition(rule.getConditionId(), "auto-on", STATE_TRUE, SOURCE_CONTEXT),
                ORIGIN_APP, CUSTOM_PKG_UID);
        zenRule = mZenModeHelper.mConfig.automaticRules.get(ruleId);
        assertThat(zenRule.isActive()).isFalse();
        assertThat(zenRule.getConditionOverride()).isEqualTo(OVERRIDE_DEACTIVATE);

        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, ruleId,
                new Condition(rule.getConditionId(), "auto-off", STATE_FALSE, SOURCE_CONTEXT),
                ORIGIN_APP, CUSTOM_PKG_UID);
        zenRule = mZenModeHelper.mConfig.automaticRules.get(ruleId);
        assertThat(zenRule.isActive()).isFalse();
        assertThat(zenRule.getConditionOverride()).isEqualTo(OVERRIDE_NONE);

        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, ruleId,
                new Condition(rule.getConditionId(), "auto-on", STATE_TRUE, SOURCE_CONTEXT),
                ORIGIN_APP, CUSTOM_PKG_UID);
        zenRule = mZenModeHelper.mConfig.automaticRules.get(ruleId);
        assertThat(zenRule.isActive()).isTrue();
        assertThat(zenRule.getConditionOverride()).isEqualTo(OVERRIDE_NONE);
    }

    @Test
    public void setAutomaticZenRuleState_withActivationOverride_userActionFromAppCanDeactivate() {
        AutomaticZenRule rule = new AutomaticZenRule.Builder("Rule", Uri.parse("cond"))
                .setPackage(mPkg)
                .build();
        String ruleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, mPkg, rule,
                ORIGIN_APP, "adding", CUSTOM_PKG_UID);

        // User manually turns on rule from SysUI / Settings...
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, ruleId,
                new Condition(rule.getConditionId(), "manual-on-from-sysui", STATE_TRUE,
                        SOURCE_USER_ACTION), ORIGIN_USER_IN_SYSTEMUI, SYSTEM_UID);
        assertThat(getZenRule(ruleId).isActive()).isTrue();
        assertThat(getZenRule(ruleId).getConditionOverride()).isEqualTo(OVERRIDE_ACTIVATE);

        // ... and they can turn it off manually from inside the app.
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, ruleId,
                new Condition(rule.getConditionId(), "manual-off-from-app", STATE_FALSE,
                        SOURCE_USER_ACTION), ORIGIN_USER_IN_APP, CUSTOM_PKG_UID);
        assertThat(getZenRule(ruleId).isActive()).isFalse();
        assertThat(getZenRule(ruleId).getConditionOverride()).isEqualTo(OVERRIDE_NONE);
    }

    @Test
    public void setAutomaticZenRuleState_withDeactivationOverride_userActionFromAppCanActivate() {
        AutomaticZenRule rule = new AutomaticZenRule.Builder("Rule", Uri.parse("cond"))
                .setPackage(mPkg)
                .build();
        String ruleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, mPkg, rule,
                ORIGIN_APP, "adding", CUSTOM_PKG_UID);

        // Rule is activated due to its schedule.
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, ruleId,
                new Condition(rule.getConditionId(), "auto-on-from-app", STATE_TRUE,
                        SOURCE_SCHEDULE), ORIGIN_APP, CUSTOM_PKG_UID);
        assertThat(getZenRule(ruleId).isActive()).isTrue();
        assertThat(getZenRule(ruleId).getConditionOverride()).isEqualTo(OVERRIDE_NONE);

        // User manually turns off rule from SysUI / Settings...
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, ruleId,
                new Condition(rule.getConditionId(), "manual-off-from-sysui", STATE_FALSE,
                        SOURCE_USER_ACTION), ORIGIN_USER_IN_SYSTEMUI, SYSTEM_UID);
        assertThat(getZenRule(ruleId).isActive()).isFalse();
        assertThat(getZenRule(ruleId).getConditionOverride()).isEqualTo(OVERRIDE_DEACTIVATE);

        // ... and they can turn it on manually from inside the app.
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, ruleId,
                new Condition(rule.getConditionId(), "manual-on-from-app", STATE_TRUE,
                        SOURCE_USER_ACTION), ORIGIN_USER_IN_APP, CUSTOM_PKG_UID);
        assertThat(getZenRule(ruleId).isActive()).isTrue();
        assertThat(getZenRule(ruleId).getConditionOverride()).isEqualTo(OVERRIDE_NONE);
    }

    @Test
    public void setAutomaticZenRuleState_manualActionFromApp_isNotOverride() {
        AutomaticZenRule rule = new AutomaticZenRule.Builder("Rule", Uri.parse("cond"))
                .setPackage(mPkg)
                .build();
        String ruleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, mPkg, rule,
                ORIGIN_APP, "adding", CUSTOM_PKG_UID);

        // Rule is manually activated by the user in the app.
        // This turns the rule on, but is NOT an override...
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, ruleId,
                new Condition(rule.getConditionId(), "manual-on-from-app", STATE_TRUE,
                        SOURCE_USER_ACTION), ORIGIN_USER_IN_APP, CUSTOM_PKG_UID);
        assertThat(getZenRule(ruleId).isActive()).isTrue();
        assertThat(getZenRule(ruleId).getConditionOverride()).isEqualTo(OVERRIDE_NONE);

        // ... so the app can turn it off when its schedule is over.
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, ruleId,
                new Condition(rule.getConditionId(), "auto-off-from-app", STATE_FALSE,
                        SOURCE_SCHEDULE), ORIGIN_APP, CUSTOM_PKG_UID);
        assertThat(getZenRule(ruleId).isActive()).isFalse();
        assertThat(getZenRule(ruleId).getConditionOverride()).isEqualTo(OVERRIDE_NONE);
    }

    @Test
    public void setAutomaticZenRuleState_implicitRuleManualActivation_doesNotUseOverride() {
        mContext.getTestablePermissions().setPermission(Manifest.permission.MANAGE_NOTIFICATIONS,
                PERMISSION_GRANTED); // So that canManageAZR succeeds.
        mZenModeHelper.applyGlobalZenModeAsImplicitZenRule(UserHandle.CURRENT, CUSTOM_PKG_NAME,
                CUSTOM_PKG_UID, ZEN_MODE_IMPORTANT_INTERRUPTIONS);
        mZenModeHelper.applyGlobalZenModeAsImplicitZenRule(UserHandle.CURRENT, CUSTOM_PKG_NAME,
                CUSTOM_PKG_UID, ZEN_MODE_OFF);
        ZenRule implicitRule = getZenRule(implicitRuleId(CUSTOM_PKG_NAME));
        assertThat(implicitRule.isActive()).isFalse();

        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, implicitRule.id,
                new Condition(implicitRule.conditionId, "on!", STATE_TRUE, SOURCE_USER_ACTION),
                ORIGIN_USER_IN_SYSTEMUI, SYSTEM_UID);

        implicitRule = getZenRule(implicitRuleId(CUSTOM_PKG_NAME));
        assertThat(mZenModeHelper.getAutomaticZenRuleState(UserHandle.CURRENT, implicitRule.id,
                CUSTOM_PKG_UID)).isEqualTo(STATE_TRUE);
        assertThat(implicitRule.isActive()).isTrue();
        assertThat(implicitRule.getConditionOverride()).isEqualTo(OVERRIDE_NONE);
    }

    @Test
    public void setAutomaticZenRuleState_implicitRuleManualDeactivation_doesNotUseOverride() {
        mContext.getTestablePermissions().setPermission(Manifest.permission.MANAGE_NOTIFICATIONS,
                PERMISSION_GRANTED); // So that canManageAZR succeeds.
        mZenModeHelper.applyGlobalZenModeAsImplicitZenRule(UserHandle.CURRENT, CUSTOM_PKG_NAME,
                CUSTOM_PKG_UID, ZEN_MODE_IMPORTANT_INTERRUPTIONS);
        ZenRule implicitRule = getZenRule(implicitRuleId(CUSTOM_PKG_NAME));
        assertThat(implicitRule.isActive()).isTrue();

        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, implicitRule.id,
                new Condition(implicitRule.conditionId, "off!", STATE_FALSE, SOURCE_USER_ACTION),
                ORIGIN_USER_IN_SYSTEMUI, SYSTEM_UID);

        implicitRule = getZenRule(implicitRuleId(CUSTOM_PKG_NAME));
        assertThat(mZenModeHelper.getAutomaticZenRuleState(UserHandle.CURRENT, implicitRule.id,
                CUSTOM_PKG_UID)).isEqualTo(STATE_FALSE);
        assertThat(implicitRule.isActive()).isFalse();
        assertThat(implicitRule.getConditionOverride()).isEqualTo(OVERRIDE_NONE);
    }

    private ZenRule getZenRule(String ruleId) {
        return checkNotNull(mZenModeHelper.mConfig.automaticRules.get(ruleId),
                "Didn't find rule with id %s", ruleId);
    }

    @Test
    public void testDefaultConfig_modesUi_rulesHaveFullPolicy() {
        // Create a new user, which should get a copy of the default policy.
        mZenModeHelper.onUserSwitched(301);

        ZenRule eventsRule = mZenModeHelper.mConfig.automaticRules.get(
                ZenModeConfig.EVERY_NIGHT_DEFAULT_RULE_ID);

        assertThat(eventsRule).isNotNull();
        assertThat(eventsRule.zenPolicy).isEqualTo(mZenModeHelper.getDefaultZenPolicy());
        assertThat(eventsRule.type).isEqualTo(TYPE_SCHEDULE_TIME);
        assertThat(eventsRule.triggerDescription).isNotEmpty();
    }

    @Test
    public void setAutomaticZenRuleState_withManualActivation_activeOnReboot()
            throws Exception {
        AutomaticZenRule rule = new AutomaticZenRule.Builder("Rule", Uri.parse("cond"))
                .setPackage(mPkg)
                .build();
        String ruleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, mPkg, rule,
                ORIGIN_APP, "adding", CUSTOM_PKG_UID);
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, ruleId,
                new Condition(rule.getConditionId(), "manual-on", STATE_TRUE, SOURCE_USER_ACTION),
                ORIGIN_USER_IN_SYSTEMUI, SYSTEM_UID);
        assertThat(mZenModeHelper.getAutomaticZenRuleState(UserHandle.CURRENT, ruleId, SYSTEM_UID))
                .isEqualTo(STATE_TRUE);
        ZenRule zenRule = mZenModeHelper.mConfig.automaticRules.get(ruleId);
        assertThat(zenRule.getConditionOverride()).isEqualTo(OVERRIDE_ACTIVATE);
        assertThat(zenRule.condition).isNull();

        ByteArrayOutputStream xmlBytes = writeXmlAndPurge(ZenModeConfig.XML_VERSION_MODES_UI);
        zenRule = mZenModeHelper.mConfig.automaticRules.get(ruleId);
        assertThat(zenRule).isNull();

        // Now simulate a reboot -> reload the configuration after purging.
        TypedXmlPullParser parser = getParserForByteStream(xmlBytes);
        mZenModeHelper.readXml(parser, false, UserHandle.USER_ALL, null);

        assertThat(mZenModeHelper.getAutomaticZenRuleState(UserHandle.CURRENT, ruleId, SYSTEM_UID))
                .isEqualTo(STATE_TRUE);
        zenRule = mZenModeHelper.mConfig.automaticRules.get(ruleId);
        assertThat(zenRule.getConditionOverride()).isEqualTo(OVERRIDE_ACTIVATE);
        assertThat(zenRule.condition).isNull();
    }

    @Test
    public void setAutomaticZenRuleState_withManualDeactivation_clearedOnReboot()
            throws Exception {
        AutomaticZenRule rule = new AutomaticZenRule.Builder("Rule", Uri.parse("cond"))
                .setPackage(mPkg)
                .build();
        String ruleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, mPkg, rule,
                ORIGIN_APP, "adding", CUSTOM_PKG_UID);
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, ruleId,
                new Condition(rule.getConditionId(), "auto-on", STATE_TRUE, SOURCE_CONTEXT),
                ORIGIN_APP, CUSTOM_PKG_UID);
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, ruleId,
                new Condition(rule.getConditionId(), "snooze", STATE_FALSE, SOURCE_USER_ACTION),
                ORIGIN_USER_IN_SYSTEMUI, SYSTEM_UID);
        assertThat(
                mZenModeHelper.getAutomaticZenRuleState(UserHandle.CURRENT, ruleId, CUSTOM_PKG_UID))
                .isEqualTo(STATE_FALSE);
        ZenRule zenRule = mZenModeHelper.mConfig.automaticRules.get(ruleId);
        assertThat(zenRule.getConditionOverride()).isEqualTo(OVERRIDE_DEACTIVATE);
        assertThat(zenRule.condition).isNotNull();

        ByteArrayOutputStream xmlBytes = writeXmlAndPurge(ZenModeConfig.XML_VERSION_MODES_UI);
        zenRule = mZenModeHelper.mConfig.automaticRules.get(ruleId);
        assertThat(zenRule).isNull();

        // Now simulate a reboot -> reload the configuration after purging.
        TypedXmlPullParser parser = getParserForByteStream(xmlBytes);
        mZenModeHelper.readXml(parser, false, UserHandle.USER_ALL, null);

        assertThat(
                mZenModeHelper.getAutomaticZenRuleState(UserHandle.CURRENT, ruleId, CUSTOM_PKG_UID))
                .isEqualTo(STATE_TRUE);
        zenRule = mZenModeHelper.mConfig.automaticRules.get(ruleId);
        assertThat(zenRule.getConditionOverride()).isEqualTo(OVERRIDE_NONE);
        assertThat(zenRule.condition).isNotNull();
    }

    @Test
    public void addAutomaticZenRule_withoutPolicy_getsItsOwnInstanceOfDefaultPolicy() {
        // Add a rule without policy -> uses default config
        AutomaticZenRule azr = new AutomaticZenRule.Builder("Rule", Uri.parse("cond"))
                .setPackage(mPkg)
                .build();
        String ruleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, mPkg, azr,
                ORIGIN_APP, "adding", CUSTOM_PKG_UID);

        ZenRule zenRule = checkNotNull(mZenModeHelper.mConfig.automaticRules.get(ruleId));

        assertThat(zenRule.zenPolicy).isEqualTo(mZenModeHelper.getDefaultZenPolicy());
        assertThat(zenRule.zenPolicy).isNotSameInstanceAs(mZenModeHelper.getDefaultZenPolicy());
    }

    @Test
    public void readXml_withDisabledEventsRule_deletesIt() throws Exception {
        ZenRule rule = new ZenRule();
        rule.id = ZenModeConfig.EVENTS_OBSOLETE_RULE_ID;
        rule.name = "Events";
        rule.zenMode = ZEN_MODE_IMPORTANT_INTERRUPTIONS;
        rule.conditionId = Uri.parse("events");

        rule.enabled = false;
        mZenModeHelper.mConfig.automaticRules.put(ZenModeConfig.EVENTS_OBSOLETE_RULE_ID, rule);
        ByteArrayOutputStream xmlBytes = writeXmlAndPurge(ZenModeConfig.XML_VERSION_MODES_UI);
        TypedXmlPullParser parser = getParserForByteStream(xmlBytes);

        mZenModeHelper.readXml(parser, false, UserHandle.USER_ALL, null);

        assertThat(mZenModeHelper.mConfig.automaticRules).doesNotContainKey(
                ZenModeConfig.EVENTS_OBSOLETE_RULE_ID);
    }

    @Test
    public void readXml_withEnabledEventsRule_keepsIt() throws Exception {
        ZenRule rule = new ZenRule();
        rule.id = ZenModeConfig.EVENTS_OBSOLETE_RULE_ID;
        rule.name = "Events";
        rule.zenMode = ZEN_MODE_IMPORTANT_INTERRUPTIONS;
        rule.conditionId = Uri.parse("events");

        rule.enabled = true;
        mZenModeHelper.mConfig.automaticRules.put(ZenModeConfig.EVENTS_OBSOLETE_RULE_ID, rule);
        ByteArrayOutputStream xmlBytes = writeXmlAndPurge(ZenModeConfig.XML_VERSION_MODES_UI);
        TypedXmlPullParser parser = getParserForByteStream(xmlBytes);

        mZenModeHelper.readXml(parser, false, UserHandle.USER_ALL, null);

        assertThat(mZenModeHelper.mConfig.automaticRules).containsKey(
                ZenModeConfig.EVENTS_OBSOLETE_RULE_ID);
    }

    @Test
    public void updateHasPriorityChannels_keepsChannelSettings() {
        setupZenConfig();

        // Set priority channels setting on manual mode to confirm that it is unaffected by changes
        // to the state describing the existence of such channels.
        mZenModeHelper.mConfig.manualRule.zenPolicy =
                new ZenPolicy.Builder(mZenModeHelper.mConfig.manualRule.zenPolicy)
                        .allowPriorityChannels(false)
                        .build();

        mZenModeHelper.updateHasPriorityChannels(UserHandle.CURRENT, true);
        assertThat(mZenModeHelper.getNotificationPolicy(UserHandle.CURRENT).hasPriorityChannels())
                .isTrue();

        // getNotificationPolicy() gets its policy from the manual rule; channels not permitted
        assertThat(mZenModeHelper.getNotificationPolicy(UserHandle.CURRENT).allowPriorityChannels())
                .isFalse();

        mZenModeHelper.updateHasPriorityChannels(UserHandle.CURRENT, false);
        assertThat(mZenModeHelper.getNotificationPolicy(UserHandle.CURRENT).hasPriorityChannels())
                .isFalse();
        assertThat(mZenModeHelper.getNotificationPolicy(UserHandle.CURRENT).allowPriorityChannels())
                .isFalse();
    }

    @Test
    public void setManualZenMode_fromCurrentUser_updatesCurrentConfig() {
        // Initialize default configurations (default rules) for both users.
        mZenModeHelper.onUserSwitched(1);
        mZenModeHelper.onUserSwitched(2);
        UserHandle currentUser = UserHandle.of(2);
        ZenModeHelper.Callback callback = mock(ZenModeHelper.Callback.class);
        mZenModeHelper.addCallback(callback);

        mZenModeHelper.setManualZenMode(currentUser, ZEN_MODE_ALARMS, null, ORIGIN_APP, "reason",
                mPkg, CUSTOM_PKG_UID);

        assertThat(mZenModeHelper.mConfig.isManualActive()).isTrue();
        assertThat(mZenModeHelper.mConfigs.get(1).isManualActive()).isFalse();
        assertThat(mZenModeHelper.getManualZenMode(currentUser)).isEqualTo(ZEN_MODE_ALARMS);

        // And we sent the broadcast announcing the change.
        mTestableLooper.processAllMessages();
        verify(callback).onZenModeChanged();
    }

    @Test
    public void setInterruptionFilter_fromNonCurrentUser_updatesNonCurrentConfig() {
        // Initialize default configurations (default rules) for both users.
        // Afterwards, 2 is current, and 1 is background.
        mZenModeHelper.onUserSwitched(1);
        mZenModeHelper.onUserSwitched(2);
        UserHandle backgroundUser = UserHandle.of(1);
        ZenModeHelper.Callback callback = mock(ZenModeHelper.Callback.class);
        mZenModeHelper.addCallback(callback);

        mZenModeHelper.setManualZenMode(backgroundUser, ZEN_MODE_ALARMS, null, ORIGIN_APP, "reason",
                mPkg, CUSTOM_PKG_UID);

        assertThat(mZenModeHelper.mConfig.isManualActive()).isFalse();
        assertThat(mZenModeHelper.mConfigs.get(1).isManualActive()).isTrue();
        assertThat(mZenModeHelper.getManualZenMode(backgroundUser)).isEqualTo(ZEN_MODE_ALARMS);

        // And no broadcasts is sent for "background" changes (they were not evaluated).
        mTestableLooper.processAllMessages();
        verify(callback, never()).onZenModeChanged();
    }

    @Test
    public void getNotificationPolicy_fromUserWithoutZenConfig_returnsDefaultPolicy() {
        // Set a custom policy for the current user to double check we return a default one below.
        mZenModeHelper.setNotificationPolicy(UserHandle.CURRENT, new Policy(0, 0, 0), ORIGIN_SYSTEM,
                SYSTEM_UID);

        Policy ghostPolicy = mZenModeHelper.getNotificationPolicy(UserHandle.of(5552368));

        assertThat(ghostPolicy).isNotNull();
        assertThat(ZenAdapters.notificationPolicyToZenPolicy(ghostPolicy))
                .isEqualTo(mZenModeHelper.getDefaultZenPolicy());
    }

    @Test
    public void setAutomaticZenRuleState_logsOriginToZenLog() {
        AutomaticZenRule azr = new AutomaticZenRule.Builder("Rule", Uri.parse("cond"))
                .setPackage(mPkg)
                .build();
        String ruleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, mPkg, azr,
                ORIGIN_APP, "adding", CUSTOM_PKG_UID);
        ZenLog.clear();

        // User enables manually from QS:
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, ruleId,
                new Condition(azr.getConditionId(), "", STATE_TRUE), ORIGIN_USER_IN_SYSTEMUI,
                123456);

        assertThat(getZenLog()).contains(
                "config: setAzrState: " + ruleId + " (ORIGIN_USER_IN_SYSTEMUI) from uid " + 1234);
    }

    @Test
    public void setAutomaticZenRuleStateFromConditionProvider_logsOriginToZenLog() {
        AutomaticZenRule azr = new AutomaticZenRule.Builder("Rule", Uri.parse("cond/cond"))
                .setOwner(new ComponentName(CUSTOM_PKG_NAME, "SomeConditionProvider"))
                .setPackage(mPkg)
                .build();
        String ruleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, mPkg, azr,
                ORIGIN_APP, "adding", CUSTOM_PKG_UID);
        ZenLog.clear();

        // App enables rule through CPS
        mZenModeHelper.setAutomaticZenRuleStateFromConditionProvider(UserHandle.CURRENT,
                Uri.parse("cond/cond"), new Condition(azr.getConditionId(), "", STATE_TRUE),
                ORIGIN_APP, CUSTOM_PKG_UID);

        assertThat(getZenLog()).contains(
                "config: setAzrStateFromCps: cond/cond (ORIGIN_APP) from uid " + CUSTOM_PKG_UID);
    }

    @Test
    public void setAutomaticZenRuleState_updatesLastActivation() {
        String ruleOne = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, mPkg,
                new AutomaticZenRule.Builder("rule", CONDITION_ID)
                        .setConfigurationActivity(new ComponentName(mPkg, "cls"))
                        .setInterruptionFilter(INTERRUPTION_FILTER_PRIORITY)
                        .build(),
                ORIGIN_APP, "reason", CUSTOM_PKG_UID);
        String ruleTwo = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, mPkg,
                new AutomaticZenRule.Builder("unrelated", Uri.parse("other.condition"))
                        .setConfigurationActivity(new ComponentName(mPkg, "cls"))
                        .setInterruptionFilter(INTERRUPTION_FILTER_PRIORITY)
                        .build(),
                ORIGIN_APP, "reason", CUSTOM_PKG_UID);

        assertThat(getZenRule(ruleOne).lastActivation).isNull();

        // Activate automatically from app
        Instant firstActivation = Instant.ofEpochMilli(100);
        mTestClock.setNow(firstActivation);
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, ruleOne, CONDITION_TRUE,
                ORIGIN_APP, CUSTOM_PKG_UID);

        assertThat(getZenRule(ruleOne).lastActivation).isEqualTo(firstActivation);
        assertThat(getZenRule(ruleOne).lastManualActivation).isNull();
        assertThat(getZenRule(ruleOne).lastDeactivation).isNull();
        assertThat(getZenRule(ruleOne).lastManualDeactivation).isNull();

        // Deactivate automatically
        Instant firstDeactivation = Instant.ofEpochMilli(200);
        mTestClock.setNow(firstDeactivation);
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, ruleOne, CONDITION_FALSE,
                ORIGIN_APP, CUSTOM_PKG_UID);

        assertThat(getZenRule(ruleOne).lastActivation).isEqualTo(firstActivation);
        assertThat(getZenRule(ruleOne).lastManualActivation).isNull();
        assertThat(getZenRule(ruleOne).lastDeactivation).isEqualTo(firstDeactivation);
        assertThat(getZenRule(ruleOne).lastManualDeactivation).isNull();

        // Activate manually from SystemUI
        Instant firstManualActivation = Instant.ofEpochMilli(300);
        mTestClock.setNow(firstManualActivation);
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, ruleOne, CONDITION_TRUE,
                ORIGIN_USER_IN_SYSTEMUI, SYSTEM_UID);

        assertThat(getZenRule(ruleOne).lastActivation).isEqualTo(firstManualActivation);
        assertThat(getZenRule(ruleOne).lastManualActivation).isEqualTo(firstManualActivation);
        assertThat(getZenRule(ruleOne).lastDeactivation).isEqualTo(firstDeactivation);
        assertThat(getZenRule(ruleOne).lastManualDeactivation).isNull();

        // Deactivate manually from SystemUI
        Instant firstManualDeactivation = Instant.ofEpochMilli(400);
        mTestClock.setNow(firstManualDeactivation);
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, ruleOne, CONDITION_FALSE,
                ORIGIN_USER_IN_SYSTEMUI, CUSTOM_PKG_UID);

        assertThat(getZenRule(ruleOne).lastActivation).isEqualTo(firstManualActivation);
        assertThat(getZenRule(ruleOne).lastManualActivation).isEqualTo(firstManualActivation);
        assertThat(getZenRule(ruleOne).lastDeactivation).isEqualTo(firstManualDeactivation);
        assertThat(getZenRule(ruleOne).lastManualDeactivation).isEqualTo(firstManualDeactivation);

        // Second activation, automatic from app again
        Instant secondActivation = Instant.ofEpochMilli(500);
        mTestClock.setNow(secondActivation);
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, ruleOne, CONDITION_TRUE,
                ORIGIN_APP, CUSTOM_PKG_UID);

        assertThat(getZenRule(ruleOne).lastActivation).isEqualTo(secondActivation);
        assertThat(getZenRule(ruleOne).lastManualActivation).isEqualTo(firstManualActivation);
        assertThat(getZenRule(ruleOne).lastDeactivation).isEqualTo(firstManualDeactivation);
        assertThat(getZenRule(ruleOne).lastManualDeactivation).isEqualTo(firstManualDeactivation);

        // Second deactivation, automatic from app again
        Instant secondDeactivation = Instant.ofEpochMilli(600);
        mTestClock.setNow(secondDeactivation);
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, ruleOne, CONDITION_FALSE,
                ORIGIN_APP, CUSTOM_PKG_UID);

        assertThat(getZenRule(ruleOne).lastActivation).isEqualTo(secondActivation);
        assertThat(getZenRule(ruleOne).lastManualActivation).isEqualTo(firstManualActivation);
        assertThat(getZenRule(ruleOne).lastDeactivation).isEqualTo(secondDeactivation);
        assertThat(getZenRule(ruleOne).lastManualDeactivation).isEqualTo(firstManualDeactivation);

        // Unrelated rules are not affected
        assertThat(getZenRule(ruleTwo).lastActivation).isNull();
        assertThat(getZenRule(ruleTwo).lastManualActivation).isNull();
        assertThat(getZenRule(ruleTwo).lastDeactivation).isNull();
        assertThat(getZenRule(ruleTwo).lastManualDeactivation).isNull();
    }

    @Test
    public void setManualZenMode_updatesLastActivation() {
        assertThat(mZenModeHelper.mConfig.manualRule.lastActivation).isNull();
        assertThat(mZenModeHelper.mConfig.manualRule.lastDeactivation).isNull();

        Instant nowOn = Instant.ofEpochMilli(100);
        mTestClock.setNow(nowOn);
        mZenModeHelper.setManualZenMode(UserHandle.CURRENT, ZEN_MODE_ALARMS, null,
                ORIGIN_USER_IN_SYSTEMUI, "reason", "systemui", SYSTEM_UID);

        assertThat(mZenModeHelper.mConfig.manualRule.lastActivation).isEqualTo(nowOn);
        assertThat(mZenModeHelper.mConfig.manualRule.lastManualActivation).isEqualTo(nowOn);
        assertThat(mZenModeHelper.mConfig.manualRule.lastDeactivation).isNull();
        assertThat(mZenModeHelper.mConfig.manualRule.lastManualDeactivation).isNull();

        Instant nowOff = Instant.ofEpochMilli(100);
        mTestClock.setNow(nowOff);
        mZenModeHelper.setManualZenMode(UserHandle.CURRENT, ZEN_MODE_OFF, null,
                ORIGIN_USER_IN_SYSTEMUI, "reason", "systemui", SYSTEM_UID);

        assertThat(mZenModeHelper.mConfig.manualRule.lastActivation).isEqualTo(nowOn);
        assertThat(mZenModeHelper.mConfig.manualRule.lastManualActivation).isEqualTo(nowOn);
        assertThat(mZenModeHelper.mConfig.manualRule.lastDeactivation).isEqualTo(nowOff);
        assertThat(mZenModeHelper.mConfig.manualRule.lastManualDeactivation).isEqualTo(nowOff);
    }

    @Test
    public void applyGlobalZenModeAsImplicitZenRule_updatesLastActivation() {
        Instant instant = Instant.ofEpochMilli(100);
        mTestClock.setNow(instant);

        mZenModeHelper.applyGlobalZenModeAsImplicitZenRule(UserHandle.CURRENT, CUSTOM_PKG_NAME,
                CUSTOM_PKG_UID, ZEN_MODE_ALARMS);

        ZenRule implicitRule = getZenRule(implicitRuleId(CUSTOM_PKG_NAME));
        assertThat(implicitRule.lastActivation).isEqualTo(instant);
    }

    @Test
    public void setAutomaticZenRuleState_notChangingActiveState_doesNotUpdateLastActivation() {
        String ruleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, mPkg,
                new AutomaticZenRule.Builder("rule", CONDITION_ID)
                        .setConfigurationActivity(new ComponentName(mPkg, "cls"))
                        .setInterruptionFilter(INTERRUPTION_FILTER_PRIORITY)
                        .build(),
                ORIGIN_APP, "reason", CUSTOM_PKG_UID);

        assertThat(getZenRule(ruleId).lastActivation).isNull();

        // Manual activation comes first
        Instant firstActivation = Instant.ofEpochMilli(100);
        mTestClock.setNow(firstActivation);
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, ruleId, CONDITION_TRUE,
                ORIGIN_USER_IN_SYSTEMUI, SYSTEM_UID);

        assertThat(getZenRule(ruleId).lastActivation).isEqualTo(firstActivation);
        assertThat(getZenRule(ruleId).lastManualActivation).isEqualTo(firstActivation);

        // Now the app says the rule should be active (assume it's on a schedule, and the app
        // doesn't listen to broadcasts so it doesn't know an override was present). This doesn't
        // change the activation state.
        mTestClock.setNow(Instant.ofEpochMilli(300));
        mZenModeHelper.setAutomaticZenRuleState(UserHandle.CURRENT, ruleId, CONDITION_TRUE,
                ORIGIN_APP, CUSTOM_PKG_UID);

        assertThat(getZenRule(ruleId).lastActivation).isEqualTo(firstActivation);
        assertThat(getZenRule(ruleId).lastManualActivation).isEqualTo(firstActivation);
    }

    @Test
    public void addOrUpdateRule_doesNotUpdateLastActivation() {
        AutomaticZenRule azr = new AutomaticZenRule.Builder("rule", CONDITION_ID)
                .setConfigurationActivity(new ComponentName(mPkg, "cls"))
                .setInterruptionFilter(INTERRUPTION_FILTER_PRIORITY)
                .build();

        String ruleId = mZenModeHelper.addAutomaticZenRule(UserHandle.CURRENT, mPkg, azr,
                ORIGIN_APP, "reason", CUSTOM_PKG_UID);

        assertThat(getZenRule(ruleId).lastActivation).isNull();
        assertThat(getZenRule(ruleId).lastManualActivation).isNull();
        assertThat(getZenRule(ruleId).lastDeactivation).isNull();
        assertThat(getZenRule(ruleId).lastManualDeactivation).isNull();

        mZenModeHelper.updateAutomaticZenRule(UserHandle.CURRENT, ruleId,
                new AutomaticZenRule.Builder(azr).setName("New name").build(), ORIGIN_APP, "reason",
                CUSTOM_PKG_UID);

        assertThat(getZenRule(ruleId).lastActivation).isNull();
        assertThat(getZenRule(ruleId).lastManualActivation).isNull();
        assertThat(getZenRule(ruleId).lastDeactivation).isNull();
        assertThat(getZenRule(ruleId).lastManualDeactivation).isNull();
    }

    @Test
    @EnableFlags(android.service.notification.Flags.FLAG_LISTENER_HINT_EXEMPT_PACKAGES)
    public void testExemptPackages_hintsAllOn_zenOff_onlyHintsPkgExempted() {
        // Zen mode is OFF and listener hints are set
        mZenModeHelper.mZenMode = ZEN_MODE_OFF;
        //Exempt PKG_P from listener hints and PKG_O from DnD
        final String[] priorityOnlyExempted = new String[]{PKG_O};
        final String[] listenerHintsExempted = new String[]{PKG_P};
        mZenModeHelper.setExemptPackages(priorityOnlyExempted, listenerHintsExempted);
        mZenModeHelper.setSuppressedEffects(SUPPRESSED_EFFECT_ALL);

        // Check that only PKG_P is exempt
        verify(mAppOps, atLeastOnce()).setAudioRestriction(eq(AppOpsManager.OP_PLAY_AUDIO),
                any(), eq(AppOpsManager.MODE_IGNORED), eq(listenerHintsExempted));
        verify(mAppOps, atLeastOnce()).setAudioRestriction(eq(AppOpsManager.OP_VIBRATE),
                any(), eq(AppOpsManager.MODE_IGNORED), eq(listenerHintsExempted));
    }

    @Test
    @EnableFlags(android.service.notification.Flags.FLAG_LISTENER_HINT_EXEMPT_PACKAGES)
    public void testExemptPackages_hintsCallsOn_zenOff_onlyCallsUsageExempt() {
        // Zen mode is OFF and listener hints are set
        mZenModeHelper.mZenMode = ZEN_MODE_OFF;
        //Exempt PKG_P from listener hints and PKG_O from DnD
        final String[] priorityOnlyExempted = new String[]{PKG_O};
        final String[] listenerHintsExempted = new String[]{PKG_P};
        mZenModeHelper.setExemptPackages(priorityOnlyExempted, listenerHintsExempted);
        mZenModeHelper.setSuppressedEffects(SUPPRESSED_EFFECT_CALLS);

        // Muted usages that will have listener hints pkg exemptions
        final int[] mutedUsages = new int[] {
                AudioAttributes.USAGE_NOTIFICATION_RINGTONE,
                AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_REQUEST,
        };

        // Check that only PKG_P is exempt
        for (int usage: mutedUsages) {
            verify(mAppOps, times(1)).setAudioRestriction(eq(AppOpsManager.OP_PLAY_AUDIO),
                    eq(new int[]{usage}), eq(AppOpsManager.MODE_IGNORED),
                    eq(listenerHintsExempted));
            verify(mAppOps, times(1)).setAudioRestriction(eq(AppOpsManager.OP_VIBRATE),
                    eq(new int[]{usage}), eq(AppOpsManager.MODE_IGNORED),
                    eq(listenerHintsExempted));
        }

        verifyExemptedPackages(mutedUsages, listenerHintsExempted);
    }

    @Test
    @EnableFlags(android.service.notification.Flags.FLAG_LISTENER_HINT_EXEMPT_PACKAGES)
    public void testExemptPackages_hintsNotificationsOn_zenOff_onlyNotifUsageExempt() {
        // Zen mode is OFF and listener hints are set
        mZenModeHelper.mZenMode = ZEN_MODE_OFF;
        //Exempt PKG_P from listener hints and PKG_O from DnD
        final String[] priorityOnlyExempted = new String[]{PKG_O};
        final String[] listenerHintsExempted = new String[]{PKG_P};
        mZenModeHelper.setExemptPackages(priorityOnlyExempted, listenerHintsExempted);
        mZenModeHelper.setSuppressedEffects(SUPPRESSED_EFFECT_NOTIFICATIONS);

        // Muted usages that will have listener hints pkg exemptions
        final int[] mutedUsages = new int[] {
                AudioAttributes.USAGE_NOTIFICATION,
                AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_INSTANT,
                AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_DELAYED,
                AudioAttributes.USAGE_NOTIFICATION_EVENT,
        };

        verifyExemptedPackages(mutedUsages, listenerHintsExempted);
    }

    private void verifyExemptedPackages(int[] mutedUsages, String[] exemptedPackages) {
        for (int usage : mutedUsages) {
            assertThat(mZenModeHelper.getExemptPackages(usage)).isEqualTo(exemptedPackages);
        }
    }

    @Test
    @EnableFlags(android.service.notification.Flags.FLAG_LISTENER_HINT_EXEMPT_PACKAGES)
    public void testExemptPackages_hintsOn_zenPriorityOnly_exemptBasedOnUsage() {
        // Zen mode is priority only and listener hints are set
        mZenModeHelper.mZenMode = ZEN_MODE_IMPORTANT_INTERRUPTIONS;
        //Exempt PKG_P, PKG_R from listener hints and PKG_O, PKG_R from DnD
        final String[] priorityOnlyExempted = new String[]{PKG_O, PKG_R};
        final String[] listenerHintsExempted = new String[]{PKG_P, PKG_R};
        final String[] onlyCommonExempted = new String[]{PKG_R};
        mZenModeHelper.setExemptPackages(priorityOnlyExempted, listenerHintsExempted);
        mZenModeHelper.setSuppressedEffects(SUPPRESSED_EFFECT_ALL);

        // Muted usages that will have both listener hints and zen pkg exemptions
        final int[] mutedBothExemptedUsages = new int[] {
                AudioAttributes.USAGE_NOTIFICATION,
                AudioAttributes.USAGE_NOTIFICATION_RINGTONE,
                AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_REQUEST,
                AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_INSTANT,
                AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_DELAYED,
                AudioAttributes.USAGE_NOTIFICATION_EVENT,
        };

        // zen-only exempted muted usages
        final int[]  mutedZenExemptedUsages = new int[] {
                AudioAttributes.USAGE_ASSISTANCE_SONIFICATION,
        };

        verifyExemptedPackages(mutedZenExemptedUsages, priorityOnlyExempted);
        // Check that only packages that are common to both lists are exempted
        verifyExemptedPackages(mutedBothExemptedUsages, onlyCommonExempted);
    }

    @Test
    @EnableFlags(android.service.notification.Flags.FLAG_LISTENER_HINT_EXEMPT_PACKAGES)
    public void testExemptPackages_hintsOn_zenSilence_onlyHintsPkgExempted() {
        // Zen mode is no interruptions and listener hints are set
        mZenModeHelper.mZenMode = ZEN_MODE_NO_INTERRUPTIONS;
        //Exempt PKG_P, PKG_R from listener hints and PKG_O, PKG_R from DnD
        final String[] priorityOnlyExempted = new String[]{PKG_O, PKG_R};
        final String[] listenerHintsExempted = new String[]{PKG_P, PKG_R};
        mZenModeHelper.setExemptPackages(priorityOnlyExempted, listenerHintsExempted);
        mZenModeHelper.setSuppressedEffects(SUPPRESSED_EFFECT_ALL);

        // Muted usages that will have listener hints pkg exemptions
        final int[] mutedHintsExemptedUsages = new int[] {
                AudioAttributes.USAGE_NOTIFICATION,
                AudioAttributes.USAGE_NOTIFICATION_RINGTONE,
                AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_REQUEST,
                AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_INSTANT,
                AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_DELAYED,
                AudioAttributes.USAGE_NOTIFICATION_EVENT,
        };

        // All other muted usages
        final IntArray mutedOtherUsages = IntArray.wrap(new int[] {
                AudioAttributes.USAGE_UNKNOWN,
                AudioAttributes.USAGE_MEDIA,
                AudioAttributes.USAGE_ALARM,
                AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE,
                AudioAttributes.USAGE_GAME,
                AudioAttributes.USAGE_ASSISTANT,
        });

        // Check that only listenerHintsExempted are exempted
        for (int usage: mutedHintsExemptedUsages) {
            verify(mAppOps, times(1)).setAudioRestriction(eq(AppOpsManager.OP_VIBRATE),
                    eq(new int[]{usage}), eq(AppOpsManager.MODE_IGNORED),
                    eq(listenerHintsExempted));
        }
        for (int usage: mutedOtherUsages.toArray()) {
            verify(mAppOps, times(1)).setAudioRestriction(eq(AppOpsManager.OP_VIBRATE),
                    eq(new int[]{usage}), eq(AppOpsManager.MODE_IGNORED), eq(null));
        }

        // Alarms only will silence system noises (but not vibrations)
        mutedOtherUsages.add(4, AudioAttributes.USAGE_ASSISTANCE_SONIFICATION);
        for (int usage: mutedHintsExemptedUsages) {
            verify(mAppOps, times(1)).setAudioRestriction(eq(AppOpsManager.OP_PLAY_AUDIO),
                    eq(new int[]{usage}), eq(AppOpsManager.MODE_IGNORED),
                    eq(listenerHintsExempted));
        }
        for (int usage: mutedOtherUsages.toArray()) {
            verify(mAppOps, times(1)).setAudioRestriction(eq(AppOpsManager.OP_PLAY_AUDIO),
                    eq(new int[]{usage}), eq(AppOpsManager.MODE_IGNORED), eq(null));
        }

        verifyExemptedPackages(mutedHintsExemptedUsages, listenerHintsExempted);
        verifyExemptedPackages(mutedOtherUsages.toArray(), null);
    }

    @Test
    @EnableFlags(android.service.notification.Flags.FLAG_ENABLE_DND_SYNC)
    public void testHasZenModeConfig() {
        mZenModeHelper.onUserSwitched(UserHandle.USER_SYSTEM);
        mZenModeHelper.onUserSwitched(10);

        assertThat(mZenModeHelper.hasZenModeConfig(UserHandle.SYSTEM)).isTrue();
        assertThat(mZenModeHelper.hasZenModeConfig(UserHandle.of(10))).isTrue();
        assertThat(mZenModeHelper.hasZenModeConfig(UserHandle.CURRENT)).isTrue();
        assertThat(mZenModeHelper.hasZenModeConfig(UserHandle.of(14))).isFalse();
    }

    private void verifyExemptedPackages(ArgumentCaptor<String[]> exemptPkgCaptor,
            String[] expectedExemptedPkgs) {
        for (String[] capturedArg: exemptPkgCaptor.getAllValues()) {
            assertThat(capturedArg).isEqualTo(expectedExemptedPkgs);
        }
    }

    private static void addZenRule(ZenModeConfig config, String id, String ownerPkg, int zenMode,
            @Nullable ZenPolicy zenPolicy) {
        ZenRule rule = new ZenRule();
        rule.id = id;
        rule.pkg = ownerPkg;
        rule.enabled = true;
        rule.zenMode = zenMode;
        rule.zenPolicy = zenPolicy;
        // Plus stuff so that isValidAutomaticRule() passes
        rule.name = String.format("Rule %s from %s with mode=%s and policy=%s", id, ownerPkg,
                zenMode, zenPolicy);
        rule.conditionId = Uri.parse(rule.name);

        config.automaticRules.put(id, rule);
    }

    private static final Correspondence<ZenRule, ZenRule> IGNORE_METADATA =
            Correspondence.transforming(
                    ZenModeHelperTest::cloneWithoutMetadata,
                    ZenModeHelperTest::cloneWithoutMetadata,
                    "Ignoring timestamps and userModifiedFields");

    private static ZenRule cloneWithoutMetadata(ZenRule rule) {
        Parcel p = Parcel.obtain();
        try {
            rule.writeToParcel(p, 0);
            p.setDataPosition(0);
            ZenRule copy = new ZenRule(p);
            copy.creationTime = 0;
            copy.userModifiedFields = 0;
            copy.zenPolicyUserModifiedFields = 0;
            copy.zenDeviceEffectsUserModifiedFields = 0;
            copy.lastActivation = null;
            copy.lastManualActivation = null;
            copy.lastDeactivation = null;
            copy.lastManualDeactivation = null;
            return copy;
        } finally {
            p.recycle();
        }
    }

    private ZenRule expectedImplicitRule(String ownerPkg, int zenMode, ZenPolicy policy,
            @Nullable Boolean conditionActive) {
        ZenRule rule = new ZenModeConfig.ZenRule();
        rule.id = "implicit_" + ownerPkg;
        rule.conditionId = Uri.parse("condition://android/implicit/" + ownerPkg);
        if (conditionActive != null) {
            rule.condition = conditionActive
                    ? new Condition(rule.conditionId,
                    mContext.getString(R.string.zen_mode_implicit_activated), STATE_TRUE)
                    : new Condition(rule.conditionId,
                            mContext.getString(R.string.zen_mode_implicit_deactivated),
                            STATE_FALSE);
        }
        rule.zenMode = zenMode;
        rule.zenPolicy = policy;
        rule.pkg = ownerPkg;
        rule.name = mContext.getString(R.string.zen_mode_implicit_name, CUSTOM_APP_LABEL);
        rule.triggerDescription = mContext.getString(R.string.zen_mode_implicit_trigger_description,
                CUSTOM_APP_LABEL);
        rule.type = AutomaticZenRule.TYPE_OTHER;
        rule.enabled = true;
        return rule;
    }

    private void setupZenConfig() {
        Policy customPolicy = new Policy(PRIORITY_CATEGORY_REMINDERS
                | PRIORITY_CATEGORY_CALLS | PRIORITY_CATEGORY_MESSAGES
                | PRIORITY_CATEGORY_EVENTS | PRIORITY_CATEGORY_REPEAT_CALLERS
                | PRIORITY_CATEGORY_CONVERSATIONS,
                PRIORITY_SENDERS_STARRED,
                PRIORITY_SENDERS_STARRED,
                SUPPRESSED_EFFECT_BADGE,
                0, // allows priority channels.
                CONVERSATION_SENDERS_IMPORTANT);
        mZenModeHelper.setNotificationPolicy(UserHandle.CURRENT, customPolicy, ORIGIN_UNKNOWN, 1);
    }

    private void checkDndProtoMatchesSetupZenConfig(DNDPolicyProto dndProto) {
        assertEquals(STATE_DISALLOW, dndProto.getAlarms().getNumber());
        assertEquals(STATE_DISALLOW, dndProto.getMedia().getNumber());
        assertEquals(STATE_DISALLOW, dndProto.getSystem().getNumber());
        assertEquals(STATE_ALLOW, dndProto.getReminders().getNumber());
        assertEquals(STATE_ALLOW, dndProto.getCalls().getNumber());
        assertEquals(PEOPLE_STARRED, dndProto.getAllowCallsFrom().getNumber());
        assertEquals(STATE_ALLOW, dndProto.getMessages().getNumber());
        assertEquals(PEOPLE_STARRED, dndProto.getAllowMessagesFrom().getNumber());
        assertEquals(STATE_ALLOW, dndProto.getEvents().getNumber());
        assertEquals(STATE_ALLOW, dndProto.getRepeatCallers().getNumber());
        assertEquals(STATE_ALLOW, dndProto.getConversations().getNumber());
        assertEquals(CONV_IMPORTANT, dndProto.getAllowConversationsFrom().getNumber());
        assertEquals(STATE_ALLOW, dndProto.getFullscreen().getNumber());
        assertEquals(STATE_ALLOW, dndProto.getLights().getNumber());
        assertEquals(STATE_ALLOW, dndProto.getPeek().getNumber());
        assertEquals(STATE_ALLOW, dndProto.getStatusBar().getNumber());
        assertEquals(STATE_DISALLOW, dndProto.getBadge().getNumber());
        assertEquals(STATE_ALLOW, dndProto.getAmbient().getNumber());
        assertEquals(STATE_ALLOW, dndProto.getNotificationList().getNumber());
    }

    private void checkDndProtoMatchesDefaultZenConfig(DNDPolicyProto dndProto) {
        // The default zen config is the device defaults.
        assertThat(dndProto.getAlarms().getNumber()).isEqualTo(STATE_ALLOW);
        assertThat(dndProto.getMedia().getNumber()).isEqualTo(STATE_ALLOW);
        assertThat(dndProto.getSystem().getNumber()).isEqualTo(STATE_DISALLOW);
        assertThat(dndProto.getReminders().getNumber()).isEqualTo(STATE_DISALLOW);
        assertThat(dndProto.getCalls().getNumber()).isEqualTo(STATE_ALLOW);
        assertThat(dndProto.getAllowCallsFrom().getNumber()).isEqualTo(PEOPLE_STARRED);
        assertThat(dndProto.getMessages().getNumber()).isEqualTo(STATE_ALLOW);
        assertThat(dndProto.getAllowMessagesFrom().getNumber()).isEqualTo(PEOPLE_STARRED);
        assertThat(dndProto.getEvents().getNumber()).isEqualTo(STATE_DISALLOW);
        assertThat(dndProto.getRepeatCallers().getNumber()).isEqualTo(STATE_ALLOW);
        assertThat(dndProto.getConversations().getNumber()).isEqualTo(STATE_ALLOW);
        assertThat(dndProto.getAllowConversationsFrom().getNumber()).isEqualTo(CONV_IMPORTANT);
        assertThat(dndProto.getFullscreen().getNumber()).isEqualTo(STATE_DISALLOW);
        assertThat(dndProto.getLights().getNumber()).isEqualTo(STATE_DISALLOW);
        assertThat(dndProto.getPeek().getNumber()).isEqualTo(STATE_DISALLOW);
        assertThat(dndProto.getStatusBar().getNumber()).isEqualTo(STATE_ALLOW);
        assertThat(dndProto.getBadge().getNumber()).isEqualTo(STATE_ALLOW);
        assertThat(dndProto.getAmbient().getNumber()).isEqualTo(STATE_DISALLOW);
        assertThat(dndProto.getNotificationList().getNumber()).isEqualTo(STATE_ALLOW);
        assertThat(dndProto.getAllowChannels().getNumber()).isEqualTo(
                DNDProtoEnums.CHANNEL_POLICY_PRIORITY);
    }

    private static String getZenLog() {
        StringWriter zenLogWriter = new StringWriter();
        ZenLog.dump(new PrintWriter(zenLogWriter), "");
        return zenLogWriter.toString();
    }

    /**
     * Wrapper to use TypedXmlPullParser as XmlResourceParser for Resources.getXml()
     */
    final class XmlResourceParserImpl implements XmlResourceParser {
        private TypedXmlPullParser parser;

        public XmlResourceParserImpl(TypedXmlPullParser parser) {
            this.parser = parser;
        }

        public int getEventType() throws XmlPullParserException {
            return parser.getEventType();
        }

        @Override
        public void setFeature(String name, boolean state) throws XmlPullParserException {
            parser.setFeature(name, state);
        }

        @Override
        public boolean getFeature(String name) {
            return false;
        }

        @Override
        public void setProperty(String name, Object value) throws XmlPullParserException {
            parser.setProperty(name, value);
        }

        @Override
        public Object getProperty(String name) {
            return parser.getProperty(name);
        }

        @Override
        public void setInput(Reader in) throws XmlPullParserException {
            parser.setInput(in);
        }

        @Override
        public void setInput(InputStream inputStream, String inputEncoding)
                throws XmlPullParserException {
            parser.setInput(inputStream, inputEncoding);
        }

        @Override
        public String getInputEncoding() {
            return parser.getInputEncoding();
        }

        @Override
        public void defineEntityReplacementText(String entityName, String replacementText)
                throws XmlPullParserException {
            parser.defineEntityReplacementText(entityName, replacementText);
        }

        @Override
        public int getNamespaceCount(int depth) throws XmlPullParserException {
            return parser.getNamespaceCount(depth);
        }

        @Override
        public String getNamespacePrefix(int pos) throws XmlPullParserException {
            return parser.getNamespacePrefix(pos);
        }

        @Override
        public String getNamespaceUri(int pos) throws XmlPullParserException {
            return parser.getNamespaceUri(pos);
        }

        @Override
        public String getNamespace(String prefix) {
            return parser.getNamespace(prefix);
        }

        @Override
        public int getDepth() {
            return parser.getDepth();
        }

        @Override
        public String getPositionDescription() {
            return parser.getPositionDescription();
        }

        @Override
        public int getLineNumber() {
            return parser.getLineNumber();
        }

        @Override
        public int getColumnNumber() {
            return parser.getColumnNumber();
        }

        @Override
        public boolean isWhitespace() throws XmlPullParserException {
            return parser.isWhitespace();
        }

        @Override
        public String getText() {
            return parser.getText();
        }

        @Override
        public char[] getTextCharacters(int[] holderForStartAndLength) {
            return parser.getTextCharacters(holderForStartAndLength);
        }

        @Override
        public String getNamespace() {
            return parser.getNamespace();
        }

        @Override
        public String getName() {
            return parser.getName();
        }

        @Override
        public String getPrefix() {
            return parser.getPrefix();
        }

        @Override
        public boolean isEmptyElementTag() throws XmlPullParserException {
            return false;
        }

        @Override
        public int getAttributeCount() {
            return parser.getAttributeCount();
        }

        public int next() throws IOException, XmlPullParserException {
            return parser.next();
        }

        @Override
        public int nextToken() throws XmlPullParserException, IOException {
            return parser.next();
        }

        @Override
        public void require(int type, String namespace, String name)
                throws XmlPullParserException, IOException {
            parser.require(type, namespace, name);
        }

        @Override
        public String nextText() throws XmlPullParserException, IOException {
            return parser.nextText();
        }

        @Override
        public String getAttributeNamespace(int index) {
            return "";
        }

        @Override
        public String getAttributeName(int index) {
            return parser.getAttributeName(index);
        }

        @Override
        public String getAttributePrefix(int index) {
            return parser.getAttributePrefix(index);
        }

        @Override
        public String getAttributeType(int index) {
            return parser.getAttributeType(index);
        }

        @Override
        public boolean isAttributeDefault(int index) {
            return parser.isAttributeDefault(index);
        }

        @Override
        public String getAttributeValue(int index) {
            return parser.getAttributeValue(index);
        }

        @Override
        public String getAttributeValue(String namespace, String name) {
            return parser.getAttributeValue(namespace, name);
        }

        @Override
        public int getAttributeNameResource(int index) {
            return 0;
        }

        @Override
        public int getAttributeListValue(String namespace, String attribute, String[] options,
                int defaultValue) {
            return 0;
        }

        @Override
        public boolean getAttributeBooleanValue(String namespace, String attribute,
                boolean defaultValue) {
            return false;
        }

        @Override
        public int getAttributeResourceValue(String namespace, String attribute, int defaultValue) {
            return 0;
        }

        @Override
        public int getAttributeIntValue(String namespace, String attribute, int defaultValue) {
            return 0;
        }

        @Override
        public int getAttributeUnsignedIntValue(String namespace, String attribute,
                int defaultValue) {
            return 0;
        }

        @Override
        public float getAttributeFloatValue(String namespace, String attribute,
                float defaultValue) {
            return 0;
        }

        @Override
        public int getAttributeListValue(int index, String[] options, int defaultValue) {
            return 0;
        }

        @Override
        public boolean getAttributeBooleanValue(int index, boolean defaultValue) {
            return false;
        }

        @Override
        public int getAttributeResourceValue(int index, int defaultValue) {
            return 0;
        }

        @Override
        public int getAttributeIntValue(int index, int defaultValue) {
            return 0;
        }

        @Override
        public int getAttributeUnsignedIntValue(int index, int defaultValue) {
            return 0;
        }

        @Override
        public float getAttributeFloatValue(int index, float defaultValue) {
            return 0;
        }

        @Override
        public String getIdAttribute() {
            return null;
        }

        @Override
        public String getClassAttribute() {
            return null;
        }

        @Override
        public int getIdAttributeResourceValue(int defaultValue) {
            return 0;
        }

        @Override
        public int getStyleAttribute() {
            return 0;
        }

        @Override
        public void close() {
        }

        @Override
        public int nextTag() throws IOException, XmlPullParserException {
            return parser.nextTag();
        }
    }

    private static class PackageConditionProviderService extends ConditionProviderService {

        @Override
        public void onConnected() { }

        @Override
        public void onSubscribe(Uri conditionId) { }

        @Override
        public void onUnsubscribe(Uri conditionId) { }
    }

    private static class TestClock extends SimpleClock {
        private long mNowMillis = 441644400000L;

        private TestClock() {
            super(ZoneOffset.UTC);
        }

        @Override
        public long millis() {
            return mNowMillis;
        }

        private void setNow(Instant instant) {
            mNowMillis = instant.toEpochMilli();
        }

        private void setNowMillis(long millis) {
            mNowMillis = millis;
        }

        private void advanceByMillis(long millis) {
            mNowMillis += millis;
        }
    }
}
