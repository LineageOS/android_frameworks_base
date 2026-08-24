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

package com.android.server.people.prediction.linkage;

import static com.google.common.truth.Truth.assertThat;

import android.app.people.EntityId;
import android.content.pm.ShortcutId;
import android.content.pm.UserPackage;
import android.util.ArraySet;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.List;
import java.util.Set;

@SmallTest
@RunWith(AndroidJUnit4.class)
public final class EntityIdMapperTest {

    private static final long CONTACT_ID1 = 1L;
    private static final long CONTACT_ID2 = 2L;
    private static final long CONTACT_ID3 = 3L;
    private static final long CONTACT_ID4 = 4L;

    private static final String SHORTCUT_ID1 = "shortcut-id1";
    private static final String SHORTCUT_ID2 = "shortcut-id2";
    private static final String SHORTCUT_ID3 = "shortcut-id3";
    private static final String SHORTCUT_ID4 = "shortcut-id4";

    private static final String NAME1 = "name1";
    private static final String NAME2 = "name2";
    private static final String NAME3 = "name3";

    private static final String EMAIL1 = "u1@gmail.com";
    private static final String EMAIL2 = "u2@gmail.com";
    private static final String EMAIL3 = "u3@gmail.com";
    private static final String EMAIL4 = "u4@gmail.com";
    private static final String EMAIL5 = "u5@gmail.com";

    private static final String PHONE1 = "+11111111111";
    private static final String PHONE2 = "+12222222222";
    private static final String PHONE3 = "+13333333333";
    private static final String PHONE4 = "+14444444444";

    private static final UserPackage APP_ID1 = UserPackage.of(1, "com.google.pwm.test1");
    private static final UserPackage APP_ID2 = UserPackage.of(2, "com.google.pwm.test2");
    private static final UserPackage APP_ID3 = UserPackage.of(3, "com.google.pwm.test3");

    private static final ShortcutId SHORTCUT_SID1 = new ShortcutId(APP_ID1, SHORTCUT_ID1);
    private static final ShortcutId SHORTCUT_SID2 = new ShortcutId(APP_ID1, SHORTCUT_ID2);
    private static final ShortcutId SHORTCUT_SID3 = new ShortcutId(APP_ID2, SHORTCUT_ID3);
    private static final ShortcutId SHORTCUT_SID4 = new ShortcutId(APP_ID2, SHORTCUT_ID4);

    private static final EntityId CONTACT_EID1 = EntityId.contactId(CONTACT_ID1);
    private static final EntityId CONTACT_EID2 = EntityId.contactId(CONTACT_ID2);
    private static final EntityId CONTACT_EID3 = EntityId.contactId(CONTACT_ID3);
    private static final EntityId CONTACT_EID4 = EntityId.contactId(CONTACT_ID4);

    private static final EntityId SHORTCUT_EID1 = EntityId.shortcutId(SHORTCUT_SID1);
    private static final EntityId SHORTCUT_EID2 = EntityId.shortcutId(SHORTCUT_SID2);
    private static final EntityId SHORTCUT_EID3 = EntityId.shortcutId(SHORTCUT_SID3);
    private static final EntityId SHORTCUT_EID4 = EntityId.shortcutId(SHORTCUT_SID4);

    private static final EntityId APP_EID1 = EntityId.userPackage(APP_ID1);
    private static final EntityId APP_EID2 = EntityId.userPackage(APP_ID2);
    private static final EntityId APP_EID3 = EntityId.userPackage(APP_ID3);

    private static final EntityId NAME_EID1 = EntityId.name(NAME1);
    private static final EntityId NAME_EID2 = EntityId.name(NAME2);
    private static final EntityId NAME_EID3 = EntityId.name(NAME3);

    private static final EntityId EMAIL_EID1 = EntityId.emailAddress(EMAIL1);
    private static final EntityId EMAIL_EID2 = EntityId.emailAddress(EMAIL2);
    private static final EntityId EMAIL_EID3 = EntityId.emailAddress(EMAIL3);
    private static final EntityId EMAIL_EID4 = EntityId.emailAddress(EMAIL4);
    private static final EntityId EMAIL_EID5 = EntityId.emailAddress(EMAIL5);

