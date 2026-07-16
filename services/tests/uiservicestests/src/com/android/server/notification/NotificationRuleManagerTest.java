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

package com.android.server.notification;


import static android.app.Notification.CATEGORY_ALARM;
import static android.app.Notification.CATEGORY_MESSAGE;
import static android.app.Notification.FLAG_PROMOTED_ONGOING;
import static android.app.NotificationChannel.getChannelIdForBundleType;
import static android.app.NotificationLoggingConstants.DATA_TYPE_NOTIFICATION_RULES;
import static android.app.NotificationManager.IMPORTANCE_LOW;
import static android.app.NotificationManager.IMPORTANCE_NONE;
import static android.app.NotificationRule.Action.PRIMARY_ACTION_BLOCK;
import static android.app.NotificationRule.Action.PRIMARY_ACTION_BUNDLE;
import static android.app.NotificationRule.Action.PRIMARY_ACTION_HIGHLIGHT;
import static android.app.NotificationRule.Action.PRIMARY_ACTION_HIGHLIGHT_AND_ALERT;
import static android.app.NotificationRule.Action.PRIMARY_ACTION_LOW;
import static android.app.NotificationRule.Filter.APP_STORE_CATEGORY_ENTERTAINMENT;
import static android.app.NotificationRule.Filter.APP_STORE_CATEGORY_GAMES;
import static android.app.NotificationRule.Filter.CONVERSATION_LEVEL_PRIORITY;
import static android.app.NotificationRule.Filter.MESSAGE_TYPE_DIRECT;
import static android.app.NotificationRule.RESERVED_ID_IMPORTANT_NOTIFICATIONS;
import static android.app.NotificationRule.RESERVED_ID_PRIORITY_CONVERSATIONS;
import static android.app.NotificationRule.RESERVED_ID_PROMOTED;
import static android.app.NotificationRule.RESERVED_ID_STATIC_BUNDLES;
import static android.os.UserHandle.USER_ALL;
import static android.service.notification.Adjustment.KEY_BREAKTHROUGH_ALL_MODES;
import static android.service.notification.Adjustment.KEY_DYNAMIC_BUNDLE;
import static android.service.notification.Adjustment.KEY_HIGHLIGHT;
import static android.service.notification.Adjustment.KEY_IMPORTANCE;
import static android.service.notification.Adjustment.KEY_LIGHT;
import static android.service.notification.Adjustment.KEY_MODE_BREAKTHROUGH_LIST;
import static android.service.notification.Adjustment.KEY_NOTIFICATION_RULES;
import static android.service.notification.Adjustment.KEY_SOUND;
import static android.service.notification.Adjustment.TYPE_CONTENT_RECOMMENDATION;
import static android.service.notification.Adjustment.TYPE_NEWS;
import static android.service.notification.Adjustment.TYPE_OTHER;
import static android.service.notification.Adjustment.TYPE_PROMOTION;
import static android.service.notification.Adjustment.TYPE_SOCIAL_MEDIA;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import static java.util.Collections.emptyList;

import android.app.ActivityManager;
import android.app.Flags;
import android.app.NotificationRule;
import android.app.NotificationRule.DynamicBundle;
import android.app.backup.BackupRestoreEventLogger;
import android.content.pm.PackageManager;
import android.content.pm.UserInfo;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Parcel;
import android.os.UserHandle;
import android.os.UserManager;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.provider.Settings;
import android.service.notification.Adjustment;
import android.util.Xml;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import com.android.modules.utils.TypedXmlPullParser;
import com.android.modules.utils.TypedXmlSerializer;
import com.android.server.LocalServices;
import com.android.server.UiServiceTestCase;
import com.android.server.pm.UserManagerInternal;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.StringReader;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@SmallTest
@RunWith(AndroidJUnit4.class)
@EnableFlags({Flags.FLAG_NM_CONTEXTUAL_DISPLAY_LAUNCH})
public class NotificationRuleManagerTest extends UiServiceTestCase {
    private static final String PKG_NAME = "pkg.name";
    private static final String PKG_PROFILE_NAME = "pkg.profile";

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Mock
    BackupRestoreEventLogger mLogger;
    @Mock
    private NotificationManagerPrivate mNmPrivate;
    private UserInfo mUser;
    private UserInfo mUserSecondary;
    private UserInfo mUserProfile;
    private UserInfo mUserSecondaryProfile;
    @Mock
    private UserManagerInternal mUmInternal;
    @Mock
    private UserManager mUm;
    @Mock
    private PackageManager mPm;
    @Mock
    private Clock mClock;