    private static final EntityId PHONE_EID1 = EntityId.phoneNumber(PHONE1);
    private static final EntityId PHONE_EID2 = EntityId.phoneNumber(PHONE2);
    private static final EntityId PHONE_EID3 = EntityId.phoneNumber(PHONE3);
    private static final EntityId PHONE_EID4 = EntityId.phoneNumber(PHONE4);

    private EntityIdMapper mMapper;

    private static AnnotatedEntityId nativeId(EntityId id) {
        return new AnnotatedEntityId(id, AnnotatedEntityId.Provenance.NATIVE);
    }

    private static AnnotatedEntityId inferredId(EntityId id) {
        return new AnnotatedEntityId(id, AnnotatedEntityId.Provenance.INFERRED);
    }

    @Before
    public void setUp() {
        EntityCluster contactCluster1 =
                new EntityCluster(
                        CONTACT_EID1,
                        new ArraySet<>(
                                Set.of(
                                        nativeId(NAME_EID1),
                                        nativeId(EMAIL_EID1),
                                        nativeId(EMAIL_EID2),
                                        nativeId(PHONE_EID1),
                                        nativeId(PHONE_EID2))));

        EntityCluster contactCluster2 =
                new EntityCluster(
                        CONTACT_EID2,
                        new ArraySet<>(
                                Set.of(
                                        nativeId(NAME_EID2),
                                        nativeId(EMAIL_EID3),
                                        nativeId(EMAIL_EID4),
                                        nativeId(PHONE_EID2),
                                        nativeId(PHONE_EID3))));

        EntityCluster contactCluster3 =
                new EntityCluster(CONTACT_EID3, new ArraySet<>(Set.of(nativeId(NAME_EID2))));

        EntityCluster shortcutCluster1 =
                new EntityCluster(
                        SHORTCUT_EID1,
                        new ArraySet<>(
                                Set.of(
                                        nativeId(APP_EID1),
                                        inferredId(NAME_EID1),
                                        inferredId(EMAIL_EID1))));

        EntityCluster shortcutCluster2 =
                new EntityCluster(
                        SHORTCUT_EID2,
                        new ArraySet<>(Set.of(nativeId(APP_EID1), inferredId(NAME_EID2))));

        EntityCluster shortcutCluster3 =
                new EntityCluster(
                        SHORTCUT_EID3,
                        new ArraySet<>(
                                Set.of(
                                        nativeId(APP_EID2),
                                        inferredId(PHONE_EID2),
                                        inferredId(EntityId.name(PHONE2)))));

        mMapper =
                new EntityIdMapper(
                        List.of(
                                contactCluster1,
                                contactCluster2,
                                contactCluster3,
                                shortcutCluster1,
                                shortcutCluster2,
                                shortcutCluster3));
    }

    // --- Contact Lookups ---

    @Test
    public void testContactToContact() {
        assertThat(mMapper.getTargetIds(CONTACT_EID1, EntityId.TYPE_CONTACT_ID))
                .containsExactly(CONTACT_EID1);
        assertThat(mMapper.getTargetIds(CONTACT_EID2, EntityId.TYPE_CONTACT_ID))
                .containsExactly(CONTACT_EID2);
        assertThat(mMapper.getTargetIds(CONTACT_EID3, EntityId.TYPE_CONTACT_ID))
                .containsExactly(CONTACT_EID3);
        assertThat(mMapper.getTargetIds(CONTACT_EID4, EntityId.TYPE_CONTACT_ID))
                .containsExactly(CONTACT_EID4);
    }

    @Test
    public void testContactToShortcut() {
        assertThat(mMapper.getTargetIds(CONTACT_EID1, EntityId.TYPE_SHORTCUT_ID))
                .containsExactly(SHORTCUT_EID1, SHORTCUT_EID3);
        assertThat(mMapper.getTargetIds(CONTACT_EID2, EntityId.TYPE_SHORTCUT_ID))
                .containsExactly(SHORTCUT_EID3);
        assertThat(mMapper.getTargetIds(CONTACT_EID3, EntityId.TYPE_SHORTCUT_ID)).isEmpty();
    }

    @Test
    public void testContactToApp() {
        assertThat(mMapper.getTargetIds(CONTACT_EID1, EntityId.TYPE_USER_PACKAGE)).isEmpty();
        assertThat(mMapper.getTargetIds(CONTACT_EID2, EntityId.TYPE_USER_PACKAGE)).isEmpty();
        assertThat(mMapper.getTargetIds(CONTACT_EID3, EntityId.TYPE_USER_PACKAGE)).isEmpty();
    }

    @Test
    public void testContactToName() {
        assertThat(mMapper.getTargetIds(CONTACT_EID1, EntityId.TYPE_NAME))
                .containsExactly(NAME_EID1);
        assertThat(mMapper.getTargetIds(CONTACT_EID2, EntityId.TYPE_NAME))
                .containsExactly(NAME_EID2);
        assertThat(mMapper.getTargetIds(CONTACT_EID3, EntityId.TYPE_NAME))
                .containsExactly(NAME_EID2);
    }

    @Test
    public void testContactToEmail() {
        assertThat(mMapper.getTargetIds(CONTACT_EID1, EntityId.TYPE_EMAIL_ADDRESS))
                .containsExactly(EMAIL_EID1, EMAIL_EID2);
        assertThat(mMapper.getTargetIds(CONTACT_EID2, EntityId.TYPE_EMAIL_ADDRESS))
                .containsExactly(EMAIL_EID3, EMAIL_EID4);
        assertThat(mMapper.getTargetIds(CONTACT_EID3, EntityId.TYPE_EMAIL_ADDRESS)).isEmpty();
    }

    @Test
    public void testContactToPhone() {
        assertThat(mMapper.getTargetIds(CONTACT_EID1, EntityId.TYPE_PHONE_NUMBER))
                .containsExactly(PHONE_EID1, PHONE_EID2);
        assertThat(mMapper.getTargetIds(CONTACT_EID2, EntityId.TYPE_PHONE_NUMBER))
                .containsExactly(PHONE_EID2, PHONE_EID3);
        assertThat(mMapper.getTargetIds(CONTACT_EID3, EntityId.TYPE_PHONE_NUMBER)).isEmpty();
    }

    // --- Shortcut Lookups ---

    @Test
    public void testShortcutToContact() {
        assertThat(mMapper.getTargetIds(SHORTCUT_EID1, EntityId.TYPE_CONTACT_ID))
                .containsExactly(CONTACT_EID1);
        assertThat(mMapper.getTargetIds(SHORTCUT_EID2, EntityId.TYPE_CONTACT_ID)).isEmpty();
        assertThat(mMapper.getTargetIds(SHORTCUT_EID3, EntityId.TYPE_CONTACT_ID))
                .containsExactly(CONTACT_EID1, CONTACT_EID2);
    }

    @Test
    public void testShortcutToShortcut() {
        assertThat(mMapper.getTargetIds(SHORTCUT_EID1, EntityId.TYPE_SHORTCUT_ID))
                .containsExactly(SHORTCUT_EID1);
        assertThat(mMapper.getTargetIds(SHORTCUT_EID2, EntityId.TYPE_SHORTCUT_ID))
                .containsExactly(SHORTCUT_EID2);
        assertThat(mMapper.getTargetIds(SHORTCUT_EID3, EntityId.TYPE_SHORTCUT_ID))
                .containsExactly(SHORTCUT_EID3);
        assertThat(mMapper.getTargetIds(SHORTCUT_EID4, EntityId.TYPE_SHORTCUT_ID))
                .containsExactly(SHORTCUT_EID4);
    }