    private NotificationRuleManager underTest;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);

        mUser = new UserInfo(ActivityManager.getCurrentUser(), "current", UserInfo.FLAG_FULL);
        mUserSecondary = new UserInfo(mUser.id + 10, "secondary", UserInfo.FLAG_FULL);
        mUserProfile = new UserInfo(mUser.id + 1, "profile", null, UserInfo.FLAG_PROFILE,
                UserManager.USER_TYPE_PROFILE_MANAGED);
        mUserSecondaryProfile = new UserInfo(mUserSecondary.id + 10, "managed", null,
                UserInfo.FLAG_PROFILE, UserManager.USER_TYPE_PROFILE_MANAGED);

        LocalServices.removeServiceForTest(UserManagerInternal.class);
        LocalServices.addService(UserManagerInternal.class, mUmInternal);

        mContext.setMockPackageManager(mPm);
        mContext.addMockSystemService(UserManager.class, mUm);

        when(mUmInternal.exists(mUser.id)).thenReturn(true);
        when(mUmInternal.exists(mUserSecondary.id)).thenReturn(true);
        when(mUmInternal.exists(mUserProfile.id)).thenReturn(true);
        when(mUmInternal.exists(mUserSecondaryProfile.id)).thenReturn(true);

        when(mUmInternal.getProfileParentId(mUser.id)).thenReturn(mUser.id);
        when(mUmInternal.getProfileParentId(mUserSecondary.id)).thenReturn(mUserSecondary.id);
        when(mUmInternal.getProfileParentId(mUserProfile.id)).thenReturn(mUser.id);
        when(mUmInternal.getProfileParentId(mUserSecondaryProfile.id)).thenReturn(
                mUserSecondary.id);

        when(mUmInternal.getUserInfo(mUser.id)).thenReturn(mUser);
        when(mUmInternal.getUserInfo(mUserProfile.id)).thenReturn(mUserProfile);
        when(mUmInternal.getUserInfo(mUserSecondary.id)).thenReturn(mUserSecondary);
        when(mUmInternal.getUserInfo(mUserSecondaryProfile.id)).thenReturn(mUserSecondaryProfile);

        when(mUm.getUserInfo(mUser.id)).thenReturn(mUser);
        when(mUm.getUserInfo(mUserProfile.id)).thenReturn(mUserProfile);
        when(mUm.getUserInfo(mUserSecondary.id)).thenReturn(mUserSecondary);
        when(mUm.getUserInfo(mUserSecondaryProfile.id)).thenReturn(mUserSecondaryProfile);

        when(mUm.getProfileParent(mUser.id)).thenReturn(mUser);
        when(mUm.getProfileParent(mUserSecondary.id)).thenReturn(mUserSecondary);
        when(mUm.getProfileParent(mUserProfile.id)).thenReturn(mUser);
        when(mUm.getProfileParent(mUserSecondaryProfile.id)).thenReturn(mUserSecondary);
        when(mUm.getProfiles(mUser.id)).thenReturn(List.of(mUser, mUserProfile));
        when(mUm.getProfiles(mUserSecondary.id)).thenReturn(
                List.of(mUserSecondary, mUserSecondaryProfile));

        when(mClock.millis()).thenReturn(System.currentTimeMillis());
        underTest = new NotificationRuleManager(mContext, mNmPrivate, mClock);
    }

    private void writeAndReadXml(boolean forBackupRestore, int userId)
            throws Exception {
        TypedXmlSerializer serializer = Xml.newFastSerializer();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        serializer.setOutput(new BufferedOutputStream(baos), "utf-8");
        serializer.startDocument(null, true);

        underTest.writeXml(serializer, forBackupRestore, userId,
                (forBackupRestore && Flags.backupRestoreLogging()) ? mLogger : null);
        serializer.endDocument();
        serializer.flush();

        // Uncomment if needed for debugging
        // Log.v(getClass().getSimpleName(), baos.toString("UTF-8"));

        TypedXmlPullParser parser = Xml.newFastPullParser();
        byte[] byteArray = baos.toByteArray();
        parser.setInput(new BufferedInputStream(new ByteArrayInputStream(byteArray)), null);
        parser.nextTag();

        underTest = new NotificationRuleManager(mContext, mNmPrivate, mClock);
        underTest.readXml(parser, forBackupRestore, userId,
                (forBackupRestore && Flags.backupRestoreLogging()) ? mLogger : null);
    }

    private NotificationRule createRule(int id, boolean isEnabled) {
        return new NotificationRule.Builder(id, new NotificationRule.Action(PRIMARY_ACTION_LOW))
                .setEnabled(isEnabled).build();
    }

    private static NotificationRule.Filter createFullFilter() {
        List<String> categories = List.of(CATEGORY_MESSAGE, CATEGORY_ALARM);
        int contactLevel = NotificationRule.Filter.CONTACT_LEVEL_CONTACT;
        int conversationLevel = CONVERSATION_LEVEL_PRIORITY;
        List<Uri> contacts = List.of(Uri.EMPTY, Uri.fromParts("hi", "hi", "hi"));
        List<Integer> excludedPackages = List.of(1234, 4321);
        List<Integer> includedPackages = List.of(5678, 8765);
        int flagMask = FLAG_PROMOTED_ONGOING;
        List<String> keywords = List.of("keyword", "another");
        List<NotificationRule.PerUserPackageIdentifier> shortcutIds = List.of(
                new NotificationRule.PerUserPackageIdentifier(UserHandle.SYSTEM, "pkg", "abc"),
                new NotificationRule.PerUserPackageIdentifier(UserHandle.SYSTEM, "pkg", "def"));
        List<Integer> staticBundleTypes = List.of(Adjustment.TYPE_NEWS, Adjustment.TYPE_PROMOTION);
        List<UserHandle> userHandles = List.of(UserHandle.SYSTEM, UserHandle.CURRENT);
        List<Integer> appStoreCategories = List.of(APP_STORE_CATEGORY_GAMES,
                APP_STORE_CATEGORY_ENTERTAINMENT);
        int messageType = MESSAGE_TYPE_DIRECT;

        // Restored fields do not affect the functionality of the filter, but should still be
        // persisted accurately.
        List<String> includedWithoutUids = List.of("unknown|0", "another|1");
        List<String> excludedWithoutUids = List.of("whatif|0", "noideadog|1");
        List<Integer> unknownUsers = List.of(UserInfo.FLAG_MANAGED_PROFILE);
        long creationTime = System.currentTimeMillis();

        return new NotificationRule.Filter.Builder()
                .setCategories(categories)
                .setContactLevel(contactLevel)
                .setConversationLevel(conversationLevel)
                .setContacts(contacts)
                .setExcludedPackageUids(excludedPackages)
                .setFlags(flagMask)
                .setIncludedPackageUids(includedPackages)
                .setKeywords(keywords)
                .setShortcutIds(shortcutIds)
                .setStaticBundleTypes(staticBundleTypes)
                .setUsers(userHandles)
                .setMessageType(messageType)
                .setAppStoreCategories(appStoreCategories)
                .setIncludedPackagesWithoutUids(includedWithoutUids)
                .setExcludedPackagesWithoutUids(excludedWithoutUids)
                .setRestoredUnknownUsers(unknownUsers)
                .setCreationTime(creationTime)
                .build();
    }

    static NotificationRule createFullRule(int id, String name, boolean isEnabled) {
        int primaryAction = NotificationRule.Action.PRIMARY_ACTION_BUNDLE;
        String editAction = "editAction";
        String bundleName = "bundleName";
        String emojiIcon = "\uD83D\uDE42";
        int lightColor = Color.RED;
        List<String> modes = List.of("manual", "bedtime");
        Uri soundHaptics = Settings.System.DEFAULT_NOTIFICATION_URI;
        List<Integer> days = List.of(0, 1);
        int startHour = 1;
        int startMinute = 30;
        int endHour = 3;
        int endMinute = 45;
        double latitude = 5.0;
        double longitude = 20.0;
        float radius = 10f;
        LocalDateTime oneTimeStart = LocalDateTime.now();
        LocalDateTime oneTimeEnd = oneTimeStart.plusHours(2);

        return new NotificationRule.Builder(id,
                new NotificationRule.Action.Builder(primaryAction)
                        .setDynamicBundleName(bundleName)
                        .setDynamicBundleEmojiIcon(emojiIcon)
                        .setLightColorOverride(lightColor)
                        .setModeBreakthroughIds(modes)
                        .setSoundHapticOverride(soundHaptics)
                        .build())
                .setConditions(List.of(
                        NotificationRule.Condition.createTimeCondition(
                                days, startHour, startMinute, endHour, endMinute),
                        NotificationRule.Condition.createLocationCondition(
                                latitude, longitude, radius),
                        NotificationRule.Condition.createOneTimeCondition(oneTimeStart, oneTimeEnd))
                )
                .setFilters(List.of(createFullFilter()))
                .setCanBeDisabled(false)
                .setEditIntentAction(editAction)
                .setEnabled(isEnabled)
                .build();
    }

    @Test
    public void testWriteToParcel() {
        NotificationRule rule = createFullRule(101, "name", false);

        Parcel parcel = Parcel.obtain();
        rule.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        NotificationRule actual = NotificationRule.CREATOR.createFromParcel(parcel);

        assertThat(actual).isEqualTo(rule);

    }

    @Test
    public void addRule() {
        NotificationRule rule = createRule(100, true);
        underTest.addNotificationRule(mUser.id, 0, rule);

        assertThat(underTest.getNotificationRule(mUser.id, 100)).isEqualTo(rule);
    }

    @Test
    public void addRule_outOfRange_negative() {
        NotificationRule rule = createRule(100, true);
        underTest.addNotificationRule(mUser.id, -10, rule);

        assertThat(underTest.getNotificationRule(mUser.id, 100)).isEqualTo(rule);
    }

    @Test
    public void addRule_outOfRange_positive() {
        NotificationRule rule = createRule(100, true);
        underTest.addNotificationRule(mUser.id, 10, rule);

        assertThat(underTest.getNotificationRule(mUser.id, 100)).isEqualTo(rule);
    }

    @Test
    public void addRule_withSameId() {
        NotificationRule rule = createRule(100, true);
        underTest.addNotificationRule(mUser.id, 0, rule);
        NotificationRule rule2 = createRule(100, true);
        underTest.addNotificationRule(mUser.id, 0, rule2);

        assertThat(underTest.getNotificationRules(mUser.id).size()).isEqualTo(1);
        assertThat(underTest.getNotificationRule(mUser.id, 100)).isEqualTo(rule);
    }

    @Test
    public void addRule_multiUser() {
        NotificationRule rule = createRule(100, true);
        underTest.addNotificationRule(mUser.id, 0, rule);
        NotificationRule rule2 = createRule(100, true);
        underTest.addNotificationRule(mUserSecondary.id, 0, rule2);

        assertThat(underTest.getNotificationRules(mUser.id)).containsExactly(rule);
        assertThat(underTest.getNotificationRules(mUserSecondary.id)).containsExactly(rule2);
    }

    @Test
    public void updateRule() {
        NotificationRule rule = createRule(100, true);
        underTest.addNotificationRule(mUser.id, 0, rule);

        NotificationRule updatedRule = createRule(100, false);
        underTest.updateNotificationRule(mUser.id, updatedRule);

        assertThat(underTest.getNotificationRules(mUser.id)).contains(updatedRule);
        assertThat(underTest.getNotificationRules(mUser.id)).doesNotContain(rule);
    }

    @Test
    public void removeRule() {
        NotificationRule rule = createRule(100, true);
        underTest.addNotificationRule(mUser.id, 0, rule);
        assertThat(underTest.getNotificationRules(mUser.id)).contains(rule);

        assertThat(underTest.removeNotificationRule(mUser.id, rule.getId())).isTrue();
        assertThat(underTest.getNotificationRules(mUser.id)).doesNotContain(rule);
    }

    @Test
    public void removeRule_doesNotExist() {
        assertThat(underTest.removeNotificationRule(mUser.id, 100)).isFalse();
    }

    @Test
    public void removeRule_failsForReservedIds() {
        NotificationRule rule1 = createRule(RESERVED_ID_PROMOTED, true);
        underTest.addNotificationRule(mUser.id, 0, rule1);
        NotificationRule rule2 = createRule(RESERVED_ID_STATIC_BUNDLES, true);
        underTest.addNotificationRule(mUser.id, 0, rule2);
        NotificationRule rule3 = createRule(RESERVED_ID_IMPORTANT_NOTIFICATIONS, true);
        underTest.addNotificationRule(mUser.id, 0, rule3);
        NotificationRule rule4 = createRule(RESERVED_ID_PRIORITY_CONVERSATIONS, true);
        underTest.addNotificationRule(mUser.id, 0, rule4);

        underTest.removeNotificationRule(mUser.id, rule1.getId());
        underTest.removeNotificationRule(mUser.id, rule2.getId());
        underTest.removeNotificationRule(mUser.id, rule3.getId());
        underTest.removeNotificationRule(mUser.id, rule4.getId());

        assertThat(underTest.getNotificationRules(mUser.id)).containsAtLeastElementsIn(
                List.of(rule1, rule2, rule3, rule4));
    }

    @Test
    public void setNotificationRules() {
        NotificationRule rule1 = createRule(RESERVED_ID_PROMOTED, true);
        NotificationRule rule2 = createRule(RESERVED_ID_STATIC_BUNDLES, true);
        NotificationRule rule3 = createRule(RESERVED_ID_IMPORTANT_NOTIFICATIONS, true);
        NotificationRule rule4 = createRule(RESERVED_ID_PRIORITY_CONVERSATIONS, true);
        NotificationRule rule5 = createRule(101, true);
        underTest.setNotificationRules(mUser.id, List.of(rule1, rule2, rule3, rule4, rule5));

        assertThat(underTest.getNotificationRules(mUser.id)).containsExactly(
                rule1, rule2, rule3, rule4, rule5);
    }

    @Test
    public void onUserRemoved() {
        NotificationRule rule = createRule(RESERVED_ID_PROMOTED, true);
        underTest.addNotificationRule(mUser.id, 0, rule);

        underTest.onUserRemoved(mUser.id);

        assertThat(underTest.getNotificationRules(mUser.id)).isEmpty();
    }

    @Test
    public void onNotificationAssistantChanged() {
        NotificationRule rule = createRule(100, true);
        NotificationRule rule1 = createRule(RESERVED_ID_PROMOTED, true);
        NotificationRule rule2 = createRule(RESERVED_ID_STATIC_BUNDLES, true);
        NotificationRule rule3 = createRule(RESERVED_ID_IMPORTANT_NOTIFICATIONS, true);
        NotificationRule rule4 = createRule(RESERVED_ID_PRIORITY_CONVERSATIONS, true);
        underTest.setNotificationRules(mUser.id, List.of(rule, rule1, rule2, rule3, rule4));

        underTest.onNotificationAssistantChanged(mUser.id);

        assertThat(underTest.getNotificationRules(mUser.id)).containsExactly(rule1, rule4);
    }

    @Test
    public void getAdjustmentsForRules_singleRule_highlight() {
        NotificationRule rule = new NotificationRule.Builder(100,
                new NotificationRule.Action.Builder(PRIMARY_ACTION_HIGHLIGHT)
                        .setSoundHapticOverride(Uri.EMPTY)
                        .setModeBreakthroughIds(List.of("manual"))
                        .setLightColorOverride(Color.parseColor("blue"))
                        .build())
                .build();
        underTest.addNotificationRule(mUser.id, 0, rule);

        Bundle signals = new Bundle();
        signals.putIntegerArrayList(KEY_NOTIFICATION_RULES, new ArrayList<>(List.of(100)));
        Adjustment original = new Adjustment("pkg", "key", signals, null, UserHandle.of(mUser.id));

        List<Adjustment> behavioralAdjustments =
                underTest.getAdjustmentsForRules(original, TYPE_OTHER);
        assertThat(behavioralAdjustments).hasSize(1);
        Adjustment behavioralAdjustment = behavioralAdjustments.get(0);
        assertThat(behavioralAdjustment.getPackage()).isEqualTo(original.getPackage());
        assertThat(behavioralAdjustment.getKey()).isEqualTo(original.getKey());
        assertThat(behavioralAdjustment.getUserHandle()).isEqualTo(original.getUserHandle());
        assertThat(behavioralAdjustment.getOriginatingRuleId()).isEqualTo(rule.getId());
        Bundle actualSignals = behavioralAdjustment.getSignals();

        assertThat(actualSignals.getBoolean(KEY_HIGHLIGHT)).isEqualTo(true);
        assertThat(actualSignals.getParcelable(KEY_SOUND, Uri.class)).isEqualTo(Uri.EMPTY);
        assertThat(actualSignals.getStringArrayList(KEY_MODE_BREAKTHROUGH_LIST))
                .containsExactly("manual");
        assertThat(actualSignals.getInt(KEY_LIGHT)).isEqualTo(Color.parseColor("blue"));
    }

    @Test
    public void getAdjustmentsForRules_singleRule_highlightAndAlert() {
        NotificationRule rule = new NotificationRule.Builder(100,
                new NotificationRule.Action.Builder(PRIMARY_ACTION_HIGHLIGHT_AND_ALERT)
                        .setSoundHapticOverride(Uri.EMPTY)
                        .setModeBreakthroughIds(List.of("manual"))
                        .setLightColorOverride(Color.parseColor("blue"))
                        .build())
                .build();
        underTest.addNotificationRule(mUser.id, 0, rule);

        Bundle signals = new Bundle();
        signals.putIntegerArrayList(KEY_NOTIFICATION_RULES, new ArrayList<>(List.of(100)));
        Adjustment original = new Adjustment("pkg", "key", signals, null, UserHandle.of(mUser.id));

        List<Adjustment> behavioralAdjustments =
                underTest.getAdjustmentsForRules(original, TYPE_OTHER);
        Adjustment behavioralAdjustment = behavioralAdjustments.get(0);
        Bundle actualSignals = behavioralAdjustment.getSignals();

        assertThat(actualSignals.getBoolean(KEY_BREAKTHROUGH_ALL_MODES, false)).isTrue();
        assertThat(actualSignals.getBoolean(KEY_HIGHLIGHT, false)).isTrue();
        assertThat(actualSignals.getParcelable(KEY_SOUND, Uri.class)).isEqualTo(Uri.EMPTY);
        assertThat(actualSignals.getStringArrayList(KEY_MODE_BREAKTHROUGH_LIST)).
                containsExactly("manual");
        assertThat(actualSignals.getInt(KEY_LIGHT)).isEqualTo(Color.parseColor("blue"));
    }

    @Test
    public void getAdjustmentsForRules_singleRule_low() {
        NotificationRule rule = new NotificationRule.Builder(100,
                new NotificationRule.Action.Builder(PRIMARY_ACTION_LOW)
                        .build())
                .build();
        underTest.addNotificationRule(mUser.id, 0, rule);

        Bundle signals = new Bundle();
        signals.putIntegerArrayList(KEY_NOTIFICATION_RULES, new ArrayList<>(List.of(100)));
        Adjustment original = new Adjustment("pkg", "key", signals, null, UserHandle.of(mUser.id));

        List<Adjustment> behavioralAdjustments =
                underTest.getAdjustmentsForRules(original, TYPE_OTHER);
        Adjustment behavioralAdjustment = behavioralAdjustments.get(0);
        Bundle actualSignals = behavioralAdjustment.getSignals();

        assertThat(actualSignals.getInt(KEY_IMPORTANCE)).isEqualTo(IMPORTANCE_LOW);
        assertThat(actualSignals.containsKey(KEY_SOUND)).isFalse();
        assertThat(actualSignals.containsKey(KEY_MODE_BREAKTHROUGH_LIST)).isFalse();
        assertThat(actualSignals.containsKey(KEY_LIGHT)).isFalse();
    }

    @Test
    public void getAdjustmentsForRules_singleRule_bundle() {
        NotificationRule rule = new NotificationRule.Builder(100,
                new NotificationRule.Action.Builder(PRIMARY_ACTION_BUNDLE)
                        .build())
                .build();
        underTest.addNotificationRule(mUser.id, 0, rule);

        Bundle signals = new Bundle();
        signals.putIntegerArrayList(KEY_NOTIFICATION_RULES, new ArrayList<>(List.of(100)));
        Adjustment original = new Adjustment("pkg", "key", signals, null, UserHandle.of(mUser.id));

        List<Adjustment> behavioralAdjustments =
                underTest.getAdjustmentsForRules(original, TYPE_OTHER);
        Adjustment behavioralAdjustment = behavioralAdjustments.get(0);
        Bundle actualSignals = behavioralAdjustment.getSignals();

        assertThat(actualSignals.getParcelable(
                KEY_DYNAMIC_BUNDLE, DynamicBundle.class).getChannelId())
                .isEqualTo(getChannelIdForBundleType(rule.getId()));
    }

    @Test
    public void getAdjustmentsForRules_singleRule_staticBundle() {
        underTest.onUserAdded(mUserId);

        Bundle signals = new Bundle();
        signals.putIntegerArrayList(KEY_NOTIFICATION_RULES,
                new ArrayList<>(List.of(RESERVED_ID_STATIC_BUNDLES)));
        Adjustment original = new Adjustment("pkg", "key", signals, null, UserHandle.of(mUser.id));

        List<Adjustment> behavioralAdjustments =
                underTest.getAdjustmentsForRules(original, TYPE_NEWS);
        Adjustment behavioralAdjustment = behavioralAdjustments.get(0);
        Bundle actualSignals = behavioralAdjustment.getSignals();

        assertThat(actualSignals.getParcelable(
                KEY_DYNAMIC_BUNDLE, DynamicBundle.class).getChannelId())
                .isEqualTo(getChannelIdForBundleType(TYPE_NEWS));
    }

    @Test
    public void getAdjustmentsForRules_singleRule_block() {
        NotificationRule rule = new NotificationRule.Builder(100,
                new NotificationRule.Action.Builder(PRIMARY_ACTION_BLOCK)
                        .build())
                .build();
        underTest.addNotificationRule(mUser.id, 0, rule);

        Bundle signals = new Bundle();
        signals.putIntegerArrayList(KEY_NOTIFICATION_RULES, new ArrayList<>(List.of(100)));
        Adjustment original = new Adjustment("pkg", "key", signals, null, UserHandle.of(mUser.id));

        List<Adjustment> behavioralAdjustments =
                underTest.getAdjustmentsForRules(original, TYPE_OTHER);
        Adjustment behavioralAdjustment = behavioralAdjustments.get(0);
        Bundle actualSignals = behavioralAdjustment.getSignals();

        assertThat(actualSignals.getInt(KEY_IMPORTANCE)).isEqualTo(IMPORTANCE_NONE);
    }

    @Test
    public void getAdjustmentsForRules_multipleRules_mixedImportance() {
        NotificationRule rule = new NotificationRule.Builder(100,
                new NotificationRule.Action.Builder(PRIMARY_ACTION_HIGHLIGHT)
                        .setSoundHapticOverride(Uri.EMPTY)
                        .setModeBreakthroughIds(List.of("manual"))
                        .setLightColorOverride(Color.parseColor("blue"))
                        .build())
                .build();
        NotificationRule rule2 = new NotificationRule.Builder(101,
                new NotificationRule.Action.Builder(PRIMARY_ACTION_HIGHLIGHT_AND_ALERT)
                        .setSoundHapticOverride(Uri.fromParts("hi", "hi", "hi"))
                        .setModeBreakthroughIds(List.of("bedtime"))
                        .setLightColorOverride(Color.parseColor("red"))
                        .build())
                .build();
        underTest.setNotificationRules(mUser.id, List.of(rule, rule2));

        Bundle signals = new Bundle();
        signals.putIntegerArrayList(KEY_NOTIFICATION_RULES,
                new ArrayList<>(List.of(101, 101, RESERVED_ID_STATIC_BUNDLES)));
        Adjustment original = new Adjustment("pkg", "key", signals, null, UserHandle.of(mUser.id));

        List<Adjustment> behavioralAdjustments =
                underTest.getAdjustmentsForRules(original, TYPE_OTHER);
        assertThat(behavioralAdjustments).hasSize(1);

        Adjustment behavioralAdjustment101 = behavioralAdjustments.get(0);
        assertThat(behavioralAdjustment101.getOriginatingRuleId()).isEqualTo(rule2.getId());
        Bundle actualSignals = behavioralAdjustment101.getSignals();
        assertThat(actualSignals.getBoolean(KEY_HIGHLIGHT)).isEqualTo(true);
        assertThat(actualSignals.getBoolean(KEY_BREAKTHROUGH_ALL_MODES)).isTrue();
        assertThat(actualSignals.getParcelable(KEY_SOUND, Uri.class)).isEqualTo(
                Uri.fromParts("hi", "hi", "hi"));
        assertThat(actualSignals.getStringArrayList(KEY_MODE_BREAKTHROUGH_LIST))
                .containsExactly("bedtime");
        assertThat(actualSignals.getInt(KEY_LIGHT)).isEqualTo(Color.parseColor("red"));
    }

    @Test
    public void getAdjustmentsForRules_multipleRules_sameImportance() {
        NotificationRule rule = new NotificationRule.Builder(100,
                new NotificationRule.Action.Builder(PRIMARY_ACTION_HIGHLIGHT)
                        .setSoundHapticOverride(Uri.EMPTY)
                        .setModeBreakthroughIds(List.of("manual"))
                        .setLightColorOverride(Color.parseColor("blue"))
                        .build())
                .build();
        NotificationRule rule2 = new NotificationRule.Builder(101,
                new NotificationRule.Action.Builder(PRIMARY_ACTION_HIGHLIGHT)
                        .setSoundHapticOverride(Uri.fromParts("hi", "hi", "hi"))
                        .setModeBreakthroughIds(List.of("bedtime"))
                        .setLightColorOverride(Color.parseColor("red"))
                        .build())
                .build();
        underTest.setNotificationRules(mUser.id, List.of(rule, rule2));

        Bundle signals = new Bundle();
        signals.putIntegerArrayList(KEY_NOTIFICATION_RULES,
                new ArrayList<>(List.of(101, 100)));
        Adjustment original = new Adjustment("pkg", "key", signals, null, UserHandle.of(mUser.id));

        List<Adjustment> behavioralAdjustments =
                underTest.getAdjustmentsForRules(original, TYPE_OTHER);
        assertThat(behavioralAdjustments).hasSize(2);

        // both are here, in priority order
        Adjustment behavioralAdjustment100 = behavioralAdjustments.get(0);
        assertThat(behavioralAdjustment100.getOriginatingRuleId()).isEqualTo(rule.getId());
        Bundle actualSignals = behavioralAdjustment100.getSignals();
        assertThat(actualSignals.getBoolean(KEY_HIGHLIGHT)).isEqualTo(true);
        assertThat(actualSignals.getParcelable(KEY_SOUND, Uri.class)).isEqualTo(Uri.EMPTY);
        assertThat(actualSignals.getStringArrayList(KEY_MODE_BREAKTHROUGH_LIST))
                .containsExactly("manual");
        assertThat(actualSignals.getInt(KEY_LIGHT)).isEqualTo(Color.parseColor("blue"));

        Adjustment behavioralAdjustment101 = behavioralAdjustments.get(1);
        assertThat(behavioralAdjustment101.getOriginatingRuleId()).isEqualTo(rule2.getId());
        actualSignals = behavioralAdjustment101.getSignals();
        assertThat(actualSignals.getBoolean(KEY_HIGHLIGHT)).isEqualTo(true);
        assertThat(actualSignals.getParcelable(KEY_SOUND, Uri.class)).isEqualTo(
                Uri.fromParts("hi", "hi", "hi"));
        assertThat(actualSignals.getStringArrayList(KEY_MODE_BREAKTHROUGH_LIST))
                .containsExactly("bedtime");
        assertThat(actualSignals.getInt(KEY_LIGHT)).isEqualTo(Color.parseColor("red"));
    }

    @Test
    public void readWriteXml_local() throws Exception {
        NotificationRule rule1User1 = createFullRule(100, "test", true);
        NotificationRule rule2User1 = createFullRule(101, "another", false);
        NotificationRule rule3User1 = createRule(103, true);
        underTest.setNotificationRules(mUser.id, List.of(rule1User1, rule2User1, rule3User1));
        NotificationRule rule1User2 = createFullRule(101, "secondary", true);
        NotificationRule rule2User2 = createFullRule(102, "third", false);
        underTest.setNotificationRules(mUserSecondary.id, List.of(rule1User2, rule2User2));

        writeAndReadXml(false, USER_ALL);

        assertThat(underTest.getNotificationRules(mUser.id))
                .containsExactly(rule1User1, rule2User1, rule3User1).inOrder();
        assertThat(underTest.getNotificationRules(mUserSecondary.id)).containsExactly(
                rule1User2, rule2User2).inOrder();
        assertThat(underTest.getNotificationRules(USER_ALL)).isEmpty();
    }

    @Test(expected = IllegalArgumentException.class)
    public void readWriteXml_local_wrongUser_onWrite() throws Exception {
        NotificationRule rule1User1 = createFullRule(100, "test", true);
        underTest.setNotificationRules(mUser.id, List.of(rule1User1));

        writeAndReadXml(false, mUser.id);
    }

    @Test(expected = IllegalArgumentException.class)
    public void readWriteXml_local_wrongUser_onRead() throws Exception {
        TypedXmlSerializer serializer = Xml.newFastSerializer();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        serializer.setOutput(new BufferedOutputStream(baos), "utf-8");
        serializer.startDocument(null, true);

        NotificationRule rule1User1 = createFullRule(100, "test", true);
        underTest.setNotificationRules(mUser.id, List.of(rule1User1));

        underTest.writeXml(serializer, false, USER_ALL, null);
        serializer.endDocument();
        serializer.flush();

        TypedXmlPullParser parser = Xml.newFastPullParser();
        byte[] byteArray = baos.toByteArray();
        parser.setInput(new BufferedInputStream(new ByteArrayInputStream(byteArray)), null);
        parser.nextTag();

        underTest = new NotificationRuleManager(mContext, mNmPrivate, mClock);
        underTest.readXml(parser, false, mUser.id, null);

        assertThat(underTest.getNotificationRules(mUser.id)).isEmpty();
    }

    @Test
    @EnableFlags({Flags.FLAG_BACKUP_RESTORE_LOGGING})
    public void readWriteXml_backupRestore() throws Exception {
        NotificationRule rule1User1 = createFullRule(100, "test", true);
        NotificationRule rule2User1 = createFullRule(101, "another", false);
        underTest.setNotificationRules(mUser.id, List.of(rule1User1, rule2User1));

        // Because backup & restore uses package names and user types, set up included & excluded
        // package lists for mUserSecondary's rules so that the package manager & user manager know
        // about them.
        int pkgUid = UserHandle.getUid(mUserSecondary.id, 1);
        int pkgProfileUid = UserHandle.getUid(mUserSecondaryProfile.id, 1);
        when(mPm.getPackagesForUid(pkgUid)).thenReturn(new String[]{PKG_NAME});
        when(mPm.getPackagesForUid(pkgProfileUid)).thenReturn(new String[]{PKG_PROFILE_NAME});
        when(mPm.getPackageUidAsUser(PKG_NAME, mUserSecondary.id)).thenReturn(pkgUid);
        when(mPm.getPackageUidAsUser(PKG_PROFILE_NAME, mUserSecondaryProfile.id)).thenReturn(
                pkgProfileUid);

        // start with full filter; replace the included & excluded packages & users
        List<NotificationRule.Filter> filterList = new ArrayList<>();
        filterList.add(new NotificationRule.Filter.Builder(createFullFilter())
                .setIncludedPackageUids(List.of(pkgUid))
                .setExcludedPackageUids(List.of(pkgProfileUid))
                .setUsers(List.of(UserHandle.of(mUserSecondary.id),
                        UserHandle.of(mUserSecondaryProfile.id)))
                .build());

        NotificationRule rule1User2 = new NotificationRule.Builder(
                createFullRule(101, "secondary", true))
                .setFilters(filterList)
                .build();
        NotificationRule rule2User2 = new NotificationRule.Builder(
                createFullRule(102, "third", false))
                .setFilters(filterList)
                .build();
        NotificationRule rule3User2 = createRule(103, true);
        underTest.setNotificationRules(mUserSecondary.id,
                List.of(rule1User2, rule2User2, rule3User2));

        writeAndReadXml(true, mUserSecondary.id);

        if (android.app.Flags.backupRestoreLogging()) {
            verify(mLogger).logItemsBackedUp(DATA_TYPE_NOTIFICATION_RULES, 3);
            verify(mLogger).logItemsRestored(DATA_TYPE_NOTIFICATION_RULES, 3);
            verify(mLogger, never()).logItemsRestoreFailed(anyString(), anyInt(), anyString());
        }

        // On backup & restore, any "restored without uid" fields will not be kept; and the
        // creation time for the filter will be set to the current (clock) time.
        List<NotificationRule.Filter> expectedFilterList = new ArrayList<>();
        expectedFilterList.add(new NotificationRule.Filter.Builder(filterList.get(0))
                .setIncludedPackagesWithoutUids(emptyList())
                .setExcludedPackagesWithoutUids(emptyList())
                .setRestoredUnknownUsers(emptyList())
                .setCreationTime(mClock.millis())
                .build());

        NotificationRule expectedRule1 = new NotificationRule.Builder(rule1User2).setFilters(
                expectedFilterList).build();
        NotificationRule expectedRule2 = new NotificationRule.Builder(rule2User2).setFilters(
                expectedFilterList).build();
        // rule3 didn't start with any unknown fields, so expected unchanged

        assertThat(underTest.getNotificationRules(mUserSecondary.id))
                .containsExactly(expectedRule1, expectedRule2, rule3User2).inOrder();
        assertThat(underTest.getNotificationRules(mUser.id)).isEmpty();
    }

    @Test
    public void readWriteXml_invalidUser() throws Exception {
        final String inputXml = "<notification-rules version=\"1\">\n"
                + "<rules>\n"
                + "<rule user=\"1000\" id=\"100\" "
                + "enabled=\"true\" canBeDisabled=\"true\">\n"
                + "<action primaryAction=\"3\" />\n"  // PRIMARY_ACTION_LOW
                + "</rule>\n"
                + "</rules>\n"
                + "</notification-rules>";
        StringReader reader = new StringReader(inputXml);
        TypedXmlPullParser parser = Xml.newFastPullParser();
        parser.setInput(reader);
        parser.nextTag();
        underTest.readXml(parser, /* forRestore=*/ false, USER_ALL, null);

        assertThat(underTest.getNotificationRules(1000)).isEmpty();
    }

    @Test
    public void readWriteXml_invalidOneTimeCondition() throws Exception {
        // we can't write this invalid input to XML directly from a Condition object, therefore
        // defining malformed input directly by string
        final String inputXml = "<notification-rules version=\"1\">\n"
                + "<rules>\n"
                + "<rule user=\"" + mUser.id + "\" id=\"100\" "
                + "enabled=\"true\" canBeDisabled=\"true\">\n"
                + "<action primaryAction=\"3\" />\n"  // PRIMARY_ACTION_LOW
                + "<condition>\n"
                + "<onetime startTime=\"abcd\" endTime=\"efgh\" />\n"   // invalid
                + "</condition>\n"
                + "</rule>\n"
                + "</rules>\n"
                + "</notification-rules>";
        StringReader reader = new StringReader(inputXml);
        TypedXmlPullParser parser = Xml.newFastPullParser();
        parser.setInput(reader);
        parser.nextTag();
        underTest.readXml(parser, /* forRestore=*/ false, USER_ALL, null);

        // expected outcome: invalid condition was dropped but other attributes remain
        NotificationRule expected = new NotificationRule.Builder(100,
                new NotificationRule.Action(PRIMARY_ACTION_LOW))
                .setEnabled(true)
                .build();

        assertThat(underTest.getNotificationRules(mUser.id)).containsExactly(expected);
    }

    @Test
    public void readWriteXml_local_clearOldRestoredData() throws Exception {
        // create one rule for each user with an old creation time, others with current
        long oldTime = mClock.millis() - NotificationRule.RESTORED_DATA_GRACE_PERIOD_MS
                - Duration.ofDays(1).toMillis();

        ArrayList<NotificationRule.Filter> filterWithOldTimeList = new ArrayList<>();
        filterWithOldTimeList.add(new NotificationRule.Filter.Builder(createFullFilter())
                .setCreationTime(oldTime)
                .build());
        NotificationRule rule1User1 = new NotificationRule.Builder(
                createFullRule(100, "test", true))
                .setFilters(filterWithOldTimeList)
                .build();
        NotificationRule rule2User1 = createFullRule(101, "another", false);
        NotificationRule rule3User1 = createRule(103, true);
        underTest.setNotificationRules(mUser.id, List.of(rule1User1, rule2User1, rule3User1));
        NotificationRule rule1User2 = createFullRule(101, "secondary", true);
        NotificationRule rule2User2 = new NotificationRule.Builder(
                createFullRule(102, "third", false))
                .setFilters(filterWithOldTimeList)
                .build();
        underTest.setNotificationRules(mUserSecondary.id, List.of(rule1User2, rule2User2));

        writeAndReadXml(false, USER_ALL);

        ArrayList<NotificationRule.Filter> expectedFilterList = new ArrayList<>();
        expectedFilterList.add(new NotificationRule.Filter.Builder(createFullFilter())
                .setIncludedPackagesWithoutUids(emptyList())
                .setExcludedPackagesWithoutUids(emptyList())
                .setRestoredUnknownUsers(emptyList())
                .setCreationTime(oldTime)
                .build());
        NotificationRule expectedRule1User1 = new NotificationRule.Builder(rule1User1)
                .setFilters(expectedFilterList)
                .build();
        NotificationRule expectedRule2User2 = new NotificationRule.Builder(rule2User2)
                .setFilters(expectedFilterList)
                .build();

        assertThat(underTest.getNotificationRules(mUser.id))
                .containsExactly(expectedRule1User1, rule2User1, rule3User1).inOrder();
        assertThat(underTest.getNotificationRules(mUserSecondary.id)).containsExactly(
                rule1User2, expectedRule2User2).inOrder();
        assertThat(underTest.getNotificationRules(USER_ALL)).isEmpty();
    }

    @Test
    public void testRestore_afterUserInitialized_doesNotDuplicateRules() throws Exception {
        // Scenario: the user has a backup from a previous device.
        // When on a new device, when the user is created, we'll also create system rules for that
        // user. Therefore, when restored from a backup payload, we should make sure to not
        // recreate a duplicate set of system rules just because they exist in the restored data.
        // Any modified settings for the system rule should be carried over from the restored
        // payload.
        // Though unlikely, the test also checks for the case of "the user added a new rule with
        // the same ID as a pre-existing one before restoring".

        // Setup: user has slightly modified system rule (highlights disabled), and one bonus rule.
        underTest.onUserAdded(mUser.id);
        NotificationRule highlight = underTest.getNotificationRule(
                mUser.id, RESERVED_ID_IMPORTANT_NOTIFICATIONS);
        NotificationRule updated = new NotificationRule.Builder(highlight)
                .setEnabled(false)
                .build();
        underTest.updateNotificationRule(mUser.id, updated);
        underTest.addNotificationRule(mUser.id, 4, createRule(101, false));

        // Setup: create backup payload from previous setup
        TypedXmlSerializer serializer = Xml.newFastSerializer();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        serializer.setOutput(new BufferedOutputStream(baos), "utf-8");
        serializer.startDocument(null, true);

        underTest.writeXml(serializer, /* forBackupRestore= */  true, mUser.id,
                Flags.backupRestoreLogging() ? mLogger : null);
        serializer.endDocument();
        serializer.flush();

        TypedXmlPullParser parser = Xml.newFastPullParser();
        byte[] byteArray = baos.toByteArray();
        parser.setInput(new BufferedInputStream(new ByteArrayInputStream(byteArray)), null);
        parser.nextTag();

        // Reset underTest so previously set up data is gone; add new user.
        underTest = new NotificationRuleManager(mContext, mNmPrivate, mClock);
        underTest.onUserAdded(mUser.id);

        // add extra rule, slightly different from the backed up version (now enabled)
        underTest.addNotificationRule(mUser.id, 4, createRule(101, true));

        // Restore from payload
        underTest.readXml(parser, /* forBackupRestore= */ true, mUser.id,
                Flags.backupRestoreLogging() ? mLogger : null);

        // Expect that the user has exactly the four system rules once each, plus one extra rule.
        assertThat(underTest.getNotificationRules(mUser.id)
                .stream().mapToInt(NotificationRule::getId))
                .containsExactly(RESERVED_ID_PROMOTED, RESERVED_ID_PRIORITY_CONVERSATIONS,
                        RESERVED_ID_STATIC_BUNDLES, RESERVED_ID_IMPORTANT_NOTIFICATIONS, 101);

        // highlights rule should be disabled, as configured in the backed-up payload.
        NotificationRule actualHighlight = underTest.getNotificationRule(
                mUser.id, RESERVED_ID_IMPORTANT_NOTIFICATIONS);
        assertThat(actualHighlight.isEnabled()).isFalse();

        // custom rule should be disabled as in the backup as well
        NotificationRule actualCustom = underTest.getNotificationRule(mUser.id, 101);
        assertThat(actualCustom.isEnabled()).isFalse();
    }

    @Test
    public void testRestore_onPackagesChanged_restoresFromPackagesWithoutUids() throws Exception {
        // If packages are backed up, but unknown when restored: confirm that the package
        // information is restored from the "unknown" state after the packages are added.

        // Set up package manager to associate pkgUid & pkgProfileUid with the associated users
        // and names.
        int pkgUid = UserHandle.getUid(mUser.id, 1);
        int pkgProfileUid = UserHandle.getUid(mUserProfile.id, 1);
        when(mPm.getPackagesForUid(pkgUid)).thenReturn(new String[]{PKG_NAME});
        when(mPm.getPackagesForUid(pkgProfileUid)).thenReturn(new String[]{PKG_PROFILE_NAME});
        when(mPm.getPackageUidAsUser(PKG_NAME, mUser.id)).thenReturn(pkgUid);
        when(mPm.getPackageUidAsUser(PKG_PROFILE_NAME, mUserProfile.id)).thenReturn(
                pkgProfileUid);

        // Filter contains one of these packages in the included list and one in the excluded list
        List<NotificationRule.Filter> filterList = new ArrayList<>();
        filterList.add(new NotificationRule.Filter.Builder()
                .setIncludedPackageUids(List.of(pkgUid))
                .setExcludedPackageUids(List.of(pkgProfileUid))
                .build());

        // Add rule with the filter set up above
        NotificationRule rule = new NotificationRule.Builder(
                createFullRule(101, "rule", true))
                .setFilters(filterList)
                .build();
        underTest.setNotificationRules(mUser.id, List.of(rule));

        // Back up; do not restore yet
        TypedXmlSerializer serializer = Xml.newFastSerializer();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        serializer.setOutput(new BufferedOutputStream(baos), "utf-8");
        serializer.startDocument(null, true);

        underTest.writeXml(serializer, /* forBackupRestore= */  true, mUser.id,
                Flags.backupRestoreLogging() ? mLogger : null);
        serializer.endDocument();
        serializer.flush();

        TypedXmlPullParser parser = Xml.newFastPullParser();
        byte[] byteArray = baos.toByteArray();
        parser.setInput(new BufferedInputStream(new ByteArrayInputStream(byteArray)), null);
        parser.nextTag();

        // Reset underTest so previously set up data is gone; reset package manager so it no longer
        // knows about the UID for these packages.
        underTest = new NotificationRuleManager(mContext, mNmPrivate, mClock);
        when(mPm.getPackageUidAsUser(anyString(), anyInt())).thenThrow(
                new PackageManager.NameNotFoundException());

        // Now restore from payload.
        underTest.readXml(parser, /* forBackupRestore= */ true, mUser.id,
                Flags.backupRestoreLogging() ? mLogger : null);

        // Expected intermediate state: actual package lists are empty.
        NotificationRule intermediate = underTest.getNotificationRule(mUser.id, 101);
        assertThat(intermediate.getFilters().getFirst().getIncludedPackageUids()).isEmpty();
        assertThat(intermediate.getFilters().getFirst().getExcludedPackageUids()).isEmpty();

        // Now, add packages: (PKG_NAME, pkgUid) and (PKG_PROFILE_NAME, pkgProfileUid)
        // (Note that we don't need to re-configure the PackageManager because this method directly
        // uses the provided uids from the broadcast.)
        underTest.onPackagesChanged(/* removingPackage= */ false,
                new String[]{PKG_NAME, PKG_PROFILE_NAME}, new int[]{pkgUid, pkgProfileUid});

        // Now, we expect that the final modified notification rules are the same as the original
        // (meaning that included & excluded package UIDs have now been re-populated), except for
        // having added a creation time.
        List<NotificationRule.Filter> expectedFilterList = new ArrayList<>();
        expectedFilterList.add(new NotificationRule.Filter.Builder(filterList.get(0))
                .setCreationTime(mClock.millis())
                .build());

        NotificationRule expectedRule = new NotificationRule.Builder(rule).setFilters(
                expectedFilterList).build();
        assertThat(underTest.getNotificationRules(mUser.id)).containsExactly(expectedRule);
    }

    @Test
    public void testRestore_onProfileUserAdded_restoresUsers() throws Exception {
        // Start with filter containing user & profile.
        List<NotificationRule.Filter> filterList = new ArrayList<>();
        filterList.add(new NotificationRule.Filter.Builder()
                .setUsers(List.of(UserHandle.of(mUser.id), UserHandle.of(mUserProfile.id)))
                .build());

        // Add rule with this filter list
        NotificationRule rule = new NotificationRule.Builder(
                createFullRule(101, "rule", true))
                .setFilters(filterList)
                .build();
        underTest.setNotificationRules(mUser.id, List.of(rule));

        // Back up; do not restore yet
        TypedXmlSerializer serializer = Xml.newFastSerializer();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        serializer.setOutput(new BufferedOutputStream(baos), "utf-8");
        serializer.startDocument(null, true);

        underTest.writeXml(serializer, /* forBackupRestore= */  true, mUser.id,
                Flags.backupRestoreLogging() ? mLogger : null);
        serializer.endDocument();
        serializer.flush();

        TypedXmlPullParser parser = Xml.newFastPullParser();
        byte[] byteArray = baos.toByteArray();
        parser.setInput(new BufferedInputStream(new ByteArrayInputStream(byteArray)), null);
        parser.nextTag();

        // Reset underTest so previously set up data is gone. Also reset UserManager's association
        // of mUser.id with its profile to simulate the profile not existing for the user yet.
        underTest = new NotificationRuleManager(mContext, mNmPrivate, mClock);
        when(mUmInternal.getProfileParentId(mUserProfile.id)).thenReturn(mUserProfile.id);
        when(mUm.getProfileParent(mUserProfile.id)).thenReturn(null);
        when(mUm.getProfiles(mUser.id)).thenReturn(List.of(mUser));

        // Restore.
        underTest.readXml(parser, /* forBackupRestore= */ true, mUser.id,
                Flags.backupRestoreLogging() ? mLogger : null);

        // Intermediate state: confirm that mUserProfile.id is not contained in the restored rule's
        // filter.
        NotificationRule intermediate = underTest.getNotificationRule(mUser.id, 101);
        assertThat(intermediate.getFilters().getFirst().getUsers()).doesNotContain(
                UserHandle.of(mUserProfile.id));

        // Before calling onUserAdded, re-associate mUser and its profile
        when(mUmInternal.getProfileParentId(mUserProfile.id)).thenReturn(mUser.id);
        when(mUm.getProfileParent(mUserProfile.id)).thenReturn(mUser);
        when(mUm.getProfiles(mUser.id)).thenReturn(List.of(mUser, mUserProfile));

        // On the call to onUserAdded, the profile should now be added to the filter's users list.
        assertThat(underTest.onProfileUserAdded(mUserProfile.id)).isNotEmpty();

        // Expected filter list should now be the same as the original filter, plus creation time.
        List<NotificationRule.Filter> expectedFilterList = new ArrayList<>();
        expectedFilterList.add(new NotificationRule.Filter.Builder(filterList.get(0))
                .setCreationTime(mClock.millis())
                .build());

        NotificationRule expectedRule = new NotificationRule.Builder(rule).setFilters(
                expectedFilterList).build();
        assertThat(underTest.getNotificationRules(mUser.id)).containsExactly(expectedRule);
    }

    @Test
    public void onUserAdded_primary() {
        underTest.onUserAdded(mUser.id);

        assertThat(underTest.getNotificationRules(mUser.id)).hasSize(4);
        assertThat(underTest.getNotificationRules(mUserSecondary.id)).hasSize(0);
        assertThat(underTest.getNotificationRules(mUserProfile.id)).hasSize(0);

        assertThat(underTest.getNotificationRules(mUser.id)
                .stream().mapToInt(NotificationRule::getId))
                .containsExactly(RESERVED_ID_PROMOTED, RESERVED_ID_PRIORITY_CONVERSATIONS,
                        RESERVED_ID_STATIC_BUNDLES, RESERVED_ID_IMPORTANT_NOTIFICATIONS);

        assertThat(underTest.getAllowedClassificationTypes(mUser.id))
                .containsExactlyElementsIn(List.of(TYPE_PROMOTION, TYPE_NEWS));
    }

    @Test
    public void onUserAdded_secondary() {
        underTest.onUserAdded(mUserSecondary.id);

        assertThat(underTest.getNotificationRules(mUserSecondary.id)).hasSize(4);
    }

    @Test
    public void onUserAdded_profile() {
        underTest.onUserAdded(mUserProfile.id);
        assertThat(underTest.getNotificationRules(mUserProfile.id)).hasSize(0);
    }

    @Test
    public void onUserAdded_bundleRule() {
        underTest.onUserAdded(mUser.id);

        NotificationRule actual = underTest.getNotificationRule(
                mUser.id, RESERVED_ID_STATIC_BUNDLES);

        assertThat(actual.getConditions()).isEmpty();
        assertThat(actual.getFilters().size()).isEqualTo(1);
        assertThat(actual.getFilters().getFirst().getUsers())
                .containsExactly(UserHandle.of(mUser.id));
        assertThat(actual.getFilters().getFirst().getStaticBundleTypes())
                .containsExactly(TYPE_NEWS, TYPE_PROMOTION);
        assertThat(actual.getAction().getPrimaryAction()).isEqualTo(PRIMARY_ACTION_BUNDLE);
        assertThat(actual.getAction().getModeBreakthroughIds()).isEmpty();
        assertThat(actual.getAction().getDynamicBundleEmojiIcon()).isNull();
        assertThat(actual.getAction().getDynamicBundleName()).isNull();
        assertThat(actual.getAction().getLightColorOverride()).isEqualTo(0);
        assertThat(actual.getAction().getSoundHapticOverride()).isNull();
        assertThat(actual.canBeDisabled()).isTrue();
        assertThat(actual.isEnabled()).isTrue();
        assertThat(actual.getEditIntentAction()).contains("BUNDLE");

        Parcel parcel = Parcel.obtain();

        actual.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        NotificationRule fromParcel = NotificationRule.CREATOR.createFromParcel(parcel);
        assertThat(fromParcel).isEqualTo(actual);
    }

    @Test
    public void onUserAdded_importantRule() {
        underTest.onUserAdded(mUser.id);

        NotificationRule actual = underTest.getNotificationRule(
                mUser.id, RESERVED_ID_IMPORTANT_NOTIFICATIONS);

        assertThat(actual.getConditions()).isEmpty();
        assertThat(actual.getFilters()).isEmpty();
        assertThat(actual.getAction().getPrimaryAction()).isEqualTo(PRIMARY_ACTION_HIGHLIGHT);
        assertThat(actual.canBeDisabled()).isTrue();
        assertThat(actual.isEnabled()).isTrue();
        assertThat(actual.getEditIntentAction()).contains("HIGHLIGHT");

        Parcel parcel = Parcel.obtain();

        actual.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        NotificationRule fromParcel = NotificationRule.CREATOR.createFromParcel(parcel);
        assertThat(fromParcel).isEqualTo(actual);
    }

    @Test
    public void onUserAdded_promotedRule() {
        underTest.onUserAdded(mUser.id);

        NotificationRule actual = underTest.getNotificationRule(
                mUser.id, RESERVED_ID_PROMOTED);

        assertThat(actual.getConditions()).isEmpty();
        assertThat(actual.getFilters().size()).isEqualTo(1);
        assertThat(actual.getFilters().getFirst().getFlags()).isEqualTo(FLAG_PROMOTED_ONGOING);
        assertThat(actual.getAction().getPrimaryAction()).isEqualTo(PRIMARY_ACTION_HIGHLIGHT);
        assertThat(actual.canBeDisabled()).isFalse();
        assertThat(actual.isEnabled()).isTrue();
        assertThat(actual.getEditIntentAction()).contains("PROMOTED");

        Parcel parcel = Parcel.obtain();

        actual.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        NotificationRule fromParcel = NotificationRule.CREATOR.createFromParcel(parcel);
        assertThat(fromParcel).isEqualTo(actual);
    }

    @Test
    public void onUserAdded_conversationRule() {
        underTest.onUserAdded(mUser.id);

        NotificationRule actual = underTest.getNotificationRule(
                mUser.id, RESERVED_ID_PRIORITY_CONVERSATIONS);

        assertThat(actual.getConditions()).isEmpty();
        assertThat(actual.getFilters().size()).isEqualTo(1);
        assertThat(actual.getFilters().getFirst().getConversationLevel())
                .isEqualTo(CONVERSATION_LEVEL_PRIORITY);
        assertThat(actual.getAction().getPrimaryAction()).isEqualTo(PRIMARY_ACTION_HIGHLIGHT);
        assertThat(actual.canBeDisabled()).isFalse();
        assertThat(actual.isEnabled()).isTrue();
        assertThat(actual.getEditIntentAction()).contains("CONVERSATION");

        Parcel parcel = Parcel.obtain();

        actual.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        NotificationRule fromParcel = NotificationRule.CREATOR.createFromParcel(parcel);
        assertThat(fromParcel).isEqualTo(actual);
    }

    @Test
    public void testAllowAdjustmentType_classifListEmpty_resetDefaultClassificationTypes() {
        underTest.onUserAdded(mUser.id);
        underTest.setAssistantClassificationTypeState(mUser.id, TYPE_PROMOTION, false);
        underTest.setAssistantClassificationTypeState(mUser.id, TYPE_NEWS, false);
        underTest.setAssistantClassificationTypeState(mUser.id, TYPE_SOCIAL_MEDIA, false);
        underTest.setAssistantClassificationTypeState(mUser.id, TYPE_CONTENT_RECOMMENDATION,
                false);
        assertThat(underTest.getAllowedClassificationTypes(mUser.id)).isEmpty();
        underTest.setClassificationAdjustmentState(mUser.id, false);
        underTest.setClassificationAdjustmentState(mUser.id, true);
        assertThat(underTest.getAllowedClassificationTypes(mUser.id)).contains(TYPE_PROMOTION);
    }

    @Test
    public void testAllowAdjustmentType_classifListNotEmpty_doNotResetDefaultClassificationTypes() {
        underTest.onUserAdded(mUser.id);
        underTest.setAssistantClassificationTypeState(mUser.id, TYPE_PROMOTION, false);
        underTest.setAssistantClassificationTypeState(mUser.id, TYPE_SOCIAL_MEDIA, false);
        underTest.setAssistantClassificationTypeState(mUser.id, TYPE_CONTENT_RECOMMENDATION,
                false);
        underTest.setAssistantClassificationTypeState(mUser.id, TYPE_NEWS, true);
        assertThat(underTest.getAllowedClassificationTypes(mUser.id)).isNotEmpty();
        underTest.setClassificationAdjustmentState(mUser.id, false);
        underTest.setClassificationAdjustmentState(mUser.id, true);
        assertThat(underTest.getAllowedClassificationTypes(mUser.id)).containsExactly(TYPE_NEWS);
    }

    @Test
    public void testSetAssistantClassificationTypeState_allow() {
        underTest.onUserAdded(mUser.id);
        underTest.setAssistantClassificationTypeState(mUser.id, TYPE_CONTENT_RECOMMENDATION,
                false);
        assertThat(underTest.getAllowedClassificationTypes(mUser.id))
                .doesNotContain(TYPE_CONTENT_RECOMMENDATION);

        underTest.setAssistantClassificationTypeState(mUser.id, TYPE_CONTENT_RECOMMENDATION,
                true);

        assertThat(underTest.getAllowedClassificationTypes(mUser.id))
                .contains(TYPE_CONTENT_RECOMMENDATION);
    }

    @Test
    public void testSetAssistantClassificationTypeState_disallow() {
        underTest.onUserAdded(mUser.id);
        underTest.setAssistantClassificationTypeState(mUser.id, TYPE_PROMOTION, false);
        assertThat(underTest.getAllowedClassificationTypes(mUser.id))
                .doesNotContain(TYPE_PROMOTION);
    }

    @Test
    public void testClassificationTypes_forProfile_followsFullUser() {
        underTest.onUserAdded(mUser.id);
        underTest.onUserAdded(mUserProfile.id);
        underTest.setAssistantClassificationTypeState(mUserProfile.id, TYPE_NEWS, false);
        assertThat(underTest.getAllowedClassificationTypes(mUserProfile.id))
                .doesNotContain(TYPE_NEWS);

        underTest.setAssistantClassificationTypeState(mUser.id, TYPE_PROMOTION, false);
        underTest.setAssistantClassificationTypeState(mUser.id, TYPE_SOCIAL_MEDIA, false);
        underTest.setAssistantClassificationTypeState(mUser.id, TYPE_CONTENT_RECOMMENDATION,
                false);
        underTest.setAssistantClassificationTypeState(mUser.id, TYPE_NEWS, true);

        assertThat(underTest.getAllowedClassificationTypes(mUserProfile.id))
                .containsExactly(TYPE_NEWS);
    }
}