    @Test
    public void testShortcutToShortcut_shortcutsWithCommonContact() {
        EntityCluster c1 =
                new EntityCluster(
                        CONTACT_EID1,
                        new ArraySet<>(
                                Set.of(
                                        nativeId(NAME_EID1),
                                        nativeId(EMAIL_EID1),
                                        nativeId(PHONE_EID1))));

        EntityCluster s1 =
                new EntityCluster(SHORTCUT_EID1, new ArraySet<>(Set.of(inferredId(NAME_EID1))));
        EntityCluster s2 =
                new EntityCluster(SHORTCUT_EID2, new ArraySet<>(Set.of(inferredId(NAME_EID1))));
        EntityCluster s3 =
                new EntityCluster(SHORTCUT_EID3, new ArraySet<>(Set.of(inferredId(PHONE_EID1))));

        EntityIdMapper customMapper = new EntityIdMapper(List.of(c1, s1, s2, s3));

        assertThat(customMapper.getTargetIds(SHORTCUT_EID1, EntityId.TYPE_SHORTCUT_ID))
                .containsExactly(SHORTCUT_EID1);
        assertThat(customMapper.getTargetIds(SHORTCUT_EID2, EntityId.TYPE_SHORTCUT_ID))
                .containsExactly(SHORTCUT_EID2);
        assertThat(customMapper.getTargetIds(SHORTCUT_EID3, EntityId.TYPE_SHORTCUT_ID))
                .containsExactly(SHORTCUT_EID3);
    }

    @Test
    public void testShortcutToApp() {
        assertThat(mMapper.getTargetIds(SHORTCUT_EID1, EntityId.TYPE_USER_PACKAGE))
                .containsExactly(APP_EID1);
        assertThat(mMapper.getTargetIds(SHORTCUT_EID2, EntityId.TYPE_USER_PACKAGE))
                .containsExactly(APP_EID1);
        assertThat(mMapper.getTargetIds(SHORTCUT_EID3, EntityId.TYPE_USER_PACKAGE))
                .containsExactly(APP_EID2);
    }

    @Test
    public void testShortcutToName() {
        assertThat(mMapper.getTargetIds(SHORTCUT_EID1, EntityId.TYPE_NAME))
                .containsExactly(NAME_EID1);
        assertThat(mMapper.getTargetIds(SHORTCUT_EID2, EntityId.TYPE_NAME))
                .containsExactly(NAME_EID2);
        assertThat(mMapper.getTargetIds(SHORTCUT_EID3, EntityId.TYPE_NAME))
                .containsExactly(NAME_EID1, NAME_EID2, EntityId.name(PHONE2));
    }

    @Test
    public void testShortcutToEmail() {
        assertThat(mMapper.getTargetIds(SHORTCUT_EID1, EntityId.TYPE_EMAIL_ADDRESS))
                .containsExactly(EMAIL_EID1);
        assertThat(mMapper.getTargetIds(SHORTCUT_EID2, EntityId.TYPE_EMAIL_ADDRESS)).isEmpty();
        assertThat(mMapper.getTargetIds(SHORTCUT_EID3, EntityId.TYPE_EMAIL_ADDRESS)).isEmpty();
    }

    @Test
    public void testShortcutToPhone() {
        assertThat(mMapper.getTargetIds(SHORTCUT_EID1, EntityId.TYPE_PHONE_NUMBER)).isEmpty();
        assertThat(mMapper.getTargetIds(SHORTCUT_EID2, EntityId.TYPE_PHONE_NUMBER)).isEmpty();
        assertThat(mMapper.getTargetIds(SHORTCUT_EID3, EntityId.TYPE_PHONE_NUMBER))
                .containsExactly(PHONE_EID2);
    }

    // --- App Lookups ---

    @Test
    public void testAppToContact() {
        assertThat(mMapper.getTargetIds(APP_EID1, EntityId.TYPE_CONTACT_ID)).isEmpty();
        assertThat(mMapper.getTargetIds(APP_EID2, EntityId.TYPE_CONTACT_ID)).isEmpty();
    }

    @Test
    public void testAppToShortcut() {
        assertThat(mMapper.getTargetIds(APP_EID1, EntityId.TYPE_SHORTCUT_ID))
                .containsExactly(SHORTCUT_EID1, SHORTCUT_EID2);
        assertThat(mMapper.getTargetIds(APP_EID2, EntityId.TYPE_SHORTCUT_ID))
                .containsExactly(SHORTCUT_EID3);
    }

    @Test
    public void testAppToApp() {
        assertThat(mMapper.getTargetIds(APP_EID1, EntityId.TYPE_USER_PACKAGE))
                .containsExactly(APP_EID1);
        assertThat(mMapper.getTargetIds(APP_EID2, EntityId.TYPE_USER_PACKAGE))
                .containsExactly(APP_EID2);
        assertThat(mMapper.getTargetIds(APP_EID3, EntityId.TYPE_USER_PACKAGE))
                .containsExactly(APP_EID3);
    }

    @Test
    public void testAppToName() {
        assertThat(mMapper.getTargetIds(APP_EID1, EntityId.TYPE_NAME)).isEmpty();
        assertThat(mMapper.getTargetIds(APP_EID2, EntityId.TYPE_NAME)).isEmpty();
    }

    @Test
    public void testAppToEmail() {
        assertThat(mMapper.getTargetIds(APP_EID1, EntityId.TYPE_EMAIL_ADDRESS)).isEmpty();
        assertThat(mMapper.getTargetIds(APP_EID2, EntityId.TYPE_EMAIL_ADDRESS)).isEmpty();
    }

    @Test
    public void testAppToPhone() {
        assertThat(mMapper.getTargetIds(APP_EID1, EntityId.TYPE_PHONE_NUMBER)).isEmpty();
        assertThat(mMapper.getTargetIds(APP_EID2, EntityId.TYPE_PHONE_NUMBER)).isEmpty();
    }

    // --- Name Lookups ---

    @Test
    public void testNameToContact() {
        assertThat(mMapper.getTargetIds(NAME_EID1, EntityId.TYPE_CONTACT_ID))
                .containsExactly(CONTACT_EID1);
        assertThat(mMapper.getTargetIds(NAME_EID2, EntityId.TYPE_CONTACT_ID))
                .containsExactly(CONTACT_EID2, CONTACT_EID3);
    }

    @Test
    public void testNameToShortcut() {
        assertThat(mMapper.getTargetIds(NAME_EID1, EntityId.TYPE_SHORTCUT_ID))
                .containsExactly(SHORTCUT_EID1, SHORTCUT_EID3);
        assertThat(mMapper.getTargetIds(NAME_EID2, EntityId.TYPE_SHORTCUT_ID))
                .containsExactly(SHORTCUT_EID2, SHORTCUT_EID3);
    }

    @Test
    public void testNameToApp() {
        assertThat(mMapper.getTargetIds(NAME_EID1, EntityId.TYPE_USER_PACKAGE)).isEmpty();
        assertThat(mMapper.getTargetIds(NAME_EID2, EntityId.TYPE_USER_PACKAGE)).isEmpty();
    }

    @Test
    public void testNameToName() {
        assertThat(mMapper.getTargetIds(NAME_EID1, EntityId.TYPE_NAME)).containsExactly(NAME_EID1);
        assertThat(mMapper.getTargetIds(NAME_EID2, EntityId.TYPE_NAME)).containsExactly(NAME_EID2);
        assertThat(mMapper.getTargetIds(NAME_EID3, EntityId.TYPE_NAME)).containsExactly(NAME_EID3);
    }

    @Test
    public void testNameToEmail() {
        assertThat(mMapper.getTargetIds(NAME_EID1, EntityId.TYPE_EMAIL_ADDRESS))
                .containsExactly(EMAIL_EID1, EMAIL_EID2);
        assertThat(mMapper.getTargetIds(NAME_EID2, EntityId.TYPE_EMAIL_ADDRESS))
                .containsExactly(EMAIL_EID3, EMAIL_EID4);
    }

    @Test
    public void testNameToPhone() {
        assertThat(mMapper.getTargetIds(NAME_EID1, EntityId.TYPE_PHONE_NUMBER))
                .containsExactly(PHONE_EID1, PHONE_EID2);
        assertThat(mMapper.getTargetIds(NAME_EID2, EntityId.TYPE_PHONE_NUMBER))
                .containsExactly(PHONE_EID2, PHONE_EID3);
    }

    // --- Email Lookups ---

    @Test
    public void testEmailToContact() {
        assertThat(mMapper.getTargetIds(EMAIL_EID1, EntityId.TYPE_CONTACT_ID))
                .containsExactly(CONTACT_EID1);
        assertThat(mMapper.getTargetIds(EMAIL_EID2, EntityId.TYPE_CONTACT_ID))
                .containsExactly(CONTACT_EID1);
        assertThat(mMapper.getTargetIds(EMAIL_EID3, EntityId.TYPE_CONTACT_ID))
                .containsExactly(CONTACT_EID2);
        assertThat(mMapper.getTargetIds(EMAIL_EID4, EntityId.TYPE_CONTACT_ID))
                .containsExactly(CONTACT_EID2);
    }

    @Test
    public void testEmailToShortcut() {
        assertThat(mMapper.getTargetIds(EMAIL_EID1, EntityId.TYPE_SHORTCUT_ID))
                .containsExactly(SHORTCUT_EID1);
        assertThat(mMapper.getTargetIds(EMAIL_EID2, EntityId.TYPE_SHORTCUT_ID)).isEmpty();
        assertThat(mMapper.getTargetIds(EMAIL_EID3, EntityId.TYPE_SHORTCUT_ID)).isEmpty();
        assertThat(mMapper.getTargetIds(EMAIL_EID4, EntityId.TYPE_SHORTCUT_ID)).isEmpty();
    }

    @Test
    public void testEmailToApp() {
        assertThat(mMapper.getTargetIds(EMAIL_EID1, EntityId.TYPE_USER_PACKAGE)).isEmpty();
        assertThat(mMapper.getTargetIds(EMAIL_EID2, EntityId.TYPE_USER_PACKAGE)).isEmpty();
    }

    @Test
    public void testEmailToName() {
        assertThat(mMapper.getTargetIds(EMAIL_EID1, EntityId.TYPE_NAME)).containsExactly(NAME_EID1);
        assertThat(mMapper.getTargetIds(EMAIL_EID2, EntityId.TYPE_NAME)).containsExactly(NAME_EID1);
        assertThat(mMapper.getTargetIds(EMAIL_EID3, EntityId.TYPE_NAME)).containsExactly(NAME_EID2);
        assertThat(mMapper.getTargetIds(EMAIL_EID4, EntityId.TYPE_NAME)).containsExactly(NAME_EID2);
    }

    @Test
    public void testEmailToEmail() {
        assertThat(mMapper.getTargetIds(EMAIL_EID1, EntityId.TYPE_EMAIL_ADDRESS))
                .containsExactly(EMAIL_EID1);
        assertThat(mMapper.getTargetIds(EMAIL_EID2, EntityId.TYPE_EMAIL_ADDRESS))
                .containsExactly(EMAIL_EID2);
        assertThat(mMapper.getTargetIds(EMAIL_EID3, EntityId.TYPE_EMAIL_ADDRESS))
                .containsExactly(EMAIL_EID3);
        assertThat(mMapper.getTargetIds(EMAIL_EID4, EntityId.TYPE_EMAIL_ADDRESS))
                .containsExactly(EMAIL_EID4);
        assertThat(mMapper.getTargetIds(EMAIL_EID5, EntityId.TYPE_EMAIL_ADDRESS))
                .containsExactly(EMAIL_EID5);
    }

    @Test
    public void testEmailToPhone() {
        assertThat(mMapper.getTargetIds(EMAIL_EID1, EntityId.TYPE_PHONE_NUMBER)).isEmpty();
        assertThat(mMapper.getTargetIds(EMAIL_EID2, EntityId.TYPE_PHONE_NUMBER)).isEmpty();
        assertThat(mMapper.getTargetIds(EMAIL_EID3, EntityId.TYPE_PHONE_NUMBER)).isEmpty();
        assertThat(mMapper.getTargetIds(EMAIL_EID4, EntityId.TYPE_PHONE_NUMBER)).isEmpty();
    }

    // --- Phone Lookups ---

    @Test
    public void testPhoneToContact() {
        assertThat(mMapper.getTargetIds(PHONE_EID1, EntityId.TYPE_CONTACT_ID))
                .containsExactly(CONTACT_EID1);
        assertThat(mMapper.getTargetIds(PHONE_EID2, EntityId.TYPE_CONTACT_ID))
                .containsExactly(CONTACT_EID1, CONTACT_EID2);
        assertThat(mMapper.getTargetIds(PHONE_EID3, EntityId.TYPE_CONTACT_ID))
                .containsExactly(CONTACT_EID2);
    }

    @Test
    public void testPhoneToShortcut() {
        assertThat(mMapper.getTargetIds(PHONE_EID1, EntityId.TYPE_SHORTCUT_ID)).isEmpty();
        assertThat(mMapper.getTargetIds(PHONE_EID2, EntityId.TYPE_SHORTCUT_ID))
                .containsExactly(SHORTCUT_EID3);
        assertThat(mMapper.getTargetIds(PHONE_EID3, EntityId.TYPE_SHORTCUT_ID)).isEmpty();
    }

    @Test
    public void testPhoneToApp() {
        assertThat(mMapper.getTargetIds(PHONE_EID1, EntityId.TYPE_USER_PACKAGE)).isEmpty();
        assertThat(mMapper.getTargetIds(PHONE_EID2, EntityId.TYPE_USER_PACKAGE)).isEmpty();
    }

    @Test
    public void testPhoneToName() {
        assertThat(mMapper.getTargetIds(PHONE_EID1, EntityId.TYPE_NAME)).containsExactly(NAME_EID1);
        assertThat(mMapper.getTargetIds(PHONE_EID2, EntityId.TYPE_NAME))
                .containsExactly(NAME_EID1, NAME_EID2, EntityId.name(PHONE2));
        assertThat(mMapper.getTargetIds(PHONE_EID3, EntityId.TYPE_NAME)).containsExactly(NAME_EID2);
    }

    @Test
    public void testPhoneToEmail() {
        assertThat(mMapper.getTargetIds(PHONE_EID1, EntityId.TYPE_EMAIL_ADDRESS)).isEmpty();
        assertThat(mMapper.getTargetIds(PHONE_EID2, EntityId.TYPE_EMAIL_ADDRESS)).isEmpty();
        assertThat(mMapper.getTargetIds(PHONE_EID3, EntityId.TYPE_EMAIL_ADDRESS)).isEmpty();
    }

    @Test
    public void testPhoneToPhone() {
        assertThat(mMapper.getTargetIds(PHONE_EID1, EntityId.TYPE_PHONE_NUMBER))
                .containsExactly(PHONE_EID1);
        assertThat(mMapper.getTargetIds(PHONE_EID2, EntityId.TYPE_PHONE_NUMBER))
                .containsExactly(PHONE_EID2);
        assertThat(mMapper.getTargetIds(PHONE_EID3, EntityId.TYPE_PHONE_NUMBER))
                .containsExactly(PHONE_EID3);
        assertThat(mMapper.getTargetIds(PHONE_EID4, EntityId.TYPE_PHONE_NUMBER))
                .containsExactly(PHONE_EID4);
    }

    @Test
    public void testEmptyMapper() {
        // Verifies that EntityIdMapper.EMPTY reports isEmpty() as true and returns empty results.
        assertThat(EntityIdMapper.EMPTY.isEmpty()).isTrue();
        assertThat(mMapper.isEmpty()).isFalse();
        assertThat(EntityIdMapper.EMPTY.getTargetIds(CONTACT_EID1, EntityId.TYPE_NAME)).isEmpty();
    }

    @Test
    public void testUnmappedKey() {
        // Verifies that looking up target IDs for an unmapped key returns an empty list.
        assertThat(mMapper.getTargetIds(CONTACT_EID4, EntityId.TYPE_NAME)).isEmpty();
        assertThat(mMapper.getTargetIds(CONTACT_EID4, EntityId.TYPE_SHORTCUT_ID)).isEmpty();
    }
}
